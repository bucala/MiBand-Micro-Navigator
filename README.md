# MiBand Micro Navigator

Turistická a cyklistická navigácia v štýle Garmin pre **Mi Band 9 / 10 / 11** (Xiaomi Vela).
Telefón (Android, Kotlin) plánuje trasu cez Mapy.com, počíta navigáciu a renderuje mapové výrezy;
náramok (Vela Quick App `.rpk`) je len zobrazovadlo a jednoduchý ovládač.

- **Architektúra:** [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)
- **Protokol telefón ⇄ náramok:** [docs/PROTOCOL.md](docs/PROTOCOL.md)
- **Android:** [`android/`](android) – `core` (čisté Kotlin: geometria, navigácia, protokol) + `app`
- **Náramok:** [`vela/`](vela) – Vela Quick App

## Rýchly štart

```bash
# testy jadra (nepotrebujú Android SDK)
cd android && gradle -PcoreOnly :core:test

# testy protokolu na strane náramku
node --experimental-default-type=module vela/test/protocol.test.mjs
```

Android app: skopíruj `android/local.properties.example` → `android/local.properties`, doplň `MAPY_API_KEY`,
pridaj Xiaomi Wear SDK `.aar` do `android/app/libs/` a otvor `android/` v Android Studiu.

Stav: návrh + kostra. Modul `app` a Vela appka ešte neboli skompilované ani spustené na zariadení.
