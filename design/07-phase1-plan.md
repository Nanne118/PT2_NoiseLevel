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
| 3 | Buttons | **UP = Info, DOWN = Mini history, SELECT = Action menu** (reset peak, vibration alert, threshold 80/85/custom). Long SELECT = reset peak. All other ideas are in 08 |
| 4 | Peak definition | **Max of the Fast-smoothed level** (Lmax) |
| 5 | Names | Watch project `noise_pt2`, launcher name "Noise". Android project `noise_android`, applicationId `io.github.nanne118.noise_android`, launcher name "Noise" |
| 6 | Test hardware | Pebble Time 2 (`emery`), firmware 4.44.4 ✅, Core Pebble Android app 2.1.1.3 ✅ |

## 6. Scope change
Decision 3 adds R1 (watch), R2, R4 and R5 to Phase 1: four windows, `history`, `alert`, and two new bidirectional protocol keys. This is about +40 % watch code. The DSP and logging core is unchanged.

## 7. Still open
Nothing is blocking. Ready to start coding Phase 1 when approved.
