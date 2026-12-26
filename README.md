# DK Video Editor (DkAi)

Native Android video editor — **Kotlin + Jetpack Compose + AndroidX Media3 (ExoPlayer/Transformer) + OpenGL ES shaders + on-device audio DSP/ML**.

**100% offline · Free · No watermark · No online/social feeds.** All media comes from your phone's storage.

## Download
Every push to `main` builds an APK with GitHub Actions. Open **Releases** (or the **Actions** tab → latest run → artifact) and install `DK-Video-Editor.apk` (Android 8.0+).

## Features (sab kaam karte hain)
- **Projects:** auto-save on every change, home screen list → *Continue editing* exactly where you left, duplicate, delete.
- **Canvas:** aspect 9:16 / 3:4 / 1:1 / 16:9, tap to select, drag, pinch zoom, two-finger rotate, yellow bounding box, fullscreen chevron.
- **Timeline:** unlimited layers (video overlays, text, adjustment, audio lanes), pinch-zoom ruler, fixed centre playhead, filmstrip thumbnails, waveforms, yellow trim handles, long-press drag to move/change lane, keyframes, full undo/redo.
- **Main tools:** Audio (Import from files, Extract from video), Text (18 fonts incl. Hindi, colour wheel, background styles, animations, alignment, apply to track), Voice (mic voiceover with live waveform), Captions (on-device speech recognition, Auto/Hindi/English/Hinglish, styles, editable lines), Doodle, Adjust (orange adjustment layer), Filters (20 presets, apply to all), Overlay (PIP), Sound FX (20 built-in synthesised effects + import), Cutout (Auto = ML Kit subject segmentation, Custom = brush), Sticker (emoji + PNG), Paste.
- **Adjust panel:** Brightness, Contrast, Blacks, Clarity, Exposure, Highlights, Shadows, Whites, Saturation · WB (Temperature, Tint) · HSL 8 colours · Style (Sharpen, Vignette, Fade, Noise reduction) · Colour wheels · Curves (Master/R/G/B) · Save adjustment presets · Reset.
- **Video clip tools:** Split, Volume, Speed, Effects, Delete, Adjust, Filters, Cutout, Voice enhance, Crop, Transform, Mirror, Overlay, Mask, Opacity, Replace, Copy, Duplicate, Slip, Extract audio, Audio FX, Fade audio, Freeze, Reverse, Green screen, Cut silence.
- **Audio tools:** Split, Volume, Fade, Volume ducking (VAD, attack 150 ms / release 400 ms, Voiceover or Voice in video, default 25%), Beats, Replace, Copy, Duplicate, Slip, Speed, Audio FX.
- **Export:** HD 720p / FHD 1080p / 2K / 4K, frame rate Auto / 20 / 24 / 25 / 30 / 50 / 60 / 90, H.264 + AAC `.mp4` saved to `Movies/DK Video Editor`, live % progress, cancel, share.
- **Performance:** device tier detection (RAM/CPU) automatically picks preview resolution, cache sizes and thumbnail density, so low-end phones stay smooth.

## New in this version
- **DK वीडियो डाउनलोडर 2 (faster, any link):** yellow triangle icon on Home opens the downloader hub: paste a link or type words to search, tabs for downloading / downloaded videos, and site accounts. Share a link and the popup shows the title and picture at once; pick a quality to see its size in MB, then tap **डाउनलोड शुरू करें** or **देखें** (watch without downloading). The engine is unpacked and pre-compiled once (no more slow start on every link), YouTube uses a fast path, and direct files download over 6 connections at full internet speed with resume. Login-only videos (Instagram 18+ / "not available to everyone", private accounts) need a one-time login inside DK; cookies stay on the phone. Links yt-dlp can't open (TeraBox, other sites) open in the DK browser: play the video and tap **वीडियो मिले** to download or watch it. DRM streams (Netflix etc.) can't be downloaded.
- **Video Downloader (वीडियो डाउनलोडर):** in Instagram / YouTube / Facebook / X / any site tap **Share → DK वीडियो डाउनलोडर** (or copy the link and open DK, or paste it in Home → Video Downloader). A popup opens over that app with every real quality (8K / 4K / 2K / 1080p / 720p …, MP4 or WebM) and audio (M4A / Opus). Tap one: the download runs in the background with a notification, even with the screen off, waits for internet, retries, and continues after a phone restart. Files go to `Movies/DK Downloads` and `Music/DK Downloads`; "DK में एडिट करें" opens the video in the editor. Engine: yt-dlp (auto-updated every 2 days) on Python 3.12 + QuickJS, downloaded once (~17 MB) from `models/ytdlp-python-3.12`. Only public videos (private / login-only posts can't be downloaded). Please download only videos you have the right to use.
- **Export keeps saving:** the export job is saved; if Android stops the app (battery saver, swipe away) or the phone restarts, the save starts again by itself. Settings → बैकग्राउंड में चलने दें removes the battery restriction / opens Autostart on Xiaomi, Vivo, Oppo, Realme, Samsung…
- **Fonts download from the internet:** 160 fonts (40+ Hindi). Only 4 small fonts are inside the APK (about 16 MB smaller). Tap a font to download it; old projects download their fonts by themselves. Fonts live in `fonts/` (run `python3 fonts/build_catalog.py` after adding a `.ttf` to `fonts/files` + `fonts/fonts.json`).
- **Background export:** the video keeps saving when you leave the app, swipe it away or lock the phone (foreground service + wake lock + Hindi progress notification with Cancel, tap the "saved" notification to watch).
- **Backgrounds behind a cut-out:** after Cutout, tap Background (बैकग्राउंड) to put one of 96 backgrounds (gradient, studio, bokeh, neon, Diwali/Holi, mountains, city night, space, pastel) or 16 colours / green screen behind the person, or upload your own from the gallery. Same picker in the thumbnail maker. Pictures live in `backgrounds/` (made by `backgrounds/make_backgrounds.py`) and download only when used.
- **New 3D DK logo** (adaptive + Android 13 themed icon, also on the home screen).

## Notes
- Frame rate higher than the source video keeps the source frames (no frame interpolation).
- Captions use Android's on-device speech recogniser (best on Android 13+ with the offline language pack). Without it, timed caption lines are created that you can type in.
- Auto cutout uses ML Kit via Google Play services (model is fetched once by Play services); a bundled selfie model is used as fallback.

## Build locally
```
gradle :app:assembleDebug
```
JDK 17, Android SDK 34.

## Structure
```
app/src/main/java/com/dk/videoeditor/
  model/            project data (serializable)
  data/             auto-save store, device profile
  editor/           EditorViewModel (all actions, undo/redo)
  engine/opengl/    GLSL compositor shader, filters, curves
  engine/media3/    preview player, export (Transformer), frame encoder, thumbnails
  engine/audio/     PCM decode, mixer, DSP, analysis, recorder, SFX
  engine/audio_ducking/  speech-based ducking
  engine/captions/  on-device captions
  engine/cutout/    ML Kit segmentation
  engine/render/    text/sticker/caption/doodle overlay renderer
  ui/canvas  ui/timeline  ui/sheets  ui/theme
```
