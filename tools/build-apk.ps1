[CmdletBinding()]
param(
    [string]$JavaHome = $env:JAVA_HOME,
    [string]$AndroidSdk = $env:ANDROID_HOME,
    [string]$Output,
    [switch]$WithoutGoogleDrive
)

$ErrorActionPreference = 'Stop'
$project = Split-Path $PSScriptRoot -Parent
if (!$JavaHome) { throw 'Pass -JavaHome or set JAVA_HOME to your JDK 17+ directory.' }
if (!$AndroidSdk) { throw 'Pass -AndroidSdk or set ANDROID_HOME to your Android SDK directory.' }
$JavaHome = (Resolve-Path -LiteralPath $JavaHome).Path
$AndroidSdk = (Resolve-Path -LiteralPath $AndroidSdk).Path
$tools = Join-Path $AndroidSdk 'build-tools/36.0.0'
$jar = Join-Path $AndroidSdk 'platforms/android-36/android.jar'
$keyPath = Join-Path $project '.toolchain/awqat-install.keystore'
$buildConfig = Get-Content -Raw -LiteralPath (Join-Path $project 'app/build.gradle')
$versionCode = [regex]::Match($buildConfig, '(?m)^\s*versionCode\s+(\d+)').Groups[1].Value
$versionName = [regex]::Match($buildConfig, "(?m)^\s*versionName\s+'([^']+)'").Groups[1].Value
if (!$versionCode -or !$versionName) { throw 'The application version was not found in app/build.gradle.' }
$artifacts = Join-Path $project 'artifacts'
$releaseName = if ($WithoutGoogleDrive) { "wa-aqimu-al-salah-$versionName-local.apk" } else { "wa-aqimu-al-salah-$versionName.apk" }
if (!$Output) { $Output = Join-Path $artifacts $releaseName }
$Output = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Output)
$stage = Join-Path ([System.IO.Path]::GetTempPath()) ('awqat-build-' + [Guid]::NewGuid().ToString('N'))

function Invoke-Checked([string]$Executable, [string[]]$Arguments) {
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) { throw "Build tool failed ($LASTEXITCODE) while running $Executable." }
}

function Remove-OlderApkReleases([string]$ArtifactsDirectory) {
    $releases = foreach ($file in Get-ChildItem -LiteralPath $ArtifactsDirectory -File -Filter 'wa-aqimu-al-salah-*.apk') {
        if ($file.Attributes -band [IO.FileAttributes]::ReparsePoint) { continue }
        if ($file.Name -notmatch '^wa-aqimu-al-salah-(\d+\.\d+\.\d+)\.apk$') { continue }
        $version = $null
        if ([version]::TryParse($Matches[1], [ref]$version)) {
            [pscustomobject]@{ Version = $version; File = $file }
        }
    }
    foreach ($expired in ($releases | Sort-Object Version -Descending | Select-Object -Skip 5)) {
        try {
            Remove-Item -LiteralPath $expired.File.FullName
        } catch [System.Management.Automation.ItemNotFoundException] {
            # Another completed build may already have pruned the same release.
        }
    }
}

New-Item -Path $stage -ItemType Directory | Out-Null
Push-Location -LiteralPath $stage
try {
    if (!$WithoutGoogleDrive) {
        $gradleInputs = @('app','gradle','gradlew.bat','build.gradle','settings.gradle','gradle.properties')
        foreach ($item in $gradleInputs) {
            if ($item -eq 'app') {
                New-Item -Path 'app' -ItemType Directory | Out-Null
                Copy-Item -LiteralPath (Join-Path $project 'app/src'), (Join-Path $project 'app/build.gradle') -Destination 'app' -Recurse
            } else {
                Copy-Item -LiteralPath (Join-Path $project $item) -Destination . -Recurse
            }
        }
        $previousJavaHome = $env:JAVA_HOME
        $previousSdkHome = $env:ANDROID_HOME
        $previousSdkRoot = $env:ANDROID_SDK_ROOT
        try {
            $env:JAVA_HOME = $JavaHome
            $env:ANDROID_HOME = $AndroidSdk
            $env:ANDROID_SDK_ROOT = $AndroidSdk
            Invoke-Checked (Join-Path $stage 'gradlew.bat') @('--no-daemon', ':app:assembleRelease')
        } finally {
            $env:JAVA_HOME = $previousJavaHome
            $env:ANDROID_HOME = $previousSdkHome
            $env:ANDROID_SDK_ROOT = $previousSdkRoot
        }
        Copy-Item -LiteralPath 'app/build/outputs/apk/release/app-release-unsigned.apk' -Destination 'unsigned.apk'
    } else {
    $main = Join-Path $project 'app/src/main'
    Copy-Item -LiteralPath (Join-Path $main 'java'), (Join-Path $main 'res') -Destination . -Recurse
    Copy-Item -LiteralPath $jar -Destination 'android.jar'
    $manifest = Get-Content -Raw -LiteralPath (Join-Path $main 'AndroidManifest.xml')
    $manifest.Replace('<manifest ', '<manifest package="com.awqat.masjid" ') |
        Set-Content -LiteralPath 'AndroidManifest.xml' -Encoding UTF8
    New-Item -ItemType Directory -Path 'generated', 'classes', 'dex' | Out-Null

    Invoke-Checked (Join-Path $tools 'aapt2.exe') @('compile','--dir','res','-o','resources.zip')
    Invoke-Checked (Join-Path $tools 'aapt2.exe') @(
        'link','-I','android.jar','--manifest','AndroidManifest.xml','--java','generated',
        '--min-sdk-version','26','--target-sdk-version','36','--version-code',$versionCode,'--version-name',$versionName,
        '-o','unsigned.apk','resources.zip')

    $sourcePaths = Get-ChildItem -Path 'java', 'generated' -Filter '*.java' -Recurse |
        ForEach-Object { (Resolve-Path -LiteralPath $_.FullName -Relative).Replace('\','/') }
    $sourcePaths | Set-Content -Encoding ascii -LiteralPath 'sources.txt'
    Invoke-Checked (Join-Path $JavaHome 'bin/javac.exe') @(
        '-encoding','UTF-8','--release','17','-cp','android.jar','-d','classes','@sources.txt')
    Invoke-Checked (Join-Path $JavaHome 'bin/jar.exe') @('--create','--file','classes.jar','-C','classes','.')
    Copy-Item -LiteralPath (Join-Path $tools 'lib/d8.jar') -Destination .
    Invoke-Checked (Join-Path $JavaHome 'bin/java.exe') @(
        '-cp','d8.jar','com.android.tools.r8.D8','--lib','android.jar','--min-api','26','--release',
        '--output','dex','classes.jar')

    Add-Type -AssemblyName System.IO.Compression
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $apk = [IO.Compression.ZipFile]::Open((Join-Path $stage 'unsigned.apk'), [IO.Compression.ZipArchiveMode]::Update)
    try {
        Get-ChildItem -Path 'dex' -Filter '*.dex' | ForEach-Object {
            [IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
                $apk, $_.FullName, $_.Name, [IO.Compression.CompressionLevel]::Optimal) | Out-Null
        }
    } finally { $apk.Dispose() }
    }
    Copy-Item -LiteralPath (Join-Path $tools 'lib/apksigner.jar') -Destination .
    Invoke-Checked (Join-Path $tools 'zipalign.exe') @('-f','-P','16','4','unsigned.apk','aligned.apk')

    if (Test-Path -LiteralPath $keyPath) {
        Copy-Item -LiteralPath $keyPath -Destination 'signing.keystore'
    } else {
        Invoke-Checked (Join-Path $JavaHome 'bin/keytool.exe') @(
            '-genkeypair','-keystore','signing.keystore','-storepass','android','-keypass','android',
            '-alias','awqat-local','-dname','CN=Awqat local installation,O=Awqat','-keyalg','RSA',
            '-keysize','2048','-validity','10000')
        New-Item -Path (Split-Path $keyPath -Parent) -ItemType Directory -Force | Out-Null
        Copy-Item -LiteralPath 'signing.keystore' -Destination $keyPath
    }
    $java = Join-Path $JavaHome 'bin/java.exe'
    Invoke-Checked $java @('-jar','apksigner.jar','sign','--ks','signing.keystore',
        '--ks-key-alias','awqat-local','--ks-pass','pass:android','--key-pass','pass:android',
        '--out','awqat.apk','aligned.apk')
    Invoke-Checked $java @('-jar','apksigner.jar','verify','--verbose','awqat.apk')
    Invoke-Checked (Join-Path $tools 'zipalign.exe') @('-c','-P','16','4','awqat.apk')
    New-Item -Path (Split-Path $Output -Parent) -ItemType Directory -Force | Out-Null
    Copy-Item -LiteralPath 'awqat.apk' -Destination $Output -Force
    Get-Item -LiteralPath $Output
    if (!$WithoutGoogleDrive -and (Split-Path $Output -Leaf) -eq $releaseName -and
            (Split-Path $Output -Parent) -eq $artifacts) {
        Remove-OlderApkReleases $artifacts
    }
} finally {
    Pop-Location
    # Count only a newly created, verified temporary build directory as a cleanup target.
    $resolved = (Resolve-Path -LiteralPath $stage).Path
    $temp = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd([IO.Path]::DirectorySeparatorChar)
    if ((Split-Path $resolved -Parent) -eq $temp -and (Split-Path $resolved -Leaf) -like 'awqat-build-*') {
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}
