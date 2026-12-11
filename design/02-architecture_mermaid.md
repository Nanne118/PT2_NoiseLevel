# 02: Architecture

## 1. System overview

```mermaid
---
config:
  theme: base
  themeVariables:
    fontFamily: "Segoe UI, Helvetica, Arial, sans-serif"
    fontSize: 14px
    primaryColor: "#ffffff"
    primaryTextColor: "#1f2937"
    primaryBorderColor: "#94a3b8"
    lineColor: "#8b95a5"
    textColor: "#1f2937"
    titleColor: "#1f2937"
    edgeLabelBackground: "#f1f5f9"
---
flowchart LR
  subgraph Watch["⌚ Pebble Time 2 (emery)"]
    direction TB
    mic["Mic · 16 kHz, 20 ms frames"] --> lc["level_calc (int math)"]
    lc -- frame power --> sp["smoother / peak"]
    sp -- "~120 ms" --> ui["meter_ui"]
    lc -- "Leq 1 s" --> agg["second_agg"]
    agg --> dl["DataLogging"]
    agg --> amOut["AppMessage out"]
    amIn["AppMessage inbox"] --> set["settings (persist_*)"]
    hist["history<br/>10 min ring · 3-min rolling"]
    alert["alert → vibe"]
    wins["UP Info · DOWN History<br/>SELECT Action menu"]
  end

  core(["Core 'Pebble' app<br/>≥ 1.0.7.7"])

  subgraph Phone["📱 Android phone"]
    direction TB
    pls["PebbleListenerService"]
    ms["MeasureService (FGS mic)<br/>48 kHz → A-weight → 1 s Leq"]
    wm["WorkManager rollup"]
    live["LiveWatchState"]
    repo["SampleRepository"]
    db[("Room: samples,<br/>samples_minute")]
    vm["ViewModels → Compose<br/>Live · History · Settings"]
    snd["DefaultPebbleSender"]

    pls -- onMessageReceived --> live
    pls -- onDataLogReceived --> repo
    ms --> repo
    repo --> db
    wm --> db
    db --> vm
    live --> vm
    vm -- Settings --> snd
  end

  Watch == "DataLogging · durable" ==> core
  Watch <-. "AppMessage · best-effort<br/>live level + settings → · ← settings" .-> core
  core <-- "samples, THRESHOLD_X10, ALERT_ENABLED →<br/>← THRESHOLD_X10, CAL_OFFSET_X10, ALERT_ENABLED" --> Phone

  %% Watch-side additions (decided 2026-12-11); defined last to keep link indices 0-17 stable
  agg --> hist
  hist --> alert
  hist --> wins
  wins -- "threshold / alert" --> set
  set -- "dirty settings" --> amOut

  %% Styling
  classDef watch fill:#ffffff,stroke:#d97706,stroke-width:1.5px,color:#1f2937
  classDef phone fill:#ffffff,stroke:#16a34a,stroke-width:1.5px,color:#1f2937
  classDef store fill:#dbeafe,stroke:#2563eb,stroke-width:1.5px,color:#1e3a8a
  classDef bridge fill:#6d28d9,stroke:#4c1d95,stroke-width:2px,color:#ffffff
  class mic,lc,sp,ui,agg,dl,amOut,amIn,set,hist,alert,wins watch
  class pls,live,repo,ms,wm,vm,snd phone
  class db store
  class core bridge
  style Watch fill:#fef3e2,stroke:#d97706,stroke-width:2px,color:#92400e
  style Phone fill:#e8f5ec,stroke:#16a34a,stroke-width:2px,color:#166534

  %% Durable (thick orange), AppMessage both ways (dotted purple), phone link (purple)
  linkStyle 15 stroke:#d97706,stroke-width:3px
  linkStyle 16,17 stroke:#7c3aed,stroke-width:2px
```

## 2. Key decisions

| Decision | Choice | Reason |
|---|---|---|
| Durable vs live path | DataLogging is the record. AppMessage is only for the live display | DataLogging buffers across disconnects. AppMessage drops quietly when busy. Without two paths, every outbox failure would need its own retry |
| Timestamps | Watch stamps every 1 s value with `time()` (UTC unix seconds) at the wall-clock second boundary | Gives unique, idempotent keys on the phone. Phone and watch data line up on the same second grid |
| Phone dedupe | `UNIQUE(source, timestamp)` with `INSERT OR IGNORE` | PebbleKit 2 can resend DataLog batches. A value arriving by both AppMessage and DataLog is stored once. The AppMessage copy is never stored (live only) |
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
