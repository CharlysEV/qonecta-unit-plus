package com.headqlink.unit.update

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.andrerinas.openheadunit.BuildConfig
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.QrCodeGenerator
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * «There is a new version»: a card on the home, with the car stopped. A linked car updates from it; the others get a
 * QR to the page of this same app on qonecta.app. At most once a day and three times per version, one tap silences
 * that version, and Settings turns it all off. What differs between the apps is in [NoticeHost].
 */
object NewVersionNotice {
    private const val PREFS = "qu_new_version"
    private const val K_ON = "enabled"
    private const val K_MUTED = "muted"
    private const val K_TIMES_OF = "times_of"
    private const val K_TIMES = "times"
    private const val K_LAST_AT = "last_at"
    private const val K_VERSION = "version"
    private const val K_HIGHLIGHTS = "highlights"
    private const val K_ASKED_AT = "asked_at"
    private const val TAG_VIEW = "qu_new_version"
    private const val ASK_EVERY_MS = 12L * 60 * 60 * 1000
    private const val RETRY_MS = 30L * 60 * 1000
    private const val LOOK_MS = 1_000L
    private const val READ_SECONDS = 5

    private val main = Handler(Looper.getMainLooper())
    private val asking = AtomicBoolean(false)
    private var triedAtMs = 0L
    private var waiting: Runnable? = null

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(K_ON, true)

    fun setEnabled(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(K_ON, on).apply()

    /** Keeps the headings of a version found elsewhere (the linked car's own check). */
    fun remember(ctx: Context, version: String, highlights: List<String>) {
        prefs(ctx).edit().putString(K_VERSION, version).putString(K_HIGHLIGHTS, highlights.joinToString("\n")).apply()
    }

    private fun news(ctx: Context): NewVersions.News? {
        val p = prefs(ctx)
        val kept = p.getString(K_VERSION, "").orEmpty()
        // A linked car is told what its own account may download; the rest, what is public.
        val version = if (NoticeHost.isLinked(ctx)) NoticeHost.linkedPending(ctx) ?: return null else kept
        if (version.isBlank() || !NewVersions.isNewer(version, BuildConfig.VERSION_NAME)) return null
        val lines = if (version == kept) p.getString(K_HIGHLIGHTS, "").orEmpty().lines().filter { it.isNotBlank() } else emptyList()
        return NewVersions.News(version, lines)
    }

    private fun shown(ctx: Context): NewVersions.Shown = prefs(ctx).let {
        NewVersions.Shown(
            it.getBoolean(K_ON, true), it.getString(K_MUTED, "").orEmpty(), it.getString(K_TIMES_OF, "").orEmpty(),
            it.getInt(K_TIMES, 0), it.getLong(K_LAST_AT, 0L),
        )
    }

    /** True if a notice is on screen or about to be: other invitations wait for another day. */
    fun isDue(ctx: Context): Boolean = news(ctx)?.let { NewVersions.due(it.version, shown(ctx), System.currentTimeMillis()) } == true

    private fun content(activity: Activity): ViewGroup? = activity.findViewById(android.R.id.content)

    fun isShown(activity: Activity): Boolean = content(activity)?.findViewWithTag<View>(TAG_VIEW) != null

    fun hide(activity: Activity) {
        waiting?.let { main.removeCallbacks(it) }
        waiting = null
        val parent = content(activity) ?: return
        parent.findViewWithTag<View>(TAG_VIEW)?.let { parent.removeView(it) }
    }

    /** Looks for a new version now and then, and shows the card if it is time. [visible]: the home is still in front. */
    fun check(activity: Activity, visible: () -> Boolean) {
        if (!isEnabled(activity)) return hide(activity)
        val app = activity.applicationContext
        val now = System.currentTimeMillis()
        val askDue = !NoticeHost.isLinked(app) && now - prefs(app).getLong(K_ASKED_AT, 0L) !in 0 until ASK_EVERY_MS &&
            now - triedAtMs !in 0 until RETRY_MS
        if (!askDue || !asking.compareAndSet(false, true)) return showIfDue(activity, visible)
        triedAtMs = now
        val lang = activity.resources.configuration.locales[0].language.ifBlank { "en" }
        Thread {
            val rows = NewVersions.fetch("https://qonecta.app", lang)
            if (rows != null) {
                val found = NewVersions.latest(rows, NoticeHost.edition(), NoticeHost.firefox(), BuildConfig.VERSION_NAME)
                remember(app, found?.version.orEmpty(), found?.highlights.orEmpty())
                prefs(app).edit().putLong(K_ASKED_AT, now).apply()
            }
            main.post {
                asking.set(false)
                showIfDue(activity, visible)
            }
        }.start()
    }

    private fun showIfDue(activity: Activity, visible: () -> Boolean) {
        waiting?.let { main.removeCallbacks(it) }
        waiting = null
        if (activity.isFinishing || activity.isDestroyed || !visible() || isShown(activity) || !isDue(activity)) return
        if (NoticeHost.isMoving(activity) || NoticeHost.isBusy(activity)) {
            // The car is moving or another card is up: it waits while the home stays in front.
            waiting = Runnable { showIfDue(activity, visible) }.also { main.postDelayed(it, 5 * LOOK_MS) }
            return
        }
        show(activity, news(activity) ?: return, visible)
    }

    private fun countShown(ctx: Context, version: String) {
        val s = shown(ctx)
        prefs(ctx).edit().putString(K_TIMES_OF, version).putInt(K_TIMES, if (s.timesOf == version) s.times + 1 else 1)
            .putLong(K_LAST_AT, System.currentTimeMillis()).apply()
    }

    private fun show(activity: Activity, news: NewVersions.News, visible: () -> Boolean) {
        val parent = content(activity) ?: return
        NoticeHost.clearInvitations(activity)
        val dm = activity.resources.displayMetrics
        // Same size on every screen: 1280×640 is the reference, as in the other car cards.
        val sf = max(dm.density, min(max(dm.widthPixels, dm.heightPixels) / 1280f, min(dm.widthPixels, dm.heightPixels) / 640f)).coerceIn(1f, 2.25f)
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
            setPadding(u(24f), u(10f), u(24f), u(10f))
            background = GradientDrawable().apply {
                cornerRadius = u(28f).toFloat()
                if (primary) setColor(ACCENT) else { setColor(BTN); setStroke(u(1.5f).coerceAtLeast(2), STROKE) }
            }
            isFocusable = true
            setOnClickListener { action() }
        }

        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        var counted = false
        fun count() {
            if (!counted) countShown(activity, news.version)
            counted = true
        }

        val words = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        words.addView(text("⬆ " + activity.getString(R.string.qnv_title, NewVersions.number(news.version)), 22f, MAIN, true))
        words.addView(text(activity.getString(R.string.qnv_have, NewVersions.number(BuildConfig.VERSION_NAME)), 15.5f, DIM).apply { setPadding(0, u(4f), 0, u(10f)) })
        news.highlights.forEach { line ->
            words.addView(text("• $line", 18f, MAIN).apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, 0, 0, u(4f))
            })
        }
        val linked = NoticeHost.isLinked(activity)
        words.addView(text(activity.getString(if (linked) R.string.qnv_how_linked else R.string.qnv_how_qr), 15.5f, DIM).apply { setPadding(0, u(8f), 0, 0) })

        val top = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(words, LinearLayout.LayoutParams(0, wrap, 1f))
        }
        if (!linked) {
            val page = "https://qonecta.app/novedades?app=" + if (NoticeHost.firefox()) "firefox" else NoticeHost.edition()
            runCatching { QrCodeGenerator.generateQrCode(page, u(150f)) }.getOrNull()?.let { bmp ->
                top.addView(ImageView(activity).apply {
                    setImageBitmap(bmp)
                    setBackgroundColor(Color.WHITE)
                    setPadding(u(8f), u(8f), u(8f), u(8f))
                    contentDescription = page
                }, LinearLayout.LayoutParams(u(150f), u(150f)).apply { marginStart = u(24f) })
            }
        }

        val buttons = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            addView(button(R.string.qnv_mute, false) {
                prefs(activity).edit().putString(K_MUTED, news.version).apply()
                hide(activity)
            })
            addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(button(R.string.qnv_later, false) { count(); hide(activity) }, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = u(12f) })
            NoticeHost.action(activity)?.let { (label, run) ->
                addView(button(label, true) { count(); hide(activity); run() }, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = u(12f) })
            }
        }
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(28f), u(22f), u(28f), u(22f))
            background = GradientDrawable().apply {
                setColor(BG)
                cornerRadius = u(24f).toFloat()
                setStroke(u(2f).coerceAtLeast(2), ACCENT)
            }
            isClickable = true
            addView(top, LinearLayout.LayoutParams(match, wrap))
            addView(buttons, LinearLayout.LayoutParams(match, wrap).apply { topMargin = u(18f) })
        }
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
        AppLog.i("[NewVersion] notice shown for ${news.version} (linked=$linked)")

        // It counts once there has been time to read it. If the car sets off or the home goes away, so does the card.
        var seconds = 0
        main.postDelayed(object : Runnable {
            override fun run() {
                if (holder.parent == null) return
                if (!visible()) return hide(activity)
                if (NoticeHost.isMoving(activity)) {
                    hide(activity)
                    return showIfDue(activity, visible)
                }
                if (++seconds == READ_SECONDS) count()
                main.postDelayed(this, LOOK_MS)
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
