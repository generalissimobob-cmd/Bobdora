# Builds the app. Run from the project folder:  .\scripts\build.ps1
$ErrorActionPreference = "Stop"
Set-Location (Split-Path $PSScriptRoot -Parent)
.\gradlew.bat assembleDebug
Write-Host "APK: app\build\outputs\apk\debug\app-debug.apk"
