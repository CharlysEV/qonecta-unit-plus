package com.headqlink.unit.companion

import android.content.Context
import android.content.SharedPreferences
import com.headqlink.unit.companion.cloud.CarCloudStore
import com.headqlink.unit.companion.cloud.CompanionCloud
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Diario automático de sesiones de carga y cálculo de objetivo de carga en €:
 * - Registra automáticamente cada carga CA/CC cuando se desenchufa o finaliza (si ganó >= 2 %, o >= 1 % en >= 5 min).
 * - Calcula estimación de kWh faltantes y coste hasta el objetivo configurable (70 / 80 / 90 / 100 %).
 * - Evalúa avisos de «faltan ~10 min para el objetivo» y «objetivo alcanzado» para evitar recargos por ocupación.
 */
object ChargeSessionJournal {

    private const val PREFS = "qc_charge_journal"
    private const val K_SESSIONS = "sessions_json"
    private const val K_ACTIVE = "active_session_json"
    /** Years of normal use (≈ 3 charges a week). The oldest ones roll off past this. */
    const val MAX_SESSIONS = 1000

    /** Request code for picking a backup file to restore (handled by MainActivity). */
    const val REQ_RESTORE_BACKUP = 4211
    private const val BACKUP_FORMAT = "qonecta-charge-journal"

    data class ChargeSessionRecord(
        val id: Long,
        val vinTail: String,
        val startMs: Long,
        val endMs: Long,
        val startSoc: Double,
        val endSoc: Double,
        val addedKwh: Double,
        val peakKw: Double,
        val isDc: Boolean,
        val unitEurKwh: Double,
        val costEur: Double,
    )

    data class ActiveSession(
        val vinTail: String,
        val startMs: Long,
        val startSoc: Double,
        val lastSoc: Double,
        val lastMs: Long,
        val peakKw: Double,
        val isDc: Boolean,
        val nominalKwh: Double,
        val soonAlertSent: Boolean = false,
        val reachedAlertSent: Boolean = false,
    )

    data class MonthlySummary(
        val sessions: Int,
        val acCount: Int,
        val dcCount: Int,
        val totalKwh: Double,
        val totalCostEur: Double,
    )

    data class TargetAlertEval(
        val notifySoon: Boolean,
        val etaMinToTarget: Int,
        val notifyReached: Boolean,
    )

    data class ChargeCostEstimate(
        val missingPct: Double,
        val missingKwh: Double,
        val homeCostEur: Double,
        val dcCostEur: Double,
    )

    internal fun estimateToTarget(
        currentSoc: Double,
        targetPct: Int,
        nominalKwh: Double,
        homeEurKwh: Double,
        dcEurKwh: Double,
    ): ChargeCostEstimate? {
        if (currentSoc.isNaN() || currentSoc < 0.0 || nominalKwh <= 0.0) return null
        val clampedTarget = targetPct.coerceIn(50, 100).toDouble()
        val missingPct = (clampedTarget - currentSoc).coerceAtLeast(0.0)
        val missingKwh = (missingPct / 100.0) * nominalKwh
        return ChargeCostEstimate(
            missingPct = missingPct,
            missingKwh = missingKwh,
            homeCostEur = missingKwh * homeEurKwh,
            dcCostEur = missingKwh * dcEurKwh,
        )
    }

    internal fun evaluateTargetAlert(
        active: ActiveSession?,
        currentSoc: Double,
        currentKw: Double,
        targetPct: Int,
        isCharging: Boolean,
    ): TargetAlertEval {
        if (!isCharging || currentSoc.isNaN() || targetPct >= 100 || targetPct < 50) {
            return TargetAlertEval(notifySoon = false, etaMinToTarget = 0, notifyReached = false)
        }
        val target = targetPct.toDouble()
        if (currentSoc >= target) {
            return TargetAlertEval(
                notifySoon = false,
                etaMinToTarget = 0,
                notifyReached = active?.reachedAlertSent != true,
            )
        }
        if (active?.soonAlertSent == true || currentKw.isNaN() || currentKw < 1.5 || active?.nominalKwh == null) {
            return TargetAlertEval(notifySoon = false, etaMinToTarget = 0, notifyReached = false)
        }
        val remKwh = ((target - currentSoc) / 100.0) * active.nominalKwh
        val etaMin = ((remKwh / currentKw) * 60.0).roundToInt()
        val notifySoon = etaMin in 1..12
        return TargetAlertEval(notifySoon = notifySoon, etaMinToTarget = if (notifySoon) etaMin else 0, notifyReached = false)
    }

    internal fun finalizeSessionIfMeaningful(
        active: ActiveSession,
        endMs: Long,
        endSoc: Double,
        homeEurKwh: Double,
        dcEurKwh: Double,
    ): ChargeSessionRecord? {
        if (active.startSoc.isNaN() || endSoc.isNaN()) return null
        val gainedPct = endSoc - active.startSoc
        val elapsedMs = (endMs - active.startMs).coerceAtLeast(0L)
        val meaningful = gainedPct >= 2.0 || (elapsedMs >= 5L * 60_000L && gainedPct >= 1.0)
        if (!meaningful) return null

        val addedKwh = ((gainedPct / 100.0) * active.nominalKwh).coerceAtLeast(0.1)
        val rate = if (active.isDc) dcEurKwh else homeEurKwh
        val costEur = addedKwh * rate
        return ChargeSessionRecord(
            id = endMs,
            vinTail = active.vinTail,
            startMs = active.startMs,
            endMs = endMs,
            startSoc = active.startSoc,
            endSoc = endSoc,
            addedKwh = addedKwh,
            peakKw = active.peakKw,
            isDc = active.isDc,
            unitEurKwh = rate,
            costEur = costEur,
        )
    }

    internal fun summarizeLastDays(
        records: List<ChargeSessionRecord>,
        nowMs: Long,
        days: Int = 30,
    ): MonthlySummary {
        val cutoff = nowMs - days.toLong() * 24L * 3600_000L
        val recent = records.filter { it.endMs >= cutoff }
        return MonthlySummary(
            sessions = recent.size,
            acCount = recent.count { !it.isDc },
            dcCount = recent.count { it.isDc },
            totalKwh = recent.sumOf { it.addedKwh },
            totalCostEur = recent.sumOf { it.costEur },
        )
    }

    fun onChargingState(ctx: Context, state: ChargingUiFormatter.ChargingViewState): TargetAlertEval {
        val app = ctx.applicationContext
        val prefs = CompanionPrefs(app)
        val sp = sp(app)
        val pricing = LeapCompanionHub.loadEnergyPricing(app)
        val cloudStore = runCatching { CarCloudStore(app) }.getOrNull()
        val spec = LeapmotorVehicleCatalog.resolveEffective(
            prefs.vehicleProfileId,
            cloudStore?.carType(),
            cloudStore?.profile(),
        )
        val vinTail = runCatching { CompanionCloud.activeVinTail(app) }.getOrDefault("")
        val nowMs = System.currentTimeMillis()
        val currentActive = loadActiveSession(sp)

        if (state.isCharging && !state.socPct.isNaN()) {
            val kw = state.powerKw.takeUnless { it.isNaN() || it <= 0.0 } ?: 0.0
            val isDc = state.phase == ChargingUiFormatter.Phase.CHARGING_DC || kw >= 22.0
            val base = if (currentActive == null || (nowMs - currentActive.lastMs) > 6L * 3600_000L) {
                ActiveSession(
                    vinTail = vinTail,
                    startMs = nowMs,
                    startSoc = state.socPct,
                    lastSoc = state.socPct,
                    lastMs = nowMs,
                    peakKw = kw,
                    isDc = isDc,
                    nominalKwh = spec.nominalKwh,
                )
            } else {
                currentActive.copy(
                    vinTail = vinTail.ifBlank { currentActive.vinTail },
                    lastSoc = maxOf(currentActive.lastSoc, state.socPct),
                    lastMs = nowMs,
                    peakKw = maxOf(currentActive.peakKw, kw),
                    isDc = currentActive.isDc || isDc,
                    nominalKwh = spec.nominalKwh,
                )
            }
            val alertEval = evaluateTargetAlert(base, state.socPct, kw, prefs.chargeTargetPct, isCharging = true)
            val updated = base.copy(
                soonAlertSent = base.soonAlertSent || alertEval.notifySoon,
                reachedAlertSent = base.reachedAlertSent || alertEval.notifyReached,
            )
            saveActiveSession(sp, updated)
            return alertEval
        }

        if (currentActive != null && (state.phase == ChargingUiFormatter.Phase.UNPLUGGED || state.phase == ChargingUiFormatter.Phase.COMPLETED)) {
            val endSoc = state.socPct.takeUnless { it.isNaN() } ?: currentActive.lastSoc
            val finalized = finalizeSessionIfMeaningful(
                active = currentActive,
                endMs = nowMs,
                endSoc = endSoc,
                homeEurKwh = pricing.homeElecEurKwh,
                dcEurKwh = pricing.dcFastElecEurKwh,
            )
            if (finalized != null) {
                appendSession(app, finalized)
            }
            saveActiveSession(sp, null)
        }
        return TargetAlertEval(notifySoon = false, etaMinToTarget = 0, notifyReached = false)
    }

    fun loadSessions(ctx: Context): List<ChargeSessionRecord> {
        val raw = sp(ctx).getString(K_SESSIONS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                ChargeSessionRecord(
                    id = o.optLong("id", o.optLong("endMs", 0L)),
                    vinTail = o.optString("vinTail", ""),
                    startMs = o.optLong("startMs", 0L),
                    endMs = o.optLong("endMs", 0L),
                    startSoc = o.optDouble("startSoc", 0.0),
                    endSoc = o.optDouble("endSoc", 0.0),
                    addedKwh = o.optDouble("addedKwh", 0.0),
                    peakKw = o.optDouble("peakKw", 0.0),
                    isDc = o.optBoolean("isDc", false),
                    unitEurKwh = o.optDouble("unitEurKwh", 0.16),
                    costEur = o.optDouble("costEur", 0.0),
                )
            }.sortedByDescending { it.endMs }
        }.getOrDefault(emptyList())
    }

    fun addManualSession(ctx: Context, record: ChargeSessionRecord) {
        appendSession(ctx.applicationContext, record)
    }

    fun deleteSession(ctx: Context, id: Long) {
        val kept = loadSessions(ctx).filterNot { it.id == id }
        saveSessions(sp(ctx), kept)
    }

    private fun appendSession(ctx: Context, record: ChargeSessionRecord) {
        val current = loadSessions(ctx).toMutableList()
        // Evita duplicar sesiones cerradas en el mismo intervalo
        if (current.any { abs(it.startMs - record.startMs) < 60_000L && abs(it.endMs - record.endMs) < 60_000L }) {
            return
        }
        current.add(0, record)
        saveSessions(sp(ctx), current.take(MAX_SESSIONS))
    }

    private fun toJson(r: ChargeSessionRecord): JSONObject = JSONObject()
        .put("id", r.id)
        .put("vinTail", r.vinTail)
        .put("startMs", r.startMs)
        .put("endMs", r.endMs)
        .put("startSoc", r.startSoc)
        .put("endSoc", r.endSoc)
        .put("addedKwh", r.addedKwh)
        .put("peakKw", r.peakKw)
        .put("isDc", r.isDc)
        .put("unitEurKwh", r.unitEurKwh)
        .put("costEur", r.costEur)

    private fun fromJson(o: JSONObject): ChargeSessionRecord = ChargeSessionRecord(
        id = o.optLong("id", o.optLong("endMs", 0L)),
        vinTail = o.optString("vinTail", ""),
        startMs = o.optLong("startMs", 0L),
        endMs = o.optLong("endMs", 0L),
        startSoc = o.optDouble("startSoc", 0.0),
        endSoc = o.optDouble("endSoc", 0.0),
        addedKwh = o.optDouble("addedKwh", 0.0),
        peakKw = o.optDouble("peakKw", 0.0),
        isDc = o.optBoolean("isDc", false),
        unitEurKwh = o.optDouble("unitEurKwh", 0.16),
        costEur = o.optDouble("costEur", 0.0),
    )

    private fun saveSessions(sp: SharedPreferences, list: List<ChargeSessionRecord>) {
        val arr = JSONArray()
        list.take(MAX_SESSIONS).forEach { r -> arr.put(toJson(r)) }
        sp.edit().putString(K_SESSIONS, arr.toString()).apply()
    }

    // ---------------------------------------------------------------- backup & spreadsheet export

    /** Whole journal as a self-describing JSON file the driver can keep (Drive, e-mail…) and restore. */
    fun buildBackupJson(ctx: Context, nowMs: Long = System.currentTimeMillis()): String {
        val arr = JSONArray()
        loadSessions(ctx).forEach { arr.put(toJson(it)) }
        return JSONObject()
            .put("format", BACKUP_FORMAT)
            .put("version", 1)
            .put("exportedAtMs", nowMs)
            .put("sessions", arr)
            .toString(2)
    }

    /**
     * Merges a backup into the journal without duplicating charges already there.
     * Returns how many charges were added, or -1 when the file is not a Qonecta charge backup.
     */
    fun restoreBackup(ctx: Context, json: String): Int {
        val incoming = parseBackup(json) ?: return -1
        val merged = mergeSessions(loadSessions(ctx), incoming)
        val added = merged.size - loadSessions(ctx).size
        saveSessions(sp(ctx), merged)
        return added.coerceAtLeast(0)
    }

    internal fun parseBackup(json: String): List<ChargeSessionRecord>? = runCatching {
        val root = JSONObject(json)
        if (root.optString("format") != BACKUP_FORMAT) return null
        val arr = root.optJSONArray("sessions") ?: return null
        (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(::fromJson) }
            .filter { it.endMs > 0L }
    }.getOrNull()

    /** Existing charges win; an incoming one is new unless it has the same id or the same start/end (±1 min). */
    internal fun mergeSessions(
        existing: List<ChargeSessionRecord>,
        incoming: List<ChargeSessionRecord>,
    ): List<ChargeSessionRecord> {
        val out = existing.toMutableList()
        for (r in incoming) {
            val dup = out.any {
                it.id == r.id || (abs(it.startMs - r.startMs) < 60_000L && abs(it.endMs - r.endMs) < 60_000L)
            }
            if (!dup) out += r
        }
        return out.sortedByDescending { it.endMs }.take(MAX_SESSIONS)
    }

    /**
     * Spreadsheet (CSV) with one row per charge. Semicolon separated with the phone's decimal mark and
     * a UTF-8 BOM, so Excel and Google Sheets open it with accents and decimals right.
     */
    fun buildSpreadsheetCsv(
        sessions: List<ChargeSessionRecord>,
        header: List<String>,
        acLabel: String,
        dcLabel: String,
        locale: java.util.Locale = java.util.Locale.getDefault(),
    ): String {
        val dateFmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", locale)
        fun num(v: Double, decimals: Int): String =
            if (v.isNaN() || v.isInfinite()) "" else String.format(locale, "%.${decimals}f", v)
        fun cell(v: String): String = if (v.contains(';') || v.contains('"') || v.contains('\n')) {
            "\"" + v.replace("\"", "\"\"") + "\""
        } else v
        val sb = StringBuilder("\uFEFF")
        sb.append(header.joinToString(";") { cell(it) }).append("\r\n")
        for (r in sessions.sortedBy { it.startMs }) {
            val durMin = ((r.endMs - r.startMs) / 60_000L).coerceAtLeast(0L)
            sb.append(
                listOf(
                    dateFmt.format(java.util.Date(r.startMs)),
                    dateFmt.format(java.util.Date(r.endMs)),
                    durMin.toString(),
                    if (r.isDc) dcLabel else acLabel,
                    num(r.startSoc, 0),
                    num(r.endSoc, 0),
                    num(r.addedKwh, 2),
                    num(r.peakKw, 1),
                    num(r.unitEurKwh, 3),
                    num(r.costEur, 2),
                ).joinToString(";") { cell(it) },
            ).append("\r\n")
        }
        return sb.toString()
    }

    private fun loadActiveSession(sp: SharedPreferences): ActiveSession? {
        val raw = sp.getString(K_ACTIVE, null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            ActiveSession(
                vinTail = o.optString("vinTail", ""),
                startMs = o.optLong("startMs", 0L),
                startSoc = o.optDouble("startSoc", Double.NaN),
                lastSoc = o.optDouble("lastSoc", Double.NaN),
                lastMs = o.optLong("lastMs", 0L),
                peakKw = o.optDouble("peakKw", 0.0),
                isDc = o.optBoolean("isDc", false),
                nominalKwh = o.optDouble("nominalKwh", 69.9),
                soonAlertSent = o.optBoolean("soonAlertSent", false),
                reachedAlertSent = o.optBoolean("reachedAlertSent", false),
            )
        }.getOrNull()
    }

    private fun saveActiveSession(sp: SharedPreferences, a: ActiveSession?) {
        if (a == null) {
            sp.edit().remove(K_ACTIVE).apply()
            return
        }
        val o = JSONObject()
            .put("vinTail", a.vinTail)
            .put("startMs", a.startMs)
            .put("startSoc", a.startSoc)
            .put("lastSoc", a.lastSoc)
            .put("lastMs", a.lastMs)
            .put("peakKw", a.peakKw)
            .put("isDc", a.isDc)
            .put("nominalKwh", a.nominalKwh)
            .put("soonAlertSent", a.soonAlertSent)
            .put("reachedAlertSent", a.reachedAlertSent)
        sp.edit().putString(K_ACTIVE, o.toString()).apply()
    }

    private fun sp(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
