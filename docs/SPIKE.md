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

> Overená zostava autora: **Mi Band 9 (M2345B1, HyperOS 2.3.98)**, **POCO X7 Pro (HyperOS 4, Android 17)**,
> **Mi Fitness 3.60.0i** (medzinárodná verzia), Windows 11 PC.

### 1. PC (Windows)

| Nástroj | Načo | Poznámka |
|---|---|---|
| **Android Studio** (obsahuje JDK 17 a `keytool`) | build APK | SDK a AVD daj na disk s miestom (`D:\Android\Sdk`), C: má málo |
| **Android SDK Platform-Tools** (`adb`) | inštalácia APK, debug Mi Fitness | inštaluje sa cez Studio → SDK Manager |
| **Git for Windows** | repo + `openssl` | `openssl` je v `C:\Program Files\Git\usr\bin` |
| **Node.js LTS** | Vela build (`aiot`), testy protokolu | |
| **Xiaomi Vela / AIoT IDE** (fork VS Code) | build `.rpk`, simulátor | z Xiaomi Vela dev portálu |

### 2. Telefón

1. *Nastavenia → O telefóne →* 7× ťuknúť na **verziu OS** → režim vývojára.
2. *Ďalšie nastavenia → Možnosti vývojára:* **Ladenie USB** a **Inštalovať cez USB** (HyperOS vyžaduje prihlásený Mi účet a SIM).
3. Po inštalácii MiBand Navigator: **Autoštart = zapnutý**, **Batéria = Bez obmedzení** (to isté pre **Mi Fitness**).
4. Mi Fitness musí byť **medzinárodná** verzia (`com.xiaomi.wearable`, verzia končí na `i`).
   Čínska `com.xiaomi.wearable.chn` tretie appky nepodporuje.

### 3. Spoločný podpis APK + .rpk

Xiaomi spojí appku v telefóne s appkou v náramku len keď majú **rovnaký package** (`sk.miband.navigator`)
**a rovnaký podpisový certifikát**. Inak `send()` na náramku zlyhá s kódom **1001/1006**.

```powershell
powershell -ExecutionPolicy Bypass -File tools\make-signing.ps1
```

Skript vytvorí `keys/miband-nav.jks` (Gradle) a `vela/sign/{debug,release}/certificate.pem + private.pem` (Vela).
Oba priečinky sú v `.gitignore`. Cestu a heslá zapíš do `android/local.properties` (vzor: `local.properties.example`).
Vypíše aj SHA-256 odtlačok – ten treba pri registrácii appky na Xiaomi dev portáli.

### 4. Xiaomi Wear SDK (.aar)

Stiahni ho z **Xiaomi Wear / Vela open platform** (vývojársky účet Xiaomi). Priamy odkaz neexistuje;
komunitné projekty ho volajú `xiaomi_wear_sdk.aar`. Skopíruj do `android/app/libs/` – Gradle zapne `src/xiaomi/java`.
Ak sa `XiaomiWearSdkImpl.kt` neskompiluje, uprav mená v tomto jednom súbore (zvyšok pozná len `WearSdk`).

Bez SDK appka beží proti simulovanému náramku – vhodné na odladenie UI, nie na merania.

### 5. Nahratie `.rpk` do náramku

Build funguje aj bez IDE (`aiot-toolkit` z npm, overené v CI):

```powershell
cd vela
npm install
npm run build        # -> vela\dist\sk.miband.navigator.debug.<verzia>.rpk
```

Ak existuje `vela/sign/debug/` (z `make-signing.ps1`), toolkit ním `.rpk` podpíše; inak použije svoj predvolený kľúč
(zobrazenie funguje, spojenie s APK nie).

**Do náramku** – jeden príkaz (telefón pripojený káblom, Ladenie USB povolené):

```powershell
powershell -ExecutionPolicy Bypass -File tools\deploy-band.ps1 -Bump
```

Skript zvýši `versionCode`, zostaví `.rpk`, nahrá ho do telefónu, otvorí skrytú stránku **Third App Support**
v Mi Fitness a vyplní package name. Ty už len v otvorenom výbere súborov ťukneš na `sk_miband_navigator.rpk`.
Ak sa náramok drží starej verzie, pridaj `-Uninstall`.

Postup je prevzatý z [oryonatan/xiaomi-band-development](https://github.com/oryonatan/xiaomi-band-development) (MIT).
Stránka sa otvára cez `app_process` a obfuskované triedy Mi Fitness (`tools/band-launcher/LaunchFragment.java`) –
po aktualizácii Mi Fitness sa to môže pokaziť. Záloha: **AstroBox** alebo **Notify for Xiaomi**.

> ⚠ **Overené 20. 12. 2026: Mi Fitness 3.60.0i túto cestu zablokovala.** `ThirdAppDebugFragment` už neexistuje;
> nástupca `com.xiaomi.fitness.devicesettings.base.cta.DeviceInstallAPPDebugFragment` je v aplikácii, ale obe
> hostiteľské aktivity (`…baseui.common.CommonBaseActivity`, `…devicesettings.base.CommonBaseActivity`) majú
> `exported=false` a Android ich zo shellu odmietne spustiť (`checkStartAnyActivityPermission`).
> Skript to vypíše a skončí. Na 3.60.x treba iný spôsob inštalácie (emulátor, Gadgetbridge, staršia Mi Fitness).

**Do emulátora** (bez náramku, rýchle ladenie rozloženia): v AIoT IDE spusti Vela emulátor, potom

```powershell
powershell -ExecutionPolicy Bypass -File tools\deploy-band.ps1 -Target Emulator
```

Ak náramok stránku `pages/spike` neotvorí sám po pripojení (`launchWearApp`), dočasne nastav `"entry": "pages/spike"`.

**Demo režim:** ak sa telefón do 4 s neozve (emulátor, náramok bez telefónnej appky), náramok sám prehráva
ukážkovú túru (`vela/src/common/demo.js`): všetky šípky, „mimo trasy“, cieľ a mapový režim s ukážkovou mapou.
Vľavo hore svieti žlté **DEMO**. Gestá fungujú: swipe hore = mapa, ťah v mape = iný výrez, dvojklik = späť na polohu,
ťuk = šípky (po geste demo 10 s nemení režim). Po pripojení telefónu sa demo samo vypne.
V AIoT IDE stačí **Debug**, náš skript netreba.

**AIoT IDE je po čínsky?** `Ctrl+Shift+P` → napíš `Configure Display Language` (alebo `配置显示语言`) → `English`
→ reštart. Ak angličtina v zozname nie je, v `%USERPROFILE%\.aiot-ide\argv.json` nastav `"locale": "en"`.

### 6. Spustenie

1. `android/` otvor v Android Studiu, telefón pripoj káblom, **Run**.
2. V telefóne: **MiBand Navigator → Spike / diagnostika spojenia → Pripojiť**.
3. Ak hlási `DISCONNECTED`, hoci je náramok v Mi Fitness pripojený, SDK vracia prázdny zoznam zariadení
   (známy problém). Doplň `WEAR_NODE_ID` do `local.properties` (ID nájdeš v logu `adb logcat | findstr -i node`).

### Chybové kódy

| Kód | Kde | Význam |
|---|---|---|
| `1001`, `1006` | `send` na náramku | podpis alebo package `.rpk` ≠ APK |
| `204` | `send` / `onclose` | telefónna appka nie je spojená |
| `NO_PERMISSION` | telefón | používateľ neudelil `DEVICE_MANAGER` + `NOTIFY` |
| `APP_NOT_INSTALLED` | telefón | `.rpk` nie je v náramku alebo má iný package |

Správy drž pod **~1 KB** (limit z komunitných appiek). Spike zmeria skutočné maximum – podľa neho sa nastaví `FrameChunker`.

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
