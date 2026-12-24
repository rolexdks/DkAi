"""Builds fonts/catalog.json + preview images. Run: python3 fonts/build_catalog.py"""
import json, os, re, hashlib, sys
from PIL import Image, ImageDraw, ImageFont
root = os.path.dirname(os.path.abspath(__file__))
src = json.load(open(os.path.join(root, "fonts.json")))
out = []
for f in src:
    path = os.path.join(root, "files", f["id"] + ".ttf")
    data = open(path, "rb").read()
    font = ImageFont.truetype(path, 40, layout_engine=ImageFont.Layout.RAQM)
    label = f["name"]
    img = Image.new("RGBA", (520, 72), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    bb = d.textbbox((0, 0), label, font=font)
    w, h = bb[2] - bb[0], bb[3] - bb[1]
    img = Image.new("RGBA", (max(1, w + 8), max(1, h + 8)), (0, 0, 0, 0))
    ImageDraw.Draw(img).text((4 - bb[0], 4 - bb[1]), label, font=font, fill=(255, 255, 255, 255))
    if img.width > 360:  # keep previews tiny
        img = img.resize((360, max(1, int(img.height * 360 / img.width))), Image.LANCZOS)
    img.save(os.path.join(root, "preview", f["id"] + ".png"), optimize=True)
    out.append({**f, "size": len(data), "sha": hashlib.sha1(data).hexdigest()[:10]})
for p in (os.path.join(root, "catalog.json"), os.path.join(root, "..", "app", "src", "main", "assets", "fonts_catalog.json")):
    json.dump({"version": 1, "fonts": out}, open(p, "w"), ensure_ascii=False, indent=1)
print(len(out), "fonts")
