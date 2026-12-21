package com.headqlink.unit.companion

import com.headqlink.unit.companion.cloud.CarCloudStore
import java.util.Locale

/**
 * Official Leapmotor vehicle specifications for Qonecta Companion (C10, B10, B05, B03X & T03).
 */
object LeapmotorVehicleCatalog {
    data class VehicleSpec(
        val id: String,
        val family: String,
        val name: String,
        val trim: String,
        val nominalKwh: Double,
        val wltpRangeKm: Int,
        val wltpKwhPer100: Double,
        val motorKw: Double,
        val horsePowerCv: Int,
        val torqueNm: Int,
        val zeroTo100Sec: Double,
        val topSpeedKmh: Int,
        val drivetrain: String,
        val obcMaxKw: Double,
        val dcMaxKw: Double,
        val dcFastLabel: String,
        val acMode2Label: String,
        val acMode3Label: String,
        val weightKg: Int,
        val dimensionsMm: String,
        val wheelbaseMm: Int,
        val groundClearanceMm: Int,
        val trunkLiters: String,
        val suspension: String,
        val brakes: String,
        val tyres: String,
        val isReev: Boolean = false,
        val tyreBarFrontCold: Double = 2.5,
        val tyreBarRearCold: Double = 2.5,
        val tyreBarFrontLoaded: Double = 2.7,
        val tyreBarRearLoaded: Double = 2.7,
    ) {
        fun recommendedTyreBar(wheelIndex: Int): Double =
            if (wheelIndex == 0 || wheelIndex == 1) tyreBarFrontCold else tyreBarRearCold

        fun loadedTyreBar(wheelIndex: Int): Double =
            if (wheelIndex == 0 || wheelIndex == 1) tyreBarFrontLoaded else tyreBarRearLoaded

        /** Devuelve -1 si baja (< rec - 0,30 bar), 1 si muy alta (> max(rec, plenaCarga) + 0,45 bar en caliente), 0 si normal. */
        fun tyreDeviationState(bar: Double, wheelIndex: Int): Int {
            if (bar.isNaN()) return 0
            val cold = recommendedTyreBar(wheelIndex)
            val top = maxOf(cold, loadedTyreBar(wheelIndex))
            return when {
                bar < cold - 0.30 - 1e-9 -> -1
                bar > top + 0.45 + 1e-9 -> 1
                else -> 0
            }
        }
    }

    val C10_PRO = VehicleSpec(
        id = "c10_pro",
        family = "C10",
        name = "Leapmotor C10 Pro",
        trim = "Pro · 400V",
        nominalKwh = 69.9,
        wltpRangeKm = 420,
        wltpKwhPer100 = 18.8,
        motorKw = 158.0,
        horsePowerCv = 215,
        torqueNm = 320,
        zeroTo100Sec = 7.5,
        topSpeedKmh = 170,
        drivetrain = "RWD",
        obcMaxKw = 11.0,
        dcMaxKw = 84.0,
        dcFastLabel = "30 min (30–80%, 84 kW)",
        acMode2Label = "11 kW OBC",
        acMode3Label = "11 kW AC",
        weightKg = 1980,
        dimensionsMm = "4739×1900×1680 mm",
        wheelbaseMm = 2825,
        groundClearanceMm = 180,
        trunkLiters = "435/1410 L",
        suspension = "McPherson / Multilink",
        brakes = "Disco ventilado / Disco",
        tyres = "235/55 R18 · 245/45 R20",
        tyreBarFrontCold = 2.5,
        tyreBarRearCold = 2.7,
        tyreBarFrontLoaded = 2.7,
        tyreBarRearLoaded = 2.7,
    )

    val C10_PROMAX = VehicleSpec(
        id = "c10_promax",
        family = "C10",
        name = "Leapmotor C10 ProMax",
        trim = "ProMax · 800V",
        nominalKwh = 81.9,
        wltpRangeKm = 510,
        wltpKwhPer100 = 18.0,
        motorKw = 220.0,
        horsePowerCv = 299,
        torqueNm = 360,
        zeroTo100Sec = 6.64,
        topSpeedKmh = 190,
        drivetrain = "RWD",
        obcMaxKw = 11.0,
        dcMaxKw = 180.0,
        dcFastLabel = "22 min (30–80%, 180 kW)",
        acMode2Label = "11 kW OBC",
        acMode3Label = "11 kW AC",
        weightKg = 2050,
        dimensionsMm = "4739×1900×1680 mm",
        wheelbaseMm = 2825,
        groundClearanceMm = 180,
        trunkLiters = "435/1410 L",
        suspension = "McPherson / Multilink",
        brakes = "Disco ventilado / Disco",
        tyres = "245/45 R20",
        tyreBarFrontCold = 2.5,
        tyreBarRearCold = 2.7,
        tyreBarFrontLoaded = 2.7,
        tyreBarRearLoaded = 2.7,
    )

    val C10_PROMAX_AWD = VehicleSpec(
        id = "c10_promax_awd",
        family = "C10",
        name = "Leapmotor C10 ProMax AWD",
        trim = "ProMax AWD · 800V",
        nominalKwh = 81.9,
        wltpRangeKm = 437,
        wltpKwhPer100 = 20.9,
        motorKw = 440.0,
        horsePowerCv = 598,
        torqueNm = 720,
        zeroTo100Sec = 4.01,
        topSpeedKmh = 190,
        drivetrain = "AWD",
        obcMaxKw = 11.0,
        dcMaxKw = 180.0,
        dcFastLabel = "22 min (30–80%, 180 kW)",
        acMode2Label = "11 kW OBC",
        acMode3Label = "11 kW AC",
        weightKg = 2210,
        dimensionsMm = "4739×1900×1680 mm",
        wheelbaseMm = 2825,
        groundClearanceMm = 180,
        trunkLiters = "435/1410 L",
        suspension = "McPherson / Multilink",
        brakes = "Disco ventilado / Disco",
        tyres = "245/45 R20",
        tyreBarFrontCold = 2.5,
        tyreBarRearCold = 2.7,
        tyreBarFrontLoaded = 2.7,
        tyreBarRearLoaded = 2.7,
    )

    val C10_REEV = VehicleSpec(
        id = "c10_reev",
        family = "C10",
        name = "Leapmotor C10 REEV",
        trim = "REEV · 28,4 kWh + 50 L",
        nominalKwh = 28.4,
        wltpRangeKm = 970,
        wltpKwhPer100 = 16.2,
        motorKw = 158.0,
        horsePowerCv = 215,
        torqueNm = 320,
        zeroTo100Sec = 8.5,
        topSpeedKmh = 170,
        drivetrain = "RWD",
        obcMaxKw = 6.6,
        dcMaxKw = 64.0,
        dcFastLabel = "18 min (30–80%, 64 kW)",
        acMode2Label = "6,6 kW OBC",
        acMode3Label = "6,6 kW AC",
        weightKg = 1980,
        dimensionsMm = "4739×1900×1680 mm",
        wheelbaseMm = 2825,
        groundClearanceMm = 180,
        trunkLiters = "435/1410 L",
        suspension = "McPherson / Multilink",
        brakes = "Disco ventilado / Disco",
        tyres = "235/55 R18 · 245/45 R20",
        isReev = true,
        tyreBarFrontCold = 2.5,
        tyreBarRearCold = 2.7,
        tyreBarFrontLoaded = 2.7,
        tyreBarRearLoaded = 2.7,
    )

    val B10_PRO = VehicleSpec(
        id = "b10_pro",
        family = "B10",
        name = "Leapmotor B10 Pro",
        trim = "Look · Pro",
        nominalKwh = 60.8,
        wltpRangeKm = 400,
        wltpKwhPer100 = 17.5,
        motorKw = 160.0,
        horsePowerCv = 218,
        torqueNm = 240,
        zeroTo100Sec = 7.5,
        topSpeedKmh = 170,
        drivetrain = "RWD",
        obcMaxKw = 11.0,
        dcMaxKw = 140.0,
        dcFastLabel = "25 min (10–80%, 140 kW)",
        acMode2Label = "22 h (0–100%, 3 kW)",
        acMode3Label = "7 h (0–100%, 11 kW)",
        weightKg = 1780,
        dimensionsMm = "4515×1885×1655 mm",
        wheelbaseMm = 2735,
        groundClearanceMm = 170,
        trunkLiters = "430/1700 L",
        suspension = "McPherson / Multibrazo",
        brakes = "Disco ventilado / Disco",
        tyres = "225/50 R18",
        tyreBarFrontCold = 2.3,
        tyreBarRearCold = 2.3,
        tyreBarFrontLoaded = 2.5,
        tyreBarRearLoaded = 2.5,
    )

    val B10_LIFE = VehicleSpec(
        id = "b10_life",
        family = "B10",
        name = "Leapmotor B10 Life",
        trim = "Life · 56,2 kWh",
        nominalKwh = 56.2,
        wltpRangeKm = 361,
        wltpKwhPer100 = 15.6,
        motorKw = 160.0,
        horsePowerCv = 218,
        torqueNm = 240,
        zeroTo100Sec = 7.5,
        topSpeedKmh = 170,
        drivetrain = "RWD",
        obcMaxKw = 11.0,
        dcMaxKw = 140.0,
        dcFastLabel = "25 min (10–80%, 140 kW)",
        acMode2Label = "22 h (0–100%, 3 kW)",
        acMode3Label = "7 h (0–100%, 11 kW)",
        weightKg = 1740,
        dimensionsMm = "4515×1885×1655 mm",
        wheelbaseMm = 2735,
        groundClearanceMm = 170,
        trunkLiters = "430/1700 L",
        suspension = "McPherson / Multibrazo",
        brakes = "Disco ventilado / Disco",
        tyres = "225/50 R18",
        tyreBarFrontCold = 2.3,
        tyreBarRearCold = 2.3,
        tyreBarFrontLoaded = 2.5,
        tyreBarRearLoaded = 2.5,
    )

    val B10_PROMAX = VehicleSpec(
        id = "b10_promax",
        family = "B10",
        name = "Leapmotor B10 ProMax",
        trim = "Design · ProMax",
        nominalKwh = 68.7,
        wltpRangeKm = 434,
        wltpKwhPer100 = 17.8,
        motorKw = 160.0,
        horsePowerCv = 218,
        torqueNm = 240,
        zeroTo100Sec = 7.5,
        topSpeedKmh = 170,
        drivetrain = "RWD",
        obcMaxKw = 11.0,
        dcMaxKw = 168.0,
        dcFastLabel = "25 min (10–80%, 168 kW)",
        acMode2Label = "26 h (0–100%, 3 kW)",
        acMode3Label = "8 h (0–100%, 11 kW)",
        weightKg = 1845,
        dimensionsMm = "4515×1885×1655 mm",
        wheelbaseMm = 2735,
        groundClearanceMm = 170,
        trunkLiters = "430/1700 L",
        suspension = "McPherson / Multibrazo",
        brakes = "Disco ventilado / Disco",
        tyres = "225/50 R18",
        tyreBarFrontCold = 2.3,
        tyreBarRearCold = 2.3,
        tyreBarFrontLoaded = 2.5,
        tyreBarRearLoaded = 2.5,
    )

    val B05_PRO = VehicleSpec(
        id = "b05_pro",
        family = "B05",
        name = "Leapmotor B05 Pro",
        trim = "Look · Pro",
        nominalKwh = 56.2,
        wltpRangeKm = 401,
        wltpKwhPer100 = 15.8,
        motorKw = 160.0,
        horsePowerCv = 218,
        torqueNm = 240,
        zeroTo100Sec = 7.5,
        topSpeedKmh = 170,
        drivetrain = "RWD",
        obcMaxKw = 11.0,
        dcMaxKw = 140.0,
        dcFastLabel = "16 min (30–80%, 140 kW)",
        acMode2Label = "9 h 20 min (3 kW)",
        acMode3Label = "3 h (11 kW)",
        weightKg = 1749,
        dimensionsMm = "4430×1880×1520 mm",
        wheelbaseMm = 2735,
        groundClearanceMm = 154,
        trunkLiters = "345/1400 L",
        suspension = "McPherson / Multilink",
        brakes = "Ventilados / Disco",
        tyres = "225/45 R19 · 235/45 R19",
        tyreBarFrontCold = 2.5,
        tyreBarRearCold = 2.5,
        tyreBarFrontLoaded = 2.7,
        tyreBarRearLoaded = 2.7,
    )

    val B05_PROMAX = VehicleSpec(
        id = "b05_promax",
        family = "B05",
        name = "Leapmotor B05 ProMax",
        trim = "Design · ProMax",
        nominalKwh = 67.1,
        wltpRangeKm = 482,
        wltpKwhPer100 = 15.9,
        motorKw = 160.0,
        horsePowerCv = 218,
        torqueNm = 240,
        zeroTo100Sec = 6.64,
        topSpeedKmh = 170,
        drivetrain = "RWD",
        obcMaxKw = 11.0,
        dcMaxKw = 168.0,
        dcFastLabel = "18 min (30–80%, 168 kW)",
        acMode2Label = "11 h (3 kW)",
        acMode3Label = "3 h 30 min (11 kW)",
        weightKg = 1837,
        dimensionsMm = "4430×1880×1520 mm",
        wheelbaseMm = 2735,
        groundClearanceMm = 154,
        trunkLiters = "345/1400 L",
        suspension = "McPherson / Multilink",
        brakes = "Ventilados / Disco",
        tyres = "225/45 R19 · 235/45 R19",
        tyreBarFrontCold = 2.5,
        tyreBarRearCold = 2.5,
        tyreBarFrontLoaded = 2.7,
        tyreBarRearLoaded = 2.7,
    )

    val B03X_PRO = VehicleSpec(
        id = "b03x_pro",
        family = "B03X",
        name = "Leapmotor B03X Pro",
        trim = "Look · Pro",
        nominalKwh = 39.8,
        wltpRangeKm = 292,
        wltpKwhPer100 = 15.5,
        motorKw = 130.0,
        horsePowerCv = 176,
        torqueNm = 200,
        zeroTo100Sec = 8.6,
        topSpeedKmh = 160,
        drivetrain = "FWD",
        obcMaxKw = 11.0,
        dcMaxKw = 100.0,
        dcFastLabel = "16 min (30–80%, 100 kW)",
        acMode2Label = "7 h (30–80%, 3 kW)",
        acMode3Label = "2 h 30 min (30–80%, 11 kW)",
        weightKg = 1920,
        dimensionsMm = "4270×1810×1635 mm",
        wheelbaseMm = 2605,
        groundClearanceMm = 175,
        trunkLiters = "510/1605 L",
        suspension = "McPherson / Barra de torsión",
        brakes = "Disco ventilado / Disco",
        tyres = "215/50 R18",
        tyreBarFrontCold = 2.4,
        tyreBarRearCold = 2.4,
        tyreBarFrontLoaded = 2.6,
        tyreBarRearLoaded = 2.6,
    )

    val B03X_PROMAX = VehicleSpec(
        id = "b03x_promax",
        family = "B03X",
        name = "Leapmotor B03X ProMax",
        trim = "Design · ProMax",
        nominalKwh = 53.0,
        wltpRangeKm = 382,
        wltpKwhPer100 = 15.7,
        motorKw = 145.0,
        horsePowerCv = 197,
        torqueNm = 200,
        zeroTo100Sec = 8.6,
        topSpeedKmh = 160,
        drivetrain = "FWD",
        obcMaxKw = 11.0,
        dcMaxKw = 133.0,
        dcFastLabel = "16 min (30–80%, 133 kW)",
        acMode2Label = "9 h (30–80%, 3 kW)",
        acMode3Label = "3 h 10 min (30–80%, 11 kW)",
        weightKg = 2020,
        dimensionsMm = "4270×1810×1635 mm",
        wheelbaseMm = 2605,
        groundClearanceMm = 175,
        trunkLiters = "510/1605 L",
        suspension = "McPherson / Barra de torsión",
        brakes = "Disco ventilado / Disco",
        tyres = "215/50 R18",
        tyreBarFrontCold = 2.4,
        tyreBarRearCold = 2.4,
        tyreBarFrontLoaded = 2.6,
        tyreBarRearLoaded = 2.6,
    )

    val T03 = VehicleSpec(
        id = "t03",
        family = "T03",
        name = "Leapmotor T03",
        trim = "T03 · 37,3 kWh",
        nominalKwh = 37.3,
        wltpRangeKm = 265,
        wltpKwhPer100 = 16.3,
        motorKw = 70.0,
        horsePowerCv = 95,
        torqueNm = 158,
        zeroTo100Sec = 12.7,
        topSpeedKmh = 130,
        drivetrain = "FWD",
        obcMaxKw = 6.6,
        dcMaxKw = 48.0,
        dcFastLabel = "36 min (30–80%, 48 kW)",
        acMode2Label = "6,6 kW OBC",
        acMode3Label = "6,6 kW AC",
        weightKg = 1175,
        dimensionsMm = "3620×1652×1577 mm",
        wheelbaseMm = 2400,
        groundClearanceMm = 140,
        trunkLiters = "210/508 L",
        suspension = "McPherson / Barra de torsión",
        brakes = "Disco ventilado / Disco",
        tyres = "165/65 R15",
        tyreBarFrontCold = 2.3,
        tyreBarRearCold = 2.3,
        tyreBarFrontLoaded = 2.5,
        tyreBarRearLoaded = 2.5,
    )

    val ALL: List<VehicleSpec> = listOf(
        C10_PRO,
        C10_PROMAX,
        C10_PROMAX_AWD,
        C10_REEV,
        B10_PRO,
        B10_PROMAX,
        B10_LIFE,
        B05_PRO,
        B05_PROMAX,
        B03X_PRO,
        B03X_PROMAX,
        T03,
    )

    fun findById(id: String?): VehicleSpec? {
        val k = id?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (k.isBlank() || k == "auto") return null
        return when (k) {
            "c10_life", "pro" -> C10_PRO
            "promax" -> C10_PROMAX
            "promax_awd" -> C10_PROMAX_AWD
            "reev" -> C10_REEV
            else -> ALL.firstOrNull { it.id == k }
        }
    }

    fun forCarType(carType: String?, profileId: String? = null): VehicleSpec {
        findById(profileId)?.let { return it }
        val t = carType?.trim()?.uppercase(Locale.ROOT).orEmpty()
        return when {
            t.startsWith("B03") -> B03X_PROMAX
            t.startsWith("B05") -> B05_PROMAX
            t.startsWith("B10") -> B10_PROMAX
            t.startsWith("T03") -> T03
            t.contains("REEV") -> C10_REEV
            else -> C10_PROMAX
        }
    }

    fun resolveEffective(profileId: String?, cloudCarType: String?, cloudStoreProfile: String? = null): VehicleSpec {
        findById(profileId)?.let { return it }
        findById(cloudStoreProfile)?.let { return it }
        return forCarType(cloudCarType, null)
    }

    fun cloudStoreProfileFor(specId: String): String = when (specId.lowercase(Locale.ROOT)) {
        "c10_pro", "pro" -> CarCloudStore.PROFILE_C10_LIFE
        "c10_promax", "promax", "c10_promax_awd", "promax_awd" -> CarCloudStore.PROFILE_C10_PROMAX
        "c10_reev", "reev" -> CarCloudStore.PROFILE_C10_REEV
        "b10_pro" -> CarCloudStore.PROFILE_B10_PRO
        "b10_promax" -> CarCloudStore.PROFILE_B10_PROMAX
        "b10_life" -> CarCloudStore.PROFILE_B10_LIFE
        "b05_pro" -> CarCloudStore.PROFILE_B05_PRO
        "b05_promax" -> CarCloudStore.PROFILE_B05_PROMAX
        "b03x_pro" -> CarCloudStore.PROFILE_B03X_PRO
        "b03x_promax" -> CarCloudStore.PROFILE_B03X_PROMAX
        "t03" -> CarCloudStore.PROFILE_T03
        else -> CarCloudStore.PROFILE_C10_PROMAX
    }
}
