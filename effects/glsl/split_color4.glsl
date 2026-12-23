vec3 fx(vec2 uv) { vec2 q = floor(uv * 2.0); vec3 c = tex(fract(uv * 2.0)); vec3 t = hue((q.x + q.y * 2.0) * 0.25); return mix(tex(uv), overlayB(c, t), step(0.5, uK)); }
