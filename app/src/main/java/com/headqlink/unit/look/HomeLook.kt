package com.headqlink.unit.look

import android.content.Context
import com.headqlink.unit.extended.PanelLook

/**
 * The home screen's own look: lettering, accent, corners, size, icon style and the whole theme
 * picked last. It lives in its own preferences, apart from [PanelLook]: the Extended panel has its
 * own personalisation, and neither may change the other.
 *
 * Only the catalogues (accent presets, corner and icon constants) are shared with [PanelLook],
 * never the choices.
 */
object HomeLook {

    private const val PREFS = "qonecta_home_look_prefs"

    @Volatile private var loaded = false
    @Volatile var presetId: String = PanelLook.PRESETS[0].id; private set
    @Volatile var cornerStyle: Int = PanelLook.CORNER_ROUNDED; private set
    @Volatile var uiScalePct: Int = 100; private set
    @Volatile var fontId: String = "system"; private set
    @Volatile var iconStyle: Int = PanelLook.ICONS_EMOJI; private set
    /** Neutral greys instead of the original tinted navy surfaces (the "Sober" theme). */
    @Volatile var neutral: Boolean = false; private set
    /** Last whole theme picked ("qonecta" = original look, "custom" after changing a single option). */
    @Volatile var themeId: String = "qonecta"; private set

    /** Bumped on every change so an open home screen knows it has to re-apply the look. */
    @Volatile var revision: Int = 0; private set

    val preset: PanelLook.AccentPreset get() = PanelLook.PRESETS.firstOrNull { it.id == presetId } ?: PanelLook.PRESETS[0]

    /** True when the home accent is not the original turquoise. */
    val customAccentActive: Boolean get() = presetId != PanelLook.PRESETS[0].id

    val brisa: Boolean get() = themeId == QonectaThemes.BRISA
    val companionStyle: Boolean get() = themeId == QonectaThemes.COMPANION

    val uiScale: Float get() = uiScalePct / 100f

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val p = prefs(context)
            presetId = p.getString("preset", PanelLook.PRESETS[0].id) ?: PanelLook.PRESETS[0].id
            cornerStyle = p.getInt("corner_style", PanelLook.CORNER_ROUNDED).coerceIn(0, 2)
            uiScalePct = p.getInt("ui_scale_pct", 100).coerceIn(85, 130)
            fontId = p.getString("font_id", "system") ?: "system"
            iconStyle = p.getInt("icon_style", PanelLook.ICONS_EMOJI).coerceIn(0, 2)
            neutral = p.getBoolean("neutral", false)
            themeId = p.getString("theme_id", "qonecta") ?: "qonecta"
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
        save(context) { putString("preset", id) }
        presetId = id
    }

    fun setCornerStyle(context: Context, style: Int) {
        val v = style.coerceIn(0, 2)
        save(context) { putInt("corner_style", v) }
        cornerStyle = v
    }

    fun setUiScalePct(context: Context, pct: Int) {
        val v = pct.coerceIn(85, 130)
        save(context) { putInt("ui_scale_pct", v) }
        uiScalePct = v
    }

    fun setFontId(context: Context, id: String) {
        save(context) { putString("font_id", id) }
        fontId = id
    }

    fun setIconStyle(context: Context, style: Int) {
        val v = style.coerceIn(0, 2)
        save(context) { putInt("icon_style", v) }
        iconStyle = v
    }

    fun setNeutral(context: Context, on: Boolean) {
        save(context) { putBoolean("neutral", on) }
        neutral = on
    }

    fun setThemeId(context: Context, id: String) {
        save(context) { putString("theme_id", id) }
        themeId = id
    }

    /** Corner radius for the chosen style, as [PanelLook.corner] does for the panels. */
    fun corner(radius: Float): Float = when (cornerStyle) {
        PanelLook.CORNER_SPORT -> radius * 0.45f
        PanelLook.CORNER_CAPSULE -> radius * 1.7f
        else -> radius
    }
}
