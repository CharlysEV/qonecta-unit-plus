package com.headqlink.unit.cloud

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.headqlink.unit.bridgehost.CompanionBridgeHost
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

/**
 * Cliente directo y estrictamente de **solo lectura** de Leapmotor Cloud dentro de **Qonecta Unit+ Extended**.
 *
 * Diseñado para usuarios de **Apple CarPlay / iPhone** (sin Companion Android) o unidades con Internet
 * propio, recomendando usar una **cuenta secundaria invitada** para no cerrar la sesión de la app principal.
 *
 * Ciclo de vida estricto por conteo de referencias ([acquire] / [release]): sin alarmas en segundo plano ni widgets.
 */
object UnitDirectCloud {

    data class DirectVehicle(
        val vin: String,
        val carType: String,
        val nickName: String,
        val shared: Boolean,
    )

    data class UiState(
        val hasClientCert: Boolean = false,
        val certLabel: String = "",
        val signedIn: Boolean = false,
        val maskedEmail: String = "",
        val selectedVin: String = "",
        val selectedModel: String = "",
        val vehicles: List<DirectVehicle> = emptyList(),
        val lastSyncMs: Long = 0L,
        val lastBatTempC: Double = Double.NaN,
        val lastOdometerKm: Double = Double.NaN,
        val lastInteriorTempC: Double = Double.NaN,
        val polling: Boolean = false,
        val lastError: String? = null,
    )

    sealed class CertImportResult {
        data class Success(val label: String) : CertImportResult()
        data class NeedsPassword(val reason: String) : CertImportResult()
        data class WrongPassword(val reason: String) : CertImportResult()
        data class Error(val message: String) : CertImportResult()
    }

    sealed class ActionResult {
        data object Ok : ActionResult()
        data class Error(val message: String) : ActionResult()
    }

    private const val ACTIVE_POLL_MS = 35_000L
    private const val ERROR_BACKOFF_MIN_MS = 45_000L
    private const val ERROR_BACKOFF_MAX_MS = 180_000L
    private const val FRESH_SKIP_MS = 22_000L
    /** Protocolo nuevo: el token se renueva cuando le queda menos de esto; tras un fallo, no antes de V2_REFRESH_RETRY_MS. */
    private const val V2_REFRESH_AHEAD_MS = 20 * 60_000L
    private const val V2_REFRESH_RETRY_MS = 5 * 60_000L
    @Volatile private var v2RefreshFailedAtMs = 0L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineName("UnitDirectCloud"))
    private val refCount = AtomicInteger(0)
    private val pollLock = Any()

    @Volatile
    private var appContext: Context? = null
    private var pollJob: Job? = null

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    fun acquire(context: Context) {
        val app = context.applicationContext
        appContext = app
        refreshStateFromStore(app)
        if (refCount.incrementAndGet() == 1) {
            ensurePollingIfReady(app)
        } else {
            ensurePollingIfReady(app)
        }
    }

    fun release() {
        val rem = refCount.decrementAndGet().coerceAtLeast(0)
        if (rem == 0) {
            pollJob?.cancel()
            pollJob = null
            _state.value = _state.value.copy(polling = false)
        }
    }

    fun syncState(context: Context) {
        val app = context.applicationContext
        appContext = app
        refreshStateFromStore(app)
    }

    suspend fun importCertUris(
        context: Context,
        uris: List<Uri>,
        password: String? = null,
    ): CertImportResult = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        appContext = app
        if (uris.isEmpty()) {
            return@withContext CertImportResult.Error(com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qz_cloud_no_file))
        }
        val store = UnitCloudStore(app)
        try {
            val picked = uris.mapNotNull { uri ->
                val name = resolveDisplayName(app, uri)
                val bytes = readCappedBytes(app, uri, LeapTls.MAX_FILE_BYTES + 1)
                bytes?.let { LeapTls.Picked(name, it) }
            }
            if (picked.isEmpty()) {
                return@withContext CertImportResult.Error(com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qz_cloud_read_failed))
            }
            val pwChars = password?.takeIf { it.isNotEmpty() }?.toCharArray()
            val identity = LeapTls.parse(picked, pwChars)
            store.saveClientIdentity(identity)
            val label = store.certLabel().ifBlank { "Certificado mTLS" }
            refreshStateFromStore(app, clearError = true)
            CertImportResult.Success(label)
        } catch (e: LeapTls.ImportException) {
            when (e.kind) {
                LeapTls.ImportException.Kind.NEEDS_PASSWORD ->
                    CertImportResult.NeedsPassword(com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qz_cloud_needs_pw))
                LeapTls.ImportException.Kind.WRONG_PASSWORD ->
                    CertImportResult.WrongPassword(com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qz_cloud_wrong_pw))
                LeapTls.ImportException.Kind.TOO_BIG ->
                    CertImportResult.Error(com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qz_cloud_too_big))
                LeapTls.ImportException.Kind.NO_KEY ->
                    CertImportResult.Error(com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qz_cloud_no_key))
                LeapTls.ImportException.Kind.NO_CERT ->
                    CertImportResult.Error(com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qz_cloud_no_cert))
                LeapTls.ImportException.Kind.MISMATCH ->
                    CertImportResult.Error(com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qz_cloud_mismatch))
                LeapTls.ImportException.Kind.ENCRYPTED_KEY_UNSUPPORTED ->
                    CertImportResult.Error("Clave PEM cifrada en formato antiguo no compatible. Usa un .p12 o clave PKCS#8.")
                LeapTls.ImportException.Kind.UNREADABLE ->
                    CertImportResult.Error(com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qz_cloud_bad_cert))
            }
        } catch (t: Throwable) {
            L.e("Error importando certificado Leapmotor Cloud", t)
            CertImportResult.Error("Error leyendo certificado: ${t.message ?: t.javaClass.simpleName}")
        }
    }

    suspend fun signIn(
        context: Context,
        email: String,
        password: String,
    ): ActionResult = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        appContext = app
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank() || password.isEmpty()) {
            return@withContext ActionResult.Error(com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qz_cloud_need_login))
        }
        val store = UnitCloudStore(app)
        val clientId = store.loadClientIdentity()
            ?: return@withContext ActionResult.Error(com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qz_cloud_import_first))

        return@withContext try {
            val prevState = store.loadState()
            val trust = LeapTls.PinTrust(store.extraPins())
            val https = LeapHttps(trust)
            val api = LeapApi(https, clientId, { System.currentTimeMillis() }, SecureRandom(), prevState.deviceId)
            // Como la app oficial: sin espacios en los bordes y 16 caracteres como mucho (LeapPassword).
            val pw = LeapPassword.asTheAppSends(password)
            val session = try {
                api.login(cleanEmail, pw)
            } catch (e: LeapApi.ApiException) {
                L.w("nube Leapmotor: falla el paso «login»: ${e.message}; ${LeapPassword.shape(password)}")
                // La nube contesta sin mirar la contraseña (su «Error occurred»): el inicio de la app oficial de ahora.
                if (!LeapApi.triesNewLogin(e)) throw e
                api.loginV2(cleanEmail, pw).also { L.w("nube Leapmotor: entra con el protocolo nuevo (${api.lastLoginShape})") }
            }
            val vehicles = api.vehicles()

            val next = UnitCloudStore.SavedState().apply {
                this.email = cleanEmail
                this.deviceId = session.deviceId
                this.session = session
                this.vehicles = vehicles.map { UnitCloudStore.SavedVehicle(it.vin, it.carType, it.nickName, it.shared) }
            }
            val chosen = next.vehicles.firstOrNull { it.vin == prevState.vin } ?: next.vehicles.firstOrNull()
            if (chosen != null) {
                next.vin = chosen.vin
                next.carType = chosen.carType
                next.nickName = chosen.nickName
            }
            store.saveState(next)
            refreshStateFromStore(app, clearError = true)
            if (chosen != null) {
                pollOnceLocked(app, force = true)
            }
            ensurePollingIfReady(app)
            ActionResult.Ok
        } catch (e: LeapHttps.ServerKeyChangedException) {
            val msg = com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qz_cloud_tls, e.detail.subject.toString())
            _state.value = _state.value.copy(lastError = msg)
            ActionResult.Error(msg)
        } catch (t: Throwable) {
            val msg = t.message?.take(120) ?: t.javaClass.simpleName
            L.w("Login Leapmotor Cloud fallido: $msg")
            _state.value = _state.value.copy(lastError = msg)
            ActionResult.Error(msg)
        }
    }

    suspend fun selectVehicle(context: Context, vin: String): ActionResult = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        appContext = app
        val store = UnitCloudStore(app)
        val saved = store.loadState()
        val chosen = saved.vehicles.firstOrNull { it.vin == vin }
            ?: return@withContext ActionResult.Error(com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qz_cloud_no_vehicle))
        saved.vin = chosen.vin
        saved.carType = chosen.carType
        saved.nickName = chosen.nickName
        store.saveState(saved)
        refreshStateFromStore(app, clearError = true)
        val ok = pollOnceLocked(app, force = true)
        ensurePollingIfReady(app)
        if (ok) ActionResult.Ok else ActionResult.Error(_state.value.lastError ?: com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qz_cloud_query_failed))
    }

    suspend fun refreshNow(context: Context): ActionResult = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        appContext = app
        val ok = pollOnceLocked(app, force = true)
        if (ok) ActionResult.Ok else ActionResult.Error(_state.value.lastError ?: com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qz_cloud_no_answer))
    }

    fun signOut(context: Context, alsoClearCert: Boolean = false) {
        val app = context.applicationContext
        appContext = app
        pollJob?.cancel()
        pollJob = null
        val store = UnitCloudStore(app)
        if (alsoClearCert) store.clearAll() else store.clearSessionOnly()
        CompanionBridgeHost.clearDirectCloudEnrich()
        refreshStateFromStore(app, clearError = true)
    }

    private fun ensurePollingIfReady(app: Context) {
        val st = _state.value
        if (refCount.get() <= 0 || !st.hasClientCert || !st.signedIn || st.selectedVin.isBlank()) {
            pollJob?.cancel()
            pollJob = null
            _state.value = _state.value.copy(polling = false)
            return
        }
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            var errorStreak = 0
            while (isActive && refCount.get() > 0) {
                val ok = pollOnceLocked(app, force = false)
                errorStreak = if (ok) 0 else (errorStreak + 1).coerceAtMost(4)
                val waitMs = if (ok) {
                    ACTIVE_POLL_MS
                } else {
                    (ERROR_BACKOFF_MIN_MS * (1L shl (errorStreak - 1).coerceAtLeast(0))).coerceAtMost(ERROR_BACKOFF_MAX_MS)
                }
                delay(waitMs)
            }
            _state.value = _state.value.copy(polling = false)
        }
        _state.value = _state.value.copy(polling = true)
    }

    private fun pollOnceLocked(app: Context, force: Boolean): Boolean = synchronized(pollLock) {
        val cur = _state.value
        val now = System.currentTimeMillis()
        if (!force && cur.lastSyncMs > 0L && (now - cur.lastSyncMs) < FRESH_SKIP_MS) {
            return true
        }
        val store = UnitCloudStore(app)
        val clientId = store.loadClientIdentity() ?: run {
            refreshStateFromStore(app)
            return false
        }
        val saved = store.loadState()
        val session = saved.session
        if (session == null || !session.usable() || saved.vin.isBlank()) {
            refreshStateFromStore(app)
            return false
        }
        return try {
            val api = LeapApi(
                LeapHttps(LeapTls.PinTrust(store.extraPins())),
                clientId,
                { System.currentTimeMillis() },
                SecureRandom(),
                saved.deviceId,
            )
            val preVer = api.sessionVersion()
            api.restore(session)
            val verAfterRestore = api.sessionVersion()
            // Protocolo nuevo: el token dura 2 h; se renueva antes de que caduque, no cuando la nube ya lo rechaza.
            if (session.v2()) {
                val left = LeapCrypto.tokenExpiryMs(session.token).let { if (it > 0) it - System.currentTimeMillis() else Long.MAX_VALUE }
                val nowMs = System.currentTimeMillis()
                if (left < V2_REFRESH_AHEAD_MS && (left <= 0 || nowMs - v2RefreshFailedAtMs > V2_REFRESH_RETRY_MS)) {
                    try {
                        api.refresh()
                        v2RefreshFailedAtMs = 0L
                    } catch (e: java.io.IOException) {
                        v2RefreshFailedAtMs = nowMs
                        // Aún vale: se sigue con él y se reintenta dentro de un rato.
                        if (left <= 0) throw e
                    }
                }
            }
            val raw = api.status(saved.vin, saved.carType)
            store.clearRejectRun()
            runCatching { com.headqlink.unit.extended.CarPhotoStore.setModel(app, saved.carType) }
            if (api.sessionVersion() != verAfterRestore || verAfterRestore != preVer) {
                saved.session = api.session()
                saved.deviceId = api.session()?.deviceId ?: saved.deviceId
                store.saveState(saved)
            }
            val parsed = LeapStatus.parse(raw)
            val tyresBar = DoubleArray(4) { i -> parsed.tyreBar(i) }
            val tyresWarn = BooleanArray(4) { i -> parsed.tyreWarning(i) }
            val doors = BooleanArray(4) { i -> parsed.doorOpen(i) == true }
            val etaMin = if (!parsed.chargeRemainMin.isNaN() && parsed.chargeRemainMin > 0.0) {
                parsed.chargeRemainMin.roundToInt()
            } else {
                -1
            }
            val enrich = CompanionBridgeHost.CloudEnrichSnapshot(
                doors = doors,
                boot = parsed.bootOpen == true,
                tyresBar = tyresBar,
                tyresWarn = tyresWarn,
                tyresTempC = DoubleArray(4) { Double.NaN },
                odometerKm = parsed.odometerKm,
                batTempMinC = parsed.minBatteryTempC,
                interiorTempC = parsed.interiorTempC,
                cloudPowerKw = parsed.powerKw(),
                chargeEtaMin = etaMin,
                preciseSocPct = parsed.preciseSoc,
                batteryVoltageV = parsed.batteryVoltage,
                batteryCurrentA = parsed.batteryCurrent,
                batteryThermalRequest = parsed.batteryThermalRequest ?: -1,
                acCharging = parsed.acCharge,
                dcCharging = parsed.dcCharge,
                chargeCompleted = parsed.chargeCompleted,
                fuelLiters = parsed.fuelLiters,
                combinedRangeKm = parsed.combinedRangeKm,
                speedLimitKmh = parsed.speedLimitKmh,
                speedLimitActive = parsed.speedLimitActive,
                locked = parsed.locked,
                powerOn = parsed.powerOn,
                receivedAtMs = System.currentTimeMillis(),
                source = CompanionBridgeHost.SOURCE_UNIT_CLOUD,
            )
            CompanionBridgeHost.publishDirectCloudEnrich(enrich)
            _state.value = _state.value.copy(
                lastSyncMs = enrich.receivedAtMs,
                lastBatTempC = parsed.minBatteryTempC,
                lastOdometerKm = parsed.odometerKm,
                lastInteriorTempC = parsed.interiorTempC,
                lastError = null,
                polling = refCount.get() > 0,
            )
            true
        } catch (e: LeapApi.SessionExpiredException) {
            if (e.apiCode >= 0) {
                // El 17 a veces es un fallo pasajero de la nube (LMB10 beta.40, Z212): la sesión no se borra hasta que
                // los rechazos duren (SessionRejectPolicy); mientras, error pasajero y se sigue consultando.
                val run = SessionRejectPolicy.next(store.rejectRun(), System.currentTimeMillis())
                store.saveRejectRun(run)
                if (!SessionRejectPolicy.closes(run)) {
                    L.w("Leapmotor Cloud rechazó la renovación (${e.message}); rechazo ${run.count} en ${run.spanMs() / 60_000} min, se conserva la sesión")
                    _state.value = _state.value.copy(
                        lastError = com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qz_cloud_shaky),
                    )
                    return false
                }
            }
            L.w("Sesión Leapmotor Cloud caducada (${e.message}); limpiando tokens locales.")
            store.clearSessionOnly()
            CompanionBridgeHost.clearDirectCloudEnrich()
            refreshStateFromStore(app)
            _state.value = _state.value.copy(
                lastError = com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qz_cloud_expired),
                polling = false,
            )
            pollJob?.cancel()
            pollJob = null
            false
        } catch (t: Throwable) {
            val msg = t.message?.take(120) ?: t.javaClass.simpleName
            L.w("Error consultando Leapmotor Cloud: $msg")
            _state.value = _state.value.copy(lastError = msg)
            false
        }
    }

    private fun refreshStateFromStore(app: Context, clearError: Boolean = false) {
        val store = UnitCloudStore(app)
        val hasCert = store.hasClientIdentity()
        val certLabel = store.certLabel()
        val saved = store.loadState()
        val vehicles = saved.vehicles.map {
            DirectVehicle(vin = it.vin, carType = it.carType, nickName = it.nickName, shared = it.shared)
        }
        val selected = vehicles.firstOrNull { it.vin == saved.vin }
        val modelLabel = listOfNotNull(
            selected?.nickName?.takeIf { it.isNotBlank() } ?: saved.nickName.takeIf { it.isNotBlank() },
            saved.carType.uppercase().takeIf { it.isNotBlank() },
        ).joinToString(" · ")
        val prev = _state.value
        _state.value = prev.copy(
            hasClientCert = hasCert,
            certLabel = certLabel,
            signedIn = saved.hasSession(),
            maskedEmail = UnitCloudStore.maskEmail(saved.email),
            selectedVin = saved.vin,
            selectedModel = modelLabel,
            vehicles = vehicles,
            lastError = if (clearError) null else prev.lastError,
        )
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return c.getString(idx) ?: ""
                }
            }
        }
        return uri.lastPathSegment.orEmpty()
    }

    private fun readCappedBytes(context: Context, uri: Uri, maxBytes: Int): ByteArray? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var read: Int
            while (input.read(buf).also { read = it } > 0) {
                out.write(buf, 0, read)
                if (out.size() > maxBytes) break
            }
            out.toByteArray()
        }
    }.getOrNull()
}
