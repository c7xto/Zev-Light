<#
.SYNOPSIS
Tests, builds and signs the Zev Light APK with the plain Android SDK tools (no Gradle, no libraries).

.DESCRIPTION
Steps: phrase-matcher tests (plain java) -> aapt2 compile/link -> javac -> d8 -> add classes.dex
-> zipalign -> apksigner sign -> apksigner verify -> permission check. Output: build\ZevLight-<version>.apk

Tool locations come from environment variables (defaults in brackets):
  JAVA_HOME                      JDK 17 folder [java, javac and jar from PATH]
  ANDROID_HOME                   Android SDK folder [ANDROID_SDK_ROOT, then %LOCALAPPDATA%\Android\Sdk]
  ANDROID_BUILD_TOOLS            build-tools version [36.0.0]
  ANDROID_PLATFORM               SDK platform [android-36]
  MATHSALARM_KEYSTORE            release keystore, shared with Maths Alarm
                                 [<folder next to the SDK>\keys\mathsalarm-release.keystore]
  MATHSALARM_KEY_ALIAS           key alias [mathsalarm]
  MATHSALARM_KEYSTORE_PASS_FILE  file whose first line is the keystore password
                                 [mathsalarm-release.pass in the keystore's folder]
The password is read by apksigner from the file; this script never prints it.

.PARAMETER TestOnly
Only run the phrase-matcher tests.

.PARAMETER SkipTests
Build without running the tests first.
#>
param([switch]$TestOnly, [switch]$SkipTests)

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot

function Get-Setting([string]$name, [string]$default) {
    $value = [Environment]::GetEnvironmentVariable($name)
    if ($value) { return $value } else { return $default }
}

# Runs a native tool, shows its output, stops the build if it fails.
function Invoke-Tool {
    param([string]$exe)
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    & $exe @args 2>&1 | ForEach-Object { "$_" }
    $code = $LASTEXITCODE
    $ErrorActionPreference = $previous
    if ($code -ne 0) { throw "$([IO.Path]::GetFileName($exe)) failed with exit code $code" }
}

function Assert-Path([string]$path, [string]$what) {
    if (-not (Test-Path $path)) { throw "$what not found: $path (see the environment variables at the top of build.ps1)" }
}

# ---- tools ----
$javaHome = Get-Setting 'JAVA_HOME' ''
if ($javaHome) {
    $env:JAVA_HOME = $javaHome
    $env:PATH = "$javaHome\bin;$env:PATH"   # d8.bat and apksigner.bat need java too (this process only)
}
$sdk = Get-Setting 'ANDROID_HOME' (Get-Setting 'ANDROID_SDK_ROOT' "$env:LOCALAPPDATA\Android\Sdk")
$buildTools = Join-Path $sdk ("build-tools\" + (Get-Setting 'ANDROID_BUILD_TOOLS' '36.0.0'))
$androidJar = Join-Path $sdk ("platforms\" + (Get-Setting 'ANDROID_PLATFORM' 'android-36') + "\android.jar")
$aapt2 = "$buildTools\aapt2.exe"; $aapt = "$buildTools\aapt.exe"; $zipalign = "$buildTools\zipalign.exe"
$d8 = "$buildTools\d8.bat"; $apksigner = "$buildTools\apksigner.bat"

$build = Join-Path $root 'build'
if (Test-Path $build) { Remove-Item -Recurse -Force $build }
New-Item -ItemType Directory -Force "$build\gen", "$build\classes", "$build\dex", "$build\test" | Out-Null

# ---- 1. phrase-matcher tests (plain Java, no Android) ----
if (-not $SkipTests) {
    Write-Host '== Phrase-matcher tests'
    Invoke-Tool javac -source 8 -target 8 '-Xlint:-options' -encoding UTF-8 -d "$build\test" `
        "$root\src\app\zevlight\CommandMatcher.java" "$root\test\app\zevlight\CommandMatcherTest.java"
    Invoke-Tool java -cp "$build\test" app.zevlight.CommandMatcherTest
}
if ($TestOnly) { return }

Assert-Path $androidJar 'android.jar'
Assert-Path $aapt2 'aapt2'
$keystoreDefault = Join-Path (Split-Path $sdk -Parent) 'keys\mathsalarm-release.keystore'
$keystore = Get-Setting 'MATHSALARM_KEYSTORE' $keystoreDefault
$passFile = Get-Setting 'MATHSALARM_KEYSTORE_PASS_FILE' (Join-Path (Split-Path $keystore -Parent) 'mathsalarm-release.pass')
$alias = Get-Setting 'MATHSALARM_KEY_ALIAS' 'mathsalarm'
Assert-Path $keystore 'Release keystore'
Assert-Path $passFile 'Keystore password file'

$manifest = "$root\AndroidManifest.xml"
$version = ([xml](Get-Content -Raw $manifest)).manifest.versionName
$apk = "$build\ZevLight-$version.apk"

# ---- 2. resources ----
Write-Host '== Resources'
Invoke-Tool $aapt2 compile --dir "$root\res" -o "$build\res.zip"
Invoke-Tool $aapt2 link -I $androidJar --manifest $manifest --java "$build\gen" -o "$build\app.unsigned.apk" "$build\res.zip"

# ---- 3. Java -> dex ----
Write-Host '== Compile'
$sources = @(Get-ChildItem "$root\src", "$build\gen" -Recurse -Filter *.java | ForEach-Object { $_.FullName })
Invoke-Tool javac -source 8 -target 8 '-Xlint:-options' '-Xlint:unchecked' -encoding UTF-8 -bootclasspath "$androidJar;$buildTools\core-lambda-stubs.jar" -d "$build\classes" @sources
Invoke-Tool jar --create --file "$build\classes.jar" -C "$build\classes" .
Invoke-Tool $d8 --release --min-api 26 --lib $androidJar --output "$build\dex" "$build\classes.jar"

# ---- 4. package, align, sign ----
Write-Host '== Package and sign'
Push-Location "$build\dex"
try { Invoke-Tool $aapt add "$build\app.unsigned.apk" classes.dex } finally { Pop-Location }
Invoke-Tool $zipalign -f -p 4 "$build\app.unsigned.apk" "$build\app.aligned.apk"
Invoke-Tool $apksigner sign --ks $keystore --ks-key-alias $alias --ks-pass "file:$passFile" `
    --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false `
    --out $apk "$build\app.aligned.apk"

# ---- 5. checks ----
Write-Host '== Verify'
Invoke-Tool $apksigner verify --verbose --print-certs $apk
Invoke-Tool $zipalign -c -p 4 $apk
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead($apk)
try {
    $arsc = $zip.Entries | Where-Object { $_.FullName -eq 'resources.arsc' }
    if (-not $arsc -or $arsc.CompressedLength -ne $arsc.Length) { throw 'resources.arsc must be stored uncompressed (Android 11+ refuses to install otherwise)' }
    if (-not ($zip.Entries | Where-Object { $_.FullName -eq 'classes.dex' })) { throw 'classes.dex missing from the APK' }
} finally { $zip.Dispose() }

# The privacy promise: microphone only, never internet.
$permissions = @(& $aapt dump permissions $apk | Select-String "uses-permission: name='([^']+)'" | ForEach-Object { $_.Matches[0].Groups[1].Value })
Write-Host ("Permissions: " + ($permissions -join ', '))
if (($permissions -join ',') -ne 'android.permission.RECORD_AUDIO') { throw "Unexpected permissions in the APK: $($permissions -join ', ')" }

$size = (Get-Item $apk).Length
$sha = (Get-FileHash -Algorithm SHA256 $apk).Hash
Write-Host ("Built {0} ({1:N0} bytes)`nSHA-256 {2}" -f $apk, $size, $sha)
