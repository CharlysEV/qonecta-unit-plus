package com.andrerinas.openheadunit.decoder

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyframeGateTest {
    private fun KeyframeGate.picture(nowMs: Long) = shouldHold({ false }, { false }, nowMs)
    private fun KeyframeGate.keyframe(nowMs: Long) = shouldHold({ true }, { false }, nowMs)
    private fun KeyframeGate.config(nowMs: Long) = shouldHold({ false }, { true }, nowMs)

    @Test
    fun firstCodecOfASessionIsNeverHeld() {
        val gate = KeyframeGate()
        gate.onCodecStarted(0)
        assertFalse(gate.picture(10))
    }

    @Test
    fun rebuiltCodecWaitsForItsKeyframe() {
        val gate = KeyframeGate()
        gate.onCodecStarted(0)
        gate.onKeyframeFed()
        gate.onCodecStarted(1_000)
        assertTrue(gate.picture(1_040))
        assertTrue(gate.isHolding(1_040))
        assertFalse(gate.config(1_080))
        assertFalse(gate.keyframe(1_120))
        gate.onKeyframeFed()
        assertFalse(gate.picture(1_160))
        assertFalse(gate.isHolding(1_160))
    }

    @Test
    fun patienceRunsOut() {
        val gate = KeyframeGate()
        gate.onKeyframeFed()
        gate.onCodecStarted(1_000)
        assertFalse(gate.picture(1_001 + KeyframeGate.PATIENCE_MS))
    }

    @Test
    fun newSessionStartsOpen() {
        val gate = KeyframeGate()
        gate.onKeyframeFed()
        gate.onSessionStarted()
        gate.onCodecStarted(1_000)
        assertFalse(gate.picture(1_040))
    }
}
