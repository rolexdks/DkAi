vec3 fx(vec2 uv) { float n = floor(mod(uTime * 2.0, 3.0)) + 1.0; return mix(tex(uv), tex(fract(uv * n)), step(0.5, uK)); }
