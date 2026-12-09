package com.headqlink.unit.extended

import android.webkit.WebView

/**
 * `WebView.pauseTimers()` no pausa una WebView: congela el JavaScript y el análisis de páginas de TODAS las WebView
 * de la app. Cada pestaña (Web, TV, Ruta, Casa) lo llamaba al ocultarse, y como las pestañas se muestran y ocultan en
 * orden fijo, la que se ocultaba después dejaba congelada a la que se acababa de mostrar: los canales web de la TV
 * (Antena 3, Cuatro, Telecinco, laSexta) se quedaban en negro y la Web con Home Assistant abierto no cargaba (#143).
 *
 * Aquí cada pestaña dice si necesita las WebView en marcha; solo se pausan cuando ninguna lo necesita.
 * Solo desde el hilo principal.
 */
object WebViewTimers {
    private val active = linkedSetOf<String>()

    /** Marca [owner] como visible o no, y deja los temporizadores globales como toca usando [anyWebView]. */
    fun set(owner: String, needsTimers: Boolean, anyWebView: WebView?) {
        if (needsTimers) active += owner else active -= owner
        val w = anyWebView ?: return
        runCatching { if (shouldRun()) w.resumeTimers() else w.pauseTimers() }
    }

    fun shouldRun(): Boolean = active.isNotEmpty()

    /** Para las pruebas. */
    internal fun resetForTest() = active.clear()
}
