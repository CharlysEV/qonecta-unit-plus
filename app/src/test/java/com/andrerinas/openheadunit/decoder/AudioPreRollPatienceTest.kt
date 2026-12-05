package com.andrerinas.openheadunit.decoder

import com.andrerinas.openheadunit.aap.AapAudio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPreRollPatienceTest {

    @Test
    fun shortClipStartsAlmostImmediately() {
        assertEquals(150L, AudioTrackWrapper.preRollPatienceMs(0))
        assertEquals(650L, AudioTrackWrapper.preRollPatienceMs(500))
    }

    @Test
    fun wifiMediaCushionWaitsTwiceItsLength() {
        assertEquals(
            AapAudio.WIRELESS_MEDIA_PREROLL_MS * 2L,
            AudioTrackWrapper.preRollPatienceMs(AapAudio.WIRELESS_MEDIA_PREROLL_MS),
        )
        assertEquals(
            AapAudio.WIRELESS_COEX_MEDIA_PREROLL_MS * 2L,
            AudioTrackWrapper.preRollPatienceMs(AapAudio.WIRELESS_COEX_MEDIA_PREROLL_MS),
        )
    }

    @Test
    fun wifiMediaCushionIsLongAndFitsTheTrackUncapped() {
        assertTrue(AapAudio.WIRELESS_MEDIA_PREROLL_MS >= AudioTrackWrapper.LONG_PREROLL_MS)
        val bytesPerFrame = 4
        val rate = 48_000
        for ((bufferMs, prerollMs) in listOf(
            AapAudio.WIRELESS_MEDIA_MIN_BUFFER_MS to AapAudio.WIRELESS_MEDIA_PREROLL_MS,
            AapAudio.WIRELESS_COEX_MEDIA_MIN_BUFFER_MS to AapAudio.WIRELESS_COEX_MEDIA_PREROLL_MS,
        )) {
            val bufferBytes = rate * bytesPerFrame * bufferMs / 1000
            val expected = rate * bytesPerFrame * prerollMs / 1000
            // The cushion must not be cut down by the half-buffer cap.
            assertEquals(
                expected,
                AudioTrackWrapper.computePreRollBytes(bufferBytes, rate, bytesPerFrame, prerollMs),
            )
        }
    }
}
