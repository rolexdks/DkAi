import json, os, sys, re
import moderngl, numpy as np
from PIL import Image
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
prelude = open(os.path.join(ROOT, "tools", "prelude.glsl")).read()
cat = json.load(open(os.path.join(ROOT, "catalog.json")))
only = set(sys.argv[1:])
S = 160
if os.path.exists("/tmp/m/t5.jpg"):
    img = Image.open("/tmp/m/t5.jpg").convert("RGB"); mask = Image.open("/tmp/m/masks/rmbg_fp32_t5.png").convert("L")
else:  # CI: sample frame from the unit test resources, no person mask
    img = Image.open(os.path.join(ROOT, "..", "app/src/test/resources/sample_frame.png")).convert("RGB"); mask = Image.new("L", img.size, 0)
w, h = img.size; box = (0, 60, w, 60 + w) if h > w else ((w - h) // 2, 0, (w + h) // 2, h)
img = img.crop(box).resize((S, S), Image.LANCZOS); mask = mask.resize((w, h)).crop(box).resize((S, S), Image.LANCZOS)
ctx = moderngl.create_standalone_context(backend="egl")
tex = ctx.texture((S, S), 3, np.asarray(img.transpose(Image.FLIP_TOP_BOTTOM)).tobytes())
mtex = ctx.texture((S, S), 1, np.asarray(mask).tobytes())
for t in (tex, mtex): t.repeat_x = t.repeat_y = False
vs = "#version 330\nin vec2 aPos; out vec2 vUv; void main(){ gl_Position=vec4(aPos,0.,1.); vUv=aPos*0.5+0.5; }"
vbo = ctx.buffer(np.array([-1, -1, 1, -1, -1, 1, 1, 1], dtype="f4").tobytes())
fbo = ctx.simple_framebuffer((S, S))
os.makedirs(os.path.join(ROOT, "preview"), exist_ok=True)
times = [0.35, 0.9, 1.45, 2.0]
for e in cat["effects"]:
    if only and e["id"] not in only: continue
    code = open(os.path.join(ROOT, "glsl", e["id"] + ".glsl")).read()
    fs = "#version 330\nout vec4 fragColor;\n" + prelude.replace("varying vec2 vUv;", "in vec2 vUv;") + code + "void main(){ fragColor = vec4(clamp(fx(vUv),0.,1.),1.); }"
    fs = fs.replace("texture2D(", "texture(").replace("precision highp float;", "")
    prog = ctx.program(vertex_shader=vs, fragment_shader=fs)
    vao = ctx.vertex_array(prog, [(vbo, "2f", "aPos")])
    def setu(n, v):
        if n in prog: prog[n].value = v
    setu("uRes", (S, S)); setu("uOut", (S, S)); setu("uT", (S / 2, S / 2)); setu("uRot", (1.0, 0.0)); setu("uScale", 1.0)
    setu("uMirror", 0.0); setu("uCropSize", (S, S)); setu("uCropTex", (0.0, 0.0, 1.0, 1.0)); setu("uK", 0.85)
    setu("uHasMask", 1.0 if e["mask"] else 0.0); setu("uTex", 0); setu("uMask", 1)
    tex.use(0); mtex.use(1)
    sheet = Image.new("RGB", (S * len(times), S))
    for i, t in enumerate(times):
        setu("uTime", t); setu("uProg", t / (e["ms"] / 1000.0))
        fbo.use(); fbo.clear(); vao.render(moderngl.TRIANGLE_STRIP)
        fr = Image.frombytes("RGB", (S, S), fbo.read(components=3)).transpose(Image.FLIP_TOP_BOTTOM)
        sheet.paste(fr, (i * S, 0))
    sheet.save(os.path.join(ROOT, "preview", e["id"] + ".jpg"), quality=78)
    vao.release(); prog.release()
print("done")
