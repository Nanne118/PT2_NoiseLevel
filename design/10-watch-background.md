# 10: Measuring in the background on the watch

Checked 2026-12-25 against the headers of SDK 4.44 (`emery`) and the PebbleOS source (`main`, commit `3f314b7`). Nothing here has been built or tried on a watch.

Status: idea for later, R37 in the [roadmap](08-roadmap.md).

## 1. Conclusion

- **Continuous measuring behind the watchface or another app: not possible.** The firmware blocks it, so no change in our app can get around it.
- **A short sample every few minutes: looks possible.** The watch can open the app by itself, measure for some seconds and close it again. The user sees this happen.
- **All-day measuring already exists on the phone** (background service, see [09](09-phase2-steps.md)). That stays the main source for the daily dose.

## 2. Why continuous is not possible

| Route | Result |
|---|---|
| Background worker (`worker_src/`) | `pebble_worker.h` has no microphone functions. The firmware also refuses any caller that is not the app task (`mic_manager_check_app`) |
| Start in the app, then leave it | The capture stops when the app exits |
| Keep measuring under a notification | The capture stops as soon as the app loses focus (`MicCaptureStopReasonFocusLost`). Our app starts again when the focus returns |
| Build it into a watchface | Refused: `MicCaptureStartErrWatchface` |
| Stream the microphone to the phone (`mic_stream_to_phone_start`) | Same foreground rule |

The firmware documentation states the rule as well: "Only foreground watchapps may capture. Watchfaces and workers are rejected." ([local-microphone.md](https://github.com/coredevices/PebbleOS/blob/3f314b7/docs/reference/local-microphone.md))

What does work today: leave Noise open. It measures for as long as it is in front.

## 3. What could work: periodic samples

Something opens the app, it measures briefly, saves the result and closes. An app opened this way is a normal foreground app, so the microphone rule is met.

| | A. Wakeup | B. Background worker |
|---|---|---|
| Opens the app with | `wakeup_schedule()`, set again on every run | `worker_launch_app()` from a timer in the worker |
| The app recognises it by | `APP_LAUNCH_WAKEUP` | `APP_LAUNCH_WORKER` |
| Limits | At most 8 planned per app, at least 1 minute apart | Only one app's worker runs at a time. If another app has one, the user is asked to switch |
| Extra | Nothing runs in between | Can skip samples, for example during sleep or with a low battery |

**Suggested first try: A**, 10 seconds every 5 minutes. It is the simplest, and leaves the worker free for other apps.

One run:
1. Opened with `APP_LAUNCH_WAKEUP`: plan the next wakeups first, so that a crash does not end the series. Keep several planned ahead (at most 8): the firmware deletes a wakeup that passes while the watch is off, so with only one planned the series would stop until Noise is opened by hand. Eight at 5 minutes cover 40 minutes; after a longer time off, for example an overnight charge with the watch switched off, that still happens.
2. Show a small "Sampling" screen. Ignore the first 0.5 s, as now (04 §3).
3. Measure about 10 s and log it to the phone with DataLogging.
4. Set `exit_reason_set(APP_EXIT_ACTION_PERFORMED_SUCCESSFULLY)`, meant for returning to the watchface, and close.

If the user presses a button during a sample, the app stays open as usual.

If Noise is already open when a wakeup comes, the firmware does not start it again but calls the handler from `wakeup_service_subscribe()`. The app then only plans the next wakeup and must not close itself.

## 4. Drawbacks

- **It is visible.** The app and the system's "Listening" banner replace the watchface during every sample. The banner cannot be hidden.
- **It interrupts.** The firmware opens the app even when another app is in use, and that app is closed. An app cannot check this beforehand.
- **It misses sound.** 10 s every 5 minutes is about 3% of the time. That gives an impression of the day, but short loud moments are missed.
- **The 3-minute alert does not work on samples.** It needs at least 150 measured seconds out of 180. A loud sample could instead make the app stay open and keep measuring.
- **Samples must be marked as samples**, so the phone does not show them as continuous measuring or count them as such in the dose.
- **Battery use is unknown**: 288 app starts and 48 minutes of microphone per day.

It should therefore be off by default, with a choice of interval and quiet hours at night.

## 5. To find out on the real watch

1. Does the watch return to the watchface after each sample, and does the backlight stay off?
2. How disturbing is a sample every 5 minutes in daily use?
3. Battery use over a day with and without samples.
4. What happens when a sample falls during a notification, an alarm or a timer?

## 6. Alternative: ask for it in the firmware

PebbleOS is open source. A feature request could ask for a sound level instead of raw audio: the firmware measures and gives a worker only a number per second. That avoids the privacy problem of an app listening unseen. No such request turned up in a quick search on 2026-12-25. Whether it would be accepted is unknown.
