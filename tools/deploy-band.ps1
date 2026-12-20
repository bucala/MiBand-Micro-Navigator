<#
.SYNOPSIS
  Zostaví Vela appku (vela/) a nahrá ju do Mi Bandu cez telefón, alebo do emulátora z AIoT IDE.

.DESCRIPTION
  -Target Band (predvolené):
    1. npm run build vo vela/ (-Bump najprv zvýši versionCode – náramok inak drží starú verziu)
    2. jednorazovo skompiluje tools/band-launcher/LaunchFragment.java -> launch.dex a nahrá ho do telefónu
    3. nahrá .rpk do /sdcard/Xiaomi-band/
    4. otvorí skrytú stránku "Third App Support" v Mi Fitness (app_process + launch.dex)
    5. vyplní package name a ťukne "install third app"
    6. TY v otvorenom výbere súborov ťukneš na sk_miband_navigator.rpk
  -Target Emulator:
    nahrá .rpk do bežiaceho Vela emulátora (spusti ho najprv v AIoT IDE) a spustí appku cez vapp.

  Postup prevzatý z https://github.com/oryonatan/xiaomi-band-development (MIT), prepísaný pre Windows
  (bez bash/python, s kontrolou zadaného package name namiesto triku pre Samsung klávesnicu).

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File tools\deploy-band.ps1 -Bump
.EXAMPLE
  powershell -ExecutionPolicy Bypass -File tools\deploy-band.ps1 -Target Emulator
#>
param(
  [ValidateSet("Band", "Emulator")] [string]$Target = "Band",
  [string]$Serial = "",
  [switch]$NoBuild,
  [switch]$Bump,
  [switch]$Uninstall
)
$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$Vela = Join-Path $Root "vela"
$Manifest = Join-Path $Vela "src\manifest.json"

# ---------- nástroje ----------
function Get-Sdk {
  foreach ($p in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, (Join-Path $env:LOCALAPPDATA "Android\Sdk"))) {
    if ($p -and (Test-Path $p)) { return $p }
  }
  throw "Nenašiel som Android SDK. Nastav ANDROID_HOME (Android Studio -> Settings -> Android SDK -> cesta)."
}
$Sdk = Get-Sdk
$Adb = Join-Path $Sdk "platform-tools\adb.exe"
if (-not (Test-Path $Adb)) { throw "Chýba adb: $Adb (Android Studio -> SDK Manager -> SDK Tools -> Platform-Tools)" }

function Invoke-Adb { & $Adb @script:AdbArgs @args }

# ---------- zariadenie ----------
$devices = & $Adb devices | Select-Object -Skip 1 | Where-Object { $_ -match "\tdevice$" } | ForEach-Object { ($_ -split "\t")[0] }
if (-not $Serial) {
  if ($Target -eq "Emulator") { $Serial = $devices | Where-Object { $_ -like "emulator-*" } | Select-Object -First 1 }
  else { $Serial = $devices | Where-Object { $_ -notlike "emulator-*" } | Select-Object -First 1 }
}
if (-not $Serial) {
  if ($Target -eq "Emulator") { throw "Nebeží Vela emulátor. Spusti ho v AIoT IDE." }
  throw "Telefón nie je pripojený cez ADB. Zapni Ladenie USB, pripoj kábel a na telefóne povoľ tento počítač."
}
$script:AdbArgs = @("-s", $Serial)
Write-Host "==> Zariadenie: $Serial"

# ---------- manifest / verzia ----------
$manifestText = Get-Content $Manifest -Raw -Encoding UTF8
$Pkg = ($manifestText | ConvertFrom-Json).package
if ($Bump) {
  $code = [int]([regex]::Match($manifestText, '"versionCode"\s*:\s*(\d+)').Groups[1].Value) + 1
  $manifestText = [regex]::Replace($manifestText, '("versionCode"\s*:\s*)\d+', "`${1}$code")
  [IO.File]::WriteAllText($Manifest, $manifestText, (New-Object Text.UTF8Encoding $false))
  Write-Host "==> versionCode -> $code"
}

# ---------- build ----------
if (-not $NoBuild) {
  Write-Host "==> Build .rpk"
  Push-Location $Vela
  try {
    if (-not (Test-Path "node_modules")) { npm install --no-audit --no-fund; if ($LASTEXITCODE) { throw "npm install zlyhal" } }
    npm run build; if ($LASTEXITCODE) { throw "Build zlyhal" }
  } finally { Pop-Location }
  if (-not (Test-Path (Join-Path $Vela "sign\debug\private.pem"))) {
    Write-Warning "vela\sign\debug chýba -> .rpk je podpísaný predvoleným kľúčom toolkitu. Zobrazenie pôjde, spojenie s APK nie (spusti tools\make-signing.ps1)."
  }
}
$Rpk = Get-ChildItem (Join-Path $Vela "dist") -Filter "*.rpk" | Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $Rpk) { throw "V vela\dist nie je žiadny .rpk" }
Write-Host "==> RPK: $($Rpk.Name)"

# ======================================================================
if ($Target -eq "Emulator") {
  $dir = "/data/quickapp/app"
  Invoke-Adb push $Rpk.FullName "$dir/$Pkg.rpk" | Out-Null
  Invoke-Adb shell "unzip -o $dir/$Pkg.rpk -d $dir/$Pkg" | Out-Null
  Invoke-Adb shell "vapp app/$Pkg &" | Out-Null
  Write-Host "==> Spustené v emulátore."
  return
}

# ---------- launch.dex ----------
$DeviceDex = "/data/local/tmp/launch.dex"
Invoke-Adb shell "test -f $DeviceDex && echo yes" | Out-String | Set-Variable hasDex
if ($hasDex -notmatch "yes") {
  Write-Host "==> Kompilujem launch.dex (len prvýkrát)"
  $javac = @((Join-Path $env:ProgramFiles "Android\Android Studio\jbr\bin\javac.exe"),
             $(if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin\javac.exe" })) |
           Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
  if (-not $javac) { $javac = (Get-Command javac -ErrorAction SilentlyContinue).Source }
  if (-not $javac) { throw "Nenašiel som javac (Android Studio\jbr\bin). Nastav JAVA_HOME." }
  $androidJar = Get-ChildItem (Join-Path $Sdk "platforms") -Directory | Sort-Object { [int]($_.Name -replace '\D', '') } |
                Select-Object -Last 1 | ForEach-Object { Join-Path $_.FullName "android.jar" }
  $d8 = Get-ChildItem (Join-Path $Sdk "build-tools") -Directory | Sort-Object { [version]($_.Name -replace '[^\d.]', '') } |
        Select-Object -Last 1 | ForEach-Object { Join-Path $_.FullName "d8.bat" }
  if (-not (Test-Path $androidJar)) { throw "Chýba android.jar (SDK Manager -> SDK Platforms)" }
  if (-not (Test-Path $d8)) { throw "Chýba d8.bat (SDK Manager -> SDK Tools -> Build-Tools)" }
  $tmp = Join-Path $env:TEMP "mibandnav-launcher"
  Remove-Item $tmp -Recurse -Force -ErrorAction SilentlyContinue
  New-Item -ItemType Directory -Force (Join-Path $tmp "classes"), (Join-Path $tmp "dex") | Out-Null
  & $javac -source 8 -target 8 -bootclasspath $androidJar -d (Join-Path $tmp "classes") (Join-Path $PSScriptRoot "band-launcher\LaunchFragment.java")
  if ($LASTEXITCODE) { throw "javac zlyhal" }
  & $d8 (Join-Path $tmp "classes\LaunchFragment.class") --output (Join-Path $tmp "dex")
  if ($LASTEXITCODE) { throw "d8 zlyhal" }
  Invoke-Adb push (Join-Path $tmp "dex\classes.dex") $DeviceDex | Out-Null
}

# ---------- RPK do telefónu ----------
$RpkName = ($Pkg -replace '\.', '_') + ".rpk"
Invoke-Adb shell "mkdir -p /sdcard/Xiaomi-band" | Out-Null
Invoke-Adb push $Rpk.FullName "/sdcard/Xiaomi-band/$RpkName" | Out-Null

# ---------- skrytá stránka Mi Fitness ----------
$apk = (Invoke-Adb shell "pm path com.xiaomi.wearable" | Select-Object -First 1)
if (-not $apk) { throw "Medzinárodná Mi Fitness (com.xiaomi.wearable) nie je nainštalovaná." }
$apk = $apk.Trim() -replace '^package:', ''
Write-Host "==> Otváram Third App Support v Mi Fitness"
$res = Invoke-Adb shell "CLASSPATH=$DeviceDex app_process / LaunchFragment $apk" 2>&1 | Out-String
if ($res -notmatch "SUCCESS") {
  throw "Stránku sa nepodarilo otvoriť:`n$res`nAk je to NoSuchMethodException/ClassNotFound, táto verzia Mi Fitness má iné obfuskované mená – použi AstroBox / Notify."
}
Start-Sleep -Seconds 4

# ---------- automatizácia UI ----------
function Get-Ui {
  Invoke-Adb shell "uiautomator dump /sdcard/mbn_ui.xml" | Out-Null
  [xml](Invoke-Adb exec-out "cat /sdcard/mbn_ui.xml" | Out-String)
}
function Get-Center($node) {
  $m = [regex]::Match($node.bounds, '\[(\d+),(\d+)\]\[(\d+),(\d+)\]')
  "{0} {1}" -f (([int]$m.Groups[1].Value + [int]$m.Groups[3].Value) / 2), (([int]$m.Groups[2].Value + [int]$m.Groups[4].Value) / 2)
}
function Find-Node($ui, [string]$pattern) {
  $ui.SelectNodes("//node") | Where-Object { $_.text -match $pattern -or $_.class -match $pattern } | Select-Object -First 1
}
function Tap($pattern) {
  $n = Find-Node (Get-Ui) $pattern
  if (-not $n) { return $false }
  Invoke-Adb shell "input tap $(Get-Center $n)" | Out-Null
  Start-Sleep -Milliseconds 1200
  return $true
}

Write-Host "==> Zadávam package $Pkg"
if (-not (Tap "click to input package name")) { throw "Na stránke chýba tlačidlo 'click to input package name' – dokonči ručne na telefóne." }
Tap "android.widget.EditText" | Out-Null
Invoke-Adb shell "input text $Pkg" | Out-Null
Start-Sleep -Milliseconds 500
$typed = (Find-Node (Get-Ui) "android.widget.EditText").text
if ($typed -ne $Pkg) {
  # niektoré klávesnice vkladajú medzeru za bodku
  Write-Warning "Klávesnica zapísala '$typed' namiesto '$Pkg'. Oprav text na telefóne, potom stlač Enter tu."
  Read-Host | Out-Null
}
if (-not (Tap "^(OK|Ok|确定|Potvrdiť)$")) { Write-Warning "Nenašiel som OK – ťukni ho ručne a stlač Enter."; Read-Host | Out-Null }

if ($Uninstall) {
  Write-Host "==> Odinštalujem starú verziu"
  Tap "uninstall third app" | Out-Null
  Start-Sleep -Seconds 5
}
Write-Host "==> install third app"
if (-not (Tap "install third app")) { throw "Nenašiel som 'install third app'." }

Write-Host ""
Write-Host "==> Na telefóne sa otvoril výber súborov (priečinok Xiaomi-band)." -ForegroundColor Green
Write-Host "    Ťukni na $RpkName – Mi Fitness ho pošle do náramku (môže to trvať pol minúty)."
