package com.headqlink.unit.companion

import android.content.Context
import java.util.Locale

/**
 * Sistema de internacionalización en vivo de Qonecta Companion.
 * Soporta Español (es), Inglés (en), Alemán (de), Italiano (it), Portugués (pt), Chino (zh) y Francés (fr,
 * por catálogo: [CompanionFrStrings]), con detección automática del idioma del móvil ("auto" / "") o
 * selección manual instantánea.
 */
object CompanionI18n {

    enum class Lang(
        val code: String,
        val flag: String,
        val badge: String,
        val nativeName: String,
    ) {
        ES("es", "🇪🇸", "ES", "Español"),
        EN("en", "🇬🇧", "EN", "English"),
        DE("de", "🇩🇪", "DE", "Deutsch"),
        IT("it", "🇮🇹", "IT", "Italiano"),
        PT("pt", "🇵🇹", "PT", "Português"),
        ZH("zh", "🇨🇳", "ZH", "简体中文"),
        FR("fr", "🇫🇷", "FR", "Français"),
    }

    @Volatile
    var prefCode: String = ""

    @JvmStatic
    fun init(context: Context) {
        runCatching {
            val saved = context.applicationContext
                .getSharedPreferences("companion", Context.MODE_PRIVATE)
                .getString("app_lang", "")
                .orEmpty()
                .trim()
                .lowercase(Locale.ROOT)
            prefCode = saved
        }
    }

    @JvmStatic
    fun setPreferredLanguage(context: Context, code: String) {
        val clean = code.trim().lowercase(Locale.ROOT)
        prefCode = clean
        context.applicationContext
            .getSharedPreferences("companion", Context.MODE_PRIVATE)
            .edit()
            .putString("app_lang", clean)
            .apply()
    }

    @JvmStatic
    fun isAutoMode(): Boolean = prefCode.isBlank() || prefCode == "auto"

    @JvmStatic
    fun systemLang(): Lang {
        val sys = Locale.getDefault().language.lowercase(Locale.ROOT)
        return when {
            sys.startsWith("es") -> Lang.ES
            sys.startsWith("de") -> Lang.DE
            sys.startsWith("it") -> Lang.IT
            sys.startsWith("pt") -> Lang.PT
            sys.startsWith("zh") -> Lang.ZH
            sys.startsWith("fr") -> Lang.FR
            else -> Lang.EN
        }
    }

    @JvmStatic
    fun currentLang(): Lang {
        return when (prefCode.lowercase(Locale.ROOT)) {
            "es" -> Lang.ES
            "en" -> Lang.EN
            "de" -> Lang.DE
            "it" -> Lang.IT
            "pt" -> Lang.PT
            "zh", "zh-cn", "zh_cn", "zh-hans" -> Lang.ZH
            "fr" -> Lang.FR
            else -> systemLang()
        }
    }

    @JvmStatic
    fun fromAcceptLanguageOrCurrent(acceptLangHeader: String?, queryLang: String? = null): Lang {
        val q = queryLang?.trim()?.lowercase(Locale.ROOT).orEmpty()
        when (q) {
            "es" -> return Lang.ES
            "en" -> return Lang.EN
            "de" -> return Lang.DE
            "it" -> return Lang.IT
            "pt" -> return Lang.PT
            "zh", "zh-cn", "zh-hans" -> return Lang.ZH
            "fr" -> return Lang.FR
        }
        if (!isAutoMode()) return currentLang()
        val hdr = acceptLangHeader?.lowercase(Locale.ROOT).orEmpty()
        if (hdr.isNotBlank()) {
            val primary = hdr.split(',', ';').firstOrNull()?.trim().orEmpty()
            when {
                primary.startsWith("es") -> return Lang.ES
                primary.startsWith("de") -> return Lang.DE
                primary.startsWith("it") -> return Lang.IT
                primary.startsWith("pt") -> return Lang.PT
                primary.startsWith("zh") -> return Lang.ZH
                primary.startsWith("fr") -> return Lang.FR
                primary.startsWith("en") -> return Lang.EN
            }
        }
        return currentLang()
    }

    /**
     * Modelo del coche vinculado («C10», «B10», «T03», «B05»…): los textos se escribieron para el C10 y, con otro
     * modelo, «C10» se cambia por el suyo al mostrarlos. Lo pone MainActivity al pintar.
     */
    @Volatile
    @JvmStatic
    var carModel: String = "C10"

    /** Puro: el texto con el modelo del coche en vez de «C10» (sin cambios si es un C10). */
    @JvmStatic
    fun withModel(s: String, model: String = carModel): String =
        if (model.isBlank() || model == "C10") s else s.replace("C10", model)

    @JvmStatic
    fun tr(es: String, en: String, de: String, pt: String): String =
        trFor(currentLang(), es, en, de, pt)

    @JvmStatic
    fun tr(es: String, en: String, de: String, it: String, pt: String): String = withModel(when (currentLang()) {
        Lang.ES -> es
        Lang.EN -> en
        Lang.DE -> de
        Lang.IT -> it
        Lang.PT -> pt
        Lang.ZH -> CompanionZhStrings.translate(es, en)
        Lang.FR -> CompanionFrStrings.translate(es) ?: en
    })

    @JvmStatic
    fun tr(es: String, en: String, de: String, it: String, pt: String, zh: String): String = withModel(when (currentLang()) {
        Lang.ES -> es
        Lang.EN -> en
        Lang.DE -> de
        Lang.IT -> it
        Lang.PT -> pt
        Lang.ZH -> zh
        Lang.FR -> CompanionFrStrings.translate(es) ?: en
    })

    @JvmStatic
    fun trFor(lang: Lang, es: String, en: String, de: String, it: String, pt: String): String = withModel(when (lang) {
        Lang.ES -> es
        Lang.EN -> en
        Lang.DE -> de
        Lang.IT -> it
        Lang.PT -> pt
        Lang.ZH -> CompanionZhStrings.translate(es, en)
        Lang.FR -> CompanionFrStrings.translate(es) ?: en
    })

    @JvmStatic
    fun trFor(lang: Lang, es: String, en: String, de: String, pt: String): String = withModel(when (lang) {
        Lang.ES -> es
        Lang.EN -> en
        Lang.DE -> de
        Lang.IT -> en
        Lang.PT -> pt
        Lang.ZH -> CompanionZhStrings.translate(es, en)
        Lang.FR -> CompanionFrStrings.translate(es) ?: en
    })
}
