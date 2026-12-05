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
import com.headqlink.unit.bridgehost.CompanionBridgeHost
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pestaña **Coche › Conducción** de **Qonecta Unit+** (antes Conducción + Instrumentos):
 * cuadro deportivo ([SportCockpitDialView]), fuerzas G ([GForceMeterView]) y el viaje en curso.
 *
 * Solo se muestran las filas con dato en este coche (el volante, los modos o el barómetro no
 * existen en todos los Leapmotor) y lo calculado por Qonecta lleva «≈ … estimado».
 */
class CarInstrumentsTabView(
    context: Context,
    private val settings: Settings? = null,
) : LinearLayout(context) {

    private val sf = PanelScale.factor(context)

    private val layoutHost: LinearLayout
    private val powerRegenBar: PowerRegenBarView
    private val topPairRow: LinearLayout
    private val col1: LinearLayout
    private val col2: LinearLayout
    private val col3: LinearLayout

    private val sportDial: SportCockpitDialView
    private val smoothScoreTv: TextView
    private lateinit var gMeter: GForceMeterView

    private val gForceTitleTv: TextView
    private val tripTitleTv: TextView
    private val rowTime: Row
    private val rowUsed: Row
    private val rowRecovered: Row
    private val rowBattery: Row
    private val rowDriveMode: Row
    private val rowRegen: Row
    private val rowAltitude: Row
    private val rowTilt: Row
    private val estNoteTv: TextView

    /** A label/value line that hides itself (and its divider) when there is nothing to show. */
    private class Row(val box: View, val divider: View, val label: TextView, val value: TextView) {
        fun show(text: String?) {
            val vis = if (text.isNullOrEmpty() || text == PanelFormat.NONE) View.GONE else View.VISIBLE
            if (vis == View.VISIBLE && value.text.toString() != text) value.text = text
            if (box.visibility != vis) {
                box.visibility = vis
                divider.visibility = vis
            }
        }
    }

    private var compactMode = false
    private var prevSpeedKmh = Double.NaN
    private var prevSampleMs = 0L
    private var filteredLongG = 0f
    private var filteredLatG = 0f
    private var prevBearingDeg = Double.NaN
    private var peakSpeedKmh = 0.0
    private var smoothnessAvg = 98.0

    init {
        orientation = VERTICAL
        setBackgroundColor(PanelFormat.BG)

        val outerWrap = LinearLayout(context).apply { orientation = VERTICAL }
        powerRegenBar = PowerRegenBarView(context)
        outerWrap.addView(powerRegenBar, LayoutParams(LayoutParams.MATCH_PARENT, u(48)).apply { bottomMargin = u(10) })

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        layoutHost = LinearLayout(context).apply { orientation = HORIZONTAL }
        topPairRow = LinearLayout(context).apply { orientation = HORIZONTAL }

        // Columna 1: Cuadro Deportivo EV (velocímetro 270° segmentado + arco potencia/regen + volante)
        col1 = LinearLayout(context).apply {
            orientation = VERTICAL
            background = cardBg()
            setPadding(u(16), u(12), u(16), u(12))
        }
        val c1Head = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        c1Head.addView(sectionLabel(context.getString(R.string.qu_plus_inst_cluster)), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val resetBtn = TextView(context).apply {
            text = context.getString(R.string.qv_reset)
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 12f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            setPadding(u(12), u(4), u(12), u(4))
            isClickable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(12).toFloat())
                setColor(PanelFormat.SURFACE_HI)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
            }
            setOnClickListener {
                peakSpeedKmh = 0.0
                gMeter.resetPeak()
                smoothnessAvg = 100.0
                android.widget.Toast.makeText(context, "Picos reiniciados", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        c1Head.addView(resetBtn)
        col1.addView(c1Head)

        sportDial = SportCockpitDialView(context)
        col1.addView(sportDial, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = u(4)
        })

        // Columna 2: Medidor de Fuerzas G + Suavidad
        col2 = LinearLayout(context).apply {
            orientation = VERTICAL
            background = cardBg()
            setPadding(u(16), u(12), u(16), u(12))
        }
        val c2Head = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        gForceTitleTv = sectionLabel(context.getString(R.string.qu_plus_inst_gforce))
        c2Head.addView(gForceTitleTv, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        smoothScoreTv = TextView(context).apply {
            text = "${context.getString(R.string.qu_plus_inst_smooth)}: 98%"
            setTextColor(PanelFormat.ACCENT)
            setScaledTextSize(sf, 13f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
        }
        c2Head.addView(smoothScoreTv)
        col2.addView(c2Head)

        gMeter = GForceMeterView(context).apply {
            isClickable = true
            setOnClickListener {
                SafeDeviceSensorsProbe.calibrateZero()
                android.widget.Toast.makeText(context, "IMU Pitch/Roll · 0,0°", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        col2.addView(gMeter, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = u(4)
        })

        // Columna 3: el viaje en curso (o el último al aparcar). Batería en detalle, clima y sondas
        // viven en Estado; aquí solo lo que importa al conducir.
        col3 = LinearLayout(context).apply {
            orientation = VERTICAL
            background = cardBg()
            setPadding(u(16), u(12), u(16), u(12))
        }
        tripTitleTv = sectionLabel(context.getString(R.string.qu_ext_drive_session))
        col3.addView(tripTitleTv)

        rowTime = addTelemetryRow(col3, context.getString(R.string.qu_ext_trip_time))
        rowBattery = addTelemetryRow(col3, context.getString(R.string.qu_battery))
        rowUsed = addTelemetryRow(col3, context.getString(R.string.qu_ext_energy_used_est))
        rowRecovered = addTelemetryRow(col3, context.getString(R.string.qu_ext_energy_recovered_est))
        rowDriveMode = addTelemetryRow(col3, context.getString(R.string.qu_ext_drive_mode))
        rowRegen = addTelemetryRow(col3, context.getString(R.string.qu_ext_regen_label))
        rowAltitude = addTelemetryRow(col3, context.getString(R.string.qu_ext_altitude))
        rowTilt = addTelemetryRow(col3, context.getString(R.string.qu_ext_tilt))

        col3.addView(View(context), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        estNoteTv = TextView(context).apply {
            text = context.getString(R.string.qu_ext_estimated_note)
            setTextColor(PanelFormat.FAINT)
            setScaledTextSize(sf, 12f)
            setLineSpacing(0f, 1.1f)
        }
        col3.addView(estNoteTv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(8) })

        topPairRow.addView(col1, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.12f).apply { marginEnd = u(12) })
        topPairRow.addView(col2, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.05f))

        layoutHost.addView(topPairRow, LayoutParams(0, LayoutParams.MATCH_PARENT, 2.17f).apply { marginEnd = u(12) })
        layoutHost.addView(col3, LayoutParams(0, LayoutParams.MATCH_PARENT, 0.98f))

        scroll.addView(layoutHost, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        outerWrap.addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(outerWrap, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun setCompactMode(compact: Boolean) {
        if (compactMode == compact) return
        compactMode = compact
        if (compact) {
            layoutHost.orientation = VERTICAL
            topPairRow.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, u(365)).apply { bottomMargin = u(12) }
            col3.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        } else {
            layoutHost.orientation = HORIZONTAL
            topPairRow.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 2.17f).apply { marginEnd = u(12) }
            col3.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 0.98f)
        }
    }

    fun bind(snap: SafeLeapBatteryProbe.VehicleSnapshot) {
        val loc = Locale.getDefault()
        val nowMs = System.currentTimeMillis()
        val cloud = CompanionBridgeHost.cloudEnrich.value?.takeIf { it.isFresh(nowMs) }
        val freshCloudKw = TripSessionTracker.selectCloudPowerKw(
            isMoving = snap.isMoving || snap.gearCode == "D" || snap.gearCode == "R",
            chargingStatus = snap.chargingStatus,
            cloudPowerKw = cloud?.cloudPowerKw ?: Double.NaN,
            cloudAgeMs = if (cloud != null) nowMs - cloud.receivedAtMs else Long.MAX_VALUE,
        )

        val spd = if (snap.speedKmh.isNaN()) 0.0 else snap.speedKmh.coerceAtLeast(0.0)
        if (spd > peakSpeedKmh) peakSpeedKmh = spd

        val ses = snap.session
        val useLast = ses.tripDistanceKm < 0.05 && ses.savedTrips.isNotEmpty()
        val lastTrip = if (useLast) ses.savedTrips.first() else null
        val dispTripKm = lastTrip?.distanceKm ?: ses.tripDistanceKm
        val dispAvgSpd = lastTrip?.avgSpeedKmh ?: ses.tripAvgSpeedKmh
        val dispMaxSpd = maxOf(peakSpeedKmh, lastTrip?.maxSpeedKmh ?: ses.tripMaxSpeedKmh)

        val rawKw = freshCloudKw ?: ses.instantPowerKw
        val kw = if (rawKw.isNaN()) 0.0 else rawKw
        val kwPrefix = if (kw >= 0) "+" else ""
        val kwLabel = when {
            rawKw.isNaN() && !snap.hasAnyCarData -> "0,0 kW"
            freshCloudKw != null -> String.format(loc, "%s%.1f kW", kwPrefix, kw)
            else -> PanelFormat.estimatedKw(context, kw, loc)
        }

        val prof = ChargeLogEngine.resolveProfile(settings?.c10Variant, snap.nominalBatteryKwh, snap.isReev)
        val batTempC = ChargeLogEngine.resolveBatteryTempC(snap, nowMs)

        powerRegenBar.setPower(
            powerKw = kw,
            powerLabel = kwLabel,
            maxPowerKw = prof.motorPowerKw.toFloat(),
        )
        sportDial.setData(
            speedKmh = spd,
            maxSpeedKmh = dispMaxSpd,
            avgSpeedKmh = dispAvgSpd,
            tripKm = dispTripKm,
            powerKw = kw,
            // Short inside the dial (the long «· estimado» runs into the 0/180 scale numbers).
            powerLabel = if (freshCloudKw == null && !rawKw.isNaN()) String.format(loc, "≈ %s%.1f kW", kwPrefix, kw) else kwLabel,
            gearCode = snap.gearCode,
            steeringDeg = snap.steeringAngleDeg,
            useMph = snap.prefersMiles,
            maxPowerKw = prof.motorPowerKw.toFloat(),
        )

        val hw = snap.deviceSensors
        val usingRealImu = !snap.isDemo && hw.hasAccelerometer && hw.lastImuSampleMs > 0L
        val bearingDeg = snap.nmeaFix?.bearingDeg ?: Double.NaN
        if (snap.isDemo) {
            val phase = (nowMs / 900.0)
            gMeter.updateG(
                lateralG = (kotlin.math.sin(phase) * 0.28).toFloat(),
                longitudinalG = (kotlin.math.cos(phase * 0.7) * 0.22).toFloat(),
            )
            prevSpeedKmh = spd
            prevBearingDeg = bearingDeg
            prevSampleMs = nowMs
        } else if (usingRealImu) {
            gMeter.updateG(lateralG = hw.lateralG, longitudinalG = hw.longitudinalG)
            val instantSmooth = (100.0 - abs(hw.longitudinalG) * 65.0 - abs(hw.lateralG) * 45.0).coerceIn(55.0, 100.0)
            smoothnessAvg = smoothnessAvg * 0.92 + instantSmooth * 0.08
            prevSpeedKmh = spd
            prevBearingDeg = bearingDeg
            prevSampleMs = nowMs
        } else {
            val elapsedMs = nowMs - prevSampleMs
            if (prevSampleMs == 0L || prevSpeedKmh.isNaN()) {
                prevSpeedKmh = spd
                prevBearingDeg = bearingDeg
                prevSampleMs = nowMs
                filteredLongG = 0f
                filteredLatG = 0f
                gMeter.updateG(0f, 0f)
            } else if (elapsedMs >= 450L) {
                val (latG, longG) = estimateKinematicG(
                    prevSpeedKmh = prevSpeedKmh,
                    speedKmh = spd,
                    dtSec = elapsedMs / 1000.0,
                    steeringAngleDeg = snap.steeringAngleDeg,
                    prevBearingDeg = prevBearingDeg,
                    bearingDeg = bearingDeg,
                    prevLongG = filteredLongG,
                    prevLatG = filteredLatG,
                )
                filteredLatG = latG
                filteredLongG = longG
                prevSpeedKmh = spd
                prevBearingDeg = bearingDeg
                prevSampleMs = nowMs
                gMeter.updateG(filteredLatG, filteredLongG)
                val instantSmooth = (100.0 - abs(longG) * 65.0 - abs(latG) * 45.0).coerceIn(55.0, 100.0)
                smoothnessAvg = smoothnessAvg * 0.92 + instantSmooth * 0.08
            } else {
                gMeter.updateG(filteredLatG, filteredLongG)
            }
        }

        smoothScoreTv.text = "${context.getString(R.string.qu_plus_inst_smooth)}: ${smoothnessAvg.roundToInt()}%"

        gForceTitleTv.text = (
            if (usingRealImu || snap.isDemo) context.getString(R.string.qu_plus_inst_gforce)
            else context.getString(R.string.qu_ext_gforce_est)
        ).uppercase(loc)

        tripTitleTv.text = (
            if (lastTrip != null) context.getString(R.string.qu_ext_last_trip)
            else context.getString(R.string.qu_ext_drive_session)
        ).uppercase(loc)
        val dispDur = lastTrip?.durationSec ?: ses.tripDurationSec
        val dispEnergy = lastTrip?.energyKwh ?: ses.tripEnergyKwh
        val dispRecov = lastTrip?.recoveredKwh ?: ses.tripRecoveredKwh
        rowTime.show(formatDuration(dispDur))

        val useMph = snap.prefersMiles
        rowBattery.show(
            if (!snap.hasBatteryData) null else listOfNotNull(
                "${PanelFormat.number(snap.socPct, loc)} %",
                snap.evRangeKm.takeIf { !it.isNaN() }?.let {
                    if (useMph) "${PanelFormat.number(it * 0.621371, loc)} mi" else "${PanelFormat.number(it, loc)} km"
                },
            ).joinToString(" · "),
        )
        rowUsed.show(if (dispEnergy.isNaN()) null else "≈ ${PanelFormat.decimal1(dispEnergy, loc)} kWh")
        rowRecovered.show(if (dispRecov.isNaN() || dispRecov <= 0.0) null else "≈ +${PanelFormat.decimal1(dispRecov, loc)} kWh")

        // Modes only on cars that report them (the B10 does, the C10 does not).
        rowDriveMode.show(
            when (snap.driveMode) {
                1 -> context.getString(R.string.qu_ext_mode_comfort)
                2 -> context.getString(R.string.qu_ext_mode_eco)
                3 -> context.getString(R.string.qu_ext_mode_sport)
                4 -> context.getString(R.string.qu_ext_mode_custom)
                else -> null
            },
        )
        rowRegen.show(
            when (snap.regenMode) {
                1 -> context.getString(R.string.qu_ext_regen_soft)
                2 -> context.getString(R.string.qu_ext_regen_standard)
                3 -> context.getString(R.string.qu_ext_regen_strong)
                else -> null
            },
        )

        val altM = snap.effectiveAltitudeM
        rowAltitude.show(
            listOfNotNull(
                altM.takeIf { !it.isNaN() }?.let { String.format(loc, "%.0f m", it) },
                hw.pressureHpa.takeIf { !it.isNaN() }?.let { String.format(loc, "%.0f hPa", it) },
            ).joinToString(" · ").ifEmpty { null },
        )
        rowTilt.show(
            if (!hw.pitchDeg.isNaN() && !hw.rollDeg.isNaN()) String.format(loc, "%+.1f° / %+.1f°", hw.pitchDeg, hw.rollDeg) else null,
        )
    }

    private fun formatDuration(sec: Long): String {
        if (sec < 60L) return "${sec.coerceAtLeast(0L)} s"
        val min = sec / 60L
        return if (min >= 60L) "${min / 60L} h ${min % 60L} min" else "$min min"
    }

    private fun sectionLabel(title: String): TextView = TextView(context).apply {
        text = title.uppercase(Locale.getDefault())
        setTextColor(PanelFormat.FAINT)
        setScaledTextSize(sf, 12.5f)
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        letterSpacing = 0.08f
    }

    private fun addTelemetryRow(parent: LinearLayout, label: String): Row {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, u(6), 0, u(6))
        }
        val labelTv = TextView(context).apply {
            text = label
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 14f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        row.addView(labelTv, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = u(8) })
        val valueTv = TextView(context).apply {
            text = PanelFormat.NONE
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 14.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.END
            maxLines = 1
        }
        row.addView(valueTv)
        parent.addView(row)
        val divider = View(context).apply { setBackgroundColor(0x14FFFFFF) }
        parent.addView(divider, LayoutParams(LayoutParams.MATCH_PARENT, u(1).coerceAtLeast(1)))
        return Row(row, divider, labelTv, valueTv)
    }

    private fun cardBg(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = PanelLook.corner(u(18).toFloat())
        setColor(PanelFormat.SURFACE)
        setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
    }

    private fun u(v: Int): Int = (v * sf).roundToInt()

    companion object {
        private const val G_EMA_ALPHA = 0.28f
        private const val MAX_KINEMATIC_G = 0.85

        internal fun normalizeDeltaDeg(rawDeg: Double): Double {
            var d = rawDeg % 360.0
            if (d > 180.0) d -= 360.0
            if (d < -180.0) d += 360.0
            return d
        }

        /**
         * Estima fuerzas G suavizadas sin IMU hardware, filtrando saltos de cuantificación de velocidad
         * y calculando fuerza lateral por guiñada GPS NMEA cuando `steeringAngleDeg` es `NaN`.
         *
         * @return `Pair(lateralG, longitudinalG)`
         */
        fun estimateKinematicG(
            prevSpeedKmh: Double,
            speedKmh: Double,
            dtSec: Double,
            steeringAngleDeg: Double,
            prevBearingDeg: Double,
            bearingDeg: Double,
            prevLongG: Float,
            prevLatG: Float,
        ): Pair<Float, Float> {
            if (dtSec <= 0.05 || dtSec > 2.5 || prevSpeedKmh.isNaN() || speedKmh.isNaN()) {
                return (prevLatG * 0.6f) to (prevLongG * 0.6f)
            }
            if (speedKmh < 1.5) {
                return (prevLatG * 0.55f) to (prevLongG * 0.55f)
            }
            val dvKmh = speedKmh - prevSpeedKmh
            if (dtSec < 1.0 && abs(dvKmh) > 22.0) {
                return (prevLatG * 0.85f) to (prevLongG * 0.85f)
            }
            val dvMs = dvKmh / 3.6
            val rawLongG = ((dvMs / dtSec) / 9.81).coerceIn(-MAX_KINEMATIC_G, MAX_KINEMATIC_G).toFloat()
            val vMs = speedKmh / 3.6
            val rawLatG = when {
                !steeringAngleDeg.isNaN() -> {
                    val wheelRad = Math.toRadians(steeringAngleDeg / 15.0)
                    ((vMs * vMs * kotlin.math.sin(wheelRad) / 2.825) / 9.81)
                        .coerceIn(-MAX_KINEMATIC_G, MAX_KINEMATIC_G)
                        .toFloat()
                }
                speedKmh >= 10.0 && !prevBearingDeg.isNaN() && !bearingDeg.isNaN() -> {
                    val dYawDeg = normalizeDeltaDeg(bearingDeg - prevBearingDeg)
                    val omegaRadPerSec = Math.toRadians(dYawDeg) / dtSec
                    ((vMs * omegaRadPerSec) / 9.81)
                        .coerceIn(-MAX_KINEMATIC_G, MAX_KINEMATIC_G)
                        .toFloat()
                }
                else -> 0f
            }
            val smoothedLat = prevLatG * (1f - G_EMA_ALPHA) + rawLatG * G_EMA_ALPHA
            val smoothedLong = prevLongG * (1f - G_EMA_ALPHA) + rawLongG * G_EMA_ALPHA
            return smoothedLat to smoothedLong
        }
    }
}
