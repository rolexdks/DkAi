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
    float horizon = 0.34;
    if (uv.y >= horizon) {
        vec2 u = vec2((uv.x - 0.5) / 0.86 + 0.5, (uv.y - horizon) / (1.0 - horizon));
        return inside(u) ? mix(tex(uv), tex(u), uK) : mix(tex(uv), back3d(uv), uK);
    }
    float k = (horizon - uv.y) / horizon;
    float wob = sin(k * 40.0 - uTime * 3.0) * 0.004 * k;
    vec2 u = vec2((uv.x - 0.5) / (0.86 + 0.25 * k) + 0.5 + wob, k * 0.9);
    vec3 refl = inside(u) ? tex(u) * (0.55 - 0.45 * k) : vec3(0.0);
    return mix(tex(uv), refl, uK);
}
