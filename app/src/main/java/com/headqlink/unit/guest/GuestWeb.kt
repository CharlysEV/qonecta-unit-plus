package com.headqlink.unit.guest

import com.andrerinas.openheadunit.R
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast

/**
 * The page a guest wanted in a browser, on a screen of the guest's own. Many apps sign in this way: the page ends in a
 * link only the app knows (`myapp:…`) and the browser hands it over. The car's browser has nobody to hand it to, since
 * for the car the guest is not installed.
 */
@SuppressLint("SetJavaScriptEnabled")
internal class GuestWeb(private val activity: Activity, private val first: Uri, saved: Bundle?) {
    private val web = WebView(activity)
    private val title = TextView(activity)
    private val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal)

    init {
        val root = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BACK) }
        val bar = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(6), dp(8), dp(6)) }
        bar.addView(button("←", GuestNotices.host.qg(R.string.qg_back)) { if (!back()) activity.finish() }, LinearLayout.LayoutParams(dp(64), dp(56)))
        bar.addView(title.apply {
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFFEAF2F5.toInt())
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.MIDDLE
            setPadding(dp(14), 0, dp(14), 0)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(button("⟳", GuestNotices.host.qg(R.string.qg_reload)) { web.reload() }, side())
        bar.addView(button("↗", GuestNotices.host.qg(R.string.qg_in_browser)) { outside(web.url ?: first.toString()) }, side())
        bar.addView(button(GuestNotices.host.qg(R.string.qg_to_app), GuestNotices.host.qg(R.string.qg_to_app)) { activity.finish() }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(56)).apply { leftMargin = dp(8) })
        root.addView(bar)
        root.addView(progress, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4)))
        root.addView(web, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        activity.setContentView(root)
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            // A browser with its address in sight, and it says so: some sign-in pages turn away a page inside an app.
            userAgentString = asBrowser(userAgentString)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.webViewClient = Pages()
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, now: Int) {
                progress.progress = now
                progress.visibility = if (now < 100) View.VISIBLE else View.INVISIBLE
            }
        }
        web.setDownloadListener { url, _, _, _, _ -> outside(url) }
        show(first.toString())
        if (saved == null || web.restoreState(saved) == null) web.loadUrl(first.toString())
        Log.i(GuestStore.TAG, "guest page: ${first.host}")
    }

    fun back(): Boolean = web.canGoBack().also { if (it) web.goBack() }
    fun save(out: Bundle) { web.saveState(out) }
    fun close() = web.destroy()

    private inner class Pages : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            request.isForMainFrame && goes(request.url)

        override fun onPageStarted(view: WebView, url: String, icon: Bitmap?) = show(url)

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            // The answer to a form that was sent does not go through the question above.
            if (request.isForMainFrame && !isWeb(request.url.scheme)) goes(request.url)
        }
    }

    /** True when the page does not go to [uri] by itself: it was the guest's, or it is no page at all. */
    private fun goes(uri: Uri): Boolean {
        var to = uri
        var instead: String? = null
        if (uri.scheme == "intent") {
            val asked = runCatching { Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME) }.getOrNull() ?: return true
            instead = asked.getStringExtra("browser_fallback_url")?.takeIf { isWeb(Uri.parse(it).scheme) }
            to = asked.data ?: return true.also { instead?.let(web::loadUrl) }
        }
        if (runCatching { GuestRuntime.backToGuest(activity, to, first) }.onFailure { Log.w(GuestStore.TAG, "guest page: $it") }.getOrDefault(false)) {
            activity.finish()
            return true
        }
        if (isWeb(to.scheme)) return if (to == uri) false else true.also { web.loadUrl(to.toString()) }
        instead?.let(web::loadUrl)
        return true
    }

    private fun outside(url: String) {
        runCatching {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).putExtra(EXTRA_OUT, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Toast.makeText(activity, GuestNotices.host.qg(R.string.qg_no_browser), Toast.LENGTH_LONG).show() }
    }

    private fun show(url: String) {
        val at = Uri.parse(url)
        title.text = listOfNotNull(GuestRuntime.guestName().ifEmpty { null }, (if (at.scheme == "https") "🔒 " else "") + at.host.orEmpty()).joinToString("  ·  ")
    }

    private fun side() = LinearLayout.LayoutParams(dp(64), dp(56)).apply { leftMargin = dp(8) }
    private fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()

    private fun button(label: String, says: String, does: () -> Unit) = TextView(activity).apply {
        text = label
        textSize = 18f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        contentDescription = says
        setTextColor(0xFFFFFFFF.toInt())
        setPadding(dp(14), 0, dp(14), 0)
        background = GradientDrawable().apply { setColor(0xFF1E2A33.toInt()); cornerRadius = dp(14).toFloat() }
        setOnClickListener { does() }
    }

    companion object {
        const val EXTRA_WEB = "qu.guest.web"
        /** In an intent of [GuestWeb]'s own: this one does go to the car's browser. */
        const val EXTRA_OUT = "qu.guest.out"
        private const val BACK = 0xFF101A22.toInt()

        fun isWeb(scheme: String?): Boolean = scheme.equals("http", true) || scheme.equals("https", true)

        /** Pure: whether what the guest opens is a web page. */
        fun takes(action: String?, scheme: String?, type: String?): Boolean =
            action == Intent.ACTION_VIEW && isWeb(scheme) && (type == null || type == "text/html")

        /**
         * Pure: whether a web address of the guest's reached from a page is the page's way back to it. Its own site also
         * has pages to read (terms, help): the one it began with, and those beside it, stay on the page.
         */
        fun comesBack(url: String, host: String?, from: String, fromHost: String?, narrow: Boolean): Boolean =
            url != from && (narrow || !host.equals(fromHost, ignoreCase = true))

        /** Pure: a WebView's name without what marks it as a page inside an app. */
        fun asBrowser(agent: String): String = agent.replace("; wv)", ")").replace(Regex(" Version/[0-9.]+"), "")
    }
}
