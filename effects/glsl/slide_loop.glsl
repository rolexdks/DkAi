vec3 fx(vec2 uv) { return mix(tex(uv), texMir(uv + vec2(uTime * 0.25, 0.0)), uK); }
