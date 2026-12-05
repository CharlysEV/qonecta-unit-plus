package com.headqlink.unit.companion

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class ChargeHistoryBackupTest {

    private fun rec(id: Long, startMs: Long, endMs: Long, dc: Boolean = false) = ChargeSessionJournal.ChargeSessionRecord(
        id = id, vinTail = "8395", startMs = startMs, endMs = endMs,
        startSoc = 30.0, endSoc = 80.0, addedKwh = 33.5, peakKw = if (dc) 84.0 else 7.2,
        isDc = dc, unitEurKwh = 0.12, costEur = 4.02,
    )

    @Test
    fun mergeSkipsSameIdAndSameWindow() {
        val existing = listOf(rec(1, 1_000_000, 2_000_000))
        val incoming = listOf(
            rec(1, 5_000_000, 6_000_000), // same id
            rec(2, 1_020_000, 2_030_000), // same start/end within a minute
            rec(3, 9_000_000, 9_900_000), // new
        )
        val merged = ChargeSessionJournal.mergeSessions(existing, incoming)
        assertEquals(listOf(3L, 1L), merged.map { it.id })
    }

    @Test
    fun parseBackupRejectsForeignJson() {
        assertNull(ChargeSessionJournal.parseBackup("""{"sessions":[]}"""))
        assertNull(ChargeSessionJournal.parseBackup("not json"))
        val ok = JSONObject()
            .put("format", "qonecta-charge-journal")
            .put("sessions", JSONArray().put(JSONObject().put("id", 7).put("startMs", 1).put("endMs", 60_001)))
            .toString()
        assertEquals(listOf(7L), ChargeSessionJournal.parseBackup(ok)!!.map { it.id })
    }

    @Test
    fun spreadsheetUsesSemicolonsLocaleDecimalsAndBom() {
        val csv = ChargeSessionJournal.buildSpreadsheetCsv(
            listOf(rec(1, 0, 90 * 60_000L, dc = true)),
            header = listOf("Inicio", "Fin", "Duración (min)", "Tipo", "% inicio", "% fin", "kWh", "kW", "€/kWh", "Coste (€)"),
            acLabel = "CA",
            dcLabel = "CC; rápida",
            locale = Locale("es", "ES"),
        )
        assertTrue(csv.startsWith("﻿Inicio;Fin;"))
        val row = csv.split("\r\n")[1]
        assertTrue(row, row.contains(";90;\"CC; rápida\";30;80;33,50;84,0;0,120;4,02"))
    }

    @Test
    fun trackParserDropsInvalidPoints() {
        val arr = JSONArray()
            .put(JSONArray().put(41.38).put(2.17))
            .put(JSONArray().put(0.0).put(0.0))
            .put(JSONArray().put(95.0).put(2.0))
            .put(JSONArray().put(41.39).put(2.18))
        assertEquals(listOf(41.38 to 2.17, 41.39 to 2.18), TripTrackStore.parse(arr))
    }
}
