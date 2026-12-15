# 07: Phase 1 plan (watch app)

## 1. Summary
A watchapp for `emery` that measures continuously while in the foreground and shows an Apple-Noise-style meter (big dB number, segmented 30–120 bar, peak marker, OK/Loud card). It logs one energy-averaged value per second to DataLogging and sends it as an AppMessage when the phone is connected. All processing uses integers, no timers are used, and the layout makes room for the system Listening indicator.

## 2. Steps
1. **Toolchain:** install pebble-tool ≥ 5.1.0 and SDK ≥ 4.44, most likely in WSL2 (❓ check whether there is native Windows support). Run `pebble new-project` for emery to get the right `wscript` and layout.
2. **Protocol:** promote `design/03-protocol.md` to `docs/protocol.md`.
3. **`level_calc` + host tests:** pure C first, tested before any UI is built.
4. **`settings` + `uplink`:** persist, DataLogging, AppMessage out and in.
5. **`mic_ctl`:** start, the stopped handler, focus restart, error mapping.
6. **`meter_ui`:** main view, unobstructed reflow, accessory strip, error view.
7. **Emulator pass** following 05 §2, with screenshots.
8. **README skeleton** with the watch build and install steps.
9. **Stop for review.** Report the real-watch checks (05 §3).

## 3. File list (Phase 1)

```
docs/protocol.md
watch/package.json              emery, WatchMicrophone permission, fixed messageKeys, companionApp
watch/wscript                   SDK default (from pebble new-project)
watch/src/c/main.c
watch/src/c/level_calc.h / .c   pure C DSP (no pebble.h)
watch/src/c/mic_ctl.h / .c
watch/src/c/meter_ui.h / .c
watch/src/c/history.h / .c     pure C ring buffers + rolling 3-min level
watch/src/c/alert.h / .c
watch/src/c/settings.h / .c
watch/src/c/uplink.h / .c
watch/src/c/info_window.h / .c
watch/src/c/history_window.h / .c
watch/src/c/action_menu.h / .c
watch/src/c/threshold_window.h / .c
watch/test/test_history.c
watch/resources/images/menu_icon.png   own design (simple bar-meter glyph, no Apple ear)
watch/test/test_level_calc.c    host unit tests
watch/test/Makefile             gcc host build
README.md                       updated: repo layout + watch build/install
```

## 4. Doc discrepancies (details in 00)
1. **Permission needed:** `"WatchMicrophone"` in `usesPermissions`. The brief does not mention it.
2. **More start errors** than the brief lists: `ErrNotForeground`, `ErrWatchface`, `ErrInvalidArgs`, `ErrNoMemory`. The prefix is `MicCaptureStartErr…`. Stop reasons also include `Interrupted` and `PermissionRevoked`.
3. **Restart from `did_focus`**, not from inside the `stopped` handler.
4. **Message key IDs must be fixed by hand** in `package.json` so that Android can match them.
5. **SDK version:** the guide says 4.44 (matching the brief), the reference page says 4.9+. Following the guide.
6. **PebbleKit Android 2:** works with the Core Pebble app ≥ 1.0.7.7 ✅. Acking is done by the callback's **return value**. DataLog batches may be **resent**, so storage must be unique on (source, ts). Int widths and minSdk are not confirmed.
7. **DataLogging spool:** about 640 KB shared by all apps, and the oldest data is overwritten when full.
8. **Exposure standard:** the Apple reference uses WHO-like limits (85 dB about 1 h 45 min). The brief's NIOSH allows 8 h at 85 dBA. Keeping NIOSH.

## 5. Decisions (review of 2026-12-11)
| # | Question | Decision |
|---|----------|----------|
| 1 | Repo layout | **Option A:** repo root holds `watch/`, `android/`, `docs/`, `design/` |
| 2 | Default watch threshold | **80 dB**. Selecting 80 / 85 / custom is in Phase 1 on the watch (R1) |
| 3 | Buttons | **UP = backlight 10 s (was Info until 2026-12-16; Info is now in the action menu), DOWN = Mini history, SELECT = Action menu** (reset peak, vibration alert, threshold 80/85/custom). Long SELECT = reset peak. All other ideas are in 08 |
| 4 | Peak definition | **Max of the smoothed level** (Lmax; 0.5 s smoothing since 2026-12-15) |
| 5 | Names | Watch project `noise_pt2`, launcher name "Noise". Android project `noise_android`, applicationId `io.github.nanne118.noise_android`, launcher name "Noise" |
| 6 | Test hardware | Pebble Time 2 (`emery`), firmware 4.44.4 ✅, Core Pebble Android app 2.1.1.3 ✅ |

## 6. Scope change
Decision 3 adds R1 (watch), R2, R4 and R5 to Phase 1: four windows, `history`, `alert`, and two new bidirectional protocol keys. This is about +40 % watch code. The DSP and logging core is unchanged.

## 7. Still open
Nothing is blocking. Ready to start coding Phase 1 when approved.

## 8. Phase 1 status (2026-12-11, end of session)
Code is in `watch/` and builds with SDK 4.44 for emery (no compiler warnings, 21 KB RAM of 128 KB). Host unit tests: 53 checks pass.

Verified on the emery emulator:
- Levels correct: tone at 25 % → 105 dB, 5 % → 91.0 dB (expected 104.9 / 91.0); silence → 20 dB floor.
- OK/Loud card, bar, peak marker, threshold tick, Peak in the mic accessory strip.
- UP Info, DOWN history (10 min / 1 min), SELECT action menu, Limit 80/85/custom, long-press reset peak.
- Mic keeps running while sub-windows and the action menu are open.
- Phone → watch settings (keys 10/11/12) applied and persisted; out-of-range offset ignored; "Uncalibrated" label disappears.
- Permission revoked → "Mic not allowed" screen; grant + SELECT → running again.
- Vibration alert fires once when the 3-min average reaches the limit.
- DataLogging session created with tag 0xDB01, byte array, 6-byte items.

Not verified / open:
- DataLogging content: `pebble data-logging download` reports "no data" on the emulator, so the bytes are verified in Phase 3 with the phone receiver. (`data-logging list` also crashes in pebble-tool 5.3.0 on a UUID format bug.)
- Focus loss by a notification: no way to trigger it in the emulator. Test on the real watch.
- Info screen: now clipped to the area above the Listening strip and resized when the window appears. The first page is correct on the emulator; on later pages the emulator still drew text in the strip even though the layer frames are right (logged). Check on the real watch.
- Alert semantics: it fires when the 3-min **energy average** reaches the limit, which can be after ~30–40 s of very loud sound. Card text changed to "3-min average over limit". Decide whether you want "continuously loud for 3 min" instead.
- Real-watch checks from 05 §3 (sensitivity, permission flow in the Core app, battery, real notifications).
- `companionApp.url` in package.json points at github.com/Nanne118/PT2_NoiseLevel. Change it if that is not the public repo URL.

### Follow-up (2026-12-12, branch phase1-watch)
- Memory: heap stays constant (1428 B) over 5 rounds of opening and closing every screen and changing the limit, so nothing grows during use. The 952 B the firmware reports as "still allocated" at exit are SDK allocations (AppMessage buffers about 536 B, which have no free call, plus window and service bookkeeping). They are reclaimed when the app exits and do not grow.
- `watch/test/emu_smoke.sh`: repeatable emulator test. It covers tone levels (25 % → 104.9 dB, 5 % → 91.0 dB), the calibration offset from the phone, an out-of-range offset being ignored, and permission deny → grant → retry. It also saves screenshots of every screen to `watch/test/out/`. Result: 5/5 pass.
