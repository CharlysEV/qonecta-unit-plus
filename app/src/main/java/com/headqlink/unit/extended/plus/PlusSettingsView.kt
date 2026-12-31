package com.headqlink.unit.extended.plus

import com.headqlink.unit.extended.InterfaceStyle

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.aap.AaP2pChannelMemory
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.utils.BluetoothHelper
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.bridgehost.CompanionBridgeHost
import com.headqlink.unit.cloud.UnitDirectCloud
import com.headqlink.unit.extended.DriverSideRailView
import com.headqlink.unit.extended.PanelFormat
import com.headqlink.unit.extended.PanelIcons
import com.headqlink.unit.extended.PanelScale
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import com.headqlink.unit.extended.PanelTheme
import com.headqlink.unit.files.CarFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt
import com.headqlink.unit.extended.PanelLook

/**
 * Pantalla de **Ajustes Qonecta Unit+** (diseño automotriz 2.5K en 2 columnas, Día y Noche):
 * - **Barra lateral**: activar/desactivar cada sección, botón 50/50 y ocultación automática en marcha.
 * - **Conexión**: estado Wi-Fi Direct 5 GHz, aviso de coexistencia, selector 1-toque de teléfono
 *   Bluetooth de auto-arranque + botones «Conectar ahora (BT → 5 GHz)» y «Reiniciar Wi-Fi Direct».
 * - **Pantalla y Coche**: Tema (Auto/Oscuro/Claro), Arranque automático en 50/50 + pestaña favorita,
 *   Extendido, LHD/RHD, Cuadro C10, color 3D y DEMO.
 * - **Servicios**: AdBlock Web, Home Assistant, IPTV M3U, Archivos del coche y ajustes técnicos AA/CarPlay.
 */
class PlusSettingsView(
    context: Context,
    private val settings: Settings,
    private val callbacks: Callbacks,
    /**
     * Non-null: only this section, without the section list or its own scrolling, to sit inside «Ajustes Qonecta»
     * (QonectaSettingsFragment), which is now the only settings screen, on the home screen and in the panel. Rows
     * that «Ajustes Qonecta» already has are left out there ([EMBEDDED_ROWS]), so nothing shows up twice.
     */
    private val embedded: Section? = null,
    /** With [embedded]: the pieces of «Ajustes Qonecta», so that every tab there looks the same. */
    private val rows: Rows? = null,
) : LinearLayout(context) {

    /** Cards, rows and colours lent by the screen this section sits in. */
    interface Rows {
        val text: Int
        val dim: Int
        val accent: Int
        val outline: Int
        val chip: Int
        val chipOn: Int
        fun card(title: String): LinearLayout
        fun divider(card: LinearLayout)
        fun switch(card: LinearLayout, title: String, subtitle: String, checked: Boolean, onChanged: (Boolean) -> Unit)
        fun action(card: LinearLayout, title: String, subtitle: String, value: String, onClick: () -> Unit)
        fun choice(card: LinearLayout, title: String, subtitle: String?, options: List<String>, selected: Int, onSelect: (Int) -> Unit)
        fun button(label: String, primary: Boolean, onClick: () -> Unit): TextView
        /** The home screen's typeface, corners and accent over what was just built. */
        fun restyle(view: View)
    }

    private val cText get() = rows?.text ?: PanelFormat.TEXT
    private val cDim get() = rows?.dim ?: PanelFormat.DIM
    private val cAccent get() = rows?.accent ?: PanelFormat.ACCENT
    private val cOutline get() = rows?.outline ?: PanelFormat.OUTLINE
    private val cChip get() = rows?.chip ?: PanelFormat.SURFACE_HI
    private val cChipOn get() = rows?.chipOn ?: PanelTheme.activeRowBg()

    /** One row of «Ajustes Qonecta», on its own until [gather] puts it in a card with its neighbours. */
    private fun row(tag: String = ROW, fill: (LinearLayout) -> Unit): LinearLayout = LinearLayout(context).apply {
        orientation = VERTICAL
        this.tag = tag
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        fill(this)
    }

    /** The rows one after another go in one card with its heading; whole cards stay as they are. */
    private fun gather(rows: Rows) {
        val all = (0 until detailCol.childCount).map { detailCol.getChildAt(it) }.filter { it.visibility != View.GONE }
        detailCol.removeAllViews()
        var card: LinearLayout? = null
        val heading = when (currentSection) {
            Section.LOOK -> "Night Panel"
            Section.CONNECTION -> context.getString(R.string.qu_conn_cloud_title)
            Section.DISPLAY_CAR -> context.getString(R.string.qu_plus_set_sec_car)
            else -> context.getString(R.string.qu_plus_set_sec_services)
        }
        for (v in all) {
            val open = card
            when {
                v.tag == ROW -> {
                    val into = open ?: rows.card(heading).also { detailCol.addView(it); card = it }
                    if (open != null) rows.divider(into)
                    into.addView(v)
                }
                v.tag == BUTTON && open != null -> open.addView(v)
                else -> { card = null; detailCol.addView(v) }
            }
        }
    }

    /** Whether the row [key] is shown: always in the panel's own layout, only [EMBEDDED_ROWS] when embedded. */
    private fun keep(key: String): Boolean {
        val only = embedded?.let { EMBEDDED_ROWS[it] } ?: return true
        return only.isEmpty() || key in only
    }

    interface Callbacks {
        fun onRailConfigChanged()
        fun onExtendedSettingsChanged()
        fun onThemeChanged()
        fun onOpenAdvancedSettings()
        fun onPickLeapCloudCertFiles(onResult: (List<Uri>) -> Unit) {}
        /** Night Panel switched on/off from Personalización. */
        fun onNightPanelChanged() {}
    }

    enum class Section { SIDEBAR, CONNECTION, DISPLAY_CAR, LOOK, SERVICES }

    private val sf = if (rows != null) resources.displayMetrics.density else PanelScale.factor(context)
    private val navButtons = LinkedHashMap<Section, LinearLayout>()
    private val navSubtitles = ArrayList<TextView>()
    private val navCol: LinearLayout
    private val navItemsBox: LinearLayout
    private val detailScroll: ScrollView
    private val detailCol: LinearLayout

    private var currentSection = Section.SIDEBAR
    private var compactMode = false
    private var viewScope: CoroutineScope? = null

    init {
        orientation = HORIZONTAL
        setBackgroundColor(PanelFormat.BG)
        setPadding(u(16), u(12), u(16), u(14))
        isClickable = true

        navCol = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(u(4), u(4), u(12), u(4))
        }
        navCol.addView(
            TextView(context).apply {
                text = context.getString(R.string.qu_plus_settings_title)
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 23f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(12) },
        )

        navItemsBox = LinearLayout(context).apply { orientation = VERTICAL }

        val secSpecs = listOf(
            Triple(Section.SIDEBAR, PanelIcons.ID_SPLIT, R.string.qu_plus_set_sec_rail to R.string.qu_plus_set_sec_rail_sub),
            Triple(Section.CONNECTION, PanelIcons.ID_AA, R.string.qu_plus_set_sec_conn to R.string.qu_plus_set_sec_conn_sub),
            Triple(Section.DISPLAY_CAR, PanelIcons.ID_CAR, R.string.qu_plus_set_sec_car to R.string.qu_plus_set_sec_car_sub),
            Triple(Section.LOOK, PanelIcons.ID_KARAOKE, R.string.qu_plus_set_sec_look to R.string.qu_plus_set_sec_look_sub),
            Triple(Section.SERVICES, PanelIcons.ID_SETTINGS, R.string.qu_plus_set_sec_services to R.string.qu_plus_set_sec_services_sub),
        )
        for ((sec, iconId, textPair) in secSpecs) {
            val row = buildCategoryRow(iconId, context.getString(textPair.first), context.getString(textPair.second)) {
                selectSection(sec)
            }
            navButtons[sec] = row
            navItemsBox.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(8) })
        }
        navCol.addView(navItemsBox, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        if (embedded == null) addView(navCol, LayoutParams(u(270), LayoutParams.MATCH_PARENT))

        detailScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        detailCol = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(u(6), u(4), u(4), u(16))
        }
        if (embedded == null) {
            detailScroll.addView(detailCol, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(detailScroll, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        } else {
            // Inside «Ajustes Qonecta»: its page scrolls, this is one block of it.
            orientation = VERTICAL
            setPadding(0, 0, 0, 0)
            background = null
            detailCol.setPadding(0, 0, 0, 0)
            addView(detailCol, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            currentSection = embedded
            renderCurrentSection()
        }

        // After a personalisation change every panel is rebuilt: come back to the same place.
        if (embedded == null) selectSection(lastSection)
        if (restoreScrollY > 0) {
            val y = restoreScrollY
            detailScroll.post { detailScroll.scrollTo(0, y) }
        }
        restoreScrollY = 0
    }

    fun setCompactMode(compact: Boolean) {
        if (embedded != null || compactMode == compact) return
        compactMode = compact
        orientation = if (compact) VERTICAL else HORIZONTAL
        val pad = if (compact) u(10) else u(16)
        setPadding(pad, u(10), pad, u(10))
        val navLp = navCol.layoutParams as LayoutParams
        if (compact) {
            navLp.width = LayoutParams.MATCH_PARENT
            navLp.height = LayoutParams.WRAP_CONTENT
            navCol.setPadding(u(2), u(2), u(2), u(8))
            navItemsBox.orientation = HORIZONTAL
            for (row in navButtons.values) {
                row.layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = u(5) }
            }
            for (sub in navSubtitles) sub.visibility = View.GONE
        } else {
            navLp.width = u(270)
            navLp.height = LayoutParams.MATCH_PARENT
            navCol.setPadding(u(4), u(4), u(12), u(4))
            navItemsBox.orientation = VERTICAL
            for (row in navButtons.values) {
                row.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(8) }
            }
            for (sub in navSubtitles) sub.visibility = View.VISIBLE
        }
        navCol.layoutParams = navLp
        val detLp = detailScroll.layoutParams as LayoutParams
        if (compact) {
            detLp.width = LayoutParams.MATCH_PARENT
            detLp.height = 0
            detLp.weight = 1f
        } else {
            detLp.width = 0
            detLp.height = LayoutParams.MATCH_PARENT
            detLp.weight = 1f
        }
        detailScroll.layoutParams = detLp
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        UnitDirectCloud.syncState(context)
        if (embedded != null && detailCol.childCount == 0) renderCurrentSection()
        val sc = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        viewScope = sc
        var first = true
        sc.launch {
            UnitDirectCloud.state.collect {
                if (first) {
                    first = false
                    return@collect
                }
                if (currentSection == Section.CONNECTION) {
                    renderCurrentSectionPreservingScroll()
                }
            }
        }
    }

    override fun onDetachedFromWindow() {
        viewScope?.cancel()
        viewScope = null
        super.onDetachedFromWindow()
    }

    fun onShown() {
        UnitDirectCloud.syncState(context)
        renderCurrentSection()
    }

    private fun renderCurrentSectionPreservingScroll() {
        val savedY = detailScroll.scrollY
        renderCurrentSection()
        detailScroll.post { detailScroll.scrollTo(0, savedY) }
    }

    private fun selectSection(sec: Section) {
        currentSection = sec
        lastSection = sec
        for ((k, row) in navButtons) {
            val active = k == sec
            row.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(16).toFloat())
                setColor(if (active) PanelTheme.activeRowBg() else PanelFormat.SURFACE)
                setStroke(u(if (active) 2 else 1).coerceAtLeast(1), if (active) PanelFormat.ACCENT else PanelFormat.OUTLINE)
            }
        }
        renderCurrentSection()
    }

    private fun renderCurrentSection() {
        detailCol.removeAllViews()
        when (currentSection) {
            Section.SIDEBAR -> buildSidebarCustomizer()
            Section.CONNECTION -> buildConnectionSection()
            Section.DISPLAY_CAR -> buildDisplayAndCarSection()
            Section.LOOK -> buildLookSection()
            Section.SERVICES -> buildServicesSection()
        }
        if (embedded != null && rows != null) {
            gather(rows)
            rows.restyle(this)
        }
    }

    // ------------------------------------------------------------------ 1. Personalizar Barra Lateral

    private fun buildSidebarCustomizer() {
        detailCol.addView(sectionHeader(context.getString(R.string.qu_plus_set_rail_header)))
        detailCol.addView(sectionSub(context.getString(R.string.qu_plus_set_rail_desc)))

        // Personalización de color de la barra lateral (fondo + resaltado de pestaña activa)
        detailCol.addView(buildRailColorPickerCard())

        val customizableTabs = listOf(
            Triple(DriverSideRailView.Tab.CAR.name, PanelIcons.ID_CAR, R.string.qu_ext_nav_car to R.string.qu_plus_set_item_car_desc),
            Triple(DriverSideRailView.Tab.RADIO.name, PanelIcons.ID_RADIO, R.string.qu_plus_nav_radio to R.string.qu_plus_set_item_radio_desc),
            Triple(DriverSideRailView.Tab.TV.name, PanelIcons.ID_TV, R.string.qu_plus_nav_tv to R.string.qu_plus_set_item_tv_desc),
            Triple(DriverSideRailView.Tab.WEB.name, PanelIcons.ID_WEB, R.string.qu_plus_nav_web to R.string.qu_plus_set_item_web_desc),
            Triple(DriverSideRailView.Tab.GAMES.name, PanelIcons.ID_GAMES, R.string.qu_plus_nav_games to R.string.qu_plus_set_item_games_desc),
            Triple(DriverSideRailView.Tab.KARAOKE.name, PanelIcons.ID_KARAOKE, R.string.qu_plus_nav_karaoke to R.string.qu_plus_set_item_karaoke_desc),
            Triple(DriverSideRailView.Tab.GUIDE.name, PanelIcons.ID_GUIDE, R.string.qu_plus_nav_guide to R.string.qu_plus_set_item_guide_desc),
            Triple(DriverSideRailView.Tab.HOME.name, PanelIcons.ID_HOME, R.string.qu_plus_nav_home to R.string.qu_plus_set_item_home_desc),
        )

        for ((tabId, iconId, textPair) in customizableTabs) {
            detailCol.addView(
                toggleCard(
                    iconId = iconId,
                    title = context.getString(textPair.first),
                    subtitle = context.getString(textPair.second),
                    checked = settings.isRailTabVisible(tabId),
                ) { next ->
                    settings.setRailTabVisible(tabId, next)
                    callbacks.onRailConfigChanged()
                    renderCurrentSection()
                },
            )
        }

        detailCol.addView(
            toggleCard(
                iconId = PanelIcons.ID_SPLIT,
                title = context.getString(R.string.qu_plus_set_split_title),
                subtitle = context.getString(R.string.qu_plus_set_split_desc),
                checked = settings.railSplitButtonEnabled,
            ) { next ->
                settings.railSplitButtonEnabled = next
                callbacks.onRailConfigChanged()
                renderCurrentSection()
            },
        )

        detailCol.addView(
            toggleCard(
                iconId = PanelIcons.ID_EXPAND,
                title = context.getString(R.string.qu_plus_set_rail_always_title),
                subtitle = context.getString(R.string.qu_plus_set_rail_always_desc),
                checked = settings.railAlwaysVisible,
            ) { next ->
                settings.railAlwaysVisible = next
                callbacks.onRailConfigChanged()
                renderCurrentSection()
            },
        )

        detailCol.addView(
            toggleCard(
                iconId = PanelIcons.ID_GAMES,
                title = context.getString(R.string.qu_plus_set_hide_driving_title),
                subtitle = context.getString(R.string.qu_plus_set_hide_driving_desc),
                checked = settings.autoHideLeisureWhileDriving,
            ) { next ->
                settings.autoHideLeisureWhileDriving = next
                callbacks.onRailConfigChanged()
                renderCurrentSection()
            },
        )

        detailCol.addView(
            toggleCard(
                iconId = PanelIcons.ID_TV,
                title = context.getString(R.string.qz_video_lock_title),
                subtitle = context.getString(R.string.qz_video_lock_desc),
                checked = settings.blockVideoWhileDriving,
            ) { next ->
                settings.blockVideoWhileDriving = next
                renderCurrentSection()
            },
        )

        detailCol.addView(
            actionButtonCard("↻ ${context.getString(R.string.qu_plus_set_restore_all)}", accent = false) {
                settings.railHiddenTabsCsv = ""
                settings.railSplitButtonEnabled = true
                settings.autoHideLeisureWhileDriving = false
                settings.blockVideoWhileDriving = false
                settings.extendedRailColorHex = ""
                settings.extendedRailAccentHex = ""
                settings.railAlwaysVisible = true
                callbacks.onRailConfigChanged()
                renderCurrentSection()
            },
        )
    }

    private fun buildRailColorPickerCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(u(18), u(14), u(18), u(14))
            background = cardBg()
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(10) }
        }
        card.addView(
            TextView(context).apply {
                text = context.getString(R.string.qx_rail_color)
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 17f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            },
        )
        card.addView(
            TextView(context).apply {
                text = context.getString(R.string.qx_rail_pick_desc)
                setTextColor(PanelFormat.DIM)
                setScaledTextSize(sf, 13.5f)
            },
        )

        // Wraps onto a second line instead of hiding colours (and the #Hex button) past the right edge.
        val bgRow = WrapRowLayout(context, hGap = u(12), vGap = u(10))
        val bgPresets = listOf(
            "" to context.getString(R.string.qx_auto),
            "#000000" to "OLED",
            "#2C3748" to context.getString(R.string.qx_c_graphite),
            "#154378" to context.getString(R.string.qx_c_blue),
            "#0F5C4E" to context.getString(R.string.qx_c_green),
            "#4B2D7F" to context.getString(R.string.qx_c_violet),
            "#7D1F35" to context.getString(R.string.qx_c_burgundy),
            "#8A5016" to context.getString(R.string.qx_c_copper),
            "#5A6B7D" to context.getString(R.string.qx_c_titanium),
            "#DCE5F0" to context.getString(R.string.qx_c_silver),
            "#F2EFE9" to context.getString(R.string.qx_c_cream),
            "#FFFFFF" to context.getString(R.string.qx_c_white),
        )
        val curBg = settings.extendedRailColorHex
        for ((hex, label) in bgPresets) {
            val active = curBg.equals(hex, ignoreCase = true)
            val fillColor = if (hex.isEmpty()) PanelFormat.RAIL_BG else Color.parseColor(hex)
            val luma = 0.299 * Color.red(fillColor) + 0.587 * Color.green(fillColor) + 0.114 * Color.blue(fillColor)
            val isLightFill = luma >= 150.0
            val item = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isClickable = true
                setOnClickListener {
                    settings.extendedRailColorHex = hex
                    callbacks.onRailConfigChanged()
                    renderCurrentSection()
                }
            }
            val dot = TextView(context).apply {
                text = if (active) "✓" else if (hex.isEmpty()) "A" else ""
                setTextColor(if (isLightFill) 0xFF0A0E14.toInt() else 0xFFFFFFFF.toInt())
                setScaledTextSize(sf, 16f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                contentDescription = label
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(fillColor)
                    setStroke(u(if (active) 3 else 1).coerceAtLeast(2), if (active) PanelFormat.ACCENT else PanelFormat.EDGE)
                }
            }
            item.addView(dot, LayoutParams(u(46), u(46)))
            item.addView(
                TextView(context).apply {
                    text = InterfaceStyle.label(label)
                    setTextColor(if (active) PanelFormat.ACCENT else PanelFormat.DIM)
                    setScaledTextSize(sf, 11f)
                    typeface = if (active) com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD) else Typeface.DEFAULT
                    gravity = Gravity.CENTER
                    maxLines = 1
                },
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(4) },
            )
            bgRow.addView(item, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = u(12) })
        }

        // Botón para introducir cualquier color hexadecimal (#RRGGBB)
        val customHexBtn = TextView(context).apply {
            text = if (curBg.isNotBlank() && bgPresets.none { it.first.equals(curBg, true) }) "🎨 $curBg" else "🎨 #Hex"
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 13.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            setPadding(u(14), u(10), u(14), u(10))
            isClickable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(22).toFloat())
                setColor(PanelFormat.SURFACE_HI)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.EDGE)
            }
            setOnClickListener { showCustomRailHexDialog() }
        }
        bgRow.addView(customHexBtn)
        card.addView(bgRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(10) })

        // Fila de color de acento / resaltado de pestaña activa
        card.addView(
            TextView(context).apply {
                text = context.getString(R.string.qx_rail_accent)
                setTextColor(PanelFormat.DIM)
                setScaledTextSize(sf, 13f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(10) },
        )
        val accentRow = WrapRowLayout(context, hGap = u(10), vGap = u(8))
        val accentPresets = listOf(
            "" to context.getString(R.string.qx_auto),
            "#00E5C7" to context.getString(R.string.qx_c_turquoise),
            "#20E89A" to context.getString(R.string.qx_c_ev_green),
            "#38BDF8" to context.getString(R.string.qx_c_blue),
            "#A855F7" to context.getString(R.string.qx_c_violet),
            "#F59E0B" to context.getString(R.string.qx_c_amber),
            "#F43F5E" to context.getString(R.string.qx_c_red),
            "#FFFFFF" to context.getString(R.string.qx_c_white),
        )
        val curAccent = settings.extendedRailAccentHex
        for ((hex, label) in accentPresets) {
            val active = curAccent.equals(hex, ignoreCase = true)
            val fill = if (hex.isEmpty()) PanelFormat.ACCENT else Color.parseColor(hex)
            val isLight = hex == "#FFFFFF" || hex == "#00E5C7" || hex == "#20E89A" || hex == "#F59E0B"
            val dot = TextView(context).apply {
                text = if (active) "✓" else if (hex.isEmpty()) "A" else ""
                setTextColor(if (isLight) 0xFF0A0E14.toInt() else 0xFFFFFFFF.toInt())
                setScaledTextSize(sf, 14f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                contentDescription = label
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(fill)
                    setStroke(u(if (active) 3 else 1).coerceAtLeast(2), if (active) PanelFormat.TEXT else PanelFormat.EDGE)
                }
                isClickable = true
                setOnClickListener {
                    settings.extendedRailAccentHex = hex
                    callbacks.onRailConfigChanged()
                    renderCurrentSection()
                }
            }
            accentRow.addView(dot, LayoutParams(u(38), u(38)).apply { marginEnd = u(10) })
        }
        card.addView(accentRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(8) })
        return card
    }

    private fun showCustomRailHexDialog() {
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(u(22), u(18), u(22), u(16))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(20).toFloat())
                setColor(PanelFormat.SURFACE)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
            }
        }
        box.addView(
            TextView(context).apply {
                text = context.getString(R.string.qx_hex_custom_title)
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 19f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            },
        )
        val ed = EditText(context).apply {
            hint = context.getString(R.string.qx_hex_hint)
            setText(settings.extendedRailColorHex)
            setTextColor(PanelFormat.TEXT)
            setHintTextColor(PanelFormat.FAINT)
            setScaledTextSize(sf, 17f)
            setSingleLine(true)
            setPadding(u(14), u(10), u(14), u(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(12).toFloat())
                setColor(PanelFormat.SURFACE_HI)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.EDGE)
            }
        }
        box.addView(ed, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = u(12)
            bottomMargin = u(14)
        })
        var dlgRef: AlertDialog? = null
        val btnRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.END
        }
        btnRow.addView(
            actionButtonCard("Cancelar", accent = false) { dlgRef?.dismiss() },
            LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = u(10) },
        )
        btnRow.addView(
            actionButtonCard(context.getString(R.string.qx_apply), accent = true) {
                val raw = ed.text.toString().trim()
                val normalized = when {
                    raw.isEmpty() -> ""
                    raw.startsWith("#") -> raw
                    else -> "#$raw"
                }
                if (normalized.isEmpty() || normalized.matches(Regex("^#[0-9a-fA-F]{6}$"))) {
                    settings.extendedRailColorHex = normalized.lowercase()
                    callbacks.onRailConfigChanged()
                    renderCurrentSection()
                    dlgRef?.dismiss()
                } else {
                    Toast.makeText(context, context.getString(R.string.qx_hex_format6), Toast.LENGTH_LONG).show()
                }
            },
            LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f),
        )
        box.addView(btnRow)
        val dlg = AlertDialog.Builder(context)
            .setView(box)
            .create()
        dlgRef = dlg
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dlg.show()
    }

    // ------------------------------------------------------------------ 2. Conexión (Wi-Fi Direct 5 GHz + Bluetooth 1-toque)

    @SuppressLint("MissingPermission")
    private fun buildConnectionSection() {
        detailCol.addView(sectionHeader(context.getString(R.string.qu_plus_set_conn_header)))
        detailCol.addView(sectionSub(context.getString(R.string.qu_plus_set_conn_desc)))

        // Estado Wi-Fi Direct 5 GHz + canal recordado + coexistencia
        val liveChan = AapService.wifiDirectChannelInfo.value
        val rememberedFreq = AaP2pChannelMemory.readRemembered(context)
        val rememberedText = AaP2pChannelMemory.formatBandAndChannel(rememberedFreq)
        val chanSummary = when {
            !liveChan.isNullOrBlank() -> "● $liveChan"
            rememberedText.isNotBlank() -> "⚡ $rememberedText (${context.getString(R.string.qu_plus_set_conn_remembered)})"
            else -> context.getString(R.string.qu_plus_set_conn_auto5g)
        }
        val liveStatus = AapService.wirelessStatusText.value
        val coex = AapService.wifiCoexistenceWarning.value

        if (keep("p2p")) detailCol.addView(
            infoActionCard(
                iconId = PanelIcons.ID_AA,
                title = context.getString(R.string.qu_plus_set_conn_p2p_title),
                subtitle = listOfNotNull(chanSummary, liveStatus).joinToString(" · "),
                actionLabel = "↻ 5 GHz",
            ) {
                AaP2pChannelMemory.forget(context)
                runCatching {
                    val i = Intent(context, AapService::class.java).apply { action = AapService.ACTION_RESTART_WIFI_DIRECT }
                    context.startService(i)
                }
                Toast.makeText(context, R.string.qu_plus_set_conn_p2p_restarting, Toast.LENGTH_SHORT).show()
                renderCurrentSection()
            },
        )

        if (!coex.isNullOrBlank()) {
            val warnCard = TextView(context).apply {
                text = "⚠️ $coex — ${context.getString(R.string.qu_plus_set_conn_coex_hint)}"
                setTextColor(PanelFormat.TAB_ACTIVE_TEXT)
                setScaledTextSize(sf, 14f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                setPadding(u(14), u(10), u(14), u(10))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(u(14).toFloat())
                    setColor(PanelFormat.AMBER)
                }
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(10) }
            }
            if (keep("p2p")) detailCol.addView(warnCard)
        }

        // --- Bloque Qonecta Companion (Puente de Rutas a Maps, Datos HTTP sin Wi-Fi y OTA 1 toque) ---
        // Solo visible en modo Android Auto: en Apple CarPlay / iPhone no existe Companion y evita confusiones.
        if (!settings.isCarPlayMode) if (keep("companion")) {
            val compSt = CompanionBridgeHost.status.value
            val compSub = when (compSt.phase) {
                CompanionBridgeHost.Phase.CONNECTED -> {
                    val reqInfo = if (compSt.dataRequestsServed > 0) {
                        " · " + context.getString(R.string.qu_conn_cs_requests, compSt.dataRequestsServed)
                    } else ""
                    val phone = compSt.deviceName.ifBlank { context.getString(R.string.qu_conn_cs_phone_fallback) }
                    context.getString(R.string.qu_conn_cs_connected, phone, compSt.transport) + reqInfo
                }
                CompanionBridgeHost.Phase.PAIRING -> context.getString(R.string.qu_conn_cs_pairing)
                CompanionBridgeHost.Phase.LISTENING -> context.getString(R.string.qu_conn_cs_listening, compSt.pairedCount)
                CompanionBridgeHost.Phase.DISABLED -> context.getString(R.string.qu_conn_cs_disabled)
            }
            detailCol.addView(
                toggleCard(
                    iconId = PanelIcons.ID_CAR,
                    title = context.getString(R.string.qu_conn_cs_title),
                    subtitle = compSub,
                    checked = settings.btCompanionEnabled,
                ) { next ->
                    settings.btCompanionEnabled = next
                    CompanionBridgeHost.onSettingChanged(context)
                    renderCurrentSection()
                },
            )
            detailCol.addView(
                infoActionCard(
                    iconId = PanelIcons.ID_GUIDE,
                    title = context.getString(R.string.qu_conn_pair_title),
                    subtitle = if (compSt.pairedCount > 0) {
                        context.getString(R.string.qu_conn_pair_sub_paired, compSt.pairedCount)
                    } else {
                        context.getString(R.string.qu_conn_pair_sub_none)
                    },
                    actionLabel = "PIN / QR",
                ) { showCompanionPairingDialog() },
            )
            if (settings.btCompanionEnabled) {
                detailCol.addView(
                    toggleCard(
                        iconId = PanelIcons.ID_WEB,
                        title = context.getString(R.string.qu_conn_proxy_title),
                        subtitle = context.getString(R.string.qu_conn_proxy_sub),
                        checked = settings.companionDataProxyEnabled,
                    ) { next ->
                        settings.companionDataProxyEnabled = next
                        renderCurrentSection()
                    },
                )
                detailCol.addView(
                    toggleCard(
                        iconId = PanelIcons.ID_WEB,
                        title = context.getString(R.string.qu_conn_phone_net_title),
                        subtitle = if (com.headqlink.unit.bridgehost.PhoneInternetRoute.isActive) {
                            context.getString(R.string.qu_conn_phone_net_active)
                        } else {
                            context.getString(R.string.qu_conn_phone_net_sub)
                        },
                        checked = settings.preferPhoneInternet,
                    ) { next ->
                        settings.preferPhoneInternet = next
                        com.headqlink.unit.bridgehost.PhoneInternetRoute.onSettingChanged(context)
                        renderCurrentSection()
                    },
                )
            }
            if (compSt.pairedCount > 0) {
                detailCol.addView(
                    actionButtonCard(context.getString(R.string.qu_conn_forget, compSt.pairedCount), accent = false) {
                        CompanionBridgeHost.forgetAll(context)
                        Toast.makeText(context, R.string.qu_conn_forgotten, Toast.LENGTH_SHORT).show()
                        renderCurrentSection()
                    },
                )
            }
        }

        // --- Bloque Leapmotor Cloud directo en Unit+ (Cuenta secundaria invitada / usuarios CarPlay iPhone) ---
        val dc = UnitDirectCloud.state.value
        val cloudSummary = buildString {
            append(context.getString(R.string.qu_conn_cloud_intro))
            append("\n")
            append(
                if (dc.hasClientCert) {
                    context.getString(R.string.qu_conn_cloud_cert_ok, dc.certLabel)
                } else {
                    context.getString(R.string.qu_conn_cloud_step_cert)
                },
            )
            if (dc.signedIn) {
                val modelPart = if (dc.selectedModel.isNotBlank()) " · ${dc.selectedModel}" else ""
                append("  ·  " + context.getString(R.string.qu_conn_cloud_account, dc.maskedEmail) + modelPart)
                if (!dc.lastBatTempC.isNaN() || !dc.lastOdometerKm.isNaN()) {
                    val parts = buildList {
                        if (!dc.lastBatTempC.isNaN()) add("Bat ${PanelFormat.number(dc.lastBatTempC, Locale.getDefault())}°C")
                        if (!dc.lastOdometerKm.isNaN() && dc.lastOdometerKm > 0.0) add("${PanelFormat.number(dc.lastOdometerKm, Locale.getDefault())} km")
                    }
                    if (parts.isNotEmpty()) append("  ·  ${parts.joinToString(" · ")}")
                }
            } else if (dc.hasClientCert) {
                append("  ·  " + context.getString(R.string.qu_conn_cloud_step_login))
            }
            dc.lastError?.takeIf { it.isNotBlank() }?.let { err ->
                append("\n⚠️ $err")
            }
        }
        detailCol.addView(
            infoActionCard(
                iconId = PanelIcons.ID_CAR,
                title = context.getString(R.string.qu_conn_cloud_title),
                subtitle = cloudSummary,
                actionLabel = context.getString(if (dc.hasClientCert) R.string.qu_conn_cert_change else R.string.qu_conn_cert_import),
                subtitleMaxLines = 6,
            ) { pickLeapCloudCertFiles() },
        )
        if (dc.hasClientCert) {
            detailCol.addView(
                infoActionCard(
                    iconId = PanelIcons.ID_GUIDE,
                    title = if (dc.signedIn) {
                        context.getString(R.string.qu_conn_session_active, dc.maskedEmail)
                    } else {
                        context.getString(R.string.qu_conn_session_login)
                    },
                    subtitle = context.getString(
                        if (dc.signedIn) R.string.qu_conn_session_sub_active else R.string.qu_conn_session_sub_login,
                    ),
                    actionLabel = context.getString(if (dc.signedIn) R.string.qu_conn_change else R.string.qu_conn_sign_in),
                ) { showLeapCloudLoginDialog() },
            )
        }
        if (dc.signedIn) {
            if (dc.vehicles.size > 1 || dc.selectedVin.isNotBlank()) {
                val vehDesc = if (dc.vehicles.size > 1) {
                    context.getString(R.string.qu_conn_vehicle_pick_sub, dc.selectedModel.ifBlank { dc.selectedVin }, dc.vehicles.size)
                } else {
                    "VIN ${dc.selectedVin.takeLast(8)} · ${dc.selectedModel}"
                }
                detailCol.addView(
                    infoActionCard(
                        iconId = PanelIcons.ID_CAR,
                        title = context.getString(R.string.qu_conn_vehicle_title),
                        subtitle = vehDesc,
                        actionLabel = context.getString(if (dc.vehicles.size > 1) R.string.qu_conn_choose else R.string.qu_conn_current),
                    ) {
                        if (dc.vehicles.size > 1) showLeapCloudVehiclePicker(dc.vehicles, dc.selectedVin)
                    },
                )
            }
            detailCol.addView(
                actionButtonCard(context.getString(R.string.qu_conn_cloud_refresh), accent = false) {
                    val sc = viewScope ?: return@actionButtonCard
                    Toast.makeText(context, R.string.qu_conn_cloud_querying, Toast.LENGTH_SHORT).show()
                    sc.launch {
                        when (val res = UnitDirectCloud.refreshNow(context)) {
                            is UnitDirectCloud.ActionResult.Ok -> {
                                val stNow = UnitDirectCloud.state.value
                                val loc = Locale.getDefault()
                                val bat = if (!stNow.lastBatTempC.isNaN()) "Bat ${PanelFormat.number(stNow.lastBatTempC, loc)}°C" else "OK"
                                Toast.makeText(context, context.getString(R.string.qu_conn_cloud_updated, bat), Toast.LENGTH_SHORT).show()
                            }
                            is UnitDirectCloud.ActionResult.Error -> {
                                Toast.makeText(context, "⚠️ ${res.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                        renderCurrentSectionPreservingScroll()
                    }
                },
            )
            detailCol.addView(
                actionButtonCard(context.getString(R.string.qu_conn_cloud_sign_out), accent = false) {
                    showLeapCloudSignOutDialog()
                },
            )
        }

        // Lista de móviles Bluetooth emparejados para conexión rápida 1-toque (BT → 5 GHz automático)
        val hasBtPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val bonded = if (hasBtPerm) {
            runCatching { BluetoothHelper.getBluetoothAdapter(context)?.bondedDevices?.toList().orEmpty() }.getOrDefault(emptyList())
        } else emptyList()

        val selectedMacs = settings.autoStartBluetoothDeviceMacs
        if (!keep("bt_phones")) {
            // In «Ajustes Qonecta» the phones are listed in Connection › paired phones (with ★ auto-start).
        } else if (bonded.isEmpty()) {
            detailCol.addView(
                infoActionCard(
                    iconId = PanelIcons.ID_SETTINGS,
                    title = context.getString(R.string.qu_plus_set_conn_bt_title),
                    subtitle = context.getString(R.string.qu_plus_set_conn_bt_empty),
                    actionLabel = "BT",
                ) {
                    runCatching {
                        context.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                },
            )
        } else {
            for (dev in bonded.take(8)) {
                val mac = dev.address ?: continue
                val name = dev.name?.takeIf { it.isNotBlank() } ?: mac
                val isAuto = mac in selectedMacs
                detailCol.addView(buildBtPhoneCard(name, mac, isAuto))
            }
        }
    }

    private fun buildBtPhoneCard(name: String, mac: String, isAutoStart: Boolean): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(16), u(11), u(14), u(11))
            background = cardBg()
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(9) }
        }
        val textCol = LinearLayout(context).apply {
            orientation = VERTICAL
            isClickable = true
            setOnClickListener {
                val next = settings.autoStartBluetoothDeviceMacs.toMutableSet()
                if (isAutoStart) next.remove(mac) else next.add(mac)
                settings.autoStartBluetoothDeviceMacs = next
                Settings.syncAutoStartBtMacsToDeviceStorage(context, next)
                renderCurrentSection()
            }
        }
        textCol.addView(
            TextView(context).apply {
                text = "📱 $name"
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 16.5f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
        )
        textCol.addView(
            TextView(context).apply {
                text = if (isAutoStart) "★ ${context.getString(R.string.qu_plus_set_conn_auto_on)} · $mac" else mac
                setTextColor(if (isAutoStart) PanelFormat.ACCENT else PanelFormat.DIM)
                setScaledTextSize(sf, 13f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
        )
        card.addView(textCol, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = u(8) })

        val wakeBtn = TextView(context).apply {
            text = "⚡ ${context.getString(R.string.qu_plus_set_conn_wake)}"
            setTextColor(PanelFormat.TAB_ACTIVE_TEXT)
            setScaledTextSize(sf, 14f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            setPadding(u(14), u(8), u(14), u(8))
            isClickable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(16).toFloat())
                setColor(PanelFormat.TAB_ACTIVE_BG)
            }
            setOnClickListener {
                // Guardar automáticamente como dispositivo preferido + lanzar BT wake inmediato
                val next = settings.autoStartBluetoothDeviceMacs + mac
                settings.autoStartBluetoothDeviceMacs = next
                Settings.syncAutoStartBtMacsToDeviceStorage(context, next)
                runCatching {
                    val i = Intent(context, AapService::class.java).apply {
                        action = AapService.ACTION_NATIVE_AA_POKE
                        putExtra("mac", mac)
                    }
                    ContextCompat.startForegroundService(context, i)
                }
                Toast.makeText(context, "⚡ $name (BT → 5 GHz)…", Toast.LENGTH_SHORT).show()
                renderCurrentSection()
            }
        }
        card.addView(wakeBtn)
        return card
    }

    // ------------------------------------------------------------------ 3. Pantalla y Coche

    private fun buildDisplayAndCarSection() {
        detailCol.addView(sectionHeader(context.getString(R.string.qu_plus_set_sec_car)))

        val curAppMode = when {
            settings.playOnlyMode -> "ext_only"
            settings.extendedMode -> "both"
            else -> "aa_only"
        }
        if (keep("mode")) detailCol.addView(
            pillGroupCard(
                title = context.getString(R.string.qu_mode_dialog_title),
                subtitle = when (curAppMode) {
                    "ext_only" -> context.getString(R.string.qu_mode_extended_only_desc)
                    "aa_only" -> context.getString(R.string.qu_mode_aa_cp_only_desc)
                    else -> context.getString(R.string.qu_mode_both_desc)
                },
                options = listOf(
                    "both" to context.getString(R.string.qu_mode_both_label),
                    "ext_only" to context.getString(R.string.qu_mode_extended_only_label),
                    "aa_only" to context.getString(R.string.qu_mode_aa_cp_only_label),
                ),
                selected = curAppMode,
            ) { mode ->
                when (mode) {
                    "ext_only" -> {
                        settings.extendedMode = true
                        settings.playOnlyMode = true
                    }
                    "aa_only" -> {
                        settings.extendedMode = false
                        settings.playOnlyMode = false
                    }
                    else -> {
                        settings.extendedMode = true
                        settings.playOnlyMode = false
                    }
                }
                settings.commit()
                callbacks.onRailConfigChanged()
                callbacks.onExtendedSettingsChanged()
                val toastRes = when (mode) {
                    "ext_only" -> R.string.qu_mode_switch_toast_ext_only
                    "aa_only" -> R.string.qu_mode_switch_toast_aa_only
                    else -> R.string.qu_mode_switch_toast_both
                }
                Toast.makeText(context, toastRes, Toast.LENGTH_SHORT).show()
                renderCurrentSection()
            },
        )

        // Selector de Tema Día / Noche / Automático
        if (keep("theme")) detailCol.addView(
            pillGroupCard(
                title = context.getString(R.string.qu_plus_set_theme_title),
                subtitle = context.getString(R.string.qu_plus_set_theme_desc),
                options = listOf(
                    PanelTheme.MODE_AUTO to context.getString(R.string.qu_plus_set_theme_auto),
                    PanelTheme.MODE_DARK to context.getString(R.string.qu_plus_set_theme_dark),
                    PanelTheme.MODE_LIGHT to context.getString(R.string.qu_plus_set_theme_light),
                ),
                selected = settings.extendedThemeMode,
            ) { mode ->
                settings.extendedThemeMode = mode
                PanelTheme.syncFromSettings(context, settings)
                callbacks.onThemeChanged()
            },
        )

        // Arranque automático en Pantalla Dividida 50/50 + pestaña favorita
        if (keep("autosplit")) detailCol.addView(
            toggleCard(
                iconId = PanelIcons.ID_SPLIT,
                title = context.getString(R.string.qu_plus_set_autosplit_title),
                subtitle = context.getString(R.string.qu_plus_set_autosplit_desc),
                checked = settings.autoStartSplitEnabled,
            ) { next ->
                settings.autoStartSplitEnabled = next
                callbacks.onExtendedSettingsChanged()
                renderCurrentSection()
            },
        )
        if (embedded != null || settings.autoStartSplitEnabled) {
            if (keep("autosplit_tab")) detailCol.addView(
                pillGroupCard(
                    title = context.getString(R.string.qu_plus_set_autosplit_tab),
                    subtitle = null,
                    options = listOf(
                        "CAR" to context.getString(R.string.qu_ext_nav_car),
                        "GUIDE" to context.getString(R.string.qu_plus_nav_guide),
                        "KARAOKE" to context.getString(R.string.qu_plus_nav_karaoke),
                        "RADIO" to context.getString(R.string.qu_plus_nav_radio),
                    ),
                    selected = settings.autoStartSplitTab,
                ) { tabId ->
                    settings.autoStartSplitTab = tabId
                    renderCurrentSection()
                },
            )
        }

        if (keep("route_overlay")) detailCol.addView(
            toggleCard(
                iconId = PanelIcons.ID_CAR,
                title = context.getString(R.string.qx_route_overlay),
                subtitle = context.getString(R.string.qx_route_overlay_desc),
                checked = settings.routeOverlayEnabled,
            ) { next ->
                settings.routeOverlayEnabled = next
                callbacks.onExtendedSettingsChanged()
                renderCurrentSection()
            },
        )

        if (keep("maps_battery")) detailCol.addView(
            toggleCard(
                iconId = PanelIcons.ID_AA,
                title = context.getString(R.string.qx_maps_battery),
                subtitle = if (settings.mapsBatteryEnabled && settings.mapsBatteryFailed == com.headqlink.unit.aa.MapsBatteryGuard.REFUSED) {
                    context.getString(R.string.qx_maps_battery_refused)
                } else com.headqlink.unit.aa.AaEnergyFeed.sentPct?.takeIf { settings.mapsBatteryEnabled }
                    ?.let { context.getString(R.string.qx_maps_battery_now, it) }
                    ?: context.getString(R.string.qx_maps_battery_desc),
                checked = settings.mapsBatteryEnabled,
            ) { next ->
                settings.mapsBatteryEnabled = next
                renderCurrentSection()
            },
        )

        if (keep("carplay_battery")) detailCol.addView(
            toggleCard(
                iconId = PanelIcons.ID_AA,
                title = context.getString(R.string.qx_carplay_battery),
                subtitle = when {
                    !settings.carPlayBatteryEnabled -> context.getString(R.string.qx_carplay_battery_desc)
                    settings.carPlayBatteryUnanswered >= com.headqlink.unit.aa.CarPlayBattery.MAX_UNANSWERED ->
                        context.getString(R.string.qx_carplay_battery_refused)
                    else -> com.headqlink.unit.aa.CarPlayBattery.sentPct
                        ?.let { context.getString(R.string.qx_carplay_battery_now, it) }
                        ?: context.getString(R.string.qx_carplay_battery_desc)
                },
                checked = settings.carPlayBatteryEnabled,
            ) { next ->
                settings.carPlayBatteryEnabled = next
                renderCurrentSection()
            },
        )

        if (keep("extended")) detailCol.addView(
            toggleCard(
                iconId = PanelIcons.ID_AA,
                title = context.getString(R.string.qu_extended),
                subtitle = context.getString(R.string.qu_ext_mode_desc),
                checked = settings.extendedMode,
            ) { next ->
                settings.extendedMode = next
                callbacks.onExtendedSettingsChanged()
                renderCurrentSection()
            },
        )

        if (keep("rhd")) detailCol.addView(
            toggleCard(
                iconId = PanelIcons.ID_SWAP,
                title = context.getString(R.string.qu_plus_set_rhd_title),
                subtitle = context.getString(R.string.qu_plus_set_rhd_desc),
                checked = settings.rightHandDrive,
            ) { next ->
                settings.rightHandDrive = next
                callbacks.onExtendedSettingsChanged()
                renderCurrentSection()
            },
        )

        if (keep("cluster")) detailCol.addView(
            toggleCard(
                iconId = PanelIcons.ID_CAR,
                title = context.getString(R.string.qu_cluster_title),
                subtitle = if (settings.clusterMapEnabled) context.getString(R.string.qu_cluster_hint_on) else context.getString(R.string.qu_cluster_hint_off),
                checked = settings.clusterMapEnabled,
            ) { next ->
                settings.clusterMapEnabled = next
                Toast.makeText(
                    context,
                    if (next) R.string.qu_cluster_toast_on else R.string.qu_cluster_toast_off,
                    Toast.LENGTH_SHORT,
                ).show()
                renderCurrentSection()
            },
        )

        // Selector visual de color del C10 3D
        val colorCard = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(u(18), u(14), u(18), u(14))
            background = cardBg()
        }
        colorCard.addView(
            TextView(context).apply {
                text = context.getString(R.string.qu_plus_set_car_color)
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 17f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            },
        )
        val swatchesRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val colors = listOf(
            "#2a9d63" to "Verde Jade",
            "#e6e8e6" to "Blanco Lunar",
            "#1c2128" to "Negro",
            "#5a6573" to "Gris",
            "#c2b59b" to "Beige",
        )
        val curColor = settings.car3dColor
        for ((hex, label) in colors) {
            val active = curColor.equals(hex, ignoreCase = true)
            val dot = TextView(context).apply {
                text = if (active) "✓" else ""
                setTextColor(if (hex == "#e6e8e6" || hex == "#c2b59b") 0xFF0A0E14.toInt() else 0xFFFFFFFF.toInt())
                setScaledTextSize(sf, 18f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                contentDescription = label
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor(hex))
                    setStroke(u(if (active) 3 else 1).coerceAtLeast(2), if (active) PanelFormat.ACCENT else PanelFormat.EDGE)
                }
                isClickable = true
                setOnClickListener {
                    settings.car3dColor = hex
                    renderCurrentSection()
                }
            }
            swatchesRow.addView(dot, LayoutParams(u(46), u(46)).apply { marginEnd = u(12) })
        }
        colorCard.addView(swatchesRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(10) })
        if (keep("car_color")) detailCol.addView(colorCard, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(10) })

        val curVariantKey = settings.c10Variant.lowercase()
        val curVariantLabel = if (curVariantKey == "auto") {
            context.getString(R.string.qx_auto)
        } else {
            com.headqlink.unit.extended.ChargeLogEngine.resolveProfile(curVariantKey, Double.NaN, false).localShortLabel(context)
        }
        if (keep("model")) detailCol.addView(
            infoActionCard(
                iconId = PanelIcons.ID_CAR,
                title = context.getString(R.string.qx_model_title),
                subtitle = context.getString(R.string.qx_model_desc2),
                actionLabel = curVariantLabel,
            ) {
                val opts = buildList {
                    add(
                        com.andrerinas.openheadunit.utils.QonectaCarDialog.ModeOption(
                            label = context.getString(R.string.qx_model_auto),
                            desc = context.getString(R.string.qx_model_auto_desc),
                            selected = curVariantKey == "auto",
                        ) {
                            settings.c10Variant = "auto"
                            callbacks.onExtendedSettingsChanged()
                            renderCurrentSection()
                        },
                    )
                    for (prof in com.headqlink.unit.extended.ChargeLogEngine.ALL_PROFILES) {
                        val dcWindow = if (prof.charge10to80Min > 0) "10–80% ${prof.charge10to80Min} min" else "30–80% ${prof.charge30to80Min} min"
                        add(
                            com.andrerinas.openheadunit.utils.QonectaCarDialog.ModeOption(
                                label = prof.localLabel(context),
                                desc = "${prof.drivetrain} · ${prof.horsePowerCv} ${context.getString(R.string.qw_hp_unit)} (${prof.torqueNm} Nm) · WLTP ${prof.wltpRangeKm} km · DC ${prof.peakKw.toInt()} kW ($dcWindow)",
                                selected = curVariantKey == prof.settingKey,
                            ) {
                                settings.c10Variant = prof.settingKey
                                callbacks.onExtendedSettingsChanged()
                                renderCurrentSection()
                            },
                        )
                    }
                }
                com.andrerinas.openheadunit.utils.QonectaCarDialog.showModePicker(
                    context = context,
                    title = "Modelo Leapmotor",
                    options = opts,
                    cancelLabel = context.getString(android.R.string.cancel),
                )
            },
        )

        if (keep("demo")) detailCol.addView(
            toggleCard(
                iconId = PanelIcons.ID_GUIDE,
                title = context.getString(R.string.qu_settings_demo),
                subtitle = context.getString(R.string.qu_settings_demo_desc),
                checked = settings.panelDemo,
            ) { next ->
                settings.panelDemo = next
                callbacks.onExtendedSettingsChanged()
                renderCurrentSection()
            },
        )

        // Energy prices in the car (Telegram 11-12): CarPlay drivers with an iPhone have no Companion to set them.
        if (keep("price")) detailCol.addView(
            infoActionCard(
                iconId = PanelIcons.ID_CAR,
                title = context.getString(R.string.qy_price_title),
                subtitle = EnergyPriceDialog.summary(context, settings),
                actionLabel = context.getString(R.string.qy_price_edit),
            ) { EnergyPriceDialog.show(context, settings) { renderCurrentSection() } },
        )
    }

    // ------------------------------------------------------------------ 4. Servicios y Avanzado

    private fun buildServicesSection() {
        detailCol.addView(sectionHeader(context.getString(R.string.qu_plus_set_sec_services)))

        if (keep("adblock")) detailCol.addView(
            toggleCard(
                iconId = PanelIcons.ID_WEB,
                title = context.getString(R.string.qu_plus_set_adblock_title),
                subtitle = context.getString(R.string.qu_plus_set_adblock_desc),
                checked = settings.webAdBlockEnabled,
            ) { next ->
                settings.webAdBlockEnabled = next
                renderCurrentSection()
            },
        )

        val haConfigured = settings.haUrl.startsWith("http") && settings.haToken.isNotBlank()
        if (keep("ha")) detailCol.addView(
            infoActionCard(
                iconId = PanelIcons.ID_HOME,
                title = "Home Assistant",
                subtitle = if (haConfigured) settings.haUrl else context.getString(R.string.qu_plus_set_ha_not_set),
                actionLabel = context.getString(R.string.qu_plus_ha_config),
            ) { showHaDialog() },
        )

        if (keep("iptv")) detailCol.addView(
            infoActionCard(
                iconId = PanelIcons.ID_TV,
                title = context.getString(R.string.qx_tv_title),
                subtitle = settings.customIptvUrl.trim().let { url ->
                    if (url.isBlank() || url.equals(PlusTvView.TDTCHANNELS_TV_JSON, ignoreCase = true)) {
                        context.getString(R.string.qx_tdt_default)
                    } else if (PanelLook.interfaceStyle) {
                        android.net.Uri.parse(url).host?.takeIf { it.isNotBlank() } ?: "IPTV"
                    } else url
                },
                actionLabel = "URL",
            ) { showIptvDialog() },
        )

        if (keep("files")) detailCol.addView(
            infoActionCard(
                iconId = PanelIcons.ID_GUIDE,
                title = context.getString(R.string.qu_files_update_title),
                subtitle = context.getString(R.string.qu_files_short),
                actionLabel = "📂",
            ) {
                when (CarFiles.open(context)) {
                    CarFiles.OpenResult.PICKER ->
                        Toast.makeText(context, R.string.qu_files_picker_tip, Toast.LENGTH_LONG).show()
                    CarFiles.OpenResult.UNAVAILABLE ->
                        Toast.makeText(context, R.string.qu_files_none, Toast.LENGTH_LONG).show()
                    CarFiles.OpenResult.BROWSER -> Unit
                }
            },
        )

        if (keep("sensor_probe")) detailCol.addView(
            infoActionCard(
                iconId = PanelIcons.ID_CAR,
                title = context.getString(R.string.qx_sensor_probe),
                subtitle = context.getString(R.string.qx_sensor_probe_desc),
                actionLabel = context.getString(R.string.qx_scan_short),
            ) { showSensorDiagnosticDialog() },
        )

        if (keep("car_probe")) detailCol.addView(
            infoActionCard(
                iconId = PanelIcons.ID_CAR,
                title = context.getString(R.string.qx_car_probe),
                subtitle = context.getString(R.string.qx_car_probe_desc),
                actionLabel = context.getString(R.string.qx_scan_short),
            ) { showCarProbeDialog() },
        )

        if (keep("car_review")) detailCol.addView(
            infoActionCard(
                iconId = PanelIcons.ID_CAR,
                title = context.getString(R.string.qx_car_review),
                subtitle = context.getString(R.string.qx_car_review_desc),
                actionLabel = context.getString(R.string.qx_scan_short),
            ) { showCarReviewDialog() },
        )

        // Cámaras: fuera de la versión pública (en el C10 las cámaras de Android no dan imagen,
        // probado 03/12/2026). Solo en la compilación «lab» del desarrollador.
        if (com.andrerinas.openheadunit.BuildConfig.CAR_LAB) {
            if (keep("lab")) detailCol.addView(
                infoActionCard(
                    iconId = PanelIcons.ID_CAR,
                    title = context.getString(R.string.qx_cam_apps),
                    subtitle = context.getString(R.string.qx_cam_apps_desc),
                    actionLabel = context.getString(R.string.qx_open_plain),
                ) { showCarCameraAppsDialog() },
            )
            if (keep("lab")) detailCol.addView(
                infoActionCard(
                    iconId = PanelIcons.ID_CAR,
                    title = "📸 Prueba de cámara (lab)",
                    subtitle = "Una foto con el coche aparcado; nunca con una cámara que use el coche",
                    actionLabel = context.getString(R.string.qx_open_plain),
                ) { startCameraTest() },
            )
        }

        if (keep("legal")) detailCol.addView(
            infoActionCard(
                iconId = PanelIcons.ID_GUIDE,
                title = "⚠️ ${com.andrerinas.openheadunit.utils.LegalDisclaimer.title(context)}",
                subtitle = com.andrerinas.openheadunit.utils.LegalDisclaimer.shortSummary(context),
                actionLabel = context.getString(R.string.qx_read),
            ) { com.andrerinas.openheadunit.utils.LegalDisclaimer.showDialog(context, requireAcceptance = false) },
        )

        if (keep("advanced")) detailCol.addView(
            actionButtonCard("⚙ ${context.getString(R.string.qu_plus_set_open_advanced)}", accent = true) {
                callbacks.onOpenAdvancedSettings()
            },
        )
    }

    private fun showCompanionPairingDialog() {
        com.headqlink.unit.bridgehost.CompanionPairingDialog.show(context) {
            renderCurrentSection()
        }
    }

    private fun monoText(text: String): TextView = TextView(context).apply {
        this.text = text
        setTextColor(0xFFEAF2F7.toInt())
        setScaledTextSize(sf, 12.5f)
        typeface = Typeface.MONOSPACE
        setPadding(u(18), u(12), u(18), u(14))
        setTextIsSelectable(true)
    }

    private fun copyToClipboard(label: String, text: String) {
        runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            cm?.setPrimaryClip(android.content.ClipData.newPlainText(label, text))
            Toast.makeText(context, context.getString(R.string.qx_copied_log), Toast.LENGTH_LONG).show()
        }
    }

    private fun showCarProbeDialog() {
        val sc = viewScope ?: return
        val tv = monoText(context.getString(R.string.qx_scanning))
        val scroll = ScrollView(context).apply { addView(tv) }
        var report = ""
        com.google.android.material.dialog.MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
            .setTitle(context.getString(R.string.qx_car_probe_title))
            .setView(scroll)
            .setPositiveButton(context.getString(R.string.qx_copy)) { _, _ -> if (report.isNotEmpty()) copyToClipboard("qonecta_car_probe", report) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        sc.launch {
            report = withContext(Dispatchers.IO) {
                runCatching { com.headqlink.unit.probe.CarProbe.run(context) }.getOrElse { context.getString(R.string.qx_probe_failed, it.toString()) }
            }
            tv.text = report
            com.headqlink.unit.probe.CarLabBridge.publishProbe(report)
        }
    }

    /** Revisión del coche: sonda + listas blancas + paquetes + cambios desde la anterior (solo lectura). */
    private fun showCarReviewDialog() {
        val sc = viewScope ?: return
        val review = com.headqlink.unit.probe.CarReview
        val tv = monoText(context.getString(R.string.qx_car_review_running))
        // Alto fijo para el informe: si no, un informe largo empuja los botones fuera de la pantalla.
        val scroll = ScrollView(context).apply { addView(tv) }
        val box = android.widget.FrameLayout(context).apply {
            addView(scroll, android.widget.FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.5f).toInt()))
        }
        var report = ""
        val dlg = com.google.android.material.dialog.MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
            .setTitle(context.getString(R.string.qx_car_review))
            .setView(box)
            .setPositiveButton(context.getString(R.string.qx_usb_save), null)
            .setNegativeButton(R.string.close, null)
            .show()
        val save = dlg.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
        save?.isEnabled = false
        // «Guardar» no cierra el diálogo: se puede guardar y seguir leyendo (el texto se puede seleccionar y copiar).
        save?.setOnClickListener {
            if (report.isEmpty()) return@setOnClickListener
            save.isEnabled = false
            sc.launch {
                val saved = withContext(Dispatchers.IO) {
                    runCatching { review.save(context.applicationContext, report, settings.usbDiagTreeUri) }
                }
                save.isEnabled = true
                val msg = saved.fold(
                    onSuccess = {
                        context.getString(if (it.usb) R.string.qx_car_review_saved_usb else R.string.qx_car_review_saved_internal, it.where)
                    },
                    onFailure = { context.getString(R.string.qx_car_review_save_failed, it.toString()) },
                )
                com.google.android.material.dialog.MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
                    .setMessage(msg)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        }
        sc.launch {
            report = withContext(Dispatchers.IO) {
                runCatching {
                    kotlinx.coroutines.withTimeoutOrNull(review.TOTAL_TIMEOUT_MS) { review.run(context) }
                        ?: context.getString(R.string.qx_car_review_timeout)
                }.getOrElse { context.getString(R.string.qx_car_review_failed, it.toString()) }
            }
            tv.text = report
            save?.isEnabled = true
        }
    }

    private fun findActivity(): android.app.Activity? {
        var c: Context? = context
        while (c is android.content.ContextWrapper) {
            if (c is android.app.Activity) return c
            c = c.baseContext
        }
        return null
    }

    private fun showCarCameraAppsDialog() {
        val apps = com.headqlink.unit.probe.CarCameraApps.available(context)
        if (apps.isEmpty()) {
            Toast.makeText(context, context.getString(R.string.qx_no_cam_apps), Toast.LENGTH_LONG).show()
            return
        }
        com.google.android.material.dialog.MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
            .setTitle(context.getString(R.string.qx_which_cam_app))
            .setItems(apps.map { context.getString(it.labelRes) }.toTypedArray()) { _, which ->
                val err = com.headqlink.unit.probe.CarCameraApps.launch(context, apps[which])
                if (err != null) Toast.makeText(context, err, Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun startCameraTest() {
        val test = com.headqlink.unit.probe.CameraSnapshotTest
        val park = test.currentParkState()
        if (park == com.headqlink.unit.probe.CameraSnapshotTest.ParkState.MOVING) {
            Toast.makeText(context, context.getString(R.string.qx_parked_only), Toast.LENGTH_LONG).show()
            return
        }
        if (context.checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            val act = findActivity()
            if (act != null) {
                act.requestPermissions(arrayOf(android.Manifest.permission.CAMERA), REQ_CAMERA_TEST)
                Toast.makeText(context, context.getString(R.string.qx_cam_grant), Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(context, context.getString(R.string.qx_cam_no_perm), Toast.LENGTH_LONG).show()
            }
            return
        }
        val sc = viewScope ?: return
        sc.launch {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as? android.hardware.camera2.CameraManager
            val ids = runCatching { cm?.cameraIdList?.toList() }.getOrNull().orEmpty()
            if (ids.isEmpty()) {
                Toast.makeText(context, context.getString(R.string.qx_no_cameras), Toast.LENGTH_LONG).show()
                return@launch
            }
            val avail = withContext(Dispatchers.Default) { com.headqlink.unit.probe.CarProbe.cameraAvailability(context) }
            val labels = ids.map { id ->
                val facing = runCatching {
                    com.headqlink.unit.probe.CarProbe.facingName(cm?.getCameraCharacteristics(id)?.get(android.hardware.camera2.CameraCharacteristics.LENS_FACING))
                }.getOrDefault("?")
                val state = when (avail[id]) { true -> context.getString(R.string.qx_cam_free); false -> context.getString(R.string.qx_cam_busy); null -> context.getString(R.string.qx_cam_unknown) }
                context.getString(R.string.qx_cam_line, id, facing, state)
            }
            com.google.android.material.dialog.MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
                .setTitle(context.getString(R.string.qx_which_cam))
                .setItems(labels.toTypedArray()) { _, which ->
                    val id = ids[which]
                    if (avail[id] == false) {
                        Toast.makeText(context, context.getString(R.string.qx_cam_in_use), Toast.LENGTH_LONG).show()
                    } else {
                        confirmCameraTest(id, avail[id], park)
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun confirmCameraTest(id: String, available: Boolean?, park: com.headqlink.unit.probe.CameraSnapshotTest.ParkState) {
        val warn = if (park == com.headqlink.unit.probe.CameraSnapshotTest.ParkState.UNKNOWN) {
            "\n\n" + context.getString(R.string.qx_cam_no_gear)
        } else ""
        com.google.android.material.dialog.MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
            .setTitle(context.getString(R.string.qx_cam_title, id))
            .setMessage(
                context.getString(R.string.qx_cam_confirm, id) + warn,
            )
            .setPositiveButton(context.getString(R.string.qx_take_photo)) { _, _ -> runCameraTest(id, available) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun runCameraTest(id: String, available: Boolean?) {
        val sc = viewScope ?: return
        Toast.makeText(context, context.getString(R.string.qx_cam_testing, id), Toast.LENGTH_SHORT).show()
        sc.launch {
            val lab = com.headqlink.unit.probe.CarLabBridge
            if (!lab.tryClaimCamera()) {
                Toast.makeText(context, context.getString(R.string.qx_cam_busy_test), Toast.LENGTH_LONG).show()
                return@launch
            }
            val res = try {
                withContext(Dispatchers.IO) {
                    runCatching { com.headqlink.unit.probe.CameraSnapshotTest.run(context, id, available) }
                        .getOrElse { com.headqlink.unit.probe.CameraSnapshotTest.Result(false, context.getString(R.string.qx_failed, it.toString())) }
                }
            } finally {
                lab.releaseCamera()
            }
            lab.publishSnapshot(id, res)
            val box = LinearLayout(context).apply { orientation = VERTICAL }
            res.file?.let { f ->
                val bmp = withContext(Dispatchers.IO) {
                    runCatching {
                        android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 })
                    }.getOrNull()
                }
                if (bmp != null) {
                    box.addView(
                        ImageView(context).apply {
                            setImageBitmap(bmp)
                            adjustViewBounds = true
                            scaleType = ImageView.ScaleType.FIT_CENTER
                        },
                        LayoutParams(LayoutParams.MATCH_PARENT, u(360)),
                    )
                }
            }
            val text = res.message + "\n\n" + res.log.joinToString("\n")
            box.addView(monoText(text))
            com.google.android.material.dialog.MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
                .setTitle(if (res.ok) context.getString(R.string.qx_cam_photo, id) else context.getString(R.string.qx_cam_nophoto, id))
                .setView(ScrollView(context).apply { addView(box) })
                .setPositiveButton(context.getString(R.string.qx_copy_log)) { _, _ -> copyToClipboard("qonecta_camtest", text) }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun showSensorDiagnosticDialog() {
        val report = com.headqlink.unit.extended.SafeSensorDiagnosticScanner.scan(context, includeCameras = true)
        val scroll = android.widget.ScrollView(context)
        val tv = TextView(context).apply {
            text = report
            // R.style.DarkAlertDialog siempre usa fondo oscuro (#121A26): fijar texto claro para que nunca quede negro sobre negro en modo Día.
            setTextColor(0xFFEAF2F7.toInt())
            setScaledTextSize(sf, 12.5f)
            typeface = Typeface.MONOSPACE
            setPadding(u(18), u(12), u(18), u(14))
            setTextIsSelectable(true)
        }
        scroll.addView(tv)
        com.google.android.material.dialog.MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
            .setTitle(context.getString(R.string.qx_sensor_probe))
            .setView(scroll)
            .setPositiveButton(context.getString(R.string.qx_copy)) { _, _ ->
                runCatching {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    cm?.setPrimaryClip(android.content.ClipData.newPlainText("qonecta_sensors", report))
                    Toast.makeText(context, context.getString(R.string.qx_report_copied), Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showHaDialog() {
        HaConfigDialog.show(context, settings, onSaved = { renderCurrentSection() })
    }

    private fun showIptvDialog() {
        PlusTvView.showCustomListUrlDialog(context, settings) {
            renderCurrentSection()
        }
    }

    private fun pickLeapCloudCertFiles() {
        callbacks.onPickLeapCloudCertFiles { uris ->
            if (uris.isEmpty()) return@onPickLeapCloudCertFiles
            importLeapCloudCerts(uris, password = null)
        }
    }

    private fun importLeapCloudCerts(uris: List<Uri>, password: String?) {
        val sc = viewScope ?: return
        sc.launch {
            when (val res = UnitDirectCloud.importCertUris(context, uris, password)) {
                is UnitDirectCloud.CertImportResult.Success -> {
                    Toast.makeText(context, context.getString(R.string.qu_conn_cert_imported, res.label), Toast.LENGTH_LONG).show()
                    renderCurrentSectionPreservingScroll()
                }
                is UnitDirectCloud.CertImportResult.NeedsPassword -> {
                    showCertPasswordDialog(uris, wrongAttempt = false)
                }
                is UnitDirectCloud.CertImportResult.WrongPassword -> {
                    showCertPasswordDialog(uris, wrongAttempt = true)
                }
                is UnitDirectCloud.CertImportResult.Error -> {
                    AlertDialog.Builder(context)
                        .setTitle(R.string.qu_conn_cert_dialog_title)
                        .setMessage(res.message)
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                }
            }
        }
    }

    private fun showCertPasswordDialog(uris: List<Uri>, wrongAttempt: Boolean) {
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(u(20), u(12), u(20), u(4))
        }
        if (wrongAttempt) {
            box.addView(
                TextView(context).apply {
                    text = context.getString(R.string.qu_conn_cert_wrong_pw)
                    setTextColor(PanelFormat.RED)
                    setScaledTextSize(sf, 14f)
                },
            )
        }
        val pwEd = EditText(context).apply {
            hint = context.getString(R.string.qu_conn_cert_pw_hint)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        box.addView(pwEd)
        AlertDialog.Builder(context)
            .setTitle(R.string.qu_conn_cert_pw_title)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                importLeapCloudCerts(uris, pwEd.text?.toString())
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showLeapCloudLoginDialog() {
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(u(20), u(12), u(20), u(4))
        }
        box.addView(
            TextView(context).apply {
                text = context.getString(R.string.qu_conn_login_note)
                setScaledTextSize(sf, 13.5f)
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(10) },
        )
        val emailEd = EditText(context).apply {
            hint = context.getString(R.string.qu_conn_login_email_hint)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        }
        val passEd = EditText(context).apply {
            hint = context.getString(R.string.qu_conn_login_pass_hint)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        box.addView(emailEd)
        box.addView(passEd)
        AlertDialog.Builder(context)
            .setTitle(R.string.qu_conn_login_title)
            .setView(box)
            .setPositiveButton(R.string.qu_conn_sign_in) { _, _ ->
                val email = emailEd.text?.toString()?.trim().orEmpty()
                val pass = passEd.text?.toString().orEmpty()
                if (email.isBlank() || pass.isEmpty()) {
                    Toast.makeText(context, R.string.qu_conn_login_missing, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val sc = viewScope ?: return@setPositiveButton
                Toast.makeText(context, R.string.qu_conn_login_connecting, Toast.LENGTH_SHORT).show()
                sc.launch {
                    when (val res = UnitDirectCloud.signIn(context, email, pass)) {
                        is UnitDirectCloud.ActionResult.Ok -> {
                            Toast.makeText(context, R.string.qu_conn_login_ok, Toast.LENGTH_LONG).show()
                        }
                        is UnitDirectCloud.ActionResult.Error -> {
                            AlertDialog.Builder(context)
                                .setTitle(R.string.qu_conn_cloud_error_title)
                                .setMessage(res.message)
                                .setPositiveButton(android.R.string.ok, null)
                                .show()
                        }
                    }
                    renderCurrentSectionPreservingScroll()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showLeapCloudVehiclePicker(
        vehicles: List<UnitDirectCloud.DirectVehicle>,
        selectedVin: String,
    ) {
        val labels = vehicles.map { v ->
            val name = v.nickName.ifBlank { v.carType.uppercase().ifBlank { "Leapmotor" } }
            val tag = if (v.vin == selectedVin) " ✓" else ""
            val sharedTag = if (v.shared) " · " + context.getString(R.string.qu_conn_vehicle_shared) else ""
            "$name (${v.vin.takeLast(6)})$sharedTag$tag"
        }.toTypedArray()
        AlertDialog.Builder(context)
            .setTitle(R.string.qu_conn_vehicle_dialog_title)
            .setItems(labels) { _, which ->
                val chosen = vehicles.getOrNull(which) ?: return@setItems
                val sc = viewScope ?: return@setItems
                sc.launch {
                    UnitDirectCloud.selectVehicle(context, chosen.vin)
                    renderCurrentSectionPreservingScroll()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showLeapCloudSignOutDialog() {
        AlertDialog.Builder(context)
            .setTitle(R.string.qu_conn_signout_title)
            .setMessage(R.string.qu_conn_signout_msg)
            .setPositiveButton(R.string.qu_conn_signout_session) { _, _ ->
                UnitDirectCloud.signOut(context, alsoClearCert = false)
                Toast.makeText(context, R.string.qu_conn_signout_done, Toast.LENGTH_SHORT).show()
                renderCurrentSectionPreservingScroll()
            }
            .setNeutralButton(R.string.qu_conn_signout_all) { _, _ ->
                UnitDirectCloud.signOut(context, alsoClearCert = true)
                Toast.makeText(context, R.string.qu_conn_signout_all_done, Toast.LENGTH_SHORT).show()
                renderCurrentSectionPreservingScroll()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ------------------------------------------------------------------ UI builders

    private fun <T> pillGroupCard(
        title: String,
        subtitle: String?,
        options: List<Pair<T, String>>,
        selected: T,
        onSelect: (T) -> Unit,
    ): LinearLayout {
        if (rows != null) return row {
            rows.choice(it, title, subtitle, options.map { o -> o.second }, options.indexOfFirst { o -> o.first == selected }) { i -> onSelect(options[i].first) }
        }
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(u(16), u(12), u(16), u(12))
            background = cardBg()
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(9) }
        }
        card.addView(
            TextView(context).apply {
                text = InterfaceStyle.label(title)
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 17f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            },
        )
        if (!subtitle.isNullOrBlank()) {
            card.addView(
                TextView(context).apply {
                    text = subtitle
                    setTextColor(PanelFormat.DIM)
                    setScaledTextSize(sf, 13.5f)
                },
            )
        }
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for ((value, label) in options) {
            val active = value == selected
            val pill = TextView(context).apply {
                text = InterfaceStyle.label(label)
                setTextColor(if (active) PanelFormat.TAB_ACTIVE_TEXT else PanelFormat.DIM)
                setScaledTextSize(sf, 14.5f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(u(14), u(9), u(14), u(9))
                isClickable = true
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(u(16).toFloat())
                    if (active) setColor(PanelFormat.TAB_ACTIVE_BG)
                    else {
                        setColor(PanelFormat.SURFACE_HI)
                        setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
                    }
                }
                setOnClickListener { onSelect(value) }
            }
            row.addView(pill, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = u(6) })
        }
        card.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(10) })
        return card
    }

    private fun buildCategoryRow(iconId: String, title: String, sub: String, onClick: () -> Unit): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(12), u(11), u(12), u(11))
            isClickable = true
            setOnClickListener { onClick() }
        }
        val iv = ImageView(context).apply { setImageDrawable(PanelIcons.forNav(iconId)) }
        row.addView(iv, LayoutParams(u(32), u(32)).apply { marginEnd = u(10) })
        val col = LinearLayout(context).apply { orientation = VERTICAL }
        col.addView(
            TextView(context).apply {
                text = InterfaceStyle.label(title)
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 16f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
        )
        val subTv = TextView(context).apply {
            text = sub
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 12.5f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        navSubtitles.add(subTv)
        col.addView(subTv)
        row.addView(col, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    private fun toggleCard(
        iconId: String,
        title: String,
        subtitle: String,
        checked: Boolean,
        onToggle: (Boolean) -> Unit,
    ): LinearLayout {
        if (rows != null) return row { rows.switch(it, title, subtitle, checked, onToggle) }
        val card = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(16), u(12), u(16), u(12))
            background = cardBg()
            isClickable = true
            setOnClickListener { onToggle(!checked) }
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(9) }
        }
        val iv = ImageView(context).apply { setImageDrawable(PanelIcons.forNav(iconId)) }
        card.addView(iv, LayoutParams(u(36), u(36)).apply { marginEnd = u(14) })

        val textCol = LinearLayout(context).apply { orientation = VERTICAL }
        textCol.addView(
            TextView(context).apply {
                text = InterfaceStyle.label(title)
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 17f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            },
        )
        textCol.addView(
            TextView(context).apply {
                text = subtitle
                setTextColor(PanelFormat.DIM)
                setScaledTextSize(sf, 13.5f)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            },
        )
        card.addView(textCol, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = u(10) })

        val pill = TextView(context).apply {
            text = if (checked) "ON" else "OFF"
            setTextColor(if (checked) PanelFormat.TAB_ACTIVE_TEXT else PanelFormat.FAINT)
            setScaledTextSize(sf, 14.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(u(18), u(8), u(18), u(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(18).toFloat())
                setColor(if (checked) PanelFormat.TAB_ACTIVE_BG else PanelFormat.SURFACE_TOP)
                if (!checked) setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
            }
        }
        card.addView(pill)
        return card
    }

    private fun infoActionCard(
        iconId: String,
        title: String,
        subtitle: String,
        actionLabel: String,
        subtitleMaxLines: Int = 2,
        onClick: () -> Unit,
    ): LinearLayout {
        if (rows != null) return row { rows.action(it, title, subtitle, actionLabel, onClick) }
        val card = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(16), u(12), u(16), u(12))
            background = cardBg()
            isClickable = true
            setOnClickListener { onClick() }
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(9) }
        }
        val iv = ImageView(context).apply { setImageDrawable(PanelIcons.forNav(iconId)) }
        card.addView(iv, LayoutParams(u(36), u(36)).apply { marginEnd = u(14) })

        val textCol = LinearLayout(context).apply { orientation = VERTICAL }
        textCol.addView(
            TextView(context).apply {
                text = InterfaceStyle.label(title)
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 17f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            },
        )
        textCol.addView(
            TextView(context).apply {
                text = subtitle
                setTextColor(PanelFormat.DIM)
                setScaledTextSize(sf, 13.5f)
                maxLines = subtitleMaxLines
                ellipsize = TextUtils.TruncateAt.END
            },
        )
        card.addView(textCol, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = u(10) })

        card.addView(
            TextView(context).apply {
                text = actionLabel
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 14.5f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                setPadding(u(16), u(8), u(16), u(8))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(u(16).toFloat())
                    setColor(PanelFormat.SURFACE_HI)
                    setStroke(u(1).coerceAtLeast(1), PanelFormat.EDGE)
                }
            },
        )
        return card
    }

    private fun actionButtonCard(label: String, accent: Boolean, onClick: () -> Unit): View {
        if (rows == null) return panelButton(label, accent, onClick)
        return row(BUTTON) {
            it.addView(rows.button(label, accent, onClick), LayoutParams(LayoutParams.MATCH_PARENT, u(48)).apply { topMargin = u(8); bottomMargin = u(4) })
        }
    }

    private fun panelButton(label: String, accent: Boolean, onClick: () -> Unit): TextView = TextView(context).apply {
        text = InterfaceStyle.label(label)
        setTextColor(if (accent) PanelFormat.TAB_ACTIVE_TEXT else PanelFormat.TEXT)
        setScaledTextSize(sf, 16f)
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        gravity = Gravity.CENTER
        setPadding(u(18), u(13), u(18), u(13))
        isClickable = true
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = PanelLook.corner(u(16).toFloat())
            if (accent) setColor(PanelFormat.TAB_ACTIVE_BG)
            else {
                setColor(PanelFormat.SURFACE_HI)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.EDGE)
            }
        }
        setOnClickListener { onClick() }
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = u(4)
            bottomMargin = u(10)
        }
    }

    private fun sectionHeader(title: String): TextView = TextView(context).apply {
        if (embedded != null) visibility = View.GONE
        text = InterfaceStyle.label(title)
        setTextColor(PanelFormat.TEXT)
        setScaledTextSize(sf, 20f)
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(4) }
    }

    private fun sectionSub(desc: String): TextView = TextView(context).apply {
        if (embedded != null) visibility = View.GONE
        text = desc
        setTextColor(PanelFormat.DIM)
        setScaledTextSize(sf, 14f)
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(12) }
    }

    private fun cardBg(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = PanelLook.corner(u(16).toFloat())
        setColor(PanelFormat.SURFACE)
        setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
    }

    // ------------------------------------------------------------------ 5. Personalización (v0.1.6)

    /** Applies a personalisation change: palette, side rail and every panel are rebuilt. */
    private fun applyLook() {
        com.headqlink.unit.look.QonectaThemes.markPanelCustom(context)
        lastSection = Section.LOOK
        restoreScrollY = detailScroll.scrollY
        PanelTheme.syncFromSettings(context, settings)
        callbacks.onThemeChanged()
    }

    private fun lookCard(title: String, subtitle: String? = null): LinearLayout {
        if (rows != null) return rows.card(title).also { card ->
            if (!subtitle.isNullOrBlank()) card.addView(TextView(context).apply {
                text = subtitle
                setTextColor(cDim)
                setScaledTextSize(sf, 13.5f)
            })
        }
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(u(16), u(12), u(16), u(14))
            background = cardBg()
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(9) }
        }
        card.addView(
            TextView(context).apply {
                text = InterfaceStyle.label(title)
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 17f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            },
        )
        if (!subtitle.isNullOrBlank()) {
            card.addView(
                TextView(context).apply {
                    text = subtitle
                    setTextColor(PanelFormat.DIM)
                    setScaledTextSize(sf, 13.5f)
                },
            )
        }
        return card
    }

    private fun lookChip(label: String, active: Boolean, swatch: IntArray? = null, onClick: () -> Unit): LinearLayout =
        LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(u(10), u(9), u(10), u(9))
            isClickable = true
            setOnClickListener { onClick() }
            background = GradientDrawable().apply {
                cornerRadius = PanelLook.corner(u(14).toFloat())
                setColor(if (active) cChipOn else cChip)
                setStroke(u(if (active) 2 else 1).coerceAtLeast(1), if (active) cAccent else cOutline)
            }
            if (swatch != null) {
                addView(
                    View(context).apply {
                        background = if (swatch.size >= 2) {
                            GradientDrawable(GradientDrawable.Orientation.TL_BR, swatch).apply { shape = GradientDrawable.OVAL }
                        } else {
                            GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(swatch[0])
                                setStroke(u(1).coerceAtLeast(1), 0x88FFFFFF.toInt())
                            }
                        }
                    },
                    LayoutParams(u(20), u(20)).apply { marginEnd = u(7) },
                )
            }
            addView(
                TextView(context).apply {
                    text = InterfaceStyle.label(label)
                    setTextColor(if (!active) cDim else if (rows != null) cAccent else cText)
                    setScaledTextSize(sf, 13.5f)
                    typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
        }

    /** Adds [items] to [card] in rows of [perRow] equal-width cells. */
    private fun addGrid(card: LinearLayout, items: List<View>, perRow: Int) {
        items.chunked(perRow).forEach { rowItems ->
            val row = LinearLayout(context).apply { orientation = HORIZONTAL }
            rowItems.forEachIndexed { i, v ->
                row.addView(v, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { if (i < perRow - 1) marginEnd = u(6) })
            }
            repeat(perRow - rowItems.size) { row.addView(View(context), LayoutParams(0, 1, 1f)) }
            card.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(7) })
        }
    }

    private fun buildLookSection() {
        PanelLook.ensureLoaded(context)
        detailCol.addView(sectionHeader(context.getString(R.string.qx_look_header)))
        detailCol.addView(sectionSub(context.getString(R.string.qx_look_sub)))

        // 0. Whole themes and lettering for the panel only: the home screen has its own.
        val themeCard = lookCard(context.getString(R.string.ql_theme_title), context.getString(R.string.ql_theme_row_desc_panel))
        addGrid(
            themeCard,
            com.headqlink.unit.look.QonectaThemes.PANEL.map { t ->
                lookChip(context.getString(t.labelRes), PanelLook.themeId == t.id) {
                    com.headqlink.unit.look.QonectaThemes.applyToPanel(context, t)
                    applyLook()
                }
            },
            if (compactMode) 2 else 3,
        )
        themeCard.addView(
            TextView(context).apply {
                text = context.getString(R.string.ql_opt_font)
                setTextColor(cDim)
                setScaledTextSize(sf, 13.5f)
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(10) },
        )
        addGrid(
            themeCard,
            com.headqlink.unit.look.QFonts.ALL.map { f ->
                lookChip(context.getString(f.labelRes), PanelLook.fontId == f.id) {
                    PanelLook.setFontId(context, f.id)
                    applyLook()
                }
            },
            if (compactMode) 3 else 5,
        )
        detailCol.addView(themeCard)

        // 1. Accent colour
        val accentCard = lookCard(context.getString(R.string.qx_accent_card), context.getString(R.string.qx_accent_card_desc, PanelLook.PRESETS.size))
        val presetChips = PanelLook.PRESETS.map { p ->
            val active = PanelLook.customHue < 0f && PanelLook.presetId == p.id
            lookChip(PanelLook.presetLabel(context, p), active, intArrayOf(p.accentNight, p.accent2Night)) {
                PanelLook.selectPreset(context, p.id)
                applyLook()
            }
        }
        addGrid(accentCard, presetChips, if (compactMode) 2 else if (PanelLook.interfaceStyle) 3 else 4)
        accentCard.addView(
            TextView(context).apply {
                text = InterfaceStyle.label(if (PanelLook.customHue >= 0f) context.getString(R.string.qx_free_accent_set) else context.getString(R.string.qx_free_accent)).let { t -> if (rows != null) t.removePrefix("🌈").trim() else t }
                setTextColor(cDim)
                setScaledTextSize(sf, 13.5f)
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(10) },
        )
        accentCard.addView(
            com.headqlink.unit.extended.HueBarView(context, PanelLook.customHue) { hue ->
                PanelLook.setCustomHue(context, hue)
                applyLook()
            },
            LayoutParams(LayoutParams.MATCH_PARENT, u(40)).apply { topMargin = u(4) },
        )
        detailCol.addView(accentCard)

        // 2. Background
        val bgCard = lookCard(context.getString(R.string.qx_bg_card), context.getString(R.string.qx_bg_card_desc))
        val curBg = when {
            settings.extendedThemeMode == PanelTheme.MODE_AUTO -> "auto"
            settings.extendedThemeMode == PanelTheme.MODE_LIGHT -> "day"
            PanelLook.oledBlack -> "oled"
            else -> "night"
        }
        val bgChips = listOf("auto" to context.getString(R.string.qx_mode_auto), "night" to context.getString(R.string.qx_mode_night), "oled" to context.getString(R.string.qx_mode_oled), "day" to context.getString(R.string.qx_mode_day)).map { (id, label) ->
            lookChip(label, curBg == id) {
                settings.extendedThemeMode = when (id) {
                    "auto" -> PanelTheme.MODE_AUTO
                    "day" -> PanelTheme.MODE_LIGHT
                    else -> PanelTheme.MODE_DARK
                }
                // Automatic keeps the night style already chosen (C10 night or OLED black); it is
                // picked just below. Day has no black, so it leaves that choice alone too.
                if (id == "night" || id == "oled") PanelLook.setOledBlack(context, id == "oled")
                PanelLook.setPanelColor(context, 0)
                applyLook()
            }
        }
        addGrid(bgCard, bgChips, if (compactMode) 2 else 4)
        if (curBg == "auto") {
            // What Automatic shows at night: the usual C10 night or pure OLED black.
            bgCard.addView(
                TextView(context).apply {
                    text = context.getString(R.string.qx_mode_auto_night)
                    setTextColor(cDim)
                    setScaledTextSize(sf, 13.5f)
                },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(10) },
            )
            val nightChips = listOf(false to context.getString(R.string.qx_mode_night), true to context.getString(R.string.qx_mode_oled)).map { (oled, label) ->
                lookChip(label, PanelLook.oledBlack == oled) {
                    PanelLook.setOledBlack(context, oled)
                    applyLook()
                }
            }
            addGrid(bgCard, nightChips, 2)
        }
        bgCard.addView(
            TextView(context).apply {
                text = context.getString(R.string.qx_panel_color)
                setTextColor(cDim)
                setScaledTextSize(sf, 13.5f)
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(10) },
        )
        val swatchRow = WrapRowLayout(context, hGap = u(7), vGap = u(7))
        val allPanelColors = listOf(0) + PanelLook.PANEL_COLORS.toList()
        allPanelColors.forEach { c ->
            val sel = PanelLook.panelColor == c
            swatchRow.addView(
                TextView(context).apply {
                    gravity = Gravity.CENTER
                    text = if (c == 0) "✕" else ""
                    setTextColor(cDim)
                    setScaledTextSize(sf, 13f)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(if (c == 0) cChip else c)
                        setStroke(u(if (sel) 3 else 1).coerceAtLeast(1), if (sel) cAccent else 0x66FFFFFF)
                    }
                    setOnClickListener {
                        PanelLook.setPanelColor(context, c)
                        if (c != 0) {
                            // Text colours follow the panel: dark panel → night palette, light panel → day palette.
                            settings.extendedThemeMode = if (PanelLook.isDark(c)) PanelTheme.MODE_DARK else PanelTheme.MODE_LIGHT
                        }
                        applyLook()
                    }
                },
                LayoutParams(u(34), u(34)).apply { marginEnd = u(7) },
            )
        }
        bgCard.addView(swatchRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(6) })
        bgCard.addView(
            TextView(context).apply {
                text = context.getString(R.string.qx_panel_hue)
                setTextColor(cDim)
                setScaledTextSize(sf, 13.5f)
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(10) },
        )
        bgCard.addView(
            com.headqlink.unit.extended.HueBarView(context, -1f, saturation = 0.78f, value = 0.38f) { hue ->
                PanelLook.setPanelColor(context, PanelLook.fromHue(hue, 0.28f))
                settings.extendedThemeMode = PanelTheme.MODE_DARK
                applyLook()
            },
            LayoutParams(LayoutParams.MATCH_PARENT, u(40)).apply { topMargin = u(4) },
        )
        bgCard.addView(
            TextView(context).apply {
                text = context.getString(R.string.qx_darken, PanelLook.darkenPct.toString())
                setTextColor(cDim)
                setScaledTextSize(sf, 13.5f)
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(10) },
        )
        addGrid(
            bgCard,
            listOf(0, 20, 40, 60, 80).map { pct ->
                lookChip(if (pct == 0) context.getString(R.string.qx_none) else "$pct %", PanelLook.darkenPct == pct) {
                    PanelLook.setDarkenPct(context, pct)
                    applyLook()
                }
            },
            5,
        )
        detailCol.addView(bgCard)

        // 3. Size, cards and corners
        val styleCard = lookCard(context.getString(R.string.qx_style_card), context.getString(R.string.qx_style_card_desc))
        addGrid(
            styleCard,
            listOf(92 to context.getString(R.string.qx_size_compact), 100 to context.getString(R.string.qx_size_normal), 110 to context.getString(R.string.qx_size_big), 120 to context.getString(R.string.qx_size_xxl)).map { (pct, label) ->
                lookChip(label, PanelLook.uiScalePct == pct) {
                    PanelLook.setUiScalePct(context, pct)
                    applyLook()
                }
            },
            if (compactMode) 2 else 4,
        )
        addGrid(
            styleCard,
            listOf(
                PanelLook.BORDER_STANDARD to context.getString(R.string.qx_border_std),
                PanelLook.BORDER_NEON to context.getString(R.string.qx_border_neon),
                PanelLook.BORDER_NONE to context.getString(R.string.qx_border_none),
            ).map { (st, label) ->
                lookChip(label, PanelLook.borderStyle == st) {
                    PanelLook.setBorderStyle(context, st)
                    applyLook()
                }
            },
            3,
        )
        addGrid(
            styleCard,
            listOf(
                PanelLook.CORNER_ROUNDED to context.getString(R.string.qx_corner_rounded),
                PanelLook.CORNER_SPORT to context.getString(R.string.qx_corner_sport),
                PanelLook.CORNER_CAPSULE to context.getString(R.string.qx_corner_capsule),
            ).map { (cs, label) ->
                lookChip(label, PanelLook.cornerStyle == cs) {
                    PanelLook.setCornerStyle(context, cs)
                    applyLook()
                }
            },
            3,
        )
        detailCol.addView(styleCard)

        // 4. Paint: the 3D C10, or the photo of the models that have it in black (B10)
        val family = com.headqlink.unit.extended.CarPhotoStore.familyFor(
            com.headqlink.unit.extended.CarPhotoStore.state(context).modelKey,
            com.headqlink.unit.extended.ChargeLogEngine.resolveProfile(
                settings.c10Variant,
                com.headqlink.unit.extended.SafeLeapBatteryProbe.snapshot.value.nominalBatteryKwh,
                com.headqlink.unit.extended.SafeLeapBatteryProbe.snapshot.value.isReev,
            ).modelFamily,
        )
        if (family == "c10") {
            val paintCard = lookCard(context.getString(R.string.qx_paint_card), context.getString(R.string.qx_paint_card_desc))
            val curPaint = settings.car3dColor.lowercase(Locale.ROOT)
            addGrid(
                paintCard,
                PanelLook.PAINTS.map { p ->
                    lookChip(PanelLook.paintLabel(context, p), curPaint == p.hex3d, intArrayOf(p.swatch)) {
                        settings.car3dColor = p.hex3d
                        applyLook()
                    }
                },
                3,
            )
            detailCol.addView(paintCard)
        } else if (com.headqlink.unit.extended.CarPhotoStore.hasBlackPhoto(family)) {
            val black = com.headqlink.unit.extended.CarPhotoStore.PAINT_BLACK
            val photoCard = lookCard(
                context.getString(R.string.qx_paint_photo_card, family.uppercase(Locale.ROOT)),
                context.getString(R.string.qx_paint_photo_card_desc),
            )
            addGrid(
                photoCard,
                listOf(
                    "" to context.getString(R.string.qx_paint_original),
                    black to context.getString(R.string.qx_paint_deep_black),
                ).map { (id, label) ->
                    lookChip(label, settings.carPhotoPaint == id, intArrayOf(if (id == black) 0xFF000000.toInt() else 0xFF7E93AB.toInt())) {
                        settings.carPhotoPaint = id
                        applyLook()
                    }
                },
                3,
            )
            detailCol.addView(photoCard)
        }

        // 5. Night Panel
        detailCol.addView(
            toggleCard(
                iconId = PanelIcons.ID_SETTINGS,
                title = "🌙 Night Panel",
                subtitle = context.getString(R.string.qx_night_panel_desc),
                checked = PanelLook.nightPanelOn,
            ) { next ->
                PanelLook.setNightPanel(context, next)
                lastSection = Section.LOOK
                restoreScrollY = detailScroll.scrollY
                callbacks.onNightPanelChanged()
                renderCurrentSectionPreservingScroll()
            },
        )
        detailCol.addView(
            toggleCard(
                iconId = PanelIcons.ID_SETTINGS,
                title = context.getString(R.string.qx_night_auto),
                subtitle = context.getString(R.string.qx_night_auto_desc),
                checked = PanelLook.nightPanelAuto,
            ) { next ->
                PanelLook.setNightPanelAuto(context, next)
                renderCurrentSectionPreservingScroll()
            },
        )

        // 6. Ambient
        val ambCard = lookCard(context.getString(R.string.qx_ambient), context.getString(R.string.qx_ambient_desc))
        addGrid(
            ambCard,
            listOf(
                PanelLook.AMBIENT_AQUARIUM to context.getString(R.string.qx_amb_aquarium),
                PanelLook.AMBIENT_CLOCK to context.getString(R.string.qx_amb_clock),
                PanelLook.AMBIENT_NEBULA to context.getString(R.string.qx_amb_nebula),
            ).map { (m, label) ->
                lookChip(label, PanelLook.ambientMode == m) {
                    PanelLook.setAmbientMode(context, m)
                    renderCurrentSectionPreservingScroll()
                }
            },
            3,
        )
        val stage = android.widget.FrameLayout(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = PanelLook.corner(u(18).toFloat())
                setColor(0xFF04070B.toInt())
            }
            clipToOutline = true
        }
        stage.addView(ambientView(), android.widget.FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        ambCard.addView(stage, LayoutParams(LayoutParams.MATCH_PARENT, u(if (compactMode) 200 else 280)).apply { topMargin = u(8) })
        ambCard.addView(
            actionButtonCard(context.getString(R.string.qx_fullscreen), accent = true) { showAmbientFullscreen() }.apply {
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(8) }
            },
        )
        detailCol.addView(ambCard)

        detailCol.addView(
            actionButtonCard(context.getString(R.string.qx_reset_look), accent = false) {
                PanelLook.resetAll(context)
                settings.extendedThemeMode = PanelTheme.MODE_DARK
                applyLook()
            },
        )
    }

    private fun ambientView(): View = when (PanelLook.ambientMode) {
        PanelLook.AMBIENT_CLOCK -> com.headqlink.unit.extended.AmbientClockView(context)
        PanelLook.AMBIENT_NEBULA -> com.headqlink.unit.extended.AmbientNebulaView(context)
        else -> AquariumGameView(context).apply { post { setActive(true) } }
    }

    private fun showAmbientFullscreen() {
        val dialog = android.app.Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = android.widget.FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }
        val v = ambientView()
        root.addView(v, android.widget.FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        root.addView(
            TextView(context).apply {
                text = context.getString(R.string.qx_back_look)
                setTextColor(Color.WHITE)
                setScaledTextSize(sf, 15f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                setPadding(u(16), u(9), u(16), u(9))
                background = GradientDrawable().apply {
                    cornerRadius = u(999).toFloat()
                    setColor(0xCC061318.toInt())
                    setStroke(u(2), PanelFormat.ACCENT)
                }
                setOnClickListener { dialog.dismiss() }
            },
            android.widget.FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
                leftMargin = u(16)
                topMargin = u(14)
            },
        )
        dialog.setContentView(root)
        dialog.setOnDismissListener { (v as? AquariumGameView)?.setActive(false) }
        dialog.show()
    }

    private fun u(v: Int): Int = (v * sf).roundToInt()

    private companion object {
        const val ROW = "row"
        const val BUTTON = "button"

        /** Section and scroll to show again after the panels are rebuilt for a personalisation change. */
        @Volatile var lastSection: Section = Section.SIDEBAR
        @Volatile var restoreScrollY: Int = 0

        /**
         * Rows shown when a section sits inside «Ajustes Qonecta» (empty set = all of them): only those it does not
         * already have, so no option is lost and none is there twice.
         */
        val EMBEDDED_ROWS: Map<Section, Set<String>> = mapOf(
            Section.CONNECTION to setOf("cloud"),
            Section.DISPLAY_CAR to setOf("autosplit_tab", "route_overlay", "maps_battery", "carplay_battery", "demo", "price"),
            Section.LOOK to emptySet(),
            Section.SERVICES to setOf("adblock", "ha", "iptv", "car_probe", "car_review", "lab"),
            Section.SIDEBAR to emptySet(),
        )

        const val REQ_CAMERA_TEST = 4711
    }
}
