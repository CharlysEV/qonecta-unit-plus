package com.headqlink.unit.extended

import android.content.Context
import android.graphics.Color
import kotlin.math.roundToInt

/**
 * Qonecta personalisation (brought back from v0.1.6 «Personalización total»): accent colour presets
 * or a free accent, pure-black OLED background, panel colour and darkening, interface size, card
 * borders, corner style, the screensaver and the Night Panel.
 *
 * [PanelTheme.apply] builds the day/night palette and then calls [applyTo] so every panel picks the
 * choices up; [PanelScale.factor] applies the interface size.
 */
object PanelLook {

    private const val PREFS = "qonecta_look_prefs"

    data class AccentPreset(
        val id: String,
        val label: String,
        val accentNight: Int,
        val accent2Night: Int,
        val onAccentNight: Int,
        val accentBgNight: Int,
        val accentDay: Int,
        val accent2Day: Int,
    )

    val PRESETS: List<AccentPreset> = listOf(
        AccentPreset("electrico", "Eléctrico Qonecta+", 0xFF00E5C7.toInt(), 0xFF4CFF9F.toInt(), 0xFF00211C.toInt(), 0xFF0F3B38.toInt(), 0xFF00897B.toInt(), 0xFF15A05A.toInt()),
        AccentPreset("leap_green", "Verde Leapmotor C10", 0xFF10B981.toInt(), 0xFF6EE7B7.toInt(), 0xFF022C22.toInt(), 0xFF064E3B.toInt(), 0xFF059669.toInt(), 0xFF10B981.toInt()),
        AccentPreset("c10_cyan", "Cian Cockpit", 0xFF38BDF8.toInt(), 0xFF818CF8.toInt(), 0xFF082F49.toInt(), 0xFF0C4A6E.toInt(), 0xFF0284C7.toInt(), 0xFF4F46E5.toInt()),
        AccentPreset("amber_gt", "Ámbar GT", 0xFFFFB547.toInt(), 0xFFFDE047.toInt(), 0xFF291800.toInt(), 0xFF452708.toInt(), 0xFFD97706.toInt(), 0xFFF59E0B.toInt()),
        AccentPreset("sport_red", "Rojo Sport", 0xFFFF6B7A.toInt(), 0xFFFF9E7D.toInt(), 0xFF2D060B.toInt(), 0xFF4C111B.toInt(), 0xFFDC2626.toInt(), 0xFFEA580C.toInt()),
        AccentPreset("cyber_violet", "Violeta Neón", 0xFFB69CFF.toInt(), 0xFFF472B6.toInt(), 0xFF1F093D.toInt(), 0xFF34165E.toInt(), 0xFF7C3AED.toInt(), 0xFFDB2777.toInt()),
        AccentPreset("luxury_gold", "Oro Design C10", 0xFFF59E0B.toInt(), 0xFFFDE68A.toInt(), 0xFF271500.toInt(), 0xFF3E2406.toInt(), 0xFFB45309.toInt(), 0xFFD97706.toInt()),
        AccentPreset("arctic_ice", "Glaciar Ártico", 0xFF22D3EE.toInt(), 0xFFA5F3FC.toInt(), 0xFF042630.toInt(), 0xFF0B3B49.toInt(), 0xFF0E7490.toInt(), 0xFF0891B2.toInt()),
        // Sin color: casi blanco sobre grises neutros (el tema «Sobrio»); el color queda para los estados.
        AccentPreset("graphite", "Grafito", 0xFFE4E4E7.toInt(), 0xFFA1A1AA.toInt(), 0xFF111113.toInt(), 0xFF27272A.toInt(), 0xFF3F3F46.toInt(), 0xFF71717A.toInt()),
        AccentPreset("mint", "Menta", 0xFF56E0CB.toInt(), 0xFF62E7AC.toInt(), 0xFF042823.toInt(), 0xFF153735.toInt(), 0xFF00786B.toInt(), 0xFF007745.toInt()),
    )

    /** The 16 panel colours of v0.1.6 (CarTheme.PANEL_COLORS). */
    val PANEL_COLORS: IntArray = intArrayOf(
        0xFF000000.toInt(), 0xFF1E1E20.toInt(), 0xFF2E3238.toInt(), 0xFF5F6368.toInt(),
        0xFFBDC1C6.toInt(), 0xFFF1F3F4.toInt(), 0xFF0D2B4E.toInt(), 0xFF1967D2.toInt(),
        0xFF00695C.toInt(), 0xFF137333.toInt(), 0xFF4E5B31.toInt(), 0xFFF9AB00.toInt(),
        0xFFE8710A.toInt(), 0xFFC5221F.toInt(), 0xFF6D1B2B.toInt(), 0xFF6A1B9A.toInt(),
    )

    /** Official C10 paints for the car drawings (hex used by the 3D model). */
    data class Paint(val id: String, val label: String, val swatch: Int, val hex3d: String)

    val PAINTS: List<Paint> = listOf(
        Paint("glacier_green", "Verde Glaciar", 0xFF5D7A6E.toInt(), "#123c29"),
        Paint("pearl_white", "Blanco Perla", 0xFFDDE3E6.toInt(), "#e6e8e6"),
        Paint("canopy_grey", "Gris Canopy", 0xFF79838C.toInt(), "#34393f"),
        Paint("tundra_grey", "Gris Tierra", 0xFF8C8A82.toInt(), "#8c8a82"),
        Paint("carbon_black", "Negro Carbón", 0xFF2B3138.toInt(), "#121316"),
        // The 3D model's lights turn carbon grey: a black car needs a true black.
        Paint("deep_black", "Negro", 0xFF000000.toInt(), "#010102"),
    )

    /** Accent name in the app language (the [AccentPreset.label] is the Spanish original). */
    fun presetLabel(ctx: Context, p: AccentPreset): String = when (p.id) {
        "electrico" -> ctx.getString(com.andrerinas.openheadunit.R.string.qx_acc_electrico)
        "leap_green" -> ctx.getString(com.andrerinas.openheadunit.R.string.qx_acc_leap_green)
        "c10_cyan" -> ctx.getString(com.andrerinas.openheadunit.R.string.qx_acc_c10_cyan)
        "amber_gt" -> ctx.getString(com.andrerinas.openheadunit.R.string.qx_acc_amber_gt)
        "sport_red" -> ctx.getString(com.andrerinas.openheadunit.R.string.qx_acc_sport_red)
        "cyber_violet" -> ctx.getString(com.andrerinas.openheadunit.R.string.qx_acc_cyber_violet)
        "luxury_gold" -> ctx.getString(com.andrerinas.openheadunit.R.string.qx_acc_luxury_gold)
        "arctic_ice" -> ctx.getString(com.andrerinas.openheadunit.R.string.qx_acc_arctic_ice)
        "graphite" -> ctx.getString(com.andrerinas.openheadunit.R.string.qx_acc_graphite)
        else -> p.label
    }

    /** C10 paint name in the app language. */
    fun paintLabel(ctx: Context, p: Paint): String = when (p.id) {
        "glacier_green" -> ctx.getString(com.andrerinas.openheadunit.R.string.qx_paint_glacier_green)
        "pearl_white" -> ctx.getString(com.andrerinas.openheadunit.R.string.qx_paint_pearl_white)
        "canopy_grey" -> ctx.getString(com.andrerinas.openheadunit.R.string.qx_paint_canopy_grey)
        "tundra_grey" -> ctx.getString(com.andrerinas.openheadunit.R.string.qx_paint_tundra_grey)
        "carbon_black" -> ctx.getString(com.andrerinas.openheadunit.R.string.qx_paint_carbon_black)
        "deep_black" -> ctx.getString(com.andrerinas.openheadunit.R.string.qx_paint_deep_black)
        else -> p.label
    }

    const val BORDER_STANDARD = 0
    const val BORDER_NEON = 1
    const val BORDER_NONE = 2

    const val CORNER_ROUNDED = 0
    const val CORNER_SPORT = 1
    const val CORNER_CAPSULE = 2

    /** Home-screen header icon styles (HomeLook.iconStyle); the constants live here with the other catalogues. */
    const val ICONS_EMOJI = 0
    const val ICONS_LINE = 1
    const val ICONS_TEXT = 2

    const val AMBIENT_AQUARIUM = 0
    const val AMBIENT_CLOCK = 1
    const val AMBIENT_NEBULA = 2

    val UI_SCALES = intArrayOf(92, 100, 110, 120)

    @Volatile private var loaded = false
    @Volatile var presetId: String = "electrico"; private set
    /** -1 = use the preset; 0..360 = free accent hue. */
    @Volatile var customHue: Float = -1f; private set
    @Volatile var oledBlack: Boolean = false; private set
    /** 0 = theme background; otherwise a fixed panel colour. */
    @Volatile var panelColor: Int = 0; private set
    @Volatile var darkenPct: Int = 0; private set
    @Volatile var uiScalePct: Int = 100; private set
    @Volatile var borderStyle: Int = BORDER_STANDARD; private set
    @Volatile var cornerStyle: Int = CORNER_ROUNDED; private set
    @Volatile var ambientMode: Int = AMBIENT_AQUARIUM; private set
    /** The panels' typeface (the home screen keeps its own in HomeLook): see [com.headqlink.unit.look.QFonts]. */
    @Volatile var fontId: String = "system"; private set
    /** Last whole theme picked for the panel ("qonecta" = original look, "custom" after changing a single option). */
    @Volatile var themeId: String = "qonecta"; private set
    /** Night Panel: the panel goes dark except the speed and anything that needs attention. */
    @Volatile var nightPanelOn: Boolean = false; private set
    @Volatile var nightPanelAuto: Boolean = false; private set

    /** Live colours, valid after [applyTo]. */
    @Volatile var accent2: Int = 0xFF4CFF9F.toInt(); private set
    @Volatile var onAccent: Int = 0xFF00211C.toInt(); private set
    @Volatile var accentBg: Int = 0xFF0F3B38.toInt(); private set

    val preset: AccentPreset get() = PRESETS.firstOrNull { it.id == presetId } ?: PRESETS[0]

    /** True when the user changed the accent away from the original turquoise. */
    val customAccentActive: Boolean get() = brisa || customHue >= 0f || presetId != PRESETS[0].id

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val p = prefs(context)
            presetId = p.getString("preset", "electrico") ?: "electrico"
            customHue = p.getFloat("custom_hue", -1f)
            oledBlack = p.getBoolean("oled", false)
            panelColor = p.getInt("panel_color", 0)
            darkenPct = p.getInt("darken_pct", 0).coerceIn(0, 80)
            uiScalePct = p.getInt("ui_scale_pct", 100).coerceIn(85, 130)
            borderStyle = p.getInt("border_style", 0).coerceIn(0, 2)
            cornerStyle = p.getInt("corner_style", 0).coerceIn(0, 2)
            ambientMode = p.getInt("ambient_mode", 0).coerceIn(0, 2)
            fontId = p.getString("font_id", "system") ?: "system"
            themeId = p.getString("theme_id", "qonecta") ?: "qonecta"
            // The Night Panel itself is not remembered: every drive starts with the normal panel.
            nightPanelOn = false
            nightPanelAuto = p.getBoolean("night_panel_auto", false)
            loaded = true
        }
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun save(context: Context, block: android.content.SharedPreferences.Editor.() -> Unit) {
        ensureLoaded(context)
        prefs(context).edit().apply(block).apply()
        revision++
    }

    fun selectPreset(context: Context, id: String) {
        save(context) { putString("preset", id); putFloat("custom_hue", -1f) }
        presetId = id
        customHue = -1f
    }

    fun setCustomHue(context: Context, hue: Float) {
        val h = ((hue % 360f) + 360f) % 360f
        save(context) { putFloat("custom_hue", h) }
        customHue = h
    }

    fun setOledBlack(context: Context, on: Boolean) {
        save(context) { putBoolean("oled", on) }
        oledBlack = on
    }

    fun setPanelColor(context: Context, color: Int) {
        save(context) { putInt("panel_color", color) }
        panelColor = color
    }

    fun setDarkenPct(context: Context, pct: Int) {
        val v = pct.coerceIn(0, 80)
        save(context) { putInt("darken_pct", v) }
        darkenPct = v
    }

    fun setUiScalePct(context: Context, pct: Int) {
        val v = pct.coerceIn(85, 130)
        save(context) { putInt("ui_scale_pct", v) }
        uiScalePct = v
    }

    fun setBorderStyle(context: Context, style: Int) {
        save(context) { putInt("border_style", style.coerceIn(0, 2)) }
        borderStyle = style.coerceIn(0, 2)
    }

    fun setCornerStyle(context: Context, style: Int) {
        save(context) { putInt("corner_style", style.coerceIn(0, 2)) }
        cornerStyle = style.coerceIn(0, 2)
    }

    fun setAmbientMode(context: Context, mode: Int) {
        save(context) { putInt("ambient_mode", mode.coerceIn(0, 2)) }
        ambientMode = mode.coerceIn(0, 2)
    }

    fun setFontId(context: Context, id: String) {
        save(context) { putString("font_id", id) }
        fontId = id
    }

    fun setThemeId(context: Context, id: String) {
        save(context) { putString("theme_id", id) }
        themeId = id
    }

    /** Bumped on every look change so screens that are already open can re-apply it. */
    @Volatile var revision: Int = 0; private set

    fun touch() { revision++ }

    fun setNightPanel(context: Context, on: Boolean) {
        ensureLoaded(context)
        nightPanelOn = on
    }

    fun setNightPanelAuto(context: Context, on: Boolean) {
        save(context) { putBoolean("night_panel_auto", on) }
        nightPanelAuto = on
    }

    fun resetAll(context: Context) {
        prefs(context).edit().clear().apply()
        loaded = false
        ensureLoaded(context)
    }

    /** Size multiplier for the whole interface (fonts, cards and icons). */
    val uiScale: Float get() = uiScalePct / 100f

    /** Corner radius for the chosen style: rounded (as designed), sport (sharp) or capsule (very round). */
    val brisa: Boolean get() = themeId == com.headqlink.unit.look.QonectaThemes.BRISA
    val interfaceStyle: Boolean get() = brisa || themeId == com.headqlink.unit.look.QonectaThemes.COMPANION

    fun corner(radius: Float): Float = if (brisa) radius * 1.15f else if (interfaceStyle) radius * .70f else when (cornerStyle) {
        CORNER_SPORT -> radius * 0.45f
        CORNER_CAPSULE -> radius * 1.7f
        else -> radius
    }

    fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)

    fun blend(c1: Int, c2: Int, ratio: Float): Int {
        val k = ratio.coerceIn(0f, 1f)
        val r = (Color.red(c1) * (1f - k) + Color.red(c2) * k).roundToInt()
        val g = (Color.green(c1) * (1f - k) + Color.green(c2) * k).roundToInt()
        val b = (Color.blue(c1) * (1f - k) + Color.blue(c2) * k).roundToInt()
        return Color.rgb(r, g, b)
    }

    fun dim(color: Int, pct: Int): Int {
        val k = 1f - pct.coerceIn(0, 100) / 100f
        return Color.rgb((Color.red(color) * k).roundToInt(), (Color.green(color) * k).roundToInt(), (Color.blue(color) * k).roundToInt())
    }

    fun isDark(color: Int): Boolean {
        val lum = 0.2126 * Color.red(color) / 255.0 + 0.7152 * Color.green(color) / 255.0 + 0.0722 * Color.blue(color) / 255.0
        return lum < 0.52
    }

    /** Colour from the panel hue and lightness sliders. */
    fun fromHue(hue: Float, light: Float): Int {
        val l = light.coerceIn(0f, 1f)
        val s = if (l <= 0.75f) 0.78f else 0.78f * (1f - (l - 0.75f) / 0.25f)
        val v = if (l <= 0.75f) 0.12f + (l / 0.75f) * 0.88f else 1f
        return Color.HSVToColor(floatArrayOf(((hue % 360f) + 360f) % 360f, s, v))
    }

    /** Applies the personalisation on top of the day/night palette that [PanelTheme.apply] has just set. */
    fun applyTo(isNight: Boolean) {
        // Accent
        val p = preset
        val accent: Int
        if (brisa) {
            accent = BrisaPanel.blue(isNight)
            accent2 = accent
            onAccent = if (isNight) 0xFF081829.toInt() else 0xFFFFFFFF.toInt()
            accentBg = if (isNight) 0xFF193A5B.toInt() else 0xFFDCEBFF.toInt()
        } else if (customHue >= 0f) {
            accent = Color.HSVToColor(floatArrayOf(customHue, if (isNight) 0.82f else 0.88f, if (isNight) 0.96f else 0.78f))
            accent2 = Color.HSVToColor(floatArrayOf((customHue + 32f) % 360f, if (isNight) 0.72f else 0.82f, if (isNight) 1f else 0.86f))
            onAccent = if (isDark(accent)) 0xFFFFFFFF.toInt() else 0xFF06181E.toInt()
            accentBg = Color.HSVToColor(floatArrayOf(customHue, if (isNight) 0.70f else 0.25f, if (isNight) 0.26f else 0.94f))
        } else {
            accent = if (isNight) p.accentNight else p.accentDay
            accent2 = if (isNight) p.accent2Night else p.accent2Day
            onAccent = if (isNight) p.onAccentNight else 0xFFFFFFFF.toInt()
            accentBg = if (isNight) p.accentBgNight else 0xFFD4F1EC.toInt()
        }
        if (customAccentActive) {
            PanelFormat.ACCENT = accent
            PanelFormat.TAB_ACTIVE_BG = if (isNight) accent2 else accent
            PanelFormat.TAB_ACTIVE_TEXT = if (isNight) (if (isDark(accent2)) 0xFFFFFFFF.toInt() else onAccent) else 0xFFFFFFFF.toInt()
        }

        if (brisa) BrisaPanel.applyPalette(isNight) else if (interfaceStyle) InterfaceStyle.applyPalette(isNight)

        // Background: pure-black OLED, a fixed panel colour, darkening
        if (isNight && oledBlack && panelColor == 0) {
            PanelFormat.BG = 0xFF000000.toInt()
            PanelFormat.RAIL_BG = 0xFF000000.toInt()
            PanelFormat.SURFACE = 0xFF05080C.toInt()
            PanelFormat.SURFACE_HI = 0xFF0B1017.toInt()
            PanelFormat.SURFACE_TOP = 0xFF111823.toInt()
            PanelFormat.OUTLINE = 0xFF1D2938.toInt()
        }
        if (panelColor != 0) {
            val base = panelColor
            PanelFormat.BG = base
            PanelFormat.SURFACE = blend(base, if (isNight) 0xFF141D28.toInt() else 0xFFFFFFFF.toInt(), 0.35f)
            PanelFormat.SURFACE_HI = blend(base, if (isNight) 0xFF1E2A38.toInt() else 0xFFF8FAFC.toInt(), 0.48f)
            PanelFormat.SURFACE_TOP = blend(base, if (isNight) 0xFF263545.toInt() else 0xFFE2E8F0.toInt(), 0.58f)
        }
        if (darkenPct > 0) {
            PanelFormat.BG = dim(PanelFormat.BG, darkenPct)
            PanelFormat.SURFACE = dim(PanelFormat.SURFACE, darkenPct / 2)
            PanelFormat.SURFACE_HI = dim(PanelFormat.SURFACE_HI, darkenPct / 2)
            PanelFormat.SURFACE_TOP = dim(PanelFormat.SURFACE_TOP, darkenPct / 2)
        }

        // Card borders
        when (borderStyle) {
            BORDER_NEON -> {
                PanelFormat.OUTLINE = withAlpha(PanelFormat.ACCENT, if (isNight) 190 else 160)
                PanelFormat.EDGE = PanelFormat.ACCENT
            }
            BORDER_NONE -> {
                PanelFormat.OUTLINE = withAlpha(PanelFormat.OUTLINE, 45)
                PanelFormat.EDGE = withAlpha(PanelFormat.EDGE, 70)
            }
        }
    }

    /** Accent for the side rail's selected pill when the user picked a colour theme (null = original look). */
    fun railAccentOrNull(): Int? = if (customAccentActive) PanelFormat.ACCENT else null
}
