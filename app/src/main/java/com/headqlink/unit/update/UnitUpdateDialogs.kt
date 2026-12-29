package com.headqlink.unit.update

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.format.Formatter
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.andrerinas.openheadunit.BuildConfig
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.QrCodeGenerator
import com.headqlink.unit.extended.PanelScale
import com.headqlink.unit.files.CarFiles
import com.headqlink.unit.files.CarReturnPillOverlay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Car dialogs for [UnitUpdateClient]: link the car to a qonecta.app account (big code + QR) and check, download
 * and verify a Unit update. Same look and [PanelScale] sizing as the other car dialogs (2.5K screen).
 */
object UnitUpdateDialogs {

    private const val BG_TOP = 0xFF122234.toInt()
    private const val BG_BOTTOM = 0xFF0A121C.toInt()
    private const val BTN_SEC_BG = 0xFF1A2838.toInt()
    private const val BTN_SEC_STROKE = 0xFF34506E.toInt()
    private const val ACCENT = 0xFF00E5C7.toInt()
    private const val ON_ACCENT = 0xFF031A16.toInt()
    private const val TEXT_MAIN = 0xFFF2F7FC.toInt()
    private const val TEXT_BODY = 0xFFC5D5E4.toInt()
    private const val TEXT_DIM = 0xFF8FA6BC.toInt()

    /** A dialog whose texts and buttons change while a job runs; the job stops when the dialog closes. */
    private class Shell(val ctx: Context, wide: Boolean) {
        val sf = PanelScale.factor(ctx)
        fun u(v: Float): Int = (v * sf).roundToInt()

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val closed = AtomicBoolean(false)
        val dialog = Dialog(ctx)
        var onClosed: (() -> Unit)? = null

        private fun text(sizePx: Float, color: Int, bold: Boolean = false) = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx * sf)
            setTextColor(color)
            setLineSpacing(0f, 1.25f)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }

        val title = text(22.5f, TEXT_MAIN, bold = true)
        val body = text(16.5f, TEXT_BODY).apply { setPadding(0, u(12f), 0, 0) }
        val qr = ImageView(ctx).apply { setBackgroundColor(Color.WHITE); setPadding(u(10f), u(10f), u(10f), u(10f)) }
        val code = text(46f, ACCENT, bold = true).apply {
            typeface = Typeface.create("monospace", Typeface.BOLD)
            letterSpacing = 0.12f
        }
        val address = text(18f, TEXT_MAIN, bold = true)
        val linkRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(0, u(18f), 0, u(4f))
        }
        val status = text(16.5f, TEXT_MAIN).apply { setPadding(0, u(16f), 0, 0) }
        val progress = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
            progressTintList = android.content.res.ColorStateList.valueOf(ACCENT)
        }
        val secondary = button(primary = false)
        val primary = button(primary = true)
        /** Sits apart, on the left: something else to do from here. */
        val extra = button(primary = false)

        private fun button(primary: Boolean) = TextView(ctx).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 16.5f * sf)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(if (primary) ON_ACCENT else TEXT_MAIN)
            background = GradientDrawable().apply {
                cornerRadius = u(16f).toFloat()
                if (primary) {
                    setColor(ACCENT)
                } else {
                    setColor(BTN_SEC_BG)
                    setStroke(u(1.5f).coerceAtLeast(2), BTN_SEC_STROKE)
                }
            }
            minHeight = u(54f)
            setPadding(u(24f), u(12f), u(24f), u(12f))
            isClickable = true
            isFocusable = true
            visibility = View.GONE
        }

        init {
            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(BG_TOP, BG_BOTTOM)).apply {
                    cornerRadius = u(24f).toFloat()
                    setStroke(u(2f).coerceAtLeast(2), ACCENT)
                }
                setPadding(u(28f), u(26f), u(28f), u(24f))
            }
            root.addView(title)
            root.addView(body)

            linkRow.addView(qr, LinearLayout.LayoutParams(u(200f), u(200f)).apply { marginEnd = u(28f) })
            val codeCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            codeCol.addView(address)
            codeCol.addView(code, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = u(10f) })
            linkRow.addView(codeCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            root.addView(linkRow)

            root.addView(status)
            root.addView(progress, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, u(14f),
            ).apply { topMargin = u(12f) })

            val buttons = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setPadding(0, u(22f), 0, 0)
            }
            buttons.addView(extra)
            buttons.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
            buttons.addView(secondary, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = u(12f) })
            buttons.addView(primary)
            root.addView(buttons)

            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
            dialog.setContentView(root)
            dialog.setCancelable(true)
            dialog.setCanceledOnTouchOutside(false)
            dialog.setOnDismissListener {
                closed.set(true)
                scope.cancel()
                onClosed?.invoke()
            }
            dialog.window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                val dm = ctx.resources.displayMetrics
                val share = if (dm.widthPixels > dm.heightPixels) (if (wide) 0.66f else 0.6f) else 0.92f
                setLayout((dm.widthPixels * share).roundToInt().coerceAtMost(u(if (wide) 880f else 780f)), WindowManager.LayoutParams.WRAP_CONTENT)
                setDimAmount(0.76f)
            }
        }

        fun setPrimary(label: String?, action: (() -> Unit)?) = setButton(primary, label, action)
        fun setSecondary(label: String?, action: (() -> Unit)?) = setButton(secondary, label, action)
        fun setExtra(label: String?, action: (() -> Unit)?) = setButton(extra, label, action)

        private fun setButton(b: TextView, label: String?, action: (() -> Unit)?) {
            b.text = label.orEmpty()
            b.visibility = if (label.isNullOrBlank()) View.GONE else View.VISIBLE
            b.setOnClickListener { action?.invoke() }
        }

        fun close() = dialog.dismiss()

        fun show(): Dialog {
            dialog.show()
            return dialog
        }
    }

    private fun Context.s(id: Int, vararg args: Any): String = getString(id, *args)

    // ---------------------------------------------------------------- link

    /**
     * Shows a short code and a QR; when the user approves it on qonecta.app the car is linked.
     * [onCheckNow] adds a "check for updates" button once linked; [onClosed] runs when the dialog closes.
     */
    fun showLink(ctx: Context, onCheckNow: (() -> Unit)? = null, onClosed: (() -> Unit)? = null): Dialog {
        val sh = Shell(ctx, wide = true)
        sh.onClosed = onClosed
        sh.title.text = ctx.s(R.string.qup_link_title)
        sh.body.text = ctx.s(R.string.qup_link_intro)
        sh.setSecondary(ctx.s(R.string.qup_close)) { sh.close() }

        fun begin() {
            sh.scope.launch {
                sh.linkRow.visibility = View.GONE
                sh.body.visibility = View.VISIBLE
                sh.status.text = ctx.s(R.string.qup_link_preparing)
                sh.setPrimary(null, null)
                val start = withContext(Dispatchers.IO) { UnitUpdateClient.startLink() }.getOrElse { e ->
                    sh.status.text = if (e.message == "rate_limited") {
                        ctx.s(R.string.qup_rate_limited)
                    } else {
                        ctx.s(R.string.qup_no_internet, e.message ?: e.javaClass.simpleName)
                    }
                    sh.setPrimary(ctx.s(R.string.qup_retry)) { begin() }
                    return@launch
                }
                sh.code.text = start.userCode
                sh.address.text = start.verificationUri.removePrefix("https://")
                sh.qr.setImageBitmap(withContext(Dispatchers.Default) {
                    QrCodeGenerator.generateQrCode(start.verificationUriComplete, sh.u(360f))
                })
                sh.linkRow.visibility = View.VISIBLE

                val deadline = SystemClock.elapsedRealtime() + start.expiresInSec * 1000L
                var interval = start.intervalSec
                var offline = false
                while (isActive) {
                    repeat(interval) {
                        val left = ((deadline - SystemClock.elapsedRealtime()) / 1000L).coerceAtLeast(0L)
                        sh.status.text = if (offline) {
                            ctx.s(R.string.qup_offline_retrying)
                        } else {
                            ctx.s(R.string.qup_link_waiting, "%d:%02d".format(left / 60, left % 60))
                        }
                        delay(1000)
                    }
                    if (SystemClock.elapsedRealtime() >= deadline) {
                        endWith(sh, ctx.s(R.string.qup_link_expired)) { begin() }
                        return@launch
                    }
                    when (val r = withContext(Dispatchers.IO) { UnitUpdateClient.poll(ctx, start.deviceCode) }) {
                        UnitUpdateClient.Poll.Pending -> offline = false
                        is UnitUpdateClient.Poll.SlowDown -> {
                            offline = false
                            interval = r.intervalSec.coerceIn(5, 30)
                        }
                        UnitUpdateClient.Poll.Denied -> {
                            endWith(sh, ctx.s(R.string.qup_link_denied)) { begin() }
                            return@launch
                        }
                        UnitUpdateClient.Poll.Expired -> {
                            endWith(sh, ctx.s(R.string.qup_link_expired)) { begin() }
                            return@launch
                        }
                        is UnitUpdateClient.Poll.Approved -> {
                            sh.linkRow.visibility = View.GONE
                            sh.body.visibility = View.GONE
                            sh.title.text = ctx.s(R.string.qup_linked_title)
                            sh.status.text = ctx.s(R.string.qup_linked, r.account.ifBlank { "qonecta.app" })
                            sh.setSecondary(ctx.s(R.string.qup_close)) { sh.close() }
                            if (onCheckNow != null) {
                                sh.setPrimary(ctx.s(R.string.qup_check_now)) {
                                    sh.close()
                                    onCheckNow()
                                }
                            } else {
                                sh.setPrimary(null, null)
                            }
                            return@launch
                        }
                        is UnitUpdateClient.Poll.Failed -> offline = true
                    }
                }
            }
        }

        begin()
        return sh.show()
    }

    private fun endWith(sh: Shell, message: String, again: () -> Unit) {
        sh.linkRow.visibility = View.GONE
        sh.status.text = message
        sh.setPrimary(sh.ctx.s(R.string.qup_new_code)) { again() }
    }

    // ---------------------------------------------------------------- update

    /**
     * Checks qonecta.app for a newer Unit and offers to download it. Asks to link the car first if needed.
     * Once linked, the form to send us a bug or an idea opens from here too.
     * [onClosed] runs when the dialog closes (to refresh whatever shows the update state).
     */
    fun showUpdate(activity: Activity, onClosed: (() -> Unit)? = null): Dialog {
        if (!UnitUpdateClient.isLinked(activity)) {
            return showLink(activity, onCheckNow = { if (!activity.isFinishing) showUpdate(activity, onClosed) }, onClosed = onClosed)
        }
        val sh = Shell(activity, wide = false)
        sh.onClosed = onClosed
        sh.title.text = activity.s(R.string.qup_title)
        sh.setSecondary(activity.s(R.string.qup_close)) { sh.close() }

        fun relink() {
            sh.status.text = activity.s(R.string.qup_relink)
            sh.setPrimary(activity.s(R.string.qup_link_btn)) {
                sh.close()
                showLink(activity, onCheckNow = { if (!activity.isFinishing) showUpdate(activity, onClosed) }, onClosed = onClosed)
            }
        }

        val sendLabel = "📨 " + activity.s(R.string.qus_title)
        val openSend = {
            sh.close()
            if (!activity.isFinishing) SendDialog.show(activity)
            Unit
        }

        lateinit var runCheck: () -> Unit

        fun runDownload(rel: UnitUpdateClient.Release) {
            sh.scope.launch {
                sh.setPrimary(null, null)
                sh.setExtra(null, null)
                sh.setSecondary(activity.s(R.string.qup_cancel)) { sh.close() }
                sh.progress.progress = 0
                sh.progress.visibility = View.VISIBLE
                sh.status.text = activity.s(R.string.qup_downloading, 0)
                val result = withContext(Dispatchers.IO) {
                    UnitUpdateClient.download(activity, rel, cancelled = { sh.closed.get() }) { pct ->
                        sh.progress.post {
                            sh.progress.progress = pct
                            sh.status.text = if (pct >= 100) {
                                activity.s(R.string.qt_ota_verifying)
                            } else {
                                activity.s(R.string.qup_downloading, pct)
                            }
                        }
                    }
                }
                sh.progress.visibility = View.GONE
                sh.setSecondary(activity.s(R.string.qup_close)) { sh.close() }
                when (result) {
                    is UnitUpdateClient.Download.Saved -> {
                        sh.title.text = activity.s(R.string.qup_ready_title)
                        sh.status.text = activity.s(R.string.qup_saved, result.where)
                        sh.setPrimary(activity.s(R.string.qup_open_folder)) {
                            sh.close()
                            openUpdatesFolder(activity)
                        }
                    }
                    UnitUpdateClient.Download.ShaMismatch -> {
                        sh.status.text = activity.s(R.string.qt_ota_sha_mismatch)
                        sh.setPrimary(activity.s(R.string.qup_retry)) { runDownload(rel) }
                    }
                    UnitUpdateClient.Download.Relink -> relink()
                    UnitUpdateClient.Download.NeedsWifi -> {
                        val mb = ((rel.sizeBytes + 999_999L) / 1_000_000L).coerceAtLeast(1L)
                        sh.status.text = activity.s(R.string.qup_need_wifi, mb)
                        sh.setPrimary(activity.s(R.string.qup_retry)) { runDownload(rel) }
                    }
                    is UnitUpdateClient.Download.Failed -> {
                        sh.status.text = activity.s(R.string.qup_download_failed, result.detail)
                        sh.setPrimary(activity.s(R.string.qup_retry)) { runDownload(rel) }
                    }
                }
            }
        }

        runCheck = {
            sh.scope.launch {
                sh.body.text = activity.s(
                    R.string.qup_current,
                    BuildConfig.VERSION_NAME,
                    UnitUpdateClient.account(activity).ifBlank { "qonecta.app" },
                )
                sh.status.text = activity.s(R.string.qup_checking)
                sh.setPrimary(null, null)
                when (val r = withContext(Dispatchers.IO) { UnitUpdateClient.check(activity) }) {
                    UnitUpdateClient.Check.NotLinked, UnitUpdateClient.Check.Relink -> relink()
                    UnitUpdateClient.Check.NoRelease -> {
                        sh.status.text = activity.s(R.string.qup_none)
                        sh.setPrimary(sendLabel, openSend)
                    }
                    is UnitUpdateClient.Check.UpToDate -> {
                        sh.status.text = activity.s(R.string.qup_up_to_date)
                        sh.setPrimary(sendLabel, openSend)
                    }
                    is UnitUpdateClient.Check.Failed -> {
                        sh.status.text = activity.s(R.string.qup_no_internet, r.detail)
                        sh.setPrimary(activity.s(R.string.qup_retry)) { runCheck() }
                    }
                    is UnitUpdateClient.Check.Available -> {
                        val rel = r.release
                        sh.title.text = activity.s(R.string.qup_new_title, rel.version)
                        sh.body.text = listOf(rel.title, plainChangelog(rel.changelog))
                            .filter { it.isNotBlank() }
                            .joinToString("\n\n")
                            .ifBlank { activity.s(R.string.qup_current, BuildConfig.VERSION_NAME, rel.account) }
                        sh.body.maxLines = 14
                        sh.body.ellipsize = android.text.TextUtils.TruncateAt.END
                        sh.status.text = activity.s(R.string.qup_size, Formatter.formatShortFileSize(activity, rel.sizeBytes))
                        sh.setSecondary(activity.s(R.string.qup_later)) { sh.close() }
                        sh.setPrimary(activity.s(R.string.qup_download)) { runDownload(rel) }
                        sh.setExtra(sendLabel, openSend)
                    }
                }
            }
        }

        runCheck()
        return sh.show()
    }

    private fun openUpdatesFolder(activity: Activity) {
        CarReturnPillOverlay.showIfPermitted(activity, activity.javaClass)
        if (CarFiles.openUpdatesFolder(activity) == CarFiles.OpenResult.UNAVAILABLE) {
            CarReturnPillOverlay.dismiss()
            Toast.makeText(activity, activity.s(R.string.qu_files_none), Toast.LENGTH_LONG).show()
        }
    }

    /** Markdown changelog → plain text for a small dialog. */
    internal fun plainChangelog(md: String, max: Int = 1200): String {
        val text = md.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n") { raw ->
                var l = raw.replace(Regex("^#{1,6}\\s*"), "")
                    .replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
                    .replace("**", "")
                    .replace("__", "")
                    .replace("`", "")
                if (l.startsWith("- ") || l.startsWith("* ")) l = "• " + l.drop(2)
                l
            }
        return if (text.length > max) text.take(max).trimEnd() + "…" else text
    }
}
