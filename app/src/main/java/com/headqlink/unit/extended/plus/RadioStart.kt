package com.headqlink.unit.extended.plus

import java.util.Locale

/**
 * Where the Radio tab opens: the favourites when the driver has saved any, otherwise the stations
 * of their own country. It used to open on the Spanish ones for everybody.
 */
object RadioStart {
    const val FAVOURITES = "FAV"

    /** Countries with a filter of their own, in the order they are shown. */
    val COUNTRIES = listOf("ES", "DE", "AT", "IT", "PT", "GB", "FR")

    private val BY_LANGUAGE = mapOf(
        "es" to "ES", "de" to "DE", "it" to "IT", "pt" to "PT", "en" to "GB", "fr" to "FR",
    )

    fun country(locale: Locale): String =
        locale.country.uppercase(Locale.ROOT).takeIf { it in COUNTRIES }
            ?: BY_LANGUAGE[locale.language.lowercase(Locale.ROOT)]
            ?: COUNTRIES.first()

    fun filter(hasFavourites: Boolean, locale: Locale): String =
        if (hasFavourites) FAVOURITES else country(locale)
}
