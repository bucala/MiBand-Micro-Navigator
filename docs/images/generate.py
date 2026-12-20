"""Generuje ilustračné obrázky pre README (mockupy obrazoviek náramku, šípky, hero banner).
Spustenie z koreňa repozitára:  python3 docs/images/generate.py   (vyžaduje Pillow)
Mapa v mockupe je štylizovaná kresba, nie skutočné dlaždice Mapy.com."""
import math, random
from PIL import Image, ImageDraw, ImageFont, ImageFilter

S = 2  # zväčšenie (retina)
OUT = "docs/images/"
ARROWS = "vela/src/common/arrows/"
FB = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
FR = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
f = lambda size, bold=True: ImageFont.truetype(FB if bold else FR, size * S)

def arrow_img(name, px):
    a = Image.open(ARROWS + name + ".png").convert("RGBA")
    return a.resize((px * S, px * S), Image.LANCZOS)

def ctext(d, cx, y, txt, font, fill):
    w = d.textlength(txt, font=font)
    d.text((cx - w / 2, y), txt, font=font, fill=fill)

# ---------- obrazovka: šípkový režim 192×490 ----------
def screen_arrow(dirname="right", dist="150 m", street="Magistrála", foot="4,2 km  ·  14:35"):
    W, H = 192 * S, 490 * S
    im = Image.new("RGBA", (W, H), (0, 0, 0, 255)); d = ImageDraw.Draw(im)
    a = arrow_img(dirname, 150); im.alpha_composite(a, ((W - a.width) // 2, 95 * S))
    ctext(d, W / 2, 262 * S, dist, f(52), (255, 255, 255))
    ctext(d, W / 2, 330 * S, street, f(21, False), (190, 190, 190))
    ctext(d, W / 2, 385 * S, foot, f(18, False), (130, 130, 130))
    d.ellipse((166 * S, 14 * S, 176 * S, 24 * S), fill=(46, 204, 113))
    return im

# ---------- štylizovaná turistická mapa ----------
def fake_map(w, h, seed=7):
    random.seed(seed)
    im = Image.new("RGBA", (w, h), (238, 236, 226, 255)); d = ImageDraw.Draw(im)
    for _ in range(7):  # lesy
        cx, cy, r = random.randint(0, w), random.randint(0, h), random.randint(60, 160) * S
        pts = [(cx + r * (0.7 + 0.3 * random.random()) * math.cos(t), cy + r * (0.7 + 0.3 * random.random()) * math.sin(t))
               for t in [i * math.pi / 8 for i in range(16)]]
        d.polygon(pts, fill=(200, 226, 184, 255))
    for k in range(9):  # vrstevnice
        pts = [(x, h * 0.15 + k * 34 * S + 22 * S * math.sin(x / (70 * S) + k * 0.7)) for x in range(0, w + 10, 6)]
        d.line(pts, fill=(214, 190, 160, 255), width=S)
    d.line([(0, h * 0.82), (w * 0.4, h * 0.7), (w, h * 0.78)], fill=(255, 255, 255, 255), width=7 * S)  # cesta
    d.line([(0, h * 0.82), (w * 0.4, h * 0.7), (w, h * 0.78)], fill=(250, 210, 120, 255), width=4 * S)
    for p in ([(w * 0.1, 0), (w * 0.3, h * 0.5), (w * 0.2, h)], [(w * 0.6, 0), (w * 0.75, h * 0.45), (w, h * 0.4)]):
        d.line(p, fill=(200, 60, 60, 255), width=2 * S)  # značené chodníky
    d.ellipse((w * 0.83, h * 0.12, w * 0.83 + 26 * S, h * 0.12 + 18 * S), fill=(150, 200, 235, 255))  # pleso
    return im.filter(ImageFilter.SMOOTH)

# ---------- obrazovka: mapový režim (landscape 490×192) ----------
def screen_map_landscape():
    W, H = 490 * S, 192 * S
    im = Image.new("RGBA", (W, H), (0, 0, 0, 255)); d = ImageDraw.Draw(im)
    pw = 171 * S
    d.rectangle((0, 0, pw, H), fill=(17, 20, 24))
    a = arrow_img("left", 80); im.alpha_composite(a, ((pw - a.width) // 2, 14 * S))
    ctext(d, pw / 2, 100 * S, "50 m", f(38), (255, 255, 255))
    ctext(d, pw / 2, 150 * S, "Žltá značka", f(16, False), (200, 200, 200))
    m = fake_map(W - pw, H); md = ImageDraw.Draw(m)
    route = [(-10 * S, 170 * S), (60 * S, 150 * S), (140 * S, 120 * S), (160 * S, 96 * S), (150 * S, 60 * S), (190 * S, 20 * S), (250 * S, -10 * S)]
    md.line(route, fill=(255, 255, 255), width=9 * S, joint="curve")
    md.line(route, fill=(0, 122, 255), width=5 * S, joint="curve")
    x, y = 120 * S, 128 * S; ang = math.radians(60)
    tri = [(0, -16), (12, 13), (0, 7), (-12, 13)]
    pts = [(x + S * (px * math.cos(ang) - py * math.sin(ang)), y + S * (px * math.sin(ang) + py * math.cos(ang))) for px, py in tri]
    md.polygon(pts, fill=(255, 59, 48), outline=(255, 255, 255), width=2 * S)
    ft = f(18); md.text((m.width - md.textlength("14:21", font=ft) - 48 * S, 10 * S), "14:21", font=ft, fill=(255, 255, 255), stroke_width=2 * S, stroke_fill=(0, 0, 0))
    md.text((5 * S, H - 14 * S), "© Mapy.com", font=f(9, False), fill=(90, 90, 90))
    im.alpha_composite(m, (pw, 0))
    return im

# ---------- telo náramku okolo obrazovky ----------
def band(screen, landscape=False, strap=True):
    sw, sh = screen.size
    pad = 16 * S
    bw, bh = sw + 2 * pad, sh + 2 * pad
    r = min(bw, bh) // 2 - 4 * S
    strap_len = 120 * S if strap else 0
    if landscape:
        W, H = bw + 2 * strap_len, bh + 40 * S
    else:
        W, H = bw + 40 * S, bh + 2 * strap_len
    im = Image.new("RGBA", (W, H), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    ox, oy = (W - bw) // 2, (H - bh) // 2
    sc = (52, 56, 62)
    if strap:
        if landscape:
            d.rounded_rectangle((0, oy + 18 * S, W, oy + bh - 18 * S), radius=30 * S, fill=sc)
        else:
            d.rounded_rectangle((ox + 18 * S, 0, ox + bw - 18 * S, H), radius=30 * S, fill=sc)
    d.rounded_rectangle((ox - 3 * S, oy - 3 * S, ox + bw + 3 * S, oy + bh + 3 * S), radius=r + 3 * S, fill=(150, 155, 162))
    d.rounded_rectangle((ox, oy, ox + bw, oy + bh), radius=r, fill=(8, 8, 10))
    mask = Image.new("L", screen.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, sw, sh), radius=min(sw, sh) // 2 - 10 * S, fill=255)
    im.paste(screen, (ox + pad, oy + pad), mask)
    return im

def shadowed(img, bg):
    sh = Image.new("RGBA", img.size, (0, 0, 0, 0))
    sh.paste((0, 0, 0, 120), (0, 0), img.split()[3])
    sh = sh.filter(ImageFilter.GaussianBlur(14 * S))
    bg.alpha_composite(sh, (0, 0)); return bg

def gradient(w, h, c1, c2):
    g = Image.new("RGBA", (w, h))
    d = ImageDraw.Draw(g)
    for y in range(h):
        t = y / h
        d.line([(0, y), (w, y)], fill=tuple(int(c1[i] * (1 - t) + c2[i] * t) for i in range(3)) + (255,))
    return g

def place(canvas, img, x, y):
    sh = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    m = Image.new("RGBA", img.size, (0, 0, 0, 0)); m.paste((0, 0, 0, 110), (0, 0), img.split()[3])
    sh.alpha_composite(m, (x + 6 * S, y + 12 * S)); sh = sh.filter(ImageFilter.GaussianBlur(10 * S))
    canvas.alpha_composite(sh); canvas.alpha_composite(img, (x, y))

def save(img, name, scale=1.0):
    if scale != 1.0:
        img = img.resize((int(img.width * scale), int(img.height * scale)), Image.LANCZOS)
    img.convert("RGB").save(OUT + name, optimize=True) if name.endswith(".jpg") else img.save(OUT + name, optimize=True)

# 1) mockup šípkového režimu
b1 = band(screen_arrow(), strap=True)
c = gradient(b1.width + 80 * S, b1.height + 40 * S, (28, 32, 40), (12, 14, 18)); place(c, b1, 40 * S, 20 * S)
save(c, "band-arrow-mode.png", 0.5)

# 2) mockup mapového režimu (náramok otočený naležato)
b2 = band(screen_map_landscape(), landscape=True)
c = gradient(b2.width + 60 * S, b2.height + 60 * S, (28, 32, 40), (12, 14, 18)); place(c, b2, 30 * S, 30 * S)
save(c, "band-map-mode.png", 0.5)

# 3) hero banner
W, H = 1280 * S, 560 * S
hero = gradient(W, H, (14, 32, 48), (6, 10, 16)); d = ImageDraw.Draw(hero)
for k in range(14):  # jemné vrstevnice v pozadí
    pts = [(x, 60 * S + k * 38 * S + 26 * S * math.sin(x / (120 * S) + k)) for x in range(0, W, 8)]
    d.line(pts, fill=(30, 58, 78), width=S)
d.text((70 * S, 120 * S), "MiBand", font=f(64), fill=(255, 255, 255))
d.text((70 * S, 196 * S), "Micro Navigator", font=f(64), fill=(0, 150, 255))
d.text((72 * S, 292 * S), "Garmin-style navigácia na zápästí", font=f(26, False), fill=(210, 220, 230))
d.text((72 * S, 330 * S), "pre Xiaomi Mi Band 9 · 10 · 11", font=f(26, False), fill=(210, 220, 230))
for i, (t, col) in enumerate([("Mapy.com", (60, 180, 110)), ("Kotlin", (127, 82, 255)), ("Xiaomi Vela", (255, 105, 0))]):
    x = 72 * S + i * 170 * S
    d.rounded_rectangle((x, 400 * S, x + 155 * S, 440 * S), radius=20 * S, fill=col)
    ctext(d, x + 77.5 * S, 409 * S, t, f(18), (255, 255, 255))
bm = band(screen_map_landscape(), landscape=True, strap=False)
bm = bm.resize((int(bm.width * 0.74), int(bm.height * 0.74)), Image.LANCZOS)
place(hero, bm, W - bm.width - 150 * S, 40 * S)
ba = band(screen_arrow("slight_right", "320 m", "Rysy", "2,8 km  ·  11:05"), strap=False).rotate(0)
ba = ba.resize((int(ba.width * 0.55), int(ba.height * 0.55)), Image.LANCZOS)
place(hero, ba, W - ba.width - 40 * S, 245 * S)
save(hero, "hero.png", 0.5)

# 4) prehľad šípok
names = ["straight", "slight_right", "right", "sharp_right", "uturn", "sharp_left", "left", "slight_left", "roundabout", "arrive", "off"]
cell = 96 * S
strip = Image.new("RGBA", (cell * len(names), cell + 26 * S), (0, 0, 0, 255)); d = ImageDraw.Draw(strip)
for i, n in enumerate(names):
    a = arrow_img(n, 72); strip.alpha_composite(a, (i * cell + (cell - a.width) // 2, 6 * S))
    ctext(d, i * cell + cell / 2, cell - 4 * S, n, f(10, False), (150, 150, 150))
save(strip, "arrows.png", 0.5)
print("ok")
