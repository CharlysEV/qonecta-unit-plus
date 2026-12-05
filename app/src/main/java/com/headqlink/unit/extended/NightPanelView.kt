package com.headqlink.unit.extended

import com.andrerinas.openheadunit.R
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * **Night Panel**: for driving at night with as little light as possible. The Qonecta panel goes
 * black and shows only the speed in a soft, dim tone; anything that needs attention (low battery,
 * low tyre pressure, a door open while moving) lights up underneath. Tap anywhere to bring the
 * panel back.
 */
class NightPanelView(context: Context, private val onDismiss: () -> Unit) : FrameLayout(context) {

    private val sf = PanelScale.factor(context)
    private val speedTv: TextView
    private val unitTv: TextView
    private val alertTv: TextView
    private val hintTv: TextView

    /** Dim version of the accent: readable in the dark without lighting up the cabin. */
    private val glow: Int get() = PanelLook.dim(PanelFormat.ACCENT, 45)

    init {
        setBackgroundColor(Color.BLACK)
        isClickable = true
        setOnClickListener { onDismiss() }

        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        speedTv = TextView(context).apply {
            text = "—"
            setTextColor(glow)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 150f * sf)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-light", Typeface.NORMAL)
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        unitTv = TextView(context).apply {
            text = "km/h"
            setTextColor(PanelLook.dim(PanelFormat.ACCENT, 65))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 22f * sf)
            gravity = Gravity.CENTER
        }
        alertTv = TextView(context).apply {
            visibility = GONE
            setTextColor(PanelLook.dim(PanelFormat.AMBER, 25))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 24f * sf)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, (28 * sf).roundToInt(), 0, 0)
        }
        col.addView(speedTv)
        col.addView(unitTv)
        col.addView(alertTv)
        addView(col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        hintTv = TextView(context).apply {
            text = context.getString(R.string.qy_np_back)
            setTextColor(0x44FFFFFF)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 14f * sf)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, (14 * sf).roundToInt())
        }
        addView(hintTv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
    }

    /** Shows the hint for a few seconds after the panel goes dark. */
    fun flashHint() {
        hintTv.animate().cancel()
        hintTv.alpha = 1f
        hintTv.animate().alpha(0f).setStartDelay(4_000L).setDuration(1_200L).start()
    }

    fun bind(snap: SafeLeapBatteryProbe.VehicleSnapshot) {
        val miles = snap.prefersMiles
        speedTv.text = if (snap.speedKmh.isNaN()) "—" else {
            val v = if (miles) snap.speedKmh / 1.609344 else snap.speedKmh
            v.roundToInt().toString()
        }
        unitTv.text = if (miles) "mph" else "km/h"
        val alerts = alertsFor(snap)
        alertTv.visibility = if (alerts.isEmpty()) GONE else VISIBLE
        alertTv.text = alerts.joinToString("\n")
    }

    companion object {
        private const val LOW_SOC_PCT = 15.0
        private const val LOW_TYRE_BAR = 2.0

        /** Only what needs the driver's attention, as on the original night panels. */
        fun alertsFor(snap: SafeLeapBatteryProbe.VehicleSnapshot): List<String> {
            val out = ArrayList<String>()
            if (!snap.socPct.isNaN() && snap.socPct <= LOW_SOC_PCT) out.add(com.headqlink.unit.look.QStr.get(R.string.qy_np_low_batt, snap.socPct.roundToInt().toString()))
            if (snap.vhal.tyresBar.any { !it.isNaN() && it > 0.5 && it < LOW_TYRE_BAR }) out.add(com.headqlink.unit.look.QStr.get(R.string.qy_np_tyre))
            if (snap.isMoving && snap.vhal.doorsOpen.any { it }) out.add(com.headqlink.unit.look.QStr.get(R.string.qy_np_door))
            return out
        }
    }
}
