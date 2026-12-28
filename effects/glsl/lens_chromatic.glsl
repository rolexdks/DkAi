vec3 fx(vec2 uv) {
    vec2 d = uv - 0.5; float k = 0.05 * uK * dot(d, d) * 4.0;
    return vec3(tex(uv + d * k).r, tex(uv).g, tex(uv - d * k).b);
}
