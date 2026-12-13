# Builds and installs straight to the phone (USB, or wireless debugging on the same Wi-Fi).
#   .\scripts\install.ps1
#   .\scripts\install.ps1 -Phone 192.168.1.50:37123   (wireless debugging address shown on the phone)
param([string]$Phone = "")
$ErrorActionPreference = "Stop"
Set-Location (Split-Path $PSScriptRoot -Parent)
if ($Phone -ne "") { adb connect $Phone }
.\gradlew.bat installDebug
adb shell monkey -p com.morpheus.deals -c android.intent.category.LAUNCHER 1 | Out-Null
