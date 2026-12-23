vec3 fx(vec2 uv) { vec2 q = vec2(fbm(uv * 3.0 + uTime * 0.3), fbm(uv * 3.0 + 5.0 - uTime * 0.3)); return tex(uv + (q - 0.5) * 0.12 * uK); }
