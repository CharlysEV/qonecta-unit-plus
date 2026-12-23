package com.headqlink.unit.companion.cloud

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.headqlink.unit.companion.CompanionI18n
import com.headqlink.unit.companion.CompanionI18n.tr
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * La cuenta Leapmotor en Qonecta Unit Companion (cliente portado de Qonecta+: LeapApi, LeapTls, CarCloudSession…).
 *
 * Reglas de quién manda:
 * - **Lectura del estado del coche**: con Companion conectado a Qonecta Unit, manda Unit (datos en vivo del coche) y
 *   la nube NO se sondea. Al desconectarse, la nube toma el relevo (cada 2 min mientras la app está abierta).
 * - **Órdenes remotas** (cerrar, abrir, maletero, clima, localizar, cable): siempre por la cuenta Leapmotor, estés o
 *   no conectado a Unit, para poder cerrar el coche nada más bajarte.
 */
object CompanionCloud {
    /** El último dato dice «encendido» o «en movimiento», pero es viejo: el coche no informa desde entonces. */
    fun silentWhileOn(powerOn: Boolean?, speedKmh: Double, carTimeMs: Long, nowMs: Long): Boolean =
        LeapStatus.silentWhileOn(powerOn, speedKmh, carTimeMs, nowMs)


    enum class State { NO_CERT, NO_ACCOUNT, NEEDS_VEHICLE, WAITING, OK, ERROR, EXPIRED, SERVER_KEY, PAUSED_BY_UNIT }

    data class Vehicle(val vin: String, val carType: String, val nickName: String) {
        val label: String
            get() {
                val model = carType.trim()
                val nick = nickName.trim()
                val tail = "…" + vin.takeLast(4)
                return when {
                    model.isNotEmpty() && nick.isNotEmpty() && !nick.contains(model, ignoreCase = true) ->
                        "$model · $nick · $tail"
                    nick.isNotEmpty() -> "$nick · $tail"
                    model.isNotEmpty() -> "$model · $tail"
                    else -> "Leapmotor · $tail"
                }
            }
    }

    /** Lo que la pantalla necesita del último estado leído de la nube (sin VIN ni posición). */
    data class CarData(
        val socPct: Double,
        val rangeKm: Double,
        val odometerKm: Double,
        val interiorTempC: Double,
        val minBatteryTempC: Double = Double.NaN,
        val batteryThermalRequest: Int? = null,
        val chargeRemainMin: Double = Double.NaN,
        val locked: Boolean?,
        val doorsOpen: List<Boolean?>,
        val bootOpen: Boolean?,
        val tyreBars: List<Double>,
        val tyreWarn: List<Boolean>,
        val charging: Boolean,
        val pluggedIn: Boolean,
        /** [pluggedIn], or an electric car that may be waiting for its scheduled charge (cable button, parking alerts). */
        val maybePlugged: Boolean = pluggedIn,
        val chargePowerKw: Double,
        val carTimeMs: Long,
        val dcPlugged: Boolean = false,
        val chargeCompleted: Boolean = false,
        val batteryVoltage: Double = Double.NaN,
        val batteryCurrent: Double = Double.NaN,
        val speedKmh: Double = Double.NaN,
        val gear: Int? = null,
        val powerOn: Boolean? = null,
        val windowsOpen: List<Boolean?> = listOf(null, null, null, null),
        val anyWindowOpen: Boolean? = null,
        val climateActive: Boolean? = null,
        /** Raw charge signals behind pluggedIn/charging, only for the diagnostic report (#104). Not cached. */
        val chargeSignals: String = "",
    )

    data class Snapshot(
        val state: State = State.NO_CERT,
        val data: CarData? = null,
        val fetchedAtMs: Long = 0L,
        val message: String = "",
        val maskedEmail: String = "",
        val hasPin: Boolean = false,
        /** Huella y pin de una clave de servidor desconocida, para preguntar al usuario. */
        val serverKeyFingerprint: String = "",
        val serverKeyPin: String = "",
        /** La nube rechaza la renovación pero aún no se da la sesión por cerrada (SessionRejectPolicy): ofrecer entrar. */
        val sessionShaky: Boolean = false,
    )

    @Volatile
    var current = Snapshot()
        private set

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "companion-cloud").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private val listeners = java.util.concurrent.CopyOnWriteArraySet<(Snapshot) -> Unit>()

    @Volatile
    private var appCtx: Context? = null

    @Volatile
    private var connectedToUnit = false

    @Volatile
    private var polling = false
    private var pollGeneration = 0
    private const val POLL_MS = 120_000L
    private const val POLL_CHARGING_MS = 30_000L
    private const val POLL_RETRY_MS = 300_000L
    private const val CACHE_PREFS = "qc_cloud_cache"
    private const val K_LAST_DATA = "last_car_data_json"

    fun init(ctx: Context) {
        val app = ctx.applicationContext
        val firstInit = appCtx == null
        appCtx = app
        CompanionI18n.init(app)
        if (firstInit) {
            restoreCachedData(app)
        }
        CarCloud.setListener { refreshMeta() }
        refreshMeta()
    }

    fun addListener(l: (Snapshot) -> Unit) {
        listeners.add(l)
    }

    fun removeListener(l: (Snapshot) -> Unit) {
        listeners.remove(l)
    }

    private fun publish(s: Snapshot) {
        current = s
        main.post { listeners.forEach { it(s) } }
    }

    private fun store(): CarCloudStore? = appCtx?.let { CarCloudStore(it) }

    /** Recalcula el estado según lo guardado (certificado, sesión, coche, PIN), sin red. */
    fun refreshMeta() {
        val st = store() ?: return
        val base = current
        val saved = runCatching { st.session() }.getOrNull()
        val state = when {
            !st.hasIdentity() -> State.NO_CERT
            !st.hasSession() || saved?.session == null -> State.NO_ACCOUNT
            st.reloginReason() != null -> State.EXPIRED
            saved.vin.isNullOrEmpty() -> State.NEEDS_VEHICLE
            connectedToUnit -> State.PAUSED_BY_UNIT
            base.state in setOf(State.OK, State.ERROR, State.SERVER_KEY) -> base.state
            else -> State.WAITING
        }
        publish(
            base.copy(
                state = state,
                maskedEmail = st.maskedEmail(),
                hasPin = st.hasPin(),
                message = when (state) {
                    State.NO_CERT -> tr(
                        "Importa el certificado de cliente (.crt + .key o .p12) de Qonecta+.",
                        "Import your client certificate (.crt + .key or .p12) from Qonecta+.",
                        "Importiere dein Client-Zertifikat (.crt + .key oder .p12) aus Qonecta+.",
                        "Importa o teu certificado de cliente (.crt + .key ou .p12) do Qonecta+.",
                    )
                    State.NO_ACCOUNT -> tr(
                        "Entra con tu correo y contraseña de Leapmotor.",
                        "Sign in with your Leapmotor email and password.",
                        "Melde dich mit deiner Leapmotor-E-Mail und deinem Passwort an.",
                        "Inicia sessão com o teu e-mail e palavra-passe da Leapmotor.",
                    )
                    State.EXPIRED -> tr(
                        "La sesión de Leapmotor caducó: vuelve a entrar.",
                        "Your Leapmotor session expired: please sign in again.",
                        "Die Leapmotor-Sitzung ist abgelaufen: bitte neu anmelden.",
                        "A sessão da Leapmotor expirou: volta a iniciar sessão.",
                    )
                    State.NEEDS_VEHICLE -> tr(
                        "Elige tu coche.",
                        "Select your vehicle.",
                        "Wähle dein Fahrzeug.",
                        "Escolhe o teu carro.",
                    )
                    State.PAUSED_BY_UNIT -> tr(
                        "Conectado a Qonecta Unit: los datos vienen del coche. Las órdenes siguen yendo por tu cuenta.",
                        "Connected to Qonecta Unit: live data comes from the car. Remote commands still go through your account.",
                        "Mit Qonecta Unit verbunden: Live-Daten kommen vom Fahrzeug. Fernbefehle laufen weiter über dein Konto.",
                        "Ligado ao Qonecta Unit: os dados vêm do carro. Os comandos remotos continuam a ir pela tua conta.",
                    )
                    else -> base.message
                },
            ),
        )
    }

    // ------------------------------------------------------------------ quién manda

    /** Lo llama la app al conectar o desconectar del coche. */
    fun setConnectedToUnit(connected: Boolean) {
        if (connectedToUnit == connected) return
        connectedToUnit = connected
        refreshMeta()
        if (!connected && polling) {
            // Al bajarse del coche, la cuenta toma el relevo ya (lectura inmediata).
            restartPoll()
        }
    }

    val unitIsMaster: Boolean
        get() = connectedToUnit

    // ------------------------------------------------------------------ sondeo (solo sin Unit)

    fun startPolling() {
        if (polling) return
        polling = true
        restartPoll()
    }

    fun stopPolling() {
        polling = false
        synchronized(this) { pollGeneration++ }
    }

    private fun restartPoll() {
        val gen = synchronized(this) { ++pollGeneration }
        Thread({ pollLoop(gen) }, "companion-cloud-poll").apply { isDaemon = true }.start()
    }

    private fun pollLoop(gen: Int) {
        while (polling && gen == pollGeneration) {
            val baseInterval = if (current.data?.charging == true) POLL_CHARGING_MS else POLL_MS
            var wait = baseInterval
            val st = store()
            val ready = st != null && st.hasIdentity() && st.hasSession() && st.reloginReason() == null
            if (ready && !connectedToUnit && current.state != State.SERVER_KEY) {
                wait = if (readOnce()) {
                    if (current.data?.charging == true) POLL_CHARGING_MS else POLL_MS
                } else {
                    POLL_RETRY_MS
                }
            }
            val until = SystemClock.elapsedRealtime() + wait
            while (polling && gen == pollGeneration && SystemClock.elapsedRealtime() < until) {
                Thread.sleep(1_000)
            }
        }
    }

    /** «Leer ahora» (también al desconectar de Unit). */
    fun readNow(done: ((Boolean) -> Unit)? = null) {
        io.execute {
            val ok = readOnce()
            done?.let { cb -> main.post { cb(ok) } }
        }
    }

    /** Lectura síncrona para alarmas / JobService en segundo plano cuando el proceso arranca en frío. */
    fun readNowBlocking(ctx: Context): Boolean {
        init(ctx.applicationContext)
        return readOnce()
    }

    @Synchronized
    private fun readOnce(): Boolean {
        val ctx = appCtx ?: return false
        if (connectedToUnit) return false
        return try {
            val s = CarCloudSession.readStatus(ctx)
            CarCloud.publish(s)
            val data = CarData(
                socPct = s.socBest(),
                rangeKm = s.evRangeKm(),
                odometerKm = s.odometerKm,
                interiorTempC = s.interiorTempC,
                minBatteryTempC = s.minBatteryTempC,
                batteryThermalRequest = s.batteryThermalRequest,
                chargeRemainMin = s.chargeRemainMin,
                locked = s.locked,
                doorsOpen = (0..3).map { s.doorOpen(it) },
                bootOpen = s.bootOpen,
                tyreBars = (0..3).map { s.tyreBar(it) },
                tyreWarn = (0..3).map { s.tyreWarning(it) },
                charging = s.charging(),
                pluggedIn = s.pluggedIn(),
                maybePlugged = s.pluggedInOrWaiting(),
                chargePowerKw = s.powerKw(),
                carTimeMs = s.carTimeMs,
                dcPlugged = s.dcPlugged(),
                chargeCompleted = s.chargeCompleted == true,
                batteryVoltage = s.batteryVoltage,
                batteryCurrent = s.batteryCurrent,
                speedKmh = s.speedKmh,
                gear = s.gear,
                powerOn = s.powerOn,
                windowsOpen = (0..3).map { s.windowOpen(it) },
                anyWindowOpen = s.anyWindowOpen(),
                climateActive = s.climateActive,
                chargeSignals = "chargeState=${s.chargeState} acInput=${s.acCharge} dcInput=${s.dcCharge} " +
                    "completed=${s.chargeCompleted} remainMin=${s.chargeRemainMin} kW=${s.powerKw()} " +
                    "A=${s.batteryCurrent} V=${s.batteryVoltage} gear=${s.gear} speed=${s.speedKmh} " +
                    "-> plugged=${s.pluggedIn()} charging=${s.charging()} dc=${s.dcPlugged()}",
            )
            val fetchedAt = System.currentTimeMillis()
            runCatching {
                com.headqlink.unit.companion.LastCharge.observe(ctx, data, if (data.carTimeMs > 0L) data.carTimeMs else fetchedAt)
            }
            saveCachedData(ctx, data, fetchedAt)
            publish(current.copy(state = if (connectedToUnit) State.PAUSED_BY_UNIT else State.OK, data = data, fetchedAtMs = fetchedAt, message = "", sessionShaky = false))
            true
        } catch (e: Exception) {
            handleError(e)
            false
        }
    }

    private fun saveCachedData(ctx: Context, d: CarData, fetchedAtMs: Long) {
        runCatching {
            fun numOrNull(v: Double): Any = if (v.isNaN() || v.isInfinite()) JSONObject.NULL else v
            val o = JSONObject()
                .put("fetchedAtMs", fetchedAtMs)
                .put("socPct", numOrNull(d.socPct))
                .put("rangeKm", numOrNull(d.rangeKm))
                .put("odometerKm", numOrNull(d.odometerKm))
                .put("interiorTempC", numOrNull(d.interiorTempC))
                .put("minBatteryTempC", numOrNull(d.minBatteryTempC))
                .put("batteryThermalRequest", d.batteryThermalRequest ?: JSONObject.NULL)
                .put("chargeRemainMin", numOrNull(d.chargeRemainMin))
                .put("locked", d.locked ?: JSONObject.NULL)
                .put("doorsOpen", JSONArray().apply { d.doorsOpen.forEach { put(it ?: JSONObject.NULL) } })
                .put("bootOpen", d.bootOpen ?: JSONObject.NULL)
                .put("tyreBars", JSONArray().apply { d.tyreBars.forEach { put(numOrNull(it)) } })
                .put("tyreWarn", JSONArray().apply { d.tyreWarn.forEach { put(it) } })
                .put("charging", d.charging)
                .put("pluggedIn", d.pluggedIn)
                .put("maybePlugged", d.maybePlugged)
                .put("chargePowerKw", numOrNull(d.chargePowerKw))
                .put("carTimeMs", d.carTimeMs)
                .put("dcPlugged", d.dcPlugged)
                .put("chargeCompleted", d.chargeCompleted)
                .put("batteryVoltage", numOrNull(d.batteryVoltage))
                .put("batteryCurrent", numOrNull(d.batteryCurrent))
                .put("speedKmh", numOrNull(d.speedKmh))
                .put("gear", d.gear ?: JSONObject.NULL)
                .put("powerOn", d.powerOn ?: JSONObject.NULL)
                .put("windowsOpen", JSONArray().apply { d.windowsOpen.forEach { put(it ?: JSONObject.NULL) } })
                .put("anyWindowOpen", d.anyWindowOpen ?: JSONObject.NULL)
                .put("climateActive", d.climateActive ?: JSONObject.NULL)
            ctx.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(K_LAST_DATA, o.toString())
                .apply()
        }
    }

    private fun restoreCachedData(ctx: Context) {
        runCatching {
            val raw = ctx.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE).getString(K_LAST_DATA, null)
                ?: return
            val o = JSONObject(raw)
            fun dbl(k: String) = if (o.isNull(k)) Double.NaN else o.optDouble(k, Double.NaN)
            fun boolOrNull(k: String): Boolean? = if (o.isNull(k)) null else o.optBoolean(k)
            val doorsArr = o.optJSONArray("doorsOpen")
            val doors = (0..3).map { idx ->
                if (doorsArr == null || idx >= doorsArr.length() || doorsArr.isNull(idx)) null
                else doorsArr.optBoolean(idx)
            }
            val barsArr = o.optJSONArray("tyreBars")
            val bars = (0..3).map { idx ->
                if (barsArr == null || idx >= barsArr.length() || barsArr.isNull(idx)) Double.NaN
                else barsArr.optDouble(idx, Double.NaN)
            }
            val warnArr = o.optJSONArray("tyreWarn")
            val warn = (0..3).map { idx ->
                warnArr != null && idx < warnArr.length() && warnArr.optBoolean(idx, false)
            }
            val winsArr = o.optJSONArray("windowsOpen")
            val wins = (0..3).map { idx ->
                if (winsArr == null || idx >= winsArr.length() || winsArr.isNull(idx)) null
                else winsArr.optBoolean(idx)
            }
            val data = CarData(
                socPct = dbl("socPct"),
                rangeKm = dbl("rangeKm"),
                odometerKm = dbl("odometerKm"),
                interiorTempC = dbl("interiorTempC"),
                minBatteryTempC = dbl("minBatteryTempC"),
                batteryThermalRequest = if (o.isNull("batteryThermalRequest")) null else o.optInt("batteryThermalRequest"),
                chargeRemainMin = dbl("chargeRemainMin"),
                locked = boolOrNull("locked"),
                doorsOpen = doors,
                bootOpen = boolOrNull("bootOpen"),
                tyreBars = bars,
                tyreWarn = warn,
                charging = o.optBoolean("charging", false),
                pluggedIn = o.optBoolean("pluggedIn", false),
                maybePlugged = o.optBoolean("maybePlugged", o.optBoolean("pluggedIn", false)),
                chargePowerKw = dbl("chargePowerKw"),
                carTimeMs = o.optLong("carTimeMs", 0L),
                dcPlugged = o.optBoolean("dcPlugged", false),
                chargeCompleted = o.optBoolean("chargeCompleted", false),
                batteryVoltage = dbl("batteryVoltage"),
                batteryCurrent = dbl("batteryCurrent"),
                speedKmh = dbl("speedKmh"),
                gear = if (o.isNull("gear")) null else o.optInt("gear"),
                powerOn = boolOrNull("powerOn"),
                windowsOpen = wins,
                anyWindowOpen = boolOrNull("anyWindowOpen"),
                climateActive = boolOrNull("climateActive"),
            )
            val fetchedAt = o.optLong("fetchedAtMs", 0L)
            if (current.data == null) {
                current = current.copy(data = data, fetchedAtMs = fetchedAt)
            }
        }
    }

    private fun handleError(e: Exception) {
        when (e) {
            is LeapHttps.ServerKeyChangedException -> publish(
                current.copy(
                    state = State.SERVER_KEY,
                    serverKeyFingerprint = e.detail.fingerprint,
                    serverKeyPin = e.detail.pin,
                    message = tr(
                        "El servidor de Leapmotor presenta una clave nueva (huella ${e.detail.fingerprint}). Acéptala solo si te fías.",
                        "Leapmotor server presented a new key (fingerprint ${e.detail.fingerprint}). Accept it only if you trust it.",
                        "Der Leapmotor-Server präsentiert einen neuen Schlüssel (Fingerabdruck ${e.detail.fingerprint}). Nur akzeptieren, wenn vertrauenswürdig.",
                        "O servidor da Leapmotor apresenta uma chave nova (impressão ${e.detail.fingerprint}). Aceita-a apenas se confiares.",
                    ),
                ),
            )
            is LeapApi.SessionExpiredException -> publish(
                current.copy(
                    state = State.EXPIRED,
                    message = tr(
                        "La sesión de Leapmotor caducó: vuelve a entrar.",
                        "Your Leapmotor session expired: please sign in again.",
                        "Die Leapmotor-Sitzung ist abgelaufen: bitte neu anmelden.",
                        "A sessão da Leapmotor expirou: volta a iniciar sessão.",
                    ),
                )
            )
            is CarCloudSession.NotConfiguredException -> refreshMeta()
            else -> publish(current.copy(state = State.ERROR, message = describe(e), sessionShaky = e is LeapApi.SessionShakyException))
        }
    }

    /** Texto cuando el usuario no confirma con huella o código para usar el PIN. */
    fun pinLockedMessage(): String = tr(
            "Desbloquea el móvil (huella o código) para usar el PIN del coche.",
            "Unlock your phone (fingerprint or code) to use the vehicle PIN.",
            "Entsperre dein Handy (Fingerabdruck oder Code), um die Fahrzeug-PIN zu nutzen.",
            "Sblocca il telefono (impronta o codice) per usare il PIN del veicolo.",
            "Desbloqueia o telemóvel (impressão digital ou código) para usar o PIN do carro.",
            "请先解锁手机（指纹或密码）再使用车辆 PIN。",
        )

    fun describe(e: Throwable): String = when (e) {
        is CarCloudStore.PinLockedException -> pinLockedMessage()
        is LeapApi.SessionExpiredException -> tr(
            "Sesión caducada: vuelve a entrar.",
            "Session expired: please sign in again.",
            "Sitzung abgelaufen: bitte neu anmelden.",
            "Sessão expirada: volta a iniciar sessão.",
        )
        is LeapApi.SessionShakyException -> tr(
            "Leapmotor no renueva la sesión ahora mismo; se reintenta solo. Si entraste con esta cuenta en otra app, vuelve a entrar aquí.",
            "Leapmotor isn't renewing the session right now; retrying automatically. If you signed in with this account in another app, sign in here again.",
            "Leapmotor erneuert die Sitzung gerade nicht; es wird automatisch erneut versucht. Wenn du dich mit diesem Konto in einer anderen App angemeldet hast, melde dich hier neu an.",
            "Leapmotor non rinnova la sessione in questo momento; riprova da sola. Se hai effettuato l'accesso con questo account in un'altra app, accedi di nuovo qui.",
            "A Leapmotor não está a renovar a sessão agora; tenta de novo sozinha. Se entraste com esta conta noutra app, volta a iniciar sessão aqui.",
            "Leapmotor 暂时无法续期会话，正在自动重试。如果你在其他应用中登录了此账号，请在这里重新登录。",
        )
        is CarCloudSession.NotConfiguredException -> {
            val raw = e.message.orEmpty()
            val detail = when {
                raw.contains("PIN") -> tr("sin PIN del coche", "no vehicle PIN", "keine Fahrzeug-PIN", "nessun PIN del veicolo", "sem PIN do carro")
                raw.contains("coche") -> tr("sin coche elegido", "no vehicle selected", "kein Fahrzeug gewählt", "nessun veicolo selezionato", "sem carro escolhido")
                raw.contains("sesión") -> tr("sin sesión", "not signed in", "nicht angemeldet", "accesso non effettuato", "sem sessão")
                raw.contains("certificado") -> tr("sin certificado de cliente", "no client certificate", "kein Client-Zertifikat", "nessun certificato client", "sem certificado de cliente")
                else -> raw
            }
            tr("Falta configurar: $detail", "Setup required: $detail", "Einrichtung fehlt: $detail", "Configurazione necessaria: $detail", "Falta configurar: $detail")
        }
        is LeapApi.ApiException -> if (e.apiCode == LeapApi.BAD_CREDENTIALS_CODE) tr(
            "Leapmotor rechaza el correo o la contraseña. Compruébalos en la app oficial y no repitas muchas veces: Leapmotor limita los intentos.",
            "Leapmotor rejects the email or password. Check them in the official app and don't retry many times: Leapmotor limits attempts.",
            "Leapmotor lehnt E-Mail oder Passwort ab. Prüfe sie in der offiziellen App und versuche es nicht oft hintereinander: Leapmotor begrenzt die Versuche.",
            "Leapmotor rifiuta l'e-mail o la password. Controllale nell'app ufficiale e non riprovare molte volte: Leapmotor limita i tentativi.",
            "A Leapmotor rejeita o e-mail ou a palavra-passe. Confirma-os na app oficial e não repitas muitas vezes: a Leapmotor limita as tentativas.",
            "Leapmotor 拒绝了邮箱或密码。请在官方应用中核对，不要反复重试：Leapmotor 会限制尝试次数。",
        ) else if (e.serverMessage.trim().equals("Error occurred", ignoreCase = true)) tr(
            "Leapmotor no admite ahora el inicio de sesión (suele pasar tras varios intentos seguidos). Espera un rato y prueba una sola vez.",
            "Leapmotor isn't accepting the sign-in right now (this usually follows several attempts in a row). Wait a while and try just once.",
            "Leapmotor nimmt die Anmeldung gerade nicht an (meist nach mehreren Versuchen hintereinander). Warte eine Weile und versuche es nur einmal.",
            "Leapmotor ora non accetta l'accesso (di solito succede dopo più tentativi di fila). Aspetta un po' e riprova una sola volta.",
            "A Leapmotor não aceita agora o início de sessão (costuma acontecer após várias tentativas seguidas). Espera um pouco e tenta uma só vez.",
            "Leapmotor 目前不接受登录（通常是连续多次尝试之后）。请稍等一会儿，只再试一次。",
        ) else e.serverMessage.ifBlank {
            tr("Error de la nube de Leapmotor", "Leapmotor Cloud error", "Leapmotor-Cloud-Fehler", "Errore di Leapmotor Cloud", "Erro da nuvem Leapmotor")
        }.let { base ->
            // Sin código de Leapmotor («No message available» de la pasarela): el HTTP dice si es una ruta que no existe
            // (404) o un fallo del servidor (5xx); sin él, el informe de diagnóstico no lo distingue.
            if (e.apiCode == -1 && e.httpCode != 200) "$base (HTTP ${e.httpCode})" else base
        }
        is java.security.GeneralSecurityException -> tr(
            "Certificado o clave no válidos (${e.javaClass.simpleName})",
            "Invalid certificate or key (${e.javaClass.simpleName})",
            "Ungültiges Zertifikat oder ungültiger Schlüssel (${e.javaClass.simpleName})",
            "Certificado ou chave inválidos (${e.javaClass.simpleName})",
        )
        is java.io.IOException -> tr(
            "Sin conexión con la nube de Leapmotor",
            "No connection to Leapmotor Cloud",
            "Keine Verbindung zur Leapmotor-Cloud",
            "Sem ligação à nuvem da Leapmotor",
        )
        else -> e.javaClass.simpleName
    }

    // ------------------------------------------------------------------ certificado

    sealed class ImportResult {
        object Ok : ImportResult()
        object NeedsPassword : ImportResult()
        object WrongPassword : ImportResult()
        data class Failed(val why: String) : ImportResult()
    }

    /** files: (nombre, bytes) elegidos en el selector (el .crt y el .key juntos, o un .p12/.pfx). */
    fun importCertificate(files: List<Pair<String, ByteArray>>, password: CharArray?, done: (ImportResult) -> Unit) {
        io.execute {
            val result = try {
                val picked = files.map { LeapTls.Picked(it.first, it.second) }
                val id = LeapTls.parse(picked, password)
                store()?.saveIdentity(id) ?: throw IllegalStateException("no context")
                CarCloud.settingsChanged()
                ImportResult.Ok
            } catch (e: LeapTls.ImportException) {
                when (e.kind) {
                    LeapTls.ImportException.Kind.NEEDS_PASSWORD -> ImportResult.NeedsPassword
                    LeapTls.ImportException.Kind.WRONG_PASSWORD -> ImportResult.WrongPassword
                    LeapTls.ImportException.Kind.NO_KEY -> ImportResult.Failed(
                        tr(
                            "Falta la clave privada (.key). Elige el .crt y el .key a la vez.",
                            "Private key (.key) is missing. Select both .crt and .key together.",
                            "Privater Schlüssel (.key) fehlt. Bitte .crt und .key gleichzeitig auswählen.",
                            "Falta a chave privada (.key). Seleciona o .crt e o .key ao mesmo tempo.",
                        )
                    )
                    LeapTls.ImportException.Kind.NO_CERT -> ImportResult.Failed(
                        tr(
                            "Falta el certificado (.crt). Elige el .crt y el .key a la vez.",
                            "Certificate (.crt) is missing. Select both .crt and .key together.",
                            "Zertifikat (.crt) fehlt. Bitte .crt und .key gleichzeitig auswählen.",
                            "Falta o certificado (.crt). Seleciona o .crt e o .key ao mesmo tempo.",
                        )
                    )
                    LeapTls.ImportException.Kind.MISMATCH -> ImportResult.Failed(
                        tr(
                            "El certificado y la clave no son pareja.",
                            "The certificate and private key do not match.",
                            "Zertifikat und privater Schlüssel passen nicht zusammen.",
                            "O certificado e a chave privada não correspondem.",
                        )
                    )
                    LeapTls.ImportException.Kind.TOO_BIG -> ImportResult.Failed(
                        tr(
                            "El fichero es demasiado grande para ser un certificado.",
                            "File is too large to be a certificate.",
                            "Datei ist zu groß für ein Zertifikat.",
                            "O ficheiro é demasiado grande para ser um certificado.",
                        )
                    )
                    else -> ImportResult.Failed(
                        tr(
                            "Formato no reconocido (${e.kind}).",
                            "Unrecognized format (${e.kind}).",
                            "Unbekanntes Format (${e.kind}).",
                            "Formato não reconhecido (${e.kind}).",
                        )
                    )
                }
            } catch (e: Exception) {
                ImportResult.Failed(describe(e))
            } finally {
                password?.fill('\u0000')
            }
            main.post {
                refreshMeta()
                done(result)
            }
        }
    }

    // ------------------------------------------------------------------ cuenta

    fun login(email: String, password: String, done: (Result<List<Vehicle>>) -> Unit) {
        val ctx = appCtx ?: return
        io.execute {
            val r = runCatching {
                CarCloudSession.login(ctx, email, password).map { Vehicle(it.vin, it.carType ?: "", it.nickName ?: "") }
            }
            r.exceptionOrNull()?.let { if (it is Exception) handleError(it) }
            main.post {
                refreshMeta()
                done(r)
                if (r.isSuccess) readNow()
            }
        }
    }

    fun vehicles(done: (Result<List<Vehicle>>) -> Unit) {
        val ctx = appCtx ?: return
        io.execute {
            val r = runCatching { CarCloudSession.vehicles(ctx).map { Vehicle(it.vin, it.carType ?: "", it.nickName ?: "") } }
            main.post { done(r) }
        }
    }

    fun chooseVehicle(v: Vehicle, done: (Result<Unit>) -> Unit) {
        val ctx = appCtx ?: return
        io.execute {
            val r = runCatching {
                val match = CarCloudSession.vehicles(ctx).firstOrNull { it.vin == v.vin }
                    ?: throw IllegalStateException("coche no encontrado")
                CarCloudSession.chooseVehicle(ctx, match)
            }
            if (r.isSuccess) {
                ctx.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE).edit().clear().apply()
                CarCloudImageStore.clearMemoryCache()
            }
            main.post {
                if (r.isSuccess) {
                    publish(current.copy(state = State.WAITING, data = null, fetchedAtMs = 0L, message = ""))
                } else {
                    refreshMeta()
                }
                done(r)
                if (r.isSuccess) readNow()
            }
        }
    }

    fun activeVin(ctx: Context): String = CarCloudSession.activeVin(ctx)

    fun activeVinTail(ctx: Context): String = CarCloudSession.vinTail(ctx)

    fun activeCarType(ctx: Context): String = CarCloudSession.activeCarType(ctx)

    fun cachedCarImage(ctx: Context, data: CarData?): android.graphics.Bitmap? {
        val vin = CarCloudSession.activeVin(ctx)
        return CarCloudImageStore.getCachedBitmapIfReady(vin, data)
    }

    fun loadCarImage(ctx: Context, data: CarData?, done: (android.graphics.Bitmap?) -> Unit) {
        val app = ctx.applicationContext
        val vin = CarCloudSession.activeVin(app)
        if (vin.isBlank()) {
            main.post { done(null) }
            return
        }
        val cached = CarCloudImageStore.getCachedBitmapIfReady(vin, data)
        if (cached != null) {
            main.post { done(cached) }
            return
        }
        io.execute {
            val bmp = CarCloudImageStore.getOrFetchBitmap(app, vin, data)
            main.post { done(bmp) }
        }
    }

    fun refreshCarImage(ctx: Context, data: CarData?, done: (android.graphics.Bitmap?) -> Unit) {
        val app = ctx.applicationContext
        val vin = CarCloudSession.activeVin(app)
        if (vin.isBlank()) {
            main.post { done(null) }
            return
        }
        io.execute {
            CarCloudImageStore.clearCacheForVin(app, vin)
            val bmp = CarCloudImageStore.getOrFetchBitmap(app, vin, data)
            main.post { done(bmp) }
        }
    }

    /** The car's model as the cloud names it («C10», «B10»…), or "". */
    fun carType(ctx: Context): String = runCatching { CarCloudStore(ctx).carType() }.getOrDefault("")

    /** Blocking (background thread): the official picture of the car in its current state, or null. */
    fun carImageBlocking(ctx: Context, data: CarData?): android.graphics.Bitmap? = runCatching {
        val vin = CarCloudSession.activeVin(ctx.applicationContext)
        if (vin.isBlank()) null else CarCloudImageStore.getOrFetchBitmap(ctx.applicationContext, vin, data)
    }.getOrNull()

    fun bundledCarPhoto(ctx: Context, modelKey: String): android.graphics.Bitmap? =
        CarCloudImageStore.loadBundledModelPhoto(ctx, modelKey)

    /** ¿Mandar una orden con el PIN guardado pide antes la huella o el código del móvil? */
    fun pinNeedsUser(ctx: Context): Boolean = runCatching { CarCloudStore(ctx).pinNeedsUser() }.getOrDefault(false)

    /** ¿Este móvil guarda el PIN sin huella porque la clave con huella no le funciona? (#142, #146) */
    fun pinUserLockOff(ctx: Context): Boolean = runCatching { CarCloudStore(ctx).pinUserLockOff() }.getOrDefault(false)

    /** ¿Guardar el PIN pide antes la huella o el código del móvil? */
    fun savingPinNeedsUser(ctx: Context): Boolean = runCatching { CarCloudStore(ctx).savingPinNeedsUser() }.getOrDefault(false)

    /** ¿Se puede abrir ya el PIN (el usuario desbloqueó el móvil hace poco)? También pasa un PIN antiguo a la clave nueva. */
    fun pinOpenNow(ctx: Context): Boolean = runCatching { CarCloudStore(ctx).pin(); true }.getOrDefault(false)

    /** Why the last [savePin] or [savePinWithoutUserLock] failed (exception class and message), for the session log. */
    @Volatile var lastPinError: String = ""
        private set

    fun savePin(pin: String): Boolean {
        val st = store() ?: return false
        if (!pin.matches(Regex("[0-9]{4,12}"))) return false
        val r = runCatching { st.savePin(pin) }
        lastPinError = r.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message.orEmpty().take(120)}" }.orEmpty()
        return r.isSuccess.also { refreshMeta() }
    }

    /**
     * Saves the PIN like 0.2.38 did (encrypted, no fingerprint) when this phone can't confirm the user or its
     * Keystore refuses the fingerprint-bound key (#142, #146). Remembered for this phone.
     */
    fun savePinWithoutUserLock(pin: String): Boolean {
        val st = store() ?: return false
        if (!pin.matches(Regex("[0-9]{4,12}"))) return false
        val r = runCatching { st.savePinWithoutUserLock(pin) }
        lastPinError = r.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message.orEmpty().take(120)}" }.orEmpty()
        return r.isSuccess.also { refreshMeta() }
    }

    fun acceptServerKey(done: () -> Unit) {
        val pin = current.serverKeyPin
        if (pin.isNotBlank()) store()?.acceptPin(pin)
        publish(current.copy(state = State.WAITING, serverKeyPin = "", serverKeyFingerprint = ""))
        CarCloud.settingsChanged()
        readNow { done() }
    }

    fun logout() {
        val ctx = appCtx ?: return
        io.execute {
            CarCloudSession.logout(ctx)
            ctx.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE).edit().clear().apply()
            main.post {
                publish(current.copy(data = null, fetchedAtMs = 0))
                refreshMeta()
            }
        }
    }

    // ------------------------------------------------------------------ órdenes (siempre por la cuenta)

    enum class Order { LOCK, UNLOCK, TRUNK_OPEN, TRUNK_CLOSE, CLIMATE_ON, CLIMATE_OFF, DEFROST, FIND, CABLE_UNLOCK, WINDOWS_OPEN, WINDOWS_CLOSE }

    enum class ClimateMode { AUTO, COLD, HEAT }

    /** Ventanillas: apertura por defecto (ventilar, ~20 %). */
    const val WINDOW_VENT_PCT = 20

    data class CarPosition(val lat: Double, val lon: Double, val signed: Boolean, val dataMs: Long) {
        fun near(phoneLat: Double, phoneLon: Double): DoubleArray =
            LeapStatus.Position(lat, lon, signed).near(phoneLat, phoneLon)
    }

    data class ParsedCommand(
        val order: Order,
        val tempC: Int,
        val mode: ClimateMode,
        val label: String,
        val needsConfirm: Boolean,
        val openPct: Int = WINDOW_VENT_PCT,
    )

    private fun toJavaMode(m: ClimateMode): CarCommand.Mode = when (m) {
        ClimateMode.COLD -> CarCommand.Mode.COLD
        ClimateMode.HEAT -> CarCommand.Mode.HEAT
        ClimateMode.AUTO -> CarCommand.Mode.AUTO
    }

    private fun fromJavaMode(m: CarCommand.Mode?): ClimateMode = when (m) {
        CarCommand.Mode.COLD -> ClimateMode.COLD
        CarCommand.Mode.HEAT -> ClimateMode.HEAT
        else -> ClimateMode.AUTO
    }

    fun isSessionExpired(ctx: Context): Boolean = runCatching {
        val st = CarCloudStore(ctx)
        st.hasIdentity() && st.hasSession() && st.reloginReason() != null
    }.getOrDefault(false)

    fun canPollStatus(ctx: Context): Boolean = runCatching {
        val st = CarCloudStore(ctx)
        val saved = st.session()
        st.hasIdentity() && st.hasSession() && st.reloginReason() == null && !saved?.vin.isNullOrEmpty()
    }.getOrDefault(false)

    fun canSendOrders(ctx: Context): Boolean = runCatching {
        val st = CarCloudStore(ctx)
        val saved = st.session()
        st.hasIdentity() && st.hasSession() && st.reloginReason() == null && !saved?.vin.isNullOrEmpty() && st.hasPin()
    }.getOrDefault(false)

    fun isT03(ctx: Context): Boolean = runCatching {
        CarCloudStore.isT03(CarCloudStore(ctx).carType())
    }.getOrDefault(false)

    fun send(
        order: Order,
        tempC: Int = CarCommand.TEMP_DEFAULT,
        mode: ClimateMode = ClimateMode.AUTO,
        openPct: Int = WINDOW_VENT_PCT,
        done: (Result<Boolean>) -> Unit,
    ) {
        val ctx = appCtx ?: return
        io.execute {
            val cmd = CarCommand(CarCommand.Kind.valueOf(order.name), tempC, toJavaMode(mode), openPct)
            val r = runCatching { CarCloudSession.command(ctx, cmd) }
            r.exceptionOrNull()?.let { if (it is LeapHttps.ServerKeyChangedException || it is LeapApi.SessionExpiredException) handleError(it as Exception) }
            main.post {
                done(r)
                // Tras una orden confirmada, una lectura para ver el resultado (solo si no manda Unit).
                if (r.getOrNull() == true && !connectedToUnit) main.postDelayed({ readNow() }, 4_000)
            }
        }
    }

    @Throws(Exception::class)
    fun sendSync(
        ctx: Context,
        order: Order,
        tempC: Int = CarCommand.TEMP_DEFAULT,
        mode: ClimateMode = ClimateMode.AUTO,
        openPct: Int = WINDOW_VENT_PCT,
    ): Boolean {
        val cmd = CarCommand(CarCommand.Kind.valueOf(order.name), tempC, toJavaMode(mode), openPct)
        return try {
            CarCloudSession.command(ctx.applicationContext, cmd)
        } catch (e: Exception) {
            if (e is LeapHttps.ServerKeyChangedException || e is LeapApi.SessionExpiredException) handleError(e)
            throw e
        }
    }

    fun readLockedSync(ctx: Context): Boolean? = runCatching {
        CarCloudSession.readStatus(ctx.applicationContext).locked
    }.getOrNull()

    fun readPosition(ctx: Context, done: (Result<CarPosition?>) -> Unit) {
        val app = ctx.applicationContext
        io.execute {
            val r = runCatching {
                val f = CarCloudSession.readPosition(app)
                if (f == null) null else CarPosition(f.position.lat, f.position.lon, f.position.signed, f.dataMs)
            }
            r.exceptionOrNull()?.let { if (it is LeapHttps.ServerKeyChangedException || it is LeapApi.SessionExpiredException) handleError(it as Exception) }
            main.post { done(r) }
        }
    }

    fun parseVoiceCommand(
        spoken: String?,
        defTemp: Int = CarCommand.TEMP_DEFAULT,
        defMode: ClimateMode = ClimateMode.AUTO,
    ): ParsedCommand? {
        val cmd = CarCommand.parse(spoken, defTemp, toJavaMode(defMode)) ?: return null
        return ParsedCommand(
            order = Order.valueOf(cmd.kind.name),
            tempC = cmd.tempC,
            mode = fromJavaMode(cmd.mode),
            label = cmd.label(),
            needsConfirm = cmd.needsConfirm(),
            openPct = cmd.openPct,
        )
    }

    fun orderLabel(
        order: Order,
        tempC: Int = CarCommand.TEMP_DEFAULT,
        mode: ClimateMode = ClimateMode.AUTO,
        openPct: Int = WINDOW_VENT_PCT,
    ): String = CarCommand(CarCommand.Kind.valueOf(order.name), tempC, toJavaMode(mode), openPct).label()

    fun orderNeedsConfirm(order: Order): Boolean =
        CarCommand(CarCommand.Kind.valueOf(order.name)).needsConfirm()
}
