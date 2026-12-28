"""Renders the animated picker tiles of the GLSL transitions (id >= FIRST) into one atlas.

Each row is one transition (row = id - FIRST), each column one frame (p = k / (N - 1)).
Uses the real shader from TransitionShader.kt, so the tile looks exactly like the export.
Run: python3 effects/tools/transition_thumbs.py   (needs moderngl + EGL, numpy, Pillow)
"""
import os, re, moderngl, numpy as np
from PIL import Image, ImageDraw

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
KT = os.path.join(ROOT, "app/src/main/java/com/dk/videoeditor/engine/opengl/TransitionShader.kt")
OUT = os.path.join(ROOT, "app/src/main/assets/transition_thumbs.jpg")
FIRST, N, W, H = 59, 16, 96, 60

FR = open(KT).read().split('const val FRAGMENT = """', 1)[1].split('"""', 1)[0]
HDR = re.compile(r'^    (\} else )?if \(((?:t == \d+)(?: \|\| t == \d+)*)\) \{.*$')

def ids():
    return sorted({int(x) for l in FR.split("\n") if HDR.match(l) for x in re.findall(r"\d+", HDR.match(l).group(2))})

def spec(i):
    L = FR.split("\n")
    first = next(k for k, l in enumerate(L) if HDR.match(l) and not l.lstrip().startswith("}"))
    e = L.index("    } else {"); end = next(k for k in range(e + 1, len(L)) if L[k] == "    }")
    st = [(k, {int(x) for x in re.findall(r"\d+", HDR.match(L[k]).group(2))}) for k in range(first, e) if HDR.match(L[k])]
    j = [n for n, (k, s) in enumerate(st) if i in s][0]; to = st[j + 1][0] if j + 1 < len(st) else e
    return "\n".join([f"#define DK_TT {i}"] + L[:first] + ["    {"] + L[st[j][0] + 1:to] + ["    }"] + L[end + 1:])

def frame(b, s=4):
    """Same look as frame() in TransitionPanel.kt: warm clip A, cool clip B."""
    w, h = W * s, H * s
    c0, c1 = ((0x2E, 0x7D, 0xFF), (0x27, 0xC3, 0xA8)) if b else ((0xFF, 0x8A, 0x3D), (0xB0, 0x3A, 0x7A))
    y, x = np.mgrid[0:h, 0:w]; t = ((x / w + y / h) / 2)[..., None]
    img = Image.fromarray((np.array(c0) * (1 - t) + np.array(c1) * t).astype("uint8"))
    d = ImageDraw.Draw(img, "RGBA")
    cx, cy = (0.3 * w, 0.55 * h) if b else (0.68 * w, 0.4 * h); rr = min(w, h) * 0.16
    d.ellipse([cx - rr, cy - rr, cx + rr, cy + rr], fill=(255, 255, 255, 217))
    d.rectangle([0, 0.75 * h, w, h], fill=(0, 0, 0, 64))
    return img.resize((W * 2, H * 2), Image.LANCZOS)

def main():
    ctx = moderngl.create_standalone_context(backend="egl")
    def tex(im):
        t = ctx.texture(im.size, 3, im.transpose(Image.FLIP_TOP_BOTTOM).tobytes()); t.repeat_x = t.repeat_y = False
        t.filter = (moderngl.LINEAR, moderngl.LINEAR); return t
    ta, tb = tex(frame(False)), tex(frame(True))
    vs = "#version 100\nattribute vec2 aPos; varying vec2 vUv; void main(){vUv=aPos*0.5+0.5; gl_Position=vec4(aPos,0.0,1.0);}"
    vbo = ctx.buffer(np.array([-1, -1, 1, -1, -1, 1, 1, 1], "f4").tobytes())
    fbo = ctx.simple_framebuffer((W * 2, H * 2))
    todo = [i for i in ids() if i >= FIRST]
    atlas = Image.new("RGB", (W * N, H * (max(todo) - FIRST + 1)))
    for i in todo:
        prog = ctx.program(vertex_shader=vs, fragment_shader="#version 100\n" + spec(i))
        vao = ctx.simple_vertex_array(prog, vbo, "aPos")
        prog["uFrom"] = 0; prog["uTo"] = 1
        if "uRatio" in prog: prog["uRatio"] = W / H
        ta.use(0); tb.use(1)
        for k in range(N):
            prog["uP"] = k / (N - 1); fbo.use(); fbo.clear(); vao.render(moderngl.TRIANGLE_STRIP)
            im = Image.frombytes("RGB", (W * 2, H * 2), fbo.read(components=3)).transpose(Image.FLIP_TOP_BOTTOM)
            atlas.paste(im.resize((W, H), Image.LANCZOS), (k * W, (i - FIRST) * H))
    atlas.save(OUT, quality=82, optimize=True)
    print(OUT, atlas.size, os.path.getsize(OUT) // 1024, "KB")

if __name__ == "__main__":
    main()
