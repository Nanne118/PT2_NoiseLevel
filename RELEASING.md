# Releasing

How Noise builds get from this PC to the watch and to GitHub Releases. Same approach as the [DAGR](https://github.com/Nanne118/DAGR/blob/main/RELEASING.md) project, adapted to a Pebble app.

## Build or release?

| | Build | Release |
| --- | --- | --- |
| What | Commit, then `.\scripts\build-pbw.ps1` (tests and builds; add `-Phone <ip>` to install on the watch) | `.\scripts\release-pbw.ps1` |
| Where it goes | `watch/build/Noise-v<version>-build<n>.pbw` on this PC, or the watch | Public GitHub pre-release `v<version>-build.<n>`, downloadable anywhere |
| How often | Every iteration | Only at the moments below |

Releases are permanent. They are never deleted unless the owner asks. `.pbw` files are attached to releases, never committed.

Release from `main`, after the pull request is merged. Merge with a **merge commit**, not a squash, so that the commits and build numbers tested on the watch stay in the history.

If only docs changed after the build the owner tested, release the tested build with `-Commit <hash>`. The script refuses when a later commit changes the watch app.

## Android app

The phone app follows the same rules, with its version in `android/app/build.gradle.kts` and its own [changelog](android/CHANGELOG.md). Install test builds with `.\scripts\install-apk.ps1`. There is no release script for it yet: build from `main`, publish the APK by hand as a pre-release with tag `android-v<x.y.z>-build.<n>`, and move the changelog entries. Until it has a permanent signing key, the notes must say it is a test build. The watch and phone versions move separately, but build numbers come from the same commit count.

## Changelog

When committing a user-visible change, add a line under `## Unreleased` in [CHANGELOG.md](CHANGELOG.md), written for the user rather than as a code description. The release script refuses to run when that section is empty. It uses the entries as release notes, then moves them under the new release's heading in its own commit.

## Release when

All of these must hold:

- Everything is committed, the build passes, and the unit tests and emulator smoke test (`watch/test/emu_smoke.sh`) pass.
- The owner has tried the changes on the watch and confirmed they work, or they cannot be seen on the watch.
- No known crash or data-loss bug was introduced.

And at least one of these:

1. **A verified batch** of fixes or features is confirmed on the watch.
2. **Leaving the PC:** the owner wants the latest good build available anywhere.
3. **End of a phase.**
4. **Before risky work**, so there is a known-good version to go back to.

Do not release untested or half-done features, or when only docs, scripts or tests changed. If the rules do not clearly say yes or no, ask the owner, with a recommendation.

## Versions

Versions read `x.y.z build n`, for example `0.1.0 build 9`. The app shows its version and commit at the top of the Info screen.

- **x.y.z** is `version` in `watch/package.json`, set by hand. Minor (y) is the phase below. Patch (z) goes up for a fix-only release after a phase's release.
- **build n** is the git commit count, worked out at build time, so each build can be traced to one commit. Commit before every build that goes on the watch; the scripts refuse to run with uncommitted changes. Pebble has no separate build number, so the watch's own app list shows only the version.

| Version | Phase | Ends when |
| --- | --- | --- |
| 0.1.x | Phase 1: watch app | The exit criteria in [design/05](design/05-watch-test-plan.md) are met and the owner has worn it |
| 0.2.x | Phase 2: Android app, no watch link | Done and verified on the phone |
| 0.3.x | Phase 3: watch and phone linked | Done and verified on both |
| 0.4.x | Phase 4: polish | Done and verified |
| 1.0.0 | First build meant for other people | Calibrated, field-tested, and the owner says so |

At the end of a phase: release it, and once the owner has field-tested that release, mark it as a full release with `gh release edit <tag> --prerelease=false --latest`. Then set the next phase's version in its own commit. Within a phase, releases stay pre-releases.
