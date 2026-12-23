vec3 fx(vec2 uv) {
    vec3 c = blur(uv, 1.5);
    vec3 h = rgb2hsv(c); h.y = min(1.0, h.y * 1.4); h.z = floor(h.z * 6.0 + 0.5) / 6.0;
    vec3 t = hsv2rgb(h);
    float e = smoothstep(0.25, 0.6, edges(uv, 1.2));
    return mix(tex(uv), t * (1.0 - e), uK);
}
