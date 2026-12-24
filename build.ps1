# Tests and builds EX2-Data.apk. Needs a JDK (17 or newer) and the Android SDK (platform 28, build-tools 35.0.0).
param([string]$Sdk = "$env:USERPROFILE\android-sdk", [string]$Jdk = $env:JAVA_HOME)
$ErrorActionPreference = 'Stop'
if (-not $Jdk) { # Minecraft's Java includes a compiler
    $Jdk = Get-ChildItem "$env:LOCALAPPDATA\Packages\Microsoft.4297127D64EC6_8wekyb3d8bbwe\LocalCache\Local\runtime\*\windows-x64\*\bin\javac.exe" -ErrorAction SilentlyContinue |
        Select-Object -First 1 | ForEach-Object { $_.Directory.Parent.FullName }
}
if (-not $Jdk) { throw 'No JDK found. Pass -Jdk <folder>.' }
$bin = "$Jdk\bin"; $bt = "$Sdk\build-tools\35.0.0"; $android = "$Sdk\platforms\android-28\android.jar"
Set-Location $PSScriptRoot
function Invoke-Tool { param([string]$Exe, [string[]]$Arguments)
    & $Exe @Arguments; if ($LASTEXITCODE -ne 0) { throw "$(Split-Path $Exe -Leaf) failed" } }

if (Test-Path build) { Remove-Item build -Recurse -Force }
'classes', 'test', 'dex' | ForEach-Object { New-Item -ItemType Directory "build\$_" | Out-Null }
$src = Get-ChildItem src -Recurse -Filter *.java | ForEach-Object { $_.FullName }
$common = '-encoding', 'UTF-8', '-Xlint:-options', '-source', '8', '-target', '8', '-bootclasspath', "$android;$bt\core-lambda-stubs.jar"
Invoke-Tool "$bin\javac.exe" ($common + '-d', 'build\classes' + $src)
$pure = 'Field', 'CarState', 'VhalDecoder', 'CanDecoder', 'RoadcastClient', 'Csv', 'Preset', 'SoundSettings', 'Pedal', 'Gearbox', 'Synth', 'SoundInput', 'EnergyLog', 'Camera', 'CarModel', 'Paint3D', 'Release' | ForEach-Object { "src\com\ex2\cardata\$_.java" }
Invoke-Tool "$bin\javac.exe" (@('-encoding', 'UTF-8', '-d', 'build\test') + $pure + 'test\Tests.java' + 'test\SoundTests.java')
Invoke-Tool "$bin\java.exe" @('-cp', 'build\test;assets', 'com.ex2.cardata.Tests')
Invoke-Tool "$bin\java.exe" @('-cp', 'build\test;assets', 'com.ex2.cardata.SoundTests')

Invoke-Tool "$bt\aapt2.exe" @('compile', '--dir', 'res', '-o', 'build\res.zip')
Invoke-Tool "$bt\aapt2.exe" @('link', '-I', $android, '--manifest', 'AndroidManifest.xml', '-o', 'build\app.apk', 'build\res.zip')
$classes = Get-ChildItem build\classes -Recurse -Filter *.class | ForEach-Object { $_.FullName }
Invoke-Tool "$bin\java.exe" (@('-cp', "$bt\lib\d8.jar", 'com.android.tools.r8.D8', '--min-api', '28', '--lib', $android, '--output', 'build\dex') + $classes)
Invoke-Tool "$bin\jar.exe" @('uf', 'build\app.apk', '-C', 'build\dex', 'classes.dex', '-C', 'assets', 'com/ex2/cardata/car.bin')
Invoke-Tool "$bt\zipalign.exe" @('-f', '4', 'build\app.apk', 'build\aligned.apk')

# Keep debug.keystore: updates install over the old version only when signed with the same key.
if (-not (Test-Path debug.keystore)) {
    throw 'debug.keystore is missing. It is not in the GitHub repository. Copy it here from your own backup: with a new key the car refuses the update.'
}
Invoke-Tool "$bin\java.exe" @('--enable-native-access=ALL-UNNAMED', '-jar', "$bt\lib\apksigner.jar", 'sign', '--ks', 'debug.keystore', '--ks-pass', 'pass:android',
    '--out', 'EX2-Data.apk', 'build\aligned.apk')
Invoke-Tool "$bin\java.exe" @('--enable-native-access=ALL-UNNAMED', '-jar', "$bt\lib\apksigner.jar", 'verify', '--print-certs', 'EX2-Data.apk')

# update.txt tells the app in the car that this version exists.
[xml]$manifest = Get-Content AndroidManifest.xml
$sha = (Get-FileHash EX2-Data.apk -Algorithm SHA256).Hash.ToLower()
[IO.File]::WriteAllText("$PSScriptRoot\update.txt", "version=$($manifest.manifest.versionCode)`nname=$($manifest.manifest.versionName)`nsha256=$sha`n")
Get-Item EX2-Data.apk | Select-Object Name, Length
