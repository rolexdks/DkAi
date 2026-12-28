vec3 fx(vec2 uv) {
    float lv = mix(16.0, 3.0, uK);
    float dth = (hash(floor(uv * uRes / 2.0) + floor(uTime * 10.0)) - 0.5) * 0.5 / lv;
    return floor((tex(uv) + dth) * lv + 0.5) / lv;
}
