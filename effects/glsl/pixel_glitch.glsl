vec3 fx(vec2 uv) {
    float l = luma(tex(uv));
    float th = 0.6 - 0.3 * uK;
    vec2 u = uv;
    if (l > th) u.y -= (l - th) * 0.25 * uK * (0.6 + 0.4 * sin(uTime * 3.0 + uv.x * 40.0));
    return tex(u);
}
