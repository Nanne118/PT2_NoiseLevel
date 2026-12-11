# 08: Feature roadmap

The register of every feature idea, with its status. When a feature is scheduled, its design moves into the relevant design doc and this table points to it.

Status: **P1** = in Phase 1 · **P2–P4** = planned phase · **Later** = candidate, not scheduled

## 1. Watch navigation model (decided 2026-12-11)

| Button | Main meter screen | Notes |
|---|---|---|
| UP | Open **Info** screen | R2 |
| DOWN | Open **Mini history** screen | R4 |
| SELECT | Open **Action menu** | Vibration alert, threshold options, reset peak. More items later |
| SELECT (long) | Reset peak (shortcut) | Added by Claude, not yet confirmed. Peak reset is also in the action menu |
| BACK | Exit app / close sub-screen | |

Sub-screens are windows inside the app, so the app keeps focus and the mic keeps measuring (to verify on the emulator, 05).

## 2. Feature register

### Settings and alerts
| ID | Feature | Status |
|----|---------|--------|
| R1 | Threshold selection **80 / 85 / custom**, on watch (action menu) and phone (Settings), kept in sync | **P1** (watch) · P2 (phone) · P3 (sync) |
| R5 | **Vibration alert** on the watch when the 3-min rolling level is at or above the threshold. Toggle in the action menu | **P1** |
| R15 | Configurable alert duration (1 / 3 / 5 / 10 min) | Later |
| R16 | Vibration pattern choice (short, double, long) | Later |

### Watch screens
| ID | Feature | Status |
|----|---------|--------|
| R2 | **Info** screen (UP): what levels mean, OK/Loud, NIOSH safe-time table, "approximate" note, calibration status | **P1** |
| R4 | **Mini history** (DOWN): graph of the last 1 min / 10 min with threshold line, SELECT toggles the range | **P1** |
| R3 | Session summary: time measured, session Leq, max, time above threshold, session dose % | Later (action menu or third DOWN page) |
| R7 | Sync status: phone connected, last sync, logging drops | Later |
| R8 | Calibration status detail | Later (basic line is in Info, P1) |
| R17 | **"Safe time left" at the current level**: NIOSH T(L) countdown, e.g. "Safe for 1 h 30 m at this level" | Later, strong candidate |
| R18 | Today's dose % from the phone, shown on the watch | Later (needs P3 link) |

### Watch behaviour
| ID | Feature | Status |
|----|---------|--------|
| R9 | Meter response Fast / Slow (125 ms / 1 s) | Later |
| R10 | Pause logging (meter keeps running) | Later |
| R11 | Keep backlight on | Later |
| R19 | **Event markers**: mark "now" from the action menu (e.g. concert start), logged and shown on the phone chart | Later |
| R20 | **App Glance** in the watch launcher: last level and OK/Loud | Later (API to verify) |
| R21 | Large-digits / high-contrast display mode | Later |
| R22 | Support for Pebble 2 Duo (`flint`, B/W) and Round 2 (`gabbro`, round) | Later |

### Phone
| ID | Feature | Status |
|----|---------|--------|
| R12 | Month / 6-month / year views (Apple Health style range bars) | Later |
| R13 | CSV export of samples | Later |
| R14 | Weekly exposure summary notification | Later |
| R23 | **Timeline pin** on the watch with the daily exposure summary (PebbleKit 2 supports timeline pins) | Later |
| R24 | Start the watch app from the phone when phone measuring starts (`startAppOnTheWatch`) | Later |
| R25 | Home-screen widget with current level and today's dose | Later |
| R26 | Watch-vs-phone drift check: compare overlapping seconds and suggest a recalibration | Later |
| R27 | Dutch translation (watch + phone) | Later |
