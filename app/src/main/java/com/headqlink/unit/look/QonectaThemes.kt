package com.headqlink.unit.look

import android.content.Context
import com.andrerinas.openheadunit.R
import com.headqlink.unit.extended.PanelLook

/**
 * Whole themes: typeface, accent, corners, size and (per screen) icons or card borders picked
 * together so they look right side by side. Every option can still be changed one by one
 * afterwards (the theme then shows as "Custom").
 *
 * The same catalogue serves the home screen ([applyToHome], stored in [HomeLook]) and the
 * Extended panel ([applyToPanel], stored in [PanelLook]), but each keeps its own choice: picking a
 * theme in one never changes the other.
 *
 * Each one answers a real situation in the car rather than a fashion:
 * - Qonecta: the original look, untouched.
 * - Sober: no colour at all — neutral greys, near-white accent, small corners and line icons, so
 *   only the states (connected, charging, a warning) carry colour.
 * - Cabin: highway-sign lettering and the C10's cyan, sharper corners, line icons.
 * - Big & clear: the most legible typeface and everything a size larger, for reading at a glance.
 * - Amber night: amber light keeps the eyes used to the dark (as in aircraft and classic
 *   dashboards); in the panel, on pure black with no borders so nothing glows.
 * - Sport: squared race-dash lettering, red accent; lit borders in the panel.
 * - Minimal: narrow lettering, text instead of icons on the home screen, no borders in the panel.
 */
object QonectaThemes {

    data class Theme(
        val id: String,
        val labelRes: Int,
        val descRes: Int,
        val fontId: String,
        val accentPresetId: String,
        val cornerStyle: Int,
        /** Panel only. */
        val borderStyle: Int,
        /** Panel only. */
        val oledBlack: Boolean,
        val uiScalePct: Int,
        /** Home screen only. */
        val iconStyle: Int,
        /** Home screen only: neutral grey surfaces instead of the tinted navy ones. */
        val neutralHome: Boolean = false,
    )

    val ALL: List<Theme> = listOf(
        Theme("qonecta", R.string.ql_theme_qonecta, R.string.ql_theme_qonecta_desc, "system", "electrico",
            PanelLook.CORNER_ROUNDED, PanelLook.BORDER_STANDARD, false, 100, PanelLook.ICONS_EMOJI),
        Theme("sobrio", R.string.ql_theme_sobrio, R.string.ql_theme_sobrio_desc, "system", "graphite",
            PanelLook.CORNER_SPORT, PanelLook.BORDER_STANDARD, true, 100, PanelLook.ICONS_LINE, neutralHome = true),
        Theme("cabin", R.string.ql_theme_cabin, R.string.ql_theme_cabin_desc, "road", "c10_cyan",
            PanelLook.CORNER_SPORT, PanelLook.BORDER_STANDARD, false, 100, PanelLook.ICONS_LINE),
        Theme("legible", R.string.ql_theme_legible, R.string.ql_theme_legible_desc, "legible", "electrico",
            PanelLook.CORNER_ROUNDED, PanelLook.BORDER_STANDARD, false, 115, PanelLook.ICONS_LINE),
        Theme("night", R.string.ql_theme_night, R.string.ql_theme_night_desc, "road", "amber_gt",
            PanelLook.CORNER_ROUNDED, PanelLook.BORDER_NONE, true, 100, PanelLook.ICONS_LINE),
        Theme("sport", R.string.ql_theme_sport, R.string.ql_theme_sport_desc, "sport", "sport_red",
            PanelLook.CORNER_SPORT, PanelLook.BORDER_NEON, false, 100, PanelLook.ICONS_LINE),
        Theme("minimal", R.string.ql_theme_minimal, R.string.ql_theme_minimal_desc, "tech", "leap_green",
            PanelLook.CORNER_CAPSULE, PanelLook.BORDER_NONE, false, 100, PanelLook.ICONS_TEXT),
    )

    // Se conserva el identificador de las portadas ya configuradas.
    const val COMPANION = "companion"
    private val interfaceTheme = Theme(COMPANION, R.string.ql_theme_companion, R.string.ql_theme_companion_desc,
        "system", "mint", PanelLook.CORNER_ROUNDED, PanelLook.BORDER_STANDARD, false, 100, PanelLook.ICONS_LINE)
    const val BRISA = "brisa"
    private val brisaTheme = Theme(BRISA, R.string.ql_theme_brisa, R.string.ql_theme_brisa_desc,
        "system", "electrico", PanelLook.CORNER_ROUNDED, PanelLook.BORDER_NONE, false, 100, PanelLook.ICONS_LINE)
    val HOME = ALL + interfaceTheme + brisaTheme
    val PANEL = ALL + interfaceTheme + brisaTheme

    fun byId(id: String): Theme? = HOME.firstOrNull { it.id == id }

    // ------------------------------------------------------------------ home screen

    fun applyToHome(context: Context, theme: Theme) {
        HomeLook.ensureLoaded(context)
        HomeLook.selectPreset(context, theme.accentPresetId)
        HomeLook.setFontId(context, theme.fontId)
        HomeLook.setCornerStyle(context, theme.cornerStyle)
        HomeLook.setUiScalePct(context, theme.uiScalePct)
        HomeLook.setIconStyle(context, theme.iconStyle)
        HomeLook.setNeutral(context, theme.neutralHome)
        HomeLook.setThemeId(context, theme.id)
    }

    /** After changing a single home option: the home screen no longer matches a whole theme. */
    fun markHomeCustom(context: Context) {
        HomeLook.ensureLoaded(context)
        val t = byId(HomeLook.themeId) ?: return
        val stillSame = HomeLook.fontId == t.fontId && HomeLook.presetId == t.accentPresetId &&
            HomeLook.cornerStyle == t.cornerStyle && HomeLook.uiScalePct == t.uiScalePct &&
            HomeLook.iconStyle == t.iconStyle && HomeLook.neutral == t.neutralHome
        if (!stillSame) HomeLook.setThemeId(context, "custom")
    }

    fun homeLabelRes(context: Context): Int {
        HomeLook.ensureLoaded(context)
        return byId(HomeLook.themeId)?.labelRes ?: R.string.ql_theme_custom
    }

    // ------------------------------------------------------------------ Extended panel

    fun applyToPanel(context: Context, theme: Theme) {
        PanelLook.ensureLoaded(context)
        PanelLook.selectPreset(context, theme.accentPresetId)
        PanelLook.setFontId(context, theme.fontId)
        PanelLook.setCornerStyle(context, theme.cornerStyle)
        PanelLook.setBorderStyle(context, theme.borderStyle)
        PanelLook.setOledBlack(context, theme.oledBlack)
        PanelLook.setPanelColor(context, 0)
        PanelLook.setUiScalePct(context, theme.uiScalePct)
        PanelLook.setThemeId(context, theme.id)
    }

    /** After changing a single panel option: the panel no longer matches a whole theme. */
    fun markPanelCustom(context: Context) {
        PanelLook.ensureLoaded(context)
        val t = byId(PanelLook.themeId) ?: return
        val stillSame = PanelLook.fontId == t.fontId && PanelLook.presetId == t.accentPresetId &&
            PanelLook.customHue < 0f && PanelLook.cornerStyle == t.cornerStyle &&
            PanelLook.borderStyle == t.borderStyle && PanelLook.oledBlack == t.oledBlack &&
            PanelLook.panelColor == 0 && PanelLook.uiScalePct == t.uiScalePct
        if (!stillSame) PanelLook.setThemeId(context, "custom")
    }
}
