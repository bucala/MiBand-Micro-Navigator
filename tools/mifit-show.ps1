# Vypise do schranky dekompilovane triedy Mi Fitness (po mifit-routes.ps1), bez @Metadata riadkov.
# Pouzitie: .\tools\mifit-show.ps1 com.mi.health.router.framework.RouterActivity [dalsia.Trieda ...]
#           .\tools\mifit-show.ps1 -Grep 'rn_route|page_name'   (najde subory a vypise zhody)
param([string[]]$Classes = @(), [string]$Grep = '')
$src = "$env:TEMP\mifit\src\sources"
if ($Grep) {
  $hits = Get-ChildItem $src -Recurse -Filter *.java | Select-String -Pattern $Grep
  $text = $hits | ForEach-Object { "$($_.Path.Substring($src.Length + 1)):$($_.LineNumber): $($_.Line.Trim())" } |
    Where-Object { $_ -notmatch '@Metadata' } | Select-Object -First 300
} else {
  $text = foreach ($c in $Classes) {
    $f = Join-Path $src (($c -replace '\.', '\') + '.java')
    "// ===== $c"
    if (Test-Path $f) { Get-Content $f | Where-Object { $_ -notmatch '@Metadata|^import ' } } else { "// NENAJDENE: $f" }
  }
}
$text | Out-File -Encoding utf8 mifit-show.txt
try { $text | Set-Clipboard } catch {}
$text
Write-Host "Riadkov: $(@($text).Count). Ulozene aj v mifit-show.txt (notepad mifit-show.txt)."
