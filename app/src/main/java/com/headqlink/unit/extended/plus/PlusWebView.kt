package com.headqlink.unit.extended.plus

import com.headqlink.unit.extended.InterfaceStyle

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.bridgehost.PhoneInternetRoute
import com.headqlink.unit.extended.PanelFormat
import com.headqlink.unit.extended.PanelScale
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt
import com.headqlink.unit.extended.PanelLook

/**
 * Navegador Web Inteligente + Portal de accesos rápidos de **Qonecta Unit+**:
 * - Portada con tarjetas 2.5K (YouTube, Prime Video, Disney+, Twitch, Spotify Web,
 *   ABRP, Electromaps, Chargemap, Wikipedia, Google y Foro LPMFF).
 * - Bloqueador ligero de anuncios/rastreadores con contador en vivo, botón Modo Escritorio y Pantalla Completa.
 * - Seguridad LeapOS: el WebView solo vive en primer plano, pausa al ocultarse y se destruye limpiamente.
 */
class PlusWebView(
    context: Context,
    private val settings: Settings,
    private val onFullscreenChanged: (Boolean) -> Unit = {},
) : LinearLayout(context) {

    private data class QuickTile(val title: String, val subtitle: String, val url: String, val c1: Int, val c2: Int)

    private val sf = PanelScale.factor(context)
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val blockedCount = AtomicInteger(0)

    /** When the current main-frame load started (elapsedRealtime), 0 if none is pending: for the report. */
    private var pageStartMs = 0L

    private val toolbar: LinearLayout
    private val urlInput: EditText
    private val adBlockPill: TextView
    private lateinit var desktopBtn: TextView
    private lateinit var textZoomBtn: TextView
    private lateinit var ytQualityBtn: TextView
    private val exitFullscreenPill: TextView
    private val progressBar: ProgressBar
    private val contentHost: FrameLayout
    private val homeGridScroll: ScrollView
    private lateinit var homeGrid: GridLayout
    private var webView: WebView? = null

    /** Firefox's engine instead of the car's WebView (the «-firefox» APK only). Null in the normal APK. */
    private val altFactory = AltWebEngine.factory()
    private var alt: AltWebEngine? = null
    private var useAlt = false
    private var engineBtn: TextView? = null

    private var showingHome = true

    /** A page is on screen (not the portal): the panel keeps this view through a change of theme (#189). */
    val hasOpenPage: Boolean get() = !showingHome && !destroyed

    /** The page was closed and the portal is back: the panel may now rebuild this view (#189). */
    var onReturnedHome: (() -> Unit)? = null
    private var desktopMode = prefs.getBoolean(KEY_DESKTOP, false)
    private var ytQuality = prefs.getInt(KEY_YT_QUALITY, 0)
    private var textZoom = WebTextZoom.valid(prefs.getInt(KEY_TEXT_ZOOM, 100))
    private var pageFullscreen = false
    private var customVideoView: View? = null
    private var customVideoCallback: WebChromeClient.CustomViewCallback? = null
    private var compactMode = false
    private var destroyed = false

    /** #109: the car's GPS for the pages of the WebView (Firefox reads it by itself). */
    private var geo: WebGeoBridge? = null
    private var geoAtDocStart = false

    /** #109: the page that was open when this screen was closed (the driver went to the car's navigator). */
    private var resumePage: String? = com.headqlink.unit.extended.ExtendedLayoutMemory.webPage

    private val quickTiles = listOf(
        QuickTile("YouTube", context.getString(R.string.qy_web_yt), "https://m.youtube.com", 0xFFFF2D55.toInt(), 0xFFB91C1C.toInt()),
        QuickTile("Prime Video", "Amazon Prime", "https://www.primevideo.com", 0xFF00A8E1.toInt(), 0xFF1E3A8A.toInt()),
        QuickTile("Disney+", context.getString(R.string.qy_web_disney), "https://www.disneyplus.com", 0xFF2563EB.toInt(), 0xFF1E1B4B.toInt()),
        QuickTile("Twitch", context.getString(R.string.qy_web_twitch), "https://m.twitch.tv", 0xFF9146FF.toInt(), 0xFF4C1D95.toInt()),
        QuickTile("Spotify Web", context.getString(R.string.qy_web_spotify), "https://open.spotify.com", 0xFF1DB954.toInt(), 0xFF065F46.toInt()),
        QuickTile("ABRP", context.getString(R.string.qy_web_ev_planner), "https://abetterrouteplanner.com", 0xFF00E5C7.toInt(), 0xFF0F766E.toInt()),
        QuickTile("Electromaps", context.getString(R.string.qy_web_ev_chargers), "https://www.electromaps.com/mapa", 0xFF10B981.toInt(), 0xFF064E3B.toInt()),
        QuickTile("Chargemap", context.getString(R.string.qy_web_eu_map), "https://chargemap.com/map", 0xFF38BDF8.toInt(), 0xFF0369A1.toInt()),
        QuickTile("Google", context.getString(R.string.qy_web_search), "https://www.google.com", 0xFF4285F4.toInt(), 0xFF1D4ED8.toInt()),
        QuickTile("Wikipedia", context.getString(R.string.qy_web_wiki), "https://es.wikipedia.org", 0xFF64748B.toInt(), 0xFF1E293B.toInt()),
        QuickTile(context.getString(R.string.qy_web_forum), context.getString(R.string.qy_web_community), "https://www.lpmff.de", 0xFFF59E0B.toInt(), 0xFFB45309.toInt()),
    )

    init {
        orientation = VERTICAL
        setBackgroundColor(PanelFormat.BG)
        setPadding(u(16), u(12), u(16), u(14))
        isClickable = true

        // Barra superior del navegador
        toolbar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(10), u(8), u(10), u(8))
            background = cardBg(PanelFormat.SURFACE)
        }
        toolbar.addView(navBtn("🏠") { showHome() })
        toolbar.addView(navBtn("◀") { if (pageCanGoBack()) pageGoBack() else showHome() })
        toolbar.addView(navBtn("▶") { if (useAlt) { if (alt?.canGoForward() == true) alt?.goForward() } else if (webView?.canGoForward() == true) webView?.goForward() })
        toolbar.addView(navBtn("↻") { if (useAlt) alt?.reload() else webView?.reload() })

        urlInput = EditText(context).apply {
            hint = context.getString(R.string.qu_plus_web_hint)
            setTextColor(PanelFormat.TEXT)
            setHintTextColor(PanelFormat.FAINT)
            setScaledTextSize(sf, 15.5f)
            setSingleLine(true)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(14).toFloat())
                setColor(PanelFormat.SURFACE_HI)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
            }
            setPadding(u(14), u(8), u(14), u(8))
            imeOptions = EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                    openUrl(PlusAdBlocker.resolveInputToUrl(text.toString()))
                    // The keyboard would stay over half of the page.
                    (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
                        ?.hideSoftInputFromWindow(windowToken, 0)
                    true
                } else false
            }
        }
        toolbar.addView(urlInput, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = u(8)
            marginEnd = u(8)
        })

        adBlockPill = pillBtn("🛡 ON", accent = settings.webAdBlockEnabled) {
            settings.webAdBlockEnabled = !settings.webAdBlockEnabled
            updateAdBlockPill()
        }
        toolbar.addView(adBlockPill, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = u(6) })

        ytQualityBtn = pillBtn(ytQualityLabel(), accent = ytQuality > 0) {
            val choices = intArrayOf(0, 360, 480, 720)
            ytQuality = choices[(choices.indexOf(ytQuality).coerceAtLeast(0) + 1) % choices.size]
            prefs.edit().putInt(KEY_YT_QUALITY, ytQuality).apply()
            ytQualityBtn.text = ytQualityLabel()
            stylePill(ytQualityBtn, ytQuality > 0)
            webView?.evaluateJavascript(PlusWebScripts.youtubeQualityJs(ytQuality), null)
        }
        toolbar.addView(ytQualityBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = u(6) })

        desktopBtn = pillBtn("🖥", accent = desktopMode) {
            desktopMode = !desktopMode
            prefs.edit().putBoolean(KEY_DESKTOP, desktopMode).apply()
            applyUserAgent()
            alt?.setDesktop(desktopMode)
            if (useAlt) alt?.reload() else webView?.reload()
            stylePill(desktopBtn, desktopMode)
        }
        toolbar.addView(desktopBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = u(6) })

        // #109: bigger letters on the page (ABRP's cards); the page's own zoom only enlarges its map.
        textZoomBtn = pillBtn(WebTextZoom.label(textZoom), accent = textZoom != 100) {
            val next = WebTextZoom.next(textZoom)
            // #207: on a page it is that site's size; on the shortcuts screen, the size for every other site.
            val page = currentPageUrl()
            if (page != null) {
                rememberSite(page, textZoom = next)
            } else {
                prefs.edit().putInt(KEY_TEXT_ZOOM, next).apply()
            }
            setTextZoomNow(next)
            if (useAlt && !showingHome) alt?.reload()
        }
        toolbar.addView(textZoomBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = u(6) })

        altFactory?.let { f ->
            useAlt = prefs.getBoolean(KEY_ALT_ENGINE, false)
            if (useAlt) {
                adBlockPill.alpha = 0.35f
                ytQualityBtn.alpha = 0.35f
            }
            val b = pillBtn(f.label, accent = useAlt) { switchEngine(!useAlt) }
            engineBtn = b
            toolbar.addView(b, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = u(6) })
        }

        toolbar.addView(pillBtn("⛶", accent = false) { if (!showingHome) setPageFullscreen(true) })

        addView(toolbar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.INVISIBLE
        }
        addView(progressBar, LayoutParams(LayoutParams.MATCH_PARENT, u(3).coerceAtLeast(3)).apply {
            topMargin = u(4)
            bottomMargin = u(6)
        })

        contentHost = FrameLayout(context)
        homeGridScroll = buildHomeGrid()
        contentHost.addView(homeGridScroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(contentHost, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        // Same exit as TV / karaoke fullscreen: a pill on top of the page, always reachable.
        exitFullscreenPill = pillBtn(context.getString(R.string.qy_web_exit_full), accent = true) { exitFullscreen() }.apply {
            visibility = View.GONE
            elevation = u(8).toFloat()
        }
        contentHost.addView(
            exitFullscreenPill,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
                topMargin = u(10)
                marginEnd = u(14)
            },
        )

        updateAdBlockPill()
    }

    fun setCompactMode(compact: Boolean) {
        if (compactMode == compact) return
        compactMode = compact
        val pad = if (compact) u(10) else u(16)
        setPadding(pad, u(10), pad, u(10))
        rebuildQuickGrid(if (compact) 3 else if (resources.displayMetrics.widthPixels >= 2000) 4 else 3)
    }

    fun onShown() {
        // #109: back from the car's navigator straight to the page that was open (ABRP…), not the portal.
        resumePage?.let { url ->
            resumePage = null
            if (showingHome && !destroyed) {
                AppLog.i("PlusWeb: reopening the last page (${hostOf(url)})")
                openUrl(url)
                return
            }
        }
        if (!showingHome) {
            PanelMediaFocus.set(PLAYER, true)
            if (useAlt) {
                alt?.setActive(true)
            } else {
                webView?.onResume()
                geo?.setActive(true)
                com.headqlink.unit.extended.WebViewTimers.set("web", true, webView)
            }
        }
    }

    fun onHidden() {
        PanelMediaFocus.set(PLAYER, false)
        exitFullscreen()
        geo?.setActive(false)
        webView?.onPause()
        com.headqlink.unit.extended.WebViewTimers.set("web", false, webView)
        alt?.setActive(false)
    }

    fun handleBack(): Boolean {
        if (customVideoView != null || pageFullscreen) {
            exitFullscreen()
            return true
        }
        if (!showingHome) {
            if (pageCanGoBack()) pageGoBack() else showHome()
            return true
        }
        return false
    }

    fun destroy() {
        exitFullscreen()
        destroyed = true
        PanelMediaFocus.set(PLAYER, false)
        com.headqlink.unit.extended.WebViewTimers.set("web", false, null)
        alt?.let { e ->
            alt = null
            contentHost.removeView(e.view)
            runCatching { e.destroy() }
        }
        geo?.release()
        geo = null
        val w = webView ?: return
        webView = null
        contentHost.removeView(w)
        runCatching {
            w.stopLoading()
            w.onPause()
            w.destroy()
        }
    }

    private fun buildHomeGrid(): ScrollView {
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val wrap = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(u(4), u(6), u(4), u(12))
        }
        wrap.addView(
            TextView(context).apply {
                text = context.getString(R.string.qu_plus_web_quick_title)
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 20f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(12) },
        )

        val cols = if (resources.displayMetrics.widthPixels >= 2000) 4 else 3
        homeGrid = GridLayout(context).apply {
            columnCount = cols
        }
        rebuildQuickGrid(cols)
        continueCard = buildContinueCard()
        wrap.addView(continueCard, LayoutParams(LayoutParams.MATCH_PARENT, u(64)).apply { bottomMargin = u(10) })
        refreshContinueCard()
        wrap.addView(homeGrid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        scroll.addView(wrap)
        return scroll
    }

    private lateinit var continueCard: LinearLayout
    private lateinit var continueText: TextView

    /** «Seguir donde lo dejaste»: the last page opened, like the 0.1.6 browser. */
    private fun buildContinueCard(): LinearLayout = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(u(16), 0, u(16), 0)
        isClickable = true
        background = cardBg(PanelFormat.SURFACE_HI)
        continueText = TextView(context).apply {
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 16f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        addView(continueText, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        setOnClickListener { prefs.getString(KEY_LAST_URL, null)?.let { openUrl(it) } }
    }

    private fun refreshContinueCard() {
        if (!::continueCard.isInitialized) return
        val last = prefs.getString(KEY_LAST_URL, null)
        if (last.isNullOrBlank()) {
            continueCard.visibility = View.GONE
            return
        }
        val host = runCatching { android.net.Uri.parse(last).host?.removePrefix("www.")?.removePrefix("m.") }.getOrNull() ?: last
        continueText.text = context.getString(R.string.qy_web_resume, host)
        continueCard.visibility = View.VISIBLE
    }

    private fun rebuildQuickGrid(cols: Int) {
        homeGrid.removeAllViews()
        homeGrid.columnCount = cols
        // #149: the built-in shortcuts can be hidden and the driver adds their own; «＋» at the end.
        val hidden = WebFavorites.parseHidden(prefs.getString(KEY_FAV_HIDDEN, null))
        val custom = WebFavorites.parseCustom(prefs.getString(KEY_FAV_CUSTOM, null))
        for (tile in quickTiles) {
            if (tile.url in hidden) continue
            addTile(tile, onLongClick = { askRemove(tile.title) { hideBuiltIn(tile.url) } })
        }
        for (c in custom) {
            val tile = QuickTile(c.title, c.url.removePrefix("https://").removePrefix("http://"), c.url, 0xFF14B8A6.toInt(), 0xFF134E4A.toInt())
            addTile(tile, onLongClick = { askRemove(c.title) { removeCustom(c.url) } })
        }
        addTile(
            QuickTile(context.getString(R.string.qy_web_fav_add), context.getString(R.string.qy_web_fav_hint), "", 0xFF334155.toInt(), 0xFF0F172A.toInt()),
            onClick = { showAddFavorite(hidden.isNotEmpty()) },
            onLongClick = null,
        )
    }

    private fun addTile(tile: QuickTile, onClick: (() -> Unit)? = null, onLongClick: (() -> Unit)?) {
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(14), u(14), u(14), u(14))
            isClickable = true
            background = if (PanelLook.interfaceStyle) GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(PanelLook.blend(PanelFormat.SURFACE, tile.c1, .16f), PanelFormat.SURFACE)
            ).apply {
                cornerRadius = PanelLook.corner(u(20).toFloat())
            } else GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(tile.c1, tile.c2)).apply {
                cornerRadius = PanelLook.corner(u(18).toFloat())
                setStroke(u(1).coerceAtLeast(1), 0x44FFFFFF)
            }
            setOnClickListener { if (onClick != null) onClick() else openUrl(tile.url) }
            if (onLongClick != null) setOnLongClickListener { onLongClick(); true }
        }
        card.addView(
            TextView(context).apply {
                text = tile.title
                if (PanelLook.interfaceStyle) {
                    val mark = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(tile.c1)
                        setBounds(0, 0, u(11), u(11))
                    }
                    setCompoundDrawablesRelative(mark, null, null, null)
                    compoundDrawablePadding = u(9)
                }
                setTextColor(if (PanelLook.interfaceStyle) PanelFormat.TEXT else 0xFFFFFFFF.toInt())
                setScaledTextSize(sf, 17.5f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
        )
        card.addView(
            TextView(context).apply {
                text = tile.subtitle
                setTextColor(if (PanelLook.interfaceStyle) PanelFormat.DIM else 0xDDFFFFFF.toInt())
                setScaledTextSize(sf, 13.5f)
                maxLines = if (PanelLook.interfaceStyle) 2 else 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(4) },
        )
        val glp = GridLayout.LayoutParams().apply {
            width = 0
            height = u(96)
            columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            setMargins(u(5), u(5), u(5), u(5))
        }
        homeGrid.addView(card, glp)
    }

    private fun askRemove(title: String, remove: () -> Unit) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
            .setTitle(context.getString(R.string.qy_web_fav_remove, title))
            .setPositiveButton(android.R.string.ok) { _, _ ->
                remove()
                rebuildQuickGrid(homeGrid.columnCount)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun hideBuiltIn(url: String) {
        val h = WebFavorites.parseHidden(prefs.getString(KEY_FAV_HIDDEN, null)) + url
        prefs.edit().putString(KEY_FAV_HIDDEN, WebFavorites.hiddenToJson(h)).apply()
    }

    private fun removeCustom(url: String) {
        val list = WebFavorites.parseCustom(prefs.getString(KEY_FAV_CUSTOM, null)).filterNot { it.url == url }
        prefs.edit().putString(KEY_FAV_CUSTOM, WebFavorites.customToJson(list)).apply()
    }

    /** «＋»: name and address (the page last opened, ready to save); «Volver a los de serie» if some were hidden. */
    private fun showAddFavorite(canRestore: Boolean) {
        val text = 0xFFEAF2F7.toInt()
        val hint = 0x80EAF2F7.toInt()
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(u(22), u(10), u(22), u(4))
        }
        val nameEd = android.widget.EditText(context).apply {
            this.hint = context.getString(R.string.qy_web_fav_name)
            setSingleLine(true)
            setTextColor(text)
            setHintTextColor(hint)
        }
        val urlEd = android.widget.EditText(context).apply {
            this.hint = context.getString(R.string.qy_web_fav_url)
            setText(prefs.getString(KEY_LAST_URL, "") ?: "")
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setTextColor(text)
            setHintTextColor(hint)
        }
        box.addView(nameEd)
        box.addView(urlEd)
        val b = com.google.android.material.dialog.MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
            .setTitle(context.getString(R.string.qy_web_fav_new))
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val url = WebFavorites.normalizeUrl(urlEd.text.toString())
                if (url == null) {
                    android.widget.Toast.makeText(context, context.getString(R.string.qy_web_fav_bad), android.widget.Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val list = WebFavorites.add(
                    WebFavorites.parseCustom(prefs.getString(KEY_FAV_CUSTOM, null)),
                    WebFavorites.Custom(WebFavorites.titleFor(nameEd.text.toString(), url), url),
                )
                prefs.edit().putString(KEY_FAV_CUSTOM, WebFavorites.customToJson(list)).apply()
                rebuildQuickGrid(homeGrid.columnCount)
            }
            .setNegativeButton(android.R.string.cancel, null)
        if (canRestore) {
            b.setNeutralButton(context.getString(R.string.qy_web_fav_restore)) { _, _ ->
                prefs.edit().remove(KEY_FAV_HIDDEN).apply()
                rebuildQuickGrid(homeGrid.columnCount)
            }
        }
        b.show()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebView(): WebView {
        webView?.let { return it }
        val w = WebView(context).apply {
            setBackgroundColor(Color.parseColor("#0A0E14"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.textZoom = this@PlusWebView.textZoom
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.setGeolocationEnabled(true)
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progressBar.progress = newProgress
                    progressBar.visibility = when {
                        pageFullscreen -> View.GONE
                        newProgress in 1..99 -> View.VISIBLE
                        else -> View.INVISIBLE
                    }
                }

                // YouTube's ⛶ (and any HTML5 video's fullscreen) hands us its video view here;
                // without this the button does nothing in a WebView.
                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (view == null || destroyed) {
                        callback?.onCustomViewHidden()
                        return
                    }
                    customVideoView?.let { contentHost.removeView(it) }
                    customVideoView = view
                    customVideoCallback = callback
                    view.setBackgroundColor(Color.BLACK)
                    contentHost.addView(view, contentHost.indexOfChild(exitFullscreenPill), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    setPageFullscreen(true)
                }

                override fun onHideCustomView() {
                    removeCustomVideo(notifyPage = false)
                    setPageFullscreen(false)
                }

                // Netflix, Prime Video, Disney+… need Widevine (protected media); nothing else is granted.
                override fun onPermissionRequest(request: PermissionRequest?) {
                    val req = request ?: return
                    if (req.resources.contains(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID)) {
                        req.grant(arrayOf(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID))
                    } else {
                        req.deny()
                    }
                }

                // #109: ABRP and other maps ask for the position; without this the WebView always says no.
                override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: android.webkit.GeolocationPermissions.Callback?) {
                    val o = origin ?: return
                    askLocation(o) { ok -> callback?.invoke(o, ok, false) }
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (!url.isNullOrBlank() && url.startsWith("http")) {
                        prefs.edit().putString(KEY_LAST_URL, url).apply()
                        if (!showingHome) com.headqlink.unit.extended.ExtendedLayoutMemory.webPage = url
                    }
                    if (!geoAtDocStart) view?.evaluateJavascript(WebGeoBridge.GEO_SHIM_JS, null)
                    if (this@PlusWebView.settings.webAdBlockEnabled) view?.evaluateJavascript(PlusWebScripts.ADBLOCK_JS, null)
                    pageStartMs = android.os.SystemClock.elapsedRealtime()
                }

                // #116: pages that "sometimes don't load" left nothing in the report. Log the main
                // frame only (host, never the full address), with the time and the route it took.
                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame != true) return
                    AppLog.w(
                        "PlusWeb: page ${hostOf(request.url?.toString())} failed: " +
                            "${error?.errorCode} ${error?.description} after ${pageElapsedMs()} ms (${routeTag()})",
                    )
                    // #143: refused by the phone's gateway → retry once through the car's own connection.
                    if (PhoneInternetRoute.onWebPageFailed(error?.errorCode ?: 0, pageElapsedMs().coerceAtLeast(0L))) {
                        val url = request.url?.toString()
                        view?.postDelayed({ if (url != null) view.loadUrl(url) else view.reload() }, 700L)
                    }
                }

                override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, errorResponse: WebResourceResponse?) {
                    super.onReceivedHttpError(view, request, errorResponse)
                    if (request?.isForMainFrame != true) return
                    AppLog.w("PlusWeb: page ${hostOf(request.url?.toString())} HTTP ${errorResponse?.statusCode} (${routeTag()})")
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (pageStartMs > 0L) {
                        AppLog.i("PlusWeb: page ${hostOf(url)} finished in ${pageElapsedMs()} ms (${routeTag()})")
                        pageStartMs = 0L
                    }
                    if (!url.isNullOrBlank()) urlInput.setText(url)
                    if (!geoAtDocStart) view?.evaluateJavascript(WebGeoBridge.GEO_SHIM_JS, null)
                    if (this@PlusWebView.settings.webAdBlockEnabled) view?.evaluateJavascript(PlusWebScripts.ADBLOCK_JS, null)
                    if (isYouTube(url) && ytQuality > 0) view?.evaluateJavascript(PlusWebScripts.youtubeQualityJs(ytQuality), null)
                }

                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString() ?: return false
                    if (!StreamingUserAgent.isWebScheme(url)) {
                        // A link to an app (Prime Video's «open in the app»…): follow its web page if it offers one,
                        // otherwise stay on the current page instead of a blank one.
                        val fallback = StreamingUserAgent.appLinkFallback(url)
                        AppLog.i("PlusWeb: link to an app (${url.substringBefore(':')}) ${if (fallback != null) "-> its web page" else "ignored"}")
                        if (fallback != null) view?.loadUrl(fallback)
                        return true
                    }
                    if (!request.isForMainFrame) return false
                    val wantDesktop = StreamingUserAgent.wantsDesktop(url)
                    if (wantDesktop != siteDesktop) {
                        siteDesktop = wantDesktop
                        applyUserAgent()
                        view?.loadUrl(url)
                        return true
                    }
                    return false
                }

                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    if (this@PlusWebView.settings.webAdBlockEnabled && PlusAdBlocker.isBlockedUrl(request?.url?.toString())) {
                        val n = blockedCount.incrementAndGet()
                        post { if (!destroyed) adBlockPill.text = InterfaceStyle.label("🛡 $n") }
                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                    return super.shouldInterceptRequest(view, request)
                }
            }
        }
        webView = w
        // #109: the page's navigator.geolocation answered from the car's GPS, like Firefox does.
        runCatching {
            val bridge = WebGeoBridge(context, w) { origin, answer -> askLocation(origin, answer) }
            w.addJavascriptInterface(bridge, WebGeoBridge.JS_NAME)
            geo = bridge
            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
                androidx.webkit.WebViewCompat.addDocumentStartJavaScript(w, WebGeoBridge.GEO_SHIM_JS, setOf("*"))
                geoAtDocStart = true
            }
        }.onFailure { AppLog.w("PlusWeb: car GPS for pages not available: ${it.javaClass.simpleName}") }
        // The browser runs on the car's own WebView, which the car maker may never update: log it,
        // since an old engine is the usual reason pages feel slow here and fast in Qonecta+.
        runCatching {
            val pkg = if (android.os.Build.VERSION.SDK_INT >= 26) WebView.getCurrentWebViewPackage() else null
            com.andrerinas.openheadunit.utils.AppLog.i(
                "PlusWeb: WebView engine ${pkg?.packageName ?: "?"} ${pkg?.versionName ?: "?"} · UA ${WebSettings.getDefaultUserAgent(context)}",
            )
        }
        applyUserAgent()
        contentHost.addView(w, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return w
    }

    /** Where the page on screen really is, also after it moved on by itself (#244). */
    val pageUrl: String? get() = (if (useAlt) null else webView?.url) ?: currentPageUrl()

    fun goHome() = showHome()

    /** The page on screen (null on the shortcuts screen). */
    private fun currentPageUrl(): String? =
        if (showingHome) null else urlInput.text?.toString()?.takeIf { it.startsWith("http") }

    private fun setTextZoomNow(z: Int) {
        textZoom = z
        webView?.settings?.textZoom = z
        alt?.setTextZoom(z)
        textZoomBtn.text = WebTextZoom.label(z)
        stylePill(textZoomBtn, z != 100)
    }

    private fun rememberSite(url: String, textZoom: Int? = null, alt: Boolean? = null) {
        val map = WebSiteMemory.remember(WebSiteMemory.parse(prefs.getString(KEY_SITE_MEMORY, null)), url, textZoom, alt)
        prefs.edit().putString(KEY_SITE_MEMORY, WebSiteMemory.toJson(map)).apply()
        AppLog.i("PlusWeb: remembered for ${WebSiteMemory.siteOf(url)}: zoom=${textZoom ?: "-"} firefox=${alt ?: "-"}")
    }

    /** #207: the letter size and engine this site was last used with, or the general ones. */
    private fun applySiteChoices(url: String) {
        val (zoom, wantAlt) = WebSiteMemory.resolve(
            WebSiteMemory.parse(prefs.getString(KEY_SITE_MEMORY, null)),
            url,
            WebTextZoom.valid(prefs.getInt(KEY_TEXT_ZOOM, 100)),
            prefs.getBoolean(KEY_ALT_ENGINE, false),
        )
        if (zoom != textZoom) setTextZoomNow(zoom)
        if (altFactory != null && wantAlt != useAlt) setEngine(wantAlt)
    }

    private fun openUrl(url: String) {
        if (destroyed) return
        applySiteChoices(url)
        showingHome = false
        PanelMediaFocus.set(PLAYER, true)
        homeGridScroll.visibility = View.GONE
        if (useAlt) {
            val e = ensureAlt()
            if (e != null) {
                webView?.onPause()
                webView?.visibility = View.GONE
                e.view.visibility = View.VISIBLE
                e.setActive(true)
                urlInput.setText(url)
                e.load(url)
                return
            }
            // The engine could not start: fall back to the car's WebView for good.
            useAlt = false
            engineBtn?.let { stylePill(it, false) }
        }
        alt?.setActive(false)
        alt?.view?.visibility = View.GONE
        val w = ensureWebView()
        w.visibility = View.VISIBLE
        w.onResume()
        geo?.setActive(true)
        com.headqlink.unit.extended.WebViewTimers.set("web", true, w)
        urlInput.setText(url)
        siteDesktop = StreamingUserAgent.wantsDesktop(url)
        applyUserAgent()
        w.loadUrl(url)
    }

    private fun showHome() {
        exitFullscreen()
        // Back on the shortcuts: the general size and engine again (a site's own ones were only for it).
        if (::textZoomBtn.isInitialized) {
            val z = WebTextZoom.valid(prefs.getInt(KEY_TEXT_ZOOM, 100))
            if (z != textZoom) setTextZoomNow(z)
            val a = prefs.getBoolean(KEY_ALT_ENGINE, false)
            if (altFactory != null && a != useAlt) setEngine(a)
        }
        refreshContinueCard()
        showingHome = true
        PanelMediaFocus.set(PLAYER, false)
        resumePage = null
        com.headqlink.unit.extended.ExtendedLayoutMemory.webPage = null
        geo?.setActive(false)
        webView?.onPause()
        webView?.visibility = View.GONE
        alt?.setActive(false)
        onReturnedHome?.let { post(it) }
        alt?.view?.visibility = View.GONE
        homeGridScroll.visibility = View.VISIBLE
        progressBar.visibility = View.INVISIBLE
        urlInput.setText("")
    }

    /**
     * Page fullscreen: the toolbar goes and the page (or the video) fills the tab; in 50/50 it fills
     * its half, otherwise the side rail hides too, like TV and karaoke.
     */
    private fun setPageFullscreen(full: Boolean) {
        if (pageFullscreen == full || destroyed) return
        pageFullscreen = full
        toolbar.visibility = if (full) View.GONE else View.VISIBLE
        progressBar.visibility = if (full) View.GONE else View.INVISIBLE
        if (full) setPadding(0, 0, 0, 0) else {
            val pad = if (compactMode) u(10) else u(16)
            setPadding(pad, u(10), pad, u(10))
        }
        exitFullscreenPill.visibility = if (full) View.VISIBLE else View.GONE
        exitFullscreenPill.bringToFront()
        if (!compactMode || !full) onFullscreenChanged(full)
        requestLayout()
    }

    private fun exitFullscreen() {
        removeCustomVideo(notifyPage = true)
        alt?.exitFullscreen()
        setPageFullscreen(false)
    }

    private fun pageCanGoBack(): Boolean = if (useAlt) alt?.canGoBack() == true else webView?.canGoBack() == true

    private fun pageGoBack() {
        if (useAlt) alt?.goBack() else webView?.goBack()
    }

    private fun ensureAlt(): AltWebEngine? {
        alt?.let { return it }
        val f = altFactory ?: return null
        val e = runCatching { f.create(context, altHost) }
            .onFailure { AppLog.w("PlusWeb: ${f.label} engine failed to start: ${it.javaClass.simpleName} ${it.message}") }
            .getOrNull() ?: return null
        alt = e
        e.setDesktop(desktopMode)
        e.setTextZoom(textZoom)
        contentHost.addView(e.view, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return e
    }

    private val altHost = object : AltWebEngine.Host {
        override fun onUrl(url: String) {
            if (destroyed || !useAlt || showingHome) return
            if (url.startsWith("http")) {
                prefs.edit().putString(KEY_LAST_URL, url).apply()
                com.headqlink.unit.extended.ExtendedLayoutMemory.webPage = url
            }
            if (!urlInput.hasFocus()) urlInput.setText(url)
        }

        override fun onProgress(percent: Int) {
            if (destroyed || !useAlt) return
            progressBar.progress = percent
            progressBar.visibility = when {
                pageFullscreen || showingHome -> View.GONE
                percent in 1..99 -> View.VISIBLE
                else -> View.INVISIBLE
            }
        }

        override fun onFullscreen(full: Boolean) {
            if (destroyed || !useAlt) return
            setPageFullscreen(full)
        }

        override fun askLocation(origin: String, answer: (Boolean) -> Unit) = this@PlusWebView.askLocation(origin, answer)
    }

    /**
     * #109: a page (ABRP, maps…) wants the car's position. Asked once per site while the app runs; the app itself
     * must hold Android's location permission, which it asks for at the first start.
     */
    private fun askLocation(origin: String, answer: (Boolean) -> Unit) {
        if (destroyed) return answer(false)
        WebLocation.remembered(origin)?.let { return answer(it) }
        val appMay = context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        val site = WebLocation.siteOf(origin)
        if (!appMay) {
            AppLog.i("PlusWeb: $site asked for the location, but the app has no location permission")
            android.widget.Toast.makeText(context, context.getString(R.string.qy_web_loc_no_perm), android.widget.Toast.LENGTH_LONG).show()
            return answer(false)
        }
        var answered = false
        fun reply(ok: Boolean) {
            if (answered) return
            answered = true
            WebLocation.remember(origin, ok)
            AppLog.i("PlusWeb: location for $site -> ${if (ok) "allowed" else "refused"}")
            answer(ok)
        }
        com.google.android.material.dialog.MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
            .setTitle(context.getString(R.string.qy_web_loc_ask, site))
            .setPositiveButton(context.getString(R.string.qy_web_loc_allow)) { _, _ -> reply(true) }
            .setNegativeButton(context.getString(R.string.qy_web_loc_deny)) { _, _ -> reply(false) }
            .setOnDismissListener { reply(false) }
            .show()
    }

    /** Change engine and reopen the page that was showing with the other one. */
    private fun switchEngine(toAlt: Boolean) {
        if (altFactory == null || useAlt == toAlt) return
        exitFullscreen()
        val current = currentPageUrl()
        // #207: on a page it is that site's engine; on the shortcuts screen, the engine for every other site.
        if (current != null) {
            rememberSite(current, alt = toAlt)
        } else {
            prefs.edit().putBoolean(KEY_ALT_ENGINE, toAlt).apply()
        }
        setEngine(toAlt)
        if (current != null) openUrl(current)
    }

    private fun setEngine(toAlt: Boolean) {
        val altFactory = altFactory ?: return
        useAlt = toAlt
        engineBtn?.let { stylePill(it, toAlt) }
        // The car's blocker and YouTube quality only act on the WebView.
        adBlockPill.alpha = if (toAlt) 0.35f else 1f
        ytQualityBtn.alpha = if (toAlt) 0.35f else 1f
        AppLog.i("PlusWeb: engine -> ${if (toAlt) altFactory.label else "car WebView"}")
        if (!toAlt) {
            // Its page processes take a lot of memory: close it instead of keeping it hidden.
            alt?.let { e ->
                alt = null
                contentHost.removeView(e.view)
                runCatching { e.destroy() }
            }
        }
    }

    private fun removeCustomVideo(notifyPage: Boolean) {
        val v = customVideoView ?: return
        customVideoView = null
        contentHost.removeView(v)
        val cb = customVideoCallback
        customVideoCallback = null
        // Tells the page its video left fullscreen (only when we, not the page, ended it).
        if (notifyPage) runCatching { cb?.onCustomViewHidden() }
    }

    private fun ytQualityLabel() = "🎬 " + if (ytQuality == 0) "Auto" else "${ytQuality}p"

    private fun hostOf(url: String?): String =
        runCatching { android.net.Uri.parse(url ?: "").host }.getOrNull()?.takeIf { it.isNotBlank() } ?: "?"

    private fun pageElapsedMs(): Long =
        if (pageStartMs > 0L) android.os.SystemClock.elapsedRealtime() - pageStartMs else -1L

    /** Which internet the page used: the phone's (Companion gateway) or the car's own. */
    private fun routeTag(): String = if (PhoneInternetRoute.isActive) "via=phone-gateway" else "via=car"

    private fun isYouTube(url: String?): Boolean {
        val host = runCatching { android.net.Uri.parse(url ?: "").host?.lowercase() }.getOrNull() ?: return false
        return host == "youtu.be" || host.endsWith("youtube.com")
    }

    /** The page asks for a computer browser even with the 🖥 button off (Prime Video #144, Netflix #201). */
    private var siteDesktop = false

    private fun applyUserAgent() {
        val w = webView ?: return
        w.settings.userAgentString = if (desktopMode || siteDesktop) {
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        } else {
            WebSettings.getDefaultUserAgent(context)
        }
    }

    private fun updateAdBlockPill() {
        val on = settings.webAdBlockEnabled
        val n = blockedCount.get()
        adBlockPill.text = InterfaceStyle.label(if (on) (if (n > 0) "🛡 $n" else "🛡 ON") else "🛡 OFF")
        if (PanelLook.interfaceStyle) InterfaceStyle.leading(adBlockPill, "shield", u(16), adBlockPill.currentTextColor)
        stylePill(adBlockPill, on)
    }

    private fun navBtn(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
        if (PanelLook.interfaceStyle && label == "🏠") {
            InterfaceStyle.symbol(this, "home", u(20), PanelFormat.TEXT, context.getString(R.string.core_app_name))
            setPadding(u(9), 0, u(9), 0)
        } else text = label
        setTextColor(PanelFormat.TEXT)
        setScaledTextSize(sf, 17f)
        gravity = Gravity.CENTER
        val sz = u(38)
        layoutParams = LayoutParams(sz, sz).apply { marginEnd = u(5) }
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(PanelFormat.SURFACE_HI)
        }
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun pillBtn(label: String, accent: Boolean, onClick: () -> Unit): TextView = TextView(context).apply {
        text = InterfaceStyle.label(label)
        setScaledTextSize(sf, 14f)
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        setPadding(u(12), u(8), u(12), u(8))
        isClickable = true
        stylePill(this, accent)
        setOnClickListener { onClick() }
    }

    private fun stylePill(tv: TextView, accent: Boolean) {
        tv.setTextColor(if (accent) PanelFormat.TAB_ACTIVE_TEXT else PanelFormat.TEXT)
        if (PanelLook.interfaceStyle && tv.text.toString() == "🖥") {
            InterfaceStyle.symbol(tv, "screen", u(18), tv.currentTextColor, "🖥")
        }
        if (PanelLook.interfaceStyle && tv.compoundDrawablesRelative[0] != null) {
            tv.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(tv.currentTextColor)
        }
        tv.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = PanelLook.corner(u(16).toFloat())
            if (accent) setColor(PanelFormat.TAB_ACTIVE_BG)
            else {
                setColor(PanelFormat.SURFACE_HI)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
            }
        }
    }

    private fun cardBg(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = PanelLook.corner(u(16).toFloat())
        setColor(color)
        setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
    }

    private fun u(v: Int): Int = (v * sf).roundToInt()

    private companion object {
        const val PREFS = "qu_plus_web"
        const val PLAYER = "web"
        const val KEY_LAST_URL = "last_url"
        const val KEY_FAV_HIDDEN = "fav_hidden"
        const val KEY_FAV_CUSTOM = "fav_custom"
        const val KEY_DESKTOP = "desktop_mode"
        const val KEY_YT_QUALITY = "yt_quality"
        const val KEY_TEXT_ZOOM = "text_zoom"
        const val KEY_ALT_ENGINE = "alt_engine"
        const val KEY_SITE_MEMORY = "site_memory"
    }
}
