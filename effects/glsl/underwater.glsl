vec3 fx(vec2 uv) {
    vec2 u = uv + vec2(sin(uv.y * 15.0 + uTime * 2.0), cos(uv.x * 12.0 + uTime * 1.7)) * 0.006 * uK;
    vec3 c = tex(u) * vec3(0.6, 0.9, 1.1) + vec3(0.0, 0.05, 0.1);
    float caust = pow(abs(sin(fbm(uv * 6.0 + uTime * 0.5) * 12.0)), 8.0) * 0.3;
    return mix(tex(uv), c + caust, uK);
}
