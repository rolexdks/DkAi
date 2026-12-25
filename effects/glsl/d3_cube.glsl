vec2 plane3d(vec2 uv, float yaw, float pitch, float roll, float dist) {
    vec2 p = toC(uv);
    vec3 d = vec3(p, 1.6);
    float cy = cos(yaw); float sy = sin(yaw); float cp = cos(pitch); float sp = sin(pitch);
    vec3 n = vec3(sy * cp, -sp, cy * cp);
    vec3 ax = vec3(cy, 0.0, -sy);
    vec3 ay = cross(n, ax);
    vec3 c0 = vec3(0.0, 0.0, 1.6 * dist);
    float den = dot(n, d);
    if (abs(den) < 1e-4) return vec2(-1.0);
    float t = dot(n, c0) / den;
    if (t <= 0.0) return vec2(-1.0);
    vec3 h = d * t - c0;
    vec2 q = rot2(vec2(dot(h, ax), dot(h, ay)), roll);
    return fromC(q);
}
bool inside(vec2 u) { return u.x >= 0.0 && u.x <= 1.0 && u.y >= 0.0 && u.y <= 1.0; }
vec3 back3d(vec2 uv) { return bigBlur(uv, 28.0) * 0.28; }

vec3 fx(vec2 uv) {
    float a = mod(uTime * 0.9, 1.5708 * 2.0) * uK;
    a = mod(a, 1.5708);
    float ca = cos(a); float sa = sin(a);
    float tot = ca + sa;
    float X = uv.x * tot;
    float y0 = (uv.y - 0.5) * 1.15;
    if (X < ca) {
        float fx2 = X / max(ca, 1e-3); float hs = mix(1.0 - 0.3 * sa, 1.0, fx2);
        vec2 s = vec2(fx2, y0 / hs + 0.5);
        return inside(s) ? tex(s) * (1.0 - 0.5 * sa) : back3d(uv);
    }
    float tx = (X - ca) / max(sa, 1e-3); float hs = mix(1.0, 1.0 - 0.3 * ca, tx);
    vec2 s = vec2(tx, y0 / hs + 0.5);
    return inside(s) ? tex(s) * (1.0 - 0.5 * ca) : back3d(uv);
}
