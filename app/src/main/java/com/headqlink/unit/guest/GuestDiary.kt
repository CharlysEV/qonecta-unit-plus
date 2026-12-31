package com.headqlink.unit.guest

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * What became of each guest the driver tried, kept app by app: the car's own log is short and shared, and after a
 * dozen apps nothing is left of the first. Also the driver's word ("goes well" / "does not").
 */
object GuestDiary {
    private const val KEEP = 300_000L
    private const val LINES = 1500
    /** Opened and not yet written down: package to when. */
    private val pending = HashMap<String, Long>()

    private fun dir(ctx: Context) = File(ctx.filesDir, "guest-diary").apply { mkdirs() }
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("guest_diary", Context.MODE_PRIVATE)
    private fun clock(t: Long) = SimpleDateFormat("dd/MM HH:mm:ss", Locale.ROOT).format(Date(t))

    fun opened(ctx: Context, pkg: String) {
        synchronized(pending) { pending.getOrPut(pkg) { System.currentTimeMillis() } }
        prefs(ctx).edit().putLong("opened:$pkg", System.currentTimeMillis()).apply()
    }

    fun everOpened(ctx: Context, pkg: String) = prefs(ctx).contains("opened:$pkg")

    /** The driver's word: true goes well, false does not, null not said. */
    fun word(ctx: Context, pkg: String): Boolean? = prefs(ctx).run { if (contains("word:$pkg")) getBoolean("word:$pkg", false) else null }

    fun say(ctx: Context, pkg: String, good: Boolean) = prefs(ctx).edit().putBoolean("word:$pkg", good).apply()

    fun forget(ctx: Context, pkg: String) {
        prefs(ctx).edit().remove("word:$pkg").remove("opened:$pkg").apply()
        File(dir(ctx), "$pkg.txt").delete()
    }

    /** Back in Unit+: writes down what the guests opened since the last time left in the log, apart from the screen's thread. */
    fun collect(ctx: Context) {
        val app = ctx.applicationContext
        if (synchronized(pending) { pending.isNotEmpty() }) thread(name = "guest-diary") { collectNow(app) }
    }

    @Synchronized
    fun collectNow(ctx: Context) {
        val now = synchronized(pending) { HashMap(pending).also { pending.clear() } }
        for ((pkg, since) in now) runCatching {
            // Still going in the background: its next lines, and how it ends, at the next visit.
            val next = System.currentTimeMillis()
            if (note(ctx, pkg, since)) synchronized(pending) { pending.getOrPut(pkg) { next } }
        }.onFailure { Log.w(GuestStore.TAG, "guest diary $pkg: $it") }
    }

    /** True when the guest is still alive. */
    private fun note(ctx: Context, pkg: String, since: Long): Boolean {
        val slot = GuestSlots.place(ctx, pkg)
        val names = slot?.let { (it.children + it.process).map { n -> ctx.packageName + n } }.orEmpty()
        val alive = GuestSlots.processes(ctx).filter { it.processName in names }
        val ends = exits(ctx, names, since)
        val pids = (alive.map { it.pid } + ends.map { it.pid }).toSet()
        val from = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT).format(Date(since))
        val process = ProcessBuilder("logcat", "-d", "-v", "threadtime", "-b", "main", "-b", "system", "-b", "crash", "-T", from).redirectErrorStream(true).start()
        val tail = ArrayDeque<String>()
        process.inputStream.bufferedReader().useLines { lines ->
            for (line in lines) {
                // Its own lines, and what Unit+ itself noted about the guests.
                if (pids.isNotEmpty() && pidOf(line) !in pids && GuestStore.TAG !in line) continue
                tail.addLast(keepable(line) ?: continue)
                if (tail.size > LINES) tail.removeFirst()
            }
        }
        process.waitFor()
        val text = buildString {
            appendLine("===== $pkg · abierta ${clock(since)} · sitio ${slot?.index} · sigue viva: ${alive.isNotEmpty()}")
            ends.forEach { appendLine("  fin ${it.processName.substringAfterLast(':')} ${clock(it.timestamp)}: ${reason(it)}") }
            tail.forEach(::appendLine)
        }
        val file = File(dir(ctx), "$pkg.txt")
        val before = if (file.isFile) file.readText().takeLast(KEEP.toInt() / 2) else ""
        file.writeText((before + text).takeLast(KEEP.toInt()))
        return alive.isNotEmpty()
    }

    private val OURS = Regex(" [VDIWEF] (${GuestStore.TAG}|AndroidRuntime|DEBUG|libc|linker) *:")
    private val PRIVATE = Regex("(?i)[a-z]+://\\S+|[\\w.+-]+@[\\w-]+\\.[\\w.-]+|-?\\d{1,3}\\.\\d{4,}|content:\\S+")

    /**
     * Pure: what of [line] may be kept, or null. What an app writes in the log is the driver's business (searches, names,
     * places): only how it failed and Unit+'s own notes stay, without addresses, e-mails or coordinates.
     */
    fun keepable(line: String): String? {
        if (com.andrerinas.openheadunit.BuildConfig.CAR_LAB) return line
        if (!OURS.containsMatchIn(line)) return null
        // An exception's message may quote what the app had at hand; its class and where it happened are enough.
        val said = line.substringAfter(" E AndroidRuntime:", "").trim()
        val short = if (said.isEmpty() || said.startsWith("at ") || said.startsWith("Process:") || said.startsWith("FATAL")) line
        else line.replace(Regex("((?:Caused by: )?[\\w.$]+(?:Exception|Error)): .*"), "$1")
        return com.andrerinas.openheadunit.utils.DiagnosticReportRedactor.redact(short.replace(PRIVATE, "[…]"), "", "")
    }

    /** Pure: the process a `logcat -v threadtime` line is from. */
    fun pidOf(line: String): Int? = line.trimStart().split(' ').filter { it.isNotEmpty() }.getOrNull(2)?.toIntOrNull()

    /** How the guests' processes ended, in the system's own words: the only trace a crash in native code leaves us. */
    private fun exits(ctx: Context, names: List<String>, since: Long): List<ApplicationExitInfo> {
        if (Build.VERSION.SDK_INT < 30) return emptyList()
        return runCatching {
            ctx.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(ctx.packageName, 0, 60)
                .filter { it.timestamp >= since && it.processName in names }.sortedBy { it.timestamp }
        }.getOrDefault(emptyList())
    }

    private fun reason(e: ApplicationExitInfo): String {
        val why = when (e.reason) {
            ApplicationExitInfo.REASON_CRASH -> "se cayó (Java)"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "se cayó (nativo)"
            ApplicationExitInfo.REASON_ANR -> "no respondía"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "falta de memoria"
            ApplicationExitInfo.REASON_SIGNALED -> "señal"
            ApplicationExitInfo.REASON_EXIT_SELF -> "salió sola"
            ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED -> "la cerró el sistema a petición"
            else -> "motivo ${e.reason}"
        }
        return "$why · estado ${e.status} · memoria ${e.pss / 1024} MB${e.description?.let { " · $it" }.orEmpty()}"
    }

    /** For the log the driver brings on the USB stick. */
    fun build(ctx: Context, perApp: Int): String {
        collectNow(ctx)
        val files = dir(ctx).listFiles()?.filter { it.name.endsWith(".txt") }?.sortedBy { it.name }.orEmpty()
        return buildString {
            appendLine("Lo que ha dicho el conductor:")
            for (guest in GuestStore.list(ctx)) if (everOpened(ctx, guest.pkg))
                appendLine("  ${when (word(ctx, guest.pkg)) { true -> "BIEN"; false -> "MAL "; null -> "  ? " }} ${guest.pkg}")
            appendLine()
            files.forEach { appendLine(it.readText().takeLast(perApp)) }
        }
    }
}
