package com.headqlink.unit.look

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import androidx.core.content.res.ResourcesCompat
import com.andrerinas.openheadunit.R
import com.headqlink.unit.extended.PanelLook

/**
 * The typefaces a Qonecta theme can use. All are bundled (SIL Open Font License, texts in
 * assets/licenses/fonts) because the car has no Google Play fonts service.
 *
 * - system: the car's own sans (the original look).
 * - road: Barlow Semi Condensed, drawn after highway signs and number plates; fits more words in a
 *   header without shrinking them.
 * - legible: Atkinson Hyperlegible, made by the Braille Institute so letters can't be confused at a
 *   glance (I/l/1, O/0).
 * - sport: Chakra Petch, squared corners like a race dashboard.
 * - tech: Rajdhani, narrow and technical.
 *
 * Letters missing from a font (Chinese, for instance) fall back to the system font on their own.
 */
object QFonts {

    data class Font(val id: String, val labelRes: Int, val regularRes: Int, val boldRes: Int)

    val ALL: List<Font> = listOf(
        Font("system", R.string.ql_font_system, 0, 0),
        Font("road", R.string.ql_font_road, R.font.q_road_regular, R.font.q_road_bold),
        Font("legible", R.string.ql_font_legible, R.font.q_legible_regular, R.font.q_legible_bold),
        Font("sport", R.string.ql_font_sport, R.font.q_sport_regular, R.font.q_sport_bold),
        Font("tech", R.string.ql_font_tech, R.font.q_tech_regular, R.font.q_tech_bold),
    )

    private val cache = HashMap<Int, Typeface?>()

    @Volatile private var appContext: Context? = null

    /** Called once from App.onCreate so panels can ask for the theme font without a Context. */
    fun init(context: Context) {
        appContext = context.applicationContext
        PanelLook.ensureLoaded(context)
        HomeLook.ensureLoaded(context)
    }

    fun byId(id: String): Font = ALL.firstOrNull { it.id == id } ?: ALL[0]

    fun isCustom(fontId: String): Boolean = fontId != "system" && byId(fontId).regularRes != 0

    /** The home screen's lettering ([HomeLook]); the Extended panel has its own ([PanelLook]). */
    fun homeFontId(context: Context): String {
        HomeLook.ensureLoaded(context)
        return HomeLook.fontId
    }

    fun panelFontId(context: Context): String {
        PanelLook.ensureLoaded(context)
        return PanelLook.fontId
    }

    /**
     * The typeface of font [fontId] for text that was [bold] (or semi-bold) in the original design.
     * Null for the system font: callers then keep what they had.
     */
    fun typeface(context: Context, fontId: String, bold: Boolean): Typeface? {
        val f = byId(fontId)
        val res = if (bold) f.boldRes else f.regularRes
        if (res == 0) return null
        return synchronized(cache) {
            cache.getOrPut(res) { runCatching { ResourcesCompat.getFont(context.applicationContext, res) }.getOrNull() }
        }
    }

    /** Preview typeface for a font in the picker, whatever the current theme is. */
    fun preview(context: Context, font: Font): Typeface =
        if (font.regularRes == 0) Typeface.create("sans-serif-medium", Typeface.NORMAL)
        else synchronized(cache) {
            cache.getOrPut(font.boldRes) { runCatching { ResourcesCompat.getFont(context.applicationContext, font.boldRes) }.getOrNull() }
        } ?: Typeface.DEFAULT_BOLD

    /** Whether [tf] reads as bold or semi-bold (the medium "sans-serif-medium" counts as regular). */
    fun isBoldish(tf: Typeface?): Boolean {
        if (tf == null) return false
        if (tf.isBold) return true
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && tf.weight >= 600
    }

    /**
     * For the Extended panels, which build their own Typeface by family name: returns the panel's
     * chosen lettering ([PanelLook.fontId], never the home screen's), otherwise the requested
     * system family.
     */
    fun create(family: String?, style: Int): Typeface {
        val ctx = appContext ?: return Typeface.create(family, style)
        val bold = style and Typeface.BOLD != 0 || family?.contains("bold") == true || family?.contains("black") == true
        val themed = typeface(ctx, panelFontId(ctx), bold)
        return themed ?: Typeface.create(family, style)
    }
}
