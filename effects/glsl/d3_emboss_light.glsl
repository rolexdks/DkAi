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
    vec2 d = 1.5 / uRes;
    float hx = luma(tex(uv + vec2(d.x, 0.0))) - luma(tex(uv - vec2(d.x, 0.0)));
    float hy = luma(tex(uv + vec2(0.0, d.y))) - luma(tex(uv - vec2(0.0, d.y)));
    vec3 n = normalize(vec3(-hx * 6.0, -hy * 6.0, 1.0));
    vec3 L = normalize(vec3(cos(uTime), sin(uTime), 0.8));
    float sh = 0.55 + 0.6 * dot(n, L);
    return mix(tex(uv), tex(uv) * sh + pow(max(dot(reflect(-L, n), vec3(0, 0, 1)), 0.0), 20.0) * 0.4, uK);
}
