package com.headqlink.unit.update

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.LocaleHelper
import com.andrerinas.openheadunit.utils.QrCodeGenerator
import com.headqlink.unit.extended.PanelScale
import com.headqlink.unit.extended.SafeLeapBatteryProbe
import com.headqlink.unit.guest.GuestDeskActivity
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** The card that presents «Mis apps», once per car after the update that brings it. Never while driving. */
object MyAppsLaunch {
    private const val PREFS = "qu_my_apps_launch"
    private const val K_SEEN = "seen"
    private const val TAG_VIEW = "qu_my_apps_launch"
    private const val GUIDE = "https://qonecta.app/misapps"
    private val main = Handler(Looper.getMainLooper())

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun content(activity: Activity): ViewGroup? = activity.findViewById(android.R.id.content)

    fun isShown(activity: Activity): Boolean = content(activity)?.findViewWithTag<View>(TAG_VIEW) != null

    fun hide(activity: Activity) {
        val parent = content(activity) ?: return
        parent.findViewWithTag<View>(TAG_VIEW)?.let { parent.removeView(it) }
    }

    /** True while it is on screen or waits for the car to stop: nothing else is to be shown meanwhile. */
    fun showIfDue(activity: Activity, needPark: Boolean, visible: () -> Boolean): Boolean {
        if (prefs(activity).getBoolean(K_SEEN, false)) return isShown(activity)
        if (activity.isFinishing || activity.isDestroyed || !visible()) return true
        val car = SafeLeapBatteryProbe.snapshot.value
        if (CarMessages.mayShow(car.speedKmh, car.gear, needPark)) show(activity)
        else main.postDelayed({ showIfDue(activity, needPark, visible) }, 5_000)
        return true
    }

    fun show(activity: Activity) {
        val parent = content(activity) ?: return
        if (isShown(activity)) return
        LinkBanner.hide(activity)
        val words = LocaleHelper.wrapContext(activity)
        val sf = PanelScale.factor(activity)
        fun u(v: Float): Int = (v * sf).roundToInt()
        fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(activity).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size * sf)
            setTextColor(color)
            setLineSpacing(0f, 1.12f)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        fun shape(color: Int, radius: Float, stroke: Int = 0) = GradientDrawable().apply {
            setColor(color); cornerRadius = u(radius).toFloat()
            if (stroke != 0) setStroke(u(1.5f).coerceAtLeast(2), stroke)
        }
        fun done() {
            prefs(activity).edit().putBoolean(K_SEEN, true).apply()
            hide(activity)
        }
        fun button(s: String, primary: Boolean, action: () -> Unit) = text(s, 19f, if (primary) INK else MAIN, true).apply {
            gravity = Gravity.CENTER
            minHeight = u(60f)
            setPadding(u(30f), u(10f), u(30f), u(10f))
            background = if (primary) GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(GREEN, ACCENT)).apply { cornerRadius = u(30f).toFloat() }
            else shape(SURFACE, 30f, LINE)
            isFocusable = true
            setOnClickListener { action() }
        }
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

        val left = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        left.addView(text("🎆  " + words.getString(R.string.qg_l_tag), 15f, GOLD, true).apply {
            setPadding(u(16f), u(7f), u(16f), u(7f)); background = shape(0x26FFC857, 20f, 0x80FFC857.toInt())
        }, LinearLayout.LayoutParams(wrap, wrap))
        left.addView(text(words.getString(R.string.qg_l_title), 37f, MAIN, true).apply { setPadding(0, u(14f), 0, u(8f)) })
        left.addView(text(words.getString(R.string.qg_l_lead), 19f, DIM).apply { setPadding(0, 0, 0, u(12f)) })
        for ((face, id) in listOf("🛍" to R.string.qg_l_p1, "🔌" to R.string.qg_l_p2, "◫" to R.string.qg_l_p3, "🧭" to R.string.qg_l_p4)) {
            left.addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, u(6f), 0, u(6f))
                addView(text(face, 21f, ACCENT).apply { gravity = Gravity.CENTER; background = shape(SURFACE, 14f) }, LinearLayout.LayoutParams(u(46f), u(46f)))
                addView(text(words.getString(id), 18.5f, MAIN).apply { setPadding(u(14f), 0, 0, 0) }, LinearLayout.LayoutParams(0, wrap, 1f))
            })
        }
        left.addView(LinearLayout(activity).apply {
            setPadding(0, u(18f), 0, 0)
            addView(button(words.getString(R.string.qg_l_go), true) { done(); GuestDeskActivity.open(activity) })
            addView(button(words.getString(R.string.qg_l_later), false) { done() }, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = u(14f) })
        })

        // Real icons of the shop, as they look inside.
        val right = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val faces = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; background = shape(SURFACE, 26f, LINE); setPadding(u(14f), u(14f), u(14f), u(14f)) }
        FACES.chunked(4).forEach { four ->
            val row = LinearLayout(activity)
            for (pkg in four) row.addView(ImageView(activity).apply {
                runCatching { activity.assets.open("tienda/$pkg.webp").use { setImageBitmap(android.graphics.BitmapFactory.decodeStream(it)) } }
            }, LinearLayout.LayoutParams(u(62f), u(62f)).apply { setMargins(u(8f), u(8f), u(8f), u(8f)) })
            faces.addView(row)
        }
        right.addView(faces, LinearLayout.LayoutParams(wrap, wrap))
        right.addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, u(16f), 0, 0)
            QrCodeGenerator.generateQrCode(GUIDE, 240)?.let { qr ->
                addView(ImageView(activity).apply { setImageBitmap(qr); background = shape(0xFFFFFFFF.toInt(), 10f); setPadding(u(3f), u(3f), u(3f), u(3f)) }, LinearLayout.LayoutParams(u(104f), u(104f)))
            }
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(u(14f), 0, 0, 0)
                addView(text("📖 " + words.getString(R.string.qg_l_guide), 16.5f, MAIN, true))
                addView(text("qonecta.app/misapps", 15f, ACCENT))
            })
        })
        right.addView(text(words.getString(R.string.qg_l_bye), 18f, GOLD, true).apply { gravity = Gravity.CENTER; setPadding(0, u(16f), 0, 0) })

        val width = if (parent.width > 0) parent.width else activity.resources.displayMetrics.widthPixels
        val wide = width >= u(900f)
        val card = LinearLayout(activity).apply {
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(38f), u(30f), u(38f), u(30f))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xF2132237.toInt(), 0xF20B1420.toInt())).apply {
                cornerRadius = u(32f).toFloat(); setStroke(u(2f).coerceAtLeast(2), ACCENT)
            }
            isClickable = true
            if (wide) {
                addView(left, LinearLayout.LayoutParams(0, wrap, 1f))
                addView(right, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = u(34f) })
            } else { addView(left); addView(right, LinearLayout.LayoutParams(match, wrap).apply { topMargin = u(20f) }) }
        }
        val sky = Fireworks(activity)
        val holder = FrameLayout(activity).apply {
            tag = TAG_VIEW
            elevation = u(20f).toFloat()
            setBackgroundColor(0xE0050A12.toInt())
            isClickable = true // nothing underneath gets its touches
            addView(sky, FrameLayout.LayoutParams(match, match))
            addView(ScrollView(activity).apply {
                isFillViewport = true
                isVerticalScrollBarEnabled = false
                addView(FrameLayout(activity).apply {
                    setPadding(u(24f), u(20f), u(24f), u(20f))
                    addView(card, FrameLayout.LayoutParams(if (width > u(1240f)) u(1190f) else match, wrap, Gravity.CENTER))
                })
            }, FrameLayout.LayoutParams(match, match))
        }
        parent.addView(holder, FrameLayout.LayoutParams(match, match))
        holder.alpha = 0f
        holder.animate().alpha(1f).setDuration(350L).start()
        AppLog.i("[MyAppsLaunch] shown")

        // The car sets off: it goes away and comes back at another stop.
        main.postDelayed(object : Runnable {
            override fun run() {
                if (holder.parent == null) return
                if (SafeLeapBatteryProbe.snapshot.value.speedKmh >= 5.0) hide(activity) else main.postDelayed(this, 1_000)
            }
        }, 1_000)
    }

    /** A few rockets behind the card, some seconds only. */
    private class Fireworks(context: Context) : View(context) {
        private class Burst(val x: Float, val y: Float, val at: Float, val color: Int, val angles: FloatArray, val reach: FloatArray)

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        private val colors = intArrayOf(GOLD, ACCENT, GREEN, 0xFFFF6B9D.toInt(), 0xFF8B9DFF.toInt())
        private val bursts = List(11) { i ->
            val rnd = Random(2027 + i * 31)
            // Round the edges: the middle is the card's.
            val side = i % 3
            Burst(if (side == 0) rnd.nextFloat() * .16f + .02f else if (side == 1) rnd.nextFloat() * .16f + .82f else rnd.nextFloat(),
                if (side == 2) rnd.nextFloat() * .1f + .03f else rnd.nextFloat() * .75f + .08f, i * .075f, colors[i % colors.size],
                FloatArray(26) { a -> (a / 26f + rnd.nextFloat() * .02f) * 2f * PI.toFloat() }, FloatArray(26) { .65f + rnd.nextFloat() * .35f })
        }
        private var now = 0f
        private val clock = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 7_000
            interpolator = LinearInterpolator()
            repeatCount = 1
            addUpdateListener { now = it.animatedValue as Float; invalidate() }
        }

        override fun onAttachedToWindow() { super.onAttachedToWindow(); clock.start() }
        override fun onDetachedFromWindow() { clock.cancel(); super.onDetachedFromWindow() }

        override fun onDraw(canvas: Canvas) {
            val size = minOf(width, height) * .24f
            for (b in bursts) {
                val t = (now - b.at) / .22f
                if (t <= 0f || t >= 1f) continue
                val out = 1f - (1f - t) * (1f - t) * (1f - t)
                paint.color = b.color
                paint.alpha = (255 * (1f - t * t)).toInt()
                paint.strokeWidth = size * .018f
                for (i in b.angles.indices) {
                    val r = size * out * b.reach[i]
                    val c = cos(b.angles[i]); val s = sin(b.angles[i])
                    val fall = size * .35f * t * t
                    canvas.drawLine(b.x * width + c * r * .82f, b.y * height + s * r * .82f + fall * .85f, b.x * width + c * r, b.y * height + s * r + fall, paint)
                }
            }
        }
    }

    private val FACES = listOf("app.organicmaps", "org.videolan.vlc", "org.schabi.newpipe", "org.xbmc.kodi",
        "de.danoeh.antennapod", "org.mozilla.fennec_fdroid", "org.supertuxkart.stk", "com.retroarch")

    private const val INK = 0xFF031A16.toInt()
    private const val MAIN = 0xFFF2F7FC.toInt()
    private const val DIM = 0xFFB4C6D8.toInt()
    private const val SURFACE = 0xFF1A2B3F.toInt()
    private const val LINE = 0xFF34506E.toInt()
    private const val ACCENT = 0xFF00E5C7.toInt()
    private const val GREEN = 0xFF4CFF9F.toInt()
    private const val GOLD = 0xFFFFC857.toInt()
}
