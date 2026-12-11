# 06: Android app outline (Phases 2–4)

This is an outline only. Each phase gets a detailed design before its code.

## 1. Stack
Project `noise_android`, applicationId `io.github.nanne118.noise_android`, launcher label "Noise". Kotlin, Jetpack Compose, Material 3, minSdk 29, latest targetSdk. Room, WorkManager, Vico charts, PebbleKit Android 2 (`io.rebble.pebblekit2:client:1.3.2`, Phase 3). Manual dependency wiring through an `AppContainer` in `Application`.

## 2. Packages
```
app/src/main/java/.../
├── audio/      MeasureService (FGS microphone), AudioMeter (AudioRecord loop), AWeighting (biquads), Leq
├── data/       Room: SampleEntity, MinuteEntity, Dao, AppDatabase; SampleRepository; SettingsRepository (DataStore)
├── exposure/   NioshDose, ThresholdMonitor (alert after N minutes above threshold)
├── watch/      PebbleListenerService, WatchSender, LiveWatchState         (Phase 3)
├── work/       RollupWorker (nightly)                                     (Phase 4)
└── ui/         live/, history/, settings/, calibration/ (Phase 4), theme/
```

## 3. Phone measuring (Phase 2)
- Foreground service with `foregroundServiceType="microphone"`. On Android 14+ it is started only from a visible activity (the user presses "Start measuring"). The persistent notification shows the current dBA and has a Stop action.
- `AudioRecord` at 48 kHz, mono, PCM16. Use `UNPROCESSED` if `AudioManager.getProperty(PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)` is true, otherwise `VOICE_RECOGNITION`. The chosen source is recorded with the calibration.
- A-weighting: IEC 61672 A-curve at 48 kHz as a cascade of 3 biquads (bilinear transform), in double precision per block. Unit-tested against the IEC table at 31.5 Hz–16 kHz (tolerance class 1 where the mic allows).
- 1 s Leq on the wall-clock second grid (same rule as the watch), stored as `(phone, ts, dBA×10 + phone cal offset)`.

## 4. Storage
- `samples(timestamp INTEGER, source TEXT CHECK IN('watch','phone'), db_x10 INTEGER)`, **UNIQUE index on (source, timestamp)**. The brief asks for an index; making it unique also gives idempotent DataLog import (00, D9).
- `samples_minute(minute_ts, source, leq_x10, max_x10, count)`. Per-minute values are energy averages, not averages of dB.
- `RollupWorker` (Phase 4): runs nightly. In one transaction it moves samples older than 7 days into `samples_minute`, then deletes them.

## 5. Exposure
- NIOSH REL: criterion 85 dBA, 8 h, 3 dB exchange rate. `T(L) = 8 h / 2^((L−85)/3)`, dose = Σ Δt / T(L), shown as %.
- Proposed: only seconds with L ≥ 80 dBA count (the usual NIOSH threshold level). Confirm in review.
- The dose uses **phone (dBA) data**. Watch data is shown but marked approximate. Whether calibrated watch data counts towards the dose is an open question for Phase 2.
- Threshold alert: a notification when the rolling Leq over N minutes (default 3, like Apple) is at or above the user threshold, with a cooldown.

## 6. Screens
1. **Live:** big watch and phone numbers (watch marked "≈ uncalibrated, not A-weighted"), OK/Loud status like the watch, and a 60 s rolling chart.
2. **History:** day/week toggle and Vico line chart with two series (watch, phone), horizontal lines at 85 dBA and the user thresholds, plus daily dose %.
3. **Settings:** thresholds, per-source calibration offset with a "calibrate against reference meter" flow (Phase 4), and logging on/off.

## 7. Watch link (Phase 3)
- `PebbleListenerService : BasePebbleListenerService`, exported, with action `io.rebble.pebblekit2.RECEIVE_DATA_FROM_WATCH`.
  - `onMessageReceived` updates `LiveWatchState` (StateFlow) and returns `Ack`.
  - `onDataLogReceived` filters tag 0xDB01, parses 6-byte LE items, `INSERT OR IGNORE`, then returns `Ack` (`Nack` if the insert fails).
- `WatchSender`: `DefaultPebbleSender().sendDataToPebble(UUID, mapOf(10 to …, 11 to …))` when settings change and when the watch app opens (`onAppOpened`).
- To check first: integer widths in `PebbleDictionaryItem`, minSdk, and Core app ≥ 1.0.7.7 on the test phone.
