package com.headqlink.unit.update

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.DiagnosticReport
import com.headqlink.unit.extended.PanelScale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * «Enviar a Qonecta»: a linked car sends a bug, an idea or its log to the project, and sees our answers. Nothing goes
 * by itself: the driver writes it, chooses whether the log goes along and can read the whole log before sending it.
 */
object SendDialog {
    private const val BG = 0xFF0F1C2A.toInt()
    private const val FIELD = 0xFF0A121C.toInt()
    private const val BTN = 0xFF1A2838.toInt()
    private const val STROKE = 0xFF34506E.toInt()
    private const val ACCENT = 0xFF00E5C7.toInt()
    private const val ON_ACCENT = 0xFF031A16.toInt()
    private const val MAIN = 0xFFF2F7FC.toInt()
    private const val BODY = 0xFFC5D5E4.toInt()
    private const val DIM = 0xFF8FA6BC.toInt()

    /** Whether there is something to send: a bug or an idea needs words; the log alone needs the log. */
    internal fun canSend(kind: UnitUpdateClient.SendKind, text: String, withLog: Boolean): Boolean =
        if (kind == UnitUpdateClient.SendKind.LOG) withLog else text.trim().length >= 5

    /** What travels when the driver answers our answer: which one it is about, and the words. */
    internal fun withReference(about: UnitUpdateClient.Sent?, text: String): String =
        if (about == null) text else "↩ ${about.id.take(8)} ${about.body.replace(Regex("\\s+"), " ").take(60)}".trim() + "\n" + text

    /** [about]: the driver answers this message of ours. */
    fun show(activity: Activity, about: UnitUpdateClient.Sent? = null): Dialog {
        if (!UnitUpdateClient.isLinked(activity)) {
            return UnitUpdateDialogs.showLink(activity, onClosed = {
                if (UnitUpdateClient.isLinked(activity) && !activity.isFinishing) show(activity)
            })
        }
        val sf = PanelScale.factor(activity)
        fun u(v: Float): Int = (v * sf).roundToInt()
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(activity).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size * sf)
            setTextColor(color)
            setLineSpacing(0f, 1.2f)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        fun paint(b: TextView, on: Boolean) {
            b.setTextColor(if (on) ON_ACCENT else MAIN)
            b.background = GradientDrawable().apply {
                cornerRadius = u(16f).toFloat()
                if (on) setColor(ACCENT) else { setColor(BTN); setStroke(u(1.5f).coerceAtLeast(2), STROKE) }
            }
        }
        fun button(s: String, primary: Boolean, onClick: () -> Unit) = text(s, 16.5f, MAIN, true).apply {
            gravity = Gravity.CENTER
            minHeight = u(54f)
            setPadding(u(22f), u(10f), u(22f), u(10f))
            isFocusable = true
            setOnClickListener { onClick() }
            paint(this, primary)
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val dialog = Dialog(activity)
        var kind = if (about?.kind == "idea") UnitUpdateClient.SendKind.IDEA else UnitUpdateClient.SendKind.BUG
        var withLog = about == null
        var log: String? = null
        var sending = false

        val col = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(28f), u(24f), u(28f), u(22f))
        }
        col.addView(text(activity.getString(R.string.qus_title), 22.5f, MAIN, true))
        col.addView(text(activity.getString(R.string.qus_intro), 15.5f, BODY).apply { setPadding(0, u(6f), 0, u(14f)) })
        if (about != null) col.addView(text("💬 " + about.reply, 15.5f, MAIN).apply {
            maxLines = 4
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, 0, 0, u(14f))
        })

        val field = EditText(activity).apply {
            hint = activity.getString(R.string.qus_hint_bug)
            setHintTextColor(DIM)
            setTextColor(MAIN)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 17f * sf)
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 4
            maxLines = 8
            filters = arrayOf(InputFilter.LengthFilter(4000))
            setPadding(u(16f), u(14f), u(16f), u(14f))
            background = GradientDrawable().apply {
                setColor(FIELD)
                cornerRadius = u(16f).toFloat()
                setStroke(u(1.5f).coerceAtLeast(2), STROKE)
            }
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
        }
        val status = text("", 15.5f, MAIN).apply { setPadding(0, u(12f), 0, 0); visibility = View.GONE }
        fun say(s: String) { status.text = s; status.visibility = if (s.isEmpty()) View.GONE else View.VISIBLE }

        val logBtn = button("", false) {}
        val seeBtn = button(activity.getString(R.string.qus_see_log), false) {}
        val kinds = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val chips = listOf(
            UnitUpdateClient.SendKind.BUG to R.string.qus_bug,
            UnitUpdateClient.SendKind.IDEA to R.string.qus_idea,
            UnitUpdateClient.SendKind.LOG to R.string.qus_log,
        ).map { (k, label) -> k to button(activity.getString(label), false) {} }
        fun refresh() {
            chips.forEach { (k, b) -> paint(b, k == kind) }
            field.hint = activity.getString(
                when (kind) {
                    UnitUpdateClient.SendKind.BUG -> R.string.qus_hint_bug
                    UnitUpdateClient.SendKind.IDEA -> R.string.qus_hint_idea
                    UnitUpdateClient.SendKind.LOG -> R.string.qus_hint_log
                },
            )
            logBtn.text = (if (withLog) "☑  " else "☐  ") + activity.getString(R.string.qus_attach)
            logBtn.isEnabled = kind != UnitUpdateClient.SendKind.LOG
            seeBtn.visibility = if (withLog) View.VISIBLE else View.GONE
        }
        chips.forEachIndexed { i, (k, b) ->
            b.setOnClickListener {
                kind = k
                withLog = k != UnitUpdateClient.SendKind.IDEA
                say("")
                refresh()
            }
            kinds.addView(b, LinearLayout.LayoutParams(0, wrap, 1f).apply { if (i > 0) marginStart = u(10f) })
        }
        logBtn.setOnClickListener { withLog = !withLog; refresh() }

        suspend fun report(): String = log ?: withContext(Dispatchers.IO) {
            ReportCleaner.clean(runCatching { DiagnosticReport.buildFull(activity.applicationContext) }.getOrElse { "Report failed: ${it.javaClass.simpleName}" })
        }.also { log = it }

        seeBtn.setOnClickListener {
            scope.launch {
                say(activity.getString(R.string.qus_preparing))
                val r = report()
                say("")
                showLog(activity, r)
            }
        }

        val sent = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        fun loadSent() = scope.launch {
            val list = withContext(Dispatchers.IO) { UnitUpdateClient.sent(activity) }.orEmpty()
            sent.removeAllViews()
            if (list.isEmpty()) return@launch
            sent.addView(text(activity.getString(R.string.qus_sent_list), 16f, ACCENT, true).apply { setPadding(0, u(20f), 0, u(4f)) })
            list.take(8).forEach { r ->
                val icon = when (r.kind) { "bug" -> "🐞"; "idea" -> "💡"; else -> "📄" }
                val state = activity.getString(
                    when (r.status) { "done" -> R.string.qus_state_done; "seen" -> R.string.qus_state_seen; else -> R.string.qus_state_new },
                )
                sent.addView(text("$icon ${r.createdAt.take(10)} · $state", 14.5f, DIM).apply { setPadding(0, u(10f), 0, 0) })
                if (r.body.isNotBlank()) sent.addView(text(r.body, 15.5f, BODY).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END })
                if (r.reply.isNotBlank()) sent.addView(text("💬 " + r.reply, 16f, MAIN))
            }
        }

        val send = button(activity.getString(R.string.qus_send), true) {}
        send.setOnClickListener {
            if (sending) return@setOnClickListener
            if (!canSend(kind, field.text.toString(), withLog)) {
                say(activity.getString(R.string.qus_write_first))
                return@setOnClickListener
            }
            sending = true
            say(activity.getString(R.string.qus_sending))
            scope.launch {
                val attached = if (withLog) report() else ""
                val result = withContext(Dispatchers.IO) { UnitUpdateClient.send(activity, kind, withReference(about, field.text.toString().trim()), attached) }
                sending = false
                when (result) {
                    UnitUpdateClient.SendResult.SENT -> {
                        field.setText("")
                        log = null
                        say(activity.getString(R.string.qus_sent))
                        loadSent()
                    }
                    UnitUpdateClient.SendResult.RELINK -> say(activity.getString(R.string.qup_relink))
                    UnitUpdateClient.SendResult.TOO_MANY -> say(activity.getString(R.string.qus_too_many))
                    UnitUpdateClient.SendResult.FAILED -> say(activity.getString(R.string.qus_failed))
                }
            }
        }

        col.addView(kinds)
        col.addView(field, LinearLayout.LayoutParams(match, wrap).apply { topMargin = u(14f) })
        col.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(logBtn)
            addView(seeBtn, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = u(10f) })
        }, LinearLayout.LayoutParams(match, wrap).apply { topMargin = u(12f) })
        col.addView(status)
        col.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            addView(button(activity.getString(R.string.qup_close), false) { dialog.dismiss() })
            addView(send, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = u(12f) })
        }, LinearLayout.LayoutParams(match, wrap).apply { topMargin = u(16f) })
        col.addView(sent)
        refresh()

        open(activity, dialog, ScrollView(activity).apply { addView(col) }, u(24f), u(2f), u(880f))
        dialog.setOnDismissListener { scope.cancel() }
        loadSent()
        return dialog
    }

    private fun showLog(activity: Activity, log: String) {
        val sf = PanelScale.factor(activity)
        fun u(v: Float): Int = (v * sf).roundToInt()
        val dialog = Dialog(activity)
        // A single TextView with the whole report freezes the car's screen: one row per line, made as they are seen.
        val lines = log.lines()
        val list = android.widget.ListView(activity).apply {
            divider = null
            isFastScrollEnabled = true
            adapter = object : android.widget.BaseAdapter() {
                override fun getCount() = lines.size
                override fun getItem(position: Int) = lines[position]
                override fun getItemId(position: Int) = position.toLong()
                override fun getView(position: Int, old: View?, parent: ViewGroup?): View =
                    ((old as? TextView) ?: TextView(activity).apply {
                        typeface = Typeface.MONOSPACE
                        setTextColor(BODY)
                        setTextSize(TypedValue.COMPLEX_UNIT_PX, 13f * sf)
                    }).also { it.text = lines[position] }
            }
        }
        val col = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(24f), u(20f), u(24f), u(20f))
            addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (activity.resources.displayMetrics.heightPixels * 0.62f).roundToInt()))
            addView(TextView(activity).apply {
                setText(R.string.qup_close)
                gravity = Gravity.CENTER
                setTextColor(MAIN)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, 16.5f * sf)
                minHeight = u(54f)
                background = GradientDrawable().apply { setColor(BTN); cornerRadius = u(16f).toFloat() }
                setOnClickListener { dialog.dismiss() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = u(14f) })
        }
        open(activity, dialog, col, u(24f), u(2f), u(1200f))
    }

    private fun open(activity: Activity, dialog: Dialog, content: View, radius: Int, stroke: Int, maxWidth: Int) {
        content.background = GradientDrawable().apply {
            setColor(BG)
            cornerRadius = radius.toFloat()
            setStroke(stroke.coerceAtLeast(2), ACCENT)
        }
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(content)
        dialog.setCanceledOnTouchOutside(false)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
            val dm = activity.resources.displayMetrics
            setLayout((dm.widthPixels * if (dm.widthPixels > dm.heightPixels) 0.7f else 0.94f).roundToInt().coerceAtMost(maxWidth), WindowManager.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.76f)
        }
        dialog.show()
    }
}
