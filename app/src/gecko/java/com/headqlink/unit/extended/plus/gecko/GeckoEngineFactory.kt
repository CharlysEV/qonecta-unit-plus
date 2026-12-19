package com.headqlink.unit.extended.plus.gecko

import android.content.Context
import com.andrerinas.openheadunit.R
import android.text.TextUtils
import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import android.view.View
import com.andrerinas.openheadunit.utils.AppLog
import com.headqlink.unit.bridgehost.PhoneInternetRoute
import com.headqlink.unit.extended.plus.AltWebEngine
import com.headqlink.unit.extended.plus.StreamingUserAgent
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebRequestError

/**
 * LAB ONLY — Firefox's engine (GeckoView) as the browser tab's page engine, to measure in the car:
 * Google sign-in, protected video (Netflix…) and how smooth it is next to the car's 2024 WebView.
 * Found by name from [AltWebEngine.factory]; no public build carries this class or the library.
 */
class GeckoEngineFactory : AltWebEngine.Factory {
    override val label: String = "🦊"
    override fun create(context: Context, host: AltWebEngine.Host): AltWebEngine = GeckoEngine(context, host)
}

private class GeckoEngine(context: Context, private val host: AltWebEngine.Host) : AltWebEngine {
    // Firefox's own default surface (SurfaceView). The TextureView backend froze the app for 10 s on
    // YouTube in the emulator (its graphics process stopped answering a resize), 06/12/2026.
    private val geckoView = GeckoView(context).apply {
        coverUntilFirstPaint(Color.parseColor("#0A0E14"))
    }
    private val runtime = runtime(context)
    private val session = GeckoSession(
        GeckoSessionSettings.Builder()
            .usePrivateMode(false)
            // Like the WebView's onPause: a hidden tab (home page, other engine, other panel) goes silent.
            .suspendMediaWhenInactive(true)
            .build(),
    )

    private var canBack = false
    private var canForward = false
    private var fullscreen = false
    private var pageStartMs = 0L
    private var currentUrl = ""
    private var destroyed = false

    override val view: View get() = geckoView

    init {
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(s: GeckoSession, url: String?, perms: MutableList<ContentPermission>, hasUserGesture: Boolean) {
                currentUrl = url.orEmpty()
                if (!currentUrl.startsWith("data:")) host.onUrl(currentUrl)
            }

            // Netflix answers "update your browser" to Firefox for Android (and Linux): on its pages the
            // engine says it is Firefox for Windows, which Netflix supports. Any other site keeps the normal one.
            override fun onLoadRequest(s: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
                val wanted = StreamingUserAgent.forUrl(request.uri)
                if (s.settings.userAgentOverride == wanted) return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                s.settings.userAgentOverride = wanted
                if (wanted == null) return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                // The new identity only applies to the next request: load this page again with it.
                AppLog.i("PlusWeb[gecko]: ${hostOf(request.uri)} opened as Firefox for Windows")
                s.loadUri(request.uri)
                return GeckoResult.fromValue(AllowOrDeny.DENY)
            }

            override fun onCanGoBack(s: GeckoSession, canGoBack: Boolean) { canBack = canGoBack }
            override fun onCanGoForward(s: GeckoSession, canGoForward: Boolean) { canForward = canGoForward }

            // One page at a time in this tab: links that ask for a new window open here.
            override fun onNewSession(s: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                s.loadUri(uri)
                return null
            }

            override fun onLoadError(s: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String>? {
                AppLog.w(
                    "PlusWeb[gecko]: page ${hostOf(uri)} failed: category=${error.category} code=${error.code}" +
                        " after ${elapsedMs()} ms (${routeTag()})",
                )
                return GeckoResult.fromValue("data:text/html;charset=utf-8," + Uri.encode(errorPage(uri, error)))
            }
        }
        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(s: GeckoSession, url: String) {
                pageStartMs = SystemClock.elapsedRealtime()
            }

            override fun onPageStop(s: GeckoSession, success: Boolean) {
                if (pageStartMs > 0L && currentUrl.startsWith("http")) {
                    AppLog.i("PlusWeb[gecko]: page ${hostOf(currentUrl)} ${if (success) "finished" else "stopped"} in ${elapsedMs()} ms (${routeTag()})")
                }
                pageStartMs = 0L
                host.onProgress(100)
            }

            override fun onProgressChange(s: GeckoSession, progress: Int) = host.onProgress(progress)
        }
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onFullScreen(s: GeckoSession, fullScreen: Boolean) {
                fullscreen = fullScreen
                host.onFullscreen(fullScreen)
            }

            override fun onCrash(s: GeckoSession) = recover("crashed")
            override fun onKill(s: GeckoSession) = recover("was killed by Android")
        }
        session.permissionDelegate = object : GeckoSession.PermissionDelegate {
            // Gecko checks the app holds Android's location permission before a page may ask (#109).
            override fun onAndroidPermissionsRequest(s: GeckoSession, permissions: Array<out String>?, callback: GeckoSession.PermissionDelegate.Callback) {
                val ctx = view.context
                val granted = permissions.orEmpty().all {
                    ctx.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED
                }
                if (granted) callback.grant() else callback.reject()
            }

            // Like the WebView side: protected video (Netflix, Prime, Disney+…), autoplay, and the location
            // when the driver says yes (#109: ABRP); nothing else.
            override fun onContentPermissionRequest(s: GeckoSession, perm: ContentPermission): GeckoResult<Int>? {
                if (perm.permission == GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION) {
                    val result = GeckoResult<Int>()
                    host.askLocation(perm.uri) { ok ->
                        result.complete(if (ok) ContentPermission.VALUE_ALLOW else ContentPermission.VALUE_DENY)
                    }
                    return result
                }
                val allow = perm.permission == GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS ||
                    perm.permission == GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE ||
                    perm.permission == GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE
                if (perm.permission == GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS) {
                    AppLog.i("PlusWeb[gecko]: protected video asked by ${hostOf(perm.uri)} -> allowed")
                }
                return GeckoResult.fromValue(if (allow) ContentPermission.VALUE_ALLOW else ContentPermission.VALUE_DENY)
            }
        }
        session.open(runtime)
        geckoView.setSession(session)
    }

    override fun load(url: String) {
        if (destroyed) return
        if (!session.isOpen) session.open(runtime)
        session.loadUri(url)
    }

    override fun reload() { if (!destroyed) session.reload() }
    override fun canGoBack(): Boolean = canBack
    override fun goBack() { if (!destroyed) session.goBack() }
    override fun canGoForward(): Boolean = canForward
    override fun goForward() { if (!destroyed) session.goForward() }

    override fun setDesktop(desktop: Boolean) {
        session.settings.userAgentMode =
            if (desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
        session.settings.viewportMode =
            if (desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
    }

    override fun setTextZoom(percent: Int) {
        if (destroyed) return
        runtime.settings.automaticFontSizeAdjustment = false
        runtime.settings.fontSizeFactor = percent / 100f
    }

    override fun setActive(active: Boolean) {
        if (destroyed || !session.isOpen) return
        session.setActive(active)
        session.setFocused(active)
    }

    override fun exitFullscreen() {
        if (!destroyed && fullscreen) session.exitFullScreen()
    }

    override fun destroy() {
        if (destroyed) return
        destroyed = true
        runCatching { geckoView.releaseSession() }
        runCatching { session.close() }
    }

    /** The page process died (memory, a bug): open the session again and return to the page. */
    private fun recover(what: String) {
        AppLog.w("PlusWeb[gecko]: the page process $what at ${hostOf(currentUrl)}")
        if (destroyed) return
        val back = currentUrl.takeIf { it.startsWith("http") }
        runCatching {
            if (!session.isOpen) session.open(runtime)
            if (back != null) session.loadUri(back)
        }
    }

    private fun elapsedMs(): Long = if (pageStartMs > 0L) SystemClock.elapsedRealtime() - pageStartMs else 0L

    private fun routeTag(): String = if (PhoneInternetRoute.isActive) "via=phone-gateway" else "via=car"

    /** Host only, never the full address: the report must not carry what was browsed. */
    /**
     * The page shown when a site does not load: in the app's language (it was always Spanish, #204),
     * with the likely reason and a link to try again. Network errors (category 3: no answer in time,
     * no connection, refused…) are almost always the car's mobile data, not Qonecta.
     */
    private fun errorPage(uri: String?, error: WebRequestError): String {
        val ctx = geckoView.context
        val host = TextUtils.htmlEncode(hostOf(uri))
        val reason = ctx.getString(
            if (error.category == WebRequestError.ERROR_CATEGORY_NETWORK) R.string.qy_web_err_network
            else R.string.qy_web_err_other,
        )
        val retry = uri?.takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let {
            "<p><a href='${TextUtils.htmlEncode(it)}' style='display:inline-block;margin-top:16px;padding:14px 28px;" +
                "border-radius:28px;background:#00E5C7;color:#0A0E14;text-decoration:none;font-weight:bold'>" +
                "${TextUtils.htmlEncode(ctx.getString(R.string.qy_web_err_retry))}</a></p>"
        }.orEmpty()
        return "<html><body style='background:#0A0E14;color:#DDE3EA;font:28px sans-serif;padding:48px'>" +
            "<p>${ctx.getString(R.string.qy_web_err_title, "<b>$host</b>")}</p>" +
            "<p style='color:#B8C2CC'>${TextUtils.htmlEncode(reason)}</p>" + retry +
            "<p style='color:#8894A3;font-size:20px;margin-top:32px'>Firefox · error ${error.category}/${error.code}</p>" +
            "</body></html>"
    }

    private fun hostOf(url: String?): String =
        runCatching { Uri.parse(url.orEmpty()).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: "?"

    companion object {
        @Volatile private var shared: GeckoRuntime? = null

        /** One Firefox runtime per app process; it cannot be created twice. */
        fun runtime(context: Context): GeckoRuntime = shared ?: synchronized(this) {
            shared ?: GeckoRuntime.create(
                context.applicationContext,
                GeckoRuntimeSettings.Builder()
                    .aboutConfigEnabled(false)
                    .consoleOutput(false)
                    .remoteDebuggingEnabled(false)
                    .contentBlocking(
                        ContentBlocking.Settings.Builder()
                            .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.STRICT)
                            .build(),
                    )
                    .build(),
            ).also {
                shared = it
                AppLog.i("PlusWeb[gecko]: Firefox engine ${org.mozilla.geckoview.BuildConfig.MOZ_APP_VERSION} started")
            }
        }
    }
}
