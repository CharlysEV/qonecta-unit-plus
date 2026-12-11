package com.andrerinas.openheadunit.aap

import android.view.View

/**
 * #153: in the Web and TV of the panel the keyboard came up and went at once (YouTube search, Mitele/Atresplayer
 * login). Showing the keyboard gives the window its focus back, and the projection then handed the focus to the AA
 * touch layer, so the page lost its text field and the keyboard closed. Where the driver is typing keeps the focus.
 */
internal object TypingFocus {
    /** Pure: keep the focus on a visible text field or web page (WebView / Firefox engine). */
    fun keep(shown: Boolean, textEditor: Boolean, webPage: Boolean): Boolean = shown && (textEditor || webPage)

    fun keep(focused: View?, touchLayer: View?): Boolean {
        if (focused == null || focused === touchLayer) return false
        val web = focused is android.webkit.WebView || focused.javaClass.name.contains("GeckoView")
        return keep(focused.isShown, focused.onCheckIsTextEditor(), web)
    }
}
