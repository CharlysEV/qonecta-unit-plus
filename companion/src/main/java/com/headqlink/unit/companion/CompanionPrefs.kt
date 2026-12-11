package com.headqlink.unit.companion

import android.content.Context

/** Lo que el Companion recuerda del coche emparejado. */
class CompanionPrefs(context: Context) {
    private val appCtx = context.applicationContext
    private val p = appCtx.getSharedPreferences("companion", Context.MODE_PRIVATE)

    init {
        CompanionI18n.init(appCtx)
    }

    /** Idioma preferido: "" (automático del sistema), "es", "en", "de" o "pt". */
    var appLang: String
        get() = p.getString("app_lang", "") ?: ""
        set(v) {
            CompanionI18n.setPreferredLanguage(appCtx, v)
        }

    var carBtAddress: String?
        get() = p.getString("car_bt", null)
        set(v) = p.edit().putString("car_bt", v).apply()

    var carBtName: String?
        get() = p.getString("car_bt_name", null)
        set(v) = p.edit().putString("car_bt_name", v).apply()

    /** When the user last declined the car association prompt, to not ask again for a while. */
    var carAssociationDeclinedAtMs: Long
        get() = p.getLong("car_assoc_declined_at", 0L)
        set(v) = p.edit().putLong("car_assoc_declined_at", v).apply()

    var token: String?
        get() = p.getString("token", null)
        set(v) = p.edit().putString("token", v).apply()

    var carName: String?
        get() = p.getString("car_name", null)
        set(v) = p.edit().putString("car_name", v).apply()

    /** Fingerprint of the paired car's bridge key (#134): any other key is refused. */
    var carKeyPin: String?
        get() = p.getString("car_key_pin", null)
        set(v) = p.edit().putString("car_key_pin", v).apply()

    /** The paired car has spoken over the encrypted bridge: never fall back to plain text with it. */
    var carSecure: Boolean
        get() = p.getBoolean("car_secure", false)
        set(v) = p.edit().putBoolean("car_secure", v).apply()

    /** The paired car answered in plain text (older Qonecta Unit): use the old bridge until it says it can encrypt. */
    var carLegacy: Boolean
        get() = p.getBoolean("car_legacy", false)
        set(v) = p.edit().putBoolean("car_legacy", v).apply()

    /** Key fingerprint read from the pairing QR ("" if the code was typed). */
    var pairQrCarKey: String
        get() = p.getString("pair_qr_car_key", "").orEmpty()
        set(v) = p.edit().putString("pair_qr_car_key", v).apply()

    /** IPs locales conocidas del coche (obtenidas del QR, descubrimiento UDP o última conexión Wi-Fi). */
    var carIps: List<String>
        get() = p.getString("car_ips", "").orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.matches(Regex("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$")) }
            .distinct()
        set(v) {
            val clean = v.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(6)
            p.edit().putString("car_ips", clean.joinToString(",")).apply()
        }

    /** El usuario quiere que el Companion busque el coche (se apaga con "Olvidar coche"). */
    var enabled: Boolean
        get() = p.getBoolean("enabled", true)
        set(v) = p.edit().putBoolean("enabled", v).apply()

    /** Arranca el escaneo del coche automáticamente al detectar su Bluetooth y lo para al desconectar. */
    var bluetoothTriggeredScan: Boolean
        get() = p.getBoolean("bt_triggered_scan", true)
        set(v) = p.edit().putBoolean("bt_triggered_scan", v).apply()

    var lastRouteSummary: String?
        get() = p.getString("last_route", null)
        set(v) = p.edit().putString("last_route", v).apply()

    var githubRepo: String
        get() = p.getString("github_repo", "CharlysEV/qonecta-unit")?.takeIf { it.isNotBlank() } ?: "CharlysEV/qonecta-unit"
        set(v) = p.edit().putString("github_repo", v.trim().ifBlank { "CharlysEV/qonecta-unit" }).apply()

    var githubCompanionRepo: String
        get() = p.getString("github_companion_repo", "CharlysEV/qonecta-unit-companion")?.takeIf { it.isNotBlank() } ?: "CharlysEV/qonecta-unit-companion"
        set(v) = p.edit().putString("github_companion_repo", v.trim().ifBlank { "CharlysEV/qonecta-unit-companion" }).apply()

    var githubToken: String
        get() = p.getString("github_token", "") ?: ""
        set(v) = p.edit().putString("github_token", v.trim()).apply()

    var customDnsHost: String
        get() = p.getString("custom_dns_host", "") ?: ""
        set(v) = p.edit().putString("custom_dns_host", v.trim()).apply()

    var expertMode: Boolean
        get() = p.getBoolean("expert_mode", false)
        set(v) = p.edit().putBoolean("expert_mode", v).apply()

    var coldInstallExpanded: Boolean
        get() = p.getBoolean("cold_install_expanded", false)
        set(v) = p.edit().putBoolean("cold_install_expanded", v).apply()

    /** Casilla independiente en el móvil: conectar por Bluetooth RFCOMM (viajes, tarifas, rutas y datos sin Wi-Fi). */
    var useBluetooth: Boolean
        get() = p.getBoolean("use_bluetooth", true)
        set(v) = p.edit().putBoolean("use_bluetooth", v).apply()

    /** Casilla independiente en el móvil: usar enlace Wi-Fi rápido cuando haya Android Auto o Hotspot. Desmárcala para Solo Bluetooth puro. */
    var useWifi: Boolean
        get() = p.getBoolean("use_wifi", true)
        set(v) = p.edit().putBoolean("use_wifi", v).apply()

    var tutorialStep: Int
        get() = p.getInt("install_tutorial_step", 0).coerceIn(0, 4)
        set(v) = p.edit().putInt("install_tutorial_step", v.coerceIn(0, 4)).apply()

    var usbExportDoneAtMs: Long
        get() = p.getLong("usb_export_done_at_ms", 0L)
        set(v) = p.edit().putLong("usb_export_done_at_ms", v).apply()

    var legalDisclaimerAccepted: Boolean
        get() = p.getBoolean("legal_disclaimer_accepted_v1", false)
        set(v) = p.edit().putBoolean("legal_disclaimer_accepted_v1", v).apply()

    var chargeNotificationsEnabled: Boolean
        get() = p.getBoolean("charge_notifications_enabled", true)
        set(v) = p.edit().putBoolean("charge_notifications_enabled", v).apply()

    var tyreAlertNotificationsEnabled: Boolean
        get() = p.getBoolean("tyre_alert_notifications_enabled", true)
        set(v) = p.edit().putBoolean("tyre_alert_notifications_enabled", v).apply()

    var safetyOpenAlertsEnabled: Boolean
        get() = p.getBoolean("safety_open_alerts_enabled", true)
        set(v) = p.edit().putBoolean("safety_open_alerts_enabled", v).apply()

    /** Minutes parked with the car open before the alert: 0 (at the first reading), 5 or 15 (#142). */
    var openAlertGraceMin: Int
        get() = p.getInt("open_alert_grace_min", 5).let { if (it in OPEN_ALERT_GRACE_CHOICES) it else 5 }
        set(v) = p.edit().putInt("open_alert_grace_min", v).apply()

    var chargeInterruptedAlertsEnabled: Boolean
        get() = p.getBoolean("charge_interrupted_alerts_enabled", true)
        set(v) = p.edit().putBoolean("charge_interrupted_alerts_enabled", v).apply()

    var climateLeftOnAlertsEnabled: Boolean
        get() = p.getBoolean("climate_left_on_alerts_enabled", true)
        set(v) = p.edit().putBoolean("climate_left_on_alerts_enabled", v).apply()

    var chargeTargetPct: Int
        get() = p.getInt("charge_target_pct", 80).coerceIn(50, 100)
        set(v) = p.edit().putInt("charge_target_pct", v.coerceIn(50, 100)).apply()

    var chargeTargetAlertEnabled: Boolean
        get() = p.getBoolean("charge_target_alert_enabled", true)
        set(v) = p.edit().putBoolean("charge_target_alert_enabled", v).apply()

    val anyBackgroundAlertEnabled: Boolean
        get() = chargeNotificationsEnabled ||
            tyreAlertNotificationsEnabled ||
            safetyOpenAlertsEnabled ||
            chargeInterruptedAlertsEnabled ||
            climateLeftOnAlertsEnabled ||
            chargeTargetAlertEnabled

    // --- Auto-actualizador de Qonecta Companion (qonecta.app) ---
    var lastUpdateCheckAtMs: Long
        get() = p.getLong("upd_last_check_ms", 0L)
        set(v) = p.edit().putLong("upd_last_check_ms", v).apply()

    var lastSeenVersionCode: Long
        get() = p.getLong("upd_last_seen_ver_code", 0L)
        set(v) = p.edit().putLong("upd_last_seen_ver_code", v).apply()

    var dismissedUpdateVersion: String
        get() = p.getString("upd_dismissed_ver", "") ?: ""
        set(v) = p.edit().putString("upd_dismissed_ver", v.trim()).apply()

    var pendingWhatsNewVersion: String
        get() = p.getString("upd_whats_new_ver", "") ?: ""
        set(v) = p.edit().putString("upd_whats_new_ver", v.trim()).apply()

    var pendingWhatsNewTitle: String
        get() = p.getString("upd_whats_new_title", "") ?: ""
        set(v) = p.edit().putString("upd_whats_new_title", v.trim()).apply()

    var pendingWhatsNewNotes: String
        get() = p.getString("upd_whats_new_notes", "") ?: ""
        set(v) = p.edit().putString("upd_whats_new_notes", v.trim()).apply()

    /** Lend the phone's internet to Qonecta Unit in the car (spares the car's data plan). On by default. */
    var sharePhoneInternet: Boolean
        get() = p.getBoolean("share_phone_internet", true)
        set(v) = p.edit().putBoolean("share_phone_internet", v).apply()

    // --- Logs en vivo de laboratorio hacia PC por Tailscale ---
    var labLiveLogEnabled: Boolean
        get() = p.getBoolean("lab_live_log_enabled", false)
        set(v) = p.edit().putBoolean("lab_live_log_enabled", v).apply()

    /** App preferida para abrir rutas desde el coche/móvil ("maps" o "waze"). */
    var preferredNavApp: String
        get() = p.getString("preferred_nav_app", "maps") ?: "maps"
        set(v) = p.edit().putString("preferred_nav_app", if (v == "waze") "waze" else "maps").apply()

    var labLiveLogUrl: String
        get() = p.getString("lab_live_log_url", TailscaleLabLogger.DEFAULT_BASE_URL)
            ?.takeIf { it.isNotBlank() } ?: TailscaleLabLogger.DEFAULT_BASE_URL
        set(v) = p.edit().putString("lab_live_log_url", v.trim().ifBlank { TailscaleLabLogger.DEFAULT_BASE_URL }).apply()

    /** Mostrar la foto oficial real de la nube (si está disponible) en lugar del 3D por defecto. */
    var preferCloudCarPhoto: Boolean
        get() = p.getBoolean("prefer_cloud_car_photo", true)
        set(v) = p.edit().putBoolean("prefer_cloud_car_photo", v).apply()

    /** Enseñar la foto propia del coche (OwnCarPhoto) en lugar de la oficial o del 3D; también la recibe Unit+. */
    var useOwnCarPhoto: Boolean
        get() = p.getBoolean("use_own_car_photo", false)
        set(v) = p.edit().putBoolean("use_own_car_photo", v).apply()

    /** ID del perfil oficial seleccionado ("" = detección automática / C10 ProMax). */
    var vehicleProfileId: String
        get() = p.getString("vehicle_profile_id", "") ?: ""
        set(v) = p.edit().putString("vehicle_profile_id", v.trim()).apply()

    /** IDs de botones de control remoto ocultados por el usuario (app + widget), p. ej. "trunk" para no abrir el maletero contra una pared. */
    var hiddenRemoteActions: Set<String>
        get() = p.getStringSet("hidden_remote_actions", emptySet())?.toSet() ?: emptySet()
        set(v) = p.edit().putStringSet("hidden_remote_actions", v.toSet()).apply()

    fun isRemoteActionHidden(actionId: String): Boolean = actionId in hiddenRemoteActions

    fun setRemoteActionHidden(actionId: String, hidden: Boolean) {
        val next = hiddenRemoteActions.toMutableSet()
        if (hidden) next.add(actionId) else next.remove(actionId)
        hiddenRemoteActions = next
    }

    val isPaired: Boolean
        get() = !token.isNullOrBlank()

    fun forgetCar() {
        p.edit().remove("token").remove("car_name").remove("car_bt").remove("car_bt_name").remove("car_ips")
            .remove("car_key_pin").remove("car_secure").remove("car_legacy").remove("pair_qr_car_key").apply()
    }
}

/** Choices for [CompanionPrefs.openAlertGraceMin]. */
val OPEN_ALERT_GRACE_CHOICES = listOf(0, 5, 15)
