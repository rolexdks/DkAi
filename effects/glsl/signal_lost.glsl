vec3 fx(vec2 uv) {
    float t = floor(uTime * 12.0); float burst = step(0.62, hash1(t));
    float roll = fract(uv.y + uTime * 0.7);
    vec3 c = tex(uv + vec2((hash1(floor(uv.y * 40.0) + t) - 0.5) * 0.05 * burst * uK, 0.0));
    float n = hash(uv * uRes + t);
    c = mix(c, vec3(n), burst * 0.7 * uK);
    c *= 1.0 - (1.0 - smoothstep(0.0, 0.04, abs(roll - 0.5))) * 0.4;
    vec3 bars = hue(floor(uv.x * 7.0) / 7.0);
    return mix(c, bars, step(0.93, hash1(t + 3.0)) * uK);
}
