package com.headqlink.unit.extended

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pestaña **Coche › Cargas** de **Qonecta Unit+**:
 * - Gráfica de **Curva de Carga (kW vs % SoC)** comparada con la curva CC oficial de cada variante del C10
 *   (**Pro 400V · ProMax 800V · ProMax AWD · EV Híbrido REEV**), seleccionable manualmente o vía AutoSDK.
 * - Píldora en vivo de temperatura de batería HV (Companion Cloud / DEMO) y ficha técnica oficial.
 * - Historial local de hasta 40 sesiones (CA/CC, kWh, pico kW, tiempo y coste estimado en €).
 * - Totalmente adaptable a Pantalla Dividida 50/50.
 */
class CarChargesTabView(
    context: Context,
    private val settings: Settings,
    private val onVariantChanged: () -> Unit = {},
) : LinearLayout(context) {

    private val sf = PanelScale.factor(context)
    private val dateFmt = SimpleDateFormat("dd MMM · HH:mm", Locale.getDefault())

    private val mainRow: LinearLayout
    private val leftCol: LinearLayout
    private val rightCard: LinearLayout

    private val batTempBadgeTv: TextView
    private val statusBadgeTv: TextView
    private val variantPills = LinkedHashMap<String, TextView>()
    private val headlineTv: TextView
    private val subMetricsTv: TextView
    private val specsStripTv: TextView
    private val curveChart: ChargeCurveChartView

    private val totalsTv: TextView
    private val historyListCol: LinearLayout

    private var compactMode = false
    private var lastState: ChargeLogEngine.State? = null
    private var lastSnapshot: SafeLeapBatteryProbe.VehicleSnapshot? = null
    private var lastProfileId: String? = null
    private var currentProfile: ChargeLogEngine.VehicleChargeProfile =
        ChargeLogEngine.resolveProfile(settings.c10Variant, Double.NaN, isReev = false)
    private var selectedSessionId: Long? = null

    init {
        orientation = VERTICAL
        setBackgroundColor(PanelFormat.BG)

        val outerScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }

        mainRow = LinearLayout(context).apply { orientation = HORIZONTAL }

        // Columna izquierda: tarjeta de curva de carga
        leftCol = LinearLayout(context).apply {
            orientation = VERTICAL
            background = cardBg()
            setPadding(u(18), u(14), u(18), u(14))
        }

        val curveHeader = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        curveHeader.addView(
            TextView(context).apply {
                text = context.getString(R.string.qu_plus_charge_curve_title).uppercase(Locale.getDefault())
                setTextColor(PanelFormat.FAINT)
                setScaledTextSize(sf, 13.5f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f),
        )
        batTempBadgeTv = TextView(context).apply {
            text = context.getString(R.string.qw_batt_none)
            setTextColor(PanelFormat.FAINT)
            setScaledTextSize(sf, 12f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            setPadding(u(10), u(4), u(10), u(4))
            maxLines = 1
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(12).toFloat())
                setColor(PanelFormat.SURFACE_HI)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
            }
        }
        curveHeader.addView(batTempBadgeTv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = u(8)
        })
        statusBadgeTv = TextView(context).apply {
            text = context.getString(R.string.qu_ext_charging_unplugged)
            setTextColor(PanelFormat.ACCENT)
            setScaledTextSize(sf, 13.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
        }
        curveHeader.addView(statusBadgeTv)
        leftCol.addView(curveHeader, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Selector táctil de variante Leapmotor (Auto · C10 · B10 · B05 · B03X)
        val variantScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val variantRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val variantOptions = listOf("auto" to context.getString(R.string.qx_auto)) +
            ChargeLogEngine.ALL_PROFILES.map { it.settingKey to it.chipLabel }
        for ((key, label) in variantOptions) {
            val chip = TextView(context).apply {
                text = label
                setScaledTextSize(sf, 12.5f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                setPadding(u(12), u(5), u(12), u(5))
                isClickable = true
                setOnClickListener {
                    settings.c10Variant = key
                    selectedSessionId = null
                    applyVariantChipStyles()
                    onVariantChanged()
                    lastSnapshot?.let { bind(it) } ?: applyStandaloneProfileState()
                }
            }
            variantPills[key] = chip
            variantRow.addView(chip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = u(6)
            })
        }
        variantScroll.addView(variantRow)
        leftCol.addView(variantScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = u(8)
        })
        applyVariantChipStyles()

        headlineTv = TextView(context).apply {
            text = context.getString(R.string.qu_plus_charge_ref_title)
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 21f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        leftCol.addView(headlineTv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = u(6)
        })

        subMetricsTv = TextView(context).apply {
            text = context.getString(R.string.qu_plus_charge_ref_sub)
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 14f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        leftCol.addView(subMetricsTv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = u(2)
        })

        specsStripTv = TextView(context).apply {
            text = ""
            setTextColor(PanelFormat.ACCENT)
            setScaledTextSize(sf, 12.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            setPadding(u(10), u(5), u(10), u(5))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(10).toFloat())
                setColor(PanelFormat.SURFACE_HI)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
            }
        }
        leftCol.addView(specsStripTv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = u(6)
            bottomMargin = u(8)
        })
        updateSpecsStrip()

        curveChart = ChargeCurveChartView(context).apply {
            setCurve(emptyList(), isDc = true, vehicleProfile = currentProfile)
        }
        leftCol.addView(curveChart, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        mainRow.addView(leftCol, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.3f).apply { marginEnd = u(12) })

        // Columna derecha: historial de sesiones
        rightCard = LinearLayout(context).apply {
            orientation = VERTICAL
            background = cardBg()
            setPadding(u(16), u(14), u(16), u(14))
        }
        rightCard.addView(
            TextView(context).apply {
                text = context.getString(R.string.qu_plus_charge_history_title).uppercase(Locale.getDefault())
                setTextColor(PanelFormat.FAINT)
                setScaledTextSize(sf, 13.5f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            },
        )
        totalsTv = TextView(context).apply {
            text = ""
            setTextColor(PanelFormat.ACCENT)
            setScaledTextSize(sf, 14.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        }
        rightCard.addView(totalsTv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = u(4)
            bottomMargin = u(10)
        })

        val histScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        historyListCol = LinearLayout(context).apply { orientation = VERTICAL }
        histScroll.addView(historyListCol, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        rightCard.addView(histScroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        mainRow.addView(rightCard, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        outerScroll.addView(mainRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(outerScroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun setCompactMode(compact: Boolean) {
        if (compactMode == compact) return
        compactMode = compact
        if (compact) {
            mainRow.orientation = VERTICAL
            leftCol.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, u(340)).apply { bottomMargin = u(10) }
            rightCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        } else {
            mainRow.orientation = HORIZONTAL
            leftCol.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1.3f).apply { marginEnd = u(12) }
            rightCard.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        }
    }

    fun bind(snap: SafeLeapBatteryProbe.VehicleSnapshot) {
        lastSnapshot = snap
        currentProfile = ChargeLogEngine.resolveProfile(settings.c10Variant, snap.nominalBatteryKwh, snap.isReev)
        applyVariantChipStyles()
        updateSpecsStrip()
        renderBatTempBadge(ChargeLogEngine.resolveBatteryTempC(snap))

        val st = ChargeLogEngine.onSnapshot(context, snap, variantOverride = settings.c10Variant)
        val prev = lastState
        lastState = st
        // Reconstruimos la lista si cambia el nº de sesiones, la primera sesión o la variante activa
        val profileChanged = lastProfileId != currentProfile.id
        lastProfileId = currentProfile.id
        val historyChanged = prev == null || profileChanged || prev.history.size != st.history.size ||
            (prev.history.firstOrNull()?.id != st.history.firstOrNull()?.id)
        if (historyChanged) {
            renderHistory(st)
        }
        renderFocus(st)
    }

    private fun applyStandaloneProfileState() {
        val snap = SafeLeapBatteryProbe.snapshot.value
        bind(snap)
    }

    private fun applyVariantChipStyles() {
        val sel = settings.c10Variant.lowercase(Locale.ROOT)
        val activeKey = if (variantPills.containsKey(sel)) sel else "auto"
        for ((key, tv) in variantPills) {
            val active = key == activeKey
            tv.setTextColor(if (active) PanelFormat.TAB_ACTIVE_TEXT else PanelFormat.DIM)
            tv.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(14).toFloat())
                if (active) {
                    setColor(PanelFormat.TAB_ACTIVE_BG)
                } else {
                    setColor(PanelFormat.SURFACE_HI)
                    setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
                }
            }
        }
    }

    private fun updateSpecsStrip() {
        val loc = Locale.getDefault()
        val p = currentProfile
        val z100 = if (abs(p.zeroTo100Sec * 10.0 - (p.zeroTo100Sec * 10.0).roundToInt()) < 0.05) {
            String.format(loc, "%.1f", p.zeroTo100Sec)
        } else {
            String.format(loc, "%.2f", p.zeroTo100Sec)
        }
        val chargeWindow = if (p.charge10to80Min > 0) {
            "10–80% ${p.charge10to80Min} min"
        } else {
            "30–80% ${p.charge30to80Min} min"
        }
        specsStripTv.text = if (p.isReev) {
            String.format(
                loc,
                "28,4 kWh + 50 L · %d %s · %d Nm · 0–100 %s s · WLTP %d km (%.1f kWh/100) · DC %.0f kW (%s)",
                p.horsePowerCv, context.getString(R.string.qw_hp_unit), p.torqueNm, z100, p.wltpRangeKm, p.wltpKwhPer100, p.peakKw, chargeWindow,
            )
        } else {
            String.format(
                loc,
                "%.1f kWh · %dV · %s · %d %s (%d Nm) · 0–100 %s s · WLTP %d km (%.1f kWh/100) · DC %.0f kW (%s)",
                p.nominalKwh, p.voltageV, p.drivetrain, p.horsePowerCv, context.getString(R.string.qw_hp_unit), p.torqueNm, z100, p.wltpRangeKm, p.wltpKwhPer100, p.peakKw, chargeWindow,
            )
        }
    }

    private fun renderBatTempBadge(tempC: Double) {
        val loc = Locale.getDefault()
        val band = ChargeLogEngine.classifyBatteryTemp(tempC)
        val (text, color) = when (band) {
            ChargeLogEngine.BatteryTempBand.UNKNOWN -> context.getString(R.string.qw_batt_unknown) to PanelFormat.FAINT
            ChargeLogEngine.BatteryTempBand.COLD ->
                context.getString(R.string.qz_batt_cold, PanelFormat.number(tempC, loc)) to PanelFormat.ACCENT
            ChargeLogEngine.BatteryTempBand.COOL ->
                context.getString(R.string.qw_batt_cool, PanelFormat.number(tempC, loc)) to PanelFormat.AMBER
            ChargeLogEngine.BatteryTempBand.OPTIMAL ->
                context.getString(R.string.qz_batt_optimal, PanelFormat.number(tempC, loc)) to PanelFormat.TAB_ACTIVE_BG
            ChargeLogEngine.BatteryTempBand.HOT ->
                context.getString(R.string.qw_batt_hot, PanelFormat.number(tempC, loc)) to PanelFormat.RED
        }
        batTempBadgeTv.text = text
        batTempBadgeTv.setTextColor(color)
    }

    private fun renderFocus(st: ChargeLogEngine.State) {
        val loc = Locale.getDefault()
        val live = st.liveSession
        val focus = live
            ?: st.history.firstOrNull { it.id == selectedSessionId }
            ?: st.history.firstOrNull()

        if (live != null) {
            statusBadgeTv.text = if (live.isDc) "⚡ ${context.getString(R.string.qu_ext_charging_dc)}" else "🔌 ${context.getString(R.string.qu_ext_charging_ac)}"
            statusBadgeTv.setTextColor(PanelFormat.TAB_ACTIVE_BG)
            headlineTv.text = String.format(
                loc,
                "%.0f%% → %.0f%% · +%.1f kWh",
                live.startSoc,
                live.endSoc,
                live.addedKwh,
            )
            subMetricsTv.text = context.getString(
                R.string.qw_live_metrics,
                if (st.livePowerKw.isNaN()) live.avgKw else st.livePowerKw,
                live.peakKw,
                live.durationMin,
                live.estimatedCostEur,
            )
            curveChart.setCurve(live.curve, live.isDc, currentProfile)
        } else if (focus != null) {
            statusBadgeTv.text = if (focus.isDc) "⚡ ${context.getString(R.string.qw_dc)} · ${dateFmt.format(Date(focus.endTimeMs))}" else "🔌 ${context.getString(R.string.qw_ac)} · ${dateFmt.format(Date(focus.endTimeMs))}"
            statusBadgeTv.setTextColor(PanelFormat.ACCENT)
            headlineTv.text = String.format(
                loc,
                "%.0f%% → %.0f%% · +%.1f kWh",
                focus.startSoc,
                focus.endSoc,
                focus.addedKwh,
            )
            subMetricsTv.text = context.getString(
                R.string.qw_session_metrics,
                focus.peakKw,
                focus.avgKw,
                focus.durationMin,
                focus.estimatedCostEur,
            )
            curveChart.setCurve(focus.curve, focus.isDc, currentProfile)
        } else {
            statusBadgeTv.text = "${context.getString(R.string.qu_ext_charging_unplugged)} · ${currentProfile.voltageV}V"
            statusBadgeTv.setTextColor(PanelFormat.ACCENT)
            headlineTv.text = context.getString(R.string.qw_dc_curve_headline, currentProfile.localShortLabel(context), currentProfile.peakKw.roundToInt())
            subMetricsTv.text = "${currentProfile.localLabel(context)} · ${context.getString(R.string.qu_plus_charge_ref_sub)}"
            curveChart.setCurve(emptyList(), isDc = true, vehicleProfile = currentProfile)
        }
    }

    private fun renderHistory(st: ChargeLogEngine.State) {
        val loc = Locale.getDefault()
        historyListCol.removeAllViews()
        if (st.history.isEmpty()) {
            totalsTv.text = context.getString(R.string.qu_plus_charge_empty_sub)
            historyListCol.addView(
                TextView(context).apply {
                    text = context.getString(R.string.qu_plus_charge_empty_desc)
                    setTextColor(PanelFormat.DIM)
                    setScaledTextSize(sf, 15f)
                    setPadding(u(4), u(14), u(4), u(14))
                },
            )
            return
        }

        val totalKwh = st.history.sumOf { it.addedKwh }
        val totalEur = st.history.sumOf { it.estimatedCostEur }
        totalsTv.text = String.format(
            loc,
            "%d cargas · %.1f kWh · %.2f € (%.2f €/kWh)",
            st.history.size,
            totalKwh,
            totalEur,
            if (totalKwh > 0.1) totalEur / totalKwh else 0.0,
        )

        for (s in st.history.take(15)) {
            val active = (selectedSessionId ?: st.history.first().id) == s.id
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(u(12), u(10), u(12), u(10))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(u(14).toFloat())
                    setColor(if (active) PanelTheme.activeRowBg() else PanelFormat.SURFACE_HI)
                    setStroke(u(1).coerceAtLeast(1), if (active) PanelFormat.ACCENT else PanelFormat.OUTLINE)
                }
                isClickable = true
                setOnClickListener {
                    selectedSessionId = s.id
                    lastState?.let {
                        renderHistory(it)
                        renderFocus(it)
                    }
                }
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = u(8)
                }
            }

            val badge = TextView(context).apply {
                text = context.getString(if (s.isDc) R.string.qw_dc else R.string.qw_ac)
                setTextColor(if (s.isDc) PanelFormat.TAB_ACTIVE_TEXT else PanelFormat.TEXT)
                setScaledTextSize(sf, 12.5f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                setPadding(u(8), u(4), u(8), u(4))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(u(10).toFloat())
                    setColor(if (s.isDc) PanelFormat.AMBER else PanelFormat.SURFACE_TOP)
                }
            }
            row.addView(badge, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = u(10) })

            val mid = LinearLayout(context).apply { orientation = VERTICAL }
            mid.addView(
                TextView(context).apply {
                    text = String.format(loc, "%.0f%% → %.0f%% · +%.1f kWh", s.startSoc, s.endSoc, s.addedKwh)
                    setTextColor(PanelFormat.TEXT)
                    setScaledTextSize(sf, 15.5f)
                    typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
            mid.addView(
                TextView(context).apply {
                    text = String.format(loc, "%s · %d min · Pico %.0f kW", dateFmt.format(Date(s.endTimeMs)), s.durationMin, s.peakKw)
                    setTextColor(PanelFormat.DIM)
                    setScaledTextSize(sf, 13f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
            row.addView(mid, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = u(8) })

            row.addView(
                TextView(context).apply {
                    text = String.format(loc, "%.2f €", s.estimatedCostEur)
                    setTextColor(PanelFormat.ACCENT)
                    setScaledTextSize(sf, 15.5f)
                    typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                },
            )
            historyListCol.addView(row)
        }
    }

    private fun cardBg(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = PanelLook.corner(u(18).toFloat())
        setColor(PanelFormat.SURFACE)
        setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
    }

    private fun u(v: Int): Int = (v * sf).roundToInt()
}
