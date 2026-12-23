vec3 fx(vec2 uv) { return mix(tex(uv), tex(fract(uv * 3.0)), step(0.5, uK)); }
