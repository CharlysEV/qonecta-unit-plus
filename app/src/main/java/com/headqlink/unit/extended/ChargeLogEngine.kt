package com.headqlink.unit.extended

import android.content.Context
import com.andrerinas.openheadunit.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Registro automático local de cargas y curva real de potencia (**kW vs % SoC**) para el
 * Leapmotor C10 — alimentado únicamente por las sondas de solo lectura de [SafeLeapBatteryProbe].
 *
 * - Detecta automáticamente cuando enchufas el coche (`chargingStatus == 1` CA o `2` CC).
 * - Registra la curva de potencia estimada (`% SoC → kW`) punto a punto.
 * - Al desenchufar o finalizar, guarda la sesión en disco (`qu_charge_log.json`, máx. 40 sesiones)
 *   con kWh añadidos, potencia pico/media, duración y coste estimado en euros.
 */
object ChargeLogEngine {

    private const val FILE_NAME = "qu_charge_log.json"
    private const val MAX_SESSIONS = 40
    private const val DEFAULT_EUR_PER_KWH = 0.14
    private const val DEFAULT_DC_EUR_PER_KWH = 0.45

    data class CurvePoint(val socPct: Int, val powerKw: Double)

    data class ChargeSession(
        val id: Long,
        val startTimeMs: Long,
        val endTimeMs: Long,
        val isDc: Boolean,
        val startSoc: Double,
        val endSoc: Double,
        val addedKwh: Double,
        val peakKw: Double,
        val avgKw: Double,
        val eurPerKwh: Double,
        val curve: List<CurvePoint> = emptyList(),
    ) {
        val durationMin: Int get() = (((endTimeMs - startTimeMs).coerceAtLeast(60_000L)) / 60_000L).toInt()
        val estimatedCostEur: Double get() = addedKwh * eurPerKwh
    }

    data class State(
        val liveSession: ChargeSession? = null,
        val livePowerKw: Double = Double.NaN,
        val history: List<ChargeSession> = emptyList(),
    )

    data class VehicleChargeProfile(
        val id: String,
        val settingKey: String,
        val label: String,
        val shortLabel: String,
        val chipLabel: String,
        val nominalKwh: Double,
        val voltageV: Int,
        val horsePowerCv: Int,
        val motorPowerKw: Double,
        val peakKw: Double,
        val charge30to80Min: Int,
        val wltpRangeKm: Int,
        val wltpKwhPer100: Double,
        val zeroTo100Sec: Double,
        val consumptionFactor: Double,
        val avgDcChargeKw: Double,
        val isReev: Boolean,
        val yAxisMaxKw: Double,
        val refCurve: List<CurvePoint>,
        val torqueNm: Int = 320,
        val massKg: Double = 2050.0,
        val topSpeedKmh: Int = 170,
        val obcMaxKw: Double = 11.0,
        val drivetrain: String = "RWD",
        val charge10to80Min: Int = 0,
        val lengthMm: Int = 4739,
        val widthMm: Int = 1900,
        val heightMm: Int = 1680,
        val wheelbaseMm: Int = 2825,
        val groundClearanceMm: Int = 180,
        val trunkLiters: String = "435/1410 L",
        val tyresSpec: String = "245/45 R20",
        val modelFamily: String = "C10",
    ) {
        /** [label] in the app language (the REEV name and the power unit are written in Spanish in the table). */
        fun localLabel(ctx: Context): String = label.replace("EV Híbrido (REEV)", ctx.getString(R.string.qw_reev_name))

        /** [shortLabel] with the power unit of the app language (CV, hp, PS…). */
        fun localShortLabel(ctx: Context): String = shortLabel.replace(" CV)", " " + ctx.getString(R.string.qw_hp_unit) + ")")
    }

    /** Curva de referencia CC real del Leapmotor C10 Pro 400V (69,9 kWh LFP, pico 84 kW, 30–80% en 30 min). */
    val C10_REF_DC_CURVE: List<CurvePoint> = listOf(
        CurvePoint(10, 74.0),
        CurvePoint(20, 82.0),
        CurvePoint(30, 84.0),
        CurvePoint(40, 83.0),
        CurvePoint(50, 78.0),
        CurvePoint(60, 68.0),
        CurvePoint(70, 56.0),
        CurvePoint(80, 42.0),
        CurvePoint(90, 24.0),
        CurvePoint(98, 9.0),
    )

    /** Curva de referencia CC real del Leapmotor C10 ProMax / ProMax AWD 800V (81,9 kWh, pico 180 kW, 30–80% en 22 min). */
    val C10_800V_REF_DC_CURVE: List<CurvePoint> = listOf(
        CurvePoint(10, 158.0),
        CurvePoint(18, 180.0),
        CurvePoint(30, 180.0),
        CurvePoint(40, 174.0),
        CurvePoint(50, 156.0),
        CurvePoint(60, 128.0),
        CurvePoint(70, 98.0),
        CurvePoint(80, 68.0),
        CurvePoint(90, 36.0),
        CurvePoint(98, 12.0),
    )

    /** Curva de referencia CC real del Leapmotor C10 EV Híbrido REEV (28,4 kWh, pico 64 kW, 30–80% en 18 min). */
    val C10_REEV_REF_DC_CURVE: List<CurvePoint> = listOf(
        CurvePoint(10, 55.0),
        CurvePoint(25, 64.0),
        CurvePoint(40, 62.0),
        CurvePoint(55, 55.0),
        CurvePoint(70, 43.0),
        CurvePoint(80, 30.0),
        CurvePoint(90, 17.0),
        CurvePoint(98, 7.0),
    )

    val B03X_PRO_REF_DC_CURVE: List<CurvePoint> = listOf(
        CurvePoint(10, 88.0),
        CurvePoint(20, 98.0),
        CurvePoint(30, 100.0),
        CurvePoint(40, 96.0),
        CurvePoint(50, 86.0),
        CurvePoint(60, 74.0),
        CurvePoint(70, 60.0),
        CurvePoint(80, 44.0),
        CurvePoint(90, 24.0),
        CurvePoint(98, 9.0),
    )

    val B03X_PROMAX_REF_DC_CURVE: List<CurvePoint> = listOf(
        CurvePoint(10, 116.0),
        CurvePoint(20, 130.0),
        CurvePoint(30, 133.0),
        CurvePoint(40, 126.0),
        CurvePoint(50, 112.0),
        CurvePoint(60, 96.0),
        CurvePoint(70, 78.0),
        CurvePoint(80, 56.0),
        CurvePoint(90, 30.0),
        CurvePoint(98, 10.0),
    )

    val B05_PRO_REF_DC_CURVE: List<CurvePoint> = listOf(
        CurvePoint(10, 122.0),
        CurvePoint(20, 136.0),
        CurvePoint(30, 140.0),
        CurvePoint(40, 134.0),
        CurvePoint(50, 118.0),
        CurvePoint(60, 102.0),
        CurvePoint(70, 82.0),
        CurvePoint(80, 60.0),
        CurvePoint(90, 32.0),
        CurvePoint(98, 11.0),
    )

    val B05_PROMAX_REF_DC_CURVE: List<CurvePoint> = listOf(
        CurvePoint(10, 146.0),
        CurvePoint(20, 164.0),
        CurvePoint(30, 168.0),
        CurvePoint(40, 158.0),
        CurvePoint(50, 138.0),
        CurvePoint(60, 114.0),
        CurvePoint(70, 88.0),
        CurvePoint(80, 62.0),
        CurvePoint(90, 34.0),
        CurvePoint(98, 12.0),
    )

    val B10_PRO_REF_DC_CURVE: List<CurvePoint> = listOf(
        CurvePoint(10, 122.0),
        CurvePoint(20, 136.0),
        CurvePoint(30, 140.0),
        CurvePoint(40, 134.0),
        CurvePoint(50, 118.0),
        CurvePoint(60, 100.0),
        CurvePoint(70, 82.0),
        CurvePoint(80, 58.0),
        CurvePoint(90, 32.0),
        CurvePoint(98, 11.0),
    )

    val B10_PROMAX_REF_DC_CURVE: List<CurvePoint> = listOf(
        CurvePoint(10, 146.0),
        CurvePoint(20, 164.0),
        CurvePoint(30, 168.0),
        CurvePoint(40, 158.0),
        CurvePoint(50, 138.0),
        CurvePoint(60, 114.0),
        CurvePoint(70, 88.0),
        CurvePoint(80, 62.0),
        CurvePoint(90, 34.0),
        CurvePoint(98, 12.0),
    )

    val PROFILE_C10_PRO = VehicleChargeProfile(
        id = "c10_pro",
        settingKey = "pro",
        label = "Leapmotor C10 Pro 400V · 69,9 kWh",
        shortLabel = "C10 Pro 400V (215 CV)",
        chipLabel = "Pro",
        nominalKwh = 69.9,
        voltageV = 400,
        horsePowerCv = 215,
        motorPowerKw = 158.0,
        peakKw = 84.0,
        charge30to80Min = 30,
        wltpRangeKm = 420,
        wltpKwhPer100 = 18.8,
        zeroTo100Sec = 7.5,
        consumptionFactor = 1.04,
        avgDcChargeKw = 72.0,
        isReev = false,
        yAxisMaxKw = 100.0,
        refCurve = C10_REF_DC_CURVE,
    )

    val PROFILE_C10_PROMAX = VehicleChargeProfile(
        id = "c10_promax",
        settingKey = "promax",
        label = "Leapmotor C10 ProMax 800V · 81,9 kWh",
        shortLabel = "C10 ProMax 800V (299 CV)",
        chipLabel = "ProMax",
        nominalKwh = 81.9,
        voltageV = 800,
        horsePowerCv = 299,
        motorPowerKw = 220.0,
        peakKw = 180.0,
        charge30to80Min = 22,
        wltpRangeKm = 510,
        wltpKwhPer100 = 18.0,
        zeroTo100Sec = 6.64,
        consumptionFactor = 1.00,
        avgDcChargeKw = 136.0,
        isReev = false,
        yAxisMaxKw = 200.0,
        refCurve = C10_800V_REF_DC_CURVE,
    )

    val PROFILE_C10_PROMAX_AWD = VehicleChargeProfile(
        id = "c10_promax_awd",
        settingKey = "promax_awd",
        label = "Leapmotor C10 ProMax AWD 800V · 81,9 kWh",
        shortLabel = "C10 ProMax AWD (598 CV)",
        chipLabel = "ProMax AWD",
        nominalKwh = 81.9,
        voltageV = 800,
        horsePowerCv = 598,
        motorPowerKw = 440.0,
        peakKw = 180.0,
        charge30to80Min = 22,
        wltpRangeKm = 437,
        wltpKwhPer100 = 20.9,
        zeroTo100Sec = 4.01,
        consumptionFactor = 1.16,
        avgDcChargeKw = 136.0,
        isReev = false,
        yAxisMaxKw = 200.0,
        refCurve = C10_800V_REF_DC_CURVE,
        drivetrain = "AWD",
    )

    val PROFILE_C10_REEV = VehicleChargeProfile(
        id = "c10_reev",
        settingKey = "reev",
        label = "Leapmotor C10 EV Híbrido (REEV) · 28,4 kWh",
        shortLabel = "C10 REEV (215 CV)",
        chipLabel = "REEV",
        nominalKwh = 28.4,
        voltageV = 400,
        horsePowerCv = 215,
        motorPowerKw = 158.0,
        peakKw = 64.0,
        charge30to80Min = 18,
        wltpRangeKm = 970,
        wltpKwhPer100 = 16.2,
        zeroTo100Sec = 8.5,
        consumptionFactor = 0.90,
        avgDcChargeKw = 50.0,
        isReev = true,
        yAxisMaxKw = 80.0,
        refCurve = C10_REEV_REF_DC_CURVE,
    )

    val PROFILE_B10_PRO = VehicleChargeProfile(
        id = "b10_pro",
        settingKey = "b10_pro",
        label = "Leapmotor B10 Pro 400V · 60,8 kWh",
        shortLabel = "B10 Pro (218 CV)",
        chipLabel = "B10 Pro",
        nominalKwh = 60.8,
        voltageV = 400,
        horsePowerCv = 218,
        motorPowerKw = 160.0,
        peakKw = 140.0,
        charge30to80Min = 18,
        wltpRangeKm = 400,
        wltpKwhPer100 = 17.5,
        zeroTo100Sec = 7.5,
        consumptionFactor = 0.97,
        avgDcChargeKw = 102.0,
        isReev = false,
        yAxisMaxKw = 160.0,
        refCurve = B10_PRO_REF_DC_CURVE,
        torqueNm = 240,
        massKg = 1780.0,
        topSpeedKmh = 170,
        obcMaxKw = 11.0,
        drivetrain = "RWD",
        charge10to80Min = 25,
        lengthMm = 4515,
        widthMm = 1885,
        heightMm = 1655,
        wheelbaseMm = 2735,
        groundClearanceMm = 170,
        trunkLiters = "430/1700 L",
        tyresSpec = "225/50 R18",
        modelFamily = "B10",
    )

    /**
     * European B10 with the small pack (#206, «Life»): 56.2 kWh, 361 km WLTP, same 218 CV motor. Same pack as the
     * B05 Pro, so Auto cannot tell them apart: it is picked by hand in «Modelo Leapmotor».
     */
    val PROFILE_B10_LIFE = VehicleChargeProfile(
        id = "b10_life",
        settingKey = "b10_life",
        label = "Leapmotor B10 Life 400V · 56,2 kWh",
        shortLabel = "B10 Life (218 CV)",
        chipLabel = "B10 Life",
        nominalKwh = 56.2,
        voltageV = 400,
        horsePowerCv = 218,
        motorPowerKw = 160.0,
        peakKw = 140.0,
        charge30to80Min = 19,
        wltpRangeKm = 361,
        wltpKwhPer100 = 15.6,
        zeroTo100Sec = 7.5,
        consumptionFactor = 0.96,
        avgDcChargeKw = 95.0,
        isReev = false,
        yAxisMaxKw = 160.0,
        refCurve = B10_PRO_REF_DC_CURVE,
        torqueNm = 240,
        massKg = 1740.0,
        topSpeedKmh = 170,
        obcMaxKw = 11.0,
        drivetrain = "RWD",
        charge10to80Min = 26,
        lengthMm = 4515,
        widthMm = 1885,
        heightMm = 1655,
        wheelbaseMm = 2735,
        groundClearanceMm = 170,
        trunkLiters = "430/1700 L",
        tyresSpec = "225/50 R18",
        modelFamily = "B10",
    )

    val PROFILE_B10_PROMAX = VehicleChargeProfile(
        id = "b10_promax",
        settingKey = "b10_promax",
        // European B10 Pro Max: 67.1 kWh (#6). Same pack as the B05 ProMax, so Auto cannot tell them apart.
        label = "Leapmotor B10 ProMax 400V · 67,1 kWh",
        shortLabel = "B10 ProMax (218 CV)",
        chipLabel = "B10 ProMax",
        nominalKwh = 67.1,
        voltageV = 400,
        horsePowerCv = 218,
        motorPowerKw = 160.0,
        peakKw = 168.0,
        charge30to80Min = 18,
        wltpRangeKm = 434, // official WLTP for the 67.1 kWh European B10 ProMax (#6)
        wltpKwhPer100 = 17.8,
        zeroTo100Sec = 7.5,
        consumptionFactor = 0.99,
        avgDcChargeKw = 115.0,
        isReev = false,
        yAxisMaxKw = 200.0,
        refCurve = B10_PROMAX_REF_DC_CURVE,
        torqueNm = 240,
        massKg = 1845.0,
        topSpeedKmh = 170,
        obcMaxKw = 11.0,
        drivetrain = "RWD",
        charge10to80Min = 25,
        lengthMm = 4515,
        widthMm = 1885,
        heightMm = 1655,
        wheelbaseMm = 2735,
        groundClearanceMm = 170,
        trunkLiters = "430/1700 L",
        tyresSpec = "225/50 R18",
        modelFamily = "B10",
    )

    val PROFILE_B05_PRO = VehicleChargeProfile(
        id = "b05_pro",
        settingKey = "b05_pro",
        label = "Leapmotor B05 Pro 400V · 56,2 kWh",
        shortLabel = "B05 Pro (218 CV)",
        chipLabel = "B05 Pro",
        nominalKwh = 56.2,
        voltageV = 400,
        horsePowerCv = 218,
        motorPowerKw = 160.0,
        peakKw = 140.0,
        charge30to80Min = 16,
        wltpRangeKm = 401,
        wltpKwhPer100 = 15.8,
        zeroTo100Sec = 7.5,
        consumptionFactor = 0.88,
        avgDcChargeKw = 105.0,
        isReev = false,
        yAxisMaxKw = 160.0,
        refCurve = B05_PRO_REF_DC_CURVE,
        torqueNm = 240,
        massKg = 1749.0,
        topSpeedKmh = 170,
        obcMaxKw = 11.0,
        drivetrain = "RWD",
        charge10to80Min = 0,
        lengthMm = 4430,
        widthMm = 1880,
        heightMm = 1520,
        wheelbaseMm = 2735,
        groundClearanceMm = 154,
        trunkLiters = "345/1400 L",
        tyresSpec = "225/45 R19 · 235/45 R19",
        modelFamily = "B05",
    )

    val PROFILE_B05_PROMAX = VehicleChargeProfile(
        id = "b05_promax",
        settingKey = "b05_promax",
        label = "Leapmotor B05 ProMax 400V · 67,1 kWh",
        shortLabel = "B05 ProMax (218 CV)",
        chipLabel = "B05 ProMax",
        nominalKwh = 67.1,
        voltageV = 400,
        horsePowerCv = 218,
        motorPowerKw = 160.0,
        peakKw = 168.0,
        charge30to80Min = 18,
        wltpRangeKm = 482,
        wltpKwhPer100 = 15.9,
        zeroTo100Sec = 6.64,
        consumptionFactor = 0.88,
        avgDcChargeKw = 112.0,
        isReev = false,
        yAxisMaxKw = 200.0,
        refCurve = B05_PROMAX_REF_DC_CURVE,
        torqueNm = 240,
        massKg = 1837.0,
        topSpeedKmh = 170,
        obcMaxKw = 11.0,
        drivetrain = "RWD",
        charge10to80Min = 0,
        lengthMm = 4430,
        widthMm = 1880,
        heightMm = 1520,
        wheelbaseMm = 2735,
        groundClearanceMm = 154,
        trunkLiters = "345/1400 L",
        tyresSpec = "225/45 R19 · 235/45 R19",
        modelFamily = "B05",
    )

    val PROFILE_B03X_PRO = VehicleChargeProfile(
        id = "b03x_pro",
        settingKey = "b03x_pro",
        label = "Leapmotor B03X Pro 400V · 39,8 kWh",
        shortLabel = "B03X Pro (176 CV)",
        chipLabel = "B03X Pro",
        nominalKwh = 39.8,
        voltageV = 400,
        horsePowerCv = 176,
        motorPowerKw = 130.0,
        peakKw = 100.0,
        charge30to80Min = 16,
        wltpRangeKm = 292,
        wltpKwhPer100 = 15.5,
        zeroTo100Sec = 8.6,
        consumptionFactor = 0.86,
        avgDcChargeKw = 75.0,
        isReev = false,
        yAxisMaxKw = 120.0,
        refCurve = B03X_PRO_REF_DC_CURVE,
        torqueNm = 200,
        massKg = 1920.0,
        topSpeedKmh = 160,
        obcMaxKw = 11.0,
        drivetrain = "FWD",
        charge10to80Min = 0,
        lengthMm = 4270,
        widthMm = 1810,
        heightMm = 1635,
        wheelbaseMm = 2605,
        groundClearanceMm = 175,
        trunkLiters = "510/1605 L",
        tyresSpec = "215/50 R18",
        modelFamily = "B03X",
    )

    val PROFILE_B03X_PROMAX = VehicleChargeProfile(
        id = "b03x_promax",
        settingKey = "b03x_promax",
        label = "Leapmotor B03X ProMax 400V · 53,0 kWh",
        shortLabel = "B03X ProMax (197 CV)",
        chipLabel = "B03X ProMax",
        nominalKwh = 53.0,
        voltageV = 400,
        horsePowerCv = 197,
        motorPowerKw = 145.0,
        peakKw = 133.0,
        charge30to80Min = 16,
        wltpRangeKm = 382,
        wltpKwhPer100 = 15.7,
        zeroTo100Sec = 8.6,
        consumptionFactor = 0.87,
        avgDcChargeKw = 99.0,
        isReev = false,
        yAxisMaxKw = 150.0,
        refCurve = B03X_PROMAX_REF_DC_CURVE,
        torqueNm = 200,
        massKg = 2020.0,
        topSpeedKmh = 160,
        obcMaxKw = 11.0,
        drivetrain = "FWD",
        charge10to80Min = 0,
        lengthMm = 4270,
        widthMm = 1810,
        heightMm = 1635,
        wheelbaseMm = 2605,
        groundClearanceMm = 175,
        trunkLiters = "510/1605 L",
        tyresSpec = "215/50 R18",
        modelFamily = "B03X",
    )

    val PROFILE_C10_400V = PROFILE_C10_PRO
    val PROFILE_C10_800V = PROFILE_C10_PROMAX

    val ALL_PROFILES: List<VehicleChargeProfile> = listOf(
        PROFILE_C10_PRO,
        PROFILE_C10_PROMAX,
        PROFILE_C10_PROMAX_AWD,
        PROFILE_C10_REEV,
        PROFILE_B10_LIFE,
        PROFILE_B10_PRO,
        PROFILE_B10_PROMAX,
        PROFILE_B05_PRO,
        PROFILE_B05_PROMAX,
        PROFILE_B03X_PRO,
        PROFILE_B03X_PROMAX,
    )

    /** Detecta automáticamente la variante Leapmotor a partir de AutoSDK; sin coche usa C10 ProMax 800V por defecto. */
    fun detectProfile(nominalBatteryKwh: Double, isReev: Boolean): VehicleChargeProfile = when {
        isReev || (!nominalBatteryKwh.isNaN() && nominalBatteryKwh in 18.0..34.0) -> PROFILE_C10_REEV
        !nominalBatteryKwh.isNaN() && nominalBatteryKwh in 35.0..46.0 -> PROFILE_B03X_PRO
        !nominalBatteryKwh.isNaN() && nominalBatteryKwh in 46.1..54.6 -> PROFILE_B03X_PROMAX
        !nominalBatteryKwh.isNaN() && nominalBatteryKwh in 54.7..58.5 -> PROFILE_B05_PRO
        !nominalBatteryKwh.isNaN() && nominalBatteryKwh in 58.6..63.9 -> PROFILE_B10_PRO
        !nominalBatteryKwh.isNaN() && nominalBatteryKwh in 64.0..67.9 -> PROFILE_B05_PROMAX
        !nominalBatteryKwh.isNaN() && nominalBatteryKwh in 68.0..69.2 -> PROFILE_B10_PROMAX
        !nominalBatteryKwh.isNaN() && nominalBatteryKwh in 69.3..75.9 -> PROFILE_C10_PRO
        !nominalBatteryKwh.isNaN() && nominalBatteryKwh >= 76.0 -> PROFILE_C10_PROMAX
        else -> PROFILE_C10_PROMAX
    }

    /** Resuelve la variante respetando el ajuste manual del usuario (`"pro"`, `"promax"`, `"promax_awd"`, `"reev"`, `"b10_*"`, `"b05_*"`, `"b03x_*"`) o AutoSDK (`"auto"`). */
    fun resolveProfile(
        variantOverride: String?,
        nominalBatteryKwh: Double,
        isReev: Boolean,
    ): VehicleChargeProfile = when (variantOverride?.trim()?.lowercase()) {
        "pro" -> PROFILE_C10_PRO
        "promax" -> PROFILE_C10_PROMAX
        "promax_awd" -> PROFILE_C10_PROMAX_AWD
        "reev" -> PROFILE_C10_REEV
        "b10_life" -> PROFILE_B10_LIFE
        "b10_pro" -> PROFILE_B10_PRO
        "b10_promax" -> PROFILE_B10_PROMAX
        "b05_pro" -> PROFILE_B05_PRO
        "b05_promax" -> PROFILE_B05_PROMAX
        "b03x_pro" -> PROFILE_B03X_PRO
        "b03x_promax" -> PROFILE_B03X_PROMAX
        else -> detectProfile(nominalBatteryKwh, isReev)
    }

    private var loaded = false
    private val history = ArrayList<ChargeSession>()
    private var activeId = 0L
    private var activeStartMs = 0L
    private var activeIsDc = false
    private var activeStartSoc = Double.NaN
    private var activeStartKwh = Double.NaN
    private var lastSoc = Double.NaN
    private var lastKwh = Double.NaN
    private var lastSampleMs = 0L
    private var peakKw = 0.0
    private var liveKw = Double.NaN
    private val activeCurve = LinkedHashMap<Int, Double>()

    @Volatile var currentPvpcEurKwh: Double = Double.NaN

    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val f = File(context.filesDir, FILE_NAME)
        if (!f.exists()) return
        runCatching {
            val arr = JSONArray(f.readText())
            history.clear()
            for (i in 0 until arr.length()) {
                fromJson(arr.optJSONObject(i))?.let { history.add(it) }
            }
        }
    }

    enum class BatteryTempBand { UNKNOWN, COLD, COOL, OPTIMAL, HOT }

    /**
     * Temperatura real de la batería HV (solo lectura honesta):
     * en DEMO devuelve 26,0 °C; en uso real lee `batTempMinC` recibido desde Companion Cloud.
     */
    fun resolveBatteryTempC(
        snap: SafeLeapBatteryProbe.VehicleSnapshot,
        nowMs: Long = System.currentTimeMillis(),
    ): Double {
        if (snap.isDemo) return 26.0
        return com.headqlink.unit.bridgehost.CompanionBridgeHost.cloudEnrich.value
            ?.takeIf { it.isFresh(nowMs) && !it.batTempMinC.isNaN() }
            ?.batTempMinC
            ?: Double.NaN
    }

    fun classifyBatteryTemp(tempC: Double): BatteryTempBand = when {
        tempC.isNaN() -> BatteryTempBand.UNKNOWN
        tempC < 10.0 -> BatteryTempBand.COLD
        tempC < 18.0 -> BatteryTempBand.COOL
        tempC <= 40.0 -> BatteryTempBand.OPTIMAL
        else -> BatteryTempBand.HOT
    }

    @Synchronized
    fun onSnapshot(
        context: Context?,
        snap: SafeLeapBatteryProbe.VehicleSnapshot,
        nowMs: Long = System.currentTimeMillis(),
        variantOverride: String? = null,
    ): State {
        if (context != null && !loaded) ensureLoaded(context)
        val activeProfile = resolveProfile(variantOverride, snap.nominalBatteryKwh, snap.isReev)
        if (snap.isDemo) return demoState(nowMs, activeProfile)

        val charging = snap.chargingStatus == 1 || snap.chargingStatus == 2
        val isDc = snap.chargingStatus == 2
        val soc = snap.socPct
        val kwh = if (!snap.usableBatteryKwh.isNaN()) snap.usableBatteryKwh
        else if (!soc.isNaN() && !snap.nominalBatteryKwh.isNaN()) (soc / 100.0) * snap.nominalBatteryKwh
        else if (!soc.isNaN()) (soc / 100.0) * activeProfile.nominalKwh else Double.NaN

        val cloudPowerKw = com.headqlink.unit.bridgehost.CompanionBridgeHost.cloudEnrich.value
            ?.takeIf { it.isFresh(nowMs) && (nowMs - it.receivedAtMs) <= 90_000L && !it.cloudPowerKw.isNaN() }
            ?.let { abs(it.cloudPowerKw) }
            ?.takeIf { it >= 1.2 }

        if (charging && !soc.isNaN()) {
            if (activeId == 0L) {
                activeId = nowMs
                activeStartMs = nowMs
                activeIsDc = isDc
                activeStartSoc = soc
                activeStartKwh = kwh
                lastSoc = soc
                lastKwh = kwh
                lastSampleMs = nowMs
                peakKw = cloudPowerKw ?: if (isDc) 45.0 else 7.2
                liveKw = peakKw
                activeCurve.clear()
                activeCurve[soc.toInt().coerceIn(0, 100)] = liveKw
            } else {
                activeIsDc = activeIsDc || isDc
                if (cloudPowerKw != null) {
                    liveKw = cloudPowerKw.coerceIn(1.2, 220.0)
                    peakKw = max(peakKw, liveKw)
                    activeCurve[soc.toInt().coerceIn(0, 100)] = liveKw
                }
                val dtHours = (nowMs - lastSampleMs) / 3_600_000.0
                if (dtHours >= 15.0 / 3600.0 && !kwh.isNaN() && !lastKwh.isNaN()) {
                    val dkwh = kwh - lastKwh
                    if (dkwh > 0.02) {
                        val estKw = (dkwh / dtHours).coerceIn(1.5, 220.0)
                        if (cloudPowerKw == null) {
                            liveKw = if (liveKw.isNaN()) estKw else (liveKw * 0.6 + estKw * 0.4)
                            peakKw = max(peakKw, liveKw)
                            activeCurve[soc.toInt().coerceIn(0, 100)] = liveKw
                        }
                        lastKwh = kwh
                        lastSampleMs = nowMs
                    }
                }
                lastSoc = soc
            }
            val added = if (!kwh.isNaN() && !activeStartKwh.isNaN()) (kwh - activeStartKwh).coerceAtLeast(0.0) else 0.0
            val durH = max(1.0 / 60.0, (nowMs - activeStartMs) / 3_600_000.0)
            val avg = if (added > 0.1) (added / durH).coerceIn(1.0, 200.0) else liveKw.takeIf { !it.isNaN() } ?: 7.0
            val price = resolvePrice(activeIsDc, context)
            val live = ChargeSession(
                id = activeId,
                startTimeMs = activeStartMs,
                endTimeMs = nowMs,
                isDc = activeIsDc,
                startSoc = activeStartSoc,
                endSoc = soc,
                addedKwh = added,
                peakKw = peakKw,
                avgKw = avg,
                eurPerKwh = price,
                curve = activeCurve.entries.sortedBy { it.key }.map { CurvePoint(it.key, it.value) },
            )
            return State(liveSession = live, livePowerKw = liveKw, history = history.toList())
        } else if (activeId != 0L) {
            // Fin de carga: guardar si añadió al menos 1,0 kWh o 2% SoC
            val endKwh = if (!kwh.isNaN()) kwh else lastKwh
            val added = if (!endKwh.isNaN() && !activeStartKwh.isNaN()) (endKwh - activeStartKwh).coerceAtLeast(0.0) else 0.0
            val dSoc = if (!lastSoc.isNaN() && !activeStartSoc.isNaN()) abs(lastSoc - activeStartSoc) else 0.0
            if (added >= 1.0 || dSoc >= 2.0) {
                val durH = max(1.0 / 60.0, (nowMs - activeStartMs) / 3_600_000.0)
                val avg = (added / durH).coerceIn(1.5, 200.0)
                val finished = ChargeSession(
                    id = activeId,
                    startTimeMs = activeStartMs,
                    endTimeMs = nowMs,
                    isDc = activeIsDc,
                    startSoc = activeStartSoc,
                    endSoc = if (!lastSoc.isNaN()) lastSoc else activeStartSoc,
                    addedKwh = added,
                    peakKw = max(peakKw, avg),
                    avgKw = avg,
                    eurPerKwh = resolvePrice(activeIsDc, context),
                    curve = activeCurve.entries.sortedBy { it.key }.map { CurvePoint(it.key, it.value) },
                )
                history.add(0, finished)
                while (history.size > MAX_SESSIONS) history.removeAt(history.lastIndex)
                if (context != null) persist(context)
            }
            activeId = 0L
            liveKw = Double.NaN
        }

        return State(liveSession = null, livePowerKw = Double.NaN, history = history.toList())
    }

    /**
     * €/kWh for a charge. The prices the driver set in Qonecta Companion (synced to the car) win
     * (#100): before, home charges ignored them and used the PVPC of the moment or a generic price.
     * Without synced prices: PVPC of the moment if the Guide loaded it, else the generic defaults.
     */
    private fun resolvePrice(isDc: Boolean, context: Context?): Double {
        val synced = context?.let { ctx ->
            runCatching { com.andrerinas.openheadunit.utils.Settings(ctx) }.getOrNull()
                ?.takeIf { it.tariffUpdatedAtMs > 0L }
        }
        return priceFor(
            isDc = isDc,
            syncedHomeEurKwh = synced?.tariffHomeElecEur?.toDouble(),
            syncedDcEurKwh = synced?.tariffDcFastEur?.toDouble(),
            pvpcEurKwh = currentPvpcEurKwh,
        )
    }

    /** Pure price rule behind [resolvePrice], unit-tested. */
    internal fun priceFor(
        isDc: Boolean,
        syncedHomeEurKwh: Double?,
        syncedDcEurKwh: Double?,
        pvpcEurKwh: Double,
    ): Double = when {
        isDc && syncedDcEurKwh != null && syncedDcEurKwh in 0.05..3.50 -> syncedDcEurKwh
        isDc -> DEFAULT_DC_EUR_PER_KWH
        syncedHomeEurKwh != null && syncedHomeEurKwh in 0.02..3.50 -> syncedHomeEurKwh
        !pvpcEurKwh.isNaN() && pvpcEurKwh in 0.02..0.80 -> pvpcEurKwh
        else -> DEFAULT_EUR_PER_KWH
    }

    fun demoState(
        nowMs: Long = System.currentTimeMillis(),
        profile: VehicleChargeProfile = PROFILE_C10_PROMAX,
    ): State {
        val h1 = when {
            profile.isReev -> ChargeSession(
                id = nowMs - 86_400_000L,
                startTimeMs = nowMs - 86_400_000L - 21 * 60_000L,
                endTimeMs = nowMs - 86_400_000L,
                isDc = true,
                startSoc = 20.0,
                endSoc = 82.0,
                addedKwh = 17.6,
                peakKw = 64.0,
                avgKw = 50.3,
                eurPerKwh = 0.45,
                curve = listOf(
                    CurvePoint(20, 62.0), CurvePoint(30, 64.0), CurvePoint(45, 60.0),
                    CurvePoint(60, 51.0), CurvePoint(72, 40.0), CurvePoint(82, 28.0),
                ),
            )
            profile.voltageV == 800 -> ChargeSession(
                id = nowMs - 86_400_000L,
                startTimeMs = nowMs - 86_400_000L - 24 * 60_000L,
                endTimeMs = nowMs - 86_400_000L,
                isDc = true,
                startSoc = 18.0,
                endSoc = 82.0,
                addedKwh = 52.4,
                peakKw = 180.0,
                avgKw = 131.0,
                eurPerKwh = 0.45,
                curve = listOf(
                    CurvePoint(18, 176.0), CurvePoint(28, 180.0), CurvePoint(40, 173.0),
                    CurvePoint(52, 152.0), CurvePoint(64, 120.0), CurvePoint(74, 88.0), CurvePoint(82, 64.0),
                ),
            )
            else -> ChargeSession(
                id = nowMs - 86_400_000L,
                startTimeMs = nowMs - 86_400_000L - 34 * 60_000L,
                endTimeMs = nowMs - 86_400_000L,
                isDc = true,
                startSoc = 18.0,
                endSoc = 82.0,
                addedKwh = 44.7,
                peakKw = 84.0,
                avgKw = 74.2,
                eurPerKwh = 0.45,
                curve = listOf(
                    CurvePoint(18, 79.0), CurvePoint(28, 84.0), CurvePoint(40, 82.5),
                    CurvePoint(52, 76.0), CurvePoint(64, 65.0), CurvePoint(74, 51.0), CurvePoint(82, 39.0),
                ),
            )
        }
        val kwh2 = ((profile.nominalKwh * 0.38) * 10.0).roundToInt() / 10.0
        val dur2Min = ((kwh2 / 7.2) * 60.0).roundToInt().coerceAtLeast(25)
        val h2 = ChargeSession(
            id = nowMs - 3 * 86_400_000L,
            startTimeMs = nowMs - 3 * 86_400_000L - dur2Min * 60_000L,
            endTimeMs = nowMs - 3 * 86_400_000L,
            isDc = false,
            startSoc = 42.0,
            endSoc = 80.0,
            addedKwh = kwh2,
            peakKw = 7.4,
            avgKw = 7.2,
            eurPerKwh = 0.11,
            curve = listOf(CurvePoint(42, 7.3), CurvePoint(60, 7.4), CurvePoint(80, 7.1)),
        )
        val kwh3 = ((profile.nominalKwh * 0.45) * 10.0).roundToInt() / 10.0
        val dur3Min = ((kwh3 / 7.3) * 60.0).roundToInt().coerceAtLeast(30)
        val h3 = ChargeSession(
            id = nowMs - 6 * 86_400_000L,
            startTimeMs = nowMs - 6 * 86_400_000L - dur3Min * 60_000L,
            endTimeMs = nowMs - 6 * 86_400_000L,
            isDc = false,
            startSoc = 35.0,
            endSoc = 80.0,
            addedKwh = kwh3,
            peakKw = 7.4,
            avgKw = 7.3,
            eurPerKwh = 0.10,
            curve = listOf(CurvePoint(35, 7.4), CurvePoint(60, 7.4), CurvePoint(80, 7.2)),
        )
        return State(liveSession = null, livePowerKw = Double.NaN, history = listOf(h1, h2, h3))
    }

    internal fun toJson(s: ChargeSession): JSONObject = JSONObject().apply {
        put("id", s.id)
        put("start", s.startTimeMs)
        put("end", s.endTimeMs)
        put("dc", s.isDc)
        put("startSoc", s.startSoc)
        put("endSoc", s.endSoc)
        put("kwh", s.addedKwh)
        put("peakKw", s.peakKw)
        put("avgKw", s.avgKw)
        put("price", s.eurPerKwh)
        val arr = JSONArray()
        for (p in s.curve) {
            arr.put(JSONObject().put("s", p.socPct).put("k", p.powerKw))
        }
        put("curve", arr)
    }

    internal fun fromJson(o: JSONObject?): ChargeSession? {
        if (o == null) return null
        val curve = ArrayList<CurvePoint>()
        val arr = o.optJSONArray("curve")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                curve.add(CurvePoint(p.optInt("s"), p.optDouble("k")))
            }
        }
        return ChargeSession(
            id = o.optLong("id"),
            startTimeMs = o.optLong("start"),
            endTimeMs = o.optLong("end"),
            isDc = o.optBoolean("dc"),
            startSoc = o.optDouble("startSoc"),
            endSoc = o.optDouble("endSoc"),
            addedKwh = o.optDouble("kwh"),
            peakKw = o.optDouble("peakKw"),
            avgKw = o.optDouble("avgKw"),
            eurPerKwh = o.optDouble("price", DEFAULT_EUR_PER_KWH),
            curve = curve,
        )
    }

    private fun persist(context: Context) {
        runCatching {
            val arr = JSONArray()
            for (s in history) arr.put(toJson(s))
            File(context.filesDir, FILE_NAME).writeText(arr.toString())
        }
    }
}
