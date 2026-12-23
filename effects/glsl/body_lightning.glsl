vec3 fx(vec2 uv) {
    float e = bodyEdge(uv + (vec2(noise(uv * 40.0 + uTime * 10.0), noise(uv * 40.0 - uTime * 10.0)) - 0.5) * 0.02, 5.0);
    float flick = step(0.3, noise(vec2(uTime * 15.0, 1.0)));
    return tex(uv) + vec3(0.6, 0.8, 1.0) * e * 2.0 * flick * uK;
}
