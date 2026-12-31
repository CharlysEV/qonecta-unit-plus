package com.headqlink.unit.guest

import android.content.Context
import com.andrerinas.openheadunit.utils.LocaleHelper

/** The language chosen in Unit+, which may not be the car's; kept while it does not change. */
private var worded: Pair<String, Context>? = null

/** A text of «Mis apps» in the driver's language. In a guest's process, asked of Unit+'s own context. */
internal fun Context.qg(id: Int, vararg args: Any): String {
    val app = applicationContext ?: this
    val language = runCatching { LocaleHelper.preference(app) }.getOrDefault("") + "/" + app.resources.configuration.locales[0]
    val wrapped = worded?.takeIf { it.first == language }?.second ?: LocaleHelper.wrapContext(app).also { worded = language to it }
    return wrapped.getString(id, *args)
}
