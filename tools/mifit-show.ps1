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
$text | Set-Clipboard
Write-Host "Skopirovanych riadkov: $(@($text).Count) - vloz ich do chatu (Ctrl+V)."
