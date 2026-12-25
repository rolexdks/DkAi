#!/usr/bin/env python3
"""
Builds backgrounds/catalog.json (+ app/src/main/assets/backgrounds_catalog.json).

Photos: real HD photos from Wikimedia Commons, only CC0 / public domain (free for any use,
no attribution needed; the source page is still kept in the catalog). Picked by hand per category.
  files/<id>.jpg   full picture (long side max 2560 px)
  preview/<id>.jpg 360x225 card
Videos: cinematic animated intros made by make_intro_videos.py (videos/<id>.mp4).

    python3 backgrounds/build_catalog.py selected.json downloaded_dir
"""
import json
import os
import re
import shutil
import sys

from PIL import Image, ImageOps

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
CATS = ["nature", "beach", "sky", "city", "animals", "house", "interior", "flowers", "road", "india", "space", "intro"]


def slug(t):
    t = re.sub(r"^File:", "", t)
    t = re.sub(r"\.(jpe?g|png)$", "", t, flags=re.I)
    t = re.sub(r"\(Unsplash\)|\(\d+\)", "", t)
    return re.sub(r"[^a-z0-9]+", "_", t.lower()).strip("_")[:40]


def card(src, dst):
    im = ImageOps.fit(Image.open(src).convert("RGB"), (360, 225), Image.LANCZOS)
    im.save(dst, quality=80, optimize=True, progressive=True)


def main():
    old = {}
    cat_path = os.path.join(HERE, "catalog.json")
    if os.path.exists(cat_path):
        old = {b["id"]: b for b in json.load(open(cat_path)).get("backgrounds", []) if b.get("type", "photo") == "photo" and "src" in b}
    items = []
    if len(sys.argv) > 2:
        sel = json.load(open(sys.argv[1])); dl = sys.argv[2]
        os.makedirs(os.path.join(HERE, "files"), exist_ok=True); os.makedirs(os.path.join(HERE, "preview"), exist_ok=True)
        seen = set()
        for x in sel:
            src = os.path.join(dl, x["hid"] + ".jpg")
            if not os.path.exists(src):
                continue
            bid = f"{x['cat']}_{slug(x['title'])}"
            while bid in seen:
                bid += "_2"
            seen.add(bid)
            dst = os.path.join(HERE, "files", bid + ".jpg")
            shutil.copyfile(src, dst)
            card(src, os.path.join(HERE, "preview", bid + ".jpg"))
            w, h = Image.open(dst).size
            items.append(dict(id=bid, name=re.sub(r"^File:|\.jpe?g$", "", x["title"]).replace("(Unsplash)", "").strip(), cat=x["cat"], w=w, h=h,
                              size=os.path.getsize(dst), type="photo", license=x["lic"], src=x.get("page", "")))
    else:
        items = list(old.values())
    # animated intro videos
    sys.path.insert(0, HERE)
    from make_intro_videos import SCENES
    for sid, name, secs, _ in SCENES:
        p = os.path.join(HERE, "videos", sid + ".mp4")
        if os.path.exists(p):
            items.append(dict(id=sid, name=name, cat="intro", w=1920, h=1080, size=os.path.getsize(p), type="video", durMs=secs * 1000,
                              license="Made for DK (free)", src="backgrounds/make_intro_videos.py"))
    items.sort(key=lambda b: (CATS.index(b["cat"]) if b["cat"] in CATS else 99))
    cats = [c for c in CATS if any(b["cat"] == c for b in items)]
    data = {"version": 2, "categories": cats, "backgrounds": items}
    for p in (cat_path, os.path.join(ROOT, "app/src/main/assets/backgrounds_catalog.json")):
        with open(p, "w") as f:
            json.dump(data, f, ensure_ascii=False, indent=1)
    from collections import Counter
    print(len(items), Counter(b["cat"] for b in items))


if __name__ == "__main__":
    main()
