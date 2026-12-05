package com.headqlink.unit.extended.plus

import android.graphics.Bitmap
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Bus ligero en memoria de la canción en curso (recibida directamente de Android Auto en
 * `AapService` — Spotify, YouTube Music, Apple Music… — sin necesidad de permisos extra ni
 * NotificationListener). Alimenta en tiempo real al **Karaoke** (`PlusKaraokeView`).
 */
object PlusNowPlayingBus {

    data class Track(
        val title: String = "",
        val artist: String = "",
        val album: String = "",
        val sourceApp: String = "",
        val durationSec: Int = 0,
        val albumArt: Bitmap? = null,
        val isPlaying: Boolean = false,
        val positionMs: Long = 0L,
        val positionUpdatedElapsedMs: Long = 0L,
    ) {
        val hasTrack: Boolean get() = title.isNotBlank()

        /**
         * Estima la posición actual en ms extrapolando suavemente desde la última marca
         * y aplicando [syncOffsetMs] (negativo para compensar latencia de audio de Android Auto).
         */
        fun estimatedPositionMs(
            nowElapsedMs: Long = SystemClock.elapsedRealtime(),
            syncOffsetMs: Long = 0L,
        ): Long {
            val base = if (!isPlaying || positionUpdatedElapsedMs <= 0L) {
                positionMs
            } else {
                val delta = (nowElapsedMs - positionUpdatedElapsedMs).coerceIn(0L, 600_000L)
                positionMs + delta
            }
            return (base + syncOffsetMs).coerceAtLeast(0L)
        }
    }

    private val _track = MutableStateFlow(Track())
    val track: StateFlow<Track> = _track.asStateFlow()

    fun updateMetadata(
        title: String,
        artist: String,
        album: String,
        durationSec: Int,
        albumArt: Bitmap?,
    ) {
        val cur = _track.value
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        val changed = cleanTitle != cur.title || cleanArtist != cur.artist
        _track.value = cur.copy(
            title = cleanTitle,
            artist = cleanArtist,
            album = album.trim(),
            durationSec = durationSec.coerceAtLeast(0),
            albumArt = albumArt ?: if (changed) null else cur.albumArt,
            positionMs = if (changed) 0L else cur.positionMs,
            positionUpdatedElapsedMs = if (changed) SystemClock.elapsedRealtime() else cur.positionUpdatedElapsedMs,
        )
    }

    fun updatePlayback(
        isPlaying: Boolean,
        positionMs: Long?,
        sourceApp: String? = null,
        nowElapsedMs: Long = SystemClock.elapsedRealtime(),
    ) {
        val cur = _track.value
        // Si Android Auto repite el mismo segundo entero dentro de < 1,4 s mientras reproduce,
        // conservamos el reloj monotónico para no dar saltos hacia atrás.
        val sameSecondDuplicate = isPlaying && cur.isPlaying &&
            positionMs != null && positionMs == cur.positionMs &&
            cur.positionUpdatedElapsedMs > 0L &&
            (nowElapsedMs - cur.positionUpdatedElapsedMs) in 0L..1_400L

        val nextPosMs: Long
        val nextUpdatedMs: Long
        if (sameSecondDuplicate) {
            nextPosMs = cur.positionMs
            nextUpdatedMs = cur.positionUpdatedElapsedMs
        } else {
            nextPosMs = positionMs ?: cur.estimatedPositionMs(nowElapsedMs, 0L)
            nextUpdatedMs = nowElapsedMs
        }

        _track.value = cur.copy(
            isPlaying = isPlaying,
            positionMs = nextPosMs,
            positionUpdatedElapsedMs = nextUpdatedMs,
            sourceApp = sourceApp?.takeIf { it.isNotBlank() } ?: cur.sourceApp,
        )
    }

    fun clear() {
        _track.value = Track()
    }
}
