vec3 fx(vec2 uv) {
    vec2 g = uv * vec2(asp(), 1.0) * 12.0; vec2 id = floor(g); vec2 f = fract(g);
    float md = 9.0; vec2 mc = vec2(0.0);
    for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) { vec2 o = vec2(float(i), float(j)); vec2 r = o + vec2(hash(id + o), hash(id + o + 7.0)) - f; float d = dot(r, r); if (d < md) { md = d; mc = id + o + vec2(hash(id + o), hash(id + o + 7.0)); } }
    vec3 c = tex(mc / (vec2(asp(), 1.0) * 12.0));
    return mix(tex(uv), c, uK);
}
