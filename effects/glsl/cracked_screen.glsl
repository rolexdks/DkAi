vec3 fx(vec2 uv) {
    vec2 p = uv * vec2(asp(), 1.0) * 5.0; vec2 ip = floor(p); vec2 fp = fract(p);
    float d1 = 9.0; float d2 = 9.0; vec2 best = vec2(0.0);
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        vec2 g = vec2(float(x), float(y)); vec2 o = vec2(hash(ip + g), hash(ip + g + 9.0));
        float d = length(g + o - fp);
        if (d < d1) { d2 = d1; d1 = d; best = ip + g; } else if (d < d2) d2 = d;
    }
    float crack = 1.0 - smoothstep(0.0, 0.04, d2 - d1);
    vec2 sh = (vec2(hash(best), hash(best + 3.0)) - 0.5) * 0.02 * uK;
    vec3 c = tex(uv + sh) * (0.92 + 0.16 * hash(best));
    return mix(c, vec3(0.95), crack * uK);
}
