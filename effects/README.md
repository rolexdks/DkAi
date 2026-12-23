# DK Video Editor – downloadable effects

The app downloads everything in this folder at runtime (nothing is bundled in the APK):

- `catalog.json` – list of effects (id, name, category video/body/photo, group, default length)
- `glsl/<id>.glsl` – GLSL ES 1.00 code defining `vec3 fx(vec2 uv)`
- `preview/<id>.jpg` – animated preview strip (4 square frames)
- `prelude.glsl` – shared helpers (copy of the one built into the app)

Add an effect: add it to one of `tools/fx_*.py`, then run `python3 tools/build.py` (validates every
shader with glslangValidator and writes the catalog) and `python3 tools/preview.py <id>`.
Push to `main`; the app shows the new effect next time the Effects panel opens.
