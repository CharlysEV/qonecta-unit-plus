package com.headqlink.unit.extended.plus.tv

import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * A live HLS channel only tells the player about its last half minute: pause it for longer and what you were watching no
 * longer exists. This keeps every piece the channel has announced and writes the manifest again with all of them, so for
 * the player the channel simply has a long past: it can stay paused, go back, and return to the live edge.
 *
 * Pure: text in, text out; downloading and storing the pieces is [HlsTimeshift]'s work. Pieces are numbered here on their
 * own (a cut in the channel leaves no hole), and each keeps its number in the original for the keys that depend on it.
 */
class HlsTimeline {

    class Piece(
        val index: Long,
        val originalSeq: Long,
        val uri: String,
        /** «length@offset» when the piece is part of a bigger file. */
        val range: String?,
        val durationUs: Long,
        val keys: List<String>,
        val map: String?,
        val discontinuity: Boolean,
        val gap: Boolean,
    ) {
        val id: String get() = idOf(uri, range?.substringAfter('@')?.toLongOrNull() ?: 0L)
    }

    /** What a live manifest says, read. null from [read]: not a live media manifest, leave it as it came. */
    class Parsed(
        val seq: Long,
        val discontinuitySeq: Long,
        val targetSec: Long,
        val dateMs: Long?,
        val independent: Boolean,
        val pieces: List<Piece>,
    ) {
        val lastSeq: Long get() = seq + pieces.size - 1
    }

    val pieces = ArrayDeque<Piece>()
    var targetSec: Long = 6
        private set

    /** Wall clock of the first piece kept. */
    var startMs: Long = 0
        private set

    /** Wall clock of the first piece the server still announces; other manifests of the channel line up with it. */
    var windowStartMs: Long = 0
        private set

    /** First piece the server still announces: older ones only exist if they were stored. */
    var windowFirstIndex: Long = 0
        private set
    private var discontinuitySeq: Long = 0
    private var independent = false
    private var lastRawFirst = -1L

    val durationMs: Long get() = pieces.sumOf { it.durationUs } / 1000
    val lastIndex: Long get() = pieces.lastOrNull()?.index ?: -1

    fun timeOf(originalSeq: Long): Long? {
        var t = startMs * 1000
        for (p in pieces) {
            if (p.originalSeq == originalSeq) return t / 1000
            t += p.durationUs
        }
        return null
    }

    /** Adds what is new in [p]. [align]: where the piece with that number, or the current window, starts in the other manifests. */
    fun merge(p: Parsed, nowMs: Long, align: (Parsed) -> Long? = { null }) {
        if (p.pieces.isEmpty()) return
        targetSec = p.targetSec
        independent = p.independent
        val last = pieces.lastOrNull()
        if (last == null) {
            // The mark in front of the first piece is not written: it only counts.
            discontinuitySeq = p.discontinuitySeq + (if (p.pieces.first().discontinuity) 1 else 0)
            startMs = p.dateMs ?: align(p) ?: (nowMs - p.pieces.sumOf { it.durationUs } / 1000)
            for (x in p.pieces) pieces.addLast(x.numbered(pieces.lastOrNull()?.index?.plus(1) ?: p.seq, x.discontinuity && pieces.isNotEmpty()))
        } else {
            // A server that starts counting again: nothing in common with the last manifest, and behind it. A copy of the
            // manifest some seconds old (another server of the same channel) still overlaps and is simply nothing new.
            val restarted = p.lastSeq < lastRawFirst
            val fresh = if (restarted) p.pieces else p.pieces.filter { it.originalSeq > last.originalSeq }
            val hole = restarted || p.seq > last.originalSeq + 1
            for ((i, x) in fresh.withIndex()) pieces.addLast(x.numbered(pieces.last().index + 1, x.discontinuity || (i == 0 && hole)))
        }
        lastRawFirst = p.seq
        val first = pieces.lastOrNull { it.originalSeq == p.seq } ?: pieces.last()
        windowFirstIndex = first.index
        windowStartMs = timeOf(first.originalSeq) ?: startMs
    }

    private fun Piece.numbered(n: Long, disc: Boolean) = Piece(n, originalSeq, uri, range, durationUs, keys, map, disc, gap)

    /** Forgets the pieces before [index]. */
    fun dropBefore(index: Long): List<Piece> {
        val gone = ArrayList<Piece>()
        while (pieces.size > 1 && pieces.first().index < index) {
            val p = pieces.removeFirst()
            startMs += p.durationUs / 1000
            gone.add(p)
            // The next first piece's own mark is written in front of it; once it is first, it only counts.
            if (pieces.first().discontinuity) {
                discontinuitySeq++
                val f = pieces.removeFirst()
                pieces.addFirst(f.numbered(f.index, false))
            }
        }
        return gone
    }

    fun render(): String {
        val sb = StringBuilder(pieces.size * 90 + 200)
        sb.append("#EXTM3U\n#EXT-X-VERSION:6\n")
        if (independent) sb.append("#EXT-X-INDEPENDENT-SEGMENTS\n")
        sb.append("#EXT-X-TARGETDURATION:").append(targetSec).append('\n')
        sb.append("#EXT-X-MEDIA-SEQUENCE:").append(pieces.firstOrNull()?.index ?: 0).append('\n')
        sb.append("#EXT-X-DISCONTINUITY-SEQUENCE:").append(discontinuitySeq).append('\n')
        var keys: List<String> = emptyList()
        var map: String? = null
        for ((i, p) in pieces.withIndex()) {
            if (p.discontinuity) sb.append("#EXT-X-DISCONTINUITY\n")
            if (i == 0) sb.append("#EXT-X-PROGRAM-DATE-TIME:").append(iso(startMs)).append('\n')
            if (p.keys != keys) {
                if (p.keys.isEmpty() || keys.isNotEmpty()) sb.append("#EXT-X-KEY:METHOD=NONE\n")
                for (k in p.keys) sb.append(k).append('\n')
                keys = p.keys
            }
            if (p.map != null && (p.map != map || p.discontinuity)) sb.append(p.map).append('\n')
            map = p.map
            if (p.gap) sb.append("#EXT-X-GAP\n")
            sb.append("#EXTINF:").append(String.format(Locale.ROOT, "%.6f", p.durationUs / 1_000_000.0)).append(",\n")
            if (p.range != null) sb.append("#EXT-X-BYTERANGE:").append(p.range).append('\n')
            sb.append(p.uri).append('\n')
        }
        return sb.toString()
    }

    companion object {
        fun idOf(uri: String, offset: Long): String = "$uri@$offset"

        private fun iso(ms: Long): String =
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

        private fun attr(line: String, key: String): String? {
            val m = Regex("(?:^|[:,])\\s*" + Regex.escape(key) + "=(\"[^\"]*\"|[^,]*)").find(line) ?: return null
            return m.groupValues[1].trim('"')
        }

        private fun absolute(base: String, ref: String): String =
            if (ref.contains("://")) ref else runCatching { URI(base).resolve(ref).toString() }.getOrElse {
                runCatching { java.net.URL(java.net.URL(base), ref).toString() }.getOrDefault(ref)
            }

        private fun absoluteUri(base: String, line: String): String {
            val ref = attr(line, "URI") ?: return line
            return line.replace("URI=\"$ref\"", "URI=\"${absolute(base, ref)}\"")
        }

        private fun dateMs(text: String): Long? {
            val m = Regex("(\\d{4}-\\d\\d-\\d\\d)[Tt ](\\d\\d:\\d\\d:\\d\\d)([.,]\\d+)?\\s*([Zz]|[+-]\\d\\d:?\\d\\d)?").find(text) ?: return null
            val (day, hour, frac, zone) = m.destructured
            val f = SimpleDateFormat("yyyy-MM-dd HH:mm:ssZ", Locale.ROOT)
            val z = if (zone.isEmpty() || zone.equals("z", true)) "+0000" else zone.replace(":", "")
            val base = runCatching { f.parse("$day $hour$z")?.time }.getOrNull() ?: return null
            return base + (if (frac.isEmpty()) 0 else ("0" + frac.replace(',', '.')).toDouble().times(1000).toLong())
        }

        /** [base]: the address the manifest finally came from. */
        fun read(text: String, base: String): Parsed? {
            if (!text.contains("#EXTINF") || text.contains("#EXT-X-ENDLIST") || text.contains("#EXT-X-DEFINE") ||
                text.contains("#EXT-X-PLAYLIST-TYPE") || text.contains("#EXT-X-SKIP") || text.contains("#EXT-X-I-FRAMES-ONLY")
            ) return null
            var seq = 0L
            var discSeq = 0L
            var target = 6L
            var independent = false
            var date: Long? = null
            var elapsedUs = 0L
            var keys = ArrayList<String>()
            var map: String? = null
            var disc = false
            var gap = false
            var duration = -1L
            var range: String? = null
            val rangeEnds = HashMap<String, Long>()
            val out = ArrayList<Piece>()
            for (raw in text.lineSequence()) {
                val line = raw.trim()
                when {
                    line.isEmpty() -> Unit
                    line.startsWith("#EXTINF:") ->
                        duration = ((line.substring(8).substringBefore(',').trim().toDoubleOrNull() ?: 0.0) * 1_000_000).toLong()
                    line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> seq = line.substringAfter(':').trim().toLongOrNull() ?: 0
                    line.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE:") -> discSeq = line.substringAfter(':').trim().toLongOrNull() ?: 0
                    line.startsWith("#EXT-X-TARGETDURATION:") -> target = line.substringAfter(':').trim().toDoubleOrNull()?.toLong()?.coerceAtLeast(1) ?: 6
                    line == "#EXT-X-INDEPENDENT-SEGMENTS" -> independent = true
                    line == "#EXT-X-DISCONTINUITY" -> disc = true
                    line == "#EXT-X-GAP" -> gap = true
                    line.startsWith("#EXT-X-PROGRAM-DATE-TIME:") ->
                        if (date == null) date = dateMs(line.substringAfter(':'))?.minus(elapsedUs / 1000)
                    line.startsWith("#EXT-X-BYTERANGE:") -> range = line.substringAfter(':').trim()
                    line.startsWith("#EXT-X-MAP:") -> map = absoluteUri(base, line)
                    line.startsWith("#EXT-X-KEY:") -> {
                        val next = ArrayList(keys)
                        if (attr(line, "METHOD") == "NONE") {
                            next.clear()
                        } else {
                            val format = attr(line, "KEYFORMAT") ?: "identity"
                            next.removeAll { (attr(it, "KEYFORMAT") ?: "identity") == format }
                            next.add(absoluteUri(base, line))
                        }
                        keys = next
                    }
                    line.startsWith("#") -> Unit
                    duration >= 0 -> {
                        val n = seq + out.size
                        val uri = absolute(base, line)
                        val r = range?.let {
                            val len = it.substringBefore('@').trim().toLongOrNull() ?: return null
                            val from = it.substringAfter('@', "").trim().toLongOrNull() ?: rangeEnds[uri] ?: 0L
                            rangeEnds[uri] = from + len
                            "$len@$from"
                        }
                        // Without an IV the key uses the number of the piece in the original: once renumbered it must be said.
                        val own = keys.map { k ->
                            if (attr(k, "METHOD") == "AES-128" && attr(k, "IV") == null) k + ",IV=0x" + String.format(Locale.ROOT, "%032x", n) else k
                        }
                        out.add(Piece(n, n, uri, r, duration, own, map, disc, gap))
                        elapsedUs += duration
                        disc = false
                        gap = false
                        range = null
                        duration = -1
                    }
                }
            }
            if (out.isEmpty()) return null
            return Parsed(seq, discSeq, target, date, independent, out)
        }
    }
}
