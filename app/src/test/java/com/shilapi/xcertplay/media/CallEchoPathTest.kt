package com.shilapi.xcertplay.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CallEchoPathTest {
    private class Fake(override val frameSamples: Int) : CallEchoCanceller {
        override fun process(frame: ByteArray, reference: ShortArray) = true
        override fun close() = Unit
    }

    private fun path(type: String = "telephony", rate: Int = 24_000, channels: Int = 1, reference: EchoReference? = EchoReference(24_000), asked: (Int, Int) -> Unit = { _, _ -> }) =
        CallEchoPath.create(reference, type, rate, channels, 960, {}, { frame, r, _ -> asked(frame, r); Fake(frame) })

    @Test fun `a call gets it, with one sample every two bytes`() {
        var frame = 0
        assertNotNull(path(asked = { f, _ -> frame = f }))
        assertEquals(480, frame)
    }

    @Test fun `Siri, calls without speaker audio and mismatched formats stay as they were`() {
        assertNull(path(type = "speechRecognition"))
        assertNull(path(reference = null))
        assertNull(path(rate = 16_000))
        assertNull(path(channels = 2))
    }
}
