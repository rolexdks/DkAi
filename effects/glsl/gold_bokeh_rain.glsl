vec3 lensBlur(vec2 uv, float r, float boost) {
    vec3 acc = vec3(0.0); float ws = 0.0;
    for (int i = 0; i < 32; i++) {
        float fi = float(i);
        float a = fi * 2.39996;
        float rr = sqrt((fi + 0.5) / 32.0) * r;
        vec3 s = tex(uv + vec2(cos(a), sin(a)) * rr / uRes);
        float w = 1.0 + pow(luma(s), 5.0) * boost;
        acc += s * w; ws += w;
    }
    return acc / ws;
}
vec3 lensBlurOval(vec2 uv, float r, float boost, vec2 squash) {
    vec3 acc = vec3(0.0); float ws = 0.0;
    for (int i = 0; i < 32; i++) {
        float fi = float(i);
        float a = fi * 2.39996;
        float rr = sqrt((fi + 0.5) / 32.0) * r;
        vec3 s = tex(uv + vec2(cos(a), sin(a)) * squash * rr / uRes);
        float w = 1.0 + pow(luma(s), 5.0) * boost;
        acc += s * w; ws += w;
    }
    return acc / ws;
}
vec3 dirBlur(vec2 uv, vec2 dir, float r) {
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 16; i++) { float f = float(i) / 15.0 - 0.5; acc += tex(uv + dir * f * r / uRes); }
    return acc / 16.0;
}
vec3 spinBlurC(vec2 uv, float ang) {
    vec2 p = toC(uv); vec3 acc = vec3(0.0);
    for (int i = 0; i < 16; i++) { float f = float(i) / 15.0 - 0.5; acc += tex(fromC(rot2(p, f * ang))); }
    return acc / 16.0;
}
vec3 zoomBlurC(vec2 uv, float s) {
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 16; i++) { float f = float(i) / 15.0; acc += tex(mix(uv, vec2(0.5), f * s)); }
    return acc / 16.0;
}
vec3 unsharp(vec2 uv, float amt) { vec3 c = tex(uv); return c + (c - blur(uv, 2.0)) * amt; }

vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv); vec3 acc = vec3(0.0);
    for (int i = 0; i < 24; i++) {
        float fi = float(i);
        vec2 pos = vec2((hash1(fi * 2.3) - 0.5) * asp(), 0.5 - fract(hash1(fi + 9.0) + uTime * 0.06 * (0.6 + hash1(fi))));
        float r = 0.015 + 0.035 * hash1(fi + 1.0);
        acc += vec3(1.0, 0.8, 0.4) * smoothstep(r, r * 0.5, length(p - pos)) * (0.25 + 0.2 * hash1(fi + 4.0));
    }
    return screenB(c, acc * uK);
}
