package com.headqlink.unit.bridgehost

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.bridge.BridgeMessage
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Sends Qonecta's own internet traffic (web, TV, radio, map tiles, route lookups) through the
 * phone's data when the Companion offers its gateway, so the car's small data plan is spared.
 *
 * Everything in this process honours it: HttpURLConnection and ExoPlayer read the JVM proxy
 * properties, and WebView gets the same proxy through androidx.webkit. Local addresses (the
 * Companion bridge, APK transfers, Android Auto) bypass it. When the gateway stops answering the
 * proxy is cleared and the car's own connection takes over again.
 */
object PhoneInternetRoute {

    private const val PROBE_TIMEOUT_MS = 900
    private const val HEALTH_EVERY_MS = 20_000L
    /** JVM syntax (http.nonProxyHosts). */
    private const val BYPASS = "localhost|127.*|10.*|192.168.*|172.16.*|172.17.*|172.18.*|172.19.*|172.2*|172.30.*|172.31.*|*.local"

    /** Chromium syntax for WebView. */
    private val WEBVIEW_BYPASS = listOf("localhost", "127.0.0.1", "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "*.local")

    @Volatile var endpoint: String? = null
        private set

    val isActive: Boolean get() = endpoint != null

    @Volatile private var generation = 0

    /** #143: the web engine was refused by this gateway, so web pages use the car's own connection until the next one. */
    @Volatile private var webViewBypassed = false

    /**
     * #143: a page failed at once through the phone's gateway (an older Companion refused the web engine, which leaves
     * from another car address). Web pages go back to the car's own connection; the rest keeps using the phone.
     * True when the caller should reload the page.
     */
    fun onWebPageFailed(errorCode: Int, elapsedMs: Long): Boolean {
        if (!isActive || webViewBypassed) return false
        if (!webViewGatewayRefusal(errorCode, elapsedMs)) return false
        webViewBypassed = true
        setWebViewProxy(null)
        AppLog.w("[QU-PhoneNet] the phone's gateway refused the web engine (error $errorCode in $elapsedMs ms): web pages use the car's connection")
        return true
    }

    /** Connection reset / empty response / proxy failure within 3 s: the gateway shut the door, not a slow site. */
    internal fun webViewGatewayRefusal(errorCode: Int, elapsedMs: Long): Boolean =
        elapsedMs in 0..3_000 && errorCode in setOf(
            android.webkit.WebViewClient.ERROR_UNKNOWN,
            android.webkit.WebViewClient.ERROR_CONNECT,
            android.webkit.WebViewClient.ERROR_PROXY_AUTHENTICATION,
            android.webkit.WebViewClient.ERROR_IO,
        )

    /** Called for every offer from the Companion (an empty host list withdraws it). */
    fun onOffer(context: Context, offer: BridgeMessage.InternetGateway) {
        val app = context.applicationContext
        val gen = ++generation
        Thread({
            if (!Settings(app).preferPhoneInternet || offer.hosts.isEmpty() || offer.port <= 0) {
                clear(app, "offer withdrawn or disabled")
                return@Thread
            }
            val host = offer.hosts.firstOrNull { reachable(it, offer.port) }
            if (host == null) {
                AppLog.i("[QU-PhoneNet] phone gateway ${offer.hosts} :${offer.port} not reachable from the car; car data stays in use")
                clear(app, "unreachable")
                return@Thread
            }
            apply(app, host, offer.port)
            healthLoop(app, host, offer.port, gen)
        }, "PhoneInternetRoute").apply { isDaemon = true }.start()
    }

    /** The user switched "Use the phone's internet": off clears at once, on waits for the next offer (≤30 s). */
    fun onSettingChanged(context: Context) {
        if (!Settings(context).preferPhoneInternet) {
            generation++
            clear(context.applicationContext, "turned off in settings")
        }
    }

    fun onBridgeClosed(context: Context) {
        generation++
        clear(context.applicationContext, "bridge closed")
    }

    private fun healthLoop(app: Context, host: String, port: Int, gen: Int) {
        var misses = 0
        while (gen == generation) {
            runCatching { Thread.sleep(HEALTH_EVERY_MS) }
            if (gen != generation) return
            if (reachable(host, port)) {
                misses = 0
            } else if (++misses >= 2) {
                clear(app, "gateway stopped answering")
                return
            }
        }
    }

    private fun reachable(host: String, port: Int): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress(host, port), PROBE_TIMEOUT_MS) }
        true
    }.getOrDefault(false)

    @Synchronized
    private fun apply(app: Context, host: String, port: Int) {
        val ep = "$host:$port"
        if (endpoint == ep) return
        for (scheme in listOf("http", "https")) {
            System.setProperty("$scheme.proxyHost", host)
            System.setProperty("$scheme.proxyPort", port.toString())
        }
        System.setProperty("http.nonProxyHosts", BYPASS)
        endpoint = ep
        webViewBypassed = false
        setWebViewProxy(ep)
        AppLog.i("[QU-PhoneNet] using the phone's internet through $ep (car data spared)")
    }

    @Synchronized
    private fun clear(app: Context, why: String) {
        if (endpoint == null) return
        for (key in listOf("http.proxyHost", "http.proxyPort", "https.proxyHost", "https.proxyPort", "http.nonProxyHosts")) {
            System.clearProperty(key)
        }
        endpoint = null
        setWebViewProxy(null)
        AppLog.i("[QU-PhoneNet] back to the car's own connection ($why)")
    }

    private fun setWebViewProxy(ep: String?) {
        Handler(Looper.getMainLooper()).post {
            runCatching {
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return@runCatching
                val ctl = ProxyController.getInstance()
                if (ep == null) {
                    ctl.clearProxyOverride({ it.run() }, {})
                } else {
                    val cfg = ProxyConfig.Builder()
                        .addProxyRule(ep)
                        .bypassSimpleHostnames()
                        .apply { WEBVIEW_BYPASS.forEach { addBypassRule(it) } }
                        .build()
                    ctl.setProxyOverride(cfg, { it.run() }, {})
                }
            }.onFailure { AppLog.w("[QU-PhoneNet] WebView proxy not applied: ${it.message}") }
        }
    }
}
