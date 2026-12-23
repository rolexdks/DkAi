vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = uv + vec2(sin(uTime * 0.5) * 0.3, cos(uTime * 0.4) * 0.2);
    vec3 l = vec3(1.0, 0.45, 0.1) * smoothstep(0.9, 0.0, length(p - vec2(0.0, 1.0))) + vec3(1.0, 0.2, 0.4) * smoothstep(0.8, 0.0, length(p - vec2(1.1, 0.2))) * 0.7;
    return mix(c, screenB(c, l), uK);
}
