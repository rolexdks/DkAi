#!/usr/bin/env python3
"""
DK colour-grade LUTs (3D LUT, 33x33x33) made from scratch with maths - no third-party LUT packs,
so everything here is ours to ship (same licence as the app).

Output (all downloaded by the app only when used, the APK does not grow):
  files/<id>.png    33^3 LUT as a 1089x33 RGB strip: x = b*33 + r, y = g
  preview/<id>.png  17^3 version (289x17) for the small cards
  catalog.json      list with Hindi names, categories and descriptions

Run:  python3 luts/make_luts.py   (needs numpy, scipy, pillow)
"""
import hashlib
import json
import os

import numpy as np
from PIL import Image
from scipy.interpolate import PchipInterpolator

HERE = os.path.dirname(os.path.abspath(__file__))
N = 33
NP = 17

# ------------------------------------------------------------------ colour helpers
W709 = np.array([0.2126, 0.7152, 0.0722])


def luma(c):
    return c @ W709


def sat(c, k):
    y = luma(c)[..., None]
    return y + (c - y) * k


def curve(pts):
    """Monotone tone curve from (x, y) points (0..1)."""
    xs, ys = zip(*pts)
    f = PchipInterpolator(xs, ys, extrapolate=True)
    return lambda x: np.clip(f(np.clip(x, 0, 1)), 0, 1)


def scurve(k, pivot=0.45, lift=0.0, roll=1.0):
    """Gentle film-like S curve: k = contrast amount, lift = raised blacks, roll = white point (soft highlight)."""
    a = 0.1 * k
    pivot = 0.45 + (pivot - 0.45) * 0.4
    return curve([(0, lift), (0.08, 0.08 - a * 0.25 + lift * 0.7), (0.22, 0.22 - a * 0.45 + lift * 0.35), (pivot, pivot),
                  (0.75, min(0.75 + a * 0.5, roll - 0.05)), (0.92, min(0.92 + a * 0.2, roll - 0.012)), (1, roll)])


def per_channel(c, f):
    return np.stack([f(c[..., i]) for i in range(3)], -1)


def tone_luma(c, f):
    """Apply a tone curve on luminance only (keeps hue / saturation clean)."""
    y = luma(c)
    y2 = f(y)
    r = np.clip(np.where(y > 1e-4, y2 / np.maximum(y, 1e-4), 1.0), 0, 1.4)
    # scale (keeps colour) but never more than 1.4x: lifted blacks are added as grey, so dark tints are not blown up
    out = c * r[..., None] + (y2 - y * r)[..., None]
    # out-of-range colours are pulled toward the new luma, not clipped (no hue break)
    m = np.max(out, -1, keepdims=True)
    over = np.clip(m - 1, 0, None)
    yy = y2[..., None]
    t = np.where(m > 1, over / np.maximum(m - yy, 1e-4), 0)
    return out + (yy - out) * t


def tint(rgb):
    v = np.array(rgb, float)
    return v - v.mean()


def split(c, sh=(0, 0, 0), mid=(0, 0, 0), hi=(0, 0, 0)):
    y = luma(c)[..., None]
    ws = (1 - smooth(0.0, 0.55, y)) * (0.35 + 0.65 * smooth(0.0, 0.14, y))   # deep blacks stay neutral
    wh = smooth(0.45, 1.0, y)
    wm = 1 - np.abs(y - 0.5) * 2
    return c + tint(sh) * ws + tint(mid) * np.clip(wm, 0, 1) + tint(hi) * wh


def smooth(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def temp(c, t, g=0.0):
    """t > 0 warmer, g > 0 more magenta."""
    return c * np.array([1 + 0.10 * t, 1 - 0.06 * g, 1 - 0.12 * t]) + np.array([0.01 * t, -0.005 * g, -0.01 * t])


def lift(c, amt, col=(1, 1, 1)):
    """Raise blacks (matte) toward [col]."""
    return c + amt * np.array(col) * (1 - c)


def mix(c, m):
    return c @ np.array(m, float).T


def rgb2hsv(c):
    r, g, b = c[..., 0], c[..., 1], c[..., 2]
    mx = np.max(c, -1)
    mn = np.min(c, -1)
    d = mx - mn
    h = np.zeros_like(mx)
    m = d > 1e-6
    rc = np.where(m, (mx - r) / np.where(m, d, 1), 0)
    gc = np.where(m, (mx - g) / np.where(m, d, 1), 0)
    bc = np.where(m, (mx - b) / np.where(m, d, 1), 0)
    h = np.where(r == mx, bc - gc, np.where(g == mx, 2 + rc - bc, 4 + gc - rc))
    h = np.where(m, (h / 6) % 1, 0)
    s = np.where(mx > 1e-6, d / np.maximum(mx, 1e-6), 0)
    return np.stack([h * 360, s, mx], -1)


def hsv2rgb(hsv):
    h = (hsv[..., 0] % 360) / 60
    s = np.clip(hsv[..., 1], 0, 1)
    v = hsv[..., 2]
    i = np.floor(h).astype(int) % 6
    f = h - np.floor(h)
    p = v * (1 - s)
    q = v * (1 - s * f)
    t = v * (1 - s * (1 - f))
    out = np.zeros(hsv.shape)
    for k, (a, b, cc) in enumerate([(v, t, p), (q, v, p), (p, v, t), (p, q, v), (t, p, v), (v, p, q)]):
        m = i == k
        out[..., 0] = np.where(m, a, out[..., 0])
        out[..., 1] = np.where(m, b, out[..., 1])
        out[..., 2] = np.where(m, cc, out[..., 2])
    return out


def hue(c, center, width, dh=0.0, ds=1.0, dv=1.0):
    """Hue-selective change: colours near [center] (deg) get hue + dh, sat * ds, value * dv."""
    hsv = rgb2hsv(np.clip(c, 0, 1))
    d = np.abs(((hsv[..., 0] - center + 180) % 360) - 180)
    w = np.exp(-(d / width) ** 2) * smooth(0.04, 0.25, hsv[..., 1]) * smooth(0.04, 0.22, hsv[..., 2])
    hsv[..., 0] += dh * w
    hsv[..., 1] *= 1 + (ds - 1) * w
    hsv[..., 2] *= 1 + (dv - 1) * w
    return hsv2rgb(hsv)


def protect_skin(c, orig, k=0.6):
    """Bring skin-tone hues (orange, 15..45 deg) back toward the original, so faces stay natural."""
    hsv = rgb2hsv(np.clip(orig, 0, 1))
    d = np.abs(((hsv[..., 0] - 28 + 180) % 360) - 180)
    w = (np.exp(-(d / 18) ** 2) * smooth(0.08, 0.3, hsv[..., 1]) * (1 - smooth(0.75, 0.95, hsv[..., 1])) * k)[..., None]
    return c + (orig - c) * w


def sat_luma(c, lo=1.0, hi=1.0):
    """Saturation by brightness (lo = in shadows, hi = in highlights)."""
    y = luma(c)[..., None]
    k = lo + (hi - lo) * smooth(0.1, 0.9, y)
    return y + (c - y) * k


def gamma(c, g):
    return np.clip(c, 0, 1) ** g


def soft_clip(c):
    """Smooth highlight roll-off instead of a hard clip."""
    return np.where(c > 0.85, 0.85 + 0.15 * np.tanh((c - 0.85) / 0.15), c)


def bw(c, w=(0.30, 0.59, 0.11)):
    y = c @ np.array(w)
    return np.stack([y, y, y], -1)


# ------------------------------------------------------------------ log -> Rec.709 (approximate, official curves)
def srgb_enc(x):
    x = np.clip(x, 0, 1)
    return np.where(x <= 0.0031308, 12.92 * x, 1.055 * x ** (1 / 2.4) - 0.055)


def aces_fit(x):
    x = np.clip(x, 0, None)
    return np.clip((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0, 1)


def slog3(x):
    x = np.clip(x, 0, 1)
    return np.where(x >= 171.2102946929 / 1023,
                    (10 ** ((x * 1023 - 420) / 261.5)) * (0.18 + 0.01) - 0.01,
                    (x * 1023 - 95) * 0.01125000 / (171.2102946929 - 95))


def logc3(t):
    cut, a, b, c, d, e, f = 0.010591, 5.555556, 0.052272, 0.247190, 0.385537, 5.367655, 0.092809
    return np.where(t > e * cut + f, (10 ** ((t - d) / c) - b) / a, (t - f) / e)


def vlog(x):
    return np.where(x < 0.181, (x - 0.125) / 5.6, 10 ** ((x - 0.598206) / 0.241514) - 0.00873)


SGAMUT3CINE_709 = [[1.6269474, -0.5401385, -0.0868089], [-0.1785155, 1.4179409, -0.2394254], [-0.0444361, -0.1959200, 1.2403561]]
AWG3_709 = [[1.6174770, -0.5372870, -0.0801900], [-0.0705700, 1.3346130, -0.2640430], [-0.0210990, -0.2269540, 1.2480530]]
VGAMUT_709 = [[1.806576, -0.695697, -0.110879], [-0.170090, 1.305955, -0.135865], [-0.025206, -0.154468, 1.179674]]


def log_to_709(decode, matrix, exposure=1.0):
    def f(c):
        lin = decode(c)
        lin = mix(lin, matrix)
        return srgb_enc(aces_fit(lin * exposure * 1.6))
    return f


# ------------------------------------------------------------------ the looks
LOOKS = []


def look(id, name, cat, desc):
    def reg(fn):
        LOOKS.append(dict(id=id, name=name, cat=cat, desc=desc, fn=fn))
        return fn
    return reg


# ---- सिनेमैटिक (cine)
@look("cine_teal_orange", "हॉलीवुड टील-ऑरेंज", "cine", "ब्लॉकबस्टर फ़िल्मों वाला: चेहरा गर्म, पीछे ठंडा टील")
def _(c):
    o = c
    c = hue(c, 210, 45, dh=-18, ds=1.05)          # blues -> teal
    c = hue(c, 120, 40, dh=40, ds=0.75)           # greens -> teal, quieter
    c = hue(c, 30, 22, dh=-2, ds=1.08)            # skin a bit richer orange
    c = split(c, sh=(0, 0.035, 0.05), hi=(0.04, 0.015, -0.02))
    c = tone_luma(c, scurve(0.9, lift=0.015, roll=0.97))
    return protect_skin(c, sat(tone_luma(o, scurve(0.9, lift=0.015, roll=0.97)), 1.05) + tint((0.02, 0.005, -0.015)), 0.35)


@look("cine_blockbuster", "ब्लॉकबस्टर एक्शन", "cine", "गहरे काले, तेज़ कॉन्ट्रास्ट, स्टील नीला और सुनहरी रोशनी")
def _(c):
    c = split(c, sh=(-0.01, 0.03, 0.07), hi=(0.05, 0.02, -0.03))
    c = hue(c, 200, 60, dh=-10, ds=1.1)
    c = sat_luma(c, 0.85, 1.05)
    return tone_luma(c, scurve(1.35, pivot=0.42, roll=0.96))


@look("cine_nolan", "डार्क नाइट", "cine", "ठंडा, कम रंग, गहरा - बैटमैन जैसी गंभीर फ़िल्म")
def _(c):
    c = sat(c, 0.62)
    c = split(c, sh=(-0.02, 0.01, 0.05), mid=(-0.01, 0, 0.015), hi=(0.01, 0.01, 0.0))
    return tone_luma(c, scurve(1.1, pivot=0.4, lift=0.01, roll=0.95))


@look("cine_fincher", "थ्रिलर ग्रीन-येलो", "cine", "डेविड फिंचर वाला: हल्का पीला-हरा, उदास और रहस्यमय")
def _(c):
    c = sat(c, 0.7)
    c = split(c, sh=(-0.01, 0.025, 0.015), mid=(0.015, 0.02, -0.03), hi=(0.03, 0.03, -0.04))
    return tone_luma(c, scurve(0.9, pivot=0.42, lift=0.02, roll=0.94))


@look("cine_matrix", "मैट्रिक्स ग्रीन", "cine", "हरा डिजिटल लुक, ठंडी त्वचा - साइंस फ़िक्शन")
def _(c):
    c = mix(c, [[0.85, 0.15, 0.0], [0.05, 0.95, 0.0], [0.0, 0.2, 0.8]])
    c = split(c, sh=(-0.02, 0.04, 0.0), hi=(0.0, 0.03, -0.02))
    c = sat(c, 0.8)
    return tone_luma(c, scurve(1.1, roll=0.96))


@look("cine_mexico", "डेज़र्ट येलो", "cine", "गर्म पीली-भूरी धूप वाला, सूखा रेगिस्तानी माहौल")
def _(c):
    c = temp(c, 0.9, -0.2)
    c = split(c, sh=(0.02, 0.01, -0.02), hi=(0.05, 0.035, -0.06))
    c = sat(c, 0.85)
    return tone_luma(c, scurve(0.8, lift=0.02, roll=0.95))


@look("cine_bladerunner", "नियॉन फ्यूचर", "cine", "धुंध भरा नारंगी और गहरा टील - भविष्य का शहर")
def _(c):
    c = hue(c, 210, 50, dh=-25, ds=1.15)
    c = hue(c, 35, 30, dh=-6, ds=1.15)
    c = split(c, sh=(-0.03, 0.04, 0.06), hi=(0.07, 0.025, -0.05))
    c = lift(c, 0.02, (0.1, 0.4, 0.5))
    return tone_luma(c, scurve(1.2, pivot=0.4, roll=0.95))


@look("cine_dune", "ड्यून अंबर", "cine", "रेत जैसा अंबर, हल्के रंग और मुलायम कॉन्ट्रास्ट - बड़ी फ़िल्म")
def _(c):
    c = sat(c, 0.72)
    c = split(c, sh=(0.01, 0.0, -0.01), mid=(0.03, 0.015, -0.03), hi=(0.03, 0.02, -0.02))
    return tone_luma(c, scurve(0.7, pivot=0.45, lift=0.025, roll=0.93))


@look("cine_madmax", "मैड मैक्स", "cine", "ज़बरदस्त नारंगी और गहरा नीला आसमान, तेज़ कॉन्ट्रास्ट")
def _(c):
    o = c
    c = hue(c, 30, 30, dh=-4, ds=1.3)
    c = hue(c, 215, 50, dh=-8, ds=1.25)
    c = hue(c, 110, 45, ds=0.6)
    c = split(c, sh=(-0.01, 0.02, 0.05), hi=(0.04, 0.015, -0.03))
    return protect_skin(tone_luma(c, scurve(1.4, pivot=0.43, roll=0.97)), tone_luma(o, scurve(1.2)), 0.25)


@look("cine_joker", "जोकर", "cine", "हरी-टील परछाइयाँ और गर्म चेहरा - डार्क ड्रामा")
def _(c):
    o = c
    c = split(c, sh=(-0.03, 0.04, 0.025), mid=(0.0, 0.015, 0.0), hi=(0.035, 0.02, -0.03))
    c = sat_luma(c, 0.75, 0.95)
    c = tone_luma(c, scurve(1.1, pivot=0.4, lift=0.01, roll=0.95))
    return protect_skin(c, tone_luma(o, scurve(1.0, pivot=0.4)), 0.35)


@look("cine_pastel", "वेस पेस्टल", "cine", "हल्के पेस्टल रंग, गुलाबी-पीला, मज़ेदार पर सुंदर फ़िल्म")
def _(c):
    c = hue(c, 340, 40, ds=1.1)
    c = hue(c, 55, 30, ds=1.1)
    c = split(c, sh=(0.03, 0.0, 0.02), hi=(0.03, 0.02, -0.01))
    c = lift(c, 0.06, (1, 0.92, 0.9))
    return tone_luma(c, scurve(-0.2, pivot=0.5, roll=0.96))


@look("cine_day_for_night", "दिन में रात", "cine", "दिन के वीडियो को चाँदनी रात जैसा बनाए")
def _(c):
    c = sat(c, 0.45)
    c = mix(c, [[0.7, 0.1, 0.0], [0.05, 0.75, 0.1], [0.05, 0.1, 0.95]])
    c = gamma(c * 0.72, 1.35)
    return split(c, sh=(-0.01, 0.0, 0.04), hi=(-0.02, 0.0, 0.04))


@look("cine_bleach", "ब्लीच बायपास", "cine", "चाँदी जैसा, कम रंग और तीखा कॉन्ट्रास्ट - वॉर फ़िल्म")
def _(c):
    y = luma(c)[..., None]
    c = 0.55 * c + 0.45 * (y * 0 + np.where(y < 0.5, 2 * c * y, 1 - 2 * (1 - c) * (1 - y)))
    c = sat(c, 0.5)
    return tone_luma(c, scurve(1.0, pivot=0.45, roll=0.96))


@look("cine_golden", "गोल्डन आवर", "cine", "शाम की सुनहरी धूप - गर्म और मुलायम")
def _(c):
    c = temp(c, 0.7, 0.1)
    c = split(c, sh=(0.01, -0.005, 0.0), hi=(0.06, 0.03, -0.04))
    c = sat_luma(c, 0.95, 1.1)
    return tone_luma(c, scurve(0.6, lift=0.015, roll=0.96))


@look("cine_space", "स्पेस ड्रामा", "cine", "साफ़, हल्का गर्म, बहुत असली लगने वाला बड़ा पर्दा")
def _(c):
    c = sat(c, 0.85)
    c = split(c, sh=(0.0, 0.005, 0.02), hi=(0.02, 0.012, -0.01))
    return tone_luma(c, scurve(0.65, pivot=0.44, lift=0.02, roll=0.95))


# ---- फ़िल्म स्टॉक (film)
@look("film_2383", "कोडक 2383 प्रिंट", "film", "सिनेमा हॉल की फ़िल्म प्रिंट: गहरे काले, गर्म त्वचा, टील परछाई")
def _(c):
    c = per_channel(c, scurve(1.0, pivot=0.42, roll=0.97))
    c = split(c, sh=(-0.01, 0.02, 0.035), hi=(0.03, 0.01, -0.03))
    c = sat_luma(c, 1.05, 0.85)
    return soft_clip(c)


@look("film_portra", "पोर्ट्रा 400", "film", "पोर्ट्रेट फ़िल्म: मुलायम, सुंदर त्वचा, हल्के गर्म रंग")
def _(c):
    c = hue(c, 28, 25, dh=-1, ds=0.92)
    c = hue(c, 120, 45, dh=-8, ds=0.85)
    c = split(c, sh=(0.0, 0.01, 0.02), hi=(0.025, 0.015, -0.01))
    c = sat(c, 0.92)
    return tone_luma(c, scurve(0.35, pivot=0.45, lift=0.03, roll=0.96))


@look("film_eterna", "फ़ूजी इटर्ना", "film", "सिनेमा फ़िल्म: शांत हरा-नीला, कम रंग, मुलायम")
def _(c):
    c = sat(c, 0.72)
    c = hue(c, 120, 50, dh=12, ds=0.9)
    c = split(c, sh=(-0.01, 0.015, 0.02), hi=(0.0, 0.01, 0.005))
    return tone_luma(c, scurve(0.5, pivot=0.45, lift=0.03, roll=0.94))


@look("film_cinestill", "सिनेस्टिल 800T", "film", "रात की फ़िल्म: ठंडी रोशनी, लाल चमक वाली लाइटें")
def _(c):
    c = temp(c, -0.6)
    c = hue(c, 5, 25, ds=1.2)
    c = split(c, sh=(-0.02, 0.01, 0.05), hi=(0.03, 0.0, -0.01))
    return per_channel(c, scurve(0.8, pivot=0.42, lift=0.02, roll=0.96))


@look("film_kodachrome", "कोडाक्रोम", "film", "पुरानी मैगज़ीन जैसी: गहरा लाल, नीला आसमान, भरपूर रंग")
def _(c):
    c = hue(c, 0, 25, ds=1.2, dv=0.95)
    c = hue(c, 215, 40, dh=-5, ds=1.15, dv=0.92)
    c = hue(c, 60, 25, dh=-6)
    c = split(c, hi=(0.02, 0.01, -0.02))
    return per_channel(c, scurve(1.1, pivot=0.45, roll=0.97))


@look("film_ektachrome", "एक्टाक्रोम", "film", "साफ़ स्लाइड फ़िल्म: ठंडे-साफ़ रंग, गहरा नीला")
def _(c):
    c = split(c, sh=(-0.01, 0.0, 0.03), hi=(0.0, 0.0, 0.01))
    c = sat(c, 1.12)
    return per_channel(c, scurve(1.0, roll=0.98))


@look("film_velvia", "वेल्विया नेचर", "film", "प्रकृति की फ़िल्म: गहरा हरा, नीला आसमान, भरे रंग")
def _(c):
    c = hue(c, 110, 45, ds=1.25, dv=0.95)
    c = hue(c, 210, 45, ds=1.2, dv=0.95)
    c = sat(c, 1.1)
    return per_channel(c, scurve(1.0, pivot=0.45, roll=0.97))


@look("film_400h", "फ़ूजी 400H", "film", "पेस्टल हरा-नीला, हल्का और हवादार - ट्रैवल / शादी")
def _(c):
    c = hue(c, 110, 50, dh=18, ds=0.85)
    c = split(c, sh=(-0.01, 0.02, 0.02), hi=(0.01, 0.015, 0.005))
    c = sat(c, 0.85)
    c = lift(c, 0.04, (0.9, 1, 1))
    return tone_luma(c, scurve(0.2, roll=0.97))


@look("film_agfa", "एग्फ़ा विस्टा", "film", "गर्म लाल-पीली पुरानी फ़ोटो फ़िल्म")
def _(c):
    c = temp(c, 0.5, 0.15)
    c = hue(c, 0, 30, ds=1.15)
    c = split(c, sh=(0.01, 0.0, 0.02), hi=(0.03, 0.02, -0.03))
    return per_channel(c, scurve(0.8, lift=0.02, roll=0.96))


@look("film_polaroid", "पोलरॉइड", "film", "इंस्टेंट फ़ोटो: फीके काले, हल्का हरा-पीला, पुरानी यादें")
def _(c):
    c = sat(c, 0.8)
    c = split(c, sh=(-0.01, 0.02, 0.03), hi=(0.03, 0.03, -0.03))
    c = lift(c, 0.07, (0.95, 1, 0.95))
    return tone_luma(c, scurve(0.4, roll=0.93))


# ---- बॉलीवुड / देसी (desi)
@look("desi_romance", "बॉलीवुड रोमांस", "desi", "गर्म, मुलायम, चमकती त्वचा - रोमांटिक गाना")
def _(c):
    c = temp(c, 0.45, 0.2)
    c = hue(c, 28, 22, ds=0.95, dv=1.04)
    c = split(c, sh=(0.02, 0.0, 0.02), hi=(0.04, 0.02, -0.01))
    c = lift(c, 0.025, (1, 0.9, 0.9))
    return tone_luma(c, scurve(0.4, roll=0.97))


@look("desi_south", "साउथ मसाला", "desi", "साउथ फ़िल्मों वाला: भरपूर रंग, तीखा कॉन्ट्रास्ट, टील परछाई")
def _(c):
    o = c
    c = hue(c, 30, 25, ds=1.15)
    c = hue(c, 200, 50, dh=-10, ds=1.2)
    c = split(c, sh=(-0.01, 0.025, 0.045), hi=(0.04, 0.02, -0.02))
    c = sat(c, 1.1)
    c = tone_luma(c, scurve(1.3, pivot=0.42, roll=0.97))
    return protect_skin(c, tone_luma(o, scurve(1.2, pivot=0.42)), 0.3)


@look("desi_punjabi", "पंजाबी गोल्ड", "desi", "सुनहरा-हरा खेत वाला, खुश और चमकदार")
def _(c):
    c = temp(c, 0.5)
    c = hue(c, 90, 40, dh=-10, ds=1.1)
    c = split(c, hi=(0.05, 0.035, -0.04))
    return tone_luma(sat(c, 1.05), scurve(0.7, roll=0.97))


@look("desi_retro", "90s बॉलीवुड", "desi", "पुरानी VHS फ़िल्म जैसी: फीका, हल्का मैजेंटा, गर्म")
def _(c):
    c = sat(c, 0.82)
    c = split(c, sh=(0.02, -0.01, 0.03), hi=(0.04, 0.02, -0.02))
    c = lift(c, 0.06, (1, 0.85, 0.9))
    return tone_luma(c, scurve(0.2, roll=0.92))


@look("desi_webseries", "वेब सीरीज़", "desi", "OTT शो वाला: गहरा, कम रंग, टील-हरा माहौल")
def _(c):
    o = c
    c = sat(c, 0.7)
    c = split(c, sh=(-0.02, 0.03, 0.035), mid=(-0.005, 0.01, 0.0), hi=(0.02, 0.015, -0.01))
    c = tone_luma(c, scurve(1.0, pivot=0.38, lift=0.01, roll=0.94))
    return protect_skin(c, tone_luma(sat(o, 0.8), scurve(1.0, pivot=0.38)), 0.35)


@look("desi_bhakti", "भक्ति केसरिया", "desi", "मंदिर / भजन: केसरिया-सुनहरी गर्म रोशनी")
def _(c):
    c = temp(c, 0.8, 0.1)
    c = hue(c, 30, 30, dh=-3, ds=1.15)
    c = split(c, sh=(0.02, 0.0, -0.01), hi=(0.05, 0.025, -0.05))
    return tone_luma(c, scurve(0.7, lift=0.01, roll=0.96))


# ---- शादी (wedding)
@look("wed_royal", "रॉयल गोल्ड वेडिंग", "wedding", "शाही शादी: सुनहरा, गर्म और रिच - शेरवानी / लहंगा चमके")
def _(c):
    c = temp(c, 0.45)
    c = hue(c, 0, 25, ds=1.1)
    c = split(c, sh=(0.015, 0.005, -0.01), hi=(0.045, 0.03, -0.03))
    return tone_luma(c, scurve(0.75, pivot=0.43, roll=0.96))


@look("wed_pastel", "पेस्टल वेडिंग", "wedding", "हल्का गुलाबी-क्रीम, उजला और सपने जैसा")
def _(c):
    c = sat(c, 0.85)
    c = split(c, sh=(0.02, 0.0, 0.02), hi=(0.02, 0.01, 0.0))
    c = lift(c, 0.05, (1, 0.93, 0.93))
    return tone_luma(c * 1.03, scurve(0.0, roll=0.97))


@look("wed_ivory", "आइवरी फ़िल्म", "wedding", "क्रीम जैसे सफ़ेद, मुलायम फ़िल्म - क्लासिक शादी फ़िल्म")
def _(c):
    c = hue(c, 120, 45, dh=10, ds=0.8)
    c = sat(c, 0.88)
    c = split(c, sh=(0.0, 0.01, 0.015), hi=(0.03, 0.025, 0.0))
    c = lift(c, 0.035, (1, 0.97, 0.9))
    return tone_luma(c, scurve(0.3, roll=0.95))


@look("wed_sangeet", "संगीत नाइट", "wedding", "रात की पार्टी: गर्म लाइटें, गहरे रंग, चमक")
def _(c):
    c = hue(c, 320, 40, ds=1.15)
    c = split(c, sh=(0.0, 0.0, 0.04), hi=(0.05, 0.025, -0.02))
    return tone_luma(sat(c, 1.05), scurve(1.0, pivot=0.4, roll=0.96))


# ---- मूडी (moody)
@look("mo_teal", "मूडी टील", "moody", "गहरा टील, कम रंग - इमोशनल / सैड रील")
def _(c):
    c = sat(c, 0.68)
    c = split(c, sh=(-0.03, 0.03, 0.04), mid=(-0.01, 0.01, 0.01), hi=(0.01, 0.0, -0.01))
    return tone_luma(c, scurve(0.9, pivot=0.4, lift=0.02, roll=0.92))


@look("mo_forest", "डार्क फ़ॉरेस्ट", "moody", "गहरा हरा-भूरा जंगल, रहस्यमय")
def _(c):
    c = hue(c, 100, 50, dh=-15, ds=0.7, dv=0.85)
    c = split(c, sh=(-0.01, 0.02, 0.0), hi=(0.02, 0.015, -0.02))
    c = sat(c, 0.8)
    return tone_luma(c, scurve(0.9, pivot=0.38, lift=0.015, roll=0.92))


@look("mo_rain", "बारिश नीला", "moody", "बारिश / बादल वाला ठंडा नीला - शांत और उदास")
def _(c):
    c = temp(c, -0.5)
    c = sat(c, 0.7)
    c = split(c, sh=(-0.01, 0.0, 0.03), hi=(-0.01, 0.005, 0.015))
    return tone_luma(c, scurve(0.5, lift=0.03, roll=0.93))


@look("mo_sad", "अकेलापन", "moody", "बहुत कम रंग, ठंडा-ग्रे - दर्द भरी शायरी")
def _(c):
    c = sat(c, 0.4)
    c = split(c, sh=(-0.01, 0.0, 0.025), hi=(0.0, 0.005, 0.01))
    return tone_luma(c, scurve(0.6, pivot=0.42, lift=0.04, roll=0.9))


@look("mo_noir_warm", "वॉर्म नॉयर", "moody", "गहरा काला, गर्म भूरे रंग - माफ़िया / गैंगस्टर")
def _(c):
    c = sat(c, 0.7)
    c = temp(c, 0.55)
    c = split(c, sh=(0.01, 0.0, -0.01), hi=(0.03, 0.02, -0.02))
    return tone_luma(c, scurve(1.5, pivot=0.4, roll=0.95))


# ---- नेचर / ट्रैवल (travel)
@look("tr_vivid", "नेचर विविड", "travel", "हरियाली और आसमान ज़्यादा सुंदर, पर असली")
def _(c):
    c = hue(c, 100, 45, dh=8, ds=1.15)
    c = hue(c, 210, 45, ds=1.12, dv=0.96)
    return tone_luma(sat(c, 1.06), scurve(0.6, roll=0.97))


@look("tr_ocean", "ओशन टील", "travel", "समुद्र और बीच: साफ़ टील पानी, गर्म रेत")
def _(c):
    c = hue(c, 200, 45, dh=-14, ds=1.15)
    c = hue(c, 40, 30, ds=1.05)
    c = split(c, hi=(0.02, 0.015, -0.01))
    return tone_luma(c, scurve(0.6, roll=0.97))


@look("tr_mountain", "माउंटेन क्रिस्प", "travel", "पहाड़ / बर्फ़: ठंडा, साफ़ और तीखा")
def _(c):
    c = temp(c, -0.3)
    c = split(c, sh=(-0.01, 0.0, 0.02))
    c = sat(c, 1.05)
    return tone_luma(c, scurve(0.9, roll=0.98))


@look("tr_autumn", "पतझड़", "travel", "नारंगी-लाल पत्ते, गर्म और रिच")
def _(c):
    c = hue(c, 90, 50, dh=-35, ds=1.1)
    c = hue(c, 25, 30, ds=1.15)
    c = temp(c, 0.35)
    return tone_luma(c, scurve(0.7, roll=0.96))


@look("tr_sunset", "सनसेट ग्लो", "travel", "डूबता सूरज: गुलाबी-नारंगी आसमान")
def _(c):
    c = hue(c, 20, 35, dh=-6, ds=1.2)
    c = split(c, sh=(0.01, -0.005, 0.03), hi=(0.05, 0.02, -0.02))
    return tone_luma(c, scurve(0.7, roll=0.96))


# ---- ब्लैक एंड व्हाइट (bw)
@look("bw_classic", "क्लासिक B&W", "bw", "पुरानी फ़िल्मों जैसा साफ़ ब्लैक एंड व्हाइट")
def _(c):
    return per_channel(bw(c), scurve(0.7, roll=0.98))


@look("bw_noir", "नॉयर हाई कॉन्ट्रास्ट", "bw", "गहरा काला और चमकता सफ़ेद - ड्रामैटिक")
def _(c):
    return per_channel(bw(c, (0.4, 0.5, 0.1)), scurve(1.8, pivot=0.45, roll=0.99))


@look("bw_soft", "सॉफ्ट फ़िल्म B&W", "bw", "मुलायम ग्रे, फीके काले - इमोशनल")
def _(c):
    return per_channel(bw(c), scurve(0.2, lift=0.05, roll=0.92))


@look("bw_sepia", "सेपिया", "bw", "बहुत पुरानी भूरी फ़ोटो जैसा")
def _(c):
    y = bw(c)
    y = per_channel(y, scurve(0.4, lift=0.03, roll=0.94))
    return y * np.array([1.07, 0.95, 0.78]) + np.array([0.03, 0.02, 0.0])


@look("bw_split", "ब्लू-गोल्ड B&W", "bw", "परछाई में नीला, रोशनी में सुनहरा - आर्ट फ़िल्म")
def _(c):
    y = per_channel(bw(c), scurve(0.8, roll=0.97))
    return split(y, sh=(-0.02, 0.0, 0.04), hi=(0.035, 0.02, -0.02))


# ---- नाइट / नियॉन (night)
@look("ni_neon", "नियॉन सिटी", "night", "रात का शहर: मैजेंटा और साइन लाइटें")
def _(c):
    c = hue(c, 300, 50, ds=1.25)
    c = hue(c, 190, 40, ds=1.2)
    c = split(c, sh=(0.0, -0.01, 0.05), hi=(0.03, 0.0, 0.02))
    return tone_luma(c, scurve(1.0, pivot=0.38, roll=0.96))


@look("ni_tungsten", "रात की पीली रोशनी", "night", "स्ट्रीट लाइट वाली रात: नीली परछाई, पीली लाइट")
def _(c):
    c = split(c, sh=(-0.02, 0.0, 0.05), hi=(0.05, 0.03, -0.04))
    return tone_luma(c, scurve(0.9, pivot=0.38, roll=0.96))


@look("ni_cyber", "साइबरपंक", "night", "बैंगनी-साइन, भविष्य का शहर - गेमिंग / टेक")
def _(c):
    c = mix(c, [[0.9, 0.0, 0.15], [0.0, 0.85, 0.15], [0.1, 0.1, 0.9]])
    c = split(c, sh=(0.02, -0.02, 0.06), hi=(-0.02, 0.03, 0.03))
    c = sat(c, 1.15)
    return tone_luma(c, scurve(1.0, pivot=0.4, roll=0.96))


# ---- लॉग से नॉर्मल (log)
LOOKS_LOG = [
    ("log_slog3", "S-Log3 से नॉर्मल", "Sony कैमरे का S-Log3 / S-Gamut3.Cine वीडियो सही रंग में (Rec.709)", log_to_709(slog3, SGAMUT3CINE_709)),
    ("log_logc3", "ARRI LogC से नॉर्मल", "ARRI LogC3 (EI 800) वीडियो सही रंग में (Rec.709)", log_to_709(logc3, AWG3_709)),
    ("log_vlog", "V-Log से नॉर्मल", "Panasonic / DJI V-Log वीडियो सही रंग में (Rec.709)", log_to_709(vlog, VGAMUT_709)),
]
for _id, _name, _desc, _fn in LOOKS_LOG:
    LOOKS.append(dict(id=_id, name=_name, cat="log", desc=_desc, fn=_fn))


@look("log_flat", "फ़्लैट से नॉर्मल", "log", "फ़ोन का फ़्लैट / प्रो-वीडियो प्रोफ़ाइल: रंग और कॉन्ट्रास्ट वापस")
def _(c):
    c = per_channel(c, curve([(0, 0), (0.1, 0.04), (0.45, 0.45), (0.8, 0.88), (1, 1)]))
    return sat(c, 1.3)


CATEGORIES = [
    ("cine", "सिनेमैटिक"), ("film", "फ़िल्म स्टॉक"), ("desi", "बॉलीवुड / देसी"), ("wedding", "शादी"),
    ("moody", "मूडी / सैड"), ("travel", "नेचर / ट्रैवल"), ("bw", "ब्लैक एंड व्हाइट"), ("night", "नाइट / नियॉन"),
    ("log", "लॉग से नॉर्मल"),
]


# ------------------------------------------------------------------ writing
def grid(n):
    v = np.linspace(0, 1, n)
    # strip layout: y = g, x = b*n + r  ->  array [g, b, r]
    g, b, r = np.meshgrid(v, v, v, indexing="ij")
    return np.stack([r, g, b], -1)


def bake(fn, n):
    c = grid(n)
    out = np.clip(np.nan_to_num(fn(c.copy())), 0, 1)
    return out


def to_strip(arr):
    n = arr.shape[0]
    return Image.fromarray((arr.reshape(n, n * n, 3) * 255 + 0.5).astype(np.uint8), "RGB")


def to_cube(arr, title):
    n = arr.shape[0]
    lines = [f'TITLE "{title}"', f"LUT_3D_SIZE {n}", "DOMAIN_MIN 0.0 0.0 0.0", "DOMAIN_MAX 1.0 1.0 1.0"]
    # .cube order: r fastest, then g, then b
    for b in range(n):
        for g in range(n):
            for r in range(n):
                v = arr[g, b, r]
                lines.append(f"{v[0]:.5f} {v[1]:.5f} {v[2]:.5f}")
    return "\n".join(lines) + "\n"


def main():
    os.makedirs(os.path.join(HERE, "files"), exist_ok=True)
    os.makedirs(os.path.join(HERE, "preview"), exist_ok=True)
    out = []
    for L in LOOKS:
        full = bake(L["fn"], N)
        small = bake(L["fn"], NP)
        fp = os.path.join(HERE, "files", L["id"] + ".png")
        to_strip(full).save(fp, optimize=True)
        to_strip(small).save(os.path.join(HERE, "preview", L["id"] + ".png"), optimize=True)
        data = open(fp, "rb").read()
        out.append(dict(id=L["id"], name=L["name"], cat=L["cat"], desc=L["desc"], n=N,
                        size=len(data), sha=hashlib.sha1(data).hexdigest()[:12]))
    cat = dict(version=1, categories=[dict(id=i, name=n) for i, n in CATEGORIES], luts=out)
    s = json.dumps(cat, ensure_ascii=False, indent=1)
    open(os.path.join(HERE, "catalog.json"), "w").write(s)
    app_assets = os.path.join(HERE, "..", "app", "src", "main", "assets", "luts_catalog.json")
    open(app_assets, "w").write(s)
    print(len(out), "LUTs,", sum(o["size"] for o in out) // 1024, "KB total")


if __name__ == "__main__":
    main()
