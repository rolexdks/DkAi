vec3 fx(vec2 uv) { float s = body(uv + vec2(-0.03, 0.03) * uK) * (1.0 - body(uv)); return tex(uv) * (1.0 - s * 0.6); }
