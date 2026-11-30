param(
    [string]$PackageName = 'rf-calibration-1.0.0',
    [string]$RandomForestProject = (Join-Path $PSScriptRoot '../Random_Forest')
)
$ErrorActionPreference = 'Stop'
# Packaging belongs to the RF project: its sources and surrogate_output live there.
$script = Join-Path $RandomForestProject 'package-calibration.ps1'
if (-not (Test-Path -LiteralPath $script -PathType Leaf)) { throw "RF packaging script missing: $script" }
if ([IO.Path]::GetFullPath($script) -eq $PSCommandPath) { throw 'RandomForestProject must point to the RF training project' }
& $script -PackageName $PackageName
