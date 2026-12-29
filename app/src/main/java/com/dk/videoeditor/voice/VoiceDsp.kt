package com.dk.videoeditor.voice

import kotlinx.serialization.Serializable
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

// =====================================================================================================
// Settings (saved in the project, so every change is non-destructive and undoable)
// =====================================================================================================

/**
 * The whole studio chain of a Voice Studio project. Values are 0..100 (percent) unless noted.
 * The same settings drive live playback and the exported file, sample for sample.
 */
@Serializable
data class VoiceFx(
    /** Preset this came from (null = custom). Cleared when a slider is moved by hand. */
    val preset: String? = null,
    /** "शोर हटाएँ": spectral noise reduction + 80 Hz high-pass. */
    val denoise: Int = 0,
    /** "इको हटाएँ": late-reverb suppression. */
    val dereverb: Int = 0,
    /** "क्लैरिटी": presence boost 3-6 kHz + de-esser 6-8 kHz. */
    val clarity: Int = 0,
    /** "लाउडनेस": compressor + auto level towards -14 LUFS + -1 dBTP limiter. */
    val loudness: Int = 0,
    /** 5-band EQ in dB (-12..+12): 60 Hz, 250 Hz, 1 kHz, 4 kHz, 10 kHz. */
    val eq: List<Float> = listOf(0f, 0f, 0f, 0f, 0f),
    /** "हल्का रिवर्ब" 0..100 (wet amount). */
    val reverb: Int = 0,
    /** "पिच" in semitones (-12..+12). */
    val pitch: Float = 0f,
    /** "स्पीड" 0.5..2.0 (tempo, the pitch stays). */
    val speed: Float = 1f,
    /** "रेडियो" 0..100. */
    val radio: Int = 0,
    /** "डीप वॉयस" 0..100 (lower pitch + body). */
    val deep: Int = 0,
) {
    val isFlat: Boolean get() = denoise == 0 && dereverb == 0 && clarity == 0 && loudness == 0 && eq.all { it == 0f } &&
        reverb == 0 && pitch == 0f && speed == 1f && radio == 0 && deep == 0

    fun eqAt(i: Int): Float = eq.getOrNull(i) ?: 0f
    fun withEq(i: Int, db: Float): VoiceFx = copy(preset = null, eq = List(5) { k -> if (k == i) db.coerceIn(-12f, 12f) else eqAt(k) })

    companion object {
        val EQ_FREQS = floatArrayOf(60f, 250f, 1000f, 4000f, 10000f)
        val EQ_LABELS = listOf("60Hz" to "डीप बेस", "250Hz" to "वॉर्मथ", "1kHz" to "मिड", "4kHz" to "क्लैरिटी", "10kHz" to "क्रिस्प / एयर")
    }
}

/** A one-tap studio template (sets cleanup, EQ, compressor and loudness together). */
data class VoicePreset(val id: String, val name: String, val detail: String, val fx: VoiceFx)

object VoicePresets {
    val all = listOf(
        VoicePreset(
            "studio", "स्टूडियो क्रिस्प", "साफ़ YouTube / एक्सप्लेनर आवाज़",
            VoiceFx("studio", denoise = 60, dereverb = 40, clarity = 55, loudness = 80, eq = listOf(-1f, -1.5f, 0f, 2.5f, 3f)),
        ),
        VoicePreset(
            "podcast", "पॉडकास्ट", "गर्म, भरी हुई ब्रॉडकास्ट टोन",
            VoiceFx("podcast", denoise = 55, dereverb = 50, clarity = 35, loudness = 85, eq = listOf(2f, 2.5f, -1f, 1.5f, 1f)),
        ),
        VoicePreset(
            "reels", "रील्स वॉयस", "दमदार, तेज़, चमकदार वॉइसओवर",
            VoiceFx("reels", denoise = 65, dereverb = 45, clarity = 70, loudness = 100, eq = listOf(1f, -2f, 1f, 3.5f, 4f)),
        ),
        VoicePreset(
            "deep", "डीप बेस", "भारी, गूँजता लो-एंड",
            VoiceFx("deep", denoise = 55, dereverb = 40, clarity = 25, loudness = 85, eq = listOf(6f, 3f, -1.5f, 0.5f, 0f)),
        ),
        VoicePreset(
            "story", "रेडियो / स्टोरी", "नरम कहानी वाली टोन, हल्की गर्माहट",
            VoiceFx("story", denoise = 50, dereverb = 35, clarity = 30, loudness = 75, eq = listOf(1f, 2f, 0.5f, 1f, -1f), reverb = 8),
        ),
    )

    fun byId(id: String?): VoicePreset? = all.firstOrNull { it.id == id }
}

/** Background music (one optional track under the voice). */
@Serializable
data class VoiceBgm(
    val sourceId: String,
    /** 0..100. */
    val volume: Int = 35,
    /** "ऑटो-डक": music goes down to [DUCK_LEVEL] while the voice speaks. */
    val autoDuck: Boolean = true,
    val fadeInMs: Int = 1500,
    val fadeOutMs: Int = 2500,
    /** Music starts again when it is shorter than the voice. */
    val loop: Boolean = true,
) {
    companion object { const val DUCK_LEVEL = 0.18f }
}

/** Mute / solo / lock of one timeline track. */
@Serializable
data class TrackFlags(val mute: Boolean = false, val solo: Boolean = false, val lock: Boolean = false)

/** Live values read by the audio thread (changes are heard at once, without restarting playback). */
class VoiceLive {
    @Volatile var fx: VoiceFx = VoiceFx()
    @Volatile var bgm: VoiceBgm? = null
    @Volatile var voiceFlags: TrackFlags = TrackFlags()
    @Volatile var bgmFlags: TrackFlags = TrackFlags()
    /** "पहले/बाद": true = raw recording (all DSP off). */
    @Volatile var bypass: Boolean = false

    fun from(p: VoiceProject) { fx = p.fx; bgm = p.bgm; voiceFlags = p.voiceTrack; bgmFlags = p.bgmTrack }

    companion object {
        fun of(p: VoiceProject, bypass: Boolean = false) = VoiceLive().apply { from(p); this.bypass = bypass }
    }
}

// =====================================================================================================
// Building blocks
// =====================================================================================================

/** RBJ biquad (direct form I, double state for low-noise at 48 kHz). */
class Biquad {
    private var b0 = 1.0; private var b1 = 0.0; private var b2 = 0.0; private var a1 = 0.0; private var a2 = 0.0
    private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0
    var active = false; private set

    fun bypass() { active = false }

    private fun set(nb0: Double, nb1: Double, nb2: Double, na0: Double, na1: Double, na2: Double) {
        b0 = nb0 / na0; b1 = nb1 / na0; b2 = nb2 / na0; a1 = na1 / na0; a2 = na2 / na0; active = true
    }

    fun highPass(f: Double, q: Double = 0.7071) {
        val w = 2 * PI * f / SR; val c = cos(w); val al = sin(w) / (2 * q)
        set((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + al, -2 * c, 1 - al)
    }

    fun lowPass(f: Double, q: Double = 0.7071) {
        val w = 2 * PI * f / SR; val c = cos(w); val al = sin(w) / (2 * q)
        set((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + al, -2 * c, 1 - al)
    }

    fun bandPass(f: Double, q: Double) {
        val w = 2 * PI * f / SR; val c = cos(w); val al = sin(w) / (2 * q)
        set(al, 0.0, -al, 1 + al, -2 * c, 1 - al)
    }

    fun peak(f: Double, q: Double, db: Double) {
        if (abs(db) < 0.01) { bypass(); return }
        val a = 10.0.pow(db / 40); val w = 2 * PI * f / SR; val c = cos(w); val al = sin(w) / (2 * q)
        set(1 + al * a, -2 * c, 1 - al * a, 1 + al / a, -2 * c, 1 - al / a)
    }

    fun lowShelf(f: Double, db: Double, s: Double = 0.8) {
        if (abs(db) < 0.01) { bypass(); return }
        val a = 10.0.pow(db / 40); val w = 2 * PI * f / SR; val c = cos(w)
        val al = sin(w) / 2 * sqrt((a + 1 / a) * (1 / s - 1) + 2); val sa = 2 * sqrt(a) * al
        set(a * ((a + 1) - (a - 1) * c + sa), 2 * a * ((a - 1) - (a + 1) * c), a * ((a + 1) - (a - 1) * c - sa),
            (a + 1) + (a - 1) * c + sa, -2 * ((a - 1) + (a + 1) * c), (a + 1) + (a - 1) * c - sa)
    }

    fun highShelf(f: Double, db: Double, s: Double = 0.8) {
        if (abs(db) < 0.01) { bypass(); return }
        val a = 10.0.pow(db / 40); val w = 2 * PI * f / SR; val c = cos(w)
        val al = sin(w) / 2 * sqrt((a + 1 / a) * (1 / s - 1) + 2); val sa = 2 * sqrt(a) * al
        set(a * ((a + 1) + (a - 1) * c + sa), -2 * a * ((a - 1) + (a + 1) * c), a * ((a + 1) + (a - 1) * c - sa),
            (a + 1) - (a - 1) * c + sa, 2 * ((a - 1) - (a + 1) * c), (a + 1) - (a - 1) * c - sa)
    }

    fun process(x: Float): Float {
        if (!active) return x
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x.toDouble(); y2 = y1; y1 = if (abs(y) < 1e-20) 0.0 else y
        return y.toFloat()
    }

    fun reset() { x1 = 0.0; x2 = 0.0; y1 = 0.0; y2 = 0.0 }

    companion object { const val SR = VoiceFormat.SR.toDouble() }
}

/** In-place iterative radix-2 FFT (re/im arrays, size power of two). */
class Fft(val n: Int) {
    private val cosT = DoubleArray(n / 2) { cos(2 * PI * it / n) }
    private val sinT = DoubleArray(n / 2) { -sin(2 * PI * it / n) }
    private val rev = IntArray(n).also { r ->
        val bits = Integer.numberOfTrailingZeros(n)
        for (i in 0 until n) r[i] = Integer.reverse(i) ushr (32 - bits)
    }

    fun transform(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        for (i in 0 until n) { val j = rev[i]; if (j > i) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t } }
        var size = 2
        while (size <= n) {
            val half = size / 2; val step = n / size
            var i = 0
            while (i < n) {
                var k = 0
                for (j in i until i + half) {
                    val wr = cosT[k]; val wi = if (inverse) -sinT[k] else sinT[k]
                    val xr = re[j + half] * wr - im[j + half] * wi
                    val xi = re[j + half] * wi + im[j + half] * wr
                    re[j + half] = re[j] - xr; im[j + half] = im[j] - xi
                    re[j] += xr; im[j] += xi
                    k += step
                }
                i += size
            }
            size *= 2
        }
        if (inverse) { val s = 1.0 / n; for (i in 0 until n) { re[i] = re[i] * s; im[i] = im[i] * s } }
    }
}

/**
 * "शोर हटाएँ" + "इको हटाएँ" in one STFT stage (1024 window, 75 % overlap, sqrt-Hann analysis and synthesis).
 *
 * Noise: the noise spectrum comes from a [profile] measured on the real recording (room tone, or the quietest
 * parts of the file, see [NoiseProfile]) and from a running tracker for noise that changes. Each bin gets a
 * Wiener gain from the decision-directed a-priori SNR (Ephraim–Malah), with over-subtraction and a floor that
 * grow with the slider (up to about -32 dB), smoothed across neighbouring bins and over time (no "musical
 * noise"). Between words a soft gate pulls the leftover hiss further down, so pauses become quiet.
 * De-reverb: the late reverb in each bin is predicted from the signal 50 ms earlier, decayed with the room's
 * reverb time, and suppressed the same way. Fixed latency [LATENCY] frames.
 */
class SpectralCleaner {
    private val fft = Fft(N)
    private val win = WINDOW
    private val inBuf = FloatArray(N)
    private val outBuf = DoubleArray(N)
    private var fill = 0
    private val re = DoubleArray(N); private val im = DoubleArray(N)
    private val bins = N / 2 + 1
    private val track = DoubleArray(bins)
    private val smooth = DoubleArray(bins)
    private val cleanPrev = DoubleArray(bins)
    private val gainRaw = DoubleArray(bins)
    private val gainPrev = DoubleArray(bins) { 1.0 }
    private val hist = Array(DELAY_FRAMES) { DoubleArray(bins) }
    private var histPos = 0
    private var frames = 0L
    private val pending = FloatArray(HOP)
    private var pendingRead = HOP
    private var gate = 1.0
    private var hold = 0

    var denoise = 0.0
    var dereverb = 0.0
    /** Measured noise power per bin (same window / scale as this STFT), or null. */
    var profile: DoubleArray? = null
        set(v) { field = v?.takeIf { it.size == bins } }
    val enabled get() = denoise > 0.001 || dereverb > 0.001
    /** True while the frame being cleaned has speech in it (drives the gate and the auto level). */
    var speech = true
        private set

    /** Seeds the noise floor (dBFS RMS of the room tone), so the first second is already clean. */
    fun seedNoise(db: Float?) {
        if (db == null) return
        val p = 10.0.pow(db / 10.0) * N * 0.5 // white noise through the sqrt-Hann window
        for (k in 0 until bins) if (track[k] == 0.0) track[k] = p / TRACK_BIAS
    }

    /** One sample in, one sample out (delayed by [LATENCY]). */
    fun process(x: Float): Float {
        inBuf[fill++] = x
        if (fill == N) {
            frame()
            System.arraycopy(inBuf, HOP, inBuf, 0, N - HOP); fill = N - HOP
        }
        if (pendingRead >= HOP) return 0f
        return pending[pendingRead++]
    }

    private fun frame() {
        for (i in 0 until N) { re[i] = inBuf[i] * win[i]; im[i] = 0.0 }
        fft.transform(re, im, false)
        val first = frames < 8
        // ring of smoothed spectra: the oldest slot is the frame 50 ms ago, it is overwritten with "now"
        val past = hist[histPos]
        val d = denoise
        val over = 1.0 + 1.5 * d
        val floorN = 10.0.pow(-(10.0 + 22.0 * d) / 20.0)
        val floorR = 10.0.pow(-(3.0 + 15.0 * dereverb) / 20.0)
        val prof = profile
        var bandP = 0.0; var bandN = 0.0
        for (k in 0 until bins) {
            val p = re[k] * re[k] + im[k] * im[k]
            smooth[k] = if (first) p else 0.7 * smooth[k] + 0.3 * p
            // running minimum: falls fast to the floor, rises slowly (≈ +3 dB per second)
            track[k] = when {
                track[k] == 0.0 -> smooth[k]
                smooth[k] < track[k] -> 0.9 * track[k] + 0.1 * smooth[k]
                else -> track[k] * 1.0035
            }
            // the minimum sits below the mean noise power: undo that bias; the measured profile is the mean itself
            val tracked = track[k] * TRACK_BIAS
            val nk = if (prof != null) max(prof[k], tracked * 0.6) else tracked
            if (k in BAND_LO..BAND_HI) { bandP += p; bandN += nk }
            var g = 1.0
            if (d > 0.001 && p > 0) {
                val nn = nk * over + 1e-20
                val post = p / nn
                val prio = max(0.98 * cleanPrev[k] / nn + 0.02 * max(post - 1.0, 0.0), XI_MIN)
                val w = prio / (1.0 + prio)
                cleanPrev[k] = w * w * p
                g = max(w, floorN)
            } else cleanPrev[k] = p
            if (dereverb > 0.001 && p > 0) {
                val late = REVERB_DECAY * past[k] * (0.5 + dereverb)
                val gr = 1.0 - late / p
                g = min(g, max(gr, floorR))
            }
            gainRaw[k] = g
            past[k] = smooth[k]
        }
        // speech in this frame? (300 Hz – 4 kHz clearly above the noise), with a 150 ms hold
        val snr = if (bandN > 0) bandP / bandN else 100.0
        if (snr > SPEECH_SNR) hold = HOLD_FRAMES else if (hold > 0) hold--
        speech = hold > 0
        val gateFloor = 10.0.pow(-(4.0 + 14.0 * d) / 20.0)
        val gateWant = if (d <= 0.001 || speech) 1.0 else gateFloor
        // opens at once for a word, closes softly
        gate = if (gateWant > gate) gateWant else 0.88 * gate + 0.12 * gateWant
        for (k in 0 until bins) {
            // light smoothing across neighbouring bins, then over time
            var g = if (k in 1 until bins - 1) 0.25 * gainRaw[k - 1] + 0.5 * gainRaw[k] + 0.25 * gainRaw[k + 1] else gainRaw[k]
            g = if (g < gainPrev[k]) 0.6 * g + 0.4 * gainPrev[k] else 0.75 * g + 0.25 * gainPrev[k]
            gainPrev[k] = g
            val t = g * gate
            re[k] *= t; im[k] *= t
            if (k in 1 until N / 2) { re[N - k] = re[k]; im[N - k] = -im[k] }
        }
        histPos = (histPos + 1) % DELAY_FRAMES
        fft.transform(re, im, true)
        // overlap-add (sqrt-Hann on both sides = Hann, which sums to 2 at 75 % overlap)
        for (i in 0 until N) outBuf[i] += re[i] * win[i] * 0.5
        for (i in 0 until HOP) pending[i] = outBuf[i].toFloat()
        System.arraycopy(outBuf, HOP, outBuf, 0, N - HOP)
        java.util.Arrays.fill(outBuf, N - HOP, N, 0.0)
        pendingRead = 0
        frames++
    }

    companion object {
        const val N = 1024
        const val HOP = 256
        /** Input sample k comes out at output sample k + LATENCY. */
        const val LATENCY = N - 1
        /** sqrt-Hann (analysis and synthesis; also used to measure noise profiles). */
        val WINDOW = DoubleArray(N) { sqrt(0.5 - 0.5 * cos(2 * PI * it / N)) }
        /** 50 ms in hops. */
        private const val DELAY_FRAMES = (VoiceFormat.SR / 20) / HOP
        /** Power decay of a 0.5 s room over 50 ms. */
        private val REVERB_DECAY = 10.0.pow(-6.0 * 0.05 / 0.5)
        /** Mean / minimum of the smoothed noise spectrum (≈ +4 dB). */
        private const val TRACK_BIAS = 2.5
        private val XI_MIN = 10.0.pow(-30.0 / 10.0)
        private const val BAND_LO = 300 * N / VoiceFormat.SR
        private const val BAND_HI = 4000 * N / VoiceFormat.SR
        /** Band power over noise power that counts as speech (≈ 5 dB). */
        private const val SPEECH_SNR = 3.2
        private const val HOLD_FRAMES = (VoiceFormat.SR * 15 / 100) / HOP
    }
}

/**
 * Noise spectrum of a recording, measured the way [SpectralCleaner] sees it: the room tone if the studio
 * recorded one, otherwise the quietest 15 % of about 600 windows spread over the whole file.
 * The mean power (not the minimum), so the remover knows how loud the noise really is.
 */
object NoiseProfile {
    private val cache = HashMap<String, DoubleArray?>()

    fun forProject(project: VoiceProject, srcDir: File): DoubleArray? {
        // the source the voice uses most
        val main = project.clips.groupBy { it.sourceId }.maxByOrNull { (_, cs) -> cs.sumOf { it.lengthFrames } }?.key
            ?.let { project.source(it) } ?: return null
        val room = main.roomTone?.let { File(srcDir, it) }?.takeIf { it.exists() && it.length() > 10_000 }
        val file = File(srcDir, main.file)
        val key = "${file.path}|${file.length()}|${room?.path}"
        synchronized(cache) { if (cache.containsKey(key)) return cache[key] }
        val prof = runCatching { if (room != null) measure(room, roomTone = true) ?: measure(file, false) else measure(file, false) }.getOrNull()
        synchronized(cache) { cache[key] = prof }
        return prof
    }

    /** Mean noise power per bin, or null when nothing usable was found. */
    fun measure(file: File, roomTone: Boolean): DoubleArray? = WavReader(file).use { r -> measure(r.frames, roomTone) { pos, dst -> r.read(pos, dst, dst.size) } }

    fun measure(frames: Long, roomTone: Boolean, read: (Long, FloatArray) -> Int): DoubleArray? {
        val n = SpectralCleaner.N
        val bins = n / 2 + 1
        if (frames < n * 4) return null
        val fft = Fft(n)
        val win = SpectralCleaner.WINDOW
        val buf = FloatArray(n)
        val re = DoubleArray(n); val im = DoubleArray(n)
        // room tone: skip the first 0.3 s (the tap on the button), use every window after it
        val startAt = if (roomTone) (VoiceFormat.SR * 3L / 10).coerceAtMost(frames / 4) else 0L
        val span = frames - startAt - n
        val count = if (roomTone) (span / (n / 2)).toInt().coerceIn(1, 400) else 600.coerceAtMost((span / n).toInt()).coerceAtLeast(1)
        val specs = ArrayList<Pair<Double, DoubleArray>>(count)
        for (i in 0 until count) {
            val pos = startAt + span * i / count.coerceAtLeast(1)
            val got = read(pos, buf)
            if (got < n) continue
            var e = 0.0
            for (j in 0 until n) { val v = buf[j] * win[j]; re[j] = v; im[j] = 0.0; e += v * v }
            if (e < 1e-12) continue // digital silence (pads, cuts) is not room noise
            fft.transform(re, im, false)
            specs.add(e to DoubleArray(bins) { k -> re[k] * re[k] + im[k] * im[k] })
        }
        if (specs.size < 4) return null
        specs.sortBy { it.first }
        // no clear quiet parts (flat level all the time): the quietest windows may be speech, not noise
        if (!roomTone) {
            val low = specs[(specs.size * 0.1).toInt()].first; val high = specs[(specs.size * 0.9).toInt().coerceAtMost(specs.size - 1)].first
            if (high < low * 4) return null
        }
        val use = if (roomTone) specs.subList(0, (specs.size * 0.8).toInt().coerceAtLeast(1))
            else specs.subList(0, (specs.size * 0.15).toInt().coerceIn(4, specs.size))
        val out = DoubleArray(bins)
        for ((_, sp) in use) for (k in 0 until bins) out[k] += sp[k]
        for (k in 0 until bins) out[k] = out[k] / use.size
        return out
    }
}

/** Envelope follower (attack / release in ms). */
class Envelope(attackMs: Double, releaseMs: Double) {
    private val a = exp(-1.0 / (attackMs * 0.001 * VoiceFormat.SR))
    private val r = exp(-1.0 / (releaseMs * 0.001 * VoiceFormat.SR))
    var value = 0.0; private set
    fun process(x: Double): Double { val c = if (x > value) a else r; value = c * value + (1 - c) * x; return value }
    fun reset() { value = 0.0 }
}

/**
 * Delay-line pitch shifter (two crossfaded taps, 40 ms window). Light on CPU and works on any stream;
 * used for "पिच", "डीप वॉयस" and to keep the pitch when "स्पीड" changes the tempo.
 */
class PitchShifter {
    private val size = 4096
    private val buf = FloatArray(size)
    private var w = 0
    private var phase = 0.0
    var ratio = 1.0
    private val window = VoiceFormat.SR * 0.040

    fun process(x: Float): Float {
        buf[w] = x
        if (abs(ratio - 1.0) < 1e-4) { w = (w + 1) and (size - 1); phase = 0.0; return x }
        phase += (1.0 - ratio) / window
        if (phase >= 1.0) phase -= 1.0
        if (phase < 0.0) phase += 1.0
        val p2 = (phase + 0.5) % 1.0
        val y = tap(phase * window) * fade(phase) + tap(p2 * window) * fade(p2)
        w = (w + 1) and (size - 1)
        return y.toFloat()
    }

    private fun fade(p: Double) = sin(PI * p)
    private fun tap(d: Double): Double {
        val pos = w - d - 1
        val i = kotlin.math.floor(pos).toInt()
        val f = pos - i
        val a = buf[i and (size - 1)]; val b = buf[(i + 1) and (size - 1)]
        return a + (b - a) * f
    }

    fun reset() { java.util.Arrays.fill(buf, 0f); phase = 0.0 }
}

/** Small studio reverb (Schroeder/Freeverb style: 4 damped combs + 2 allpasses). */
class StudioReverb {
    private val combLen = intArrayOf(1557, 1617, 1491, 1422)
    private val combs = combLen.map { FloatArray(it) }
    private val combPos = IntArray(4)
    private val combLp = FloatArray(4)
    private val apLen = intArrayOf(556, 441)
    private val aps = apLen.map { FloatArray(it) }
    private val apPos = IntArray(2)
    var wet = 0f

    fun process(x: Float): Float {
        if (wet <= 0.0001f) return x
        var s = 0f
        val inp = x * 0.25f
        for (c in 0 until 4) {
            val b = combs[c]; val p = combPos[c]
            val y = b[p]
            combLp[c] = y * 0.6f + combLp[c] * 0.4f
            b[p] = inp + combLp[c] * 0.78f
            combPos[c] = (p + 1) % b.size
            s += y
        }
        for (a in 0 until 2) {
            val b = aps[a]; val p = apPos[a]
            val bo = b[p]
            val y = -s + bo
            b[p] = s + bo * 0.5f
            apPos[a] = (p + 1) % b.size
            s = y
        }
        return x * (1f - wet * 0.3f) + s * wet
    }
}

// =====================================================================================================
// The voice chain
// =====================================================================================================

/**
 * Processes the main voice. Order: 80 Hz high-pass → noise / echo removal (STFT) → presence + de-esser →
 * 5-band EQ → deep / pitch → radio → compressor → auto level (-14 LUFS) → reverb.
 * Fixed latency [LATENCY] (the STFT); everything else is zero-latency.
 */
class VoiceChain {
    private val hpf = Biquad()
    private val cleaner = SpectralCleaner()
    private val presence = Biquad()
    private val air = Biquad()
    private val sibDetect = Biquad()
    private val sibSplit = Biquad()
    private val sibEnv = Envelope(1.0, 60.0)
    private val fullEnv = Envelope(1.0, 60.0)
    private val eq = Array(5) { Biquad() }
    private val deepShelf = Biquad()
    private val pitch = PitchShifter()
    private val radioHp = Biquad(); private val radioLp = Biquad(); private val radioMid = Biquad()
    private val compEnv = Envelope(5.0, 120.0)
    private val kShelf = Biquad(); private val kHp = Biquad()
    private val loud = Envelope(400.0, 400.0)
    private val reverb = StudioReverb()
    private var agcDb = 0.0
    private var deEss = 0.0
    private var radio = 0f
    private var compAmt = 0.0
    private var levelAmt = 0.0
    private var current: VoiceFx? = null
    private var sample = 0L

    init { kShelf.highShelf(1681.0, 4.0, 1.0); kHp.highPass(38.0, 0.5) }

    fun seedNoise(db: Float?) = cleaner.seedNoise(db)
    fun setNoiseProfile(p: DoubleArray?) { cleaner.profile = p }

    fun configure(fx: VoiceFx) {
        if (fx == current) return
        current = fx
        val dn = fx.denoise / 100.0
        if (dn > 0) hpf.highPass(80.0) else hpf.bypass()
        cleaner.denoise = dn
        cleaner.dereverb = fx.dereverb / 100.0
        val cl = fx.clarity / 100.0
        presence.peak(4500.0, 0.9, 6.0 * cl)
        air.highShelf(9000.0, 2.0 * cl)
        deEss = cl
        sibDetect.bandPass(7000.0, 1.4)
        sibSplit.highPass(6000.0)
        for (i in 0 until 5) {
            val f = VoiceFx.EQ_FREQS[i].toDouble(); val g = fx.eqAt(i).toDouble()
            when (i) { 0 -> eq[i].lowShelf(f, g); 4 -> eq[i].highShelf(f, g); else -> eq[i].peak(f, 1.0, g) }
        }
        val deep = fx.deep / 100.0
        deepShelf.lowShelf(140.0, 6.0 * deep)
        val semis = fx.pitch - 4.0 * deep
        pitch.ratio = 2.0.pow(semis / 12.0)
        radio = fx.radio / 100f
        radioHp.highPass(350.0, 0.9); radioLp.lowPass(3200.0, 0.9); radioMid.peak(1800.0, 1.2, 5.0)
        val ld = fx.loudness / 100.0
        compAmt = ld; levelAmt = ld
        reverb.wet = fx.reverb / 100f * 0.45f
    }

    fun process(x0: Float): Float {
        sample++
        var x = hpf.process(x0)
        // always runs (unity gains when both are 0 = exact reconstruction), so the latency never changes
        x = cleaner.process(x)
        // presence + air, then de-esser on the 6-8 kHz band
        x = air.process(presence.process(x))
        if (deEss > 0.001) {
            val s = sibDetect.process(x)
            val hi = sibSplit.process(x)
            val es = sibEnv.process(abs(s).toDouble())
            val ef = fullEnv.process(abs(x).toDouble()) + 1e-9
            val ratio = es / ef
            val thr = 0.35
            if (ratio > thr) {
                val g = (thr / ratio).pow(0.6 * deEss)
                x -= ((1 - g) * hi).toFloat()
            }
        }
        for (b in eq) x = b.process(x)
        x = deepShelf.process(x)
        x = pitch.process(x)
        if (radio > 0.001f) {
            var r = radioMid.process(radioLp.process(radioHp.process(x)))
            r = tanh(r * (1f + 3f * radio)) / (1f + 1.2f * radio)
            x = x * (1f - radio) + r * radio * 1.6f
        }
        if (compAmt > 0.001) {
            val e = compEnv.process(abs(x).toDouble())
            val db = 20 * log10(e + 1e-9)
            val thr = -26.0 + 8.0 * (1 - compAmt)
            val ratio = 1.0 + 3.0 * compAmt
            val over = db - thr
            val knee = 6.0
            val red = when {
                over <= -knee / 2 -> 0.0
                over >= knee / 2 -> over * (1 - 1 / ratio)
                else -> (over + knee / 2).pow(2) / (2 * knee) * (1 - 1 / ratio)
            }
            x *= 10.0.pow(-red / 20).toFloat()
        }
        if (levelAmt > 0.001) {
            // K-weighted short-term loudness (gated on speech), the gain moves slowly towards -14 LUFS
            val k = kHp.process(kShelf.process(x)).toDouble()
            val ms = loud.process(k * k)
            val lufs = -0.691 + 10 * log10(ms + 1e-12)
            // only speech moves the level: the pauses (room noise) must never be pulled up
            if (lufs > -45 && (cleaner.speech || cleaner.denoise <= 0.001)) {
                val want = ((TARGET_LUFS - lufs) * levelAmt).coerceIn(-12.0, 24.0)
                val step = if (want > agcDb) 3.0 / VoiceFormat.SR else 6.0 / VoiceFormat.SR
                agcDb += (want - agcDb).coerceIn(-step, step)
            }
            x *= 10.0.pow(agcDb / 20).toFloat()
        }
        x = reverb.process(x)
        return x
    }

    companion object {
        const val LATENCY = SpectralCleaner.LATENCY
        const val TARGET_LUFS = -14.0
    }
}

/** Zero-latency peak limiter: instant attack, 80 ms release, ceiling -1 dBTP (with margin for inter-sample peaks). */
class Limiter(ceilingDb: Double = -1.3) {
    private val ceil = 10.0.pow(ceilingDb / 20).toFloat()
    private val rel = exp(-1.0 / (0.080 * VoiceFormat.SR)).toFloat()
    private var g = 1f
    fun process(x: Float): Float {
        val a = abs(x)
        val need = if (a > ceil) ceil / a else 1f
        g = if (need < g) need else (g * rel + (1 - rel) * need)
        val y = x * g
        return y.coerceIn(-ceil, ceil)
    }
}

/** Varispeed reader: consumes [speed] input frames per output frame (cubic interpolation). */
class SpeedResampler {
    private val hist = FloatArray(4)
    private var frac = 0.0
    // hist[0] starts as a virtual silent frame, so output 0 is exactly input 0 (no shift at 1.0x)
    private var have = 1
    private var tail = 0
    fun reset() { frac = 0.0; have = 1; tail = 0; java.util.Arrays.fill(hist, 0f) }

    /** Feeds input frames from [next] (returns NaN at the end) and writes up to [n] output frames. */
    fun produce(dst: FloatArray, n: Int, speed: Double, next: () -> Float): Int {
        var out = 0
        while (out < n) {
            while (have < 4 || frac >= 1.0) {
                var v = next()
                if (v.isNaN()) {
                    // two silent frames after the end let the last real frames come out (same length as the input at 1.0x)
                    if (tail >= 2) return out
                    tail++; v = 0f
                }
                hist[0] = hist[1]; hist[1] = hist[2]; hist[2] = hist[3]; hist[3] = v
                if (have < 4) have++ else frac -= 1.0
            }
            val t = frac.toFloat()
            val p0 = hist[0]; val p1 = hist[1]; val p2 = hist[2]; val p3 = hist[3]
            dst[out++] = p1 + 0.5f * t * (p2 - p0 + t * (2f * p0 - 5f * p1 + 4f * p2 - p3 + t * (3f * (p1 - p2) + p3 - p0)))
            frac += speed
        }
        return out
    }
}

// =====================================================================================================
// The mix (voice chain + background music + ducking), shared by playback and export
// =====================================================================================================

/**
 * One stream of the final mono mix at 48 kHz. Playback reads it block by block, export writes the same
 * blocks to the master WAV, so what you hear is what you get. [live] values can change while it runs.
 *
 * Timeline positions are voice-timeline frames; with "स्पीड" the output is shorter (tempo change),
 * [inputPosition] says where in the timeline the output currently is.
 */
class MixStream(private val project: VoiceProject, private val srcDir: File, private val live: VoiceLive) : AutoCloseable {
    private val ahead = ClipStream(project, srcDir)   // feeds the chain LATENCY frames early
    private val now = ClipStream(project, srcDir)     // raw voice, aligned (for "पहले" and the mix)
    private val chain = VoiceChain()
    private val bgmReader: WavReader? = project.bgm?.let { b -> project.source(b.sourceId)?.let { s -> runCatching { WavReader(File(srcDir, s.file)) }.getOrNull() } }
    private val total = ahead.totalFrames
    private val duckEnv = Envelope(5.0, 40.0)
    private var duckGain = 1f
    private var holdLeft = 0
    private var mixWet = 1f
    private val pitchKeep = PitchShifter()
    private val speed = SpeedResampler()
    private val limiter = Limiter()
    private var pos = 0L
    private var started = false
    private val aheadBuf = FloatArray(BLOCK)
    private val nowBuf = FloatArray(BLOCK)
    private val bgmBuf = FloatArray(BLOCK)
    private val mixBuf = FloatArray(BLOCK)
    private var mixLen = 0
    private var mixRead = 0
    private var aheadEnd = false

    val totalFrames: Long get() = total
    /** Timeline frame of the next input frame the resampler will take. */
    val inputPosition: Long get() = (pos - (mixLen - mixRead)).coerceIn(0, total)

    init {
        chain.seedNoise(project.sources.mapNotNull { it.noiseFloorDb }.minOrNull())
        chain.setNoiseProfile(NoiseProfile.forProject(project, srcDir))
    }

    fun seek(frame: Long) {
        pos = frame.coerceIn(0, total)
        ahead.seek(pos); now.seek(pos)
        started = false; mixLen = 0; mixRead = 0; aheadEnd = false
        speed.reset()
    }

    /** Fills [dst] with up to [n] output frames; 0 = end. */
    fun read(dst: FloatArray, n: Int): Int {
        if (!started) prime()
        val fx = live.fx
        val sp = fx.speed.toDouble().coerceIn(0.5, 2.0)
        pitchKeep.ratio = 1.0 / sp
        val done = speed.produce(dst, n, sp) { nextMixed() }
        for (i in 0 until done) dst[i] = limiter.process(dst[i])
        return done
    }

    private fun nextMixed(): Float {
        if (mixRead >= mixLen) { if (!fill()) return Float.NaN }
        val v = mixBuf[mixRead++]
        return pitchKeep.process(v)
    }

    /** Runs the chain over the first LATENCY frames so the processed voice lines up with the timeline. */
    private fun prime() {
        started = true
        mixWet = if (live.bypass) 0f else 1f
        chain.configure(live.fx)
        var left = VoiceChain.LATENCY
        while (left > 0) {
            val m = min(left, BLOCK)
            val got = ahead.read(aheadBuf, m)
            for (i in 0 until m) chain.process(if (i < got) aheadBuf[i] else 0f)
            if (got < m) aheadEnd = true
            left -= m
        }
    }

    private fun fill(): Boolean {
        if (pos >= total) return false
        val m = min(BLOCK.toLong(), total - pos).toInt()
        val fx = live.fx
        chain.configure(fx)
        val vf = live.voiceFlags; val bf = live.bgmFlags; val bgm = live.bgm
        val bypass = live.bypass
        val got = if (aheadEnd) 0 else ahead.read(aheadBuf, m)
        if (got < m) { aheadEnd = true; java.util.Arrays.fill(aheadBuf, got, m, 0f) }
        val raw = now.read(nowBuf, m)
        if (raw < m) java.util.Arrays.fill(nowBuf, raw, m, 0f)
        val hasBgm = bgmReader != null && bgm != null
        if (hasBgm) readBgm(bgm!!, m) else java.util.Arrays.fill(bgmBuf, 0, m, 0f)
        val anySolo = vf.solo || (hasBgm && bf.solo)
        val voiceOn = !vf.mute && (!anySolo || vf.solo)
        val bgmOn = hasBgm && !bf.mute && (!anySolo || bf.solo)
        val vol = (bgm?.volume ?: 0) / 100f
        val duck = bgm?.autoDuck == true && voiceOn
        val target = if (bypass) 0f else 1f
        for (i in 0 until m) {
            val processed = chain.process(aheadBuf[i])
            val dry = nowBuf[i]
            // smooth 15 ms switch between "पहले" and "बाद" (no click)
            mixWet += (target - mixWet).coerceIn(-SWITCH_STEP, SWITCH_STEP)
            val v = if (voiceOn) processed * mixWet + dry * (1f - mixWet) else 0f
            var musicGain = vol
            if (duck) {
                val e = duckEnv.process(abs(processed * mixWet + dry * (1f - mixWet)).toDouble())
                if (e > DUCK_THRESHOLD) holdLeft = HOLD
                val want = if (holdLeft > 0) VoiceBgm.DUCK_LEVEL else 1f
                if (holdLeft > 0) holdLeft--
                // down in ~120 ms, back up softly in ~600 ms
                duckGain += if (want < duckGain) (want - duckGain) * DUCK_DOWN else (want - duckGain) * DUCK_UP
                // "पहले" = plain music level (ducking is part of the studio chain)
                musicGain *= duckGain * mixWet + (1f - mixWet)
            }
            val music = if (bgmOn) bgmBuf[i] * musicGain else 0f
            mixBuf[i] = v + music
        }
        mixLen = m; mixRead = 0
        pos += m
        return true
    }

    private fun readBgm(b: VoiceBgm, m: Int) {
        val r = bgmReader!!
        val len = r.frames
        if (len <= 0) { java.util.Arrays.fill(bgmBuf, 0, m, 0f); return }
        var off = 0
        while (off < m) {
            val t = pos + off
            val inMusic = if (b.loop) t % len else t
            if (!b.loop && inMusic >= len) { java.util.Arrays.fill(bgmBuf, off, m, 0f); break }
            val want = min((m - off).toLong(), len - inMusic).toInt()
            val got = r.read(inMusic, bgmBuf, want, off)
            if (got < want) java.util.Arrays.fill(bgmBuf, off + got, off + want, 0f)
            off += want
        }
        // fades at the start and the end of the whole mix
        val fi = VoiceFormat.msToFrames(b.fadeInMs.toLong()); val fo = VoiceFormat.msToFrames(b.fadeOutMs.toLong())
        for (i in 0 until m) {
            val t = pos + i
            var g = 1f
            if (fi > 0 && t < fi) g *= ClipStream.fadeCurve(t.toFloat() / fi)
            val toEnd = total - 1 - t
            if (fo > 0 && toEnd < fo) g *= ClipStream.fadeCurve(toEnd.toFloat() / fo)
            bgmBuf[i] *= g
        }
    }

    override fun close() { ahead.close(); now.close(); runCatching { bgmReader?.close() } }

    companion object {
        const val BLOCK = 2048
        private const val SWITCH_STEP = 1f / (VoiceFormat.SR * 0.015f)
        private const val DUCK_THRESHOLD = 0.02 // ≈ -34 dBFS
        private const val HOLD = VoiceFormat.SR / 4
        private const val DUCK_DOWN = 1f / (VoiceFormat.SR * 0.12f)
        private const val DUCK_UP = 1f / (VoiceFormat.SR * 0.6f)

        /** Output length of the mix (tempo changes the length). */
        fun outputFrames(p: VoiceProject): Long = (p.durationFrames / p.fx.speed.toDouble().coerceIn(0.5, 2.0)).toLong()
    }
}

/** Measures integrated loudness (ITU-R BS.1770 K-weighting, 400 ms blocks, absolute + relative gate). */
object Loudness {
    fun integratedLufs(x: FloatArray, n: Int = x.size): Double {
        val sh = Biquad().apply { highShelf(1681.0, 4.0, 1.0) }; val hp = Biquad().apply { highPass(38.0, 0.5) }
        val blk = VoiceFormat.SR * 4 / 10; val hop = blk / 4
        val k = FloatArray(n) { hp.process(sh.process(x[it])) }
        val blocks = ArrayList<Double>()
        var s = 0
        while (s + blk <= n) { var e = 0.0; for (i in s until s + blk) e += k[i] * k[i].toDouble(); blocks += e / blk; s += hop }
        val abs = blocks.filter { -0.691 + 10 * log10(it + 1e-12) > -70 }
        if (abs.isEmpty()) return -70.0
        val rel = -0.691 + 10 * log10(abs.average()) - 10
        val gated = abs.filter { -0.691 + 10 * log10(it) > rel }
        return -0.691 + 10 * log10((if (gated.isEmpty()) abs else gated).average())
    }

    fun peakDb(x: FloatArray, n: Int = x.size): Double { var m = 0f; for (i in 0 until n) m = max(m, abs(x[i])); return 20 * log10(m + 1e-12) }

}
