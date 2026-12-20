# Dekompiluje Mi Fitness (APK stiahnute z telefonu) cez jadx a vypise
# tabulku deep-link akcii RouterActivity (mi.fitness://localhost/d?action=...).
# Pouzitie: .\tools\mifit-routes.ps1 [-Serial RSIV...]   (len na analyzu, nic nemeni)
param([string]$Serial = '')
$ErrorActionPreference = 'Stop'
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
$work = "$env:TEMP\mifit"
$jadxVer = '1.5.1'
$jadxDir = "$env:TEMP\jadx-$jadxVer"
$outDir = "$work\src"
New-Item -ItemType Directory -Force $work | Out-Null

$sArgs = @(); if ($Serial) { $sArgs = @('-s', $Serial) }
if (-not (Get-ChildItem $work -Filter *.apk -ErrorAction SilentlyContinue)) {
  Write-Host 'Stahujem APK Mi Fitness z telefonu...'
  foreach ($p in (& $adb @sArgs shell pm path com.xiaomi.wearable)) {
    & $adb @sArgs pull ($p -replace '^package:','').Trim() $work | Out-Null
  }
}

if (-not (Test-Path "$jadxDir\bin\jadx.bat")) {
  Write-Host "Stahujem jadx $jadxVer..."
  $zip = "$env:TEMP\jadx-$jadxVer.zip"
  Invoke-WebRequest "https://github.com/skylot/jadx/releases/download/v$jadxVer/jadx-$jadxVer.zip" -OutFile $zip -UseBasicParsing
  Expand-Archive $zip $jadxDir -Force
}

if (-not $env:JAVA_HOME) {
  foreach ($j in @("$env:ProgramFiles\Android\Android Studio\jbr", "$env:ProgramFiles\Android\Android Studio\jre")) {
    if (Test-Path "$j\bin\java.exe") { $env:JAVA_HOME = $j; break }
  }
}
if (-not $env:JAVA_HOME) { throw 'Nenasiel som Javu (JAVA_HOME ani Android Studio jbr).' }

if (-not (Test-Path $outDir)) {
  Write-Host 'Dekompilujem (moze trvat 5-15 min)...'
  $env:JAVA_OPTS = '-Xmx12g'
  $apks = (Get-ChildItem $work -Filter *.apk | ForEach-Object FullName)
  $old = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
  & "$jadxDir\bin\jadx.bat" --no-res --show-bad-code -j 8 -d $outDir @apks 2>&1 | Select-Object -Last 3
  $ErrorActionPreference = $old
}

Write-Host 'Hladam router tabulku...'
$files = Get-ChildItem "$outDir\sources" -Recurse -Filter *.java |
  Select-String -SimpleMatch '"check_my_events"', '"menstruation_home"', '"app_home"' -List |
  ForEach-Object Path | Sort-Object -Unique
$report = foreach ($f in $files) {
  "===== $f"
  Select-String -Path $f -Pattern '"[a-z][a-z0-9_]{2,60}"' | ForEach-Object { $_.Line.Trim() }
}
$report | Out-File -Encoding utf8 routes3.txt
Write-Host "Subory s routami: $($files.Count). Vysledok: routes3.txt"
Write-Host 'Zaujimave riadky:'
$report | Select-String -Pattern 'debug|develop|install|third|app_|market|=====' | ForEach-Object Line
