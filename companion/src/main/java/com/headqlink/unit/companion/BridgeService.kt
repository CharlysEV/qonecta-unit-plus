package com.headqlink.unit.companion

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.headqlink.unit.bridge.BridgeClientSession
import com.headqlink.unit.bridge.BridgeConstants
import com.headqlink.unit.bridge.BridgeCrypto
import com.headqlink.unit.bridge.BridgeMessage
import com.headqlink.unit.companion.CompanionI18n.tr
import kotlin.concurrent.thread

/**
 * Servicio en primer plano que busca el coche y mantiene la conexión con Qonecta Unit.
 * Lo arranca la pantalla del Companion o, solo, el sistema cuando el coche aparece por Bluetooth
 * ([CarPresenceService]).
 */
class BridgeService : Service() {

    companion object {
        /** Failed tries with the car's Bluetooth on before telling the driver to open Qonecta Unit+ (#157). */
        private const val UNIT_SILENT_HINT_AFTER = 3
        private const val ACTION_START = "start"
        private const val ACTION_BT_TRIGGER = "bt_trigger"
        private const val ACTION_RECONNECT = "reconnect"
        private const val ACTION_PAIR = "pair"
        private const val ACTION_STOP = "stop"
        private const val ACTION_FETCH_LOGS = "fetch_logs"
        private const val EXTRA_CODE = "code"
        /** Local reasons (never sent by the car) for the encrypted-bridge outcomes. */
        private const val TUNNEL_UNSUPPORTED = "local_tunnel_unsupported"
        private const val CAR_KEY_CHANGED = "local_car_key_changed"
        private const val CHANNEL = "conexion_coche"
        private const val NOTIF_ID = 1
        private const val BT_TRIGGER_SCAN_WINDOW_MS = 120_000L
        private const val MANUAL_SCAN_WINDOW_MS = 90_000L
        private const val PAIR_SCAN_WINDOW_MS = 120_000L
        private const val POST_DISCONNECT_GRACE_MS = 15_000L

        @Volatile
        private var runningInstance: BridgeService? = null

        fun start(ctx: Context) = launch(ctx, Intent(ctx, BridgeService::class.java).setAction(ACTION_START))

        fun startOnCarBluetooth(ctx: Context) =
            launch(ctx, Intent(ctx, BridgeService::class.java).setAction(ACTION_BT_TRIGGER), quietOnFailure = true)

        fun onCarBluetoothDisconnected(@Suppress("UNUSED_PARAMETER") ctx: Context) {
            runningInstance?.handleCarBtDisconnected()
        }

        /** Reinicia en caliente el transporte activo (por ejemplo al desmarcar Wi-Fi para quedar en Solo Bluetooth). */
        fun reconnectNow(ctx: Context) = launch(ctx, Intent(ctx, BridgeService::class.java).setAction(ACTION_RECONNECT))

        fun pair(ctx: Context, code: String) =
            launch(ctx, Intent(ctx, BridgeService::class.java).setAction(ACTION_PAIR).putExtra(EXTRA_CODE, code))

        fun stop(ctx: Context) {
            runCatching { ctx.startService(Intent(ctx, BridgeService::class.java).setAction(ACTION_STOP)) }
        }

        @Volatile
        private var activeClientSession: BridgeClientSession? = null

        @Volatile
        private var lastSentPhoneBatteryPct: Int = -1

        @Volatile
        private var lastSentPhoneBatteryCharging: Boolean = false

        fun pushPhoneBatteryToCar(context: Context, force: Boolean = false) {
            val client = activeClientSession ?: return
            if (client.channel.isClosed) return
            val appCtx = context.applicationContext
            val bi = runCatching {
                appCtx.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
            }.getOrNull() ?: return
            val level = bi.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
            val scale = bi.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100)
            if (level < 0 || scale <= 0) return
            val pct = ((level * 100f) / scale).toInt().coerceIn(0, 100)
            val status = bi.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
            val plugged = bi.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0)
            val charging = plugged != 0 ||
                status == android.os.BatteryManager.BATTERY_STATUS_CHARGING ||
                status == android.os.BatteryManager.BATTERY_STATUS_FULL
            if (!force && pct == lastSentPhoneBatteryPct && charging == lastSentPhoneBatteryCharging) return
            lastSentPhoneBatteryPct = pct
            lastSentPhoneBatteryCharging = charging
            thread(name = "qonecta-push-phone-bat", isDaemon = true) {
                runCatching {
                    val pb = org.json.JSONObject()
                        .put("pct", pct)
                        .put("charging", charging)
                    val payload = org.json.JSONObject()
                        .put("ts", System.currentTimeMillis())
                        .put("phoneBattery", pb)
                    client.sendTelemetry(payload.toString())
                }
            }
        }

        private val emuPadExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r, "qonecta-emu-pad-tx").apply { isDaemon = true }
        }

        /** Envía en baja latencia la máscara de botones de mando Xbox/PS/8BitDo/táctil al emulador del coche. */
        fun sendEmuPad(
            player: Int,
            mask: Int,
            active: Boolean = true,
            deviceName: String = "",
        ): Boolean {
            val client = activeClientSession ?: return false
            if (client.channel.isClosed) return false
            emuPadExecutor.execute {
                runCatching { client.sendEmuPad(player, mask, active, deviceName) }
            }
            return true
        }

        @Volatile
        private var lastAutoLogFetchAtMs: Long = 0L

        /**
         * Dispara una sincronización en segundo plano del log del coche al finalizar un viaje
         * (p.ej. al pasar a P tras conducir ≥ 0,2 km), con enfriamiento mínimo de 60 s.
         */
        fun triggerTripEndLogSync(context: Context, reason: String = "trip_end") {
            val now = System.currentTimeMillis()
            if (now - lastAutoLogFetchAtMs < 60_000L) return
            val client = activeClientSession ?: return
            if (client.channel.isClosed) return
            lastAutoLogFetchAtMs = now
            val appCtx = context.applicationContext
            thread(name = "qonecta-trip-end-logs", isDaemon = true) {
                runCatching { Thread.sleep(1_500L) }
                if (activeClientSession !== client || client.channel.isClosed) return@thread
                requestUnitLogs(appCtx, maxLines = 800, reason = reason) { res ->
                    res.onSuccess { (file, msg) ->
                        CompanionLogStore.appendSessionEvent(
                            appCtx,
                            "Auto-sync logs ($reason): ${file.name} (${msg.logText.length} chars)",
                        )
                        android.util.Log.i("BridgeService", "Auto-sync logs ($reason): ${file.name} (${msg.logText.length} chars)")
                    }.onFailure { err ->
                        android.util.Log.w("BridgeService", "Auto-sync logs ($reason) falló: ${err.message}")
                    }
                }
            }
        }

        /**
         * Envía inmediatamente al coche (Qonecta Unit) las tarifas configuradas en el móvil
         * (electricidad en casa CA, carga rápida CC, gasolina, diésel y modo REEV) así como los viajes
         * eliminados u ocultos por privacidad.
         */
        fun pushPreferencesAndTripsToCar(context: Context) {
            val appCtx = context.applicationContext
            thread(name = "qonecta-push-prefs", isDaemon = true) {
                val client = activeClientSession ?: return@thread
                if (client.channel.isClosed) return@thread
                runCatching {
                    val prefs = appCtx.getSharedPreferences("companion_vehicle_state", Context.MODE_PRIVATE)
                    val deletedArr = org.json.JSONArray()
                    prefs.getString("deleted_trip_ids_csv", "").orEmpty()
                        .split(',').mapNotNull { it.trim().toLongOrNull() }
                        .forEach { deletedArr.put(it) }
                    val hiddenArr = org.json.JSONArray()
                    prefs.getString("hidden_trip_ids_csv", "").orEmpty()
                        .split(',').mapNotNull { it.trim().toLongOrNull() }
                        .forEach { hiddenArr.put(it) }
                    val unhiddenArr = org.json.JSONArray()
                    prefs.getString("unhidden_trip_ids_csv", "").orEmpty()
                        .split(',').mapNotNull { it.trim().toLongOrNull() }
                        .forEach { unhiddenArr.put(it) }

                    val pricingObj = org.json.JSONObject()
                        .put("homeElecEurKwh", prefs.getFloat("pricing_home_elec_eur", 0.16f).toDouble())
                        .put("dcFastElecEurKwh", prefs.getFloat("pricing_dc_fast_elec_eur", 0.42f).toDouble())
                        .put("gasolineEurLiter", prefs.getFloat("pricing_gasoline_eur", 1.62f).toDouble())
                        .put("dieselEurLiter", prefs.getFloat("pricing_diesel_eur", 1.52f).toDouble())
                        .put("tariffMode", prefs.getInt("pricing_active_tariff_mode", 0))
                        .put("isReevMode", prefs.getBoolean("pricing_is_reev_mode", false))
                        .put("updatedAtMs", prefs.getLong("pricing_updated_at_ms", 0L))

                    val payload = org.json.JSONObject()
                        .put("ts", System.currentTimeMillis())
                        .put("deletedTripIds", deletedArr)
                        .put("hiddenTripIds", hiddenArr)
                        .put("unhiddenTripIds", unhiddenArr)
                        .put("replaceHiddenSet", true)
                        .put("pricing", pricingObj)
                    val chargerCfg = com.headqlink.unit.bridge.ChargerPreferences.Config.fromJsonString(
                        prefs.getString("charger_prefs_json", null),
                    )
                    if (chargerCfg.updatedAtMs > 0L) {
                        payload.put("chargerPrefs", chargerCfg.toJson())
                    }
                    payload.put("navApp", CompanionPrefs(appCtx).preferredNavApp)
                    client.sendTelemetry(payload.toString())
                }
            }
        }

        /**
         * Envía un destino compartido (desde Google Maps / WhatsApp / Companion) al planificador EV del C10.
         * Si el coche no está conectado en este instante, lo guarda en cola y lo envía en cuanto reconecte.
         */
        fun sendPlanDestinationToCar(
            context: Context,
            name: String,
            query: String,
            lat: Double = Double.NaN,
            lon: Double = Double.NaN,
        ): Boolean {
            val appCtx = context.applicationContext
            val destObj = org.json.JSONObject().apply {
                put("name", name)
                put("query", query)
                if (!lat.isNaN() && !lon.isNaN()) {
                    put("lat", lat)
                    put("lon", lon)
                }
            }
            val payload = org.json.JSONObject()
                .put("ts", System.currentTimeMillis())
                .put("planDestination", destObj)
                .toString()
            val client = activeClientSession
            if (client != null && !client.channel.isClosed) {
                thread(name = "qonecta-push-dest", isDaemon = true) {
                    runCatching { client.sendTelemetry(payload) }
                }
                return true
            }
            // Guardar en cola para enviarlo al instante en el próximo arranque del C10
            appCtx.getSharedPreferences("companion_vehicle_state", Context.MODE_PRIVATE)
                .edit()
                .putString("pending_plan_dest_json", payload)
                .apply()
            return false
        }

        /**
         * Envía ajustes al coche «desde el sofá» (Home Assistant, IPTV M3U, color 3D y color barra lateral).
         */
        fun sendConfigSyncToCar(
            context: Context,
            haUrl: String? = null,
            haToken: String? = null,
            customIptvUrl: String? = null,
            car3dColor: String? = null,
            extendedRailColorHex: String? = null,
            customRadioM3uUrl: String? = null,
        ): Boolean {
            val cfg = org.json.JSONObject()
            if (!haUrl.isNullOrBlank()) cfg.put("haUrl", haUrl.trim())
            if (!haToken.isNullOrBlank()) cfg.put("haToken", haToken.trim())
            if (customIptvUrl != null) cfg.put("customIptvUrl", customIptvUrl.trim())
            if (customRadioM3uUrl != null) cfg.put("customRadioM3uUrl", customRadioM3uUrl.trim())
            if (!car3dColor.isNullOrBlank()) cfg.put("car3dColor", car3dColor.trim())
            if (extendedRailColorHex != null) cfg.put("extendedRailColorHex", extendedRailColorHex.trim())
            if (cfg.length() == 0) return false

            val payload = org.json.JSONObject()
                .put("ts", System.currentTimeMillis())
                .put("configSync", cfg)
                .toString()
            val client = activeClientSession
            if (client != null && !client.channel.isClosed) {
                thread(name = "qonecta-push-config", isDaemon = true) {
                    runCatching { client.sendTelemetry(payload) }
                }
                return true
            }
            context.applicationContext.getSharedPreferences("companion_vehicle_state", Context.MODE_PRIVATE)
                .edit()
                .putString("pending_config_sync_json", payload)
                .apply()
            return false
        }

        /**
         * Enriquecimiento opcional Cloud → C10 3D: empuja puertas, maletero, presiones TPMS y odómetro
         * al modelo 3D del coche mientras el puente está conectado.
         */
        fun pushCloudEnrichToCar(ctx: Context, carData: com.headqlink.unit.companion.cloud.CompanionCloud.CarData?) {
            // Sin datos de la nube, al menos la foto del coche (la propia del conductor, si la puso).
            val d = carData ?: run { pushCarPictureNow(ctx); return }
            val client = activeClientSession ?: return
            if (client.channel.isClosed) return
            val app = ctx.applicationContext
            thread(name = "qonecta-push-cloud-enrich", isDaemon = true) {
                runCatching {
                    val ce = org.json.JSONObject()
                    val carType = com.headqlink.unit.companion.cloud.CompanionCloud.carType(app)
                    if (carType.isNotBlank()) ce.put("carModel", carType)
                    val doorsArr = org.json.JSONArray()
                    for (i in 0..3) doorsArr.put(d.doorsOpen.getOrNull(i) == true)
                    ce.put("doors", doorsArr)
                    ce.put("boot", d.bootOpen == true)
                    val barArr = org.json.JSONArray()
                    val warnArr = org.json.JSONArray()
                    val tempArr = org.json.JSONArray()
                    for (i in 0..3) {
                        val b = d.tyreBars.getOrElse(i) { Double.NaN }
                        barArr.put(if (b.isNaN()) org.json.JSONObject.NULL else b)
                        warnArr.put(d.tyreWarn.getOrElse(i) { false })
                        tempArr.put(org.json.JSONObject.NULL)
                    }
                    ce.put("tyresBar", barArr)
                    ce.put("tyresWarn", warnArr)
                    ce.put("tyresTempC", tempArr)
                    if (!d.odometerKm.isNaN()) ce.put("odometerKm", d.odometerKm)
                    if (!d.minBatteryTempC.isNaN() && d.minBatteryTempC in -40.0..95.0) {
                        ce.put("batTempMinC", d.minBatteryTempC)
                    }
                    if (!d.interiorTempC.isNaN() && d.interiorTempC in -30.0..70.0) {
                        ce.put("interiorTempC", d.interiorTempC)
                    }
                    if (!d.chargePowerKw.isNaN() && d.chargePowerKw in -250.0..250.0) {
                        ce.put("powerKw", d.chargePowerKw)
                    }
                    if (!d.chargeRemainMin.isNaN() && d.chargeRemainMin > 0.0 && d.chargeRemainMin < 3000.0) {
                        ce.put("chargeEtaMin", d.chargeRemainMin.toInt())
                    }
                    val payload = org.json.JSONObject()
                        .put("ts", System.currentTimeMillis())
                        .put("cloudEnrich", ce)
                    client.sendTelemetry(payload.toString())
                }
                runCatching { pushCarPhoto(app, d, client) }
            }
        }

        @Volatile private var lastPhotoHash = ""
        @Volatile private var lastPhotoClient: Any? = null

        /** La foto del coche al coche ya (al ponerla o quitarla en «Mi coche»), con o sin datos de la nube. */
        fun pushCarPictureNow(ctx: Context) {
            val client = activeClientSession ?: return
            if (client.channel.isClosed) return
            val app = ctx.applicationContext
            thread(name = "qonecta-push-car-photo", isDaemon = true) {
                runCatching { pushCarPhoto(app, com.headqlink.unit.companion.cloud.CompanionCloud.current.data, client) }
            }
        }

        /**
         * The car's picture, once per connection and again only when it changes (doors, windows…): the driver's own
         * photo (OwnCarPhoto) if they chose one, else the official one from the cloud. Without either, a «clear» so the
         * Unit drops an own photo that was removed here (it keeps an official one).
         */
        private fun pushCarPhoto(
            app: Context,
            d: com.headqlink.unit.companion.cloud.CompanionCloud.CarData?,
            client: BridgeClientSession,
        ) {
            val own = OwnCarPhoto.inUse(app)
            val src = (if (own) OwnCarPhoto.load(app) else d?.let { com.headqlink.unit.companion.cloud.CompanionCloud.carImageBlocking(app, it) })
            if (src == null) {
                if (lastPhotoHash == "clear" && client === lastPhotoClient) return
                client.sendTelemetry(
                    org.json.JSONObject().put("ts", System.currentTimeMillis())
                        .put("carPhoto", org.json.JSONObject().put("clear", true)).toString(),
                )
                lastPhotoHash = "clear"
                lastPhotoClient = client
                return
            }
            val maxW = 900
            val bmp = if (src.width > maxW) {
                android.graphics.Bitmap.createScaledBitmap(src, maxW, (src.height.toLong() * maxW / src.width).toInt().coerceAtLeast(1), true)
            } else {
                src
            }
            val out = java.io.ByteArrayOutputStream()
            @Suppress("DEPRECATION")
            val fmt = if (android.os.Build.VERSION.SDK_INT >= 30) android.graphics.Bitmap.CompressFormat.WEBP_LOSSY
            else android.graphics.Bitmap.CompressFormat.WEBP
            if (!bmp.compress(fmt, 88, out)) return
            val bytes = out.toByteArray()
            val hash = java.security.MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
            if (hash == lastPhotoHash && client === lastPhotoClient) return
            val payload = org.json.JSONObject()
                .put("ts", System.currentTimeMillis())
                .put("carPhoto", org.json.JSONObject()
                    .put("model", com.headqlink.unit.companion.cloud.CompanionCloud.carType(app))
                    .put("hash", hash)
                    .put("own", own)
                    .put("b64", android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)))
            client.sendTelemetry(payload.toString())
            lastPhotoHash = hash
            lastPhotoClient = client
        }

        /** Runs a car-lab command over the live bridge (blocking: call from a background thread). */
        fun labCommand(cmd: String, arg: String = "", timeoutMs: Long = 30_000L): BridgeMessage.LabResult? {
            val client = activeClientSession ?: return null
            if (client.channel.isClosed) return null
            return client.labCommand(cmd, arg, timeoutMs)
        }

        val isCarConnected: Boolean
            get() = activeClientSession?.channel?.isClosed == false

        /**
         * Solicita en segundo plano los registros de diagnóstico (`ohu.log` + `logcat`) de Qonecta Unit
         * a través del puente Bluetooth/Wi-Fi activo, sin necesidad de usar un pendrive USB.
         */
        fun requestUnitLogs(
            context: Context,
            maxLines: Int = 800,
            reason: String = "manual",
            onResult: (Result<Pair<java.io.File, BridgeMessage.LogsResult>>) -> Unit,
        ) {
            val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
            thread(name = "qonecta-fetch-logs", isDaemon = true) {
                val client = activeClientSession
                if (client == null || client.channel.isClosed) {
                    mainHandler.post {
                        onResult(
                            Result.failure(
                                IllegalStateException(
                                    tr(
                                        "Qonecta Unit no está conectado ahora mismo. Conecta primero con el coche arriba.",
                                        "Qonecta Unit is not connected right now. Connect to the car above first.",
                                        "Qonecta Unit ist derzeit nicht verbunden. Verbinde dich zuerst oben mit dem Fahrzeug.",
                                        "O Qonecta Unit não está ligado neste momento. Liga-te primeiro ao carro acima.",
                                    )
                                )
                            )
                        )
                    }
                    return@thread
                }
                val reply = runCatching { client.fetchLogs(maxLines = maxLines, timeoutMs = 20_000L) }.getOrNull()
                if (reply == null) {
                    mainHandler.post {
                        onResult(
                            Result.failure(
                                IllegalStateException(
                                    tr(
                                        "El coche no respondió a tiempo o tiene una versión anterior de Qonecta Unit.",
                                        "The car did not respond in time or runs an older version of Qonecta Unit.",
                                        "Das Fahrzeug hat nicht rechtzeitig geantwortet oder nutzt eine ältere Version von Qonecta Unit.",
                                        "O carro não respondeu a tempo ou tem uma versão anterior do Qonecta Unit.",
                                    )
                                )
                            )
                        )
                    }
                    return@thread
                }
                val result = runCatching {
                    val safeName = reply.fileName.ifBlank { "qonecta-unit-logs.txt" }
                    val file = CompanionLogStore.saveUnitLogSnapshot(context, safeName, reply.logText)
                    TailscaleLabLogger.pushSnapshotAsync(context, reason, safeName, reply.logText)
                    file to reply
                }
                mainHandler.post { onResult(result) }
            }
        }

        /** Cada envío lleva un número; «Cancelar» lo cambia y el envío en curso se corta. */
        private val otaGeneration = java.util.concurrent.atomic.AtomicInteger(0)
        @Volatile private var otaOpenSocket: java.io.Closeable? = null
        @Volatile private var otaDoneLatch: java.util.concurrent.CountDownLatch? = null

        private class OtaCancelledException : java.io.IOException("cancelled")

        fun currentOtaGeneration(): Int = otaGeneration.get()

        /**
         * Corta el envío del APK al coche: cierra el canal (Wi-Fi, Bluetooth o la descarga del coche).
         * El coche lo da por incompleto y no instala nada; no hace falta ninguna versión nueva en el coche.
         */
        fun cancelApkPush() {
            otaGeneration.incrementAndGet()
            runCatching { otaOpenSocket?.close() }
            otaOpenSocket = null
            otaDoneLatch?.countDown()
            otaDoneLatch = null
            runCatching { GitHubReleaseUpdater.cancelCarDownloads() }
            BridgeState.update {
                it.copy(
                    otaInProgress = false,
                    otaLastOk = false,
                    otaStatusMessage = tr(
                        "✖ Envío cancelado. El coche no instala nada.",
                        "✖ Transfer cancelled. The car installs nothing.",
                        "✖ Übertragung abgebrochen. Im Fahrzeug wird nichts installiert.",
                        "✖ Invio annullato. L'auto non installa nulla.",
                        "✖ Envio cancelado. O carro não instala nada.",
                        "✖ 已取消发送。车机不会安装任何内容。",
                    ),
                )
            }
        }

        /**
         * Actualización Push de 1 toque desde Companion hacia Qonecta Unit en el coche:
         * 1. Envía la oferta [BridgeMessage.ApkPushStart] con tamaño, SHA-256 y URLs locales.
         * 2. Si el coche ya tiene el mismo SHA-256 en caché, abre `PackageInstaller` en 0 s.
         * 3. Si no, transfiere el binario por la vía más rápida disponible:
         *    - Vía 1: TCP directo (`Wi-Fi Direct / Hotspot`, ~35 MB/s, ~1.5 s).
         *    - Vía 2: HTTP Pull del coche al servidor `:8788` del móvil (si está en Hotspot).
         *    - Vía 3: Bluetooth RFCOMM binario de respaldo (~2-3 min sin Wi-Fi ni Hotspot).
         */
        fun pushApkUpdateToCar(context: Context, apkFile: java.io.File) {
            val appCtx = context.applicationContext
            if (BridgeState.current.otaInProgress) return
            val client = activeClientSession
            if (client == null || client.channel.isClosed) {
                BridgeState.update {
                    it.copy(
                        otaInProgress = false,
                        otaLastOk = false,
                        otaStatusMessage = tr(
                            "⚠️ El coche no está conectado todavía. Espera a que arriba ponga «● Conectado».",
                            "⚠️ The car is not connected yet. Wait until the status above says «● Connected».",
                            "⚠️ Das Fahrzeug ist noch nicht verbunden. Warte, bis oben «● Verbunden» steht.",
                            "⚠️ O carro ainda não está ligado. Aguarda até aparecer «● Ligado» acima.",
                        ),
                    )
                }
                return
            }
            if (!apkFile.isFile || !apkFile.canRead() || apkFile.length() <= 0L) {
                BridgeState.update {
                    it.copy(
                        otaInProgress = false,
                        otaLastOk = false,
                        otaStatusMessage = tr(
                            "⚠️ El archivo APK no se puede leer en el móvil.",
                            "⚠️ The APK file cannot be read on your phone.",
                            "⚠️ Die APK-Datei kann auf dem Smartphone nicht gelesen werden.",
                            "⚠️ O ficheiro APK não pode ser lido no telemóvel.",
                        ),
                    )
                }
                return
            }

            BridgeState.update {
                it.copy(
                    otaInProgress = true,
                    otaLastOk = null,
                    otaStatusMessage = tr(
                        "⏳ Preparando envío de ${apkFile.name} al coche…",
                        "⏳ Preparing transfer of ${apkFile.name} to the car…",
                        "⏳ Übertragung von ${apkFile.name} ans Fahrzeug wird vorbereitet…",
                        "⏳ A preparar o envio de ${apkFile.name} para o carro…",
                    ),
                )
            }

            val myGen = otaGeneration.get()
            val isCancelled = { otaGeneration.get() != myGen }
            thread(name = "qonecta-ota-push", isDaemon = true) {
                var otaId = ""
                try {
                    if (!GitHubReleaseUpdater.isHosting || GitHubReleaseUpdater.hostedApkFile?.absolutePath != apkFile.absolutePath) {
                        GitHubReleaseUpdater.startHostingApkForCar(appCtx, apkFile) {}
                        Thread.sleep(250L)
                    }

                    val sha256 = GitHubReleaseUpdater.sha256Hex(apkFile)
                    val (verName, verCode) = GitHubReleaseUpdater.extractApkVersionMeta(appCtx, apkFile)
                    val httpUrls = GitHubReleaseUpdater.listAllLocalHttpUrlsForHostedApk()
                    val totalBytes = apkFile.length()

                    val remoteReceiving = java.util.concurrent.atomic.AtomicBoolean(false)
                    val doneLatch = java.util.concurrent.CountDownLatch(1)
                    otaDoneLatch = doneLatch

                    val (id, ready) = client.startApkPush(
                        fileName = apkFile.name,
                        sizeBytes = totalBytes,
                        sha256 = sha256,
                        versionName = verName,
                        versionCode = verCode,
                        httpUrls = httpUrls,
                        onStatus = { st ->
                            if (st.stage == "receiving" || st.stage == "verifying" || st.stage == "launching" || st.done) {
                                remoteReceiving.set(true)
                            }
                            // Tras «Cancelar», el coche avisa de que llegó incompleto: no tapar el mensaje de cancelado.
                            if (!isCancelled()) BridgeState.update {
                                it.copy(
                                    otaInProgress = !st.done,
                                    otaStatusMessage = st.message.ifBlank {
                                        tr(
                                            "Estado en el coche: ${st.stage} (${st.progressPct}%)",
                                            "Car status: ${st.stage} (${st.progressPct}%)",
                                            "Status im Fahrzeug: ${st.stage} (${st.progressPct}%)",
                                            "Estado no carro: ${st.stage} (${st.progressPct}%)",
                                        )
                                    },
                                    otaLastOk = if (st.done) st.ok else null,
                                )
                            }
                            if (st.done) doneLatch.countDown()
                        },
                        timeoutMs = 10_000L,
                    )
                    otaId = id
                    if (isCancelled()) {
                        client.unregisterApkStatusListener(otaId)
                        return@thread
                    }

                    if (ready == null) {
                        if (doneLatch.count > 0 && !isCancelled()) {
                            BridgeState.update {
                                it.copy(
                                    otaInProgress = false,
                                    otaLastOk = false,
                                    otaStatusMessage = tr(
                                        "⚠️ El coche tiene una versión anterior a v0.1.17 (aún sin recepción Push de 1 toque). Instálala esta última vez con el Tutorial paso a paso de abajo.",
                                        "⚠️ The car runs a version older than v0.1.17 (before 1-tap Push). Install it one last time using the step-by-step Tutorial below.",
                                        "⚠️ Das Fahrzeug nutzt eine Version älter als v0.1.17 (vor 1-Tap-Push). Installiere sie ein letztes Mal über die Schritt-für-Schritt-Anleitung unten.",
                                        "⚠️ O carro tem uma versão anterior à v0.1.17 (ainda sem atualização de 1 toque). Instala-a esta última vez com o Tutorial passo a passo abaixo.",
                                    ),
                                )
                            }
                        }
                        client.unregisterApkStatusListener(otaId)
                        return@thread
                    }

                    if (ready.alreadyCached) {
                        doneLatch.await(15, java.util.concurrent.TimeUnit.SECONDS)
                        client.unregisterApkStatusListener(otaId)
                        return@thread
                    }

                    val linkHelper = CarLink(appCtx)
                    // Vía 1: Intentar conexión TCP binaria directa hacia el coche (Wi-Fi Direct Android Auto / Hotspot)
                    val tcpSock = if (ready.tcpPort > 0 && !isCancelled()) linkHelper.openOtaTcpSocket(ready.tcpPort) else null
                    if (tcpSock != null) {
                        otaOpenSocket = tcpSock
                        tcpSock.use { sock ->
                            val out = sock.getOutputStream()
                            out.write("$otaId\n".toByteArray(Charsets.US_ASCII))
                            streamFileWithProgress(apkFile, out, tr("Wi-Fi Directo", "Wi-Fi Direct", "Wi-Fi Direct", "Wi-Fi Direct", "Wi-Fi Direto"), isCancelled)
                            out.flush()
                            runCatching { sock.shutdownOutput() }
                            doneLatch.await(30, java.util.concurrent.TimeUnit.SECONDS)
                        }
                        client.unregisterApkStatusListener(otaId)
                        return@thread
                    }

                    // Vía 2: Esperar brevemente por si el coche está haciendo HTTP Pull desde nuestro servidor :8788
                    if (httpUrls.isNotEmpty()) {
                        var waited = 0L
                        while (waited < 3_600L && !remoteReceiving.get() && doneLatch.count > 0 && !isCancelled()) {
                            Thread.sleep(250L)
                            waited += 250L
                        }
                        if (remoteReceiving.get()) {
                            doneLatch.await(150, java.util.concurrent.TimeUnit.SECONDS)
                            client.unregisterApkStatusListener(otaId)
                            return@thread
                        }
                    }

                    // Vía 3: Respaldo automático por Bluetooth RFCOMM binario (cero Wi-Fi, cero Hotspot)
                    val btAddr = CompanionPrefs(appCtx).carBtAddress
                    if (ready.rfcommAvailable && !btAddr.isNullOrBlank() && !isCancelled()) {
                        BridgeState.update {
                            it.copy(
                                otaStatusMessage = tr(
                                    "🔵 Sin Wi-Fi directa con el coche: enviando actualización por Bluetooth…",
                                    "🔵 No direct Wi-Fi with the car: sending update via Bluetooth…",
                                    "🔵 Kein direktes WLAN zum Fahrzeug: Sende Update über Bluetooth…",
                                    "🔵 Sem Wi-Fi direto com o carro: a enviar atualização por Bluetooth…",
                                )
                            )
                        }
                        val btSock = linkHelper.openOtaBluetoothSocket(btAddr)
                        if (btSock != null) {
                            otaOpenSocket = btSock
                            btSock.use { sock ->
                                val out = sock.outputStream
                                out.write("$otaId\n".toByteArray(Charsets.US_ASCII))
                                streamFileWithProgress(apkFile, out, "Bluetooth", isCancelled)
                                out.flush()
                                // Mantener abierto el socket RFCOMM hasta que el coche confirme recepción completa
                                doneLatch.await(45, java.util.concurrent.TimeUnit.SECONDS)
                            }
                            client.unregisterApkStatusListener(otaId)
                            return@thread
                        }
                    }

                    if (!remoteReceiving.get() && doneLatch.count > 0 && !isCancelled()) {
                        BridgeState.update {
                            it.copy(
                                otaInProgress = false,
                                otaLastOk = false,
                                otaStatusMessage = tr(
                                    "⚠️ No se pudo abrir canal de datos Wi-Fi ni Bluetooth con el coche. Verifica que el Bluetooth del coche esté elegido o Android Auto inalámbrico conectado.",
                                    "⚠️ Could not open a Wi-Fi or Bluetooth data channel with the car. Check that your car's Bluetooth is selected or Wireless Android Auto is active.",
                                    "⚠️ Es konnte kein WLAN- oder Bluetooth-Datenkanal zum Fahrzeug geöffnet werden. Prüfe, ob das Fahrzeug-Bluetooth ausgewählt oder kabelloses Android Auto aktiv ist.",
                                    "⚠️ Não foi possível abrir um canal de dados Wi-Fi nem Bluetooth com o carro. Verifica se o Bluetooth do carro está selecionado ou se o Android Auto sem fios está ligado.",
                                ),
                            )
                        }
                    }
                    client.unregisterApkStatusListener(otaId)
                } catch (e: Exception) {
                    if (otaId.isNotBlank()) client.unregisterApkStatusListener(otaId)
                    // Al cancelar se cierra el canal a propósito: el error que sale es esperado.
                    if (!isCancelled()) BridgeState.update {
                        it.copy(
                            otaInProgress = false,
                            otaLastOk = false,
                            otaStatusMessage = tr(
                                "⚠️ Error al enviar actualización al coche: ${e.message}",
                                "⚠️ Error sending update to the car: ${e.message}",
                                "⚠️ Fehler beim Senden des Updates ans Fahrzeug: ${e.message}",
                                "⚠️ Erro ao enviar a atualização para o carro: ${e.message}",
                            ),
                        )
                    }
                } finally {
                    if (otaGeneration.get() == myGen) {
                        otaOpenSocket = null
                        otaDoneLatch = null
                    }
                }
            }
        }

        private fun streamFileWithProgress(
            apkFile: java.io.File,
            out: java.io.OutputStream,
            channelLabel: String,
            isCancelled: () -> Boolean,
        ) {
            val total = apkFile.length().coerceAtLeast(1L)
            var sent = 0L
            var lastPct = -1
            var lastUiMs = 0L
            java.io.FileInputStream(apkFile).use { fis ->
                val buf = ByteArray(32 * 1024)
                var r: Int
                while (fis.read(buf).also { r = it } > 0) {
                    if (isCancelled()) throw OtaCancelledException()
                    out.write(buf, 0, r)
                    sent += r
                    val pct = ((sent * 100L) / total).toInt().coerceIn(0, 99)
                    val now = System.currentTimeMillis()
                    if (pct >= lastPct + 5 && now - lastUiMs >= 250L && !isCancelled()) {
                        lastPct = pct
                        lastUiMs = now
                        val mbDone = String.format(java.util.Locale.US, "%.1f", sent / (1024.0 * 1024.0))
                        val mbTotal = String.format(java.util.Locale.US, "%.1f", total / (1024.0 * 1024.0))
                        BridgeState.update {
                            it.copy(
                                otaInProgress = true,
                                otaStatusMessage = tr(
                                    "🚀 Enviando al coche por $channelLabel: $pct% ($mbDone / $mbTotal MB)…",
                                    "🚀 Sending to car via $channelLabel: $pct% ($mbDone / $mbTotal MB)…",
                                    "🚀 Sende ans Fahrzeug über $channelLabel: $pct% ($mbDone / $mbTotal MB)…",
                                    "🚀 A enviar para o carro por $channelLabel: $pct% ($mbDone / $mbTotal MB)…",
                                ),
                            )
                        }
                    }
                }
            }
        }

        private fun launch(ctx: Context, i: Intent, quietOnFailure: Boolean = false) {
            runCatching { ctx.startForegroundService(i) }
                .onFailure { e ->
                    if (quietOnFailure) {
                        CompanionLogStore.appendSessionEvent(
                            ctx,
                            "FGS launch skipped (${i.action}): ${e.message}",
                        )
                        // Was invisible: the car link simply never came up. Say why, and how to fix it.
                        if (BridgeState.current.phase != BridgeState.Phase.CONNECTED) {
                            BridgeState.update {
                                it.copy(
                                    detail = tr(
                                        "Android no dejó conectar en segundo plano. Abre Companion o asocia el coche para que se conecte solo.",
                                        "Android blocked connecting in the background. Open Companion or associate the car so it connects by itself.",
                                        "Android hat das Verbinden im Hintergrund blockiert. Öffne Companion oder verknüpfe das Fahrzeug.",
                                        "O Android bloqueou a ligação em segundo plano. Abre o Companion ou associa o carro.",
                                    )
                                )
                            }
                        }
                    } else {
                        BridgeState.update {
                            it.copy(
                                detail = tr(
                                    "Android no dejó arrancar el servicio: ${e.message}",
                                    "Android blocked starting the service: ${e.message}",
                                    "Android hat den Dienststart blockiert: ${e.message}",
                                    "O Android não permitiu iniciar o serviço: ${e.message}",
                                )
                            )
                        }
                    }
                }
        }
    }

    private lateinit var prefs: CompanionPrefs
    private lateinit var link: CarLink

    @Volatile private var running = false
    @Volatile private var pendingPairCode: String? = null
    @Volatile private var session: BridgeClientSession? = null
    @Volatile private var wakeUpRequested = false
    @Volatile private var searchDeadlineMs: Long = Long.MAX_VALUE
    private var worker: Thread? = null
    private var wifiNetworkCallback: android.net.ConnectivityManager.NetworkCallback? = null
    private var phoneBatteryReceiverRegistered = false
    private val phoneBatteryReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            pushPhoneBatteryToCar(ctx, force = false)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        runningInstance = this
        CompanionI18n.init(this)
        prefs = CompanionPrefs(this)
        link = CarLink(this)
        runCatching {
            registerReceiver(phoneBatteryReceiver, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
            phoneBatteryReceiverRegistered = true
        }
        runCatching {
            val cm = getSystemService(android.net.ConnectivityManager::class.java)
            if (cm != null) {
                val cb = object : android.net.ConnectivityManager.NetworkCallback() {
                    private fun wakeIfDisconnected() {
                        if (session == null || session?.channel?.isClosed == true) {
                            wakeUpRequested = true
                            worker?.interrupt()
                        }
                    }

                    override fun onAvailable(network: android.net.Network) {
                        wakeIfDisconnected()
                    }

                    override fun onLinkPropertiesChanged(
                        network: android.net.Network,
                        linkProperties: android.net.LinkProperties,
                    ) {
                        wakeIfDisconnected()
                    }
                }
                val req = android.net.NetworkRequest.Builder()
                    .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
                    .build()
                cm.registerNetworkCallback(req, cb)
                wifiNetworkCallback = cb
            }
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                tr("Conexión con el coche", "Car connection", "Fahrzeugverbindung", "Connessione all'auto", "Ligação ao carro"),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                setShowBadge(false)
            }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        CompanionI18n.init(this)
        if (intent?.action == ACTION_STOP) {
            shutdown()
            return START_NOT_STICKY
        }
        if (intent == null &&
            prefs.bluetoothTriggeredScan &&
            prefs.useBluetooth &&
            !CarBluetoothMonitor.isCarBtConnectedSync(this, prefs)
        ) {
            stopSelf()
            return START_NOT_STICKY
        }
        val currentCar = session?.let {
            prefs.carName ?: tr("el coche", "the car", "das Fahrzeug", "l'auto", "o carro")
        }
        val fgText = if (currentCar != null) {
            val trp = session?.transport ?: "Bluetooth"
            tr(
                "Conectado con $currentCar por $trp · Datos y Rutas BT activos",
                "Connected to $currentCar via $trp · Data & BT Routes active",
                "Verbunden mit $currentCar über $trp · Daten & BT-Routen aktiv",
                "Ligado a $currentCar por $trp · Dados e Rotas BT ativos",
            )
        } else {
            tr("Buscando el coche…", "Searching for car…", "Suche Fahrzeug…", "Ricerca dell'auto…", "À procura do carro…")
        }
        if (!goForeground(fgText)) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_BT_TRIGGER -> {
                searchDeadlineMs = System.currentTimeMillis() + BT_TRIGGER_SCAN_WINDOW_MS
                if (session == null || session?.channel?.isClosed == true) {
                    wakeUpRequested = true
                    worker?.interrupt()
                }
            }
            ACTION_START -> {
                searchDeadlineMs = if (prefs.bluetoothTriggeredScan && prefs.useBluetooth) {
                    System.currentTimeMillis() + MANUAL_SCAN_WINDOW_MS
                } else {
                    Long.MAX_VALUE
                }
                if (session == null || session?.channel?.isClosed == true) {
                    wakeUpRequested = true
                    worker?.interrupt()
                }
            }
            ACTION_RECONNECT -> {
                prefs.enabled = true
                searchDeadlineMs = if (prefs.bluetoothTriggeredScan && prefs.useBluetooth) {
                    System.currentTimeMillis() + MANUAL_SCAN_WINDOW_MS
                } else {
                    Long.MAX_VALUE
                }
                wakeUpRequested = true
                session?.channel?.close()
                worker?.interrupt()
            }
            ACTION_PAIR -> {
                pendingPairCode = intent.getStringExtra(EXTRA_CODE)?.trim()
                prefs.enabled = true
                searchDeadlineMs = System.currentTimeMillis() + PAIR_SCAN_WINDOW_MS
                wakeUpRequested = true
                // Si ya había una conexión, se corta para emparejar de nuevo; si estaba esperando, se despierta.
                session?.channel?.close()
                worker?.interrupt()
            }
            ACTION_FETCH_LOGS -> {
                android.util.Log.i("BridgeService", "Solicitando registros remotos a Qonecta Unit…")
                requestUnitLogs(this, maxLines = 800) { res ->
                    res.onSuccess { (file, msg) ->
                        runCatching {
                            val latest = java.io.File(cacheDir, "unit_logs/latest_unit_logs.txt")
                            file.copyTo(latest, overwrite = true)
                        }
                        android.util.Log.i("BridgeService", "Registros de Qonecta Unit guardados: ${file.absolutePath} (${msg.logText.length} chars)")
                    }.onFailure { err ->
                        android.util.Log.w("BridgeService", "Fallo al solicitar registros de Qonecta Unit: ${err.message}")
                    }
                }
            }
        }
        if (!prefs.isPaired && pendingPairCode == null) {
            BridgeState.update {
                it.copy(
                    phase = BridgeState.Phase.STOPPED,
                    detail = tr(
                        "Empareja con el código que muestra el coche.",
                        "Pair using the 6-digit code shown on the car.",
                        "Mit dem 6-stelligen Code auf dem Fahrzeugdisplay koppeln.",
                        "Emparelha com o código de 6 dígitos mostrado no carro.",
                    ),
                )
            }
            shutdown()
            return START_NOT_STICKY
        }
        if (worker?.isAlive != true) {
            running = true
            worker = thread(name = "qonecta-bridge", isDaemon = true) { loop() }
        }
        return if (prefs.bluetoothTriggeredScan && prefs.useBluetooth) START_NOT_STICKY else START_STICKY
    }

    /** Hands the hint to [keep] (the loop keeps showing it) and returns it. */
    private inline fun stickyHint(hint: String, keep: (String) -> Unit): String {
        keep(hint)
        return hint
    }

    private fun loop() {
        var backoffMs = 2_500L
        // #122: once a search attempt has failed with a hint («pick your car's Bluetooth…»), the hint stays. Before, every
        // attempt put «Searching…» back and the failure the hint again: one line, two lines, one line… and the screen
        // below jumped up and down every few seconds.
        var stickyDetail: String? = null
        // #157: tries in a row that failed with the car's Bluetooth connected, i.e. Qonecta Unit+ not listening.
        var unitSilentTries = 0
        // #122: this pairing already found an older Qonecta Unit that refuses the encrypted tunnel.
        var plainPairing = false
        while (running) {
            if (wakeUpRequested) {
                wakeUpRequested = false
                backoffMs = 2_500L
            }
            val code = pendingPairCode
            if (code == null) plainPairing = false
            if (code == null && !prefs.isPaired) break
            val useWifi = prefs.useWifi
            val useBt = prefs.useBluetooth
            if (code == null && !useWifi && !useBt) {
                BridgeState.update {
                    it.copy(
                        phase = BridgeState.Phase.STOPPED,
                        transport = "",
                        detail = tr(
                            "Marca Bluetooth o Wi-Fi en las opciones de conexión.",
                            "Select Bluetooth or Wi-Fi in the connection options.",
                            "Wähle Bluetooth oder WLAN in den Verbindungsoptionen.",
                            "Seleciona Bluetooth ou Wi-Fi nas opções de ligação.",
                        ),
                    )
                }
                shutdown()
                return
            }
            val searchDetail = when {
                code != null && !useWifi -> tr(
                    "Buscando el coche solo por Bluetooth para emparejar…",
                    "Searching for car via Bluetooth only to pair…",
                    "Suche Fahrzeug nur über Bluetooth zum Koppeln…",
                    "À procura do carro apenas por Bluetooth para emparelhar…",
                )
                code != null -> tr(
                    "Buscando el coche para emparejar…",
                    "Searching for car to pair…",
                    "Suche Fahrzeug zum Koppeln…",
                    "À procura do carro para emparelhar…",
                )
                useBt && !useWifi -> tr(
                    "Modo Solo Bluetooth activo (sin Wi-Fi 5 GHz): buscando el coche…",
                    "Bluetooth-Only mode active (no 5 GHz Wi-Fi): searching for car…",
                    "Nur-Bluetooth-Modus aktiv (kein 5-GHz-WLAN): Suche Fahrzeug…",
                    "Modo Só Bluetooth ativo (sem Wi-Fi 5 GHz): à procura do carro…",
                )
                !useBt && useWifi -> tr(
                    "Modo Solo Wi-Fi activo: buscando la red del coche…",
                    "Wi-Fi-Only mode active: searching for car network…",
                    "Nur-WLAN-Modus aktiv: Suche Fahrzeugnetzwerk…",
                    "Modo Só Wi-Fi ativo: à procura da rede do carro…",
                )
                else -> tr(
                    "Buscando el coche (Bluetooth o Wi-Fi)…",
                    "Searching for car (Bluetooth or Wi-Fi)…",
                    "Suche Fahrzeug (Bluetooth oder WLAN)…",
                    "À procura do carro (Bluetooth ou Wi-Fi)…",
                )
            }
            BridgeState.update {
                it.copy(
                    phase = if (code != null) BridgeState.Phase.PAIRING else BridgeState.Phase.SEARCHING,
                    transport = "",
                    detail = stickyDetail ?: searchDetail,
                )
            }
            notifyText(
                if (code != null) tr("Emparejando con el coche…", "Pairing with car…", "Koppeln mit Fahrzeug…", "Associazione con l'auto…", "A emparelhar com o carro…")
                else tr("Buscando el coche…", "Searching for car…", "Suche Fahrzeug…", "Ricerca dell'auto…", "À procura do carro…")
            )

            val opened = link.open(
                carBtAddress = prefs.carBtAddress,
                useWifi = useWifi || code != null,
                useBluetooth = useBt || code != null,
                hintIps = prefs.carIps,
                preferredBtName = prefs.carBtName ?: prefs.carName,
            )
            if (opened == null) {
                if (!useWifi && useBt && prefs.carBtAddress.isNullOrBlank()) {
                    BridgeState.update {
                        it.copy(
                            detail = stickyHint(tr(
                                "Modo Solo Bluetooth: elige el Bluetooth de tu C10 en «Conexión» o abre Qonecta Unit en el coche.",
                                "Bluetooth-Only mode: pick your C10 Bluetooth in «Connection» or open Qonecta Unit in the car.",
                                "Nur-Bluetooth-Modus: Wähle das C10-Bluetooth unter «Verbindung» oder öffne Qonecta Unit im Fahrzeug.",
                                "Modo Só Bluetooth: escolhe o Bluetooth do teu C10 em «Ligação» ou abre o Qonecta Unit no carro.",
                            )) { stickyDetail = it },
                        )
                    }
                } else if (code == null && useBt && !prefs.carBtAddress.isNullOrBlank() &&
                    CarBluetoothMonitor.isCarBtConnectedSync(this, prefs)
                ) {
                    // The phone is on the car's Bluetooth but Qonecta Unit+ does not answer: it only listens while
                    // it is running (Android Auto, its screen or the panel). Say so instead of «searching…» forever.
                    unitSilentTries++
                    if (unitSilentTries >= UNIT_SILENT_HINT_AFTER) {
                        BridgeState.update {
                            it.copy(
                                detail = stickyHint(tr(
                                    "El Bluetooth del coche está conectado pero Qonecta Unit+ no contesta: ábrela en la pantalla del coche.",
                                    "The car's Bluetooth is connected but Qonecta Unit+ doesn't answer: open it on the car's screen.",
                                    "Das Auto-Bluetooth ist verbunden, aber Qonecta Unit+ antwortet nicht: öffne sie auf dem Bildschirm des Autos.",
                                    "Il Bluetooth dell'auto è collegato ma Qonecta Unit+ non risponde: aprila sullo schermo dell'auto.",
                                    "O Bluetooth do carro está ligado mas o Qonecta Unit+ não responde: abre-o no ecrã do carro.",
                                    "已连接车机蓝牙，但 Qonecta Unit+ 没有响应：请在车机屏幕上打开它。",
                                )) { stickyDetail = it },
                            )
                        }
                    }
                } else if (code != null && prefs.carBtAddress.isNullOrBlank()) {
                    BridgeState.update {
                        it.copy(
                            detail = stickyHint(tr(
                                "Elige el Bluetooth de tu coche arriba o conecta el Wi-Fi del coche.",
                                "Select your car's Bluetooth above or connect to the car's Wi-Fi.",
                                "Wähle oben das Fahrzeug-Bluetooth oder verbinde dich mit dem Fahrzeug-WLAN.",
                                "Escolhe o Bluetooth do teu carro acima ou liga-te ao Wi-Fi do carro.",
                            )) { stickyDetail = it },
                        )
                    }
                }
                var remaining = searchDeadlineMs - System.currentTimeMillis()
                if (remaining <= 0L && code == null && prefs.useBluetooth &&
                    CarBluetoothMonitor.isCarBtConnectedSync(this, prefs)
                ) {
                    searchDeadlineMs = System.currentTimeMillis() + BT_TRIGGER_SCAN_WINDOW_MS
                    remaining = BT_TRIGGER_SCAN_WINDOW_MS
                }
                if (remaining <= 0L) {
                    val timedOutPair = code != null
                    pendingPairCode = null
                    BridgeState.update {
                        it.copy(
                            phase = BridgeState.Phase.STOPPED,
                            transport = "",
                            detail = if (timedOutPair) {
                                tr(
                                    "No se encontró el coche para emparejar. Pulsa «▶ Conectar» cerca del coche.",
                                    "Car not found for pairing. Tap «▶ Connect» near the car.",
                                    "Fahrzeug zum Koppeln nicht gefunden. Tippe im Auto auf «▶ Verbinden».",
                                    "Auto non trovata per l'abbinamento. Tocca «▶ Connetti» vicino all'auto.",
                                    "Carro não encontrado para emparelhar. Toca em «▶ Ligar» perto do carro.",
                                )
                            } else {
                                standbyDetail()
                            },
                        )
                    }
                    shutdown()
                    return
                }
                val slice = minOf(backoffMs, remaining.coerceAtLeast(250L))
                val startedWaitMs = android.os.SystemClock.elapsedRealtime()
                val beaconIp = if ((useWifi || code != null) && slice >= 500L) {
                    link.awaitCarUdpBeacon(slice)
                } else {
                    null
                }
                if (!beaconIp.isNullOrBlank()) {
                    prefs.carIps = listOf(beaconIp) + prefs.carIps.filterNot { it == beaconIp }
                    backoffMs = 2_500L
                    continue
                }
                val waitedMs = (android.os.SystemClock.elapsedRealtime() - startedWaitMs).coerceAtLeast(0L)
                val leftToWaitMs = slice - waitedMs
                if (leftToWaitMs > 50L && !wakeUpRequested) {
                    sleep(leftToWaitMs)
                }
                backoffMs = (backoffMs + 1_500L).coerceAtMost(5_000L)
                continue
            }
            backoffMs = 2_500L
            stickyDetail = null
            unitSilentTries = 0
            BridgeState.update {
                it.copy(
                    phase = BridgeState.Phase.CONNECTING,
                    transport = opened.transport,
                    detail = tr(
                        "Conectando por ${opened.transport}…",
                        "Connecting via ${opened.transport}…",
                        "Verbinde über ${opened.transport}…",
                        "A ligar por ${opened.transport}…",
                    ),
                )
            }

            val client = BridgeClientSession(opened.channel, opened.transport)
            val watchdog = thread(isDaemon = true) {
                sleep(BridgeConstants.HANDSHAKE_TIMEOUT_MS.toLong())
                if (session !== client) opened.channel.close()
            }
            val innerHello = BridgeMessage.Hello(
                version = BridgeConstants.PROTOCOL_VERSION,
                deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                appVersion = appVersion(),
                token = if (code == null) prefs.token else null,
                pairCode = code,
            )
            // Encrypted tunnel (#134) unless this car is known to be an older Qonecta Unit. Once a car has spoken
            // encrypted, the token never goes out in plain text to it again.
            // #122: pairing always tried the tunnel, so an older Qonecta Unit (which refuses it) was retried ~70 times a
            // second for ever: the screen shook and it never paired. Now the refusal is remembered for this pairing.
            val qrKeyed = code != null && prefs.pairQrCarKey.isNotBlank()
            val useTunnel = TunnelChoice.useTunnel(code != null, qrKeyed, plainPairing, prefs.carSecure, prefs.carLegacy)
            var tunnelKey: String? = null
            val reply = runCatching {
                if (!useTunnel) {
                    client.handshake(innerHello)
                } else {
                    val expected = if (code != null) prefs.pairQrCarKey.ifBlank { null } else prefs.carKeyPin
                    when (val r = client.handshakeSecure(innerHello, expected)) {
                        is BridgeClientSession.SecureHandshake.Done -> {
                            tunnelKey = r.carKeyFingerprint
                            r.reply
                        }
                        is BridgeClientSession.SecureHandshake.NotSupported -> BridgeMessage.Denied(TUNNEL_UNSUPPORTED)
                        is BridgeClientSession.SecureHandshake.KeyMismatch -> BridgeMessage.Denied(CAR_KEY_CHANGED)
                    }
                }
            }.getOrNull()

            if (reply is BridgeMessage.Denied && reply.reason == TUNNEL_UNSUPPORTED &&
                TunnelChoice.mayFallBackToPlain(qrKeyed, prefs.carSecure)
            ) {
                // An older Qonecta Unit: use the old bridge with it (it says when it can encrypt).
                opened.channel.close()
                watchdog.interrupt()
                prefs.carLegacy = true
                if (code != null) plainPairing = true
                android.util.Log.i("BridgeService", "Car without the encrypted bridge: using the older plain bridge")
                continue
            }

            when (reply) {
                is BridgeMessage.Welcome -> {
                    session = client
                    activeClientSession = client
                    searchDeadlineMs = Long.MAX_VALUE
                    watchdog.interrupt()
                    if (tunnelKey != null) {
                        prefs.carKeyPin = tunnelKey
                        prefs.carSecure = true
                        prefs.carLegacy = false
                    } else if (reply.sec >= BridgeCrypto.SECURE_VERSION) {
                        // Plain bridge, but the car has been updated: next connection goes encrypted.
                        prefs.carLegacy = false
                    }
                    if (code != null) prefs.pairQrCarKey = ""
                    android.util.Log.i("BridgeService", "Bridge up over ${opened.transport} (${if (client.channel.isEncrypted) "encrypted" else "plain text"})")
                    prefs.token = reply.token
                    prefs.carName = reply.carName
                    if (!opened.btAddress.isNullOrBlank() && prefs.carBtAddress.isNullOrBlank()) {
                        prefs.carBtAddress = opened.btAddress
                        if (!opened.btName.isNullOrBlank()) {
                            prefs.carBtName = opened.btName
                        }
                    } else if (prefs.carBtAddress.isNullOrBlank()) {
                        CarBluetoothMonitor.findConnectedCarDevice(this, prefs)?.let { (addr, name) ->
                            prefs.carBtAddress = addr
                            if (!name.isNullOrBlank() && prefs.carBtName.isNullOrBlank()) {
                                prefs.carBtName = name
                            }
                        }
                    }
                    if (!opened.wifiIp.isNullOrBlank()) {
                        prefs.carIps = listOf(opened.wifiIp) + prefs.carIps.filterNot { it == opened.wifiIp }
                    }
                    pendingPairCode = null
                    val car = reply.carName.ifBlank { tr("el coche", "the car", "das Fahrzeug", "l'auto", "o carro") }
                    BridgeState.update {
                        it.copy(
                            phase = BridgeState.Phase.CONNECTED,
                            transport = opened.transport,
                            carName = car,
                            carAppVersion = reply.carAppVersion,
                            carVersionCode = reply.carVersionCode,
                            detail = if (reply.newlyPaired) {
                                tr(
                                    "¡Emparejado con $car! Ya puedes mandar rutas y actualizaciones en 1 toque.",
                                    "Paired with $car! You can now send routes and 1-tap updates.",
                                    "Mit $car gekoppelt! Du kannst jetzt Routen und 1-Tap-Updates senden.",
                                    "Emparelhado com $car! Já podes enviar rotas e atualizações num toque.",
                                )
                            } else {
                                tr(
                                    "Conectado. Rutas, telemetría y actualizaciones en 1 toque activas.",
                                    "Connected. Routes, live telemetry and 1-tap updates active.",
                                    "Verbunden. Routen, Live-Telemetrie und 1-Tap-Updates aktiv.",
                                    "Ligado. Rotas, telemetria e atualizações num toque ativas.",
                                )
                            },
                        )
                    }
                    notifyText(
                        tr(
                            "Conectado con $car por ${opened.transport} · Datos y Rutas BT activos",
                            "Connected to $car via ${opened.transport} · Data & BT Routes active",
                            "Verbunden mit $car über ${opened.transport} · Daten & BT-Routen aktiv",
                            "Ligado a $car por ${opened.transport} · Dados e Rotas BT ativos",
                        )
                    )
                    android.util.Log.i("BridgeService", "Conectado con $car por ${opened.transport}")
                    CompanionLogStore.appendSessionEvent(
                        this,
                        "CONNECTED car=$car via=${opened.transport} unitVer=${reply.carAppVersion} (${reply.carVersionCode})",
                    )
                    pushPreferencesAndTripsToCar(this)
                    // Vaciar cola pendiente de destino compartido o configuración «desde el sofá»
                    runCatching {
                        val vsp = getSharedPreferences("companion_vehicle_state", Context.MODE_PRIVATE)
                        val pendingDest = vsp.getString("pending_plan_dest_json", null)
                        if (!pendingDest.isNullOrBlank()) {
                            client.sendTelemetry(pendingDest)
                            vsp.edit().remove("pending_plan_dest_json").apply()
                        }
                        val pendingCfg = vsp.getString("pending_config_sync_json", null)
                        if (!pendingCfg.isNullOrBlank()) {
                            client.sendTelemetry(pendingCfg)
                            vsp.edit().remove("pending_config_sync_json").apply()
                        }
                    }
                    pushCloudEnrichToCar(this, com.headqlink.unit.companion.cloud.CompanionCloud.current.data)
                    pushPhoneBatteryToCar(this, force = true)
                    val nowMs = System.currentTimeMillis()
                    if (nowMs - lastAutoLogFetchAtMs > 180_000L) {
                        lastAutoLogFetchAtMs = nowMs
                        thread(name = "qonecta-auto-logs", isDaemon = true) {
                            sleep(2500L)
                            if (activeClientSession === client && !client.channel.isClosed) {
                                requestUnitLogs(this, maxLines = 800, reason = "connect") { res ->
                                    res.onSuccess { (file, msg) ->
                                        CompanionLogStore.appendSessionEvent(
                                            this,
                                            "Auto-sync logs (connect): ${file.name} (${msg.logText.length} chars)",
                                        )
                                        android.util.Log.i("BridgeService", "Auto-sync logs de Qonecta Unit recibido: ${file.name} (${msg.logText.length} chars)")
                                    }.onFailure { err ->
                                        android.util.Log.w("BridgeService", "Auto-sync logs falló: ${err.message}")
                                    }
                                }
                            }
                        }
                    }
                    TailscaleLabLogger.pushEventAsync(
                        this,
                        "CONNECTED",
                        "car=$car via=${opened.transport} unitVer=${reply.carAppVersion} (${reply.carVersionCode})",
                    )
                    val liveLabThread = thread(name = "qonecta-tailscale-live-lab", isDaemon = true) {
                        while (activeClientSession === client && !client.channel.isClosed) {
                            val interrupted = runCatching {
                                sleep(25_000L)
                                false
                            }.getOrDefault(true)
                            if (interrupted || activeClientSession !== client || client.channel.isClosed) break
                            if (TailscaleLabLogger.AVAILABLE && prefs.labLiveLogEnabled && !BridgeState.current.otaInProgress) {
                                requestUnitLogs(this, maxLines = 800, reason = "live_25s") {}
                            }
                        }
                    }
                    val pinger = thread(isDaemon = true) { pingLoop(client) }
                    val gatewayThread = thread(isDaemon = true, name = "PhoneGatewayOffer") {
                        gatewayOfferLoop(client, listOfNotNull(opened.wifiIp))
                    }
                    client.onUnsolicitedLabResult = { r -> CarLab.onResult(this, r) }
                    client.runLoop(
                        handler = { nav -> MapsLauncher.handle(this, nav) },
                        httpHandler = { req -> executeHttpFetch(req) },
                        telemetryHandler = { t -> UnitTelemetry.onSync(t.payloadJson, this) },
                    )
                    pinger.interrupt()
                    gatewayThread.interrupt()
                    PhoneInternetGateway.stop()
                    liveLabThread.interrupt()
                    TailscaleLabLogger.pushEventAsync(this, "DISCONNECTED", "car=$car via=${opened.transport}")
                    if (activeClientSession === client) activeClientSession = null
                    session = null
                    UnitTelemetry.clear()
                    searchDeadlineMs = if (prefs.bluetoothTriggeredScan && prefs.useBluetooth) {
                        if (CarBluetoothMonitor.isCarBtConnectedSync(this, prefs)) {
                            System.currentTimeMillis() + BT_TRIGGER_SCAN_WINDOW_MS
                        } else {
                            System.currentTimeMillis() + POST_DISCONNECT_GRACE_MS
                        }
                    } else {
                        Long.MAX_VALUE
                    }
                    BridgeState.update {
                        it.copy(
                            phase = BridgeState.Phase.SEARCHING,
                            transport = "",
                            carAppVersion = "",
                            carVersionCode = 0,
                            otaInProgress = false,
                            detail = tr(
                                "Se cortó la conexión con el coche. Reintentando…",
                                "Connection to the car was lost. Retrying…",
                                "Verbindung zum Fahrzeug unterbrochen. Neuer Versuch…",
                                "A ligação ao carro foi interrompida. A tentar novamente…",
                            ),
                        )
                    }
                }
                is BridgeMessage.Denied -> {
                    opened.channel.close()
                    val msg = when (reply.reason) {
                        CAR_KEY_CHANGED -> tr(
                            "La clave de seguridad del coche no coincide con la de este móvil. Si has reinstalado Qonecta Unit, vuelve a emparejar con el QR.",
                            "The car's security key doesn't match the one on this phone. If you reinstalled Qonecta Unit, pair again with the QR code.",
                            "Der Sicherheitsschlüssel des Fahrzeugs passt nicht zu dem auf diesem Handy. Wenn du Qonecta Unit neu installiert hast, koppel erneut per QR-Code.",
                            "La chiave di sicurezza dell'auto non corrisponde a quella di questo telefono. Se hai reinstallato Qonecta Unit, associa di nuovo con il QR.",
                            "A chave de segurança do carro não coincide com a deste telemóvel. Se reinstalaste o Qonecta Unit, volta a emparelhar com o QR.",
                            "车辆的安全密钥与此手机上的不一致。如果你重新安装了 Qonecta Unit，请用二维码重新配对。",
                        )
                        TUNNEL_UNSUPPORTED -> tr(
                            "El coche respondió sin cifrado. Actualiza Qonecta Unit en el coche.",
                            "The car answered without encryption. Update Qonecta Unit on the car.",
                            "Das Fahrzeug hat unverschlüsselt geantwortet. Aktualisiere Qonecta Unit im Fahrzeug.",
                            "L'auto ha risposto senza cifratura. Aggiorna Qonecta Unit sull'auto.",
                            "O carro respondeu sem cifra. Atualiza o Qonecta Unit no carro.",
                            "车辆以未加密方式回应。请在车上更新 Qonecta Unit。",
                        )
                        BridgeMessage.Denied.BAD_CODE -> tr(
                            "Código incorrecto o caducado. Pide uno nuevo en el coche.",
                            "Incorrect or expired code. Request a new code on the car.",
                            "Code falsch oder abgelaufen. Fordere im Fahrzeug einen neuen Code an.",
                            "Código incorreto ou expirado. Pede um novo código no carro.",
                        )
                        BridgeMessage.Denied.NOT_PAIRING -> tr(
                            "El coche no está esperando emparejar. Pulsa «Emparejar móvil» en el coche.",
                            "The car is not waiting to pair. Tap «Pair phone» on the car screen.",
                            "Das Fahrzeug wartet nicht auf Kopplung. Tippe im Fahrzeug auf «Smartphone koppeln».",
                            "O carro não está à espera de emparelhar. Toca em «Emparelhar telemóvel» no carro.",
                        )
                        BridgeMessage.Denied.BAD_TOKEN -> tr(
                            "El coche ya no reconoce este móvil. Vuelve a emparejar.",
                            "The car no longer recognizes this phone. Please pair again.",
                            "Das Fahrzeug erkennt dieses Smartphone nicht mehr. Bitte neu koppeln.",
                            "O carro já não reconhece este telemóvel. Volta a emparelhar.",
                        )
                        BridgeMessage.Denied.BAD_VERSION -> tr(
                            "Versiones distintas: actualiza Qonecta Unit y el Companion.",
                            "Version mismatch: update both Qonecta Unit and Companion.",
                            "Versionskonflikt: Aktualisiere Qonecta Unit und Companion.",
                            "Versões diferentes: atualiza o Qonecta Unit e o Companion.",
                        )
                        else -> tr(
                            "El coche rechazó la conexión (${reply.reason}).",
                            "The car rejected the connection (${reply.reason}).",
                            "Das Fahrzeug hat die Verbindung abgelehnt (${reply.reason}).",
                            "O carro recusou a ligação (${reply.reason}).",
                        )
                    }
                    if (code != null) pendingPairCode = null
                    if (reply.reason == BridgeMessage.Denied.BAD_TOKEN) prefs.token = null
                    BridgeState.update { it.copy(phase = BridgeState.Phase.STOPPED, transport = "", detail = msg) }
                    if (!prefs.isPaired) break
                    sleep(15_000L)
                }
                else -> {
                    opened.channel.close()
                    sleep(backoffMs)
                }
            }
        }
        if (running) shutdown()
    }

    /**
     * Offers the phone's internet to the car (see [PhoneInternetGateway]) and repeats the offer when
     * the local links change, e.g. when wireless Android Auto brings up Wi‑Fi Direct after the
     * Bluetooth bridge is already connected.
     */
    private fun gatewayOfferLoop(client: BridgeClientSession, carAddresses: List<String>) {
        var lastSent: BridgeMessage.InternetGateway? = null
        try {
            while (session === client) {
                val offer = if (prefs.sharePhoneInternet) PhoneInternetGateway.offer(carAddresses) else null
                val msg = offer ?: BridgeMessage.InternetGateway(emptyList(), 0, "")
                if (msg != lastSent && !(lastSent == null && offer == null)) {
                    if (client.sendInternetGateway(msg)) lastSent = msg
                    android.util.Log.i("PhoneGateway", "offered ${msg.hosts} port ${msg.port}")
                }
                sleep(30_000L)
            }
        } catch (_: InterruptedException) {
        }
    }

    private fun pingLoop(client: BridgeClientSession) {
        try {
            while (!client.channel.isClosed) {
                Thread.sleep(BridgeConstants.PING_INTERVAL_MS)
                if (System.currentTimeMillis() - client.lastSeenMs > BridgeConstants.READ_TIMEOUT_MS) {
                    client.channel.close()
                    return
                }
                if (!client.ping()) return
            }
        } catch (_: InterruptedException) {
        }
    }

    private fun standbyDetail(): String = tr(
        "En espera · Se conectará automáticamente al detectar el Bluetooth del coche.",
        "Standby · Will connect automatically when car Bluetooth is detected.",
        "Bereitschaft · Verbindet automatisch, sobald Fahrzeug-Bluetooth erkannt wird.",
        "In attesa · Si connetterà automaticamente al rilevamento del Bluetooth auto.",
        "Em espera · Liga automaticamente ao detetar o Bluetooth do carro.",
    )

    private fun handleCarBtDisconnected() {
        val prefsRef = if (::prefs.isInitialized) prefs else CompanionPrefs(this)
        if (!prefsRef.bluetoothTriggeredScan || !prefsRef.useBluetooth) return
        val s = session
        if (s == null || s.channel.isClosed) {
            BridgeState.update {
                it.copy(
                    phase = BridgeState.Phase.STOPPED,
                    transport = "",
                    carAppVersion = "",
                    carVersionCode = 0,
                    otaInProgress = false,
                    detail = standbyDetail(),
                )
            }
            shutdown()
        } else {
            searchDeadlineMs = System.currentTimeMillis() + POST_DISCONNECT_GRACE_MS
        }
    }

    private fun shutdown() {
        running = false
        if (runningInstance === this) runningInstance = null
        session?.channel?.close()
        activeClientSession = null
        session = null
        if (BridgeState.current.phase != BridgeState.Phase.STOPPED) {
            BridgeState.update {
                it.copy(
                    phase = BridgeState.Phase.STOPPED,
                    transport = "",
                    carAppVersion = "",
                    carVersionCode = 0,
                    otaInProgress = false,
                )
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        if (runningInstance === this) runningInstance = null
        wifiNetworkCallback?.let { cb ->
            runCatching { getSystemService(android.net.ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) }
            wifiNetworkCallback = null
        }
        if (phoneBatteryReceiverRegistered) {
            runCatching { unregisterReceiver(phoneBatteryReceiver) }
            phoneBatteryReceiverRegistered = false
        }
        session?.channel?.close()
        super.onDestroy()
    }

    private fun goForeground(text: String): Boolean = runCatching {
        val n = buildNotification(text)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }.onFailure { e ->
        BridgeState.update {
            it.copy(
                phase = BridgeState.Phase.STOPPED,
                detail = tr(
                    "Android no dejó arrancar la conexión en segundo plano: ${e.message}",
                    "Android blocked starting the background connection: ${e.message}",
                    "Android hat die Hintergrundverbindung blockiert: ${e.message}",
                    "O Android não permitiu iniciar a ligação em segundo plano: ${e.message}",
                ),
            )
        }
    }.isSuccess

    private fun notifyText(text: String) {
        runCatching { getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, buildNotification(text)) }
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_route)
            .setContentTitle("Qonecta Unit Companion")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    private fun appVersion(): String =
        runCatching { packageManager.getPackageInfo(packageName, 0).versionName ?: "" }.getOrDefault("")

    private fun executeHttpFetch(req: BridgeMessage.HttpFetch): BridgeMessage.HttpResult {
        val urlStr = req.url.trim()
        if (!urlStr.startsWith("http://") && !urlStr.startsWith("https://")) {
            return BridgeMessage.HttpResult(req.id, status = 400, error = "invalid_url")
        }
        // #162: a token never travels in clear text over the internet; plain http with one only to home/Tailscale.
        val hasAuth = req.headers.keys.any { it.equals("Authorization", ignoreCase = true) }
        if (hasAuth && urlStr.startsWith("http://") && !HaUrlPolicy.allowed(urlStr)) {
            return BridgeMessage.HttpResult(req.id, status = 400, error = "cleartext_token_refused")
        }
        val compactHaStates = req.headers.entries.any {
            it.key.equals(HaStatesCompactor.HEADER, ignoreCase = true) && it.value == HaStatesCompactor.HA_STATES
        }
        return try {
            val u = java.net.URL(urlStr)
            val timeout = req.timeoutMs.coerceIn(3_000, 30_000)
            val conn = (u.openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = req.method.uppercase().ifBlank { "GET" }
                connectTimeout = timeout
                readTimeout = timeout
                setRequestProperty("User-Agent", "QonectaUnit/1.0 (Leapmotor C10; Android Companion Bridge)")
                setRequestProperty("Accept", "application/json, text/plain, */*")
                if (!req.contentType.isNullOrBlank()) {
                    setRequestProperty("Content-Type", req.contentType)
                }
                for ((hk, hv) in req.headers) {
                    if (hk.isNotBlank() && !hk.equals(HaStatesCompactor.HEADER, ignoreCase = true)) setRequestProperty(hk, hv)
                }
                if (!req.body.isNullOrEmpty() && requestMethod != "GET") {
                    doOutput = true
                }
            }
            if (!req.body.isNullOrEmpty() && conn.doOutput) {
                conn.outputStream.use { out ->
                    out.write(req.body!!.toByteArray(java.nio.charset.StandardCharsets.UTF_8))
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            // Límite seguro de 1.5 MB para transporte rápido por Bluetooth RFCOMM / TCP. La lista de estados de Home
            // Assistant se lee entera (hasta 12 MB) y se reduce aquí, en el móvil, antes de cruzar el puente.
            val cap = if (compactHaStates && code in 200..299) 12_000_000 else 1_500_000
            val read = stream?.bufferedReader(java.nio.charset.StandardCharsets.UTF_8)?.use { reader ->
                val sb = StringBuilder()
                val buf = CharArray(8192)
                var n: Int
                while (reader.read(buf).also { n = it } != -1) {
                    sb.append(buf, 0, n)
                    if (sb.length >= cap) break
                }
                sb.toString()
            }.orEmpty()
            val text = if (compactHaStates && code in 200..299) HaStatesCompactor.compact(read) else read
            val host = u.host.orEmpty()
            BridgeState.update {
                it.copy(
                    dataRequestsServed = it.dataRequestsServed + 1,
                    lastDataHost = host,
                )
            }
            BridgeMessage.HttpResult(
                id = req.id,
                status = code,
                body = text,
                error = if (code in 200..299) null else "HTTP $code",
            )
        } catch (e: Exception) {
            BridgeMessage.HttpResult(
                id = req.id,
                status = 0,
                body = "",
                error = e.message ?: e::class.java.simpleName,
            )
        }
    }

    private fun sleep(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
        }
    }
}
