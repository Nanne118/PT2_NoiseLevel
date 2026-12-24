# 08: Feature roadmap

The register of every feature idea, with its status. When a feature is scheduled, its design moves into the relevant design doc and this table points to it.

Status: **P1** = in Phase 1 · **P2–P4** = planned phase · **Later** = candidate, not scheduled

## 1. Watch navigation model (decided 2026-12-11)

| Button | Main meter screen | Notes |
|---|---|---|
| UP | Backlight on for 10 s | Changed 2026-12-16 (was Info) |
| DOWN | Open **Mini history** screen; there, DOWN switches 5 min / 1 min | R4 |
| SELECT | Open **Action menu** | Vibration alert, threshold options, reset peak, Info (R2). More items later |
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
| R28 | **Dose-based alerting** (noise dose, equal-energy / exchange-rate rule): replace or extend R5's fixed 3-min average so louder levels alert sooner. 86 dB tolerated for hours, 100 dB for minutes, 120 dB for seconds. See §3 | Later, strong candidate. 3-min average stays for now (decided 2026-12-11) |
| R29 | **"Allowed time left" warnings**: one-off popup + vibe when the predicted remaining time at the current level drops below 30 min, then below 15 min (rounded buckets, not a ticking clock). Only while above the threshold | Later (with R28) |
| R30 | **Exposure details screen**: session dose % (watch = event session), allowed time at the current level (rounded), standard used. Not on the main meter screen (avoid clutter). Reached via DOWN page or action menu | Later (with R17/R18/R28) |
| R31 | **Dose on both devices, different roles**: phone = all-day / daily dose; watch = *event companion* (concert etc., phone not at hand), session dose computed on the watch itself, merged into the phone's daily dose when synced. See §4 | Later (with R28) |

### Watch screens
| ID | Feature | Status |
|----|---------|--------|
| R2 | **Info** screen (action menu): what levels mean, OK/Loud, NIOSH safe-time table, "approximate" note, calibration status | **P1** |
| R4 | **Mini history** (DOWN): graph of the last 1 min / 5 min with threshold line, DOWN again toggles the range | **P1** |
| R3 | Session summary: time measured, session Leq, max, time above threshold, session dose % | Later (action menu or third DOWN page) |
| R7 | Sync status: phone connected, last sync, logging drops | Later |
| R8 | Calibration status detail | Later (basic line is in Info, P1) |
| R17 | **"Safe time left" at the current level**: NIOSH T(L) countdown, e.g. "Safe for 1 h 30 m at this level" | Later, strong candidate |
| R18 | Today's dose % from the phone, shown on the watch | Later (needs P3 link) |

### Watch behaviour
| ID | Feature | Status |
|----|---------|--------|
| R9 | Meter response Fast / Slow (125 ms / 1 s) option | Later. Default is 0.5 s since 2026-12-15 (on the real watch, Fast fluttered and Slow lagged) |
| R10 | Pause logging (meter keeps running) | Later |
| R11 | Keep backlight on | Later |
| R19 | **Event markers**: mark "now" from the action menu (e.g. concert start), logged and shown on the phone chart | Later |
| R20 | **App Glance** in the watch launcher: last level and OK/Loud | Later (API to verify) |
| R21 | Large-digits / high-contrast display mode | Later |
| R22 | Support for Pebble 2 Duo (`flint`, B/W) and Round 2 (`gabbro`, round) | Later |
| R32 | **Approximate A-weighting on the watch**: cheap integer high-pass (low-frequency cut), deliberately conservative (removes less than true A-weighting, so it reads high rather than low) | **P1**: 150 Hz 2nd-order high-pass done 2026-12-11 (04 §3.0). A closer A-weighting later, if needed |
| R33 | **Covered-watch handling** (under a sleeve): action-menu toggle "Under sleeve" adding a fixed positive correction; later maybe auto-detect from high-frequency loss. See §4 | Later |
| R37 | **Periodic samples on the watch**: the watch opens Noise by itself every few minutes, measures about 10 s and closes. Continuous measuring in the background is blocked by the firmware. Visible to the user, off by default. See [10](10-watch-background.md) | Later (study done 2026-12-25; needs a trial on the real watch) |

### Phone
| ID | Feature | Status |
|----|---------|--------|
| R36 | **Week view**: per day the range and average level, time above the limit and the safe amount used. The last 7 days come from `samples`, older days from `day_levels` (see [09](09-phase2-steps.md)) | Last 7 days built 2026-12-24, not yet tried on the real phone. Older weeks: later |
| R12 | Month / 6-month / year views (Apple Health style range bars) | Later |
| R13 | **CSV export** of the last 7 days, from Settings (see [09](09-phase2-steps.md)) | Built 2026-12-24, works on the real phone (owner, 2026-12-24). Daily summaries of older days: later |
| R14 | Weekly exposure summary notification | Later |
| R23 | **Timeline pin** on the watch with the daily exposure summary (PebbleKit 2 supports timeline pins) | Later |
| R24 | Start the watch app from the phone when phone measuring starts (`startAppOnTheWatch`) | Later |
| R25 | Home-screen widget with current level and today's dose | Later |
| R26 | **Watch ↔ phone cross-check / best-effort calibration**: when both measure at the same time and both are uncovered, compare overlapping seconds, median offset, *suggest* (not force) a watch calibration offset. Never required | Later |
| R34 | **Pocket / desk detection for the phone dose**: proximity + light sensor (+ orientation, motion) to classify *open* / *pocket or bag*; apply a cautious correction or flag the data as low-confidence. See §4 | Later (P2 candidate) |
| R35 | **Measure the battery use of background measuring**: phone unplugged, screen mostly off, 1 to 2 hours with it on and the same time with it off, then compare Noise in `dumpsys batterystats`. If it is too much, consider measuring part of every minute (misses sound) | Later (owner, 2026-12-19) |
| R27 | Dutch translation (watch + phone) | Later |

## 3. Notes on dose-based alerting (R28–R30), 2026-12-11

**Concept.** Noise *dose* (also: time-weighted average, TWA; daily exposure level L_EX,8h). Allowed time halves for every *exchange rate* step above a *criterion level*:

`T(L) = T_c / 2^((L − L_c) / q)` · dose = Σ Δt / T(L) · 100 % = full daily allowance.

| Standard | L_c / T_c | q (exchange rate) | Notes |
|---|---|---|---|
| NIOSH REL (used in this project) | 85 dBA / 8 h | 3 dB | 88 → 4 h, 91 → 2 h, 94 → 1 h, 97 → 30 min, 100 → 15 min, 103 → 7.5 min, 106 → ~4 min, 115 → ~28 s, 120 → ~9 s |
| OSHA PEL (US legal limit) | 90 dBA / 8 h | 5 dB | More lenient; widely criticised |
| EU Directive 2003/10/EC | action 80 / 85, limit 87 dB(A) L_EX,8h | 3 dB | Workplace |
| WHO / ITU-T H.870 safe listening | 80 dBA / 40 h per **week** | 3 dB | Weekly budget; Apple's Noise/Health uses a WHO-style budget |

**Design ideas.**
- Remaining time at the current level: `T_left = (1 − dose) × T(L_now)`; use a short rolling Leq (e.g. 1 min) for L_now so it doesn't jump. Round into buckets (> 2 h, 1 h, 30 min, 15 min, 5 min, < 1 min).
- Popups (R29) fire once per bucket crossing with hysteresis, only when L_now ≥ threshold, so 86 dB in a quiet day never nags.
- The user threshold could become the criterion level L_c (e.g. 80 dB → 25 h at 80, 8 h at 85 with q = 3) — one setting drives both "Loud" and the dose.
- A-weighting: the watch level is currently unweighted, so watch dose over-reads low-frequency noise (traffic, HVAC). Add a simple A-weighting IIR on the watch, or count only phone/calibrated data, before showing dose numbers.
- Coverage: the watch app only measures in the foreground, so a watch-only daily dose is a lower bound. The phone (P2/P3) is the natural owner of the daily dose; the watch shows it (R18).
- Wording: "allowed" / "recommended limit", not a medical claim; name the standard in the details screen.

## 4. Dose in practice: devices, covering, filters (2026-12-11)

**Aim: informative and risk-aware, not lab-accurate.** When unsure, err on the side of reading *high* (over-warning beats under-warning), and label numbers "approximate".

**Roles (R31).**
- *Phone*: background all-day measuring, daily / weekly dose, history. Will spend long periods in a pocket, bag or on a desk.
- *Watch*: event companion. Opened at a concert, festival, club, workshop. Session dose and "allowed time left" are computed on the watch so they work without the phone nearby; synced seconds are added to the daily dose later (phone deduplicates overlapping seconds, preferring the uncovered/more reliable source).

**Covering.** Fabric (pocket, sleeve, bag) mainly damps high frequencies, so a covered mic reads low, typically a few dB and more for thick layers or bags. To verify by measurement on both devices (same source, covered vs uncovered).
- *Phone (R34)*: Android proximity sensor "near" + low ambient light ≈ in pocket / bag; face-down on a desk = proximity near but light partially present. Options: add a cautious fixed correction (e.g. +3 dB, to tune), or keep the raw value and mark the seconds low-confidence in history. Start with marking + a small correction.
- *Watch (R33)*: Pebble has no proximity sensor; ambient-light access on `emery` to verify. First step is a manual "Under sleeve" toggle in the action menu with a fixed correction. Possible later: detect covering from the spectrum (high/low band energy ratio) on the watch.

**Filters (R32).** Full A-weighting is not needed. A first-order or second-order high-pass around 100–200 Hz removes most of the A-weighting's low-frequency cut at low CPU cost. It intentionally removes less than true A-weighting below that, so levels err high. Phone does proper A-weighting (06), which is cheap there.

**Cross-check (R26).** Opportunistic: when phone and watch both log the same seconds, both "open"/uncovered, and level is steady and above ~60 dB, compute the median difference over a few minutes and *offer* it as the watch calibration offset. Best effort, never blocking.
