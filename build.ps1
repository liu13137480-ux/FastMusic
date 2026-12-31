# FastMusic build script (open-source portable version)
# aapt2 -> javac -> R8 -> merge dex -> zipalign -> apksigner
# Requires: PowerShell 7, JDK 8+, Android SDK, Python 3 on PATH.
param(
    [string]$SdkRoot = $(
        if ($env:ANDROID_HOME) { $env:ANDROID_HOME }
        elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT }
        else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
    ),
    [string]$BuildToolsVersion = '',
    [string]$Platform = 'android-34',
    [string]$BuildDir = (Join-Path ([System.IO.Path]::GetTempPath()) 'fastmusic_build'),
    [string]$Keystore = $env:FASTMUSIC_KEYSTORE,
    [string]$KeyAlias = $env:FASTMUSIC_KEY_ALIAS,
    [string]$StorePass = $env:FASTMUSIC_STORE_PASS,
    [string]$KeyPass = $env:FASTMUSIC_KEY_PASS
)
$ErrorActionPreference = 'Stop'

$SRC_DIR = $PSScriptRoot
$BUILD   = $BuildDir
$APP_VER = '0.0.62'
$APP_CODE = 62

if (-not (Test-Path -LiteralPath $SdkRoot)) {
    throw "Android SDK not found: $SdkRoot. Set ANDROID_HOME or pass -SdkRoot."
}
if ($BUILD.TrimEnd('\', '/').Length -lt 4) { throw "Refusing unsafe build dir: $BUILD" }

$btRoot = Join-Path $SdkRoot 'build-tools'
if (-not $BuildToolsVersion) {
    $btDirs = Get-ChildItem -Directory $btRoot -ErrorAction SilentlyContinue | Sort-Object { [version]($_.Name -replace '[^0-9.]', '') } -Descending
    if (-not $btDirs) { throw "No build-tools found under $btRoot" }
    $BT = $btDirs[0].FullName
} else {
    $BT = Join-Path $btRoot $BuildToolsVersion
}
$AAPT2 = Join-Path $BT 'aapt2.exe'
$ZIPALIGN = Join-Path $BT 'zipalign.exe'
$APKSIGNER = Join-Path $BT 'apksigner.bat'

$platformsRoot = Join-Path $SdkRoot 'platforms'
$ANDROID_JAR = Join-Path $platformsRoot "$Platform\android.jar"
if (-not (Test-Path -LiteralPath $ANDROID_JAR)) {
    $platDirs = Get-ChildItem -Directory $platformsRoot -ErrorAction SilentlyContinue | Sort-Object Name -Descending
    if (-not $platDirs) { throw "No Android platform found under $platformsRoot" }
    $ANDROID_JAR = Join-Path $platDirs[0].FullName 'android.jar'
}

$R8_JAR = Join-Path $SdkRoot 'cmdline-tools\latest\lib\r8.jar'
if (-not (Test-Path -LiteralPath $R8_JAR)) {
    $r8 = Get-ChildItem -Path (Join-Path $SdkRoot 'cmdline-tools') -Recurse -Filter 'r8.jar' -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $r8) { throw "r8.jar not found. Install Android cmdline-tools or pass a complete Android SDK." }
    $R8_JAR = $r8.FullName
}
$ZXING_JAR = Join-Path $SRC_DIR 'libs\core-3.5.3.jar'

foreach ($exe in @($AAPT2, $ZIPALIGN, $APKSIGNER)) {
    if (-not (Test-Path -LiteralPath $exe)) { throw "Missing build tool: $exe" }
}

if (Test-Path -LiteralPath $BUILD) { Remove-Item -LiteralPath $BUILD -Recurse -Force }
foreach ($d in 'src','res','assets','compiled','out','classes','dex','gen') {
    New-Item -ItemType Directory -Path (Join-Path $BUILD $d) -Force | Out-Null
}

Copy-Item (Join-Path $SRC_DIR 'src\*') (Join-Path $BUILD 'src') -Recurse -Force
Copy-Item (Join-Path $SRC_DIR 'res\*') (Join-Path $BUILD 'res') -Recurse -Force
if (Test-Path (Join-Path $SRC_DIR 'assets')) {
    Copy-Item (Join-Path $SRC_DIR 'assets\*') (Join-Path $BUILD 'assets') -Recurse -Force
}
Copy-Item (Join-Path $SRC_DIR 'AndroidManifest.xml') $BUILD -Force

Write-Host '==> aapt2 compile'
& $AAPT2 compile --dir (Join-Path $BUILD 'res') -o (Join-Path $BUILD 'compiled')
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }

Write-Host '==> aapt2 link'
$linkArgs = @(
    'link',
    '-o', (Join-Path $BUILD 'out\base.apk'),
    '-I', $ANDROID_JAR,
    '--manifest', (Join-Path $BUILD 'AndroidManifest.xml'),
    '--min-sdk-version', '19',
    '--target-sdk-version', '34',
    '--version-code', "$APP_CODE",
    '--version-name', $APP_VER,
    '--replace-version',
    '--java', (Join-Path $BUILD 'gen'),
    '--auto-add-overlay',
    '-A', (Join-Path $BUILD 'assets')
)
$linkArgs += (Get-ChildItem (Join-Path $BUILD 'compiled\*.flat') | ForEach-Object { $_.FullName })
& $AAPT2 @linkArgs
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }

Write-Host '==> javac'
Push-Location $BUILD
Get-ChildItem -Path 'src','gen' -Recurse -Filter '*.java' | ForEach-Object { $_.FullName } |
    Set-Content -Encoding ASCII 'sources.txt'
$srcText = Get-Content -Raw -Encoding UTF8 'sources.txt'
if ($srcText -match 'error:|错误:') { throw 'source scan failed' }
$prevEAP = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
& javac --release 8 -encoding UTF-8 -nowarn -cp "$ANDROID_JAR;$ZXING_JAR" -d classes '@sources.txt' 2>&1 | Tee-Object -FilePath 'javac.log'
$javacExit = $LASTEXITCODE
$ErrorActionPreference = $prevEAP
if ($javacExit -ne 0) { Pop-Location; throw 'javac failed' }

Write-Host '==> r8'
& jar cf app-classes.jar -C classes .
if ($LASTEXITCODE -ne 0) { Pop-Location; throw 'jar failed' }
& java -Xmx2g -cp $R8_JAR com.android.tools.r8.R8 `
    --release --min-api 19 `
    --lib $ANDROID_JAR `
    --lib $ZXING_JAR `
    --output (Join-Path $BUILD 'dex') `
    --pg-conf (Join-Path $SRC_DIR 'r8-rules.txt') `
    (Join-Path $BUILD 'app-classes.jar') $ZXING_JAR
if ($LASTEXITCODE -ne 0) { Pop-Location; throw 'r8 failed' }
Pop-Location

Write-Host '==> package'
$mergeScript = @'
import glob, os, shutil, sys, zipfile
b = sys.argv[1]
base = os.path.join(b, 'out', 'base.apk')
tmp = os.path.join(b, 'out', 'merged.apk')
with zipfile.ZipFile(base) as zin, zipfile.ZipFile(tmp, 'w', zipfile.ZIP_DEFLATED) as zout:
    for item in zin.infolist():
        data = zin.read(item.filename)
        store = item.filename in ('resources.arsc', 'AndroidManifest.xml')
        zi = zipfile.ZipInfo(item.filename, date_time=item.date_time)
        zi.compress_type = zipfile.ZIP_STORED if store else zipfile.ZIP_DEFLATED
        zout.writestr(zi, data)
    for dex in sorted(glob.glob(os.path.join(b, 'dex', 'classes*.dex'))):
        zi = zipfile.ZipInfo(os.path.basename(dex), date_time=(2026, 12, 24, 12, 0, 0))
        zi.compress_type = zipfile.ZIP_DEFLATED
        with open(dex, 'rb') as f:
            zout.writestr(zi, f.read())
shutil.move(tmp, base)
print('merged apk entries ok')
'@
$mergeScript | & python - $BUILD
if ($LASTEXITCODE -ne 0) { throw 'merge dex failed' }

Write-Host '==> zipalign'
& $ZIPALIGN -f -p 4 (Join-Path $BUILD 'out\base.apk') (Join-Path $BUILD 'out\aligned.apk')
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

Write-Host '==> apksigner'
$OUT_DIR = Join-Path $SRC_DIR 'out'
New-Item -ItemType Directory -Path $OUT_DIR -Force | Out-Null
$APK = Join-Path $OUT_DIR ("FastMusic-$APP_VER.apk")
if (-not $Keystore) {
    $Keystore = Join-Path $SRC_DIR 'syskey\debug.keystore'
}
if (-not (Test-Path -LiteralPath $Keystore)) {
    throw "Keystore not found. Create your own signing key and pass -Keystore/-KeyAlias/-StorePass/-KeyPass or set FASTMUSIC_* environment variables. Do not commit private keys."
}
if (-not $StorePass) { throw 'Missing keystore password. Set FASTMUSIC_STORE_PASS or pass -StorePass.' }
if (-not $KeyPass) { $KeyPass = $StorePass }
if (-not $KeyAlias) { throw 'Missing key alias. Set FASTMUSIC_KEY_ALIAS or pass -KeyAlias.' }
& $APKSIGNER sign --ks $Keystore --ks-key-alias $KeyAlias --ks-pass "pass:$StorePass" --key-pass "pass:$KeyPass" --min-sdk-version 19 --v1-signing-enabled true --v2-signing-enabled true --out $APK (Join-Path $BUILD 'out\aligned.apk')
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }

& $APKSIGNER verify --print-certs $APK | Select-Object -First 4
$fi = Get-Item $APK
Write-Host ("APK: {0}  {1} bytes  ({2:N1} KB)" -f $fi.FullName, $fi.Length, ($fi.Length / 1024))
