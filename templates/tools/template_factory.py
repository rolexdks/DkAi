#!/usr/bin/env python3
"""
DK Pro Template Factory
=======================
Makes the cloud template library (10 categories x 50 = 500 templates) that the app downloads from
templates/ (see app/.../editor/CloudTemplates.kt), and checks every template with ProQualityValidator.

Rules:
  * Templates that already exist in the app (EDIT_TEMPLATES in OneTapTemplates.kt) are NOT made again:
    they are counted in their category as "builtinRefs" and only the missing ones are generated.
  * Every id used (transition, filter, effect, LUT, font, sound, title preset) is read from the repo,
    so a template can never point at something the app does not have.

Guardrails (enforced by ProQualityValidator, the build fails on any error):
  * easing: cubic-bezier only - easeOutExpo [0.16,1,0.3,1] / easeInOutQuart [0.76,0,0.24,1], never linear
  * colour: curated LUT list, skin-tone protection (LUT <= 0.70 and skin-safe filters when faces matter)
  * faces: faceRetouch 0.22..0.35 (talking head 0.25..0.32) + brightness +0.08 for portrait / vlog / talking head
  * type: Montserrat / Poppins / Inter / Playfair Display / Noto Sans Devanagari, safe zones, max 2 weights
  * sound: whoosh_soft / riser_cinematic / bass_drop / pop_subtle / film_click, locked to the transitions
  * audio: autoAudioDucking (BGM 18 %) for Talking-Head / Vlog / Facts / Cartoon Story
  * motion: micro zooms 1.00 -> 1.06 max, L/J cut audio blend, no heavy shake / glitch outside action categories

Usage:
  python3 templates/tools/template_factory.py            # generate + validate, writes templates/*.json
  python3 templates/tools/template_factory.py --check    # validate the files already in templates/
  python3 templates/tools/template_factory.py --export-cube OUT_DIR   # .cube files of every LUT used
"""
import json
import os
import random
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
TPL = os.path.dirname(HERE)
ROOT = os.path.dirname(TPL)
SRC = os.path.join(ROOT, "app", "src", "main", "java", "com", "dk", "videoeditor")
RAW = "https://raw.githubusercontent.com/rolexdks/DkAi/main/"
VERSION = 1

# --------------------------------------------------------------------------- what the app really has
def read(p):
    with open(os.path.join(ROOT, p), encoding="utf-8") as f:
        return f.read()


def app_ids():
    models = read("app/src/main/java/com/dk/videoeditor/model/Models.kt")
    blk = models.split("enum class TransitionType")[1].split("\n}")[0]
    transitions = set(re.findall(r"^\s+([A-Z][A-Z_0-9]+)\(", blk, re.M)) - {"NONE"}
    motions = set(re.findall(r"\b([A-Z][A-Z_]+)\b", read("app/src/main/java/com/dk/videoeditor/model/ClipAnim.kt").split("enum class ClipMotion")[1].split("}")[0]))
    combos = set(re.findall(r"\b([A-Z][A-Z_]+)\b", read("app/src/main/java/com/dk/videoeditor/model/ClipAnim.kt").split("enum class ClipCombo")[1].split("}")[0]))
    filters = set(re.findall(r'\("([a-z_0-9]+)", "', read("app/src/main/java/com/dk/videoeditor/engine/opengl/FilterPresets.kt")))
    fx = {e["id"]: e for e in json.loads(read("effects/catalog.json"))["effects"]}
    luts = {l["id"]: l for l in json.loads(read("luts/catalog.json"))["luts"]}
    fonts = {f["id"] for f in json.loads(read("fonts/catalog.json"))["fonts"]} | {"poppins", "anton", "hind", "righteous"}
    snd = json.loads(read("sounds/catalog.json"))
    sfx = {s["id"]: s for s in snd["sfx"]}
    music = snd["music"]
    titles = {f"c{i}_{j}" for i in range(32) for j in range(5)}  # CinematicPresets: 32 looks x 5
    one_tap = read("app/src/main/java/com/dk/videoeditor/editor/OneTapTemplates.kt")
    builtin = re.findall(r'EditTemplate\("([a-z_0-9]+)", "([^"]+)", "([^"]+)"', one_tap)
    return dict(transitions=transitions, motions=motions, combos=combos, filters=filters, fx=fx, luts=luts,
                fonts=fonts, sfx=sfx, music=music, titles=titles, builtin=builtin)


# --------------------------------------------------------------------------- guardrail constants
EASING = {"EXPO_OUT": [0.16, 1, 0.3, 1], "QUART_IN_OUT": [0.76, 0, 0.24, 1]}
FONTS = {"montserrat": "Montserrat", "poppins": "Poppins", "inter": "Inter", "playfair": "Playfair Display",
         "notosansdevanagari": "Noto Sans Devanagari"}
# semantic SFX -> the DK sound library file the app plays (sounds/sfx/<id>.m4a, CC0 DK originals)
SFX = {"whoosh_soft": "dk_whoosh_airy", "riser_cinematic": "dk_riser_long", "bass_drop": "dk_sub_drop",
       "pop_subtle": "dk_pop_small", "film_click": "dk_camera_shutter"}
# never outside the action categories
HEAVY_TR = {"GLITCH", "CAMERA_SHAKE", "SHAKE_ZOOM", "RGB_SHAKE", "DATAMOSH", "SLICE_GLITCH", "SCANLINE_GLITCH",
            "GLITCH_ZOOM", "VHS_DISTORT", "STROBE", "CAMERA_IMPACT", "STOMP", "LIGHTNING", "DIGITAL_BLOCKS",
            "PIXEL_MELT", "SIGNAL", "RGB_SPLIT", "SHATTER", "VHS_REWIND", "CHROMATIC_SHIFT"}
HEAVY_FX_GROUPS = {"Shake", "Glitch"}
HEAVY_FX = {"strobe", "strobe_bw", "club_strobe", "rgb_shake", "rgb_beat_shake", "shake_zoom", "earthquake_blur",
            "pixel_shake", "cartoon_shake", "thunder_strike", "handheld_cam", "earthquake"}
# LUTs that keep skin natural (no strong hue shift on orange / red)
SKIN_SAFE_LUTS = {"film_portra", "film_400h", "film_eterna", "desi_romance", "wed_ivory", "wed_pastel", "wed_royal",
                  "cine_golden", "cine_pastel", "tr_vivid", "tr_sunset", "film_kodachrome", "film_cinestill",
                  "desi_punjabi", "wed_sangeet", "desi_bhakti", "mo_noir_warm", "bw_soft", "cine_teal_orange", "mo_sad"}
SKIN_SAFE_LUT_K = 0.70
DUCK_LEVEL = 0.18
MICRO_ZOOM_MAX = 0.06
CLEAN_TOON_FX = {"toon_2d_clean", "toon_3d_soft", "anime_clean", "storybook_paint", "comic_ink_clean", "crayon_kids", "clay_soft", "paper_cut_clean"}
SAFE_ZONE = {"9:16": {"top": 0.12, "bottom": 0.20, "side": 0.06}, "21:9": {"top": 0.14, "bottom": 0.14, "side": 0.08}}

# --------------------------------------------------------------------------- the 10 categories
C = []

def cat(**k):
    C.append(k)

cat(key="cartoon_2d_story", file="01_cartoon_2d_story.json", label="कार्टून स्टोरी", action=False, face=False, duck=True,
    aspect="9:16", dur=[30, 90], pace=(2600, 3600), tr_ms=(450, 700), beat=False, blend=(150, 300),
    themes=["जंगल", "परी", "रोबोट", "मज़ेदार", "स्कूल", "दादी की", "सुपरहीरो", "चूहा-बिल्ली", "डायनो", "जादुई", "अंतरिक्ष"],
    styles=["कहानी", "एडवेंचर", "कॉमिक", "डूडल", "पॉप"],
    tags=["kids", "story", "animation", "narration", "fun", "moral_story", "bedtime"],
    light=["bright_flat", "daylight", "studio"],
    filters=["viv_candy", "viv_pop", "viv_clean", "pastel", "soft_sky", "lively", "fresh"],
    luts=[None, None, "film_kodachrome", "cine_pastel", "tr_vivid"],
    tr=["CARTOON_IRIS", "COMIC_BURST", "CLOUD_PUFF", "PAINT_SPLASH", "BUBBLES", "ZIGZAG", "WAVE_WIPE", "COMIC_PANELS",
        "STAR_IRIS", "POLKA_DOTS", "CARTOON_SMEAR", "POP", "SWIPE_BOUNCE", "PAGE_CURL", "HALFTONE", "INK_DROP",
        "BRUSH_STROKE", "TORN_PAPER", "SPIRAL", "SPEED_LINES"],
    whole=["cartoon", "toon_pop", "toon_outline", "comic_halftone", "dreamy_anime", "rainbow_toon", "story_book",
           "cel_shade", "crayon", "paper_cutout", "clay_look", "anime_look", "sketch_to_color", "hand_drawn_boil"],
    intro=["pop_in", "comic_burst_fx", "doodle_border", "drop_bounce", None], cut=["squash_stretch", "wiggle_zoom", None, None],
    outro=["pop_out", "dizzy_stars", None], sfx_tr=["pop_subtle", "whoosh_soft"], sfx_in=["pop_subtle", None],
    title=["c4_2", "c23_2", "c21_2", "c2_1", "c4_4"], fonts=["poppins", "montserrat"],
    texts=["एक बार की बात है", "जादुई जंगल", "Once Upon A Time", "मज़ेदार कहानी", "The Brave Bunny", "रोबो दोस्त"],
    ends=["कहानी ख़त्म", "The End", "फिर मिलेंगे"],
    clip_in=["POP", "BOUNCE", "ELASTIC", "DROP", "SWING"], combo=["SWAY", "FLOAT", "WOBBLE", "NONE"],
    bgm="Cartoon & Funny", accent=["#FFB300", "#00E5FF", "#FF4081", "#76FF03", "#7C4DFF"])

cat(key="facts_mystery_shorts", file="02_facts_mystery_shorts.json", label="फ़ैक्ट्स / मिस्ट्री", action=False, face=False, duck=True,
    aspect="9:16", dur=[20, 60], pace=(2800, 3800), tr_ms=(450, 750), beat=False, blend=(200, 350),
    themes=["अनसुलझा", "अंतरिक्ष", "इतिहास", "समुद्र", "रहस्यमयी", "विज्ञान", "प्राचीन", "डरावना", "दुनिया के", "दिमाग़ के", "खोया हुआ"],
    styles=["राज़", "फ़ैक्ट्स", "मिस्ट्री", "सच", "फ़ाइल्स"],
    tags=["facts", "mystery", "documentary", "voiceover", "space", "history", "science"],
    light=["low_light", "night_cool", "mixed"],
    filters=["cine_cold_blue", "cine_moody_dark", "mo_teal", "mo_dark", "noir", "cine_thriller", "mo_storm", "moody"],
    luts=["cine_fincher", "mo_teal", "cine_space", "bw_noir", "film_eterna", "mo_forest", None],
    tr=["DEFOCUS", "FILM_DISSOLVE", "ZOOM_BLUR", "PUSH", "SOFT_FADE", "DIP_COLOR", "FADE_BLACK", "PULL_IN",
        "INFINITE_ZOOM", "SMOKE_WIPE", "INK_DROP", "LIGHT_SWEEP", "MORPH_CUT", "OPTICAL_BLUR", "EXPOSURE_FADE",
        "CROSS_ZOOM", "LENS_WIPE", "RADIAL_BLUR"],
    whole=["vignette_soft", "film_grain", "cold_blue", "floating_dust", "fog", "mist", "noir", "dust_scratches",
           "vignette_dark", "floor_fog", "smoke_white", "black_mist"],
    intro=["focus_in", "open_iris", "exposure_flash", None], cut=["beat_defocus", "blur_flash_hit", "film_flash", None],
    outro=["fade_out", "close_iris", None], sfx_tr=["whoosh_soft", "film_click"], sfx_in=["riser_cinematic", None],
    title=["c9_4", "c2_1", "c0_2", "c3_1", "c8_1"], fonts=["inter", "montserrat"],
    texts=["क्या आप जानते हैं?", "Did You Know?", "रहस्य", "UNSOLVED", "सच क्या है?", "Top Secret"],
    ends=["Follow for Part 2", "और जानें", "सोचिए"],
    clip_in=["FADE", "ZOOM_IN", "RISE", "FLOAT_IN"], combo=["KEN_BURNS", "DRIFT", "NONE"],
    bgm="Fact & Documentary", accent=["#18FFFF", "#B388FF", "#FFD740", "#FF5252"])

cat(key="vlog_travel", file="03_vlog_travel.json", label="प्रो व्लॉग / ट्रैवल", action=False, face=True, duck=True,
    aspect="9:16", dur=[20, 90], pace=(1800, 2800), tr_ms=(350, 600), beat=True, blend=(200, 350),
    face_range=(0.22, 0.35),
    themes=["गोवा", "पहाड़", "कैफ़े", "सिटी", "रोड ट्रिप", "बीच", "मॉर्निंग", "वीकेंड", "विंटर", "मानसून", "स्ट्रीट"],
    styles=["व्लॉग", "डायरी", "जर्नी", "डे", "स्टोरी"],
    tags=["vlog", "travel", "outdoor", "lifestyle", "selfie", "food", "city", "nature"],
    light=["daylight", "golden_hour", "overcast", "mixed"],
    filters=["vlog_bright", "vlog_natural", "vlog_golden", "vlog_clear_sky", "vlog_summer", "por_natural", "hd_skin", "warm_honey"],
    luts=["film_portra", "film_400h", "tr_vivid", "tr_sunset", "cine_golden", "film_kodachrome", None],
    tr=["PUSH", "OFFSET_SLIDE", "ZOOM_SLIDE", "WHIP_LEFT", "WHIP_RIGHT", "LIGHT_LEAK", "SUN_FLARE_CUT", "FILM_DISSOLVE",
        "CROSS_ZOOM", "FAST_SLIDE", "PULL_IN", "FLY_THROUGH", "INFINITE_ZOOM", "DIP_WHITE", "SOFT_FADE",
        "LIGHT_SWEEP", "WHIP_UP", "WHIP_DOWN"],
    whole=["golden_hour", "leak_warm", "film_grain", "kodak_look", "fuji_look", "pro_mist", "floating_dust",
           "glow_soft", "halation", None],
    intro=["flare_sun", "sun_flare_sweep", "leak_flash", None], cut=["film_flash", "shine_sweep", None],
    outro=["fade_out", "vignette_soft", None], sfx_tr=["whoosh_soft", "film_click"], sfx_in=["film_click", None],
    title=["c26_1", "c26_2", "c31_4", "c18_1", "c3_1"], fonts=["montserrat", "poppins", "playfair"],
    texts=["Day 01", "गोवा डायरी", "Weekend Vibes", "Travel Diary", "पहाड़ों में", "City Walk"],
    ends=["See you next trip", "फिर मिलते हैं", "Follow the journey"],
    clip_in=["FADE", "SLIDE_LEFT", "ZOOM_IN", "RISE"], combo=["KEN_BURNS", "DRIFT", "NONE"],
    bgm="Vlog & Happy", accent=["#00B8D4", "#FFC107", "#FF7043", "#69F0AE"])

cat(key="talking_head_creator", file="04_talking_head_creator.json", label="टॉकिंग हेड क्रिएटर", action=False, face=True, duck=True,
    aspect="9:16", dur=[15, 120], pace=(3600, 5000), tr_ms=(300, 500), beat=False, blend=(250, 400),
    face_range=(0.25, 0.32),
    themes=["पॉडकास्ट", "टिप्स", "मोटिवेशन", "रिव्यू", "न्यूज़", "कोचिंग", "फ़ाइनेंस", "हेल्थ", "टेक", "करियर", "स्टडी"],
    styles=["टॉक", "क्लिप", "ब्रीफ़", "शो", "एक्सप्लेनर"],
    tags=["talking_head", "podcast", "creator", "interview", "face_cam", "education", "voice"],
    light=["indoor_warm", "studio", "window_light", "ring_light"],
    filters=["por_natural", "por_clear", "por_studio", "hd_skin", "por_soft", "vlog_natural", "hd_mobile_fix"],
    luts=["film_portra", "film_400h", "film_eterna", "cine_pastel", None, None],
    tr=["MORPH_CUT", "SOFT_FADE", "PUSH", "DISSOLVE", "ZOOM_SLIDE", "CROSS_ZOOM", "DIP_WHITE", "OFFSET_SLIDE",
        "PULL_IN", "LIGHT_SWEEP", "ZOOM_IN", "FAST_SLIDE"],
    whole=["clarity_boost", "vignette_soft", "glow_portrait", "sharp_hd", "low_light_fix", "denoise", None],
    intro=["focus_in", "fade_in", None], cut=[None, None, "blur_flash_hit"],
    outro=["fade_out", None], sfx_tr=["pop_subtle", "whoosh_soft"], sfx_in=["pop_subtle", None],
    title=["c0_1", "c0_2", "c3_1", "c3_2", "c18_3"], fonts=["inter", "montserrat", "poppins"],
    texts=["Episode 01", "3 टिप्स", "सच्ची बात", "Quick Tip", "आज का टॉपिक", "Podcast"],
    ends=["Subscribe करें", "Follow for more", "कमेंट करें"],
    clip_in=["FADE", "ZOOM_IN", "NONE"], combo=["KEN_BURNS", "NONE"],
    bgm="Calm & Background", accent=["#7C4DFF", "#448AFF", "#00E676", "#FF9100"])

cat(key="reels_velocity_beatsync", file="05_reels_velocity_beatsync.json", label="रील्स वेलोसिटी / बीट", action=True, face=False, duck=False,
    aspect="9:16", dur=[10, 30], pace=(700, 1400), tr_ms=(250, 400), beat=True, blend=(0, 0), ramp=0.7,
    themes=["वेलोसिटी", "बीट", "फ़्लैश", "नियॉन", "स्वैग", "ग्लो", "स्पीड", "पंच", "हाइप", "ड्रॉप", "ट्रेंड"],
    styles=["रील", "एडिट", "सिंक", "कट", "रश"],
    tags=["reels", "beat_sync", "velocity", "trending", "dance", "fashion", "transition_edit"],
    light=["mixed", "night_neon", "daylight"],
    filters=["viv_reel", "viv_punch", "viv_sharp", "viv_hdr", "hd_4k_crisp", "night_neon_pink", "viv_insta", "teal_orange"],
    luts=["tr_vivid", "film_cinestill", "ni_neon", "cine_teal_orange", "desi_punjabi", "film_ektachrome", None],
    tr=["SPEED_RAMP", "VELOCITY", "WHIP_LEFT", "WHIP_RIGHT", "WHIP_UP", "CROSS_ZOOM", "FLASH_ZOOM", "CRASH_ZOOM",
        "SPIN_BLUR", "ZOOM_BLUR", "MOTION_BLUR_CUT", "RADIAL_BLUR", "STOMP", "SHAKE_ZOOM", "RGB_SPLIT", "GLITCH_ZOOM",
        "LIGHT_SWEEP", "FAST_SLIDE", "SPIN_360", "COLOR_FLASH", "NEON_FLASH"],
    whole=["heavy_hd", "hd_4k_clarity", "edge_neon_beat", "glow_flicker", "sharp_hd", None, None],
    intro=["flash_zoom_out", "velocity_flash", "exposure_flash", None],
    cut=["zoom_punch", "velocity_blur", "beat_zoom_blur", "flash_white", "beat_pulse", "rgb_beat_shake", "shake_zoom"],
    outro=["freeze_flash", None], sfx_tr=["whoosh_soft", "bass_drop"], sfx_in=["bass_drop", "riser_cinematic", None],
    title=["c4_2", "c4_4", "c0_2", "c8_0", "c20_1"], fonts=["montserrat", "poppins"],
    texts=["VIBES", "MOOD", "स्वैग", "NO CAP", "ON BEAT", "रील टाइम"],
    ends=["Follow", "Part 2?", "फ़ॉलो करें"],
    clip_in=["PUNCH", "ZOOM_OUT", "WHIP", "POP"], combo=["BEAT_BOUNCE", "PULSE", "NONE"],
    bgm="Trending", accent=["#FF3FA4", "#FFD60A", "#00E5FF", "#FF5252"])

cat(key="cinematic_mass_entry", file="06_cinematic_mass_entry.json", label="सिनेमैटिक मास एंट्री", action=True, face=False, duck=False,
    aspect="21:9", dur=[15, 45], pace=(1400, 2600), tr_ms=(350, 650), beat=True, blend=(0, 150),
    themes=["मास", "हीरो", "डॉन", "रॉयल", "किंग", "वॉरियर", "बाहुबली", "शेर", "टाइगर", "बादशाह", "लीजेंड"],
    styles=["एंट्री", "स्वैग", "राज", "टीज़र", "स्लो-मो"],
    tags=["mass_entry", "hero", "cinematic", "slow_motion", "attitude", "south_style", "trailer"],
    light=["golden_hour", "night_cool", "harsh_sun", "mixed"],
    filters=["cine_blockbuster", "cine_epic", "cine_moody_dark", "cine_war", "teal_orange", "cine_hollywood", "dramatic", "bolly_south"],
    luts=["cine_blockbuster", "cine_nolan", "cine_dune", "cine_madmax", "cine_joker", "cine_teal_orange", "cine_bladerunner", "desi_south", "cine_bleach"],
    tr=["CAMERA_IMPACT", "CRASH_ZOOM", "FADE_BLACK", "ANAMORPHIC", "GLARE", "FIRE_BURN", "LIGHTNING", "SUN_BURST",
        "SPOTLIGHT", "FLASH_ZOOM", "DIP_WHITE", "FILM_BURN", "SMOKE_WIPE", "ZOOM_BLUR", "MOTION_BLUR_CUT", "STOMP", "SHATTER"],
    whole=["cinemascope"],
    intro=["god_rays", "anamorphic_streak", "flare_blue", "thunder_strike", "ash_cinders", "explosion", "dramatic_zoom"],
    cut=["shake_rgb_hit", "film_flash", "black_flash", "blur_flash_hit", "exposure_flash"],
    outro=["the_end", "fade_out"], sfx_tr=["bass_drop", "whoosh_soft"], sfx_in=["riser_cinematic"],
    title=["c8_0", "c8_1", "c8_2", "c5_0", "c7_0", "c20_1"], fonts=["montserrat", "playfair"],
    texts=["THE KING", "बादशाह", "MASS ENTRY", "शेर आया", "LEGEND", "ROYAL"],
    ends=["Coming Soon", "TO BE CONTINUED", "पिक्चर अभी बाक़ी है"],
    clip_in=["ZOOM_OUT", "PUNCH", "RISE", "FADE"], combo=["NONE", "TILT"],
    speed=[1.0, 1.0, 0.6, 0.5], bgm="Cinematic & Epic", accent=["#FFB300", "#FF3B30", "#E0E0E0", "#FF6D00"])

cat(key="business_ecommerce", file="07_business_ecommerce.json", label="बिज़नेस / ई-कॉमर्स", action=False, face=False, duck=False,
    aspect="9:16", dur=[10, 45], pace=(1800, 2600), tr_ms=(350, 550), beat=True, blend=(150, 250),
    themes=["सेल", "प्रोडक्ट", "शॉप", "ब्रांड", "मेन्यू", "ऑफ़र", "फ़ैशन", "ब्यूटी", "प्रॉपर्टी", "स्टार्टअप", "गैजेट"],
    styles=["प्रोमो", "लॉन्च", "शोकेस", "ऐड", "स्टोरी"],
    tags=["product", "ecommerce", "sale", "promo", "brand", "shop", "price"],
    light=["studio", "daylight", "bright_flat"],
    filters=["viv_clean", "hd_4k_crisp", "viv_sharp", "crisp", "light", "hd_hdr_natural", "food_delicious", "fresh"],
    luts=["film_eterna", "tr_vivid", "cine_pastel", "film_400h", None, None],
    tr=["PUSH", "SLIDE_LEFT", "SLIDE_UP", "ZOOM_SLIDE", "SPLIT_OPEN", "SPLIT_CLOSE", "MULTI_PANEL", "LIGHT_SWEEP",
        "SQUARES", "STRIPES", "TILES", "COVER", "UNCOVER", "WIPE_LEFT", "BARN_DOOR_V", "CROSS_ZOOM", "POP",
        "SWIPE_BOUNCE", "DIP_WHITE"],
    whole=["clarity_boost", "sharp_hd", "vignette_soft", None, None],
    intro=["shine_sweep", "sun_flare_sweep", "flash_zoom_out", None], cut=["shine_sweep", "flash_white", None],
    outro=["fade_out", None], sfx_tr=["pop_subtle", "whoosh_soft"], sfx_in=["pop_subtle", None],
    title=["c3_2", "c0_3", "c4_2", "c5_0", "c2_2"], fonts=["montserrat", "inter", "poppins"],
    texts=["50% OFF", "New Arrival", "आज ही ख़रीदें", "₹ 499 only", "Launch Day", "Shop Now"],
    ends=["Order Now", "लिंक बायो में", "Call Now"],
    clip_in=["POP", "SLIDE_RIGHT", "ZOOM_IN", "RISE"], combo=["ZOOM_IN_OUT", "PULSE", "NONE"],
    bgm="Vlog & Happy", accent=["#FF1744", "#FFC400", "#00C853", "#2979FF"])

cat(key="emotional_lyrical_status", file="08_emotional_lyrical_status.json", label="इमोशनल / लिरिकल स्टेटस", action=False, face=True, duck=False,
    aspect="9:16", dur=[15, 30], pace=(2600, 3600), tr_ms=(600, 900), beat=True, blend=(250, 400),
    face_range=(0.22, 0.30),
    themes=["दिल", "यादें", "बारिश", "तन्हा", "पहला प्यार", "माँ", "दोस्ती", "सफ़र", "चाँद", "इश्क़", "ख़्वाब"],
    styles=["लिरिकल", "स्टेटस", "शायरी", "मेलोडी", "पल"],
    tags=["lyrical", "status", "sad", "love", "emotional", "shayari", "whatsapp"],
    light=["golden_hour", "overcast", "night_warm", "window_light"],
    filters=["soft_dream", "mo_sad", "wed_pastel", "soft_blush", "por_glow", "warm_candle", "soft_cream", "bw_soft"],
    luts=["mo_sad", "desi_romance", "bw_soft", "film_cinestill", "wed_pastel", "cine_pastel", "mo_noir_warm", None],
    tr=["DISSOLVE", "SOFT_FADE", "FILM_DISSOLVE", "BOKEH", "DREAM", "LIGHT_LEAK", "DEFOCUS", "HEART", "FADE_BLACK",
        "EXPOSURE_FADE", "ADDITIVE_DISSOLVE", "OPTICAL_BLUR", "RAINBOW_LEAK", "SPARKLE", "DIP_WHITE"],
    whole=["leak_warm", "dreamy_haze", "dream_haze", "rain_light", "love_bokeh", "gold_bokeh_rain", "heart_bokeh",
           "sad_vibe", "floating_dust", "black_mist", "pro_mist", "rose_petals_fall", "butterflies_glow", "fairy_dust", "snow"],
    intro=["focus_in", "fade_in", None], cut=[None, None, "film_flash"],
    outro=["fade_out", "sad_bw_blur", None], sfx_tr=["whoosh_soft", "film_click"], sfx_in=[None],
    title=["c14_0", "c14_3", "c18_0", "c25_0", "c14_1"], fonts=["playfair", "notosansdevanagari", "poppins"],
    texts=["तेरी याद", "दिल से", "Tum Ho", "बारिश और तुम", "माँ", "Yaariyan"],
    ends=["दिल से", "हमेशा", "Forever"],
    clip_in=["FADE", "FLOAT_IN", "ZOOM_IN"], combo=["FLOAT", "DRIFT", "KEN_BURNS"],
    speed=[1.0, 0.8, 0.8, 1.0], bgm="Sad & Emotional", accent=["#FFB6D9", "#90A4AE", "#FF6FA5", "#FFD54F"])

cat(key="gaming_action_montage", file="09_gaming_action_montage.json", label="गेमिंग / एक्शन मोंटाज", action=True, face=False, duck=False,
    aspect="9:16", dur=[15, 60], pace=(800, 1400), tr_ms=(250, 400), beat=True, blend=(0, 0),
    themes=["क्लच", "हेडशॉट", "बूयाह", "स्क्वाड", "रश", "स्नाइपर", "विक्ट्री", "बॉस", "कॉम्बो", "पेंटा", "रैंक-अप"],
    styles=["मोंटाज", "हाईलाइट", "किल्स", "प्ले", "रश"],
    tags=["gaming", "montage", "fps", "action", "sports", "highlight", "esports"],
    light=["night_neon", "screen_glow", "mixed"],
    filters=["night_neon_blue", "night_neon_pink", "night_cyber", "viv_punch", "hd_hdr_drama", "cine_matrix", "night_purple"],
    luts=["ni_cyber", "ni_neon", "cine_matrix", "cine_bladerunner", "cine_madmax", None],
    tr=["RGB_SPLIT", "GLITCH_ZOOM", "CAMERA_IMPACT", "SPEED_RAMP", "VELOCITY", "NEON_FLASH", "VHS_DISTORT",
        "SCANLINE_GLITCH", "SLICE_GLITCH", "DIGITAL_BLOCKS", "CRASH_ZOOM", "LIGHTNING", "SHAKE_ZOOM", "RGB_SHAKE",
        "DATAMOSH", "PIXEL_MELT", "CHROMATIC_SHIFT", "SPEED_LINES"],
    whole=["edge_neon", "neon_glow", "hologram", "scanlines", "night_scope", None],
    intro=["glitch_zoom_hit", "signal_lost", "laser_beams", None],
    cut=["shake_rgb_hit", "rgb_beat_shake", "glitch_flash", "pixel_shake", "zoom_punch"],
    outro=["signal_freeze", "glitch_flash", None], sfx_tr=["bass_drop", "whoosh_soft"], sfx_in=["riser_cinematic", "bass_drop"],
    title=["c20_1", "c21_1", "c8_0", "c23_2", "c21_2"], fonts=["montserrat", "poppins"],
    texts=["CLUTCH", "BOOYAH", "GG", "HEADSHOT", "VICTORY", "स्क्वाड"],
    ends=["GG WP", "Subscribe", "Next Match"],
    clip_in=["SHAKE_IN", "PUNCH", "WHIP", "ZOOM_OUT"], combo=["BEAT_BOUNCE", "SHAKE", "NONE"],
    bgm="Lo-fi & Electronic", accent=["#00E676", "#E040FB", "#FF1744", "#00E5FF"])

cat(key="festivals_wedding_events", file="10_festivals_wedding_events.json", label="त्योहार / शादी / इवेंट", action=False, face=True, duck=False,
    aspect="9:16", dur=[20, 90], pace=(1600, 2600), tr_ms=(500, 800), beat=True, blend=(200, 300),
    face_range=(0.22, 0.30),
    themes=["दिवाली", "होली", "शादी", "हल्दी", "मेहंदी", "संगीत", "गणपति", "रक्षाबंधन", "करवा चौथ", "बर्थडे", "न्यू ईयर"],
    styles=["सेलिब्रेशन", "हाईलाइट", "यादें", "धमाका", "शुभ"],
    tags=["festival", "wedding", "celebration", "family", "event", "traditional", "party"],
    light=["night_warm", "golden_hour", "indoor_warm", "mixed"],
    filters=["wed_golden", "wed_royal", "wed_pastel", "bolly_festival", "wed_haldi", "wed_mehndi", "warm_candle", "golden"],
    luts=["wed_royal", "wed_sangeet", "wed_ivory", "wed_pastel", "desi_bhakti", "desi_punjabi", "cine_golden", "film_kodachrome"],
    tr=["DISSOLVE", "LIGHT_LEAK", "HEART", "SPARKLE", "FIREWORK", "SUN_BURST", "RAINBOW_LEAK", "CURTAIN",
        "KALEIDOSCOPE", "FLASH_ZOOM", "LIGHT_SWEEP", "DIP_WHITE", "BOKEH", "ORIGAMI", "SPIN_360", "ZOOM_SLIDE",
        "FILM_DISSOLVE", "GOD_RAYS"],
    whole=["glitter", "wedding_glow", "fairy_lights", "gold_bokeh_rain", "rose_petals_fall", "love_bokeh",
           "star_twinkle", "confetti", "bokeh_lights", "candle_light", "fire_embers"],
    intro=["flare_sun", "leak_flash", "sparkle_stars", None], cut=["shine_sweep", "film_flash", None],
    outro=["fade_out", None], sfx_tr=["whoosh_soft", "pop_subtle"], sfx_in=["riser_cinematic", "pop_subtle", None],
    title=["c25_2", "c25_0", "c25_1", "c7_0", "c14_3"], fonts=["playfair", "notosansdevanagari", "montserrat"],
    texts=["शुभ दीपावली", "Happy Holi", "शुभ विवाह", "गणपति बप्पा मोरया", "Happy Birthday", "Save The Date"],
    ends=["शुभकामनाएँ", "With Love", "धन्यवाद"],
    clip_in=["FADE", "FLOAT_IN", "ZOOM_IN", "POP"], combo=["KEN_BURNS", "FLOAT", "DRIFT"],
    bgm="Festival", accent=["#FFB300", "#FF4081", "#E8C66A", "#FF6D00"])

# templates already in the app (OneTapTemplates.kt) -> the category they cover. They are NOT made again.
BUILTIN_MAP = {
    "facts_mystery_shorts": ["ed_facts", "x_news", "m_dark"],
    "vlog_travel": ["v_travel", "v_daily", "v_roadtrip", "v_mountains", "v_beach", "v_food", "v_tilt_shift", "v_photo_dump",
                    "v_date_stamp", "v_map_travel", "v_summer_vlog", "n_green", "n_sunset", "n_rain"],
    "talking_head_creator": ["yt_podcast", "ed_tutorial", "yt_subscribe", "yt_outro", "yt_vlog_chapter", "ed_listicle",
                             "ed_reaction", "ed_before_after", "yt_intro", "yt_shorts_hook"],
    "reels_velocity_beatsync": ["t_reel_beat", "t_velocity", "t_glow_up", "t_trend_flash", "t_insta_clean", "t_neon_night",
                                "sm_viral", "sm_new_trend", "t_insta_trend", "t_4k_trend", "t_five_clip", "t_freeze_flash",
                                "t_neon_edge", "t_shine", "p_strobe", "st_whatsapp", "t_live_photo", "t_stop_motion",
                                "t_handheld", "sm_glow", "sm_heavy_hd"],
    "cinematic_mass_entry": ["c_blockbuster", "c_hollywood", "c_nolan", "c_dune", "c_scifi", "c_thriller", "c_dslr_cinema",
                             "c_pro_mist", "c_rack_focus", "t_gangster", "t_the_end", "st_attitude", "sm_slowmo", "sm_dslr"],
    "business_ecommerce": ["x_promo", "x_corporate", "x_flash_sale", "x_price_tag", "x_real_estate", "x_restaurant"],
    "emotional_lyrical_status": ["st_lyrical", "st_sad_lyric", "st_love_lyric", "m_sad", "m_bw", "sm_sad", "c_romance_film",
                                 "st_devotional"],
    "gaming_action_montage": ["a_gaming", "a_gaming_montage", "a_esports", "a_action", "a_gym", "a_cricket", "a_bike"],
    "festivals_wedding_events": ["w_royal", "w_haldi", "w_mehndi", "w_sangeet", "w_love", "w_prewed", "w_dslr_wedding",
                                 "w_love_bokeh", "w_anniversary", "w_save_date", "f_diwali", "f_holi", "f_bhakti", "f_festival",
                                 "f_eid", "f_independence", "f_navratri", "b_birthday", "b_party", "b_kids", "b_friends"],
}
PER_CATEGORY = 50

TR_HI = {"CARTOON_IRIS": "कार्टून आइरिस", "COMIC_BURST": "कॉमिक बर्स्ट", "CLOUD_PUFF": "बादल", "PAINT_SPLASH": "पेंट स्प्लैश",
         "SPEED_RAMP": "स्पीड रैंप", "VELOCITY": "वेलोसिटी", "CRASH_ZOOM": "क्रैश ज़ूम", "CAMERA_IMPACT": "कैमरा इम्पैक्ट",
         "MORPH_CUT": "मॉर्फ कट", "SOFT_FADE": "सॉफ्ट फेड", "DISSOLVE": "डिज़ॉल्व", "LIGHT_LEAK": "लाइट लीक",
         "FILM_DISSOLVE": "फ़िल्म डिज़ॉल्व", "PUSH": "पुश", "HEART": "हार्ट", "FIREWORK": "आतिशबाज़ी", "GLITCH_ZOOM": "ग्लिच ज़ूम",
         "RGB_SPLIT": "RGB स्प्लिट", "WHIP_LEFT": "व्हिप", "WHIP_RIGHT": "व्हिप", "ANAMORPHIC": "एनामॉर्फ़िक", "BOKEH": "बोके"}


def pick(rnd, xs):
    return xs[rnd.randrange(len(xs))]


def make_template(c, n, rnd, A, used_sig):
    """One template of category [c], number [n] (1-based); unique look inside the category."""
    for _ in range(200):
        filt = pick(rnd, c["filters"])
        lut = pick(rnd, c["luts"])
        trs = rnd.sample(c["tr"], 3)
        whole = pick(rnd, c["whole"])
        title = pick(rnd, c["title"])
        sig = (filt, lut, tuple(sorted(trs)), whole)
        if sig not in used_sig:
            used_sig.add(sig)
            break
    text = pick(rnd, c["texts"])
    end_text = pick(rnd, c["ends"])
    # one font per template (the app sets it on title + end card); Devanagari when any text is Hindi
    hindi = bool(re.search(r"[\u0900-\u097F]", text + end_text))
    font = "notosansdevanagari" if hindi else pick(rnd, [f for f in c["fonts"] if f != "notosansdevanagari"] or ["poppins"])
    face = c["face"]
    t = {
        "id": f"pro_{c['key'].split('_')[0]}_{c['key'].split('_')[1][:4]}_{n:03d}",
        "name": "",
        "desc": "",
        "filter": filt,
        "filterK": round(rnd.uniform(0.72, 0.9), 2),
        "lut": lut,
        "lutK": round(rnd.uniform(0.55, SKIN_SAFE_LUT_K) if face else rnd.uniform(0.7, 0.88), 2) if lut else 0.0,
        "transitions": trs,
        "trMs": rnd.randrange(c["tr_ms"][0], c["tr_ms"][1] + 1, 25),
        "easing": pick(rnd, ["EXPO_OUT", "QUART_IN_OUT"]),
        "paceMs": rnd.randrange(c["pace"][0], c["pace"][1] + 1, 100),
        "beatSync": c["beat"],
        "title": {"preset": title, "text": text, "font": font, "weights": [700, 400], "safeZone": SAFE_ZONE[c["aspect"]]},
        "end": {"preset": pick(rnd, c["title"]), "text": end_text, "font": font, "weights": [700, 400], "safeZone": SAFE_ZONE[c["aspect"]]},
        "fx": {"intro": pick(rnd, c["intro"]), "outro": pick(rnd, c["outro"]), "whole": whole, "cut": pick(rnd, c["cut"])},
        "sfx": {"transition": pick(rnd, c["sfx_tr"]), "intro": pick(rnd, c["sfx_in"]), "lockedToTransitions": True},
        "faceRetouch": round(rnd.uniform(*c["face_range"]), 2) if face else 0.0,
        "brightness": 0.08 if face else 0.0,
        "autoAudioDucking": {"enabled": c["duck"], "bgmLevel": DUCK_LEVEL if c["duck"] else 1.0},
        "microZoom": round(rnd.choice([0.03, 0.04, 0.05, 0.06]), 2),
        "speedRamp": {"fast": 2.0, "slow": 0.4} if c.get("ramp") and rnd.random() < c["ramp"] else None,
        "speed": pick(rnd, c.get("speed", [1.0])),
        "clipIn": pick(rnd, c["clip_in"]),
        "clipInMs": rnd.randrange(300, 700, 50),
        "clipCombo": pick(rnd, c["combo"]),
        "audioBlendMs": rnd.randrange(c["blend"][0], c["blend"][1] + 1, 50) if c["blend"][1] > 0 else 0,
        "accent": pick(rnd, c["accent"]),
        "aspect": c["aspect"],
        "sceneTags": sorted(rnd.sample(c["tags"], 3)),
        "hasFacePriority": face,
        "lightingMatch": pick(rnd, c["light"]),
        "durationRangeSec": c["dur"],
        "bgmCategory": c["bgm"],
    }
    if t["speedRamp"]:
        t["speed"] = 1.0
    t["sfxApp"] = {"transition": SFX[t["sfx"]["transition"]], "intro": SFX.get(t["sfx"]["intro"]) if t["sfx"]["intro"] else None}
    # Hindi description from what the template really does
    parts = [f"{TR_HI.get(trs[0], trs[0].replace('_', ' ').title())} ट्रांज़िशन"]
    if whole and whole != "cinemascope":
        parts.append(A["fx"][whole]["name"] + " लुक")
    if c["aspect"] == "21:9":
        parts.append("21:9 सिनेमा बार")
    if t["speedRamp"]:
        parts.append("स्पीड रैंप 2x→0.4x")
    if face:
        parts.append("फ़ेस स्मूद")
    if c["duck"]:
        parts.append("बोलते समय म्यूज़िक धीमा")
    if t["speed"] < 1:
        parts.append("स्लो-मो")
    t["desc"] = ", ".join(parts)
    return t


# --------------------------------------------------------------------------- cartoon story: curated looks
# 10 hand-made style recipes x 5 variants = 50. Every part of a recipe belongs together (effect + colour +
# transitions + title + sound + motion); variants only change the story text, accent and small timing.
# The looks use the clean cartoon shaders (effects/tools/fx_video8.py): no black blotches on eyes / lips.
CARTOON_RECIPES = [
    dict(key="storybook", name="किताब वाली कहानी", fx="storybook_paint", k=0.95, filter="warm_honey", fk=0.55, lut=None,
         tr=["PAGE_CURL", "INK_DROP", "BRUSH_STROKE"], ms=650, easing="QUART_IN_OUT", pace=3400, title="c4_2", end="c4_4",
         intro=None, cut=None, outro=None, sfx="whoosh_soft", sfx_in=None, clip_in="FADE", combo="FLOAT",
         accent=["#FFB300", "#FF8A65", "#FFD54F", "#A1887F", "#FFCC80"], light="daylight", tags=["story", "moral_story", "narration"]),
    dict(key="comic", name="कॉमिक पन्ने", fx="comic_ink_clean", k=0.9, filter="viv_clean", fk=0.6, lut=None,
         tr=["COMIC_PANELS", "COMIC_BURST", "HALFTONE"], ms=500, easing="EXPO_OUT", pace=2800, title="c23_2", end="c23_2",
         intro="comic_burst_fx", cut=None, outro="pop_out", sfx="pop_subtle", sfx_in="pop_subtle", clip_in="POP", combo="NONE",
         accent=["#FFEB3B", "#FF4081", "#00E5FF", "#FF6D00", "#76FF03"], light="bright_flat", tags=["animation", "fun", "story"]),
    dict(key="anime", name="एनीमे सपना", fx="anime_clean", k=0.9, filter="soft_sky", fk=0.6, lut="cine_pastel",
         tr=["WAVE_WIPE", "CLOUD_PUFF", "STAR_IRIS"], ms=600, easing="EXPO_OUT", pace=3000, title="c21_2", end="c21_2",
         intro=None, cut=None, outro=None, sfx="whoosh_soft", sfx_in="riser_cinematic", clip_in="RISE" , combo="FLOAT",
         accent=["#7C4DFF", "#00E5FF", "#FF80AB", "#B388FF", "#80D8FF"], light="daylight", tags=["animation", "story", "bedtime"]),
    dict(key="clay", name="मिट्टी के खिलौने", fx="clay_soft", k=0.9, filter="viv_summer", fk=0.5, lut=None,
         tr=["POP", "SWIPE_BOUNCE", "BUBBLES"], ms=550, easing="EXPO_OUT", pace=3000, title="c2_1", end="c4_4",
         intro="drop_bounce", cut="squash_stretch", outro="pop_out", sfx="pop_subtle", sfx_in="pop_subtle", clip_in="BOUNCE", combo="WOBBLE",
         accent=["#FF7043", "#66BB6A", "#FFCA28", "#42A5F5", "#EC407A"], light="studio", tags=["kids", "fun", "animation"]),
    dict(key="paper", name="कागज़ की कटिंग", fx="paper_cut_clean", k=0.9, filter="pastel", fk=0.45, lut=None,
         tr=["TORN_PAPER", "PAGE_CURL", "ZIGZAG"], ms=600, easing="QUART_IN_OUT", pace=3200, title="c4_2", end="c4_2",
         intro="doodle_border", cut=None, outro=None, sfx="whoosh_soft", sfx_in="pop_subtle", clip_in="DROP", combo="SWAY",
         accent=["#FF8A80", "#FFD180", "#A7FFEB", "#CCFF90", "#EA80FC"], light="bright_flat", tags=["kids", "story", "moral_story"]),
    dict(key="crayon", name="रंगीन क्रेयॉन", fx="crayon_kids", k=0.95, filter="viv_candy", fk=0.45, lut=None,
         tr=["PAINT_SPLASH", "POLKA_DOTS", "SPIRAL"], ms=550, easing="EXPO_OUT", pace=2800, title="c23_2", end="c4_4",
         intro="doodle_border", cut="wiggle_zoom", outro="dizzy_stars", sfx="pop_subtle", sfx_in="pop_subtle", clip_in="ELASTIC", combo="WOBBLE",
         accent=["#FF4081", "#FFEB3B", "#00E676", "#40C4FF", "#FF9100"], light="bright_flat", tags=["kids", "fun", "story"]),
    dict(key="toon3d", name="3D कार्टून फ़िल्म", fx="toon_3d_soft", k=0.95, filter="viv_clean", fk=0.55, lut="tr_vivid",
         tr=["CARTOON_IRIS", "CLOUD_PUFF", "SWIPE_BOUNCE"], ms=600, easing="EXPO_OUT", pace=3000, title="c2_1", end="c2_1",
         intro="pop_in", cut=None, outro="pop_out", sfx="whoosh_soft", sfx_in="riser_cinematic", clip_in="POP", combo="FLOAT",
         accent=["#00B0FF", "#FFC400", "#FF3D00", "#00E676", "#D500F9"], light="studio", tags=["animation", "kids", "fun"]),
    dict(key="toon2d", name="2D कार्टून शो", fx="toon_2d_clean", k=0.95, filter="viv_pop", fk=0.4, lut=None,
         tr=["CARTOON_SMEAR", "CARTOON_IRIS", "SPEED_LINES"], ms=500, easing="EXPO_OUT", pace=2700, title="c4_2", end="c4_4",
         intro="pop_in", cut="squash_stretch", outro="dizzy_stars", sfx="pop_subtle", sfx_in="pop_subtle", clip_in="SWING", combo="SWAY",
         accent=["#FFB300", "#00E5FF", "#FF4081", "#76FF03", "#7C4DFF"], light="bright_flat", tags=["animation", "fun", "kids"]),
    dict(key="rainbow", name="इंद्रधनुष बच्चे", fx="crayon_kids", k=0.85, filter="lively", fk=0.55, lut="film_kodachrome",
         tr=["BUBBLES", "STAR_IRIS", "WAVE_WIPE"], ms=600, easing="EXPO_OUT", pace=2900, title="c23_2", end="c23_2",
         intro="pop_in", cut=None, outro="pop_out", sfx="pop_subtle", sfx_in="pop_subtle", clip_in="BOUNCE", combo="FLOAT",
         accent=["#E040FB", "#FFEA00", "#00E5FF", "#FF6E40", "#69F0AE"], light="daylight", tags=["kids", "fun", "moral_story"]),
    dict(key="bedtime", name="सोने से पहले", fx="storybook_paint", k=0.85, filter="soft_sky", fk=0.6, lut="cine_pastel",
         tr=["CLOUD_PUFF", "INK_DROP", "STAR_IRIS"], ms=700, easing="QUART_IN_OUT", pace=3600, title="c21_2", end="c21_2",
         intro=None, cut=None, outro=None, sfx="whoosh_soft", sfx_in=None, clip_in="FADE", combo="FLOAT",
         accent=["#B388FF", "#80D8FF", "#FFE57F", "#CFD8DC", "#F8BBD0"], light="daylight", tags=["bedtime", "story", "narration"]),
]
TOON_HI = {"toon_2d_clean": "2D कार्टून", "toon_3d_soft": "3D कार्टून", "anime_clean": "एनीमे", "storybook_paint": "किताब पेंटिंग",
           "comic_ink_clean": "कॉमिक इंक", "crayon_kids": "क्रेयॉन", "clay_soft": "क्ले", "paper_cut_clean": "पेपर कट"}
# Hindi-first story lines per variant (title, end card = the moral)
CARTOON_STORIES = [
    ("एक बार की बात है", "कहानी की सीख: सच बोलो"),
    ("जादुई जंगल की कहानी", "कहानी की सीख: मिलकर रहो"),
    ("नन्हा खरगोश", "कहानी की सीख: हिम्मत रखो"),
    ("दादी की कहानी", "कहानी की सीख: बड़ों की सुनो"),
    ("चतुर लोमड़ी", "कहानी की सीख: लालच बुरी बला"),
    ("रोबो दोस्त", "कहानी की सीख: दोस्ती सबसे बड़ी"),
    ("चाँद की सैर", "कहानी की सीख: सपने देखो"),
    ("प्यासा कौआ", "कहानी की सीख: मेहनत से जीत"),
    ("शेर और चूहा", "कहानी की सीख: छोटे भी काम आते हैं"),
    ("मीठा सपना", "शुभ रात्रि, फिर मिलेंगे"),
]


def make_cartoon(c, n, rnd, A):
    """Cartoon story template [n] (1..50): recipe (n-1)//5, variant (n-1)%5."""
    r = CARTOON_RECIPES[(n - 1) // 5]
    v = (n - 1) % 5
    title, moral = CARTOON_STORIES[(n - 1 + 3 * v) % len(CARTOON_STORIES)]
    if r["key"] == "bedtime":
        moral = "शुभ रात्रि, फिर मिलेंगे" if v % 2 == 0 else moral
    t = make_template(c, n, rnd, A, set())
    t.update({
        "name": f"{r['name']} {v + 1}",
        "filter": r["filter"], "filterK": round(r["fk"] + 0.03 * (v - 2), 2),
        "lut": r["lut"], "lutK": round(0.6 + 0.03 * v, 2) if r["lut"] else 0.0,
        "transitions": r["tr"][v % 3:] + r["tr"][:v % 3],
        "trMs": r["ms"] + 25 * (v - 2), "easing": r["easing"],
        "paceMs": r["pace"] + 100 * (v - 2), "beatSync": False,
        "fx": {"intro": r["intro"], "outro": r["outro"], "whole": r["fx"], "cut": r["cut"]},
        "wholeK": round(min(1.0, r["k"] - 0.02 * (v % 3)), 2),
        "sceneLabel": "दृश्य",
        "cardFx": True,
        "sfx": {"transition": r["sfx"], "intro": r["sfx_in"], "lockedToTransitions": True},
        "clipIn": r["clip_in"], "clipCombo": r["combo"], "clipInMs": 450 + 50 * (v % 3),
        "microZoom": 0.04 if r["combo"] == "FLOAT" else 0.03,
        "accent": r["accent"][v],
        "lightingMatch": r["light"],
        "sceneTags": sorted(r["tags"]),
        "recipe": r["key"],
    })
    font = "notosansdevanagari"
    t["title"] = {"preset": r["title"], "text": title, "font": font, "weights": [700, 400], "safeZone": SAFE_ZONE[c["aspect"]]}
    t["end"] = {"preset": r["end"], "text": moral, "font": font, "weights": [700, 400], "safeZone": SAFE_ZONE[c["aspect"]]}
    t["sfxApp"] = {"transition": SFX[r["sfx"]], "intro": SFX[r["sfx_in"]] if r["sfx_in"] else None}
    tr0 = t["transitions"][0]
    t["desc"] = ", ".join([TOON_HI[r["fx"]] + " लुक", f"{TR_HI.get(tr0, tr0.replace('_', ' ').title())} ट्रांज़िशन",
                           "हिंदी कहानी टाइटल + सीख", "दृश्य नंबर", "बोलते समय म्यूज़िक धीमा"])
    return t


class ProQualityValidator:
    """Checks one template against the guardrails and the real app ids. errors = must fix, the build fails."""

    def __init__(self, A):
        self.A = A

    def check(self, t, c):
        A, e = self.A, []
        def need(ok, msg):
            if not ok:
                e.append(f"{t.get('id')}: {msg}")
        need(re.fullmatch(r"[a-z0-9_]+", t["id"] or "") is not None, "bad id")
        need(bool(t["name"]) and bool(t["desc"]), "name / desc missing")
        # easing
        need(t["easing"] in EASING, f"easing {t['easing']} is not cubic-bezier (no linear)")
        need(t.get("easingBezier") == EASING.get(t["easing"]), "easingBezier does not match the easing")
        # transitions
        need(len(t["transitions"]) >= 2, "needs at least 2 transitions")
        for x in t["transitions"]:
            need(x in A["transitions"], f"unknown transition {x}")
            if not c["action"]:
                need(x not in HEAVY_TR, f"heavy transition {x} in a non-action category")
        need(150 <= t["trMs"] <= 1200, "transition length")
        # colour
        need(t["filter"] in A["filters"], f"unknown filter {t['filter']}")
        if t["lut"]:
            need(t["lut"] in A["luts"], f"unknown LUT {t['lut']}")
            if c["face"]:
                need(t["lut"] in SKIN_SAFE_LUTS, f"LUT {t['lut']} is not skin safe")
                need(t["lutK"] <= SKIN_SAFE_LUT_K + 1e-6, "LUT too strong for skin (skin-tone protection)")
        # effects
        for slot, x in t["fx"].items():
            if x is None:
                continue
            need(x in A["fx"], f"unknown effect {x} ({slot})")
            if x in A["fx"] and not c["action"]:
                need(A["fx"][x].get("group") not in HEAVY_FX_GROUPS and x not in HEAVY_FX, f"heavy shake / glitch effect {x} in a non-action category")
        # faces
        if c["face"]:
            lo, hi = c["face_range"]
            need(lo - 1e-6 <= t["faceRetouch"] <= hi + 1e-6, f"faceRetouch {t['faceRetouch']} outside {lo}..{hi}")
            need(abs(t["brightness"] - 0.08) < 1e-6, "portrait brightness must be +0.08")
            need("face_retouch" in A["fx"], "face_retouch effect missing in the catalog")
        else:
            need(t["faceRetouch"] == 0, "faceRetouch only for face categories")
        # typography
        for k in ("title", "end"):
            tx = t[k]
            need(tx["preset"] in A["titles"], f"unknown title preset {tx['preset']}")
            need(tx["font"] in FONTS and tx["font"] in A["fonts"], f"font {tx['font']} not allowed / not in the app")
            need(len(set(tx["weights"])) <= 2, "max 2 font weights")
            need(set(tx["safeZone"]) == {"top", "bottom", "side"}, "safe zone missing")
            if re.search(r"[\u0900-\u097F]", tx["text"]):
                need(tx["font"] == "notosansdevanagari", "Hindi text needs Noto Sans Devanagari")
        # sound
        need(t["sfx"]["transition"] in SFX, "transition SFX must be one of the 5 pro sounds")
        need(t["sfx"].get("lockedToTransitions") is True, "SFX must be locked to the transitions")
        for k, v in t["sfx"].items():
            if k != "lockedToTransitions" and v is not None:
                need(v in SFX, f"unknown sfx {v}")
        for v in t["sfxApp"].values():
            if v is not None:
                need(v in A["sfx"], f"sound {v} not in sounds/catalog.json")
        # audio ducking
        if c["duck"]:
            need(t["autoAudioDucking"]["enabled"] and abs(t["autoAudioDucking"]["bgmLevel"] - DUCK_LEVEL) < 1e-6, "ducking must be BGM 18 %")
        # motion
        need(0 <= t["microZoom"] <= MICRO_ZOOM_MAX + 1e-6, "micro zoom must stay within 1.00 -> 1.06")
        need(t["clipIn"] in A["motions"] and t["clipCombo"] in A["combos"], "unknown clip animation")
        if not c["action"]:
            need(t["clipIn"] not in ("SHAKE_IN",) and t["clipCombo"] not in ("SHAKE",), "shake animation in a non-action category")
        if t["speedRamp"]:
            need(c["key"] == "reels_velocity_beatsync", "speed ramps only in Reels Velocity")
            need(t["speedRamp"] == {"fast": 2.0, "slow": 0.4}, "speed ramp must be 2.0x -> 0.4x")
        need(0 <= t["audioBlendMs"] <= 600, "L/J cut audio blend")
        if c["key"] == "cinematic_mass_entry":
            need(t["aspect"] == "21:9" and t["fx"]["whole"] == "cinemascope", "mass entry must be 21:9 (cinemascope)")
        if c["key"] == "cartoon_2d_story":
            need(t["fx"]["whole"] in CLEAN_TOON_FX, f"cartoon look {t['fx']['whole']} is not a clean cartoon shader")
            need(0.8 <= t.get("wholeK", 0) <= 1.0, "cartoon look strength must be 0.8..1.0")
            need(t.get("cardFx") is True, "cartoon cards must show the look")
            need(re.search(r"[\u0900-\u097F]", t["title"]["text"] + t["end"]["text"]) is not None, "cartoon story text must be Hindi")
        if "wholeK" in t:
            need(0.2 <= t["wholeK"] <= 1.0, "wholeK range")
        # index metadata
        need(len(t["sceneTags"]) >= 2 and t["lightingMatch"] and len(t["durationRangeSec"]) == 2, "index metadata")
        return e


def generate(A):
    builtin_ids = {b[0] for b in A["builtin"]}
    files, index = {}, []
    report = []
    all_ids = set(builtin_ids)
    for k, c in enumerate(C):
        refs = [i for i in BUILTIN_MAP.get(c["key"], []) if i in builtin_ids]
        missing = [i for i in BUILTIN_MAP.get(c["key"], []) if i not in builtin_ids]
        if missing:
            raise SystemExit(f"BUILTIN_MAP points at templates that are not in the app: {missing}")
        need = PER_CATEGORY - len(refs)
        rnd = random.Random(f"dk-pro-{c['key']}-v{VERSION}")
        names = [f"{a} {b}" for a in c["themes"] for b in c["styles"]]
        rnd.shuffle(names)
        if len(names) < need:
            raise SystemExit(f"{c['key']}: not enough names")
        sig, out = set(), []
        for n in range(1, need + 1):
            if c["key"] == "cartoon_2d_story":
                t = make_cartoon(c, n, rnd, A)
            else:
                t = make_template(c, n, rnd, A, sig)
                t["name"] = names[n - 1]
            t["easingBezier"] = EASING[t["easing"]]
            assert t["id"] not in all_ids
            all_ids.add(t["id"])
            out.append(t)
        files[c["file"]] = {
            "version": VERSION, "category": c["key"], "label": c["label"], "aspect": c["aspect"],
            "builtinRefs": refs, "generated": len(out), "total": len(refs) + len(out), "templates": out,
        }
        for r in refs:
            name = next(b[1] for b in A["builtin"] if b[0] == r)
            index.append({"id": r, "category": c["key"], "source": "builtin", "name": name})
        for t in out:
            index.append({"id": t["id"], "category": c["key"], "source": "cloud", "name": t["name"], "sceneTags": t["sceneTags"],
                          "hasFacePriority": t["hasFacePriority"], "lightingMatch": t["lightingMatch"],
                          "durationRangeSec": t["durationRangeSec"], "aspect": t["aspect"]})
        report.append((c["key"], len(refs), len(out)))
    return files, index, report


def manifest(A, files):
    used_luts = sorted({t["lut"] for f in files.values() for t in f["templates"] if t["lut"]})
    used_fx = sorted({x for f in files.values() for t in f["templates"] for x in t["fx"].values() if x} | {"face_retouch"})
    sfx = {}
    for sem, app in SFX.items():
        s = A["sfx"][app]
        sfx[sem] = {"appId": app, "url": RAW + f"sounds/sfx/{app}.m4a", "format": "m4a (AAC)", "durMs": s["durMs"],
                    "size": s.get("size", 0), "license": s.get("license", "")}
    bgm = {}
    for c in C:
        tracks = [m for m in A["music"] if m["cat"] == c["bgm"] or c["bgm"] in m.get("also", [])][:6]
        bgm[c["key"]] = [{"id": m["id"], "name": m["name"], "url": m["url"], "format": "mp3", "durMs": m["durMs"],
                          "license": m.get("license", "")} for m in tracks]
    luts = [{"id": i, "name": A["luts"][i]["name"], "url": RAW + f"luts/files/{i}.png", "format": "png 33^3 strip (x = b*33 + r, y = g)",
             "cube": f"python3 templates/tools/template_factory.py --export-cube OUT  ->  OUT/{i}.cube",
             "skinSafe": i in SKIN_SAFE_LUTS} for i in used_luts]
    fx = [{"id": i, "url": RAW + f"effects/files/{i}.glsl"} for i in used_fx]
    fonts = [{"id": k, "family": v, "url": RAW + f"fonts/files/{k}.ttf" if k != "poppins" else "bundled in the APK"} for k, v in FONTS.items()]
    return {"version": VERSION, "sfx": sfx, "bgm": bgm, "luts": luts, "effects": fx, "fonts": fonts,
            "note": "Everything here is downloaded on first use by the app (nothing extra in the APK)."}


def export_cube(A, out_dir):
    from PIL import Image
    os.makedirs(out_dir, exist_ok=True)
    used = set()
    for name in os.listdir(TPL):
        if name.endswith(".json") and name[:2].isdigit():
            used |= {t["lut"] for t in json.load(open(os.path.join(TPL, name), encoding="utf-8"))["templates"] if t["lut"]}
    for i in sorted(used):
        im = Image.open(os.path.join(ROOT, "luts", "files", i + ".png")).convert("RGB")
        n = im.size[1]
        px = im.load()
        with open(os.path.join(out_dir, i + ".cube"), "w") as f:
            f.write(f'TITLE "DK {i}"\nLUT_3D_SIZE {n}\n')
            for b in range(n):
                for g in range(n):
                    for r in range(n):
                        p = px[b * n + r, g]
                        f.write(f"{p[0] / 255:.6f} {p[1] / 255:.6f} {p[2] / 255:.6f}\n")
    print(f"{len(used)} .cube files -> {out_dir}")


def validate_files(A, files):
    v = ProQualityValidator(A)
    errors, ids = [], set(b[0] for b in A["builtin"])
    for c in C:
        f = files[c["file"]]
        if f["total"] != PER_CATEGORY:
            errors.append(f"{c['key']}: {f['total']} templates (needs {PER_CATEGORY})")
        names = set()
        for t in f["templates"]:
            errors += v.check(t, c)
            if t["id"] in ids:
                errors.append(f"duplicate id {t['id']}")
            ids.add(t["id"])
            if t["name"] in names:
                errors.append(f"duplicate name {t['name']} in {c['key']}")
            names.add(t["name"])
    return errors


def main():
    A = app_ids()
    if len(sys.argv) > 2 and sys.argv[1] == "--export-cube":
        export_cube(A, sys.argv[2])
        return
    if len(sys.argv) > 1 and sys.argv[1] == "--check":
        files = {c["file"]: json.load(open(os.path.join(TPL, c["file"]), encoding="utf-8")) for c in C}
        errors = validate_files(A, files)
        print("\n".join(errors) if errors else f"OK: {sum(f['total'] for f in files.values())} templates pass ProQualityValidator")
        sys.exit(1 if errors else 0)
    files, index, report = generate(A)
    errors = validate_files(A, files)
    if errors:
        print("\n".join(errors[:80]))
        raise SystemExit(f"ProQualityValidator: {len(errors)} errors - nothing written")
    for name, data in files.items():
        with open(os.path.join(TPL, name), "w", encoding="utf-8") as f:
            json.dump(data, f, ensure_ascii=False, indent=1)
    idx = {"version": VERSION, "generatedBy": "templates/tools/template_factory.py", "perCategory": PER_CATEGORY,
           "categories": [{"key": c["key"], "file": c["file"], "label": c["label"], "count": files[c["file"]]["total"],
                           "builtin": len(files[c["file"]]["builtinRefs"]), "generated": files[c["file"]]["generated"]} for c in C],
           "templates": index}
    with open(os.path.join(TPL, "templates_index.json"), "w", encoding="utf-8") as f:
        json.dump(idx, f, ensure_ascii=False, indent=1)
    with open(os.path.join(TPL, "asset_manifest.json"), "w", encoding="utf-8") as f:
        json.dump(manifest(A, files), f, ensure_ascii=False, indent=1)
    print(f"{'category':28} builtin  new  total")
    for k, b, n in report:
        print(f"{k:28} {b:7} {n:4} {b + n:6}")
    print(f"total: {sum(b for _, b, _ in report)} already in the app + {sum(n for _, _, n in report)} new = {len(index)}")


if __name__ == "__main__":
    main()
