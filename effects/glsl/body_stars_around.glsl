vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float zone = clamp(bodyDil(uv, 50.0) - body(uv), 0.0, 1.0);
    vec2 p = uv * vec2(asp(), 1.0) * 10.0; p = rot2(p - 5.0, uTime * 0.3) + 5.0;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float tw = 0.5 + 0.5 * sin(uTime * 5.0 + hash(id) * 20.0);
    float s = step(0.6, hash(id)) * smoothstep(0.03, -0.03, sdStar(f * 2.6, 0.5)) * tw;
    return c + vec3(1.0, 0.9, 0.5) * s * zone * uK;
}
