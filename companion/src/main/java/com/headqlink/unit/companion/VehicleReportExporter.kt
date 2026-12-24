package com.headqlink.unit.companion

import android.app.Activity
import android.content.Intent
import androidx.core.content.FileProvider
import com.headqlink.unit.companion.CompanionI18n.tr
import com.headqlink.unit.companion.cloud.CompanionCloud
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Genera informes portables (CSV con BOM para Excel y resumen legible) con salud del vehículo,
 * presiones de neumáticos vs. recomendación en frío, diario de recargas en € y viajes sincronizados.
 */
object VehicleReportExporter {

    data class TripStatsSnapshot(
        val tripCount: Int,
        val totalKm: Double,
        val totalKwh: Double,
        val totalCostEur: Double,
    )

    internal fun buildCsv(
        spec: LeapmotorVehicleCatalog.VehicleSpec,
        cd: CompanionCloud.CarData?,
        sessions: List<ChargeSessionJournal.ChargeSessionRecord>,
        trips: TripStatsSnapshot,
        generatedAtMs: Long,
    ): String {
        val sb = StringBuilder(2048)
        // UTF-8 BOM para que Excel en Windows abra tildes y € sin caracteres raros
        sb.append('\uFEFF')
        val dtFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)

        sb.appendLine("section,item,value,unit,notes")
        sb.appendLine("vehicle,model,${csv(spec.name)},,${csv(spec.trim)}")
        sb.appendLine("vehicle,nominal_battery,${fmt(spec.nominalKwh)},kWh,${csv(spec.tyres)}")
        sb.appendLine("vehicle,generated_at,${csv(dtFmt.format(Date(generatedAtMs)))},,")
        if (cd != null) {
            if (!cd.socPct.isNaN()) sb.appendLine("telemetry,soc,${fmt(cd.socPct)},%,")
            if (!cd.rangeKm.isNaN()) sb.appendLine("telemetry,range,${fmt(cd.rangeKm)},km,")
            if (!cd.odometerKm.isNaN()) sb.appendLine("telemetry,odometer,${fmt(cd.odometerKm, 0)},km,")
            if (!cd.minBatteryTempC.isNaN()) sb.appendLine("telemetry,battery_min_temp,${fmt(cd.minBatteryTempC)},C,")
            val wheelNames = arrayOf("FL", "FR", "RL", "RR")
            for (i in 0..3) {
                val bar = cd.tyreBars.getOrNull(i) ?: Double.NaN
                val rec = spec.recommendedTyreBar(i)
                val status = if (bar.isNaN()) "missing" else when {
                    spec.tyreDeviationState(bar, i) < 0 -> "low"
                    spec.tyreDeviationState(bar, i) > 0 -> "high"
                    cd.tyreWarn.getOrNull(i) == true -> "tpms_warn"
                    else -> "ok"
                }
                sb.appendLine("tyres,${wheelNames[i]},${if (bar.isNaN()) "" else fmt(bar, 2)},bar,rec=${fmt(rec, 1)} status=$status")
            }
        }

        val monthly = ChargeSessionJournal.summarizeLastDays(sessions, generatedAtMs, 30)
        sb.appendLine("charging_30d,sessions,${monthly.sessions},count,ac=${monthly.acCount} dc=${monthly.dcCount}")
        sb.appendLine("charging_30d,added_energy,${fmt(monthly.totalKwh, 2)},kWh,")
        sb.appendLine("charging_30d,estimated_cost,${fmt(monthly.totalCostEur, 2)},EUR,")

        val avgKwh100 = if (trips.totalKm >= 0.2) (trips.totalKwh / trips.totalKm) * 100.0 else 0.0
        sb.appendLine("trips,count,${trips.tripCount},trips,")
        sb.appendLine("trips,distance,${fmt(trips.totalKm, 1)},km,")
        sb.appendLine("trips,energy,${fmt(trips.totalKwh, 2)},kWh,avg=${fmt(avgKwh100, 1)} kWh/100km")
        sb.appendLine("trips,energy_cost,${fmt(trips.totalCostEur, 2)},EUR,")

        if (sessions.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("charge_id,start_time,end_time,type,start_soc_pct,end_soc_pct,added_kwh,peak_kw,rate_eur_kwh,cost_eur,vin_tail")
            for (s in sessions) {
                sb.appendLine(
                    listOf(
                        s.id.toString(),
                        csv(dtFmt.format(Date(s.startMs))),
                        csv(dtFmt.format(Date(s.endMs))),
                        if (s.isDc) "DC" else "AC",
                        fmt(s.startSoc, 1),
                        fmt(s.endSoc, 1),
                        fmt(s.addedKwh, 2),
                        fmt(s.peakKw, 1),
                        fmt(s.unitEurKwh, 2),
                        fmt(s.costEur, 2),
                        csv(s.vinTail),
                    ).joinToString(","),
                )
            }
        }
        return sb.toString()
    }

    internal fun buildTextSummary(
        spec: LeapmotorVehicleCatalog.VehicleSpec,
        cd: CompanionCloud.CarData?,
        sessions: List<ChargeSessionJournal.ChargeSessionRecord>,
        trips: TripStatsSnapshot,
        generatedAtMs: Long,
    ): String {
        val monthly = ChargeSessionJournal.summarizeLastDays(sessions, generatedAtMs, 30)
        val avg = if (trips.totalKm >= 0.2) (trips.totalKwh / trips.totalKm) * 100.0 else 0.0
        val lines = ArrayList<String>()
        lines += "Qonecta Companion · ${spec.name}"
        if (cd != null) {
            val soc = if (cd.socPct.isNaN()) "—" else "${fmt(cd.socPct, 1)} %"
            val rng = if (cd.rangeKm.isNaN()) "—" else "${fmt(cd.rangeKm, 0)} km"
            val odo = if (cd.odometerKm.isNaN()) "—" else "${fmt(cd.odometerKm, 0)} km"
            lines += CompanionI18n.tr(
                "Batería: $soc · Autonomía: $rng · Odómetro: $odo",
                "Battery: $soc · Range: $rng · Odometer: $odo",
                "Batterie: $soc · Reichweite: $rng · Kilometerstand: $odo",
                "Batteria: $soc · Autonomia: $rng · Contachilometri: $odo",
                "Bateria: $soc · Autonomia: $rng · Odómetro: $odo",
                "电量: $soc · 续航: $rng · 里程: $odo",
            )
        }
        lines += CompanionI18n.tr(
                "Cargas (30 d): ${monthly.sessions} sesiones (${monthly.acCount} CA / ${monthly.dcCount} CC) · +${fmt(monthly.totalKwh, 1)} kWh · ${fmt(monthly.totalCostEur, 2)} €",
                "Charging (30 d): ${monthly.sessions} sessions (${monthly.acCount} AC / ${monthly.dcCount} DC) · +${fmt(monthly.totalKwh, 1)} kWh · ${fmt(monthly.totalCostEur, 2)} €",
                "Ladevorgänge (30 T): ${monthly.sessions} Sitzungen (${monthly.acCount} AC / ${monthly.dcCount} DC) · +${fmt(monthly.totalKwh, 1)} kWh · ${fmt(monthly.totalCostEur, 2)} €",
                "Ricariche (30 gg): ${monthly.sessions} sessioni (${monthly.acCount} AC / ${monthly.dcCount} DC) · +${fmt(monthly.totalKwh, 1)} kWh · ${fmt(monthly.totalCostEur, 2)} €",
                "Carregamentos (30 d): ${monthly.sessions} sessões (${monthly.acCount} CA / ${monthly.dcCount} CC) · +${fmt(monthly.totalKwh, 1)} kWh · ${fmt(monthly.totalCostEur, 2)} €",
                "充电（30 天）: ${monthly.sessions} 次 (${monthly.acCount} 交流 / ${monthly.dcCount} 直流) · +${fmt(monthly.totalKwh, 1)} kWh · ${fmt(monthly.totalCostEur, 2)} €",
            )
        lines += CompanionI18n.tr(
                "Viajes: ${trips.tripCount} trayectos · ${fmt(trips.totalKm, 1)} km · ${fmt(avg, 1)} kWh/100 · ${fmt(trips.totalCostEur, 2)} €",
                "Trips: ${trips.tripCount} trips · ${fmt(trips.totalKm, 1)} km · ${fmt(avg, 1)} kWh/100 · ${fmt(trips.totalCostEur, 2)} €",
                "Fahrten: ${trips.tripCount} Fahrten · ${fmt(trips.totalKm, 1)} km · ${fmt(avg, 1)} kWh/100 · ${fmt(trips.totalCostEur, 2)} €",
                "Viaggi: ${trips.tripCount} tragitti · ${fmt(trips.totalKm, 1)} km · ${fmt(avg, 1)} kWh/100 · ${fmt(trips.totalCostEur, 2)} €",
                "Viagens: ${trips.tripCount} trajetos · ${fmt(trips.totalKm, 1)} km · ${fmt(avg, 1)} kWh/100 · ${fmt(trips.totalCostEur, 2)} €",
                "行程: ${trips.tripCount} 次 · ${fmt(trips.totalKm, 1)} km · ${fmt(avg, 1)} kWh/100 · ${fmt(trips.totalCostEur, 2)} €",
            )
        return lines.joinToString("\n")
    }

    fun shareCsvReport(
        activity: Activity,
        spec: LeapmotorVehicleCatalog.VehicleSpec,
        cd: CompanionCloud.CarData?,
        sessions: List<ChargeSessionJournal.ChargeSessionRecord>,
        trips: TripStatsSnapshot,
    ) {
        val nowMs = System.currentTimeMillis()
        val csvContent = buildCsv(spec, cd, sessions, trips, nowMs)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(nowMs))
        val outFile = File(activity.cacheDir, "qonecta_informe_$stamp.csv")
        outFile.writeText(csvContent, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", outFile)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Qonecta Informe · ${spec.name}")
            putExtra(Intent.EXTRA_TEXT, buildTextSummary(spec, cd, sessions, trips, nowMs))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        activity.startActivity(
            Intent.createChooser(
                send,
                tr("Exportar informe CSV", "Export CSV report", "CSV-Bericht exportieren", "Esporta report CSV", "Exportar relatório CSV"),
            ),
        )
    }

    fun shareTextSummary(
        activity: Activity,
        spec: LeapmotorVehicleCatalog.VehicleSpec,
        cd: CompanionCloud.CarData?,
        sessions: List<ChargeSessionJournal.ChargeSessionRecord>,
        trips: TripStatsSnapshot,
    ) {
        val summary = buildTextSummary(spec, cd, sessions, trips, System.currentTimeMillis())
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, CompanionI18n.tr("Qonecta Resumen · ${spec.name}", "Qonecta Summary · ${spec.name}", "Qonecta Übersicht · ${spec.name}", "Qonecta Riepilogo · ${spec.name}", "Qonecta Resumo · ${spec.name}", "Qonecta 摘要 · ${spec.name}"))
            putExtra(Intent.EXTRA_TEXT, summary)
        }
        activity.startActivity(
            Intent.createChooser(
                send,
                tr("Compartir resumen", "Share summary", "Zusammenfassung teilen", "Condividi riepilogo", "Partilhar resumo"),
            ),
        )
    }

    private fun fmt(v: Double, decimals: Int = 1): String =
        if (v.isNaN() || v.isInfinite()) "" else String.format(Locale.US, "%.${decimals}f", v)

    private fun csv(raw: String): String {
        val clean = raw.replace("\r", " ").replace("\n", " ").trim()
        return if (clean.contains(',') || clean.contains('"')) {
            "\"${clean.replace("\"", "\"\"")}\""
        } else {
            clean
        }
    }
}
