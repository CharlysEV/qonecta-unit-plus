package com.headqlink.unit.extended.plus

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** #178: un canal DASH (.mpd) de una lista m3u cerraba Unit+ («No suitable media source factory found for content type: 0»). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PlusTvStreamFormatsTest {
    @Test
    fun dashAndHlsChannelsHaveAPlayer() {
        val factory = DefaultMediaSourceFactory(RuntimeEnvironment.getApplication())
        assertTrue(C.CONTENT_TYPE_DASH in factory.supportedTypes)
        assertTrue(C.CONTENT_TYPE_HLS in factory.supportedTypes)
        assertNotNull(factory.createMediaSource(MediaItem.fromUri("https://example.com/live/manifest.mpd")))
        assertNotNull(factory.createMediaSource(MediaItem.fromUri("https://example.com/live/index.m3u8")))
    }
}
