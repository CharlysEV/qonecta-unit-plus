package com.headqlink.unit.extended

import android.content.Context
import android.content.res.Configuration
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.location.LocationManager
import android.os.Build
import android.provider.Settings as AndroidSettings
import java.io.File
import java.util.Locale

/**
 * Escáner pasivo de diagnóstico de 1 clic (100 % SOLO LECTURA).
 *
 * - Lista los sensores hardware reales de [SensorManager].
 * - Reporta el estado actual de [SafeLeapBatteryProbe] y [SafeDeviceSensorsProbe].
 * - Enumera el catálogo de propiedades de solo lectura de `android.car.CarPropertyManager.getPropertyList()`
 *   mediante reflexión segura, SIN llamar jamás a `set*`, sin sondear bucles ciegos y sin tocar
 *   ningún servicio privado de control OEM del vehículo.
 * - Lista las pantallas físicas de [DisplayManager] y el estado pasivo de red.
 */
object SafeSensorDiagnosticScanner {

    /** [includeCameras] only when the driver taps a scan: automatic reports never touch the camera service. */
    fun scan(context: Context, includeCameras: Boolean = false): String {
        val loc = Locale.US
        val snap = SafeLeapBatteryProbe.snapshot.value
        val hw = SafeDeviceSensorsProbe.snapshot()
        return buildString {
            appendLine("=== Qonecta Unit+ · Sonda de Sensores (100% SOLO LECTURA) ===")
            appendLine("Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})")
            appendLine("Red pasiva: ${hw.networkSummary.ifBlank { SafeDeviceSensorsProbe.readPassiveNetworkSummary(context).ifBlank { "desconocida" } }}")
            appendLine()

            appendLine("--- 1. AutoSDK Read-Only (${snap.activeLiveProbes}/${snap.totalLiveProbes} sondas vivas, ${snap.lastPollDurationMs} ms) ---")
            appendLine("Estado: ${snap.linkState} · Modelo: ${snap.displayModel} · Región: ${snap.salesRegion} · Volante: ${wheelSideLabel(snap.steeringWheelSide)}")
            appendLine(
                "SoC=${fmt(snap.socPct, "%")} · Rango=${fmt(snap.evRangeKm, " km")} · kWh=${fmt(snap.nominalBatteryKwh, " kWh")} · Carga=${snap.chargingStatus}",
            )
            appendLine(
                "Vel=${fmt(snap.speedKmh, " km/h")} · Marcha=${snap.gearCode} · Modo=${snap.driveMode} · Regen=${snap.regenMode} · Acel=${snap.accelMode} · Dir=${snap.steeringMode}",
            )
            appendLine(
                "Clima ON=${snap.acOn} · Izq=${fmt(snap.tempLeftC, "°C")} · Der=${fmt(snap.tempRightC, "°C")} · Tras=${fmt(snap.tempRearC, "°C")} · Ext=${fmt(snap.tempExteriorC, "°C")}" +
                    (if (snap.tempExteriorAgeMs >= 0) " (hace ${snap.tempExteriorAgeMs / 1000} s)" else ""),
            )
            appendLine(
                "Unidades: useMiles=${snap.useMiles} distUnit=${snap.distanceUnit} speedUnit=${snap.speedUnit} · Pantalla ON=${snap.screenOn} · NMEA=${snap.hasNmeaFix} · cb1=${snap.lastCb1Event}",
            )
            if (snap.respondedLiveKeys.isNotEmpty()) {
                appendLine("  ✓ Activas (${snap.respondedLiveKeys.size}): ${snap.respondedLiveKeys.joinToString(", ")}")
            }
            if (snap.failedLiveProbes.isNotEmpty()) {
                appendLine("  ✗ Sondas live sin respuesta (${snap.failedLiveProbes.size}):")
                for (f in snap.failedLiveProbes) {
                    appendLine("    • tx=${f.txCode} (${f.key}): ${f.reason}")
                }
            }
            if (snap.failedStaticProbes.isNotEmpty()) {
                appendLine("  ✗ Sondas estáticas sin respuesta (${snap.failedStaticProbes.size}):")
                for (f in snap.failedStaticProbes) {
                    appendLine("    • tx=${f.txCode} (${f.key}): ${f.reason}")
                }
            }
            appendLine()

            appendLine("--- 2. Sensores Hardware Android (SensorManager) ---")
            val sm = runCatching { context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager }.getOrNull()
            val list = runCatching { sm?.getSensorList(Sensor.TYPE_ALL).orEmpty() }.getOrDefault(emptyList())
            if (list.isEmpty()) {
                appendLine("(SensorManager devolvió 0 sensores)")
            } else {
                appendLine("Total detectados: ${list.size} (activos Qonecta: ${hw.activeHardwareCount})")
                for (s in list.take(40)) {
                    appendLine(
                        "  • [type=${s.type}] ${s.name} · vendor=${s.vendor} · max=${String.format(loc, "%.2f", s.maximumRange)}",
                    )
                }
                if (list.size > 40) appendLine("  … +${list.size - 40} sensores adicionales")
            }
            appendLine(
                "Lecturas IMU/Entorno: accel=${hw.hasAccelerometer} gyro=${hw.hasGyroscope} baro=${hw.hasBarometer} temp=${hw.hasAmbientTemp} humid=${hw.hasHumidity} compass=${hw.hasCompass} prox=${hw.hasProximity}",
            )
            appendLine(
                "  Pitch=${fmt(hw.pitchDeg, "°")} · Roll=${fmt(hw.rollDeg, "°")} · Rumbo=${fmt(hw.compassHeadingDeg, "°")} · Prox=${hw.proximityNear ?: "—"} · Presión=${fmt(hw.pressureHpa, " hPa")} · Alt=${fmt(hw.barometricAltitudeM, " m")} · Amb=${fmt(hw.ambientTempC, "°C")} · HR=${fmt(hw.relativeHumidityPct, "%")}",
            )
            appendLine()

            appendLine("--- 3. Pantallas físicas (DisplayManager) ---")
            val dm = runCatching { context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager }.getOrNull()
            val displays = runCatching { dm?.displays?.toList().orEmpty() }.getOrDefault(emptyList())
            for (d in displays) {
                val m = d.mode
                appendLine("  • Display ${d.displayId}: ${d.name} · ${m.physicalWidth}x${m.physicalHeight} @ ${String.format(loc, "%.0f", m.refreshRate)} Hz · flags=0x${d.flags.toString(16)}")
            }
            appendLine()

            appendLine("--- 4. Catálogo VHAL de solo lectura (android.car.CarPropertyManager.getPropertyList) ---")
            appendVhalReadOnlyCatalog(context, this)
            appendLine()

            appendLine("--- 5. GPS / NMEA y Entorno del sistema (solo lectura) ---")
            appendSystemEnvironmentSection(context, snap, this)
            appendLine()

            appendLine("--- 6. Telemetría Cloud / Companion en vivo ---")
            appendCloudCompanionSection(this)
            appendLine()

            if (com.andrerinas.openheadunit.BuildConfig.CAR_LAB && includeCameras) {
                appendLine("--- 7. Cámaras visibles (solo metadatos pasivos, sin abrir vídeo) ---")
                appendPassiveCameraInventory(context, this)
            }
        }
    }

    private fun appendPassiveCameraInventory(context: Context, out: StringBuilder) {
        val cm = runCatching { context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager }.getOrNull()
        if (cm == null) {
            out.appendLine("  CameraManager no disponible")
            return
        }
        val ids = runCatching { cm.cameraIdList }.getOrNull().orEmpty()
        if (ids.isEmpty()) {
            out.appendLine("  CameraManager expone 0 cámaras en esta pantalla")
            return
        }
        out.appendLine("  Cámaras detectadas: ${ids.size}")
        for (id in ids) {
            val info = runCatching {
                val chars = cm.getCameraCharacteristics(id)
                val facing = when (chars.get(CameraCharacteristics.LENS_FACING)) {
                    CameraCharacteristics.LENS_FACING_FRONT -> "FRONT"
                    CameraCharacteristics.LENS_FACING_BACK -> "BACK"
                    CameraCharacteristics.LENS_FACING_EXTERNAL -> "EXTERNAL"
                    else -> "UNKNOWN"
                }
                val size = chars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
                val dims = if (size != null) "${size.width}x${size.height}" else "—"
                "id=$id ($facing · $dims)"
            }.getOrDefault("id=$id (sin características)")
            out.appendLine("  • $info")
        }
    }

    private fun appendSystemEnvironmentSection(
        context: Context,
        snap: SafeLeapBatteryProbe.VehicleSnapshot,
        out: StringBuilder,
    ) {
        val loc = Locale.US
        val nmea = snap.nmeaFix
        if (nmea != null) {
            val altPart = if (nmea.altitudeM.isNaN()) "—" else "${String.format(loc, "%.0f", nmea.altitudeM)} m"
            val ageSec = ((System.currentTimeMillis() - nmea.timestampMs).coerceAtLeast(0L)) / 1000L
            out.appendLine("  NMEA AutoSDK: lat=${String.format(loc, "%.5f", nmea.lat)}, lon=${String.format(loc, "%.5f", nmea.lon)}, alt=$altPart (hace ${ageSec}s)")
        } else {
            out.appendLine("  NMEA AutoSDK: sin fix todavía")
        }

        val providers = runCatching {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            lm?.getProviders(true).orEmpty()
        }.getOrDefault(emptyList())
        out.appendLine("  LocationManager activos: ${if (providers.isEmpty()) "ninguno" else providers.joinToString(", ")}")

        val uiNight = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val nightLabel = when (uiNight) {
            Configuration.UI_MODE_NIGHT_YES -> "NOCHE"
            Configuration.UI_MODE_NIGHT_NO -> "DÍA"
            else -> "INDEFINIDO"
        }
        val brightness = runCatching {
            AndroidSettings.System.getInt(context.contentResolver, AndroidSettings.System.SCREEN_BRIGHTNESS)
        }.getOrNull()
        out.appendLine("  UI sistema=$nightLabel · Brillo=${brightness ?: "—"}/255")

        val zones = readThermalZones(maxZones = 12)
        if (zones.isEmpty()) {
            out.appendLine("  Zonas térmicas SoC: no accesibles por política del sistema")
        } else {
            out.appendLine("  Zonas térmicas SoC (${zones.size}): ${zones.joinToString(" · ")}")
        }
    }

    private fun readThermalZones(maxZones: Int): List<String> = runCatching {
        val dir = File("/sys/class/thermal")
        val children = dir.listFiles { f -> f.isDirectory && f.name.startsWith("thermal_zone") }
            ?.sortedBy { it.name.removePrefix("thermal_zone").toIntOrNull() ?: Int.MAX_VALUE }
            ?: return emptyList()
        val out = ArrayList<String>()
        for (z in children) {
            if (out.size >= maxZones) break
            val rawTemp = runCatching { File(z, "temp").readText().trim().toDoubleOrNull() }.getOrNull() ?: continue
            val tempC = if (rawTemp > 200.0 || rawTemp < -200.0) rawTemp / 1000.0 else rawTemp
            if (tempC !in -20.0..120.0) continue
            val type = runCatching { File(z, "type").readText().trim() }.getOrNull().orEmpty().ifBlank { z.name }
            out.add("$type=${String.format(Locale.US, "%.1f°C", tempC)}")
        }
        out
    }.getOrDefault(emptyList())

    private fun appendCloudCompanionSection(out: StringBuilder) {
        val loc = Locale.US
        val c = com.headqlink.unit.bridgehost.CompanionBridgeHost.cloudEnrich.value
        if (c == null) {
            out.appendLine("  Sin paquete Cloud / Companion en memoria ahora")
            return
        }
        val ageSec = ((System.currentTimeMillis() - c.receivedAtMs).coerceAtLeast(0L)) / 1000L
        out.appendLine("  Fuente=${c.source} · hace ${ageSec}s · frescuraOK=${c.isFresh()}")
        out.appendLine(
            "  Odómetro=${fmt(c.odometerKm, " km")} · BatMin=${fmt(c.batTempMinC, "°C")} · Hab=${fmt(c.interiorTempC, "°C")} · Potencia=${fmt(c.cloudPowerKw, " kW")} (${fmt(c.batteryVoltageV, " V")} / ${fmt(c.batteryCurrentA, " A")})",
        )
        out.appendLine(
            "  SoCprec=${fmt(c.preciseSocPct, "%")} · TérmicaBat=${c.batteryThermalRequest} · VelLím=${fmt(c.speedLimitKmh, " km/h")} (on=${c.speedLimitActive}) · Gas=${fmt(c.fuelLiters, " L")} · Bloq=${c.locked}",
        )
        val tpms = c.tyresBar.map { bar ->
            if (bar.isNaN()) "—" else String.format(loc, "%.2f", bar)
        }
        val tpmsTemp = c.tyresTempC.map { temp ->
            if (temp.isNaN()) "—" else String.format(loc, "%.0f°C", temp)
        }
        val anyDoor = c.doors.any { it } || c.boot
        out.appendLine("  TPMS (DI/DD/TI/TD)=${tpms.joinToString("/")} bar · Temp=${tpmsTemp.joinToString("/")} · Puertas/MaleteroAbiertos=$anyDoor")
    }

    private fun appendVhalReadOnlyCatalog(context: Context, out: StringBuilder) {
        val vhal = SafeVhalReadOnlyProbe.snapshot()
        if (vhal.available) {
            out.appendLine(
                "  Sonda viva VHAL: expuestas=${vhal.exposedCount} · legibles=${vhal.readableKeys.size} · denegadas=${vhal.deniedKeys.size}",
            )
            if (vhal.readableKeys.isNotEmpty()) {
                out.appendLine("  ✓ VHAL activas: ${vhal.readableKeys.joinToString(", ")}")
                out.appendLine(
                    "    kW=${fmt(vhal.instantPowerKw, " kW")} · Vol=${fmt(vhal.steeringAngleDeg, "°")} · Odo=${fmt(vhal.odometerKm, " km")} · FrenoMano=${vhal.parkingBrakeOn} · Faros=${vhal.headlightsState} · Noche=${vhal.nightMode} · Ext=${fmt(vhal.outsideTempC, "°C")}",
                )
            }
            if (vhal.deniedKeys.isNotEmpty()) {
                out.appendLine("  ✗ VHAL denegadas por permiso OEM: ${vhal.deniedKeys.joinToString(", ")}")
            }
        }
        var carObj: Any? = null
        var disconnectMethod: java.lang.reflect.Method? = null
        try {
            val carCls = Class.forName("android.car.Car")
            val createCar = carCls.getMethod("createCar", Context::class.java)
            carObj = createCar.invoke(null, context.applicationContext)
            if (carObj == null) {
                out.appendLine("  android.car.Car no disponible en esta unidad.")
                return
            }
            disconnectMethod = runCatching { carCls.getMethod("disconnect") }.getOrNull()
            val getMgr = carCls.getMethod("getCarManager", String::class.java)
            val propMgr = getMgr.invoke(carObj, "property")
            if (propMgr == null) {
                out.appendLine("  CarPropertyManager no disponible.")
                return
            }
            val getList = propMgr.javaClass.getMethod("getPropertyList")
            val rawList = getList.invoke(propMgr) as? Collection<*> ?: emptyList<Any>()
            out.appendLine("  Propiedades VHAL expuestas por el sistema: ${rawList.size} (solo catálogo, 0 escrituras)")
            var shown = 0
            for (cfg in rawList) {
                if (cfg == null) continue
                val id = runCatching { cfg.javaClass.getMethod("getPropertyId").invoke(cfg) as? Int }.getOrNull() ?: continue
                val access = runCatching { cfg.javaClass.getMethod("getAccess").invoke(cfg) as? Int }.getOrNull() ?: -1
                // Solo listar propiedades legibles (access 1=READ, 3=READ_WRITE)
                if (access != 1 && access != 3) continue
                val known = KNOWN_VHAL_NAMES[id]
                if (known != null || shown < 25) {
                    val hex = "0x" + id.toUInt().toString(16).uppercase(Locale.US)
                    val accessTag = if (access == 1) "RO" else "RW"
                    out.appendLine("  • $hex [$accessTag] ${known ?: "VHAL_PROP"}")
                    shown++
                }
            }
            if (rawList.size > shown) {
                out.appendLine("  … +${rawList.size - shown} propiedades VHAL adicionales omitidas para brevedad")
            }
        } catch (t: Throwable) {
            out.appendLine("  android.car no accesible desde app de usuario (${t.javaClass.simpleName}: ${t.message?.take(90) ?: "sin permiso"})")
        } finally {
            if (carObj != null && disconnectMethod != null) {
                runCatching { disconnectMethod.invoke(carObj) }
            }
        }
    }

    private fun wheelSideLabel(code: Int): String = when (code) {
        1 -> "LHD (izq)"
        2 -> "RHD (der)"
        else -> "—"
    }

    private fun fmt(v: Double, suffix: String): String =
        if (v.isNaN()) "—" else String.format(Locale.US, "%.1f%s", v, suffix)

    private val KNOWN_VHAL_NAMES: Map<Int, String> = mapOf(
        0x11600106 to "INFO_EV_BATTERY_CAPACITY",
        0x11600204 to "PERF_ODOMETER",
        0x11600207 to "PERF_VEHICLE_SPEED",
        0x11600209 to "PERF_STEERING_ANGLE",
        0x11600308 to "RANGE_REMAINING",
        0x11600309 to "EV_BATTERY_LEVEL",
        0x1120030A to "EV_CHARGE_PORT_OPEN",
        0x1120030B to "EV_CHARGE_PORT_CONNECTED",
        0x1160030C to "EV_BATTERY_INSTANTANEOUS_CHARGE_RATE",
        0x17600309 to "TIRE_PRESSURE",
        0x11400400 to "GEAR_SELECTION",
        0x11400401 to "CURRENT_GEAR",
        0x11200402 to "PARKING_BRAKE_ON",
        0x11200407 to "NIGHT_MODE",
        0x11400408 to "TURN_SIGNAL_STATE",
        0x15600502 to "HVAC_TEMPERATURE_CURRENT",
        0x11600703 to "ENV_OUTSIDE_TEMPERATURE",
        0x16400B00 to "DOOR_POS",
        0x16200B02 to "DOOR_LOCK",
        0x11400E00 to "HEADLIGHTS_STATE",
        0x11400E01 to "HIGH_BEAM_LIGHTS_STATE",
    )
}
