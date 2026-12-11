# PT2_NoiseLevel
Noise Level app for the PT2 watch and Android phone, inspired by Apple watch Noise app

## Repo layout
- `watch/`: Pebble C watchapp `noise_pt2` (platform `emery`, Pebble Time 2). Phase 1.
- `android/`: Kotlin + Compose companion app `noise_android` (Phases 2–4, not started).
- `docs/protocol.md`: watch↔phone protocol (single source of truth).
- `design/`: design documents and roadmap. `input_docs/`: reference material (read-only).

## Watch app: build, test, install
Needs the Pebble SDK 4.44+ (pebble-tool 5.1+). On Windows, use WSL.

```sh
make -C watch/test                       # unit tests for the level maths (gcc)
cd watch && pebble build                 # -> watch/build/watch.pbw
pebble install --emulator emery          # emulator
pebble emu-mic --emulator emery --tone 1000 --volume 25   # feed a test tone
bash watch/test/emu_smoke.sh             # automated emulator checks + screenshots
pebble install --phone <phone-ip>        # real watch, via the Pebble app's developer connection
```
