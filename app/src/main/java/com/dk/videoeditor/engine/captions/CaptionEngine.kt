package com.dk.videoeditor.engine.captions

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.dk.videoeditor.engine.audio.AudioAnalysis
import com.dk.videoeditor.engine.audio.AudioSegment
import com.dk.videoeditor.engine.audio.TimeRange
import com.dk.videoeditor.engine.audio.TimelineMixer
import com.dk.videoeditor.model.CaptionSegment
import com.dk.videoeditor.model.Project
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.coroutines.resume

enum class CaptionSource(val label: String) { VIDEO("Video"), VOICEOVER("Voiceover") }
enum class SpokenLanguage(val label: String, val tag: String?) { AUTO("Auto-detect", null), HINDI("Hindi", "hi-IN"), ENGLISH("English", "en-IN"), HINGLISH("Hinglish", "hi-IN") }

sealed class CaptionResult {
    data class Done(val segments: List<CaptionSegment>, val recognised: Int) : CaptionResult()
    data class Error(val message: String, val emptySegments: List<CaptionSegment> = emptyList()) : CaptionResult()
}

/**
 * Auto-captions, fully on-device:
 * - VAD splits the chosen source into speech segments (timings).
 * - Each segment is transcribed by Android's on-device SpeechRecognizer fed directly with PCM
 *   (RecognizerIntent.EXTRA_AUDIO_SOURCE, Android 13+). No cloud API is used.
 * - Long segments are split into short caption lines with proportional timing.
 */
object CaptionEngine {

    fun isSupported(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    suspend fun generate(
        context: Context,
        project: Project,
        source: CaptionSource,
        lang: SpokenLanguage,
        progress: (Float, String) -> Unit,
    ): CaptionResult {
        progress(0.02f, "Analysing audio…")
        val signal = withContext(Dispatchers.Default) {
            TimelineMixer.renderMonoAnalysis(context, project, { s ->
                if (source == CaptionSource.VIDEO) s.kind == AudioSegment.Kind.VIDEO else s.kind == AudioSegment.Kind.VOICEOVER
            })
        }
        val speech = withContext(Dispatchers.Default) { splitLong(AudioAnalysis.detectSpeech(signal, TimelineMixer.ANALYSIS_SR), 8000) }
        if (speech.isEmpty()) return CaptionResult.Error("No speech was detected in the ${source.label.lowercase()}.")
        val empty = speech.map { CaptionSegment(startMs = it.startMs, endMs = it.endMs, text = "") }
        if (!isSupported(context)) {
            return CaptionResult.Error(
                "On-device speech recognition is not available on this phone (needs Android 13+ with an offline speech pack). " +
                    "Speech timings were added - type the words in Transcription controls.",
                empty,
            )
        }
        val out = ArrayList<CaptionSegment>()
        var ok = 0
        speech.forEachIndexed { i, r ->
            progress(0.1f + 0.85f * i / speech.size, "Transcribing ${i + 1}/${speech.size}…")
            val pcm16k = withContext(Dispatchers.Default) { toPcm16k(signal, r) }
            val text = recognise(context, pcm16k, lang)
            if (!text.isNullOrBlank()) ok++
            out += lines(text ?: "", r)
        }
        progress(1f, "Done")
        if (ok == 0) return CaptionResult.Error("Speech was found but the recogniser returned no text. Install the offline speech pack for this language (Settings › Speech) or type captions manually.", empty)
        return CaptionResult.Done(out.filter { it.text.isNotBlank() }, ok)
    }

    private fun splitLong(ranges: List<TimeRange>, maxMs: Long): List<TimeRange> = ranges.flatMap { r ->
        if (r.durationMs <= maxMs) listOf(r) else {
            val parts = ((r.durationMs + maxMs - 1) / maxMs).toInt()
            val step = r.durationMs / parts
            (0 until parts).map { TimeRange(r.startMs + it * step, if (it == parts - 1) r.endMs else r.startMs + (it + 1) * step) }
        }
    }

    /** Splits a transcript into caption lines of ~5 words distributed over the range. */
    fun lines(text: String, r: TimeRange): List<CaptionSegment> {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return listOf(CaptionSegment(startMs = r.startMs, endMs = r.endMs, text = ""))
        val chunks = words.chunked(5)
        val total = words.size
        var acc = 0
        return chunks.map { c ->
            val s = r.startMs + r.durationMs * acc / total
            acc += c.size
            val e = r.startMs + r.durationMs * acc / total
            CaptionSegment(startMs = s, endMs = e, text = c.joinToString(" "))
        }
    }

    /** Resamples the 11.025k analysis signal to 16k mono PCM16 for the recogniser. */
    private fun toPcm16k(x: FloatArray, r: TimeRange): ByteArray {
        val sr = TimelineMixer.ANALYSIS_SR
        val s = (r.startMs * sr / 1000).toInt().coerceIn(0, x.size)
        val e = (r.endMs * sr / 1000).toInt().coerceIn(s, x.size)
        val outN = ((e - s).toLong() * 16000 / sr).toInt()
        // pad 300 ms of silence at the end so the recogniser finalises
        val pad = 4800
        val bb = ByteBuffer.allocate((outN + pad) * 2).order(ByteOrder.LITTLE_ENDIAN)
        var peak = 1e-4f
        for (i in s until e) peak = maxOf(peak, kotlin.math.abs(x[i]))
        val norm = (0.7f / peak).coerceAtMost(8f)
        for (i in 0 until outN) {
            val pos = s + i.toDouble() * sr / 16000
            val i0 = pos.toInt().coerceIn(0, x.size - 1)
            val i1 = (i0 + 1).coerceAtMost(x.size - 1)
            val f = (pos - i0).toFloat()
            val v = (x[i0] + (x[i1] - x[i0]) * f) * norm
            bb.putShort((v.coerceIn(-1f, 1f) * 32767).toInt().toShort())
        }
        repeat(pad) { bb.putShort(0) }
        return bb.array()
    }

    private suspend fun recognise(context: Context, pcm: ByteArray, lang: SpokenLanguage): String? = withContext(Dispatchers.Main) {
        if (Build.VERSION.SDK_INT < 33) return@withContext null
        val f = File(context.cacheDir, "asr_${System.nanoTime()}.pcm")
        FileOutputStream(f).use { it.write(pcm) }
        val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
        val rec = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        try {
            withTimeoutOrNull(25_000) { suspendCancellableCoroutine<String?> { cont ->
                rec.setRecognitionListener(object : RecognitionListener {
                    override fun onResults(results: Bundle?) {
                        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        if (cont.isActive) cont.resume(list?.firstOrNull())
                    }
                    override fun onError(error: Int) { if (cont.isActive) cont.resume(null) }
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang.tag ?: Locale.getDefault().toLanguageTag())
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pfd)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000)
                }
                rec.startListening(intent)
                cont.invokeOnCancellation { rec.cancel() }
            } }
        } finally {
            rec.destroy()
            runCatching { pfd.close() }
            f.delete()
        }
    }
}
