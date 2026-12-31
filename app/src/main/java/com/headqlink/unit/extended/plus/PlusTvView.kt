package com.headqlink.unit.extended.plus

import com.headqlink.unit.extended.InterfaceStyle

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.Settings
import com.bumptech.glide.Glide
import com.headqlink.unit.extended.PanelFormat
import com.headqlink.unit.extended.PanelScale
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import com.headqlink.unit.extended.SafeLeapBatteryProbe
import com.headqlink.unit.extended.plus.tv.TvEngine
import com.headqlink.unit.extended.plus.tv.TvLinks
import com.headqlink.unit.extended.plus.tv.TvPlaylist
import com.headqlink.unit.extended.plus.tv.TvRecovery
import com.headqlink.unit.extended.plus.tv.TvStore
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import com.headqlink.unit.extended.PanelLook

/**
 * Pantalla **TV / TDT en directo** de **Qonecta Unit+**:
 * - Lista gratuita legal de **TDTChannels** (`tv.json`) + cualquier lista **M3U / M3U8 / PLS / XSPF / JSON** o cuenta
 *   Xtream del usuario (directo, películas y series), y enlaces sueltos.
 * - Reproductor propio ([TvEngine]): pausa y retroceso en directo, reconexión sola y muchos formatos.
 * - Favoritos, recientes, varias listas guardadas y la última lista abierta al instante desde el disco.
 * - Ciclo de vida estricto LeapOS: se libera el reproductor al salir de TV o en `onStop`.
 */
class PlusTvView(
    context: Context,
    private val settings: Settings,
    private val onTrueFullscreenChanged: (Boolean) -> Unit = {},
) : LinearLayout(context) {

    enum class ViewMode { NORMAL, LARGE, TRUE_FULLSCREEN }

    private enum class Section { LIVE, FILMS, SERIES }

    data class TvChannel(
        val name: String,
        val category: String,
        val logo: String,
        val urls: List<String>,
        /** The channel's id in the programme guide, when the list gives it. */
        val epgId: String = "",
        /** Film or episode: it has an end and is resumed where it was left. */
        val film: Boolean = false,
    )

    private val sf = PanelScale.factor(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newFixedThreadPool(3)
    private val store = TvStore(context)

    private val topBar: LinearLayout
    private val sectionRow: LinearLayout
    private val categoryRow: LinearLayout
    private val statusTv: TextView
    private val contentRow: LinearLayout
    private val channelListBox: LinearLayout
    private val recycler: RecyclerView
    private val adapter = ChannelAdapter()

    private val playerCard: FrameLayout
    private lateinit var playerView: PlayerView
    private lateinit var playerOverlayTitle: TextView
    private lateinit var topOverlayBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var playPauseBtn: ImageView
    private lateinit var backBtn: ImageView
    private lateinit var forwardBtn: ImageView
    private lateinit var seekBar: SeekBar
    private lateinit var timeTv: TextView
    private lateinit var liveBtn: TextView
    private lateinit var favouriteBtn: TextView
    private lateinit var centreBox: LinearLayout
    private lateinit var centreBtn: TextView
    private lateinit var noticeTv: TextView
    private var zapButtons: List<View> = emptyList()
    private val largeBtn: TextView
    private val trueFullscreenBtn: TextView

    private lateinit var engine: TvEngine
    /** Official live web players (Atresplayer / Mitele): created on first use, destroyed when TV is left. */
    private var webPlayer: android.webkit.WebView? = null
    private var hasUnsupportedAudioOnly: Boolean = false
    private var allChannels: List<TvChannel> = emptyList()
    private var shownChannels: List<TvChannel> = emptyList()
    private var epgGuide: PlusEpgEngine.Guide? = null
    /** Now and next of the channel playing, asked to the provider's own API. */
    private var channelGuide: Pair<TvChannel, List<PlusEpgEngine.Prog>>? = null
    private var activeCategory: String = CAT_ALL
    /** Channel-name search (#203): a world list has thousands of channels and hundreds of groups. */
    private var searchQuery: String = ""
    private var activeChannel: TvChannel? = null

    // Films and series of an Xtream account: one category is asked for at a time.
    private var section = Section.LIVE
    private var account: XtreamApi.Account? = null
    private val catalogueCategories = HashMap<Section, List<XtreamApi.Category>>()
    private var catalogueCategory: XtreamApi.Category? = null
    private var catalogueItems: List<TvChannel> = emptyList()
    private var openSeries: TvChannel? = null
    private var episodes: List<TvChannel> = emptyList()
    private var catalogueRequest = 0

    /** A channel is open: the panel keeps this view through a change of theme (#189). */
    val hasActiveChannel: Boolean get() = activeChannel != null
    private var viewMode: ViewMode = ViewMode.NORMAL
    private var compactMode: Boolean = false
    private var destroyed: Boolean = false
    private var lastIsMoving: Boolean = false
    private var savedPlayerCardBg: Drawable? = null
    private var draggingSeek = false
    private var listRequest = 0
    private var gaveUpText: String? = null

    private var hideScheduled = false
    private val hideOverlayRunnable = Runnable {
        hideScheduled = false
        // Nothing playing: with the bar hidden there would be no way out (#121).
        if (!destroyed && engine.state().playing && !draggingSeek) hideOverlay()
    }

    private val engineListener = object : TvEngine.Listener {
        override fun onPlayer(player: Player?) {
            playerView.player = player
        }

        override fun onState() = paintState()

        override fun onGaveUp(problem: TvRecovery.Problem, httpCode: Int) {
            val http = if (httpCode > 0) " (HTTP $httpCode)" else ""
            gaveUpText = context.getString(
                when (problem) {
                    TvRecovery.Problem.REFUSED -> R.string.qz_tv_why_refused
                    TvRecovery.Problem.GONE -> R.string.qz_tv_why_gone
                    TvRecovery.Problem.FORMAT -> R.string.qz_tv_why_format
                    TvRecovery.Problem.DECODER -> R.string.qz_tv_why_decoder
                    TvRecovery.Problem.DRM -> R.string.qz_tv_why_drm
                    TvRecovery.Problem.NETWORK -> R.string.qz_tv_why_network
                    else -> R.string.qz_tv_why_silent
                },
            ) + http
            revealOverlayTemporarily()
        }

        override fun onTracks(tracks: Tracks) = readTracks(tracks)
    }

    private fun readTracks(tracks: Tracks) {
        val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.length > 0 }
        hasUnsupportedAudioOnly = audio.isNotEmpty() && audio.none { it.isSelected } && audio.none { it.isSupported }
        if (audio.isNotEmpty()) {
            AppLog.i("[QU-Tv] audio " + audio.joinToString { g ->
                (0 until g.length).joinToString("/") { i ->
                    val f = g.getTrackFormat(i)
                    "${f.sampleMimeType} ${f.channelCount}ch" + (if (g.isTrackSupported(i)) "" else " unsupported")
                }
            })
        }
        paintState()
    }

    private val listPickedCallback: () -> Unit = { if (!destroyed) loadChannelsAsync(force = true) }

    init {
        engine = TvEngine(context, engineListener)
        engine.savePlace = { ch, at, length -> store.savePosition(ch, at, length) }
        IptvListPickerActivity.onListPicked = listPickedCallback
        orientation = VERTICAL
        setBackgroundColor(PanelFormat.BG)
        setPadding(u(16), u(12), u(16), u(14))
        isClickable = true

        // Barra superior: directo / cine / series, categorías y botón de listas
        topBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        sectionRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        topBar.addView(sectionRow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = u(6) })
        val catScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        categoryRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        catScroll.addView(categoryRow)
        topBar.addView(catScroll, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = u(10) })

        val customBtn = pillBtn("＋ " + context.getString(R.string.qz_tv_lists), accent = false) { showCustomListDialog() }
        topBar.addView(customBtn)
        addView(topBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(8) })

        // Cuerpo principal: Reproductor a la izquierda (56%) + Rejilla canales a la derecha (44%)
        contentRow = LinearLayout(context).apply { orientation = HORIZONTAL }

        playerCard = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(18).toFloat())
                setColor(Color.BLACK)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
            }
            clipToOutline = true
        }
        playerView = (android.view.LayoutInflater.from(context).inflate(R.layout.qu_plus_tv_player, playerCard, false) as PlayerView).apply {
            useController = false
            setShutterBackgroundColor(Color.BLACK)
            isClickable = false
        }
        playerCard.addView(playerView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val topOverlay = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(14), u(10), u(14), u(10))
            setBackgroundColor(0x88080D14.toInt())
        }
        playerOverlayTitle = TextView(context).apply {
            text = context.getString(R.string.qu_plus_tv_pick_channel)
            setTextColor(0xFFFFFFFF.toInt())
            setScaledTextSize(sf, 16f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        topOverlay.addView(playerOverlayTitle, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = u(8) })

        val zapPrev = pillBtn("▲", accent = false) { zapChannel(-1); revealOverlayTemporarily() }
        val zapNext = pillBtn("▼", accent = false) { zapChannel(+1); revealOverlayTemporarily() }
        // With the list beside it, the arrows are not needed and the name of the channel needs the room.
        zapButtons = listOf(zapPrev, zapNext)
        for (b in zapButtons) b.visibility = View.GONE
        val optionsBtn = pillBtn("⚙", accent = false) {
            revealOverlayTemporarily()
            showOptionsDialog()
        }.apply { contentDescription = context.getString(R.string.qz_tv_options) }
        for (b in listOf(zapPrev, zapNext, optionsBtn)) {
            topOverlay.addView(b, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = u(6) })
        }
        largeBtn = pillBtn(context.getString(R.string.qy_tv_big), accent = false) { toggleLargeMode() }
        trueFullscreenBtn = pillBtn(context.getString(R.string.qy_tv_full), accent = false) { toggleTrueFullscreen() }
        topOverlay.addView(largeBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = u(6) })
        topOverlay.addView(trueFullscreenBtn)
        topOverlayBar = topOverlay
        topOverlay.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> post { placeWebPlayer() } }
        buildCentre()
        buildBottomBar()
        playerCard.addView(centreBox, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        playerCard.addView(bottomBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        playerCard.addView(topOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        // One tap on the picture: the controls come and go.
        playerCard.setOnClickListener {
            if (bottomBar.visibility == View.VISIBLE && engine.state().playing) {
                mainHandler.removeCallbacks(hideOverlayRunnable)
                hideScheduled = false
                hideOverlay()
            } else {
                revealOverlayTemporarily()
            }
        }

        contentRow.addView(playerCard, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.3f).apply { marginEnd = u(12) })

        channelListBox = LinearLayout(context).apply { orientation = VERTICAL }
        statusTv = TextView(context).apply {
            text = context.getString(R.string.qu_plus_loading)
            setTextColor(PanelFormat.DIM)
            setScaledTextSize(sf, 13.5f)
            setPadding(0, u(4), 0, u(4))
            setOnClickListener { loadChannelsAsync(force = true) }
        }
        channelListBox.addView(statusTv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(4) })

        recycler = RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context, 2)
            adapter = this@PlusTvView.adapter
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        channelListBox.addView(recycler, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        contentRow.addView(channelListBox, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.0f))

        addView(contentRow, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        // Precargar lista rápida + descargar la real en segundo plano
        allChannels = FALLBACK_TDT_CHANNELS
        refreshList()
        paintState()
        loadChannelsAsync()
    }

    // ------------------------------------------------------------------ controls over the picture

    private fun iconBtn(icon: String, description: String, size: Int, onClick: () -> Unit) = ImageView(context).apply {
        contentDescription = description
        setImageDrawable(InterfaceStyle.icon(icon, Color.WHITE))
        val pad = size * 24 / 100
        setPadding(pad, pad, pad, pad)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0x33FFFFFF)
        }
        isClickable = true
        setOnClickListener { onClick(); revealOverlayTemporarily() }
    }

    private fun buildBottomBar() {
        bottomBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(14), u(8), u(14), u(8))
            setBackgroundColor(0xAA080D14.toInt())
            isClickable = true
            visibility = View.GONE
        }
        val size = u(52)
        fun add(v: View, w: Int, h: Int, weight: Float = 0f) =
            bottomBar.addView(v, LayoutParams(w, h, weight).apply { marginEnd = u(10) })
        playPauseBtn = iconBtn("pause", context.getString(R.string.qz_tv_pause), size) { engine.togglePause() }
        backBtn = iconBtn("back", "−10 s", size) { engine.seekBy(-SKIP_MS) }
        forwardBtn = iconBtn("forward", "+10 s", size) { engine.seekBy(SKIP_MS) }
        add(playPauseBtn, size, size)
        add(backBtn, size, size)
        add(forwardBtn, size, size)
        seekBar = SeekBar(context).apply {
            max = SEEK_STEPS
            progressTintList = ColorStateList.valueOf(PanelFormat.ACCENT)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = ColorStateList.valueOf(0x66FFFFFF)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(s: SeekBar?) {
                    draggingSeek = true
                }

                override fun onStopTrackingTouch(s: SeekBar?) {
                    draggingSeek = false
                    val st = engine.state()
                    if (s != null && st.canSeek) {
                        // The end of the bar is live, not the last second announced.
                        if (st.live && s.progress >= SEEK_STEPS * 99 / 100) engine.goLive() else engine.seekTo(barLength(st) * s.progress / SEEK_STEPS)
                    }
                    revealOverlayTemporarily()
                }

                override fun onProgressChanged(s: SeekBar?, progress: Int, byUser: Boolean) {
                    if (!byUser) return
                    val st = engine.state()
                    val at = barLength(st) * progress / SEEK_STEPS
                    timeTv.text = if (st.live) "−" + clock(barLength(st) - at) else clock(at)
                }
            })
        }
        add(seekBar, 0, u(44), 1f)
        timeTv = TextView(context).apply {
            setTextColor(Color.WHITE)
            setScaledTextSize(sf, 14.5f)
            maxLines = 1
        }
        add(timeTv, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        liveBtn = pillBtn(context.getString(R.string.qz_tv_live), accent = false) { engine.goLive(); revealOverlayTemporarily() }
        add(liveBtn, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        favouriteBtn = TextView(context).apply {
            setScaledTextSize(sf, 26f)
            gravity = Gravity.CENTER
            contentDescription = context.getString(R.string.qz_tv_favourites)
            isClickable = true
            setOnClickListener {
                activeChannel?.let { toggleFavourite(it) }
                revealOverlayTemporarily()
            }
        }
        bottomBar.addView(favouriteBtn, LayoutParams(u(46), size))
    }

    private fun buildCentre() {
        centreBox = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
        }
        centreBtn = pillBtn("", accent = true) {
            val ch = activeChannel ?: store.last
            when {
                ch == null -> Unit
                engine.channel == null -> startChannel(ch)
                engine.state().gaveUp -> {
                    gaveUpText = null
                    engine.retry()
                }
                else -> engine.togglePause()
            }
            revealOverlayTemporarily()
        }.apply {
            setScaledTextSize(sf, 19f)
            setPadding(u(26), u(15), u(26), u(15))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = u(520)
        }
        noticeTv = TextView(context).apply {
            setTextColor(Color.WHITE)
            setScaledTextSize(sf, 15f)
            gravity = Gravity.CENTER
            setPadding(u(16), u(8), u(16), u(8))
            maxWidth = u(560)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = u(12).toFloat()
                setColor(0xAA080D14.toInt())
            }
        }
        centreBox.addView(noticeTv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(12) })
        centreBox.addView(centreBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    /** What the bar spans: a film, or from the oldest moment kept of a live channel to live. */
    private fun barLength(st: TvEngine.State): Long = if (st.live) st.positionMs + st.behindMs else st.durationMs

    private fun clock(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    private var paintedIcon = ""

    /** Everything over the picture, from what the engine says. */
    private fun paintState() {
        if (destroyed) return
        val st = engine.state()
        val ch = activeChannel
        val web = webPlayer?.visibility == View.VISIBLE
        val on = engine.channel != null
        val icon = if (on && !st.paused && !st.gaveUp) "pause" else "play"
        if (icon != paintedIcon) {
            paintedIcon = icon
            playPauseBtn.setImageDrawable(InterfaceStyle.icon(icon, Color.WHITE))
        }
        playerView.keepScreenOn = st.playing
        backBtn.visibility = if (st.canSeek) View.VISIBLE else View.GONE
        forwardBtn.visibility = backBtn.visibility
        seekBar.visibility = if (st.canSeek) View.VISIBLE else View.INVISIBLE
        if (!draggingSeek) {
            seekBar.progress = (st.positionMs * SEEK_STEPS / barLength(st).coerceAtLeast(1)).toInt()
            timeTv.text = when {
                !on -> ""
                !st.live && st.durationMs > 0 -> clock(st.positionMs) + " / " + clock(st.durationMs)
                st.behindMs > 0 -> "−" + clock(st.behindMs)
                else -> ""
            }
        }
        liveBtn.visibility = if (on && st.live) View.VISIBLE else View.GONE
        liveBtn.text = if (st.behindMs > 0) context.getString(R.string.qz_tv_go_live) else "● " + context.getString(R.string.qz_tv_live)
        liveBtn.setTextColor(if (st.behindMs > 0) PanelFormat.TEXT else 0xFFFF5252.toInt())
        val fav = ch != null && store.isFavourite(ch)
        favouriteBtn.text = if (fav) "★" else "☆"
        favouriteBtn.setTextColor(if (fav) PanelFormat.AMBER else Color.WHITE)
        if (!on) {
            bottomBar.visibility = View.GONE
            topOverlayBar.visibility = View.VISIBLE
        } else if (!st.playing) {
            // Stopped, opening or given up: the way out stays in sight.
            mainHandler.removeCallbacks(hideOverlayRunnable)
            hideScheduled = false
            bottomBar.visibility = View.VISIBLE
            topOverlayBar.visibility = View.VISIBLE
        } else if (bottomBar.visibility == View.VISIBLE && !hideScheduled) {
            scheduleHideOverlay()
        }

        val resume = if (on || web) null else (ch ?: store.last)
        val notice = when {
            st.gaveUp -> gaveUpText
            !on -> null
            st.reconnecting -> context.getString(R.string.qz_tv_reconnecting)
            st.paused && st.live && st.recordingFull -> context.getString(R.string.qz_tv_paused_full)
            st.paused && st.live -> context.getString(R.string.qz_tv_paused_live)
            else -> null
        }
        noticeTv.text = notice.orEmpty()
        noticeTv.visibility = if (notice == null) View.GONE else View.VISIBLE
        val button = when {
            st.gaveUp -> "↻ " + context.getString(R.string.qz_tv_retry)
            resume != null -> "▶ " + resume.name
            on && st.paused && !st.buffering -> "▶ " + context.getString(R.string.qz_tv_resume)
            else -> null
        }
        centreBtn.text = button.orEmpty()
        centreBtn.visibility = if (button == null) View.GONE else View.VISIBLE
        centreBox.visibility = if (notice == null && button == null) View.GONE else View.VISIBLE
        if (ch != null) paintTitle(ch, st, web)
    }

    private fun programmes(ch: TvChannel): List<PlusEpgEngine.Prog>? =
        channelGuide?.takeIf { it.first == ch && it.second.isNotEmpty() }?.second ?: epgGuide?.programmes(ch.name, ch.epgId)

    /** What is on now and next, at the moment being watched: behind live, it is the programme of that moment. */
    private fun paintTitle(ch: TvChannel, st: TvEngine.State, web: Boolean) {
        val at = System.currentTimeMillis() - st.behindMs
        val progs = if (ch.film) null else programmes(ch)
        val now = progs?.firstOrNull { at >= it.startMs && at < it.stopMs }?.title
        val next = progs?.firstOrNull { it.startMs > at }?.title
        val prefix = when {
            st.gaveUp -> "⚠️"
            engine.channel == null -> if (web) "●" else ""
            st.paused -> "⏸"
            st.playing -> "●"
            else -> "⏳"
        }
        val codecHint = if (st.playing && hasUnsupportedAudioOnly) context.getString(R.string.qy_tv_codec) else ""
        playerOverlayTitle.text = when {
            !now.isNullOrBlank() && !next.isNullOrBlank() -> context.getString(R.string.qy_tv_next, prefix, ch.name, now, next, codecHint)
            !now.isNullOrBlank() -> "$prefix ${ch.name} — $now$codecHint"
            else -> "$prefix ${ch.name}$codecHint"
        }.trim()
    }

    fun setCompactMode(compact: Boolean) {
        if (compactMode == compact) return
        compactMode = compact
        if (viewMode != ViewMode.TRUE_FULLSCREEN) {
            val pad = if (compact) u(10) else u(16)
            setPadding(pad, u(10), pad, u(10))
        }
        if (viewMode == ViewMode.NORMAL) {
            applySplitOrientation()
        }
    }

    private fun applySplitOrientation() {
        if (compactMode) {
            contentRow.orientation = VERTICAL
            playerCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, u(300)).apply {
                bottomMargin = u(10)
            }
            channelListBox.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        } else {
            contentRow.orientation = HORIZONTAL
            playerCard.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1.3f).apply {
                marginEnd = u(12)
            }
            channelListBox.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1.0f)
        }
        (recycler.layoutManager as? GridLayoutManager)?.spanCount = 2
    }

    fun bindTelemetry(snap: SafeLeapBatteryProbe.VehicleSnapshot) {
        lastIsMoving = snap.isMoving && !snap.isDemo
    }

    fun onShown() {
        if (allChannels.size <= FALLBACK_TDT_CHANNELS.size) {
            loadChannelsAsync()
        }
        paintState()
    }

    fun currentViewMode(): ViewMode = viewMode

    fun handleBack(): Boolean {
        if (viewMode != ViewMode.NORMAL) {
            setViewMode(ViewMode.NORMAL)
            return true
        }
        if (openSeries != null) {
            closeSeries()
            return true
        }
        return false
    }

    /** Seguridad LeapOS: al salir de TV o pasar a segundo plano se libera el reproductor de inmediato. */
    fun onHidden() {
        mainHandler.removeCallbacks(hideOverlayRunnable)
        hideScheduled = false
        if (viewMode != ViewMode.NORMAL) {
            setViewMode(ViewMode.NORMAL)
        }
        releasePlayer()
    }

    fun destroy() {
        releasePlayer()
        destroyed = true
        if (IptvListPickerActivity.onListPicked === listPickedCallback) IptvListPickerActivity.onListPicked = null
        mainHandler.removeCallbacks(hideOverlayRunnable)
        if (viewMode == ViewMode.TRUE_FULLSCREEN) {
            viewMode = ViewMode.NORMAL
            onTrueFullscreenChanged(false)
        }
        ioExecutor.shutdownNow()
    }

    private fun toggleLargeMode() {
        val next = if (viewMode == ViewMode.LARGE) ViewMode.NORMAL else ViewMode.LARGE
        setViewMode(next)
    }

    private fun toggleTrueFullscreen() {
        val next = if (viewMode == ViewMode.TRUE_FULLSCREEN) ViewMode.NORMAL else ViewMode.TRUE_FULLSCREEN
        setViewMode(next)
    }

    private fun setViewMode(target: ViewMode) {
        val prev = viewMode
        if (prev == target) return
        viewMode = target

        val hideChrome = target != ViewMode.NORMAL
        topBar.visibility = if (hideChrome) View.GONE else View.VISIBLE
        channelListBox.visibility = if (hideChrome) View.GONE else View.VISIBLE
        for (b in zapButtons) b.visibility = if (hideChrome) View.VISIBLE else View.GONE

        if (target == ViewMode.TRUE_FULLSCREEN) {
            if (savedPlayerCardBg == null) {
                savedPlayerCardBg = playerCard.background
            }
            setPadding(0, 0, 0, 0)
            playerCard.background = ColorDrawable(Color.BLACK)
            contentRow.orientation = HORIZONTAL
            playerCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        } else {
            val pad = if (compactMode) u(10) else u(16)
            setPadding(pad, u(10), pad, u(10))
            savedPlayerCardBg?.let { playerCard.background = it }
            if (target == ViewMode.LARGE) {
                contentRow.orientation = HORIZONTAL
                playerCard.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            } else {
                applySplitOrientation()
            }
        }
        revealOverlayTemporarily()

        largeBtn.text = if (target == ViewMode.LARGE) "⤡ Normal" else context.getString(R.string.qy_tv_big)
        trueFullscreenBtn.text = if (target == ViewMode.TRUE_FULLSCREEN) context.getString(R.string.qy_exit) else context.getString(R.string.qy_tv_full)

        if ((prev == ViewMode.TRUE_FULLSCREEN) != (target == ViewMode.TRUE_FULLSCREEN)) {
            onTrueFullscreenChanged(target == ViewMode.TRUE_FULLSCREEN)
        }
    }

    private fun hideOverlay() {
        bottomBar.visibility = View.GONE
        if (viewMode == ViewMode.TRUE_FULLSCREEN) topOverlayBar.visibility = View.GONE
    }

    private fun revealOverlayTemporarily() {
        topOverlayBar.visibility = View.VISIBLE
        if (engine.channel != null) bottomBar.visibility = View.VISIBLE
        scheduleHideOverlay()
    }

    private fun scheduleHideOverlay() {
        mainHandler.removeCallbacks(hideOverlayRunnable)
        hideScheduled = !destroyed && mainHandler.postDelayed(hideOverlayRunnable, OVERLAY_AUTO_HIDE_MS)
    }

    private fun isActive(ch: TvChannel): Boolean =
        activeChannel?.let { it.name == ch.name && it.category == ch.category && it.urls == ch.urls } == true

    private fun zapChannel(step: Int) {
        val list = shownChannels.filter { it.urls.firstOrNull()?.startsWith(XtreamApi.SERIES_PREFIX) != true }
        if (list.isEmpty()) return
        val curIdx = list.indexOfFirst { isActive(it) }
        startChannel(list[if (curIdx < 0) 0 else (curIdx + step + list.size) % list.size])
    }

    private fun usingOwnList(): Boolean =
        settings.customIptvUrl.trim().let { it.isNotBlank() && !it.equals(TDTCHANNELS_TV_JSON, ignoreCase = true) }

    private fun startChannel(ch: TvChannel) {
        val first = ch.urls.firstOrNull() ?: return
        if (first.startsWith(XtreamApi.SERIES_PREFIX)) {
            openSeries(ch)
            return
        }
        // Detener la radio para no solapar audios
        PlusRadioController.stopAndRelease()
        activeChannel = ch
        channelGuide = null
        gaveUpText = null
        hasUnsupportedAudioOnly = false
        store.last = ch
        store.noteWatched(ch)
        PanelMediaFocus.set("tv", true)
        if (first.startsWith(WEB_PREFIX)) {
            engine.release()
            showWebPlayer(first.removePrefix(WEB_PREFIX))
        } else {
            hideWebPlayer()
            // TDTChannels keeps the player's usual identity; a user's own list or link goes as VLC, which providers accept.
            val loose = store.links().any { it.urls == ch.urls }
            engine.play(ch, ownList = usingOwnList() || loose, startAtMs = if (ch.film) store.position(ch) else 0L)
            askGuide(ch)
        }
        revealOverlayTemporarily()
        paintState()
        adapter.notifyDataSetChanged()
    }

    /** Providers of the Xtream kind answer what is on in one channel with a small request. */
    private fun askGuide(ch: TvChannel) {
        val acc = account ?: return
        if (ch.film) return
        val id = ch.urls.firstNotNullOfOrNull { XtreamApi.liveId(it) } ?: return
        ioExecutor.execute {
            val progs = runCatching { XtreamApi.loadShortEpg(acc, id) }.getOrDefault(emptyList())
            mainHandler.post {
                if (destroyed || activeChannel != ch) return@post
                channelGuide = ch to progs
                paintState()
            }
        }
    }

    private fun toggleFavourite(ch: TvChannel) {
        val on = store.toggleFavourite(ch)
        Toast.makeText(context, context.getString(if (on) R.string.qz_tv_fav_added else R.string.qz_tv_fav_removed, ch.name), Toast.LENGTH_SHORT).show()
        refreshList()
        paintState()
    }

    // ------------------------------------------------------------------ options: sound, subtitles, quality, picture, link

    private fun dialogBox() = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(u(22), u(18), u(22), u(16))
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = PanelLook.corner(u(18).toFloat())
            setColor(PanelFormat.SURFACE)
            setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
        }
    }

    private class Choice(val label: String, val on: Boolean, val act: () -> Unit)

    private fun showOptionsDialog() {
        if (engine.channel == null) {
            Toast.makeText(context, context.getString(R.string.qy_tv_open_first), Toast.LENGTH_SHORT).show()
            return
        }
        val tracks = engine.currentTracks
        val st = engine.state()
        val box = dialogBox()
        var dlg: AlertDialog? = null
        fun row(title: String, choices: List<Choice>) {
            if (choices.size < 2) return
            box.addView(TextView(context).apply {
                text = InterfaceStyle.label(title)
                setTextColor(PanelFormat.MUTED)
                setScaledTextSize(sf, 14f)
                setPadding(0, u(10), 0, u(6))
            })
            val line = LinearLayout(context).apply { orientation = HORIZONTAL }
            for (c in choices) {
                line.addView(
                    pillBtn(c.label, accent = c.on) { c.act(); dlg?.dismiss() }.apply { setPadding(u(18), u(12), u(18), u(12)) },
                    LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = u(8) },
                )
            }
            box.addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(line)
            })
        }
        box.addView(TextView(context).apply {
            text = activeChannel?.name.orEmpty()
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 18f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        })
        fun of(type: Int) = tracks.groups.filter { it.type == type }.flatMap { g -> (0 until g.length).map { g to it } }
        val auto = context.getString(R.string.qz_tv_auto)

        row(
            "🔊 " + context.getString(R.string.qz_tv_opt_audio),
            listOf(Choice(auto, false) { engine.chooseAudio(null) }) + of(C.TRACK_TYPE_AUDIO).map { (g, i) ->
                val f = g.getTrackFormat(i)
                val name = listOf(
                    language(f.language) ?: f.label ?: "Audio",
                    codecName(f.sampleMimeType),
                    channels(f.channelCount),
                    if (g.isTrackSupported(i)) "" else "⚠️",
                )
                Choice(name.filter { it.isNotBlank() }.joinToString(" · "), g.isTrackSelected(i)) {
                    engine.chooseAudio(TrackSelectionOverride(g.mediaTrackGroup, i))
                }
            },
        )
        val text = of(C.TRACK_TYPE_TEXT).filter { (g, i) -> g.isTrackSupported(i) }
        row(
            "💬 " + context.getString(R.string.qz_tv_opt_subtitles),
            listOf(Choice(context.getString(R.string.qz_tv_none), text.none { (g, i) -> g.isTrackSelected(i) }) { engine.chooseText(null) }) +
                text.mapIndexed { n, (g, i) ->
                    val f = g.getTrackFormat(i)
                    Choice(language(f.language) ?: f.label ?: "${n + 1}", g.isTrackSelected(i)) {
                        engine.chooseText(TrackSelectionOverride(g.mediaTrackGroup, i))
                    }
                },
        )
        val video = of(C.TRACK_TYPE_VIDEO).filter { (g, i) -> g.getTrackFormat(i).height > 0 }.sortedByDescending { (g, i) -> g.getTrackFormat(i).height }
        if (video.size > 1) {
            row(
                "🎚 " + context.getString(R.string.qz_tv_opt_quality),
                listOf(Choice(auto, false) { engine.chooseVideo(null) }) + video.map { (g, i) ->
                    val f = g.getTrackFormat(i)
                    val rate = if (f.bitrate > 0) " · %.1f Mb".format(f.bitrate / 1e6) else ""
                    Choice("${f.height}p$rate", false) { engine.chooseVideo(TrackSelectionOverride(g.mediaTrackGroup, i)) }
                },
            )
        }
        val shapes = listOf(
            R.string.qz_tv_fit to AspectRatioFrameLayout.RESIZE_MODE_FIT,
            R.string.qz_tv_zoom to AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
            R.string.qz_tv_stretch to AspectRatioFrameLayout.RESIZE_MODE_FILL,
        )
        row(
            "⛶ " + context.getString(R.string.qz_tv_opt_picture),
            shapes.map { (name, mode) -> Choice(context.getString(name), playerView.resizeMode == mode) { playerView.resizeMode = mode } },
        )
        row("🔗 " + context.getString(R.string.qz_tv_opt_link), (0 until st.links).map { i -> Choice("${i + 1}", i == st.link) { engine.chooseLink(i) } })
        if (!st.live) {
            row(
                "⏩ " + context.getString(R.string.qz_tv_opt_speed),
                listOf(0.75f, 1f, 1.25f, 1.5f, 2f).map { v -> Choice("$v×".replace(".0×", "×"), engine.speed == v) { engine.speed = v } },
            )
        }
        box.addView(
            pillBtn(context.getString(R.string.qy_close), accent = false) { dlg?.dismiss() }.apply { gravity = Gravity.CENTER },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(16) },
        )
        dlg = AlertDialog.Builder(context).setView(ScrollView(context).apply { addView(box) }).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dlg.show()
    }

    private fun language(code: String?): String? = code?.takeIf { it.isNotBlank() && !it.equals("und", true) }?.let {
        java.util.Locale.forLanguageTag(it).displayLanguage.replaceFirstChar { c -> c.uppercase() }.ifBlank { it.uppercase() }
    }

    private fun channels(n: Int): String = when {
        n <= 0 -> ""
        n == 1 -> "mono"
        n == 2 -> "2.0"
        n == 6 -> "5.1"
        n == 8 -> "7.1"
        else -> "${n}ch"
    }

    private fun codecName(mime: String?): String = when {
        mime == null -> ""
        "eac3" in mime -> "Dolby Digital+"
        "ac3" in mime -> "Dolby Digital"
        "ac4" in mime -> "Dolby AC-4"
        "true-hd" in mime -> "TrueHD"
        "dts" in mime -> "DTS"
        "mp4a" in mime -> "AAC"
        "mpeg-L2" in mime -> "MP2"
        "mpeg" in mime -> "MP3"
        "opus" in mime -> "Opus"
        else -> mime.substringAfter('/').uppercase()
    }

    /**
     * Antena 3, laSexta, Telecinco and Cuatro only broadcast live through their official websites, so
     * (as in v0.1.6) the official player page is opened inside the TV panel.
     */
    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    private fun showWebPlayer(pageUrl: String) {
        val wv = webPlayer ?: android.webkit.WebView(context).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            webViewClient = object : android.webkit.WebViewClient() {
                private var startedMs = 0L
                override fun onPageStarted(view: android.webkit.WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    startedMs = android.os.SystemClock.elapsedRealtime()
                }

                // #143: Antena 3, Cuatro, Telecinco and laSexta open on the broadcaster's web; when the phone's
                // gateway refused the web engine they stayed black. Retry once through the car's own connection.
                override fun onReceivedError(
                    view: android.webkit.WebView?,
                    request: android.webkit.WebResourceRequest?,
                    error: android.webkit.WebResourceError?,
                ) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame != true) return
                    val elapsed = android.os.SystemClock.elapsedRealtime() - startedMs
                    com.andrerinas.openheadunit.utils.AppLog.w(
                        "[QU-Tv] web channel ${request.url?.host} failed: ${error?.errorCode} ${error?.description} after $elapsed ms",
                    )
                    if (com.headqlink.unit.bridgehost.PhoneInternetRoute.onWebPageFailed(error?.errorCode ?: 0, elapsed)) {
                        val url = request.url?.toString()
                        view?.postDelayed({ if (url != null) view.loadUrl(url) }, 700L)
                    }
                }
            }
            webChromeClient = object : android.webkit.WebChromeClient() {
                // The broadcasters' players use protected media (Widevine) for the live stream.
                override fun onPermissionRequest(request: android.webkit.PermissionRequest?) {
                    val res = request?.resources ?: return
                    if (android.webkit.PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID in res) {
                        request.grant(arrayOf(android.webkit.PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID))
                    } else {
                        request.deny()
                    }
                }
            }
            webPlayer = this
            // Below the title overlay, above the (stopped) video surface.
            playerCard.addView(this, 1, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            placeWebPlayer()
        }
        wv.visibility = View.VISIBLE
        wv.onResume()
        // Si otra pestaña dejó congeladas las WebView (pauseTimers es global), la web del canal se quedaba en negro.
        com.headqlink.unit.extended.WebViewTimers.set("tv", true, wv)
        wv.loadUrl(pageUrl)
        com.andrerinas.openheadunit.utils.AppLog.i("[QU-Tv] official web channel opened: ${android.net.Uri.parse(pageUrl).host}")
    }

    /** A web page has its own buttons at the top (cookies, menu): it starts under our bar, which stays in sight. */
    private fun placeWebPlayer() {
        val lp = webPlayer?.layoutParams as? FrameLayout.LayoutParams ?: return
        if (lp.topMargin == topOverlayBar.height) return
        lp.topMargin = topOverlayBar.height
        webPlayer?.layoutParams = lp
    }

    private fun hideWebPlayer() {
        val wv = webPlayer ?: return
        runCatching {
            wv.loadUrl("about:blank")
            wv.onPause()
            com.headqlink.unit.extended.WebViewTimers.set("tv", false, wv)
        }
        wv.visibility = View.GONE
    }

    private fun destroyWebPlayer() {
        val wv = webPlayer ?: return
        webPlayer = null
        runCatching {
            com.headqlink.unit.extended.WebViewTimers.set("tv", false, wv)
            wv.loadUrl("about:blank")
            playerCard.removeView(wv)
            wv.destroy()
        }
    }

    private fun releasePlayer() {
        PanelMediaFocus.set("tv", false)
        destroyWebPlayer()
        engine.release()
        hasUnsupportedAudioOnly = false
        gaveUpText = null
        paintState()
    }

    // ------------------------------------------------------------------ lists

    private fun linksGroup(): String = context.getString(R.string.qz_tv_links)

    /**
     * What was typed (or sent from the phone) as a «list» may be a single channel, a film or a YouTube page. It is kept
     * among the loose links and opened, and the list in use stays the one there was.
     */
    private fun adoptLink(url: String) {
        val web = TvLinks.webPage(url)
        val ch = TvChannel(
            name = TvLinks.displayName(url),
            category = linksGroup(),
            logo = "",
            urls = listOf(if (web != null) WEB_PREFIX + web else url),
            film = web == null && TvLinks.isFilm(url),
        )
        store.addLink(ch)
        settings.customIptvUrl = store.previousList.takeIf { it != url } ?: TDTCHANNELS_TV_JSON
        mainHandler.post {
            if (!destroyed) startChannel(ch)
        }
    }

    private fun loadChannelsAsync(force: Boolean = false) {
        settings.customIptvUrl.trim().let { if (TvLinks.webPage(it) != null || TvLinks.isDirectStream(it)) adoptLink(it) }
        val customUrl = settings.customIptvUrl.trim()
        val isDefaultTdt = !usingOwnList()
        val defaultCountry = if (java.util.Locale.getDefault().language.equals("es", ignoreCase = true)) "Spain" else null
        val local = customUrl.startsWith(IptvListPickerActivity.LOCAL_PREFIX)
        val cacheKey = if (isDefaultTdt) "$TDTCHANNELS_TV_JSON#$defaultCountry" else customUrl
        val request = ++listRequest
        val acc = if (isDefaultTdt || local) null else XtreamApi.parse(customUrl)
        if (acc != account) {
            account = acc
            catalogueCategories.clear()
            leaveCatalogue()
        }
        statusTv.text = context.getString(R.string.qu_plus_loading)

        fun present(result: M3uParseResult, ageMs: Long) {
            if (destroyed || request != listRequest) return
            allChannels = result.channels
            val kind = if (result.viaApi) "Xtream" else if (result.isJson) "JSON" else "M3U"
            val srcTag = when {
                isDefaultTdt && defaultCountry != null -> "TDTChannels ES"
                isDefaultTdt -> "TDTChannels"
                // Name the user's own file, so it is obvious their list is the one in use.
                local -> "📄 ${customUrl.removePrefix(IptvListPickerActivity.LOCAL_PREFIX)} ($kind)"
                else -> "🌐 ${TvLinks.displayName(customUrl)} ($kind)"
            }
            val capNote = if (result.truncated) context.getString(R.string.qy_tv_cap, MAX_M3U_CHANNELS.toString()) else ""
            val age = if (ageMs > 3_600_000L) " · ${ageMs / 3_600_000L} h" else ""
            statusTv.text = context.getString(R.string.qy_tv_count, result.channels.size.toString(), srcTag, capNote) + age + "  ↻"
            refreshList()
        }

        ioExecutor.execute {
            // The list of last time opens at once; the provider may take a minute to give it again, or be down.
            val cached = if (local) null else store.loadCache(cacheKey)
            if (cached != null) {
                val old = M3uParseResult(cached.channels, truncated = false, viaApi = cached.viaApi, isJson = isDefaultTdt, epgUrls = cached.epgUrls)
                mainHandler.post { present(old, cached.ageMs) }
                if (!force && cached.ageMs in 0 until LIST_FRESH_MS) {
                    loadGuide(cached.epgUrls, request)
                    return@execute
                }
            }
            val loaded: M3uParseResult = try {
                when {
                    isDefaultTdt -> {
                        val raw = com.headqlink.unit.bridgehost.UnitHttpBridge.get(TDTCHANNELS_TV_JSON, timeoutMs = 15_000)
                        val parsedList = if (raw != null) parseTdtChannelsJson(raw, countryFilter = defaultCountry) else emptyList()
                        // TDTChannels is the Spanish TDT list: the official live pages of Antena 3, Cuatro, Telecinco and laSexta always go after La 2.
                        val list = if (parsedList.isNotEmpty()) withOfficialWebChannels(parsedList) else parsedList
                        M3uParseResult(list, truncated = false, isJson = true, errorMsg = if (list.isEmpty()) context.getString(R.string.qy_tv_dl_failed) else null)
                    }
                    local -> {
                        val f = IptvListPickerActivity.localFile(context)
                        if (f.isFile) loadCustomChannelsStreaming(customUrl, localFile = f)
                        else M3uParseResult(emptyList(), truncated = false, errorMsg = context.getString(R.string.qy_tv_file_gone))
                    }
                    TvLinks.scheme(customUrl).let { it == "http" || it == "https" } -> loadCustomChannelsStreaming(customUrl)
                    else -> M3uParseResult(emptyList(), truncated = false, errorMsg = context.getString(R.string.qy_tv_bad_url))
                }
            } catch (e: Throwable) {
                AppLog.w("[QU-Tv] channel list: ${e::class.java.simpleName}")
                M3uParseResult(emptyList(), truncated = false)
            }
            if (loaded.channels.isNotEmpty() && !local) store.saveCache(cacheKey, loaded.channels, loaded.epgUrls, loaded.viaApi)
            mainHandler.post {
                if (destroyed || request != listRequest) return@post
                if (loaded.isStream && !local) {
                    // The address was a channel, not a list of them.
                    adoptLink(customUrl)
                    loadChannelsAsync()
                    return@post
                }
                if (loaded.channels.isNotEmpty()) {
                    if (!isDefaultTdt) {
                        store.previousList = customUrl
                        if (!local) store.addList(customUrl, TvLinks.displayName(customUrl))
                    }
                    present(loaded, 0L)
                    AppLog.i(
                        "[QU-Tv] channel list loaded: ${loaded.channels.size} channels · " +
                            (if (isDefaultTdt) "default TDTChannels" else if (local) "user file" else "user URL") +
                            (if (loaded.viaApi) " · Xtream API" else "") + (if (loaded.truncated) " · truncated" else ""),
                    )
                } else if (!isDefaultTdt && customUrl.isNotBlank()) {
                    val reason = loaded.errorMsg ?: context.getString(R.string.qy_tv_no_valid)
                    statusTv.text = context.getString(R.string.qy_tv_list_error, reason, allChannels.size.toString()) + "  ↻"
                    Toast.makeText(context, context.getString(R.string.qy_tv_load_failed, reason), Toast.LENGTH_LONG).show()
                    AppLog.w("[QU-Tv] user channel list failed: $reason")
                } else {
                    statusTv.text = context.getString(R.string.qy_tv_ready, allChannels.size.toString()) + "  ↻"
                }
            }
            loadGuide(loaded.epgUrls.ifEmpty { cached?.epgUrls.orEmpty() }, request)
        }
    }

    /** The guide the list announces; without one, the Spanish DTT's, whose channels are matched by name. */
    private fun loadGuide(urls: List<String>, request: Int) {
        val guide = urls.take(2).firstNotNullOfOrNull { u -> runCatching { PlusEpgEngine.loadOwn(context, u) }.getOrNull() }
            ?: runCatching { PlusEpgEngine.load(context) }.getOrNull()
            ?: return
        mainHandler.post {
            if (destroyed || request != listRequest) return@post
            epgGuide = guide
            paintState()
            adapter.notifyDataSetChanged()
        }
    }

    private fun loadCustomChannelsStreaming(url: String, localFile: java.io.File? = null): M3uParseResult {
        // An Xtream account answers its API before (and more often than) its M3U: many block get.php with a 403.
        val xtream = if (localFile == null) XtreamApi.parse(url) else null
        var apiWhy: XtreamApi.Failure? = null
        if (xtream != null) {
            try {
                val (channels, cut) = XtreamApi.loadLive(xtream, MAX_M3U_CHANNELS)
                if (channels.isNotEmpty()) return M3uParseResult(channels = channels, truncated = cut, viaApi = true)
            } catch (e: XtreamApi.Failure) {
                apiWhy = e
                AppLog.w("[QU-Tv] Xtream API failed: ${e.reason}; trying the M3U list")
            } catch (e: Throwable) {
                AppLog.w("[QU-Tv] Xtream API failed: ${e::class.java.simpleName}")
            }
        }

        val reader = TvPlaylist.Reader(if (localFile == null) url else null, MAX_M3U_CHANNELS)
        // JSON and XSPF are read whole; M3U and PLS line by line.
        var whole: StringBuilder? = null
        var first = true
        var cut = false
        val onLine: (String) -> Boolean = onLine@{ raw ->
            if (first) {
                val start = raw.trimStart('\uFEFF').trim()
                if (start.isEmpty()) return@onLine true
                first = false
                if (start.startsWith("{") || start.startsWith("[{") || start == "[" || start.startsWith("<")) whole = StringBuilder()
            }
            val doc = whole ?: return@onLine reader.line(raw)
            if (doc.length + raw.length > MAX_M3U_BYTES) {
                cut = true
                return@onLine false
            }
            doc.append(raw).append('\n')
            true
        }
        val ok = if (localFile != null) {
            runCatching {
                val bytes = localFile.readBytes()
                // Old lists come in Windows-1252: read as UTF-8 their accents would be lost.
                val text = runCatching {
                    Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString()
                }.getOrElse { String(bytes, charset("windows-1252")) }
                for (l in text.lineSequence()) if (!onLine(l)) break
            }.isSuccess
        } else {
            com.headqlink.unit.bridgehost.UnitHttpBridge.streamLines(
                urlStr = url,
                // Some providers only answer to players they know: the list is asked for as VLC.
                headers = mapOf("User-Agent" to XtreamApi.PLAYER_UA),
                timeoutMs = XtreamApi.CONNECT_TIMEOUT_MS,
                maxBytes = MAX_M3U_BYTES,
                // IPTV panels (get.php?...type=m3u_plus) build the list on request and often take 20-40 s to answer.
                readTimeoutMs = 60_000,
                onLine = onLine,
            )
        }
        if (!ok) {
            val listWhy = if (localFile == null) com.headqlink.unit.bridgehost.UnitHttpBridge.lastStreamError else null
            return M3uParseResult(
                channels = emptyList(),
                truncated = false,
                errorMsg = when {
                    localFile != null -> context.getString(R.string.qy_tv_read_failed)
                    // The server answered about the account itself (Expired, Banned, auth 0): that is the real reason.
                    apiWhy?.account == true -> context.getString(R.string.qy_tv_account_refused, apiWhy?.reason)
                    else -> context.getString(R.string.qy_tv_url_failed) +
                        listOfNotNull(listWhy, apiWhy?.let { "API: ${it.reason}" }).joinToString(" · ").let { if (it.isEmpty()) "" else " ($it)" }
                },
            )
        }
        whole?.toString()?.let { text ->
            val xspf = TvPlaylist.isXspf(text)
            val parsed = if (xspf) TvPlaylist.parseXspf(text, MAX_M3U_CHANNELS) else parseJsonPlaylist(text)
            return M3uParseResult(
                channels = parsed.take(MAX_M3U_CHANNELS),
                truncated = cut || parsed.size > MAX_M3U_CHANNELS,
                isJson = !xspf,
                errorMsg = if (parsed.isEmpty()) context.getString(R.string.qy_tv_json_empty) else null,
            )
        }
        val channels = reader.channels()
        return M3uParseResult(
            channels = channels,
            truncated = reader.truncated,
            errorMsg = when {
                channels.isNotEmpty() -> null
                apiWhy?.account == true -> context.getString(R.string.qy_tv_account_refused, apiWhy?.reason)
                else -> context.getString(R.string.qy_tv_m3u_empty)
            },
            isStream = reader.isStream,
            epgUrls = reader.epgUrls.toList(),
        )
    }

    // ------------------------------------------------------------------ films and series

    private fun leaveCatalogue() {
        section = Section.LIVE
        openSeries = null
        episodes = emptyList()
        catalogueItems = emptyList()
        catalogueCategory = null
        catalogueRequest++
    }

    private fun selectSection(target: Section) {
        if (section == target && openSeries == null) return
        leaveCatalogue()
        section = target
        searchQuery = ""
        refreshList()
        if (target == Section.LIVE) return
        val known = catalogueCategories[target]
        if (known != null) {
            known.firstOrNull()?.let { selectCatalogueCategory(it) }
            return
        }
        askCatalogue({ XtreamApi.loadCategories(it, target == Section.SERIES) }) { list ->
            catalogueCategories[target] = list
            refreshList()
            val first = list.firstOrNull()
            if (first != null) selectCatalogueCategory(first) else statusTv.text = context.getString(R.string.qz_tv_nothing)
        }
    }

    private fun selectCatalogueCategory(cat: XtreamApi.Category) {
        val series = section == Section.SERIES
        openSeries = null
        catalogueCategory = cat
        catalogueItems = emptyList()
        refreshList()
        askCatalogue({ XtreamApi.loadCatalogue(it, series, cat, MAX_M3U_CHANNELS) }) { list ->
            catalogueItems = list
            statusTv.text = "${cat.name} · ${list.size}"
            applyFilter()
        }
    }

    private fun openSeries(series: TvChannel) {
        openSeries = series
        episodes = emptyList()
        searchQuery = ""
        refreshList()
        askCatalogue({ XtreamApi.loadEpisodes(it, series) }) { list ->
            episodes = list
            statusTv.text = if (list.isEmpty()) context.getString(R.string.qz_tv_nothing) else "${series.name} · ${list.size}"
            applyFilter()
        }
    }

    private fun closeSeries() {
        openSeries = null
        episodes = emptyList()
        catalogueRequest++
        statusTv.text = catalogueCategory?.let { "${it.name} · ${catalogueItems.size}" }.orEmpty()
        refreshList()
    }

    /** One request to the provider; only the answer to the last one counts. */
    private fun <T> askCatalogue(ask: (XtreamApi.Account) -> T, show: (T) -> Unit) {
        val acc = account ?: return
        val request = ++catalogueRequest
        statusTv.text = context.getString(R.string.qu_plus_loading)
        ioExecutor.execute {
            val answer = runCatching { ask(acc) }
            mainHandler.post {
                if (destroyed || request != catalogueRequest) return@post
                answer.onSuccess(show).onFailure {
                    val why = (it as? XtreamApi.Failure)?.reason ?: it::class.java.simpleName
                    statusTv.text = "⚠️ " + context.getString(R.string.qy_tv_load_failed, why)
                }
            }
        }
    }

    // ------------------------------------------------------------------ what is shown

    private fun refreshList() {
        val special = activeCategory in setOf(CAT_ALL, CAT_FAVOURITES, CAT_RECENT, CAT_LINKS)
        if (!special && allChannels.none { it.category == activeCategory }) activeCategory = CAT_ALL
        if (activeCategory == CAT_LINKS && store.links().isEmpty()) activeCategory = CAT_ALL
        if (activeCategory == CAT_FAVOURITES && store.favourites().isEmpty()) activeCategory = CAT_ALL
        rebuildCategoryPills()
        applyFilter()
    }

    private fun rebuildCategoryPills() {
        fun LinearLayout.pill(label: String, on: Boolean, onClick: () -> Unit) = addView(
            pillBtn(label, accent = on, onClick = onClick),
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = u(8) },
        )
        sectionRow.removeAllViews()
        sectionRow.visibility = if (account == null) View.GONE else View.VISIBLE
        if (account != null) {
            sectionRow.pill("📡 " + context.getString(R.string.qz_tv_section_live), section == Section.LIVE) { selectSection(Section.LIVE) }
            sectionRow.pill("🎬 " + context.getString(R.string.qz_tv_section_films), section == Section.FILMS) { selectSection(Section.FILMS) }
            sectionRow.pill("🎞 " + context.getString(R.string.qz_tv_section_series), section == Section.SERIES) { selectSection(Section.SERIES) }
        }

        categoryRow.removeAllViews()
        // 🔍 first: with a big list, searching by name is how a channel is found (#203).
        categoryRow.pill(if (searchQuery.isBlank()) "🔍" else "🔍 $searchQuery  ✕", searchQuery.isNotBlank()) {
            if (searchQuery.isNotBlank()) {
                searchQuery = ""
                refreshList()
            } else {
                showChannelSearchDialog(context) { q ->
                    searchQuery = q.trim()
                    if (section == Section.LIVE) activeCategory = CAT_ALL
                    refreshList()
                }
            }
        }
        if (section != Section.LIVE) {
            openSeries?.let { s -> categoryRow.pill("← ${s.name}", true) { closeSeries() } }
            for (cat in catalogueCategories[section].orEmpty().take(MAX_CATEGORY_PILLS)) {
                categoryRow.pill(cat.name, openSeries == null && cat == catalogueCategory) { selectCatalogueCategory(cat) }
            }
            return
        }
        fun live(cat: String, label: String) = categoryRow.pill(label, cat == activeCategory) {
            activeCategory = cat
            refreshList()
        }
        if (store.favourites().isNotEmpty()) live(CAT_FAVOURITES, "★ " + context.getString(R.string.qz_tv_favourites))
        if (store.recent().isNotEmpty()) live(CAT_RECENT, "↺ " + context.getString(R.string.qz_tv_recent))
        if (store.links().isNotEmpty()) live(CAT_LINKS, "🔗 " + linksGroup())
        live(CAT_ALL, context.getString(R.string.qu_plus_all))
        val cats = LinkedHashSet<String>()
        for (ch in allChannels) if (ch.category.isNotBlank()) cats.add(ch.category)
        // Every group gets its pill (the row scrolls); before #203 only the first 8 were reachable.
        val folders = TvFolders.ordered(cats.toList(), TvFolders.starred(context))
        for (cat in folders.take(MAX_CATEGORY_PILLS)) live(cat, cat)
        if (cats.size >= TvFolders.MIN_FOLDERS) {
            categoryRow.addView(pillBtn("📁 " + context.getString(R.string.qz_tv_folders) + " (${cats.size})", accent = false) {
                val counts = allChannels.groupingBy { it.category }.eachCount()
                TvFolders.show(context, cats.toList(), counts, activeCategory, onStars = { rebuildCategoryPills() }) { picked ->
                    activeCategory = picked
                    searchQuery = ""
                    refreshList()
                }
            }, 1, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = u(8) })
        }
    }

    private fun applyFilter() {
        val base = when {
            openSeries != null -> episodes
            section != Section.LIVE -> catalogueItems
            activeCategory == CAT_ALL -> allChannels
            activeCategory == CAT_FAVOURITES -> store.favouritesIn(allChannels)
            activeCategory == CAT_RECENT -> store.recentIn(allChannels)
            activeCategory == CAT_LINKS -> store.links()
            else -> allChannels.filter { it.category == activeCategory }
        }
        shownChannels = filterByName(base, searchQuery)
        adapter.notifyDataSetChanged()
    }

    private fun showCustomListDialog() {
        showCustomListUrlDialog(context, settings) { loadChannelsAsync(force = true) }
    }

    private inner class ChannelVH(val root: LinearLayout) : RecyclerView.ViewHolder(root) {
        val logo: ImageView = root.findViewWithTag("logo")
        val name: TextView = root.findViewWithTag("name")
        val cat: TextView = root.findViewWithTag("cat")
        val mark: TextView = root.findViewWithTag("mark")
    }

    private inner class ChannelAdapter : RecyclerView.Adapter<ChannelVH>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChannelVH {
            val card = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(u(12), u(8), u(4), u(8))
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(u(4), u(4), u(4), u(4)) }
            }
            val logo = ImageView(context).apply {
                tag = "logo"
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(u(4), u(4), u(4), u(4))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(u(10).toFloat())
                    setColor(if (PanelFormat.isNight) 0xFF1A2433.toInt() else 0xFFE5ECF4.toInt())
                }
            }
            card.addView(logo, LayoutParams(u(42), u(42)).apply { marginEnd = u(10) })
            val col = LinearLayout(context).apply { orientation = VERTICAL }
            val name = TextView(context).apply {
                tag = "name"
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 15.5f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val cat = TextView(context).apply {
                tag = "cat"
                setTextColor(PanelFormat.FAINT)
                setScaledTextSize(sf, 12.5f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            col.addView(name)
            col.addView(cat)
            card.addView(col, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            card.addView(TextView(context).apply {
                tag = "mark"
                gravity = Gravity.CENTER
                setScaledTextSize(sf, 21f)
                isClickable = true
            }, LayoutParams(u(42), u(46)))
            return ChannelVH(card)
        }

        override fun getItemCount(): Int = shownChannels.size

        override fun onBindViewHolder(holder: ChannelVH, position: Int) {
            val ch = shownChannels[position]
            val selected = isActive(ch)
            holder.root.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(14).toFloat())
                setColor(if (selected) com.headqlink.unit.extended.PanelTheme.activeRowBg() else PanelFormat.SURFACE)
                setStroke(u(if (selected) 2 else 1).coerceAtLeast(1), if (selected) PanelFormat.ACCENT else PanelFormat.OUTLINE)
            }
            holder.name.text = ch.name
            // A film's title is long and there is no programme to tell: it gets the room.
            holder.name.maxLines = if (ch.film) 2 else 1
            val now = System.currentTimeMillis()
            val liveProg = if (ch.film) null else programmes(ch)?.firstOrNull { now >= it.startMs && now < it.stopMs }?.title
            holder.cat.text = if (!liveProg.isNullOrBlank()) "▶ $liveProg" else ch.category
            holder.cat.visibility = if (ch.film && section != Section.LIVE) View.GONE else View.VISIBLE
            holder.cat.setTextColor(if (!liveProg.isNullOrBlank()) PanelFormat.ACCENT else PanelFormat.FAINT)
            val isLink = section == Section.LIVE && activeCategory == CAT_LINKS
            val series = ch.urls.firstOrNull()?.startsWith(XtreamApi.SERIES_PREFIX) == true
            val fav = store.isFavourite(ch)
            holder.mark.text = if (isLink) "✕" else if (fav) "★" else "☆"
            holder.mark.setTextColor(if (fav && !isLink) PanelFormat.AMBER else PanelFormat.FAINT)
            holder.mark.visibility = if (series) View.GONE else View.VISIBLE
            holder.mark.setOnClickListener {
                if (isLink) {
                    store.removeLink(ch)
                    refreshList()
                } else {
                    toggleFavourite(ch)
                }
            }
            holder.logo.layoutParams = holder.logo.layoutParams.apply { height = u(if (ch.film) 60 else 42) }
            val loader = Glide.with(holder.logo)
            val fallback = android.graphics.drawable.InsetDrawable(InterfaceStyle.icon(if (ch.film) "play" else "tv", PanelFormat.DIM), u(10))
            if (ch.logo.startsWith("http")) {
                loader.load(ch.logo).placeholder(fallback).error(fallback).fitCenter().into(holder.logo)
            } else {
                loader.clear(holder.logo)
                holder.logo.setImageDrawable(fallback)
            }
            holder.root.setOnClickListener { startChannel(ch) }
        }
    }

    private fun pillBtn(label: String, accent: Boolean, onClick: () -> Unit): TextView = TextView(context).apply {
        text = InterfaceStyle.label(label)
        setTextColor(if (accent) PanelFormat.TAB_ACTIVE_TEXT else PanelFormat.TEXT)
        if (PanelLook.interfaceStyle && label == "🔍") {
            InterfaceStyle.symbol(this, "search", u(18), currentTextColor, context.getString(R.string.qy_tv_search_title))
        }
        setScaledTextSize(sf, 14.5f)
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        setPadding(u(14), u(8), u(14), u(8))
        isClickable = true
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = PanelLook.corner(u(18).toFloat())
            if (accent) setColor(PanelFormat.TAB_ACTIVE_BG)
            else {
                setColor(PanelFormat.SURFACE_HI)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
            }
        }
        setOnClickListener { onClick() }
    }

    private fun u(v: Int): Int = (v * sf).roundToInt()

    data class M3uParseResult(
        val channels: List<TvChannel>,
        val truncated: Boolean,
        val isJson: Boolean = false,
        val errorMsg: String? = null,
        /** The provider's list was blocked and the channels came from its Xtream API. */
        val viaApi: Boolean = false,
        /** What was asked for turned out to be a channel by itself. */
        val isStream: Boolean = false,
        val epgUrls: List<String> = emptyList(),
    )

    companion object {
        private const val OVERLAY_AUTO_HIDE_MS = 5000L
        private const val SKIP_MS = 10_000L
        private const val SEEK_STEPS = 1_000
        /** A list younger than this is not asked for again on its own; the ↻ of its line does it. */
        private const val LIST_FRESH_MS = 12 * 3_600_000L

        private const val CAT_ALL = "ALL"
        private const val CAT_FAVOURITES = "\u0001fav"
        private const val CAT_RECENT = "\u0001recent"
        private const val CAT_LINKS = "\u0001links"
        const val TDTCHANNELS_TV_JSON = "https://www.tdtchannels.com/lists/tv.json"
        // #203: world IPTV lists carry well over 3000 channels; the list view is a RecyclerView, so 20000 is cheap.
        const val MAX_M3U_CHANNELS = 20000
        const val MAX_M3U_BYTES = 32L * 1024L * 1024L
        const val MAX_CATEGORY_PILLS = 400

        private fun fold(s: String): String =
            java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}+"), "")
                .lowercase(java.util.Locale.ROOT)

        /** Channels whose name holds every word of [query], ignoring case and accents. Blank query: all. */
        fun filterByName(channels: List<TvChannel>, query: String): List<TvChannel> {
            val words = fold(query).split(' ').filter { it.isNotBlank() }
            if (words.isEmpty()) return channels
            return channels.filter { ch -> val n = fold(ch.name); words.all { n.contains(it) } }
        }

        /** Small search box for the channel list (#203). */
        fun showChannelSearchDialog(context: Context, onSearch: (String) -> Unit) {
            val sf = PanelScale.factor(context)
            fun px(v: Int): Int = (v * sf).roundToInt()
            val box = LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(px(22), px(20), px(22), px(18))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(px(20).toFloat())
                    setColor(PanelFormat.SURFACE)
                    setStroke(px(1).coerceAtLeast(1), PanelFormat.OUTLINE)
                }
            }
            box.addView(TextView(context).apply {
                text = context.getString(R.string.qy_tv_search_title)
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 19f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            })
            var dlgRef: AlertDialog? = null
            val input = EditText(context).apply {
                hint = context.getString(R.string.qy_tv_search_hint)
                setTextColor(PanelFormat.TEXT)
                setHintTextColor(PanelFormat.FAINT)
                setScaledTextSize(sf, 16f)
                setSingleLine(true)
                inputType = InputType.TYPE_CLASS_TEXT
                imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
                setPadding(px(14), px(12), px(14), px(12))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(px(12).toFloat())
                    setColor(PanelFormat.BG)
                    setStroke(px(1).coerceAtLeast(1), PanelFormat.ACCENT)
                }
                setOnEditorActionListener { v, _, _ ->
                    dlgRef?.dismiss()
                    onSearch(v.text.toString())
                    true
                }
            }
            box.addView(input, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = px(12); bottomMargin = px(12) })
            fun btn(label: String, primary: Boolean, onClick: () -> Unit) = TextView(context).apply {
                text = InterfaceStyle.label(label)
                gravity = Gravity.CENTER
                setTextColor(if (primary) PanelFormat.TAB_ACTIVE_TEXT else PanelFormat.TEXT)
                setScaledTextSize(sf, 15f)
                setPadding(px(14), px(11), px(14), px(11))
                isClickable = true
                isFocusable = true
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(px(12).toFloat())
                    if (primary) setColor(PanelFormat.TAB_ACTIVE_BG) else {
                        setColor(PanelFormat.SURFACE_HI)
                        setStroke(px(1).coerceAtLeast(1), PanelFormat.OUTLINE)
                    }
                }
                setOnClickListener { onClick() }
            }
            val row = LinearLayout(context).apply { orientation = HORIZONTAL }
            row.addView(btn(context.getString(android.R.string.cancel), false) { dlgRef?.dismiss() },
                LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = px(8) })
            row.addView(btn("🔍", true) { dlgRef?.dismiss(); onSearch(input.text.toString()) },
                LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            box.addView(row)
            val dlg = AlertDialog.Builder(context).setView(box).create()
            dlgRef = dlg
            dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
            dlg.window?.clearFlags(
                android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM,
            )
            dlg.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            dlg.setOnShowListener {
                input.requestFocus()
                (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
                    ?.showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }
            dlg.show()
        }

        private val NON_PLAYABLE_FORMATS = setOf(
            "web", "html", "webpage", "youtube", "twitch", "iframe", "embed", "dailymotion",
        )

        /** Diálogo tematizado Day/Night para configurar la URL M3U/M3U8 o JSON de TV/IPTV. */
        fun showCustomListUrlDialog(
            context: Context,
            settings: Settings,
            onSaved: () -> Unit,
        ) {
            val sf = PanelScale.factor(context)
            fun px(v: Int): Int = (v * sf).roundToInt()
            val store = TvStore(context)
            var dlgRef: AlertDialog? = null

            val box = LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(px(22), px(20), px(22), px(18))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(px(20).toFloat())
                    setColor(PanelFormat.SURFACE)
                    setStroke(px(1).coerceAtLeast(1), PanelFormat.OUTLINE)
                }
            }
            box.addView(
                TextView(context).apply {
                    text = context.getString(R.string.qz_tv_lists)
                    setTextColor(PanelFormat.TEXT)
                    setScaledTextSize(sf, 19f)
                    typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                },
            )
            box.addView(
                TextView(context).apply {
                    text = context.getString(R.string.qz_tv_url_help)
                    setTextColor(PanelFormat.MUTED)
                    setScaledTextSize(sf, 13.5f)
                },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = px(6)
                },
            )
            val lists = LinearLayout(context).apply { orientation = VERTICAL }
            fun fillLists() {
                lists.removeAllViews()
                val current = settings.customIptvUrl.trim()
                val rows = listOf(TvStore.SavedList("TDTChannels", TDTCHANNELS_TV_JSON)) + store.lists()
                for (l in rows) {
                    val fixed = l.url == TDTCHANNELS_TV_JSON
                    val on = l.url == current || (fixed && current.isBlank())
                    val row = LinearLayout(context).apply {
                        orientation = HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    row.addView(TextView(context).apply {
                        text = (if (on) "●  " else "○  ") + l.name
                        setTextColor(if (on) PanelFormat.ACCENT else PanelFormat.TEXT)
                        setScaledTextSize(sf, 16f)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(px(6), px(11), px(6), px(11))
                        setOnClickListener {
                            settings.customIptvUrl = l.url
                            dlgRef?.dismiss()
                            onSaved()
                        }
                    }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                    if (!fixed) row.addView(TextView(context).apply {
                        text = "✕"
                        gravity = Gravity.CENTER
                        setTextColor(PanelFormat.FAINT)
                        setScaledTextSize(sf, 18f)
                        setOnClickListener {
                            store.removeList(l.url)
                            fillLists()
                        }
                    }, LayoutParams(px(48), px(44)))
                    lists.addView(row)
                }
            }
            fillLists()
            box.addView(lists, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = px(8) })
            val input = EditText(context).apply {
                hint = "https://…"
                val cur = settings.customIptvUrl
                // Empty to add another: the lists already there are above.
                setText(if (cur.startsWith(IptvListPickerActivity.LOCAL_PREFIX) || store.lists().any { it.url == cur } || cur.equals(TDTCHANNELS_TV_JSON, true)) "" else cur)
                setTextColor(PanelFormat.TEXT)
                setHintTextColor(PanelFormat.FAINT)
                setScaledTextSize(sf, 16f)
                setSingleLine(true)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                setPadding(px(14), px(12), px(14), px(12))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(px(12).toFloat())
                    setColor(PanelFormat.BG)
                    setStroke(px(1).coerceAtLeast(1), PanelFormat.ACCENT)
                }
            }
            box.addView(
                input,
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = px(14)
                    bottomMargin = px(10)
                },
            )
            val curSetting = settings.customIptvUrl
            if (curSetting.startsWith(IptvListPickerActivity.LOCAL_PREFIX)) {
                box.addView(
                    TextView(context).apply {
                        text = context.getString(R.string.qy_tv_using_file) + curSetting.removePrefix(IptvListPickerActivity.LOCAL_PREFIX)
                        setTextColor(PanelFormat.ACCENT)
                        setScaledTextSize(sf, 13.5f)
                    },
                    LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = px(10) },
                )
            }

            fun dialogBtn(label: String, primary: Boolean, onClick: () -> Unit): TextView =
                TextView(context).apply {
                    text = InterfaceStyle.label(label)
                    gravity = Gravity.CENTER
                    setTextColor(if (primary) PanelFormat.TAB_ACTIVE_TEXT else PanelFormat.TEXT)
                    setScaledTextSize(sf, 15f)
                    typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                    setPadding(px(14), px(11), px(14), px(11))
                    isClickable = true
                    isFocusable = true
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = PanelLook.corner(px(12).toFloat())
                        if (primary) {
                            setColor(PanelFormat.TAB_ACTIVE_BG)
                        } else {
                            setColor(PanelFormat.SURFACE_HI)
                            setStroke(px(1).coerceAtLeast(1), PanelFormat.OUTLINE)
                        }
                    }
                    setOnClickListener { onClick() }
                }

            val btnRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            btnRow.addView(
                dialogBtn(context.getString(android.R.string.cancel), primary = false) {
                    dlgRef?.dismiss()
                },
                LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = px(8) },
            )
            btnRow.addView(
                dialogBtn(context.getString(R.string.qz_tv_open), primary = true) {
                    val typed = input.text.toString().trim()
                    dlgRef?.dismiss()
                    // Nobody types «https://» on a car's keyboard.
                    if (typed.isNotEmpty()) {
                        settings.customIptvUrl = if (typed.contains("://")) typed else "http://$typed"
                        onSaved()
                    }
                },
                LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f),
            )
            // Typing a long URL on the car keyboard is the hard part: a list on the USB stick
            // (.json / .m3u / .m3u8) can be picked instead.
            box.addView(
                dialogBtn(context.getString(R.string.qy_tv_open_usb), primary = false) {
                    IptvListPickerActivity.onListPicked = IptvListPickerActivity.onListPicked ?: { onSaved() }
                    dlgRef?.dismiss()
                    IptvListPickerActivity.open(context)
                },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = px(10) },
            )
            box.addView(btnRow)

            val dlg = AlertDialog.Builder(context).setView(ScrollView(context).apply { addView(box) }).create()
            dlgRef = dlg
            dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
            // Some car builds never raise the keyboard for a dialog's text field: ask for it.
            dlg.window?.clearFlags(
                android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM,
            )
            dlg.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED)
            dlg.setOnShowListener {
                // With lists to choose from, the keyboard waits until the box is touched: it would cover them.
                if (store.lists().isEmpty()) {
                    input.requestFocus()
                    (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
                        ?.showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                }
            }
            dlg.show()
        }

        /** Channel URL opened in the panel's web view instead of the video player. */
        const val WEB_PREFIX = "web:"

        /**
         * The big private channels are not in TDTChannels (or have no stream there): they only
         * broadcast live on their official sites, which v0.1.6 opened inside the TV panel.
         */
        val OFFICIAL_WEB_CHANNELS: List<TvChannel> = listOf(
            TvChannel("Antena 3", "Generalistas", "https://www.antena3.com/favicon.ico", listOf(WEB_PREFIX + "https://www.atresplayer.com/directos/antena3/")),
            TvChannel("Cuatro", "Generalistas", "https://www.cuatro.com/favicon.ico", listOf(WEB_PREFIX + "https://www.mitele.es/directo/cuatro/")),
            TvChannel("Telecinco", "Generalistas", "https://www.telecinco.es/favicon.ico", listOf(WEB_PREFIX + "https://www.mitele.es/directo/telecinco/")),
            TvChannel("laSexta", "Generalistas", "https://www.lasexta.com/favicon.ico", listOf(WEB_PREFIX + "https://www.atresplayer.com/directos/lasexta/")),
        )

        /** Puts the official web channels right after La 2 (TDT order), without duplicating any the list already plays. */
        fun withOfficialWebChannels(list: List<TvChannel>): List<TvChannel> {
            fun key(n: String) = n.lowercase().replace(" ", "").removeSuffix("hd")
            val have = list.map { key(it.name) }.toSet()
            val extra = OFFICIAL_WEB_CHANNELS.filter { key(it.name) !in have }
            if (extra.isEmpty()) return list
            val at = list.indexOfFirst { key(it.name) == "la2" }.let { if (it < 0) 0 else it + 1 }
            return list.take(at) + extra + list.drop(at)
        }

        val FALLBACK_TDT_CHANNELS: List<TvChannel> = listOf(
            TvChannel("La 1 HD", "Generalistas", "", listOf("https://rtvelivestream.akamaized.net/rtvesec/la1/la1_main_dvr.m3u8")),
            TvChannel("La 2 HD", "Generalistas", "", listOf("https://rtvelivestream.akamaized.net/rtvesec/la2/la2_main_dvr.m3u8")),
        ) + OFFICIAL_WEB_CHANNELS + listOf(
            TvChannel("Canal 24h", "Informativos", "", listOf("https://rtvelivestream.akamaized.net/rtvesec/24h/24h_main_dvr.m3u8")),
            TvChannel("Teledeporte", "Deportes", "", listOf("https://rtvelivestream.akamaized.net/rtvesec/tdp/tdp_main_dvr.m3u8")),
            TvChannel("Clan TV", "Infantiles", "", listOf("https://rtvelivestream.akamaized.net/rtvesec/clan/clan_main_dvr.m3u8")),
            TvChannel("Euronews ES", "Informativos", "", listOf("https://euronews-euronews-spanish-1-eu.rakuten.wurl.tv/playlist.m3u8")),
        )

        private fun firstNonBlank(obj: JSONObject, vararg keys: String): String {
            for (k in keys) {
                val v = obj.optString(k, "").trim()
                if (v.isNotEmpty() && !v.equals("null", ignoreCase = true)) return v
            }
            return ""
        }

        private fun isPlayableStreamUrl(url: String, fmt: String = ""): Boolean {
            val u = url.trim()
            if (!TvLinks.isPlayable(u)) return false
            val cleanFmt = fmt.trim().lowercase()
            if (cleanFmt in NON_PLAYABLE_FORMATS) return false
            return true
        }

        private fun extractChannelUrls(obj: JSONObject): List<String> {
            val urls = LinkedHashSet<String>()
            for (key in arrayOf("url", "stream", "stream_url", "streamUrl", "link", "m3u8", "hls", "src", "source")) {
                val u = obj.optString(key, "").trim()
                if (isPlayableStreamUrl(u)) urls.add(u)
            }
            for (arrKey in arrayOf("options", "urls", "streams")) {
                val arr = obj.optJSONArray(arrKey) ?: continue
                for (i in 0 until arr.length()) {
                    val item = arr.opt(i) ?: continue
                    when (item) {
                        is String -> if (isPlayableStreamUrl(item)) urls.add(item.trim())
                        is JSONObject -> {
                            val fmt = firstNonBlank(item, "format", "type")
                            val u = firstNonBlank(item, "url", "stream", "stream_url", "streamUrl", "link", "src", "source")
                            if (isPlayableStreamUrl(u, fmt)) urls.add(u)
                        }
                    }
                }
            }
            return urls.toList()
        }

        private fun parseChannelObject(ch: JSONObject, defaultCategory: String): TvChannel? {
            val urls = extractChannelUrls(ch)
            if (urls.isEmpty()) return null
            val name = firstNonBlank(ch, "name", "title", "tvg-name", "tvg_name", "channelName", "channel")
                .ifEmpty { "Canal" }
            val logo = firstNonBlank(ch, "logo", "tvg-logo", "tvg_logo", "icon", "image", "img")
            val category = firstNonBlank(ch, "category", "group", "group-title", "group_title", "ambit", "genre")
                .ifEmpty { defaultCategory.ifBlank { "TV" } }
            return TvChannel(name = name, category = category, logo = logo, urls = urls)
        }

        private fun appendChannelsArray(arr: JSONArray?, defaultCategory: String, out: MutableList<TvChannel>) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseChannelObject(obj, defaultCategory)?.let { out.add(it) }
            }
        }

        private fun appendGroupsArray(groups: JSONArray?, out: MutableList<TvChannel>) {
            if (groups == null) return
            for (i in 0 until groups.length()) {
                val g = groups.optJSONObject(i) ?: continue
                val catName = firstNonBlank(g, "name", "title", "group", "category").ifBlank { "TV" }
                appendChannelsArray(
                    g.optJSONArray("channels") ?: g.optJSONArray("items") ?: g.optJSONArray("streams"),
                    catName,
                    out,
                )
            }
        }

        /**
         * Parser universal de listas TV/IPTV en formato JSON:
         * soporta esquema TDTChannels (`countries[].ambits[].channels[].options[]`), objetos con grupos
         * (`ambits` / `groups` / `categories`), arrays envueltos (`channels` / `items` / `streams` / `tv` /
         * `list` / `data` / `playlist`) y JSONArray plano en raíz `[...]`.
         */
        fun parseJsonPlaylist(raw: String, countryFilter: String? = null): List<TvChannel> {
            val cleaned = raw.trimStart('\uFEFF').trim()
            if (cleaned.isEmpty()) return emptyList()
            val parsed = runCatching { JSONTokener(cleaned).nextValue() }.getOrNull() ?: return emptyList()
            val out = ArrayList<TvChannel>()
            when (parsed) {
                is JSONArray -> appendChannelsArray(parsed, "TV", out)
                is JSONObject -> {
                    val countries = parsed.optJSONArray("countries")
                    if (countries != null) {
                        val filter = countryFilter?.trim().orEmpty()
                        if (filter.isNotEmpty()) {
                            for (ci in 0 until countries.length()) {
                                val c = countries.optJSONObject(ci) ?: continue
                                val cName = c.optString("name", "").trim()
                                val matches = cName.equals(filter, ignoreCase = true) ||
                                    (filter.equals("Spain", ignoreCase = true) && cName.equals("España", ignoreCase = true))
                                if (matches) {
                                    appendGroupsArray(c.optJSONArray("ambits"), out)
                                }
                            }
                        }
                        if (out.isEmpty()) {
                            for (ci in 0 until countries.length()) {
                                val c = countries.optJSONObject(ci) ?: continue
                                appendGroupsArray(c.optJSONArray("ambits"), out)
                            }
                        }
                    }
                    if (out.isEmpty()) {
                        for (gk in arrayOf("ambits", "groups", "categories")) {
                            val arr = parsed.optJSONArray(gk) ?: continue
                            appendGroupsArray(arr, out)
                            if (out.isNotEmpty()) break
                        }
                    }
                    if (out.isEmpty()) {
                        for (wk in arrayOf("channels", "items", "streams", "tv", "list", "data", "playlist")) {
                            val arr = parsed.optJSONArray(wk) ?: continue
                            appendChannelsArray(arr, "TV", out)
                            if (out.isNotEmpty()) break
                        }
                    }
                    if (out.isEmpty()) {
                        val keys = parsed.keys()
                        while (keys.hasNext()) {
                            val key = keys.next()
                            val arr = parsed.optJSONArray(key) ?: continue
                            appendChannelsArray(arr, key.ifBlank { "TV" }, out)
                        }
                    }
                }
            }
            return out
        }

        /** Alias compatible para el esquema TDTChannels (filtrado por defecto a España) y cualquier lista JSON soportada. */
        fun parseTdtChannelsJson(raw: String, countryFilter: String? = "Spain"): List<TvChannel> =
            parseJsonPlaylist(raw, countryFilter)

        /** Listas M3U / M3U8, PLS o XSPF ya en memoria. */
        fun parseM3uPlaylist(text: String, maxChannels: Int = MAX_M3U_CHANNELS): List<TvChannel> =
            TvPlaylist.parse(text, maxChannels)
    }
}
