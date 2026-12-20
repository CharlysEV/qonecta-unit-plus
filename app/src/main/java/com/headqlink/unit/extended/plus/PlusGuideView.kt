package com.headqlink.unit.extended.plus

import com.headqlink.unit.extended.InterfaceStyle

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.extended.EvRouteEngine
import com.headqlink.unit.extended.PanelFormat
import com.headqlink.unit.extended.PanelScale
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import com.headqlink.unit.extended.SafeLeapBatteryProbe
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import com.headqlink.unit.extended.PanelLook

/**
 * Pantalla **Guía** de **Qonecta Unit+**:
 * - **⚡ Tarifa PVPC España (Red Eléctrica en directo)**: gráfica 24 h + hora más barata +
 *   cálculo real del coste de cargar tu Leapmotor C10 desde su % actual hasta el 80 % a 7,4 kW.
 * - **☀️ Clima local en vivo** (`Open-Meteo` sin clave) + evolución por horas.
 * - **🔌 Cargadores rápidos cercanos** (`Overpass` OSM) con potencia en kW y distancia.
 */
class PlusGuideView(
    context: Context,
    private val settings: Settings,
) : LinearLayout(context) {

    private val sf = PanelScale.factor(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newFixedThreadPool(4)

    private val mainRow: LinearLayout
    private val leftCol: LinearLayout
    private val pvpcCard: LinearLayout
    private val pvpcToggleBtn: TextView
    private val weatherCard: LinearLayout
    private val rightCard: LinearLayout
    private var compactMode = false

    private val pvpcSourceBadge: TextView
    private val pvpcNowTv: TextView
    private val pvpcCheapWindowTv: TextView
    private val pvpcChart: PvpcChartView

    private val weatherBigTv: TextView
    private val weatherMetaTv: TextView
    private val weatherHoursRow: LinearLayout

    private val chargersListCol: LinearLayout
    private val chargersStatusTv: TextView
    private val chargerFilterRow: LinearLayout
    private val dgtStatusTv: TextView
    private val dgtListCol: LinearLayout

    private var lastSnapshot: SafeLeapBatteryProbe.VehicleSnapshot? = null
    private var lastPrices: List<PvpcEngine.HourPrice> = PvpcEngine.SAMPLE_PVPC_CURVE
    // Nothing until the real nearby search answers: the old fixed reference list showed made-up
    // distances that had nothing to do with where the car was.
    private var allChargers: List<EvRouteEngine.ChargerStop> = emptyList()
    private var chargersLoaded = false
    private var minPowerFilterKw: Double = 0.0
    private var onlyPreferredNetworks: Boolean = false
    private var pvpcIsLive = false
    private var fetchedOnce = false
    private var destroyed = false

    init {
        orientation = VERTICAL
        setBackgroundColor(PanelFormat.BG)
        setPadding(u(16), u(12), u(16), u(14))
        isClickable = true

        // Cabecera
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            TextView(context).apply {
                text = InterfaceStyle.label("🧭 ${context.getString(R.string.qu_plus_guide_title)}")
            if (PanelLook.interfaceStyle) InterfaceStyle.leading(this, "guide", u(20), PanelFormat.ACCENT)
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 22f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            },
            LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f),
        )
        val refreshBtn = TextView(context).apply {
            text = "↻ ${context.getString(R.string.qu_plus_refresh)}"
            setTextColor(PanelFormat.TAB_ACTIVE_TEXT)
            setScaledTextSize(sf, 14.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            setPadding(u(16), u(8), u(16), u(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(18).toFloat())
                setColor(PanelFormat.TAB_ACTIVE_BG)
            }
            isClickable = true
            setOnClickListener { refreshAllAsync() }
        }
        // Electricity price on/off: off leaves the weather on its own.
        pvpcToggleBtn = TextView(context).apply {
            setScaledTextSize(sf, 14.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            setPadding(u(16), u(8), u(16), u(8))
            isClickable = true
            setOnClickListener {
                settings.guideShowPvpc = !settings.guideShowPvpc
                applyPvpcVisibility()
                if (settings.guideShowPvpc) refreshPvpcAsync()
            }
        }
        header.addView(pvpcToggleBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = u(10)
        })
        header.addView(refreshBtn)
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(12) })

        val outerScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            overScrollMode = android.view.View.OVER_SCROLL_NEVER
        }
        mainRow = LinearLayout(context).apply { orientation = HORIZONTAL }

        leftCol = LinearLayout(context).apply { orientation = VERTICAL }

        // Tarjeta 1: PVPC Carga Barata
        pvpcCard = LinearLayout(context).apply {
            orientation = VERTICAL
            background = cardBg()
            setPadding(u(18), u(14), u(18), u(14))
        }
        val pvpcTop = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        pvpcTop.addView(
            TextView(context).apply {
                text = InterfaceStyle.label("⚡ ${context.getString(R.string.qu_plus_pvpc_title)}")
            if (PanelLook.interfaceStyle) InterfaceStyle.leading(this, "bolt", u(20), PanelFormat.ACCENT)
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 17.5f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            },
            LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f),
        )
        pvpcSourceBadge = TextView(context).apply {
            text = "REE · PVPC"
            setTextColor(PanelFormat.ACCENT)
            setScaledTextSize(sf, 13f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        }
        pvpcTop.addView(pvpcSourceBadge)
        pvpcCard.addView(pvpcTop)

        val pvpcMetricsRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        pvpcNowTv = TextView(context).apply {
            text = context.getString(R.string.qy_guide_now_none)
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 20f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        }
        pvpcCheapWindowTv = TextView(context).apply {
            text = "—"
            setTextColor(PanelFormat.TAB_ACTIVE_BG)
            setScaledTextSize(sf, 14.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.END
        }
        pvpcMetricsRow.addView(pvpcNowTv, LayoutParams(0, LayoutParams.WRAP_CONTENT, 0.9f))
        pvpcMetricsRow.addView(pvpcCheapWindowTv, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.3f))
        pvpcCard.addView(pvpcMetricsRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = u(6)
            bottomMargin = u(6)
        })

        pvpcChart = PvpcChartView(context)
        pvpcCard.addView(pvpcChart, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        leftCol.addView(pvpcCard, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1.45f).apply { bottomMargin = u(12) })

        // Tarjeta 2: Clima local
        weatherCard = LinearLayout(context).apply {
            orientation = VERTICAL
            background = cardBg()
            setPadding(u(18), u(14), u(18), u(14))
        }
        val weatherHeader = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        weatherBigTv = TextView(context).apply {
            text = "⛅ —°C"
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 28f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        }
        weatherMetaTv = TextView(context).apply {
            text = context.getString(R.string.qu_plus_loading)
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 14.5f)
            gravity = Gravity.END
        }
        weatherHeader.addView(weatherBigTv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        weatherHeader.addView(weatherMetaTv, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        weatherCard.addView(weatherHeader)

        weatherHoursRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        weatherCard.addView(weatherHoursRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(10) })
        leftCol.addView(weatherCard, LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.78f))

        mainRow.addView(leftCol, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.55f).apply { marginEnd = u(12) })

        // Columna derecha: Cargadores rápidos cercanos
        rightCard = LinearLayout(context).apply {
            orientation = VERTICAL
            background = cardBg()
            setPadding(u(16), u(14), u(16), u(14))
        }
        rightCard.addView(
            TextView(context).apply {
                text = InterfaceStyle.label("🔌 ${context.getString(R.string.qu_plus_nearby_chargers)}")
            if (PanelLook.interfaceStyle) InterfaceStyle.leading(this, "plug", u(20), PanelFormat.ACCENT)
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 17.5f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            },
        )
        chargersStatusTv = TextView(context).apply {
            text = context.getString(R.string.qu_plus_loading)
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 13.5f)
        }
        rightCard.addView(chargersStatusTv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = u(4)
            bottomMargin = u(6)
        })

        // Filtros rápidos por potencia (Todos · ≥ 50 kW · ≥ 150 kW)
        chargerFilterRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        rightCard.addView(chargerFilterRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = u(8)
        })
        rebuildChargerFilters()

        val chgScroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val rightScrollCol = LinearLayout(context).apply { orientation = VERTICAL }
        chargersListCol = LinearLayout(context).apply { orientation = VERTICAL }
        rightScrollCol.addView(chargersListCol, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Incidencias de tráfico DGT en vivo (DATEX II 3.7 España)
        rightScrollCol.addView(
            TextView(context).apply {
                text = InterfaceStyle.label("🚦 ${context.getString(R.string.qu_plus_dgt_title)}")
            if (PanelLook.interfaceStyle) InterfaceStyle.leading(this, "route", u(20), PanelFormat.ACCENT)
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 16.5f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(10) },
        )
        dgtStatusTv = TextView(context).apply {
            text = context.getString(R.string.qu_plus_loading)
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 13f)
        }
        rightScrollCol.addView(dgtStatusTv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = u(2)
            bottomMargin = u(6)
        })
        dgtListCol = LinearLayout(context).apply { orientation = VERTICAL }
        rightScrollCol.addView(dgtListCol, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        chgScroll.addView(rightScrollCol)
        rightCard.addView(chgScroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        mainRow.addView(rightCard, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        outerScroll.addView(mainRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(outerScroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        renderPvpc()
        renderChargers(emptyList())
        applyPvpcVisibility()
    }

    private fun applyPvpcVisibility() {
        val show = settings.guideShowPvpc
        pvpcCard.visibility = if (show) VISIBLE else GONE
        pvpcToggleBtn.text = if (show) context.getString(R.string.qy_guide_price_on) else context.getString(R.string.qy_guide_price_off)
        pvpcToggleBtn.setTextColor(if (show) PanelFormat.TAB_ACTIVE_TEXT else PanelFormat.TEXT)
        pvpcToggleBtn.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = PanelLook.corner(u(18).toFloat())
            setColor(if (show) PanelFormat.TAB_ACTIVE_BG else PanelFormat.SURFACE_HI)
        }
    }

    private fun refreshPvpcAsync() {
        ioExecutor.execute {
            val (prices, isLive) = PvpcEngine.fetchTodayPvpc()
            mainHandler.post {
                if (!destroyed) {
                    lastPrices = prices
                    pvpcIsLive = isLive
                    renderPvpc()
                }
            }
        }
    }

    /** Sends the charger to Google Maps on the phone through Companion; Android Auto shows the route. */
    private fun navigateToCharger(c: EvRouteEngine.ChargerStop) {
        val dest = com.headqlink.unit.bridge.NavPoint(c.lat, c.lon, c.name)
        android.widget.Toast.makeText(context, context.getString(R.string.qy_guide_sending, c.name), android.widget.Toast.LENGTH_SHORT).show()
        ioExecutor.execute {
            val res = com.headqlink.unit.bridgehost.CompanionBridgeHost.sendRoute(dest)
            mainHandler.post {
                if (destroyed) return@post
                val msg = when (res) {
                    is com.headqlink.unit.bridgehost.CompanionBridgeHost.RouteSendResult.Sent ->
                        context.getString(R.string.qy_guide_sent, c.name)
                    is com.headqlink.unit.bridgehost.CompanionBridgeHost.RouteSendResult.NeedsTap ->
                        context.getString(R.string.qy_tap_notif_maps)
                    com.headqlink.unit.bridgehost.CompanionBridgeHost.RouteSendResult.NoMaps ->
                        context.getString(R.string.qy_no_maps)
                    com.headqlink.unit.bridgehost.CompanionBridgeHost.RouteSendResult.NotConnected ->
                        context.getString(R.string.qy_guide_connect)
                    else -> context.getString(R.string.qy_route_send_failed)
                }
                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    fun setCompactMode(compact: Boolean) {
        if (compactMode == compact) return
        compactMode = compact
        val pad = if (compact) u(10) else u(16)
        setPadding(pad, u(10), pad, u(10))
        if (compact) {
            mainRow.orientation = VERTICAL
            leftCol.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(12) }
            pvpcCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, u(320)).apply { bottomMargin = u(12) }
            weatherCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            rightCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        } else {
            mainRow.orientation = HORIZONTAL
            leftCol.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1.55f).apply { marginEnd = u(12) }
            pvpcCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1.45f).apply { bottomMargin = u(12) }
            weatherCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.78f)
            rightCard.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        }
    }

    fun bindTelemetry(snap: SafeLeapBatteryProbe.VehicleSnapshot) {
        lastSnapshot = snap
        renderPvpc()
    }

    fun onShown() {
        if (!fetchedOnce) {
            fetchedOnce = true
            refreshAllAsync()
        }
    }

    fun onHidden() = Unit

    fun destroy() {
        destroyed = true
        ioExecutor.shutdownNow()
    }

    private fun refreshAllAsync() {
        val realCoords = PlusWeatherBus.resolveGpsCoordinates(settings)
        val lat = realCoords?.first ?: 40.4168
        val lon = realCoords?.second ?: -3.7038

        // Ejecutar Clima, PVPC, Cargadores y Tráfico DGT en paralelo real para respuesta inmediata
        if (realCoords != null) {
            ioExecutor.execute {
                val weather = PvpcEngine.fetchLocalWeather(realCoords.first, realCoords.second)
                mainHandler.post {
                    if (!destroyed && weather != null) renderWeather(weather, realCoords)
                }
            }
        }
        if (settings.guideShowPvpc) refreshPvpcAsync()
        if (realCoords == null) {
            // Searching around a default city centre listed chargers that were nowhere near the car.
            chargersStatusTv.text = context.getString(R.string.qy_guide_wait_gps)
        } else {
            if (!chargersLoaded) chargersStatusTv.text = context.getString(R.string.qy_guide_searching)
            ioExecutor.execute {
                val chargers = EvRouteEngine.fetchFastChargersNear(realCoords.first, realCoords.second, radiusM = 25_000)
                mainHandler.post {
                    if (destroyed) return@post
                    if (chargers.isNotEmpty()) {
                        chargersLoaded = true
                        allChargers = chargers
                        chargersStatusTv.text = context.getString(R.string.qy_guide_nearby, chargers.size.toString())
                        renderChargers(filteredChargers())
                    } else if (!chargersLoaded) {
                        chargersStatusTv.text = context.getString(R.string.qy_guide_osm)
                        renderChargers(emptyList())
                    }
                }
            }
        }
        ioExecutor.execute {
            val dgtAll = PlusDgtTrafficEngine.fetchAll()
            val nearbyInc = PlusDgtTrafficEngine.nearby(dgtAll, lat, lon, radiusKm = 45.0, limit = 6)
            mainHandler.post {
                if (!destroyed) renderDgtIncidents(nearbyInc, dgtAll.isNotEmpty())
            }
        }
    }

    private fun filteredChargers(): List<EvRouteEngine.ChargerStop> {
        val prefs = com.andrerinas.openheadunit.utils.Settings(context).loadChargerPreferences()
        val res = com.headqlink.unit.bridge.ChargerPreferences.rankAndSelect(
            items = allChargers,
            config = prefs,
            latOf = { it.lat },
            lonOf = { it.lon },
            kwOf = { it.powerKw },
            opOf = { it.operator },
            nameOf = { it.name },
        )
        val ranked = listOfNotNull(res.selected) + res.alternatives
        return ranked.filter { c ->
            (minPowerFilterKw <= 0.0 || c.powerKw >= minPowerFilterKw) &&
                (!onlyPreferredNetworks || com.headqlink.unit.bridge.ChargerPreferences.effectiveState(prefs, c.lat, c.lon, c.operator, c.name) == com.headqlink.unit.bridge.ChargerPreferences.STATE_PREFERRED)
        }
    }

    private fun rebuildChargerFilters() {
        chargerFilterRow.removeAllViews()
        val favPill = TextView(context).apply {
            text = context.getString(R.string.qy_guide_my_networks)
            setTextColor(if (onlyPreferredNetworks) PanelFormat.TAB_ACTIVE_TEXT else PanelFormat.DIM)
            setScaledTextSize(sf, 13f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            setPadding(u(11), u(5), u(11), u(5))
            isClickable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(14).toFloat())
                if (onlyPreferredNetworks) setColor(PanelFormat.TAB_ACTIVE_BG)
                else {
                    setColor(PanelFormat.SURFACE_HI)
                    setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
                }
            }
            setOnClickListener {
                onlyPreferredNetworks = !onlyPreferredNetworks
                rebuildChargerFilters()
                renderChargers(filteredChargers())
            }
        }
        chargerFilterRow.addView(favPill, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = u(6) })

        val options = listOf(
            0.0 to context.getString(R.string.qu_plus_all),
            50.0 to "≥ 50 kW",
            150.0 to "≥ 150 kW",
        )
        for ((kw, label) in options) {
            val active = minPowerFilterKw == kw
            val pill = TextView(context).apply {
                text = InterfaceStyle.label(label)
                setTextColor(if (active) PanelFormat.TAB_ACTIVE_TEXT else PanelFormat.DIM)
                setScaledTextSize(sf, 13f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                setPadding(u(12), u(5), u(12), u(5))
                isClickable = true
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(u(14).toFloat())
                    if (active) setColor(PanelFormat.TAB_ACTIVE_BG)
                    else {
                        setColor(PanelFormat.SURFACE_HI)
                        setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
                    }
                }
                setOnClickListener {
                    minPowerFilterKw = kw
                    rebuildChargerFilters()
                    renderChargers(filteredChargers())
                }
            }
            chargerFilterRow.addView(pill, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = u(6) })
        }
    }

    private fun renderDgtIncidents(list: List<PlusDgtTrafficEngine.NearbyIncident>, feedLive: Boolean) {
        dgtListCol.removeAllViews()
        if (!feedLive) {
            dgtStatusTv.text = context.getString(R.string.qu_plus_dgt_offline)
            return
        }
        if (list.isEmpty()) {
            dgtStatusTv.text = context.getString(R.string.qu_plus_dgt_clear)
            return
        }
        dgtStatusTv.text = context.getString(R.string.qy_guide_dgt_count, list.size.toString())
        val loc = Locale.getDefault()
        for (item in list) {
            val inc = item.incident
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(u(12), u(8), u(12), u(8))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(u(12).toFloat())
                    setColor(PanelFormat.SURFACE_HI)
                }
            }
            val kmPart = if (!inc.km.isNaN()) String.format(loc, " km %.0f", inc.km) else ""
            val col = LinearLayout(context).apply { orientation = VERTICAL }
            col.addView(
                TextView(context).apply {
                    text = "${inc.kind.icon} ${inc.road}$kmPart · ${inc.kind.labelEs}"
                    setTextColor(if (inc.kind.serious) PanelFormat.AMBER else PanelFormat.TEXT)
                    setScaledTextSize(sf, 14f)
                    typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
            row.addView(col, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            row.addView(
                TextView(context).apply {
                    text = String.format(loc, "%.0f km", item.distanceKm)
                    setTextColor(PanelFormat.DIM)
                    setScaledTextSize(sf, 13.5f)
                    typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                },
            )
            dgtListCol.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(6) })
        }
    }

    private fun renderPvpc() {
        val loc = Locale.getDefault()
        val nowH = PvpcEngine.currentMadridHour()
        val nowPrice = lastPrices.firstOrNull { it.hour == nowH }?.eurPerKwh ?: lastPrices.firstOrNull()?.eurPerKwh ?: 0.11
        if (pvpcIsLive) com.headqlink.unit.extended.ChargeLogEngine.currentPvpcEurKwh = nowPrice
        val snap = lastSnapshot
        val soc = if (snap != null && snap.hasBatteryData) snap.socPct else 45.0
        val nom = if (snap != null && !snap.nominalBatteryKwh.isNaN()) snap.nominalBatteryKwh else 69.9
        val window = PvpcEngine.findCheapestChargingWindow(lastPrices, soc, 80.0, nom, 7.4)

        pvpcSourceBadge.text = if (pvpcIsLive) "● REE Live · PVPC 2.0TD" else "○ PVPC ref."
        pvpcSourceBadge.setTextColor(if (pvpcIsLive) PanelFormat.ACCENT else PanelFormat.AMBER)
        pvpcNowTv.text = String.format(loc, "%02d:00 → %.3f €/kWh", nowH, nowPrice)

        if (window != null) {
            val endH = (window.startHour + window.hours) % 24
            pvpcCheapWindowTv.text = String.format(
                loc,
                context.getString(R.string.qy_guide_cheapest),
                window.startHour,
                endH,
                window.avgEurPerKwh,
                window.estimatedCostEur,
            )
            pvpcChart.setData(lastPrices, nowH, window.startHour, window.hours)
        } else {
            pvpcChart.setData(lastPrices, nowH, -1, 0)
        }
    }

    private fun renderWeather(w: PvpcEngine.LocalWeather, coords: Pair<Double, Double>? = null) {
        PlusWeatherBus.publish(
            w.tempC,
            w.emoji(),
            coords?.first ?: Double.NaN,
            coords?.second ?: Double.NaN,
        )
        val loc = Locale.getDefault()
        weatherBigTv.text = "${w.emoji()} ${w.tempC.roundToInt()}°C"
        weatherMetaTv.text = String.format(
            loc,
            context.getString(R.string.qy_guide_feels),
            w.feelsLikeC.roundToInt(),
            w.windKmh.roundToInt(),
            w.humidityPct,
        )
        weatherHoursRow.removeAllViews()
        for ((hr, temp) in w.hourlySummary) {
            val chip = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                setPadding(u(10), u(6), u(10), u(6))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(u(12).toFloat())
                    setColor(PanelFormat.SURFACE_HI)
                }
            }
            chip.addView(
                TextView(context).apply {
                    text = String.format(Locale.ROOT, "%02dh", hr)
                    setTextColor(PanelFormat.FAINT)
                    setScaledTextSize(sf, 13f)
                },
            )
            chip.addView(
                TextView(context).apply {
                    text = if (!temp.isNaN()) "${temp.roundToInt()}°" else "—"
                    setTextColor(PanelFormat.TEXT)
                    setScaledTextSize(sf, 15.5f)
                    typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                },
            )
            weatherHoursRow.addView(chip, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = u(6) })
        }
    }

    private fun renderChargers(list: List<EvRouteEngine.ChargerStop>) {
        chargersListCol.removeAllViews()
        val prefs = com.andrerinas.openheadunit.utils.Settings(context).loadChargerPreferences()
        if (list.isEmpty()) {
            chargersListCol.addView(
                TextView(context).apply {
                    text = when {
                        !chargersLoaded -> "—"
                        onlyPreferredNetworks -> context.getString(R.string.qy_guide_none_mine)
                        else -> context.getString(R.string.qy_guide_none_power)
                    }
                    setTextColor(PanelFormat.DIM)
                    setScaledTextSize(sf, 13.5f)
                },
            )
            return
        }
        for (c in list.take(12)) {
            val isFav = com.headqlink.unit.bridge.ChargerPreferences.effectiveState(prefs, c.lat, c.lon, c.operator, c.name) == com.headqlink.unit.bridge.ChargerPreferences.STATE_PREFERRED
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(u(12), u(10), u(12), u(10))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(u(14).toFloat())
                    setColor(PanelFormat.SURFACE_HI)
                    if (isFav) setStroke(u(1).coerceAtLeast(1), PanelFormat.ACCENT)
                }
                isClickable = true
                setOnClickListener { navigateToCharger(c) }
            }
            val textCol = LinearLayout(context).apply { orientation = VERTICAL }
            textCol.addView(
                TextView(context).apply {
                    text = (if (isFav) "⭐ " else "") + c.name
                    setTextColor(PanelFormat.TEXT)
                    setScaledTextSize(sf, 15f)
                    typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
            textCol.addView(
                TextView(context).apply {
                    text = "${c.operator} · ${String.format(Locale.getDefault(), "%.1f km", c.distanceAlongKm)}"
                    setTextColor(PanelFormat.DIM)
                    setScaledTextSize(sf, 13f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
            row.addView(textCol, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            row.addView(
                TextView(context).apply {
                    text = "⚡ ${c.powerKw.roundToInt()} kW"
                    setTextColor(if (c.powerKw >= 100.0) PanelFormat.TAB_ACTIVE_BG else PanelFormat.ACCENT)
                    setScaledTextSize(sf, 14f)
                    typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                },
            )
            chargersListCol.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = u(8)
            })
        }
    }

    private fun cardBg(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = PanelLook.corner(u(18).toFloat())
        setColor(PanelFormat.SURFACE)
        setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
    }

    private fun u(v: Int): Int = (v * sf).roundToInt()

    companion object {
        private val DEFAULT_CHARGERS = listOf(
            EvRouteEngine.ChargerStop("IONITY Ultra-Fast", "IONITY · CCS2", 40.42, -3.70, 350.0, 2.4),
            EvRouteEngine.ChargerStop("Zunder Hub", "Zunder · CCS2", 40.43, -3.68, 180.0, 3.8),
            EvRouteEngine.ChargerStop("Iberdrola Carga Rápida", "Iberdrola · CCS2", 40.41, -3.71, 150.0, 4.9),
            EvRouteEngine.ChargerStop("Tesla Supercharger (Abierto)", "Tesla · CCS2", 40.44, -3.65, 250.0, 6.2),
        )
    }
}
