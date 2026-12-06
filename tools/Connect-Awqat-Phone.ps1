param(
    [Parameter(Mandatory)] [string] $ProjectRoot,
    [ValidateSet('Connect', 'Pair')] [string] $Action = 'Connect'
)

$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
$adb = Join-Path $ProjectRoot '.toolchain/platform-tools/adb.exe'
$scrcpyDirectory = Join-Path $ProjectRoot '.toolchain/scrcpy-win64-v5.0.1'
$scrcpy = Join-Path $scrcpyDirectory 'scrcpy.exe'
$lastEndpointPath = Join-Path $ProjectRoot '.toolchain/awqat-phone-endpoint.txt'
$windowTitle = 'Awqat-S22-Ultra'

function Test-AwqatEndpoint([string] $Endpoint) {
    if ($Endpoint -notmatch '^(?<ip>\[[^\[\]]+\]|[0-9.]+):(?<port>[0-9]{1,5})$') { return $false }
    $address = $null
    $port = [int] $Matches.port
    return $port -ge 1 -and $port -le 65535 -and
        [Net.IPAddress]::TryParse($Matches.ip.Trim([char[]] '[]'), [ref] $address)
}

function Get-GalaxyConnections {
    foreach ($line in (& $adb devices -l)) {
        if ($line -match '^(\S+)\s+device\s+.*\bmodel:SM_S908\w*\b') { $Matches[1] }
    }
}

function Connect-GalaxyEndpoint([string] $Endpoint) {
    if (Test-AwqatEndpoint $Endpoint) {
        & $adb connect $Endpoint | Out-Host
        Get-GalaxyConnections | Where-Object { $_ -eq $Endpoint } | Select-Object -First 1
    }
}

function Find-GalaxyConnection {
    $connected = @(Get-GalaxyConnections)
    if ($connected.Count -eq 1) { return $connected[0] }

    if (Test-Path -LiteralPath $lastEndpointPath) {
        $lastEndpoint = (Get-Content -LiteralPath $lastEndpointPath -Raw).Trim()
        if ($lastEndpoint -in $connected) { return $lastEndpoint }
        Connect-GalaxyEndpoint $lastEndpoint
    }
}

function Get-AwqatPreviewWindow {
    Get-Process -Name scrcpy -ErrorAction SilentlyContinue |
        Where-Object { $_.Path -eq $scrcpy -and $_.MainWindowTitle -eq $windowTitle } |
        Select-Object -First 1
}

function Open-AwqatPreview([string] $Serial) {
    if (Test-AwqatEndpoint $Serial) {
        Set-Content -LiteralPath $lastEndpointPath -Value $Serial -Encoding ASCII
    }
    if (Get-AwqatPreviewWindow) { return $true }

    $env:ADB = $adb
    $arguments = @('scrcpy-noconsole.vbs', "--serial=$Serial", "--window-title=$windowTitle", '--window-height=760', '--no-clipboard-autosync')
    if ((& $adb -s $Serial shell pm path com.awqat.masjid) -like 'package:*') {
        $arguments += '--start-app=com.awqat.masjid'
    }
    $wscript = Join-Path $env:SystemRoot 'System32/wscript.exe'
    Start-Process -FilePath $wscript -WorkingDirectory $scrcpyDirectory -ArgumentList $arguments -WindowStyle Hidden
    for ($attempt = 0; $attempt -lt 32; $attempt++) {
        if (Get-AwqatPreviewWindow) { return $true }
        Start-Sleep -Milliseconds 250
    }
    return $false
}

function Try-OpenAwqatPreview([string] $Serial) {
    try { return (Open-AwqatPreview $Serial) }
    catch {
        Write-Host $_.Exception.Message
        return $false
    }
}

if (-not (Test-Path -LiteralPath $adb)) {
    Write-Host 'ADB is missing from the project tools.'
    [void] (Read-Host 'Press Enter to close')
    return
}

if ($Action -eq 'Connect') {
    $serial = Find-GalaxyConnection
    if ($serial -and (Try-OpenAwqatPreview $serial)) { return }
}

Write-Host 'Use Wireless debugging > Pair device with QR code on your phone.'
Write-Host 'Keep your phone and computer on the same Wi-Fi.'
& $adb pair --qr

$serial = Find-GalaxyConnection
if ($serial -and (Try-OpenAwqatPreview $serial)) { return }

$endpoint = Read-Host 'Enter the IP address and port from the main Wireless debugging screen, or Enter to close'
if ($endpoint) {
    $serial = Connect-GalaxyEndpoint $endpoint.Trim()
    if ($serial -and (Try-OpenAwqatPreview $serial)) { return }
    Write-Host 'Could not open the phone preview. Check Wireless debugging and reopen the shortcut.'
    [void] (Read-Host 'Press Enter to close')
}
