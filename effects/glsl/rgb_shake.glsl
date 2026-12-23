vec3 fx(vec2 uv) {
    float b = pow(abs(sin(uTime * PI * 2.0)), 3.0) * uK;
    vec2 o = vec2(noise(vec2(uTime * 20.0, 0.0)) - 0.5, noise(vec2(0.0, uTime * 20.0)) - 0.5) * 0.04 * b;
    vec2 s = vec2(0.012 * b, 0.0);
    return vec3(tex(uv + o + s).r, tex(uv + o).g, tex(uv + o - s).b);
}
