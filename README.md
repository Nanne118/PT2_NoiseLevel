# PT2_NoiseLevel
Noise Level app for the PT2 watch and Android phone, inspired by Apple watch Noise app

![Noise on the watch and the phone, both showing 88 dB as Loud, next to the phone's 5-minute graph and week view](docs/images/overview.png)

| Live level | Last 5 minutes | Info |
| :---: | :---: | :---: |
| <img src="docs/images/watch-ok.png" width="200" alt="Watch: 55 dB, OK, below the limit of 80 dB"> | <img src="docs/images/watch-graph.png" width="200" alt="Watch: graph of the last 5 minutes with the limit as a dashed line"> | <img src="docs/images/watch-info.png" width="200" alt="Watch: version and typical sound levels"> |

*Screenshots from emulators, with made-up sound levels.*

## Repo layout
- `watch/`: Pebble C watchapp `noise_pt2` (platform `emery`, Pebble Time 2). Phase 1.
- `android/`: Kotlin + Compose companion app `noise_android` (in progress: live meter, watch levels, graph, basic watch calibration).
- `docs/protocol.md`: watch↔phone protocol (single source of truth).
- `design/`: design documents and roadmap. `input_docs/`: reference material (read-only).

## Versions and releases
Versions read `x.y.z build n`; see [RELEASING.md](RELEASING.md) and [CHANGELOG.md](CHANGELOG.md). From PowerShell, with everything committed:

```powershell
.\scripts\build-pbw.ps1                    # tests + watch/build/Noise-v<version>-build<n>.pbw
.\scripts\build-pbw.ps1 -Phone <phone-ip>  # also install on the watch
.\scripts\release-pbw.ps1                  # publish a GitHub pre-release (from main)
```

## Android app: build, test, install
Needs JDK 17 and Android SDK platform 37. With the phone on USB and everything committed: `.\scripts\install-apk.ps1`. Or build only, from `android/`: `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest`.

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
