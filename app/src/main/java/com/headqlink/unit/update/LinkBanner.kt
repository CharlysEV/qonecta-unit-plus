package com.headqlink.unit.update

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.andrerinas.openheadunit.R
import com.headqlink.unit.extended.PanelScale
import kotlin.math.roundToInt

/**
 * Balloon that grows out of the «🔗 Link» pill of the home when the app is opened and the car is not linked to a
 * qonecta.app account: linked, it looks for new versions by itself. «Skip» puts it away until the app is opened again;
 * «I don't want to link» for good (the pill stays, for whoever changes their mind).
 */
object LinkBanner {
    private const val PREFS = "qu_link_banner"
    private const val K_NEVER = "never"
    private const val K_UNSENT = "never_unsent"
    private const val TAG = "qu_link_banner"

    /** «Skip» was tapped since the app was opened. */
    private var skipped = false
    private var animated = false

    /** The app has just been opened: it may ask again. */
    fun onAppOpened() {
        skipped = false
        animated = false
    }

    internal fun shouldShow(linked: Boolean, never: Boolean, skipped: Boolean): Boolean = !linked && !never && !skipped

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The anonymous «one more says no»; without internet it waits for the next time the home is seen. */
    private fun sendDeclined(ctx: Context) {
        val p = prefs(ctx)
        if (!p.getBoolean(K_UNSENT, false) || !sending.compareAndSet(false, true)) return
        Thread {
            if (UnitUpdateClient.reportDeclined()) p.edit().remove(K_UNSENT).apply()
            sending.set(false)
        }.start()
    }

    private val sending = java.util.concurrent.atomic.AtomicBoolean(false)

    /** They chose «I don't want to link». */
    fun isDeclined(ctx: Context): Boolean = prefs(ctx).getBoolean(K_NEVER, false)

    private fun content(activity: Activity): ViewGroup? = activity.findViewById(android.R.id.content)

    fun hide(activity: Activity) {
        val parent = content(activity) ?: return
        parent.findViewWithTag<View>(TAG)?.let { parent.removeView(it) }
    }

    /** Shows it, if it is due, coming out of [anchor]; [onLink] opens the dialog with the code and the QR. */
    fun showIfDue(activity: Activity, anchor: View?, onLink: () -> Unit) {
        sendDeclined(activity)
        val p = prefs(activity)
        if (!shouldShow(UnitUpdateClient.isLinked(activity), p.getBoolean(K_NEVER, false), skipped)) {
            hide(activity)
            return
        }
        val parent = content(activity) ?: return
        if (parent.findViewWithTag<View>(TAG) != null || MyAppsLaunch.isShown(activity)) return

        val sf = PanelScale.factor(activity)
        fun u(v: Float): Int = (v * sf).roundToInt()
        fun text(id: Int, size: Float, color: Int, bold: Boolean) = TextView(activity).apply {
            setText(id)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size * sf)
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        fun button(id: Int, primary: Boolean, action: () -> Unit) = text(id, 17f, if (primary) ON_ACCENT else TEXT_MAIN, true).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            minHeight = u(54f)
            setPadding(u(24f), u(10f), u(24f), u(10f))
            background = GradientDrawable().apply {
                cornerRadius = u(27f).toFloat()
                if (primary) setColor(ACCENT) else { setColor(BTN_BG); setStroke(u(1.5f).coerceAtLeast(2), BTN_STROKE) }
            }
            isFocusable = true
            setOnClickListener { action() }
        }

        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(26f), u(20f), u(26f), u(22f))
            background = GradientDrawable().apply {
                setColor(BG)
                cornerRadius = u(24f).toFloat()
                setStroke(u(2f).coerceAtLeast(2), ACCENT)
            }
            isClickable = true // a tap between the buttons must not reach the home underneath
            addView(text(R.string.qup_banner_title, 21f, TEXT_MAIN, true))
            addView(text(R.string.qup_banner_sub, 16f, TEXT_BODY, false).apply { setPadding(0, u(6f), 0, u(18f)) })
        }
        val never = button(R.string.qup_banner_never, false) {
            p.edit().putBoolean(K_NEVER, true).putBoolean(K_UNSENT, true).apply()
            Toast.makeText(activity.applicationContext, R.string.qup_banner_never_done, Toast.LENGTH_LONG).show()
            hide(activity)
            sendDeclined(activity)
        }
        val skip = button(R.string.qup_banner_skip, false) {
            skipped = true
            hide(activity)
        }
        val link = button(R.string.qup_link_btn, true, onLink)
        val room = parent.width - 2 * u(16f)
        val width = if (parent.width > 0) room.coerceAtMost(u(780f)) else match
        val stacked = parent.width in 1 until u(620f)
        card.addView(LinearLayout(activity).apply {
            orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            listOf(link, skip, never).forEachIndexed { i, b ->
                addView(b, LinearLayout.LayoutParams(if (stacked) match else wrap, wrap).apply {
                    if (i > 0) if (stacked) topMargin = u(10f) else marginStart = u(12f)
                })
            }
        }, LinearLayout.LayoutParams(match, wrap))

        // Where the pill is, in the coordinates of the window content.
        val at = IntArray(2)
        val base = IntArray(2)
        val seen = anchor != null && anchor.isShown && anchor.width > 0
        if (seen) anchor!!.getLocationInWindow(at)
        parent.getLocationInWindow(base)
        val centre = if (seen) at[0] - base[0] + anchor!!.width / 2 else parent.width / 2
        val top = if (seen) (at[1] - base[1] + anchor!!.height + u(4f)).coerceIn(0, (parent.height / 2).coerceAtLeast(0)) else u(12f)
        val left = if (parent.width > 0) (centre - u(90f)).coerceIn(u(16f), (parent.width - u(16f) - width).coerceAtLeast(u(16f))) else 0

        val banner = LinearLayout(activity).apply {
            tag = TAG
            orientation = LinearLayout.VERTICAL
            elevation = u(14f).toFloat()
        }
        val tipW = u(30f)
        val tipX = (centre - left - tipW / 2).coerceIn(u(24f), (width - u(24f) - tipW).coerceAtLeast(u(24f)))
        if (seen) banner.addView(Tip(activity), LinearLayout.LayoutParams(tipW, u(15f)).apply { marginStart = tipX })
        banner.addView(card, LinearLayout.LayoutParams(match, wrap))
        parent.addView(banner, FrameLayout.LayoutParams(width, wrap, Gravity.TOP or Gravity.LEFT).apply {
            topMargin = top
            leftMargin = left
        })
        if (!animated) {
            animated = true
            banner.pivotX = (tipX + tipW / 2).toFloat()
            banner.pivotY = 0f
            banner.scaleX = 0.08f
            banner.scaleY = 0.08f
            banner.alpha = 0f
            banner.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(420L)
                .setInterpolator(android.view.animation.OvershootInterpolator(0.9f)).start()
        }
    }

    /** The point of the balloon, towards the pill. */
    private class Tip(ctx: Context) : View(ctx) {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT }
        private val path = android.graphics.Path()
        override fun onDraw(canvas: android.graphics.Canvas) {
            path.reset()
            path.moveTo(0f, height.toFloat())
            path.lineTo(width / 2f, 0f)
            path.lineTo(width.toFloat(), height.toFloat())
            path.close()
            canvas.drawPath(path, paint)
        }
    }

    private const val BG = 0xFF101C2B.toInt()
    private const val BTN_BG = 0xFF1A2838.toInt()
    private const val BTN_STROKE = 0xFF34506E.toInt()
    private const val ACCENT = 0xFF00E5C7.toInt()
    private const val ON_ACCENT = 0xFF031A16.toInt()
    private const val TEXT_MAIN = 0xFFF2F7FC.toInt()
    private const val TEXT_BODY = 0xFFC5D5E4.toInt()
}
