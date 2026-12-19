package com.headqlink.unit.extended

import android.content.Context
import android.os.Build
import java.util.Locale

/**
 * Helper compacto de traducción multilingüe para Qonecta Unit+ (EV Navigation y vistas programáticas).
 * Soporta español (`es`), alemán (`de`), italiano (`it`), portugués (`pt`), chino (`zh`), francés (`fr`, por
 * catálogo: [ExtendedFrStrings]) e inglés (`en` / resto).
 */
object ExtendedI18n {

    fun currentLang(context: Context?): String {
        val locale = if (context != null) {
            val cfg = context.resources.configuration
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && !cfg.locales.isEmpty) {
                cfg.locales[0]
            } else {
                @Suppress("DEPRECATION")
                cfg.locale ?: Locale.getDefault()
            }
        } else {
            Locale.getDefault()
        }
        return locale.language.lowercase(Locale.ROOT)
    }

    fun tr(
        context: Context?,
        es: String,
        en: String,
        de: String,
        it: String = en,
        pt: String = en,
        zh: String = en,
    ): String = trLang(currentLang(context), es, en, de, it, pt, zh)

    fun trLang(
        lang: String,
        es: String,
        en: String,
        de: String,
        it: String = en,
        pt: String = en,
        zh: String = en,
    ): String = when (lang.lowercase(Locale.ROOT)) {
        "es" -> es
        "de" -> de
        "it" -> it
        "pt" -> pt
        "zh" -> zh
        "fr" -> ExtendedFrStrings.translate(es) ?: en
        else -> en
    }
}
