# 04: Watch app design (Phase 1)

Target: Pebble Time 2, platform `emery`, SDK ≥ 4.44, firmware ≥ 4.44.3. API names are as verified in [00](00-doc-verification.md).

## 1. Modules

```
watch/src/c/
├── main.c          app entry: init/deinit, window, wiring between modules
├── level_calc.c/h  PURE C (no pebble.h): high-pass, frame power, integer dB, 0.5 s smoothing, peak, 1 s Leq
├── press_gate.c/h  PURE C: 100 ms frame delay, marks frames around presses and mic start as "ignore"
├── press_filter.c/h  Pebble side of press_gate: raw button events, feeds level_calc
├── diag.c/h        test build only (NOISE_DIAG): spike logging, see 05 §5
├── mic_ctl.c/h     mic state machine: start/stop, stopped handler, focus handling, errors
├── meter_ui.c/h    drawing: number, bar meter, peak marker, status card, accessory strip, error view
├── history.c/h     PURE C: ring of the last 300 1-s levels + 180-s rolling power for the alert
├── alert.c/h       vibration alert: rolling 3-min level vs threshold, re-arm logic, vibes
├── settings.c/h    threshold, calibration, alert on/off: persist_* load/save, range checks
├── uplink.c/h      DataLogging session + AppMessage (outbox live values + settings, inbox settings)
├── info_window.c/h      action menu > Info: scrollable info text
├── history_window.c/h   DOWN: mini history graph (1 min / 5 min)
├── action_menu.c/h      SELECT: ActionMenu (reset peak, vibration alert, threshold)
└── threshold_window.c/h custom threshold number picker
```

`level_calc` and `history` have no Pebble dependencies, so they can be unit-tested on the host with gcc (see 05).

Dependencies: `main → {mic_ctl, meter_ui, settings, uplink}`, `mic_ctl → level_calc`. Callbacks from `level_calc` (display tick and second complete) are passed through `main` as plain function pointers.

## 2. Data flow per mic callback (every 20 ms)

```
data(samples[320])
  ├─ press_gate: 100 ms delay; ignored frames skip the level, peak and 1-s Leq (§3.7)
  ├─ y = highpass_150Hz(s)                 (integer biquad, §3.0)
  ├─ sumsq = Σ y²                          (uint64)
  ├─ smooth_power += α·(frame_power − smooth_power)    smoothing, τ = 0.5 s
  ├─ smooth_dbfs_x10 = to_dbfs_x10(smooth_power)
  │    └─ peak_dbfs_x10 = max(peak, smooth_dbfs_x10)
  ├─ second_agg: if time() ≠ cur_sec → close previous second → emit(ts, leq_dbfs_x10)
  │              emit → uplink (DataLog + AppMessage) · history (ring + 3-min roll) → alert
  │              accumulate sumsq, n
  └─ every 25th frame (500 ms = 2 Hz) → display tick → UI update if a shown value changed
```

The handler does only integer work, a few dozen operations per sample. The docs say slow consumers drop frames, so nothing allocates, logs or draws inside it. Drawing is only `layer_mark_dirty`, and the firmware renders later.

## 3. Signal processing

### 3.0 High-pass filter (changed 2026-12-11 after the first real-watch test)
- On the real watch, moving the arm gave very high readings in a quiet room: handling and rubbing noise on the case is mostly below ~100 Hz, and an unweighted meter counts it fully.
- 2nd-order Butterworth high-pass, 150 Hz, RBJ biquad, direct form I, coefficients Q28, output state with 8 extra fractional bits (without them the rounding error is amplified ~50 dB near DC and masks the cut). Also removes any DC offset.
- Response vs A-weighting: 20 Hz −35 / A −50 dB · 50 Hz −19 / −30 · 100 Hz −8 / −19 · 150 Hz −3 / −14 · ≥ 500 Hz ≈ 0 / −3…0. It cuts **less than A-weighting at every frequency**, so levels err high (cautious, roadmap R32). Not a full A-weighting; the watch level is still "approximately Z/C-weighted above 150 Hz".
- Cost: 5 multiply-adds per sample, 80 k/s.

### 3.1 Frame power and dBFS
- `frame_power = sumsq / 320`, kept in fixed point (Q8, uint64) so that quiet frames keep their precision.
- `dBFS = 10·log10(power) − 10·log10(32768²) = 10·log10(power) − 90.309`
- Floor: if power is 0, or dBFS would be below −100.0, use **−100.0 dBFS** (`-1000` in x10).
- Full-scale sine check: RMS = 32767/√2, so dBFS ≈ −3.01.

### 3.2 Integer log (no libm)
`10·log10(x) = 3.0103·log2(x)`. `log2` is computed as the position of the highest set bit (CLZ) plus a 64-entry Q12 table of the fractional part, with linear interpolation. The error is below 0.01 dB, well inside the 0.1 dB output resolution. This avoids both libm and floating point.

### 3.3 Smoothing (display): exponential, τ = 0.5 s
- EMA **on power**, not on dB, per frame: `α = 1 − e^(−20 ms / 500 ms) ≈ 0.0392` (Q16: 2 570).
- Changed 2026-12-11 from Fast (τ = 125 ms, ~8 Hz updates): on the real watch the number fluttered too much to read. The display value is now read every 25th frame (2 Hz). Fast/Slow as a user option stays roadmap R9.
- Changed 2026-12-15 from Slow (τ = 1 s) to τ = 0.5 s: Slow lagged too much on the wrist. This sits between the standard Fast and Slow weightings. The update rate stays 2 Hz.
- The first 25 measured frames after a start use a plain average, and peak hold starts after them (2026-12-16). Otherwise a single loud first frame would set the level and peak in full.
- Smoothing power instead of dB matches how sound level meters work: loud transients are not underweighted.

### 3.4 Peak
- The peak is the highest smoothed level (0.5 s) of the last minute (2026-12-18; before that, since the last reset, and one bump against the watch stayed the peak for good). Kept as 6 slots of 10 s, so it covers 50 to 60 s. Short bangs do not set the peak; it shows the loudest sustained level.
- "Reset peak" (action menu, or a long press on SELECT) sets the peak back to the current smoothed level. Peak is kept while the mic is paused (up to a minute), and reset when the app restarts.

### 3.5 1-second Leq (logging)
- Energy average over one **wall-clock second**: `Leq = 10·log10(Σ sumsq / Σ n)`. This averages power, not dB values.
- Second boundary: on each frame, compare `time(NULL)` with `cur_sec`. When the second changes, close the previous one. The boundary is off by at most 20 ms, which is acceptable.
- Coverage rule: emit a second only if at least 8 000 samples (50 %) arrived. This drops partial seconds at start, after focus loss and at exit. A second with dropped frames still logs if coverage is at least 50 %.
- Timestamps are unique and on the 1 s grid, so the phone can dedupe.

### 3.6 Calibration
- All internal values are dBFS × 10. The offset is added only on output (display, AppMessage, DataLog). A change to the offset takes effect instantly, with no reset needed.
- The default offset of +1200 makes the scale run from 20 dB (floor) to 120 dB (full scale). Until an offset has been received from the phone, the UI shows **"uncalibrated"**.

### 3.7 Button-press filter (added 2026-12-16)
- Measured on the real watch (uncalibrated): clicks reach 85–109 dB in the mic. All main clicks fell between about 4 frames before and 8 frames after the button event.
- Frames are held for 100 ms (5 frames). A press or release ignores those 5 frames and the next 10 (200 ms). The high-pass filter keeps running through them.
- The first 25 frames (500 ms) after every mic start are ignored too: the mic gives a false transient, seen at 97 dB in a 41 dB room.
- In the test recording, the highest smoothed level during button presses went from 95 to 78 dB.
- Limits: BACK is seen only when a sub-window closes; presses inside the action menu are not seen. Finger sliding is not filtered (86 dB measured). A motion-sensor filter is a possible later addition.
- A second with less than 50 % measured samples is not logged (§3.5), so rapid pressing can leave gaps.

## 4. Mic state machine (`mic_ctl`)

```
            app start / window appear
                     │
                     ▼
              ┌─────────────┐  Ok              ┌──────────┐
   ┌────────► │  STARTING   │ ───────────────► │ RUNNING  │
   │          └─────────────┘                  └──────────┘
   │            │ErrNotForeground               │ stopped(FocusLost | Interrupted)
   │            ▼                               ▼
   │     ┌──────────────┐                ┌──────────────┐
   │     │ WAIT_FOCUS   │ ◄──────────────│   PAUSED     │ (shows last values, "Paused")
   │     └──────────────┘                └──────────────┘
   │            │ did_focus(true)               │ did_focus(true)
   └────────────┴───────────────────────────────┘
                     │ ErrPermissionDenied / stopped(PermissionRevoked)
                     │ ErrBusy / ErrUnavailable / ErrNoMemory / others
                     ▼
              ┌─────────────┐   SELECT or did_focus(true) → STARTING
              │ ERROR(kind) │   (Unavailable: no retry)
              └─────────────┘
```

- Focus: `app_focus_service_subscribe_handlers((AppFocusHandlers){ .did_focus = on_did_focus })`. The `stopped` handler **only records state**, because it cannot restart while the app has no focus (00, D5).
- On a pause or stop, the partial second is closed under the coverage rule and the DataLogging session stays open.
- On app exit: `mic_capture_stop()` (this does not trigger `stopped`), close the last second, then `data_logging_finish()`.
- No timers: retries happen on focus regained or SELECT, never on a timer.

## 5. UI (`meter_ui`)

### 5.1 Layout: emery, 200×228 assumed, everything from `layer_get_unobstructed_bounds`

```
┌──────────────────────────────┐ y
│ Noise                 15:28  │ 0–22   GOTHIC_18_BOLD, clock (minute tick service)
│                              │
│  72 dB                       │ 26–76  LECO_42_NUMBERS + GOTHIC_24_BOLD "dB"
│                              │
│ ▮▮▮▮▮▮▮▮▮▮▯▯┃▯▯▯▯▯▯          │ 84–102 18 segments × 5 dB (30–120). Lit = level,
│ 30        80         120     │ 104–118   taller white bar = peak, small tick = threshold
│ ╭──────────────────────────╮ │
│ │ ✓ OK                     │ │ 124–178 card: green OK / yellow ⚠ Loud
│ │ uncalibrated · ≈ dB      │ │        2nd line: "uncalibrated" or "Paused"
│ ╰──────────────────────────╯ │
│ ▣ │ Peak 87 dB               │ bottom: mic accessory strip (~160×38) beside the
└──────────────────────────────┘        system "Listening" square
```

- **Listening indicator:** for its first 3 s it is a full-width bar, which shrinks the unobstructed area. The layout reflows through `unobstructed_area_service_subscribe(...)` (`change` / `did_change` → `layer_mark_dirty`). Afterwards, `layer_get_mic_accessory_bounds()` returns the strip beside the square, and the **Peak** readout is drawn there. When it returns `false` (mic not running, or a round display), Peak is drawn as a line below the card instead.
- **Colours (64-colour):** background black, text white. OK = `GColorGreen` card with black text. Loud = `GColorYellow` card with black text. Unlit segments = `GColorDarkGray`. Lit segments take the card colour. Peak bar = white.
- **OK/Loud** uses the smoothed level against the threshold, with 1 dB hysteresis to stop flicker at the boundary.
- **Icons** (✓ and ⚠) are drawn with `graphics_*` primitives, so no bitmap resources are needed.
- **Redraws** happen only when a displayed integer changes (shown dB, peak, lit segment count or state). In a steady room, the screen is redrawn rarely.
- The number is shown as a whole dB, like Apple. The 0.1 dB resolution is used only for logging.

### 5.2 Error view (same window, card replaced)

| Condition | Title | Body | Retry |
|---|---|---|---|
| `ErrPermissionDenied`, `PermissionRevoked` | Mic not allowed | Allow microphone for Noise in the Pebble phone app. | SELECT / focus |
| `ErrBusy`, `Interrupted` (when not restartable) | Mic busy | Another feature is using the microphone. | SELECT / focus |
| `ErrUnavailable` | No microphone | This watch can't capture audio. | none |
| `ErrNoMemory` | Out of memory | Close and reopen the app. | SELECT |
| `ErrNotForeground` | (none, shown as "Starting…") | | auto on focus |
| `ErrWatchface`, `ErrInvalidArgs` | Internal error + code | | none (bug) |

### 5.3 Buttons
Navigation model as in [08-roadmap.md](08-roadmap.md) §1:

| Button | Main meter | Error view |
|---|---|---|
| UP | backlight on for 10 s (pressing again restarts it) | same |
| DOWN | push Mini history window | (none) |
| SELECT | open Action menu | retry mic start |
| SELECT long | reset peak (shortcut) | (none) |
| BACK | exit | exit |

Sub-windows are pushed on the app's window stack. The app keeps focus, so the mic keeps running and the logging and alert continue (❓ verify on the emulator that pushing a window does not trigger `stopped`). On every window the system Listening indicator stays visible, and each window lays out from its unobstructed bounds.

### 5.4 Info window (action menu > Info)
A `ScrollLayer` with a `TextLayer`. UP/DOWN scroll, BACK returns. Content:
- What the number means: rough examples (30 whisper · 60 conversation · 80 busy traffic · 100 concert · 120 threshold of pain).
- OK / Loud: "Loud" means at or above your threshold (currently N dB).
- NIOSH safe daily time: 85 → 8 h · 88 → 4 h · 91 → 2 h · 94 → 1 h · 97 → 30 min · 100 → 15 min.
- Accuracy: "Approximate. Not A-weighted. Calibrated: yes/no (offset +X dB)."
- Privacy: "No audio is recorded or stored."
- Version, directly under the "About Noise" title: `x.y.z build n (commit)`, filled in by `wscript` (see RELEASING.md).

### 5.5 Mini history window (DOWN)
- Graph of 1-s levels from `history` (ring of 300 values = 5 min (10 min until 2026-12-16), 0.6 KB, stored as dBFS×10 so the offset is applied when drawing).
- Range **5 min** (default; each pixel column shows min–max of about 2 s) or **1 min**. DOWN toggles between them (SELECT until 2026-12-16). Y-axis 30–120 dB, dashed threshold line, colour above the threshold = Loud colour.
- Header: range plus Leq and max over the shown range. Gaps (mic paused) are drawn as gaps.
- Redrawn when a new second arrives, at most 1 Hz and only while the window is visible.

### 5.6 Action menu (SELECT)
Pebble `ActionMenu` (SDK built-in). Items:
1. **Reset peak**
2. **Vibration alert: On/Off** (the label shows the current state, and selecting it toggles)
3. **Threshold ▸** with level 2 choices **80 dB · 85 dB · Custom…** (current one marked). Custom pushes `threshold_window`.

4. **Info** opens the Info window (§5.4; moved here from UP on 2026-12-16)

New items will be added here later (roadmap R10, R19, …).

### 5.7 Threshold window (custom)
Large number, UP/DOWN ±1 dB (range 30–130), SELECT saves, BACK cancels. Saving goes through `settings_apply` and is queued for the phone (§6).

### 5.8 Vibration alert (`alert`)
- Input: every emitted 1-s value (power domain). `history` keeps a 180-s ring of per-second mean power and a running sum, so there is no dB→power conversion and no libm.
- Rolling 3-min level = 10·log10(sum / present seconds) + offset. It is valid only if at least 150 of the 180 seconds are present, so pauses do not give false alerts.
- **Fire** when the alert is enabled, the rolling level is at or above the threshold, and the alert is armed: `vibes_double_pulse()`, and the status card second line shows "Loud for 3 min".
- **Re-arm** when the rolling level drops below threshold − 3 dB. This means one alert per loud episode, with no nagging.
- Default: **on**, 3 min, like Apple. Only works while the app is open (mic API limit). The Info screen says so.

## 6. Settings and uplink

### 6.1 `settings`
- Load at start: `persist_exists` / `persist_read_int` for keys 1, 2 and 4 (protocol §4). Defaults are threshold 800, offset 1200 (uncalibrated) and alert on.
- `settings_apply(threshold?, offset?, alert?, origin)`: check the range, then persist, then notify the UI. If `origin == WATCH`, mark the setting "dirty for phone".
- Dirty settings are sent by `uplink` when the outbox is free and the phone is connected. `connection_service_subscribe` triggers a send on reconnect, which is event-driven with no timer.

### 6.2 `uplink`
- `app_message_register_*` first, then `app_message_open(64, 64)`. Small buffers keep the app heap free (the maximum is not needed).
- **Per emitted second:**
  1. `data_logging_log(session, &item, 1)`. On `BUSY`/`FULL`/other, increment a counter and drop the item. Debug builds log it with `APP_LOG`.
  2. If `connection_service_peek_pebble_app_connection()` and `!in_flight`: `outbox_begin` → `dict_write_int16 ×2 + dict_write_uint32` → `outbox_send`. Set `in_flight`, which is cleared in `outbox_sent` / `outbox_failed`. Failures are ignored quietly.
- **Inbox:** `dict_find` for `MESSAGE_KEY_THRESHOLD_X10` / `MESSAGE_KEY_CAL_OFFSET_X10` / `MESSAGE_KEY_ALERT_ENABLED`, then `settings_apply(..., PHONE)`.
- **Settings out:** a separate message with only the dirty setting keys. It takes priority over the live value of that second. Clear dirty only in `outbox_sent`.
- Starting the watch app from the phone, or sending the phone a "hello", is not needed in Phase 1.

## 7. Battery

- No recurring `app_timer`; the only timer is the one-shot that ends the UP backlight after 10 s. Everything is driven by events: mic frames (which run anyway), a minute tick for the clock, button presses, focus changes and the unobstructed area.
- Redraw only when shown values change, at most 2 Hz.
- AppMessage only while connected, one per second, with no retries.
- The backlight is forced on only by UP, for 10 s at a time, and released on exit.
- The open question is the mic itself (continuous capture). Measure drain on a real watch (05).

## 8. Known limits
- The DataLogging spool is about 640 KB shared. At 21.6 KB per hour of measuring, it holds a long session, but if the phone stays away for many hours of measuring, our oldest data is overwritten (firmware behaviour).
- Levels are relative until calibrated against a reference meter. The mic frequency response is unknown. Values are Z-weighted.
- Measuring happens only while the app is open in the foreground (API limit). There is no background monitoring like Apple's. Short periodic samples may be possible: see [10](10-watch-background.md).
- The emulator mic input level does not tell us anything about the real mic sensitivity.

## 9. package.json essentials (design, not code)
- `name: "noise_pt2"` (project name), `displayName: "Noise"` (shown in the watch launcher). The app is identified by its UUID, not its name.
- `targetPlatforms: ["emery"]`, `sdkVersion: "3"`, watchapp (not a watchface).
- `usesPermissions: ["WatchMicrophone"]`. Do not set `manifestVersion` to 1.
- `messageKeys`: object form with the fixed IDs from protocol §2.
- `companionApp.android.apps[].package`: `io.github.nanne118.noise_android`. Needed in Phase 3, but added now.
- A UUID is generated once and shared with Android (protocol).
