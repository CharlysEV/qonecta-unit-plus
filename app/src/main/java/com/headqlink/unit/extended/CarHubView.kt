package com.headqlink.unit.extended

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import kotlin.math.roundToInt

/**
 * Contenedor unificado de la sección «Coche» de **Qonecta Unit+** (estilo Qonecta+ completo):
 * barra superior con las 6 pestañas en píldora (**Ruta · Conducción · Viajes · Instrumentos ·
 * Eficiencia · Estado**) + estado de conexión AutoSDK/DEMO a la derecha, escalado con [PanelScale]
 * y compatible tanto a pantalla completa como en modo Pantalla Dividida 50/50.
 */
class CarHubView(
    context: Context,
    private val settings: Settings,
    private val onVariantChanged: () -> Unit = {},
) : LinearLayout(context) {

    /** INSTRUMENTS is kept only so old links and the remembered tab still open: it is now part of DRIVE. */
    enum class SubTab { ROUTE, DRIVE, TRIPS, CHARGES, INSTRUMENTS, EFFICIENCY, STATUS;
        fun canonical(): SubTab = if (this == INSTRUMENTS) DRIVE else this
    }

    private val sf = PanelScale.factor(context)

    private val activePill = View(context)
    private val tabsScroll = HorizontalScrollView(context)
    private val body = FrameLayout(context)
    private var sliding = false

    private val tabButtons = LinkedHashMap<SubTab, TextView>()
    private val connPillView: TextView

    private val routeTab: CarRouteTabView
    private val tripsTab: CarTripsTabView
    private val chargesTab: CarChargesTabView
    private val instrumentsTab: CarInstrumentsTabView
    private val efficiencyTab: CarEfficiencyTabView
    private val statusTab: CarStatusView

    // #112: reopen on the sub-tab the driver left (e.g. the speedometer), not always on Status.
    var currentTab: SubTab = ExtendedLayoutMemory.carSubTab?.canonical() ?: SubTab.STATUS
        private set

    private var hostVisible = false
    private var compactMode = false
    private var lastSnapshot: SafeLeapBatteryProbe.VehicleSnapshot? = null

    init {
        orientation = VERTICAL
        setBackgroundColor(PanelFormat.BG)
        setPadding(u(16), u(12), u(16), u(14))
        isClickable = true
        isFocusable = false

        val topBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        tabsScroll.apply {
            isHorizontalScrollBarEnabled = true
            isScrollbarFadingEnabled = false
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength(u(18))
            setPadding(0, 0, 0, u(5))
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val tabsRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val specs = listOf(
            SubTab.ROUTE to R.string.qu_plus_tab_route,
            SubTab.DRIVE to R.string.qu_ext_tab_drive,
            SubTab.TRIPS to R.string.qu_ext_tab_trips,
            SubTab.CHARGES to R.string.qu_plus_tab_charges,
            SubTab.EFFICIENCY to R.string.qu_ext_tab_efficiency,
            SubTab.STATUS to R.string.qu_ext_tab_status,
        )

        for ((tab, resId) in specs) {
            val pill = TextView(context).apply {
                text = context.getString(resId)
                setScaledTextSize(sf, 16f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                setSingleLine()
                setPadding(u(12), u(9), u(12), u(9))
                isClickable = true
                isFocusable = false
                setOnClickListener { selectTab(tab) }
            }
            tabButtons[tab] = pill
            tabsRow.addView(pill, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = u(8)
            })
        }
        activePill.cockpitSurface(sf, PanelFormat.TAB_ACTIVE_BG, 24)
        activePill.elevation = 0f
        val strip = FrameLayout(context)
        // Alto fijo: MATCH_PARENT aquí estira la tira (y la barra) hasta el alto del panel. positionPill le da el del botón.
        strip.addView(activePill, FrameLayout.LayoutParams(1, 1))
        strip.addView(tabsRow)
        tabsScroll.addView(strip)
        tabsScroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (!sliding) positionPill(false)
        }
        topBar.addView(tabsScroll, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = u(10)
        })

        connPillView = TextView(context).apply {
            text = context.getString(R.string.qu_ext_status_connecting)
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 13.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            setPadding(u(14), u(8), u(14), u(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(20).toFloat())
                setColor(PanelFormat.SURFACE)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
            }
        }
        topBar.addView(connPillView)

        addView(topBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = u(12)
        })

        routeTab = CarRouteTabView(context, settings).apply { visibility = View.GONE }
        tripsTab = CarTripsTabView(context).apply { visibility = View.GONE }
        chargesTab = CarChargesTabView(context, settings, onVariantChanged).apply { visibility = View.GONE }
        instrumentsTab = CarInstrumentsTabView(context, settings).apply { visibility = View.GONE }
        efficiencyTab = CarEfficiencyTabView(context).apply { visibility = View.GONE }
        statusTab = CarStatusView(context, settings).apply { visibility = View.VISIBLE }

        val match = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        body.addView(routeTab, match)
        body.addView(tripsTab, match)
        body.addView(chargesTab, match)
        body.addView(instrumentsTab, match)
        body.addView(efficiencyTab, match)
        body.addView(statusTab, match)

        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        applyTabVisuals()
    }

    fun selectTab(requested: SubTab) {
        val tab = requested.canonical()
        ExtendedLayoutMemory.carSubTab = tab
        if (currentTab == tab) return
        currentTab = tab
        applyTabVisuals()
        val animate = allowEffects(lastSnapshot)
        positionPill(animate)
        body.animate().cancel()
        body.alpha = if (animate) .78f else 1f
        if (animate) body.animate().alpha(1f).setDuration(175).start()
        syncWebViewLifecycles()
        lastSnapshot?.let { bind(it) }
    }

    fun setHostVisible(visible: Boolean) {
        hostVisible = visible
        if (!visible) stopEffects()
        syncWebViewLifecycles()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        routeTab.setCompactMode(compactMode || MeasureSpec.getSize(widthMeasureSpec) < u(980) ||
            MeasureSpec.getSize(heightMeasureSpec) < u(535))
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun setCompactMode(compact: Boolean) {
        if (compactMode == compact) return
        compactMode = compact
        val pad = if (compact) u(10) else u(16)
        setPadding(pad, u(10), pad, u(10))
        connPillView.visibility = if (compact) View.GONE else View.VISIBLE
    }

    fun destroy() {
        hostVisible = false
        statusTab.destroy3d()
        routeTab.destroyMap()
    }

    fun bind(snap: SafeLeapBatteryProbe.VehicleSnapshot, nowMs: Long = System.currentTimeMillis()) {
        lastSnapshot = snap
        if ((sliding || body.alpha < 1f) && !allowEffects(snap)) stopEffects()
        val res = resources

        val (pillText, pillColor) = when {
            snap.isDemo -> "● ${res.getString(R.string.qu_demo)}" to PanelFormat.AMBER
            snap.linkState == SafeLeapBatteryProbe.LinkState.CONNECTED && snap.hasAnyCarData ->
                "● ${snap.displayModel} · AutoSDK" to PanelFormat.ACCENT
            snap.linkState == SafeLeapBatteryProbe.LinkState.CONNECTED ->
                "● ${res.getString(R.string.qu_ext_status_waiting_signals)}" to PanelFormat.AMBER
            snap.linkState == SafeLeapBatteryProbe.LinkState.UNAVAILABLE ->
                "○ ${res.getString(R.string.qu_ext_status_unavailable)}" to PanelFormat.FAINT
            else -> "○ ${res.getString(R.string.qu_ext_status_connecting)}" to PanelFormat.DIM
        }
        if (connPillView.text?.toString() != pillText) connPillView.text = pillText
        connPillView.setTextColor(pillColor)

        // Registrar siempre las sesiones de carga en curso aunque el usuario esté en otra subpestaña
        ChargeLogEngine.onSnapshot(context, snap, variantOverride = settings.c10Variant)

        when (currentTab) {
            SubTab.ROUTE -> routeTab.bind(snap)
            SubTab.DRIVE, SubTab.INSTRUMENTS -> instrumentsTab.bind(snap)
            SubTab.TRIPS -> tripsTab.bind(snap)
            SubTab.CHARGES -> chargesTab.bind(snap)
            SubTab.EFFICIENCY -> efficiencyTab.bind(snap)
            SubTab.STATUS -> statusTab.bind(snap, nowMs)
        }
    }

    fun refreshFreshness(nowMs: Long = System.currentTimeMillis()) {
        val snap = lastSnapshot ?: return
        if (currentTab == SubTab.STATUS) {
            statusTab.refreshFreshness(nowMs)
        } else {
            bind(snap, nowMs)
        }
    }

    private fun allowEffects(snap: SafeLeapBatteryProbe.VehicleSnapshot?) =
        snap != null && CockpitPolicy.effects(CockpitPolicy.parked(snap.speedKmh, snap.gearCode), motionEnabled(), hostVisible)

    private fun stopEffects() {
        body.animate().cancel()
        body.alpha = 1f
        if (sliding) positionPill(false)
    }

    private fun positionPill(animate: Boolean) {
        val button = tabButtons[currentTab] ?: return
        if (button.width == 0) return
        activePill.animate().cancel()
        val params = activePill.layoutParams
        val lp = params as FrameLayout.LayoutParams
        if (lp.width != button.width || lp.height != button.height || lp.topMargin != button.top) {
            lp.width = button.width
            lp.height = button.height
            lp.topMargin = button.top
            activePill.layoutParams = lp
        }
        sliding = animate
        if (animate) {
            activePill.animate().translationX(button.left.toFloat()).setDuration(215)
                .withEndAction { sliding = false }.start()
        } else activePill.translationX = button.left.toFloat()
        val offset = button.left - (tabsScroll.width - button.width) / 2
        tabsScroll.scrollTo(offset.coerceAtLeast(0), 0)
    }

    private fun applyTabVisuals() {
        for ((tab, pill) in tabButtons) {
            val active = tab == currentTab
            val ink = if (active) PanelFormat.TAB_ACTIVE_TEXT else PanelFormat.DIM
            pill.setTextColor(ink)
            if (PanelLook.interfaceStyle) {
                val glyph = when (tab) {
                    SubTab.ROUTE -> "route"
                    SubTab.DRIVE, SubTab.INSTRUMENTS -> "car"
                    SubTab.TRIPS -> "trips"
                    SubTab.CHARGES -> "plug"
                    SubTab.EFFICIENCY -> "chart"
                    SubTab.STATUS -> "pulse"
                }
                InterfaceStyle.leading(pill, glyph, u(19), ink)
            }
            pill.background = null
        }
        routeTab.visibility = if (currentTab == SubTab.ROUTE) View.VISIBLE else View.GONE
        tripsTab.visibility = if (currentTab == SubTab.TRIPS) View.VISIBLE else View.GONE
        chargesTab.visibility = if (currentTab == SubTab.CHARGES) View.VISIBLE else View.GONE
        instrumentsTab.visibility = if (currentTab == SubTab.DRIVE) View.VISIBLE else View.GONE
        efficiencyTab.visibility = if (currentTab == SubTab.EFFICIENCY) View.VISIBLE else View.GONE
        statusTab.visibility = if (currentTab == SubTab.STATUS) View.VISIBLE else View.GONE
    }

    private fun syncWebViewLifecycles() {
        if (hostVisible && currentTab == SubTab.STATUS) {
            statusTab.resume3d()
        } else {
            statusTab.pause3d()
        }
        if (hostVisible && currentTab == SubTab.ROUTE) {
            routeTab.resumeMap()
        } else {
            routeTab.pauseMap()
        }
    }

    private fun u(v: Int): Int = (v * sf).roundToInt()
}
