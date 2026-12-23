vec3 fx(vec2 uv) { float a = uProg * TAU * uK; vec2 u = fromC(rot2(toC(uv), a)); return (u.x < 0.0 || u.x > 1.0 || u.y < 0.0 || u.y > 1.0) ? vec3(0.0) : tex(u); }
