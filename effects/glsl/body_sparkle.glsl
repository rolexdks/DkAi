vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float zone = bodyDil(uv, 20.0);
    vec2 p = uv * vec2(asp(), 1.0) * 25.0;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float tw = 0.5 + 0.5 * sin(uTime * 6.0 + hash(id) * 30.0);
    float s = step(0.85, hash(id)) * sparkle(f, 0.25 * tw);
    return c + vec3(1.0, 0.95, 0.8) * s * zone * 1.5 * uK;
}
