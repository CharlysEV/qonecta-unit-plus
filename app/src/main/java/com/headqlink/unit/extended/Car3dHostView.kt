package com.headqlink.unit.extended

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.bridgehost.CompanionBridgeHost
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Contenedor del Leapmotor C10 en 3D interactivo portado de Qonecta+ (`assets/car3d.html` +
 * `assets/c10.glb` + `assets/three/three.min.js`) sobre un respaldo vectorial nativo
 * ([CarTopSilhouetteView]) que también dibuja las presiones TPMS.
 *
 * Garantías de estabilidad en LeapOS:
 * - Sirve los recursos locales desde un origen virtual `https://qonecta-3d.local/` vía
 *   `shouldInterceptRequest` para evitar bloqueos CORS de `file://` al cargar `c10.glb`.
 * - Se monta bajo demanda solo cuando la pestaña «Estado» está visible ([resume3d]).
 * - Mientras WebGL carga (o si WebView/WebGL falla), permanece visible [CarTopSilhouetteView].
 * - Nunca bloquea el montaje por el stub `tx 45 screenOn=false` del AutoSDK EU del C10.
 */
class Car3dHostView(
    context: Context,
    private val settings: Settings,
) : FrameLayout(context) {

    private val fallbackView = CarTopSilhouetteView(context)
    private var webView: WebView? = null
    private var ready3d = false
    private var failed3d = false
    private var destroyed = false
    private var paused = true
    private var lastSentJson = ""

    private var accentGlow = false
    private var charging = false

    init {
        addView(fallbackView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun updateState(isMoving: Boolean, isCharging: Boolean) {
        accentGlow = isMoving
        charging = isCharging
        fallbackView.accentGlow = isMoving
        fallbackView.charging = isCharging
        val cloud = CompanionBridgeHost.cloudEnrich.value?.takeIf { it.isFresh() }
        fallbackView.setTyres(cloud?.tyresBar, cloud?.tyresWarn, cloud?.tyresTempC)
        pushStateTo3d()
    }

    fun resume3d() {
        if (destroyed) return
        paused = false
        if (webView == null && !failed3d) {
            mountWebView()
        }
        webView?.let { w ->
            runCatching { w.onResume() }
            if (ready3d) {
                pushStateTo3d(force = false)
            }
        }
    }

    fun pause3d() {
        paused = true
        webView?.let { w ->
            runCatching { w.onPause() }
        }
    }

    fun destroy3d() {
        if (destroyed) return
        destroyed = true
        paused = true
        ready3d = false
        val w = webView
        webView = null
        if (w != null) {
            removeView(w)
            runCatching {
                w.stopLoading()
                w.removeJavascriptInterface("HQL")
                w.loadUrl("about:blank")
                w.onPause()
                w.destroy()
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private fun mountWebView() {
        if (Build.FINGERPRINT == "robolectric") {
            failed3d = true
            return
        }
        try {
            val w = WebView(context).apply {
                setBackgroundColor(Color.TRANSPARENT)
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                alpha = 0f
                this.settings.apply {
                    javaScriptEnabled = true
                    allowFileAccess = true
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = true
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = true
                    domStorageEnabled = true
                }
                addJavascriptInterface(Bridge3d(), "HQL")
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                        val uri = request?.url ?: return null
                        if (uri.host != ASSET_HOST) return null
                        val assetPath = uri.path?.trimStart('/').orEmpty()
                        if (assetPath.isEmpty()) return null
                        return serveAsset(assetPath)
                    }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(cm: ConsoleMessage): Boolean {
                        if (cm.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                            AppLog.w("[QU-3D] ${cm.message()}")
                        }
                        return true
                    }
                }
            }
            addView(w, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            webView = w
            val hasTyresNow = CompanionBridgeHost.cloudEnrich.value?.takeIf { it.isFresh() }?.hasTyres == true
            val url = if (hasTyresNow) "https://$ASSET_HOST/car3d.html" else "https://$ASSET_HOST/car3d.html?notyres=1"
            w.loadUrl(url)
        } catch (t: Throwable) {
            AppLog.w("[QU-3D] WebView unavailable (${t.javaClass.simpleName}): using 2D C10 silhouette")
            failed3d = true
            webView = null
        }
    }

    private fun serveAsset(path: String): WebResourceResponse? {
        if (path.contains("..")) return null
        return runCatching {
            val stream = context.assets.open(path)
            val (mime, encoding) = when {
                path.endsWith(".html") -> "text/html" to "utf-8"
                path.endsWith(".js") -> "application/javascript" to "utf-8"
                path.endsWith(".css") -> "text/css" to "utf-8"
                path.endsWith(".glb") -> "model/gltf-binary" to null
                else -> "application/octet-stream" to null
            }
            WebResourceResponse(
                mime,
                encoding,
                200,
                "OK",
                mapOf(
                    "Access-Control-Allow-Origin" to "*",
                    "Cache-Control" to "no-cache",
                ),
                stream,
            )
        }.onFailure {
            AppLog.w("[QU-3D] asset missing: $path (${it.message})")
        }.getOrNull()
    }

    private fun pushStateTo3d(force: Boolean = false) {
        val w = webView ?: return
        if (!ready3d || destroyed) return
        try {
            val cloud = CompanionBridgeHost.cloudEnrich.value?.takeIf { it.isFresh() }
            val loc = Locale.getDefault()
            val payload = JSONObject().apply {
                put("doors", JSONArray().apply {
                    for (i in 0 until 4) put(cloud?.doors?.getOrNull(i) ?: false)
                })
                put("boot", cloud?.boot ?: false)
                // The labels were styled for the dark panel only: white text vanished on the day theme.
                put("light", !PanelFormat.isNight)
                if (cloud != null && cloud.hasTyres) {
                    put("showTyres", true)
                    val arr = JSONArray()
                    for (i in 0 until 4) {
                        val bar = cloud.tyresBar[i]
                        val temp = cloud.tyresTempC[i]
                        val warnFlag = cloud.tyresWarn.getOrNull(i) == true
                        val obj = JSONObject()
                        if (!bar.isNaN()) {
                            obj.put("text", String.format(loc, "%.2f", bar))
                            obj.put("unit", "bar")
                            obj.put("warn", warnFlag || bar < 2.2 || bar > 3.1)
                            if (!temp.isNaN()) obj.put("tag", "${temp.toInt()}°C")
                        } else {
                            obj.put("text", "—")
                            obj.put("warn", warnFlag)
                        }
                        arr.put(obj)
                    }
                    put("tyres", arr)
                } else {
                    put("showTyres", false)
                }
                put(
                    "hint",
                    if (cloud != null && cloud.hasTyres) "☁️ TPMS Cloud · ${context.getString(R.string.qu_ext_3d_hint)}"
                    else context.getString(R.string.qu_ext_3d_hint),
                )
                val color = settings.car3dColor
                if (color.isNotBlank()) put("color", color)
            }.toString()
            if (!force && payload == lastSentJson) return
            lastSentJson = payload
            w.evaluateJavascript("window.update && window.update($payload)", null)
        } catch (t: Throwable) {
            AppLog.w("[QU-3D] update failed: ${t.message}")
        }
    }

    private inner class Bridge3d {
        @JavascriptInterface
        fun ready() {
            post {
                if (destroyed) return@post
                ready3d = true
                lastSentJson = ""
                pushStateTo3d(force = true)
                webView?.animate()?.alpha(1f)?.setDuration(220L)?.start()
                fallbackView.visibility = View.INVISIBLE
                if (paused) webView?.let { runCatching { it.onPause() } }
            }
        }

        @JavascriptInterface
        fun color(hex: String) {
            post {
                if (hex.matches(Regex("^#[0-9a-fA-F]{6}$"))) {
                    settings.car3dColor = hex.lowercase()
                }
            }
        }

        @JavascriptInterface
        fun snapshot(dataUrl: String) {
            // Reservado para icono/splash futuro.
        }

        @JavascriptInterface
        fun failed(why: String) {
            post {
                AppLog.w("[QU-3D] WebGL fallback triggered: $why")
                failed3d = true
                ready3d = false
                fallbackView.visibility = View.VISIBLE
                val w = webView
                webView = null
                if (w != null) {
                    removeView(w)
                    runCatching {
                        w.stopLoading()
                        w.loadUrl("about:blank")
                        w.destroy()
                    }
                }
            }
        }
    }

    companion object {
        private const val ASSET_HOST = "qonecta-3d.local"
    }
}
