# 09: Phase 2 in small steps (Android app)

Started 2026-12-16. The full Phase 2 scope is in [06](06-android-app-outline.md). It is built in small steps, each usable on its own, with a review after each.

| Step | What | Status |
|---|---|---|
| 1 | **Live meter**: one screen, measures only while open | Done. Confirmed on the phone 2026-12-16 (build 13): quiet room, speech and typing stay OK, clapping shows Loud, measuring resumes after switching apps |
| 2 | Measure in the background: foreground service with a notification and a Stop button | Built 2026-12-18, runs on the real phone. The status bar chip shows on One UI 9 (confirmed by the owner, 2026-12-19). Open: a long run with the screen off. Battery use: later (R35) |
| 3 | Store 1-second levels (Room) and show a graph of phone and watch | Both lines seen on the real phone, 2026-12-18. Open: filling in seconds measured out of range |
| 4 | Daily noise dose (NIOSH) and the 3-minute alert | Dose built 2026-12-18, under the graph. Alert built 2026-12-24. **To do (owner), before merging PR #3:** test it on the real phone with background measuring on and the screen off, at least 3 minutes above the limit. Expect one notification and no gap in the graph. In one emulator run the microphone went silent around the time the screen went off, cause unknown |
| 5 | Settings: custom limit, calibration offset | |
| 6 | **Watch link** (from Phase 3): show and store the watch's levels, open the watch app from the phone | Receiving and storing works on the real phone and watch, 2026-12-18 (build 20), also with the phone locked: one level per second. Shown next to the phone's level; "Open on the watch" works |
| 7 | **Calibration link** (basic): send an offset to the watch and get it confirmed | Round trip works on the real phone and watch, 2026-12-18 (build 20): +1, -1, reset, and asking for the current offset. "Match to phone" applied +17.4 dB, the median of stored pairs that differed by -7 to +30 dB: the link works, but such a match is not trustworthy |

## Step 1 design
- `Microphone`: 48 kHz mono, 20 ms blocks. Uses `UNPROCESSED` when the phone offers it, otherwise `VOICE_RECOGNITION`.
- `AWeighting`: three biquads, bilinear transform, 0 dB at 1 kHz. Unit-tested against the IEC 61672 class 1 tolerances from 31.5 Hz to 16 kHz. That covers the filter only, not the phone's microphone.
- `LevelMeter`: same behaviour as the watch (0.5 s averaging of power, first 0.5 s after start ignored, plain average while warming up, 2 updates per second).
- Level offset: nominal sensitivity from Android's compatibility definition (130 dB for unprocessed, 112.35 dB for voice recognition). Real phones differ by several dB, so the screen says "approximate".
- Screen: level, bar with peak and limit, OK / Loud card (1 dB hysteresis), reset peak, limit 80 / 85. Only the limit is stored.
- No internet permission. Audio is never stored or sent.
- Build tools and library versions were the same as in DAGR until step 6; PebbleKit needs newer ones.

## Steps 3 and 6 design (2026-12-18)
- `WatchListenerService` is started by the Pebble app, also when Noise is closed on the phone. It acks only after the level is stored.
- Live messages and the watch's log both go into the `samples` table; its key (source, second) drops the second copy.
- `SecondAverager` gives the phone the same wall-clock seconds as the watch, so both lines share one time axis.
- The graph has its own tab. Its ranges of 1, 5, 10 and 20 minutes were replaced on 2026-12-24, see "Graph: zoom and drag". Longer windows average the energy per bucket. Lines break where data is missing.
- The graph is a plain Compose Canvas instead of Vico (06): two lines with gaps need little code.
- The watch level is marked "dB", not "dBA": the watch cuts low tones but does not A-weight.
- The database is excluded from cloud backup, so levels do not leave the phone by themselves.
- Not done: the phone does not push its own limit to the watch. It does take over a limit chosen on the watch.

## Step 2 design: background (2026-12-18)
- `NoiseMeter` (one per app) measures while the app is on screen or `MeasureService` runs, so switching between the two leaves no gap.
- `MeasureService` is a foreground service of type microphone. Android only lets it use the microphone when it is started from the screen, so it does not come back by itself after a restart of the phone.
- It never measures unseen: the notification has a Stop button, and swiping it away stops the service.
- The notification asks to be a Live Update (Android 16+, "promoted ongoing"): a chip in the status bar with the level. Needs an ongoing notification with a title, a standard style, no custom views and a channel above "min". Samsung and the user decide whether it is shown.
- The chip works on the real phone (One UI 9, Android 17) with only the standard Android request. Other developers report that some Samsung phones need the developer option "Live notifications for all apps".
- Battery: no notification updates while the screen is off, and levels are written every 30 s instead of every second. Recording itself keeps the processor awake; measuring only part of every minute would save more but would miss sound.
- Levels older than 7 days are moved into daily summaries, at start and then every hour (owner's choice, 2026-12-19). Measuring all day adds about 86,400 rows a day. - Daily summaries (`day_levels`): seconds per whole dB, per day and source. Average, dose and time above any limit follow from it, to within the rounding. Summarising and deleting is one transaction, so every second is counted once. Recent days are not in it yet: the month and year views (R12) have to add the last 7 days from `samples`.

## Step 4 design: dose (2026-12-18)
- NIOSH as in 06: 8 h at 85 dBA, 3 dB exchange rate, from 80 dBA. The day starts at midnight, local time.
- Phone data only. The watch is not A-weighted, and one bumped second at 118 dB would use 7% of the day.
- The user's limit sets "time above your limit" (with its average level), not the dose: a high limit must not hide exposure.
- Time left = the unused part of the dose at the average level of the last minute. Rounded, and not shown below 80 dBA.

## Step 4 design: alert (2026-12-24)
- Same rules as on the watch ([04](04-watch-app-design.md) §5.8): average energy of the last 180 s, at least 150 of them measured, once per episode, ready again 3 dB below the limit. After 3 minutes without measuring it is also ready again.
- `LoudAlert` decides, once per measured second in `NoiseMeter`, so it works on screen and in the background.
- A notification in its own channel "Loud for 3 minutes" (high importance), so the user can change its sound without touching the silent one of background measuring.
- On by default, like on the watch. The phone's switch is separate from the watch's: not synced.
- The switch shows off while Android blocks the notification; switching it on asks for permission, or opens Android's settings when Android no longer asks.
- Known limit, as on the watch: a single second of 103 dBA lifts the 3-minute average to 80, so a bump against the phone can set it off.

## Week view design (R36, 2026-12-24)
- The third button in the Graph tab.
- Per day: a bar from the lowest to the highest second, the average, and the part of the safe amount used. Tapping a day shows its details instead of the card with today's safe amount; tapping those opens the day in the graph.
- Phone only, like the dose. The time measured is shown, and days with less than an hour are dimmed: a day that was barely measured must not look like a quiet one.
- The average is over the measured seconds. One bump sets the top of the bar, but hardly changes the average.
- Read from `samples` once a minute. Older weeks would come from `day_levels`; not built.

## Graph: zoom and drag (2026-12-24)
- Owner's choice, over a day strip, zooming in fixed steps, and a menu: one timeline, where *Now* (5 minutes) and *Day* (24 hours) only jump to a zoom. In between no button is lit, and the text next to them says what is shown.
- *Day* is the last 24 hours, not since midnight, so that it is never nearly empty in the morning. A day opened from *Week* does run from midnight to midnight.
- Any length turned out to be too much choice (owner, 2026-12-24). A pinch now comes to rest on 1, 5, 15 or 30 minutes, 1, 2, 4 or 8 hours, or the day. The graph follows the fingers and glides to the nearest step when they let go; the label shows that step already, with a light tick when it changes. Double-tap goes one step in.
- `GraphWindow` holds the length (1 minute to 24 hours) and the end, or none while it follows the present. Zooming keeps the moment under the fingers in place; at the right edge, or in the last 30 minutes, it keeps following. A pinch that ends within 5% of the present follows it again.
- At most 300 points: 1 per second up to 5 minutes, 1 per 5 minutes for a day. SQLite counts seconds per bucket and level, so a day is not read into memory row by row. From 30 s per point the levels are first rounded to whole dB.
- Half a window extra is read on both sides, so dragging shows data at once. While the fingers move, it keeps reading for the newest window. The dB axis glides too.
- One finger now drags, so reading a moment is a tap instead of a drag. Without a tap, windows over 20 minutes and in the past show the average of the visible part.

## CSV export design (R13, 2026-12-24)
- A button in Settings. Android's file picker asks where to save, so no storage permission is needed. The levels leave the app only this way, and the chosen place can be a cloud folder.
- Columns: `unix_time,local_time,phone_dba,watch_db`. One row per second in which at least one of the two measured, with an empty cell for the other. Seven full days are 604,800 rows, which fits in one Excel sheet; a row per source would not.
- Always comma-separated with a decimal point. Excel with Dutch settings has to import it (Data > From Text/CSV) instead of opening it with a double-click.
- Read from the database in parts of 6 hours. A file that could not be finished is deleted, if the storage app allows it.

## Step 7 design (2026-12-18)
- Goal for now: prove that data goes both ways. The calibration method itself stays simple.
- The watch reports its offset when its app opens and after every calibration message. The phone shows only that report. An AppMessage "success" means delivered, not applied.
- Reset is a separate key (`CALIBRATED` = 0), because sending the default value would still count as calibrated.
- "Match to phone" uses the median difference over at least 20 shared seconds above 60 dBA (R26). Only seconds of the last minute, measured with the current offset, count. It refuses when the difference varies by more than 2 dB (10th to 90th percentile); the bad match of 2026-12-18 had 2.5 to 17 dB. Nothing is changed without a tap.
- Limits: the phone is itself uncalibrated, and it measures dBA while the watch does not A-weight, so the difference depends on the kind of sound. To do: calibrate the phone against a reference meter first, then match with a suitable sound such as pink noise.
