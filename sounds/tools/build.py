"""
Builds the DK sound library (sounds/catalog.json + sounds/sfx/*.m4a).

    python3 sounds/tools/build.py --freepd freepd_metadata.json --commons commons_pick.json

Sources (all free to use in any video, also commercial, no credit needed):
  * DK originals  - synthesised by sounds/tools/synth.py (made for DK, CC0)
  * Wikimedia Commons - only files marked CC0 / Public domain (checked through the Commons API)
  * FreePD music  - public-domain background music (FreePD.com archive on archive.org)

SFX: the app downloads from the original site first ("url"), the small copy in this repo
(sounds/sfx/<id>.m4a) is the fast fallback. Music streams/downloads straight from archive.org.
"""
import argparse, json, os, re, subprocess, sys, urllib.parse

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
SFX_DIR = os.path.join(ROOT, "sfx")
sys.path.insert(0, HERE)

SFX_CATS = [
    "Trending", "Cartoon", "Whoosh & Transition", "Cinematic", "Impact & Hit", "Pop & Bubble", "Funny Voices",
    "Human & Voice", "Animals", "Nature", "Celebration & Wedding", "Horror", "Magic", "Game & Retro",
    "UI & Click", "Notification & Alert", "Music Stings", "Everyday",
]
MUSIC_CATS = [
    "Trending", "Vlog & Happy", "Cartoon & Funny", "Fact & Documentary", "Cinematic & Epic", "Romantic & Wedding",
    "Sad & Emotional", "Horror & Suspense", "Lo-fi & Electronic", "World & Desi", "Calm & Background", "Festival",
]
FOLDER_CAT = {
    "comedy": "Cartoon & Funny", "upbeat": "Vlog & Happy", "epic": "Cinematic & Epic", "romantic": "Romantic & Wedding",
    "horror": "Horror & Suspense", "scoring": "Fact & Documentary", "world": "World & Desi",
    "electronic": "Lo-fi & Electronic", "misc": "Calm & Background",
}
TRENDING_MUSIC = {
    "Funshine", "Happy Whistling Ukulele", "Be Chillin", "City Sunshine", "Advertime", "Hit n Smash", "Epic Blockbuster 2",
    "Bollywood Groove", "Breaking Bollywood", "Silly Intro", "Going Bananas", "Wakka Wakka", "Hippety Hop", "Beat One",
    "Funky Energy Loop", "Motions", "Inspiration", "Ukulele Song", "Video Game Blockbuster", "Energizing", "Groovin",
    "Funkeriffic", "Celebration", "Lovely Piano Song", "Heroic Adventure",
}
SAD = {"Sad Drunken Party", "Isolation Waltz", "Nostalgic Piano", "Lonely Mountain", "After the End", "Dreams of Vain",
       "Go On Without Me", "Emotional Blockbuster 2", "Winter", "Burt's Requiem", "Infinite Peace", "Journey of Hope",
       "Painful Disorientation", "Cold Journey", "Icicles Melting"}
FESTIVAL = {"Deck the Halls", "We Wish You a Merry Christmas", "Silent Night (Unholy Night)", "Celebration", "Krampus's Workshop",
            "Holiday Weasel", "Dancing at the Inn", "Village Tarantella"}
DOC = {"Infinite Wonder", "Sciencenet Theme", "Painting Room", "Trip Up North", "Wisdom in the Sun", "The Britons", "The Vikings",
       "Ancient Rite", "Rulers of Our Lands", "Think About It", "Inventing Flight", "From Page to Practice", "Stereotype News"}
SKIP_TITLES = {"Cornfield Chase"}  # same title as a famous film score - left out to be safe
# The FreePD Commons picks that are better in another section
FUNNY_VOICES = {"Voice: Amazed", "Voice: Angry", "Voice: Cheer", "Voice: Confused", "Voice: Cry", "Voice: Eww", "Voice: Laugh",
                "Voice: Shocked", "Voice: Hmm", "Voice: Hi", "Voice: Bye", "Huh? (meme)", "Ahhh!", "Cartoon Laugh", "Clown Laugh", "Gobbler"}
# real sounds that also go to Trending
TRENDING_SFX = {"Huh? (meme)", "Wilhelm Scream", "Ba Dum Bum (real drums)"}


def run(*a): subprocess.run(a, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def to_m4a(src, dst, max_s=30.0, stereo=False):
    """trimmed, -1 dB peak normalised AAC copy (small and fast to download)."""
    vol = subprocess.run(["ffmpeg", "-hide_banner", "-t", str(max_s), "-i", src, "-af", "volumedetect", "-f", "null", "-"],
                         capture_output=True, text=True).stderr
    m = re.search(r"max_volume: (-?[\d.]+) dB", vol); gain = -1.0 - float(m.group(1)) if m else 0.0
    af = f"volume={gain:.2f}dB,afade=t=out:st={max(0.0, max_s - 0.6):.2f}:d=0.6" if True else ""
    run("ffmpeg", "-y", "-hide_banner", "-i", src, "-t", str(max_s), "-map", "0:a:0", "-af", af, "-ac", "2" if stereo else "1",
        "-ar", "44100", "-c:a", "aac", "-b:a", "128k" if stereo else "96k", "-movflags", "+faststart", dst)


def dur_ms(f):
    o = subprocess.run(["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", f], capture_output=True, text=True).stdout
    return int(float(o.strip() or 0) * 1000)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--freepd", required=True); ap.add_argument("--commons", required=True)
    ap.add_argument("--commons-files", default="/tmp/cm"); ap.add_argument("--skip-audio", action="store_true")
    a = ap.parse_args()
    os.makedirs(SFX_DIR, exist_ok=True)
    sfx = []

    # ---- DK originals
    import synth
    wav_dir = "/tmp/dk_sfx"
    if not a.skip_audio: synth.render(wav_dir)
    for m in json.load(open(os.path.join(wav_dir, "synth.json"))):
        out = os.path.join(SFX_DIR, m["id"] + ".m4a")
        if not a.skip_audio or not os.path.exists(out): to_m4a(os.path.join(wav_dir, m["id"] + ".wav"), out, 30, m["ch"] == 2)
        sfx.append(dict(id=m["id"], name=m["name"], cat=m["cat"], durMs=dur_ms(out), size=os.path.getsize(out),
                        license="CC0 - DK original", src="https://github.com/rolexdks/DkAi/blob/main/sounds/tools/synth.py", url=""))

    # ---- Wikimedia Commons (CC0 / public domain only)
    for p in json.load(open(a.commons)):
        if p.get("lic") not in ("CC0", "Public domain", "No restrictions") or not p.get("dur"): continue
        out = os.path.join(SFX_DIR, p["id"] + ".m4a")
        long_amb = p["cat"] in ("Nature",)
        if not os.path.exists(out) or not a.skip_audio: to_m4a(os.path.join(a.commons_files, p["file"]), out, 30 if long_amb else 20)
        cat = "Funny Voices" if p["name"] in FUNNY_VOICES else p["cat"]
        e = dict(id=p["id"], name=p["name"], cat=cat, durMs=dur_ms(out), size=os.path.getsize(out),
                 license="CC0" if p["lic"] == "CC0" else "Public domain",
                 src="https://commons.wikimedia.org/wiki/" + urllib.parse.quote(p["title"].replace(" ", "_")), url=p["url"].split("?")[0])
        if p["name"] in TRENDING_SFX: e["also"] = ["Trending"]
        sfx.append(e)

    ids = [s["id"] for s in sfx]; assert len(ids) == len(set(ids)), "duplicate sfx id"
    names = [s["name"].lower() for s in sfx]; dup = {n for n in names if names.count(n) > 1}; assert not dup, dup

    # ---- FreePD music
    md = json.load(open(a.freepd)); music = []
    for f in md["files"]:
        path = f["name"]; folder = path.split("/")[0]
        if folder not in FOLDER_CAT or not path.endswith(".mp3"): continue
        title = path[len(folder) + 1:-4]
        artist = f.get("artist") or f.get("creator") or ""
        tags = (str(f.get("album", "")) + str(f.get("comment", "")) + str(f.get("copyright", ""))).lower()
        L = float(f.get("length", 0) or 0)
        if title in SKIP_TITLES or "Nakarada" in artist or any(k in tags for k in ("cc by", "attribution", "by-sa")): continue
        if L < 8 or L > 600: continue
        cat = FOLDER_CAT[folder]
        if title in SAD: cat = "Sad & Emotional"
        elif title in FESTIVAL: cat = "Festival"
        elif title in DOC: cat = "Fact & Documentary"
        e = dict(id="fpd_" + re.sub(r"[^a-z0-9]+", "_", (folder + " " + title).lower()).strip("_"), name=title, cat=cat,
                 artist=artist.split(",")[0].strip(), durMs=int(L * 1000), size=int(f.get("size", 0)),
                 url="https://archive.org/download/freepd/" + urllib.parse.quote(path), license="Public domain (FreePD)",
                 src="https://archive.org/details/freepd")
        if title in TRENDING_MUSIC: e["also"] = ["Trending"]
        music.append(e)
    music.sort(key=lambda m: (MUSIC_CATS.index(m["cat"]), m["name"]))
    sfx.sort(key=lambda s: (SFX_CATS.index(s["cat"]), s["name"]))
    cat = dict(version=1, sfxCategories=SFX_CATS, musicCategories=MUSIC_CATS, sfx=sfx, music=music)
    s = json.dumps(cat, ensure_ascii=False, separators=(",", ":"))
    open(os.path.join(ROOT, "catalog.json"), "w").write(s)
    open(os.path.join(ROOT, "..", "app/src/main/assets/sounds_catalog.json"), "w").write(s)
    from collections import Counter
    print(len(sfx), "sfx", dict(Counter(x["cat"] for x in sfx)))
    print(len(music), "music", dict(Counter(x["cat"] for x in music)))
    print(sum(x["size"] for x in sfx) / 1e6, "MB of sfx in repo")


if __name__ == "__main__":
    main()
