"""Generates the DK background library (backgrounds/files + previews + catalog.json).
All pictures are made by this script (no copyright). Run: python3 backgrounds/make_backgrounds.py"""
import json, os, math, random, hashlib
import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageChops

W, H = 1080, 1920
root = os.path.dirname(os.path.abspath(__file__))
os.makedirs(os.path.join(root, "files"), exist_ok=True)
os.makedirs(os.path.join(root, "preview"), exist_ok=True)
yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
U, V = xx / W, yy / H

def hexrgb(h): h = h.lstrip("#"); return np.array([int(h[i:i+2], 16) for i in (0, 2, 4)], np.float32)
def ramp(t, cols):
    t0 = np.clip(np.asarray(t, np.float32), 0, 1); t = t0[..., None]; cols = [hexrgb(c) for c in cols]; n = len(cols) - 1
    out = np.zeros(t0.shape + (3,), np.float32)
    for i in range(n):
        a, b = i / n, (i + 1) / n
        m = ((t >= a) & (t <= b)).astype(np.float32)
        k = (t - a) / (b - a)
        out += m * (cols[i] * (1 - k) + cols[i + 1] * k)
    return out
def img(a): return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8))
def add_glow(base, x, y, r, col, a=1.0):
    d = np.sqrt((xx - x) ** 2 + (yy - y) ** 2) / r
    g = np.exp(-d * d * 2.2)[..., None] * a
    return base + g * hexrgb(col)
def noise(a, s=6): return a + np.random.normal(0, s, a.shape[:2])[..., None]

PAL = {
    "sunset": ["#2B1055", "#D53369", "#FFB347"], "ocean": ["#0F2027", "#203A43", "#2C9AB7"], "peach": ["#FFDEE9", "#FFB199", "#FF7E5F"],
    "mint": ["#0BA360", "#3CBA92", "#C4F5DF"], "royal": ["#141E30", "#243B55", "#6A82FB"], "candy": ["#FC5C7D", "#C86DD7", "#6A82FB"],
    "gold": ["#1A1200", "#8A6100", "#FFD86B"], "fire": ["#200122", "#B0122E", "#FF8C00"], "aqua": ["#00C6FF", "#0072FF", "#1A0B5E"],
    "lavender": ["#E0C3FC", "#A18CD1", "#5B3E96"], "forest": ["#0B3D2E", "#1E6B4F", "#9ED99C"], "night": ["#000000", "#130F40", "#30336B"],
    "rose": ["#3A0C1F", "#B83B5E", "#F6C1C7"], "lemon": ["#F7FF00", "#FFB300", "#FF5F00"], "ice": ["#E6F4F1", "#9AD0EC", "#3C6E9E"],
    "mono": ["#0A0A0A", "#3A3A3A", "#BDBDBD"],
}
out = []
def save(id, name, cat, im):
    im = im.convert("RGB")
    p = os.path.join(root, "files", id + ".jpg"); im.save(p, quality=84, optimize=True, progressive=True)
    im.resize((180, 320), Image.LANCZOS).save(os.path.join(root, "preview", id + ".jpg"), quality=78, optimize=True)
    out.append({"id": id, "name": name, "cat": cat, "w": W, "h": H, "size": os.path.getsize(p), "sha": hashlib.sha1(open(p, "rb").read()).hexdigest()[:10]})

R = random.Random(7); np.random.seed(7)
# 1. smooth gradients
for i, (k, cols) in enumerate(PAL.items()):
    ang = R.choice([0.2, 0.5, 0.8, 1.2]); t = U * math.cos(ang) + V * math.sin(ang)
    t = (t - t.min()) / (t.max() - t.min())
    a = ramp(t, cols); a = add_glow(a, W * R.uniform(.2, .8), H * R.uniform(.1, .4), 700, "#FFFFFF", 0.18)
    save(f"grad_{k}", f"Gradient {k.title()}", "Gradient", img(noise(a, 3)))
# 2. radial / spotlight studio
for k in ["royal", "night", "rose", "mono", "fire", "forest", "lavender", "ocean"]:
    c = PAL[k]; d = np.sqrt(((U - .5) * 1.1) ** 2 + ((V - .42) * .62) ** 2) * 2.1
    a = ramp(1 - d, [c[0], c[1], c[2]]); a = a * 0.85 + ramp(np.clip(1 - d * 1.6, 0, 1), ["#000000", "#FFFFFF"]) * 0.12
    floor = np.clip((V - .72) * 4, 0, 1)[..., None]; a = a * (1 - floor * 0.45)
    save(f"studio_{k}", f"Studio {k.title()}", "Studio", img(noise(a, 3)))
# 3. bokeh lights
for k in ["gold", "candy", "aqua", "rose", "fire", "mint", "night", "lavender", "sunset", "ice"]:
    c = PAL[k]; base = img(ramp(V, [c[0], c[1]]) * 0.6)
    layer = Image.new("RGB", (W, H)); dr = ImageDraw.Draw(layer)
    for _ in range(70):
        r = R.randint(30, 150); x, y = R.randint(-50, W + 50), R.randint(-50, H + 50)
        col = tuple(int(v) for v in hexrgb(R.choice(c[1:] + ["#FFFFFF"])) * R.uniform(.35, .8))
        dr.ellipse([x - r, y - r, x + r, y + r], fill=col)
    layer = layer.filter(ImageFilter.GaussianBlur(R.choice([6, 12, 18])))
    save(f"bokeh_{k}", f"Bokeh {k.title()}", "Bokeh", ImageChops.add(base, layer))
# 4. neon synthwave grid
for k, (sky, line) in {"purple": (["#0D0221", "#4B0F6B", "#F72585"], "#F72585"), "blue": (["#020024", "#090979", "#00D4FF"], "#00F0FF"),
                       "orange": (["#1A0010", "#6B0F3A", "#FF7B00"], "#FF9E00"), "green": (["#000F08", "#004D2C", "#39FF14"], "#39FF14"),
                       "pink": (["#12001F", "#5A0A6B", "#FF4FD8"], "#FF4FD8"), "red": (["#0A0000", "#4A0000", "#FF2A2A"], "#FF3B3B")}.items():
    a = ramp(V / .6, sky); hz = .6
    sun = np.sqrt((xx - W * .5) ** 2 + (yy - H * .47) ** 2) < 290
    stripes = (np.sin(V * 160) > -0.2) | (V < .45)
    a[sun & stripes & (V < hz)] = ramp(V[sun & stripes & (V < hz)] * 0 + (V[sun & stripes & (V < hz)] - .32) / .28, ["#FFE45E", "#FF2E97"])
    ground = V >= hz; a[ground] = np.array([8, 0, 20], np.float32)
    im = img(a); dr = ImageDraw.Draw(im); lc = tuple(int(v) for v in hexrgb(line))
    for j in range(1, 26):
        y = hz * H + (H * (1 - hz)) * (j / 25) ** 2.2; dr.line([(0, y), (W, y)], fill=lc, width=3)
    for j in range(-14, 15):
        dr.line([(W / 2 + j * 40, hz * H), (W / 2 + j * 260, H)], fill=lc, width=3)
    glow = im.filter(ImageFilter.GaussianBlur(10)); im = ImageChops.add(im, glow)
    save(f"neon_{k}", f"Neon Grid {k.title()}", "Neon", im)
# 5. light rays
for k in ["gold", "ocean", "rose", "lavender", "forest", "fire"]:
    c = PAL[k]; a = ramp(V, [c[2], c[1], c[0]]) * .8
    ang = np.arctan2(yy + 300, xx - W * .5); rays = (np.sin(ang * 38) * .5 + .5) ** 3
    fall = np.clip(1 - np.sqrt((xx - W * .5) ** 2 + (yy + 300) ** 2) / (H * 1.1), 0, 1)
    a += (rays * fall)[..., None] * hexrgb("#FFFFFF") * .35
    save(f"rays_{k}", f"Light Rays {k.title()}", "Light", img(noise(a, 3)))
# 6. mesh / liquid blobs
for i, k in enumerate(["candy", "peach", "mint", "aqua", "lavender", "sunset", "lemon", "ice", "rose", "royal"]):
    c = PAL[k]; a = np.zeros((H, W, 3), np.float32) + hexrgb(c[0]) * .9
    for j in range(5):
        x, y, r = R.uniform(0, W), R.uniform(0, H), R.uniform(450, 850)
        g = (np.exp(-((xx - x) ** 2 + (yy - y) ** 2) / r ** 2 * 2.2) * R.uniform(.6, .95))[..., None]
        a = a * (1 - g) + hexrgb(R.choice(c)) * g
    warp = np.sin(U * 6 + V * 4 + i) * .5 + .5
    a = a * (0.85 + 0.15 * warp[..., None])
    save(f"liquid_{k}", f"Liquid {k.title()}", "Abstract", img(noise(np.clip(a, 0, 255), 4)))
# 7. space / galaxy
for k, cols in {"violet": ["#7B2FF7", "#F107A3"], "blue": ["#0066FF", "#00E5FF"], "red": ["#FF3D00", "#FF00A8"], "teal": ["#00BFA5", "#304FFE"], "gold": ["#FFB300", "#FF6D00"], "deep": ["#3949AB", "#8E24AA"]}.items():
    a = np.zeros((H, W, 3), np.float32) + np.array([3, 2, 12], np.float32)
    for j in range(7): a = add_glow(a, R.uniform(100, W - 100), R.uniform(200, H - 200), R.uniform(250, 600), R.choice(cols), R.uniform(.25, .55))
    stars = np.random.rand(H, W) > .9985; a[stars] = 255
    im = img(a); big = Image.new("RGB", (W, H)); dr = ImageDraw.Draw(big)
    for _ in range(40):
        x, y, r = R.randint(0, W), R.randint(0, H), R.uniform(1.5, 4); dr.ellipse([x - r, y - r, x + r, y + r], fill=(255, 255, 255))
    im = ImageChops.add(im, big.filter(ImageFilter.GaussianBlur(1.5))); im = ImageChops.add(im, big.filter(ImageFilter.GaussianBlur(6)))
    save(f"space_{k}", f"Space {k.title()}", "Space", im)
# 8. festival (Diwali / Holi / wedding)
for k in ["diwali_gold", "diwali_red", "diwali_purple", "wedding_gold"]:
    base_c = {"diwali_gold": ["#1A0A00", "#5C2A00"], "diwali_red": ["#2A0005", "#7A0012"], "diwali_purple": ["#12002A", "#3D0066"], "wedding_gold": ["#2A1A05", "#6B4A12"]}[k]
    a = ramp(V, base_c); im = img(a); layer = Image.new("RGB", (W, H)); dr = ImageDraw.Draw(layer)
    for _ in range(140):
        r = R.randint(6, 60); x, y = R.randint(0, W), R.randint(0, H)
        col = tuple(int(v) for v in hexrgb(R.choice(["#FFD54F", "#FFB300", "#FF8F00", "#FFF3C4"])) * R.uniform(.4, 1))
        dr.ellipse([x - r, y - r, x + r, y + r], fill=col)
    layer = layer.filter(ImageFilter.GaussianBlur(8)); im = ImageChops.add(im, layer)
    # mandala rings at the top
    m = Image.new("RGB", (W, H)); dm = ImageDraw.Draw(m); cx, cy = W / 2, H * .18
    for rr in range(80, 520, 55):
        for p in range(0, 360, 12):
            x = cx + rr * math.cos(math.radians(p)); y = cy + rr * math.sin(math.radians(p)); s = 6 + rr / 60
            dm.ellipse([x - s, y - s, x + s, y + s], outline=(255, 200, 90), width=2)
    im = ImageChops.add(im, ImageChops.multiply(m, Image.new("RGB", (W, H), (150, 120, 60))).filter(ImageFilter.GaussianBlur(1)))
    save(f"fest_{k}", {"diwali_gold": "Diwali Gold", "diwali_red": "Diwali Red", "diwali_purple": "Diwali Purple", "wedding_gold": "Wedding Gold"}[k], "Festival", im)
for i, cols in enumerate([["#FF1744", "#FFEA00", "#00E676", "#2979FF", "#D500F9"], ["#FF4081", "#FFAB00", "#00B0FF", "#76FF03", "#FF6D00"], ["#E040FB", "#FFD740", "#18FFFF", "#FF5252", "#69F0AE"], ["#FF9100", "#F50057", "#651FFF", "#00E5FF", "#C6FF00"]]):
    a = np.zeros((H, W, 3), np.float32) + 245
    for j in range(16):
        x, y, r = R.uniform(-100, W + 100), R.uniform(-100, H + 100), R.uniform(180, 420)
        d = np.sqrt((xx - x) ** 2 + (yy - y) ** 2) / r; m = np.exp(-d ** 4 * 1.5)[..., None]
        a = a * (1 - m * .85) + hexrgb(R.choice(cols)) * m * .85
    save(f"holi_{i+1}", f"Holi Colours {i+1}", "Festival", img(noise(a, 5)))
# 9. low-poly
for k in ["ocean", "sunset", "forest", "candy", "royal", "fire", "lavender", "mono"]:
    c = PAL[k]; im = Image.new("RGB", (W, H)); dr = ImageDraw.Draw(im); step = 180
    pts = {(i, j): (i * step + R.uniform(-60, 60) if 0 < i < W // step + 1 else i * step, j * step + R.uniform(-60, 60) if 0 < j < H // step + 1 else j * step) for i in range(W // step + 2) for j in range(H // step + 2)}
    for i in range(W // step + 1):
        for j in range(H // step + 1):
            for tri in ([(i, j), (i + 1, j), (i, j + 1)], [(i + 1, j), (i + 1, j + 1), (i, j + 1)]):
                P = [pts[t] for t in tri]; cx = sum(p[0] for p in P) / 3 / W; cy = sum(p[1] for p in P) / 3 / H
                col = ramp(np.array([[cx * .4 + cy * .6 + R.uniform(-.06, .06)]], np.float32), c)[0, 0]
                dr.polygon(P, fill=tuple(int(v) for v in col))
    save(f"poly_{k}", f"Low Poly {k.title()}", "Abstract", im)
# 10. pastel paper
for k, cols in {"pink": ["#FFE4EC", "#FFC2D4"], "blue": ["#E3F2FD", "#BBDEFB"], "mint": ["#E8F8F0", "#C3EBD6"], "cream": ["#FFF8E7", "#F3E5C0"], "lilac": ["#F3E8FF", "#DCC6F7"], "grey": ["#F2F2F2", "#D9D9D9"]}.items():
    a = ramp(V * .7 + U * .3, cols); a = noise(a, 7); im = img(a).filter(ImageFilter.GaussianBlur(.6))
    save(f"paper_{k}", f"Pastel {k.title()}", "Pastel", im)
# 11. mountain / sunset landscapes
for k, (sky, hills) in {"sunset": (["#FF9A8B", "#FF6A88", "#5B2A86"], ["#3D1C4F", "#2A1238", "#1A0B24", "#0C0512"]),
                        "dawn": (["#FAD7A1", "#E96D71", "#3B2667"], ["#58355E", "#3F2447", "#28142F", "#130A17"]),
                        "blue": (["#A1C4FD", "#5B86E5", "#1C2E5C"], ["#2E4A7D", "#213761", "#152445", "#0A1329"]),
                        "green": (["#D4FC79", "#96E6A1", "#2E7D5B"], ["#23543F", "#1A4231", "#113022", "#081A12"]),
                        "night": (["#0F2027", "#203A43", "#2C5364"], ["#13262F", "#0E1D24", "#09141A", "#040A0D"]),
                        "orange": (["#FFE259", "#FFA751", "#B33939"], ["#7A2B2B", "#5C1F1F", "#3D1414", "#1F0A0A"]),
                        "pink": (["#FFC3A0", "#FFAFBD", "#8E5A9E"], ["#6C4675", "#53355A", "#3A2440", "#201325"]),
                        "violet": (["#C471F5", "#7B4397", "#2C1A4D"], ["#3A2463", "#2C1A4D", "#1D1033", "#0E071A"])}.items():
    a = ramp(V / .75, sky); a = add_glow(a, W * .5, H * .52, 260, "#FFF1C1", .7); im = img(a); dr = ImageDraw.Draw(im)
    for li, hc in enumerate(hills):
        base = H * (.55 + li * .09); ph = R.uniform(0, 6); amp = 120 - li * 15
        pts = [(x, base - amp * (math.sin(x / 210 + ph) * .6 + math.sin(x / 90 + ph * 2) * .25 + math.sin(x / 37 + ph) * .1)) for x in range(0, W + 20, 20)]
        dr.polygon(pts + [(W, H), (0, H)], fill=tuple(int(v) for v in hexrgb(hc)))
    save(f"land_{k}", f"Mountains {k.title()}", "Nature", im)
# 12. city night skyline
for k, (sky, win) in {"blue": (["#020111", "#191970", "#3A4BA0"], "#FFE08A"), "purple": (["#0B0016", "#3D0F5C", "#B5179E"], "#FFD1F7"),
                      "orange": (["#120A05", "#4A1F0A", "#FF7A18"], "#FFE9A8"), "teal": (["#00090A", "#003B46", "#07575B"], "#C4FFF9")}.items():
    a = ramp(V / .8, sky); im = img(a); dr = ImageDraw.Draw(im); wc = tuple(int(v) for v in hexrgb(win))
    for layer, (shade, top, wmin) in enumerate([((25, 25, 45), .45, 60), ((12, 12, 24), .55, 90), ((4, 4, 10), .66, 120)]):
        x = -20
        while x < W:
            bw = R.randint(wmin, wmin + 110); bh = H * R.uniform(top, top + .15)
            dr.rectangle([x, bh, x + bw, H], fill=shade)
            if layer > 0:
                for wy in range(int(bh) + 20, H - 40, 34):
                    for wx in range(x + 12, x + bw - 14, 24):
                        if R.random() < .35: dr.rectangle([wx, wy, wx + 9, wy + 14], fill=wc)
            x += bw + R.randint(4, 20)
    im = ImageChops.add(im, im.filter(ImageFilter.GaussianBlur(12)).point(lambda v: v // 3))
    save(f"city_{k}", f"City Night {k.title()}", "City", im)

cats = ["Gradient", "Studio", "Bokeh", "Neon", "Light", "Abstract", "Space", "Festival", "Nature", "City", "Pastel"]
for p in (os.path.join(root, "catalog.json"), os.path.join(root, "..", "app", "src", "main", "assets", "backgrounds_catalog.json")):
    json.dump({"version": 1, "categories": cats, "backgrounds": out}, open(p, "w"), ensure_ascii=False, indent=1)
print(len(out), "backgrounds")
