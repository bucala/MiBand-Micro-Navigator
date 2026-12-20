<div align="center">

<img src="docs/images/hero.png" alt="MiBand Micro Navigator – navigácia na zápästí pre Mi Band" width="100%">

<br>

[![CI](https://github.com/bucala/MiBand-Micro-Navigator/actions/workflows/ci.yml/badge.svg)](https://github.com/bucala/MiBand-Micro-Navigator/actions/workflows/ci.yml)
![Stav](https://img.shields.io/badge/stav-spike_(krok_0)-orange)
![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF?logo=kotlin&logoColor=white)
![Xiaomi Vela](https://img.shields.io/badge/Xiaomi_Vela-Quick_App-FF6900?logo=xiaomi&logoColor=white)
![Mapy.com](https://img.shields.io/badge/mapy-Mapy.com_API-2E7D32)
![Licencia](https://img.shields.io/badge/licencia-MIT-blue)

**Turistická a cyklistická navigácia v štýle Garmin pre Xiaomi Mi Band 9 / 10 / 11.**
Telefón plánuje, počíta a kreslí. Náramok ukazuje šípku, vzdialenosť a mapu a vracia telefónu gestá.

[Ako to funguje](#-ako-to-funguje) ·
[Režimy na náramku](#-dva-režimy-na-náramku) ·
[Protokol](#-komunikačný-protokol) ·
[Rýchly štart](#-rýchly-štart) ·
[Roadmap](#-roadmap) ·
[Dokumentácia](#-dokumentácia)

</div>

---

## ✨ Funkcie

<table>
<tr>
<td width="50%" valign="top">

### 📱 Telefón (Android)
- 🗺️ **Plánovanie trás** cez Mapy.com Routing API: turistika, bicykel, cesta
- 🏔️ **Turistické mapy** Mapy.com (outdoor, základná, zimná, letecká vrstva)
- 💾 **Offline cache dlaždíc** a stiahnutie koridoru trasy vopred
- 📂 **Import a export GPX**
- 🧭 **Turn-by-turn navigácia** vo Foreground Service, funguje aj pri zhasnutom displeji
- ⚠️ **Upozornenie pri odchýlke z trasy** (off-route) s vibráciou
- 🖼️ **Generovanie mapových výrezov** pre náramok, do 12 KB
- 🔁 **Záložný režim:** čítanie navigácie z notifikácií Google Maps

</td>
<td width="50%" valign="top">

### ⌚ Náramok (Xiaomi Vela)
- ➡️ **Šípkový režim:** čierne pozadie, veľká šípka a vzdialenosť
- 🗺️ **Mapový režim** na šírku: panel s manévrom a živá mapa
- 👆 **Posun mapy ťahom prsta**, dvojklik vráti mapu na aktuálnu polohu
- 📳 **Vibrácie** pred odbočkou (200 m, 50 m) a pri odchýlke z trasy
- 🪶 **Tenký klient:** žiadne mapy ani GPS v náramku
- 🔋 **Úsporný:** obrázky sa posielajú len pri zmene polohy alebo geste

</td>
</tr>
</table>

---

## 🧠 Ako to funguje

Architektúra je typu **„thin client“**: všetko, čo sa dá spočítať v telefóne, sa počíta v telefóne.
Náramok iba vykresľuje hotové dáta a posiela späť jednoduché príkazy.

```mermaid
flowchart LR
    subgraph PHONE["📱 Telefón – Android / Kotlin"]
        direction TB
        UI["UI (Compose)<br/>plánovač · GPX · nastavenia"]
        GPS["FusedLocationProvider"]
        ENG["NavigationEngine<br/><i>snap · manévre · off-route · ETA</i>"]
        PIPE["MapTilePipeline<br/><i>dlaždice → trasa → otočenie → JPEG</i>"]
        TILES[("TileRepository<br/>RAM + disk cache")]
        SCHED["FrameScheduler<br/><i>priorita · dedup · ACK</i>"]
        BR["XiaomiWearBridge"]
        GM["Google Maps<br/>NotificationListener"]
        UI --> ENG
        GPS --> ENG
        ENG -->|NavPacket| SCHED
        ENG --> PIPE
        TILES --> PIPE
        PIPE -->|obrázok| SCHED
        GM -. záložný zdroj .-> SCHED
        SCHED --> BR
    end

    API[("☁️ Mapy.com<br/>Tiles + Routing API")]
    API --> TILES
    API --> UI

    subgraph BAND["⌚ Mi Band – Xiaomi Vela (.rpk)"]
        direction TB
        IC["@system.interconnect"]
        ASM["FrameAssembler<br/><i>Base64 · CRC32</i>"]
        VIEW["index.ux<br/>šípky / mapa"]
        IC --> ASM --> VIEW
        IC --> VIEW
    end

    BR <==>|"Mi Fitness ⇄ BLE<br/>JSON správy"| IC
    VIEW -. "pan · recenter · mode" .-> IC
```

| Vrstva | Zodpovednosť | Kód |
|---|---|---|
| **core** (čistý Kotlin) | Web Mercator, geometria, navigačný engine, protokol | [`android/core`](android/core) |
| **app** (Android) | GPS, sieť, cache, kreslenie mapy, BLE, Foreground Service, UI | [`android/app`](android/app) |
| **vela** (JS / UX) | príjem paketov, skladanie obrázka, dva režimy, gestá | [`vela`](vela) |

---

## ⌚ Dva režimy na náramku

<table>
<tr>
<th width="34%">Režim B – Šípky <sub>(predvolený)</sub></th>
<th width="66%">Režim A – Mapa <sub>(na šírku)</sub></th>
</tr>
<tr>
<td align="center"><img src="docs/images/band-arrow-mode.png" alt="Šípkový režim" width="190"></td>
<td align="center"><img src="docs/images/band-map-mode.png" alt="Mapový režim" width="100%"></td>
</tr>
<tr>
<td valign="top">

- čierne `#000000` pozadie (AMOLED pixely nesvietia)
- šípka, vzdialenosť, ulica, zostatok · ETA
- **len JSON**, približne 120 B na aktualizáciu
- displej smie zhasnúť, pri manévri zavibruje
- 👆 swipe hore → mapa

</td>
<td valign="top">

- vľavo (35 %) panel manévru, vpravo (65 %) živá mapa
- mapu kreslí **telefón** a pošle ju už otočenú o 90°
- 👆 **ťah** = posun mapy (`pan`) · **dvojklik** = späť na polohu · **ťuk** = šípky
- nový snímok najviac raz za 1,5 s, pri geste hneď

</td>
</tr>
</table>

<sub>Obrázky sú ilustračné mockupy (štylizovaná mapa), nie snímky z reálneho zariadenia. Generuje ich <a href="docs/images/generate.py"><code>docs/images/generate.py</code></a>.</sub>

**Sada šípok** (PNG v balíku appky, cez BLE sa neprenášajú):

<img src="docs/images/arrows.png" alt="Sada šípok" width="100%">

---

## 📡 Komunikačný protokol

Ľahký JSON protokol s krátkymi kľúčmi. Obrázky sa posielajú ako Base64 po kúskoch s kontrolným súčtom CRC32.
Celá špecifikácia je v **[docs/PROTOCOL.md](docs/PROTOCOL.md)**.

```mermaid
sequenceDiagram
    autonumber
    participant B as ⌚ Mi Band
    participant P as 📱 Telefón
    B->>P: hi {w:192, h:490, caps}
    P-->>B: nav {dir:"right", dist:"150 m", vib:true}
    Note over B: šípkový režim – len JSON
    B->>P: mode {m:"map"}
    P->>P: MapTilePipeline.render()
    P-->>B: fb {id:7, n:4, crc}
    P-->>B: fc ×4 (Base64)
    P-->>B: fe {id:7}
    B->>P: ack {id:7, ok:true}
    B->>P: pan {dx:40, dy:0}
    Note over P: urgent – bez čakania
    P-->>B: fb / fc / fe (nový výrez)
```

<details>
<summary><b>📦 Príklady správ</b></summary>

```jsonc
// telefón → náramok: navigácia (oba režimy)
{"v":1,"t":"nav","s":10,"m":"arrow","dir":"right","dist":"150 m","st":"Magistrála","rem":"4,2 km","eta":"14:35","vib":true}

// telefón → náramok: začiatok obrázka
{"v":1,"t":"fb","s":11,"id":7,"w":192,"h":318,"fmt":"jpg","rot":90,"len":11834,"n":4,"crc":2864031212}

// náramok → telefón: posun mapy (pixely landscape pohľadu)
{"v":1,"t":"pan","s":3,"dx":40,"dy":0}

// náramok → telefón: chýba kúsok č. 2 → telefón dopošle len ten
{"v":1,"t":"ack","s":4,"id":7,"ok":false,"miss":[2]}
```

</details>

| Pravidlo | Prečo |
|---|---|
| `nav` má vždy prednosť pred obrázkom | vibrácia pri odbočke nesmie čakať |
| Naraz je na ceste najviac 1 snímok, novší nahradí starší | pri posune mapy má zmysel len posledný výrez |
| Rovnaký obrázok (hash) sa neposiela | šetrí BLE aj batériu |
| `vis:false` zastaví posielanie obrázkov | appka na náramku nie je na displeji |

---

## 🖼️ MapTilePipeline

Z GPS polohy vznikne obrázok do ~12 KB pre displej náramku. Kód je v
[`MapTilePipeline.kt`](android/app/src/main/java/sk/miband/navigator/imaging/MapTilePipeline.kt),
výpočty v [`WebMercator.kt`](android/core/src/main/kotlin/sk/miband/navigator/core/geo/WebMercator.kt).

```mermaid
flowchart LR
    A["📍 GPS<br/>lat, lon"] --> B["Web Mercator<br/>world px pri zoome z"]
    B --> C["+ panOffset<br/>z gesta"]
    C --> D["dlaždice 256×256<br/>2–6 ks, paralelne"]
    D --> E["kompozícia<br/>318×192"]
    E --> F["trasa 🔵<br/>poloha 🔺<br/>čas · © Mapy.com"]
    F --> G["otočenie 90°<br/>→ 192×318"]
    G --> H["JPEG<br/>binárne hľadanie kvality"]
    H --> I["≤ 12 KB<br/>+ MD5 hash"]
```

```kotlin
val me     = WebMercator.toWorldPx(req.position, zoom)
val center = WorldPx(me.x + req.panOffsetX, me.y + req.panOffsetY)   // posun od používateľa
val origin = WorldPx(center.x - viewW / 2.0, center.y - viewH / 2.0)
val tiles  = WebMercator.tilesCovering(origin.x, origin.y, origin.x + viewW, origin.y + viewH, zoom)
// → paralelné stiahnutie z cache / Mapy.com → drawBitmap → trasa → šípka → rotate(90) → JPEG ≤ 12 KB
```

---

## 🗂️ Štruktúra repozitára

```
MiBand-Micro-Navigator/
├── 📄 README.md
├── 📁 docs/
│   ├── ARCHITECTURE.md        architektúra, batéria, roadmap, riziká
│   ├── PROTOCOL.md            protokol MBN v1
│   ├── SPIKE.md               krok 0: meranie spojenia s náramkom
│   └── images/                mockupy + generate.py
├── 📁 android/
│   ├── core/                  🧪 čistý Kotlin (testovaný)
│   │   ├── geo/               WebMercator, GeoMath
│   │   ├── nav/               Route, NavigationEngine, TurnDir
│   │   ├── protocol/          NavPacket, FrameChunker, BandCommand
│   │   └── spike/             merací protokol, SizeProbe, štatistiky, odporúčanie
│   └── app/                   🤖 Android
│       ├── data/              tiles/ · routing/ · gpx/
│       ├── imaging/           MapTilePipeline
│       ├── bridge/            XiaomiWearBridge, FrameScheduler
│       ├── service/           NavigationService (foreground)
│       ├── fallback/          GoogleMapsNotificationListener
│       ├── spike/             SpikeActivity, SpikeRunner (krok 0)
│       └── ui/                Compose obrazovky
└── 📁 vela/                   ⌚ Xiaomi Vela Quick App
    ├── src/manifest.json
    ├── src/pages/index/index.ux
    ├── src/pages/spike/index.ux   meracia stránka (krok 0)
    ├── src/common/protocol.js
    ├── src/common/arrows/*.png
    └── test/protocol.test.mjs
```

---

## 🧰 Technológie

| Oblasť | Voľba |
|---|---|
| Jazyk / UI | Kotlin 2.1, Jetpack Compose, MVVM + Clean Architecture |
| Mapa v telefóne | MapLibre Android + raster dlaždice Mapy.com |
| Mapy pre náramok | vlastný `TileRepository` (OkHttp + LruCache + súborová cache) |
| Poloha | Google Play Services Location (`FusedLocationProviderClient`) |
| Na pozadí | Foreground Service `type=location`, WorkManager (offline prefetch) |
| Úložisko | Room (trasy), DataStore (nastavenia) |
| Spojenie s náramkom | Xiaomi Wear Third-Party App SDK ⇄ Vela `@system.interconnect` |
| Náramok | Xiaomi Vela JS Quick App (`.ux`), `@system.file`, `@system.vibrator` |

---

## 🚀 Rýchly štart

**1. Testy jadra** (nepotrebujú Android SDK):

```bash
cd android && gradle -PcoreOnly :core:test
```

**2. Testy protokolu na strane náramku:**

```bash
node --experimental-default-type=module vela/test/protocol.test.mjs
```

**3. Android aplikácia:**

```bash
cp android/local.properties.example android/local.properties
```

- do `android/local.properties` doplň `MAPY_API_KEY=` (kľúč z developer.mapy.com; súbor je v `.gitignore`),
- stiahni Xiaomi Wear SDK `.aar` z Xiaomi developer portálu do `android/app/libs/`,
- otvor priečinok `android/` v Android Studiu.

**4. Appka pre náramok:** v Xiaomi Vela / AIoT IDE vytvor projekt zo šablóny pre Mi Band, skopíruj doň
`vela/src/pages` a `vela/src/common` a doplň `features` z `vela/src/manifest.json`. Podrobnosti sú vo [`vela/README.md`](vela/README.md).

> [!IMPORTANT]
> `applicationId` Android aplikácie a `package` vo `vela/src/manifest.json` **musia byť rovnaké** (`sk.miband.navigator`),
> inak Xiaomi Wear SDK appky nespáruje.

---

## 🔋 Batéria a stabilita

Cieľ: **6-hodinová túra** bez pádu a bez vybitia telefónu či náramku.

| | Telefón | Náramok |
|---|---|---|
| 📍 | GPS sa prispôsobuje: **1 s** pri odbočke · **2 s** bežne · **5 s** na dlhom úseku · **10 s** pri státí | bez GPS |
| 🖼️ | mapa sa kreslí len v mapovom režime a keď je appka na náramku viditeľná | predvolený šípkový režim bez obrázkov |
| 📶 | offline dlaždice, počas túry takmer žiadna sieť | BLE len pri zmene |
| 💡 | – | `keepScreenOn` len v mapovom režime, čierne pozadie |
| 🛡️ | Foreground Service, `START_STICKY`, výnimka z optimalizácie batérie | dvojitý buffer obrázka, kontrola CRC |

Podrobnosti sú v [ARCHITECTURE.md § 4](docs/ARCHITECTURE.md#4-batéria-a-stabilita-6-hodinová-túra).

---

## 🗺️ Roadmap

```mermaid
flowchart LR
    S0["0️⃣ Spike<br/>SDK + interconnect<br/>meranie BLE"] --> S1["1️⃣ Šípky<br/>GPX + engine<br/>+ vibrácie"]
    S1 --> S2["2️⃣ Routing<br/>Mapy.com<br/>plánovač"]
    S2 --> S3["3️⃣ Mapa<br/>pipeline<br/>+ gestá"]
    S3 --> S4["4️⃣ Offline<br/>a výdrž<br/>test 6 h"]
    S4 --> S5["5️⃣ Google Maps<br/>bridge"]
    S5 --> V1["🏁 v1.0"]
    style S0 fill:#ff9800,color:#fff
    style V1 fill:#2e7d32,color:#fff
```

- [x] Architektúra a špecifikácia protokolu
- [x] Jadro: Web Mercator, navigačný engine, kódovanie protokolu (+ unit testy)
- [x] Kostra Android aplikácie a Vela appky
- [x] **0 – Spike – kód:** diagnostická obrazovka, meracia stránka na náramku, simulovaný náramok ([SPIKE.md](docs/SPIKE.md))
- [ ] **0 – Spike – meranie** na reálnom Mi Band 9/10 a vyplnenie výsledkov
- [ ] **1 – Šípkový prototyp** s GPX trasou
- [ ] **2 – Plánovanie trás** cez Mapy.com
- [ ] **3 – Mapový režim** s posúvaním mapy
- [ ] **4 – Offline a výdrž** (test 6 h túry)
- [ ] **5 – Záložný režim Google Maps**
- [ ] **v1.0** – Hilt, Room, onboarding, zoom, viac modelov náramkov

---

## 📊 Stav projektu

| Časť | Stav |
|---|---|
| `android/core` | ✅ kompiluje sa, 7/7 testov prechádza (aj v CI) |
| `vela/src/common/protocol.js` | ✅ test v Node prechádza (aj v CI) |
| Spike (krok 0) | 🟡 kód pripravený, čaká na meranie s náramkom a Xiaomi Wear SDK |
| `android/app` | 🟡 kostra, zatiaľ neskompilovaná (chýba Xiaomi Wear SDK a UI) |
| `vela` appka | 🟡 kostra, zatiaľ nespustená na náramku |

> [!WARNING]
> **Na overenie na reálnom zariadení:** prístup k Xiaomi Wear SDK, reálna priepustnosť interconnectu,
> CSS `transform: rotate` na Vela, systémové gesto „späť“ a správanie appky na pozadí (vibrácie).
> Ku každému bodu je v [ARCHITECTURE.md § 6](docs/ARCHITECTURE.md#6-otvorené-otázky-a-riziká) pripravená náhrada.

---

## 📚 Dokumentácia

| Dokument | Obsah |
|---|---|
| 🏛️ [ARCHITECTURE.md](docs/ARCHITECTURE.md) | architektúra, balíky, knižnice, pipeline, Vela, batéria, roadmap, riziká |
| 📡 [PROTOCOL.md](docs/PROTOCOL.md) | presný formát správ telefón ⇄ náramok |
| 🧪 [SPIKE.md](docs/SPIKE.md) | krok 0: ako zmerať spojenie s náramkom, tabuľka výsledkov, rozhodovacie pravidlá |
| ⌚ [vela/README.md](vela/README.md) | appka pre náramok a čo treba overiť na firmvéri |

---

## ⚖️ Licencia a atribúcia

Kód je pod licenciou [MIT](LICENSE).
Mapové podklady a trasy: **© Seznam.cz, a.s. – [Mapy.com](https://mapy.com)**. Pri ich použití dodržuj podmienky Mapy.com API
(povinná atribúcia a logo, pravidlá cachovania).
Projekt nie je spojený so spoločnosťami Xiaomi, Garmin ani Google. Názvy produktov patria ich vlastníkom.
