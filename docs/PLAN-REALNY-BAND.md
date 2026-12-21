# Plán: navigátor na reálnom Mi Band 9

Zhrnutie zistení a realistický plán, ako dostať navigátor na fyzický náramok.
Stav: emulátor funguje kompletne; reálny náramok rieši tento dokument.

## 1. Dva formáty na Band 9 — nezamieňať

| Formát | Čo to je | Čím sa tvorí/inštaluje | Vie prijímať živé dáta z telefónu? |
|--------|----------|------------------------|-----------------------------------|
| **`.rpk`** | Vela Quick App (plná appka s JS logikou) | Vela SDK → náš build; inštalácia natívne cez SPP | **Áno** — cez interconnect / Intent API |
| **`.bin`** | Ciferník (watchface) — deklaratívny layout | AmazFaces / EasyFace Studio | **Nie** — len vstavané dáta náramku |

Náš navigátor **musí** byť `.rpk`. Nedá sa spraviť ako ciferník — viď bod 3.

## 2. Čo je „Aw" appka

„Aw" = **AmazFaces** (apps.apple.com/app/amazfaces). Má dve časti:
- **Studio** (screenshot): navrhuje **ciferníky**, pre Band 9 výstup **`.BIN`**. Flashuje do náramku natívne.
- **Obchod**: distribuuje aj `.rpk` appky (odtiaľ prišiel Tetris).

Dôležité: Studio robí `.BIN` (ciferníky), nie náš formát `.rpk`.

## 3. Prečo navigátor NEMÔŽE byť ciferník (`.BIN`)

Ciferník na Band 9 je len layout naviazaný na **pevný zoznam vstavaných údajov**
náramku: čas, dátum, kroky, tep, batéria, kalórie, počasie. Nemá:
- runtime na vlastnú JS logiku,
- žiadny kanál, ktorým by prijal od nášho telefónneho appky mapovú dlaždicu,
  šípku manévru či navigačný JSON paket.

Čiže ciferník vie zobraziť len to, čo náramok sám má zo senzorov. Živú navigáciu
z telefónu zobraziť nevie. **Watchface ako navigátor = slepá ulička.**

## 4. Kanály na inštaláciu nášho `.rpk` na reálny Band 9

| Kanál | Inštalácia `.rpk`? | Stav |
|-------|--------------------|------|
| Mi Fitness debug (sideload) | — | **Blokované** — odstránené v Mi Fitness 3.60.0i |
| Web (`miband_modifier`) | — | **Nemožné** — Web Bluetooth nevie Classic/SPP (potvrdené v jeho kóde) |
| AmazFaces obchod | Áno (Tetris) | **?** — nevie sa, či berie vlastný/lokálny `.rpk` (Studio je len `.BIN`) |
| **Gadgetbridge** (open source) | **Áno** | PR #5864 „Xiaomi: RpkService and App management", testované na Mi Band 9 |

Gadgetbridge je natívna Android appka → vie SPP → vie nahrať `.rpk` do Band 9
cez Bluetooth. To rieši **inštaláciu**.

## 5. Skutočný tvrdý blocker: živý dátový kanál (interconnect)

Gadgetbridge **issue #7218**: aj po nainštalovaní `.rpk` cez Gadgetbridge
**watchappka nedostávala správy z telefónu**. Nahlasovateľ zistil, že:
- **package name + podpisový certifikát sa musia zhodovať** medzi band `.rpk`
  a telefónnou appkou (toto Mi Fitness vynucuje),
- a samotné posielanie správ telefón↔náramok (interconnect / Intent API) je
  mimo Mi Fitness **nedoriešené** (to je práve náplň #7218).

Dôsledok pre nás: **inštalácia je riešiteľná (Gadgetbridge), ale živý kanál
telefón→náramok mimo Mi Fitness je ťažká, zatiaľ nevyriešená časť.** Bez neho by
náš `.rpk` na náramku bežal len v demo režime (bez reálnej trasy).

- Package/cert zhoda = **v našej réžii** (ovládame náš `.rpk` aj náš telefónny app).
- Či Gadgetbridge správy interconnectu vôbec prenáša = **otvorené, overiť**.

## 6. Plán — tri cesty

### Cesta A — Emulátor (hotová, náš spoľahlivý demo/dev terč)
- Navigátor beží kompletne v emulátore (mapa, manévre, near/cieľ, U-šípka).
- Ostáva: doladenie podľa chuti (obrazovka cieľa, indikátor „odpojené", prechody).
- **Výhoda:** funguje dnes, 0 blockerov. **Nevýhoda:** nie je to reálny náramok.

### Cesta B — Reálny náramok cez Gadgetbridge (R&D)
1. **Inštalačný spike:** cez Gadgetbridge (PR #5864 / jeho vydanie) nahrať náš
   `.rpk` na Band 9. Overiť, že sa appka na náramku spustí.
2. **Interconnect spike:** zistiť, či Gadgetbridge prenesie naše pakety
   telefón→náramok. Zladiť package name + podpis medzi `.rpk` a telefónnou appkou.
3. Ak interconnect cez Gadgetbridge nejde → buď prispieť do #7218, alebo Cesta C.
- **Výhoda:** open source, auditovateľné, bez Mi Fitness. **Nevýhoda:** krok 2 je
  neistý, prípadne vlastný výskum protokolu.

### Cesta C — Využiť NATÍVNU navigačnú obrazovku Band 9 (najsľubnejšie pre HW)
Band 9 **už vie** zobraziť turn-by-turn šípky, keď na telefóne beží Google Maps /
Amap navigácia (cez štandardný nav-data kanál náramku). Namiesto vlastného `.rpk`
by náš telefónny app **kŕmil vstavanú nav obrazovku** náramku našimi dátami
(emulácia nav notifikácií / nav-data protokolu, ktorý Gadgetbridge z veľkej časti
zreverzoval).
- **Výhoda:** obchádza ZÁROVEŇ inštaláciu aj interconnect — žiadna vlastná band
  appka netreba. **Nevýhoda:** treba zreverzovať formát nav rámcov.

## 7. Čo viem spraviť ja hneď (bez náramku)
- Doladiť emulátorovú verziu (Cesta A).
- Overiť stav Gadgetbridge PR #5864 (či je zmergovaný / v ktorom vydaní) a zistiť
  presný postup inštalácie `.rpk` — keď Codeberg prestane blokovať IP.
- Naštudovať z Gadgetbridge zdrojov formát interconnectu aj nav-data kanála
  (podklad pre Cestu B aj C).
- Zladiť package name/podpis nášho `.rpk` s plánovanou telefónnou appkou.

## 8. Čo potrebuje teba / tvoj PC / náramok
- Overiť v AmazFaces **obchode** (nie Studiu), či sa dá nahrať vlastný lokálny `.rpk`.
- Nainštalovať Gadgetbridge a vyskúšať nahratie nášho `.rpk` na Band 9.
- Prípadné testy párovania/odpájania Mi Fitness.

## Zdroje
- Gadgetbridge RPK app management (PR): https://codeberg.org/Freeyourgadget/Gadgetbridge/pulls/5864
- Gadgetbridge interconnect/Intent messaging (issue): https://codeberg.org/Freeyourgadget/Gadgetbridge/issues/7218
- EasyFace (watchface editor, Band 9): https://github.com/m0tral/EasyFace
- AmazFaces: https://apps.apple.com/my/app/amazfaces/id1462259687
