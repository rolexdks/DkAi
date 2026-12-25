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
    float ph = fract(uTime * 0.5);
    float z = 1.0 + pow(ph, 3.0) * 6.0 * uK;
    vec3 c = vec3(0.0);
    for (int i = 0; i < 8; i++) { float f = float(i) / 8.0; c += tex(zoomUv(uv, z * (1.0 + f * 0.06 * ph * uK))); }
    c /= 8.0;
    return mix(c, vec3(1.0), smoothstep(0.85, 1.0, ph) * 0.6 * uK);
}
