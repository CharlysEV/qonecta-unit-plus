package com.headqlink.unit.extended.plus

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.andrerinas.openheadunit.location.LocationHolder
import com.andrerinas.openheadunit.utils.AppLog

/**
 * #109: in the car's WebView ABRP said «no GPS» while Firefox found the car at once. The WebView asks its own
 * location stack, which on the head unit may never answer; Firefox reads Android's GPS directly. Here the page's
 * `navigator.geolocation` is answered the Firefox way: [GEO_SHIM_JS] replaces it and this bridge feeds it with
 * the car's GPS (and the network fix, if the car has one), only after the driver allowed that site.
 */
internal class WebGeoBridge(
    private val context: Context,
    private val webView: WebView,
    private val ask: (origin: String, answer: (Boolean) -> Unit) -> Unit,
) : LocationListener {

    private val main = Handler(Looper.getMainLooper())
    private val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private val onceIds = mutableSetOf<Int>()
    private val watchIds = mutableSetOf<Int>()
    private var listening = false
    private var active = true
    private var released = false

    /** A page asked for the position (once or to follow it). Called from the page's thread. */
    @JavascriptInterface
    fun request(id: Int, watch: Boolean) {
        main.post { onRequest(id, watch) }
    }

    @JavascriptInterface
    fun clear(id: Int) {
        main.post {
            watchIds.remove(id)
            onceIds.remove(id)
            stopIfIdle()
        }
    }

    /** A new page: the old page's requests are gone with it. */
    fun onNewPage() {
        onceIds.clear()
        watchIds.clear()
        stopUpdates()
    }

    /** The tab is hidden / shown: no GPS while nobody sees the page. */
    fun setActive(on: Boolean) {
        active = on
        if (!on) stopUpdates() else if (onceIds.isNotEmpty() || watchIds.isNotEmpty()) startUpdates()
    }

    fun release() {
        released = true
        onceIds.clear()
        watchIds.clear()
        stopUpdates()
    }

    private fun onRequest(id: Int, watch: Boolean) {
        if (released) return
        // The address of the page on screen, never what a frame says about itself.
        val origin = webView.url?.takeIf { it.startsWith("http") } ?: return error(id, POSITION_UNAVAILABLE)
        ask(origin) { ok ->
            if (released) return@ask
            if (!ok) return@ask error(id, PERMISSION_DENIED)
            if (watch) watchIds += id else onceIds += id
            // The last known position at once (ABRP draws the car straight away), then live updates.
            LocationHolder.currentLocation(context)?.let { deliver(it) }
            if (active && (onceIds.isNotEmpty() || watchIds.isNotEmpty())) startUpdates()
        }
    }

    @SuppressLint("MissingPermission")
    private fun startUpdates() {
        if (listening || released) return
        val lm = lm ?: return
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { p -> runCatching { lm.isProviderEnabled(p) }.getOrDefault(false) }
        if (providers.isEmpty()) {
            AppLog.w("PlusWeb: a page wants the position, but the car has no location provider on")
            return
        }
        providers.forEach { p ->
            runCatching { lm.requestLocationUpdates(p, 1_000L, 0f, this, Looper.getMainLooper()) }
                .onFailure { AppLog.w("PlusWeb: location updates from $p refused: ${it.javaClass.simpleName}") }
        }
        listening = true
    }

    private fun stopUpdates() {
        if (!listening) return
        listening = false
        runCatching { lm?.removeUpdates(this) }
    }

    private fun stopIfIdle() {
        if (onceIds.isEmpty() && watchIds.isEmpty()) stopUpdates()
    }

    private fun deliver(loc: Location) {
        if (released || (onceIds.isEmpty() && watchIds.isEmpty())) return
        LocationHolder.update(loc)
        webView.evaluateJavascript(fixJs(loc), null)
        onceIds.clear()
        stopIfIdle()
    }

    private fun error(id: Int, code: Int) {
        if (!released) webView.evaluateJavascript("window.__qyGeo&&window.__qyGeo.err($id,$code)", null)
    }

    override fun onLocationChanged(location: Location) = deliver(location)
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    @Deprecated("Deprecated in Android")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    companion object {
        const val JS_NAME = "QyGeo"
        const val PERMISSION_DENIED = 1
        const val POSITION_UNAVAILABLE = 2

        /** The call that hands a fix to the page (numbers always with a dot, whatever the car's language). */
        fun fixJs(lat: Double, lon: Double, accuracy: Float?, altitude: Double?, bearing: Float?, speed: Float?, time: Long): String =
            "window.__qyGeo&&window.__qyGeo.fix($lat,$lon,${accuracy ?: 50f},${altitude ?: "null"}," +
                "${bearing ?: "null"},${speed ?: "null"},$time)"

        private fun fixJs(l: Location): String = fixJs(
            l.latitude,
            l.longitude,
            if (l.hasAccuracy()) l.accuracy else null,
            if (l.hasAltitude()) l.altitude else null,
            if (l.hasBearing()) l.bearing else null,
            if (l.hasSpeed()) l.speed else null,
            if (l.time > 0L) l.time else System.currentTimeMillis(),
        )

        /**
         * Replaces `navigator.geolocation` for the page. Runs before the page's own scripts where the WebView
         * allows it, otherwise as soon as the page starts; a second run does nothing.
         */
        val GEO_SHIM_JS: String = """
(function(){
if(window.__qyGeo||typeof $JS_NAME==='undefined')return;
var once={},watch={},n=0;
function pos(f){return {coords:{latitude:f[0],longitude:f[1],accuracy:f[2],altitude:f[3],altitudeAccuracy:null,heading:f[4],speed:f[5]},timestamp:f[6]};}
function perr(c){return {code:c,message:c==1?'User denied Geolocation':'Position unavailable',PERMISSION_DENIED:1,POSITION_UNAVAILABLE:2,TIMEOUT:3};}
window.__qyGeo={
fix:function(lat,lon,acc,alt,head,spd,ts){var f=[lat,lon,acc,alt,head,spd,ts],k,o=once;once={};
for(k in o){try{o[k].s(pos(f));}catch(e){}}
for(k in watch){try{watch[k].s(pos(f));}catch(e){}}},
err:function(id,code){var c=once[id]||watch[id];if(!c)return;delete once[id];delete watch[id];if(c.e){try{c.e(perr(code));}catch(e){}}}
};
var g={
getCurrentPosition:function(s,e,o){if(typeof s!=='function')return;var id=++n;once[id]={s:s,e:e};$JS_NAME.request(id,false);},
watchPosition:function(s,e,o){if(typeof s!=='function')return 0;var id=++n;watch[id]={s:s,e:e};$JS_NAME.request(id,true);return id;},
clearWatch:function(id){if(watch[id]){delete watch[id];$JS_NAME.clear(id);}}
};
try{Object.defineProperty(Navigator.prototype,'geolocation',{get:function(){return g;},configurable:true});}
catch(x){try{Object.defineProperty(navigator,'geolocation',{value:g,configurable:true});}catch(y){}}
})();
""".trimIndent()
    }
}
