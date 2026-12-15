<#
.SYNOPSIS
    Tests and builds the watch app as watch\build\Noise-v<version>-build<n>.pbw.

.DESCRIPTION
    Refuses to run with uncommitted changes. The build number is the git commit count, so
    committing first gives every build its own number (see RELEASING.md).
    Needs WSL with the Pebble SDK and gcc.

.EXAMPLE
    .\scripts\build-pbw.ps1
    .\scripts\build-pbw.ps1 -Phone 192.168.1.20   # also install through the Pebble app on that phone
#>
param(
    # IP address of the phone with the Pebble app's developer connection turned on.
    [ValidatePattern('^[0-9.]*$')][string]$Phone = ''
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

function Invoke-Checked([string]$what, [scriptblock]$command) {
    & $command | Out-Host
    if ($LASTEXITCODE -ne 0) { throw "$what failed (exit code $LASTEXITCODE)" }
}

Push-Location $root
try {
    if (git status --porcelain) {
        throw 'The working tree has uncommitted changes. Commit first so this build gets its own build number.'
    }
    $version = (Get-Content -Raw watch\package.json | ConvertFrom-Json).version
    $build = (git rev-list --count HEAD).Trim()
    $commit = (git rev-parse --short=7 HEAD).Trim()
    $name = "Noise-v$version-build$build.pbw"
    $wslRoot = (wsl -- wslpath -a ($root -replace '\\', '/')).Trim()

    Invoke-Checked 'Unit tests' { wsl -- bash -lc "make -C '$wslRoot/watch/test'" }
    # Git's answers are passed in: git inside WSL cannot read a Windows worktree.
    Invoke-Checked 'Pebble build' {
        wsl -- bash -lc "cd '$wslRoot/watch' && NOISE_BUILD=$build NOISE_COMMIT=$commit pebble build"
    }
    Copy-Item watch\build\watch.pbw "watch\build\$name" -Force
    if ($Phone) {
        Invoke-Checked 'Install' {
            wsl -- bash -lc "cd '$wslRoot/watch' && pebble install --phone $Phone 'build/$name'"
        }
    }
    Write-Host "Built $version build $build ($commit)"
    Join-Path $root "watch\build\$name"
} finally {
    Pop-Location
}
