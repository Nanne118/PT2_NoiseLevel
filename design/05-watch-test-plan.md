# 05: Watch test plan (Phase 1)

## 1. Host unit tests (`watch/test/`, plain gcc, no SDK)
For `level_calc.c`:

| Test | Expectation |
|---|---|
| All-zero frame | −100.0 dBFS (floor) |
| Full-scale sine (±32767) | −3.0 ± 0.1 dBFS |
| Sine at −20 dBFS and −60 dBFS | within ±0.1 dB |
| Integer log vs `log10` over 1…2³⁸ | max error < 0.05 dB |
| 1 s Leq, half second at −20 dBFS and half silent | −23.0 dBFS (energy average). An average of dB values would give −60, so this test catches that mistake |
| Smoothing step response | reaches 63 % of a power step after about 0.5 s (24–26 frames) |
| High-pass filter | 1 kHz passes, 100 Hz −7.8 dB, 50 Hz −19.1 dB, 20 Hz < −30 dB, DC offset reads as silence |
| Peak hold and reset | max retained; reset sets it to the current level |
| Second boundary, coverage below 50 % | second not emitted |
| Calibration offset applied on output only | changing the offset moves the output by exactly that amount |

For `history.c`:

| Test | Expectation |
|---|---|
| Ring wrap at 300 values; gaps stored as "missing" | oldest overwritten, gaps preserved |
| 180-s rolling level = energy average | matches a brute-force computation |
| Coverage below 150 of 180 s | rolling level invalid → no alert |
| Alert fire / re-arm | fires once at or above the threshold, re-arms only below threshold − 3 dB |

## 2. Emulator (automated part: `bash watch/test/emu_smoke.sh`; `pebble build`, `pebble install --emulator emery`, pebble-tool ≥ 5.1.0)

| Check | How |
|---|---|
| Builds clean for emery with no warnings (including the WatchMicrophone permission warning) | `pebble build` |
| Meter responds: quiet → loud | `pebble emu-mic` with tone, noise or file input at different levels |
| OK → Loud colour change and hysteresis | `emu-mic` around the threshold |
| Peak marker and reset (action menu + long SELECT) | `emu-mic` burst, then reset |
| UP → backlight on for 10 s; SELECT → Info scrolls; DOWN → history shows a graph, DOWN again toggles 1/5 min | buttons in the emulator |
| **Mic keeps running while a sub-window or the ActionMenu is open** (no `stopped`) | open each screen, check that logging continues in `pebble logs` |
| Action menu: alert toggle, threshold 80/85/custom persist across an app restart | restart the app, check values |
| Vibration alert fires after 3 min of loud noise, once per episode | `emu-mic` tone above the threshold for more than 3 min; vibration is visible in the emulator / logs |
| Permission denied screen, then grant and retry | `pebble emu-permission WatchMicrophone --deny`, then `--grant` and SELECT |
| Listening indicator: reflow during the 3 s bar, then accessory strip Peak | visual check and screenshots (`pebble screenshot`) |
| 1 s values appear in the log | `APP_LOG` in debug builds, `pebble logs` |
| DataLogging items written | ❓ check whether pebble-tool offers a data-logging inspect/download command. Otherwise check through logs and in Phase 3 |
| Settings inbox (threshold/offset) | ❓ needs a way to send an AppMessage to the emulator (for example a small libpebble2 script). Otherwise the defaults are tested now and the inbox in Phase 3 |
| Focus loss and restart | ❓ only if the emulator can show a notification or overlay. Otherwise on a real watch |

## 3. Real watch only

| Check | Why the emulator is not enough |
|---|---|
| Real mic sensitivity, noise floor, clipping level | The emulator feeds synthetic input |
| Agreement with a reference SLM (rough offset for the default) | Needs real acoustics |
| Permission flow in the Core Pebble phone app (pending → granted) | The phone app is not emulated |
| Notification arrives → mic stops → returns → restarts | Real focus events |
| Listening indicator exact geometry on PT2 hardware | Confirms the ~160×38 accessory strip |
| Dropped frames under load (drawing at the same time) | Real CPU timing |
| Battery drain per hour of measuring | Hardware only |
| DataLogging survives Bluetooth off for an hour, then syncs | Needs the phone link (full check in Phase 3) |

## 4. Exit criteria for Phase 1
- Host tests pass. The emulator build runs and responds to `emu-mic`. Error screens are reachable.
- Screenshots of the OK, Loud, paused and error states.
- A list of real-watch results, or of items still open.

## 5. Handling-noise test build (added 2026-12-15)
Purpose: measure what button presses and finger sliding look like, and compare levels with and without the button filter. Code: `diag.c/h`, not active in a normal build. The button filter itself is in every build since 2026-12-16 (04 §3.7); only the test build can switch it off. It logs levels and motion, never audio.

Build (from `watch/`): `NOISE_DIAG=1 pebble build && cp build/watch.pbw build/watch-diag.pbw`, then `pebble build` to restore the normal `watch.pbw`. The test build has the same UUID, so it replaces the normal app on the watch. Its title is "Noise TEST".

Record: `pebble install --phone <phone-ip> --logs build/watch-diag.pbw | tee ~/noise-handling.log`

In a quiet room, about 10 s each, with 5 s of stillness in between: silence, button presses (UP, repeated), finger sliding along the buttons, normal speech, clapping, arm movement.

- `sec ... leq` = level with the button filter, `dsec ... ref` = the same second without it. `ign` = ignored 20 ms frames.
- `ev` = per-frame detail around a spike or button event; the format is described at the top of `diag.c`.
- Button filter: ignores 100 ms before and 200 ms after each press or release (display lags 100 ms). Switch it in the action menu; it is on at every start.
- Not covered: BACK is only seen when a sub-window closes, and presses inside the action menu are not seen.
