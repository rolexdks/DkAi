vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 k = 1.0 - c; float s = 70.0;
    float dc = length(fract(rot2(uv * vec2(asp(), 1.0), 0.26) * s) - 0.5);
    float dm = length(fract(rot2(uv * vec2(asp(), 1.0), 1.31) * s) - 0.5);
    float dy = length(fract(uv * vec2(asp(), 1.0) * s) - 0.5);
    vec3 o = vec3(1.0);
    o -= vec3(1.0, 0.0, 0.0) * step(dc, sqrt(k.r) * 0.55);
    o -= vec3(0.0, 1.0, 0.0) * step(dm, sqrt(k.g) * 0.55);
    o -= vec3(0.0, 0.0, 1.0) * step(dy, sqrt(k.b) * 0.55);
    return mix(c, clamp(o, 0.0, 1.0), uK);
}
