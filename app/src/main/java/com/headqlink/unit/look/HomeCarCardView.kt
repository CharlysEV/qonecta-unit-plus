package com.headqlink.unit.look

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.format.DateFormat
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.R
import com.headqlink.unit.extended.SafeLeapBatteryProbe
import java.text.NumberFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Home-screen car card for wide screens (the C10's 2.5K): battery, range, cabin / outside
 * temperature and the time, in the empty space between the connection title and the ring.
 *
 * It only shows data: the home fragment feeds it the same read-only snapshot the Extended panel
 * uses, and only while the home is visible. It follows the home look (HomeLook / LookApplier),
 * never the panel's own look. On a head unit without car data it keeps the time and, when known,
 * the outside temperature.
 */
class HomeCarCardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    private class Tile(val box: LinearLayout, val label: TextView, val value: TextView, val sub: TextView)

    private fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).roundToInt()
    private fun color(id: Int) = ContextCompat.getColor(context, id)

    private val locale: Locale get() = resources.configuration.locales[0]

    private val battery = tile(R.string.qhc_battery)
    private val range = tile(R.string.qhc_range)
    private val climate = tile(R.string.qhc_cabin)
    private val clock = tile(R.string.qhc_time)
    private val batteryBar = LevelBar(context)

    /** The card only makes sense where there is room for it (wide landscape screens). */
    val fitsScreen: Boolean
        get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
            resources.configuration.screenWidthDp >= MIN_SCREEN_WIDTH_DP

    init {
        orientation = HORIZONTAL
        // Tiles line up at the top so every label and value sits on the same line.
        gravity = Gravity.TOP
        setPadding(dp(8f), dp(14f), dp(8f), dp(14f))
        isClickable = true
        isFocusable = true
        contentDescription = context.getString(R.string.qhc_open_panel)
        applyLook()

        val tiles = listOf(battery, range, climate, clock)
        for ((i, t) in tiles.withIndex()) {
            if (i > 0) addView(divider())
            addView(t.box, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        battery.box.addView(batteryBar, LayoutParams(dp(96f), dp(7f)).apply { topMargin = dp(8f) })
        battery.sub.visibility = GONE
        bind(SafeLeapBatteryProbe.snapshot.value)
        tickClock()
    }

    /** Re-reads the home theme (accent and corners) after a look change. */
    fun applyLook() {
        background = GradientDrawable().apply {
            cornerRadius = HomeLook.corner(dp(22f).toFloat())
            setColor(if (HomeLook.brisa) BrisaHome.from(this@HomeCarCardView).material else if (HomeLook.companionStyle) 0xAA09131E.toInt() else withAlpha(color(R.color.hql_surface_hi), 0xD8))
            if (!HomeLook.brisa && !HomeLook.companionStyle) setStroke(dp(1.5f).coerceAtLeast(2), color(R.color.hql_outline_strong))
        }
        val accent = if (HomeLook.brisa) BrisaHome.from(this).accent else LookApplier.accent(context)
        for (t in listOf(battery, range, climate, clock)) t.label.setTextColor(accent)
        batteryBar.fill = accent
        batteryBar.track = color(R.color.hql_outline)
        batteryBar.invalidate()
    }

    private fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a shl 24)

    private fun tile(labelRes: Int): Tile {
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.START
            minimumWidth = dp(132f)
            setPadding(dp(18f), 0, dp(18f), 0)
        }
        val label = TextView(context).apply {
            text = context.getString(labelRes).uppercase(locale)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = 0.08f
            maxLines = 1
        }
        val value = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(color(R.color.hql_text))
            maxLines = 1
            setPadding(0, dp(4f), 0, 0)
        }
        val sub = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(color(R.color.hql_text_dim))
            maxLines = 1
            setPadding(0, dp(2f), 0, 0)
        }
        box.addView(label)
        box.addView(value)
        box.addView(sub)
        return Tile(box, label, value, sub)
    }

    private fun divider() = View(context).apply {
        setBackgroundColor(color(R.color.hql_outline))
        layoutParams = LayoutParams(dp(1f).coerceAtLeast(1), dp(56f)).apply {
            gravity = Gravity.CENTER_VERTICAL
            topMargin = dp(6f)
        }
    }

    private fun TextView.set(s: String) {
        if (text?.toString() != s) text = s
    }

    private fun temp(c: Double): String = "${c.roundToInt()} °C"

    /** Shows the latest car snapshot (NaN values hide their tile). */
    fun bind(snap: SafeLeapBatteryProbe.VehicleSnapshot) {
        val hasCar = snap.hasBatteryData || !snap.evRangeKm.isNaN()

        battery.box.visibility = if (snap.hasBatteryData) VISIBLE else GONE
        if (snap.hasBatteryData) {
            battery.value.set(NumberFormat.getPercentInstance(locale).format(snap.socPct / 100.0))
            val charging = com.headqlink.unit.extended.ChargeState.isCharging(snap.chargingStatus)
            battery.label.set(
                (if (charging) "⚡ " + context.getString(R.string.qhc_charging) else context.getString(R.string.qhc_battery))
                    .uppercase(locale),
            )
            batteryBar.level = (snap.socPct / 100.0).toFloat().coerceIn(0f, 1f)
            batteryBar.invalidate()
        }

        val km = snap.evRangeKm
        range.box.visibility = if (km.isNaN()) GONE else VISIBLE
        if (!km.isNaN()) {
            val miles = snap.prefersMiles
            val v = if (miles) km * 0.621371 else km
            range.value.set("${NumberFormat.getIntegerInstance(locale).format(v.roundToInt())} ${if (miles) "mi" else "km"}")
            val fuelKm = snap.fuelRangeKm
            range.sub.visibility = if (snap.isReev && !fuelKm.isNaN() && fuelKm > 0) VISIBLE else GONE
            if (range.sub.visibility == VISIBLE) {
                val f = if (miles) fuelKm * 0.621371 else fuelKm
                range.sub.set("⛽ ${NumberFormat.getIntegerInstance(locale).format(f.roundToInt())} ${if (miles) "mi" else "km"}")
            }
        }

        val cabin = if (!snap.tempLeftC.isNaN()) snap.tempLeftC else snap.tempRightC
        val outside = snap.effectiveExteriorTempC
        when {
            hasCar && !cabin.isNaN() -> {
                climate.box.visibility = VISIBLE
                climate.label.set(context.getString(R.string.qhc_cabin).uppercase(locale))
                climate.value.set(temp(cabin))
                climate.sub.visibility = if (outside.isNaN()) GONE else VISIBLE
                if (!outside.isNaN()) climate.sub.set(context.getString(R.string.qhc_outside_fmt, temp(outside)))
            }
            !outside.isNaN() -> {
                climate.box.visibility = VISIBLE
                climate.label.set(context.getString(R.string.qhc_outside).uppercase(locale))
                climate.value.set(temp(outside))
                climate.sub.visibility = GONE
            }
            else -> climate.box.visibility = GONE
        }
        fixDividers()
    }

    /** Updates the clock tile (call every minute while visible). */
    fun tickClock(nowMs: Long = System.currentTimeMillis()) {
        val now = Date(nowMs)
        clock.value.set(DateFormat.getTimeFormat(context).format(now))
        val pattern = DateFormat.getBestDateTimePattern(locale, "EEEdMMM")
        clock.sub.set(java.text.SimpleDateFormat(pattern, locale).format(now))
    }

    /** A divider only between two visible tiles. */
    private fun fixDividers() {
        var seenTile = false
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child is LinearLayout) {
                if (child.visibility == VISIBLE) seenTile = true
            } else {
                val next = getChildAt(i + 1)
                child.visibility = if (seenTile && next?.visibility == VISIBLE) VISIBLE else GONE
            }
        }
    }

    /** Thin rounded battery level bar. */
    private class LevelBar(context: Context) : View(context) {
        var level = 0f
        var fill = 0
        var track = 0x33FFFFFF
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()

        override fun onDraw(canvas: Canvas) {
            val r = height / 2f
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            paint.color = track
            canvas.drawRoundRect(rect, r, r, paint)
            rect.right = width * level.coerceIn(0f, 1f)
            paint.color = when {
                level < 0.1f -> 0xFFFF5A5A.toInt()
                level < 0.2f -> 0xFFFFB020.toInt()
                else -> fill
            }
            if (rect.right > 0f) canvas.drawRoundRect(rect, r, r, paint)
        }
    }

    companion object {
        /** Below this the connection title and buttons need the room. */
        const val MIN_SCREEN_WIDTH_DP = 1500
    }
}
