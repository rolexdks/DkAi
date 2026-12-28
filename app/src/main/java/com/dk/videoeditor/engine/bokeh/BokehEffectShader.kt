package com.dk.videoeditor.engine.bokeh

import com.dk.videoeditor.engine.effects.EffectPrelude
import kotlin.math.pow

/**
 * DSLR bokeh engine (GLSL ES 2.0). This is not a Gaussian blur:
 *
 * 0. 1/8-resolution highlight prefilter ([PREFILTER_MAIN]) so tiny lights are never missed by the taps.
 * 1. Half-resolution pass ([BLUR_MAIN]): a golden-angle spiral gather (64 taps) whose kernel is the
 *    lens aperture shape (circle / hexagon / heart / star). Every tap is weighted exponentially by how far
 *    it is above the highlight threshold BEFORE averaging, so small bright lights bloom into full shaped
 *    discs with a brighter rim (like real lens bokeh) while normal areas just go soft. Optional chromatic
 *    edge samples red / blue at slightly different radii. In portrait mode taps that land on the person
 *    are skipped (subject separation: the person never smears into the background, no halo).
 * 2. Full-resolution pass ([COMPOSITE_MAIN]): the half-res bokeh is upscaled and composited under the
 *    full-res sharp person through a feathered (smoothstep, ~3 px) body mask. Floating overlay mode draws
 *    procedural light orbs ([BokehOverlayBlender]) with Screen or Add blend instead.
 *
 * Uses the effect prelude contract (tex(), body(), luma(), uRes, uTime, uMix…), so preview and export run
 * exactly the same code.
 */
object BokehEffectShader {
    const val SHAPE_CIRCLE = 0
    const val SHAPE_HEXAGON = 1
    const val SHAPE_HEART = 2
    const val SHAPE_STAR = 3

    /** Blur radius (fraction of the short side of the frame) for a lens aperture f/1.4..f/8. */
    fun radiusFor(aperture: Float): Float {
        val f = aperture.coerceIn(1.4f, 8f)
        return 0.06f * (1.4f / f).pow(1.1f)
    }

    /** Feathered mask edge in uv units (about 3 px at the output size, never below 2 px or above 4 px). */
    fun featherUv(outW: Int, outH: Int): Pair<Float, Float> {
        val px = (minOf(outW, outH) / 360f).coerceIn(2f, 4f)
        return px / outW.coerceAtLeast(1) to px / outH.coerceAtLeast(1)
    }

    /** Aperture shapes as soft coverage 0..1 of a point p in kernel space (unit disc, +y = up). */
    const val SHAPES = """
uniform float uShape;
float dkStar5(vec2 p, float r, float rf) {
    vec2 k1 = vec2(0.809016994375, -0.587785252292);
    vec2 k2 = vec2(-k1.x, k1.y);
    p.x = abs(p.x);
    p -= 2.0 * max(dot(k1, p), 0.0) * k1;
    p -= 2.0 * max(dot(k2, p), 0.0) * k2;
    p.x = abs(p.x);
    p.y -= r;
    vec2 ba = rf * vec2(-k1.y, k1.x) - vec2(0.0, 1.0);
    float h = clamp(dot(p, ba) / dot(ba, ba), 0.0, r);
    return length(p - ba * h) * sign(p.y * ba.x - p.x * ba.y);
}
float dkShape(vec2 p, float soft) {
    if (uShape < 0.5) return 1.0 - smoothstep(1.0 - soft, 1.0, length(p));
    if (uShape < 1.5) {
        vec2 q = abs(p);
        float d = max(q.x * 0.866025 + q.y * 0.5, q.y);
        return 1.0 - smoothstep(0.92 - soft, 0.92, d);
    }
    if (uShape < 2.5) {
        vec2 q = vec2(p.x * 1.22, p.y * 1.22 + 0.16);
        float a = q.x * q.x + q.y * q.y - 1.0;
        float f = a * a * a - q.x * q.x * q.y * q.y * q.y;
        return 1.0 - smoothstep(-soft * 0.6, soft * 0.6, f);
    }
    float d = dkStar5(p, 0.98, 0.46);
    return 1.0 - smoothstep(-soft * 0.5, soft * 0.5, d);
}
"""

    /**
     * 1/8-resolution highlight prefilter: keeps the brightest background pixel around every 8x8 block (14 px footprint), so even a
     * 1-2 px street light is found by the sparse lens taps and blooms into a full, smooth disc (no dotted pattern).
     */
    const val PREFILTER_MAIN = """
uniform vec2 uSrcPx;
uniform float uThr;
uniform float uPortrait;
void main() {
    bool portrait = uPortrait > 0.5 && uHasMask > 0.5;
    vec3 best = vec3(0.0);
    float bl = -1.0;
    vec3 avg = vec3(0.0);
    for (int y = 0; y < 4; y++) {
        for (int x = 0; x < 4; x++) {
            vec2 su = vUv + (vec2(float(x), float(y)) - 1.5) * 4.0 * uSrcPx;
            vec3 c = tex(su);
            float l = luma(c) * (portrait ? 1.0 - body(su) : 1.0);
            avg += c;
            if (l > bl) { bl = l; best = c; }
        }
    }
    avg /= 16.0;
    gl_FragColor = vec4(mix(avg, best, smoothstep(uThr - 0.1, uThr + 0.05, bl)), 1.0);
}
"""

    /** Half-resolution lens blur with highlight bloom. */
    const val BLUR_MAIN = """
uniform sampler2D uHi;
uniform float uRadius;
uniform float uGlow;
uniform float uThr;
uniform float uChroma;
uniform float uPortrait;
void main() {
    float s = min(uRes.x, uRes.y);
    vec2 px = vec2(s / uRes.x, s / uRes.y);
    vec3 acc = vec3(0.0);
    float ws = 0.0;
    vec3 hsum = vec3(0.0);
    float cnt = 0.0;
    bool portrait = uPortrait > 0.5 && uHasMask > 0.5;
    // per-pixel spiral rotation (static, not animated): no visible tap pattern, just fine grain that the upscale hides
    float rot = hash(floor(vUv * uRes * 2.0)) * 6.2831853;
    for (int i = 0; i < 64; i++) {
        float fi = float(i) + 0.5;
        float rr = sqrt(fi / 64.0);
        float a = fi * 2.39996323 + rot;
        vec2 k = vec2(cos(a), sin(a)) * rr;
        float sw = dkShape(k, 0.12);
        if (sw < 0.002) continue;
        // gather with the mirrored kernel, so a bright point spreads into the (upright) aperture shape
        vec2 o = -k * uRadius * px;
        vec2 su = vUv + o;
        vec3 c;
        if (uChroma > 0.001) {
            c.r = tex(vUv + o * (1.0 + uChroma * 0.3)).r;
            c.g = tex(su).g;
            c.b = tex(vUv + o * (1.0 - uChroma * 0.3)).b;
        } else {
            c = tex(su);
        }
        float bg = portrait ? 1.0 - body(su) : 1.0;
        // highlights come from the prefiltered (dilated) texture, normal detail from the full-res frame
        vec3 hc = texture2D(uHi, su).rgb;
        if (uChroma > 0.001) {
            hc.r = texture2D(uHi, vUv + o * (1.0 + uChroma * 0.3)).r;
            hc.b = texture2D(uHi, vUv + o * (1.0 - uChroma * 0.3)).b;
        }
        float h = max(luma(hc) - uThr, 0.0) / max(1.0 - uThr, 0.02);
        c = mix(c, hc, smoothstep(0.0, 0.3, h));
        // exponential highlight weighting before averaging = blooming discs
        float hw = 1.0 + uGlow * (exp(4.0 * h) - 1.0) * 2.2;
        // real lens discs are a little brighter at the rim
        float rim = 1.0 + 0.4 * uGlow * h * smoothstep(0.55, 1.0, rr);
        float w = sw * bg * hw * rim;
        acc += c * w;
        ws += w;
        hsum += hc * (h * sw * bg);
        cnt += sw;
    }
    vec3 base = tex(vUv);
    vec3 b = ws > 0.05 ? acc / ws : base;
    // light energy: discs glow brighter the more highlight falls inside the aperture
    b += uGlow * 1.6 * hsum / max(cnt, 1.0);
    gl_FragColor = vec4(b, 1.0);
}
"""

    /** Full-resolution composite: sharp person over the upscaled bokeh, or the floating light orbs. */
    const val COMPOSITE_MAIN = """
uniform sampler2D uBokeh;
uniform vec2 uBokehPx;
uniform float uPortrait;
uniform float uOverlay;
uniform vec2 uFeather;
float dkFeather(vec2 uv) {
    vec2 d = uFeather;
    float m = body(uv) * 4.0;
    m += body(uv + vec2(d.x, 0.0)) + body(uv - vec2(d.x, 0.0)) + body(uv + vec2(0.0, d.y)) + body(uv - vec2(0.0, d.y));
    m += (body(uv + d) + body(uv - d) + body(uv + vec2(d.x, -d.y)) + body(uv + vec2(-d.x, d.y))) * 0.5;
    return smoothstep(0.2, 0.8, m / 10.0);
}
void main() {
    vec3 sharp = tex(vUv);
    vec3 o;
    if (uOverlay > 0.5) {
        o = dkOrbBlend(sharp, dkOrbs(vUv));
    } else {
        // small tent filter while upscaling the half-res bokeh: removes the sampling grain
        vec2 hp = 1.5 * uBokehPx;
        vec3 bl = texture2D(uBokeh, vUv).rgb * 0.36
            + (texture2D(uBokeh, vUv + vec2(hp.x, hp.y)).rgb + texture2D(uBokeh, vUv + vec2(-hp.x, hp.y)).rgb
             + texture2D(uBokeh, vUv + vec2(hp.x, -hp.y)).rgb + texture2D(uBokeh, vUv - hp).rgb) * 0.16;
        float m = (uPortrait > 0.5 && uHasMask > 0.5) ? dkFeather(vUv) : 0.0;
        o = mix(bl, sharp, m);
    }
    gl_FragColor = vec4(mix(sharp, clamp(o, 0.0, 1.0), clamp(uMix, 0.0, 1.0)), 1.0);
}
"""

    val prefilterProgram: String get() = EffectPrelude.CODE + "\n" + PREFILTER_MAIN
    val blurProgram: String get() = EffectPrelude.CODE + "\n" + SHAPES + BLUR_MAIN
    val compositeProgram: String get() = EffectPrelude.CODE + "\nuniform float uMix;\n" + SHAPES + BokehOverlayBlender.ORBS + COMPOSITE_MAIN
}
