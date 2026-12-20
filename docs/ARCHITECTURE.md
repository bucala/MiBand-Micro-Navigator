# MiBand Micro Navigator – architektúra

> Stav: návrh + kostra kódu (december 2026). Jadro (`android/core`) a JS protokol náramku sú pokryté testami.
> Android modul `app` a Vela appka ešte **neboli skompilované ani spustené na zariadení**. Miesta označené **⚠ overiť**
> závisia od Xiaomi SDK alebo firmvéru a treba ich potvrdiť v kroku 0 roadmapy.

## 0. Prehľad

```
┌──────────────────────────── TELEFÓN (Android, Kotlin) ─────────────────────────────┐
│                                                                                    │
│  UI (Compose)          Plánovač ─ GPX import/export ─ Nastavenia                   │
│     │                                                                              │
│  NavigationService (Foreground, type=location)                                     │
│     ├─ FusedLocationProvider ──► NavigationEngine (core) ──► NavState              │
│     │                                   │                                          │
│     │                     ┌─────────────┴───────────────┐                          │
│     │                     ▼                             ▼                          │
│     │              NavPacket (JSON ~120 B)     MapTilePipeline                     │
│     │                     │                    ├─ TileRepository (RAM+disk cache)  │
│     │                     │                    │    └─ Mapy.com Map Tiles API      │
│     │                     │                    └─ render → rotate → JPEG ≤12 KB    │
│     │                     ▼                             ▼                          │
│     └──────────────► FrameScheduler (priorita, latest-wins, ACK, dedup)            │
│                           │                                                        │
│                      BandBridge ── XiaomiWearBridge (Xiaomi Wear SDK)              │
│                                                                                    │
│  GoogleMapsNotificationListener ──(záložný zdroj NavPacketov)──┘                   │
└───────────────────────────────────────┬────────────────────────────────────────────┘
                                        │  Mi Fitness ⇄ BLE
┌───────────────────────────────────────┴────────────────────────────────────────────┐
│  MI BAND 9/10/11 (Xiaomi Vela, .rpk)  pages/index.ux                               │
│   @system.interconnect → FrameAssembler → @system.file → <image>                   │
│   Režim B: šípka + vzdialenosť     Režim A: panel + mapa (otočené o 90°)           │
│   gestá → {"t":"pan"}, {"t":"recenter"}, {"t":"mode"}                              │
└────────────────────────────────────────────────────────────────────────────────────┘
```

Zásada „thin client“: náramok **nič nepočíta** – ani vzdialenosti, ani otočenie mapy, ani formát čísel.
Všetko, čo sa dá urobiť v telefóne, sa robí v telefóne. Nový model náramku sa tak rieši na strane telefónu (rozmery prídu v `hi`).

---

## 1. Komunikačný protokol

Kompletná špecifikácia: **[PROTOCOL.md](PROTOCOL.md)**. Zhrnutie rozhodnutí:

| Rozhodnutie | Dôvod |
|---|---|
| JSON obálka s krátkymi kľúčmi (`t`, `s`, `dir`, `st`) | interconnect je správový, nie bajtový stream; JSON vie Vela natívne |
| Obrázok ako Base64 v kúskoch `fb`/`fc`/`fe` s CRC32 | jediný spoľahlivý spôsob, ako cez textové správy dostať binárne dáta; CRC chytí poškodenie |
| ACK s indexmi chýbajúcich kúskov | dopošle sa len to, čo chýba, nie celý obrázok |
| Max. 1 snímok vo vzduchu, latest-wins | pri panovaní nemá zmysel doručiť staré snímky – len posledný |
| Obrázok už **otočený** v telefóne | Mi Band je fyzicky portrait; otáčať bitmapu v JS na náramku je drahé |
| Gestá v súradniciach landscape pohľadu | telefón nemusí poznať fyzickú orientáciu; prepočet robí `remapDrag()` |
| Šípky ako PNG v balíku appky | font na náramku nemusí mať šípky; PNG je ostrý a nič nestojí cez BLE |

Rozpočet BLE (odhad, **⚠ overiť meraním**): `nav` ≈ 120 B; mapa 12 KB → ~16 KB Base64 → 4 správy.
Pri priepustnosti cez Mi Fitness rádovo 5–20 KB/s je to 1–3 s na snímok, takže cieľ „1 snímka za 1–2 s“ je na hrane.
Preto: snímka len pri zmene polohy/gesta, dedup podľa hashu a šípkový režim ako predvolený.

---

## 2. Android aplikácia

### 2.1 Moduly a balíky

```
android/
├── core/                         # čisté Kotlin/JVM – žiadny Android, rýchle unit testy
│   └── sk.miband.navigator.core
│       ├── geo/        WebMercator, GeoMath (haversine, azimut, projekcia na úsečku)
│       ├── nav/        Route, Maneuver, TurnDir, NavigationEngine, DistanceFormat
│       └── protocol/   Proto, NavPacket, FrameChunker, BandCommand
└── app/                          # Android
    └── sk.miband.navigator
        ├── data/
        │   ├── tiles/      TileRepository (LruCache + súborová cache), MapSet
        │   ├── routing/    MapyRoutingApi, RouteProfile
        │   └── gpx/        Gpx (import/export)
        ├── imaging/        MapTilePipeline, FrameRequest/FrameResult
        ├── bridge/         BandBridge, XiaomiWearBridge, WearSdk (adaptér), FrameScheduler
        ├── service/        NavigationService (foreground), NavGraph (DI pre MVP)
        ├── fallback/       GoogleMapsNotificationListener, ArrowClassifier
        └── ui/             MainActivity + Compose obrazovky (planner/, routes/, nav/, settings/)
```

Vzor: **Clean Architecture „light“ + MVVM**. Doménová logika (navigácia, geometria, protokol) je v `core` bez závislosti na Androide.
`app` obsahuje adaptéry (sieť, GPS, BLE, bitmapy) a UI. ViewModely čítajú `StateFlow` zo služby cez `NavGraph`
(vo v1.0 Hilt + bound service alebo zdieľaný `NavRepository`).

### 2.2 Knižnice

| Účel | Knižnica | Poznámka |
|---|---|---|
| Mapa v telefóne (plánovanie) | **MapLibre Android** + raster zdroj Mapy.com | jedna knižnica na zobrazenie, výber bodov, kreslenie trasy; osmdroid je jednoduchšia alternatíva |
| Dlaždice pre náramok | vlastný `TileRepository` (OkHttp + `LruCache` + súbory) | potrebujeme `Bitmap` na skladanie, nie mapový widget |
| HTTP | OkHttp 4 | Routing a Tiles API |
| JSON | kotlinx.serialization (app), ručný writer (core) | |
| Poloha | play-services-location (`FusedLocationProviderClient`) | |
| Služba | `LifecycleService` / `Service` + `ServiceCompat.startForeground(…, TYPE_LOCATION)` | Android 14+ vyžaduje typ |
| Offline prefetch | WorkManager (`NetworkType.UNMETERED`) | stiahne koridor trasy pred túrou |
| Úložisko | Room (trasy), DataStore (nastavenia) | |
| GPX | vlastný `Gpx` (XmlPullParser); pre zložitejšie GPX `io.jenetics:jpx` | |
| BLE / náramok | **Xiaomi Wear Third-Party App SDK** (`com.xiaomi.xms.wearable`, .aar) | ⚠ vyžaduje registráciu appky u Xiaomi a zhodu package name; alternatíva na vývoj: Gadgetbridge |
| DI | Hilt (v1.0); `NavGraph` service locator v MVP | |

API kľúč Mapy.com: `android/local.properties` → `MAPY_API_KEY=...` → `BuildConfig.MAPY_API_KEY`.
Súbor je v `.gitignore`; vzor je v `local.properties.example`. Kľúč **nikdy nedávať do gitu ani do Vela appky**.

### 2.3 `MapTilePipeline` – kód

Súbory:
- `android/core/.../geo/WebMercator.kt` – výpočty (testované),
- `android/app/.../data/tiles/TileRepository.kt` – sťahovanie a cache,
- `android/app/.../imaging/MapTilePipeline.kt` – skladanie a kompresia.

Postup jedného snímku:

1. **GPS → world px:** `WebMercator.toWorldPx(lat, lon, zoom)`
   `x = (lon+180)/360 · 256·2^z`, `y = (1 − ln(tan φ + sec φ)/π)/2 · 256·2^z`.
2. **Pan offset:** stred výrezu = poloha + `(panOffsetX, panOffsetY)` (vo view px = world px pri north-up).
   Gesto z náramku: `panOffset -= (dx, dy)` – obsah ide s prstom. Pri zmene zoomu sa offset násobí `2^Δz`.
3. **Dlaždice:** `tilesCovering(left, top, right, bottom)` → pre 318×192 výrez 2–6 dlaždíc, sťahujú sa paralelne
   (`async`), `TileRepository` ich drží v RAM (LruCache ~16 MB) a na disku (`filesDir/tiles/{set}/{z}/{x}/{y}.png`).
   URL: `https://api.mapy.com/v1/maptiles/{outdoor|basic|winter|aerial}/256/{z}/{x}/{y}?apikey=…`.
4. **Kompozícia:** `drawBitmap(tile, tx·256 − left, ty·256 − top)` do znovupoužívanej `Bitmap`.
5. **Trasa:** body trasy → world px → mínus origin; vykreslia sa len body v rozšírenom výreze, decimácia < 1,5 px,
   biely „casing“ + modrá čiara (čitateľné na malom displeji).
6. **Poloha:** červená šípka otočená podľa `bearing`; ak je mapa odpanovaná mimo polohu, šípka sa prilepí k okraju.
7. **Čas + atribúcia** („© Mapy.com“ – ⚠ podmienky API vyžadujú logo/atribúciu; doplniť oficiálne logo).
8. **Otočenie** o `rotateForBand` (90°) → portrait obrázok 192×318.
9. **Kompresia:** JPEG, binárne hľadanie kvality 20–85 tak, aby výsledok ≤ `targetBytes` (12 KB). WebP je pripravené,
   ale default je JPEG, kým sa neoverí podpora WebP v `<image>` na Vela.
10. **Hash** (MD5) → `FrameScheduler` neposiela identické snímky.

Ukážka kľúčovej časti (celý kód v `MapTilePipeline.kt`):

```kotlin
val me = WebMercator.toWorldPx(req.position, z)
val center = WorldPx(me.x + req.panOffsetX, me.y + req.panOffsetY)
val origin = WorldPx(center.x - req.viewW / 2.0, center.y - req.viewH / 2.0)
val needed = WebMercator.tilesCovering(origin.x, origin.y, origin.x + req.viewW, origin.y + req.viewH, z)
val bitmaps = coroutineScope { needed.map { t -> async { t to tiles.get(req.mapSet, t) } }.awaitAll() }
// … drawBitmap, drawRoute, drawPositionArrow …
val out = Bitmap.createBitmap(bmp, 0, 0, w, h, Matrix().apply { postRotate(90f) }, true)
val bytes = compress(out, Format.JPEG, targetBytes = 12 * 1024) // binárne hľadanie kvality
```

### 2.4 Navigačný engine (`core/nav/NavigationEngine.kt`)

- **Snap na trasu:** projekcia polohy na segmenty v okne (−5…+60) okolo posledného segmentu; ak je bod ďaleko, prehľadá sa celá trasa (návrat na trasu inde, slučky).
- **Manévre:** ak Routing API vráti inštrukcie, mapujú sa na `Maneuver`; inak ich `Route` **odvodí z geometrie**
  (zmena azimutu 25 m pred a za vrcholom → `TurnDir`). Pri turistike to dobre funguje na rázcestiach chodníkov.
  ⚠ overiť, aký detail navigácie vracia Mapy.com Routing API pre `foot_hiking`.
- **Off-route:** vzdialenosť od trasy > 30 m + presnosť GPS (max +30 m), 3 fixy po sebe; návrat pod 18 m (hysterézia).
- **Ohlásenia:** vibrácia raz pri 200 m a raz pri 50 m pred manévrom; dlhá vibrácia pri odbočení z trasy.
- **ETA:** EMA rýchlosti (štart 1,2 m/s), nezávislé od profilu.

### 2.5 Záložný režim Google Maps

`GoogleMapsNotificationListener` číta prebiehajúcu notifikáciu `com.google.android.apps.maps`:
`EXTRA_TITLE` → vzdialenosť, `EXTRA_TEXT` → ulica, `largeIcon` → šípka (klasifikácia dHash voči referenčným ikonám).
Formát nie je verejné API → best effort, s testami na uložených vzorkách notifikácií. Výstup je rovnaký `NavPacket`,
takže náramok rozdiel nepozná. Mapový režim tu nie je (nemáme trasu).

---

## 3. Vela Quick App (`vela/`)

### 3.1 Štruktúra (Xiaomi Vela / AIoT IDE)

```
vela/src/
├── manifest.json          package = applicationId Android appky; features: interconnect, file, vibrator, device, brightness
├── app.ux
├── pages/index/index.ux   jedna stránka, dva režimy (if/elif) – žiadna navigácia medzi stránkami = rýchle prepínanie
└── common/
    ├── protocol.js        b64decode, crc32, FrameAssembler, remapDrag (testované v Node)
    └── arrows/*.png       11 šípok 120×120
```

### 3.2 Režimy a prepínanie

| | Režim B – šípky (default) | Režim A – mapa |
|---|---|---|
| Orientácia | portrait 192×490 | landscape 490×192, renderovaný otočený o 90° |
| Obsah | šípka 150 px, vzdialenosť 56 px, ulica, zostatok · ETA | hore (= vľavo v landscape) panel 171 px, dole mapa 192×319 |
| Dáta | len `nav` | `nav` + obrázok |
| Displej | smie zhasnúť, budí vibrácia | `setKeepScreenOn(true)` |
| Gestá | swipe hore → mapa | ťah = `pan`, dvojklik = `recenter`, ťuk = späť na šípky |

Prepnutie je iba zmena `this.mode` (`if/elif` v šablóne) – žiadne načítanie stránky. Náramok to oznámi telefónu (`mode`),
telefón okamžite pošle `nav` a pri mape aj snímok (urgent).

**Landscape na portrait displeji:** mapa prichádza už otočená. Panel je `div` 171×192 s `transform: rotate(90deg)`
vycentrovaný v slote 192×171. ⚠ Ak firmvér `transform` nepodporuje, telefón pošle `cfg.panelInImage=true`
a panel vykreslí priamo do obrázka (celý displej 192×490 ako jeden obrázok).

**Gestá:** `ontouchstart`/`ontouchend` → `(dX, dY)` na fyzickom displeji → `remapDrag(dX, dY, 90)` → `{dx: dY, dy: −dX}`.
⚠ Systémové gesto „swipe doprava = späť“ môže byť silnejšie – overiť; náhrada sú ťukacie zóny (okraje displeja = posun o 1/3 výrezu).

**Príjem obrázka:** `FrameAssembler` → `file.writeArrayBuffer('internal://files/map{0|1}.jpg')` → `mapSrc = uri` → `ack`.
Striedanie dvoch súborov (double buffer) zabraňuje blikaniu a čítaniu rozpísaného súboru.

Kód: `vela/src/pages/index/index.ux`.

---

## 4. Batéria a stabilita (6-hodinová túra)

### Telefón
| Opatrenie | Kde |
|---|---|
| Foreground service `type=location` + trvalá notifikácia; `START_STICKY` | `NavigationService` |
| Výnimka z optimalizácie batérie (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) + návod pre MIUI/HyperOS (Autostart, „Bez obmedzení“) | onboarding UI |
| **Adaptívny GPS:** 1 s pri manévri / off-route, 2 s bežne, 5 s na dlhom úseku (+ min. 8 m), 10 s pri státí | `adaptGpsInterval` |
| Filter fixov s presnosťou > 60 m | `locationCallback` |
| Mapa sa renderuje len v mapovom režime **a** keď je appka na náramku viditeľná (`vis`) | `FrameScheduler.bandVisible` |
| Žiadna sieť počas túry: prefetch koridoru trasy (±500 m, z 14–17) cez WorkManager na Wi-Fi | `TileRepository.prefetch` |
| Znovupoužitie `Bitmap`, LruCache s limitom, `onTrimMemory` → vyprázdnenie | pipeline, repo |
| Krátky `PARTIAL_WAKE_LOCK` (max 3 s) len počas renderu + prenosu | `renderFrame` |
| Všetko na `Dispatchers.Default/IO`, `SupervisorJob` – pád jednej korutiny nezhodí službu | služba |
| Uloženie stavu (trasa, index segmentu) do súboru každú minútu → po reštarte služby pokračuje | v1.0 |

Odhad: GPS je hlavný spotrebiteľ (~5–8 %/h pri 1–2 s); render + BLE pri 1 snímke/2 s rádovo 1–2 %/h. 6 h túra ≈ 30–50 % batérie telefónu. ⚠ zmerať.

### Náramok
| Opatrenie | Prečo |
|---|---|
| **Šípkový režim ako predvolený** – čierne pozadie, bez obrázkov | AMOLED: čierne pixely nesvietia; žiadny prenos 12 KB |
| `keepScreenOn` len v mapovom režime | displej je najväčší spotrebiteľ |
| Obrázky len pri zmene (hash) a max. 1 za 1,5 s | BLE rádio |
| `vis:false` pri skrytí appky | telefón prestane posielať obrázky |
| Jednoduchý JS: žiadne timery v slučke, žiadne animácie | CPU náramku |

### Zásadné riziko: appka na náramku na pozadí ⚠
Keď sa displej náramku vypne alebo používateľ odíde z appky, Vela appku pravdepodobne pozastaví → **nedostane `nav` a nezavibruje**.
Riešenie v dvoch vrstvách:
1. Pri ohlásení manévru telefón popri `nav` vystaví aj **krátku Android notifikáciu** („↱ Vpravo o 50 m – Magistrála“).
   Mi Fitness ju zrkadlí na náramok **s vibráciou** aj vtedy, keď naša appka nebeží. Notifikácia sa hneď zruší, aby sa nehromadili.
2. Ak Xiaomi Wear SDK podporuje `launchWearApp(node, "/pages/index")`, telefón môže appku na náramku pri manévri otvoriť (⚠ overiť).

### Stabilita spojenia
- `LinkState` v UI telefónu + bodka na náramku (zelená/červená).
- Pri odpojení: exponenciálny reconnect (1, 2, 4… max 30 s), navigácia v telefóne beží ďalej.
- Po pripojení `hi` → telefón vždy pošle aktuálny `nav` (`force`).

---

## 5. Roadmap (MVP → v1.0)

| Krok | Cieľ | Hotové, keď |
|---|---|---|
| **0. Spike (1 týždeň)** – najrizikovejšie veci, postup v [SPIKE.md](SPIKE.md) | Xiaomi Wear SDK + Vela interconnect ping-pong; zmerať max. veľkosť správy a KB/s; overiť `writeArrayBuffer` + `<image>`, `transform: rotate`, swipe vs. systémové gesto, chovanie na pozadí | tlačidlo v telefóne → text na náramku a späť; tabuľka nameraných limitov |
| **1. Šípkový prototyp** | `NavigationService` + GPX import + `NavigationEngine` (z `core`) + `nav` pakety + vibrácie + notifikácia ako záloha | prejdeš si trasu po sídlisku iba so šípkami na náramku |
| **2. Mapy.com routing** | plánovanie A→B (+waypointy) na MapLibre mape, profily turistika/bicykel/cesta, uloženie trasy, GPX export | trasa naplánovaná v appke, bez GPX |
| **3. Mapový režim** | `MapTilePipeline` + `FrameScheduler` + landscape UI; pan/recenter | mapa sa na náramku obnovuje ~každé 2 s a reaguje na ťah |
| **4. Offline a výdrž** | prefetch koridoru, adaptívny GPS, `vis`, test 6 h túry s meraním batérie | 6 h bez pádu, výsledky batérie zapísané |
| **5. Google Maps bridge** | NotificationListener + klasifikátor šípok | navigácia z Google Máp sa zobrazuje na náramku |
| **v1.0** | Hilt, Room, onboarding povolení (MIUI autostart), zoom gesto, course-up mapa, viac modelov (rozmery z `hi`), crash reporting, testy na vzorkách GPX | publikovateľná verzia |

Odporúčanie: kroky 0 a 1 urobiť pred akoukoľvek prácou na UI telefónu – ak spike ukáže, že interconnect
nezvládne obrázky v rozumnom čase, mapový režim sa dá zmeniť na vektorový (telefón pošle 20–40 bodov trasy
a náramok ich nakreslí cez `<canvas>`), čo je rádovo menej dát.

---

## 6. Otvorené otázky a riziká

| Riziko | Dopad | Zmiernenie |
|---|---|---|
| Prístup k Xiaomi Wear SDK / registrácia appky | bez neho nie je spojenie | spike v kroku 0; záloha na vývoj: Gadgetbridge |
| Priepustnosť interconnectu | mapový režim pomalý | menšie snímky (PNG s paletou, nižšie rozlíšenie), vektorový režim |
| Podmienky Mapy.com API (offline cache, atribúcia, limity) | právne / kvóty | prečítať podmienky pred offline funkciou; cache s TTL; logo v obrázku |
| Pozastavenie Vela appky na pozadí | zmeškané vibrácie | zrkadlené notifikácie |
| Rôzne rozlíšenia (Band 9: 192×490, Band 10: 212×520, Band 11: ⚠ neznáme) | zlé rozloženie | rozmery z `hi`, layout v percentách/flex |
| Agresívne zabíjanie procesov na HyperOS | navigácia sa zastaví | foreground service, výnimky z batérie, návod v onboardingu |
