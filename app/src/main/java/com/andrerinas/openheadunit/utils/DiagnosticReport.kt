package com.andrerinas.openheadunit.utils

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.media.AudioManager
import android.os.Build
import java.util.ArrayDeque

/** Small, shareable report. Never exports saved credentials or raw protocol payloads. */
object DiagnosticReport {
    fun build(context: Context): String {
        val settings = Settings(context)
        val ssid = settings.hotspotSsid
        val password = settings.hotspotPassword
        val lines = ArrayDeque<String>()
        fun accept(line: String) {
            DiagnosticReportRedactor.redact(line, ssid, password)?.let {
                if (lines.size == 6000) lines.removeFirst()
                lines.addLast(it)
            }
        }
        val history = DiagnosticJournal.snapshot()
        val source = if (settings.logSource == Settings.LogSource.APPLOG_FILE)
            AppLog.currentLogFile ?: AppLog.lastLogFile else null
        if (history.isNotEmpty()) {
            history.forEach(::accept)
        } else if (source?.isFile == true) {
            source.useLines { it.forEach(::accept) }
        } else {
            val process = ProcessBuilder("logcat", "-d", "-v", "threadtime", "OPENHU:V", "*:S")
                .redirectErrorStream(true).start()
            try {
                process.inputStream.bufferedReader().useLines { it.forEach(::accept) }
                check(process.waitFor() == 0) { "Could not read the app logs" }
            } finally { process.destroy() }
        }
        return buildString {
            appendLine("DiAuto ${context.packageManager.getPackageInfo(context.packageName, 0).versionName} · diagnostic report")
            appendLine("Android=${Build.VERSION.RELEASE}; API=${Build.VERSION.SDK_INT}")
            appendLine("Head unit: ${Build.MANUFACTURER} ${Build.MODEL}; board=${Build.BOARD}; build=${Build.DISPLAY}")
            // The car's public code on qonecta.app: the admin finds the car and its account from it (21/12).
            val carCode = com.headqlink.unit.update.UnitUpdateClient.carCode(context)
            appendLine("Qonecta car: ${carCode.ifBlank { if (com.headqlink.unit.update.UnitUpdateClient.isLinked(context)) "linked (code not received yet)" else "not linked" }}; Leapmotor model setting=${settings.c10Variant.ifBlank { "-" }}")
            appendLine(widevineLine())
            appendLine(com.headqlink.unit.sound.SoundFx.availableEffectsLine())
            appendLine("Wireless mode=${settings.wifiConnectionMode}; native transport=${settings.nativeApTransport}")
            appendLine("Hotspot auto-enable=${settings.autoEnableHotspot}; hotspot state=${SoftApStateReader.read(context)}")
            appendLine("Hotspot name saved=${settings.hotspotSsid.isNotBlank()}; password saved=${settings.hotspotPassword.isNotEmpty()}")
            appendLine("Logging level=${settings.exporterLogLevel}; source=${settings.logSource}")
            appendLine("Saved credentials, network addresses and protocol payloads are omitted.")
            appendLine("--- Hotspot and network interfaces at report time (read-only) ---")
            HotspotNetworkProbe.report(context).forEach { appendLine(it) }
            appendLine("--- Audio routing & Bluetooth state snapshot (read-only) ---")
            audioAndBtSnapshot(context).forEach { appendLine(it) }
            appendLine("--- Vehicle & hardware sensors snapshot (read-only) ---")
            runCatching {
                appendLine(com.headqlink.unit.extended.SafeSensorDiagnosticScanner.scan(context))
            }.onFailure { err ->
                appendLine("Sensor scan skipped: ${err.message}")
            }
            appendLine("--- Last app crashes (newest first) ---")
            appendLine(CrashRecorder.read(context).ifBlank { "No crash recorded." })
            appendLine("--- Recent app logs (up to 6000 lines) ---")
            if (lines.isEmpty()) appendLine("No recent app logs available. Reproduce the issue and save a new report.")
            lines.forEach { appendLine(it) }
            // Not in the app's own log: which apps were opened and how they ended, never what they wrote.
            append(com.headqlink.unit.bridgehost.CompanionBridgeHost.myAppsLog(context))
            appendLine()
        }
    }

    /** The report plus the CarPlay sessions and the Wi-Fi channel: what the settings save and what «Enviar a Qonecta» sends. */
    fun buildFull(appCtx: Context): String = buildString {
        append(build(appCtx))
        appendLine()
        appendLine("--- Qonecta 5 GHz Accelerator ---")
        appendLine("Channel: ${com.andrerinas.openheadunit.aap.AapService.wifiDirectChannelInfo.value ?: "idle"}")
        appendLine("Coexistence warning: ${com.andrerinas.openheadunit.aap.AapService.wifiCoexistenceWarning.value ?: "none"}")
        appendLine()
        appendLine("--- CarPlay Session Logs ---")
        for (name in com.shilapi.xcertplay.SessionLogFile.REPORT_NAMES) {
            val f = java.io.File(appCtx.filesDir, "logs/$name")
            if (f.isFile) {
                appendLine("[$name]")
                f.useLines { seq ->
                    seq.forEach { ln ->
                        com.shilapi.xcertplay.DiagnosticRedactor.redact(ln)?.let { appendLine(it) }
                    }
                }
            }
        }
        appendLine()
        appendLine("--- Extended Vehicle Probes (Read-Only) ---")
        appendLine(runCatching { com.headqlink.unit.extended.SafeSensorDiagnosticScanner.scan(appCtx) }.getOrDefault("unavailable"))
    }

    /**
     * The head unit's Widevine (the DRM Netflix and Prime Video ask for): level and version only, never the
     * device's unique id. Netflix and Prime let you sign in on the car but refuse to play (#201, #204);
     * the same sites play in Qonecta+ on a phone, so this tells us what the car's own DRM is.
     */
    internal fun widevineLine(): String = runCatching {
        val uuid = java.util.UUID(-0x121074568629b532L, -0x5c37d8232ae2de13L)
        if (!android.media.MediaDrm.isCryptoSchemeSupported(uuid)) return@runCatching "Widevine: not supported"
        val drm = android.media.MediaDrm(uuid)
        try {
            fun prop(name: String) = runCatching { drm.getPropertyString(name) }.getOrNull()?.takeIf { it.isNotBlank() } ?: "?"
            "Widevine: level=${prop("securityLevel")}; version=${prop("version")}; " +
                "hdcp=${prop("hdcpLevel")}/${prop("maxHdcpLevel")}; systemId=${prop("systemId")}"
        } finally {
            drm.close()
        }
    }.getOrElse { "Widevine: unavailable (${it.javaClass.simpleName})" }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun audioAndBtSnapshot(context: Context): List<String> {
        val out = ArrayList<String>(4)
        runCatching {
            val am = context.getSystemService(AudioManager::class.java)
            if (am == null) {
                out.add("AudioManager: unavailable")
            } else {
                val musicVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                val musicMax = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val voiceVol = am.getStreamVolume(AudioManager.STREAM_VOICE_CALL)
                val voiceMax = am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL)
                out.add(
                    "Audio: mode=${am.mode}; musicActive=${am.isMusicActive}; " +
                        "speaker=${am.isSpeakerphoneOn}; btSco=${am.isBluetoothScoOn}; btA2dp=${am.isBluetoothA2dpOn}; " +
                        "musicVol=$musicVol/$musicMax; voiceVol=$voiceVol/$voiceMax"
                )
            }
        }.onFailure { err ->
            out.add("AudioManager snapshot skipped: ${err.javaClass.simpleName}")
        }
        runCatching {
            val bm = context.getSystemService(BluetoothManager::class.java)
            val adapter = bm?.adapter
            if (adapter == null) {
                out.add("Bluetooth: adapter unavailable")
            } else {
                val enabled = runCatching { adapter.isEnabled }.getOrNull()
                val state = runCatching { adapter.state }.getOrNull()
                val hfp = runCatching { adapter.getProfileConnectionState(BluetoothProfile.HEADSET) }.getOrNull()
                val a2dp = runCatching { adapter.getProfileConnectionState(BluetoothProfile.A2DP) }.getOrNull()
                out.add("Bluetooth: enabled=$enabled; state=$state; hfpProfile=$hfp; a2dpProfile=$a2dp")
            }
        }.onFailure { err ->
            out.add("Bluetooth snapshot skipped: ${err.javaClass.simpleName}")
        }
        return out
    }
}
