vec3 fx(vec2 uv) {
    vec3 m0 = vec3(0.0); vec3 m1 = vec3(0.0); vec3 s0 = vec3(0.0); vec3 s1 = vec3(0.0);
    vec2 d = 1.5 / uRes;
    for (int j = -3; j <= 0; j++) for (int i = -3; i <= 0; i++) { vec3 c = tex(uv + vec2(float(i), float(j)) * d); m0 += c; s0 += c * c; }
    for (int j = 0; j <= 3; j++) for (int i = 0; i <= 3; i++) { vec3 c = tex(uv + vec2(float(i), float(j)) * d); m1 += c; s1 += c * c; }
    m0 /= 16.0; m1 /= 16.0; s0 = abs(s0 / 16.0 - m0 * m0); s1 = abs(s1 / 16.0 - m1 * m1);
    vec3 o = (s0.r + s0.g + s0.b < s1.r + s1.g + s1.b) ? m0 : m1;
    return mix(tex(uv), o, uK);
}
