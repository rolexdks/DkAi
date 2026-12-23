vec3 fx(vec2 uv) { vec3 c = vec3(0.0); vec2 d = uv - 0.5; for (int i = 0; i < 12; i++) c += tex(uv - d * float(i) * 0.015 * uK); return c / 12.0; }
