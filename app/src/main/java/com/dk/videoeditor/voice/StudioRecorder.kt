package com.dk.videoeditor.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.UUID

/** A microphone the user can pick. id = AudioDeviceInfo.id, 0 = let Android choose. */
data class MicInput(val id: Int, val name: String, val kind: Kind) {
    enum class Kind { AUTO, PHONE, WIRED, USB, BLUETOOTH }
}

enum class RecState { IDLE, ROOM_TONE, RECORDING, PAUSED, SAVING }

/**
 * 48 kHz / 32-bit float recorder for Voice Studio.
 * - 3 s room tone first (kept as its own file, used later by the noise remover), then the voice.
 * - pause / continue, and "पीछे जाकर फिर बोलें" (punch-in) through [TakeList]: the file is never cut.
 * - raw microphone (UNPROCESSED when the phone has it, else VOICE_RECOGNITION: no auto gain / no
 *   phone noise suppression, so the studio chain gets the real voice).
 */
class StudioRecorder(private val context: Context, private val dir: File) {
    private val _state = MutableStateFlow(RecState.IDLE)
    val state: StateFlow<RecState> = _state
    private val _level = MutableStateFlow(Level())
    val level: StateFlow<Level> = _level
    /** Kept length (what the user will hear), in frames. */
    private val _kept = MutableStateFlow(0L)
    val kept: StateFlow<Long> = _kept
    /** Room tone countdown 3..0 s while measuring. */
    private val _roomLeftMs = MutableStateFlow(0L)
    val roomLeftMs: StateFlow<Long> = _roomLeftMs
    private val _noiseDb = MutableStateFlow<Float?>(null)
    val noiseDb: StateFlow<Float?> = _noiseDb
    /** Peaks of the kept audio, 10 ms each (live waveform). Only grows / is cut on rewind. */
    @Volatile var peaks = FloatArray(0); private set
    @Volatile var peakCount = 0; private set
    private val _peakTick = MutableStateFlow(0)
    val peakTick: StateFlow<Int> = _peakTick
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    /** Sound format really in use (shown to the user). */
    var formatLabel = ""; private set

    private var rec: AudioRecord? = null
    private var worker: Thread? = null
    @Volatile private var running = false
    @Volatile private var paused = false
    private var writer: FloatWavWriter? = null
    private val takes = TakeList()
    private val meter = LevelMeter()
    private var micName = ""
    private var takeFile: File? = null
    private var roomFile: File? = null
    private var peakAcc = 0f
    private var peakAccN = 0
    private val lock = Object()

    fun inputs(): List<MicInput> = inputs(context)

    @SuppressLint("MissingPermission")
    fun start(mic: MicInput) {
        if (_state.value != RecState.IDLE) return
        _error.value = null
        dir.mkdirs()
        val id = UUID.randomUUID().toString().take(8)
        val tf = File(dir, "rec_$id.wav"); val rf = File(dir, "room_$id.wav")
        takeFile = tf; roomFile = rf
        val r = open(mic) ?: run { _error.value = "माइक शुरू नहीं हुआ। दूसरा माइक चुनें या ऐप को माइक की अनुमति दें।"; return }
        rec = r
        micName = mic.name
        meter.clips.let { }
        peaks = FloatArray(VoiceFormat.SR / VoiceRender.PEAK_FRAMES * 60); peakCount = 0
        _kept.value = 0; _noiseDb.value = null
        running = true; paused = false
        _state.value = RecState.ROOM_TONE
        worker = Thread({ loop(r, rf, tf) }, "dk-voice-rec").apply { priority = Thread.MAX_PRIORITY; start() }
    }

    private fun loop(r: AudioRecord, rf: File, tf: File) {
        val block = VoiceFormat.SR / 50 // 20 ms
        val buf = FloatArray(block)
        val s16 = if (r.audioFormat == AudioFormat.ENCODING_PCM_16BIT) ShortArray(block) else null
        try {
            r.startRecording()
            // ---- 1) room tone: 3 s of silence
            val roomFrames = VoiceFormat.SR * 3
            val room = FloatArray(roomFrames)
            var got = 0
            FloatWavWriter(rf).use { rw ->
                while (running && got < roomFrames) {
                    val n = read(r, buf, s16, minOf(block, roomFrames - got))
                    if (n < 0) throw IllegalStateException("mic read $n")
                    if (n == 0) continue
                    System.arraycopy(buf, 0, room, got, n); rw.write(buf, 0, n)
                    got += n
                    _level.value = meter.process(buf, n)
                    _roomLeftMs.value = VoiceFormat.framesToMs((roomFrames - got).toLong())
                }
            }
            if (!running) return
            _noiseDb.value = RoomNoise.rmsDb(room, got)
            // ---- 2) the voice
            val w = FloatWavWriter(tf)
            synchronized(lock) { writer = w; takes.startAt(0) }
            _state.value = RecState.RECORDING
            while (running) {
                if (paused) { Thread.sleep(15); continue }
                val n = read(r, buf, s16, block)
                if (n < 0) throw IllegalStateException("mic read $n")
                if (n == 0) continue
                synchronized(lock) {
                    if (paused) return@synchronized
                    w.write(buf, 0, n)
                    _kept.value = takes.keptFrames(w.frames)
                    addPeaks(buf, n)
                }
                _level.value = meter.process(buf, n)
            }
        } catch (e: Throwable) {
            _error.value = "रिकॉर्डिंग रुक गई: माइक बंद हो गया या कोई दूसरा ऐप माइक चला रहा है"
            running = false
        } finally {
            runCatching { r.stop() }
            r.release()
        }
    }

    private fun read(r: AudioRecord, buf: FloatArray, s16: ShortArray?, n: Int): Int {
        if (s16 == null) return r.read(buf, 0, n, AudioRecord.READ_BLOCKING)
        val k = r.read(s16, 0, n)
        for (i in 0 until maxOf(k, 0)) buf[i] = s16[i] / 32768f
        return k
    }

    private fun addPeaks(x: FloatArray, n: Int) {
        for (i in 0 until n) {
            val a = kotlin.math.abs(x[i]); if (a > peakAcc) peakAcc = a
            if (++peakAccN == VoiceRender.PEAK_FRAMES) {
                if (peakCount == peaks.size) peaks = peaks.copyOf(peaks.size * 2)
                peaks[peakCount++] = peakAcc; peakAcc = 0f; peakAccN = 0
            }
        }
        _peakTick.value = peakCount
    }

    /** Pause (the mic keeps running: no gap / click when continuing). */
    fun pause() {
        if (_state.value != RecState.RECORDING) return
        synchronized(lock) {
            paused = true
            writer?.let { takes.pauseAt(it.frames) }
        }
        _state.value = RecState.PAUSED
    }

    fun resume() {
        if (_state.value != RecState.PAUSED) return
        synchronized(lock) {
            writer?.let { takes.startAt(it.frames) }
            paused = false
        }
        _state.value = RecState.RECORDING
    }

    /** Punch-in: while paused, drop the last [ms] of the kept voice; speaking again continues from there. */
    fun rewind(ms: Long) = rewindTo(_kept.value - VoiceFormat.msToFrames(ms))

    fun rewindTo(keptFrame: Long) {
        if (_state.value != RecState.PAUSED) return
        synchronized(lock) {
            val k = takes.rewindTo(keptFrame.coerceAtLeast(0))
            _kept.value = k
            peakCount = minOf(peakCount, (k / VoiceRender.PEAK_FRAMES).toInt())
            peakAcc = 0f; peakAccN = 0
            _peakTick.value = peakCount
        }
    }

    /** Kept ranges of the current take (for "सुनें" while paused). */
    fun keptRanges(): List<LongArray> = synchronized(lock) { takes.ranges }

    val takeFileOrNull: File? get() = takeFile

    /** Stops and returns the new source + its clips (null = nothing usable was recorded). */
    fun stop(label: String): Pair<VoiceSource, List<VoiceClip>>? {
        val st = _state.value
        if (st == RecState.IDLE) return null
        _state.value = RecState.SAVING
        synchronized(lock) { writer?.let { if (!paused) takes.pauseAt(it.frames) }; paused = true }
        running = false
        worker?.join(3000)
        val w = writer
        writer = null
        w?.close()
        _state.value = RecState.IDLE
        _level.value = Level()
        val tf = takeFile ?: return null
        val ranges = takes.ranges
        if (w == null || ranges.isEmpty() || ranges.sumOf { it[1] - it[0] } < VoiceFormat.SR / 5) {
            tf.delete(); roomFile?.delete(); return null
        }
        val srcId = UUID.randomUUID().toString().take(10)
        val src = VoiceSource(
            id = srcId, file = tf.name, frames = w.frames, kind = SourceKind.RECORDING, label = label,
            roomTone = roomFile?.takeIf { it.exists() && it.length() > FloatWavWriter.HEADER }?.name,
            noiseFloorDb = _noiseDb.value, mic = micName, clipped = meter.clips,
        )
        val clips = ranges.map { VoiceClip(UUID.randomUUID().toString().take(10), srcId, it[0], it[1]) }
        return src to clips
    }

    /** Throws the take away (nothing is added to the project). */
    fun discard() {
        running = false
        worker?.join(3000)
        writer?.close(); writer = null
        takeFile?.delete(); roomFile?.delete()
        _state.value = RecState.IDLE
        _level.value = Level()
    }

    @SuppressLint("MissingPermission")
    private fun open(mic: MicInput): AudioRecord? {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val unprocessed = am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        val sources = listOfNotNull(
            if (unprocessed) MediaRecorder.AudioSource.UNPROCESSED else null,
            MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC,
        )
        val dev = if (mic.id == 0) null else am.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.id == mic.id }
        for (enc in listOf(AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_16BIT)) for (src in sources) {
            val min = AudioRecord.getMinBufferSize(VoiceFormat.SR, AudioFormat.CHANNEL_IN_MONO, enc)
            if (min <= 0) continue
            val r = runCatching {
                AudioRecord.Builder().setAudioSource(src)
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(VoiceFormat.SR).setEncoding(enc).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
                    .setBufferSizeInBytes(maxOf(min * 4, VoiceFormat.SR / 5 * 4))
                    .build()
            }.getOrNull() ?: continue
            if (r.state != AudioRecord.STATE_INITIALIZED || r.sampleRate != VoiceFormat.SR) { r.release(); continue }
            if (dev != null) r.preferredDevice = dev
            formatLabel = "48 kHz · " + (if (enc == AudioFormat.ENCODING_PCM_FLOAT) "32-bit float" else "16-bit") + " WAV" +
                if (src == MediaRecorder.AudioSource.UNPROCESSED) " · कच्ची आवाज़" else ""
            return r
        }
        return null
    }

    companion object {
        fun inputs(context: Context): List<MicInput> {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val out = ArrayList<MicInput>()
            out += MicInput(0, "अपने आप", MicInput.Kind.AUTO)
            var phone = false
            for (d in am.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
                val name = d.productName?.toString()?.takeIf { it.isNotBlank() && it != android.os.Build.MODEL }
                when (d.type) {
                    AudioDeviceInfo.TYPE_BUILTIN_MIC -> if (!phone) { phone = true; out += MicInput(d.id, "फ़ोन का माइक", MicInput.Kind.PHONE) }
                    AudioDeviceInfo.TYPE_WIRED_HEADSET -> out += MicInput(d.id, "तार वाला माइक", MicInput.Kind.WIRED)
                    AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY ->
                        out += MicInput(d.id, "USB माइक" + (name?.let { " ($it)" } ?: ""), MicInput.Kind.USB)
                }
            }
            return out
        }
    }
}
