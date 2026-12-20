# MBN protokol v1 (telefón ⇄ Mi Band)

Referenčné implementácie:
- Android: `android/core/src/main/kotlin/sk/miband/navigator/core/protocol/Protocol.kt`, `android/app/.../bridge/`
- Vela: `vela/src/common/protocol.js`, `vela/src/pages/index/index.ux`

## 1. Transport

| Vrstva | Telefón | Náramok |
|---|---|---|
| API | Xiaomi Wear Third-Party App SDK – `MessageApi.sendMessage(nodeId, ByteArray)` + listener | `@system.interconnect` – `conn.send({data})`, `conn.onmessage` |
| Cesta | aplikácia → Mi Fitness (Xiaomi Wear) → BLE → Vela runtime | |
| Párovanie | rovnaký **package name** a registrovaný podpis appky | `manifest.json → package` |

Interconnect prenáša **textové/JSON správy**, nie surový binárny stream. Preto:
- každá správa je jeden JSON objekt (UTF‑8),
- binárne dáta (obrázok) idú ako **Base64 v kúskoch** (+33 % réžia, ale funguje všade),
- veľkosť kúsku je konfigurovateľná (`FrameChunker(chunkBytes)`), štart 3 KB surových dát ≈ 4 KB textu; reálny limit správy a priepustnosť **zmerať v kroku 0 roadmapy**.

## 2. Obálka

```json
{ "v": 1, "t": "<typ>", "s": 123, ...pole... }
```
- `v` – verzia protokolu (náramok ignoruje správy s vyššou major verziou),
- `t` – typ správy (krátky reťazec),
- `s` – poradové číslo odosielateľa (ladenie, detekcia straty).

Kľúče sú zámerne 1–3 znaky – BLE je úzke hrdlo.

## 3. Telefón → náramok

### `nav` – stav navigácie (oba režimy, ~80–150 B)
```json
{"v":1,"t":"nav","s":10,"m":"arrow","dir":"right","dist":"150 m","st":"Magistrála","rem":"4,2 km","eta":"14:35","vib":true}
```
| pole | význam |
|---|---|
| `m` | režim `arrow` \| `map` (telefón je zdroj pravdy) |
| `dir` | `straight, slight_left, left, sharp_left, slight_right, right, sharp_right, uturn, roundabout, arrive, off` = názov PNG v `common/arrows/` |
| `dist` | už naformátovaná vzdialenosť k manévru (náramok nič nepočíta) |
| `st` | ulica / chodník, max 24 znakov |
| `rem`, `eta` | zostávajúca vzdialenosť, čas príchodu |
| `off` | `true` = mimo trasy |
| `vib` | `true` = zavibruj (blíži sa manéver: 200 m a 50 m; prvý prechod do off-route) |
| `rx` | výjazd z kruhového objazdu (voliteľné) |

Posiela sa pri každom GPS fixe, ale **len ak sa zmenil obsah** (dedup v telefóne).

### Prenos obrázka: `fb` → `fc`×n → `fe`
```json
{"v":1,"t":"fb","s":11,"id":7,"w":192,"h":318,"fmt":"jpg","rot":90,"len":11834,"n":4,"crc":2864031212}
{"v":1,"t":"fc","s":12,"id":7,"i":0,"d":"/9j/4AAQSkZJRg..."}
...
{"v":1,"t":"fe","s":16,"id":7}
```
- `w,h` – rozmery **už otočeného** obrázka (tak, ako sa zobrazí na fyzickom displeji),
- `rot` – o koľko ho telefón otočil (informatívne; náramok podľa toho prepočítava gestá),
- `crc` – CRC32 celých dát (IEEE, rovnaké ako `java.util.zip.CRC32`),
- nový `fb` **zahodí** rozpracovaný starší snímok (latest-wins).

Náramok po `fe` odpovie `ack`. Telefón má max. **1 snímok vo vzduchu**.

### `vib` – samostatná vibrácia
```json
{"v":1,"t":"vib","p":"short"}   // short | long
```

### `cfg` – konfigurácia
```json
{"v":1,"t":"cfg","panelInImage":true}
```

### `hi_ack` – odpoveď na hello (voliteľné, nesie napr. preferovaný formát)

## 4. Náramok → telefón

| typ | príklad | význam |
|---|---|---|
| `hi` | `{"t":"hi","ver":"0.1.0","w":192,"h":490,"caps":["jpg","png","rot"]}` | po pripojení; telefón podľa `w,h` nastaví veľkosť výrezu (Band 9 = 192×490, Band 10 = 212×520 – **neodhadovať, brať z hello**) |
| `pan` | `{"t":"pan","dx":40,"dy":0}` | ťah prsta v **pixeloch landscape pohľadu**; kladné dx = prst doprava. Telefón: `panOffset -= (dx,dy)` |
| `recenter` | `{"t":"recenter"}` | dvojklik → pan = 0 |
| `zoom` | `{"t":"zoom","d":1}` | ±1 úroveň (v1.0) |
| `mode` | `{"t":"mode","m":"map"}` | používateľ prepol režim |
| `ack` | `{"t":"ack","id":7,"ok":false,"miss":[2]}` | potvrdenie snímky; `miss` = indexy chýbajúcich `fc` → telefón dopošle len tie |
| `vis` | `{"t":"vis","on":false}` | appka na náramku skrytá → telefón prestane posielať obrázky |

## 5. Časovanie a tok

```
Band                     Phone
 |-- hi ------------------>|  nastav rozmery, pošli aktuálny nav
 |<----------------- nav --|  každý fix (ak zmena)
 |-- mode map ------------>|
 |<-- fb, fc, fc, fc, fe --|  render ~150–300 ms + prenos
 |-- ack ok -------------->|
 |-- pan dx=40 ----------->|  urgent: ignoruje min. interval
 |<-- fb ... fe -----------|
```

Pravidlá:
1. `nav` má prednosť pred obrázkom, posiela sa vždy hneď.
2. Obrázok max. raz za `minIntervalMs` (1,5 s), okamžite pri geste.
3. Rovnaký hash obrázka sa neposiela.
4. Žiadny ACK do 6 s → snímok sa považuje za stratený, nasledujúci ho nahradí (žiadne retry slučky).
5. `vis:false` → žiadne obrázky, len `nav` (kvôli vibráciám).

## 6. Režim „Google Maps bridge“
Rovnaký `nav` paket; `dir` sa odvodzuje klasifikáciou ikony z notifikácie, `dist`/`st` z textov notifikácie. Obrázky sa v tomto režime neposielajú.
