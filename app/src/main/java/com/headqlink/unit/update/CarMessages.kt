package com.headqlink.unit.update

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.AppLog
import com.headqlink.unit.extended.PanelScale
import com.headqlink.unit.extended.SafeLeapBatteryProbe
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * «You have a message from Qonecta»: our answer to what the driver sent, shown in the car once it is there. The hub
 * holds an answer back until this car runs the version that carries the fix. Never while driving, only one at a
 * time, and it can be turned off in Settings.
 */
object CarMessages {
    private const val PREFS = "qu_car_messages"
    private const val K_ON = "enabled"
    private const val K_READ = "read_unsent"
    private const val TAG_VIEW = "qu_car_message"
    private const val ASK_EVERY_MS = 10L * 60 * 1000
    private const val LOOK_MS = 1_000L

    private val main = Handler(Looper.getMainLooper())
    private val asking = AtomicBoolean(false)
    private var askedAtMs = 0L
    private var pending: List<UnitUpdateClient.Sent> = emptyList()

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(K_ON, true)

    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(K_ON, on).apply()
    }

    /** The oldest answer not read yet, without those read here whose notice has not reached the hub. */
    internal fun next(all: List<UnitUpdateClient.Sent>, readHere: Set<String>): UnitUpdateClient.Sent? =
        all.filter { it.unread && it.id.isNotBlank() && it.reply.isNotBlank() && it.id !in readHere }.minByOrNull { it.createdAt }

    /** [needPark]: over the phone's screen it waits for P; on the home, it is enough that the car is not moving. */
    internal fun mayShow(speedKmh: Double, gear: Int, needPark: Boolean): Boolean = when {
        speedKmh >= 1.0 -> false
        needPark -> gear == 0
        else -> true
    }

    private fun mayShowNow(needPark: Boolean): Boolean =
        SafeLeapBatteryProbe.snapshot.value.let { mayShow(it.speedKmh, it.gear, needPark) }

    private fun content(activity: Activity): ViewGroup? = activity.findViewById(android.R.id.content)

    fun isShown(activity: Activity): Boolean = content(activity)?.findViewWithTag<View>(TAG_VIEW) != null

    fun hide(activity: Activity) {
        val parent = content(activity) ?: return
        parent.findViewWithTag<View>(TAG_VIEW)?.let { parent.removeView(it) }
    }

    /** Asks the hub from time to time and shows the message, if there is one. [visible]: the screen is still in front. */
    fun check(activity: Activity, needPark: Boolean, visible: () -> Boolean) {
        if (MyAppsLaunch.showIfDue(activity, needPark, visible)) return
        if (!isEnabled(activity) || !UnitUpdateClient.isLinked(activity)) return hide(activity)
        val app = activity.applicationContext
        val now = android.os.SystemClock.elapsedRealtime()
        if ((askedAtMs == 0L || now - askedAtMs >= ASK_EVERY_MS) && asking.compareAndSet(false, true)) {
            Thread {
                sendRead(app)
                val list = UnitUpdateClient.sent(app)
                main.post {
                    asking.set(false)
                    if (list != null) {
                        askedAtMs = now
                        pending = list
                    }
                    showIfDue(activity, needPark, visible)
                }
            }.start()
        } else {
            showIfDue(activity, needPark, visible)
        }
    }

    private fun showIfDue(activity: Activity, needPark: Boolean, visible: () -> Boolean) {
        if (activity.isFinishing || activity.isDestroyed || !visible()) return
        val msg = next(pending, prefs(activity).getStringSet(K_READ, emptySet()).orEmpty()) ?: return
        if (!mayShowNow(needPark) || NewVersionNotice.isShown(activity)) {
            // It comes out when the car stops, if this screen is still in front, and never over the new version's card.
            main.postDelayed({ showIfDue(activity, needPark, visible) }, 5 * LOOK_MS)
            return
        }
        show(activity, msg, needPark, visible)
    }

    private fun markRead(ctx: Context, id: String) {
        val app = ctx.applicationContext
        val p = prefs(app)
        p.edit().putStringSet(K_READ, p.getStringSet(K_READ, emptySet()).orEmpty() + id).apply()
        Thread { sendRead(app) }.start()
    }

    /** Tells the hub which ones were read; without internet they wait for the next time. */
    private fun sendRead(app: Context) {
        val p = prefs(app)
        for (id in p.getStringSet(K_READ, emptySet()).orEmpty()) {
            if (!UnitUpdateClient.markRead(app, id)) return
            main.post {
                pending = pending.map { if (it.id == id) it.copy(unread = false) else it }
                p.edit().putStringSet(K_READ, p.getStringSet(K_READ, emptySet()).orEmpty() - id).apply()
            }
        }
    }

    /** «31/12» in the driver's own order. */
    internal fun day(iso: String): String = runCatching {
        java.time.OffsetDateTime.parse(iso).atZoneSameInstant(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("d/M"))
    }.getOrDefault(iso.take(10))

    private fun show(activity: Activity, msg: UnitUpdateClient.Sent, needPark: Boolean, visible: () -> Boolean) {
        val parent = content(activity) ?: return
        if (parent.findViewWithTag<View>(TAG_VIEW) != null || MyAppsLaunch.isShown(activity)) return
        LinkBanner.hide(activity)
        val sf = PanelScale.factor(activity)
        fun u(v: Float): Int = (v * sf).roundToInt()
        fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(activity).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size * sf)
            setTextColor(color)
            setLineSpacing(0f, 1.2f)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        fun button(id: Int, primary: Boolean, action: () -> Unit) = text(activity.getString(id), 17f, if (primary) ON_ACCENT else MAIN, true).apply {
            gravity = Gravity.CENTER
            minHeight = u(56f)
            setPadding(u(28f), u(10f), u(28f), u(10f))
            background = GradientDrawable().apply {
                cornerRadius = u(28f).toFloat()
                if (primary) setColor(ACCENT) else { setColor(BTN); setStroke(u(1.5f).coerceAtLeast(2), STROKE) }
            }
            isFocusable = true
            setOnClickListener { action() }
        }

        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(28f), u(22f), u(28f), u(22f))
            background = GradientDrawable().apply {
                setColor(BG)
                cornerRadius = u(24f).toFloat()
                setStroke(u(2f).coerceAtLeast(2), ACCENT)
            }
            isClickable = true
        }
        card.addView(text("💬 " + activity.getString(R.string.qus_msg_title), 22f, MAIN, true))
        val about = if (msg.body.isBlank()) activity.getString(R.string.qus_msg_about_log, day(msg.createdAt))
        else activity.getString(R.string.qus_msg_about, day(msg.createdAt), msg.body.replace(Regex("\\s+"), " "))
        card.addView(text(about, 15.5f, DIM).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, u(8f), 0, u(14f))
        })
        val answer = text(msg.reply, 18.5f, MAIN)
        // A long answer scrolls; the buttons always stay on screen.
        val room = ((if (parent.height > 0) parent.height else activity.resources.displayMetrics.heightPixels) * 0.45f).roundToInt()
        card.addView(object : ScrollView(activity) {
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST))
        }.apply { addView(answer) }, LinearLayout.LayoutParams(match, wrap))

        fun done() {
            markRead(activity, msg.id)
            hide(activity)
            // Several answers: one after the other.
            main.postDelayed({ showIfDue(activity, needPark, visible) }, LOOK_MS)
        }
        card.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            addView(button(R.string.qus_msg_reply, false) {
                markRead(activity, msg.id)
                hide(activity)
                SendDialog.show(activity, msg)
            })
            addView(button(R.string.qus_msg_ok, true) { done() }, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = u(12f) })
        }, LinearLayout.LayoutParams(match, wrap).apply { topMargin = u(20f) })

        val holder = FrameLayout(activity).apply {
            tag = TAG_VIEW
            elevation = u(16f).toFloat()
            addView(card, FrameLayout.LayoutParams(match, wrap))
        }
        val width = if (parent.width > 0) (parent.width - 2 * u(16f)).coerceAtMost(u(820f)) else match
        parent.addView(holder, FrameLayout.LayoutParams(width, wrap, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = u(28f) })
        holder.alpha = 0f
        holder.translationY = -u(30f).toFloat()
        holder.animate().alpha(1f).translationY(0f).setDuration(320L).start()
        AppLog.i("[CarMessages] message shown")

        // The car sets off: it goes away unread and comes back at the next stop.
        main.postDelayed(object : Runnable {
            override fun run() {
                if (holder.parent == null) return
                if (SafeLeapBatteryProbe.snapshot.value.speedKmh >= 5.0) {
                    hide(activity)
                    showIfDue(activity, needPark, visible)
                } else {
                    main.postDelayed(this, LOOK_MS)
                }
            }
        }, LOOK_MS)
    }

    private const val BG = 0xFF101C2B.toInt()
    private const val BTN = 0xFF1A2838.toInt()
    private const val STROKE = 0xFF34506E.toInt()
    private const val ACCENT = 0xFF00E5C7.toInt()
    private const val ON_ACCENT = 0xFF031A16.toInt()
    private const val MAIN = 0xFFF2F7FC.toInt()
    private const val DIM = 0xFF9FB4C9.toInt()
}
