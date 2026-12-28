package com.dk.videoeditor.engine.effects

/**
 * Effects that ship inside the app (work offline, no download). Same GLSL contract as the library:
 * `vec3 fx(vec2 uv)` on top of [EffectPrelude].
 */
object BuiltinEffects {
    /** One-tap DSLR background blur (portrait mode): person stays sharp, background gets a smooth lens blur. */
    const val BG_BLUR = "dk_bg_blur"

    /**
     * DSLR bokeh engine (portrait / full-frame / floating orbs). Rendered by the dedicated two-pass
     * engine in com.dk.videoeditor.engine.bokeh; the code here is only the safe fallback if that fails to compile.
     */
    const val BOKEH = "dk_bokeh"

    val ids = setOf(BG_BLUR, BOKEH)

    fun code(id: String): String? = when (id) {
        BG_BLUR, BOKEH -> BG_BLUR_CODE
        else -> null
    }

    // Golden-angle disc ("lens") blur. Samples that land on the person are skipped, so the person never
    // bleeds into the background (no halo). Bright spots get a little extra weight = soft bokeh.
    private const val BG_BLUR_CODE = """
vec3 fx(vec2 uv) {
    float r = mix(3.0, 30.0, uK) * (min(uRes.x, uRes.y) / 720.0);
    vec3 acc = vec3(0.0); float wsum = 0.0;
    for (int i = 0; i < 40; i++) {
        float fi = float(i) + 0.5;
        float rr = sqrt(fi / 40.0) * r;
        float a = fi * 2.39996323;
        vec2 o = vec2(cos(a), sin(a)) * rr / uRes;
        vec2 s = uv + o;
        vec3 c = tex(s);
        float bg = 1.0 - body(s);
        float l = luma(c);
        float w = bg * (1.0 + 2.5 * l * l * l * l);
        acc += c * w; wsum += w;
    }
    vec3 base = tex(uv);
    vec3 b = wsum > 0.05 ? acc / wsum : base;
    return b;
}
"""
}
