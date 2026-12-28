vec3 fx(vec2 uv) { float b = body(uv); vec3 s = vec3(0.0); for (int i = -6; i <= 6; i++) s += tex(uv + vec2(float(i) * 0.006 * uK, 0.0)); return mix(s / 13.0, tex(uv), b); }
