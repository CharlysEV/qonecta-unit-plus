package com.headqlink.unit.extended

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.andrerinas.openheadunit.R
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pestaña «Viajes» dentro de `Coche` ([CarHubView]), escalada con [PanelScale] y 100 % adaptativa.
 * Al tocar cualquier viaje abre un diálogo modal oscuro estilo Qonecta+ `TripDetail` con el mapa
 * Leaflet real del recorrido (cuando hay trazado GPS), la gráfica de velocidad y todas las cifras
 * (distancia, duración, vel. media, vel. máxima, consumo, energía/regen, coste/ahorro y CO₂ evitado).
 */
class CarTripsTabView(context: Context) : LinearLayout(context) {

    private val sf = PanelScale.factor(context)
    private val dateFmt = DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault())
    private val timeFmt = android.text.format.DateFormat.getTimeFormat(context)

    private val layoutHost: LinearLayout
    private val listScroll: ScrollView
    private val rightCol: LinearLayout
    private val daysCard: LinearLayout
    private val recordsCard: LinearLayout

    private val liveCard: LinearLayout
    private val liveMainVal: TextView
    private val liveSubVal: TextView
    private val liveCostVal: TextView

    private val emptyCard: LinearLayout
    private val tripSlots: List<TripSlotHolder>

    private val daysChart: TripsDaysChartView
    private val weekSummaryView: TextView

    private val totalKmVal: TextView
    private val avgConsVal: TextView
    private val bestLongVal: TextView
    private val bestEffVal: TextView

    private var compactMode = false

    init {
        orientation = VERTICAL
        isClickable = true
        isFocusable = false

        val outerScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        layoutHost = LinearLayout(context).apply { orientation = HORIZONTAL }

        // --- Columna izquierda: Lista de viajes ---
        listScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
        }
        val listCol = LinearLayout(context).apply { orientation = VERTICAL }

        liveCard = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(u(16), u(12), u(16), u(12))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(20).toFloat())
                // Follows the panel theme: a fixed near-black here hid the day theme's dark text.
                setColor(PanelTheme.activeRowBg())
                setStroke(u(2).coerceAtLeast(2), PanelFormat.ACCENT)
            }
            visibility = View.GONE
        }
        liveCard.addView(TextView(context).apply {
            text = "● ${context.getString(R.string.qu_ext_trip_live).uppercase(Locale.getDefault())}"
            setTextColor(PanelFormat.ACCENT)
            setScaledTextSize(sf, 13f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = 0.08f
        })
        val liveRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        liveMainVal = TextView(context).apply {
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 24f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            text = ""
        }
        liveCostVal = TextView(context).apply {
            setTextColor(PanelFormat.TAB_ACTIVE_BG)
            setScaledTextSize(sf, 19f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.END
            text = ""
        }
        liveRow.addView(liveMainVal, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        liveRow.addView(liveCostVal)
        liveCard.addView(liveRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(4) })
        liveSubVal = TextView(context).apply {
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 15.5f)
            text = ""
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        liveCard.addView(liveSubVal, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(4) })
        listCol.addView(liveCard, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(12) })

        emptyCard = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            setPadding(u(24), u(24), u(24), u(24))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(20).toFloat())
                setColor(PanelFormat.SURFACE)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
            }
        }
        emptyCard.addView(TextView(context).apply {
            text = context.getString(R.string.qu_ext_trips_empty_title)
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 22f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
        })
        emptyCard.addView(TextView(context).apply {
            text = context.getString(R.string.qu_ext_trips_empty_desc)
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 16f)
            gravity = Gravity.CENTER
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(10) })
        listCol.addView(emptyCard, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        tripSlots = List(MAX_VISIBLE_SLOTS) {
            val holder = TripSlotHolder(context)
            holder.root.visibility = View.GONE
            listCol.addView(holder.root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = u(10)
            })
            holder
        }

        listScroll.addView(listCol)
        layoutHost.addView(listScroll, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.52f).apply { marginEnd = u(12) })

        // --- Columna derecha: 14 días + Récords ---
        rightCol = LinearLayout(context).apply { orientation = VERTICAL }

        daysCard = createCard(context.getString(R.string.qu_ext_last_14_days).uppercase(Locale.getDefault()))
        weekSummaryView = TextView(context).apply {
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 15.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            text = PanelFormat.NONE
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        daysCard.addView(weekSummaryView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = u(6)
            bottomMargin = u(6)
        })
        daysChart = TripsDaysChartView(context)
        daysCard.addView(daysChart, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        rightCol.addView(daysCard, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1.05f).apply { bottomMargin = u(12) })

        recordsCard = createCard(context.getString(R.string.qu_ext_records_title).uppercase(Locale.getDefault()))
        recordsCard.addView(View(context), LayoutParams(1, 0, 0.2f))
        val (t1, tv1) = createRecordRow(context.getString(R.string.qu_ext_total_distance))
        totalKmVal = tv1
        val (t2, tv2) = createRecordRow(context.getString(R.string.qu_ext_avg_consumption))
        avgConsVal = tv2
        val (t3, tv3) = createRecordRow(context.getString(R.string.qu_ext_record_longest))
        bestLongVal = tv3
        val (t4, tv4) = createRecordRow(context.getString(R.string.qu_ext_record_efficient))
        bestEffVal = tv4

        recordsCard.addView(t1, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        recordsCard.addView(t2, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        recordsCard.addView(t3, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        recordsCard.addView(t4, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        rightCol.addView(recordsCard, LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.95f))

        layoutHost.addView(rightCol, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.08f))

        outerScroll.addView(layoutHost, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(outerScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun setCompactMode(compact: Boolean) {
        if (compactMode == compact) return
        compactMode = compact
        if (compact) {
            layoutHost.orientation = VERTICAL
            listScroll.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(12) }
            rightCol.orientation = HORIZONTAL
            rightCol.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, u(255))
            daysCard.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = u(10) }
            recordsCard.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        } else {
            layoutHost.orientation = HORIZONTAL
            listScroll.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1.52f).apply { marginEnd = u(12) }
            rightCol.orientation = VERTICAL
            rightCol.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1.08f)
            daysCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1.05f).apply { bottomMargin = u(12) }
            recordsCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.95f)
        }
    }

    fun bind(snap: SafeLeapBatteryProbe.VehicleSnapshot) {
        val res = resources
        val loc = Locale.getDefault()
        val ses = snap.session
        val settings = com.andrerinas.openheadunit.utils.Settings(context)
        val elecRate = settings.activeElecEurKwh()
        val petrolRate = settings.tariffPetrolEurL.toDouble().coerceIn(0.50, 4.00)
        val hiddenIds = settings.hiddenTripIdSet()

        val showLive = ses.tripDistanceKm >= 0.1 || snap.isMoving
        val liveTarget = if (showLive) View.VISIBLE else View.GONE
        if (liveCard.visibility != liveTarget) liveCard.visibility = liveTarget
        if (showLive) {
            val avgStr = if (ses.tripAvgKwh100.isNaN()) PanelFormat.NONE else "${PanelFormat.decimal1(ses.tripAvgKwh100, loc)} kWh/100"
            setText(liveMainVal, "${PanelFormat.decimal1(ses.tripDistanceKm, loc)} km · ${formatDuration(ses.tripDurationSec)}")
            val cost = TripSessionTracker.electricCostEur(ses.tripEnergyKwh, elecRate)
            setText(liveCostVal, String.format(loc, "%.2f €", cost))
            setText(
                liveSubVal,
                "$avgStr · ${PanelFormat.decimal1(ses.tripEnergyKwh, loc)} kWh · ${PanelFormat.number(ses.tripAvgSpeedKmh, loc)} km/h",
            )
        }

        val trips = ses.savedTrips.filterNot { it.startTimeMs in hiddenIds }
        val emptyVis = if (trips.isEmpty()) View.VISIBLE else View.GONE
        if (emptyCard.visibility != emptyVis) emptyCard.visibility = emptyVis

        val longestId = trips.maxByOrNull { it.distanceKm }?.id
        val efficientId = trips.filter { it.distanceKm >= 2.0 && it.avgKwh100 > 1.0 }.minByOrNull { it.avgKwh100 }?.id

        for (i in tripSlots.indices) {
            val slot = tripSlots[i]
            if (i < trips.size) {
                val t = trips[i]
                if (slot.root.visibility != View.VISIBLE) slot.root.visibility = View.VISIBLE
                val badge = when (t.id) {
                    efficientId -> res.getString(R.string.qu_ext_badge_efficient) to PanelFormat.TAB_ACTIVE_BG
                    longestId -> res.getString(R.string.qu_ext_badge_longest) to PanelFormat.AMBER
                    else -> null
                }
                slot.bind(t, badge, loc, elecRate)
            } else {
                if (slot.root.visibility != View.GONE) slot.root.visibility = View.GONE
            }
        }

        daysChart.setDailyKm(ses.dailyKm14)
        val curr7 = ses.dailyKm14.takeLast(7).sum()
        val prev7 = ses.dailyKm14.take(7).sum()
        setText(
            weekSummaryView,
            res.getString(R.string.qu_ext_week_vs_prev, PanelFormat.number(curr7.toDouble(), loc), PanelFormat.number(prev7.toDouble(), loc)),
        )

        val totalKm = trips.sumOf { it.distanceKm } + ses.tripDistanceKm
        val avgAll = TripSessionTracker.avgConsumptionAllTrips(trips)
        val calNow = java.util.Calendar.getInstance()
        val curMonth = calNow.get(java.util.Calendar.MONTH)
        val curYear = calNow.get(java.util.Calendar.YEAR)
        val monthTrips = trips.filter {
            val c = java.util.Calendar.getInstance().apply { timeInMillis = it.startTimeMs }
            c.get(java.util.Calendar.MONTH) == curMonth && c.get(java.util.Calendar.YEAR) == curYear
        }
        val monthKm = monthTrips.sumOf { it.distanceKm } + ses.tripDistanceKm
        val monthKwh = monthTrips.sumOf { it.energyKwh } + ses.tripEnergyKwh
        val monthSaved = (TripSessionTracker.petrolCostEur(monthKm, eurPerLiter = petrolRate) - TripSessionTracker.electricCostEur(monthKwh, elecRate)).coerceAtLeast(0.0)
        setText(
            totalKmVal,
            if (totalKm > 0.1) {
                val monthTag = if (monthSaved >= 0.5) String.format(loc, " · +%.0f €", monthSaved) else ""
                "${PanelFormat.decimal1(totalKm, loc)} km (${trips.size})$monthTag"
            } else PanelFormat.NONE,
        )
        setText(avgConsVal, if (!avgAll.isNaN()) "${PanelFormat.decimal1(avgAll, loc)} kWh/100" else PanelFormat.NONE)

        val bestLong = trips.maxByOrNull { it.distanceKm }
        setText(bestLongVal, if (bestLong != null) "${PanelFormat.decimal1(bestLong.distanceKm, loc)} km" else PanelFormat.NONE)

        val bestEff = trips.filter { it.distanceKm >= 2.0 && it.avgKwh100 > 1.0 }.minByOrNull { it.avgKwh100 }
        setText(bestEffVal, if (bestEff != null) "${PanelFormat.decimal1(bestEff.avgKwh100, loc)} kWh/100" else PanelFormat.NONE)
    }

    private inner class TripSlotHolder(context: Context) {
        val root: LinearLayout = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(u(16), u(12), u(16), u(12))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(20).toFloat())
                setColor(PanelFormat.SURFACE)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
            }
        }
        private val headerDate: TextView
        private val badgeView: TextView
        private val mainStats: TextView
        private val costStats: TextView
        private val subStats: TextView
        private val sparkline: MiniSparklineView
        private var boundTrip: TripSessionTracker.TripRecord? = null

        init {
            root.isClickable = true
            root.setOnClickListener { boundTrip?.let { showTripDetailDialog(it) } }
            val top = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            headerDate = TextView(context).apply {
                setTextColor(PanelFormat.DIM)
                setScaledTextSize(sf, 14f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            }
            badgeView = TextView(context).apply {
                setScaledTextSize(sf, 12f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                setPadding(u(10), u(3), u(10), u(3))
                visibility = View.GONE
            }
            top.addView(headerDate, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            top.addView(badgeView)
            root.addView(top)

            val mid = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val leftStats = LinearLayout(context).apply { orientation = VERTICAL }
            mainStats = TextView(context).apply {
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 21f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            subStats = TextView(context).apply {
                setTextColor(PanelFormat.DIM)
                setScaledTextSize(sf, 14.5f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            leftStats.addView(mainStats)
            leftStats.addView(subStats, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(3) })

            sparkline = MiniSparklineView(context)
            costStats = TextView(context).apply {
                setTextColor(PanelFormat.ACCENT)
                setScaledTextSize(sf, 18.5f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.END
            }

            mid.addView(leftStats, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.35f).apply { marginEnd = u(8) })
            mid.addView(sparkline, LayoutParams(u(115), u(44)).apply { marginEnd = u(10) })
            mid.addView(costStats, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            root.addView(mid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(6) })
        }

        fun bind(
            t: TripSessionTracker.TripRecord,
            badge: Pair<String, Int>?,
            loc: Locale,
            elecRate: Double = TripSessionTracker.DEFAULT_ELEC_EUR_KWH,
        ) {
            boundTrip = t
            val d = Date(t.startTimeMs)
            setText(headerDate, "${dateFmt.format(d)} · ${timeFmt.format(d)}")
            if (badge != null) {
                setText(badgeView, badge.first)
                badgeView.setTextColor(PanelFormat.TAB_ACTIVE_TEXT)
                badgeView.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(u(10).toFloat())
                    setColor(badge.second)
                }
                if (badgeView.visibility != View.VISIBLE) badgeView.visibility = View.VISIBLE
            } else if (badgeView.visibility != View.GONE) {
                badgeView.visibility = View.GONE
            }

            setText(mainStats, "${PanelFormat.decimal1(t.distanceKm, loc)} km · ${formatDuration(t.durationSec)}")
            val socDelta = if (!t.startSoc.isNaN() && !t.endSoc.isNaN()) {
                val diff = (t.startSoc - t.endSoc).roundToInt()
                " · -${diff}%"
            } else ""
            setText(
                subStats,
                "${PanelFormat.decimal1(t.avgKwh100, loc)} kWh/100 · ${PanelFormat.number(t.avgSpeedKmh, loc)} km/h$socDelta",
            )
            val cost = TripSessionTracker.electricCostEur(t.energyKwh, elecRate)
            setText(costStats, String.format(loc, "%.2f €", cost))
            sparkline.setPoints(t.sparkline, badge?.second ?: PanelFormat.ACCENT)
        }
    }

    private fun createCard(title: String): LinearLayout = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(u(15), u(12), u(15), u(12))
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

    private fun createRecordRow(label: String): Pair<LinearLayout, TextView> {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(TextView(context).apply {
            text = label
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 14f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = u(6) })
        val valTv = TextView(context).apply {
            text = PanelFormat.NONE
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 15.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.END
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        row.addView(valTv)
        return row to valTv
    }

    /**
     * Diálogo modal oscuro estilo Qonecta+ `TripDetail` (100 % independiente del tema claro de LeapOS):
     * mapa Leaflet oscuro del trazado GPS + perfil de velocidad + cuadrícula 2×4 de telemetría real.
     */
    @SuppressLint("SetJavaScriptEnabled")
    private fun showTripDetailDialog(t: TripSessionTracker.TripRecord) {
        val loc = Locale.getDefault()
        val dStart = Date(t.startTimeMs)
        val dEnd = Date(t.endTimeMs.coerceAtLeast(t.startTimeMs))
        val settings = com.andrerinas.openheadunit.utils.Settings(context)
        val elecCost = TripSessionTracker.electricCostEur(t.energyKwh, settings.activeElecEurKwh())
        val petrolCost = TripSessionTracker.petrolCostEur(t.distanceKm, eurPerLiter = settings.tariffPetrolEurL.toDouble().coerceIn(0.50, 4.00))
        val saved = (petrolCost - elecCost).coerceAtLeast(0.0)
        val co2 = TripSessionTracker.co2AvoidedKg(t.distanceKm)

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val rootCard = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(u(22), u(18), u(22), u(18))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(24).toFloat())
                setColor(PanelFormat.SURFACE)
                setStroke(u(2).coerceAtLeast(2), PanelFormat.EDGE)
            }
        }

        // Cabecera: fecha + horario + botón cerrar
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(context).apply { orientation = VERTICAL }
        titleCol.addView(TextView(context).apply {
            text = "${dateFmt.format(dStart)} · ${timeFmt.format(dStart)} → ${timeFmt.format(dEnd)}"
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 21f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        val subLine = buildList {
            add("${PanelFormat.decimal1(t.distanceKm, loc)} km")
            add(formatDuration(t.durationSec))
            if (!t.startSoc.isNaN() && !t.endSoc.isNaN()) {
                add(String.format(loc, context.getString(R.string.qy_trip_battery), t.startSoc, t.endSoc))
            }
            if (t.elevationGainM >= 3.0 || t.elevationLossM >= 3.0) {
                add(String.format(loc, "↑%.0f m · ↓%.0f m", t.elevationGainM, t.elevationLossM))
            }
        }.joinToString(" · ")
        titleCol.addView(TextView(context).apply {
            text = subLine
            setTextColor(PanelFormat.ACCENT)
            setScaledTextSize(sf, 14.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(3) })
        header.addView(titleCol, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = u(12) })

        val closeBtn = TextView(context).apply {
            text = context.getString(R.string.qy_trip_close)
            setTextColor(PanelFormat.TAB_ACTIVE_TEXT)
            setScaledTextSize(sf, 15.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            setPadding(u(20), u(10), u(20), u(10))
            isClickable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(20).toFloat())
                setColor(PanelFormat.TAB_ACTIVE_BG)
            }
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(closeBtn)
        rootCard.addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(14) })

        // Cuerpo 2 columnas: Mapa + Velocidad (izquierda) | Cuadrícula de KPIs (derecha)
        val bodyRow = LinearLayout(context).apply { orientation = HORIZONTAL }

        val leftPane = LinearLayout(context).apply { orientation = VERTICAL }
        var mapWebView: WebView? = null
        if (t.gpsTrack.size >= 2) {
            val mapFrame = FrameLayout(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(u(18).toFloat())
                    setColor(0xFF0B111A.toInt())
                    setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
                }
                clipToOutline = true
            }
            val trackJson = JSONObject().apply {
                put("originName", context.getString(R.string.qy_trip_departure, timeFmt.format(dStart)))
                put("destName", context.getString(R.string.qy_trip_arrival, timeFmt.format(dEnd)))
                val ptsArr = JSONArray()
                for ((lat, lon) in t.gpsTrack) {
                    ptsArr.put(JSONArray().put(lat).put(lon))
                }
                put("points", ptsArr)
            }.toString()
            val w = WebView(context).apply {
                setBackgroundColor(Color.parseColor("#0B111A"))
                this.settings.javaScriptEnabled = true
                this.settings.domStorageEnabled = true
                this.settings.allowFileAccess = true
                this.settings.cacheMode = WebSettings.LOAD_DEFAULT
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        view?.evaluateJavascript("window.setRouteData && window.setRouteData($trackJson);", null)
                    }
                }
                loadUrl("file:///android_asset/route_map.html")
            }
            mapWebView = w
            mapFrame.addView(w, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            leftPane.addView(mapFrame, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1.55f).apply { bottomMargin = u(10) })
        }

        // Perfil de velocidad del viaje (siempre visible; a tamaño grande si no hubo GPS)
        val speedCard = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(u(14), u(10), u(14), u(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(18).toFloat())
                setColor(PanelFormat.SURFACE_HI)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
            }
        }
        val speedHead = LinearLayout(context).apply { orientation = HORIZONTAL }
        speedHead.addView(TextView(context).apply {
            text = context.getString(R.string.qy_trip_speed_profile)
            setTextColor(PanelFormat.FAINT)
            setScaledTextSize(sf, 12f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = 0.08f
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        speedHead.addView(TextView(context).apply {
            text = context.getString(R.string.qy_trip_max_avg, PanelFormat.number(t.maxSpeedKmh, loc), PanelFormat.number(t.avgSpeedKmh, loc))
            setTextColor(PanelFormat.ACCENT)
            setScaledTextSize(sf, 12.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        })
        speedCard.addView(speedHead)

        val bigSpark = MiniSparklineView(context).apply {
            setPoints(t.sparkline, PanelFormat.ACCENT)
        }
        speedCard.addView(bigSpark, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = u(6) })

        if (t.gpsTrack.size < 2) {
            speedCard.addView(TextView(context).apply {
                text = context.getString(R.string.qy_trip_no_gps)
                setTextColor(PanelFormat.DIM)
                setScaledTextSize(sf, 12.5f)
                maxLines = 2
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(8) })
        }
        leftPane.addView(speedCard, LayoutParams(LayoutParams.MATCH_PARENT, 0, if (t.gpsTrack.size >= 2) 0.75f else 1f))
        bodyRow.addView(leftPane, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.3f).apply { marginEnd = u(14) })

        // Columna derecha: 4 filas × 2 tarjetas KPI oscuras de alto contraste
        val rightPane = LinearLayout(context).apply { orientation = VERTICAL }
        val avgSpdStr = if (t.avgSpeedKmh > 0.5) "${PanelFormat.number(t.avgSpeedKmh, loc)} km/h" else PanelFormat.NONE
        val maxSpdStr = if (t.maxSpeedKmh > 0.5) "${PanelFormat.number(t.maxSpeedKmh, loc)} km/h" else PanelFormat.NONE
        val rowsData = listOf(
            Triple(context.getString(R.string.qv_trip_distance), "${PanelFormat.decimal1(t.distanceKm, loc)} km", PanelFormat.TEXT) to
                Triple(context.getString(R.string.qy_trip_duration), formatDuration(t.durationSec), PanelFormat.TEXT),
            Triple(context.getString(R.string.qv_trip_avg_speed), avgSpdStr, PanelFormat.ACCENT) to
                Triple(context.getString(R.string.qy_trip_top_speed), maxSpdStr, PanelFormat.AMBER),
            Triple(context.getString(R.string.qv_trip_consumption), "${PanelFormat.decimal1(t.avgKwh100, loc)} kWh/100", PanelFormat.TAB_ACTIVE_BG) to
                Triple(context.getString(R.string.qy_trip_energy), "${PanelFormat.decimal1(t.energyKwh, loc)} / +${PanelFormat.decimal1(t.recoveredKwh, loc)} kWh", PanelFormat.TEXT),
            Triple(context.getString(R.string.qv_trip_cost_saving), String.format(loc, "%.2f € · +%.2f €", elecCost, saved), PanelFormat.ACCENT) to
                Triple(context.getString(R.string.qv_trip_co2_avoided), String.format(loc, "%.1f kg", co2), PanelFormat.TAB_ACTIVE_BG),
        )
        rowsData.forEachIndexed { idx, (leftKpi, rightKpi) ->
            val r = LinearLayout(context).apply { orientation = HORIZONTAL }
            r.addView(createDetailKpiTile(leftKpi.first, leftKpi.second, leftKpi.third), LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = u(8) })
            r.addView(createDetailKpiTile(rightKpi.first, rightKpi.second, rightKpi.third), LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            rightPane.addView(r, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                if (idx < rowsData.lastIndex) bottomMargin = u(8)
            })
        }
        bodyRow.addView(rightPane, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.0f))

        rootCard.addView(bodyRow, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        dialog.setContentView(rootCard)
        dialog.setOnDismissListener {
            mapWebView?.let { w ->
                runCatching {
                    w.stopLoading()
                    w.loadUrl("about:blank")
                    w.onPause()
                    w.destroy()
                }
            }
            mapWebView = null
        }

        val dm = resources.displayMetrics
        val dlgW = (dm.widthPixels * 0.88f).roundToInt()
        val dlgH = (dm.heightPixels * 0.82f).roundToInt()
        dialog.show()
        dialog.window?.setLayout(dlgW, dlgH)
    }

    private fun createDetailKpiTile(label: String, value: String, valueColor: Int): LinearLayout {
        return LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(14), u(10), u(14), u(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(16).toFloat())
                setColor(PanelFormat.SURFACE_HI)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
            }
            addView(TextView(context).apply {
                text = label
                setTextColor(PanelFormat.FAINT)
                setScaledTextSize(sf, 11.5f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                letterSpacing = 0.06f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            addView(TextView(context).apply {
                text = value
                setTextColor(valueColor)
                setScaledTextSize(sf, 19.5f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(4) })
        }
    }

    private fun formatDuration(sec: Long): String {
        if (sec < 60L) return "${sec} s"
        val min = sec / 60L
        val h = min / 60L
        val rem = min % 60L
        return if (h > 0L) "${h} h ${rem} min" else "$min min"
    }

    private fun setText(tv: TextView, value: String) {
        if (tv.text?.toString() != value) tv.text = value
    }

    private fun u(v: Int): Int = (v * sf).roundToInt()

    companion object {
        private const val MAX_VISIBLE_SLOTS = 8
    }
}
