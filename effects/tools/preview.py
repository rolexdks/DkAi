import json, os, sys, re
import moderngl, numpy as np
from PIL import Image
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
prelude = open(os.path.join(ROOT, "tools", "prelude.glsl")).read()
cat = json.load(open(os.path.join(ROOT, "catalog.json")))
only = set(sys.argv[1:])
S = 200
DESIGN = 320.0  # must match FX_DESIGN_SHORT_SIDE in DkCompositorEffect.kt
# Same model photo for every effect (person in the middle, sharp lit street behind) so each look is easy to see;
# the mask lets body / background effects show where they act.
img = Image.open(os.path.join(ROOT, "tools", "preview_base.jpg")).convert("RGB").resize((S, S), Image.LANCZOS)
mask = Image.open(os.path.join(ROOT, "tools", "preview_mask.png")).convert("L").resize((S, S), Image.LANCZOS)
base = np.asarray(img, dtype=np.float32)
ctx = moderngl.create_standalone_context(backend="egl")
tex = ctx.texture((S, S), 3, np.asarray(img.transpose(Image.FLIP_TOP_BOTTOM)).tobytes())
mtex = ctx.texture((S, S), 1, np.asarray(mask).tobytes())
for t in (tex, mtex): t.repeat_x = t.repeat_y = False
vs = "#version 330\nin vec2 aPos; out vec2 vUv; void main(){ gl_Position=vec4(aPos,0.,1.); vUv=aPos*0.5+0.5; }"
vbo = ctx.buffer(np.array([-1, -1, 1, -1, -1, 1, 1, 1], dtype="f4").tobytes())
fbo = ctx.simple_framebuffer((S, S))
os.makedirs(os.path.join(ROOT, "preview"), exist_ok=True)
for e in cat["effects"]:
    if only and e["id"] not in only: continue
    code = open(os.path.join(ROOT, "glsl", e["id"] + ".glsl")).read()
    fs = "#version 330\nout vec4 fragColor;\n" + prelude.replace("varying vec2 vUv;", "in vec2 vUv;") + code + "void main(){ fragColor = vec4(clamp(fx(vUv),0.,1.),1.); }"
    fs = fs.replace("texture2D(", "texture(").replace("precision highp float;", "")
    prog = ctx.program(vertex_shader=vs, fragment_shader=fs)
    vao = ctx.vertex_array(prog, [(vbo, "2f", "aPos")])
    def setu(n, v):
        if n in prog: prog[n].value = v
    setu("uRes", (DESIGN, DESIGN)); setu("uOut", (S, S)); setu("uT", (S / 2, S / 2)); setu("uRot", (1.0, 0.0)); setu("uScale", 1.0)
    setu("uMirror", 0.0); setu("uCropSize", (S, S)); setu("uCropTex", (0.0, 0.0, 1.0, 1.0)); setu("uK", 1.0)
    setu("uHasMask", 1.0 if e["mask"] else 0.0); setu("uTex", 0); setu("uMask", 1)
    tex.use(0); mtex.use(1)
    # 16 moments over the whole effect; from each quarter keep the frame that differs most from the photo,
    # so flashes, one-shot reveals and sparkles are actually visible in the 4-frame preview.
    dur = max(e["ms"] / 1000.0, 2.4)
    ts = [0.15 + (dur * 0.95 - 0.15) * k / 15.0 for k in range(16)]
    frames = []
    for t in ts:
        setu("uTime", t); setu("uProg", min(t / (e["ms"] / 1000.0), 1.0))
        fbo.use(); fbo.clear(); vao.render(moderngl.TRIANGLE_STRIP)
        fr = Image.frombytes("RGB", (S, S), fbo.read(components=3)).transpose(Image.FLIP_TOP_BOTTOM)
        frames.append((float(np.abs(np.asarray(fr, dtype=np.float32) - base).mean()), fr))
    sheet = Image.new("RGB", (S * 4, S))
    for i in range(4):
        sheet.paste(max(frames[i * 4:(i + 1) * 4], key=lambda x: x[0])[1], (i * S, 0))
    sheet.save(os.path.join(ROOT, "preview", e["id"] + ".jpg"), quality=78)
    vao.release(); prog.release()
print("done")
