<#
.SYNOPSIS
    Builds the watch app and publishes it as a GitHub pre-release.

.DESCRIPTION
    Steps: require a clean working tree on main, level with GitHub, and entries under "Unreleased"
    in CHANGELOG.md; test and build; create release "v<version>-build.<commit count>" with the
    .pbw and the changelog entries as notes; then move those entries under the release's heading
    and commit and push that. Releases are never deleted. See RELEASING.md for when to release.

    -Commit releases an earlier commit, for when docs-only commits landed after the build that was
    tested on the watch. It is built in a temporary git worktree, so the build number matches.

.EXAMPLE
    .\scripts\release-pbw.ps1 -DryRun            # build and show what would be published
    .\scripts\release-pbw.ps1
    .\scripts\release-pbw.ps1 -Commit 19a9671    # release the tested build, not later docs commits
#>
param(
    # Commit to release (hash, tag or other git revision). Defaults to the newest commit (HEAD).
    [string]$Commit = 'HEAD',
    # Build and print the release, but publish and commit nothing. Allowed on any branch.
    [switch]$DryRun
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

function Invoke-Checked([string]$what, [scriptblock]$command) {
    & $command
    if ($LASTEXITCODE -ne 0) { throw "$what failed (exit code $LASTEXITCODE)" }
}

# Runs a native command for its exit code only. Windows PowerShell 5.1 turns redirected stderr
# into errors, which would stop the script under $ErrorActionPreference = 'Stop'.
function Test-Native([scriptblock]$command) {
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try { & $command *> $null; return $LASTEXITCODE -eq 0 } finally { $ErrorActionPreference = $previous }
}

if (git status --porcelain) {
    throw 'The working tree has uncommitted changes. Commit them first so the release matches its source.'
}
if (-not (Test-Native { gh auth status })) { throw 'Not logged in to GitHub. Run: gh auth login' }
$head = (git rev-parse HEAD).Trim()
if (-not $DryRun) {
    if ((git rev-parse --abbrev-ref HEAD).Trim() -ne 'main') { throw 'Release from main (see RELEASING.md).' }
    if (-not (Test-Native { git fetch origin main })) { throw 'git fetch failed.' }
    if ((git rev-parse origin/main).Trim() -ne $head) { throw 'main differs from origin/main. Pull or push first.' }
}

$target = (git rev-parse --verify --quiet "$Commit^{commit}")
if (-not $target) { throw "'$Commit' is not a commit in this repository." }
$target = $target.Trim()
$isHead = $target -eq $head
if (-not $isHead) {
    if (-not (Test-Native { git merge-base --is-ancestor $target HEAD })) {
        throw "Commit $Commit is not part of the current branch."
    }
    $appChanges = git diff --name-only $target HEAD -- watch/src watch/resources watch/package.json watch/wscript
    if ($appChanges) {
        throw "Commits after $Commit change the app ($($appChanges -join ', ')). Release the newest commit instead."
    }
}

# Release notes come from the "Unreleased" section of CHANGELOG.md.
$changelogPath = Join-Path $root 'CHANGELOG.md'
$changelog = [IO.File]::ReadAllText($changelogPath) -replace "`r`n", "`n"
$unreleased = [regex]::Match($changelog, '(?s)\n## Unreleased\n(.*?)(?=\n## |\z)')
if (-not $unreleased.Success) { throw 'CHANGELOG.md has no "## Unreleased" section.' }
$entries = $unreleased.Groups[1].Value.Trim()
if ($entries -notmatch '(?m)^- ') {
    throw 'CHANGELOG.md has nothing under "## Unreleased". Add the user-visible changes first (see RELEASING.md).'
}

$version = ((git show "${target}:watch/package.json") -join "`n" | ConvertFrom-Json).version
$build = (git rev-list --count $target).Trim()
$subject = (git log -1 --pretty=%s $target).Trim()
$tag = "v$version-build.$build"
if (Test-Native { gh release view $tag }) { throw "Release $tag already exists." }

$worktree = $null
$pbw = Join-Path $env:TEMP "Noise-v$version-build$build.pbw"
try {
    $buildDir = $root
    if (-not $isHead) {
        $worktree = Join-Path $env:TEMP "noise-release-$build"
        if (Test-Path $worktree) { throw "$worktree already exists. Remove it with: git worktree remove --force $worktree" }
        if (-not (Test-Native { git worktree add --detach $worktree $target })) { throw 'git worktree add failed.' }
        $buildDir = $worktree
    }
    $built = & (Join-Path $buildDir 'scripts\build-pbw.ps1')
    Copy-Item $built $pbw -Force
} finally {
    if ($worktree) { [void](Test-Native { git worktree remove --force $worktree }) }
}

$notes = @"
$entries

---
Build $build of Noise $version for the Pebble Time 2, from commit $($target.Substring(0, 7)): $subject

Install: open this page on the phone, download the .pbw file and open it with the Pebble app. It updates the installed app and keeps your settings.
"@
if ($DryRun) {
    Write-Host "`nDry run, nothing published. Would create $tag with $pbw and these notes:`n`n$notes"
    return
}

# Notes go through a UTF-8 file: PowerShell 5.1 breaks quotes in native command arguments.
$utf8 = New-Object Text.UTF8Encoding $false
$notesFile = Join-Path $env:TEMP 'noise-release-notes.md'
[IO.File]::WriteAllText($notesFile, $notes, $utf8)
Invoke-Checked 'gh release create' {
    gh release create $tag $pbw --target $target --title "Noise $version build $build" --notes-file $notesFile --prerelease
}
Remove-Item $pbw, $notesFile

# Move the released entries under their own heading and leave "Unreleased" empty.
$date = Get-Date -Format 'yyyy-MM-dd'
$released = "`n## Unreleased`n`n## $version build $build ($date)`n`n$entries`n"
$changelog = $changelog.Substring(0, $unreleased.Index) + $released + $changelog.Substring($unreleased.Index + $unreleased.Length)
[IO.File]::WriteAllText($changelogPath, $changelog, $utf8)
Invoke-Checked 'git commit changelog' { git commit -q -m "Changelog: $tag" -- CHANGELOG.md }
Invoke-Checked 'git push changelog' { git push -q origin main }

Write-Host "Released $tag"
gh release view $tag --json url --jq .url
