package com.headqlink.unit.extended

import android.view.View
import kotlin.math.abs

/**
 * Reads the destination of the route Google Maps is guiding on the Android Auto screen.
 *
 * Android Auto does not send the destination to the head unit (the phone only sends the next turn),
 * so the unit looks at the picture it already decodes: it taps the 4th button of Maps' bottom card
 * (route overview), reads the destination card with on-device text recognition (ML Kit, no
 * internet), closes it with Back and hands the address to the planner.
 */
object MapsCardReader {

    data class OcrLine(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val height: Int get() = bottom - top
        val centerY: Int get() = (top + bottom) / 2
    }

    data class Pt(val x: Float, val y: Float)

    data class DestinationCard(val name: String, val address: String, val summary: String) {
        /**
         * What the geocoder gets: the address when there is one («Casa» alone finds nothing); when the first line is
         * already the street (no name: «C. del Talco, 12» / «Villaverde» / «28021 Madrid»), street and town together.
         */
        val query: String get() = when {
            address.isBlank() -> name
            name.any { it.isDigit() } -> "$name, $address"
            else -> address
        }
    }

    // «2,3 km · 13:48» in the bottom card while guiding. Text recognition reads the «·» as «·», «•», «.», «-» or
    // nothing (08/12 in the car: «No he podido leer la ruta» with «35 km · 11:02» on screen).
    private val ETA_LINE = Regex("""\d+(?:[.,]\d+)?\s*(?:km|m|mi)\s*[·•.\-–—|]?\s*\d{1,2}[:.]\d{2}""", RegexOption.IGNORE_CASE)
    // «4 min · 2,3 km» / «1 h 20 min · 120 km» / «28 min · 35 km» in the destination card, with any separator.
    private val SUMMARY_LINE = Regex("""\d+\s*(?:h|min)\b.*?\d+(?:[.,]\d+)?\s*(?:km|m|mi)\b""", RegexOption.IGNORE_CASE)
    // Lines of the card that are not the address: parking («P Fácil ›»), arrows and the close «X».
    // 08/12 the «P» icon was dropped and «Fácil» ended up in the address: the parking difficulty words alone are out too.
    private val NOT_ADDRESS = Regex(
        """^(?:p\s+\S+\s*[›>]?|[›>x×]+|(?:p\s+)?(?:fácil|facil|media|medio|moderad[oa]|difícil|dificil|limitad[oa]|easy|medium|""" +
            """moderate|limited|difficult|hard|leicht|mittel|schwierig|begrenzt|facile|difficile|limitat[oa]|médio)\s*[›>]?)$""",
        RegexOption.IGNORE_CASE,
    )
    private val ADD_STOP = Regex(
        "añadir parada|add stop|stopp hinzufügen|zwischenstopp|aggiungi tappa|aggiungi fermata|adicionar paragem|adicionar parada|ajouter un arrêt",
        RegexOption.IGNORE_CASE,
    )

    fun findEtaLine(lines: List<OcrLine>): OcrLine? = lines.firstOrNull { ETA_LINE.containsMatchIn(it.text) }

    /** Pure: the destination card (name + address lines above «4 min · 2,3 km» and «Añadir parada»). */
    fun parseDestinationCard(lines: List<OcrLine>): DestinationCard? {
        val summary = lines.firstOrNull { SUMMARY_LINE.containsMatchIn(it.text) && !ETA_LINE.containsMatchIn(it.text) } ?: return null
        val addStop = lines.firstOrNull { ADD_STOP.containsMatchIn(it.text) }
        val unit = summary.height.coerceAtLeast(8)
        val anchorLeft = minOf(summary.left, addStop?.left ?: summary.left)
        val anchorRight = maxOf(summary.right, addStop?.right ?: summary.right)
        val anchorWidth = (anchorRight - anchorLeft).coerceAtLeast(unit * 4)
        val minLeft = anchorLeft - anchorWidth
        val maxRight = anchorRight + unit * 3
        val above = lines
            .filter { it !== summary && it !== addStop }
            .filter { it.bottom <= summary.top + unit / 2 && it.top >= summary.top - unit * 10 }
            .filter { it.left >= minLeft && it.right <= maxRight }
            .filter { it.text.trim().length > 1 && !NOT_ADDRESS.matches(it.text.trim()) }
            .sortedBy { it.top }
        if (above.isEmpty()) return null
        return DestinationCard(
            name = above.first().text.trim(),
            address = above.drop(1).joinToString(", ") { it.text.trim() },
            summary = summary.text.trim(),
        )
    }

    /**
     * Pure: centres of the icon buttons in the row under the ETA line, left to right. [luma] is a
     * band of the picture (row-major, [w] x [h]) whose top-left is ([x0], [y0]) in the bitmap.
     */
    fun iconCenters(luma: IntArray, w: Int, h: Int, x0: Int, y0: Int, unit: Int): List<Pt> {
        if (w <= 0 || h <= 0) return emptyList()
        val sorted = luma.copyOf().also { it.sort() }
        val bg = sorted[sorted.size / 2]
        val colDark = IntArray(w)
        val colYSum = LongArray(w)
        for (y in 0 until h) for (x in 0 until w) {
            if (abs(luma[y * w + x] - bg) > 70) {
                colDark[x]++
                colYSum[x] += y.toLong()
            }
        }
        val out = ArrayList<Pt>()
        val maxGap = (unit * 0.35).toInt().coerceAtLeast(2)
        var x = 0
        while (x < w) {
            if (colDark[x] < 2) { x++; continue }
            var end = x
            var gap = 0
            var y = x
            while (y < w && gap <= maxGap) {
                if (colDark[y] >= 2) { end = y; gap = 0 } else gap++
                y++
            }
            val width = end - x + 1
            if (width >= unit * 0.3 && width <= unit * 2.5) {
                var n = 0L
                var ys = 0L
                for (c in x..end) { n += colDark[c]; ys += colYSum[c] }
                out.add(Pt(x0 + (x + end) / 2f, y0 + (if (n > 0) ys.toFloat() / n else h / 2f)))
            }
            x = end + 1
        }
        return out
    }

    /** Pure: the 4th icon (route overview) when the four are evenly spaced, else null. */
    fun routeOverviewButton(icons: List<Pt>, etaLeft: Int, unit: Int): Pt? {
        val row = icons.filter { it.x >= etaLeft - unit }
        if (row.size < 4) return null
        val d = listOf(row[1].x - row[0].x, row[2].x - row[1].x, row[3].x - row[2].x)
        val mean = d.average().toFloat()
        if (mean <= 0f || d.any { abs(it - mean) > mean * 0.35f }) return null
        return row[3]
    }

    // ── Runtime (lab only) ─────────────────────────────────────────────────────────────────

    /** What the reader needs from the projection screen. */
    class Callbacks(
        val projectionView: () -> View?,
        val container: View,
        val tap: (Float, Float) -> Unit,
        val back: () -> Unit,
        val onDestination: (DestinationCard) -> Unit,
        val onFail: (String) -> Unit,
    )

    interface Reader {
        fun run()
    }

    private const val SESSION_CLASS = "com.headqlink.unit.extended.MapsOcrSession"

    /**
     * The text-recognition part (ML Kit, ~40 MB) only ships in the lab build (src/lab); every other
     * build gets null and shows no button.
     */
    fun createReader(callbacks: Callbacks): Reader? = runCatching {
        Class.forName(SESSION_CLASS).getDeclaredConstructor(Callbacks::class.java).newInstance(callbacks) as Reader
    }.getOrNull()
}
