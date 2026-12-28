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
    vec2 dir = normalize(vec2(-1.0, 0.4));
    float e = dot(uv - vec2(1.0, 0.0), dir);
    float p = fract(uTime * 0.33) * 1.5;
    float R = 0.07 + 0.05 * uK;
    if (e > p) return tex(uv);
    float x = p - e;
    if (x > R) return tex(uv) * (0.55 + 0.45 * smoothstep(R, R * 4.0, x)); // page underneath, in the curl's shadow
    float s1 = R * asin(x / R); float s2 = R * (PI - asin(x / R));
    vec2 top = uv + dir * ((p - s2) - e);
    if (inside(top) && dot(top - vec2(1.0, 0.0), dir) >= 0.0) return mix(tex(top), vec3(0.95), 0.55) * (0.75 + 0.25 * x / R);
    vec2 und = uv + dir * ((p - s1) - e);
    return tex(und) * (0.55 + 0.45 * sqrt(1.0 - x / R));
}
