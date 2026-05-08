# Builds the Android APK and archives it under releases/ with a version-tagged filename.
#
# Usage from Husles/:
#   .\scripts\build-android.ps1                    # date-stamped filename
#   .\scripts\build-android.ps1 -Version v4.1      # named release; also creates a git tag
#
# After a build the archived APK lives at:
#   releases/spark-decision-android-<version>.apk
# and the latest copy is also placed at:
#   SparkDecision.apk        (always overwritten — the "current" pointer)

param(
    [string]$Version = $null
)

$ErrorActionPreference = "Stop"

$root = Split-Path -Parent $PSScriptRoot
$androidDir = Join-Path $root "SparkDecisionAndroid"
$releasesDir = Join-Path $root "releases"

if (-not (Test-Path $releasesDir)) { New-Item -ItemType Directory -Path $releasesDir | Out-Null }

# Toolchain — assumes the same paths used during dev.
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.19.10-hotspot'
$env:ANDROID_HOME = 'C:\AndroidSdk'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"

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

# Build a version label.
$shortHash = (& git -C $root rev-parse --short HEAD).Trim()
$timestamp = Get-Date -Format "yyyyMMdd-HHmm"
$label = if ($Version) { $Version } else { "$timestamp-$shortHash" }

# Archive copy + current pointer.
$archive = Join-Path $releasesDir "spark-decision-android-$label.apk"
Copy-Item -Force $apkSrc $archive
Copy-Item -Force $apkSrc (Join-Path $root "SparkDecision.apk")

Write-Host ""
Write-Host "Archived APK: $archive" -ForegroundColor Green
Write-Host "Current APK:  $(Join-Path $root 'SparkDecision.apk')" -ForegroundColor Green

# If a named version was requested, tag the commit so we can rebuild this exact APK later.
# Refuse to tag if the working tree has uncommitted changes — otherwise the tag points at a
# state that doesn't reflect the APK we just built.
if ($Version) {
    Push-Location $root
    try {
        $dirty = (& git status --porcelain).Trim()
        if ($dirty) {
            Write-Warning "Working tree has uncommitted changes — skipping git tag."
            Write-Warning "Commit your changes and re-run with -Version $Version to tag."
        } else {
            & git tag -a "android-$Version" -m "Android APK release: $Version"
            Write-Host "Git tag created: android-$Version" -ForegroundColor Green
        }
    } finally {
        Pop-Location
    }
}
