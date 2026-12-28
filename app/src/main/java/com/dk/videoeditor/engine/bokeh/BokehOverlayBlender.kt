package com.dk.videoeditor.engine.bokeh

/**
 * Mode 2 "Floating overlay": procedural out-of-focus light orbs drawn in the shader (no video file, works
 * offline, any resolution). Three depth layers drift slowly upwards with a gentle sway and twinkle; every
 * orb uses the chosen aperture shape with a soft edge and a brighter rim, plus the chromatic fringe.
 * Blended over the video with Screen (soft, never clips) or Add (brighter).
 */
object BokehOverlayBlender {
    const val TINT_WARM_GOLD = 0
    const val TINT_COOL_BLUE = 1
    const val TINT_RAINBOW = 2
    const val BLEND_SCREEN = 0
    const val BLEND_ADD = 1

    val tintNames = listOf("गर्म सुनहरा", "ठंडा नीला", "रेनबो")
    val blendNames = listOf("Screen", "Add")

    const val ORBS = """
uniform float uTint;
uniform float uOrbOpacity;
uniform float uDensity;
uniform float uBlendMode;
uniform float uOrbChroma;
vec3 dkTint(float seed) {
    if (uTint < 0.5) return mix(vec3(1.0, 0.84, 0.48), vec3(1.0, 0.63, 0.30), seed);
    if (uTint < 1.5) return mix(vec3(0.45, 0.74, 1.0), vec3(0.62, 0.56, 1.0), seed);
    return hue(seed + uTime * 0.03);
}
vec3 dkOrbs(vec2 uv) {
    vec2 p = toC(uv);
    vec3 acc = vec3(0.0);
    for (int L = 0; L < 3; L++) {
        float fl = float(L);
        float cell = mix(0.36, 0.15, fl * 0.5);
        float spd = 0.018 + 0.012 * fl;
        vec2 q = p / cell + vec2(fl * 7.31, fl * 3.17 - uTime * spd / cell);
        vec2 id = floor(q);
        vec2 f = fract(q) - 0.5;
        float h1 = hash(id + fl * 11.0);
        if (h1 > 0.12 + 0.83 * uDensity) continue;
        float h2 = hash(id * 1.7 + 3.1 + fl);
        float h3 = hash(id * 2.3 + 9.4 - fl);
        float rad = mix(0.16, 0.30, h2) * mix(1.0, 0.8, fl * 0.5);
        float room = 0.5 - rad - 0.06;
        vec2 c = (vec2(h3, h2) - 0.5) * 2.0 * max(room, 0.0);
        c.x += sin(uTime * 0.45 + h1 * 6.283) * 0.06;
        vec2 lp = (f - c) / rad;
        float soft = mix(0.45, 0.2, fl * 0.5);
        float cr = dkShape(lp * (1.0 + uOrbChroma), soft);
        float cg = dkShape(lp, soft);
        float cb = dkShape(lp * (1.0 - uOrbChroma), soft);
        if (cr + cg + cb < 0.003) continue;
        float rim = 0.55 + 0.45 * smoothstep(0.35, 0.95, length(lp));
        float tw = 0.72 + 0.28 * sin(uTime * (0.8 + h2) + h3 * 20.0);
        float br = mix(0.55, 0.9, fl * 0.5) * tw * rim;
        acc += dkTint(h3) * vec3(cr, cg, cb) * br;
    }
    return acc;
}
vec3 dkOrbBlend(vec3 base, vec3 orbs) {
    vec3 o = clamp(orbs * uOrbOpacity * (0.6 + 0.8 * uK), 0.0, 1.0);
    return uBlendMode < 0.5 ? 1.0 - (1.0 - base) * (1.0 - o) : base + o;
}
"""
}
