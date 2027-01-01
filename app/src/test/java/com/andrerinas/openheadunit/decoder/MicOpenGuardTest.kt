package com.andrerinas.openheadunit.decoder

import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class MicOpenGuardTest {
    @Before @After fun clean() = MicOpenGuard.resetForTest()

    @Test fun `a microphone that opens normally is never held back`() {
        assertNull(MicOpenGuard.opened(ok = true, tookMs = 300, nowMs = 1_000))
        assertNull(MicOpenGuard.blockedReason(nowMs = 1_001))
    }

    @Test fun `a slow opening rests the microphone for a minute and then lets it try again`() {
        assertNotNull(MicOpenGuard.opened(ok = true, tookMs = 6_000, nowMs = 10_000))
        assertNotNull(MicOpenGuard.blockedReason(nowMs = 69_999))
        assertNull(MicOpenGuard.blockedReason(nowMs = 70_000))
    }

    @Test fun `a failed opening rests it too`() {
        assertNotNull(MicOpenGuard.opened(ok = false, tookMs = 5, nowMs = 0))
        assertNotNull(MicOpenGuard.blockedReason(nowMs = 30_000))
    }

    @Test fun `the audio service dying rests it`() {
        MicOpenGuard.serviceDied(nowMs = 5_000)
        assertNotNull(MicOpenGuard.blockedReason(nowMs = 6_000))
    }
}
