<#
  Vytvorí JEDEN podpisový kľúč pre Android APK aj Vela .rpk.
  Xiaomi Wear SDK spojí appku v telefóne s appkou v náramku len ak majú
  rovnaký package name A rovnaký podpis (inak send() končí kódom 1001/1006).

  Výstup:
    keys/miband-nav.jks                 – keystore pre Gradle (local.properties → SIGN_*)
    vela/sign/debug/certificate.pem     – pre Vela IDE / aiot build
    vela/sign/debug/private.pem
    vela/sign/release/ (kópia)

  Potrebuje: keytool (je v Android Studio: <Studio>\jbr\bin) a openssl (je v Git for Windows:
  C:\Program Files\Git\usr\bin). Spusti z koreňa repa:
    powershell -ExecutionPolicy Bypass -File tools\make-signing.ps1
#>
param(
  [string]$Alias = "mibandnav",
  [string]$Store = "keys\miband-nav.jks"
)
$ErrorActionPreference = "Stop"

function Find-Tool($name, $hints) {
  $cmd = Get-Command $name -ErrorAction SilentlyContinue
  if ($cmd) { return $cmd.Source }
  foreach ($h in $hints) { $p = Join-Path $h "$name.exe"; if (Test-Path $p) { return $p } }
  throw "Nenašiel som $name. Doplň ho do PATH."
}
$keytool = Find-Tool "keytool" @("$env:ProgramFiles\Android\Android Studio\jbr\bin", "$env:JAVA_HOME\bin")
$openssl = Find-Tool "openssl" @("$env:ProgramFiles\Git\usr\bin", "$env:ProgramFiles\Git\mingw64\bin")

$pass = Read-Host "Heslo ku keystore (min. 6 znakov)" -AsSecureString
$plain = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($pass))

New-Item -ItemType Directory -Force (Split-Path $Store) | Out-Null
if (-not (Test-Path $Store)) {
  & $keytool -genkeypair -v -keystore $Store -storetype PKCS12 -alias $Alias -keyalg RSA -keysize 2048 `
    -validity 10000 -storepass $plain -keypass $plain -dname "CN=MiBand Navigator, O=dev, C=SK"
} else { Write-Host "Keystore už existuje, len exportujem PEM." }

$p12 = Join-Path $env:TEMP "mibandnav-export.p12"
& $keytool -importkeystore -srckeystore $Store -srcstorepass $plain -srcalias $Alias `
  -destkeystore $p12 -deststoretype PKCS12 -deststorepass $plain -noprompt
foreach ($kind in "debug", "release") {
  $dir = "vela\sign\$kind"; New-Item -ItemType Directory -Force $dir | Out-Null
  # čisté PEM bez "Bag Attributes" hlavičiek (cez dočasné súbory – PowerShell pipe kazí binárne dáta)
  $tmp = Join-Path $env:TEMP "mibandnav-tmp.pem"
  & $openssl pkcs12 -in $p12 -passin "pass:$plain" -nokeys -out $tmp
  & $openssl x509 -in $tmp -out "$dir\certificate.pem"
  & $openssl pkcs12 -in $p12 -passin "pass:$plain" -nocerts -nodes -out $tmp
  & $openssl pkey -in $tmp -out "$dir\private.pem"
  Remove-Item $tmp
}
Remove-Item $p12

Write-Host "`nSHA-256 odtlačok (pre registráciu na Xiaomi dev portáli):"
& $keytool -list -v -keystore $Store -storepass $plain -alias $Alias | Select-String "SHA256"
Write-Host "`nHotovo. Do android\local.properties doplň SIGN_STORE=../$($Store -replace '\\','/'), SIGN_ALIAS=$Alias a heslá."
