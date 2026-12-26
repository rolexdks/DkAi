package com.dk.videoeditor.downloader

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.BitSet
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Fast download of one file with several connections at once (like IDM / ADM): the file is cut into
 * pieces, 6 connections fetch different pieces in parallel, so the speed goes up to what the internet
 * gives. Finished pieces are remembered in "<file>.segs", so after a network drop / app restart it
 * continues from where it stopped.
 */
object FastHttp {
    /** The link expired / is refused: the caller asks yt-dlp for a fresh link. */
    class LinkExpired(code: Int) : IOException("HTTP $code")

    class Progress(val done: Long, val total: Long, val speed: Long)

    private const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"

    private fun open(url: String, headers: Map<String, String>, range: String?): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000; conn.readTimeout = 30_000; conn.instanceFollowRedirects = true
        var hasUa = false
        for ((k, v) in headers) {
            if (k.equals("Accept-Encoding", true)) continue
            if (k.equals("User-Agent", true)) hasUa = true
            conn.setRequestProperty(k, v)
        }
        if (!hasUa) conn.setRequestProperty("User-Agent", UA)
        conn.setRequestProperty("Accept-Encoding", "identity")
        if (range != null) conn.setRequestProperty("Range", range)
        return conn
    }

    /** Size of the file and whether the server allows "Range" (parallel / resumable). */
    fun probe(url: String, headers: Map<String, String>): Pair<Long, Boolean> {
        val conn = open(url, headers, "bytes=0-0")
        try {
            val code = conn.responseCode
            if (code == 403 || code == 404 || code == 410) throw LinkExpired(code)
            if (code == 206) {
                val total = conn.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: -1
                return total to (total > 0)
            }
            if (code in 200..299) return conn.contentLengthLong to false
            throw IOException("HTTP $code")
        } finally { runCatching { conn.inputStream.close() }; conn.disconnect() }
    }

    /**
     * Downloads [url] into [dst]. [knownSize] can come from the site (0 = unknown).
     * [cancelled] is checked often; [progress] is called about every 0.4 s.
     */
    fun download(
        url: String, headers: Map<String, String>, dst: File, knownSize: Long = 0, connections: Int = 6,
        cancelled: () -> Boolean, progress: (Progress) -> Unit,
    ) {
        var (total, ranges) = probe(url, headers)
        if (total <= 0 && knownSize > 0) total = knownSize
        if (!ranges || total <= 0) { single(url, headers, dst, total, cancelled, progress); return }

        // pieces: small enough for sites that slow down big requests (YouTube), big enough to be efficient
        val seg = when {
            total < 8L shl 20 -> 512L * 1024
            total < 100L shl 20 -> 2L shl 20
            else -> 4L shl 20
        }
        val count = ((total + seg - 1) / seg).toInt()
        val segFile = File(dst.parentFile, dst.name + ".segs")
        val done = BitSet(count)
        if (dst.length() == total && segFile.exists()) runCatching {
            val lines = segFile.readLines()
            if (lines.firstOrNull() == "$total/$seg") lines.drop(1).forEach { l -> l.toIntOrNull()?.let { if (it in 0 until count) done.set(it) } }
        }
        RandomAccessFile(dst, "rw").use { it.setLength(total) }
        val doneBytes = AtomicLong((0 until count).filter { done[it] }.sumOf { minOf(seg, total - it * seg) })
        val next = AtomicInteger(0)
        val failed = AtomicBoolean(false)
        var error: Throwable? = null
        val lock = Any()

        fun saveSegs() = synchronized(lock) {
            runCatching {
                val sb = StringBuilder("$total/$seg\n")
                var i = done.nextSetBit(0)
                while (i >= 0) { sb.append(i).append('\n'); i = done.nextSetBit(i + 1) }
                segFile.writeText(sb.toString())
            }
        }

        val workers = (1..connections.coerceIn(1, 8)).map {
            Thread {
                RandomAccessFile(dst, "rw").use { raf ->
                    val buf = ByteArray(64 * 1024)
                    while (!failed.get() && !cancelled()) {
                        val i = synchronized(lock) {
                            var k = next.get()
                            while (k < count && done[k]) k++
                            next.set(k + 1); k
                        }
                        if (i >= count) break
                        val from = i * seg
                        val to = minOf(total, from + seg) - 1
                        var attempt = 0
                        while (true) {
                            var got = 0L
                            try {
                                val conn = open(url, headers, "bytes=$from-$to")
                                try {
                                    val code = conn.responseCode
                                    if (code == 403 || code == 404 || code == 410) throw LinkExpired(code)
                                    if (code != 206) throw IOException("HTTP $code")
                                    conn.inputStream.use { inp ->
                                        var pos = from
                                        while (pos <= to) {
                                            if (cancelled() || failed.get()) throw InterruptedException()
                                            val n = inp.read(buf, 0, minOf(buf.size.toLong(), to - pos + 1).toInt())
                                            if (n < 0) throw IOException("connection closed")
                                            synchronized(raf) { raf.seek(pos); raf.write(buf, 0, n) }
                                            pos += n; got += n
                                            doneBytes.addAndGet(n.toLong())
                                        }
                                    }
                                } finally { conn.disconnect() }
                                synchronized(lock) { done.set(i) }
                                break
                            } catch (e: InterruptedException) {
                                doneBytes.addAndGet(-got); return@Thread
                            } catch (e: Throwable) {
                                doneBytes.addAndGet(-got)
                                if (e is LinkExpired || ++attempt >= 6) {
                                    synchronized(lock) { if (error == null) error = e }
                                    failed.set(true); return@Thread
                                }
                                Thread.sleep(700L * attempt)
                            }
                        }
                    }
                }
            }.apply { isDaemon = true; name = "dk-dl-$it"; start() }
        }

        // progress + speed (average of the last ~3 s) + saving finished pieces
        val window = ArrayDeque<Pair<Long, Long>>()
        var lastSave = 0L
        while (workers.any { it.isAlive }) {
            workers.firstOrNull { it.isAlive }?.join(400)
            val now = System.currentTimeMillis()
            val d = doneBytes.get()
            window.addLast(now to d)
            while (window.size > 2 && now - window.first().first > 3000) window.removeFirst()
            val dt = now - window.first().first
            val speed = if (dt > 0) (d - window.first().second) * 1000 / dt else 0
            progress(Progress(d.coerceAtMost(total), total, speed.coerceAtLeast(0)))
            if (now - lastSave > 1500) { saveSegs(); lastSave = now }
        }
        saveSegs()
        if (cancelled()) throw InterruptedException("cancelled")
        error?.let { throw it }
        if (done.cardinality() != count) throw IOException("फ़ाइल अधूरी रही")
        segFile.delete()
    }

    /** Servers without "Range": one connection, from the start. */
    private fun single(url: String, headers: Map<String, String>, dst: File, total: Long, cancelled: () -> Boolean, progress: (Progress) -> Unit) {
        val conn = open(url, headers, null)
        try {
            val code = conn.responseCode
            if (code == 403 || code == 404 || code == 410) throw LinkExpired(code)
            if (code !in 200..299) throw IOException("HTTP $code")
            val size = if (total > 0) total else conn.contentLengthLong
            var done = 0L; var last = 0L; var lastBytes = 0L; var speed = 0L
            conn.inputStream.use { inp ->
                dst.outputStream().buffered(256 * 1024).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (cancelled()) throw InterruptedException("cancelled")
                        val n = inp.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        val now = System.currentTimeMillis()
                        if (now - last >= 400) {
                            if (last > 0) speed = (done - lastBytes) * 1000 / (now - last)
                            last = now; lastBytes = done
                            progress(Progress(done, size, speed))
                        }
                    }
                }
            }
            if (size > 0 && done < size) throw IOException("फ़ाइल अधूरी रही")
        } finally { conn.disconnect() }
    }
}
