# Changelog: Android app

User-visible changes of the phone app. The watch app has its own [CHANGELOG.md](../CHANGELOG.md).

## Unreleased

- The graph now has three buttons: *Now* (last 5 minutes), *Day* (last 24 hours) and *Week*. Pinch for 1, 5, 15 or 30 minutes, or 1, 2, 4 or 8 hours, for example the 4 hours of a concert, and drag to go back up to 7 days. Double-tap zooms in one step. Tap to read a moment; without a tap it shows the average of what you see.
- *Week*: for each of the last 7 days the lowest, highest and average level, how long you were at or above your limit, how much of the safe amount you used, and how long the phone measured. Tap a day for its details, and tap those to open the day in the graph.
- New alert: a notification when the average of the last 3 minutes reaches your limit, once per loud period. It works while Noise measures, also in the background. On by default; switch it off in Settings.
- Settings: save the levels of the last 7 days, phone and watch, as a CSV file for a spreadsheet.

## 0.2.0 build 36 (2026-12-19)

- First version: shows the sound level around you in dBA, with a level bar, peak, and an OK / Loud card against a limit of 80 or 85 dBA.
- Shows the watch's level in a smaller, orange bar under the phone's while Noise is open on the watch, with a button to open it there.
- Three tabs at the bottom: Meter, Graph and Settings (limit, watch calibration, build number).
- Graph of phone and watch levels over the last 1, 5, 10 or 20 minutes. Touch it to read a moment in the past. What the watch measured without the phone nearby is added later.
- Basic watch calibration: change the watch's offset by 1 dB, match it to the phone, or reset it. The app shows the offset the watch confirms.
- "Match to phone" refuses when the sound was too unsteady to compare.
- Shows how much of today's safe amount of sound you have used (NIOSH guideline), how long you were above your limit, and how much safe time is left at the current level. Counts only what the phone measured.
- The peak is the highest level of the last minute.
- A limit chosen on the watch is taken over by the phone.
- Can keep measuring in the background. A notification shows the level and a Stop button, and on phones that support it also a chip in the status bar. Swiping the notification away stops it too.
- Explanations open from an info button, so the screens fit without scrolling.
- Otherwise measures only while the app is open. It keeps one level per second on the phone for 7 days and after that a small daily summary, outside cloud backups. Audio is never stored or sent.
- Levels are approximate until calibration is added.
