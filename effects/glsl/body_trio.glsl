vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float b = body(uv);
    float l = body(uv + vec2(0.3, 0.0)) * (1.0 - b); float r = body(uv - vec2(0.3, 0.0)) * (1.0 - b);
    c = mix(c, tex(uv + vec2(0.3, 0.0)), l * uK);
    return mix(c, tex(uv - vec2(0.3, 0.0)), r * (1.0 - l) * uK);
}
