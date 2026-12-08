package com.headqlink.unit.extended

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pestaña «Estado» dentro de `Coche` ([CarHubView]), escalada con [PanelScale] y 100 % adaptativa
 * tanto a pantalla completa (3 columnas) como en Pantalla Dividida 50/50 (2 filas amplias sin recortes).
 */
class CarStatusView(
    context: Context,
    private val settings: Settings,
) : LinearLayout(context) {

    private val sf = PanelScale.factor(context)

    private val layoutHost: LinearLayout
    private val topPairRow: LinearLayout
    private val col1Card: LinearLayout
    private val col2Card: LinearLayout
    private val col3: LinearLayout
    private val carCard: LinearLayout
    private val dataCard: LinearLayout

    private val batteryRing: BatteryRingView
    private val chargingStatusView: TextView
    private val kwhValueView: TextView
    private val fuelRowView: TextView
    private val batteryExtTempView: TextView

    private val car3dHost: Car3dHostView
    private val gearPillView: TextView
    private val silhouetteCabinView: TextView
    private val silhouetteExtView: TextView
    private val silhouetteNoteView: TextView

    private val carModelView: TextView
    private val carNowView: TextView
    private val carCabinView: TextView
    private val carDriveModeView: TextView

    private val dataAgeView: TextView
    private val dataProbesView: TextView
    private val dataSourceView: TextView
    private val dataNoteView: TextView

    private var compactMode = false
    private var lastSnapshot: SafeLeapBatteryProbe.VehicleSnapshot? = null

    init {
        orientation = VERTICAL
        isClickable = true
        isFocusable = false

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        layoutHost = LinearLayout(context).apply { orientation = HORIZONTAL }
        topPairRow = LinearLayout(context).apply { orientation = HORIZONTAL }

        // Columna 1: BATERÍA
        col1Card = createCard(context.getString(R.string.qu_battery).uppercase(Locale.getDefault()))
        batteryRing = BatteryRingView(context)
        col1Card.addView(batteryRing, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = u(4)
            bottomMargin = u(6)
        })

        val divider = View(context).apply { setBackgroundColor(PanelFormat.OUTLINE) }
        col1Card.addView(divider, LayoutParams(LayoutParams.MATCH_PARENT, u(1).coerceAtLeast(1)).apply {
            topMargin = u(4)
            bottomMargin = u(8)
        })

        chargingStatusView = TextView(context).apply {
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 17.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            text = "⚡ ${context.getString(R.string.qu_ext_charging_unplugged)}"
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        col1Card.addView(chargingStatusView)

        col1Card.addView(createFieldLabel(context.getString(R.string.qu_ext_in_battery)), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = u(8)
        })

        kwhValueView = TextView(context).apply {
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 19.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            text = PanelFormat.NONE
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        col1Card.addView(kwhValueView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = u(2)
        })

        fuelRowView = TextView(context).apply {
            setTextColor(PanelFormat.ACCENT)
            setScaledTextSize(sf, 15f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            visibility = View.GONE
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        col1Card.addView(fuelRowView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = u(6)
        })

        batteryExtTempView = TextView(context).apply {
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 14.5f)
            text = ""
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        col1Card.addView(batteryExtTempView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = u(4)
        })

        // Columna 2: ESTADO DEL COCHE (C10 3D)
        col2Card = createCard(context.getString(R.string.qu_ext_car_status_title).uppercase(Locale.getDefault()))

        car3dHost = Car3dHostView(context, settings)
        col2Card.addView(car3dHost, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = u(2)
            bottomMargin = u(8)
        })

        val statusRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        gearPillView = TextView(context).apply {
            text = "${context.getString(R.string.qu_ext_gear)} · ${PanelFormat.NONE}"
            setTextColor(PanelFormat.ACCENT)
            setScaledTextSize(sf, 16f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            setPadding(u(12), u(5), u(12), u(5))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(14).toFloat())
                setColor(PanelFormat.SURFACE_HI)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.EDGE)
            }
        }
        statusRow.addView(gearPillView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = u(10)
        })

        val tempsCol = LinearLayout(context).apply { orientation = VERTICAL }
        silhouetteCabinView = TextView(context).apply {
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 14.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            text = "${context.getString(R.string.qu_ext_cabin)}: ${PanelFormat.NONE}"
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        silhouetteExtView = TextView(context).apply {
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 14f)
            text = "${context.getString(R.string.qu_ext_exterior)}: ${PanelFormat.NONE}"
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        // The cabin already has its own line in the «Coche» card: here only the outside temperature.
        silhouetteCabinView.visibility = View.GONE
        tempsCol.addView(silhouetteCabinView)
        tempsCol.addView(silhouetteExtView)
        statusRow.addView(tempsCol, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        col2Card.addView(statusRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        silhouetteNoteView = TextView(context).apply {
            setTextColor(PanelFormat.FAINT)
            setScaledTextSize(sf, 12f)
            text = context.getString(R.string.qu_ext_phase1_note)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        col2Card.addView(silhouetteNoteView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = u(5)
        })

        // Columna 3: COCHE + DATOS
        col3 = LinearLayout(context).apply { orientation = VERTICAL }

        carCard = createCard(context.getString(R.string.qu_ext_nav_car).uppercase(Locale.getDefault()))
        carCard.addView(createFieldLabel(context.getString(R.string.qu_ext_model)), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(8) })
        carModelView = TextView(context).apply {
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 19.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            text = "Leapmotor C10"
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        carCard.addView(carModelView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(2) })

        carCard.addView(createFieldLabel(context.getString(R.string.qu_ext_now)), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(10) })
        carNowView = TextView(context).apply {
            setTextColor(PanelFormat.ACCENT)
            setScaledTextSize(sf, 18.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            text = PanelFormat.NONE
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        carCard.addView(carNowView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(2) })

        carCard.addView(createFieldLabel(context.getString(R.string.qu_ext_cabin)), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(10) })
        carCabinView = TextView(context).apply {
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 17.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            text = PanelFormat.NONE
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        carCard.addView(carCabinView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(2) })

        carDriveModeView = TextView(context).apply {
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 14.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            text = ""
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        carCard.addView(carDriveModeView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(8) })

        dataCard = createCard(context.getString(R.string.qu_ext_data_title).uppercase(Locale.getDefault()))
        dataCard.addView(createFieldLabel(context.getString(R.string.qu_ext_car_data_age)), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(8) })
        dataAgeView = TextView(context).apply {
            setTextColor(PanelFormat.ACCENT)
            setScaledTextSize(sf, 19f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            text = PanelFormat.NONE
            maxLines = 1
        }
        dataCard.addView(dataAgeView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(2) })

        dataCard.addView(createFieldLabel(context.getString(R.string.qu_ext_probes_label)), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(10) })
        dataProbesView = TextView(context).apply {
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 16.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            text = PanelFormat.NONE
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        dataCard.addView(dataProbesView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(2) })

        dataCard.addView(createFieldLabel(context.getString(R.string.qu_ext_source_label)), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(10) })
        dataSourceView = TextView(context).apply {
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 16f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            text = context.getString(R.string.qu_ext_source_autosdk)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        dataCard.addView(dataSourceView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(2) })

        dataNoteView = TextView(context).apply {
            setTextColor(PanelFormat.FAINT)
            setScaledTextSize(sf, 12f)
            text = context.getString(R.string.qu_ext_readonly_footer)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        dataCard.addView(dataNoteView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(8) })

        topPairRow.addView(col1Card, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.0f).apply { marginEnd = u(12) })
        topPairRow.addView(col2Card, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.12f))
        col3.addView(carCard, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1.05f).apply { bottomMargin = u(12) })
        col3.addView(dataCard, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1.0f))

        layoutHost.addView(topPairRow, LayoutParams(0, LayoutParams.MATCH_PARENT, 2.12f).apply { marginEnd = u(12) })
        layoutHost.addView(col3, LayoutParams(0, LayoutParams.MATCH_PARENT, 0.88f))

        scroll.addView(layoutHost, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun setCompactMode(compact: Boolean) {
        if (compactMode == compact) return
        compactMode = compact
        if (compact) {
            layoutHost.orientation = VERTICAL
            topPairRow.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, u(370)).apply { bottomMargin = u(12) }
            col3.orientation = HORIZONTAL
            col3.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            carCard.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = u(10) }
            dataCard.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
            silhouetteNoteView.visibility = View.GONE
        } else {
            layoutHost.orientation = HORIZONTAL
            topPairRow.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 2.12f).apply { marginEnd = u(12) }
            col3.orientation = VERTICAL
            col3.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 0.88f)
            carCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1.05f).apply { bottomMargin = u(12) }
            dataCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1.0f)
            silhouetteNoteView.visibility = View.VISIBLE
        }
    }

    fun resume3d() = car3dHost.resume3d()
    fun pause3d() = car3dHost.pause3d()
    fun destroy3d() = car3dHost.destroy3d()

    fun bind(snap: SafeLeapBatteryProbe.VehicleSnapshot, nowMs: Long = System.currentTimeMillis()) {
        lastSnapshot = snap
        val res = resources
        val locale = Locale.getDefault()
        val ageMs = PanelFormat.ageMs(snap.lastUpdateMs, nowMs)
        val ageStr = PanelFormat.ageText(res, ageMs)
        val ageCol = PanelFormat.ageColor(ageMs)

        val ringAgeLine = when {
            snap.isDemo -> "${res.getString(R.string.qu_demo)} · $ageStr"
            ageMs != null -> "${res.getString(R.string.qu_ext_live_tag)} · $ageStr"
            snap.linkState == SafeLeapBatteryProbe.LinkState.UNAVAILABLE -> res.getString(R.string.qu_ext_status_unavailable)
            else -> res.getString(R.string.qu_ext_status_connecting)
        }
        batteryRing.setData(
            soc = snap.socPct,
            rangeKm = snap.evRangeKm,
            // German capitalises nouns, so keep "Reichweite" as written.
            rangeLabel = res.getString(R.string.qu_range).let { if (locale.language == "de") it else it.lowercase(locale) },
            ageText = ringAgeLine,
            ageColor = if (snap.isDemo) PanelFormat.AMBER else ageCol,
        )

        val isCharging = snap.chargingStatus == 1 || snap.chargingStatus == 2
        val chargeLabel = when (snap.chargingStatus) {
            1 -> "⚡ ${res.getString(R.string.qu_ext_charging_ac)}"
            2 -> "⚡ ${res.getString(R.string.qu_ext_charging_dc)}"
            3 -> "⚡ ${res.getString(R.string.qu_ext_charging_done)}"
            0 -> "⚡ ${res.getString(R.string.qu_ext_charging_unplugged)}"
            else -> "⚡ ${PanelFormat.NONE}"
        }
        setTextIfChanged(chargingStatusView, chargeLabel)
        chargingStatusView.setTextColor(if (isCharging) PanelFormat.ACCENT else PanelFormat.TEXT)

        val kwhLine = if (!snap.usableBatteryKwh.isNaN() && !snap.nominalBatteryKwh.isNaN()) {
            res.getString(
                R.string.qu_ext_kwh_of_nominal,
                PanelFormat.decimal1(snap.usableBatteryKwh, locale),
                PanelFormat.decimal1(snap.nominalBatteryKwh, locale),
            )
        } else if (!snap.nominalBatteryKwh.isNaN()) {
            "${PanelFormat.decimal1(snap.nominalBatteryKwh, locale)} kWh"
        } else {
            PanelFormat.NONE
        }
        setTextIfChanged(kwhValueView, kwhLine)

        if (snap.isReev && (!snap.fuelPct.isNaN() || !snap.fuelRangeKm.isNaN())) {
            val fuelPctStr = if (!snap.fuelPct.isNaN()) "${PanelFormat.number(snap.fuelPct, locale)}%" else PanelFormat.NONE
            val fuelKmStr = if (!snap.fuelRangeKm.isNaN()) "${PanelFormat.number(snap.fuelRangeKm, locale)} km" else PanelFormat.NONE
            setTextIfChanged(fuelRowView, res.getString(R.string.qu_ext_reev_fuel, fuelPctStr, fuelKmStr))
            if (fuelRowView.visibility != View.VISIBLE) fuelRowView.visibility = View.VISIBLE
        } else {
            if (fuelRowView.visibility != View.GONE) fuelRowView.visibility = View.GONE
        }

        val effectiveExtC = when {
            !snap.effectiveExteriorTempC.isNaN() -> snap.effectiveExteriorTempC
            else -> com.headqlink.unit.extended.plus.PlusWeatherBus.latestTempC
        }
        val extStr = formatTemp(effectiveExtC, locale)
        val envAlertTag = when (snap.environmentalAlert) {
            SafeDeviceSensorsProbe.EnvironmentalAlert.FROST_RISK -> " · ❄️"
            SafeDeviceSensorsProbe.EnvironmentalAlert.FOG_RISK -> " · 💧"
            SafeDeviceSensorsProbe.EnvironmentalAlert.NONE -> ""
        }
        val humSuffix = if (!snap.deviceSensors.relativeHumidityPct.isNaN()) {
            " · ${PanelFormat.number(snap.deviceSensors.relativeHumidityPct, locale)}%"
        } else ""
        val batTempC = ChargeLogEngine.resolveBatteryTempC(snap, nowMs)
        val batTempTag = if (!batTempC.isNaN()) " · 🔋 Bat ${PanelFormat.number(batTempC, locale)}°C" else ""
        // Outside temperature lives under the 3D car; the battery card keeps only the battery's own.
        val extLine = if (batTempTag.isNotEmpty()) "🔋 Bat ${PanelFormat.number(batTempC, locale)}°C" else ""
        setTextIfChanged(batteryExtTempView, extLine)

        // Nunca bloquear el coche 3D por `snap.screenOn`: en el C10 EU AutoSDK tx 45 devuelve false siempre.
        car3dHost.updateState(isMoving = snap.isMoving, isCharging = isCharging)
        setTextIfChanged(gearPillView, "${res.getString(R.string.qu_ext_gear)} · ${snap.gearCode}")
        gearPillView.setTextColor(if (snap.gearCode != PanelFormat.NONE) PanelFormat.ACCENT else PanelFormat.DIM)

        val cloud = com.headqlink.unit.bridgehost.CompanionBridgeHost.cloudEnrich.value?.takeIf { it.isFresh(nowMs) }
        val acTag = when (snap.acOn) {
            true -> " · AC ON"
            false -> " · AC OFF"
            null -> ""
        }
        // AutoSDK only gives the climate set-points (what the driver dialled in), not the air in the cabin;
        // the measured cabin temperature comes from the Leapmotor cloud. Show the measured one first and
        // keep the set-point next to the AC state, so "20 °C · AC OFF" is no longer read as the cabin (#6).
        val setPoint = formatCabinTemps(snap.tempLeftC, snap.tempRightC, snap.tempRearC, locale)
        val measured = cloud?.interiorTempC?.takeIf { !it.isNaN() }
        val cabinStr = listOfNotNull(
            measured?.let { "${PanelFormat.number(it, locale)} °C" },
            acTag.removePrefix(" · ").takeIf { it.isNotEmpty() },
            setPoint.takeIf { it != PanelFormat.NONE }?.let { res.getString(R.string.qu_ext_climate_setpoint, it) },
        ).joinToString(" · ").ifEmpty { PanelFormat.NONE }
        setTextIfChanged(silhouetteCabinView, "${res.getString(R.string.qu_ext_cabin)}: $cabinStr")
        setTextIfChanged(silhouetteExtView, "${res.getString(R.string.qu_ext_exterior)}: $extStr$humSuffix$envAlertTag")

        val resolvedProf = ChargeLogEngine.resolveProfile(settings.c10Variant, snap.nominalBatteryKwh, snap.isReev)
        car3dHost.setModelFamily(resolvedProf.modelFamily)
        val hasProfileContext = snap.isDemo || snap.hasAnyCarData || !settings.c10Variant.equals("auto", ignoreCase = true)
        val modelTitle = if (resolvedProf.modelFamily != "C10" &&
            (snap.displayModel.isBlank() || snap.displayModel.contains("C10", ignoreCase = true))
        ) {
            "Leapmotor ${resolvedProf.modelFamily}"
        } else {
            snap.displayModel
        }
        val ptTag = if (hasProfileContext) {
            when (resolvedProf.settingKey) {
                "reev" -> " · REEV"
                "promax_awd" -> " · AWD 800V"
                "promax" -> " · ProMax 800V"
                "pro" -> " · Pro 400V"
                else -> " · ${resolvedProf.chipLabel} ${resolvedProf.voltageV}V"
            }
        } else {
            ""
        }
        setTextIfChanged(carModelView, "$modelTitle$ptTag")

        val nowStateText = when {
            snap.isMoving -> {
                if (snap.prefersMiles) {
                    val mph = snap.speedKmh * 0.621371
                    "${PanelFormat.number(mph, locale)} mph"
                } else {
                    res.getString(R.string.qu_ext_driving_speed, PanelFormat.number(snap.speedKmh, locale))
                }
            }
            snap.gearCode != PanelFormat.NONE -> "${res.getString(R.string.qu_ext_parked)} · ${snap.gearCode}"
            snap.hasAnyCarData -> res.getString(R.string.qu_ext_parked)
            else -> PanelFormat.NONE
        }
        setTextIfChanged(carNowView, nowStateText)
        carNowView.setTextColor(if (snap.isMoving) PanelFormat.ACCENT else PanelFormat.TEXT)
        setTextIfChanged(carCabinView, cabinStr)

        val modeSummary = buildModeSummary(snap).ifBlank {
            if (cloud != null && !cloud.odometerKm.isNaN() && cloud.odometerKm > 0.0) {
                "☁️ ${PanelFormat.number(cloud.odometerKm, locale)} km"
            } else ""
        }
        setTextIfChanged(carDriveModeView, modeSummary)
        carDriveModeView.visibility = if (modeSummary.isNotBlank()) View.VISIBLE else View.GONE

        setTextIfChanged(dataAgeView, ageStr)
        dataAgeView.setTextColor(ageCol)

        val probesSummary = if (snap.lastPollDurationMs > 0L) {
            res.getString(R.string.qu_ext_probes_value_ms, snap.activeLiveProbes, snap.totalLiveProbes, snap.lastPollDurationMs)
        } else {
            res.getString(R.string.qu_ext_probes_value, snap.activeLiveProbes, snap.totalLiveProbes)
        }
        setTextIfChanged(dataProbesView, probesSummary)

        val srcLabel = when {
            snap.isDemo -> res.getString(R.string.qu_ext_source_demo)
            cloud != null -> "${res.getString(R.string.qu_ext_source_autosdk)} + ☁️ Cloud"
            else -> res.getString(R.string.qu_ext_source_autosdk)
        }
        setTextIfChanged(dataSourceView, srcLabel)

        val cloudExtras = if (cloud != null) {
            buildList {
                if (!cloud.odometerKm.isNaN() && cloud.odometerKm > 0.0) add("${PanelFormat.number(cloud.odometerKm, locale)} km")
                if (cloud.hasTyres) {
                    val avgBar = cloud.tyresBar.filter { !it.isNaN() }.average()
                    if (!avgBar.isNaN()) add(String.format(locale, "TPMS %.2f bar", avgBar))
                }
                if (cloud.chargeEtaMin > 0) add("ETA carga ${cloud.chargeEtaMin} min")
            }.joinToString(" · ")
        } else ""
        if (cloudExtras.isNotBlank()) {
            val cloudPrefix = if (cloud?.source == "unit_cloud") "☁️ Leapmotor Cloud" else "☁️ Companion Cloud"
            setTextIfChanged(silhouetteNoteView, "$cloudPrefix: $cloudExtras")
        } else {
            setTextIfChanged(silhouetteNoteView, res.getString(R.string.qu_ext_phase1_note))
        }
    }

    fun refreshFreshness(nowMs: Long = System.currentTimeMillis()) {
        val snap = lastSnapshot ?: return
        bind(snap, nowMs)
    }

    private fun buildModeSummary(snap: SafeLeapBatteryProbe.VehicleSnapshot): String {
        val driveStr = when (snap.driveMode) {
            1 -> context.getString(R.string.qu_ext_mode_comfort)
            2 -> context.getString(R.string.qu_ext_mode_eco)
            3 -> context.getString(R.string.qu_ext_mode_sport)
            4 -> context.getString(R.string.qu_ext_mode_custom)
            else -> null
        }
        val regenStr = when (snap.regenMode) {
            1 -> context.getString(R.string.qu_ext_regen_soft)
            2 -> context.getString(R.string.qu_ext_regen_standard)
            3 -> context.getString(R.string.qu_ext_regen_strong)
            else -> null
        }
        val steerStr = when (snap.steeringMode) {
            1 -> context.getString(R.string.qu_ext_mode_comfort)
            2 -> context.getString(R.string.qu_ext_regen_standard)
            3 -> context.getString(R.string.qu_ext_mode_sport)
            else -> null
        }
        return listOfNotNull(
            driveStr,
            regenStr?.let { "${context.getString(R.string.qu_ext_regen_short)}: $it" },
            steerStr?.let { "Dir: $it" },
        ).joinToString(" · ")
    }

    private fun createCard(title: String): LinearLayout = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(u(16), u(12), u(16), u(12))
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = PanelLook.corner(u(20).toFloat())
            setColor(PanelFormat.SURFACE)
            setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
        }
        addView(TextView(context).apply {
            text = title
            setTextColor(PanelFormat.FAINT)
            setScaledTextSize(sf, 13f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = 0.09f
        })
    }

    private fun createFieldLabel(text: String): TextView = TextView(context).apply {
        this.text = text.uppercase(Locale.getDefault())
        setTextColor(PanelFormat.FAINT)
        setScaledTextSize(sf, 11.5f)
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        letterSpacing = 0.07f
    }

    private fun formatTemp(c: Double, locale: Locale): String =
        if (c.isNaN()) PanelFormat.NONE else "${PanelFormat.number(c, locale)} °C"

    private fun formatCabinTemps(left: Double, right: Double, rear: Double, locale: Locale): String {
        val base = when {
            !left.isNaN() && !right.isNaN() -> {
                val l = PanelFormat.number(left, locale)
                val r = PanelFormat.number(right, locale)
                if (l == r) "$l °C" else "$l / $r °C"
            }
            !left.isNaN() -> "${PanelFormat.number(left, locale)} °C"
            !right.isNaN() -> "${PanelFormat.number(right, locale)} °C"
            else -> PanelFormat.NONE
        }
        return if (!rear.isNaN() && base != PanelFormat.NONE) {
            "$base · T:${PanelFormat.number(rear, locale)}°"
        } else {
            base
        }
    }

    private fun setTextIfChanged(tv: TextView, value: String) {
        if (tv.text?.toString() != value) tv.text = value
    }

    private fun u(v: Int): Int = (v * sf).roundToInt()
}
