# 09: Phase 2 in small steps (Android app)

Started 2026-12-16. The full Phase 2 scope is in [06](06-android-app-outline.md). It is built in small steps, each usable on its own, with a review after each.

| Step | What | Status |
|---|---|---|
| 1 | **Live meter**: one screen, measures only while open | Done. Confirmed on the phone 2026-12-16 (build 13): quiet room, speech and typing stay OK, clapping shows Loud, measuring resumes after switching apps |
| 2 | Measure in the background: foreground service with a notification and a Stop button | Next |
| 3 | Store 1-second levels (Room) and show a history graph | |
| 4 | Daily noise dose (NIOSH) and the 3-minute alert | |
| 5 | Settings: custom limit, calibration offset | |

## Step 1 design
- `Microphone`: 48 kHz mono, 20 ms blocks. Uses `UNPROCESSED` when the phone offers it, otherwise `VOICE_RECOGNITION`.
- `AWeighting`: three biquads, bilinear transform, 0 dB at 1 kHz. Unit-tested against the IEC 61672 class 1 tolerances from 31.5 Hz to 16 kHz. That covers the filter only, not the phone's microphone.
- `LevelMeter`: same behaviour as the watch (0.5 s averaging of power, first 0.5 s after start ignored, plain average while warming up, 2 updates per second).
- Level offset: nominal sensitivity from Android's compatibility definition (130 dB for unprocessed, 112.35 dB for voice recognition). Real phones differ by several dB, so the screen says "approximate".
- Screen: level, bar with peak and limit, OK / Loud card (1 dB hysteresis), reset peak, limit 80 / 85. Only the limit is stored.
- No internet permission. Audio is never stored or sent.
- Build tools and library versions are the same as in DAGR.
