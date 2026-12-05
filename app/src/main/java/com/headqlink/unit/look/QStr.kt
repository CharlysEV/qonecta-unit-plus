package com.headqlink.unit.look

import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.utils.LocaleHelper

/**
 * Strings for code that has no screen of its own (singletons such as the Companion bridge or the
 * route engine). Goes through [LocaleHelper.wrapContext] so the app language also applies below
 * Android 13, where the application context keeps the system language.
 */
object QStr {
    fun get(resId: Int, vararg args: Any): String {
        val app = App.instance ?: return ""
        val ctx = LocaleHelper.wrapContext(app)
        return if (args.isEmpty()) ctx.getString(resId) else ctx.getString(resId, *args)
    }
}
