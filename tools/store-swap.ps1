# Instalacia nasho .rpk do naramku cez obchod Mi Fitness (podstrcenie suboru v cache).
# Mi Fitness 3.60: AppDownloadManager nestahuje, ak AppMarket/<balik>.rpk uz existuje,
# a AppInstallManager posle do naramku tento subor bez kontroly hashu/podpisu.
#
#   .\tools\store-swap.ps1 -List                         # co je v AppMarket
#   .\tools\store-swap.ps1 -Package com.x.calc           # podstrci nas .rpk pod balik z obchodu
#   .\tools\store-swap.ps1 -Package com.x.calc -AsPackage  # ... a zostavi ho s tym nazvom balika
#   .\tools\store-swap.ps1 -Package com.x.calc -Restore  # vrati povodny subor
#   .\tools\store-swap.ps1 -Log                          # vysledok instalacie z logov Mi Fitness
param(
  [string]$Serial = '',
  [string]$Package = '',
  [switch]$List,
  [switch]$AsPackage,
  [int]$VersionCode = 0,
  [switch]$NoBuild,
  [switch]$Restore,
  [switch]$Log
)
$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$Vela = Join-Path $Root 'vela'
$Manifest = Join-Path $Vela 'src\manifest.json'
$Dir = '/storage/emulated/0/Android/data/com.xiaomi.wearable/files/AppMarket'

$sdk = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, (Join-Path $env:LOCALAPPDATA 'Android\Sdk')) | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
if (-not $sdk) { throw 'Nenasiel som Android SDK.' }
$Adb = Join-Path $sdk 'platform-tools\adb.exe'
$script:AdbArgs = @(); if ($Serial) { $script:AdbArgs = @('-s', $Serial) }
function Invoke-Adb {
  $old = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
  try { & $Adb @script:AdbArgs @args 2>&1 | ForEach-Object { "$_" } } finally { $ErrorActionPreference = $old }
}
if (-not $Serial) {
  $devs = & $Adb devices | Select-Object -Skip 1 | Where-Object { $_ -match "\tdevice$" } | ForEach-Object { ($_ -split "\t")[0] } |
    Where-Object { $_ -notlike 'emulator-*' -and $_ -notmatch '^(127\.0\.0\.1|localhost):' }
  if (@($devs).Count -ne 1) { throw "Pripoj prave jeden telefon (vidim: $($devs -join ', ')). Alebo pouzi -Serial." }
  $script:AdbArgs = @('-s', @($devs)[0])
}

if ($Log) {
  $pat = 'AppDownloadManager|already exits|prepareInstallApp|sendRpkFile|install result|install timeout|onTransmitFailed|InstallTask|finish:'
  Write-Host 'Posledne zaznamy o instalacii z logov Mi Fitness:'
  Invoke-Adb shell "grep -rhaE '$pat' /storage/emulated/0/Android/data/com.xiaomi.wearable/files/log /storage/emulated/0/Android/data/com.xiaomi.wearable/files/persist_log1.log 2>/dev/null | tail -n 40"
  return
}

if ($List -or -not $Package) {
  Write-Host "Obsah $Dir :"
  Invoke-Adb shell "ls -la $Dir 2>&1"
  if (-not $Package) { Write-Host "`nZadaj -Package <nazov_balika> (nazov suboru bez .rpk)."; return }
}

$target = "$Dir/$Package.rpk"
$backup = "$Dir/$Package.rpk.orig"

if ($Restore) {
  Invoke-Adb shell "if [ -f '$backup' ]; then mv -f '$backup' '$target' && echo obnovene; else echo 'zaloha neexistuje'; fi"
  return
}

# ---------- build ----------
$origManifest = Get-Content $Manifest -Raw -Encoding UTF8
$ourPkg = ([regex]::Match($origManifest, '"package"\s*:\s*"([^"]+)"')).Groups[1].Value
$buildPkg = if ($AsPackage) { $Package } else { $ourPkg }
if (-not $NoBuild) {
  try {
    $m = $origManifest
    if ($AsPackage) { $m = $m -replace '("package"\s*:\s*")[^"]+(")', "`${1}$Package`${2}" }
    if ($VersionCode -gt 0) { $m = $m -replace '("versionCode"\s*:\s*)\d+', "`${1}$VersionCode" }
    if ($m -ne $origManifest) { [IO.File]::WriteAllText($Manifest, $m, (New-Object Text.UTF8Encoding $false)) }
    Push-Location $Vela
    if (-not (Test-Path 'node_modules')) { npm install | Out-Host }
    npm run build | Out-Host
    if ($LASTEXITCODE -ne 0) { throw 'Build zlyhal.' }
  } finally {
    Pop-Location -ErrorAction SilentlyContinue
    [IO.File]::WriteAllText($Manifest, $origManifest, (New-Object Text.UTF8Encoding $false))
  }
}
$rpk = Get-ChildItem (Join-Path $Vela 'dist') -Filter "$buildPkg*.rpk" | Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $rpk) { throw "V vela\dist nie je .rpk pre balik $buildPkg." }
Write-Host "Pouzijem: $($rpk.Name) ($($rpk.Length) B), balik v manifeste: $buildPkg"

# ---------- podstrcenie ----------
Invoke-Adb shell "mkdir -p '$Dir'" | Out-Null
Invoke-Adb shell "if [ -f '$target' ] && [ ! -f '$backup' ]; then cp '$target' '$backup' && echo 'zaloha povodneho: $backup'; fi"
Invoke-Adb push $rpk.FullName $target
Invoke-Adb shell "ls -la '$Dir'"
Write-Host ''
Write-Host 'Teraz v Mi Fitness:'
Write-Host "  1. ak je appka '$Package' v naramku nainstalovana, odinstaluj ju (obchod -> appka -> Odinstalovat)"
Write-Host '  2. v obchode tu istu appku znova nainstaluj - Mi Fitness pouzije nas subor'
Write-Host '  3. potom spusti:  .\tools\store-swap.ps1 -Log'
