vec3 fx(vec2 uv) {
    float j = (hash1(floor(uTime * 12.0)) - 0.5) * 0.004;
    vec3 c = tex(uv + vec2(0.0, j));
    float l = luma(c);
    vec3 s = vec3(l * 1.07, l * 0.9, l * 0.7);
    float flick = 0.9 + 0.1 * hash1(floor(uTime * 18.0));
    float scratch = step(0.995, hash(vec2(floor(uv.x * 300.0), floor(uTime * 10.0)))) * 0.6;
    float dust = step(0.9985, hash(floor(uv * uRes / 3.0) + floor(uTime * 12.0)));
    s = s * flick + scratch - dust * 0.6;
    s *= 1.0 - smoothstep(0.4, 1.0, length(toC(uv))) * 0.6;
    return mix(c, s, uK);
}
