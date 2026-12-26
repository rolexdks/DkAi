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

    const val FRAGMENT = """
precision highp float;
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
    } else {
        col = p < 0.5 ? fromC(uv) : toC(uv);
    }
    gl_FragColor = vec4(col.rgb, 1.0);
}
"""
}
