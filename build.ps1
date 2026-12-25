# FastMusic build script
# aapt2 -> javac -> R8 -> merge dex -> zipalign -> sign (platform key)
$ErrorActionPreference = 'Stop'

$SRC_DIR = $PSScriptRoot
$BUILD   = 'D:\fastmusic_build'
$APP_VER = '0.0.13'
$APP_CODE = 13

$SDK = 'C:\asdk'
$BT = Join-Path $SDK 'build-tools\36.1.0'
$ANDROID_JAR = Join-Path $SDK 'platforms\android-34\android.jar'
$AAPT2 = Join-Path $BT 'aapt2.exe'
$D8 = Join-Path $BT 'd8.bat'
$ZIPALIGN = Join-Path $BT 'zipalign.exe'
$APKSIGNER = Join-Path $BT 'apksigner.bat'
$R8_JAR = Join-Path $SDK 'cmdline-tools\latest\lib\r8.jar'
$ZXING_JAR = Join-Path $SRC_DIR 'libs\core-3.5.3.jar'

if (Test-Path $BUILD) { Remove-Item $BUILD -Recurse -Force }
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
& javac --release 8 -encoding UTF-8 -nowarn -cp "$ANDROID_JAR;$ZXING_JAR" -d classes '@sources.txt' 2>&1 | Tee-Object -FilePath 'javac.log'
if ($LASTEXITCODE -ne 0) { Pop-Location; throw 'javac failed' }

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

Write-Host '==> apksigner (platform key)'
$OUT_DIR = Join-Path $SRC_DIR 'out'
New-Item -ItemType Directory -Path $OUT_DIR -Force | Out-Null
$APK = Join-Path $OUT_DIR ("FastMusic-$APP_VER.apk")
& $APKSIGNER sign --key (Join-Path $SRC_DIR 'syskey\platform.pk8') `
    --cert (Join-Path $SRC_DIR 'syskey\platform.x509.pem') `
    --out $APK (Join-Path $BUILD 'out\aligned.apk')
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }

& $APKSIGNER verify --print-certs $APK | Select-Object -First 4
$fi = Get-Item $APK
Write-Host ("APK: {0}  {1} bytes  ({2:N1} KB)" -f $fi.FullName, $fi.Length, ($fi.Length / 1024))

