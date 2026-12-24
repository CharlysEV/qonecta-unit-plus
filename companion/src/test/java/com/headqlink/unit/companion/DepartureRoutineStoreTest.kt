package com.headqlink.unit.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class DepartureRoutineStoreTest {

    @Test
    fun nextTriggerAtMsComputes15MinBeforeAndRespectsWeekdays() {
        val tz = TimeZone.getTimeZone("Europe/Madrid")
        val disabled = DepartureRoutineStore.DepartureRoutine(enabled = false, hour = 7, minute = 45, weekdaysOnly = true)
        assertEquals(0L, DepartureRoutineStore.nextTriggerAtMs(disabled, 1_700_000_000_000L, tz))

        // Lunes 06:00 -> dispara hoy mismo a las 07:30 (15 min antes de 07:45)
        val monMorning = Calendar.getInstance(tz).apply {
            set(2026, Calendar.NOVEMBER, 23, 6, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val trig1 = DepartureRoutineStore.nextTriggerAtMs(
            DepartureRoutineStore.DepartureRoutine(true, 7, 45, weekdaysOnly = true),
            monMorning.timeInMillis,
            tz,
        )
        val c1 = Calendar.getInstance(tz).apply { timeInMillis = trig1 }
        assertEquals(Calendar.MONDAY, c1.get(Calendar.DAY_OF_WEEK))
        assertEquals(7, c1.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, c1.get(Calendar.MINUTE))

        // Viernes 18:00 con L-V activo -> salta al lunes a las 07:30
        val friEvening = Calendar.getInstance(tz).apply {
            set(2026, Calendar.NOVEMBER, 27, 18, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val trigFri = DepartureRoutineStore.nextTriggerAtMs(
            DepartureRoutineStore.DepartureRoutine(true, 7, 45, weekdaysOnly = true),
            friEvening.timeInMillis,
            tz,
        )
        val c2 = Calendar.getInstance(tz).apply { timeInMillis = trigFri }
        assertEquals(Calendar.MONDAY, c2.get(Calendar.DAY_OF_WEEK))
        assertEquals(7, c2.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, c2.get(Calendar.MINUTE))
        assertTrue(trigFri > friEvening.timeInMillis)
    }

    /** Forum #223: with the app in English the reminder still ended in Spanish. */
    @Test
    fun reminderIsAllInTheAppLanguage() {
        try {
            val parts = listOf("SoC 85 %", "Cabin 29°C")
            val bodies = listOf("es", "en", "de", "it", "pt", "zh").associateWith {
                CompanionI18n.prefCode = it
                DepartureRoutineStore.bodyWithCarData("C10", parts)
            }
            assertEquals("C10: SoC 85 % · Cabin 29°C. Tap to start climate or defrost.", bodies["en"])
            assertEquals(6, bodies.values.toSet().size)
            bodies.filterKeys { it != "es" }.values.forEach { assertTrue(it, "encender" !in it) }
        } finally {
            CompanionI18n.prefCode = ""
        }
    }
}
