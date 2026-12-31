package com.headqlink.unit.extended.plus.tv

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import com.andrerinas.openheadunit.utils.AppLog
import com.headqlink.unit.extended.plus.PlusTvView.TvChannel
import com.headqlink.unit.extended.plus.XtreamApi
import java.io.File

/**
 * Plays one TV channel or film and does what it can so that it does not stop: opens it whatever its format, reconnects,
 * tries the channel's other links ([TvRecovery]), and lets a live channel be paused and rewound ([HlsTimeshift],
 * [TsSpool]). The screen only listens to [Listener] and asks for [state].
 */
@UnstableApi
class TvEngine(context: Context, private val listener: Listener) {

    interface Listener {
        /** The player to show; null: there is none. */
        fun onPlayer(player: Player?)
        /** Something worth painting again changed. Also called about once a second while there is a channel. */
        fun onState()
        fun onGaveUp(problem: TvRecovery.Problem, httpCode: Int)
        fun onTracks(tracks: Tracks)
    }

    data class State(
        val live: Boolean = false,
        val playing: Boolean = false,
        /** Stopped because the user (or a call) wants it so. */
        val paused: Boolean = false,
        val buffering: Boolean = false,
        val reconnecting: Boolean = false,
        val canSeek: Boolean = false,
        /** Within what can be seen: the film, or the past kept of the live channel. */
        val positionMs: Long = 0,
        val durationMs: Long = 0,
        /** How far behind the live edge; 0 = live. */
        val behindMs: Long = 0,
        val recordingFull: Boolean = false,
        val gaveUp: Boolean = false,
        val link: Int = 0,
        val links: Int = 1,
    )

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var selector: DefaultTrackSelector? = null
    private var timeshift: HlsTimeshift? = null
    private var recovery: TvRecovery? = null
    private var links: List<TvLink> = emptyList()
    private var agents: List<List<String?>> = emptyList()
    private var ownList = false
    private var startAtMs = 0L

    var channel: TvChannel? = null
        private set
    private var httpCode = 0
    private var reconnecting = false
    private var gaveUp = false
    /** The user wants it running; survives reconnections. */
    private var wanted = false
    private var bufferingSince = 0L
    private var goodSince = 0L
    private var stuckSince = 0L
    private var lastPosition = -1L
    private var pausedSince = 0L
    /** Distance to the edge when playing live, measured once it starts: what is beyond it is «behind». */
    private var normalGapMs = -1L
    /** For live channels with no known length: when the picture started and where, to know how much has been paused. */
    private var clockAt = 0L
    private var clockPosition = 0L
    private var videoLocked = false

    val currentTracks: Tracks get() = player?.currentTracks ?: Tracks.EMPTY
    val errorCode: Int get() = httpCode

    // ------------------------------------------------------------------ orders

    fun play(ch: TvChannel, ownList: Boolean, startAtMs: Long = 0L) {
        stopCurrent()
        channel = ch
        this.ownList = ownList
        this.startAtMs = startAtMs
        links = ch.urls.map { TvLinks.parse(it) }
        agents = links.map { agentsFor(it) }
        recovery = TvRecovery(links.mapIndexed { i, l -> TvRecovery.Link(formatsFor(l), agents[i].size) })
        wanted = true
        gaveUp = false
        open()
        main.removeCallbacks(tick)
        main.postDelayed(tick, TICK_MS)
    }

    fun chooseLink(index: Int) {
        val r = recovery ?: return
        startAtMs = if (state().live) 0 else player?.currentPosition ?: 0
        r.choose(index)
        gaveUp = false
        wanted = true
        open()
    }

    fun retry() {
        val ch = channel ?: return
        play(ch, ownList, startAtMs)
    }

    fun togglePause() {
        val p = player ?: return
        if (gaveUp) return retry()
        wanted = !(p.playWhenReady && p.playbackState != Player.STATE_ENDED)
        if (wanted && p.playbackState == Player.STATE_ENDED) p.seekTo(0)
        p.playWhenReady = wanted
        onPausedChanged()
        listener.onState()
    }

    fun seekBy(ms: Long) {
        val p = player ?: return
        if (!p.isCurrentMediaItemSeekable) return
        val end = p.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        val target = p.currentPosition + ms
        // Forward beyond the edge of a live channel is simply live.
        if (state().live && ms > 0 && target >= end - normalGapMs.coerceAtLeast(MIN_GAP_MS)) return goLive()
        p.seekTo(target.coerceIn(0, end))
        listener.onState()
    }

    fun seekTo(ms: Long) {
        val p = player ?: return
        if (p.isCurrentMediaItemSeekable) seekBy(ms - p.currentPosition)
    }

    fun goLive() {
        val p = player ?: return
        if (p.duration != C.TIME_UNSET && p.isCurrentMediaItemSeekable) {
            p.seekTo((p.duration - normalGapMs.coerceAtLeast(MIN_GAP_MS)).coerceAtLeast(0))
            wanted = true
            p.playWhenReady = true
            onPausedChanged()
        } else {
            wanted = true
            open()
        }
        listener.onState()
    }

    fun release() {
        main.removeCallbacks(tick)
        stopCurrent()
        channel = null
        recovery = null
        wanted = false
        gaveUp = false
    }

    /** Called with position and length of a film just before it is left. */
    var savePlace: ((TvChannel, Long, Long) -> Unit)? = null

    // ------------------------------------------------------------------ state

    fun state(): State {
        val p = player ?: return State(gaveUp = gaveUp, reconnecting = reconnecting, links = links.size, link = recovery?.link ?: 0)
        val duration = p.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        val live = p.isCurrentMediaItemLive || (duration == 0L && clockAt != 0L && channel?.film != true)
        return State(
            live = live,
            playing = p.isPlaying,
            paused = !p.playWhenReady || p.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE,
            buffering = p.playbackState == Player.STATE_BUFFERING,
            reconnecting = reconnecting,
            canSeek = duration > 0 && p.isCurrentMediaItemSeekable,
            positionMs = p.currentPosition.coerceAtLeast(0),
            durationMs = duration,
            behindMs = if (live) behind(p, duration) else 0,
            recordingFull = timeshift?.full == true,
            gaveUp = gaveUp,
            link = recovery?.link ?: 0,
            links = links.size,
        )
    }

    private fun behind(p: Player, duration: Long): Long {
        val ms = if (duration > 0) {
            if (normalGapMs < 0) 0 else duration - p.currentPosition - normalGapMs
        } else {
            if (clockAt == 0L) 0 else (SystemClock.elapsedRealtime() - clockAt) - (p.currentPosition - clockPosition)
        }
        return if (ms < BEHIND_FROM_MS) 0 else ms
    }

    // ------------------------------------------------------------------ opening

    /** What to present as. The list's own word goes first; a user's list goes as VLC, which providers accept. */
    private fun agentsFor(l: TvLink): List<String?> {
        val own = l.headers["User-Agent"]
        val usual = if (ownList) listOf(XtreamApi.PLAYER_UA, BROWSER_UA, LAVF_UA) else listOf(null, BROWSER_UA, XtreamApi.PLAYER_UA)
        return (listOfNotNull(own) + usual).distinct()
    }

    private fun formatsFor(l: TvLink): List<String?> {
        val sch = TvLinks.scheme(l.url)
        if (sch != "http" && sch != "https") return listOf(l.mime)
        return (listOf(l.mime) + listOf(null, TvLinks.MIME_HLS, TvLinks.MIME_DASH)).distinct()
    }

    private fun open() {
        val r = recovery ?: return
        val link = links.getOrNull(r.link) ?: return
        val mime = formatsFor(link)[r.format]
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(XtreamApi.CONNECT_TIMEOUT_MS)
            .setReadTimeoutMs(20_000)
            .setUserAgent(agents[r.link][r.agent])
            .setDefaultRequestProperties(link.headers.filterKeys { it != "User-Agent" })
        val data = DefaultDataSource.Factory(app, http)
        dropTimeshift()
        val p = ensurePlayer()
        resetMeasures()
        AppLog.i("[QU-Tv] opening link ${r.link + 1}/${links.size} as ${mime?.substringAfterLast('/') ?: "auto"}, identity ${r.agent + 1}/${agents[r.link].size} (${TvLinks.scheme(link.url)})")
        try {
            p.setMediaSource(source(link.url, mime, data), startAtMs.takeIf { it > 0 } ?: C.TIME_UNSET)
            p.prepare()
            p.playWhenReady = wanted
        } catch (e: RuntimeException) {
            // A format the player has no way to open throws here, on the main thread: it used to close Unit+ (#178).
            AppLog.w("[QU-Tv] stream format not supported: ${e.message?.take(120)}")
            main.post { handle(TvRecovery.Problem.FORMAT) }
        }
        listener.onState()
    }

    /**
     * «Forbidden» and «does not exist» do not change by asking three times: while opening, the next identity or link is
     * tried at once. With the channel already on, the player's own patience is kept.
     */
    private val patience = object : androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy() {
        override fun getRetryDelayMsFor(info: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            val code = (info.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode ?: 0
            return if (!shown && code in 400..499 && code != 408 && code != 429) C.TIME_UNSET else super.getRetryDelayMsFor(info)
        }
    }
    @Volatile private var shown = false

    private fun source(url: String, mime: String?, data: DefaultDataSource.Factory): MediaSource {
        val item = MediaItem.Builder().setUri(url).setMimeType(mime).build()
        if (mime == TvLinks.MIME_HLS) {
            val room = room()
            val factory = if (room > MIN_ROOM) {
                val ts = HlsTimeshift(File(shiftDir(), "h" + System.nanoTime()), data, room, MAX_PAST_MS)
                timeshift = ts
                HlsMediaSource.Factory(ts)
            } else {
                HlsMediaSource.Factory(data)
            }
            return factory.setExtractorFactory(DefaultHlsExtractorFactory(TS_FLAGS, true)).setLoadErrorHandlingPolicy(patience).createMediaSource(item)
        }
        val extractors = DefaultExtractorsFactory()
            .setTsExtractorFlags(TS_FLAGS)
            // To find how long a recorded .ts is, and to jump inside it.
            .setTsExtractorTimestampSearchBytes(1_500 * TsExtractor.TS_PACKET_SIZE)
            .setConstantBitrateSeekingEnabled(true)
        val plain = mime == null && channel?.film != true && room() > MIN_ROOM
        return DefaultMediaSourceFactory(if (plain) TsSpool.Factory(data, shiftDir(), room()) else data, extractors).setLoadErrorHandlingPolicy(patience).createMediaSource(item)
    }

    private fun shiftDir() = File(app.cacheDir, "tv_timeshift")

    /** What may be set apart for the pause: never the car's last gigabytes. */
    private fun room(): Long = runCatching { ((app.cacheDir.usableSpace - KEEP_FREE) / 2).coerceIn(0, MAX_ROOM) }.getOrDefault(0)

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        // Whatever a crash left behind: nothing of the last time is of use.
        if (timeshift == null) shiftDir().listFiles()?.forEach { it.deleteRecursively() }
        val sel = DefaultTrackSelector(app).apply {
            parameters = buildUponParameters()
                .setPreferredAudioLanguages(*preferredLanguages())
                .setExceedAudioConstraintsIfNecessary(true)
                .setExceedRendererCapabilitiesIfNecessary(true)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
        }
        val renderers = DefaultRenderersFactory(app)
            .setEnableDecoderFallback(true)
            // Dolby, DTS and MP2 with our own decoders when the car has none.
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        val load = DefaultLoadControl.Builder()
            // Half a minute ahead rides out most cuts of the phone's data; a second and a half is enough to start.
            .setBufferDurationsMs(30_000, 60_000, 1_500, 3_000)
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBackBuffer(20_000, true)
            .build()
        val attrs = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        return ExoPlayer.Builder(app, renderers)
            .setTrackSelector(sel)
            .setLoadControl(load)
            .setAudioAttributes(attrs, true)
            .setHandleAudioBecomingNoisy(false)
            .setSeekParameters(androidx.media3.exoplayer.SeekParameters.CLOSEST_SYNC)
            .build()
            .also {
                it.addListener(events)
                player = it
                selector = sel
                listener.onPlayer(it)
            }
    }

    private fun dropTimeshift() {
        timeshift?.close()
        timeshift = null
        videoLocked = false
    }

    private fun stopCurrent() {
        qualityChosen = false
        main.removeCallbacks(reopen)
        val ch = channel
        val p = player
        if (p != null) {
            if (ch != null && ch.film) savePlace?.invoke(ch, p.currentPosition, p.duration.coerceAtLeast(0))
            player = null
            selector = null
            listener.onPlayer(null)
            runCatching {
                p.removeListener(events)
                p.stop()
                p.release()
            }
        }
        dropTimeshift()
        reconnecting = false
        httpCode = 0
    }

    private fun resetMeasures() {
        shown = false
        bufferingSince = SystemClock.elapsedRealtime()
        goodSince = 0
        stuckSince = 0
        lastPosition = -1
        normalGapMs = -1
        clockAt = 0
        pausedSince = 0
    }

    // ------------------------------------------------------------------ when something goes wrong

    private val events = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            val problem = classify(error)
            AppLog.w("[QU-Tv] ${error.errorCodeName}${if (httpCode > 0) " HTTP $httpCode" else ""} → $problem")
            handle(problem)
        }

        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_BUFFERING -> if (bufferingSince == 0L) bufferingSince = SystemClock.elapsedRealtime()
                Player.STATE_READY -> {
                    bufferingSince = 0
                    reconnecting = false
                    httpCode = 0
                    shown = true
                    recovery?.onPictureShown()
                    measureEdge()
                }
                Player.STATE_ENDED -> {
                    // A film ends; a live channel does not: the server hung up.
                    val p = player
                    val film = channel?.film == true || (p != null && p.duration != C.TIME_UNSET && !p.isCurrentMediaItemLive)
                    if (!film) handle(TvRecovery.Problem.CLOSED)
                }
            }
            listener.onState()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            onPausedChanged()
            listener.onState()
        }

        override fun onTracksChanged(tracks: Tracks) = listener.onTracks(tracks)
    }

    private fun classify(e: PlaybackException): TvRecovery.Problem {
        var c: Throwable? = e
        httpCode = 0
        while (c != null) {
            if (c is HttpDataSource.InvalidResponseCodeException) httpCode = c.responseCode
            c = c.cause
        }
        return when {
            e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> TvRecovery.Problem.LEFT_BEHIND
            httpCode == 404 || httpCode == 410 -> TvRecovery.Problem.GONE
            httpCode in 400..499 && httpCode != 408 && httpCode != 429 -> TvRecovery.Problem.REFUSED
            httpCode >= 400 -> TvRecovery.Problem.NETWORK
            e.errorCode in 3000..3999 -> TvRecovery.Problem.FORMAT
            e.errorCode in 4000..4999 || e.errorCode in 5000..5999 -> TvRecovery.Problem.DECODER
            e.errorCode in 6000..6999 -> TvRecovery.Problem.DRM
            e.errorCode == PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE -> TvRecovery.Problem.FORMAT
            e.errorCode in 2000..2999 -> TvRecovery.Problem.NETWORK
            else -> TvRecovery.Problem.STALLED
        }
    }

    private fun handle(problem: TvRecovery.Problem) {
        val r = recovery ?: return
        when (val step = r.on(problem)) {
            TvRecovery.Step.BackToLive -> player?.let {
                it.seekToDefaultPosition()
                it.prepare()
                it.playWhenReady = wanted
                resetMeasures()
            }
            is TvRecovery.Step.Try -> {
                if (channel?.film == true) player?.currentPosition?.takeIf { it > 0 }?.let { startAtMs = it }
                reconnecting = step.reconnecting
                bufferingSince = 0
                main.removeCallbacks(reopen)
                main.postDelayed(reopen, step.delayMs)
            }
            is TvRecovery.Step.GiveUp -> {
                AppLog.w("[QU-Tv] channel given up: ${step.problem}")
                gaveUp = true
                reconnecting = false
                player?.stop()
                listener.onGaveUp(step.problem, httpCode)
            }
        }
        listener.onState()
    }

    private val reopen = Runnable { open() }

    private val tick = object : Runnable {
        override fun run() {
            if (channel == null) return
            look()
            listener.onState()
            main.postDelayed(this, TICK_MS)
        }
    }

    /** Once a second: is it moving? */
    private fun look() {
        val p = player ?: return
        if (gaveUp) return
        val now = SystemClock.elapsedRealtime()
        if (p.playbackState == Player.STATE_BUFFERING && p.playWhenReady && bufferingSince > 0 && now - bufferingSince > STALL_MS) {
            bufferingSince = 0
            handle(TvRecovery.Problem.STALLED)
            return
        }
        if (p.isPlaying) {
            if (p.currentPosition == lastPosition) {
                if (stuckSince == 0L) stuckSince = now
                if (now - stuckSince > STUCK_MS) {
                    stuckSince = 0
                    handle(TvRecovery.Problem.STALLED)
                    return
                }
            } else {
                stuckSince = 0
                if (goodSince == 0L) goodSince = now
                if (now - goodSince > GOOD_MS) recovery?.onPlayingWell()
            }
            lastPosition = p.currentPosition
        } else {
            goodSince = 0
        }
        if (normalGapMs < 0) measureEdge()
        keepRecording(p, now)
    }

    private fun measureEdge() {
        val p = player ?: return
        if (p.playbackState != Player.STATE_READY) return
        if (p.duration != C.TIME_UNSET) {
            if (p.isCurrentMediaItemLive && normalGapMs < 0) normalGapMs = (p.duration - p.currentPosition).coerceAtLeast(0)
        } else if (clockAt == 0L) {
            clockAt = SystemClock.elapsedRealtime()
            clockPosition = p.currentPosition
        }
    }

    private fun onPausedChanged() {
        val p = player ?: return
        val now = SystemClock.elapsedRealtime()
        if (p.isPlaying) pausedSince = 0 else if (pausedSince == 0L) pausedSince = now
        keepRecording(p, now)
    }

    /** Stopped or behind live: keep the channel coming in, up to an hour of pause so as not to eat the phone's data. */
    private fun keepRecording(p: ExoPlayer, now: Long) {
        val ts = timeshift ?: return
        if (!p.isCurrentMediaItemLive) return
        val stopped = !p.playWhenReady || p.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE
        val tooLong = pausedSince > 0 && now - pausedSince > MAX_PAUSE_MS
        val away = behind(p, p.duration.coerceAtLeast(0)) > 0
        ts.setRecording((stopped && !tooLong) || (!stopped && away))
        // The past recorded is of one quality only: while in it, the player must not switch to another.
        if (stopped || away) lockVideo(p) else unlockVideo()
    }

    private fun lockVideo(p: ExoPlayer) {
        val sel = selector ?: return
        if (videoLocked || qualityChosen) return
        val now = p.videoFormat ?: return
        for (g in p.currentTracks.groups) {
            if (g.type != C.TRACK_TYPE_VIDEO || g.length < 2) continue
            val i = (0 until g.length).firstOrNull { g.getTrackFormat(it).let { f -> f.height == now.height && f.width == now.width && f.bitrate == now.bitrate } } ?: continue
            videoLocked = true
            sel.parameters = sel.buildUponParameters().setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
            return
        }
    }

    private fun unlockVideo() {
        if (!videoLocked) return
        videoLocked = false
        selector?.let { it.parameters = it.buildUponParameters().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build() }
    }

    // ------------------------------------------------------------------ sound, picture and subtitles

    private var qualityChosen = false

    /** null: automatic. */
    fun chooseVideo(override: TrackSelectionOverride?) {
        qualityChosen = override != null
        videoLocked = false
        val sel = selector ?: return
        val b = sel.buildUponParameters().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        if (override != null) b.setOverrideForType(override)
        sel.parameters = b.build()
    }

    fun chooseAudio(override: TrackSelectionOverride?) {
        val sel = selector ?: return
        val b = sel.buildUponParameters().clearOverridesOfType(C.TRACK_TYPE_AUDIO).setPreferredAudioLanguages(*preferredLanguages())
        if (override != null) b.setOverrideForType(override)
        sel.parameters = b.build()
    }

    /** null: no subtitles. */
    fun chooseText(override: TrackSelectionOverride?) {
        val sel = selector ?: return
        val b = sel.buildUponParameters().clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, override == null)
        if (override != null) b.setOverrideForType(override)
        sel.parameters = b.build()
    }

    var speed: Float
        get() = player?.playbackParameters?.speed ?: 1f
        set(v) { player?.setPlaybackSpeed(v) }

    /** The app's language first, in the two spellings broadcasters use. */
    private fun preferredLanguages(): Array<String> {
        val l = java.util.Locale.getDefault()
        val iso3 = runCatching { l.isO3Language }.getOrDefault("")
        return listOf(l.language, iso3, "es", "spa", "en").filter { it.isNotBlank() }.distinct().toTypedArray()
    }

    companion object {
        private const val TICK_MS = 1_000L
        /** No picture for this long, and nobody says why. */
        private const val STALL_MS = 22_000L
        private const val STUCK_MS = 12_000L
        private const val GOOD_MS = 12_000L
        private const val MIN_GAP_MS = 6_000L
        private const val BEHIND_FROM_MS = 8_000L
        private const val MAX_PAUSE_MS = 60 * 60_000L
        private const val MAX_PAST_MS = 60 * 60_000L
        private const val KEEP_FREE = 2L * 1024 * 1024 * 1024
        private const val MIN_ROOM = 200L * 1024 * 1024
        private const val MAX_ROOM = 4L * 1024 * 1024 * 1024
        private const val BROWSER_UA = "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        private const val LAVF_UA = "Lavf/60.16.100"
        private const val TS_FLAGS = DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
            DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS or
            DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS
    }
}
