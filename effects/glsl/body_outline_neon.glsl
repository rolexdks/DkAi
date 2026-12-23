vec3 fx(vec2 uv) {
    float e = bodyEdge(uv, 5.0); float g = bodyEdge(uv, 18.0) * 0.6;
    vec3 n = hue(uv.y * 0.6 + uTime * 0.4);
    return tex(uv) * (1.0 - e * 0.5) + n * (e * 1.5 + g) * uK;
}
