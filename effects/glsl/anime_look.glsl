vec3 fx(vec2 uv) {
    vec3 c = blur(uv, 1.0);
    vec3 h = rgb2hsv(c); h.y = min(1.0, h.y * 1.35); h.z = mix(h.z, floor(h.z * 4.0 + 0.5) / 4.0, 0.7); h.z = min(1.0, h.z * 1.1);
    vec3 t = hsv2rgb(h) * vec3(1.0, 1.0, 1.06);
    float e = smoothstep(0.35, 0.7, edges(uv, 1.0));
    return mix(tex(uv), t * (1.0 - e * 0.85), uK);
}
