package com.headqlink.unit.extended

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import android.widget.TextView
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Cartel flotante de viaje EV estilo **Qonecta+** pintado encima de la proyección de Android Auto
 * (dentro del propio contenedor de `AapProjectionActivity`, sin permiso `SYSTEM_ALERT_WINDOW`).
 *
 * Muestra en vivo:
 * - Siguiente parada de carga rápida (o destino final), distancia restante y ETA.
 * - **% de batería estimado al llegar a esa parada** con código de color en tiempo real.
 * - Botones rápidos de 1 toque: enviar a Google Maps (`🗺️`), plegar a mini-píldora (`▾`) y ocultar (`✕`).
 * - Se puede **pulsar largo o arrastrar** para recolocarlo en cualquier parte de la pantalla.
 */
class ActiveRouteOverlayView(
    context: Context,
) : LinearLayout(context) {

    interface Callbacks {
        fun onOpenRoutePlanner()
        fun onSendToMaps()
        fun onToggleCollapse()
        fun onDismiss()
        fun onDragBy(dxPx: Float, dyPx: Float) {}
        fun onDragFinished() {}
    }

    var callbacks: Callbacks? = null

    private val sf = PanelScale.factor(context)

    private val expandedRow: LinearLayout
    private val titleTv: TextView
    private val subTv: TextView
    private val socBadgeCol: LinearLayout
    private val socValueTv: TextView
    private val socCaptionTv: TextView
    private val mapsBtn: TextView
    private val collapseBtn: TextView
    private val closeBtn: TextView

    private val compactPill: TextView
    private val gripTv: TextView

    private var lastState: ActiveEvRouteBus.ActiveRouteState? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var dragging = false
    private var longPressArmed = false
    private val longPressRunnable = Runnable {
        longPressArmed = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        animate().scaleX(1.03f).scaleY(1.03f).alpha(0.9f).setDuration(90L).start()
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.START
        isClickable = true
        isFocusable = false
        elevation = u(10).toFloat()

        // --- Vista expandida (cartel completo estilo Qonecta+) ---
        expandedRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(10), u(10), u(12), u(10))
            isClickable = true
            setOnClickListener { callbacks?.onOpenRoutePlanner() }
        }

        gripTv = TextView(context).apply {
            text = "⋮⋮"
            setTextColor(PanelFormat.FAINT)
            setScaledTextSize(sf, 14f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(u(2), 0, u(8), 0)
        }
        expandedRow.addView(gripTv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        val infoCol = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleTv = TextView(context).apply {
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 16.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        subTv = TextView(context).apply {
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 13.5f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        infoCol.addView(titleTv)
        infoCol.addView(subTv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = u(2)
        })
        expandedRow.addView(infoCol, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = u(14)
        })

        // Pastilla destacada con el % de llegada a la siguiente parada
        socBadgeCol = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            setPadding(u(14), u(6), u(14), u(6))
        }
        socValueTv = TextView(context).apply {
            setScaledTextSize(sf, 19f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 1
        }
        socCaptionTv = TextView(context).apply {
            setScaledTextSize(sf, 11.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 1
        }
        socBadgeCol.addView(socValueTv)
        socBadgeCol.addView(socCaptionTv)
        expandedRow.addView(socBadgeCol, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = u(10)
        })

        mapsBtn = iconBtn("🗺️") { callbacks?.onSendToMaps() }
        collapseBtn = iconBtn("▾") { callbacks?.onToggleCollapse() }
        closeBtn = iconBtn("✕") { callbacks?.onDismiss() }

        expandedRow.addView(mapsBtn, LayoutParams(u(42), u(42)).apply { marginEnd = u(6) })
        expandedRow.addView(collapseBtn, LayoutParams(u(38), u(42)).apply { marginEnd = u(6) })
        expandedRow.addView(closeBtn, LayoutParams(u(38), u(42)))

        addView(expandedRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // --- Vista plegada (mini-píldora discreta) ---
        compactPill = TextView(context).apply {
            setScaledTextSize(sf, 15f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            setPadding(u(16), u(8), u(16), u(8))
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            isClickable = true
            visibility = View.GONE
            setOnClickListener { callbacks?.onToggleCollapse() }
        }
        addView(compactPill, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        applyTheme()
    }

    fun applyTheme() {
        val bgColor = if (PanelFormat.isNight) 0xEB0E1621.toInt() else 0xF2FFFFFF.toInt()
        val strokeColor = PanelFormat.ACCENT
        expandedRow.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = PanelLook.corner(u(20).toFloat())
            setColor(bgColor)
            setStroke(u(2).coerceAtLeast(2), strokeColor)
        }
        compactPill.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = PanelLook.corner(u(24).toFloat())
            setColor(bgColor)
            setStroke(u(2).coerceAtLeast(2), strokeColor)
        }
        titleTv.setTextColor(PanelFormat.TEXT)
        subTv.setTextColor(PanelFormat.DIM)
        gripTv.setTextColor(PanelFormat.FAINT)
        compactPill.setTextColor(PanelFormat.TEXT)
        styleActionBtn(mapsBtn)
        styleActionBtn(collapseBtn)
        styleActionBtn(closeBtn)
        lastState?.let { bind(it) }
    }

    fun setMaxOverlayWidth(maxPx: Int) {
        val safeMax = maxPx.coerceAtLeast(u(180))
        if (compactPill.maxWidth != safeMax) {
            compactPill.maxWidth = safeMax
        }
    }

    fun bind(state: ActiveEvRouteBus.ActiveRouteState) {
        lastState = state
        val p = state.progress
        val arrivalPct = p.arrivalSocAtNextStopPct.roundToInt().coerceIn(0, 100)
        val distNextKm = p.distanceToNextStopKm.roundToInt()
        val etaNext = ActiveEvRouteBus.formatEta(p.etaToNextStopMin)
        val socColor = when {
            arrivalPct >= 20 -> PanelFormat.ACCENT
            arrivalPct >= 10 -> PanelFormat.AMBER
            else -> PanelFormat.RED
        }
        val badgeFill = when {
            arrivalPct >= 20 -> if (PanelFormat.isNight) 0xFF0E342D.toInt() else 0xFFD9F7EE.toInt()
            arrivalPct >= 10 -> if (PanelFormat.isNight) 0xFF3A290D.toInt() else 0xFFFFF0D4.toInt()
            else -> if (PanelFormat.isNight) 0xFF3B131B.toInt() else 0xFFFFE0E4.toInt()
        }

        if (state.overlayCollapsed) {
            expandedRow.visibility = View.GONE
            compactPill.visibility = View.VISIBLE
            val icon = if (p.nextStopIsCharger) "⚡" else "🏁"
            val label = "⋮⋮ $icon ${p.nextStopName.take(16)} · $arrivalPct% · $distNextKm km · $etaNext ▴"
            if (compactPill.text?.toString() != label) compactPill.text = label
            compactPill.setTextColor(socColor)
            return
        }

        expandedRow.visibility = View.VISIBLE
        compactPill.visibility = View.GONE

        val title = if (p.nextStopIsCharger) {
            val kwStr = if (p.nextStopPowerKw > 0.0) " (${p.nextStopPowerKw.roundToInt()} kW)" else ""
            val stopWord = ExtendedI18n.tr(context, "Parada", "Stop", "Stopp", "Sosta", "Paragem")
            "⚡ $stopWord: ${p.nextStopName}$kwStr"
        } else {
            "🏁 ${p.destinationName}"
        }
        if (titleTv.text?.toString() != title) titleTv.text = title

        val sub = if (p.nextStopIsCharger) {
            val chargeWord = ExtendedI18n.tr(context, "Carga", "Charge", "Laden", "Ricarica", "Carga")
            val chargeHint = if (p.chargeMinutesEst > 0) " · $chargeWord ~${p.chargeMinutesEst} min" else ""
            "$distNextKm km · $etaNext$chargeHint → ${p.destinationName}"
        } else {
            String.format(
                Locale.getDefault(),
                "%d km · %s · %.1f kWh/100 km",
                distNextKm,
                etaNext,
                p.avgKwhPer100,
            )
        }
        if (subTv.text?.toString() != sub) subTv.text = sub

        val socTxt = "🔋 $arrivalPct%"
        val capTxt = if (p.nextStopIsCharger) {
            ExtendedI18n.tr(context, "en parada", "at stop", "am Stopp", "alla sosta", "na paragem")
        } else {
            ExtendedI18n.tr(context, "al llegar", "on arrival", "bei Ankunft", "all'arrivo", "à chegada")
        }
        if (socValueTv.text?.toString() != socTxt) socValueTv.text = socTxt
        if (socCaptionTv.text?.toString() != capTxt) socCaptionTv.text = capTxt
        socValueTv.setTextColor(socColor)
        socCaptionTv.setTextColor(socColor)
        socBadgeCol.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = PanelLook.corner(u(14).toFloat())
            setColor(badgeFill)
            setStroke(u(1).coerceAtLeast(1), socColor)
        }
    }

    private fun iconBtn(glyph: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = glyph
        setScaledTextSize(sf, 16f)
        gravity = Gravity.CENTER
        isClickable = true
        setOnClickListener { onClick() }
        styleActionBtn(this)
    }

    /** The driver has the card in hand: nobody else may place it until it is let go. */
    val isBeingDragged: Boolean get() = dragging || longPressArmed

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                lastRawX = ev.rawX
                lastRawY = ev.rawY
                dragging = false
                longPressArmed = false
                mainHandler.removeCallbacks(longPressRunnable)
                mainHandler.postDelayed(longPressRunnable, LONG_PRESS_ARM_MS)
            }
            MotionEvent.ACTION_MOVE -> {
                val moved = hypot((ev.rawX - downRawX).toDouble(), (ev.rawY - downRawY).toDouble())
                if (!dragging && moved > touchSlop) {
                    mainHandler.removeCallbacks(longPressRunnable)
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    animate().scaleX(1.03f).scaleY(1.03f).alpha(0.92f).setDuration(80L).start()
                    return true
                }
                if (dragging || longPressArmed) {
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                mainHandler.removeCallbacks(longPressRunnable)
                val consume = dragging || longPressArmed
                if (consume) {
                    finishDragVisuals()
                }
                dragging = false
                longPressArmed = false
                return consume
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && !longPressArmed) {
                    val moved = hypot((event.rawX - downRawX).toDouble(), (event.rawY - downRawY).toDouble())
                    if (moved > touchSlop) {
                        mainHandler.removeCallbacks(longPressRunnable)
                        dragging = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        animate().scaleX(1.03f).scaleY(1.03f).alpha(0.92f).setDuration(80L).start()
                    }
                }
                if (dragging || longPressArmed) {
                    val dx = event.rawX - lastRawX
                    val dy = event.rawY - lastRawY
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    if (dx != 0f || dy != 0f) {
                        dragging = true
                        callbacks?.onDragBy(dx, dy)
                    }
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                mainHandler.removeCallbacks(longPressRunnable)
                if (dragging || longPressArmed) {
                    finishDragVisuals()
                    dragging = false
                    longPressArmed = false
                    callbacks?.onDragFinished()
                    return true
                }
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDetachedFromWindow() {
        mainHandler.removeCallbacks(longPressRunnable)
        super.onDetachedFromWindow()
    }

    private fun finishDragVisuals() {
        animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(90L).start()
    }

    private fun styleActionBtn(tv: TextView) {
        tv.setTextColor(PanelFormat.TEXT)
        tv.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = PanelLook.corner(u(12).toFloat())
            setColor(PanelFormat.SURFACE_HI)
            setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
        }
    }

    private fun u(v: Int): Int = (v * sf).roundToInt()

    companion object {
        private const val LONG_PRESS_ARM_MS = 260L

        /**
         * Mantiene el cartel completamente dentro de `(minX..maxX) x (minY..maxY)`.
         */
        @JvmStatic
        fun clampOverlayPosition(
            x: Int,
            y: Int,
            overlayW: Int,
            overlayH: Int,
            minX: Int,
            maxX: Int,
            minY: Int,
            maxY: Int,
        ): Pair<Int, Int> {
            val safeMaxX = (maxX - overlayW).coerceAtLeast(minX)
            val safeMaxY = (maxY - overlayH).coerceAtLeast(minY)
            return x.coerceIn(minX, safeMaxX) to y.coerceIn(minY, safeMaxY)
        }
    }
}
