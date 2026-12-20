"""Ukážkové mapy pre demo režim náramku (vela/src/common/demo/map{0,1,2}.jpg).
Štylizovaná kresba, nie dlaždice Mapy.com. Spustenie z koreňa repa: python3 vela/scripts/make-demo-maps.py
Landscape výrez 319×192 (mapová časť z 490×192), otočený o 90° v smere hodín ako v MapTilePipeline
(Matrix.postRotate(90)) → súbor 192×319. Posunuté výrezy simulujú posun mapy prstom."""
import math, random
from PIL import Image, ImageDraw, ImageFilter

W, H = 900, 420              # veľká "svetová" plocha, z nej berieme výrezy
CW, CH = 319, 192            # landscape výrez (mapová časť)
OUT = "vela/src/common/demo/"

def world():
    random.seed(7)
    im = Image.new("RGB", (W, H), (238, 236, 226)); d = ImageDraw.Draw(im)
    for _ in range(14):  # lesy
        cx, cy, r = random.randint(0, W), random.randint(0, H), random.randint(40, 110)
        pts = [(cx + r * (0.7 + 0.3 * random.random()) * math.cos(t), cy + r * (0.7 + 0.3 * random.random()) * math.sin(t))
               for t in [i * math.pi / 8 for i in range(16)]]
        d.polygon(pts, fill=(200, 226, 184))
    for k in range(12):  # vrstevnice
        pts = [(x, 30 + k * 34 + 18 * math.sin(x / 70 + k * 0.7)) for x in range(0, W + 10, 6)]
        d.line(pts, fill=(214, 190, 160), width=1)
    road = [(0, 330), (300, 280), (600, 320), (W, 300)]
    d.line(road, fill=(255, 255, 255), width=8); d.line(road, fill=(250, 210, 120), width=5)
    for p in ([(90, 0), (220, 200), (160, H)], [(520, 0), (640, 190), (W, 160)]):
        d.line(p, fill=(200, 60, 60), width=2)  # značené chodníky
    d.ellipse((700, 60, 740, 88), fill=(150, 200, 235))  # pleso
    return im.filter(ImageFilter.SMOOTH)

ROUTE = [(40, 360), (200, 250), (330, 210), (450, 150), (620, 120), (860, 70)]
POS = (330, 210)  # aktuálna poloha na trase

def frame(img, ox, oy):
    im = img.copy(); d = ImageDraw.Draw(im)
    d.line(ROUTE, fill=(255, 255, 255), width=9); d.line(ROUTE, fill=(30, 110, 240), width=5)  # trasa
    x, y = POS  # poloha: šípka v smere trasy
    ang = math.atan2(150 - 210, 450 - 330)
    tip = (x + 14 * math.cos(ang), y + 14 * math.sin(ang))
    l = (x + 9 * math.cos(ang + 2.5), y + 9 * math.sin(ang + 2.5))
    r = (x + 9 * math.cos(ang - 2.5), y + 9 * math.sin(ang - 2.5))
    d.ellipse((x - 13, y - 13, x + 13, y + 13), fill=(255, 255, 255))
    d.polygon([tip, l, (x, y), r], fill=(230, 40, 40))
    crop = im.crop((ox, oy, ox + CW, oy + CH))
    return crop.transpose(Image.Transpose.ROTATE_270)  # PIL ROTATE_270 = 90° v smere hodín

if __name__ == "__main__":
    w = world()
    # výrez 0 = vycentrovaný na polohu, 1 a 2 = posun doprava / doľava (demo "pan")
    for i, dx in enumerate((0, 120, -120)):
        ox = POS[0] - CW // 2 + dx; oy = POS[1] - CH // 2
        f = frame(w, ox, oy)
        assert f.size == (192, 319), f.size
        f.save(OUT + "map%d.jpg" % i, quality=70, optimize=True)
        print(OUT + "map%d.jpg" % i, f.size)
