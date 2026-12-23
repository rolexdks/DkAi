vec3 fx(vec2 uv) { float b = body(uv); return mix(bigBlur(uv, 18.0 * uK), tex(uv), b); }
