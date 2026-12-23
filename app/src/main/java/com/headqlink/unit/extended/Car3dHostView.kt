package com.headqlink.unit.extended

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.view.Gravity
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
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
/** Tyre label size for a card [heightDp] tall: 13 sp up to ~290 dp, then growing to 22 sp at ~490 dp and above. */
internal fun tyreTextSp(heightDp: Float): Float = (heightDp * 0.045f).coerceIn(13f, 22f)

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

    // Photo of the real model (CarPhotoStore) for every car but the C10: B05/B10 owners saw a C10.
    private val photoLayer = FrameLayout(context).apply { visibility = View.GONE }
    private val photoView = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val creditView = TextView(context).apply {
        textSize = 8.5f
        alpha = 0.6f
        gravity = Gravity.CENTER
        maxLines = 1
    }
    private val tyreViews = Array(4) {
        TextView(context).apply {
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            visibility = View.GONE
        }
    }
    private var profileFamily = "C10"
    private var photoMode = false
    private var shownPhotoKey = ""

    init {
        addView(fallbackView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val d = resources.displayMetrics.density
        photoLayer.addView(photoView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            setMargins((8 * d).toInt(), (26 * d).toInt(), (8 * d).toInt(), (34 * d).toInt())
        })
        val corners = intArrayOf(
            Gravity.TOP or Gravity.START, Gravity.TOP or Gravity.END,
            Gravity.BOTTOM or Gravity.START, Gravity.BOTTOM or Gravity.END,
        )
        tyreViews.forEachIndexed { i, tv ->
            photoLayer.addView(tv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, corners[i]).apply {
                setMargins((6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt(), (14 * d).toInt())
            })
        }
        photoLayer.addView(creditView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        addView(photoLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** The model family from the car profile (C10, B10, B05, B03X), used when the exact model is not known. */
    fun setModelFamily(family: String) {
        if (family.isBlank() || family == profileFamily) return
        profileFamily = family
        refreshMode()
    }

    private var parked = false

    fun updateState(parked: Boolean, isMoving: Boolean, isCharging: Boolean) {
        this.parked = parked
        accentGlow = isMoving
        charging = isCharging
        fallbackView.accentGlow = isMoving
        fallbackView.charging = isCharging
        val cloud = CompanionBridgeHost.cloudEnrich.value?.takeIf { it.isFresh() }
        fallbackView.setTyres(cloud?.tyresBar, cloud?.tyresWarn, cloud?.tyresTempC)
        refreshMode()
        if (photoMode) paintPhotoTyres(cloud) else pushStateTo3d()
    }

    /** Photo or 3D, by model and setting; the photo shown is the official one when it has arrived. */
    private fun refreshMode() {
        if (destroyed) return
        val st = CarPhotoStore.state(context)
        val family = CarPhotoStore.familyFor(st.modelKey, profileFamily)
        if (!CarPhotoStore.usePhoto(family, settings.carPhotoOnC10, st.own, settings.carOwnPhotoOffOnC10)) {
            if (photoMode) {
                photoMode = false
                shownPhotoKey = ""
                photoLayer.visibility = View.GONE
                fallbackView.visibility = View.VISIBLE
                if (!paused) resume3d()
            }
            return
        }
        if (!photoMode) {
            photoMode = true
            unmountWebView()
        }
        val cloudPhoto = st.cloudPhoto
        val key = if (cloudPhoto != null) "cloud:${st.version}" else "bundled:${CarPhotoStore.photoName(family, settings.carPhotoPaint)}"
        if (key != shownPhotoKey) {
            shownPhotoKey = key
            val bmp = cloudPhoto ?: CarPhotoStore.bundledPhoto(context, family, settings.carPhotoPaint)
            photoView.setImageBitmap(bmp)
            creditView.text = if (cloudPhoto == null) CarPhotoStore.credit(family, settings.carPhotoPaint) else ""
            AppLog.i("[QU-3D] car picture: $key (${if (bmp == null) "none, silhouette" else "${bmp.width}x${bmp.height}"})")
        }
        val hasPicture = photoView.drawable != null
        photoLayer.visibility = if (hasPicture) View.VISIBLE else View.GONE
        fallbackView.visibility = if (hasPicture) View.INVISIBLE else View.VISIBLE
    }

    /**
     * Tyre pressures over the photo scale with the card: 13 sp in a small card, up to 22 sp in the big «Estado» card of
     * the 14" screen, where 13 sp looked tiny (17/12). The photo leaves room for them above and below.
     */
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (h <= 0 || h == oldh) return
        val d = resources.displayMetrics.density
        val sp = tyreTextSp(h / d)
        val top = (sp * 2f + 4f)
        val bottom = (sp * 2f + 12f)
        tyreViews.forEach { it.textSize = sp }
        (photoView.layoutParams as? LayoutParams)?.let { lp ->
            lp.setMargins((8 * d).toInt(), (top * d).toInt(), (8 * d).toInt(), (bottom * d).toInt())
            post { photoView.layoutParams = lp }
        }
    }

    private fun paintPhotoTyres(cloud: CompanionBridgeHost.CloudEnrichSnapshot?) {
        val loc = Locale.getDefault()
        val light = !PanelFormat.isNight
        val tags = context.resources.getStringArray(R.array.qu_ext_tyre_tags)
        for (i in 0 until 4) {
            val tv = tyreViews[i]
            val bar = cloud?.tyresBar?.getOrNull(i) ?: Double.NaN
            if (cloud == null || !cloud.hasTyres || bar.isNaN()) {
                tv.visibility = View.GONE
                continue
            }
            val warn = cloud.tyresWarn.getOrNull(i) == true || bar < 2.2 || bar > 3.1
            tv.text = String.format(loc, "%s %.2f bar", tags.getOrElse(i) { "" }, bar)
            tv.setTextColor(if (warn) Color.rgb(255, 120, 90) else if (light) Color.rgb(30, 36, 40) else Color.WHITE)
            tv.visibility = View.VISIBLE
        }
        creditView.setTextColor(if (light) Color.rgb(30, 36, 40) else Color.WHITE)
    }

    private fun unmountWebView() {
        ready3d = false
        lastSentJson = ""
        val w = webView ?: return
        webView = null
        removeView(w)
        runCatching {
            w.stopLoading()
            w.removeJavascriptInterface("HQL")
            w.loadUrl("about:blank")
            w.onPause()
            w.destroy()
        }
    }

    fun resume3d() {
        if (destroyed) return
        paused = false
        refreshMode()
        if (photoMode) return
        if (webView == null && !failed3d) {
            mountWebView()
        }
        webView?.let { w ->
            runCatching { w.onResume() }
            WebViewTimers.set("car3d", true, w)
            if (ready3d) {
                pushStateTo3d(force = false)
            }
        }
    }

    fun pause3d() {
        paused = true
        WebViewTimers.set("car3d", false, webView)
        unmountWebView()
        if (!photoMode) fallbackView.visibility = View.VISIBLE
    }

    fun destroy3d() {
        if (destroyed) return
        destroyed = true
        paused = true
        ready3d = false
        WebViewTimers.set("car3d", false, null)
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
                addJavascriptInterface(Bridge3d(this), "HQL")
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
                put("motion", CockpitPolicy.effects(parked, motionEnabled(), !paused))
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

    private inner class Bridge3d(private val owner: WebView) {
        @JavascriptInterface
        fun ready() {
            post {
                if (destroyed || photoMode || owner !== webView) return@post
                ready3d = true
                lastSentJson = ""
                pushStateTo3d(force = true)
                owner.alpha = 1f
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
                if (owner !== webView) return@post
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
