vec3 fx(vec2 uv) {
    vec2 p = toC(uv);
    float a = atan(p.y, p.x) + uTime * 0.2; float r = length(p);
    float n = 6.0; float s = TAU / n;
    a = mod(a, s); a = abs(a - s * 0.5);
    vec2 q = vec2(cos(a), sin(a)) * r;
    return mix(tex(uv), tex(fromC(q)), uK);
}
