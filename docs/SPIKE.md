# Krok 0 – Spike: spojenie telefón ⇄ Mi Band

**Cieľ:** pred písaním UI zistiť, či a ako rýchlo vie telefón posielať dáta do Vela appky na náramku.
Výsledky rozhodnú o veľkosti kúskov v protokole a o tom, či mapový režim pôjde cez obrázky alebo vektorovo.

Trvanie: ~1 deň práce, ak sú účty a SDK k dispozícii.

## Čo spike overí

| # | Otázka | Ako | Kde v kóde |
|---|---|---|---|
| 1 | Funguje párovanie appky telefón ↔ náramok cez Xiaomi Wear SDK? | tlačidlo **Pripojiť** → stav `CONNECTED` | `XiaomiWearSdkImpl`, `XiaomiWearBridge` |
| 2 | Odozva (RTT) | **Ping** ×20 | `SpikeRunner.ping` |
| 3 | Maximálna veľkosť jednej správy | **Max. správa** (zdvojnásobuje, potom binárne hľadá) | `SpikeRunner.maxMessageSize`, `SizeProbe` |
| 4 | Priepustnosť (KB/s) a strata správ | **Priepustnosť** – 64 KB v blokoch | `SpikeRunner.throughput` |
| 5 | Prenos a zobrazenie 12 KB JPEG cez produkčný `FrameChunker` | **Obrázok** ×5 | `SpikeRunner.image` |
| 6 | Dostáva appka správy pri zhasnutom displeji / na pozadí? | **Pozadie 2 min** | `SpikeRunner.background` |
| 7 | `@system.file.writeArrayBuffer` + `<image>` | obrázok sa objaví na náramku | `pages/spike` |
| 8 | CSS `transform: rotate(90deg)` | text „ROT 90°“ je otočený | `pages/spike` |
| 9 | Gestá: `touchstart/end`, `swipe`, prebije systémové „späť“ swipe doprava? | ťahanie v sivom poli | `pages/spike` |
| 10 | Prichádza `onmessage.data` ako string alebo objekt? | riadok `last:` na náramku | `pages/spike` |

Bez hardvéru sa dá spike obrazovka spustiť v emulátore proti **simulovanému náramku** (`LoopbackWearSdk`).
To overí len meraciu logiku. Čísla zo simulácie **nie sú merania**.

## Príprava

**Potrebné:**
- Mi Band 9 alebo 10 spárovaný s telefónom cez **Mi Fitness** (Xiaomi Wear),
- Android telefón (Android 8+) s režimom vývojára,
- **Xiaomi Vela / AIoT IDE** na zostavenie a nahratie `.rpk` do náramku,
- vývojársky účet Xiaomi, registrácia aplikácie (package `sk.miband.navigator` + SHA-256 podpisového certifikátu)
  a stiahnuté **Xiaomi Wear Third-Party App SDK** (`.aar`).

> ⚠ Presný postup registrácie a názov SDK sa môžu líšiť podľa toho, čo Xiaomi aktuálne ponúka. Ak prístup k SDK nedostaneš,
> zapíš to do výsledkov – je to samo o sebe zásadné zistenie (alternatívy: Gadgetbridge na vývoj, pozri ARCHITECTURE.md § 6).

**Postup:**
1. Skopíruj `.aar` do `android/app/libs/`. Gradle potom automaticky pridá `src/xiaomi/java` a appka použije reálne SDK
   (`BuildConfig.HAS_XIAOMI_SDK = true`).
2. Ak sa `XiaomiWearSdkImpl.kt` neskompiluje, uprav mená tried a metód podľa stiahnutej verzie SDK.
   Zvyšok aplikácie pozná len rozhranie `WearSdk`, takže zmeny ostanú v tomto jednom súbore.
3. Podpíš debug build certifikátom, ktorý si zaregistroval u Xiaomi, a nainštaluj ho do telefónu.
4. V AIoT IDE otvor `vela/` (alebo nový projekt zo šablóny + skopírované `src/`) a nahraj appku do náramku.
   Stránka `pages/spike` je v `manifest.json`. Ak ju náramok neotvorí sám po pripojení (`launchWearApp`),
   dočasne nastav `"entry": "pages/spike"`.
5. V telefóne: **MiBand Navigator → Spike / diagnostika spojenia → Pripojiť**.

## Priebeh merania

1. **Pripojiť** – stav musí byť `CONNECTED`, na náramku `link: OK`.
2. **Všetko** – spustí ping, max. správu, priepustnosť a obrázok (pár minút). Displej náramku nechaj svietiť.
3. Na náramku skontroluj body 7–10 a zapíš ich ručne.
4. **Pozadie 2 min** – po spustení nechaj displej náramku zhasnúť. Po skončení náramok zobuď
   a otvor appku. Telefón čaká 60 s na hlásenie, koľko správ prišlo.
5. Zopakuj **Pozadie** aj s odchodom z appky (na ciferník).
6. **Export CSV** a výsledky prepíš do tabuľky nižšie.

Meranie zopakuj aspoň 2× (náramok blízko telefónu a telefón vo vrecku / batohu).

## Výsledky

| Metrika | Band 9 | Band 10 | Poznámka |
|---|---|---|---|
| Pripojenie cez SDK (áno/nie) | | | |
| `onmessage.data` typ | | | |
| Ping p50 / p90 (ms) | | | |
| Max. veľkosť správy (znaky) | | | |
| Priepustnosť (KB/s), strata (%) | | | |
| Obrázok 12 KB: p50 / p90 (ms) | | | |
| `writeArrayBuffer` + `<image>` funguje | | | |
| `transform: rotate` funguje | | | |
| Swipe doprava = systémové „späť“? | | | |
| Pozadie, displej zhasnutý: prijaté / poslané | | | |
| Pozadie, appka zatvorená: prijaté / poslané | | | |

## Rozhodnutie

Odporúčanie zobrazí aj spike obrazovka (`SpikeVerdict`). Pravidlá:

| Nameraný stav | Rozhodnutie |
|---|---|
| 12 KB snímka ≤ 1,5 s | mapový režim podľa ARCHITECTURE.md (JPEG 12 KB, interval 1,5 s) |
| 1,5 – 4 s | mapový režim s menšími snímkami (~6 KB) alebo intervalom 3–4 s |
| > 4 s | obrázky nie; **vektorový režim**: telefón pošle 20–40 bodov trasy, náramok ich kreslí cez `<canvas>` |
| `transform: rotate` nefunguje | `cfg.panelInImage = true` (panel sa kreslí do obrázka) |
| swipe doprava zatvára appku | posun mapy len cez ťukacie zóny na okrajoch + swipe hore/dole |
| správy na pozadí neprichádzajú | vibrácie pri odbočkách cez Android notifikácie zrkadlené Mi Fitness (ARCHITECTURE.md § 4) |
| SDK nedostupné | prehodnotiť transport (Gadgetbridge / iný kanál) skôr, než začne krok 1 |

Výsledky zapíš do tejto tabuľky a podľa nich uprav `FrameChunker(chunkBytes)`, `FrameScheduler.minIntervalMs`
a `FrameRequest.targetBytes`.
