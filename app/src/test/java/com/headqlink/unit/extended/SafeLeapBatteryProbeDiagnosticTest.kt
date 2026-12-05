package com.headqlink.unit.extended

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeLeapBatteryProbeDiagnosticTest {

    @Test
    fun probeCatalogMatchesExpectedStaticAndLiveCounts() {
        assertEquals(6, SafeLeapBatteryProbe.STATIC_PROBES.size)
        assertEquals(22, SafeLeapBatteryProbe.LIVE_PROBES.size)
    }

    @Test
    fun snapshotExposesEmptyFailureAuditByDefaultAndPreservesFailures() {
        val def = SafeLeapBatteryProbe.VehicleSnapshot()
        assertTrue(def.failedLiveProbes.isEmpty())
        assertTrue(def.failedStaticProbes.isEmpty())
        assertTrue(def.respondedLiveKeys.isEmpty())

        val f = SafeLeapBatteryProbe.ProbeFailure(29, "fuelRangeKm", "transact=false")
        val snap = def.copy(
            failedLiveProbes = listOf(f),
            respondedLiveKeys = listOf("socPct", "evRangeKm"),
        )
        assertEquals(1, snap.failedLiveProbes.size)
        assertEquals(29, snap.failedLiveProbes[0].txCode)
        assertEquals(listOf("socPct", "evRangeKm"), snap.respondedLiveKeys)
    }

    @Test
    fun decodeSmartFloatBitsHandlesSmallIntsAndIeeeFloats() {
        assertEquals(0f, SafeLeapBatteryProbe.decodeSmartFloatBits(0), 0.001f)
        assertEquals(82f, SafeLeapBatteryProbe.decodeSmartFloatBits(82), 0.001f)
        assertEquals(22.5f, SafeLeapBatteryProbe.decodeSmartFloatBits(java.lang.Float.floatToRawIntBits(22.5f)), 0.001f)
    }
}
