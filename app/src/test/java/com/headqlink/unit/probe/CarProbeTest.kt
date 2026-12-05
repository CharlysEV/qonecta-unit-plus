package com.headqlink.unit.probe

import com.headqlink.unit.probe.CameraSnapshotTest.ParkState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarProbeTest {

    @Test
    fun protectionNames() {
        assertEquals("normal", CarProbe.protectionName(0))
        assertEquals("dangerous", CarProbe.protectionName(1))
        assertEquals("signature", CarProbe.protectionName(2))
        assertEquals("signature + privileged", CarProbe.protectionName(2 or 0x10))
    }

    @Test
    fun cameraHints() {
        assertTrue(CarProbe.cameraHint("com.leapmotor.dvr"))
        assertTrue(CarProbe.cameraHint("com.neusoft.avm360"))
        assertTrue(CarProbe.cameraHint("com.android.camera2"))
        assertFalse(CarProbe.cameraHint("com.leapmotor.carcontrol"))
        assertFalse(CarProbe.cameraHint("com.tencent.qqmusiccar"))
    }

    @Test
    fun onlyParkedOrUnknownMayOpenTheCamera() {
        assertEquals(ParkState.PARKED, CameraSnapshotTest.parkState(gear = 0, speedKmh = 0.0))
        assertEquals(ParkState.MOVING, CameraSnapshotTest.parkState(gear = 0, speedKmh = 12.0))
        assertEquals(ParkState.MOVING, CameraSnapshotTest.parkState(gear = 1, speedKmh = 0.0))
        assertEquals(ParkState.MOVING, CameraSnapshotTest.parkState(gear = 2, speedKmh = Double.NaN))
        assertEquals(ParkState.UNKNOWN, CameraSnapshotTest.parkState(gear = -1, speedKmh = Double.NaN))
    }
}
