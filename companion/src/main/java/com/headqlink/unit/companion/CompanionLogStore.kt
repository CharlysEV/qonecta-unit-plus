package com.headqlink.unit.companion

import android.content.Context
import org.json.JSONArray
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Almacenamiento persistente y ligero de los registros sincronizados desde Qonecta Unit
 * (logs del coche + historial diario de telemetría/viajes) en el móvil.
 *
 * Guarda siempre en el almacenamiento propio de Companion (`cacheDir/unit_logs` y
 * `getExternalFilesDir("logs")`) con rotación automática (máx. 12 snapshots y 7 días de sesión)
 * para poder consultarlos y compartirlos incluso lejos del coche.
 */
object CompanionLogStore {

    private const val MAX_UNIT_SNAPSHOTS = 12
    private const val MAX_SESSION_DAYS = 7
    private const val MAX_SESSION_FILE_BYTES = 256 * 1024L

    fun externalLogsDir(context: Context): File {
        val ext = context.applicationContext.getExternalFilesDir("logs")
        val dir = ext ?: File(context.applicationContext.cacheDir, "unit_logs")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun cacheLogsDir(context: Context): File =
        File(context.applicationContext.cacheDir, "unit_logs").apply { mkdirs() }

    /**
     * Guarda una instantánea de logs recibida de Qonecta Unit tanto en caché interna como en
     * `Android/data/com.headqlink.unit.companion/files/logs/` (con rotación).
     */
    fun saveUnitLogSnapshot(context: Context, fileName: String, logText: String): File {
        // Solo un nombre plano dentro de la carpeta de registros: sin separadores, sin «.»/«..» al principio.
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .trimStart('.')
            .take(120)
            .ifBlank { "qonecta-unit-logs.txt" }
        val cacheDir = cacheLogsDir(context)
        val cacheFile = File(cacheDir, safeName)
        runCatching {
            cacheFile.writeText(logText, Charsets.UTF_8)
            File(cacheDir, "latest_unit_logs.txt").writeText(logText, Charsets.UTF_8)
        }

        runCatching {
            val extDir = externalLogsDir(context)
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            File(extDir, "latest_unit_logs.txt").writeText(logText, Charsets.UTF_8)
            File(extDir, "unit-log-$stamp.txt").writeText(logText, Charsets.UTF_8)
            prunePrefix(extDir, "unit-log-", MAX_UNIT_SNAPSHOTS)
        }
        return cacheFile
    }

    /** Devuelve el último archivo de log del coche guardado localmente (offline), o null si no existe. */
    fun loadLastSavedUnitLog(context: Context): File? {
        val candidates = listOf(
            File(cacheLogsDir(context), "latest_unit_logs.txt"),
            File(externalLogsDir(context), "latest_unit_logs.txt"),
        ).filter { it.isFile && it.length() > 0L }
        return candidates.maxByOrNull { it.lastModified() }
    }

    /** Añade una línea compacta con marca de tiempo al registro diario de sesiones/viajes del móvil. */
    fun appendSessionEvent(context: Context, event: String) {
        runCatching {
            val extDir = externalLogsDir(context)
            val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
            val file = File(extDir, "session-$day.txt")
            if (file.exists() && file.length() > MAX_SESSION_FILE_BYTES) return
            val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            file.appendText("[$ts] $event\n", Charsets.UTF_8)
            prunePrefix(extDir, "session-", MAX_SESSION_DAYS)
        }
    }

    /** Devuelve el texto del registro diario de sesiones de hoy (si existe). */
    fun readTodaySessionLog(context: Context): String = runCatching {
        val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        val file = File(externalLogsDir(context), "session-$day.txt")
        if (file.isFile && file.length() > 0L) file.readText(Charsets.UTF_8) else ""
    }.getOrDefault("")

    /**
     * Genera un resumen legible y redactado (sin credenciales ni VIN) de los viajes sincronizados
     * desde Qonecta Unit y lo refleja en `files/logs/synced-trips-latest.txt`.
     */
    fun buildSyncedTripsSummary(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences("companion_vehicle_state", Context.MODE_PRIVATE)
        val raw = prefs.getString("synced_unit_trips_json", null)
        val lastTelemetryTs = prefs.getLong("last_unit_telemetry_ts", 0L)
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val sb = StringBuilder()
        sb.appendLine("=== Qonecta Companion · Synced Trips Summary ===")
        sb.appendLine(
            "Last live telemetry sync: " +
                if (lastTelemetryTs > 0L) df.format(Date(lastTelemetryTs)) else "never"
        )
        if (raw.isNullOrBlank()) {
            sb.appendLine("(no synced trips saved yet)")
            return sb.toString()
        }
        runCatching {
            val arr = JSONArray(raw)
            sb.appendLine("Saved trips count: ${arr.length()}")
            for (i in 0 until arr.length()) {
                val tr = arr.optJSONObject(i) ?: continue
                val startMs = tr.optLong("startTimeMs", 0L)
                val dist = tr.optDouble("distanceKm", 0.0)
                val durSec = tr.optLong("durationSec", tr.optLong("durationMin", 0L) * 60L)
                val avgKwh100 = tr.optDouble("avgKwh100", 0.0)
                val energy = tr.optDouble("energyKwh", 0.0)
                val recov = tr.optDouble("recoveredKwh", 0.0)
                val avgSpd = tr.optDouble("avgSpeedKmh", 0.0)
                val maxSpd = tr.optDouble("maxSpeedKmh", 0.0)
                val startSoc = tr.optDouble("startSoc", Double.NaN)
                val endSoc = tr.optDouble("endSoc", Double.NaN)
                val hidden = tr.optBoolean("hidden", false)
                val whenStr = if (startMs > 0L) df.format(Date(startMs)) else "?"
                val socStr = if (!startSoc.isNaN() && !endSoc.isNaN()) {
                    "SoC ${startSoc.toInt()}%->${endSoc.toInt()}%"
                } else "SoC -"
                val durMin = (durSec / 60L).coerceAtLeast(1L)
                sb.appendLine(
                    String.format(
                        Locale.US,
                        " #%02d %s | %.2f km | %d min | %.1f kWh/100 (%.2f kWh, rec +%.2f) | avg %.0f / max %.0f km/h | %s%s",
                        i + 1,
                        whenStr,
                        dist,
                        durMin,
                        avgKwh100,
                        energy,
                        recov,
                        avgSpd,
                        maxSpd,
                        socStr,
                        if (hidden) " [hidden]" else "",
                    )
                )
            }
        }.onFailure { err ->
            sb.appendLine("(error parsing trips: ${err.message})")
        }
        return sb.toString()
    }

    /** Espeja los viajes sincronizados actuales y el último log de caché (si existe) a `files/logs/`. */
    fun syncExistingToExternal(context: Context) {
        runCatching {
            val extDir = externalLogsDir(context)
            File(extDir, "synced-trips-latest.txt").writeText(buildSyncedTripsSummary(context), Charsets.UTF_8)
            val cacheLatest = File(cacheLogsDir(context), "latest_unit_logs.txt")
            val extLatest = File(extDir, "latest_unit_logs.txt")
            if (cacheLatest.isFile && cacheLatest.length() > 0L &&
                (!extLatest.isFile || cacheLatest.lastModified() > extLatest.lastModified())
            ) {
                cacheLatest.copyTo(extLatest, overwrite = true)
            }
        }
    }

    private fun prunePrefix(dir: File, prefix: String, keepCount: Int) {
        val files = dir.listFiles { f -> f.isFile && f.name.startsWith(prefix) }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        if (files.size > keepCount) {
            files.drop(keepCount).forEach { runCatching { it.delete() } }
        }
    }
}
