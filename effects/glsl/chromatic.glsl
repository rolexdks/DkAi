vec3 fx(vec2 uv) {
    vec2 d = (uv - 0.5) * 0.025 * uK;
    return vec3(tex(uv + d).r, tex(uv).g, tex(uv - d).b);
}
