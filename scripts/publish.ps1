# Builds the app and puts the APK + version.json in .\publish so the phone can update itself.
#   .\scripts\publish.ps1
# Then keep .\scripts\serve.ps1 running (or start it when you want the phone to pick up the update).
$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
Set-Location $root
.\gradlew.bat assembleDebug
$meta = Get-Content "app\build\outputs\apk\debug\output-metadata.json" | ConvertFrom-Json
$el = $meta.elements[0]
New-Item -ItemType Directory -Force -Path "publish" | Out-Null
Copy-Item "app\build\outputs\apk\debug\app-debug.apk" "publish\morpheus-deals.apk" -Force
@{ versionCode = $el.versionCode; versionName = $el.versionName; apk = "morpheus-deals.apk" } |
    ConvertTo-Json | Set-Content "publish\version.json" -Encoding UTF8
Write-Host "Published $($el.versionName) (code $($el.versionCode)) to $root\publish"
