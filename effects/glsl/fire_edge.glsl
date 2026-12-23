vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float n = fbm(vec2(uv.x * 6.0, uv.y * 3.0 - uTime * 2.0));
    float f = smoothstep(0.35, 0.0, uv.y - n * 0.35);
    vec3 fire = mix(vec3(1.0, 0.2, 0.0), vec3(1.0, 0.9, 0.3), f);
    return mix(c, screenB(c, fire * f), uK);
}
