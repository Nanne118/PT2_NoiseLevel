# 01: Requirements

## 1. Product summary

The app is a sound level meter for the wrist. It shows the current noise level at a glance, says whether the level is "OK" or "Loud", and keeps a history on the phone. An Android companion adds a phone-mic meter with A-weighting, history charts, thresholds, alerts and a daily noise dose.

## 2. What we take from the Apple Watch Noise app (input_docs)

From the screenshots and support pages:

| Apple element | Our equivalent |
|---|---|
| Large level number + "dB" | Large number, e.g. `72 dB` |
| Segmented horizontal bar, scale **30 – 80 – 120** dB, with a taller tick at the current level | Segmented bar meter, 30–120 dB, labels 30 / 80 / 120. The taller tick marks the **peak** (spec: peak marker) |
| Status card: green **"✓ OK"** below the threshold, yellow **"⚠ Loud"** at or above it, with a short explanation | Status line or card with the same colours and icons. The threshold defaults to 80 dB like Apple and can be set on the watch (80 / 85 / custom) or on the phone |
| Whole screen tinted green or yellow (watchOS 10+ look) | Optional background tint. Phase 1 uses a black background and a coloured card to keep the display readable |
| Threshold choices 80/85/90/95/100 dB, alert when the **3-min average** exceeds the threshold | Android settings: same preset list plus a custom value. Alert duration defaults to 3 min (Phase 2) |
| Health app: Environmental Sound Levels with H/D/W/M/6M/Y range bars, "Exposure OK" summary, average | Android History: day/week views, watch and phone lines, threshold lines, exposure/dose summary |
| "Does not record or store audio" | Same promise: only levels are computed and stored, never audio. Stated in the app and README |
| Accuracy caveats (wind, sleeves, water) | Watch values are labelled "≈ approximate, uncalibrated, not A-weighted" |

Not copied: Apple branding, the ear icon, the exact typography, or the complication (no watchface: watchfaces cannot use the mic).

## 3. Functional requirements by phase

### Phase 1: watch app (this phase)
- W1 Capture the mic continuously while the app is in the foreground. Restart automatically after a notification or other focus loss.
- W2 Compute RMS → dBFS per 20 ms frame, with a floor at −100 dBFS. Display dB = dBFS + calibration offset (default +120, labelled "uncalibrated").
- W3 Smoothed display value updated about 8×/s (exponential smoothing).
- W4 1-second Leq, computed by averaging power (not dB values), with one value per wall-clock second.
- W5 Peak hold, reset by SELECT.
- W6 UI: big number, bar meter, peak marker, OK/Loud colour change at the threshold, layout that leaves room for the Listening indicator.
- W7 Each 1 s value goes to DataLogging (tag 0xDB01). When the phone is connected, it is also sent as an AppMessage. Failures are handled quietly.
- W8 Receive THRESHOLD_X10 and CAL_OFFSET_X10 from the phone and keep them with `persist_*`.
- W9 A clear screen for every mic start error and for permission revocation.
- W11 Navigation: UP = backlight on for 10 s, DOWN = mini history (1/5 min), SELECT = action menu (reset peak, vibration alert on/off, threshold 80/85/custom, Info screen). See [08-roadmap.md](08-roadmap.md).
- W12 Vibration alert when the 3-min rolling level is at or above the threshold (default on, once per loud episode).
- W13 Threshold and alert changes made on the watch are kept and sent to the phone when connected.
- W10 Battery-aware: no polling timers. Redraws are driven by the mic callback, and only when a displayed value changes.

### Phase 2: Android, no watch link
Phone measuring service (A-weighted Leq at 48 kHz), Room storage, Live/History/Settings screens, thresholds, NIOSH dose, threshold alerts. See 06.

### Phase 3: link
PebbleKit Android 2: live view, DataLogging import, settings sync. See 06.

### Phase 4: polish
Calibration flow, nightly rollup, README, screenshots. See 06.

## 4. Non-functional requirements
- Privacy: no audio is ever stored or sent, only levels.
- Robustness: no watch data is lost across disconnects. DataLogging is the durable path and AppMessage is best-effort.
- Watch: runs on emery and builds with SDK ≥ 4.44. Other mic platforms (flint, gabbro) should build but are not a target. gabbro is round and has no accessory strip.
- Honesty: watch levels are relative until calibrated. They are not A-weighted and not suitable for compliance use.

## 5. Out of scope
Watchface or complication, background measurement on the watch (the API does not allow it; for short samples see [10](10-watch-background.md)), iOS, cloud sync, octave-band analysis.
