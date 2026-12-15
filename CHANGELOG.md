# Changelog

User-visible changes for each GitHub release. Add entries under *Unreleased* as work lands. `scripts/release-pbw.ps1` uses them as the release notes, then moves them under a heading for the new release. Versions are `x.y.z build n`; see [RELEASING.md](RELEASING.md).

## Unreleased

- First version of the Noise app for the Pebble Time 2: live sound level, level bar, peak, and an OK / Loud card against your own limit.
- The watch vibrates once when the 3-minute average reaches your limit. You can switch this off.
- The level is averaged over 0.5 seconds, so it is readable but still reacts quickly.
- Button presses no longer trigger "Loud": sound around each press is ignored. The false spike when the app starts is ignored too.
- UP turns the backlight on for 10 seconds.
- DOWN opens a graph of the last 5 minutes. Press DOWN again to switch to 1 minute.
- SELECT opens the menu: reset peak, vibration alert, limit (80, 85 or custom) and Info.
- Info shows typical levels, safe daily times, and the installed version at the bottom.
- Known limits: levels are approximate until calibrated, rubbing the watch can still show "Loud", and measuring stops when the app closes.
