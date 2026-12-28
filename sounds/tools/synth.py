"""
DK original sound effects - every sound here is generated from math (oscillators, filtered noise,
physical models). Nothing is sampled or copied from anyone, so all of them are free to use anywhere
(CC0 / public domain, made for DK).

    python3 sounds/tools/synth.py OUTDIR      -> OUTDIR/<id>.wav  + OUTDIR/synth.json

Each entry: id, name, category. Every id makes a different sound (no two are the same).
"""
import json, os, sys
import numpy as np
from scipy import signal

SR = 44100
rng = np.random.default_rng(7)


# ------------------------------------------------------------------ building blocks
def t_(d): return np.arange(int(d * SR)) / SR
def noise(d, seed=None):
    r = np.random.default_rng(seed) if seed is not None else rng
    return r.uniform(-1, 1, int(d * SR))
def env_ad(d, a=0.005, decay=0.2, curve=1.0):
    t = t_(d); e = np.where(t < a, t / max(a, 1e-6), np.exp(-(t - a) / decay))
    return e ** curve
def env_lin(d, pts):
    """pts: [(time, level), ...]"""
    t = t_(d); xs = [p[0] for p in pts]; ys = [p[1] for p in pts]
    return np.interp(t, xs, ys)
def fade(x, i=0.003, o=0.01):
    n = len(x); a = min(int(i * SR), n // 2); b = min(int(o * SR), n // 2)
    if a: x[:a] *= np.linspace(0, 1, a)
    if b: x[-b:] *= np.linspace(1, 0, b)
    return x
def osc(freq, d, kind="sine", phase=0.0):
    """freq: number or array (Hz per sample)."""
    n = int(d * SR)
    f = np.full(n, float(freq)) if np.isscalar(freq) else np.asarray(freq)[:n]
    ph = 2 * np.pi * np.cumsum(f) / SR + phase
    if kind == "sine": return np.sin(ph)
    if kind == "square": return np.sign(np.sin(ph))
    if kind == "saw": return 2 * ((ph / (2 * np.pi)) % 1) - 1
    if kind == "tri": return 2 * np.abs(2 * ((ph / (2 * np.pi)) % 1) - 1) - 1
    if kind == "pulse25": return np.where((ph / (2 * np.pi)) % 1 < 0.25, 1.0, -1.0)
    raise ValueError(kind)
def sweep(f0, f1, d, curve="exp"):
    t = np.linspace(0, 1, int(d * SR))
    if curve == "exp": return f0 * (f1 / f0) ** t
    if curve == "lin": return f0 + (f1 - f0) * t
    if curve == "sq": return f0 + (f1 - f0) * t * t
    return f0 + (f1 - f0) * np.sqrt(t)
def bp(x, lo, hi, order=2):
    lo = max(lo, 20); hi = min(hi, SR / 2 - 100)
    b, a = signal.butter(order, [lo, hi], btype="band", fs=SR); return signal.lfilter(b, a, x)
def lp(x, fc, order=2):
    b, a = signal.butter(order, min(fc, SR / 2 - 100), btype="low", fs=SR); return signal.lfilter(b, a, x)
def hp(x, fc, order=2):
    b, a = signal.butter(order, max(fc, 20), btype="high", fs=SR); return signal.lfilter(b, a, x)
def svf_sweep(x, fc, q=0.6):
    """state-variable band-pass with a moving centre frequency (array)."""
    y = np.zeros_like(x); low = band = 0.0
    fc = np.asarray(fc) if not np.isscalar(fc) else np.full(len(x), fc)
    for i in range(len(x)):
        f = 2 * np.sin(np.pi * min(fc[i], 18000) / SR)
        high = x[i] - low - q * band
        band += f * high; low += f * band
        y[i] = band
    return y
def reverb(x, size=1.2, mix=0.3, bright=6000, seed=3):
    ir = noise(size, seed) * np.exp(-t_(size) * (6.0 / size)); ir = lp(ir, bright)
    w = signal.fftconvolve(x, ir)[: len(x) + len(ir)]
    w /= (np.max(np.abs(w)) + 1e-9)
    y = np.zeros(len(w)); y[: len(x)] = x * (1 - mix) / (np.max(np.abs(x)) + 1e-9)
    return y + w * mix
def pad(x, d):
    n = int(d * SR); return np.concatenate([x, np.zeros(max(0, n - len(x)))])[: max(n, len(x))]
def at(dur, *parts):
    """mix parts [(start_s, array), ...] into a buffer of dur seconds."""
    out = np.zeros(int(dur * SR))
    for s, a in parts:
        i = int(s * SR); j = min(len(out), i + len(a)); out[i:j] += a[: j - i]
    return out
def M(*xs):
    """sum of arrays of different lengths (zero padded)."""
    n = max(len(x) for x in xs); o = np.zeros(n)
    for x in xs: o[: len(x)] += x
    return o
def dist(x, k=3.0): return np.tanh(k * x) / np.tanh(k)
def pluck(freq, d, damp=0.996, seed=1, bright=1.0):
    """Karplus-Strong string."""
    n = int(d * SR); p = max(2, int(SR / freq))
    buf = np.random.default_rng(seed).uniform(-1, 1, p)
    if bright < 1: buf = lp(buf, 200 + 8000 * bright)
    y = np.zeros(n)
    for i in range(n):
        y[i] = buf[i % p]
        buf[i % p] = damp * 0.5 * (buf[i % p] + buf[(i + 1) % p])
    return y
def bell(freq, d, decay=1.2, partials=((1, 1), (2.76, .5), (5.4, .25), (8.93, .12))):
    t = t_(d); y = np.zeros(len(t))
    for r, a in partials: y += a * np.sin(2 * np.pi * freq * r * t) * np.exp(-t * (1 + r) / decay)
    return y * env_ad(d, 0.001, 10)
def fm(fc, fmod, index, d, ienv=None):
    t = t_(d); ie = index * (ienv if ienv is not None else 1)
    return np.sin(2 * np.pi * fc * t + ie * np.sin(2 * np.pi * fmod * t))
def kick(d=0.5, f0=150, f1=45, decay=0.18):
    return osc(sweep(f0, f1, d), d) * env_ad(d, 0.001, decay) + 0.3 * hp(noise(d), 2000) * env_ad(d, 0.0005, 0.005)
def snare(d=0.3, tone=190):
    return 0.5 * osc(tone, d) * env_ad(d, 0.001, 0.05) + bp(noise(d), 1500, 9000) * env_ad(d, 0.001, 0.08)
def tom(f, d=0.4): return osc(sweep(f * 1.6, f, d), d) * env_ad(d, 0.002, 0.15)
def hat(d=0.08, open_=False): return hp(noise(d), 7000) * env_ad(d, 0.0005, 0.12 if open_ else 0.02)
def clap(d=0.3, seed=0):
    r = np.random.default_rng(seed); e = np.zeros(int(d * SR)); n = noise(d, seed)
    for k in range(4): e += np.roll(env_ad(d, 0.0005, 0.006 if k < 3 else 0.06), int((k * 0.009 + r.uniform(0, 0.002)) * SR))
    return bp(n, 900, 5000) * e
def whoosh_core(d, f0, f1, fpeak, q=0.5, seed=0, shape=None):
    x = noise(d, seed); k = np.linspace(0, 1, len(x))
    fc = f0 + (fpeak - f0) * np.sin(np.pi * k) if f1 is None else sweep(f0, f1, d)
    y = svf_sweep(x, fc, q)
    e = np.sin(np.pi * k) ** 1.5 if shape is None else shape
    return y * e
def stereo(l, r): n = max(len(l), len(r)); return np.stack([pad(l, n / SR)[:n], pad(r, n / SR)[:n]], 1)
def pan_sweep(x, a=-1.0, b=1.0):
    p = np.linspace(a, b, len(x)); return np.stack([x * np.sqrt((1 - p) / 2), x * np.sqrt((1 + p) / 2)], 1)


# ------------------------------------------------------------------ the library
LIB = []  # (id, name, category, fn)
def sfx(id_, name, cat):
    def deco(fn): LIB.append((id_, name, cat, fn)); return fn
    return deco

T, C, W, CI, IM, PO, UI, NO, GA, MA, HO, NA, CE, MU, FO = (
    "Trending", "Cartoon", "Whoosh & Transition", "Cinematic", "Impact & Hit", "Pop & Bubble", "UI & Click",
    "Notification & Alert", "Game & Retro", "Magic", "Horror", "Nature", "Celebration & Wedding", "Music Stings", "Everyday",
)

# ---- Trending / meme
@sfx("dk_bass_boom", "Bass Boom (meme)", T)
def _(): d = 1.6; return dist(osc(sweep(90, 38, d), d) * env_ad(d, 0.002, 0.45) * 1.4, 2.5) + 0.25 * lp(noise(d), 300) * env_ad(d, 0.001, 0.05)
@sfx("dk_record_scratch", "Record Scratch", T)
def _():
    d = 0.7; k = np.linspace(0, 1, int(d * SR)); sp = np.abs(np.sin(np.pi * 3 * k)) * 3000 + 300
    return svf_sweep(noise(d), sp, 0.25) * env_lin(d, [(0, 0), (0.02, 1), (0.6, 0.8), (0.7, 0)]) * 1.5
@sfx("dk_sad_trombone", "Sad Trombone (wah wah)", T)
def _():
    notes = [(0, 0.45, 233), (0.5, 0.45, 220), (1.0, 0.45, 208), (1.5, 1.2, 196)]; parts = []
    for s, d, f in notes:
        vib = 1 + (0.03 * np.sin(2 * np.pi * 6 * t_(d)) * np.linspace(0, 1, int(d * SR)) if d > 1 else 0)
        fr = f * vib if d > 1 else np.full(int(d * SR), f) * (1 - 0.03 * np.linspace(0, 1, int(d * SR)))
        parts.append((s, lp(osc(fr, d, "saw"), 1400) * env_lin(d, [(0, 0), (0.05, 1), (d - 0.08, 0.8), (d, 0)])))
    return at(2.8, *parts)
@sfx("dk_dun_dun_dun", "Dramatic Dun Dun Duuun", T)
def _():
    def hit(f, d): return (lp(osc(f, d, "saw") + osc(f * 1.005, d, "saw") + 0.6 * osc(f / 2, d, "square"), 1800)) * env_ad(d, 0.01, d * 0.6)
    return reverb(at(3.2, (0, hit(110, 0.35)), (0.45, hit(103.8, 0.35)), (0.9, hit(92.5, 2.2))), 1.8, 0.35)
@sfx("dk_airhorn", "Air Horn", T)
def _():
    d = 1.4; x = sum(osc(f, d, "saw") for f in (466, 470, 587, 698))
    return dist(bp(x, 300, 3500) * env_lin(d, [(0, 0), (0.03, 1), (0.25, 0.8), (0.3, 0.1), (0.4, 1), (1.3, 0.9), (1.4, 0)]), 2)
@sfx("dk_rimshot", "Ba Dum Tss (rimshot)", T)
def _(): return at(1.4, (0, tom(180, 0.3)), (0.16, tom(130, 0.35)), (0.34, kick(0.4) * 0.6), (0.34, hp(noise(1.0), 5000) * env_ad(1.0, 0.001, 0.35)))
@sfx("dk_fail_buzzer", "Fail Buzzer", T)
def _(): d = 1.0; return lp(osc(120, d, "square") + osc(127, d, "saw"), 2500) * env_lin(d, [(0, 0), (0.01, 1), (0.9, 1), (1, 0)]) * 0.6
@sfx("dk_wrong_answer", "Wrong Answer", T)
def _(): return at(0.9, (0, osc(311, 0.28, "square") * 0.4 * env_ad(0.28, 0.005, 0.5)), (0.3, osc(233, 0.55, "square") * 0.4 * env_ad(0.55, 0.005, 0.4)))
@sfx("dk_correct_answer", "Correct Answer", T)
def _(): return at(0.9, (0, bell(1046, 0.6, 0.4)), (0.12, bell(1568, 0.75, 0.5)))
@sfx("dk_ka_ching", "Ka-Ching (cash)", T)
def _():
    ch = hp(noise(0.15), 2500) * env_ad(0.15, 0.001, 0.03)
    return at(1.4, (0, ch), (0.06, ch * 0.7), (0.15, bell(2093, 1.2, 0.5) * 0.6 + bell(2637, 1.2, 0.45) * 0.5))
@sfx("dk_crickets_awkward", "Awkward Crickets", T)
def _():
    d = 3.0; out = np.zeros(int(d * SR))
    for s in np.arange(0.1, 2.8, 0.55):
        for k in range(3): out += at(d, (s + k * 0.045, osc(4400, 0.03) * env_ad(0.03, 0.003, 0.01)))
    return out
@sfx("dk_vinyl_rewind", "Vinyl Rewind", T)
def _():
    d = 1.3; k = np.linspace(0, 1, int(d * SR)); fc = 400 + 5000 * k ** 2
    return svf_sweep(noise(d), fc, 0.2) * env_lin(d, [(0, 0), (0.05, 0.6), (1.2, 1), (1.3, 0)]) + 0.4 * osc(sweep(80, 900, d), d, "saw") * k * 0.3
@sfx("dk_emotional_damage", "Emotional Piano Hit", T)
def _():
    t = t_(3.0); y = np.zeros(len(t))
    for f in (130.8, 155.6, 196, 261.6, 311.1):
        y += sum(a * np.sin(2 * np.pi * f * h * t) for h, a in ((1, 1), (2, .4), (3, .15))) * np.exp(-t * 1.4)
    return reverb(y * env_ad(3.0, 0.003, 10), 2.2, 0.4)
@sfx("dk_suspense_sting", "Suspense Sting", T)
def _():
    d = 2.2; x = sum(osc(f, d, "saw") for f in (311, 330, 466)); return reverb(lp(x, 3000) * env_ad(d, 0.005, 0.8) * 0.5, 1.6, 0.4)
@sfx("dk_bleep_censor", "Censor Bleep", T)
def _(): d = 0.7; return osc(1000, d) * env_lin(d, [(0, 0), (0.005, 1), (0.69, 1), (0.7, 0)]) * 0.6
@sfx("dk_bruh_drop", "Mood Drop (slow down)", T)
def _():
    d = 1.6; f = sweep(440, 60, d, "sq"); x = osc(f, d, "saw") + osc(f * 1.5, d, "square") * 0.3
    return lp(x, 2500) * env_lin(d, [(0, 0.9), (1.4, 0.6), (1.6, 0)]) * 0.5
@sfx("dk_wow_reveal", "Wow Reveal", T)
def _():
    d = 2.0; x = sum(osc(f, d, "saw") * 0.3 for f in (523, 659, 784, 1046)); s = np.minimum(1, t_(d) / 0.2)
    return reverb(lp(x, 5000) * s * env_ad(d, 0.25, 0.9), 1.5, 0.4)
@sfx("dk_plot_twist", "Plot Twist Hit", T)
def _():
    d = 2.0; return reverb(dist(kick(d, 120, 35, 0.5) * 1.2, 2) + 0.4 * lp(osc(73.4, d, "saw") + osc(77.8, d, "saw"), 900) * env_ad(d, 0.01, 0.7), 1.8, 0.35)
@sfx("dk_tick_tock_fast", "Tick Tock Countdown", T)
def _():
    d = 3.0; out = np.zeros(int(d * SR))
    for i, s in enumerate(np.arange(0, 2.9, 0.25)):
        out += at(d, (s, bp(noise(0.03), 2500 if i % 2 else 1600, 6000) * env_ad(0.03, 0.0005, 0.006)))
    return out
@sfx("dk_dramatic_zoom", "Dramatic Zoom", T)
def _():
    d = 1.2; return whoosh_core(d, 200, 6000, None, 0.4, 5, np.linspace(0, 1, int(d * SR)) ** 2) * 1.2 + at(d, (1.0, kick(0.2) * 0.9))[: int(d * SR)]

# ---- Cartoon
@sfx("dk_boing_spring", "Boing (spring)", C)
def _(): d = 0.9; t = t_(d); return osc(260 + 140 * np.sin(2 * np.pi * 11 * t) * np.exp(-t * 4), d) * env_ad(d, 0.003, 0.3)
@sfx("dk_boing_low", "Big Boing (low)", C)
def _(): d = 1.1; t = t_(d); return osc(110 + 70 * np.sin(2 * np.pi * 7 * t) * np.exp(-t * 3), d, "tri") * env_ad(d, 0.003, 0.4)
@sfx("dk_boing_double", "Double Boing", C)
def _():
    def b(f): d = 0.45; t = t_(d); return osc(f + f * 0.5 * np.sin(2 * np.pi * 14 * t) * np.exp(-t * 6), d) * env_ad(d, 0.003, 0.15)
    return at(0.95, (0, b(330)), (0.4, b(440)))
@sfx("dk_slide_up", "Slide Whistle Up", C)
def _(): d = 0.8; return osc(sweep(500, 2200, d, "lin") * (1 + 0.01 * np.sin(2 * np.pi * 7 * t_(d))), d) * env_lin(d, [(0, 0), (0.04, 0.8), (0.75, 0.8), (0.8, 0)])
@sfx("dk_slide_down", "Slide Whistle Down", C)
def _(): d = 0.9; return osc(sweep(2100, 420, d, "lin"), d) * env_lin(d, [(0, 0), (0.04, 0.8), (0.85, 0.8), (0.9, 0)])
@sfx("dk_slide_updown", "Slide Whistle Up-Down", C)
def _(): d = 1.2; k = np.linspace(0, 1, int(d * SR)); return osc(500 + 1600 * np.sin(np.pi * k), d) * env_lin(d, [(0, 0), (0.04, 0.8), (1.15, 0.8), (1.2, 0)])
@sfx("dk_falling_whistle", "Falling + Thud", C)
def _(): d = 2.0; return at(d, (0, osc(sweep(1800, 300, 1.4, "sq"), 1.4) * 0.5 * env_lin(1.4, [(0, 0), (0.05, 1), (1.4, 1)])), (1.42, M(kick(0.5, 120, 40, 0.15), lp(noise(0.4), 800) * env_ad(0.4, 0.001, 0.06))))
@sfx("dk_bonk", "Bonk (head hit)", C)
def _(): d = 0.5; return (osc(sweep(900, 600, d), d) * 0.6 + osc(1450, d) * 0.3) * env_ad(d, 0.0008, 0.07) + bp(noise(d), 800, 3000) * env_ad(d, 0.0005, 0.01)
@sfx("dk_squeak_toy", "Squeaky Toy", C)
def _():
    def sq(d, f0, f1): return bp(osc(sweep(f0, f1, d), d, "saw"), 600, 5000) * env_lin(d, [(0, 0), (0.02, 1), (d - 0.03, 0.8), (d, 0)])
    return at(0.7, (0, sq(0.22, 1300, 1900)), (0.3, sq(0.3, 1900, 1100)))
@sfx("dk_clown_honk", "Clown Honk", C)
def _(): d = 0.45; return dist(lp(osc(sweep(380, 340, d), d, "saw") + osc(sweep(285, 255, d), d, "square") * 0.5, 2200) * env_ad(d, 0.01, 0.3), 3) * 0.7
@sfx("dk_cartoon_run", "Cartoon Run Away", C)
def _():
    d = 1.6; out = np.zeros(int(d * SR))
    for i, s in enumerate(np.arange(0, 1.4, 0.07)): out += at(d, (s, tom(220 + 60 * (i % 2), 0.08) * 0.6))
    return out + at(d, (1.25, whoosh_core(0.35, 400, 5000, None, 0.4, 2)))
@sfx("dk_zip_away", "Zip Away", C)
def _(): d = 0.4; return osc(sweep(300, 3200, d), d, "tri") * env_lin(d, [(0, 0), (0.02, 0.7), (0.35, 0.5), (0.4, 0)]) + 0.5 * whoosh_core(d, 500, 8000, None, 0.4, 9)
@sfx("dk_tiptoe", "Tiptoe Sneak", C)
def _():
    d = 2.4; notes = [196, 233, 262, 233, 196, 175, 196, 233]; out = np.zeros(int(d * SR))
    for i, f in enumerate(notes): out += at(d, (i * 0.28, pluck(f * 2, 0.3, 0.99, i) * 0.7))
    return out
@sfx("dk_xylo_up", "Xylophone Up", C)
def _():
    out = np.zeros(int(1.4 * SR))
    for i, f in enumerate([523, 587, 659, 784, 880, 1046, 1175, 1318]): out += at(1.4, (i * 0.06, bell(f, 0.6, 0.25, ((1, 1), (3.9, .3), (9.2, .1)))))
    return out
@sfx("dk_xylo_down", "Xylophone Down", C)
def _():
    out = np.zeros(int(1.4 * SR))
    for i, f in enumerate([1318, 1175, 1046, 880, 784, 659, 587, 523]): out += at(1.4, (i * 0.06, bell(f, 0.6, 0.25, ((1, 1), (3.9, .3), (9.2, .1)))))
    return out
@sfx("dk_wobble", "Jelly Wobble", C)
def _(): d = 1.0; t = t_(d); return osc(180 * (1 + 0.25 * np.sin(2 * np.pi * 9 * t)), d, "tri") * env_ad(d, 0.01, 0.35) * (0.6 + 0.4 * np.sin(2 * np.pi * 9 * t))
@sfx("dk_boink_jump", "Boink Jump", C)
def _(): d = 0.35; return osc(sweep(250, 1200, d), d, "square") * 0.35 * env_ad(d, 0.002, 0.12)
@sfx("dk_banana_slip", "Banana Slip + Crash", C)
def _(): return at(1.6, (0, osc(sweep(800, 2600, 0.35), 0.35) * 0.5), (0.4, M(lp(noise(0.9), 3500) * env_ad(0.9, 0.001, 0.2), kick(0.5, 100, 40, 0.12))))
@sfx("dk_cartoon_twinkle", "Cartoon Twinkle", C)
def _():
    out = np.zeros(int(1.2 * SR))
    for i, f in enumerate([2093, 2637, 3136, 2637, 3520]): out += at(1.2, (i * 0.07, bell(f, 0.5, 0.2) * 0.5))
    return out
@sfx("dk_eye_blink", "Eye Blink", C)
def _(): d = 0.18; return osc(sweep(1800, 2600, d), d) * env_ad(d, 0.002, 0.03)
@sfx("dk_cartoon_punch", "Cartoon Punch (pow)", C)
def _(): d = 0.5; return dist(kick(d, 300, 60, 0.07) + bp(noise(d), 300, 4000) * env_ad(d, 0.001, 0.04), 2.5) * 0.9
@sfx("dk_rubber_band", "Rubber Band Snap", C)
def _(): d = 0.35; t = t_(d); return osc(sweep(700, 140, d) * (1 + 0.1 * np.sin(2 * np.pi * 40 * t)), d, "saw") * env_ad(d, 0.001, 0.07) * 0.6
@sfx("dk_kazoo", "Kazoo Toot", C)
def _(): d = 0.8; t = t_(d); return dist(bp(osc(349 * (1 + 0.015 * np.sin(2 * np.pi * 6 * t)), d, "saw"), 400, 4000) * env_lin(d, [(0, 0), (0.03, 1), (0.7, 0.9), (0.8, 0)]), 4) * 0.5
@sfx("dk_bubble_chain", "Bubble Pops (chain)", C)
def _():
    out = np.zeros(int(1.0 * SR))
    for i in range(7): d = 0.08; out += at(1.0, (i * 0.11 + rng.uniform(0, 0.03), osc(sweep(500 + 120 * i, 1600 + 200 * i, d), d) * env_ad(d, 0.002, 0.02)))
    return out
@sfx("dk_splat", "Splat", C)
def _(): d = 0.6; return lp(noise(d), 3000) * env_ad(d, 0.001, 0.09) + 0.6 * osc(sweep(160, 50, d), d) * env_ad(d, 0.001, 0.08)
@sfx("dk_magic_poof", "Magic Poof", C)
def _(): d = 0.9; return reverb(lp(noise(d), 2500) * env_ad(d, 0.01, 0.15) + 0.3 * bell(2600, d, 0.3), 0.8, 0.3)
@sfx("dk_cartoon_gulp", "Gulp", C)
def _(): d = 0.35; return osc(sweep(420, 150, d), d) * env_ad(d, 0.005, 0.08) * (1 + 0.3 * lp(noise(d), 400))
@sfx("dk_dizzy_birds", "Dizzy Tweets", C)
def _():
    out = np.zeros(int(1.6 * SR))
    for i in range(6): d = 0.12; out += at(1.6, (i * 0.25, osc(sweep(3200, 4200, d) * (1 + 0.04 * np.sin(2 * np.pi * 40 * t_(d))), d) * env_ad(d, 0.005, 0.05) * 0.5))
    return out
@sfx("dk_pizzicato_oops", "Oops Pizzicato", C)
def _(): return at(0.9, (0, pluck(392, 0.4, 0.993, 1)), (0.22, pluck(330, 0.6, 0.993, 2)))
@sfx("dk_cartoon_stretch", "Stretch", C)
def _(): d = 0.9; t = t_(d); return bp(osc(sweep(120, 380, d) * (1 + 0.04 * np.sin(2 * np.pi * 30 * t)), d, "saw"), 200, 3000) * env_lin(d, [(0, 0), (0.05, 0.7), (0.85, 0.7), (0.9, 0)])
@sfx("dk_tooth_ping", "Sparkle Smile Ping", C)
def _(): return bell(4186, 0.8, 0.25) * 0.6 + at(0.8, (0.02, bell(5274, 0.6, 0.2) * 0.3))

# ---- Whoosh & transition
@sfx("dk_whoosh_quick", "Quick Whoosh", W)
def _(): return whoosh_core(0.35, 300, None, 5000, 0.5, 11)
@sfx("dk_whoosh_slow", "Slow Whoosh", W)
def _(): return whoosh_core(1.6, 200, None, 2500, 0.6, 12)
@sfx("dk_whoosh_heavy", "Heavy Whoosh", W)
def _(): d = 0.9; return whoosh_core(d, 100, None, 1500, 0.8, 13) * 1.3 + 0.5 * osc(sweep(60, 120, d), d) * np.sin(np.pi * np.linspace(0, 1, int(d * SR)))
@sfx("dk_whoosh_airy", "Airy Whoosh", W)
def _(): return hp(whoosh_core(0.8, 1500, None, 9000, 0.4, 14), 1200)
@sfx("dk_whoosh_double", "Double Whoosh", W)
def _(): return at(0.9, (0, whoosh_core(0.4, 300, None, 4500, 0.5, 15)), (0.38, whoosh_core(0.45, 300, None, 5500, 0.5, 16)))
@sfx("dk_whoosh_reverse", "Reverse Whoosh (suck in)", W)
def _(): d = 1.0; k = np.linspace(0, 1, int(d * SR)); return whoosh_core(d, 200, 7000, None, 0.4, 17, k ** 3)
@sfx("dk_sword_swish", "Sword Swish", W)
def _(): d = 0.3; return whoosh_core(d, 800, None, 7000, 0.25, 18) + 0.15 * osc(sweep(3000, 5000, d), d) * env_ad(d, 0.05, 0.08)
@sfx("dk_swipe_left", "Swipe Left (stereo)", W)
def _(): return pan_sweep(whoosh_core(0.45, 400, None, 6000, 0.5, 19), 1, -1)
@sfx("dk_swipe_right", "Swipe Right (stereo)", W)
def _(): return pan_sweep(whoosh_core(0.45, 400, None, 6000, 0.5, 20), -1, 1)
@sfx("dk_sub_drop", "Sub Drop", W)
def _(): d = 2.2; return osc(sweep(110, 28, d), d) * env_ad(d, 0.005, 0.9)
@sfx("dk_riser_short", "Short Riser", W)
def _(): d = 1.2; k = np.linspace(0, 1, int(d * SR)); return (osc(sweep(200, 1600, d), d, "saw") * 0.2 + whoosh_core(d, 400, 9000, None, 0.4, 21, k)) * k ** 1.5
@sfx("dk_riser_long", "Long Tension Riser", W)
def _():
    d = 4.0; k = np.linspace(0, 1, int(d * SR)); f = sweep(80, 900, d)
    x = sum(osc(f * m, d, "saw") * 0.15 for m in (1, 1.007, 1.5)) + whoosh_core(d, 300, 10000, None, 0.4, 22, k)
    return lp(x, 6000) * k ** 2 * (1 + 0.3 * np.sin(2 * np.pi * sweep(2, 16, d).cumsum() / SR))
@sfx("dk_downlifter_deep", "Deep Downlifter", W)
def _(): d = 2.0; k = np.linspace(0, 1, int(d * SR)); return (whoosh_core(d, 8000, 200, None, 0.4, 23, (1 - k) ** 1.5) + osc(sweep(400, 40, d), d) * 0.4 * (1 - k))
@sfx("dk_reverse_cymbal", "Reverse Cymbal", W)
def _(): d = 2.0; x = hp(noise(d, 24), 3000) * env_ad(d, 0.001, 0.6); return x[::-1].copy()
@sfx("dk_tape_stop", "Tape Stop", W)
def _():
    d = 1.0; f = 220 * (1 - np.linspace(0, 1, int(d * SR))) ** 2 + 5
    return lp(osc(f, d, "saw") + osc(f * 1.5, d, "saw") * 0.5, 3000) * env_lin(d, [(0, 0.8), (0.9, 0.5), (1, 0)])
@sfx("dk_zoom_in", "Zoom In", W)
def _(): d = 0.7; k = np.linspace(0, 1, int(d * SR)); return whoosh_core(d, 300, 6000, None, 0.4, 25, k ** 2) + osc(sweep(200, 900, d), d, "tri") * 0.2 * k
@sfx("dk_zoom_out", "Zoom Out", W)
def _(): d = 0.7; k = np.linspace(0, 1, int(d * SR)); return whoosh_core(d, 6000, 300, None, 0.4, 26, (1 - k) ** 2) + osc(sweep(900, 200, d), d, "tri") * 0.2 * (1 - k)
@sfx("dk_spin", "Spin Transition", W)
def _(): d = 0.9; t = t_(d); return whoosh_core(d, 600, None, 4000, 0.4, 27) * (0.5 + 0.5 * np.abs(np.sin(2 * np.pi * sweep(4, 14, d).cumsum() / SR)))
@sfx("dk_glitch_transition", "Glitch Transition", W)
def _():
    d = 0.7; out = np.zeros(int(d * SR)); r = np.random.default_rng(28); s = 0
    while s < d - 0.03:
        L = r.uniform(0.015, 0.06); k = r.integers(0, 4)
        seg = [noise(L) * 0.6, osc(r.uniform(200, 3000), L, "square") * 0.4, np.zeros(int(L * SR)), osc(sweep(r.uniform(100, 400), r.uniform(1000, 5000), L), L, "saw") * 0.4][k]
        out += at(d, (s, seg)); s += L
    return out
@sfx("dk_digital_swipe", "Digital Swipe", W)
def _(): d = 0.4; return osc(sweep(400, 4000, d), d, "square") * 0.2 * env_ad(d, 0.01, 0.12) + whoosh_core(d, 1000, None, 8000, 0.3, 29) * 0.6
@sfx("dk_impact_whoosh", "Whoosh + Impact", W)
def _(): k = np.linspace(0, 1, int(0.6 * SR)); return at(1.3, (0, whoosh_core(0.6, 300, 6000, None, 0.4, 30, k ** 2)), (0.58, kick(0.7, 130, 40, 0.25) * 1.1))
@sfx("dk_flash_cut", "Flash Cut", W)
def _(): d = 0.5; return hp(noise(d), 2000) * env_ad(d, 0.001, 0.05) + osc(sweep(3000, 800, d), d) * env_ad(d, 0.001, 0.06) * 0.3
@sfx("dk_film_roll", "Film Projector Roll", W)
def _():
    d = 2.0; out = np.zeros(int(d * SR))
    for s in np.arange(0, d - 0.02, 1 / 24): out += at(d, (s, bp(noise(0.012), 1500, 6000) * env_ad(0.012, 0.0005, 0.003) * 0.5))
    return out + 0.05 * lp(noise(d), 400)

# ---- Cinematic
@sfx("dk_trailer_boom", "Trailer Boom", CI)
def _(): d = 3.5; return reverb(dist(kick(d, 90, 30, 0.9) * 1.3, 1.8) + lp(noise(d), 400) * env_ad(d, 0.002, 0.3) * 0.6, 2.5, 0.35)
@sfx("dk_braam_horn", "Braam Horn", CI)
def _():
    d = 3.5; x = sum(osc(f, d, "saw") for f in (55, 55.4, 82.4, 110.3)); return reverb(dist(lp(x, 900) * env_ad(d, 0.08, 1.3) * 0.4, 2), 2.0, 0.3)
@sfx("dk_metal_hit", "Cinematic Metal Hit", CI)
def _(): d = 3.0; return reverb(bell(180, d, 1.0, ((1, 1), (2.3, .7), (3.7, .5), (5.1, .4), (7.3, .3))) + kick(d, 100, 40, 0.3), 2.2, 0.4)
@sfx("dk_dark_drone", "Dark Drone", CI)
def _():
    d = 6.0; t = t_(d); x = (osc(55, d) + 0.6 * osc(58.3, d) + 0.3 * osc(110.5, d, "tri")) * (0.8 + 0.2 * np.sin(2 * np.pi * 0.3 * t))
    return (x * 0.4 + lp(noise(d), 300) * 0.15) * env_lin(d, [(0, 0), (1.2, 1), (4.8, 1), (6, 0)])
@sfx("dk_tension_pulse", "Tension Pulse", CI)
def _():
    d = 4.0; out = np.zeros(int(d * SR))
    for i, s in enumerate(np.arange(0, 3.9, 0.5)): out += at(d, (s, kick(0.45, 70, 38, 0.2) * (0.5 + i * 0.07)))
    return out + osc(73.4, d, "saw") * 0.05
@sfx("dk_gong", "Big Gong", CI)
def _(): d = 5.0; return reverb(bell(90, d, 2.5, ((1, 1), (1.47, .7), (2.09, .6), (2.56, .4), (3.4, .3), (4.6, .2))) * (1 + 0.2 * np.sin(2 * np.pi * 3 * t_(d))), 2.5, 0.3)
@sfx("dk_timpani_roll", "Timpani Roll", CI)
def _():
    d = 2.6; out = np.zeros(int(d * SR))
    for i, s in enumerate(np.arange(0, 2.0, 0.05)): out += at(d, (s, tom(90, 0.4) * (0.2 + 0.8 * i / 40)))
    return out + at(d, (2.0, tom(90, 0.6) * 1.3))
@sfx("dk_war_drum", "War Drum Hit", CI)
def _(): d = 2.0; return reverb(tom(70, d) * 1.2 + lp(noise(d), 900) * env_ad(d, 0.001, 0.05), 2.0, 0.4)
@sfx("dk_stomp_clap", "Epic Stomp Clap", CI)
def _(): return at(2.2, (0, kick(0.6, 100, 40, 0.2)), (0.5, kick(0.6, 100, 40, 0.2)), (1.0, M(clap(0.4, 1) * 1.2, kick(0.6, 100, 40, 0.2))))
@sfx("dk_heartbeat_slow", "Heartbeat (slow)", CI)
def _():
    d = 3.0; out = np.zeros(int(d * SR))
    for s in (0, 1.0, 2.0): out += at(d, (s, kick(0.3, 70, 40, 0.07)), (s + 0.25, kick(0.3, 60, 38, 0.06) * 0.7))
    return lp(out, 300)
@sfx("dk_thunder_boom", "Thunder Boom", CI)
def _(): d = 4.0; x = lp(noise(d, 31), 500) * env_lin(d, [(0, 0), (0.05, 1), (0.3, 0.6), (0.6, 0.9), (4, 0)]); return reverb(x * 1.4, 2.5, 0.4)
@sfx("dk_bullet_time", "Slow-mo Bullet Time", CI)
def _(): d = 2.5; return reverb(osc(sweep(900, 60, d), d, "saw") * 0.2 * env_ad(d, 0.1, 1.0) + whoosh_core(d, 3000, 100, None, 0.3, 32), 2.0, 0.4)
@sfx("dk_logo_reveal", "Logo Reveal Shimmer", CI)
def _():
    d = 3.0; out = np.zeros(int(d * SR))
    for i, f in enumerate([523, 784, 1046, 1568, 2093]): out += at(d, (i * 0.08, bell(f, 2.5, 1.0) * 0.4))
    return reverb(out + at(d, (0, kick(1.2, 110, 35, 0.4))), 2.5, 0.45)
@sfx("dk_sci_fi_hit", "Sci-Fi Hit", CI)
def _(): d = 2.0; return reverb(fm(120, 87, 8, d, env_ad(d, 0.001, 0.2)) * env_ad(d, 0.001, 0.6) + kick(d, 140, 40, 0.3), 1.8, 0.35)

# ---- Impact & hit
@sfx("dk_punch", "Punch", IM)
def _(): d = 0.4; return kick(d, 220, 60, 0.05) + bp(noise(d), 200, 3000) * env_ad(d, 0.001, 0.03) * 0.8
@sfx("dk_kick_body", "Body Kick", IM)
def _(): d = 0.4; return kick(d, 160, 45, 0.08) + lp(noise(d), 1500) * env_ad(d, 0.001, 0.02)
@sfx("dk_slap", "Slap", IM)
def _(): d = 0.3; return bp(noise(d, 33), 1000, 8000) * env_ad(d, 0.0005, 0.02) * 1.2
@sfx("dk_body_fall", "Body Fall", IM)
def _(): return at(0.9, (0, kick(0.5, 110, 40, 0.1)), (0.08, lp(noise(0.5), 1200) * env_ad(0.5, 0.002, 0.08)))
@sfx("dk_wood_hit", "Wood Knock Hit", IM)
def _(): d = 0.4; return bell(420, d, 0.08, ((1, 1), (2.6, .4), (4.1, .2))) + bp(noise(d), 500, 3000) * env_ad(d, 0.0005, 0.008)
@sfx("dk_metal_clang", "Metal Clang", IM)
def _(): d = 1.8; return bell(520, d, 0.7, ((1, 1), (2.13, .8), (3.27, .6), (4.8, .5), (6.9, .3))) * 0.8
@sfx("dk_glass_break", "Glass Break", IM)
def _():
    d = 1.5; out = hp(noise(d, 34), 3000) * env_ad(d, 0.001, 0.15)
    r = np.random.default_rng(35)
    for _ in range(25): out += at(d, (r.uniform(0.02, 1.0), bell(r.uniform(3000, 8000), 0.25, 0.06) * r.uniform(0.1, 0.4)))
    return out
@sfx("dk_door_slam", "Door Slam", IM)
def _(): d = 1.0; return reverb(kick(d, 90, 50, 0.1) + lp(noise(d), 2500) * env_ad(d, 0.001, 0.05), 0.6, 0.25)
@sfx("dk_heavy_stomp", "Heavy Stomp", IM)
def _(): d = 0.8; return dist(kick(d, 80, 35, 0.2) * 1.3, 2) + lp(noise(d), 600) * env_ad(d, 0.001, 0.04)
@sfx("dk_finger_snap", "Finger Snap", IM)
def _(): d = 0.25; return bp(noise(d, 36), 2000, 7000) * env_ad(d, 0.0003, 0.012) + osc(2200, d) * env_ad(d, 0.0003, 0.01) * 0.3
@sfx("dk_single_clap", "Single Clap", IM)
def _(): return clap(0.4, 2)
@sfx("dk_bat_hit", "Bat Hit (crack)", IM)
def _(): d = 0.6; return bell(700, d, 0.12, ((1, 1), (2.4, .5))) + hp(noise(d), 1500) * env_ad(d, 0.0003, 0.01) * 1.2

# ---- Pop & bubble
@sfx("dk_pop_small", "Small Pop", PO)
def _(): d = 0.15; return osc(sweep(1200, 400, d), d) * env_ad(d, 0.001, 0.025)
@sfx("dk_pop_big", "Big Pop", PO)
def _(): d = 0.3; return osc(sweep(700, 150, d), d) * env_ad(d, 0.001, 0.05) + lp(noise(d), 3000) * env_ad(d, 0.0005, 0.01)
@sfx("dk_bubble_up", "Bubble Up", PO)
def _(): d = 0.2; return osc(sweep(300, 1400, d, "sq"), d) * env_ad(d, 0.003, 0.05)
@sfx("dk_bubbles_stream", "Bubbles Stream", PO)
def _():
    d = 2.5; out = np.zeros(int(d * SR)); r = np.random.default_rng(37)
    for _ in range(30): L = r.uniform(0.04, 0.1); f = r.uniform(300, 1200); out += at(d, (r.uniform(0, 2.3), osc(sweep(f, f * 2.5, L), L) * env_ad(L, 0.002, L / 3) * r.uniform(0.2, 0.6)))
    return out
@sfx("dk_water_drop", "Water Drop", PO)
def _(): d = 0.4; return osc(sweep(800, 2200, 0.05).tolist() + [2200] * (int(d * SR) - int(0.05 * SR)), d) * env_ad(d, 0.001, 0.05)
@sfx("dk_plop", "Plop", PO)
def _(): d = 0.3; return osc(sweep(400, 120, d), d) * env_ad(d, 0.002, 0.04) + lp(noise(d), 1500) * env_ad(d, 0.001, 0.015) * 0.4
@sfx("dk_cork_pop", "Cork Pop", PO)
def _(): d = 0.5; return bp(noise(d), 300, 3000) * env_ad(d, 0.0005, 0.015) * 1.4 + osc(sweep(500, 300, d), d) * env_ad(d, 0.001, 0.06) * 0.4
@sfx("dk_balloon_pop", "Balloon Pop", PO)
def _(): d = 0.6; return reverb(hp(noise(d, 38), 300) * env_ad(d, 0.0003, 0.02) * 1.5, 0.5, 0.2)
@sfx("dk_mouth_pop", "Mouth Pop", PO)
def _(): d = 0.12; return osc(sweep(900, 600, d), d) * env_ad(d, 0.001, 0.015)
@sfx("dk_pop_up_text", "Pop-up Text", PO)
def _(): d = 0.25; return osc(sweep(600, 1500, d), d, "tri") * env_ad(d, 0.001, 0.05) * 0.7 + osc(sweep(1200, 3000, d), d) * env_ad(d, 0.001, 0.03) * 0.3

# ---- UI & click
@sfx("dk_click_soft", "Soft Click", UI)
def _(): d = 0.06; return bp(noise(d), 1000, 4000) * env_ad(d, 0.0003, 0.004)
@sfx("dk_click_hard", "Hard Click", UI)
def _(): d = 0.07; return hp(noise(d), 2500) * env_ad(d, 0.0002, 0.003) * 1.2 + osc(1800, d) * env_ad(d, 0.0002, 0.004) * 0.4
@sfx("dk_tap", "Tap", UI)
def _(): d = 0.08; return osc(sweep(900, 500, d), d) * env_ad(d, 0.0005, 0.01)
@sfx("dk_toggle_on", "Toggle On", UI)
def _(): return at(0.2, (0, osc(800, 0.05) * env_ad(0.05, 0.001, 0.015)), (0.06, osc(1200, 0.08) * env_ad(0.08, 0.001, 0.02)))
@sfx("dk_toggle_off", "Toggle Off", UI)
def _(): return at(0.2, (0, osc(1200, 0.05) * env_ad(0.05, 0.001, 0.015)), (0.06, osc(800, 0.08) * env_ad(0.08, 0.001, 0.02)))
@sfx("dk_typing", "Keyboard Typing", UI)
def _():
    d = 2.5; out = np.zeros(int(d * SR)); r = np.random.default_rng(39); s = 0
    while s < 2.4: out += at(d, (s, bp(noise(0.04), r.uniform(1500, 3500), 8000) * env_ad(0.04, 0.0003, 0.006) * r.uniform(0.4, 1))); s += r.uniform(0.06, 0.18)
    return out
@sfx("dk_mouse_click", "Mouse Double Click", UI)
def _(): c = bp(noise(0.03), 2000, 6000) * env_ad(0.03, 0.0002, 0.003); return at(0.25, (0, c), (0.12, c))
@sfx("dk_lock", "Lock", UI)
def _(): return at(0.3, (0, bp(noise(0.05), 1500, 6000) * env_ad(0.05, 0.0005, 0.008)), (0.07, bell(1500, 0.2, 0.05) * 0.4))
@sfx("dk_scroll_tick", "Scroll Ticks", UI)
def _():
    out = np.zeros(int(0.8 * SR))
    for i in range(10): out += at(0.8, (i * 0.07, osc(2600, 0.01) * env_ad(0.01, 0.0003, 0.002) * 0.6))
    return out
@sfx("dk_send_whoosh", "Message Sent", UI)
def _(): d = 0.35; return whoosh_core(d, 800, 5000, None, 0.4, 40, np.sin(np.pi * np.linspace(0, 1, int(d * SR)))) * 0.7 + osc(sweep(700, 1400, d), d) * env_ad(d, 0.01, 0.08) * 0.2
@sfx("dk_like_tap", "Like / Heart Tap", UI)
def _(): return at(0.5, (0, osc(sweep(500, 900, 0.08), 0.08) * env_ad(0.08, 0.001, 0.02)), (0.07, bell(1760, 0.4, 0.15) * 0.4))
@sfx("dk_subscribe_click", "Subscribe Bell Click", UI)
def _(): return at(1.2, (0, hp(noise(0.05), 2000) * env_ad(0.05, 0.0003, 0.005)), (0.1, bell(1568, 1.0, 0.4) * 0.6), (0.18, bell(2093, 1.0, 0.4) * 0.4))

# ---- Notification & alert
@sfx("dk_chime_two", "Two-note Chime", NO)
def _(): return at(1.2, (0, bell(988, 0.8, 0.4)), (0.18, bell(1319, 1.0, 0.5)))
@sfx("dk_chime_three", "Three-note Chime", NO)
def _(): return at(1.4, (0, bell(784, 0.6, 0.35)), (0.14, bell(988, 0.6, 0.35)), (0.28, bell(1175, 1.0, 0.5)))
@sfx("dk_success", "Success", NO)
def _():
    out = np.zeros(int(1.2 * SR))
    for i, f in enumerate([523, 659, 784, 1046]): out += at(1.2, (i * 0.08, pluck(f, 0.8, 0.997, i) * 0.6))
    return out
@sfx("dk_error", "Error", NO)
def _(): return at(0.6, (0, osc(220, 0.15, "square") * 0.35 * env_ad(0.15, 0.002, 0.3)), (0.18, osc(180, 0.3, "square") * 0.35 * env_ad(0.3, 0.002, 0.2)))
@sfx("dk_alert_beep", "Alert Beeps", NO)
def _():
    out = np.zeros(int(1.0 * SR))
    for i in range(3): out += at(1.0, (i * 0.28, osc(1400, 0.15, "square") * 0.3 * env_lin(0.15, [(0, 0), (0.005, 1), (0.14, 1), (0.15, 0)])))
    return out
@sfx("dk_message", "New Message", NO)
def _(): return at(0.6, (0, osc(sweep(1200, 1800, 0.08), 0.08) * env_ad(0.08, 0.002, 0.03)), (0.1, osc(2200, 0.3) * env_ad(0.3, 0.002, 0.08)))
@sfx("dk_phone_ring", "Phone Ring", NO)
def _():
    out = np.zeros(int(2.6 * SR)); t = t_(0.9); r = (osc(440, 0.9) + osc(480, 0.9)) * 0.3 * (0.5 + 0.5 * np.sign(np.sin(2 * np.pi * 20 * t)))
    return at(2.6, (0, r), (1.6, r[: int(0.9 * SR)]))
@sfx("dk_alarm_clock", "Alarm Clock", NO)
def _():
    d = 2.0; t = t_(d); x = osc(2600, d, "square") * 0.25 * (np.sin(2 * np.pi * 8 * t) > 0) * ((t % 0.5) < 0.3); return bp(x, 1000, 6000)
@sfx("dk_siren", "Siren", NO)
def _(): d = 3.0; t = t_(d); return osc(800 + 400 * np.sin(2 * np.pi * 0.7 * t), d, "saw") * 0.25 * env_lin(d, [(0, 0), (0.2, 1), (2.8, 1), (3, 0)])
@sfx("dk_countdown", "Countdown 3-2-1-Go", NO)
def _():
    out = np.zeros(int(3.6 * SR))
    for i in range(3): out += at(3.6, (i, osc(880, 0.2) * env_ad(0.2, 0.002, 0.15) * 0.6))
    return out + at(3.6, (3.0, osc(1760, 0.5) * env_ad(0.5, 0.002, 0.3) * 0.7))
@sfx("dk_doorbell", "Doorbell Ding-Dong", NO)
def _(): return at(2.0, (0, bell(659, 1.2, 0.7)), (0.5, bell(523, 1.5, 0.8)))
@sfx("dk_bell_ring", "Bell Ring", NO)
def _(): return bell(1200, 2.5, 1.2) + at(2.5, (0.15, bell(1200, 2.3, 1.2) * 0.6))
@sfx("dk_reminder", "Soft Reminder", NO)
def _(): return at(1.6, (0, fm(660, 660, 1.5, 1.4, env_ad(1.4, 0.001, 0.2)) * env_ad(1.4, 0.003, 0.5)), (0.25, fm(990, 990, 1.2, 1.3, env_ad(1.3, 0.001, 0.2)) * env_ad(1.3, 0.003, 0.5) * 0.6))

# ---- Game & retro
@sfx("dk_coin", "Coin Collect", GA)
def _(): return at(0.5, (0, osc(988, 0.07, "square") * 0.3), (0.07, osc(1319, 0.35, "square") * 0.3 * env_ad(0.35, 0.001, 0.15)))
@sfx("dk_jump", "Jump", GA)
def _(): d = 0.3; return osc(sweep(250, 800, d), d, "square") * 0.3 * env_ad(d, 0.002, 0.2)
@sfx("dk_power_up", "Power Up", GA)
def _(): d = 1.0; t = t_(d); f = sweep(200, 1600, d) * (1 + 0.3 * (np.sin(2 * np.pi * 25 * t) > 0)); return osc(f, d, "square") * 0.25 * env_lin(d, [(0, 0.5), (0.9, 1), (1, 0)])
@sfx("dk_power_down", "Power Down", GA)
def _(): d = 1.0; t = t_(d); f = sweep(1400, 120, d) * (1 + 0.3 * (np.sin(2 * np.pi * 18 * t) > 0)); return osc(f, d, "square") * 0.25 * env_lin(d, [(0, 1), (0.95, 0.6), (1, 0)])
@sfx("dk_laser", "Laser Shot", GA)
def _(): d = 0.3; return osc(sweep(2500, 300, d), d, "saw") * 0.4 * env_ad(d, 0.001, 0.1)
@sfx("dk_laser_double", "Double Laser", GA)
def _(): z = osc(sweep(3000, 500, 0.18), 0.18, "square") * 0.3 * env_ad(0.18, 0.001, 0.06); return at(0.45, (0, z), (0.16, z))
@sfx("dk_explosion_8bit", "8-bit Explosion", GA)
def _():
    d = 1.0; n = int(d * SR); step = 40; x = np.repeat(np.random.default_rng(41).uniform(-1, 1, n // step + 1), step)[:n]
    return x * env_ad(d, 0.001, 0.25) * 0.7
@sfx("dk_one_up", "Extra Life", GA)
def _():
    out = np.zeros(int(0.9 * SR))
    for i, f in enumerate([1319, 1568, 2637, 2093, 2349, 3136]): out += at(0.9, (i * 0.1, osc(f, 0.1, "square") * 0.25))
    return out
@sfx("dk_game_over", "Game Over", GA)
def _():
    out = np.zeros(int(2.2 * SR))
    for i, f in enumerate([523, 392, 330, 262]): out += at(2.2, (i * 0.35, osc(f, 0.4 if i < 3 else 0.9, "pulse25") * 0.3 * env_ad(0.4 if i < 3 else 0.9, 0.005, 0.5)))
    return out
@sfx("dk_level_complete", "Level Complete", GA)
def _():
    out = np.zeros(int(1.8 * SR))
    for i, f in enumerate([523, 659, 784, 1046, 784, 1046]): out += at(1.8, (i * 0.12, osc(f, 0.14 if i < 5 else 0.7, "square") * 0.25 * env_ad(0.14 if i < 5 else 0.7, 0.003, 0.3)))
    return out
@sfx("dk_damage", "Hit Damage", GA)
def _(): d = 0.35; return (osc(sweep(400, 100, d), d, "square") * 0.3 + noise(d) * 0.2) * env_ad(d, 0.001, 0.1)
@sfx("dk_select_blip", "Menu Blip", GA)
def _(): return osc(1760, 0.06, "square") * 0.25 * env_ad(0.06, 0.001, 0.03)
@sfx("dk_warp", "Warp Portal", GA)
def _(): d = 1.2; t = t_(d); return osc(sweep(100, 2000, d) * (1 + 0.1 * np.sin(2 * np.pi * 30 * t)), d, "tri") * 0.4 * env_lin(d, [(0, 0), (0.1, 1), (1.1, 0.8), (1.2, 0)])
@sfx("dk_achievement", "Achievement Unlocked", GA)
def _():
    out = np.zeros(int(1.6 * SR))
    for i, f in enumerate([784, 988, 1175, 1568]): out += at(1.6, (i * 0.09, M(bell(f, 1.2, 0.5) * 0.5, osc(f, 0.1, "square") * 0.1)))
    return out

# ---- Magic
@sfx("dk_sparkle", "Sparkle", MA)
def _():
    d = 1.4; out = np.zeros(int(d * SR)); r = np.random.default_rng(42)
    for _ in range(18): out += at(d, (r.uniform(0, 1.0), bell(r.uniform(2500, 6000), 0.4, 0.12) * r.uniform(0.1, 0.35)))
    return reverb(out, 1.0, 0.35)
@sfx("dk_shimmer", "Shimmer", MA)
def _(): d = 2.5; t = t_(d); x = sum(osc(f, d) for f in (1760, 2217, 2637, 3520)) * (0.5 + 0.5 * np.sin(2 * np.pi * 9 * t)); return reverb(x * env_lin(d, [(0, 0), (0.6, 0.3), (2.5, 0)]), 1.5, 0.4)
@sfx("dk_fairy_dust", "Fairy Dust", MA)
def _():
    out = np.zeros(int(1.6 * SR))
    for i in range(14): out += at(1.6, (i * 0.06, bell(2000 + 150 * i, 0.5, 0.15) * 0.3))
    return reverb(out, 1.2, 0.4)
@sfx("dk_magic_wand", "Magic Wand", MA)
def _(): d = 1.2; return reverb(osc(sweep(800, 3000, 0.4).tolist() + [3000] * int(0.8 * SR), d) * env_ad(d, 0.01, 0.3) * 0.4 + hp(noise(d), 6000) * env_ad(d, 0.01, 0.2) * 0.3, 1.2, 0.4)
@sfx("dk_teleport", "Teleport", MA)
def _(): d = 1.2; t = t_(d); return reverb(osc(sweep(300, 1500, d) * (1 + 0.2 * np.sin(2 * np.pi * 50 * t)), d) * 0.4 * env_lin(d, [(0, 0), (0.1, 1), (1.2, 0)]), 1.0, 0.35)
@sfx("dk_healing", "Healing Glow", MA)
def _():
    out = np.zeros(int(2.2 * SR))
    for i, f in enumerate([523, 659, 784, 988, 1175]): out += at(2.2, (i * 0.15, osc(f, 1.6) * env_ad(1.6, 0.2, 0.6) * 0.25))
    return reverb(out, 1.5, 0.4)
@sfx("dk_chime_cascade", "Chime Cascade", MA)
def _():
    out = np.zeros(int(2.5 * SR))
    for i, f in enumerate([2637, 2349, 2093, 1760, 1568, 1319, 1175, 1046]): out += at(2.5, (i * 0.09, bell(f, 1.5, 0.6) * 0.3))
    return reverb(out, 1.5, 0.35)
@sfx("dk_wind_chimes", "Wind Chimes", MA)
def _():
    d = 4.0; out = np.zeros(int(d * SR)); r = np.random.default_rng(43); fs = [1046, 1175, 1397, 1568, 1760, 2093]
    for _ in range(16): out += at(d, (r.uniform(0, 3.0), bell(r.choice(fs), 1.0, 0.7) * r.uniform(0.15, 0.4)))
    return out
@sfx("dk_spell_cast", "Spell Cast", MA)
def _(): d = 1.0; return reverb(whoosh_core(d, 400, 4000, None, 0.3, 44, np.linspace(0, 1, int(d * SR))) + at(d, (0.8, bell(1760, 0.2, 0.1)))[: int(d * SR)], 1.2, 0.4)

# ---- Horror
@sfx("dk_horror_sting", "Horror Sting", HO)
def _(): d = 2.5; x = sum(osc(f, d, "saw") for f in (440, 466, 494, 523)); return reverb(hp(x, 500) * env_ad(d, 0.003, 0.5) * 0.35, 2.0, 0.45)
@sfx("dk_creepy_drone", "Creepy Drone", HO)
def _(): d = 6.0; t = t_(d); x = osc(65.4, d) + osc(69.3, d) + 0.5 * osc(98 * (1 + 0.01 * np.sin(2 * np.pi * 0.2 * t)), d, "tri"); return (x * 0.3 + bp(noise(d), 200, 800) * 0.1) * env_lin(d, [(0, 0), (1.5, 1), (4.5, 1), (6, 0)])
@sfx("dk_ghost_whisper", "Ghost Whisper", HO)
def _(): d = 3.0; t = t_(d); return reverb(svf_sweep(noise(d, 45), 1200 + 800 * np.sin(2 * np.pi * 1.3 * t), 0.15) * env_lin(d, [(0, 0), (0.5, 0.5), (2.5, 0.5), (3, 0)]) * 0.6, 2.0, 0.5)
@sfx("dk_heartbeat_fast", "Heartbeat (fast, scared)", HO)
def _():
    d = 3.0; out = np.zeros(int(d * SR))
    for s in np.arange(0, 2.8, 0.45): out += at(d, (s, kick(0.25, 70, 40, 0.06)), (s + 0.16, kick(0.25, 60, 38, 0.05) * 0.7))
    return lp(out, 300)
@sfx("dk_jump_scare", "Jump Scare", HO)
def _(): d = 1.8; x = sum(osc(f, d, "saw") for f in (311, 330, 622, 659, 1245)); return reverb(dist(x * 0.3 * env_ad(d, 0.002, 0.4), 3) + kick(d, 100, 30, 0.3), 1.5, 0.4)
@sfx("dk_door_creak", "Door Creak", HO)
def _():
    d = 2.2; t = t_(d); f = 180 + 120 * np.sin(2 * np.pi * 0.35 * t) + 40 * np.sin(2 * np.pi * 3 * t)
    pulses = osc(f, d, "saw") * (0.5 + 0.5 * np.abs(np.sin(2 * np.pi * 7 * t)))
    return bp(pulses, 300, 3500) * env_lin(d, [(0, 0), (0.2, 0.7), (2, 0.7), (2.2, 0)])
@sfx("dk_dark_wind", "Dark Wind", HO)
def _(): d = 5.0; t = t_(d); return svf_sweep(noise(d, 46), 300 + 250 * np.sin(2 * np.pi * 0.25 * t), 0.2) * env_lin(d, [(0, 0), (1, 0.8), (4, 0.8), (5, 0)])
@sfx("dk_music_box_creepy", "Creepy Music Box", HO)
def _():
    d = 4.0; notes = [880, 1046, 988, 784, 880, 659, 698, 622]; out = np.zeros(int(d * SR))
    for i, f in enumerate(notes): out += at(d, (i * 0.45, bell(f * (1 - 0.004 * i), 1.2, 0.5, ((1, 1), (3.0, .2), (6.1, .05))) * 0.5))
    return reverb(out, 2.0, 0.45)
@sfx("dk_scary_hit", "Scary Hit", HO)
def _(): d = 2.5; return reverb(kick(d, 80, 28, 0.6) * 1.2 + bell(140, d, 0.8, ((1, 1), (1.41, .8), (2.7, .5))) * 0.5, 2.2, 0.45)
@sfx("dk_evil_laugh_synth", "Evil Bass Rumble", HO)
def _(): d = 3.0; t = t_(d); return lp(osc(45 * (1 + 0.05 * np.sin(2 * np.pi * 5 * t)), d, "saw"), 300) * env_lin(d, [(0, 0), (0.5, 1), (2.5, 1), (3, 0)]) * 0.8

# ---- Nature (synthesised)
@sfx("dk_rain_light", "Light Rain", NA)
def _():
    d = 8.0; x = lp(hp(noise(d, 47), 800), 7000) * 0.15; r = np.random.default_rng(48)
    for _ in range(220): x += at(d, (r.uniform(0, d - 0.03), bp(noise(0.02), 2000, 9000) * env_ad(0.02, 0.0003, 0.003) * r.uniform(0.05, 0.3)))
    return fade(x, 0.5, 0.8)
@sfx("dk_rain_heavy", "Heavy Rain", NA)
def _(): d = 8.0; return fade(lp(noise(d, 49), 5000) * 0.6 + lp(noise(d, 50), 400) * 0.3, 0.5, 0.8)
@sfx("dk_thunder_roll", "Thunder Roll", NA)
def _(): d = 6.0; x = lp(noise(d, 51), 250) * env_lin(d, [(0, 0), (0.1, 1), (0.6, 0.5), (1.2, 0.8), (2.0, 0.4), (6, 0)]); return reverb(x * 1.5, 3, 0.35)
@sfx("dk_wind", "Wind", NA)
def _(): d = 8.0; t = t_(d); return fade(svf_sweep(noise(d, 52), 500 + 400 * np.sin(2 * np.pi * 0.15 * t) + 150 * np.sin(2 * np.pi * 0.47 * t), 0.35) * 0.7, 0.8, 1.0)
@sfx("dk_ocean_waves", "Ocean Waves", NA)
def _(): d = 10.0; t = t_(d); e = 0.3 + 0.7 * (0.5 + 0.5 * np.sin(2 * np.pi * t / 5 - np.pi / 2)) ** 2; return fade(lp(noise(d, 53), 1800 ) * e, 0.8, 1.0)
@sfx("dk_stream", "Flowing Stream", NA)
def _():
    d = 8.0; x = bp(noise(d, 54), 400, 3000) * 0.3; r = np.random.default_rng(55)
    for _ in range(160): L = r.uniform(0.02, 0.06); f = r.uniform(600, 2500); x += at(d, (r.uniform(0, d - 0.1), osc(sweep(f, f * 1.4, L), L) * env_ad(L, 0.002, L / 3) * 0.15))
    return fade(x, 0.5, 0.8)
@sfx("dk_campfire", "Campfire Crackle", NA)
def _():
    d = 8.0; x = lp(noise(d, 56), 600) * 0.2; r = np.random.default_rng(57)
    for _ in range(140): x += at(d, (r.uniform(0, d - 0.02), hp(noise(0.015), 1500) * env_ad(0.015, 0.0002, 0.002) * r.uniform(0.2, 1)))
    return fade(x, 0.5, 0.8)
@sfx("dk_night_crickets", "Night Crickets", NA)
def _():
    d = 8.0; t = t_(d); x = osc(4600, d) * ((np.sin(2 * np.pi * 30 * t) > 0.3) * (np.sin(2 * np.pi * 1.4 * t) > -0.2)) * 0.12
    return fade(x + osc(3900, d) * ((np.sin(2 * np.pi * 26 * t + 1) > 0.3) * (np.sin(2 * np.pi * 1.1 * t + 2) > 0)) * 0.08, 0.5, 0.8)
@sfx("dk_birds_morning", "Morning Birds", NA)
def _():
    d = 8.0; out = lp(noise(d), 500) * 0.02; r = np.random.default_rng(58)
    for _ in range(30):
        L = r.uniform(0.06, 0.2); f = r.uniform(2500, 5000); s = r.uniform(0, d - 0.3)
        out += at(d, (s, osc(sweep(f, f * r.uniform(0.7, 1.4), L) * (1 + 0.05 * np.sin(2 * np.pi * r.uniform(20, 60) * t_(L))), L) * env_ad(L, 0.005, L / 3) * r.uniform(0.1, 0.4)))
    return fade(out, 0.3, 0.5)
@sfx("dk_forest_ambience", "Forest Ambience", NA)
def _():
    d = 10.0; t = t_(d); out = svf_sweep(noise(d, 59), 700 + 300 * np.sin(2 * np.pi * 0.1 * t), 0.5) * 0.2; r = np.random.default_rng(60)
    for _ in range(14): L = r.uniform(0.1, 0.3); f = r.uniform(1800, 3500); out += at(d, (r.uniform(0, d - 0.4), osc(sweep(f, f * 0.8, L), L) * env_ad(L, 0.01, L / 2) * 0.2))
    return fade(out, 0.8, 1.0)

# ---- Celebration & wedding
@sfx("dk_applause", "Applause", CE)
def _():
    d = 5.0; out = np.zeros(int(d * SR)); r = np.random.default_rng(61)
    for _ in range(900): out += at(d, (r.uniform(0, d - 0.1), bp(noise(0.03, int(r.integers(1e6))), r.uniform(700, 1500), r.uniform(3000, 7000)) * env_ad(0.03, 0.0005, 0.008) * r.uniform(0.2, 1)))
    return out * env_lin(d, [(0, 0), (0.4, 1), (3.8, 1), (5, 0)])
@sfx("dk_cheer_whistle", "Cheer Whistle", CE)
def _(): d = 1.2; t = t_(d); return osc(sweep(1800, 2800, 0.25).tolist() + list(2800 * (1 - 0.15 * np.linspace(0, 1, int(0.95 * SR)))), d) * env_lin(d, [(0, 0), (0.03, 0.6), (1.1, 0.6), (1.2, 0)]) * (1 + 0.05 * np.sin(2 * np.pi * 30 * t))
@sfx("dk_fireworks", "Fireworks", CE)
def _():
    d = 5.0; out = np.zeros(int(d * SR)); r = np.random.default_rng(62)
    for s in (0, 1.4, 2.6, 3.4):
        out += at(d, (s, osc(sweep(400, 2500, 0.6), 0.6) * 0.15 * np.linspace(0.2, 1, int(0.6 * SR))), (s + 0.6, reverb(lp(noise(0.8), 1200) * env_ad(0.8, 0.001, 0.15), 1.5, 0.4) * 0.9))
        for _ in range(25): out += at(d, (s + 0.7 + r.uniform(0, 0.8), hp(noise(0.01), 3000) * env_ad(0.01, 0.0002, 0.002) * 0.3))
    return out
@sfx("dk_firecracker", "Patakha (firecracker)", CE)
def _():
    d = 1.8; out = at(d, (0, dist(hp(noise(0.3, 63), 150) * env_ad(0.3, 0.0003, 0.03) * 2, 3)), (0, kick(0.5, 120, 40, 0.1))); r = np.random.default_rng(72)
    for _ in range(30): out += at(d, (r.uniform(0.05, 1.2), hp(noise(0.01), 2500) * env_ad(0.01, 0.0002, 0.002) * r.uniform(0.1, 0.4)))
    return reverb(out, 1.2, 0.3)
@sfx("dk_ladi_crackers", "Ladi Crackers (string)", CE)
def _():
    d = 4.0; out = np.zeros(int(d * SR)); r = np.random.default_rng(64); s = 0
    while s < 3.7: out += at(d, (s, hp(noise(0.08), 300) * env_ad(0.08, 0.0003, 0.012) * r.uniform(0.5, 1))); s += r.uniform(0.03, 0.09)
    return reverb(out, 1.0, 0.25)
@sfx("dk_confetti_pop", "Confetti Popper", CE)
def _():
    d = 1.5; out = at(d, (0, bp(noise(0.2), 400, 5000) * env_ad(0.2, 0.0005, 0.03) * 1.3)); r = np.random.default_rng(65)
    for _ in range(40): out += at(d, (r.uniform(0.05, 1.3), hp(noise(0.02), 4000) * env_ad(0.02, 0.001, 0.005) * 0.15))
    return out
@sfx("dk_tada_fanfare", "Ta-Da Fanfare", CE)
def _():
    def br(f, d): return lp(osc(f, d, "saw") + osc(f * 1.003, d, "saw"), 3500) * env_lin(d, [(0, 0), (0.02, 1), (d - 0.05, 0.8), (d, 0)]) * 0.25
    return reverb(at(2.0, (0, br(523, 0.15)), (0.15, br(523, 0.15)), (0.3, br(784, 1.3) + br(659, 1.3) + br(1046, 1.3))), 1.5, 0.3)
@sfx("dk_dhol_beat", "Dhol Beat (bhangra)", CE)
def _():
    d = 4.0; out = np.zeros(int(d * SR)); bt = 0.25
    pat = ["D", "", "t", "D", "", "t", "D", "t"] * 2
    for i, p in enumerate(pat):
        s = i * bt
        if p == "D": out += at(d, (s, M(tom(85, 0.5) * 1.1, lp(noise(0.2), 600) * env_ad(0.2, 0.001, 0.03))))
        if p == "t": out += at(d, (s, bp(noise(0.12), 1500, 7000) * env_ad(0.12, 0.0005, 0.02) + osc(sweep(700, 450, 0.12), 0.12) * env_ad(0.12, 0.001, 0.03) * 0.5))
    return out
@sfx("dk_wedding_bells", "Wedding Bells", CE)
def _():
    d = 5.0; out = np.zeros(int(d * SR)); seq = [784, 659, 698, 523, 523, 698, 784, 659]
    for i, f in enumerate(seq): out += at(d, (i * 0.45, bell(f, 2.0, 1.2) * 0.4))
    return reverb(out, 2.0, 0.35)
@sfx("dk_temple_bell", "Temple Bell (ghanti)", CE)
def _(): d = 5.0; return reverb(bell(820, d, 2.0, ((1, 1), (2.32, .6), (4.25, .4), (6.63, .25))) * (1 + 0.1 * np.sin(2 * np.pi * 4 * t_(d))), 2.5, 0.3)
@sfx("dk_shankh", "Shankh (conch)", CE)
def _():
    d = 3.0; t = t_(d); f = 233 * (1 + 0.006 * np.sin(2 * np.pi * 5 * t)) * (1 + 0.03 * np.minimum(1, t / 0.4))
    x = bp(osc(f, d, "saw") + 0.4 * osc(f * 2, d, "saw"), 250, 2500) + 0.08 * bp(noise(d), 500, 2500)
    return reverb(x * env_lin(d, [(0, 0), (0.3, 0.8), (2.5, 1), (3, 0)]), 2.0, 0.3)
@sfx("dk_party_horn", "Party Horn", CE)
def _(): d = 0.8; return dist(bp(osc(sweep(380, 460, d), d, "saw"), 300, 3500) * env_lin(d, [(0, 0), (0.03, 1), (0.7, 1), (0.8, 0)]), 3) * 0.4
@sfx("dk_shehnai_stab", "Celebration Reed Stab", CE)
def _():
    d = 1.6; t = t_(d); f = 587 * (1 + 0.012 * np.sin(2 * np.pi * 6 * t))
    return reverb(bp(osc(f, d, "pulse25") + 0.5 * osc(f * 2, d, "saw"), 500, 5000) * env_lin(d, [(0, 0), (0.05, 0.6), (1.4, 0.6), (1.6, 0)]) * 0.5, 1.5, 0.3)
@sfx("dk_baraat_brass", "Baraat Brass Hit", CE)
def _():
    def br(f, d): return lp(osc(f, d, "saw") + osc(f * 1.004, d, "saw"), 3000) * env_lin(d, [(0, 0), (0.02, 1), (d - 0.05, 0.7), (d, 0)]) * 0.2
    return at(1.6, (0, br(392, 0.2) + br(494, 0.2)), (0.25, br(392, 0.2) + br(494, 0.2)), (0.5, br(587, 1.0) + br(784, 1.0) + br(494, 1.0)))
@sfx("dk_crowd_ooh", "Crowd Ooh (synth)", CE)
def _():
    d = 1.8; t = t_(d); out = np.zeros(int(d * SR)); r = np.random.default_rng(66)
    for _ in range(14): f = r.uniform(140, 320); out += lp(osc(f * (1 - 0.15 * np.minimum(1, t / 1.2)) * (1 + 0.01 * np.sin(2 * np.pi * r.uniform(4, 7) * t)), d, "saw"), 900) * 0.07
    return out * env_lin(d, [(0, 0), (0.2, 1), (1.4, 0.8), (1.8, 0)])

# ---- Music stings
@sfx("dk_harp_gliss", "Harp Glissando", MU)
def _():
    out = np.zeros(int(2.5 * SR)); scale = [262, 294, 330, 392, 440, 523, 587, 659, 784, 880, 1046, 1175, 1318, 1568]
    for i, f in enumerate(scale): out += at(2.5, (i * 0.045, pluck(f, 1.8, 0.998, i) * 0.4))
    return reverb(out, 1.5, 0.3)
@sfx("dk_guitar_strum", "Guitar Strum", MU)
def _():
    out = np.zeros(int(2.5 * SR))
    for i, f in enumerate([82.4, 110, 146.8, 196, 246.9, 329.6]): out += at(2.5, (i * 0.018, pluck(f, 2.4, 0.997, 10 + i) * 0.5))
    return out
@sfx("dk_piano_happy", "Happy Piano Jingle", MU)
def _():
    t2 = lambda f, d: sum(a * osc(f * h, d) for h, a in ((1, 1), (2, .35), (3, .12))) * env_ad(d, 0.003, 0.5)
    out = np.zeros(int(2.0 * SR))
    for i, f in enumerate([523, 659, 784, 1046, 784, 1046]): out += at(2.0, (i * 0.15, t2(f, 0.8) * 0.3))
    return out
@sfx("dk_sad_violin_sting", "Sad Strings Sting", MU)
def _():
    d = 3.0; t = t_(d); x = sum(lp(osc(f * (1 + 0.004 * np.sin(2 * np.pi * 5.5 * t)), d, "saw"), 2500) for f in (220, 261.6, 329.6))
    return reverb(x * env_lin(d, [(0, 0), (0.5, 0.35), (2.4, 0.3), (3, 0)]), 2.0, 0.4)
@sfx("dk_jazz_sting", "Jazz Sting", MU)
def _():
    t2 = lambda f, d: sum(a * osc(f * h, d) for h, a in ((1, 1), (2, .3))) * env_ad(d, 0.004, 0.6)
    return at(1.6, (0, M(sum(t2(f, 1.5) for f in (261.6, 329.6, 392, 493.9)) * 0.2, hat(0.6, True) * 0.3)))
@sfx("dk_ukulele_jingle", "Ukulele Jingle", MU)
def _():
    out = np.zeros(int(2.4 * SR)); seq = [(0, [392, 523, 659]), (0.3, [392, 523, 659]), (0.6, [440, 587, 698]), (1.0, [392, 523, 659, 784])]
    for s, ch in seq:
        for j, f in enumerate(ch): out += at(2.4, (s + j * 0.012, pluck(f, 1.2, 0.995, j) * 0.35))
    return out
@sfx("dk_lose_jingle", "Lose Jingle", MU)
def _():
    out = np.zeros(int(1.8 * SR))
    for i, f in enumerate([392, 370, 349, 330]): out += at(1.8, (i * 0.3, pluck(f, 0.5 if i < 3 else 1.0, 0.994, i) * 0.6))
    return out
@sfx("dk_epic_fanfare", "Epic Fanfare", MU)
def _():
    def br(f, d): return lp(osc(f, d, "saw") + osc(f * 1.003, d, "saw") + osc(f / 2, d, "saw") * 0.5, 2500) * env_lin(d, [(0, 0), (0.04, 1), (d - 0.1, 0.8), (d, 0)]) * 0.15
    return reverb(at(3.0, (0, br(392, 0.3)), (0.3, br(523, 0.3)), (0.6, br(659, 0.3)), (0.9, br(784, 1.9) + br(523, 1.9)), (0.9, kick(1.0, 100, 40, 0.3))), 2.0, 0.35)
@sfx("dk_lofi_chord", "Lo-fi Chord", MU)
def _():
    d = 3.0; t = t_(d); x = sum(osc(f * (1 + 0.003 * np.sin(2 * np.pi * 0.8 * t)), d, "tri") for f in (174.6, 220, 261.6, 329.6))
    return lp(x * env_ad(d, 0.01, 1.2) * 0.25, 1800) + 0.02 * lp(noise(d), 4000)
@sfx("dk_edm_drop_hit", "EDM Drop Hit", MU)
def _(): d = 2.0; return dist(kick(d, 160, 40, 0.45) * 1.2, 2) + lp(sum(osc(f, d, "saw") for f in (55, 55.3, 110.6)), 600) * env_ad(d, 0.005, 0.5) * 0.3
@sfx("dk_beat_loop_hiphop", "Hip-hop Beat (4 bars)", MU)
def _():
    d = 6.4; out = np.zeros(int(d * SR)); b = 0.4
    for bar in range(4):
        o = bar * 4 * b
        out += at(d, (o, kick()), (o + 1.5 * b, kick() * 0.8), (o + 2.5 * b, kick() * 0.7), (o + b, snare()), (o + 3 * b, snare()))
        for k in range(8): out += at(d, (o + k * b / 2, hat() * 0.5))
    return out
@sfx("dk_beat_loop_upbeat", "Upbeat Pop Beat (4 bars)", MU)
def _():
    d = 4.8; out = np.zeros(int(d * SR)); b = 0.3
    for bar in range(4):
        o = bar * 4 * b
        for k in range(4): out += at(d, (o + k * b, kick() * 0.9))
        out += at(d, (o + b, clap(0.3, bar)), (o + 3 * b, clap(0.3, bar + 5)))
        for k in range(4): out += at(d, (o + k * b + b / 2, hat(0.1, True) * 0.4))
    return out

# ---- Everyday / foley
@sfx("dk_footsteps", "Footsteps", FO)
def _():
    d = 4.0; out = np.zeros(int(d * SR)); r = np.random.default_rng(67)
    for i, s in enumerate(np.arange(0, 3.8, 0.5)): out += at(d, (s + r.uniform(0, 0.02), M(lp(noise(0.12), 1500) * env_ad(0.12, 0.002, 0.03) * 0.8, kick(0.1, 120, 60, 0.02) * 0.4)))
    return out
@sfx("dk_door_knock", "Door Knock", FO)
def _():
    k = lambda: bell(240, 0.25, 0.05, ((1, 1), (2.3, .3))) + bp(noise(0.25), 300, 2000) * env_ad(0.25, 0.0005, 0.01)
    return at(1.2, (0, k()), (0.22, k()), (0.44, k()))
@sfx("dk_clock_tick", "Clock Ticking", FO)
def _():
    d = 4.0; out = np.zeros(int(d * SR))
    for i, s in enumerate(np.arange(0, 3.9, 0.5)): out += at(d, (s, bp(noise(0.02), 2500 if i % 2 else 1800, 7000) * env_ad(0.02, 0.0003, 0.004)))
    return out
@sfx("dk_camera_shutter", "Camera Shutter", FO)
def _(): c = lambda f: bp(noise(0.05), f, 9000) * env_ad(0.05, 0.0003, 0.008); return at(0.35, (0, c(1500)), (0.12, c(2500) * 0.8))
@sfx("dk_cash_register", "Cash Drawer", FO)
def _(): return at(1.4, (0, bp(noise(0.3), 300, 3000) * env_ad(0.3, 0.002, 0.08)), (0.25, bell(2200, 1.0, 0.4) * 0.6), (0.27, bell(2750, 1.0, 0.35) * 0.4))
@sfx("dk_phone_vibrate", "Phone Vibrate", FO)
def _(): d = 1.6; t = t_(d); return lp(osc(170, d, "square"), 400) * 0.4 * ((t % 0.8) < 0.45)
@sfx("dk_zipper", "Zipper", FO)
def _():
    d = 0.8; out = np.zeros(int(d * SR))
    for s in np.arange(0, 0.75, 0.008): out += at(d, (s, bp(noise(0.006), 2000, 8000) * env_ad(0.006, 0.0002, 0.001) * 0.5))
    return out
@sfx("dk_paper_rustle", "Paper Rustle", FO)
def _(): d = 1.2; t = t_(d); return bp(noise(d, 68), 1500, 9000) * (0.3 + 0.7 * np.abs(np.sin(2 * np.pi * 3 * t)) ** 3) * 0.6
@sfx("dk_page_turn", "Page Turn", FO)
def _(): d = 0.6; return whoosh_core(d, 1500, None, 6000, 0.3, 69) * 0.7 + at(d, (0.4, hp(noise(0.04), 3000) * env_ad(0.04, 0.001, 0.01)))[: int(d * SR)]
@sfx("dk_car_horn", "Car Horn (beep beep)", FO)
def _(): h = lambda d: lp(osc(415, d, "square") + osc(523, d, "square"), 2500) * 0.25 * env_lin(d, [(0, 0), (0.01, 1), (d - 0.01, 1), (d, 0)]); return at(0.8, (0, h(0.18)), (0.28, h(0.4)))
@sfx("dk_bike_bell", "Cycle Bell", FO)
def _(): r = bell(2400, 0.6, 0.25, ((1, 1), (1.6, .6), (2.9, .3))); return at(1.0, (0, r), (0.12, r * 0.8))
@sfx("dk_pour_drink", "Pouring Drink", FO)
def _():
    d = 2.0; x = bp(noise(d, 70), 600, 4000) * 0.3; r = np.random.default_rng(71)
    for _ in range(60): L = 0.03; f = r.uniform(500, 1500) + 600 * r.uniform(0, 1); x += at(d, (r.uniform(0, 1.8), osc(sweep(f, f * 1.3, L), L) * env_ad(L, 0.002, 0.008) * 0.2))
    return x * env_lin(d, [(0, 0), (0.1, 1), (1.8, 1), (2, 0)])
@sfx("dk_kiss", "Kiss (mwah)", FO)
def _(): d = 0.3; return bp(noise(d), 800, 5000) * env_ad(d, 0.002, 0.02) + osc(sweep(500, 900, d), d) * env_ad(d, 0.005, 0.04) * 0.5
@sfx("dk_snore", "Snore", FO)
def _():
    d = 3.2; t = t_(d); e = np.clip(np.sin(2 * np.pi * t / 3.2) * 1.3, 0, 1)
    return lp(osc(70 * (1 + 0.2 * np.sin(2 * np.pi * 30 * t)), d, "saw") + 0.3 * noise(d), 800) * e * 0.5


# ------------------------------------------------------------------ render
def render(out_dir):
    os.makedirs(out_dir, exist_ok=True)
    from scipy.io import wavfile
    meta = []; seen = set(); names = set()
    for id_, name, cat, fn in LIB:
        assert id_ not in seen, id_; assert name not in names, name
        seen.add(id_); names.add(name)
        try: x = np.asarray(fn(), dtype=np.float64)
        except Exception as e: print("FAIL", id_, repr(e)[:150]); continue
        if x.ndim == 1: x = x[:, None]
        x = np.nan_to_num(x)
        # trim trailing silence (-60 dB) and normalise to -1 dBFS
        peak = np.max(np.abs(x)) + 1e-12; x = x / peak
        loud = np.where(np.max(np.abs(x), 1) > 0.001)[0]
        end = min(len(x), (loud[-1] if len(loud) else len(x)) + int(0.05 * SR))
        x = x[:end] * 0.89
        x = np.stack([fade(x[:, c].copy(), 0.001, 0.02) for c in range(x.shape[1])], 1)
        wavfile.write(os.path.join(out_dir, id_ + ".wav"), SR, (x * 32767).astype(np.int16))
        meta.append(dict(id=id_, name=name, cat=cat, durMs=int(len(x) * 1000 / SR), ch=x.shape[1]))
        print(f"{id_:28s} {cat:22s} {len(x) / SR:5.2f}s")
    json.dump(meta, open(os.path.join(out_dir, "synth.json"), "w"), indent=1)
    print(len(meta), "sounds")


if __name__ == "__main__":
    render(sys.argv[1] if len(sys.argv) > 1 else "/tmp/dk_sfx")
