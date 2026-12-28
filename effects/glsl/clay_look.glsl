vec3 fx(vec2 uv) {
    vec3 c = bigBlur(uv, 4.0); c = floor(c * 7.0 + 0.5) / 7.0;
    float h = luma(blur(uv, 3.0)); float hx = luma(blur(uv + vec2(2.0, 0.0) / uRes, 3.0)); float hy = luma(blur(uv + vec2(0.0, 2.0) / uRes, 3.0));
    vec3 n = normalize(vec3((h - hx) * 6.0, (h - hy) * 6.0, 1.0));
    float light = 0.75 + 0.35 * dot(n, normalize(vec3(-0.5, 0.6, 0.8)));
    vec3 hsv = rgb2hsv(c); hsv.y *= 1.2;
    return mix(tex(uv), hsv2rgb(hsv) * light, uK);
}
