vec3 fx(vec2 uv) { vec2 p = toC(uv); vec3 c = vec3(0.0); for (int i = -5; i <= 5; i++) c += tex(fromC(rot2(p, float(i) * 0.006 * uK))); return c / 11.0; }
