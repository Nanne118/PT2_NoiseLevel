# 02: Architecture

## 1. System overview

```
┌──────────────────────── Pebble Time 2 (emery) ────────────────────────┐
│                                                                       │
│  Mic (16 kHz int16, 20 ms frames)                                     │
│        │ mic_capture data callback                                    │
│        ▼                                                              │
│  ┌────────────┐   frame power   ┌───────────────┐  every ~120 ms      │
│  │ level_calc │ ──────────────► │ smoother/peak │ ───────► meter_ui   │
│  │ (int math) │                 └───────────────┘                     │
│  │            │   per second    ┌───────────────┐                     │
│  │            │ ──────────────► │  second_agg   │ ──┬──► DataLogging ─┼──┐ durable
│  └────────────┘   (Leq 1 s)     └───────────────┘   ├──► AppMessage ──┼──┤ best-effort
│                                         │           │    (live + dirty│  │
│                                         ▼           │     settings)   │  │
│                    ┌─────────────────────────────┐  │                 │  │
│                    │ history (5 min, 3-min roll) │──┼──► alert → vibe │  │
│                    └─────────────────────────────┘  │                 │  │
│  UP Light · DOWN History · SELECT Action menu ──────┼──► settings     │  │
│                                    (threshold / alert)  (persist_*)   │  │
│  settings (persist_*) ◄──────── AppMessage inbox ◄────────────────────┼──┤
└───────────────────────────────────────────────────────────────────────┘  │
                                                                           │ BLE via
                                                       Core "Pebble" app ◄─┘ (≥ 1.0.7.7)
                                                              │
┌──────────────────────────── Android phone ──────────────────┼─────────┐
│  PebbleListenerService (PebbleKit Android 2)  ◄─────────────┘         │
│     onMessageReceived → WatchLink (state) + samples                   │
│     onDataLogReceived → SampleRepository.insertWatch (idempotent)     │
│                                                                       │
│  MeasureService (FGS type=microphone)                                 │
│     AudioRecord 48 kHz → A-weighting biquads → 1 s Leq → repository   │
│                                                                       │
│  Room: samples, samples_minute     WorkManager: nightly rollup        │
│  ViewModels → Compose screens: Live · History · Settings              │
│  Settings ⇄ DefaultPebbleSender: THRESHOLD_X10, CAL_OFFSET_X10,       │
│            ALERT_ENABLED (threshold + alert also come from the watch) │
└───────────────────────────────────────────────────────────────────────┘
```

## 2. Key decisions

| Decision | Choice | Reason |
|---|---|---|
| Durable vs live path | DataLogging is the record. AppMessage is only for the live display | DataLogging buffers across disconnects. AppMessage drops quietly when busy. Without two paths, every outbox failure would need its own retry |
| Timestamps | Watch stamps every 1 s value with `time()` (UTC unix seconds) at the wall-clock second boundary | Gives unique, idempotent keys on the phone. Phone and watch data line up on the same second grid |
| Phone dedupe | `UNIQUE(source, timestamp)` with `INSERT OR IGNORE` | PebbleKit 2 can resend DataLog batches. A value arriving by both AppMessage and DataLog is stored once. Since 2026-12-18 the AppMessage copy is stored too, so the watch line in the graph is live; the log later fills the gaps |
| Watch DSP | Integer and fixed-point only, no libm | Uses little CPU and battery, and avoids the libm availability question |
| Watch weighting | Z above 150 Hz: 2nd-order high-pass at 150 Hz, relative to full scale | Added 2026-12-11 against handling noise. Cuts less than A-weighting at every frequency (errs high). Full A-weighting on the watch is a possible later addition (about 3 biquads × 16 k samples/s) |
| Calibration | One dB offset per source, set on the phone and pushed to the watch | Simple. The watch shows "uncalibrated" until an offset has been received |
| Settings ownership | Threshold and vibration alert can be changed on watch **and** phone, last write wins. Calibration only on the phone | The watch action menu needs to work without the phone. Unsent watch changes are kept (persist) and sent on reconnect |
| Watch alert | Computed on the watch from a 3-min rolling level; vibrates once per loud episode | Works without the phone. The phone alert (Phase 2) is separate and uses phone dBA data |
| Android structure | ViewModels + repositories, manual wiring through an `AppContainer`, no DI framework | The brief asks for no DI framework unless one is needed |
| Value encoding | dB × 10 as an integer everywhere | No floats in the protocol or the DB, with 0.1 dB resolution |

## 3. Repo layout (decided: repo root = monorepo)

Names: watch project `noise_pt2`, Android project `noise_android` (applicationId `io.github.nanne118.noise_android`). Both show as "Noise" to the user.

```
PT2_NoiseLevel/
├── README.md               build/install for both apps (Phase 4 polish, skeleton in Phase 1)
├── design/                 these documents
├── docs/
│   └── protocol.md         single source of truth for the watch↔phone protocol (from design/03)
├── input_docs/             reference material (read-only)
├── watch/                  Pebble C watchapp (Phase 1)
└── android/                Kotlin + Compose app (Phases 2–4)
```

## 4. Phase boundaries

- Phase 1 builds `watch/` and `docs/protocol.md`. The watch already writes to DataLogging and AppMessage, so Phase 3 needs no watch changes beyond fixes.
- Phase 2 builds `android/` with no Pebble dependency. The repository accepts samples from any source.
- Phase 3 adds `PebbleListenerService`, the sender, and the watch rows in the UI.
- Phase 4 adds the calibration wizard, rollup worker, README and screenshots.
