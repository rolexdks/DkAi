vec3 fx(vec2 uv) { vec2 d = 1.5 / uRes; float l = luma(tex(uv - d)) - luma(tex(uv + d)); return mix(tex(uv), vec3(0.5 + l * 2.0), uK); }
