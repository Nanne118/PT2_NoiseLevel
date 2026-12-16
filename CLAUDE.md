# Noise: notes for Claude

Sound level app for the Pebble Time 2 (C, `watch/`), with an Android companion in `android/` (Kotlin, Compose; built in small steps, see [design/09](design/09-phase2-steps.md)). See [README.md](README.md) for the build and [design/](design/README.md) for the design. `input_docs/` is read-only.

## Releases

Read [RELEASING.md](RELEASING.md) before building for the watch. In short: commit first, build as often as needed, but publish a GitHub release only at the moments it lists, from `main`. Ask the owner when unsure, and never delete releases. Add every user-visible change to `## Unreleased` in [CHANGELOG.md](CHANGELOG.md). Tags are `v<x.y.z>-build.<n>`; the dot makes GitHub sort builds numerically.

## Working on this project

- The Pebble SDK lives in WSL (Ubuntu), `adb` on Windows. From Git Bash, put WSL commands in a script file: `$` in inline commands is expanded by the wrong shell.
- If installing with `--phone` gives "Connection refused", the phone's developer connection is off. With the phone on USB, this starts it: `adb shell am broadcast -a coredevices.coreapp.DEV_CONNECTION -n coredevices.coreapp/coredevices.coreapp.debug.DevConnectionReceiver`
- `level_calc`, `history` and `press_gate` stay free of `pebble.h` so they can be unit-tested with gcc.
- The repository is public.
- The owner likes to watch emulator tests: start the Android emulator with its window (AVD `DAGR_API_35`, without `-no-window`), pause between taps, and leave it open. `adb -e` is the emulator, `adb -d` the USB phone.
