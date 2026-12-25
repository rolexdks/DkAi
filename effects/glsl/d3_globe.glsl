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
    vec2 p = toC(uv) / 0.46;
    float r2 = dot(p, p);
    if (r2 > 1.0) return mix(tex(uv), back3d(uv), uK);
    float z = sqrt(1.0 - r2);
    vec2 s = vec2(atan(p.x, z) / PI + 0.5 + uTime * 0.08, asin(clamp(p.y, -1.0, 1.0)) / PI + 0.5);
    vec3 c = texMir(s);
    float light = 0.35 + 0.75 * max(0.0, dot(normalize(vec3(p, z)), normalize(vec3(-0.5, 0.5, 0.8))));
    float spec = pow(max(0.0, dot(normalize(vec3(p, z)), normalize(vec3(-0.35, 0.45, 0.82)))), 40.0) * 0.6;
    return mix(tex(uv), c * light + spec, uK);
}
