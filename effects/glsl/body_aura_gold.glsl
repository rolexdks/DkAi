vec3 fx(vec2 uv) { float g = clamp(bodyDil(uv, 22.0 + 6.0 * sin(uTime * 3.0)) - body(uv), 0.0, 1.0); return screenB(tex(uv), vec3(1.0, 0.8, 0.3) * g * uK); }
