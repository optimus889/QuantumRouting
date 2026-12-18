# Keep the same environment detection for double-click, cmd.exe and PowerShell.
$ErrorActionPreference = 'Stop'
if ($args.Count -gt 1 -or ($args.Count -eq 1 -and $args[0] -cnotin @('demo', 'paper', '--plan', '--help', '-h'))) {
    [Console]::Error.WriteLine('Usage: .\run.ps1 [paper|demo|--plan]')
    exit 2
}
$mode = if ($args.Count) { $args[0] } else { 'paper' }
& (Join-Path $PSScriptRoot 'run.bat') $mode
exit $LASTEXITCODE
