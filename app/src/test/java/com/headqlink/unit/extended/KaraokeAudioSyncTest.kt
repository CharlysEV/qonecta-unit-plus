package com.headqlink.unit.extended

import com.headqlink.unit.extended.plus.KaraokeAudioSync
import com.headqlink.unit.extended.plus.PlusNowPlayingBus
import org.junit.Assert.assertEquals
import org.junit.Test

class KaraokeAudioSyncTest {

    @Test
    fun firstReadingIsTakenAsIs() {
        assertEquals(4_000f, KaraokeAudioSync.smooth(-1f, 4_000), 0.01f)
    }

    @Test
    fun noTrackKeepsTheLastValue() {
        assertEquals(-1f, KaraokeAudioSync.smooth(-1f, -1), 0.01f)
        assertEquals(3_900f, KaraokeAudioSync.smooth(3_900f, -1), 0.01f)
    }

    @Test
    fun jitterIsAveraged() {
        val next = KaraokeAudioSync.smooth(4_000f, 3_000)
        assertEquals(4_000f - 1_000f * KaraokeAudioSync.SMOOTHING, next, 0.01f)
    }

    @Test
    fun wifiBufferDelaysTheLyrics() {
        // Phone says 60 s; 4.2 s still buffered in the head unit; user nudged +0.5 s.
        val tr = PlusNowPlayingBus.Track(title = "x", isPlaying = true, positionMs = 60_000L, positionUpdatedElapsedMs = 1_000L)
        val offset = KaraokeAudioSync.offsetMs(delayMs = 4_200L, fineTuneMs = 500L)
        assertEquals(-3_700L, offset)
        assertEquals(56_300L, tr.estimatedPositionMs(nowElapsedMs = 1_000L, syncOffsetMs = offset))
    }
}
