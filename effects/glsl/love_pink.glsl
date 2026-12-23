vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 p = overlayB(c, vec3(1.0, 0.6, 0.75)); p = screenB(p, vec3(1.0, 0.4, 0.6) * smoothstep(0.3, 1.0, length(toC(uv))) * 0.5); return mix(c, p, uK); }
