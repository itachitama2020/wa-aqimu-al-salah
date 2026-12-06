@echo off
setlocal
chcp 65001 >nul
set "AWQAT_PHONE_SCRIPT=%~dp0Connect-Awqat-Phone.ps1"
set "AWQAT_PHONE_ACTION=Connect"
if /i "%~1"=="Pair" set "AWQAT_PHONE_ACTION=Pair"
"%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -Command "& ([ScriptBlock]::Create([IO.File]::ReadAllText($env:AWQAT_PHONE_SCRIPT))) -ProjectRoot ([IO.Path]::GetDirectoryName([IO.Path]::GetDirectoryName($env:AWQAT_PHONE_SCRIPT))) -Action $env:AWQAT_PHONE_ACTION"
