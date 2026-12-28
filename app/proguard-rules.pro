# kotlinx.serialization (project JSON auto-save)
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keep,includedescriptorclasses class com.dk.videoeditor.**$$serializer { *; }
-keepclassmembers class com.dk.videoeditor.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.dk.videoeditor.model.** { *; }
-keep class com.dk.videoeditor.ui.sheets.SavedGrade { *; }

# Media3 / ML Kit ship their own consumer rules; keep effect/transformer reflection entry points
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**

# In-app updater (parses GitHub JSON manually, nothing reflective, kept for safety)
-keep class com.dk.videoeditor.update.** { *; }

# ONNX Runtime (HD background remover) uses JNI
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# DK Voice Studio project JSON (kotlinx.serialization)
-keep class com.dk.videoeditor.voice.VoiceProject { *; }
-keep class com.dk.videoeditor.voice.VoiceSource { *; }
-keep class com.dk.videoeditor.voice.VoiceClip { *; }
