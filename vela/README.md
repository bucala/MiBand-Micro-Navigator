# Vela Quick App (Mi Band 9 / 10 / 11)

Pasívne zobrazovadlo pre MiBand Micro Navigator. Protokol: `../docs/PROTOCOL.md`.

```
vela/
├── src/
│   ├── manifest.json          # package MUSÍ byť zhodný s applicationId Android appky
│   ├── app.ux
│   ├── pages/index/index.ux   # oba režimy (šípky / mapa) + gestá + príjem obrázkov
│   └── common/
│       ├── protocol.js        # Base64, CRC32, skladanie snímok, prepočet gest (čisté JS)
│       └── arrows/*.png       # 120×120 biele šípky na priehľadnom pozadí
└── test/protocol.test.mjs     # node --experimental-default-type=module vela/test/protocol.test.mjs
```

**Postup v Xiaomi Vela / AIoT IDE:** vytvor nový projekt zo šablóny pre Mi Band (IDE vygeneruje správne
polia `manifest.json` pre tvoj FW – `minAPILevel`, `deviceTypeList`, `designWidth`), potom skopíruj
`pages/`, `common/` a doplň `features` z tohto repozitára. Polia v našom `manifest.json` sú referenčné – over ich voči šablóne.

Veci, ktoré treba overiť na reálnom náramku (FW sa líšia):
- `transform: rotate(90deg)` v CSS – ak nefunguje, pošli z telefónu `{"t":"cfg","panelInImage":true}` a telefón vykreslí panel do obrázka.
- či `onmessage` dostáva `data` ako string alebo objekt (kód zvláda oboje),
- či systémové gesto „swipe doprava = späť“ neprebije `ontouchend` (ak áno, panovanie len hore/dole/vľavo alebo cez ťukacie zóny),
- `@system.brightness.setKeepScreenOn` dostupnosť,
- podpora `webp` v `<image>` (default je JPEG).
