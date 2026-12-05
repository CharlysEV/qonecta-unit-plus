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
import com.headqlink.unit.bridgehost.CompanionBridgeHost
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pestaña «Eficiencia» dentro de `Coche` ([CarHubView]), escalada con [PanelScale] y 100 % adaptativa
 * tanto a pantalla completa (3 columnas) como en Pantalla Dividida 50/50.
 *
 * Cuando el coche acaba de aparcar (viaje activo archivado y contadores a 0), muestra automáticamente
 * los datos reales del último viaje registrado (consumo, reparto energético, coste, ahorro y CO₂ evitado)
 * para que la pantalla nunca aparezca vacía al parar.
 */
class CarEfficiencyTabView(context: Context) : LinearLayout(context) {

    private val sf = PanelScale.factor(context)

    private val layoutHost: LinearLayout
    private val col1: LinearLayout
    private val col2: LinearLayout
    private val col3: LinearLayout
    private val powerCard: LinearLayout
    private val condCard: LinearLayout
    private val consCard: LinearLayout
    private val splitCard: LinearLayout
    private val costCard: LinearLayout
    private val co2Card: LinearLayout
    private val tipCard: LinearLayout

    private val powerNowVal: TextView
    private val powerStateVal: TextView
    private val powerGraph: PowerGraphView

    private val condExtVal: TextView
    private val condHvacVal: TextView
    private val condModeLabel: TextView
    private val condModeVal: TextView

    private val consNowVal: TextView
    private val consTripLabel: TextView
    private val consTripVal: TextView
    private val consAvgVal: TextView

    private val splitTitleTv: TextView
    private val splitBars: List<SplitRowHolder>
    private val recoveredVal: TextView

    private val costTitleTv: TextView
    private val costElecVal: TextView
    private val costVsVal: TextView
    private val costSaveVal: TextView
    private val co2TitleTv: TextView
    private val co2Val: TextView
    private val co2SubVal: TextView
    private val tipVal: TextView

    private var compactMode = false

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

        // --- Columna 1: POTENCIA AHORA + CONDICIONES ---
        col1 = LinearLayout(context).apply { orientation = VERTICAL }

        powerCard = createCard(context.getString(R.string.qu_ext_power_now).uppercase(Locale.getDefault())).first
        val pHeader = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        powerNowVal = TextView(context).apply {
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 30f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-light", Typeface.BOLD)
            text = "${PanelFormat.NONE} kW"
            maxLines = 1
        }
        powerStateVal = TextView(context).apply {
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 14.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.END
            text = ""
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        pHeader.addView(powerNowVal, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        pHeader.addView(powerStateVal)
        powerCard.addView(pHeader, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = u(4)
            bottomMargin = u(6)
        })

        powerGraph = PowerGraphView(context)
        powerCard.addView(powerGraph, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        col1.addView(powerCard, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1.38f).apply { bottomMargin = u(12) })

        condCard = createCard(context.getString(R.string.qu_ext_conditions).uppercase(Locale.getDefault())).first
        condCard.addView(View(context), LayoutParams(1, 0, 0.2f))
        val (c1, _, cv1) = createKeyValRow(context.getString(R.string.qu_ext_exterior))
        condExtVal = cv1
        val (c2, _, cv2) = createKeyValRow(context.getString(R.string.qu_ext_hvac_load))
        condHvacVal = cv2
        val (c3, cl3, cv3) = createKeyValRow(context.getString(R.string.qu_ext_drive_mode))
        condModeLabel = cl3
        condModeVal = cv3
        condCard.addView(c1, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        condCard.addView(c2, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        condCard.addView(c3, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        col1.addView(condCard, LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.82f))

        layoutHost.addView(col1, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.00f).apply { marginEnd = u(12) })

        // --- Columna 2: CONSUMO + EN QUÉ SE VA LA ENERGÍA ---
        col2 = LinearLayout(context).apply { orientation = VERTICAL }

        consCard = createCard(
            "${context.getString(R.string.qu_ext_consumption)} · ≈ ${context.getString(R.string.qu_ext_estimated)}".uppercase(Locale.getDefault()),
        ).first
        consCard.addView(View(context), LayoutParams(1, 0, 0.35f))
        val consRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val (kNow, _, tvNow) = createConsCol(context.getString(R.string.qu_ext_now))
        consNowVal = tvNow
        val (kTrip, tlTrip, tvTrip) = createConsCol(context.getString(R.string.qu_ext_trip_short))
        consTripLabel = tlTrip
        consTripVal = tvTrip
        val (kAvg, _, tvAvg) = createConsCol(context.getString(R.string.qu_ext_avg_short))
        consAvgVal = tvAvg
        consRow.addView(kNow, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        consRow.addView(kTrip, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        consRow.addView(kAvg, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        consCard.addView(consRow)
        consCard.addView(View(context), LayoutParams(1, 0, 0.3f))
        consCard.addView(TextView(context).apply {
            text = "kWh / 100 km"
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 13f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.END
        })
        col2.addView(consCard, LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.68f).apply { bottomMargin = u(12) })

        val (spCard, spTitle) = createCard(context.getString(R.string.qu_ext_where_energy_goes).uppercase(Locale.getDefault()))
        splitCard = spCard
        splitTitleTv = spTitle
        splitCard.addView(View(context), LayoutParams(1, 0, 0.2f))
        val categories = listOf(
            R.string.qu_ext_part_air to 0xFF38BDF8.toInt(),
            R.string.qu_ext_part_rolling to 0xFFA78BFA.toInt(),
            R.string.qu_ext_part_accel to PanelFormat.RED,
            R.string.qu_ext_part_hvac to PanelFormat.ACCENT,
            R.string.qu_ext_part_elec to PanelFormat.MUTED,
        )
        splitBars = categories.map { (resId, color) ->
            val holder = SplitRowHolder(context, context.getString(resId), color)
            splitCard.addView(holder.root, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
            holder
        }

        val recDivider = View(context).apply { setBackgroundColor(PanelFormat.OUTLINE) }
        splitCard.addView(recDivider, LayoutParams(LayoutParams.MATCH_PARENT, u(1).coerceAtLeast(1)).apply {
            topMargin = u(6)
            bottomMargin = u(8)
        })
        recoveredVal = TextView(context).apply {
            setTextColor(PanelFormat.TAB_ACTIVE_BG)
            setScaledTextSize(sf, 16f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            text = "${context.getString(R.string.qu_ext_recovered_short)}: ${PanelFormat.NONE}"
            maxLines = 1
        }
        splitCard.addView(recoveredVal)
        col2.addView(splitCard, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1.52f))

        layoutHost.addView(col2, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.02f).apply { marginEnd = u(12) })

        // --- Columna 3: COSTE + CO₂ EVITADO + CONSEJO ---
        col3 = LinearLayout(context).apply { orientation = VERTICAL }

        val (cCard, cTitle) = createCard(context.getString(R.string.qu_ext_trip_cost_title).uppercase(Locale.getDefault()))
        costCard = cCard
        costTitleTv = cTitle
        costCard.addView(View(context), LayoutParams(1, 0, 0.25f))
        costElecVal = TextView(context).apply {
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 27f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            text = "0,00 €"
            maxLines = 1
        }
        costVsVal = TextView(context).apply {
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 13.5f)
            text = ""
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        costSaveVal = TextView(context).apply {
            setTextColor(PanelFormat.TAB_ACTIVE_BG)
            setScaledTextSize(sf, 16.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            text = ""
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        costCard.addView(costElecVal)
        costCard.addView(costVsVal, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(4) })
        costCard.addView(costSaveVal, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(3) })
        costCard.addView(View(context), LayoutParams(1, 0, 0.25f))
        col3.addView(costCard, LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.85f).apply { bottomMargin = u(12) })

        val (coCard, coTitle) = createCard(context.getString(R.string.qu_ext_co2_avoided).uppercase(Locale.getDefault()))
        co2Card = coCard
        co2TitleTv = coTitle
        co2Card.addView(View(context), LayoutParams(1, 0, 0.25f))
        co2Val = TextView(context).apply {
            setTextColor(PanelFormat.TAB_ACTIVE_BG)
            setScaledTextSize(sf, 27f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            text = "0,0 kg"
            maxLines = 1
        }
        co2SubVal = TextView(context).apply {
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 13.5f)
            text = context.getString(R.string.qu_ext_co2_note)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        }
        co2Card.addView(co2Val)
        co2Card.addView(co2SubVal, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(4) })
        co2Card.addView(View(context), LayoutParams(1, 0, 0.25f))
        col3.addView(co2Card, LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.76f).apply { bottomMargin = u(12) })

        tipCard = createCard(context.getString(R.string.qu_ext_tip_title).uppercase(Locale.getDefault())).first
        tipCard.addView(View(context), LayoutParams(1, 0, 0.2f))
        tipVal = TextView(context).apply {
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 14.5f)
            setLineSpacing(u(2).toFloat(), 1.0f)
            text = context.getString(R.string.qu_ext_tip_idle)
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
        }
        tipCard.addView(tipVal)
        tipCard.addView(View(context), LayoutParams(1, 0, 0.25f))
        col3.addView(tipCard, LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.83f))

        layoutHost.addView(col3, LayoutParams(0, LayoutParams.MATCH_PARENT, 0.98f))

        scroll.addView(layoutHost, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun setCompactMode(compact: Boolean) {
        if (compactMode == compact) return
        compactMode = compact
        if (compact) {
            layoutHost.orientation = VERTICAL
            col1.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(12) }
            powerCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, u(255)).apply { bottomMargin = u(12) }
            condCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, u(160))

            col2.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(12) }
            consCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, u(150)).apply { bottomMargin = u(12) }
            splitCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, u(310))

            col3.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            costCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, u(145)).apply { bottomMargin = u(12) }
            co2Card.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, u(130)).apply { bottomMargin = u(12) }
            tipCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, u(135))
        } else {
            layoutHost.orientation = HORIZONTAL
            col1.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1.00f).apply { marginEnd = u(12) }
            powerCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1.38f).apply { bottomMargin = u(12) }
            condCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.82f)

            col2.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1.02f).apply { marginEnd = u(12) }
            consCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.68f).apply { bottomMargin = u(12) }
            splitCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1.52f)

            col3.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 0.98f)
            costCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.85f).apply { bottomMargin = u(12) }
            co2Card.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.76f).apply { bottomMargin = u(12) }
            tipCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.83f)
        }
    }

    fun bind(snap: SafeLeapBatteryProbe.VehicleSnapshot) {
        val res = resources
        val loc = Locale.getDefault()
        val ses = snap.session
        val nowMs = System.currentTimeMillis()
        val cloud = CompanionBridgeHost.cloudEnrich.value?.takeIf { it.isFresh(nowMs) }
        val freshCloudPower = TripSessionTracker.selectCloudPowerKw(
            isMoving = snap.isMoving || snap.gearCode == "D" || snap.gearCode == "R",
            chargingStatus = snap.chargingStatus,
            cloudPowerKw = cloud?.cloudPowerKw ?: Double.NaN,
            cloudAgeMs = if (cloud != null) nowMs - cloud.receivedAtMs else Long.MAX_VALUE,
        )

        val kw = freshCloudPower ?: ses.instantPowerKw
        val isRealBmsKw = freshCloudPower != null
        if (kw.isNaN()) {
            setText(powerNowVal, "${PanelFormat.NONE} kW")
            powerNowVal.setTextColor(PanelFormat.MUTED)
            setText(powerStateVal, res.getString(R.string.qu_ext_status_waiting_signals))
        } else {
            val prefix = if (kw > 0.05) "+" else ""
            val estPrefix = if (isRealBmsKw) "" else "≈ "
            setText(powerNowVal, "$estPrefix$prefix${PanelFormat.decimal1(kw, loc)} kW")
            powerNowVal.setTextColor(
                when {
                    kw < -0.3 -> PanelFormat.TAB_ACTIVE_BG
                    kw > 50.0 -> PanelFormat.AMBER
                    else -> PanelFormat.TEXT
                },
            )
            val stateWord = when {
                !snap.isMoving -> res.getString(R.string.qu_ext_parked)
                kw < -0.3 -> res.getString(R.string.qu_ext_regenerating)
                else -> res.getString(R.string.qu_ext_consuming)
            }
            setText(powerStateVal, if (isRealBmsKw) "$stateWord · Cloud" else "$stateWord · ${res.getString(R.string.qu_ext_estimated)}")
            powerStateVal.setTextColor(if (kw < -0.3) PanelFormat.TAB_ACTIVE_BG else PanelFormat.DIM)
        }
        powerGraph.setSamples(ses.powerHistoryKw, res.getString(R.string.qu_ext_graph_waiting))

        // Condiciones: Exterior real (AutoSDK o clima GPS), bomba de calor honesta y Temp. batería HV
        val effExt = snap.effectiveExteriorTempC
        val batTempC = ChargeLogEngine.resolveBatteryTempC(snap, nowMs)
        val extStr = if (effExt.isNaN()) PanelFormat.NONE else "${PanelFormat.number(effExt, loc)} °C"
        val batInline = if (snap.driveMode in 1..4 && !batTempC.isNaN()) " · 🔋 Bat ${PanelFormat.number(batTempC, loc)}°C" else ""
        setText(condExtVal, "$extStr$batInline")
        val hvacText = when {
            snap.acOn == false -> "OFF · 0,0 kW"
            ses.hvacPowerKw.isNaN() -> PanelFormat.NONE
            snap.acOn == true -> "≈ ${PanelFormat.decimal1(ses.hvacPowerKw, loc)} kW · ON"
            else -> "≈ ${PanelFormat.decimal1(ses.hvacPowerKw, loc)} kW"
        }
        setText(condHvacVal, hvacText)

        when (snap.driveMode) {
            1 -> {
                setText(condModeLabel, res.getString(R.string.qu_ext_drive_mode))
                setText(condModeVal, res.getString(R.string.qu_ext_mode_comfort))
            }
            2 -> {
                setText(condModeLabel, res.getString(R.string.qu_ext_drive_mode))
                setText(condModeVal, res.getString(R.string.qu_ext_mode_eco))
            }
            3 -> {
                setText(condModeLabel, res.getString(R.string.qu_ext_drive_mode))
                setText(condModeVal, res.getString(R.string.qu_ext_mode_sport))
            }
            4 -> {
                setText(condModeLabel, res.getString(R.string.qu_ext_drive_mode))
                setText(condModeVal, res.getString(R.string.qu_ext_mode_custom))
            }
            else -> {
                // C10 EU AutoSDK no expone tx 24: sustituimos por dato vivo útil (Temp. batería o Altitud)
                if (!batTempC.isNaN()) {
                    setText(condModeLabel, ExtendedI18n.tr(context, "Temp. batería", "Battery temp", "Akkutemperatur", "Temp. batteria", "Temp. bateria"))
                    setText(condModeVal, "${PanelFormat.number(batTempC, loc)} °C")
                } else if (!snap.effectiveAltitudeM.isNaN()) {
                    setText(condModeLabel, ExtendedI18n.tr(context, "Altitud", "Altitude", "Höhe", "Altitudine", "Altitude"))
                    setText(condModeVal, "${PanelFormat.number(snap.effectiveAltitudeM, loc)} m")
                } else {
                    setText(condModeLabel, res.getString(R.string.qu_ext_gear))
                    setText(condModeVal, snap.gearCode)
                }
            }
        }

        // Si el coche está aparcado y ya se archivó el viaje recién terminado, mostrar ese último viaje en Eficiencia
        val useLastTrip = ses.tripDistanceKm < 0.05 && ses.savedTrips.isNotEmpty()
        val lastTrip = if (useLastTrip) ses.savedTrips.first() else null

        bindCons(consNowVal, ses.instantKwh100, loc)
        setText(
            consTripLabel,
            if (lastTrip != null) ExtendedI18n.tr(context, "ÚLTIMO", "LAST", "LETZTE", "ULTIMO", "ÚLTIMO")
            else res.getString(R.string.qu_ext_trip_short).uppercase(loc),
        )
        bindCons(consTripVal, lastTrip?.avgKwh100 ?: ses.tripAvgKwh100, loc)
        bindCons(consAvgVal, TripSessionTracker.avgConsumptionAllTrips(ses.savedTrips), loc)

        val sp = lastTrip?.effectiveEnergySplit() ?: ses.energySplit
        val tripTag = if (lastTrip != null) " · ${PanelFormat.decimal1(lastTrip.distanceKm, loc)} KM" else ""
        setText(
            splitTitleTv,
            "${res.getString(R.string.qu_ext_where_energy_goes)} · ≈".uppercase(loc) + tripTag,
        )
        val total = sp.totalUsedKwh.coerceAtLeast(0.001)
        val vals = doubleArrayOf(sp.airKwh, sp.rollingKwh, sp.accelKwh, sp.hvacKwh, sp.electronicsKwh)
        for (i in splitBars.indices) {
            val pct = if (sp.totalUsedKwh > 0.01) ((vals[i] / total) * 100.0).coerceIn(0.0, 100.0) else 0.0
            splitBars[i].bind(pct, vals[i], loc)
        }
        setText(
            recoveredVal,
            "♻ ${res.getString(R.string.qu_ext_recovered_short)}: +${PanelFormat.decimal1(sp.recoveredKwh, loc)} kWh",
        )

        val km = lastTrip?.distanceKm ?: ses.tripDistanceKm
        val energyKwh = lastTrip?.energyKwh ?: ses.tripEnergyKwh
        val settings = com.andrerinas.openheadunit.utils.Settings(context)
        val elecCost = TripSessionTracker.electricCostEur(energyKwh, settings.activeElecEurKwh())
        val petrolCost = TripSessionTracker.petrolCostEur(km, eurPerLiter = settings.tariffPetrolEurL.toDouble().coerceIn(0.50, 4.00))
        val saving = (petrolCost - elecCost).coerceAtLeast(0.0)

        setText(
            costTitleTv,
            if (lastTrip != null) res.getString(R.string.qz_last_trip_cost) else res.getString(R.string.qu_ext_trip_cost_title).uppercase(loc),
        )
        setText(costElecVal, String.format(loc, "%.2f €", elecCost))
        setText(costVsVal, res.getString(R.string.qu_ext_vs_petrol, String.format(loc, "%.2f €", petrolCost)))
        setText(costSaveVal, res.getString(R.string.qu_ext_saving_eur, String.format(loc, "%.2f €", saving)))

        val co2 = TripSessionTracker.co2AvoidedKg(km)
        setText(
            co2TitleTv,
            if (lastTrip != null) ExtendedI18n.tr(context, "CO₂ EVITADO · ÚLTIMO", "CO₂ AVOIDED · LAST", "CO₂ VERMIEDEN · LETZTE", "CO₂ EVITATA · ULTIMO", "CO₂ EVITADO · ÚLTIMO")
            else res.getString(R.string.qu_ext_co2_avoided).uppercase(loc),
        )
        setText(co2Val, "${PanelFormat.decimal1(co2, loc)} kg")

        val tipText = when {
            !snap.speedKmh.isNaN() && snap.speedKmh > 115.0 -> res.getString(R.string.qu_ext_tip_speed)
            snap.regenMode == 1 && snap.isMoving -> res.getString(R.string.qu_ext_tip_regen)
            !ses.hvacPowerKw.isNaN() && ses.hvacPowerKw > 1.0 && snap.isMoving -> res.getString(R.string.qu_ext_tip_hvac)
            snap.isMoving -> res.getString(R.string.qu_ext_tip_smooth)
            lastTrip != null -> String.format(
                loc,
                ExtendedI18n.tr(
                    context,
                    "Último viaje: %.1f km a %.1f kWh/100 km. Ahorraste %.2f € y evitaste %.1f kg de CO₂.",
                    "Last trip: %.1f km at %.1f kWh/100 km. Saved %.2f € and avoided %.1f kg CO₂.",
                    "Letzte Fahrt: %.1f km bei %.1f kWh/100 km. %.2f € gespart & %.1f kg CO₂ vermieden.",
                    "Ultimo viaggio: %.1f km a %.1f kWh/100 km. Risparmiati %.2f € ed evitati %.1f kg di CO₂.",
                    "Última viagem: %.1f km a %.1f kWh/100 km. Poupaste %.2f € e evitaste %.1f kg de CO₂.",
                ),
                lastTrip.distanceKm,
                lastTrip.avgKwh100,
                saving,
                co2,
            )
            else -> res.getString(R.string.qu_ext_tip_idle)
        }
        setText(tipVal, tipText)
    }

    private fun bindCons(tv: TextView, v: Double, loc: Locale) {
        if (v.isNaN()) {
            setText(tv, PanelFormat.NONE)
            tv.setTextColor(PanelFormat.MUTED)
            return
        }
        setText(tv, PanelFormat.decimal1(v, loc))
        tv.setTextColor(
            when {
                v < 15.0 -> PanelFormat.TAB_ACTIVE_BG
                v < 21.0 -> PanelFormat.ACCENT
                v < 27.0 -> PanelFormat.AMBER
                else -> PanelFormat.RED
            },
        )
    }

    private inner class SplitRowHolder(context: Context, title: String, color: Int) {
        val root: LinearLayout = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        private val rightText: TextView
        private val fillView: View
        private val restView: View

        init {
            val head = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            head.addView(TextView(context).apply {
                text = title
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 14.5f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = u(6) })
            rightText = TextView(context).apply {
                setTextColor(PanelFormat.DIM)
                setScaledTextSize(sf, 14f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                text = "0%"
                maxLines = 1
            }
            head.addView(rightText)
            root.addView(head)

            val track = LinearLayout(context).apply {
                orientation = HORIZONTAL
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(u(7).toFloat())
                    setColor(PanelFormat.SURFACE_TOP)
                }
            }
            fillView = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(u(7).toFloat())
                    setColor(color)
                }
            }
            restView = View(context)
            track.addView(fillView, LayoutParams(0, LayoutParams.MATCH_PARENT, 0f))
            track.addView(restView, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            root.addView(track, LayoutParams(LayoutParams.MATCH_PARENT, u(11)).apply { topMargin = u(5) })
        }

        fun bind(pct: Double, kwh: Double, loc: Locale) {
            val label = "${pct.roundToInt()}% · ${PanelFormat.decimal1(kwh, loc)} kWh"
            setText(rightText, label)
            val f = (pct / 100.0).toFloat().coerceIn(0f, 1f)
            val fillLp = fillView.layoutParams as LayoutParams
            val restLp = restView.layoutParams as LayoutParams
            if (fillLp.weight != f) {
                fillLp.weight = f
                restLp.weight = (1f - f).coerceAtLeast(0f)
                fillView.layoutParams = fillLp
                restView.layoutParams = restLp
            }
        }
    }

    private fun createCard(title: String): Pair<LinearLayout, TextView> {
        val titleTv = TextView(context).apply {
            text = title
            setTextColor(PanelFormat.FAINT)
            setScaledTextSize(sf, 12.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = 0.08f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(u(15), u(12), u(15), u(12))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(20).toFloat())
                setColor(PanelFormat.SURFACE)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
            }
            addView(titleTv)
        }
        return card to titleTv
    }

    private fun createKeyValRow(label: String): Triple<LinearLayout, TextView, TextView> {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val labelTv = TextView(context).apply {
            text = label
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 14.5f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val valTv = TextView(context).apply {
            text = PanelFormat.NONE
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 16f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.END
            maxLines = 1
        }
        row.addView(labelTv, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = u(6) })
        row.addView(valTv)
        return Triple(row, labelTv, valTv)
    }

    private fun createConsCol(label: String): Triple<LinearLayout, TextView, TextView> {
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val labelTv = TextView(context).apply {
            text = label.uppercase(Locale.getDefault())
            setTextColor(PanelFormat.FAINT)
            setScaledTextSize(sf, 12f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = 0.06f
            maxLines = 1
        }
        val valTv = TextView(context).apply {
            text = PanelFormat.NONE
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 27f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
        }
        box.addView(labelTv)
        box.addView(valTv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(3) })
        return Triple(box, labelTv, valTv)
    }

    private fun setText(tv: TextView, value: String) {
        if (tv.text?.toString() != value) tv.text = value
    }

    private fun u(v: Int): Int = (v * sf).roundToInt()
}
