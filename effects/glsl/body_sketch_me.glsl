vec3 fx(vec2 uv) { float b = body(uv); float pl = clamp(luma(tex(uv)) / max(luma(blur(uv, 5.0)), 0.03), 0.0, 1.0); pl = pow(pl, 4.0); vec3 sk = vec3(pl); return mix(tex(uv), sk, b * uK); }
