package com.headqlink.unit.guest

import android.content.Context

/**
 * What happened with the guest apps, for the computer: the guests and the log lines of Unit+ and of the
 * guests running inside it (an app only reads its own). Saved from «Mis apps» and sent with the car's log
 * that Companion asks for.
 */
object GuestLog {
    @JvmStatic
    fun build(ctx: Context, maxLogLines: Int = 6000, withoutUnitLines: Boolean = false): String = buildString {
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull()
        appendLine("Unit+ $version · Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
        appendLine("ABIs: ${android.os.Build.SUPPORTED_ABIS.joinToString()}")
        appendLine()
        for (guest in GuestStore.list(ctx)) {
            val info = GuestStore.packageInfo(ctx, guest, 0)
            val launcher = runCatching { GuestStore.manifest(ctx, guest)?.launcher() }.getOrNull()
            appendLine("App ${guest.pkg} ${info?.versionName ?: "(no se lee)"} · nativo ${guest.abiState} · " +
                "piezas ${guest.splits.size} · " +
                "Google ${GuestStore.wantsGoogleServices(ctx, guest)} · pantalla $launcher")
        }
        appendLine()
        // The one that travels with Companion stays short; the one for the USB stick takes it all.
        appendLine(GuestDiary.build(ctx, if (withoutUnitLines) (300_000 / GuestStore.list(ctx).size.coerceAtLeast(1)).coerceIn(4_000, 40_000) else 300_000))
        appendLine("Lo último del registro del coche:")
        // An app only sees its own lines: Unit+ and the guests running inside it.
        val log = runCatching {
            val args = mutableListOf("logcat", "-d", "-v", "threadtime", "-b", "main", "-b", "system", "-b", "crash", "-t", maxLogLines.toString())
            // Unit+'s own lines already travel in the car's diagnostic report.
            if (withoutUnitLines) args += listOf("OPENHU:S", "*:V")
            val process = ProcessBuilder(args).redirectErrorStream(true).start()
            process.inputStream.bufferedReader().useLines { lines -> lines.mapNotNull(GuestDiary::keepable).joinToString("\n") }.also { process.waitFor() }
        }.getOrElse { "logcat no disponible: ${it.message}" }
        append(log)
    }
}
