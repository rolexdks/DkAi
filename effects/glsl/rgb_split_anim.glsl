vec3 fx(vec2 uv) {
    vec2 o = vec2(sin(uTime * 7.0), cos(uTime * 5.0)) * 0.012 * uK;
    return vec3(tex(uv + o).r, tex(uv).g, tex(uv - o).b);
}
