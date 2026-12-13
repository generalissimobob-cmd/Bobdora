# Serves .\publish on port 8787 so the phone can download updates over Tailscale.
# Phone update address:  http://<this-PC's-Tailscale-name>:8787/version.json
$root = Split-Path $PSScriptRoot -Parent
New-Item -ItemType Directory -Force -Path "$root\publish" | Out-Null
Write-Host "Serving $root\publish on port 8787 (Ctrl+C to stop)"
python -m http.server 8787 --directory "$root\publish"
