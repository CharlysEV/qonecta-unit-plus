package com.headqlink.unit.extended.plus.tv

import android.app.Application
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import com.headqlink.unit.extended.plus.tv.TvRecovery.Problem
import com.headqlink.unit.extended.plus.tv.TvRecovery.Step
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** The pause of a live channel, and what is done when it fails. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30], manifest = Config.NONE)
@ConscryptMode(ConscryptMode.Mode.OFF)
class TvPlaybackTest {

    private val base = "http://h.tv/c/live.m3u8"

    /** A live window of [n] six-second pieces from [seq] on. */
    private fun window(seq: Int, n: Int = 5, extra: (Int) -> String = { "" }) = buildString {
        append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:6\n#EXT-X-MEDIA-SEQUENCE:$seq\n")
        for (i in seq until seq + n) append(extra(i)).append("#EXTINF:6.000,\nseg$i.ts\n")
    }

    /** What the real player understands of what we write. */
    private fun played(t: HlsTimeline) =
        HlsPlaylistParser().parse(Uri.parse(base), t.render().byteInputStream()) as HlsMediaPlaylist

    private fun HlsTimeline.add(text: String, now: Long = 1_000_000) = merge(HlsTimeline.read(text, base)!!, now)

    @Test
    fun `the past the channel forgets is kept`() {
        val t = HlsTimeline()
        for (s in 10..60 step 2) t.add(window(s))
        val p = played(t)
        assertEquals(10L, p.mediaSequence)
        assertEquals((10..64).map { "http://h.tv/c/seg$it.ts" }, p.segments.map { it.url })
        assertEquals(55 * 6_000_000L, p.durationUs)
        assertEquals(60L, t.windowFirstIndex)
        assertTrue(!p.hasEndTag)
    }

    @Test
    fun `an old copy of the manifest adds nothing`() {
        val t = HlsTimeline()
        t.add(window(10)); t.add(window(12)); t.add(window(11))
        assertEquals((10..16).toList(), t.pieces.map { it.index.toInt() })
    }

    @Test
    fun `a hole or a restart is a jump, not a mess`() {
        val t = HlsTimeline()
        t.add(window(10))
        t.add(window(30)) // the phone was without data for a while
        var p = played(t)
        assertEquals(10, p.segments.size)
        assertEquals(listOf(0, 1), p.segments.map { it.relativeDiscontinuitySequence }.distinct())
        t.add(window(0)) // the server starts counting again
        p = played(t)
        assertEquals(15, p.segments.size)
        assertEquals((10..24).toList(), t.pieces.map { it.index.toInt() })
        assertEquals("http://h.tv/c/seg4.ts", p.segments.last().url)
    }

    @Test
    fun `dropping the oldest keeps times and jumps right`() {
        val t = HlsTimeline()
        t.add(window(10) { if (it == 12) "#EXT-X-DISCONTINUITY\n" else "" })
        val before = played(t)
        val end = before.startTimeUs + before.durationUs
        val gone = t.dropBefore(13)
        val p = played(t)
        assertEquals(listOf(10L, 11L, 12L), gone.map { it.index })
        assertEquals(13L, p.mediaSequence)
        assertEquals(end, p.startTimeUs + p.durationUs)
        assertEquals(before.discontinuitySequence + 1, p.discontinuitySequence)
    }

    @Test
    fun `encrypted pieces keep their own number`() {
        val t = HlsTimeline()
        t.add(window(10) { if (it == 10) "#EXT-X-KEY:METHOD=AES-128,URI=\"k.bin\"\n" else "" })
        t.add(window(100) { if (it == 100) "#EXT-X-KEY:METHOD=AES-128,URI=\"k2.bin\"\n" else "" })
        val s = played(t).segments
        assertEquals("http://h.tv/c/k.bin", s[0].fullSegmentEncryptionKeyUri)
        assertEquals(10L, s[0].encryptionIV!!.removePrefix("0x").toLong(16))
        assertEquals(15L, t.pieces[5].index)
        assertEquals("http://h.tv/c/k2.bin", s[5].fullSegmentEncryptionKeyUri)
        assertEquals(100L, s[5].encryptionIV!!.removePrefix("0x").toLong(16))
    }

    @Test
    fun `fmp4 with its header, and dates`() {
        val t = HlsTimeline()
        t.add(window(10) { if (it == 10) "#EXT-X-MAP:URI=\"init.mp4\"\n#EXT-X-PROGRAM-DATE-TIME:2026-12-23T22:00:00.500+01:00\n" else "" })
        val p = played(t)
        assertEquals("http://h.tv/c/init.mp4", p.segments.last().initializationSegment!!.url)
        assertEquals(java.time.Instant.parse("2026-12-23T21:00:00.500Z").toEpochMilli() * 1000, p.startTimeUs)
    }

    @Test
    fun `films and lists of qualities are left as they came`() {
        assertNull(HlsTimeline.read(window(0) + "#EXT-X-ENDLIST\n", base))
        assertNull(HlsTimeline.read("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\na.m3u8\n", base))
    }

    // ---------------------------------------------------------------- recovery

    private fun link(formats: Int = 3, agents: Int = 3) = TvRecovery.Link(listOf("a", null, "b").take(formats), agents)

    @Test
    fun `refused, it presents as another player before trying the next link`() {
        val r = TvRecovery(listOf(link(), link()))
        assertEquals(1, (r.on(Problem.REFUSED) as Step.Try).agent)
        assertEquals(2, (r.on(Problem.REFUSED) as Step.Try).agent)
        assertEquals(1, (r.on(Problem.REFUSED) as Step.Try).link)
        repeat(2) { r.on(Problem.GONE) }
        assertEquals("the first reason is the one told", Problem.REFUSED, (r.on(Problem.GONE) as Step.GiveUp).problem)
    }

    @Test
    fun `an unknown format is tried in the other ways`() {
        val r = TvRecovery(listOf(link()))
        assertEquals(1, (r.on(Problem.FORMAT) as Step.Try).format)
        assertEquals(2, (r.on(Problem.FORMAT) as Step.Try).format)
        assertEquals(Step.GiveUp(Problem.FORMAT), r.on(Problem.FORMAT))
    }

    @Test
    fun `a channel that was playing is waited for`() {
        val r = TvRecovery(listOf(link()))
        r.onPictureShown()
        var waited = 0L
        var n = 0
        while (true) {
            val s = r.on(Problem.NETWORK) as? Step.Try ?: break
            assertTrue(s.reconnecting)
            waited += s.delayMs
            n++
        }
        assertTrue("$waited ms in $n tries", waited > 120_000)
        // Every success starts the count again.
        val q = TvRecovery(listOf(link()))
        repeat(200) {
            q.onPlayingWell()
            assertTrue(q.on(Problem.CLOSED) is Step.Try)
        }
    }

    @Test
    fun `paused too long goes back to live, never to the error`() {
        val r = TvRecovery(listOf(link()))
        repeat(20) { assertEquals(Step.BackToLive, r.on(Problem.LEFT_BEHIND)) }
        assertEquals(Step.GiveUp(Problem.DRM), r.on(Problem.DRM))
    }

    // ---------------------------------------------------------------- .ts channels

    /** A server that gives [total] bytes and closes every [cut]. */
    private class FakeTs(private val total: Int, private val cut: Int, private val ts: Boolean = true) : DataSource {
        @Volatile var given = 0
        @Volatile var opens = 0
        private var left = 0
        override fun addTransferListener(l: TransferListener) = Unit
        override fun open(s: DataSpec): Long {
            opens++
            if (given >= total) throw IOException("closed")
            left = cut
            return C.LENGTH_UNSET.toLong()
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left == 0 || given >= total) return C.RESULT_END_OF_INPUT
            val n = minOf(len, left, total - given)
            for (i in 0 until n) b[off + i] = byteAt(given + i, ts)
            given += n
            left -= n
            return n
        }
        override fun getUri(): Uri? = Uri.parse("http://h/1.ts")
        override fun close() = Unit
    }

    private companion object {
        fun byteAt(i: Int, ts: Boolean): Byte = if (ts && i % 188 == 0) 0x47 else (i * 31 / 7).toByte()
    }

    private fun spool(up: DataSource, dir: File, max: Long = 1L shl 30) = TsSpool(up, dir, max, longArrayOf(1, 1, 1))
    private val spec = DataSpec(Uri.parse("http://h/1.ts"))

    @Test
    fun `a ts channel goes on while paused and through cuts, without losing a byte`() {
        val dir = File(System.getProperty("java.io.tmpdir"), "tvspool${System.nanoTime()}")
        val total = 188 * 160_000 // 30 MB: more than fits in memory
        val up = FakeTs(total, 188 * 60_000)
        val s = spool(up, dir)
        s.open(spec)
        val out = ByteArrayOutputStream(total)
        val buf = ByteArray(10_000)
        while (out.size() < 200_000) out.write(buf, 0, s.read(buf, 0, buf.size))
        // Paused: the channel keeps coming in by itself.
        val until = System.currentTimeMillis() + 20_000
        while (up.given < total && System.currentTimeMillis() < until) Thread.sleep(20)
        assertEquals(total, up.given)
        assertTrue("it is on disk", dir.listFiles()!!.isNotEmpty())
        while (true) {
            val n = try { s.read(buf, 0, buf.size) } catch (_: IOException) { -1 }
            if (n < 0) break
            out.write(buf, 0, n)
        }
        assertArrayEquals(ByteArray(total) { byteAt(it, true) }, out.toByteArray())
        assertTrue(up.opens >= 3)
        s.close()
        assertEquals("nothing is left behind", 0, dir.listFiles()!!.size)
        dir.delete()
    }

    @Test
    fun `with the disk full it waits, and goes on when there is room`() {
        val dir = File(System.getProperty("java.io.tmpdir"), "tvspool${System.nanoTime()}")
        val total = 188 * 120_000
        val up = FakeTs(total, Int.MAX_VALUE)
        val s = spool(up, dir, 2L shl 20)
        s.open(spec)
        val buf = ByteArray(65_536)
        s.read(buf, 0, buf.size)
        Thread.sleep(600)
        assertTrue("it stopped at ${up.given}", up.given < total)
        var n = 564
        while (n < total) n += s.read(buf, 0, buf.size).also { assertTrue(it > 0) }
        assertEquals(total, n)
        s.close()
        dir.deleteRecursively()
    }

    @Test
    fun `what is not a transport stream goes through untouched`() {
        val up = FakeTs(50_000, Int.MAX_VALUE, ts = false)
        val s = spool(up, File("no-dir"))
        s.open(spec)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(777)
        while (true) out.write(buf, 0, s.read(buf, 0, buf.size).takeIf { it > 0 } ?: break)
        assertArrayEquals(ByteArray(50_000) { byteAt(it, false) }, out.toByteArray())
        assertNotNull(s.uri)
        s.close()
    }
}
