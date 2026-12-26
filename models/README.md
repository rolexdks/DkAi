# DK downloadable models and engine

Files here are NOT inside the APK. The app downloads them on first use (SHA-256 checked) from
raw.githubusercontent.com or the jsDelivr mirror.

- `selfie_segmenter.onnx` (0.45 MB): Google MediaPipe Selfie Segmenter (Apache-2.0), converted
  from `selfie_segmenter.tflite` (float16) to ONNX with tf2onnx; the MediaPipe custom
  `Convolution2DTransposeBias` op is replaced by a standard ConvTranspose (same output, max diff 1.5e-5).
  Input `1x256x256x3` RGB 0..1, output `1x256x256x1` person confidence. Used for body effects and
  the basic background cut.
- `ort-1.22.0/<abi>/*.so.gz`: native files of ONNX Runtime 1.22.0 (MIT, from Maven
  `com.microsoft.onnxruntime:onnxruntime-android:1.22.0`), gzip compressed. Loaded by
  `engine/ml/OrtNative.kt` so the APK does not carry ~31 MB of native code.
- `ytdlp-python-3.12/<abi>/python.zip`: Python 3.12 (Termux build, PSF license) packaged by
  youtubedl-android 0.18.1 (GPL-3.0 project, files unchanged), used by the video downloader
  (`downloader/YtDlp.kt`). The small launcher `libpython.so` and QuickJS `libqjs.so` (MIT, for
  YouTube's JavaScript challenge) are inside the APK in `app/src/main/jniLibs`.
- `ytdlp-python-3.12/yt-dlp`: fallback copy of yt-dlp (Unlicense, public domain). The app normally
  takes the newest release from github.com/yt-dlp/yt-dlp and updates it every two days.
