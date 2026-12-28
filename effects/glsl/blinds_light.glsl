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
    vec2 p = rot2(toC(uv), -0.6);
    float s = smoothstep(0.35, 0.5, fract(p.y * 9.0 + uTime * 0.05)) * smoothstep(0.95, 0.8, fract(p.y * 9.0 + uTime * 0.05));
    float fall = smoothstep(0.9, 0.0, length(toC(uv) - vec2(-0.3, 0.3)));
    vec3 c = tex(uv) * (1.0 - 0.35 * uK);
    return c + tex(uv) * vec3(1.0, 0.75, 0.45) * s * fall * 1.3 * uK;
}
