<#
.SYNOPSIS
    Builds, tests and installs the Android app on the USB-connected phone.

.DESCRIPTION
    Refuses to run with uncommitted changes. The build number is the git commit count, so
    committing first gives every build its own number (see RELEASING.md). Needs JDK 17 in JAVA_HOME.
#>
$ErrorActionPreference = 'Stop'

function Invoke-Checked([string]$what, [scriptblock]$command) {
    & $command
    if ($LASTEXITCODE -ne 0) { throw "$what failed (exit code $LASTEXITCODE)" }
}

Push-Location (Join-Path (Split-Path -Parent $PSScriptRoot) 'android')
try {
    if (git status --porcelain) {
        throw 'The working tree has uncommitted changes. Commit first so this build gets its own build number.'
    }
    Invoke-Checked 'Gradle build' { .\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --console=plain -q }
    # -d: the USB phone, also when an emulator is running
    # Close Noise first: Android restarts an open app after an update, which collides with the launch below.
    adb -d shell am force-stop io.github.nanne118.noise_android
    Invoke-Checked 'adb install' { adb -d install -r app\build\outputs\apk\debug\app-debug.apk }
    Invoke-Checked 'launch app' { adb -d shell am start -n io.github.nanne118.noise_android/.MainActivity }
    Write-Host "Installed build $((git rev-list --count HEAD).Trim()) ($((git rev-parse --short=7 HEAD).Trim()))"
} finally {
    Pop-Location
}
