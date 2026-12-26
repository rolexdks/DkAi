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
    vec3 acc = vec3(0.0); float ws = 0.0;
    for (int k = 0; k < 6; k++) {
        float a = float(k) * PI / 3.0;
        for (int j = 1; j < 6; j++) {
            float r = float(j) / 5.0 * 26.0 * uK;
            vec3 s = tex(uv + vec2(cos(a), sin(a)) * r / uRes);
            float w = 1.0 + pow(luma(s), 5.0) * 14.0; acc += s * w; ws += w;
        }
    }
    return mix(tex(uv), acc / ws, clamp(uK * 1.3, 0.0, 1.0));
}
