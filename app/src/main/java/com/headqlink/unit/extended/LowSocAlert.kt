package com.headqlink.unit.extended

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.headqlink.unit.bridge.ChargerPreferences
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Low battery warning (asked for in the car, 06/12/2026): the driver picks a % (e.g. 20) and when
 * the SoC goes below it a card over Android Auto shows the nearest fast chargers. It never
 * recalculates the route; it only tells.
 */
object LowSocAlert {

    /** Steps offered by the button in Coche › Ruta (0 = off). */
    val STEPS = listOf(0, 10, 15, 20, 25, 30)

    fun nextStep(current: Int): Int {
        val i = STEPS.indexOf(current)
        return if (i < 0) STEPS[1] else STEPS[(i + 1) % STEPS.size]
    }

    /** Back above the threshold by this much (charging) arms the warning again. */
    const val REARM_MARGIN_PCT = 3.0

    enum class Action { NONE, FIRE, REARM }

    /**
     * [armed] is true until the warning fires once; it re-arms after charging back to
     * threshold + [REARM_MARGIN_PCT]. «20 %» fires at 19.x %, not at 20.0.
     */
    fun evaluate(socPct: Double, thresholdPct: Int, armed: Boolean): Action {
        if (thresholdPct <= 0 || socPct.isNaN() || socPct <= 0.0) return Action.NONE
        return when {
            armed && socPct < thresholdPct -> Action.FIRE
            !armed && socPct >= thresholdPct + REARM_MARGIN_PCT -> Action.REARM
            else -> Action.NONE
        }
    }

    data class Nearby(val charger: EvRouteEngine.ChargerStop, val distKm: Double, val preferred: Boolean)

    /**
     * Up to [max] fast chargers (≥ [minKw] kW), nearest first, without the networks or stations
     * marked 🚫. The nearest ⭐ one is always included even if it is a bit further away.
     */
    fun pick(
        chargers: List<EvRouteEngine.ChargerStop>,
        lat: Double,
        lon: Double,
        prefs: ChargerPreferences.Config,
        max: Int = 2,
        minKw: Double = 50.0,
    ): List<Nearby> {
        val usable = chargers.asSequence()
            .filter { it.powerKw >= minKw }
            .mapNotNull { c ->
                val st = ChargerPreferences.effectiveState(prefs, c.lat, c.lon, c.operator, c.name)
                if (st == ChargerPreferences.STATE_AVOID) null
                else Nearby(c, EvRouteEngine.haversineKm(lat, lon, c.lat, c.lon), st == ChargerPreferences.STATE_PREFERRED)
            }
            .sortedBy { it.distKm }
            .toList()
        if (usable.isEmpty()) return emptyList()
        val out = ArrayList<Nearby>(max)
        out.add(usable.first())
        val fav = usable.firstOrNull { it.preferred }
        if (fav != null && fav !== usable.first() && out.size < max) out.add(fav)
        for (n in usable) {
            if (out.size >= max) break
            if (out.none { it === n }) out.add(n)
        }
        return out.sortedBy { it.distKm }
    }
}

/** The card itself: «🔋 19 % · batería baja» plus the nearest chargers, 🗺️ and ✕. */
class LowSocAlertView(context: Context) : LinearLayout(context) {

    interface Callbacks {
        fun onNavigate(charger: EvRouteEngine.ChargerStop)
        fun onDismiss()
    }

    var callbacks: Callbacks? = null

    private val sf = PanelScale.factor(context)
    private val titleTv: TextView
    private val linesCol: LinearLayout
    private val mapsBtn: TextView
    private val closeBtn: TextView
    private var first: EvRouteEngine.ChargerStop? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isClickable = true
        elevation = u(12).toFloat()
        setPadding(u(14), u(10), u(10), u(10))

        val col = LinearLayout(context).apply { orientation = VERTICAL }
        titleTv = TextView(context).apply {
            setScaledTextSize(sf, 16.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        col.addView(titleTv)
        linesCol = LinearLayout(context).apply { orientation = VERTICAL }
        col.addView(linesCol, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(2) })
        addView(col, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = u(10) })

        mapsBtn = iconBtn("🗺️") { first?.let { callbacks?.onNavigate(it) } }
        closeBtn = iconBtn("✕") { callbacks?.onDismiss() }
        addView(mapsBtn, LayoutParams(u(46), u(46)).apply { marginEnd = u(6) })
        addView(closeBtn, LayoutParams(u(40), u(46)))
        applyTheme()
    }

    fun applyTheme() {
        background = GradientDrawable().apply {
            cornerRadius = PanelLook.corner(u(20).toFloat())
            setColor(if (PanelFormat.isNight) 0xF0201014.toInt() else 0xF5FFFFFF.toInt())
            setStroke(u(2).coerceAtLeast(2), PanelFormat.RED)
        }
        titleTv.setTextColor(PanelFormat.RED)
        for (b in listOf(mapsBtn, closeBtn)) {
            b.setTextColor(PanelFormat.TEXT)
            b.background = GradientDrawable().apply {
                cornerRadius = PanelLook.corner(u(12).toFloat())
                setColor(PanelFormat.SURFACE_HI)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
            }
        }
    }

    /** [nearby] null = still looking; empty = nothing found nearby. [noPosition]: no GPS to search from. */
    fun bind(
        socPct: Double,
        thresholdPct: Int,
        nearby: List<LowSocAlert.Nearby>?,
        noPosition: Boolean = false,
        serverFailed: Boolean = false,
    ) {
        val low = ExtendedI18n.tr(context, "batería baja", "low battery", "Akku niedrig", "batteria bassa", "bateria fraca", zh = "电量低")
        val under = ExtendedI18n.tr(context, "menos de", "below", "unter", "sotto", "abaixo de", zh = "低于")
        titleTv.text = String.format(Locale.getDefault(), "🔋 %d%% · %s (%s %d%%)", socPct.toInt(), low, under, thresholdPct)
        linesCol.removeAllViews()
        first = nearby?.firstOrNull()?.charger
        mapsBtn.visibility = if (first != null) VISIBLE else GONE
        when {
            noPosition && nearby.isNullOrEmpty() -> addLine(ExtendedI18n.tr(context, "Sin posición GPS: no puedo buscar cargadores cercanos", "No GPS position: can't look for nearby chargers", "Keine GPS-Position: keine Suche nach Ladesäulen", "Nessuna posizione GPS: non posso cercare colonnine", "Sem posição GPS: não consigo procurar carregadores", zh = "没有 GPS 位置：无法查找附近的充电站"), PanelFormat.DIM)
            nearby == null && serverFailed -> addLine(ExtendedI18n.tr(context, "El servidor de cargadores no responde; reintento cada minuto", "The charger server isn't answering; retrying every minute", "Ladesäulen-Server antwortet nicht; neuer Versuch jede Minute", "Il server delle colonnine non risponde; riprovo ogni minuto", "O servidor de carregadores não responde; tento a cada minuto", zh = "充电站服务器无响应，每分钟重试一次"), PanelFormat.AMBER)
            nearby == null -> addLine(ExtendedI18n.tr(context, "Buscando cargadores rápidos cerca…", "Looking for fast chargers nearby…", "Suche Schnelllader in der Nähe…", "Cerco colonnine rapide vicine…", "A procurar carregadores rápidos perto…", zh = "正在查找附近的快充站…"), PanelFormat.DIM)
            nearby.isEmpty() -> addLine(ExtendedI18n.tr(context, "No encuentro cargadores rápidos a menos de 30 km", "No fast chargers within 30 km", "Keine Schnelllader im Umkreis von 30 km", "Nessuna colonnina rapida entro 30 km", "Sem carregadores rápidos a menos de 30 km", zh = "30 公里内没有快充站"), PanelFormat.DIM)
            else -> for (n in nearby) {
                val star = if (n.preferred) "⭐ " else "⚡ "
                val kw = n.charger.powerKw.roundToInt()
                addLine(String.format(Locale.getDefault(), "%s%s · %d kW · %.1f km", star, n.charger.name, kw, n.distKm), PanelFormat.TEXT)
            }
        }
    }

    private fun addLine(text: String, color: Int) {
        linesCol.addView(TextView(context).apply {
            this.text = text
            setTextColor(color)
            setScaledTextSize(sf, 14f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
    }

    private fun iconBtn(glyph: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = glyph
        setScaledTextSize(sf, 17f)
        gravity = Gravity.CENTER
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun u(v: Int): Int = (v * sf).roundToInt()
}
