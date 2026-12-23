# Plán: navigátor na reálnom Mi Band 9

> Revízia 23. 12. 2026. Nahrádza verziu z 21. 12., ktorá obsahovala nesprávne tvrdenia (časť 5).
> Na našom náramku zatiaľ nebolo overené nič z tohto plánu; stav dôkazov je pri každom bode.

## 1. Rozhodnutie

- **C (natívne notifikácie) robíme ako prvé.** Nepotrebuje inštaláciu do náramku ani Xiaomi SDK.
- **`.rpk` zachovávame** ako plnú verziu (šípky, mapa, gestá). Nie je to slepá vetva: iné projekty ho na Band 9
  inštalujú a posielajú doň dáta z telefónu.
- C ostane užitočné aj potom: je to záloha pre prípad, že `.rpk` nebeží alebo je displej zhasnutý
  (ARCHITECTURE.md § 4 ju už predpokladá, v kóde ešte nie je).

## 2. Čo variant C naozaj je

Pôvodne: „kŕmiť vstavanú navigačnú obrazovku Band 9“. **Že taká obrazovka na Band 9 existuje, sme nikde nepotvrdili.**
Mi Fitness ju podľa dostupných zdrojov nemá a podobné appky posielajú buď notifikácie, alebo vlastnú `.rpk`.
Gadgetbridge 0.95 síce uvádza navigačné pokyny pre Xiaomi, ale nevidel som kód ani potvrdenie pre Band 9.

Realistické C je preto **notifikácia pri manévri**:

| | C – notifikácia | B – `.rpk` |
|---|---|---|
| Zobrazenie | text, napr. „↰ 50 m · Hlavná“ | veľká šípka, vzdialenosť, ulica, mapa |
| Priebežné odpočítavanie | nie (každá zmena = nová notifikácia) | áno |
| Mapa, gestá | nie | áno |
| Vibrácia | áno, podľa nastavenia náramku | áno, kým appka beží |
| Inštalácia do náramku | netreba | AstroBox |

Posielať teda len pri 200 m, 50 m, zídení z trasy a v cieli, nie pri každom GPS fixe.
Či font náramku zobrazí `↰ ↱ ↑`, treba overiť; záloha je text „Vľavo“.

Dve cesty, ako notifikáciu poslať:
1. bežná Android notifikácia, ktorú zrkadlí Mi Fitness – bez SDK, začať touto,
2. `NotifyApi.sendNotify(nodeId, title, text)` z Xiaomi SDK 1.4 – metóda v SDK existuje, správanie neoverené.

## 3. Prečo `.rpk` nie je slepá vetva

| Otázka | Zistenie | Zdroj |
|---|---|---|
| Inštalácia vlastného `.rpk` na Band 9 | AstroBox: stránka zariadenia → aplikácie → **+** → súbor | KlikBand (skúšané na Band 9 z Macu), band9-quickapps |
| Živé dáta telefón → náramok | cez Xiaomi SDK a **Mi Fitness**, na Band 9; rovnaký package a podpisový kľúč | Band OTP (`BandLink.java`) |
| Sedí náš kód so SDK? | mená a parametre v `XiaomiWearSdkImpl.kt` zodpovedajú SDK 1.4; **neskompilované** | prezreté `xms-wearable-lib_1.4_release.aar` |
| Navigácia vrátane mapy | funguje na Band 10 (BandNav); pre Band 9 len nepriame zmienky | README BandNav |
| Gadgetbridge | vie inštalovať `.rpk`; 2026.11.1 vie aj posielať správy, ale s chybou, ktorú BandNav obchádza záplatou | zdrojový kód, poznámky BandNav |

Poznámky:
- AstroBox potrebuje spojenie s náramkom, ktoré inak drží Mi Fitness, a prihlásenie Xiaomi účtom alebo AuthKey.
  Je to neoficiálny nástroj. **Náramok v Mi Fitness neodpájať** – kľúč sa tým zneplatní.
- AuthKey a logy Mi Fitness sú ako heslo, nikam ich neposielať.
- `.rpk` zostavený bez `vela/sign/` je podpísaný predvoleným kľúčom: demo pôjde, spojenie s telefónom **nie**.
- Xiaomi SDK nepatrí do repa; súbor `.aar` ide do `android/app/libs/`.

## 4. Postup

**Krok 1 – test C bez programovania (náramok ostáva v Mi Fitness).**
Povoliť Google Mapy v upozorneniach Mi Fitness a spustiť navigáciu. Zapísať, čo náramok ukáže:
nič / jednu notifikáciu / aktualizovanú notifikáciu / celú navigačnú obrazovku.
Posledná možnosť by vrátila do hry pôvodnú predstavu C.

**Krok 2 – C v našej appke.** Notifikácie pri manévri z `NavigationService` na samostatnom kanáli.
Predpoklad: telefónna appka zatiaľ nemá plánovač ani tlačidlo na spustenie navigácie (`MainActivity` je TODO),
takže treba aspoň načítanie GPX a štart, alebo simulovanú trasu.

**Krok 3 – `.rpk` demo na náramku** cez AstroBox. Overí zobrazenie, otočený panel a gestá na skutočnom HW.

**Krok 4 – živé spojenie.** Spoločný kľúč (`tools/make-signing.ps1`), SDK do `app/libs`, nový build oboch častí,
návrat do Mi Fitness a meranie podľa SPIKE.md. Výsledok rozhodne o mapovom režime.

Kroky 1 a 3 sú nezávislé a obe sa dajú spraviť hneď.

## 5. Opravy oproti verzii z 21. 12.

| Pôvodné tvrdenie | Skutočnosť |
|---|---|
| Band 9 má natívnu turn-by-turn obrazovku | nepotvrdené |
| Gadgetbridge jej formát z väčšej časti zreverzoval | nemal som na to zdroj |
| Živý kanál do `.rpk` je nevyriešený | platilo len mimo Mi Fitness; cez Mi Fitness funguje iným projektom na Band 9 |
| Vlastný `.rpk` vie nahrať len Gadgetbridge, prípadne obchod „Aw“ | vie to aj AstroBox (SPIKE.md ho už uvádzal ako zálohu) |
| „Aw“ = AmazFaces | nepotvrdené; appka je z amazfitwatchfaces.com. Z obchodu inštaluje `.rpk`, vlastný súbor neoverené |

Naďalej platí: ciferník `.bin` živú navigáciu nezobrazí, webový `miband_modifier` na Band 9 nenainštaluje nič
a skrytá stránka v Mi Fitness 3.60.0i je zablokovaná.

## Zdroje

- Band OTP (Band 9, telefón ⇄ `.rpk`): https://github.com/TheOverthinkerDev/mi-band-9-mfa-fork
- KlikBand (Band 9, AstroBox aj Gadgetbridge): https://github.com/ashafizullah/klikband
- band9-quickapps (postup AstroBox): https://github.com/tdangeti9/band9-quickapps
- BandNav (Band 10, navigácia): https://github.com/minhngoc2512/bandnav
- Gadgetbridge 0.95: https://gadgetbridge.org/blog/release-0_95_01/
- AstroBox: https://astrobox.online/en/downloads
