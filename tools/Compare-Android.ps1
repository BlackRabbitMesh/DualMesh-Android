param(
    [string] $Serial,
    [string] $Output = "$PWD\AndroidComparison",
    [int] $ReferenceLimit = 24
)
$ErrorActionPreference = 'Stop'
Get-Command adb -ErrorAction Stop | Out-Null
Get-Command py -ErrorAction Stop | Out-Null
$script = Join-Path $PSScriptRoot "android_comparison.py"
$device = @()
if ($Serial) { $device = @("--serial", $Serial) }
foreach ($app in @("kiekr", "dualmesh")) {
    & py -3 $script @device --app $app --run-label physical --output (Join-Path $Output $app) --reference-limit $ReferenceLimit
    if ($LASTEXITCODE -ne 0) { throw "Capture failed for $app." }
}
Write-Host "Local captures and inventories are in $Output. Review them for private data before sharing."
