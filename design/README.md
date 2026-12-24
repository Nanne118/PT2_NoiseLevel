# Design: PT2 Noise Level

Design documents for a decibel meter on the Pebble Time 2 (platform `emery`) with an Android companion app. The design is modelled on the Apple Watch Noise app.

Source brief: `input_docs/prompt_11dec2026_0155`. Reference material: `input_docs/` (read-only).

| # | Document | Contents |
|---|----------|----------|
| 00 | [00-doc-verification.md](00-doc-verification.md) | Every API name in the brief checked against developer.repebble.com and PebbleKit Android 2, with the discrepancies found |
| 01 | [01-requirements.md](01-requirements.md) | Requirements by phase, what we take from the Apple Noise app, and what is out of scope |
| 02 | [02-architecture.md](02-architecture.md) | System overview, components, data flow, repo layout |
| 02m | [02-architecture_mermaid.md](02-architecture_mermaid.md) | Same architecture with a Mermaid diagram (keep it in step with 02) |
| 03 | [03-protocol.md](03-protocol.md) | Draft of the watch↔phone protocol. It becomes `docs/protocol.md`, the single source of truth, when code starts |
| 04 | [04-watch-app-design.md](04-watch-app-design.md) | **Phase 1:** watch app modules, signal processing, state machine, UI layout, error handling, battery |
| 05 | [05-watch-test-plan.md](05-watch-test-plan.md) | **Phase 1:** what can be tested on the emulator and what needs a real watch |
| 06 | [06-android-app-outline.md](06-android-app-outline.md) | Phases 2–4: Android outline, to be detailed when those phases start |
| 07 | [07-phase1-plan.md](07-phase1-plan.md) | **Phase 1:** implementation plan, file list, decisions and open questions |
| 08 | [08-roadmap.md](08-roadmap.md) | Feature register (R1–R37) with status, plus the watch button/navigation model |
| 09 | [09-phase2-steps.md](09-phase2-steps.md) | **Phase 2:** the Android app in small steps, with status |
| 10 | [10-watch-background.md](10-watch-background.md) | **Later:** can the watch measure in the background? Study of the limits and of short periodic samples (R37), not built |

Status (2026-12-11): Phase 1 watch code written and tested on the emulator; see [07 §8](07-phase1-plan.md). Since 2026-12-16 it also runs on a real watch, with fixes from that testing (04 §3).
