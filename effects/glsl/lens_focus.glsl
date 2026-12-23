vec3 fx(vec2 uv) { float f = abs(sin(uTime * 1.2)); return bigBlur(uv, f * 16.0 * uK); }
