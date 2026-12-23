vec3 fx(vec2 uv) { vec3 c = vec3(0.0); for (int i = -6; i <= 6; i++) c += tex(uv + vec2(float(i) * 0.004 * uK, 0.0)); return c / 13.0; }
