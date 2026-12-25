#!/usr/bin/env python3
"""
Cinematic animated backgrounds for logo intros (copyright-free, made from code).

Each clip renders at 1280x720, is upscaled to 1920x1080 H.264 and loops seamlessly:
every motion repeats exactly after the clip length T. Outputs go to backgrounds/videos/
(<id>.mp4) and backgrounds/preview/<id>.jpg.

    python3 backgrounds/make_intro_videos.py            # all
    python3 backgrounds/make_intro_videos.py gold_dust  # one
"""
import math
import os
import subprocess
import sys

import numpy as np
from PIL import Image

W, H = 1280, 720
FPS = 30
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)))
rng = np.random.default_rng(7)

YY, XX = np.mgrid[0:H, 0:W].astype(np.float32)
CX, CY = W / 2, H / 2
R = np.sqrt((XX - CX) ** 2 + (YY - CY) ** 2) / math.hypot(CX, CY)  # 0 centre .. 1 corner
VIGNETTE = np.clip(1.15 - R ** 1.6 * 0.95, 0, 1)[..., None]


# ------------------------------------------------------------------ helpers
def tile_noise(h, w, sigma, seed):
    """Smooth periodic noise in 0..1 (gaussian blur in the frequency domain wraps around)."""
    r = np.random.default_rng(seed).standard_normal((h, w)).astype(np.float32)
    fy = np.fft.fftfreq(h)[:, None]; fx = np.fft.fftfreq(w)[None, :]
    g = np.exp(-2 * (math.pi * sigma) ** 2 * (fx ** 2 + fy ** 2))
    n = np.real(np.fft.ifft2(np.fft.fft2(r) * g)).astype(np.float32)
    n = (n - n.mean()) / (n.std() + 1e-6)
    return np.clip(n * 0.25 + 0.5, 0, 1)


class Fbm:
    """Multi-octave periodic noise; each octave scrolls by whole tiles per loop (seamless)."""

    def __init__(self, sigmas, seed, weights=None):
        self.o = [tile_noise(H, W, sg, seed + i) for i, sg in enumerate(sigmas)]
        self.w = weights or [0.5 ** i for i in range(len(sigmas))]

    def at(self, u, dirs):
        acc = 0.0
        for o, w, (kx, ky) in zip(self.o, self.w, dirs):
            acc = acc + roll_sample(o, W * kx * u, H * ky * u) * w
        acc = acc / sum(self.w)
        return np.clip((acc - 0.5) * (1.0 + 0.35 * len(self.o)) + 0.5, 0, 1)


def roll_sample(tile, dx, dy):
    """Tile shifted by (dx, dy) pixels (wraps), resized to the frame if needed."""
    t = np.roll(tile, (int(round(dy)), int(round(dx))), axis=(0, 1))
    return t


def sprite(radius, hard=0.0):
    s = int(radius * 3) + 2
    y, x = np.mgrid[-s:s + 1, -s:s + 1].astype(np.float32)
    d = np.sqrt(x * x + y * y) / max(radius, 0.5)
    if hard > 0:  # bokeh disc with soft edge + brighter rim
        disc = np.clip((1 - d) * (6 * hard + 1), 0, 1)
        rim = np.exp(-((d - 0.92) ** 2) / 0.004) * 0.35
        a = disc * 0.75 + rim * disc
    else:
        a = np.exp(-d * d * 2.2)
    return a.astype(np.float32)


SPRITES = {}


def splat(img, x, y, radius, color, amount=1.0, hard=0.0):
    key = (round(radius * 2) / 2, hard)
    if key not in SPRITES:
        SPRITES[key] = sprite(key[0], hard)
    sp = SPRITES[key]
    s = sp.shape[0] // 2
    xi, yi = int(x), int(y)
    x0, y0, x1, y1 = xi - s, yi - s, xi + s + 1, yi + s + 1
    if x1 <= 0 or y1 <= 0 or x0 >= W or y0 >= H:
        return
    sx0, sy0 = max(0, -x0), max(0, -y0)
    sx1, sy1 = sp.shape[1] - max(0, x1 - W), sp.shape[0] - max(0, y1 - H)
    a = sp[sy0:sy1, sx0:sx1, None] * amount
    img[max(0, y0):min(H, y1), max(0, x0):min(W, x1)] += a * np.asarray(color, np.float32)


def tonemap(img, exposure=1.0):
    x = img * exposure
    return 1 - np.exp(-x)  # filmic-ish soft shoulder


GRAIN = np.random.default_rng(99).standard_normal((H, W, 1)).astype(np.float32)
DITHER = np.random.default_rng(98).uniform(-0.5, 0.5, (H, W, 1)).astype(np.float32)


def grain(img, k=0.018):
    # static film grain + dither: no banding, but still compresses well (changing noise would bloat the file)
    return img + GRAIN * (k * 0.5)


def glow(img, strength=0.6, size=8):
    small = Image.fromarray(np.clip(img * 255, 0, 255).astype(np.uint8)).resize((W // size, H // size), Image.BILINEAR)
    from PIL import ImageFilter
    small = small.filter(ImageFilter.GaussianBlur(3)).resize((W, H), Image.BILINEAR)
    return img + np.asarray(small, np.float32) / 255 * strength


def col(hexs):
    hexs = hexs.lstrip("#")
    return np.array([int(hexs[i:i + 2], 16) / 255 for i in (0, 2, 4)], np.float32)


class Particles:
    """Particles drifting on closed paths so the clip loops after T seconds."""

    def __init__(self, n, T, seed, speed=(0.3, 1.0), size=(1, 4), depth=True):
        r = np.random.default_rng(seed)
        self.n, self.T = n, T
        self.x0 = r.uniform(0, W, n); self.y0 = r.uniform(0, H, n)
        self.z = r.uniform(0.15, 1.0, n) if depth else np.ones(n)
        self.kx = r.integers(-1, 2, n)  # whole screen widths travelled per loop
        self.ky = -r.integers(1, 3, n) if speed[0] >= 0 else r.integers(1, 3, n)
        self.wob = r.uniform(5, 40, n); self.ph = r.uniform(0, 2 * math.pi, n); self.wf = r.integers(1, 4, n)
        self.size = r.uniform(size[0], size[1], n)
        self.tw = r.uniform(0, 2 * math.pi, n); self.twf = r.integers(1, 6, n)

    def pos(self, t):
        u = t / self.T
        x = (self.x0 + self.kx * W * u + self.wob * np.sin(2 * math.pi * self.wf * u + self.ph)) % W
        y = (self.y0 + self.ky * H * u * self.z) % H
        tw = 0.6 + 0.4 * np.sin(2 * math.pi * self.twf * u + self.tw)
        return x, y, tw


def periodic(u, k=1, ph=0.0):
    return math.sin(2 * math.pi * (k * u) + ph)


# ------------------------------------------------------------------ scenes (return float RGB HxWx3)
def gold_dust(t, T, st):
    if not st:
        st["p"] = Particles(420, T, 1, size=(0.6, 3.2))
        st["b"] = Particles(26, T, 2, size=(14, 46))
        st["n"] = tile_noise(H, W, 60, 3)
    u = t / T
    img = np.zeros((H, W, 3), np.float32)
    base = col("#160d04") * (1 - R[..., None] * 0.8) + col("#2a1606") * np.clip(1 - R[..., None] * 2.2, 0, 1)
    img += base + roll_sample(st["n"], W * u, 0)[..., None] * col("#3d2408") * 0.35
    x, y, tw = st["b"].pos(t)
    for i in range(st["b"].n):
        splat(img, x[i], y[i], st["b"].size[i], col("#ffb347"), 0.10 * tw[i], hard=0.6)
    x, y, tw = st["p"].pos(t)
    for i in range(st["p"].n):
        z = st["p"].z[i]
        splat(img, x[i], y[i], st["p"].size[i] * (0.5 + z), col("#ffd27a"), 2.2 * tw[i] * z)
    img += np.exp(-R * R * 5)[..., None] * col("#ff9a2e") * (0.16 + 0.04 * periodic(u, 2))
    return glow(tonemap(img, 1.25), 0.5) * VIGNETTE


def anamorphic_flares(t, T, st):
    if not st:
        st["p"] = Particles(140, T, 4, size=(0.6, 2.0))
    u = t / T
    img = np.zeros((H, W, 3), np.float32) + col("#02040c")
    for k, (yy, ph, c, sp) in enumerate([(0.42, 0.0, "#2f8bff", 1), (0.58, 1.7, "#55c8ff", -1), (0.5, 3.1, "#ffffff", 2), (0.33, 4.2, "#2a5cff", -2)]):
        cx = (0.5 + 0.55 * math.sin(2 * math.pi * sp * u + ph)) * W
        cy = yy * H + 18 * math.sin(2 * math.pi * u * 2 + ph)
        dy = (YY - cy) / H; dx = (XX - cx) / W
        streak = np.exp(-(dy * dy) / 0.00012) * np.exp(-np.abs(dx) * 1.2) + np.exp(-(dy * dy) / 0.003) * np.exp(-np.abs(dx) * 3) * 0.25
        core = np.exp(-(dx * dx * 4 + dy * dy * 9) / 0.0016)
        img += (streak * 1.6 + core * 2.4)[..., None] * col(c)
        for j, f in enumerate((-0.6, -0.25, 0.35)):  # ghosts
            gx, gy = CX + (CX - cx) * f, CY + (CY - cy) * f
            splat(img, gx, gy, 22 + j * 14, col(c) * 0.5, 0.18, hard=0.7)
    x, y, tw = st["p"].pos(t)
    for i in range(st["p"].n):
        splat(img, x[i], y[i], st["p"].size[i], col("#9fd4ff"), 1.4 * tw[i] * st["p"].z[i])
    return glow(tonemap(img, 1.1), 0.9) * VIGNETTE


def smoke(t, T, st, tint="#7fa8b8", base="#030506", seed=5):
    if not st:
        st["f"] = Fbm([140, 60, 24, 9], seed, [1.0, 0.6, 0.3, 0.15])
    u = t / T
    n = st["f"].at(u, [(1, 0), (-1, -1), (1, -2), (-2, -3)])
    d = np.clip(n - 0.45, 0, 1) * 2.2
    d = d ** 1.6 * (0.55 + 0.45 * np.clip(1 - np.abs(YY / H - 0.55) * 1.6, 0, 1))
    img = col(base) + d[..., None] * col(tint)
    img += np.exp(-((XX - CX) ** 2 / (W * 0.5) ** 2 + (YY - CY * 0.9) ** 2 / (H * 0.45) ** 2))[..., None] * col(tint) * 0.18
    return grain(tonemap(img, 1.4) * VIGNETTE, 0.02)


def bokeh_city(t, T, st):
    if not st:
        st["b"] = Particles(70, T, 8, size=(18, 70))
        r = np.random.default_rng(9)
        pal = [col(c) for c in ("#ff8a3d", "#ffcf6b", "#ff4f6d", "#4fa3ff", "#ffe3b0", "#b46bff")]
        st["c"] = [pal[i] for i in r.integers(0, len(pal), 70)]
    u = t / T
    img = np.zeros((H, W, 3), np.float32) + col("#05040a")
    img += np.clip(1 - YY / H, 0, 1)[..., None] * col("#120a1c") * 0.6
    x, y, tw = st["b"].pos(t)
    for i in range(st["b"].n):
        z = st["b"].z[i]
        xx = (st["b"].x0[i] + st["b"].kx[i] * W * u * 0 + (1 if i % 2 else -1) * W * u) % W
        yy = st["b"].y0[i] * 0.85 + 30 * math.sin(2 * math.pi * u + i)
        splat(img, xx, yy, st["b"].size[i] * (0.5 + z), st["c"][i], 0.22 * tw[i], hard=0.5 + 0.4 * z)
    return grain(glow(tonemap(img, 1.3), 0.4) * VIGNETTE, 0.012)


def nebula(t, T, st):
    if not st:
        st["f1"] = Fbm([160, 70, 28, 10, 4], 11, [1, 0.6, 0.35, 0.2, 0.1]); st["f2"] = Fbm([90, 30, 10], 17, [1, 0.5, 0.25])
        st["n3"] = tile_noise(H, W, 180, 13)
        st["s"] = Particles(900, T, 14, size=(0.4, 1.6))
    u = t / T
    n1 = st["f1"].at(u, [(1, 0), (-1, 0), (1, 1), (-2, 1), (2, -1)]); n2 = st["f2"].at(u, [(-1, 0), (1, 1), (-1, 2)]); n3 = roll_sample(st["n3"], 0, H * u)
    gas = np.clip(n1 - 0.42, 0, 1) * 2.4 * (0.4 + n2)
    img = col("#010108") + (gas ** 1.4)[..., None] * col("#6a2bd9") * 0.8 + (np.clip(n3 - 0.45, 0, 1) * 3)[..., None] * col("#1f7bff") * 0.5
    img += (np.clip(n2 - 0.6, 0, 1) * 4)[..., None] * col("#ff5fa8") * 0.35 * gas[..., None]
    x, y, tw = st["s"].pos(t)
    for i in range(0, st["s"].n):
        splat(img, st["s"].x0[i], st["s"].y0[i], st["s"].size[i], col("#ffffff"), 1.8 * tw[i] * st["s"].z[i])
    return glow(tonemap(img, 1.2), 0.45) * VIGNETTE


def god_rays(t, T, st):
    if not st:
        st["n"] = tile_noise(H, W, 50, 21)
        st["p"] = Particles(220, T, 22, size=(0.5, 2.2))
    u = t / T
    ox, oy = W * 0.5, -H * 0.15
    ang = np.arctan2(YY - oy, XX - ox)
    dist = np.sqrt((XX - ox) ** 2 + (YY - oy) ** 2) / H
    rays = 0.0
    for k, (f, sp, a) in enumerate([(11, 1, 0.45), (19, -1, 0.3), (31, 2, 0.2), (53, -2, 0.12)]):
        rays = rays + a * (0.5 + 0.5 * np.sin(ang * f + 2 * math.pi * sp * u + k))
    beam = np.exp(-((XX - ox) / (W * 0.55)) ** 2)  # light mostly in the middle
    rays = (rays / 1.07) ** 3.0 * np.exp(-dist * 1.5) * beam
    haze = roll_sample(st["n"], W * u, -H * u)
    img = col("#040507") + (rays * (0.35 + 0.9 * haze))[..., None] * col("#ffdca0") * 1.1
    img += np.exp(-dist * 2.2)[..., None] * col("#ffcf8a") * 0.25 * beam[..., None]
    x, y, tw = st["p"].pos(t)
    for i in range(st["p"].n):
        splat(img, x[i], y[i], st["p"].size[i], col("#fff1cf"), 1.2 * tw[i] * st["p"].z[i])
    return grain(tonemap(img, 1.2) * VIGNETTE, 0.015)


def embers(t, T, st):
    if not st:
        st["p"] = Particles(300, T, 31, size=(0.8, 3.5))
        st["f"] = Fbm([90, 35, 12], 32, [1, 0.5, 0.25])
    u = t / T
    smoke_l = st["f"].at(u, [(1, -2), (-1, -3), (1, -4)])
    img = col("#070201") + (np.clip(YY / H - 0.35, 0, 1) ** 2)[..., None] * col("#ff4a0a") * 0.9
    img += (np.clip(smoke_l - 0.5, 0, 1) * 2)[..., None] * col("#5a1a06") * 0.6
    x, y, tw = st["p"].pos(t)
    for i in range(st["p"].n):
        z = st["p"].z[i]
        heat = col("#ffb24a") if z > 0.6 else col("#ff5a14")
        splat(img, x[i], y[i], st["p"].size[i] * (0.5 + z), heat, 3.0 * tw[i] * z)
    return glow(grain(tonemap(img, 1.3), 0.02), 0.6) * VIGNETTE


def metal_sweep(t, T, st):
    if not st:
        r = np.random.default_rng(41)
        brushed = np.repeat(r.standard_normal((H, 1)).astype(np.float32), W, axis=1)
        from scipy.ndimage import gaussian_filter
        brushed = gaussian_filter(brushed + r.standard_normal((H, W)).astype(np.float32) * 0.3, (0.6, 30))
        st["m"] = (brushed - brushed.mean()) / brushed.std() * 0.04
    u = t / T
    sweep_x = (-0.4 + 1.8 * (u % 0.5) * 2) * W
    d = (XX - sweep_x + (YY - CY) * 0.45) / W
    shine = np.exp(-d * d / 0.004) * 1.2 + np.exp(-d * d / 0.05) * 0.25
    base = 0.10 + 0.08 * (1 - R) + st["m"]
    img = base[..., None] * col("#c9d3dc") + shine[..., None] * col("#f3f7ff") * (0.55 + 0.45 * (1 - R[..., None]))
    img += np.exp(-R * R * 6)[..., None] * col("#3c5a7a") * 0.3
    return grain(tonemap(img, 1.4) * VIGNETTE, 0.01)


def converge(t, T, st):
    if not st:
        r = np.random.default_rng(51)
        n = 700
        st["a"] = r.uniform(0, 2 * math.pi, n); st["r0"] = r.uniform(0.05, 1.0, n); st["sz"] = r.uniform(0.5, 2.6, n)
        st["sp"] = r.integers(1, 3, n); st["c"] = r.integers(0, 2, n)
    u = t / T
    img = np.zeros((H, W, 3), np.float32) + col("#020308")
    pulse = 0.5 + 0.5 * periodic(u, 2)
    for i in range(len(st["a"])):
        f = (st["r0"][i] - u * st["sp"][i]) % 1.0  # moves inward, wraps to the edge
        rad = f ** 1.3 * W * 0.65
        a = st["a"][i] + 2 * math.pi * u + f * 2.5
        x, y = CX + math.cos(a) * rad, CY + math.sin(a) * rad * 0.62
        c = col("#7ad7ff") if st["c"][i] else col("#ffd37a")
        splat(img, x, y, st["sz"][i] * (0.5 + f), c, 1.6 * min(1, f * 6) * (1 - f * 0.4))
    img += np.exp(-R * R * 40)[..., None] * col("#cdefff") * (0.5 + 0.4 * pulse)
    img += np.exp(-R * R * 7)[..., None] * col("#1f5d9e") * 0.35
    return glow(tonemap(img, 1.2), 0.6) * VIGNETTE


def plexus(t, T, st):
    if not st:
        st["p"] = Particles(90, T, 61, size=(1.5, 2.5))
    x, y, tw = st["p"].pos(t)
    img = np.zeros((H, W, 3), np.float32) + col("#03060d")
    img += np.exp(-R * R * 3)[..., None] * col("#0b2440") * 0.6
    from PIL import ImageDraw
    lines = Image.new("L", (W, H), 0); dr = ImageDraw.Draw(lines)
    pts = np.stack([x, y], 1)
    for i in range(len(pts)):
        d = np.hypot(pts[:, 0] - pts[i, 0], pts[:, 1] - pts[i, 1])
        for j in np.where((d < 170) & (np.arange(len(pts)) > i))[0]:
            a = int(255 * (1 - d[j] / 170) * min(st["p"].z[i], st["p"].z[j]))
            if a > 4:
                dr.line([tuple(pts[i]), tuple(pts[j])], fill=a, width=2)
    img += (np.asarray(lines, np.float32) / 255)[..., None] * col("#4fb6ff") * 1.2
    for i in range(len(pts)):
        splat(img, x[i], y[i], st["p"].size[i] * (0.6 + st["p"].z[i]), col("#9fe0ff"), 2.5 * st["p"].z[i])
    return glow(tonemap(img, 1.3), 0.5) * VIGNETTE


def snow_night(t, T, st):
    if not st:
        st["p"] = Particles(500, T, 71, size=(0.6, 5.0))
        st["p"].ky = np.abs(st["p"].ky)  # falling
    u = t / T
    img = np.zeros((H, W, 3), np.float32) + col("#040812")
    img += np.clip(1 - YY / H * 1.2, 0, 1)[..., None] * col("#0f2648") * 0.7
    img += np.exp(-((XX - W * 0.7) ** 2 + (YY - H * 0.25) ** 2) / (W * 0.25) ** 2)[..., None] * col("#5b8fd6") * 0.25
    x, y, tw = st["p"].pos(t)
    for i in range(st["p"].n):
        z = st["p"].z[i]
        splat(img, x[i], y[i], st["p"].size[i] * (0.3 + z * 1.2), col("#e6f0ff"), (0.6 + 1.2 * z) * (0.8 + 0.2 * tw[i]), hard=0.5 if z > 0.85 else 0.0)
    return grain(glow(tonemap(img, 1.2), 0.35) * VIGNETTE, 0.012)


def silk_waves(t, T, st, c1="#ffcf7a", c2="#ff7a3a", base="#0a0503"):
    u = t / T
    img = np.zeros((H, W, 3), np.float32) + col(base)
    xs = XX / W
    for k in range(7):
        ph = 2 * math.pi * u * (1 if k % 2 else -1) + k * 0.9
        yc = H * (0.5 + 0.18 * np.sin(xs * (2.2 + k * 0.25) * math.pi + ph) + 0.05 * np.sin(xs * 7 + ph * 2) + (k - 3) * 0.025)
        d = (YY - yc) / H
        line = np.exp(-d * d / (0.00002 + 0.00002 * k)) * 0.9 + np.exp(-d * d / 0.003) * 0.08
        c = col(c1) * (1 - k / 7) + col(c2) * (k / 7)
        img += line[..., None] * c * (0.7 + 0.3 * math.sin(ph))
    return glow(tonemap(img, 1.2), 0.55) * VIGNETTE


def starfield(t, T, st):
    if not st:
        r = np.random.default_rng(81)
        n = 900
        st["a"] = r.uniform(0, 2 * math.pi, n); st["d0"] = r.uniform(0, 1, n); st["sz"] = r.uniform(0.4, 1.8, n); st["sp"] = r.integers(1, 3, n)
        st["n"] = tile_noise(H, W, 120, 82)
    u = t / T
    neb = roll_sample(st["n"], W * u, 0)
    img = col("#010206") + (np.clip(neb - 0.5, 0, 1) * 2)[..., None] * col("#1a2c66") * 0.6
    for i in range(len(st["a"])):
        f = (st["d0"][i] + u * st["sp"][i]) % 1.0  # flies toward the camera
        rad = (f ** 2.2) * W * 0.75
        x, y = CX + math.cos(st["a"][i]) * rad, CY + math.sin(st["a"][i]) * rad
        splat(img, x, y, st["sz"][i] * (0.3 + f * 2.2), col("#e8efff"), min(1, f * 3) * 2.5)
    return glow(tonemap(img, 1.2), 0.4) * VIGNETTE


SCENES = [
    # id, name (Hindi), seconds, function
    ("intro_gold_dust", "गोल्डन डस्ट", 15, gold_dust),
    ("intro_blue_flares", "ब्लू लेंस फ्लेयर", 12, anamorphic_flares),
    ("intro_dark_smoke", "डार्क स्मोक", 16, smoke),
    ("intro_red_smoke", "रेड स्मोक", 14, lambda t, T, s: smoke(t, T, s, tint="#c0301e", base="#060101", seed=15)),
    ("intro_city_bokeh", "सिटी बोकेह", 15, bokeh_city),
    ("intro_nebula", "स्पेस नेबुला", 20, nebula),
    ("intro_god_rays", "रोशनी की किरणें", 15, god_rays),
    ("intro_fire_embers", "आग की चिंगारियाँ", 12, embers),
    ("intro_metal_shine", "मेटल शाइन", 10, metal_sweep),
    ("intro_energy_core", "एनर्जी कोर", 12, converge),
    ("intro_plexus", "टेक नेटवर्क", 15, plexus),
    ("intro_snow_night", "बर्फ़ीली रात", 15, snow_night),
    ("intro_gold_silk", "गोल्डन सिल्क", 12, silk_waves),
    ("intro_blue_silk", "ब्लू सिल्क", 12, lambda t, T, s: silk_waves(t, T, s, c1="#7ad7ff", c2="#3a5cff", base="#02040a")),
    ("intro_warp_stars", "स्टार वार्प", 12, starfield),
]


def render(sid, secs, fn, preview_only=False):
    vdir = os.path.join(OUT, "videos"); pdir = os.path.join(OUT, "preview")
    os.makedirs(vdir, exist_ok=True); os.makedirs(pdir, exist_ok=True)
    st = {}
    n = secs * FPS
    if preview_only:
        f = fn(secs * 0.37, secs, st)
        Image.fromarray(np.clip(f * 255, 0, 255).astype(np.uint8)).save(f"/tmp/prev_{sid}.jpg", quality=90)
        return
    out = os.path.join(vdir, sid + ".mp4")
    p = subprocess.Popen([
        "ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-",
        "-vf", "scale=1920:1080:flags=lanczos,format=yuv420p", "-c:v", "libx264", "-preset", "slow", "-crf", "22", "-maxrate", "5M", "-bufsize", "10M",
        "-profile:v", "high", "-movflags", "+faststart", "-an", out,
    ], stdin=subprocess.PIPE)
    for i in range(n):
        f = fn(i / FPS, secs, st)
        fr = np.clip(f * 255 + DITHER, 0, 255).astype(np.uint8)  # static dither: no banding
        p.stdin.write(fr.tobytes())
        if i == int(n * 0.37):
            Image.fromarray(fr).resize((320, 180), Image.LANCZOS).save(os.path.join(pdir, sid + ".jpg"), quality=86)
    p.stdin.close(); p.wait()
    print(sid, os.path.getsize(out) // 1024, "KB", flush=True)


if __name__ == "__main__":
    want = [a for a in sys.argv[1:] if not a.startswith("-")]
    prev = "--preview" in sys.argv
    skip = "--missing" in sys.argv
    for sid, name, secs, fn in SCENES:
        if skip and os.path.exists(os.path.join(OUT, "videos", sid + ".mp4")):
            continue
        if not want or sid in want:
            render(sid, secs, fn, prev)
