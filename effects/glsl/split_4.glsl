vec3 fx(vec2 uv) { return mix(tex(uv), tex(fract(uv * 2.0)), step(0.5, uK)); }
