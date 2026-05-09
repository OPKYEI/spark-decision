# Builds the Android APK and archives it. Uses GitHub Releases for versioned APKs so the
# git repo itself stays small.
#
# Usage from Husles/:
#   .\scripts\build-android.ps1                      # date-stamped local build, no release
#   .\scripts\build-android.ps1 -Version v4.2        # named release: tags + uploads APK to GH
#
# After a build:
#   releases/spark-decision-android-<version>.apk    (local archive — gitignored)
#   SparkDecision.apk                                (always overwritten — "current" pointer)
#
# When -Version is provided AND working tree is clean:
#   git tag android-<version>
#   git push origin <tag>
#   gh release create <tag> --title ... releases/spark-decision-android-<version>.apk

param(
    [string]$Version = $null
)

$ErrorActionPreference = "Stop"

$root = Split-Path -Parent $PSScriptRoot
$androidDir = Join-Path $root "SparkDecisionAndroid"
$releasesDir = Join-Path $root "releases"
if (-not (Test-Path $releasesDir)) { New-Item -ItemType Directory -Path $releasesDir | Out-Null }

# Toolchain.
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.19.10-hotspot'
$env:ANDROID_HOME = 'C:\AndroidSdk'
$env:Path = "$env:JAVA_HOME\bin;C:\Program Files\GitHub CLI;$env:Path"

# Build.
Push-Location $androidDir
try {
    Write-Host "Building APK..." -ForegroundColor Cyan
    .\gradlew.bat assembleDebug --console=plain | Tee-Object -FilePath build.log -Append
    if ($LASTEXITCODE -ne 0) { throw "Gradle build failed (exit $LASTEXITCODE)." }
} finally {
    Pop-Location
}

$apkSrc = Join-Path $androidDir "app\build\outputs\apk\debug\app-debug.apk"
if (-not (Test-Path $apkSrc)) { throw "Built APK not found at $apkSrc" }

$shortHash = (& git -C $root rev-parse --short HEAD).Trim()
$timestamp = Get-Date -Format "yyyyMMdd-HHmm"
$label = if ($Version) { $Version } else { "$timestamp-$shortHash" }

$archive = Join-Path $releasesDir "spark-decision-android-$label.apk"
Copy-Item -Force $apkSrc $archive
Copy-Item -Force $apkSrc (Join-Path $root "SparkDecision.apk")

Write-Host ""
Write-Host "Archived APK: $archive" -ForegroundColor Green
Write-Host "Current APK:  $(Join-Path $root 'SparkDecision.apk')" -ForegroundColor Green

if (-not $Version) { return }

# Versioned: tag + push + upload to GitHub Releases.
Push-Location $root
try {
    # PowerShell returns $null (not empty string) when git status emits no output, and
    # .Trim() on $null throws. Coerce to string first.
    $dirty = ((& git status --porcelain) -join "`n").Trim()
    if ($dirty) {
        Write-Warning "Working tree has uncommitted changes — skipping git tag + GH release."
        Write-Warning "Commit your changes and re-run with -Version $Version."
        return
    }

    $tag = "android-$Version"
    & git tag -a $tag -m "Android APK release: $Version"
    & git push origin $tag
    if ($LASTEXITCODE -ne 0) { throw "git push tag failed." }

    Write-Host "Pushed tag: $tag" -ForegroundColor Green

    # Upload APK to a GitHub Release on this tag.
    & gh release create $tag $archive `
        --title "Android $Version" `
        --notes "Auto-generated release from scripts/build-android.ps1 on $(Get-Date -Format 's')."
    if ($LASTEXITCODE -ne 0) {
        Write-Warning "gh release create failed — APK is still archived locally at $archive."
    } else {
        Write-Host "GitHub Release created with APK attached." -ForegroundColor Green
    }
} finally {
    Pop-Location
}
