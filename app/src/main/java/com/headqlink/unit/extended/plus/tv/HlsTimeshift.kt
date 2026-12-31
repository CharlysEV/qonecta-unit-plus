package com.headqlink.unit.extended.plus.tv

import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.hls.HlsDataSourceFactory
import com.andrerinas.openheadunit.utils.AppLog
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Pause, rewind and «back to live» for HLS channels. It sits between the player and the network: manifests come out of
 * [HlsTimeline] with the whole past of the channel, the pieces the player downloads are also kept on disk, and while the
 * picture is stopped (or behind live) a thread goes on recording what the server would otherwise throw away.
 *
 * What is recorded is deleted when the channel is left. Never log an address from here: they carry the user's password.
 */
class HlsTimeshift(
    private val dir: File,
    private val upstream: DataSource.Factory,
    private val maxBytes: Long,
    private val maxPastMs: Long,
) : HlsDataSourceFactory {

    private class Track(val request: DataSpec) {
        val line = HlsTimeline()
        var fetchedAt = 0L
        var usedAt = 0L
        /** The last piece the player asked for. */
        var wanted = -1L
        val failed = HashMap<Long, Int>()
    }

    private val lock = Any()
    private val tracks = LinkedHashMap<String, Track>()
    private val stored = LinkedHashMap<String, File>()
    private val sizes = HashMap<String, Long>()
    private val keys = ConcurrentHashMap<String, ByteArray>()
    private val inFlight = ConcurrentHashMap<String, CountDownLatch>()
    private var bytes = 0L
    private var counter = 0L

    @Volatile private var closed = false
    @Volatile private var recording = false
    private var recorder: Thread? = null

    /** The disk set apart is full: from here on the past does not grow while paused. */
    @Volatile var full = false
        private set

    init {
        dir.deleteRecursively()
        dir.mkdirs()
    }

    override fun createDataSource(dataType: Int): DataSource = when (dataType) {
        C.DATA_TYPE_MANIFEST -> ManifestSource()
        C.DATA_TYPE_DRM -> KeySource()
        else -> PieceSource()
    }

    /** The picture is stopped or behind live: keep downloading. */
    fun setRecording(on: Boolean) {
        recording = on
        if (!on || closed || recorder?.isAlive == true) return
        recorder = Thread({ runCatching { recordLoop() } }, "tv-timeshift").apply { isDaemon = true; start() }
    }

    fun close() {
        closed = true
        recording = false
        recorder?.interrupt()
        inFlight.values.forEach { it.countDown() }
        Thread({ dir.deleteRecursively() }, "tv-timeshift-clean").start()
    }

    // ------------------------------------------------------------------ manifests

    private fun manifest(request: DataSpec, text: String, from: String, byPlayer: Boolean): String = synchronized(lock) {
        val parsed = HlsTimeline.read(text, from) ?: return text
        val now = SystemClock.elapsedRealtime()
        val track = tracks.getOrPut(request.uri.toString()) { Track(request) }
        track.line.merge(parsed, System.currentTimeMillis()) { p -> aligned(track, p) }
        track.fetchedAt = now
        if (byPlayer) track.usedAt = now
        trim(track)
        track.line.render()
    }

    /**
     * A second manifest of the same channel (another quality, the sound) with no clock of its own. Same numbering at
     * about the same time: they go piece by piece. Otherwise, as the player assumes, both windows start together.
     */
    private fun aligned(self: Track, p: HlsTimeline.Parsed): Long? {
        val other = tracks.values.filter { it !== self && it.line.pieces.isNotEmpty() }.maxByOrNull { it.fetchedAt } ?: return null
        val byNumber = other.line.timeOf(p.seq)
        val byWindow = other.line.windowStartMs
        return byNumber?.takeIf { Math.abs(it - byWindow) <= 3_000L * p.targetSec } ?: byWindow
    }

    private fun trim(track: Track) {
        val line = track.line
        // What the player may still need: a minute and a bit before the last piece it asked for.
        val keepFrom = if (track.wanted < 0) line.windowFirstIndex else track.wanted - 80 / line.targetSec.coerceAtLeast(1)
        var cut = line.pieces.first().index
        // A piece that is not stored and the server no longer announces cannot be played: the past starts after it.
        for (p in line.pieces) if (p.index < line.windowFirstIndex && p.id !in stored) cut = p.index + 1
        var past = line.durationMs
        for (p in line.pieces) {
            if (past <= maxPastMs) break
            past -= p.durationUs / 1000
            cut = maxOf(cut, p.index + 1)
        }
        for (p in line.dropBefore(minOf(cut, keepFrom))) forget(p.id)
        while (bytes > maxBytes) {
            val oldest = tracks.values.filter { it.line.pieces.size > 1 }
                .filter { t -> t.line.pieces.first().index < (if (t.wanted < 0) t.line.windowFirstIndex else t.wanted - 80 / t.line.targetSec.coerceAtLeast(1)) }
                .minByOrNull { it.line.startMs } ?: break
            for (p in oldest.line.dropBefore(oldest.line.pieces.first().index + 1)) forget(p.id)
        }
        full = bytes >= maxBytes
    }

    private fun forget(id: String) {
        val f = stored.remove(id) ?: return
        bytes -= sizes.remove(id) ?: 0
        // Deleting a file someone is still reading is fine here: the open descriptor keeps it alive.
        f.delete()
    }

    private fun find(id: String): Pair<Track, HlsTimeline.Piece>? {
        for (t in tracks.values) t.line.pieces.lastOrNull { it.id == id }?.let { return t to it }
        return null
    }

    private fun store(id: String, tmp: File, size: Long) = synchronized(lock) {
        if (closed || id in stored || find(id) == null) {
            tmp.delete()
            return@synchronized
        }
        stored[id] = tmp
        sizes[id] = size
        bytes += size
    }

    private fun tempFile(): File = synchronized(lock) { File(dir, "p${counter++}.bin") }

    // ------------------------------------------------------------------ recording

    private fun recordLoop() {
        var following: Set<Track> = emptySet()
        while (!closed) {
            if (!recording) {
                following = emptySet()
                Thread.sleep(300)
                continue
            }
            val now = SystemClock.elapsedRealtime()
            following = synchronized(lock) {
                val live = tracks.values.filter { it.wanted >= 0 && now - it.usedAt < 10_000 + 3_000 * it.line.targetSec }
                (following + live).toSet()
            }
            var worked = false
            for (t in following) {
                if (closed || !recording) break
                if (SystemClock.elapsedRealtime() - t.fetchedAt > t.line.targetSec * 1_100) refresh(t)
                val next = synchronized(lock) {
                    if (full) null else t.line.pieces.firstOrNull {
                        it.index > t.wanted && !it.gap && it.id !in stored && it.id !in inFlight.keys && (t.failed[it.index] ?: 0) < 3
                    }
                } ?: continue
                worked = true
                if (!download(next)) synchronized(lock) { t.failed[next.index] = (t.failed[next.index] ?: 0) + 1 }
            }
            if (!worked) Thread.sleep(400)
        }
    }

    private fun refresh(t: Track) {
        val source = upstream.createDataSource()
        try {
            source.open(t.request)
            val from = source.uri?.toString() ?: t.request.uri.toString()
            manifest(t.request, String(readAll(source, MAX_MANIFEST), Charsets.UTF_8), from, byPlayer = false)
        } catch (_: IOException) {
            t.fetchedAt = SystemClock.elapsedRealtime() // try again in a while
        } finally {
            runCatching { source.close() }
        }
    }

    private fun download(p: HlsTimeline.Piece): Boolean {
        val gate = CountDownLatch(1)
        if (inFlight.putIfAbsent(p.id, gate) != null) return true
        val source = upstream.createDataSource()
        val tmp = tempFile()
        return try {
            val spec = DataSpec.Builder().setUri(p.uri).apply {
                p.range?.let { setLength(it.substringBefore('@').toLong()); setPosition(it.substringAfter('@').toLong()) }
            }.build()
            val length = source.open(spec)
            var total = 0L
            FileOutputStream(tmp).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    if (closed) throw InterruptedIOException()
                    val n = source.read(buf, 0, buf.size)
                    if (n == C.RESULT_END_OF_INPUT) break
                    out.write(buf, 0, n)
                    total += n
                }
            }
            if (total == 0L || (length != C.LENGTH_UNSET.toLong() && total < length)) throw IOException("short piece")
            store(p.id, tmp, total)
            true
        } catch (e: IOException) {
            tmp.delete()
            false
        } finally {
            runCatching { source.close() }
            inFlight.remove(p.id, gate)
            gate.countDown()
        }
    }

    private fun readAll(source: DataSource, max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < max) {
            val n = source.read(buf, 0, buf.size)
            if (n == C.RESULT_END_OF_INPUT) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    // ------------------------------------------------------------------ what the player reads from

    /** Serves bytes already in memory. */
    private abstract inner class MemorySource : DataSource {
        protected val source: DataSource = upstream.createDataSource()
        private var data = ByteArray(0)
        private var at = 0
        private var from: Uri? = null

        abstract fun load(spec: DataSpec): Pair<ByteArray, Uri?>

        override fun addTransferListener(l: TransferListener) = source.addTransferListener(l)
        override fun open(spec: DataSpec): Long {
            val (bytes, uri) = load(spec)
            data = bytes
            from = uri ?: spec.uri
            at = spec.position.toInt().coerceIn(0, bytes.size)
            return (bytes.size - at).toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (at >= data.size) return C.RESULT_END_OF_INPUT
            val n = minOf(length, data.size - at)
            System.arraycopy(data, at, buffer, offset, n)
            at += n
            return n
        }

        override fun getUri(): Uri? = from
        override fun close() {
            data = ByteArray(0)
            source.close()
        }
    }

    private inner class ManifestSource : MemorySource() {
        override fun load(spec: DataSpec): Pair<ByteArray, Uri?> {
            source.open(spec)
            val raw = readAll(source, MAX_MANIFEST)
            val uri = source.uri
            val text = String(raw, Charsets.UTF_8)
            val out = try {
                manifest(spec, text, (uri ?: spec.uri).toString(), byPlayer = true)
            } catch (e: RuntimeException) {
                // Never worse than without rewinding: a manifest this cannot follow goes to the player as it came.
                AppLog.w("[QU-Tv] timeshift: manifest left as it came (${e::class.java.simpleName})")
                text
            }
            return (if (out === text) raw else out.toByteArray(Charsets.UTF_8)) to uri
        }
    }

    /** A key may stop being served minutes later, when the recorded pieces still need it. */
    private inner class KeySource : MemorySource() {
        override fun load(spec: DataSpec): Pair<ByteArray, Uri?> {
            val id = spec.uri.toString()
            val known = keys[id]
            if (known != null) return known to spec.uri
            source.open(spec)
            val raw = readAll(source, 64 * 1024)
            if (raw.isNotEmpty() && keys.size < 4_000) keys[id] = raw
            return raw to source.uri
        }
    }

    private inner class PieceSource : DataSource {
        private val source: DataSource = upstream.createDataSource()
        private var file: RandomAccessFile? = null
        private var left = 0L
        private var from: Uri? = null
        private var tee: FileOutputStream? = null
        private var teeFile: File? = null
        private var teeId = ""
        private var gate: CountDownLatch? = null
        private var expected = 0L
        private var got = 0L
        private var ended = false

        override fun addTransferListener(l: TransferListener) = source.addTransferListener(l)
        override fun getUri(): Uri? = from ?: source.uri
        override fun getResponseHeaders(): Map<String, List<String>> = if (file != null) emptyMap() else source.responseHeaders

        override fun open(spec: DataSpec): Long {
            from = null
            ended = false
            val uri = spec.uri.toString()
            val (id, start) = synchronized(lock) { locate(uri, spec.position) }
            if (id != null) {
                // The recorder is on it: wait for the copy rather than download it twice.
                inFlight[id]?.await(15, TimeUnit.SECONDS)
                val ready = synchronized(lock) { stored[id]?.let { f -> runCatching { RandomAccessFile(f, "r") }.getOrNull() } }
                if (ready != null) {
                    val skip = spec.position - start
                    ready.seek(skip)
                    file = ready
                    left = ready.length() - skip
                    if (spec.length != C.LENGTH_UNSET.toLong()) left = minOf(left, spec.length)
                    from = spec.uri
                    return left
                }
            }
            val length = source.open(spec)
            if (id != null && start == spec.position && !closed) {
                val g = CountDownLatch(1)
                if (inFlight.putIfAbsent(id, g) == null) {
                    gate = g
                    teeId = id
                    expected = length
                    got = 0
                    teeFile = tempFile()
                    tee = runCatching { FileOutputStream(teeFile) }.getOrNull()
                }
            }
            return length
        }

        /** The piece at [position] of [uri] and where it starts; notes that the player has got to it. */
        private fun locate(uri: String, position: Long): Pair<String?, Long> {
            for (t in tracks.values) {
                val p = t.line.pieces.lastOrNull {
                    it.uri == uri && (it.range?.let { r ->
                        val at = r.substringAfter('@').toLong()
                        position >= at && position < at + r.substringBefore('@').toLong()
                    } ?: true)
                } ?: continue
                t.wanted = p.index
                t.usedAt = SystemClock.elapsedRealtime()
                return p.id to (p.range?.substringAfter('@')?.toLong() ?: 0L)
            }
            return null to 0L
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            val f = file
            if (f != null) {
                if (left <= 0) return C.RESULT_END_OF_INPUT
                val n = f.read(buffer, offset, minOf(length.toLong(), left).toInt())
                if (n < 0) return C.RESULT_END_OF_INPUT
                left -= n
                return n
            }
            val n = source.read(buffer, offset, length)
            if (n == C.RESULT_END_OF_INPUT) {
                ended = true
            } else {
                got += n
                try {
                    tee?.write(buffer, offset, n)
                } catch (_: IOException) { // disk full: watch on, without keeping it
                    runCatching { tee?.close() }
                    tee = null
                }
            }
            return n
        }

        override fun close() {
            runCatching { file?.close() }
            file = null
            try {
                source.close()
            } finally {
                val g = gate
                if (g != null) {
                    gate = null
                    val whole = tee != null && got > 0 && (ended || got == expected) && (expected == C.LENGTH_UNSET.toLong() || got >= expected)
                    runCatching { tee?.close() }
                    tee = null
                    if (whole) store(teeId, teeFile!!, got) else teeFile?.delete()
                    inFlight.remove(teeId, g)
                    g.countDown()
                }
            }
        }
    }

    companion object {
        private const val MAX_MANIFEST = 8 * 1024 * 1024
    }
}
