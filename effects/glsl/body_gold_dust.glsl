vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float zone = clamp(bodyDil(uv, 40.0) - body(uv) * 0.7, 0.0, 1.0);
    vec2 p = uv * vec2(asp(), 1.0) * 30.0; p.y -= uTime * 1.5;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float tw = 0.5 + 0.5 * sin(uTime * 7.0 + hash(id) * 40.0);
    float s = step(0.88, hash(id)) * sparkle(f, 0.22 * tw);
    return c + vec3(1.0, 0.8, 0.35) * s * zone * 1.6 * uK;
}
