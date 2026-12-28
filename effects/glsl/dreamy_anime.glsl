vec3 fx(vec2 uv) {
    vec3 s = blur(uv, 3.0); vec3 c = floor(s * 8.0 + 0.5) / 8.0;
    vec3 hsv = rgb2hsv(c); hsv.y = min(1.0, hsv.y * 1.35); hsv.z = min(1.0, hsv.z * 1.08);
    c = hsv2rgb(hsv);
    float sky = smoothstep(0.5, 1.0, uv.y) * step(0.5, s.b - s.r + 0.5);
    c = mix(c, c + vec3(0.05, 0.1, 0.2), sky * 0.5);
    c = screenB(c, bigBlur(uv, 18.0) * 0.25);
    return mix(tex(uv), c * (1.0 - smoothstep(0.3, 0.6, edges(uv, 1.0)) * 0.5), uK);
}
