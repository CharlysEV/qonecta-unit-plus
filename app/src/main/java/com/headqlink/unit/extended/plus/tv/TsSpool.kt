package com.headqlink.unit.extended.plus.tv

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Channels that are one endless MPEG-TS download (`…/live/user/pass/123.ts`, most IPTV providers). The player stops
 * reading while paused, the connection fills up and the server hangs up: pausing meant losing the channel. This reads
 * the channel at its own pace whatever the player does, in memory while the player keeps up and on disk when it falls
 * behind, so a pause resumes where it was left. And if the server closes, it connects again and goes on.
 *
 * Anything that is not a live transport stream (films, files with a length) goes through untouched.
 */
class TsSpool(
    private val upstream: DataSource,
    private val dir: File,
    private val maxDiskBytes: Long,
    private val reconnectDelaysMs: LongArray = longArrayOf(300, 1_000, 2_000, 4_000, 4_000),
) : DataSource {

    class Factory(private val upstream: DataSource.Factory, private val dir: File, private val maxDiskBytes: Long) : DataSource.Factory {
        override fun createDataSource(): DataSource = TsSpool(upstream.createDataSource(), dir, maxDiskBytes)
    }

    private class Block {
        var data: ByteArray? = ByteArray(SIZE)
        var filled = 0
        var file: File? = null
    }

    private val lock = Object()
    private var queue = ArrayDeque<Block>()
    private var diskBytes = 0L
    private var pump: Thread? = null
    private var stop = false
    private var failure: IOException? = null
    private var ended = false

    private var readAt = 0
    private var readFile: RandomAccessFile? = null
    private var readBlock: Block? = null

    private var head = ByteArray(0)
    private var headAt = 0
    private var from: Uri? = null

    override fun addTransferListener(l: TransferListener) = upstream.addTransferListener(l)
    override fun getUri(): Uri? = from ?: upstream.uri
    override fun getResponseHeaders(): Map<String, List<String>> = if (pump == null) upstream.responseHeaders else emptyMap()

    override fun open(spec: DataSpec): Long {
        val length = upstream.open(spec)
        from = upstream.uri
        head = ByteArray(0)
        headAt = 0
        if (length != C.LENGTH_UNSET.toLong() || spec.position != 0L || spec.length != C.LENGTH_UNSET.toLong()) return length
        head = readHead()
        if (!isTransportStream(head)) return length
        synchronized(lock) {
            stop = false
            ended = false
            failure = null
            queue = ArrayDeque()
            diskBytes = 0
        }
        dir.mkdirs()
        pump = Thread({ pumpLoop(spec) }, "tv-ts").apply { isDaemon = true; start() }
        return length
    }

    private fun readHead(): ByteArray {
        val buf = ByteArray(PACKET * 3)
        var n = 0
        while (n < buf.size) {
            val r = upstream.read(buf, n, buf.size - n)
            if (r == C.RESULT_END_OF_INPUT) break
            n += r
        }
        return buf.copyOf(n)
    }

    private fun pumpLoop(spec: DataSpec) {
        val buf = ByteArray(64 * 1024)
        var open = true
        var tries = 0
        var openedAt = System.nanoTime()
        while (true) {
            val why: IOException? = try {
                if (!open) {
                    upstream.open(spec)
                    open = true
                    openedAt = System.nanoTime()
                }
                while (true) {
                    synchronized(lock) {
                        while (!stop && diskBytes >= maxDiskBytes) lock.wait()
                        if (stop) return@synchronized
                    }
                    if (isStopped()) break
                    val n = upstream.read(buf, 0, buf.size)
                    if (n == C.RESULT_END_OF_INPUT) break
                    if (n > 0) {
                        // Only a connection that lasts clears the count: some servers let you in and hang up at once.
                        if (System.nanoTime() - openedAt > 10_000_000_000L) tries = 0
                        push(buf, n)
                    }
                }
                null
            } catch (e: IOException) {
                e
            } catch (_: InterruptedException) {
                null
            } catch (e: RuntimeException) {
                IOException(e)
            }
            runCatching { upstream.close() }
            open = false
            if (isStopped()) return
            if (tries >= reconnectDelaysMs.size) {
                synchronized(lock) {
                    failure = why
                    ended = true
                    lock.notifyAll()
                }
                return
            }
            try {
                Thread.sleep(reconnectDelaysMs[tries++])
            } catch (_: InterruptedException) {
                if (isStopped()) return
            }
        }
    }

    private fun isStopped() = synchronized(lock) { stop }

    private fun push(buf: ByteArray, count: Int) {
        var at = 0
        while (at < count) {
            var spill: Block? = null
            synchronized(lock) {
                if (stop) return
                var b = queue.lastOrNull()
                if (b == null || b.file != null || b.filled == SIZE) {
                    b = Block()
                    queue.addLast(b)
                }
                val n = minOf(count - at, SIZE - b.filled)
                System.arraycopy(buf, at, b.data!!, b.filled, n)
                b.filled += n
                at += n
                // The player is far behind: whole blocks go to disk, the one it is reading never does.
                if (b.filled == SIZE && queue.size > MEMORY_BLOCKS && b !== readBlock) spill = b
                lock.notifyAll()
            }
            spill?.let { save(it) }
        }
    }

    private fun save(b: Block) {
        val data = b.data ?: return
        val f = File(dir, "t${System.identityHashCode(this)}_${System.nanoTime()}.ts")
        val ok = runCatching { f.writeBytes(data) }.isSuccess
        synchronized(lock) {
            if (ok && !stop && b !== readBlock && queue.contains(b)) {
                b.file = f
                b.data = null
                diskBytes += SIZE
            } else {
                f.delete()
                // No room on disk: hold the channel here instead of filling the memory.
                if (!ok) diskBytes = maxDiskBytes
            }
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (headAt < head.size) {
            val n = minOf(length, head.size - headAt)
            System.arraycopy(head, headAt, buffer, offset, n)
            headAt += n
            return n
        }
        if (pump == null) return upstream.read(buffer, offset, length)
        synchronized(lock) {
            while (true) {
                if (stop) return C.RESULT_END_OF_INPUT
                val b = readBlock ?: queue.firstOrNull()?.also {
                    readBlock = it
                    readAt = 0
                    readFile = it.file?.let { f -> RandomAccessFile(f, "r") }
                }
                if (b != null && readAt < b.filled) {
                    val n = minOf(length, b.filled - readAt)
                    val f = readFile
                    if (f != null) f.readFully(buffer, offset, n) else System.arraycopy(b.data!!, readAt, buffer, offset, n)
                    readAt += n
                    return n
                }
                if (b != null && b.filled == SIZE) {
                    queue.removeFirst()
                    runCatching { readFile?.close() }
                    readFile = null
                    readBlock = null
                    b.file?.delete()
                    // Counted again rather than subtracted: a full disk leaves the count at its maximum on purpose.
                    diskBytes = queue.count { it.file != null }.toLong() * SIZE
                    lock.notifyAll()
                    continue
                }
                if (ended) {
                    failure?.let { throw it }
                    return C.RESULT_END_OF_INPUT
                }
                try {
                    lock.wait()
                } catch (e: InterruptedException) {
                    throw java.io.InterruptedIOException()
                }
            }
        }
    }

    override fun close() {
        val t = pump
        pump = null
        from = null
        if (t == null) {
            upstream.close()
            return
        }
        val old = synchronized(lock) {
            stop = true
            lock.notifyAll()
            val q = queue
            queue = ArrayDeque()
            runCatching { readFile?.close() }
            readFile = null
            readBlock = null
            q
        }
        for (b in old) b.file?.delete()
        t.interrupt()
        // It may be blocked in the network: closing the connection from here is what wakes it up.
        runCatching { upstream.close() }
    }

    companion object {
        private const val PACKET = 188
        private const val SIZE = 512 * 1024
        private const val MEMORY_BLOCKS = 16

        /** The mark that starts each packet, three times in a row; the stream may begin in the middle of one. */
        fun isTransportStream(head: ByteArray): Boolean {
            val mark = 0x47.toByte()
            for (at in 0 until minOf(PACKET, head.size - PACKET)) {
                if (head[at] == mark && head[at + PACKET] == mark && (at + 2 * PACKET >= head.size || head[at + 2 * PACKET] == mark)) return true
            }
            return false
        }
    }
}
