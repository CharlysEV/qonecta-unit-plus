package com.headqlink.unit.guest

import com.andrerinas.openheadunit.R
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import kotlin.concurrent.thread

/**
 * «Mis apps», adding and removing: the driver picks an APK from a USB stick, Unit+ keeps a copy and opens it inside Unit+
 * itself, without installing it in the car.
 */
class GuestLabActivity : Activity() {
    private lateinit var listCol: LinearLayout
    private lateinit var status: TextView
    private lateinit var google: TextView
    private var bringingGoogle = false

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun attachBaseContext(base: Context) = super.attachBaseContext(com.andrerinas.openheadunit.utils.LocaleHelper.wrapContext(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0B1217.toInt())
            isClickable = true // nothing under the frame gets its touches
            setPadding(dp(32), dp(24), dp(32), dp(24))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(button("←", 0xFF1B2730.toInt()) { finish() })
        header.addView(TextView(this).apply {
            text = "＋ " + qg(R.string.qg_add_remove)
            maxLines = 1
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFFEAF2F7.toInt())
            setPadding(dp(20), 0, dp(20), 0)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        google = button("Google", 0xFF1B2730.toInt()) { addGoogle() }
        header.addView(google)
        header.addView(View(this), LinearLayout.LayoutParams(dp(12), 1))
        header.addView(button("📋 " + qg(R.string.qg_log), 0xFF1B2730.toInt()) { saveLog() })
        header.addView(View(this), LinearLayout.LayoutParams(dp(12), 1))
        header.addView(button("🛍 " + qg(R.string.qg_shop), 0xFF1B2730.toInt()) { startActivity(Intent(this, GuestShopActivity::class.java)) })
        header.addView(View(this), LinearLayout.LayoutParams(dp(12), 1))
        header.addView(button("＋ " + qg(R.string.qg_add_apk), 0xFF1F8A5B.toInt()) { pickApk() })
        root.addView(header)
        status = TextView(this).apply {
            text = qg(R.string.qg_about)
            textSize = 15f
            setTextColor(0xFF9FB3C0.toInt())
            setPadding(0, dp(14), 0, dp(14))
        }
        root.addView(status)
        listCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(listCol) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        handleCommand(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleCommand(intent)
    }

    override fun onResume() {
        super.onResume()
        GuestDiary.collect(this)
        render()
    }

    /** For tests from a computer: import a file left in Unit+'s own folder and/or open a guest. */
    private fun handleCommand(intent: Intent?) {
        val name = intent?.getStringExtra("qu.import")
        val open = intent?.getStringExtra("qu.open")
        if (name != null) {
            val file = File(getExternalFilesDir(null), File(name).name)
            importFrom("«${file.name}»") { file.inputStream() }
        }
        val full = intent?.getStringExtra("qu.full")
        if (open != null) GuestStore.find(this, open)?.let { GuestDeskActivity.open(this, it.pkg, intent.getBooleanExtra("qu.beside", false)); finish() }
        if (full != null) GuestStore.find(this, full)?.let { GuestDeskActivity.openFull(this, it)?.let(::say); finish() }
    }

    /** Google's services for the apps that ask for them (YouTube, a Google account): microG, once for all of them. */
    private fun addGoogle() {
        if (bringingGoogle) return
        if (GuestGoogle.ready(this)) {
            GuestDeskActivity.open(this, GuestGoogle.SERVICES); finish()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(qg(R.string.qg_google_title))
            .setMessage(qg(R.string.qg_google_msg))
            .setNegativeButton(qg(R.string.qg_cancel), null)
            .setPositiveButton(qg(R.string.qg_download)) { _, _ ->
                bringingGoogle = true
                status.text = qg(R.string.qg_google_dl)
                thread(name = "guest-google") {
                    val result = runCatching { GuestGoogle.add(this) { p -> runOnUiThread { status.text = qg(R.string.qg_google_dl_pct, p) } } }
                    runOnUiThread {
                        bringingGoogle = false
                        result.onSuccess { say(qg(R.string.qg_google_ready_long)) }
                            .onFailure { Log.w(GuestStore.TAG, "google", it); say(qg(R.string.qg_google_fail, "${it.message}")) }
                        render()
                    }
                }
            }.show()
    }

    private fun pickApk() {
        fun pick(action: String) = Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        val open = pick(Intent.ACTION_OPEN_DOCUMENT)
        val get = pick(Intent.ACTION_GET_CONTENT)
        runCatching { startActivityForResult(open, REQ_PICK) }
            .recoverCatching { startActivityForResult(get, REQ_PICK) }
            .onFailure { say(qg(R.string.qg_no_files)) }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == REQ_LOG) {
            val text = pendingLog
            pendingLog = null
            if (resultCode != RESULT_OK || uri == null || text == null) return
            runCatching { com.andrerinas.openheadunit.utils.DiagnosticExportStore.write(contentResolver, uri, text) }
                .onSuccess { say(qg(R.string.qg_log_saved)) }
                .onFailure { say(qg(R.string.qg_log_fail, "${it.message}")) }
            return
        }
        if (requestCode != REQ_PICK || resultCode != RESULT_OK) return
        val clip = data?.clipData
        val picked = if (clip != null) (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri } else listOfNotNull(uri)
        if (picked.isNotEmpty()) importAll(picked)
    }

    /** Several files at once (press and hold the first in the file browser), one after the other. */
    private fun importAll(uris: List<android.net.Uri>) {
        if (importing) return say(qg(R.string.qg_wait_copy))
        importing = true
        status.text = qg(R.string.qg_copying)
        thread(name = "guest-import") {
            var added = 0
            val failed = ArrayList<String>()
            uris.forEachIndexed { i, uri ->
                val (name, size) = describe(uri)
                runOnUiThread { status.text = if (uris.size == 1) qg(R.string.qg_copying_one, name) else qg(R.string.qg_copying_many, i + 1, uris.size, name) }
                runCatching {
                    // The APK plus its native code unpacked, and the car keeps room for itself.
                    GuestStore.checkRoom(this, size, 3.0)
                    (contentResolver.openInputStream(uri) ?: error(qg(R.string.qg_no_read))).use { GuestStore.importApk(this, it) }
                }.onSuccess { added++ }.onFailure { Log.w(GuestStore.TAG, "import failed: $name", it); failed += "$name (${it.message})" }
                runOnUiThread { render() }
            }
            runOnUiThread {
                importing = false
                say(qg(R.string.qg_added_n, added) + " · " + freeText() +
                    if (failed.isEmpty()) "" else "\n" + qg(R.string.qg_failed_list, failed.joinToString("; ")))
            }
        }
    }

    private fun describe(uri: android.net.Uri): Pair<String, Long> = runCatching {
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) (c.getString(0) ?: qg(R.string.qg_the_file)) to (if (c.isNull(1)) 0L else c.getLong(1)) else null
        }
    }.getOrNull() ?: (qg(R.string.qg_the_file) to 0L)

    private fun freeText() = qg(R.string.qg_free_space, "%.1f".format(GuestStore.freeSpace(this) / 1e9))

    private var importing = false

    private fun importFrom(what: String, source: () -> java.io.InputStream) {
        status.text = qg(R.string.qg_copying_one, what)
        thread(name = "guest-import") {
            val result = runCatching { source().use { GuestStore.importApk(this, it) } }
            runOnUiThread {
                result.onSuccess { say(qg(R.string.qg_added_named, it.pkg)) }
                    .onFailure { Log.w(GuestStore.TAG, "import failed", it); say(qg(R.string.qg_add_fail, "${it.message}")) }
                render()
            }
        }
    }

    private var pendingLog: String? = null

    /** What happened with the guests, for the computer: the driver picks where (the USB stick) to save it. */
    private fun saveLog() {
        status.text = qg(R.string.qg_log_prep)
        thread(name = "guest-log") {
            val text = GuestLog.build(this)
            runOnUiThread {
                pendingLog = text
                val name = "qonecta-my-apps-${java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(java.util.Date())}.txt"
                val create = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("text/plain").putExtra(Intent.EXTRA_TITLE, name)
                runCatching { startActivityForResult(create, REQ_LOG) }.onFailure {
                    // No file explorer: into Descargas/QonectaUnit, where the diagnostic reports already go.
                    pendingLog = null
                    runCatching {
                        com.andrerinas.openheadunit.utils.DiagnosticExportStore.saveToDownloads(contentResolver, name, text)
                    }.onSuccess { say(qg(R.string.qg_log_saved_at, "QonectaUnit/$name")) }
                        .onFailure { e -> say(qg(R.string.qg_log_fail, "${e.message}")) }
                }
            }
        }
    }

    private fun say(text: String) {
        status.text = text
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }

    private fun render() {
        listCol.removeAllViews()
        val ready = GuestGoogle.ready(this)
        google.text = if (ready) "Google ✓" else "＋ Google"
        val guests = GuestStore.list(this).filterNot { GuestGoogle.isPiece(it.pkg) }
        if (guests.isEmpty()) {
            listCol.addView(TextView(this).apply {
                text = qg(R.string.qg_empty_list) + " " + freeText()
                textSize = 18f
                setTextColor(0xFFEAF2F7.toInt())
                setPadding(0, dp(40), 0, 0)
            })
            return
        }
        for (guest in guests) listCol.addView(card(guest))
    }

    private fun card(guest: GuestStore.Guest): View {
        val info = GuestStore.packageInfo(this, guest, 0)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(0xFF14202A.toInt()); cornerRadius = dp(18).toFloat() }
            setPadding(dp(20), dp(16), dp(20), dp(16))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(12) }
        }
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(ImageView(this).apply { info?.let { setImageDrawable(GuestStore.icon(this@GuestLabActivity, it)) } },
            LinearLayout.LayoutParams(dp(64), dp(64)))
        val notes = buildList {
            add(guest.pkg)
            info?.versionName?.let { add(qg(R.string.qg_version, it)) }
            add("${guest.apk.length() / (1024 * 1024)} MB")
            if (guest.splits.isNotEmpty()) add(qg(R.string.qg_pieces, guest.splits.size))
            if (GuestSlots.alive(this@GuestLabActivity, guest.pkg) != null) add(qg(R.string.qg_is_open))
            if (guest.abiState == "missing") add(qg(R.string.qg_wrong_abi))
            if (GuestStore.wantsGoogleServices(this@GuestLabActivity, guest))
                add(if (GuestGoogle.ready(this@GuestLabActivity)) qg(R.string.qg_with_google) else qg(R.string.qg_may_google))
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, dp(18), 0) }
        texts.addView(TextView(this).apply {
            text = info?.let { GuestStore.label(this@GuestLabActivity, it) } ?: guest.pkg
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFFEAF2F7.toInt())
        })
        texts.addView(TextView(this).apply {
            text = notes.joinToString(" · ")
            textSize = 14f
            setTextColor(0xFF9FB3C0.toInt())
        })
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(row)
        // On a narrow screen the buttons go on a line of their own: next to the name they left it no room.
        val wide = resources.configuration.screenWidthDp >= 900
        val buttons = LinearLayout(this).apply { gravity = Gravity.END; if (!wide) setPadding(0, dp(12), 0, 0) }
        // Tried in the car: the driver's word goes with the log that comes back to the computer.
        if (GuestDiary.everOpened(this, guest.pkg)) for ((good, face) in listOf(true to "👍", false to "👎")) {
            val said = GuestDiary.word(this, guest.pkg) == good
            buttons.addView(button(face, if (!said) 0xFF1B2730.toInt() else if (good) 0xFF1F8A5B.toInt() else 0xFF9A3B3B.toInt()) {
                GuestDiary.say(this, guest.pkg, good)
                render()
            }.apply { contentDescription = if (good) qg(R.string.qg_goes_well) else qg(R.string.qg_goes_bad) })
            buttons.addView(View(this), LinearLayout.LayoutParams(dp(12), 1))
        }
        if (GuestSlots.alive(this, guest.pkg) != null) {
            buttons.addView(button(qg(R.string.qg_close), 0xFF3A2328.toInt()) { GuestDiary.collectNow(this); GuestSlots.stop(this, guest.pkg); render() })
        } else buttons.addView(button(qg(R.string.qg_remove), 0xFF3A2328.toInt()) { confirmRemove(guest) })
        buttons.addView(View(this), LinearLayout.LayoutParams(dp(12), 1))
        buttons.addView(button(qg(R.string.qg_open), 0xFF1F6FB5.toInt()) { GuestDeskActivity.open(this, guest.pkg); finish() })
        buttons.addView(View(this), LinearLayout.LayoutParams(dp(12), 1))
        buttons.addView(button(qg(R.string.qg_full), 0xFF2F5D8A.toInt()) { GuestDeskActivity.openFull(this, guest)?.let(::say) })
        if (wide) row.addView(buttons) else card.addView(buttons)
        return card
    }

    private fun confirmRemove(guest: GuestStore.Guest) {
        AlertDialog.Builder(this)
            .setTitle(qg(R.string.qg_remove_q, GuestFaces.known(guest)?.label ?: guest.pkg))
            .setMessage(qg(R.string.qg_remove_msg))
            .setNegativeButton(qg(R.string.qg_cancel), null)
            .setPositiveButton(qg(R.string.qg_remove)) { _, _ -> GuestStore.remove(this, guest.pkg); render() }
            .show()
    }

    private fun button(label: String, color: Int, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 17f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        maxLines = 1
        setTextColor(0xFFFFFFFF.toInt())
        background = GradientDrawable().apply { setColor(color); cornerRadius = dp(14).toFloat() }
        setPadding(dp(22), dp(14), dp(22), dp(14))
        minimumHeight = dp(56)
        setOnClickListener { onClick() }
    }

    private companion object {
        const val REQ_PICK = 4107
        const val REQ_LOG = 4108
    }
}
