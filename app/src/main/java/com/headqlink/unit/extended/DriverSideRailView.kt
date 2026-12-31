package com.headqlink.unit.extended

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Typeface
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import com.headqlink.unit.extended.plus.PlusPhoneBatteryBus
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Barra lateral vertical completa y personalizable de **Qonecta Unit+** (estilo Qonecta+):
 * **Auto · Coche · Radio · TV · Web · Juegos · Karaoke · Guía · Casa** + **Dividir 50/50** /
 * **Cambiar ⇄**, **Ajustes Qonecta**, Expandir y badge vivo de batería/temperatura.
 * El usuario puede activar o desactivar cualquier sección desde **Ajustes › Barra lateral**.
 */
class DriverSideRailView(
    context: Context,
    private var panelRight: Boolean = false,
) : FrameLayout(context) {

    enum class Tab { AUTO, CAR, RADIO, TV, WEB, GAMES, KARAOKE, GUIDE, HOME, SETTINGS,
        /** «Mis apps»: other apps running inside Unit+. */
        APPS,
    }

    interface Callbacks {
        fun onSelectTab(tab: Tab)
        fun onToggleExpanded()
        fun onOpenSettings()
        fun onToggleSplit() = Unit
        fun onSwapSplit() = Unit
        /** Split view: next share between Android Auto and the panel (50:50, 60:40, 70:30). */
        fun onCycleSplitShare() = Unit
        /** Long press on ⚙: Night Panel on/off. */
        fun onToggleNightPanel() = Unit
        /** The exit button: leave the projection (only shown where [setExitVisible] turned it on). */
        fun onExitProjection() = Unit
    }

    var callbacks: Callbacks? = null

    private val sf = PanelScale.factor(context)
    private val dividerView: View
    private val contentCol: LinearLayout
    private val navListCol: LinearLayout

    /** «Qonecta Interface» gives the rows more air; it goes back to the usual height when the tabs do not fit. */
    private var roomyRows = true
    /** Taken from each row, above and below, until every tab fits. */
    private var fitInset = 0

    private val navRows = LinkedHashMap<Tab, NavItemRow>()
    private val splitRow: NavItemRow
    private val swapRow: NavItemRow
    private val shareRow: NavItemRow
    private var splitSharePct: Int = SplitShare.EVEN
    private val settingsRow: NavItemRow
    private val exitRow: NavItemRow
    private val expandRow: NavItemRow
    private val footerBadge: TextView

    private var currentTab: Tab = Tab.AUTO
    private var isExpanded: Boolean = false
    private var splitSupported: Boolean = false
    private var splitEnabledInSettings: Boolean = true
    private var splitActive: Boolean = false
    private var autoHideLeisureInMotion: Boolean = false
    private var playOnlyMode: Boolean = false
    private var isDrivingNow: Boolean = false
    private val userVisibleTabs = HashMap<Tab, Boolean>()
    private var lastSnapshot: SafeLeapBatteryProbe.VehicleSnapshot? = null
    private var customRailBgColor: Int? = null
    private var customRailAccentColor: Int? = null
    private var effectiveDarkSurface: Boolean = PanelFormat.isNight
    private var effectiveTextColor: Int = PanelFormat.TEXT
    private var effectiveDimColor: Int = PanelFormat.DIM
    private var phoneBatteryReceiverRegistered: Boolean = false

    private val phoneBatteryListener: () -> Unit = {
        post { refreshFooterBadge() }
    }

    private val btBatteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED" -> {
                    val lvl = intent.getIntExtra("android.bluetooth.device.extra.BATTERY_LEVEL", -1)
                    PlusPhoneBatteryBus.handleBluetoothIntentAction(intent.action, lvl, true)
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    PlusPhoneBatteryBus.probeBluetoothOnce(ctx, force = true)
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    PlusPhoneBatteryBus.handleBluetoothIntentAction(intent.action, null, false)
                }
            }
        }
    }

    init {
        setBackgroundColor(PanelFormat.RAIL_BG)
        isClickable = true
        isFocusable = false

        contentCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(u(6), u(10), u(6), u(10))
        }
        addView(contentCol, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        dividerView = View(context).apply {
            setBackgroundColor(PanelFormat.RAIL_DIVIDER)
        }
        addView(
            dividerView,
            LayoutParams(u(1).coerceAtLeast(1), LayoutParams.MATCH_PARENT, if (panelRight) Gravity.START else Gravity.END),
        )

        val navScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = false
        }
        navListCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val tabSpecs = listOf(
            Triple(Tab.AUTO, PanelIcons.ID_AA, R.string.qu_ext_nav_auto),
            Triple(Tab.CAR, PanelIcons.ID_CAR, R.string.qu_ext_nav_car),
            Triple(Tab.RADIO, PanelIcons.ID_RADIO, R.string.qu_plus_nav_radio),
            Triple(Tab.TV, PanelIcons.ID_TV, R.string.qu_plus_nav_tv),
            Triple(Tab.WEB, PanelIcons.ID_WEB, R.string.qu_plus_nav_web),
            Triple(Tab.GAMES, PanelIcons.ID_GAMES, R.string.qu_plus_nav_games),
            Triple(Tab.KARAOKE, PanelIcons.ID_KARAOKE, R.string.qu_plus_nav_karaoke),
            Triple(Tab.GUIDE, PanelIcons.ID_GUIDE, R.string.qu_plus_nav_guide),
            Triple(Tab.HOME, PanelIcons.ID_HOME, R.string.qu_plus_nav_home),
        )
        for ((tab, iconId, labelRes) in tabSpecs) {
            val row = NavItemRow(
                context = context,
                iconId = iconId,
                label = context.getString(labelRes),
                onClick = { callbacks?.onSelectTab(tab) },
            )
            navRows[tab] = row
            navListCol.addView(
                row.root,
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = u(5)
                },
            )
        }
        val apps = NavItemRow(context, PanelIcons.ID_APPS, context.getString(R.string.qg_apps)) { callbacks?.onSelectTab(Tab.APPS) }
        navRows[Tab.APPS] = apps
        // Second, right below Android Auto: last of all it fell below the fold.
        navListCol.addView(apps.root, 1, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(5) })
        navScroll.addView(navListCol, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        contentCol.addView(navScroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        contentCol.addView(
            View(context).apply { setBackgroundColor(0x1EFFFFFF) },
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, u(1).coerceAtLeast(1)).apply {
                topMargin = u(5)
                bottomMargin = u(5)
            },
        )

        splitRow = NavItemRow(
            context = context,
            iconId = PanelIcons.ID_SPLIT,
            label = context.getString(R.string.qu_plus_nav_split),
            onClick = { callbacks?.onToggleSplit() },
        ).apply { root.visibility = View.GONE }

        swapRow = NavItemRow(
            context = context,
            iconId = PanelIcons.ID_SWAP,
            label = context.getString(R.string.qu_plus_nav_swap),
            onClick = { callbacks?.onSwapSplit() },
        ).apply { root.visibility = View.GONE }

        shareRow = NavItemRow(
            context = context,
            iconId = PanelIcons.shareId(SplitShare.EVEN),
            label = context.getString(R.string.qu_plus_nav_share, SplitShare.label(SplitShare.EVEN)),
            onClick = { callbacks?.onCycleSplitShare() },
        ).apply { root.visibility = View.GONE }

        settingsRow = NavItemRow(
            context = context,
            iconId = PanelIcons.ID_SETTINGS,
            label = context.getString(R.string.core_btn_settings),
            onClick = { callbacks?.onOpenSettings() },
        )
        settingsRow.root.setOnLongClickListener {
            callbacks?.onToggleNightPanel()
            true
        }
        // Leaving Android Auto used to be only the back key or a two-finger swipe, which nobody
        // finds: a button in plain sight (forum #187). Hidden unless the host can leave.
        exitRow = NavItemRow(
            context = context,
            iconId = PanelIcons.ID_EXIT,
            label = context.getString(R.string.qu_plus_nav_exit),
            onClick = { callbacks?.onExitProjection() },
        ).apply { root.visibility = View.GONE }
        expandRow = NavItemRow(
            context = context,
            iconId = PanelIcons.ID_EXPAND,
            label = context.getString(R.string.qu_ext_collapse),
            onClick = { callbacks?.onToggleExpanded() },
        )

        contentCol.addView(splitRow.root, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = u(4)
        })
        contentCol.addView(swapRow.root, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = u(4)
        })
        contentCol.addView(shareRow.root, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = u(4)
        })
        contentCol.addView(settingsRow.root, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = u(4)
        })
        contentCol.addView(exitRow.root, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = u(4)
        })
        contentCol.addView(expandRow.root, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = u(6)
        })

        footerBadge = TextView(context).apply {
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 14f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            text = "📱 ${PanelFormat.NONE}"
            isClickable = true
            setOnClickListener { callbacks?.onSelectTab(Tab.CAR) }
        }
        contentCol.addView(footerBadge, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        applyVisualState()
        lastSnapshot?.let { updateTelemetry(it) }
        refreshFooterBadge()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        PlusPhoneBatteryBus.addListener(phoneBatteryListener)
        if (!phoneBatteryReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED")
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.registerReceiver(btBatteryReceiver, filter, Context.RECEIVER_EXPORTED)
                } else {
                    context.registerReceiver(btBatteryReceiver, filter)
                }
                phoneBatteryReceiverRegistered = true
            }
        }
        PlusPhoneBatteryBus.probeBluetoothOnce(context)
        refreshFooterBadge()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // The last tab must never fall below the fold (it did with the exit button on a short screen).
        val window = (navListCol.parent as? View)?.height ?: return
        if (window <= 0 || navListCol.height <= window) return
        if (roomyRows && PanelLook.interfaceStyle && !PanelLook.brisa) {
            roomyRows = false
            post { applyVisualState() }
        } else if (fitInset < rowPad()) {
            val excess = navListCol.height - window
            fitInset += (excess / (2 * navListCol.childCount.coerceAtLeast(1)) + 1)
            post { applyVisualState() }
        }
    }

    override fun onDetachedFromWindow() {
        PlusPhoneBatteryBus.removeListener(phoneBatteryListener)
        if (phoneBatteryReceiverRegistered) {
            runCatching { context.unregisterReceiver(btBatteryReceiver) }
            phoneBatteryReceiverRegistered = false
        }
        super.onDetachedFromWindow()
    }

    /** Aplica al instante qué secciones eligió mostrar u ocultar el usuario y los colores personalizados de la barra. */
    fun applyVisibilityFromSettings(settings: Settings) {
        for ((tab, _) in navRows) {
            userVisibleTabs[tab] = (tab == Tab.AUTO) || settings.isRailTabVisible(tab.name)
        }
        splitEnabledInSettings = settings.railSplitButtonEnabled
        autoHideLeisureInMotion = settings.autoHideLeisureWhileDriving
        playOnlyMode = settings.playOnlyMode
        customRailBgColor = parseHexOrNull(settings.extendedRailColorHex)
        customRailAccentColor = parseHexOrNull(settings.extendedRailAccentHex)
        refreshTabVisibilities()
        applyTheme()
    }

    /** Actualiza los colores de la barra lateral tras cambiar entre tema Oscuro/Día o color personalizado. */
    fun applyTheme() {
        val bg = customRailBgColor ?: PanelFormat.RAIL_BG
        val isDarkRail = isDarkColor(bg)
        effectiveDarkSurface = isDarkRail
        effectiveTextColor = if (customRailBgColor != null) {
            if (isDarkRail) 0xFFF1F6FA.toInt() else 0xFF0F1A24.toInt()
        } else {
            PanelFormat.TEXT
        }
        effectiveDimColor = if (customRailBgColor != null) {
            if (isDarkRail) 0xFFB8C9DA.toInt() else 0xFF3E4E60.toInt()
        } else {
            PanelFormat.DIM
        }
        val divCol = if (customRailBgColor != null) {
            if (isDarkRail) 0x29FFFFFF else 0x26000000
        } else {
            PanelFormat.RAIL_DIVIDER
        }
        setBackgroundColor(bg)
        dividerView.setBackgroundColor(divCol)
        applyVisualState()
        lastSnapshot?.let { updateTelemetry(it) }
    }

    private fun parseHexOrNull(raw: String): Int? {
        val clean = raw.trim()
        if (!clean.matches(Regex("^#[0-9a-fA-F]{6}$"))) return null
        return runCatching { android.graphics.Color.parseColor(clean) }.getOrNull()
    }

    private fun isDarkColor(color: Int): Boolean {
        val r = android.graphics.Color.red(color)
        val g = android.graphics.Color.green(color)
        val b = android.graphics.Color.blue(color)
        val luma = 0.299 * r + 0.587 * g + 0.114 * b
        return luma < 145.0
    }

    private fun refreshTabVisibilities() {
        for ((tab, row) in navRows) {
            val userAllowed = userVisibleTabs[tab] ?: true
            val hiddenByPlayMode = playOnlyMode && tab == Tab.AUTO
            // TV stays while driving: the passenger may watch it on their half of the screen.
            val hiddenByMotion = autoHideLeisureInMotion && isDrivingNow && tab == Tab.GAMES
            row.root.visibility = if (userAllowed && !hiddenByPlayMode && !hiddenByMotion) View.VISIBLE else View.GONE
        }
    }

    fun setState(
        tab: Tab,
        expanded: Boolean,
        rightSide: Boolean = panelRight,
        splitSupported: Boolean = this.splitSupported,
        splitActive: Boolean = this.splitActive,
        splitSharePct: Int = this.splitSharePct,
    ) {
        val sideChanged = rightSide != panelRight
        panelRight = rightSide
        currentTab = tab
        if (isExpanded != expanded || this.splitActive != splitActive) {
            roomyRows = true
            fitInset = 0
        }
        isExpanded = expanded
        this.splitSupported = splitSupported
        this.splitActive = splitActive
        this.splitSharePct = SplitShare.valid(splitSharePct)
        if (sideChanged) {
            val lp = dividerView.layoutParams as LayoutParams
            lp.gravity = if (panelRight) Gravity.START else Gravity.END
            dividerView.layoutParams = lp
        }
        applyVisualState()
        lastSnapshot?.let { updateTelemetry(it) }
    }

    /** Shows the exit button; only a host that can leave the projection turns it on. */
    fun setExitVisible(visible: Boolean) {
        val target = if (visible) View.VISIBLE else View.GONE
        if (exitRow.root.visibility != target) {
            exitRow.root.visibility = target
        }
    }

    fun setExpandVisible(visible: Boolean) {
        val target = if (visible) View.VISIBLE else View.GONE
        if (expandRow.root.visibility != target) {
            expandRow.root.visibility = target
        }
    }

    fun setRadioPlaying(playing: Boolean) {
        navRows[Tab.RADIO]?.tile?.liveBadge = playing
    }

    fun updateTelemetry(snap: SafeLeapBatteryProbe.VehicleSnapshot) {
        lastSnapshot = snap
        val lowBattery = snap.hasBatteryData && snap.socPct < PanelFormat.LOW_PCT
        navRows[Tab.CAR]?.tile?.alert = lowBattery

        val movingNow = !snap.isDemo && !snap.speedKmh.isNaN() && snap.speedKmh >= 10.0
        if (movingNow != isDrivingNow) {
            isDrivingNow = movingNow
            if (autoHideLeisureInMotion) refreshTabVisibilities()
        }

        refreshFooterBadge()
    }

    private fun refreshFooterBadge() {
        val snap = lastSnapshot
        val locale = Locale.getDefault()
        val phonePct = PlusPhoneBatteryBus.effectiveLevelPct()
        val phonePart = if (phonePct != null) "$phonePct%" else PanelFormat.NONE
        val phoneIcon = if (phonePct != null && PlusPhoneBatteryBus.isCharging()) "⚡" else if (PanelLook.interfaceStyle) "" else "📱"

        val rawExt = snap?.effectiveExteriorTempC ?: Double.NaN
        val effectiveExt = if (!rawExt.isNaN()) rawExt else com.headqlink.unit.extended.plus.PlusWeatherBus.latestTempC
        val frostPrefix = if (!effectiveExt.isNaN() && effectiveExt <= 3.0) "❄️" else ""
        val extPart = if (!effectiveExt.isNaN()) "$frostPrefix${PanelFormat.number(effectiveExt, locale)}°" else null

        val badgeText = when {
            isExpanded && extPart != null -> "$phoneIcon $phonePart · $extPart"
            isExpanded -> "$phoneIcon $phonePart"
            extPart != null -> "$phoneIcon$phonePart\n$extPart"
            else -> "$phoneIcon$phonePart"
        }
        if (PanelLook.interfaceStyle) {
            footerBadge.setCompoundDrawablesWithIntrinsicBounds(
                if (isExpanded && phoneIcon.isEmpty()) R.drawable.ql_phone else 0, 0, 0, 0)
            footerBadge.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(effectiveDimColor)
        }
        if (footerBadge.text?.toString() != badgeText) {
            footerBadge.text = badgeText
        }
        footerBadge.setTextColor(
            if (phonePct != null) PanelFormat.levelColor(phonePct.toDouble()) else effectiveDimColor,
        )
    }

    private fun applyVisualState() {
        val padH = if (isExpanded) u(10) else u(5)
        contentCol.setPadding(padH, u(8), padH, u(8))

        footerBadge.setTextSize(TypedValue.COMPLEX_UNIT_PX, if (isExpanded) 15.5f * sf else (13.5f * sf).coerceAtMost(24f))

        for ((tab, row) in navRows) {
            row.apply(selected = currentTab == tab, expanded = isExpanded, panelRight = panelRight)
        }
        val showSplitBtn = !playOnlyMode && splitSupported && splitEnabledInSettings
        splitRow.root.visibility = if (showSplitBtn) View.VISIBLE else View.GONE
        splitRow.apply(selected = splitActive, expanded = isExpanded, panelRight = panelRight)
        swapRow.root.visibility = if (showSplitBtn && splitActive) View.VISIBLE else View.GONE
        swapRow.apply(selected = false, expanded = isExpanded, panelRight = panelRight)
        shareRow.root.visibility = swapRow.root.visibility
        shareRow.setIconId(PanelIcons.shareId(splitSharePct))
        shareRow.setLabel(context.getString(R.string.qu_plus_nav_share, SplitShare.label(splitSharePct)))
        shareRow.apply(selected = false, expanded = isExpanded, panelRight = panelRight)
        settingsRow.apply(selected = currentTab == Tab.SETTINGS, expanded = isExpanded, panelRight = panelRight)
        exitRow.apply(selected = false, expanded = isExpanded, panelRight = panelRight)
        expandRow.setIconId(if (isExpanded) PanelIcons.ID_COLLAPSE else PanelIcons.ID_EXPAND)
        expandRow.apply(selected = false, expanded = isExpanded, panelRight = panelRight)
    }

    private inner class NavItemRow(
        context: Context,
        iconId: String,
        label: String,
        onClick: () -> Unit,
    ) {
        var tile: PanelIcons.Tile = PanelIcons.forNav(iconId)
            private set

        val root: LinearLayout
        private val iconView: ImageView
        private val textView: TextView

        init {
            root = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                isFocusable = false
                setOnClickListener { onClick() }
            }

            iconView = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageDrawable(tile)
            }

            textView = TextView(context).apply {
                text = label
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 16f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }

            val iconSize = u(28).coerceIn(36, 52)
            root.addView(iconView, LinearLayout.LayoutParams(iconSize, iconSize))
            root.addView(textView, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = u(10)
            })
        }

        fun setLabel(text: String) {
            if (textView.text.toString() != text) textView.text = text
            root.contentDescription = text
        }

        fun setIconId(newId: String) {
            if (tile.id == newId) return
            tile = PanelIcons.forNav(newId)
            iconView.setImageDrawable(tile)
        }

        fun apply(selected: Boolean, expanded: Boolean, panelRight: Boolean) {
            tile.selected = selected
            tile.darkSurface = effectiveDarkSurface
            root.gravity = if (expanded) Gravity.CENTER_VERTICAL or Gravity.START else Gravity.CENTER
            val padStart = if (expanded) u(10) else u(4)
            val padEnd = if (expanded) u(10) else u(4)
            val padV = (rowPad() - fitInset).coerceAtLeast(0)
            root.setPadding(padStart, padV, padEnd, padV)

            val iconSize = if (expanded) u(28).coerceIn(36, 52) else u(30).coerceIn(40, 56)
            val ilp = iconView.layoutParams as LinearLayout.LayoutParams
            if (ilp.width != iconSize || ilp.height != iconSize) {
                ilp.width = iconSize
                ilp.height = iconSize
                iconView.layoutParams = ilp
            }

            textView.visibility = if (expanded) View.VISIBLE else View.GONE
            textView.setTextColor(if (selected && PanelLook.interfaceStyle && customRailAccentColor == null && effectiveDarkSurface == PanelFormat.isNight)
                PanelFormat.ACCENT else if (selected) effectiveTextColor else effectiveDimColor)
            textView.typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", if (selected) Typeface.BOLD else Typeface.NORMAL)

            root.background = if (selected) {
                PanelIcons.activePill(
                    dark = effectiveDarkSurface,
                    panelRight = panelRight,
                    customAccent = customRailAccentColor ?: PanelLook.railAccentOrNull(),
                )
            } else null
        }
    }

    private fun rowPad(): Int = u(if (PanelLook.brisa || (PanelLook.interfaceStyle && roomyRows)) 7 else 5)

    private fun u(v: Int): Int = (v * sf).roundToInt()
}
