vec3 fx(vec2 uv) {
    vec2 d = vec2(0.02, 0.0) * uK;
    vec3 a = tex(uv); vec3 b = tex(uv + d); vec3 c2 = tex(uv - d);
    return vec3(b.r, a.g, c2.b) * 0.7 + max(a - 0.6, 0.0) * hue(uv.x + uv.y) * 0.8 * uK + a * 0.3;
}
