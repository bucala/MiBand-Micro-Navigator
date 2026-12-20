#!/usr/bin/env python3
"""Prekreslí U-turn šípku (vela/src/common/arrows/uturn.png) ako jeden súvislý ťah.
Pôvodná bola poskladaná z kúskov a v napojeniach sa lámala. Štýl (120x120, biely
ťah 12 px, priehľadné pozadie, hrot ~34 px) sedí s ostatnými šípkami.
Spustenie:  python3 tools/make-uturn-arrow.py
"""
from PIL import Image, ImageDraw

N = 120          # cieľová veľkosť
SS = 4           # supersampling pre hladké hrany
STROKE = 12      # hrúbka ťahu (ako ostatné šípky)
WHITE = (255, 255, 255, 255)

Lx, Rx = 40, 80  # stredy ľavého a pravého ramena
Cy = 30          # stred horného oblúka
R = (Rx - Lx) / 2
ARROW_BASE_Y = 82
BOTTOM_Y = 112
AHW = 34         # šírka hrotu

im = Image.new("RGBA", (N * SS, N * SS), (0, 0, 0, 0))
d = ImageDraw.Draw(im)
s = lambda v: int(round(v * SS))
w = STROKE * SS


def disc(cx, cy, r):
    d.ellipse([s(cx) - r, s(cy) - r, s(cx) + r, s(cy) + r], fill=WHITE)


# horný oblúk (180°..360° = horná polovica), vľavo aj vpravo končí presne v Lx/Rx na y=Cy
d.arc([s(Lx) - w // 2, s(Cy - R) - w // 2, s(Rx) + w // 2, s(Cy + R) - w // 2],
      180, 360, fill=WHITE, width=w)
# pravé rameno: od oblúka rovno dole (chvost, zaoblený koniec)
d.line([(s(Rx), s(Cy)), (s(Rx), s(BOTTOM_Y))], fill=WHITE, width=w)
disc(Rx, BOTTOM_Y, w // 2)
# ľavé rameno: od oblúka dole k základni hrotu
d.line([(s(Lx), s(Cy)), (s(Lx), s(ARROW_BASE_Y))], fill=WHITE, width=w)
# kruhy v napojeniach oblúk–rameno, aby nevznikla medzera
disc(Lx, Cy, w // 2)
disc(Rx, Cy, w // 2)
# hrot nadol na ľavom ramene
d.polygon([(s(Lx - AHW / 2), s(ARROW_BASE_Y)),
           (s(Lx + AHW / 2), s(ARROW_BASE_Y)),
           (s(Lx), s(BOTTOM_Y))], fill=WHITE)

im = im.resize((N, N), Image.LANCZOS)
out = "vela/src/common/arrows/uturn.png"
im.save(out, optimize=True)
print("uložené:", out, im.size)
