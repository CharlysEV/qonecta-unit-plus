package com.andrerinas.openheadunit.main

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.Settings
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Volume offsets for Android Auto audio (media, assistant, navigation) as three big dials with
 * large −, ↺ 100 % and + buttons, instead of thin vertical seek bars that were hard to hit on the
 * car screen. 100 % is the original level; the stored offset is (percent − 100), as before.
 */
object AudioOffsetsDialog {

    private const val STEP = 5
    private const val REPEAT_FIRST_MS = 420L
    private const val REPEAT_EVERY_MS = 90L

    fun show(context: Context, settings: Settings, titleRes: Int, positiveRes: Int, onSaved: () -> Unit) {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).roundToInt()
        // The dial grows with the screen but leaves room for the title and the buttons.
        val screenHdp = context.resources.displayMetrics.heightPixels / density
        val dialDp = min(250f, screenHdp * 0.36f).coerceAtLeast(150f).roundToInt()

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(12), dp(8), dp(12), dp(4))
        }
        val dials = listOf(
            column(context, row, R.string.media_volume_offset, settings.mediaVolumeOffset, dialDp, ::dp),
            column(context, row, R.string.assistant_volume_offset, settings.assistantVolumeOffset, dialDp, ::dp),
            column(context, row, R.string.navigation_volume_offset, settings.navigationVolumeOffset, dialDp, ::dp),
        )
        val scroll = ScrollView(context).apply {
            isFillViewport = true
            addView(row)
        }

        MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
            .setTitle(titleRes)
            .setView(scroll)
            .setPositiveButton(positiveRes) { _, _ ->
                settings.mediaVolumeOffset = dials[0].valuePct - 100
                settings.assistantVolumeOffset = dials[1].valuePct - 100
                settings.navigationVolumeOffset = dials[2].valuePct - 100
                onSaved()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun column(
        context: Context,
        parent: LinearLayout,
        labelRes: Int,
        offset: Int,
        dialDp: Int,
        dp: (Int) -> Int,
    ): VolumeDialView {
        val text = ContextCompat.getColor(context, R.color.hql_text)
        val dim = ContextCompat.getColor(context, R.color.hql_text_dim)
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), 0, dp(8), 0)
        }
        val label = context.getString(labelRes)
        col.addView(TextView(context).apply {
            this.text = label
            setTextColor(dim)
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
        })
        val dial = VolumeDialView(context).apply {
            this.label = label
            maxPct = com.andrerinas.openheadunit.aap.AaVolumeGain.MAX_PCT
            setValue(com.andrerinas.openheadunit.aap.AaVolumeGain.pct(offset), fromUser = false)
        }
        col.addView(dial, LinearLayout.LayoutParams(dp(dialDp), dp(dialDp)).apply { topMargin = dp(6) })

        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        buttons.addView(roundButton(context, "−", text, dp, wide = false) { dial.setValue(dial.valuePct - STEP, fromUser = true) })
        buttons.addView(roundButton(context, "↺ 100 %", dim, dp, wide = true, repeat = false) { dial.setValue(dial.refPct, fromUser = true) })
        buttons.addView(roundButton(context, "+", text, dp, wide = false) { dial.setValue(dial.valuePct + STEP, fromUser = true) })
        col.addView(buttons, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })

        parent.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return dial
    }

    /** A big pill button; held down it repeats (− / +), so long changes don't need many taps. */
    @SuppressLint("ClickableViewAccessibility")
    private fun roundButton(
        context: Context,
        label: String,
        color: Int,
        dp: (Int) -> Int,
        wide: Boolean,
        repeat: Boolean = true,
        action: () -> Unit,
    ): View {
        val surface = ContextCompat.getColor(context, R.color.hql_surface_top)
        val edge = ContextCompat.getColor(context, R.color.hql_outline_strong)
        val v = TextView(context).apply {
            text = label
            setTextColor(color)
            textSize = if (wide) 15f else 26f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            minWidth = dp(if (wide) 104 else 60)
            minHeight = dp(56)
            setPadding(dp(12), 0, dp(12), 0)
            isClickable = true
            contentDescription = label
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(28).toFloat()
                setColor(surface)
                setStroke(dp(1), edge)
            }
        }
        if (!repeat) {
            v.setOnClickListener { action() }
        } else {
            val handler = Handler(Looper.getMainLooper())
            val tick = object : Runnable {
                override fun run() {
                    action()
                    handler.postDelayed(this, REPEAT_EVERY_MS)
                }
            }
            v.setOnTouchListener { view, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        view.isPressed = true
                        action()
                        handler.postDelayed(tick, REPEAT_FIRST_MS)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        view.isPressed = false
                        handler.removeCallbacks(tick)
                    }
                }
                true
            }
        }
        return LinearLayout(context).apply {
            setPadding(dp(4), 0, dp(4), 0)
            addView(v)
        }
    }
}
