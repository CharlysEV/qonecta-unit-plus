package com.headqlink.unit.extended

import com.headqlink.unit.extended.MapsCardReader.OcrLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Coordinates taken from the driver's screenshots of Google Maps on the C10 (07/12). */
class MapsCardReaderTest {

    private val destinationCard = listOf(
        OcrLine("Dirígete hacia el suro...", 895, 60, 1260, 100),
        OcrLine("Casa", 355, 160, 447, 200),
        OcrLine("Av. del Fresno, 27", 355, 207, 602, 243),
        OcrLine("28890 Loeches", 355, 249, 573, 285),
        OcrLine("Madrid", 355, 291, 455, 327),
        OcrLine("4 min · 2,3 km", 467, 374, 660, 410),
        OcrLine("Añadir parada", 487, 454, 697, 490),
        OcrLine("Arroyo del Quemado", 1035, 200, 1200, 230),
        OcrLine("Coche virtual: la pantalla", 782, 540, 1282, 590),
    )

    @Test
    fun readsNameAndAddressOfTheDestinationCard() {
        val card = MapsCardReader.parseDestinationCard(destinationCard)
        assertNotNull(card)
        assertEquals("Casa", card!!.name)
        assertEquals("Av. del Fresno, 27, 28890 Loeches, Madrid", card.address)
        assertEquals("Av. del Fresno, 27, 28890 Loeches, Madrid", card.query)
        assertEquals("4 min · 2,3 km", card.summary)
    }

    @Test
    fun guidanceScreenIsNotADestinationCardButHasTheEtaLine() {
        val guidance = listOf(
            OcrLine("Dirígete hacia el", 452, 55, 712, 95),
            OcrLine("suroeste", 452, 100, 592, 138),
            OcrLine("Después", 350, 172, 470, 206),
            OcrLine("4 min", 361, 702, 462, 744),
            OcrLine("2,3 km · 13:48", 361, 752, 550, 788),
            OcrLine("hacia C. Roma", 1045, 775, 1188, 805),
        )
        assertNull(MapsCardReader.parseDestinationCard(guidance))
        assertEquals("2,3 km · 13:48", MapsCardReader.findEtaLine(guidance)?.text)
    }

    @Test
    fun picksTheFourthEvenlySpacedIcon() {
        // Band of 600 x 100 px, white, with four dark icons centred at 36, 146, 260, 376 (+ x0 = 361)
        // and the zoom «−» further left, as on the screenshot.
        val w = 600
        val h = 100
        val luma = IntArray(w * h) { 250 }
        fun icon(cx: Int, cy: Int) {
            for (y in cy - 14..cy + 14) for (x in cx - 14..cx + 14) luma[y * w + x] = 60
        }
        for (cx in listOf(36, 146, 260, 376)) icon(cx, 45)
        val icons = MapsCardReader.iconCenters(luma, w, h, x0 = 361, y0 = 790, unit = 36)
        assertEquals(4, icons.size)
        val btn = MapsCardReader.routeOverviewButton(icons, etaLeft = 361, unit = 36)
        assertNotNull(btn)
        assertEquals(737f, btn!!.x, 2f)
        assertEquals(835f, btn.y, 2f)
    }

    @Test
    fun unevenIconsAreRejectedInsteadOfTappingAtRandom() {
        val icons = listOf(400f, 500f, 520f, 900f).map { MapsCardReader.Pt(it, 830f) }
        assertTrue(MapsCardReader.routeOverviewButton(icons, etaLeft = 361, unit = 36) == null)
    }
}
