package com.dk.videoeditor.engine.opengl

/**
 * GLSL ES 1.00 shader that blends two already-composited frames (uFrom = outgoing clip,
 * uTo = incoming clip) for the 2D cut transitions. [uP] runs 0..1, the cut is at 0.5.
 * Type ids match [com.dk.videoeditor.model.TransitionType.id].
 */
object TransitionShader {
    /** Shader specialised for one type id (constant branch, so the compiler drops every other transition). */
    fun forType(id: Int): String = cache.getOrPut(id) { specialise(id) }

    private val cache = HashMap<Int, String>()
    private val header = Regex("""^    (\} else )?if \(((?:t == \d+)(?: \|\| t == \d+)*)\) \{.*$""")

    /**
     * Keeps only the branch of [id] from the long `if (t == 1) .. else if (t == 58) .. else` chain.
     * The chain is 50+ nested else-ifs, which overflows the GLSL parser stack on some GPUs
     * ("memory exhausted"), so one transition never compiled and the whole export failed.
     */
    private fun specialise(id: Int): String {
        val lines = FRAGMENT.lines()
        val first = lines.indexOfFirst { header.matches(it) && !it.trimStart().startsWith("}") }
        val elseAt = lines.indexOfFirst { it == "    } else {" }
        if (first < 0 || elseAt < 0) return "#define DK_TT $id\n" + FRAGMENT
        val end = (elseAt + 1 until lines.size).first { lines[it] == "    }" }
        // branch starts (index, ids)
        val starts = (first until elseAt).mapNotNull { i ->
            header.matchEntire(lines[i])?.let { m -> i to Regex("\\d+").findAll(m.groupValues[2]).map { it.value.toInt() }.toSet() }
        }
        val k = starts.indexOfFirst { id in it.second }
        val body = if (k >= 0) {
            val to = if (k + 1 < starts.size) starts[k + 1].first else elseAt
            lines.subList(starts[k].first + 1, to)
        } else lines.subList(elseAt + 1, end)
        val out = ArrayList<String>()
        out += "#define DK_TT $id"
        out += lines.subList(0, first)
        out += "    {"
        out += body
        out += "    }"
        out += lines.subList(end + 1, lines.size)
        return out.joinToString("\n")
    }

    /**
     * The full shader, kept in three pieces: one string constant over 64 KB breaks the Kotlin/JVM compiler
     * ("ByteVector.putUTF8"), and joining at runtime keeps it out of the constant pool.
     */
    val FRAGMENT: String by lazy { listOf(FRAG_A, FRAG_B, FRAG_C).joinToString("") }

    private const val FRAG_A = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUv;
uniform sampler2D uFrom;
uniform sampler2D uTo;
uniform float uP;
uniform float uType;
uniform float uRatio;

bool outside(vec2 uv) { return uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0; }
vec4 getFrom(vec2 uv) { return outside(uv) ? vec4(0.0, 0.0, 0.0, 1.0) : texture2D(uFrom, uv); }
vec4 getTo(vec2 uv) { return outside(uv) ? vec4(0.0, 0.0, 0.0, 1.0) : texture2D(uTo, uv); }
vec4 fromC(vec2 uv) { return texture2D(uFrom, clamp(uv, vec2(0.0), vec2(1.0))); }
vec4 toC(vec2 uv) { return texture2D(uTo, clamp(uv, vec2(0.0), vec2(1.0))); }
float hash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }
float ease(float t) { return t * t * (3.0 - 2.0 * t); }
float vnoise(vec2 p) {
    vec2 i = floor(p); vec2 f = fract(p); f = f * f * (3.0 - 2.0 * f);
    float a = hash(i); float b = hash(i + vec2(1.0, 0.0)); float c2 = hash(i + vec2(0.0, 1.0)); float d = hash(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c2, d, f.x), f.y);
}
float fbm(vec2 p) { return 0.5 * vnoise(p) + 0.3 * vnoise(p * 2.1) + 0.2 * vnoise(p * 4.3); }
float bounceOut(float t) {
    if (t < 1.0 / 2.75) return 7.5625 * t * t;
    if (t < 2.0 / 2.75) { t -= 1.5 / 2.75; return 7.5625 * t * t + 0.75; }
    if (t < 2.5 / 2.75) { t -= 2.25 / 2.75; return 7.5625 * t * t + 0.9375; }
    t -= 2.625 / 2.75; return 7.5625 * t * t + 0.984375;
}
vec2 rot(vec2 v, float a) { float c = cos(a); float s = sin(a); return vec2(c * v.x - s * v.y, s * v.x + c * v.y); }

void main() {
    vec2 uv = vUv;
    float p = clamp(uP, 0.0, 1.0);
    float q = p;                             // easing is applied per cut on the CPU
    float r = 1.0 - abs(p * 2.0 - 1.0);      // 0 -> 1 (at the cut) -> 0
    vec2 c = vec2(0.5);
    vec2 asp = vec2(uRatio, 1.0);
    int t = DK_TT;
    vec4 col;
    if (t == 1) {                              // dissolve
        col = mix(fromC(uv), toC(uv), q);
    } else if (t == 2) {                       // fade through black
        col = p < 0.5 ? mix(fromC(uv), vec4(0.0, 0.0, 0.0, 1.0), ease(p * 2.0))
                      : mix(vec4(0.0, 0.0, 0.0, 1.0), toC(uv), ease(p * 2.0 - 1.0));
    } else if (t == 3) {                       // white flash
        vec4 base = mix(fromC(uv), toC(uv), smoothstep(0.45, 0.55, p));
        col = mix(base, vec4(1.0), pow(r, 1.6));
    } else if (t == 4) {                       // slide left (push)
        vec2 a = uv + vec2(q, 0.0);
        col = a.x < 1.0 ? fromC(a) : toC(a - vec2(1.0, 0.0));
    } else if (t == 5) {                       // slide right
        vec2 a = uv - vec2(q, 0.0);
        col = a.x >= 0.0 ? fromC(a) : toC(a + vec2(1.0, 0.0));
    } else if (t == 6) {                       // slide up
        vec2 a = uv - vec2(0.0, q);
        col = a.y >= 0.0 ? fromC(a) : toC(a + vec2(0.0, 1.0));
    } else if (t == 7) {                       // slide down
        vec2 a = uv + vec2(0.0, q);
        col = a.y < 1.0 ? fromC(a) : toC(a - vec2(0.0, 1.0));
    } else if (t == 8) {                       // soft wipe left -> right
        float e = 0.08;
        float m = 1.0 - smoothstep(q * (1.0 + e) - e, q * (1.0 + e), uv.x);
        col = mix(fromC(uv), toC(uv), m);
    } else if (t == 9) {                       // circle (iris) open
        float d = length((uv - c) * asp);
        float R = q * length(asp) * 0.5 * 1.02;
        float m = 1.0 - smoothstep(R - 0.015, R + 0.015, d);
        col = mix(fromC(uv), toC(uv), m);
    } else if (t == 10) {                      // zoom in
        vec4 a = fromC(c + (uv - c) / (1.0 + q * 2.0));
        vec4 b = toC(c + (uv - c) / (1.0 + (1.0 - q) * 0.6));
        col = mix(a, b, smoothstep(0.35, 0.65, p));
    } else if (t == 11) {                      // zoom out
        vec4 a = getFrom(c + (uv - c) * (1.0 + q * 1.5));
        vec4 b = toC(c + (uv - c) * (0.45 + 0.55 * q));
        col = mix(a, b, smoothstep(0.35, 0.65, p));
    } else if (t == 12) {                      // spin
        float k = p < 0.5 ? ease(p * 2.0) : ease(2.0 - p * 2.0);
        vec2 d = (uv - c) * asp;
        d = rot(d, (p < 0.5 ? 1.0 : -1.0) * k * 3.14159) * (1.0 + k * 1.5);
        vec2 s = d / asp + c;
        col = mix(getFrom(s), getTo(s), smoothstep(0.47, 0.53, p));
    } else if (t == 13) {                      // blur
        float amt = r * 0.03;
        vec4 a = vec4(0.0);
        vec4 b = vec4(0.0);
        for (int i = -2; i <= 2; i++) {
            for (int j = -2; j <= 2; j++) {
                vec2 o = vec2(float(i) / uRatio, float(j)) * amt * 0.5;
                a += fromC(uv + o);
                b += toC(uv + o);
            }
        }
        col = mix(a / 25.0, b / 25.0, smoothstep(0.3, 0.7, p));
    } else if (t == 14) {                      // glitch
        float seed = floor(p * 24.0);
        float band = floor(uv.y * 18.0);
        float sh = (hash(vec2(band, seed)) - 0.5) * 0.3 * r * step(0.45, hash(vec2(seed, band * 1.7)));
        vec2 a = vec2(uv.x + sh, uv.y);
        float sp = 0.025 * r;
        vec4 A = vec4(fromC(a + vec2(sp, 0.0)).r, fromC(a).g, fromC(a - vec2(sp, 0.0)).b, 1.0);
        vec4 B = vec4(toC(a + vec2(sp, 0.0)).r, toC(a).g, toC(a - vec2(sp, 0.0)).b, 1.0);
        col = p < 0.5 ? A : B;
    } else if (t == 15) {                      // pixelate
        float sq = max(r * 0.07, 0.0008);
        vec2 cs = vec2(sq / uRatio, sq);
        vec2 g = (floor(uv / cs) + 0.5) * cs;
        col = mix(fromC(g), toC(g), smoothstep(0.45, 0.55, p));
    } else if (t == 16) {                      // doorway
        float h = q * 0.5;
        vec4 b = getTo(c + (uv - c) / (0.75 + 0.25 * q));
        if (uv.x < 0.5 - h) col = fromC(uv + vec2(h, 0.0));
        else if (uv.x > 0.5 + h) col = fromC(uv - vec2(h, 0.0));
        else col = b;
    } else if (t == 17) {                      // swirl
        vec2 d = (uv - c) * asp;
        float R = 0.5 * length(asp);
        float l = length(d);
        if (l < R) { float k = (R - l) / R; d = rot(d, k * k * r * 9.0); }
        vec2 s = d / asp + c;
        col = mix(fromC(s), toC(s), smoothstep(0.4, 0.6, p));
    } else if (t == 18) {                      // heart opens
        vec2 d = (uv - c) * asp;
        float s = max(q * 2.3, 0.0001);
        vec2 h = d / s * 1.25 + vec2(0.0, 0.15);
        float a2 = h.x * h.x + h.y * h.y - 1.0;
        float f = a2 * a2 * a2 - h.x * h.x * h.y * h.y * h.y;
        float m = q < 0.001 ? 0.0 : 1.0 - smoothstep(-0.02, 0.02, f);
        col = mix(fromC(uv), toC(uv), m);
    } else if (t == 19) {                      // star opens
        vec2 d = (uv - c) * asp;
        float a = atan(d.y, d.x) - 1.5708;
        float R = q * 2.4 * (0.42 + 0.58 * pow(abs(cos(2.5 * a)), 4.0));
        float m = 1.0 - smoothstep(R - 0.01, R + 0.01, length(d));
        col = mix(fromC(uv), toC(uv), m);
    } else if (t == 20) {                      // diamond opens
        vec2 d = abs((uv - c) * asp);
        float R = q * 1.45;
        col = mix(fromC(uv), toC(uv), 1.0 - smoothstep(R - 0.01, R + 0.01, d.x + d.y));
    } else if (t == 21) {                      // clock wipe (clockwise from 12)
        vec2 d = (uv - c) * asp;
        float a = atan(d.x, d.y);
        if (a < 0.0) a += 6.28318;
        col = mix(fromC(uv), toC(uv), 1.0 - smoothstep(q * 6.2832 - 0.03, q * 6.2832, a));
    } else if (t == 22) {                      // blinds
        float f = fract((1.0 - uv.y) * 10.0);
        col = f < q ? toC(uv) : fromC(uv);
    } else if (t == 23) {                      // checker
        vec2 cell = floor(vec2(uv.x * 5.0 * uRatio, uv.y * 5.0));
        float par = mod(cell.x + cell.y, 2.0);
        float tc = par * 0.45 + hash(cell) * 0.3;
        col = mix(fromC(uv), toC(uv), smoothstep(tc, tc + 0.25, q));
    } else if (t == 24) {                      // diagonal wipe
        float v = (uv.x + (1.0 - uv.y)) * 0.5;
        col = mix(fromC(uv), toC(uv), 1.0 - smoothstep(q * 1.12 - 0.12, q * 1.12, v));
    } else if (t == 25) {                      // falling bars
        float i = floor(uv.x * 12.0);
        float td = hash(vec2(i, 3.7)) * 0.5;
        float l = bounceOut(clamp((q - td) / 0.5, 0.0, 1.0));
        col = uv.y > 1.0 - l ? toC(uv) : fromC(uv);
    } else if (t == 26) {                      // card flip
        float sx = abs(cos(q * 3.14159));
        vec2 a = vec2((uv.x - 0.5) / max(sx, 0.001) + 0.5, uv.y);
        col = q < 0.5 ? getFrom(a) : getTo(a);
        col.rgb *= 0.6 + 0.4 * sx;
    } else if (t == 27) {                      // bounce drop (new clip falls in and bounces)
        float off = 1.0 - bounceOut(q);
        vec2 a = uv - vec2(0.0, off);
        col = a.y < 0.0 ? fromC(uv) : toC(a);
        if (a.y >= 0.0 && a.y < 0.012) col.rgb *= 0.4;
    } else if (t == 28) {                      // ripple
        vec2 d = (uv - c) * asp;
        float l = length(d);
        vec2 o = (l > 0.0001 ? d / l : vec2(0.0)) * sin(l * 45.0 - p * 30.0) * 0.025 * r;
        vec2 s = uv + o / asp;
        col = mix(fromC(s), toC(s), smoothstep(0.35, 0.65, p));
    } else if (t == 29) {                      // cartoon iris: closes on the old clip, opens on the new one
        float d = length((uv - vec2(0.5, 0.52)) * asp);
        float R = 0.5 * length(asp) * 1.03 * abs(p * 2.0 - 1.0);
        float m = 1.0 - smoothstep(R - 0.006, R + 0.006, d);
        col = mix(vec4(0.0, 0.0, 0.0, 1.0), p < 0.5 ? fromC(uv) : toC(uv), m);
    } else if (t == 30) {                      // ink splash
        float n = fbm(uv * asp * 3.5);
        float th = q * 1.3;
        float m = 1.0 - smoothstep(th - 0.15, th, n);
        col = mix(fromC(uv), toC(uv), m);
        float e = 1.0 - smoothstep(0.0, 0.035, abs(n - (th - 0.075)));
        col = mix(col, vec4(0.06, 0.05, 0.1, 1.0), e * 0.85 * step(0.02, q) * step(q, 0.98));
    } else if (t == 31) {                      // shutter (close and open)
        float h = r * 0.5;
        col = p < 0.5 ? fromC(uv) : toC(uv);
        if (uv.y > 1.0 - h || uv.y < h) col = vec4(0.1, 0.1, 0.12, 1.0);
        if (abs(uv.y - (1.0 - h)) < 0.006 || abs(uv.y - h) < 0.006) col = vec4(1.0, 0.84, 0.04, 1.0);
    } else if (t == 32) {                      // split open (top up, bottom down)
        float o = q * 0.5;
        if (uv.y >= 0.5) { vec2 a = uv - vec2(0.0, o); col = a.y < 0.5 ? toC(uv) : fromC(a); }
        else { vec2 a = uv + vec2(0.0, o); col = a.y >= 0.5 ? toC(uv) : fromC(a); }
    } else if (t == 33) {                      // color swipe (bright band)
        float v = uv.x + (uv.y - 0.5) * 0.25;
        float x0 = q * 1.7 - 0.4;
        if (v < x0) col = toC(uv);
        else if (v < x0 + 0.3) col = mix(vec4(1.0, 0.84, 0.04, 1.0), vec4(1.0, 0.35, 0.2, 1.0), (v - x0) / 0.3);
        else col = fromC(uv);
    } else if (t == 34) {                      // dream wave
        vec2 s = uv + vec2(sin(uv.y * 28.0 + p * 12.0) * 0.03 * r, 0.0);
        col = mix(fromC(s), toC(s), smoothstep(0.3, 0.7, p));
        col.rgb = mix(col.rgb, vec3(1.0), r * 0.25);
    } else if (t == 35) {                      // comic burst
        vec4 base = p < 0.5 ? fromC(uv) : toC(uv);
        vec2 d = (uv - c) * asp;
        float a = atan(d.y, d.x);
        float ray = step(0.5, fract(a / 6.28318 * 18.0 + p * 2.0));
        float R = r * 1.25;
        vec4 burst = mix(vec4(1.0, 0.84, 0.1, 1.0), vec4(1.0, 0.45, 0.1, 1.0), ray);
        col = length(d) < R ? mix(base, burst, smoothstep(0.0, 0.25, r)) : base;
    } else if (t == 36) {                      // squeeze
        float k = 1.0 - q;
        col = uv.x < k ? fromC(vec2(uv.x / max(k, 0.001), uv.y)) : toC(vec2((uv.x - k) / max(q, 0.001), uv.y));
    } else if (t == 37) {                      // wind streaks
        float v = uv.x + hash(vec2(floor(uv.y * 70.0), 1.3)) * 0.4;
        col = mix(fromC(uv), toC(uv), 1.0 - smoothstep(q * 1.6 - 0.2, q * 1.6, v));
    } else if (t == 38) {                      // light leak (screen blend of a warm moving glow)
        vec4 base = mix(fromC(uv), toC(uv), smoothstep(0.35, 0.65, p));
        float g = 1.0 - smoothstep(0.0, 0.9, length((uv - vec2(-0.2 + 1.4 * p, 0.6)) * asp));
        vec3 lk = mix(vec3(1.0, 0.5, 0.12), vec3(1.0, 0.22, 0.45), uv.y) * g * r * 1.3;
        col = vec4(1.0 - (1.0 - base.rgb) * (1.0 - clamp(lk, 0.0, 1.0)), 1.0);
    } else if (t == 39) {                      // film burn
        vec4 base = mix(fromC(uv), toC(uv), smoothstep(0.45, 0.55, p));
        float v = fbm(uv * asp * 3.0 + vec2(p * 2.0, 0.0)) + (0.7 - length((uv - c) * asp)) * 0.5;
        float a = r * 1.45;
        float burn = smoothstep(1.05 - a, 1.3 - a, v);
        vec3 fire = mix(vec3(0.85, 0.25, 0.03), vec3(1.0, 0.95, 0.82), smoothstep(0.3, 1.0, burn));
        col = vec4(mix(base.rgb, fire, clamp(burn * 1.3, 0.0, 1.0)), 1.0);
    } else if (t == 40) {                      // lens flare sweep
        vec4 base = mix(fromC(uv), toC(uv), smoothstep(0.4, 0.6, p));
        vec2 f = vec2(-0.3 + 1.6 * p, 0.55);
        vec2 d = (uv - f) * asp;
        float core = exp(-dot(d, d) * 40.0) * 1.4;
        float streak = exp(-abs(d.y) * 70.0) * exp(-abs(d.x) * 1.4) * 0.9;
        vec2 g2 = c + (c - f) * 0.7;
        float ghost = exp(-length((uv - g2) * asp) * 11.0) * 0.45;
        vec2 g3 = c + (c - f) * 1.3;
        float ghost2 = exp(-length((uv - g3) * asp) * 16.0) * 0.35;
        vec3 fl = vec3(0.85, 0.92, 1.0) * (core + streak) + vec3(0.5, 0.7, 1.0) * ghost + vec3(1.0, 0.75, 0.4) * ghost2;
        col = vec4(base.rgb + fl * (0.4 + 0.6 * r) + r * 0.25, 1.0);
    } else if (t == 41) {                      // god rays from the centre
        vec2 c2 = vec2(0.5, 0.6);
        vec4 base = vec4(0.0);
        for (int i = 0; i < 8; i++) {
            float k = float(i) / 7.0;
            vec2 s = uv + (c2 - uv) * k * r * 0.25;
            base += mix(fromC(s), toC(s), smoothstep(0.4, 0.6, p));
        }
        base /= 8.0;
        vec2 d = (uv - c2) * asp;
        float a = atan(d.y, d.x);
        float rays = pow(0.5 + 0.5 * sin(a * 22.0 + p * 4.0), 6.0) * (1.0 - smoothstep(0.0, 1.1, length(d)));
        col = vec4(base.rgb + (rays * 0.8 + 0.7 * exp(-length(d) * 3.0)) * r * vec3(1.0, 0.92, 0.75), 1.0);
    } else if (t == 42) {                      // cross zoom
        vec4 acc = vec4(0.0);
        float st = r * 0.45;
        float k2 = smoothstep(0.38, 0.62, p);
        for (int i = 0; i < 10; i++) {
            float k = float(i) / 9.0;
            vec2 s = uv + (c - uv) * k * st;
            acc += mix(fromC(s), toC(s), k2);
        }
        col = acc / 10.0;
        col.rgb += r * r * 0.35;
    } else if (t == 43 || t == 44 || t == 45 || t == 56) {   // whip pans + film roll (push with motion blur)
        vec2 dir = t == 43 ? vec2(1.0, 0.0) : (t == 44 ? vec2(-1.0, 0.0) : vec2(0.0, 1.0));
        float span = t == 56 ? r * 0.08 : r * 0.3;
        vec4 acc = vec4(0.0);
        for (int i = 0; i < 12; i++) {
            float k = float(i) / 11.0 - 0.5;
            vec2 s = uv + dir * (q + k * span);
            vec4 v = outside(s) ? toC(s - dir) : fromC(s);
            if (t == 56) { float e = dot(s, dir); if (abs(e - 1.0) < 0.025) v = vec4(0.02, 0.02, 0.02, 1.0); }
            acc += v;
        }
        col = acc / 12.0;
    } else if (t == 46) {                      // 3D cube rotation
        float a = q * 1.5708;
        float ca = cos(a); float sa = sin(a);
        float tot = ca + sa;
        float X = uv.x * tot;
        float y0 = (uv.y - 0.5) * (1.0 + 0.3 * r);
        col = vec4(0.03, 0.03, 0.04, 1.0);
        if (X < ca) {
            float fx = X / max(ca, 0.001);
            float hs = mix(1.0 - 0.3 * sa, 1.0, fx);
            vec2 s = vec2(fx, y0 / hs + 0.5);
            if (!outside(s)) col = vec4(fromC(s).rgb * (1.0 - 0.55 * sa), 1.0);
        } else {
            float tx = (X - ca) / max(sa, 0.001);
            float hs = mix(1.0, 1.0 - 0.3 * ca, tx);
            vec2 s = vec2(tx, y0 / hs + 0.5);
            if (!outside(s)) col = vec4(toC(s).rgb * (1.0 - 0.55 * ca), 1.0);
        }
    } else if (t == 47) {                      // 3D flip with perspective
        float a = q * 3.14159;
        float ca = cos(a);
        float x = (uv.x - 0.5) / max(abs(ca), 0.001);
        float sh = 1.0 - 0.15 * sin(a);
        float persp = 1.0 + 0.45 * sin(a) * x * sign(ca);
        vec2 s = vec2(x / sh + 0.5, (uv.y - 0.5) / (sh * persp) + 0.5);
        col = vec4(0.03, 0.03, 0.04, 1.0);
        if (!outside(s)) col = q < 0.5 ? fromC(s) : toC(vec2(1.0 - s.x, s.y));
        if (!outside(s)) col.rgb *= 0.55 + 0.45 * abs(ca);
    } else if (t == 48) {                      // 3D doors open on the new clip
        float a = q * 1.5708;
        float ca = cos(a); float sa = sin(a);
        float z = 0.82 + 0.18 * q;
        col = toC((uv - c) / z + c);
        col.rgb *= 0.5 + 0.5 * q;
        float hw = 0.5 * ca;
        if (uv.x < hw) {
            float lx = uv.x / max(hw, 0.001) * 0.5;
            float hs = mix(1.0, 1.0 + 0.35 * sa, lx * 2.0);
            vec2 s = vec2(lx, (uv.y - 0.5) / hs + 0.5);
            if (!outside(s)) col = vec4(fromC(s).rgb * (1.0 - 0.45 * sa), 1.0);
        } else if (uv.x > 1.0 - hw) {
            float lx = 1.0 - (1.0 - uv.x) / max(hw, 0.001) * 0.5;
            float hs = mix(1.0 + 0.35 * sa, 1.0, (lx - 0.5) * 2.0);
            vec2 s = vec2(lx, (uv.y - 0.5) / hs + 0.5);
            if (!outside(s)) col = vec4(fromC(s).rgb * (1.0 - 0.45 * sa), 1.0);
        }
    } else if (t == 49) {                      // 3D swing in (hinged on the left edge)
        float a = (1.0 - q) * 1.5708;
        float ca = cos(a); float sa = sin(a);
        float x = uv.x / max(ca, 0.001);
        col = vec4(fromC(uv).rgb * (1.0 - 0.6 * q), 1.0);
        if (x <= 1.0) {
            float hs = 1.0 + 0.5 * sa * x;
            vec2 s = vec2(x, (uv.y - 0.5) / hs + 0.5);
            if (!outside(s)) col = vec4(toC(s).rgb * (1.0 - 0.4 * sa), 1.0);
        }
    } else if (t == 50) {                      // 3D tilt zoom
        vec2 d = (uv - c) * asp;
        vec2 s1 = rot(d, -0.35 * q) / asp / (1.0 + q * 0.7) + c;
        vec2 s2 = rot(d, 0.35 * (1.0 - q)) / asp / (1.0 + (1.0 - q) * 0.7) + c;
        col = mix(fromC(s1), toC(s2), smoothstep(0.4, 0.6, p));
        col.rgb += r * 0.18;
    } else if (t == 51) {                      // chroma split
        float o = r * 0.06;
        float k2 = smoothstep(0.4, 0.6, p);
        vec2 z = (uv - c) / (1.0 + r * 0.08) + c;
        float rr = mix(fromC(z + vec2(o, 0.0)), toC(z + vec2(o, 0.0)), k2).r;
        float gg = mix(fromC(z), toC(z), k2).g;
        float bb = mix(fromC(z - vec2(o, 0.0)), toC(z - vec2(o, 0.0)), k2).b;
        col = vec4(rr, gg, bb, 1.0);
    } else if (t == 52) {                      // luma fade: bright parts of the new clip appear first
        vec4 b = toC(uv);
        float l = dot(b.rgb, vec3(0.299, 0.587, 0.114));
        col = mix(fromC(uv), b, smoothstep(0.0, 0.18, q * 1.35 - (1.0 - l) * 1.0));
    } else if (t == 53) {                      // bokeh dissolve
        float k2 = smoothstep(0.35, 0.65, p);
        vec4 acc = vec4(0.0);
        for (int i = 0; i < 8; i++) {
            float an = float(i) * 0.785398;
            vec2 s = uv + vec2(cos(an), sin(an)) * r * 0.03 / asp;
            acc += mix(fromC(s), toC(s), k2);
        }
        col = acc / 8.0;
        vec2 g = uv * asp * 6.0;
        vec2 cell = floor(g);
        vec2 ctr = vec2(hash(cell), hash(cell + 7.3));
        float rad = 0.15 + 0.3 * hash(cell + 3.1);
        float bk = 1.0 - smoothstep(rad - 0.04, rad, length(fract(g) - ctr));
        col.rgb += bk * r * 0.45 * mix(vec3(1.0, 0.8, 0.5), vec3(0.6, 0.8, 1.0), hash(cell + 1.7));
    } else if (t == 54) {                      // spin blur
        float k2 = smoothstep(0.4, 0.6, p);
        vec4 acc = vec4(0.0);
        vec2 d = (uv - c) * asp;
        for (int i = 0; i < 10; i++) {
            float k = float(i) / 9.0 - 0.5;
            vec2 s = rot(d, k * r * 0.7 + (p - 0.5) * 0.6 * r) / asp + c;
            acc += mix(fromC(s), toC(s), k2);
        }
        col = acc / 10.0;
    } else if (t == 55) {                      // overexpose
        vec4 base = mix(fromC(uv), toC(uv), smoothstep(0.45, 0.55, p));
        float ex = 1.0 + r * r * 8.0;
        col = vec4(mix(clamp(base.rgb * ex, 0.0, 1.0), vec3(1.0), pow(r, 3.0) * 0.8), 1.0);
    } else if (t == 57) {                      // prism shards
        vec2 g = rot((uv - c) * asp, 0.6) * 5.0;
        vec2 cell = floor(g);
        vec2 o = (vec2(hash(cell), hash(cell + 2.7)) - 0.5) * 0.16 * r;
        vec2 s = uv + o;
        col = mix(fromC(s), toC(s), smoothstep(0.4, 0.6, p));
        vec2 fg = fract(g);
        float edge = 1.0 - smoothstep(0.0, 0.05, min(min(fg.x, 1.0 - fg.x), min(fg.y, 1.0 - fg.y)));
        col.rgb += edge * r * 0.5;
    } else if (t == 58) {                      // stretch
        vec2 s1 = vec2((uv.x - 0.5) / (1.0 + q * 4.0) + 0.5, uv.y);
        vec2 s2 = vec2((uv.x - 0.5) / (1.0 + (1.0 - q) * 4.0) + 0.5, uv.y);
        col = mix(fromC(s1), toC(s2), smoothstep(0.4, 0.6, p));
        col.rgb += r * 0.2;
    } else if (t == 59) {                      // lens wipe: a smudge wipes across, sharp new clip behind it
        float d = (uv.x + uv.y) * 0.5 + (vnoise(uv * 9.0) - 0.5) * 0.08;
        float m = smoothstep(q * 1.3 - 0.2, q * 1.3 - 0.05, d);
        float band = smoothstep(0.18, 0.0, abs(d - (q * 1.3 - 0.12)));
        vec4 sm = vec4(0.0);
        for (int i = 0; i < 9; i++) { float f = float(i) / 8.0 - 0.5; sm += mix(fromC(uv + vec2(f, -f) * 0.05), toC(uv + vec2(f, -f) * 0.05), 1.0 - m); }
        col = mix(mix(toC(uv), fromC(uv), m), sm / 9.0 + 0.08, band);
"""

    private const val FRAG_B = """    } else if (t == 60) {                      // fluted glass: ribbed glass blurs the cut
        float n = 12.0; float x = uv.x * n; float f = fract(x) - 0.5;
        vec2 s = vec2(uv.x + f * 0.08 * r, uv.y);
        vec4 a = vec4(0.0);
        for (int i = 0; i < 7; i++) { float o = (float(i) / 6.0 - 0.5) * 0.03 * r; a += mix(fromC(s + vec2(0.0, o)), toC(s + vec2(0.0, o)), smoothstep(0.35, 0.65, p)); }
        col = a / 7.0 * (1.0 + f * 0.3 * r);
    } else if (t == 61) {                      // frost: icy grain blur in, clear out
        vec2 j = (vec2(hash(uv * 517.0), hash(uv * 331.0 + 2.0)) - 0.5) * 0.06 * r;
        vec4 a = mix(fromC(uv + j), toC(uv + j), smoothstep(0.4, 0.6, p));
        col = mix(a, vec4(0.85, 0.92, 1.0, 1.0), r * 0.25);
    } else if (t == 62) {                      // radial slices blur
        vec2 d = (uv - c) * asp; float ang = atan(d.y, d.x);
        float sl = floor((ang + 3.14159) / 6.28318 * 10.0);
        float a2 = (hash(vec2(sl, 3.0)) - 0.5) * 0.6 * r;
        vec4 acc = vec4(0.0);
        for (int i = 0; i < 8; i++) { float f = float(i) / 7.0; vec2 s = rot(d, a2 * f) / asp + c; acc += mix(fromC(s), toC(s), smoothstep(0.4, 0.6, p)); }
        col = acc / 8.0;
    } else if (t == 63) {                      // slice glitch
        float row = floor(uv.y * 14.0); float tt = floor(p * 18.0);
        float on = step(0.45, hash(vec2(row, tt)));
        vec2 s = uv + vec2((hash(vec2(row * 1.7, tt)) - 0.5) * 0.35 * r * on, 0.0);
        bool useB = hash(vec2(row, tt + 9.0)) < p;
        col = useB ? toC(s) : fromC(s);
        col.rgb += vec3(0.25, -0.1, 0.3) * on * r;
    } else if (t == 64) {                      // signal noise (TV static at the cut)
        float n = hash(uv * 800.0 + p * 37.0);
        vec4 base = mix(fromC(uv), toC(uv), step(0.5, p));
        float roll = smoothstep(0.03, 0.0, abs(fract(uv.y + p * 3.0) - 0.5));
        col = mix(base, vec4(vec3(n), 1.0), smoothstep(0.1, 0.9, r)) - roll * 0.3 * r;
    } else if (t == 65) {                      // datamosh: new clip's brightness drags the old pixels
        vec4 b = toC(uv);
        float l = dot(b.rgb, vec3(0.3, 0.59, 0.11));
        vec2 s = uv + vec2(l - 0.5, 0.5 - l) * 0.15 * r;
        col = mix(fromC(s), toC(uv + (s - uv) * 0.3), smoothstep(0.3, 0.8, p));
    } else if (t == 66) {                      // VHS rewind
        float sp = r * 2.0;
        vec2 s = vec2(uv.x + (vnoise(vec2(uv.y * 80.0, p * 40.0)) - 0.5) * 0.06 * r, fract(uv.y + p * sp));
        vec4 a = mix(fromC(s), toC(s), step(0.5, p));
        float lines = step(0.85, fract(uv.y * 40.0 + p * 60.0)) * r;
        col = vec4(a.r * 1.1, a.g, a.b * 1.2, 1.0) + lines * 0.35;
    } else if (t == 67) {                      // pixel melt
        float colx = floor(uv.x * 70.0);
        float d = clamp(q * 1.6 - hash(vec2(colx, 1.0)) * 0.6, 0.0, 1.0);
        vec2 s = vec2(uv.x, uv.y + d);
        col = s.y > 1.0 ? toC(uv) : fromC(s);
    } else if (t == 68) {                      // digital blocks
        vec2 b = floor(uv * vec2(12.0, 20.0));
        float h = hash(b);
        bool on = h < q;
        vec4 a = on ? toC(uv) : fromC(uv);
        float edge = step(abs(h - q), 0.08);
        col = mix(a, vec4(a.b, a.r, a.g, 1.0) * 1.3, edge);
    } else if (t == 69) {                      // flash zoom (2-frame flash + punch)
        float z = 1.0 + 0.35 * r;
        vec2 s = c + (uv - c) / z;
        vec4 base = mix(fromC(s), toC(s), step(0.5, p));
        col = mix(base, vec4(1.0), smoothstep(0.32, 0.5, p) * (1.0 - smoothstep(0.5, 0.62, p)));
    } else if (t == 70) {                      // light sweep
        float x = (uv.x * 0.8 + uv.y * 0.4) - (q * 1.8 - 0.4);
        float band = exp(-x * x * 30.0);
        vec4 base = mix(fromC(uv), toC(uv), smoothstep(-0.05, 0.05, -x));
        col = base + vec4(1.0, 0.95, 0.85, 0.0) * band * 0.9;
    } else if (t == 71) {                      // neon wipe
        float x = uv.x - q * 1.1 + 0.05;
        vec4 base = x < 0.0 ? toC(uv) : fromC(uv);
        float glow = 0.004 / (abs(x) + 0.004);
        col = base + vec4(1.0, 0.2, 0.9, 0.0) * glow * 0.6 + vec4(0.2, 0.9, 1.0, 0.0) * glow * glow * 0.4;
    } else if (t == 72) {                      // sparkle burst
        vec4 base = mix(fromC(uv), toC(uv), smoothstep(0.4, 0.6, p));
        vec2 g = (uv - c) * asp;
        float s = 0.0;
        for (int i = 0; i < 12; i++) {
            float fi = float(i); float ang = fi * 0.5236 + hash(vec2(fi, 1.0));
            vec2 pos = vec2(cos(ang), sin(ang)) * q * 0.7 * (0.6 + 0.4 * hash(vec2(fi, 4.0)));
            vec2 d = abs(g - pos);
            s += max(0.0, 1.0 - (d.x * d.y * 3000.0 + length(d) * 14.0)) * r;
        }
        col = base + vec4(1.0, 0.9, 0.6, 0.0) * s + r * r * 0.25;
    } else if (t == 73) {                      // rainbow leak
        float x = uv.x * 0.7 + uv.y * 0.5 - q * 1.6 + 0.2;
        float band = exp(-x * x * 12.0) * r;
        vec3 rb = 0.5 + 0.5 * cos(6.28318 * (x * 2.0 + vec3(0.0, 0.33, 0.67)));
        vec4 base = mix(fromC(uv), toC(uv), smoothstep(0.4, 0.6, p));
        col = vec4(1.0 - (1.0 - base.rgb) * (1.0 - rb * band), 1.0);
    } else if (t == 74) {                      // strobe cut
        float k = floor(p * 10.0);
        bool b = mod(k, 2.0) > 0.5 ? p > 0.25 : p > 0.75;
        col = b ? toC(uv) : fromC(uv);
        col.rgb += step(0.85, fract(p * 10.0)) * r * 0.6;
    } else if (t == 75) {                      // cloud puff
        vec2 g = (uv - c) * asp;
        float cl = fbm(g * 4.0 + p * 2.0) + (0.45 - length(g)) * 0.6;
        float cover = smoothstep(0.75 - r * 0.9, 0.85 - r * 0.9, cl + r * 0.25);
        vec4 base = p < 0.5 ? fromC(uv) : toC(uv);
        col = mix(base, vec4(vec3(0.97 - (1.0 - cl) * 0.12), 1.0), cover);
    } else if (t == 76) {                      // paint splatter (colour splashes, then the new clip)
        vec2 g = uv * asp;
        float m1 = 0.0; float m2 = 0.0; vec3 paint = vec3(0.0);
        for (int i = 0; i < 5; i++) {
            float fi = float(i); vec2 cen = vec2(hash(vec2(fi, 2.0)) * asp.x, hash(vec2(fi, 5.0)));
            float d = length(g - cen) + (vnoise(g * 9.0 + fi * 3.0) - 0.5) * 0.12;
            float rad = 0.75 * smoothstep(fi * 0.07, fi * 0.07 + 0.45, q);
            float hit = step(d, rad);
            paint = mix(paint, 0.55 + 0.45 * cos(6.28318 * (fi * 0.21 + vec3(0.0, 0.33, 0.67))), hit * (1.0 - m1));
            m1 = max(m1, hit);
            m2 = max(m2, step(d, 0.8 * smoothstep(0.3 + fi * 0.05, 0.75 + fi * 0.05, q)));
        }
        col = mix(fromC(uv), vec4(paint, 1.0), m1);
        col = mix(col, toC(uv), max(m2, step(0.99, q)));
    } else if (t == 77) {                      // bubbles
        vec2 g = uv * asp * 6.0; vec2 id = floor(g); vec2 f = fract(g) - 0.5;
        float h = hash(id); float grow = clamp((q * 1.6 - h * 0.6) * 2.0, 0.0, 1.5);
        float d = length(f);
        bool inB = d < grow * 0.5 || q > 0.97;
        col = inB ? toC(uv) : fromC(uv);
        col.rgb += smoothstep(0.04, 0.0, abs(d - grow * 0.5)) * 0.6 * step(grow, 1.0);
    } else if (t == 78) {                      // zigzag wipe
        float z = abs(fract(uv.y * 6.0) - 0.5) * 0.12;
        float x = q * 1.2 - 0.1 + z;
        col = uv.x < x ? toC(uv) : fromC(uv);
    } else if (t == 79) {                      // wave wipe
        float x = q * 1.3 - 0.15 + sin(uv.y * 12.0 + p * 10.0) * 0.06;
        float m = smoothstep(x + 0.01, x - 0.01, uv.x);
        col = mix(fromC(uv), toC(uv), m);
        col.rgb += smoothstep(0.03, 0.0, abs(uv.x - x)) * 0.5;
    } else if (t == 80) {                      // comic panels slide in
        float b1 = 0.38; float b2 = 0.66;
        float k = uv.y < b1 ? 0.0 : (uv.y < b2 ? 1.0 : 2.0);
        float st = clamp(q * 1.6 - k * 0.3, 0.0, 1.0);
        float dir = mod(k, 2.0) < 0.5 ? 1.0 : -1.0;
        vec2 s = uv + vec2(dir * (1.0 - ease(st)), 0.0);
        bool inP = s.x >= 0.0 && s.x <= 1.0 && st > 0.0;
        col = inP ? toC(s) : fromC(uv);
        float line = step(abs(uv.y - b1), 0.006) + step(abs(uv.y - b2), 0.006);
        col = mix(col, vec4(1.0), line * r * 2.0);
    } else if (t == 81) {                      // spiral wipe
        vec2 d = (uv - c) * asp;
        float a = atan(d.y, d.x) / 6.28318 + 0.5;
        float rr = length(d) / (0.5 * length(asp));
        col = (a + floor(rr * 2.0 - a + 1.0)) / 3.0 < q * 1.02 ? toC(uv) : fromC(uv);
    } else if (t == 82) {                      // heart burst (many hearts open the new clip)
        vec2 g = uv * asp * 4.0; vec2 id = floor(g); vec2 f = fract(g) - 0.5;
        float h = hash(id); float s = clamp((q * 1.5 - h * 0.5) * 2.2, 0.0, 2.0);
        vec2 hp = f / max(s, 0.001) * 1.6; hp.y = hp.y + 0.3;
        float hx = abs(hp.x); float hy = hp.y - sqrt(hx) * 0.55;
        bool heart = hx * hx + hy * hy < 0.35 || s >= 2.0;
        col = heart ? toC(uv) : fromC(uv);
    } else if (t == 83) {                      // halftone dots reveal
        vec2 g = uv * asp * 22.0; vec2 f = fract(g) - 0.5;
        float rad = q * 0.75 - (1.0 - uv.x) * 0.1;
        col = length(f) < rad ? toC(uv) : fromC(uv);
    } else if (t == 84) {                      // cover: new clip slides over the old one
        vec2 s = uv - vec2(1.0 - q, 0.0);
        col = s.x >= 0.0 ? toC(s) : fromC(uv) * (1.0 - q * 0.4);
    } else if (t == 85) {                      // uncover: old clip slides away
        vec2 s = uv + vec2(q, 0.0);
        col = s.x <= 1.0 ? fromC(s) : toC(uv) * (0.6 + 0.4 * q);
    } else if (t == 86) {                      // squares pop in (staggered)
        vec2 g = uv * vec2(uRatio, 1.0) * 6.0; vec2 id = floor(g); vec2 f = fract(g) - 0.5;
        float st = clamp(q * 2.0 - (id.x + id.y) / 14.0, 0.0, 1.0);
        col = max(abs(f.x), abs(f.y)) < st * 0.5 + 0.001 ? toC(uv) : fromC(uv);
    } else if (t == 87) {                      // stripes slide (alternate directions)
        float k = floor(uv.y * 8.0);
        float dir = mod(k, 2.0) < 0.5 ? 1.0 : -1.0;
        vec2 s = uv + vec2(dir * (1.0 - q), 0.0);
        col = (s.x >= 0.0 && s.x <= 1.0) ? toC(s) : fromC(uv);
    } else if (t == 88) {                      // tiles shrink away
        vec2 g = uv * vec2(uRatio, 1.0) * 5.0; vec2 id = floor(g); vec2 f = fract(g) - 0.5;
        float st = clamp(q * 1.8 - hash(id) * 0.8, 0.0, 1.0);
        float sc = 1.0 - st;
        vec2 inner = f / max(sc, 0.001);
        col = (abs(inner.x) < 0.5 && abs(inner.y) < 0.5 && sc > 0.0) ? fromC((id + inner + 0.5) / (vec2(uRatio, 1.0) * 5.0)) : toC(uv);
    } else if (t == 89) {                      // zoom & slide
        float k = smoothstep(0.0, 0.4, p) * (1.0 - smoothstep(0.6, 1.0, p));
        float sc = 1.0 - 0.25 * k;
        float sl = smoothstep(0.3, 0.7, p);
        vec2 s = c + (uv - c) / sc;
        vec2 a = s + vec2(sl, 0.0);
        vec4 bg = vec4(0.06, 0.06, 0.07, 1.0);
        col = (a.x < 1.0) ? (outside(a) ? bg : fromC(a)) : (outside(a - vec2(1.0, 0.0)) ? bg : toC(a - vec2(1.0, 0.0)));
        if (outside(s)) col = bg;
    } else if (t == 90) {                      // swipe up with bounce
        float b = 1.0 - bounceOut(q);
        vec2 s = uv + vec2(0.0, b);
        col = s.y <= 1.0 ? toC(s) : fromC(uv) * 0.8;
    } else if (t == 91) {                      // pop (back-out scale)
        float k = q - 1.0; float bo = k * k * (2.70158 * k + 1.70158) + 1.0;
        vec2 s = c + (uv - c) / max(bo, 0.001);
        col = (!outside(s) && q > 0.0) ? toC(s) : fromC(uv) * (1.0 - 0.3 * q);
    } else if (t == 92) {                      // split 4: quarters fly in
        vec2 quad = step(vec2(0.5), uv);
        vec2 dir = quad * 2.0 - 1.0;
        vec2 s = uv - dir * (1.0 - ease(q)) * 0.5;
        bool same = all(equal(step(vec2(0.5), s), quad));
        col = (same && !outside(s)) ? toC(s) : fromC(uv);
    } else if (t == 93) {                      // 3D cube vertical
        float a = q * 1.5708;
        float split = cos(a) / (cos(a) + sin(a));
        if (uv.y > 1.0 - split) {
            float v = (uv.y - (1.0 - split)) / split;
            float sx = 1.0 - 0.2 * sin(a) * (1.0 - v);
            col = fromC(vec2((uv.x - 0.5) / sx + 0.5, v)) * (1.0 - 0.5 * sin(a));
        } else {
            float v = uv.y / (1.0 - split);
            float sx = 1.0 - 0.2 * cos(a) * v;
            col = toC(vec2((uv.x - 0.5) / sx + 0.5, v)) * (1.0 - 0.5 * cos(a));
        }
        if (abs((uv.x - 0.5) / (1.0 - 0.2 * sin(a))) > 0.5 && uv.y > 1.0 - split) col = vec4(0.03, 0.03, 0.04, 1.0);
    } else if (t == 94) {                      // page curl
        vec2 dir = normalize(vec2(-1.0, 0.4));
        float e = dot(uv - vec2(1.0, 0.0), dir);
        float pp = q * 1.45;
        float R = 0.1;
        if (e > pp) col = fromC(uv);
        else {
            float x = pp - e;
            if (x > R) col = toC(uv) * (0.6 + 0.4 * smoothstep(R, R * 4.0, x));
            else {
                float s2 = R * (3.14159 - asin(x / R)); float s1 = R * asin(x / R);
                vec2 top = uv + dir * ((pp - s2) - e);
                vec2 und = uv + dir * ((pp - s1) - e);
                if (!outside(top) && dot(top - vec2(1.0, 0.0), dir) >= 0.0) col = mix(fromC(top), vec4(1.0), 0.6) * (0.75 + 0.25 * x / R);
                else col = outside(und) ? toC(uv) : fromC(und) * (0.6 + 0.4 * sqrt(1.0 - x / R));
            }
        }
    } else if (t == 95) {                      // 3D fold (old clip folds in half)
        float a = q * 1.5708;
        float w = cos(a) * 0.5;
        float d = abs(uv.x - 0.5);
        if (d < w) {
            float u = 0.5 + sign(uv.x - 0.5) * d / w * 0.5;
            float persp = 1.0 + sin(a) * 0.25 * (d / max(w, 0.001));
            col = fromC(vec2(u, (uv.y - 0.5) * persp + 0.5)) * (1.0 - 0.5 * sin(a) * d / max(w, 0.001));
        } else col = toC(uv) * (0.6 + 0.4 * q);
    } else if (t == 96) {                      // 3D carousel: panels turn around a ring
        float k = ease(q);
        col = vec4(0.03, 0.03, 0.04, 1.0);
        for (int i = 0; i < 2; i++) {
            float o = i == 0 ? -k * 1.05 : (1.0 - k) * 1.05;
            float u = (uv.x - 0.5 - o * 0.85) / 0.85 + 0.5;
            float h = 1.0 - 0.18 * abs(o);
            float v = (uv.y - 0.5) / (h * (1.0 - 0.25 * o * (u - 0.5))) + 0.5;
            vec2 sp = vec2(u, v);
            if (!outside(sp)) col = (i == 0 ? fromC(sp) : toC(sp)) * (1.0 - 0.45 * abs(o));
        }
    } else if (t == 97) {                      // 3D zoom through (fly past the old clip into the new one)
        float z = 1.0 + q * q * 6.0;
        vec2 d = (uv - c) * asp;
        vec2 sa = rot(d, q * 0.5) / z / asp + c;
        vec4 a = getFrom(sa);
        vec2 sb = c + (uv - c) * (0.6 + 0.4 * q);
        col = mix(a, toC(sb), smoothstep(0.35, 0.7, q));
    } else if (t == 98) {                      // 3D flip vertical
        float a = q * 3.14159; float ca = cos(a);
        float h = max(abs(ca), 0.001);
        vec2 s = vec2((uv.x - 0.5) / (1.0 - 0.15 * sin(a) * (uv.y - 0.5) * 2.0 * sign(ca) + 0.0) + 0.5, (uv.y - 0.5) / h + 0.5);
        col = outside(s) ? vec4(0.03, 0.03, 0.04, 1.0) : (ca > 0.0 ? fromC(s) : toC(s));
        col.rgb *= 0.6 + 0.4 * h;
    } else if (t == 99) {                      // 3D tiles flip
        vec2 g = uv * vec2(uRatio, 1.0) * 4.0; vec2 id = floor(g); vec2 f = fract(g);
        float st = clamp(q * 1.7 - (id.x + id.y) * 0.08, 0.0, 1.0);
        float a = st * 3.14159; float ca = cos(a);
        float w = max(abs(ca), 0.001);
        float u = (f.x - 0.5) / w + 0.5;
        vec2 s = (id + vec2(ca > 0.0 ? u : 1.0 - u, f.y)) / (vec2(uRatio, 1.0) * 4.0);
        col = (u < 0.0 || u > 1.0) ? mix(fromC(uv), toC(uv), st) * 0.35 : (ca > 0.0 ? fromC(s) : toC(s));
        col.rgb *= 0.65 + 0.35 * w;
    } else if (t == 100) {                     // shake zoom
        vec2 sh = (vec2(hash(vec2(floor(p * 30.0), 1.0)), hash(vec2(floor(p * 30.0), 2.0))) - 0.5) * 0.06 * r;
        vec2 s = c + (uv - c) / (1.0 + 0.3 * r) + sh;
        col = mix(fromC(s), toC(s), smoothstep(0.45, 0.55, p));
    } else if (t == 101) {                     // mirror flip
        vec2 s = uv;
        float k = smoothstep(0.3, 0.7, p);
        float w = abs(cos(k * 3.14159));
        s.x = (uv.x - 0.5) / max(w, 0.001) + 0.5;
        vec4 bg = vec4(0.03, 0.03, 0.04, 1.0);
        col = outside(s) ? bg : (k < 0.5 ? fromC(s) : toC(vec2(1.0 - s.x, s.y)));
        col.rgb += r * 0.15;
    } else if (t == 102) {                     // velocity (speed ramp zoom blur)
        vec2 d = uv - c;
        vec4 acc = vec4(0.0);
        float zA = 1.0 + ease(min(p * 2.0, 1.0)) * 0.6;
        float zB = 1.0 + (1.0 - ease(max(p * 2.0 - 1.0, 0.0))) * 0.6;
        for (int i = 0; i < 10; i++) {
            float f = float(i) / 9.0 * 0.12 * r;
            acc += p < 0.5 ? fromC(c + d / zA * (1.0 - f)) : toC(c + d / zB * (1.0 - f));
        }
        col = acc / 10.0 + r * r * 0.12;
    } else if (t == 103) {                     // stomp drop: old frame falls away, new one lands with a thud
        float k = clamp(q / 0.6, 0.0, 1.0); k = k * k;
        float sh = q > 0.6 ? sin(q * 90.0) * 0.025 * (1.0 - smoothstep(0.6, 0.95, q)) : 0.0;
        vec2 s = uv + vec2(0.0, k * 1.05);
        vec2 sb = c + (uv - c) / (1.0 + 0.06 * (1.0 - smoothstep(0.6, 0.9, q))) + vec2(0.0, sh);
        col = s.y <= 1.0 && q < 0.6 ? fromC(s) : toC(sb) * (0.55 + 0.45 * smoothstep(0.2, 0.6, q));
    } else if (t == 104) {                     // object pass: a dark blurry shape sweeps across the lens
        float x = q * 1.8 - 0.4;
        vec2 d = (uv - vec2(x, 0.5 + 0.1 * sin(q * 3.0))) * vec2(uRatio, 1.0);
        float blob = smoothstep(0.42, 0.16, length(d * vec2(1.0, 0.6)) + vnoise(uv * 5.0) * 0.1);
        vec4 base = uv.x < x ? toC(uv) : fromC(uv);
        col = mix(base, vec4(0.04, 0.035, 0.03, 1.0), blob);
    } else if (t == 105) {                     // star iris: a star closes on the old clip (cartoon ending), opens on the new one
        float s = p < 0.5 ? 1.0 - ease(p * 2.0) : ease(p * 2.0 - 1.0);
        vec2 d = (uv - c) * asp;
        float an = atan(d.y, d.x) + (p < 0.5 ? p : 1.0 - p) * 3.0;
        float k = 0.62 + 0.38 * cos(5.0 * an);
        float inside = step(length(d), s * 1.35 * mix(0.55, 1.0, k));
        col = mix(vec4(0.0, 0.0, 0.0, 1.0), p < 0.5 ? fromC(uv) : toC(uv), inside);
    } else if (t == 106) {                     // anime speed lines: radial streaks burst at the cut with a punch-in
        vec2 d = (uv - c) * asp;
        float an = atan(d.y, d.x);
        float n = hash(vec2(floor(an * 40.0), floor(p * 10.0)));
        float lines = step(0.55, n) * smoothstep(0.12, 0.6, length(d));
        float z = 1.0 + 0.12 * r;
        vec4 base = p < 0.5 ? fromC(c + (uv - c) / z) : toC(c + (uv - c) / z);
        col = mix(base, vec4(1.0), lines * smoothstep(0.0, 0.5, r) * 0.9);
    } else if (t == 107) {                     // polka dots: dots grow from the corner and become the new clip
        vec2 g = uv * asp * 9.0;
        vec2 cell = floor(g);
        float delay = (cell.x + cell.y) / (9.0 * uRatio + 9.0);
        float k = clamp((q - delay * 0.6) / 0.4, 0.0, 1.0);
        float dot2 = step(length(fract(g) - 0.5), k * 0.75);
        col = mix(fromC(uv), toC(uv), dot2);
    } else if (t == 108) {                     // cartoon smear: the old frame smears away behind a wobbly ink edge, new one snaps in
        float k = ease(q);
        float x0 = 1.1 - 1.25 * k + 0.035 * sin(uv.y * 28.0 + k * 6.0);
        float dx = uv.x - x0;
        float st = 1.0 + 2.5 * sin(k * 3.14159);
        vec4 base = dx < 0.0 ? fromC(vec2(pow(clamp(uv.x / max(x0, 0.01), 0.0, 1.0), st), uv.y)) : toC(uv);
        col = mix(base, vec4(0.05, 0.05, 0.05, 1.0), smoothstep(0.012, 0.004, abs(dx)) * step(0.02, k) * step(k, 0.98));
    } else if (t == 109) {                     // lightning split: a yellow bolt cracks the screen, the halves slide apart
        float bolt = 0.5 + 0.08 * sin(uv.y * 23.0) + 0.05 * sign(sin(uv.y * 9.0)) * fract(uv.y * 9.0);
        float open = ease(clamp((q - 0.25) / 0.75, 0.0, 1.0)) * 0.6;
        vec4 base;
        if (uv.x < bolt - open) base = fromC(uv + vec2(open, 0.0));
        else if (uv.x > bolt + open) base = fromC(uv - vec2(open, 0.0));
        else base = toC(uv);
        float glow = smoothstep(0.03, 0.0, min(abs(uv.x - (bolt - open)), abs(uv.x - (bolt + open))));
        float on = smoothstep(0.0, 0.15, q) * (1.0 - smoothstep(0.75, 1.0, q));
        col = mix(base, vec4(1.0, 0.9, 0.25, 1.0), glow * on);
    } else if (t == 110) {                     // 3D roll: the picture rolls up over a drum, the next one follows
        float k = ease(q);
        float y = (uv.y - 0.5) * 2.0;
        float ang = asin(clamp(y, -0.999, 0.999));
        float lin = mix(uv.y, ang / 3.14159 + 0.5, r);
        float sy = lin + k;
        vec4 face = sy <= 1.0 ? fromC(vec2(uv.x, sy)) : toC(vec2(uv.x, sy - 1.0));
        float seam = smoothstep(0.02, 0.0, abs(sy - 1.0)) * r;
        col = face * mix(1.0, 0.45 + 0.55 * cos(ang), r) * (1.0 - seam * 0.7);
        col.a = 1.0;
    } else if (t == 111) {                     // 3D panels: vertical slats turn one after another
        float n = 6.0;
        float i = floor(uv.x * n);
        float k = clamp(q * 1.6 - i / n * 0.6, 0.0, 1.0);
        float ang = k * 3.14159;
        float w = abs(cos(ang));
        float lx = fract(uv.x * n) - 0.5;
        float sx = lx / max(w, 0.001);
        vec2 s = vec2((i + 0.5 + sx) / n, c.y + (uv.y - c.y) * (1.0 + 0.15 * sin(ang) * lx));
        float vis = step(abs(sx), 0.5);
        vec4 face = k < 0.5 ? fromC(s) : toC(s);
        vec4 behind = (k < 0.5 ? toC(uv) : fromC(uv)) * 0.35;
        col = mix(behind, face * (0.6 + 0.4 * w), vis); col.a = 1.0;
    } else if (t == 112) {                     // 3D pop out: old frame tilts back and shrinks, new one flies to the front
        float k = ease(q);
        float sb = mix(1.0, 0.6, k);
        vec2 a = c + (uv - c) / sb;
        a.y = c.y + (a.y - c.y) * (1.0 + 0.4 * k * (uv.x - 0.5));
        vec4 back = outside(a) ? vec4(0.04, 0.04, 0.06, 1.0) : fromC(a) * (1.0 - 0.45 * k);
        float kf = ease(clamp((q - 0.3) / 0.7, 0.0, 1.0));
        float sf = mix(0.12, 1.0, kf);
        vec2 f = c + (uv - c) / sf;
        col = (q > 0.3 && !outside(f)) ? toC(f) : back;
    } else if (t == 113) {                     // anamorphic flare: blue horizontal light streak sweeps down
        float y = mix(-0.1, 1.1, q);
        float d = abs(uv.y - y);
        float streak = exp(-d * 60.0) + 0.35 * exp(-d * 12.0);
        float core = exp(-length((uv - vec2(0.5 + 0.3 * (q - 0.5), y)) * asp) * 9.0);
        vec4 base = mix(fromC(uv), toC(uv), smoothstep(0.4, 0.6, q));
        col = base + vec4(0.35, 0.6, 1.0, 0.0) * streak * 1.2 + vec4(1.0) * core * 0.8 + vec4(0.25) * r * r;
    } else if (t == 114) {                     // sun burst: warm glow blooms from the centre to white and back
        float d = length((uv - c) * asp);
        float glow = smoothstep(r * 1.4, 0.0, d) * r;
        vec4 base = mix(fromC(uv), toC(uv), smoothstep(0.45, 0.55, p));
        col = mix(base, vec4(1.0, 0.82, 0.5, 1.0), clamp(glow * 1.1 + pow(r, 5.0) * 0.9, 0.0, 1.0));
    } else if (t == 115) {                     // spotlight: stage light dims the old clip, the beam opens on the new one
        vec2 sp = vec2(mix(0.2, 0.5, ease(q)), mix(0.35, 0.5, ease(q)));
        float rad = p < 0.5 ? mix(0.9, 0.18, ease(p * 2.0)) : mix(0.18, 1.4, ease(p * 2.0 - 1.0));
        float lit = smoothstep(rad, rad * 0.75, length((uv - sp) * asp));
        vec4 base = p < 0.5 ? fromC(uv) : toC(uv);
        col = base * mix(0.08, 1.0, lit) + vec4(1.0, 0.95, 0.8, 0.0) * lit * 0.12 * r;
    } else if (t == 116) {                     // firework flash: sparks fly out from the centre, flash, new clip
        vec2 d = (uv - c) * asp;
        float an = atan(d.y, d.x); float len = length(d);
        float ray = hash(vec2(floor(an * 24.0 / 3.14159), 3.0));
        float reach = q * (0.4 + 0.6 * ray);
        float spark = smoothstep(0.03, 0.0, abs(len - reach)) * step(0.5, fract(an * 24.0 / 3.14159 * 0.5 + 0.25)) * (1.0 - q);
        vec4 sc = vec4(0.5 + 0.5 * cos(6.2831 * (ray + vec3(0.0, 0.33, 0.67))), 1.0);
        vec4 base = mix(fromC(uv), toC(uv), smoothstep(0.45, 0.6, q));
        col = base + sc * spark * 2.0 + vec4(1.0) * pow(r, 4.0) * 0.8;
"""

    private const val FRAG_C = """    } else if (t == 117) {                     // RGB shake: red / blue copies shake apart around the cut
        float a = r * 0.05;
        vec2 o = vec2(a * sin(p * 80.0), a * 0.4 * cos(p * 63.0));
        bool b = p >= 0.5;
        float R = b ? toC(uv + o).r : fromC(uv + o).r;
        float G = b ? toC(uv).g : fromC(uv).g;
        float B = b ? toC(uv - o).b : fromC(uv - o).b;
        col = vec4(R, G, B, 1.0);
    } else if (t == 118) {                     // CRT switch off: picture squeezes to a white line and a new one pops on
        float s = p < 0.5 ? 1.0 - ease(p * 2.0) : ease(p * 2.0 - 1.0);
        float sy = max(s, 0.006);
        float sx = p < 0.5 ? mix(1.0, 0.02, smoothstep(0.35, 0.5, p)) : mix(0.02, 1.0, smoothstep(0.5, 0.65, p));
        vec2 a = vec2(c.x + (uv.x - c.x) / sx, c.y + (uv.y - c.y) / sy);
        vec4 img = p < 0.5 ? fromC(a) : toC(a);
        img += vec4(1.0) * (1.0 - s) * 0.6;
        col = outside(a) ? vec4(0.0, 0.0, 0.0, 1.0) : img;
    } else if (t == 119) {                     // scanline glitch: rolling noisy lines tear across the frame
        float band = step(0.7, hash(vec2(floor(uv.y * 40.0), floor(p * 24.0))));
        float off = (hash(vec2(floor(uv.y * 40.0), floor(p * 31.0))) - 0.5) * 0.25 * r * band;
        vec2 a = vec2(uv.x + off, uv.y);
        vec4 base = (p < 0.5 ? fromC(a) : toC(a));
        float scan = 0.85 + 0.15 * sin(uv.y * 600.0);
        float noise2 = hash(uv * 400.0 + p) * band * r;
        col = vec4(base.rgb * mix(1.0, scan, r) + noise2 * 0.5, 1.0);
    } else if (t == 120) {                     // glitch zoom: punch zoom with RGB split and block jitter
        float z = 1.0 + 0.35 * r;
        vec2 blk = floor(uv * vec2(8.0, 14.0));
        float j = step(0.8, hash(blk + floor(p * 18.0))) * r;
        vec2 a = c + (uv - c) / z + vec2(j * 0.06, 0.0);
        float o = 0.025 * r;
        bool b = p >= 0.5;
        float R = b ? toC(a + vec2(o, 0.0)).r : fromC(a + vec2(o, 0.0)).r;
        float G = b ? toC(a).g : fromC(a).g;
        float B = b ? toC(a - vec2(o, 0.0)).b : fromC(a - vec2(o, 0.0)).b;
        col = vec4(R, G, B, 1.0);
    } else if (t == 121) {                     // additive dissolve: both frames add up, brighter in the middle
        float k = ease(q);
        col = vec4(min(fromC(uv).rgb * (1.0 - k) * (1.0 + 0.6 * r) + toC(uv).rgb * k * (1.0 + 0.6 * r), vec3(1.0)), 1.0);
    } else if (t == 122) {                     // non-additive dissolve: brighter pixel of each wins
        vec4 a = fromC(uv); vec4 b = toC(uv);
        float la = dot(a.rgb, vec3(0.299, 0.587, 0.114)); float lb = dot(b.rgb, vec3(0.299, 0.587, 0.114));
        float ka = clamp((1.0 - q) * 2.0 - 0.2 * (lb - la), 0.0, 1.0);
        float kb = clamp(q * 2.0 - 0.2 * (la - lb), 0.0, 1.0);
        col = vec4(max(a.rgb * ka, b.rgb * kb), 1.0);
    } else if (t == 123 || t == 124) {         // dip to white / dip to colour
        vec4 dc = t == 123 ? vec4(1.0) : vec4(0.95, 0.35, 0.55, 1.0);
        col = p < 0.5 ? mix(fromC(uv), dc, ease(p * 2.0)) : mix(dc, toC(uv), ease(p * 2.0 - 1.0));
    } else if (t == 125) {                     // film dissolve: dissolve in linear light with grain and flicker
        vec3 a = pow(fromC(uv).rgb, vec3(2.2)); vec3 b = pow(toC(uv).rgb, vec3(2.2));
        float g = (hash(uv * 512.0 + floor(p * 30.0)) - 0.5) * 0.12 * r;
        float fl = 1.0 + 0.06 * r * sin(p * 90.0);
        col = vec4(pow(mix(a, b, ease(q)), vec3(1.0 / 2.2)) * fl + g, 1.0);
    } else if (t == 126) {                     // morph cut: tiny warp + dissolve so a jump cut looks smooth
        vec2 w = vec2(vnoise(uv * 4.0 + 1.3), vnoise(uv * 4.0 + 7.1)) - 0.5;
        vec4 a = fromC(uv + w * 0.025 * q);
        vec4 b = toC(uv - w * 0.025 * (1.0 - q));
        col = mix(a, b, smoothstep(0.2, 0.8, q));
    } else if (t == 127) {                     // soft fade: slow S-curve dissolve with a little glow
        float k = smoothstep(0.0, 1.0, ease(q));
        vec4 m = mix(fromC(uv), toC(uv), k);
        col = vec4(m.rgb + r * 0.08, 1.0);
    } else if (t == 128) {                     // exposure fade: outgoing overexposes, incoming comes down from white
        float e = pow(r, 3.0) * 2.5;
        vec4 base = p < 0.5 ? fromC(uv) : toC(uv);
        col = vec4(min(base.rgb * (1.0 + e) + vec3(e * 0.25), vec3(1.0)), 1.0);
    } else if (t == 129) {                     // crash zoom: very fast punch into the centre with blur, then new clip
        float z = p < 0.5 ? 1.0 + 6.0 * pow(p * 2.0, 3.0) : 1.0 + 1.5 * pow(2.0 - p * 2.0, 3.0);
        vec4 acc = vec4(0.0);
        for (int i = 0; i < 8; i++) {
            float k = 1.0 - float(i) * 0.03 * r;
            vec2 s = c + (uv - c) / (z * k);
            acc += p < 0.5 ? fromC(s) : toC(s);
        }
        col = acc / 8.0;
    } else if (t == 130) {                     // infinite zoom: the new clip appears in the middle and grows to full
        float z = exp(mix(0.0, 2.3, ease(q)));
        vec2 s = c + (uv - c) / z;
        vec2 s2 = c + (uv - c) / z * 10.0;
        vec4 a = fromC(s);
        vec4 b = getTo(s2 * 1.0);
        float inside = 1.0 - step(0.5, max(abs(s2.x - 0.5), abs(s2.y - 0.5)));
        col = mix(a, b, inside * smoothstep(0.0, 0.15, q));
        if (q > 0.98) col = toC(uv);
    } else if (t == 131 || t == 132) {         // pull in / pull out (smooth camera dolly)
        float d = t == 131 ? 1.0 : -1.0;
        float za = 1.0 + d * 0.35 * ease(q);
        float zb = 1.0 - d * 0.35 * ease(1.0 - q);
        vec4 a = fromC(c + (uv - c) / max(za, 0.2));
        vec4 b = toC(c + (uv - c) / max(zb, 0.2));
        col = mix(a, b, smoothstep(0.3, 0.7, p));
    } else if (t == 133 || t == 134 || t == 135) {   // spin CCW / 180 / 360
        float turns = t == 133 ? -1.0 : (t == 134 ? 0.5 : 2.0);
        float k = p < 0.5 ? ease(p * 2.0) : ease(2.0 - p * 2.0);
        k = k * k;
        vec2 d = (uv - c) * asp;
        d = rot(d, (p < 0.5 ? 1.0 : -1.0) * k * 3.14159 * turns) * (1.0 + k * 0.8);
        vec2 s = d / asp + c;
        s = 1.0 - abs(mod(s + 1.0, 2.0) - 1.0);   // mirror the edges instead of smearing them
        col = p < 0.5 ? fromC(s) : toC(s);
    } else if (t == 136) {                     // whip pan down
        vec2 dir = vec2(0.0, -1.0);
        vec4 acc = vec4(0.0);
        for (int i = 0; i < 12; i++) {
            float k = float(i) / 11.0 - 0.5;
            vec2 s = uv + dir * (q + k * r * 0.3);
            acc += outside(s) ? toC(s - dir) : fromC(s);
        }
        col = acc / 12.0;
    } else if (t == 137) {                     // fast slide: quick push with a short motion smear
        float k = smoothstep(0.3, 0.7, p);
        vec4 acc = vec4(0.0);
        for (int i = 0; i < 6; i++) {
            float o = (float(i) / 5.0 - 0.5) * r * 0.12;
            vec2 a = uv + vec2(k + o, 0.0);
            acc += a.x < 1.0 ? fromC(a) : toC(a - vec2(1.0, 0.0));
        }
        col = acc / 6.0;
    } else if (t == 138) {                     // push: new clip pushes the old one up, old darkens
        float k = ease(q);
        vec2 a = uv + vec2(0.0, k);
        col = a.y < 1.0 ? fromC(a) * (1.0 - 0.5 * k) : toC(a - vec2(0.0, 1.0));
    } else if (t == 139) {                     // camera shake cut
        vec2 o = vec2(sin(p * 97.0), cos(p * 71.0)) * 0.04 * r;
        vec2 s = c + (uv - c) / (1.0 + 0.08 * r) + o;
        col = mix(fromC(s), toC(s), smoothstep(0.45, 0.55, p));
    } else if (t == 140) {                     // camera impact: hard zoom punch, flash and shake on the cut
        float hit = exp(-abs(p - 0.5) * 14.0);
        vec2 o = vec2(sin(p * 120.0), cos(p * 90.0)) * 0.03 * hit;
        vec2 s = c + (uv - c) / (1.0 + 0.25 * hit) + o;
        vec4 b = p < 0.5 ? fromC(s) : toC(s);
        col = vec4(b.rgb + vec3(hit * 0.55), 1.0);
    } else if (t == 141) {                     // offset slide: top half and bottom half slide opposite ways
        float k = ease(q);
        float dir = uv.y > 0.5 ? 1.0 : -1.0;
        vec2 a = uv + vec2(dir * k, 0.0);
        col = (a.x >= 0.0 && a.x < 1.0) ? fromC(a) : toC(a - vec2(dir, 0.0));
    } else if (t == 142) {                     // perspective zoom: tilt back and zoom into the next clip
        float k = p < 0.5 ? ease(p * 2.0) : ease(2.0 - p * 2.0);
        float y = uv.y;
        float w = 1.0 + k * 0.6 * (1.0 - y);
        vec2 s = vec2(0.5 + (uv.x - 0.5) * w, 0.5 + (y - 0.5) * (1.0 + k * 0.4));
        s = c + (s - c) / (1.0 + k * 0.5);
        vec4 a = p < 0.5 ? getFrom(s) : getTo(s);
        col = a * (1.0 - 0.3 * k);
    } else if (t == 143 || t == 146) {         // motion blur cut (horizontal) / directional blur (diagonal)
        vec2 dir = t == 143 ? vec2(1.0, 0.0) : normalize(vec2(1.0, 0.7));
        vec4 acc = vec4(0.0);
        for (int i = 0; i < 12; i++) {
            vec2 s = uv + dir * (float(i) / 11.0 - 0.5) * r * 0.18;
            acc += mix(fromC(s), toC(s), smoothstep(0.4, 0.6, p));
        }
        col = acc / 12.0;
    } else if (t == 144) {                     // radial (spin) blur transition
        vec4 acc = vec4(0.0);
        vec2 d = (uv - c) * asp;
        for (int i = 0; i < 12; i++) {
            vec2 s = rot(d, (float(i) / 11.0 - 0.5) * r * 0.5) / asp + c;
            acc += mix(fromC(s), toC(s), smoothstep(0.4, 0.6, p));
        }
        col = acc / 12.0;
    } else if (t == 145) {                     // zoom blur transition
        vec4 acc = vec4(0.0);
        for (int i = 0; i < 12; i++) {
            vec2 s = c + (uv - c) * (1.0 - float(i) / 11.0 * r * 0.3);
            acc += mix(fromC(s), toC(s), smoothstep(0.4, 0.6, p));
        }
        col = acc / 12.0;
    } else if (t == 147 || t == 148) {         // optical blur (soft glow) / defocus (round lens blur)
        vec4 acc = vec4(0.0);
        float rad = r * (t == 147 ? 0.03 : 0.045);
        for (int i = 0; i < 16; i++) {
            float a = float(i) * 2.39996;
            vec2 o = vec2(cos(a), sin(a)) * sqrt(float(i) / 16.0) * rad / asp;
            acc += mix(fromC(uv + o), toC(uv + o), smoothstep(0.4, 0.6, p));
        }
        col = acc / 16.0;
        if (t == 147) col.rgb += r * 0.25 * smoothstep(0.5, 1.0, dot(col.rgb, vec3(0.33)));
    } else if (t == 149) {                     // colour flash: magenta-orange flash on the cut
        vec4 base = mix(fromC(uv), toC(uv), smoothstep(0.45, 0.55, p));
        vec3 fc = mix(vec3(1.0, 0.25, 0.6), vec3(1.0, 0.65, 0.1), uv.y);
        col = vec4(mix(base.rgb, fc, pow(r, 1.5)), 1.0);
    } else if (t == 150) {                     // glare: bright soft bloom washes over, then reveals
        vec4 base = mix(fromC(uv), toC(uv), smoothstep(0.42, 0.58, p));
        vec4 bl = vec4(0.0);
        for (int i = 0; i < 8; i++) {
            float a = float(i) * 0.785;
            bl += mix(fromC(uv + vec2(cos(a), sin(a)) * 0.03), toC(uv + vec2(cos(a), sin(a)) * 0.03), smoothstep(0.42, 0.58, p));
        }
        bl /= 8.0;
        float g = exp(-length((uv - vec2(0.3, 0.3)) * asp) * 2.0);
        col = vec4(base.rgb + bl.rgb * pow(r, 1.5) * 0.5 + vec3(1.0, 0.95, 0.85) * g * pow(r, 1.5) * 0.6, 1.0);
    } else if (t == 151 || t == 152) {         // fire burn / paper burn: edge eats the old clip with glowing border
        float n = fbm(uv * vec2(4.0 * uRatio, 4.0) + 3.0);
        float th = q * 1.3 - 0.15;
        float v = n + (t == 152 ? (1.0 - uv.y) * 0.3 : 0.0) - th;
        float edge = smoothstep(0.08, 0.0, abs(v));
        vec4 base = v > 0.0 ? fromC(uv) : toC(uv);
        vec3 ec = t == 151 ? vec3(1.0, 0.45, 0.05) : vec3(0.25, 0.12, 0.05);
        if (t == 152) base.rgb *= mix(1.0, 0.35, smoothstep(0.12, 0.0, v) * step(0.0, v));
        col = vec4(base.rgb + ec * edge * (t == 151 ? 1.6 : 0.0) + vec3(1.0, 0.8, 0.3) * smoothstep(0.02, 0.0, abs(v)) * 1.2, 1.0);
        if (t == 152) col.rgb = mix(col.rgb, ec, edge * 0.7 * step(0.0, v));
    } else if (t == 153) {                     // ink drop: ink blots spread from a few points
        float m = 0.0;
        float R = pow(q, 1.6) * 0.75;
        for (int i = 0; i < 5; i++) {
            float fi = float(i);
            vec2 pt = vec2(0.2 + 0.6 * fract(fi * 0.618 + 0.13), 0.2 + 0.6 * fract(fi * 0.382 + 0.71));
            float d = length((uv - pt) * asp) + (fbm(uv * 8.0 + fi) - 0.5) * 0.15;
            m = max(m, 1.0 - smoothstep(R - 0.03, R, d));
        }
        if (q > 0.97) m = 1.0;
        vec4 ink = vec4(0.04, 0.04, 0.06, 1.0);
        float rim = m * (1.0 - m) * 4.0;
        col = mix(fromC(uv), toC(uv), m);
        col = mix(col, ink, rim * 0.8);
    } else if (t == 154) {                     // smoke wipe: drifting smoke covers and clears
        float n = fbm(uv * vec2(3.0 * uRatio, 3.0) + vec2(p * 2.0, -p));
        float sm = smoothstep(0.3, 1.0, r * (0.35 + 0.9 * n)) * 0.92;
        vec4 base = mix(fromC(uv), toC(uv), smoothstep(0.4, 0.6, p + (n - 0.5) * 0.2));
        col = mix(base, vec4(vec3(0.85 + 0.1 * n), 1.0), sm);
    } else if (t == 155) {                     // sun flare cut: warm sun flare sweeps across on the cut
        vec2 sp = vec2(mix(-0.2, 1.2, q), 0.25);
        float d = length((uv - sp) * asp);
        float fl = exp(-d * 4.0) * 1.4 + exp(-abs(uv.y - sp.y) * 30.0) * 0.4;
        vec4 base = mix(fromC(uv), toC(uv), smoothstep(0.45, 0.55, p));
        col = vec4(base.rgb + vec3(1.0, 0.7, 0.3) * fl * r * 1.5, 1.0);
    } else if (t == 156) {                     // neon flash: pink-blue neon edges flicker on the cut
        vec4 base = p < 0.5 ? fromC(uv) : toC(uv);
        vec2 e = vec2(1.0 / 300.0);
        vec4 bx = p < 0.5 ? fromC(uv + vec2(e.x, 0.0)) : toC(uv + vec2(e.x, 0.0));
        vec4 by = p < 0.5 ? fromC(uv + vec2(0.0, e.y)) : toC(uv + vec2(0.0, e.y));
        float ed = clamp(length(bx.rgb - base.rgb) + length(by.rgb - base.rgb), 0.0, 1.0) * 4.0;
        vec3 nc = mix(vec3(1.0, 0.1, 0.8), vec3(0.1, 0.8, 1.0), uv.x);
        float fl = step(0.3, hash(vec2(floor(p * 20.0), 1.0)));
        col = vec4(mix(base.rgb, base.rgb * 0.2 + nc * ed, r * fl) + nc * pow(r, 3.0) * 0.4, 1.0);
    } else if (t == 157 || t == 159) {         // RGB split / chromatic shift: channels slide apart and back
        float a = r * (t == 157 ? 0.06 : 0.03);
        vec2 o = t == 157 ? vec2(a, 0.0) : (uv - c) * a * 3.0;
        bool b = p >= 0.5;
        float R = b ? toC(uv + o).r : fromC(uv + o).r;
        float G = b ? toC(uv).g : fromC(uv).g;
        float B = b ? toC(uv - o).b : fromC(uv - o).b;
        col = vec4(R, G, B, 1.0);
    } else if (t == 158) {                     // VHS distortion: wobbling lines, colour bleed and noise
        float w = sin(uv.y * 30.0 + p * 40.0) * 0.012 * r + (hash(vec2(floor(uv.y * 80.0), floor(p * 20.0))) - 0.5) * 0.04 * r * step(0.85, hash(vec2(floor(uv.y * 12.0), floor(p * 15.0))));
        vec2 a = vec2(uv.x + w, uv.y);
        bool b = p >= 0.5;
        float R = b ? toC(a + vec2(0.006 * r, 0.0)).r : fromC(a + vec2(0.006 * r, 0.0)).r;
        vec4 m = b ? toC(a) : fromC(a);
        col = vec4(R, m.g, m.b, 1.0);
        col.rgb += (hash(uv * 300.0 + p) - 0.5) * 0.25 * r;
        col.rgb *= 0.9 + 0.1 * sin(uv.y * 400.0);
    } else if (t == 160 || t == 161 || t == 162) {   // linear wipe right-to-left / up / down
        float e = 0.06;
        float x = t == 160 ? 1.0 - uv.x : (t == 161 ? uv.y : 1.0 - uv.y);
        float m = 1.0 - smoothstep(q * (1.0 + e) - e, q * (1.0 + e), x);
        col = mix(fromC(uv), toC(uv), m);
    } else if (t == 163 || t == 164) {         // barn doors vertical / horizontal (open from the middle)
        float d = t == 163 ? abs(uv.x - 0.5) : abs(uv.y - 0.5);
        float m = 1.0 - smoothstep(q * 0.52 - 0.02, q * 0.52, d);
        col = mix(fromC(uv), toC(uv), m);
    } else if (t == 165) {                     // radial wipe from the centre-top (sweeping like a radar)
        vec2 d = (uv - vec2(0.5, 0.5)) * asp;
        float a = fract(atan(d.x, d.y) / 6.28318 + 1.0);
        float m = 1.0 - smoothstep(q - 0.01, q + 0.01, a);
        col = mix(fromC(uv), toC(uv), m);
    } else if (t == 166) {                     // wedge wipe: opens like a fan from the top
        vec2 d = (uv - c) * asp;
        float a = abs(atan(d.x, d.y)) / 3.14159;
        float m = 1.0 - smoothstep(q - 0.01, q + 0.01, a);
        col = mix(fromC(uv), toC(uv), m);
    } else if (t == 167) {                     // triangle iris
        vec2 d = (uv - c) * asp;
        d.y = -d.y + 0.08;
        float tri = max(abs(d.x) * 0.866 + d.y * 0.5, -d.y);
        float R = pow(q, 1.5) * 0.95;
        float m = 1.0 - smoothstep(R - 0.01, R, tri);
        col = mix(fromC(uv), toC(uv), m);
    } else if (t == 168) {                     // brush stroke: three painted strokes uncover the new clip
        float m = 0.0;
        for (int i = 0; i < 3; i++) {
            float fi = float(i);
            float y0 = (fi + 0.5) / 3.0;
            float band = smoothstep(0.2, 0.15, abs(uv.y - y0 + (fbm(uv * vec2(3.0, 20.0) + fi) - 0.5) * 0.08));
            float lp = clamp(q * 3.0 - fi * 0.8, 0.0, 1.0);
            float x = mod(fi, 2.0) < 0.5 ? uv.x : 1.0 - uv.x;
            float head = lp * 1.15 + (fbm(uv * vec2(20.0, 6.0) + fi * 3.0) - 0.5) * 0.15;
            m = max(m, band * step(x, head));
        }
        if (q > 0.97) m = 1.0;
        col = mix(fromC(uv), toC(uv), m);
    } else if (t == 169) {                     // torn paper: old clip tears and lifts away
        float edge = 0.5 + (fbm(vec2(uv.y * 12.0, 1.0)) - 0.5) * 0.12 + (hash(vec2(floor(uv.y * 60.0), 3.0)) - 0.5) * 0.015;
        float k = ease(q);
        float left = edge - k * 0.8;
        float right = edge + k * 0.8;
        vec4 b = toC(uv);
        if (uv.x < left) col = fromC(uv + vec2(k * 0.8, 0.0));
        else if (uv.x > right) col = fromC(uv - vec2(k * 0.8, 0.0));
        else col = b;
        float rim = smoothstep(0.012, 0.0, min(abs(uv.x - left), abs(uv.x - right))) * step(0.001, k);
        col = mix(col, vec4(0.96, 0.95, 0.9, 1.0), rim);
        col.rgb *= 1.0 - 0.35 * smoothstep(0.04, 0.0, min(abs(uv.x - left), abs(uv.x - right))) * step(left, uv.x) * step(uv.x, right) * step(0.001, k);
    } else if (t == 170) {                     // curtain open: red stage curtains part to show the new clip
        float k = p < 0.5 ? 0.0 : ease(p * 2.0 - 1.0);
        float close = p < 0.5 ? ease(p * 2.0) : 1.0;
        float halfw = 0.5 * close * (1.0 - k);
        float d = abs(uv.x - 0.5);
        bool cur = d > 0.5 - halfw;
        vec4 base = p < 0.5 ? fromC(uv) : toC(uv);
        float fold = 0.55 + 0.45 * sin(uv.x * 70.0 + uv.y * 2.0);
        vec4 cc = vec4(vec3(0.55, 0.04, 0.06) * fold, 1.0);
        col = cur ? cc : base;
    } else if (t == 171) {                     // origami: the old frame folds in four strips like paper
        float k = ease(q);
        float sx = uv.x * 4.0; float i = floor(sx); float f = fract(sx);
        float ang = k * 1.5708;
        float w = cos(ang);
        float odd = mod(i, 2.0);
        float fx = odd < 0.5 ? f / max(w, 0.001) : 1.0 - (1.0 - f) / max(w, 0.001);
        vec4 b = toC(uv);
        if (fx >= 0.0 && fx <= 1.0 && k < 0.999) {
            vec4 a = fromC(vec2((i + fx) / 4.0, uv.y));
            col = a * (1.0 - 0.5 * k) * (odd < 0.5 ? 1.0 : 0.8);
        } else col = b;
    } else if (t == 172 || t == 173) {         // swing in / swing out (door hinge on the left)
        bool sin2 = t == 172;
        float k = sin2 ? 1.0 - ease(q) : ease(q);
        float ang = k * 1.4;
        float w = cos(ang);
        float x = uv.x / max(w, 0.001);
        float sy = 1.0 + sin(ang) * 0.35 * x;
        vec2 s = vec2(x, 0.5 + (uv.y - 0.5) * sy);
        vec4 back = sin2 ? fromC(uv) : toC(uv);
        vec4 fr = sin2 ? toC(s) : fromC(s);
        col = outside(s) ? back * 0.7 : fr * (1.0 - 0.4 * k);
    } else if (t == 174) {                     // shatter: frame breaks into glass shards that fall away
        vec2 g = uv * vec2(6.0 * uRatio, 6.0);
        vec2 id = floor(g); vec2 fp = fract(g);
        float md = 9.0; float md2 = 9.0; vec2 cell = vec2(0.0);
        for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
            vec2 o = vec2(float(x), float(y));
            vec2 pt = o + vec2(hash(id + o), hash(id + o + 7.0));
            float d = length(pt - fp);
            if (d < md) { md2 = md; md = d; cell = id + o; } else if (d < md2) { md2 = d; }
        }
        float hs = hash(cell);
        float k = clamp(q * 1.6 - hs * 0.6, 0.0, 1.0);
        vec2 fall = vec2((hs - 0.5) * 0.3, -1.2 * k * k) * k;
        vec2 s = c + rot(uv - c - fall, (hs - 0.5) * k * 2.0);
        col = (k < 0.99 && !outside(s)) ? fromC(s) * (1.0 - 0.3 * k) : toC(uv);
        col.rgb += vec3(0.9) * (1.0 - smoothstep(0.0, 0.06, md2 - md)) * smoothstep(0.0, 0.05, q) * (1.0 - smoothstep(0.12, 0.3, q));
    } else if (t == 175) {                     // kaleidoscope transition
        vec2 d = (uv - c) * asp;
        float a = atan(d.y, d.x) + r * 2.0; float l = length(d);
        float seg = 6.2831 / 6.0;
        a = mod(a, seg); a = abs(a - seg * 0.5);
        vec2 kv = vec2(cos(a), sin(a)) * l;
        vec2 s = mix(uv, kv / asp + c, smoothstep(0.0, 0.4, r));
        col = mix(fromC(s), toC(s), smoothstep(0.4, 0.6, p));
    } else if (t == 176 || t == 177) {         // split screen open / close (two halves slide apart / together)
        float k = ease(q);
        if (t == 176) {
            float off = k * 0.5;
            if (uv.x < 0.5 - off) col = fromC(uv + vec2(off, 0.0));
            else if (uv.x > 0.5 + off) col = fromC(uv - vec2(off, 0.0));
            else col = toC(uv);
        } else {
            float off = (1.0 - k) * 0.5;
            if (uv.x < k * 0.5) col = toC(uv + vec2(off, 0.0));
            else if (uv.x > 1.0 - k * 0.5) col = toC(uv - vec2(off, 0.0));
            else col = fromC(uv);
        }
    } else if (t == 178 || t == 179) {         // vertical / horizontal slices slide in staggered
        float n = 6.0;
        float coord = t == 178 ? uv.x : uv.y;
        float i = floor(coord * n);
        float k = clamp(q * 1.6 - i / n * 0.6, 0.0, 1.0);
        k = ease(k);
        float dir = mod(i, 2.0) < 0.5 ? 1.0 : -1.0;
        vec2 o = t == 178 ? vec2(0.0, dir * (1.0 - k)) : vec2(dir * (1.0 - k), 0.0);
        vec2 s = uv + o;
        col = (k > 0.0 && !outside(s)) ? toC(s) : fromC(uv);
    } else if (t == 180) {                     // multi-panel slide: 3 panels slide in one after another
        float i = floor(uv.y * 3.0);
        float k = ease(clamp(q * 1.8 - i * 0.4, 0.0, 1.0));
        vec2 s = uv + vec2(1.0 - k, 0.0);
        vec4 b = s.x <= 1.0 ? toC(s) : fromC(uv);
        float line = smoothstep(0.006, 0.0, abs(fract(uv.y * 3.0) - 0.0)) * step(0.01, q) * step(q, 0.99);
        col = mix(b, vec4(1.0), line);
    } else if (t == 181) {                     // speed ramp: old clip speeds up into a zoom smear, new one slows in
        float sp = pow(r, 2.0);
        vec4 acc = vec4(0.0);
        for (int i = 0; i < 10; i++) {
            float k = float(i) / 9.0;
            vec2 s = uv + vec2(sp * 0.25 * (k - 0.5), 0.0);
            s = c + (s - c) / (1.0 + sp * 0.3 * k);
            acc += p < 0.5 ? fromC(s) : toC(s);
        }
        col = acc / 10.0;
    } else {
        col = p < 0.5 ? fromC(uv) : toC(uv);
    }
    gl_FragColor = vec4(col.rgb, 1.0);
}
"""
}
