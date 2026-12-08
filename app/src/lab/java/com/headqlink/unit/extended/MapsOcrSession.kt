package com.headqlink.unit.extended

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import android.view.View
import com.andrerinas.openheadunit.utils.AppLog
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.headqlink.unit.extended.MapsCardReader.DestinationCard
import com.headqlink.unit.extended.MapsCardReader.OcrLine
import com.headqlink.unit.extended.MapsCardReader.Pt
import com.headqlink.unit.extended.MapsCardReader.findEtaLine
import com.headqlink.unit.extended.MapsCardReader.iconCenters
import com.headqlink.unit.extended.MapsCardReader.parseDestinationCard
import com.headqlink.unit.extended.MapsCardReader.routeOverviewButton

/** Lab only: loaded by [MapsCardReader.createReader]. Reads the Android Auto picture with ML Kit. */
class MapsOcrSession(cb: MapsCardReader.Callbacks) : MapsCardReader.Reader {
    private val projectionView = cb.projectionView
    private val container = cb.container
    private val tap = cb.tap
    private val back = cb.back
    private val onDestination = cb.onDestination
    private val onFail = cb.onFail
    private val main = Handler(Looper.getMainLooper())
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    @Volatile private var busy = false

    override fun run() {
        if (busy) return
        busy = true
        read { lines, bmp, view ->
            parseDestinationCard(lines)?.let { card ->
                // The driver already opened the card.
                finish(card, closeCard = true)
                return@read
            }
            val eta = findEtaLine(lines)
            if (eta == null) {
                fail("no Maps guidance card on screen (${lines.size} text lines): ${lines.joinToString(" | ") { it.text }.take(400)}")
                return@read
            }
            val unit = eta.height.coerceAtLeast(10)
            val x0 = (eta.left - unit * 2).coerceAtLeast(0)
            val x1 = (eta.left + unit * 24).coerceAtMost(bmp.width)
            val y0 = (eta.bottom + unit / 5).coerceAtMost(bmp.height - 1)
            val y1 = (eta.bottom + unit * 3 + unit / 5).coerceAtMost(bmp.height)
            val bw = x1 - x0
            val bh = y1 - y0
            if (bw <= 0 || bh <= 0) { fail("guidance card at the screen edge"); return@read }
            val px = IntArray(bw * bh)
            bmp.getPixels(px, 0, bw, x0, y0, bw, bh)
            for (i in px.indices) {
                val c = px[i]
                px[i] = (((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
            }
            val icons = iconCenters(px, bw, bh, x0, y0, unit)
            val button = routeOverviewButton(icons, eta.left, unit)
            if (button == null) {
                fail("route button not found: «${eta.text}» at ${eta.left},${eta.top} h=$unit icons=${icons.map { "${it.x.toInt()},${it.y.toInt()}" }}")
                return@read
            }
            val p = toContainer(view, bmp, button.x, button.y)
            AppLog.i("[QU-MapsRead] tapping route overview at bitmap ${button.x.toInt()},${button.y.toInt()} → screen ${p.x.toInt()},${p.y.toInt()}")
            tap(p.x, p.y)
            readCardAfterTap(attempt = 1)
        }
    }

    /** The card slides in and Maps may take a moment: three looks, 1,2 s apart, before giving up. */
    private fun readCardAfterTap(attempt: Int) {
        main.postDelayed({
            read { lines2, _, _ ->
                val card = parseDestinationCard(lines2)
                when {
                    card != null -> finish(card, closeCard = true)
                    attempt < 3 -> readCardAfterTap(attempt + 1)
                    else -> fail("card not read after the tap: ${lines2.joinToString(" | ") { it.text }.take(400)}")
                }
            }
        }, 1_200L)
    }

    private fun finish(card: DestinationCard, closeCard: Boolean) {
        AppLog.i("[QU-MapsRead] destination «${card.name}» · «${card.address}» · ${card.summary}")
        if (closeCard) back()
        busy = false
        onDestination(card)
    }

    private fun fail(why: String) {
        AppLog.w("[QU-MapsRead] $why")
        busy = false
        onFail(why)
    }

    private fun read(then: (List<OcrLine>, Bitmap, View) -> Unit) {
        val view = projectionView()
        val tv = view as? TextureView
        val bmp = tv?.takeIf { it.isAvailable }?.bitmap
        if (view == null || bmp == null) {
            fail("Android Auto picture not readable (view=${view?.javaClass?.simpleName})")
            return
        }
        recognizer.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { text ->
                val lines = text.textBlocks.flatMap { b ->
                    b.lines.mapNotNull { l ->
                        val r = l.boundingBox ?: return@mapNotNull null
                        OcrLine(l.text, r.left, r.top, r.right, r.bottom)
                    }
                }
                then(lines, bmp, view)
            }
            .addOnFailureListener { fail("text recognition failed: ${it.javaClass.simpleName}") }
    }

    /** Bitmap pixel of the projection view → coordinates in [container] (where touches are read). */
    private fun toContainer(v: View, bmp: Bitmap, bx: Float, by: Float): Pt {
        val pts = floatArrayOf(bx * v.width / bmp.width, by * v.height / bmp.height)
        v.matrix.mapPoints(pts)
        var x = pts[0] + v.left
        var y = pts[1] + v.top
        var parent = v.parent as? View
        while (parent != null && parent !== container) {
            x += parent.left - parent.scrollX
            y += parent.top - parent.scrollY
            parent = parent.parent as? View
        }
        return Pt(x, y)
    }
}
