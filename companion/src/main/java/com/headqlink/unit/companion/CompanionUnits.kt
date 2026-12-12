package com.headqlink.unit.companion

import android.content.Context
import java.util.Locale
import kotlin.math.roundToInt

/**
 * #169: miles and pounds for UK drivers. Everything is kept in km and in the price the driver typed; only what is
 * shown changes. Phones set to the United Kingdom start in miles and £; anyone can switch in ⚙️ Settings.
 * Prices are not converted: each driver types the prices of their own tariff, so only the symbol changes.
 */
object CompanionUnits {
    const val KM_PER_MILE = 1.609344

    enum class Currency(val code: String, val symbol: String) { EUR("EUR", "€"), GBP("GBP", "£") }

    @Volatile var miles: Boolean = false
        private set
    @Volatile var currency: Currency = Currency.EUR
        private set

    private const val PREFS = "companion"
    private const val KEY_MILES = "units_miles"
    private const val KEY_CURRENCY = "units_currency"

    fun init(context: Context, country: String = Locale.getDefault().country) {
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val uk = isUk(country)
        miles = p.getBoolean(KEY_MILES, uk)
        currency = Currency.values().firstOrNull { it.code == p.getString(KEY_CURRENCY, null) }
            ?: if (uk) Currency.GBP else Currency.EUR
    }

    fun setMiles(context: Context, on: Boolean) {
        miles = on
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_MILES, on).apply()
    }

    fun setCurrency(context: Context, c: Currency) {
        currency = c
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_CURRENCY, c.code).apply()
    }

    fun isUk(country: String): Boolean = country.equals("GB", true) || country.equals("UK", true)

    /** For tests: set both without prefs. */
    internal fun setForTest(miles: Boolean, currency: Currency) {
        this.miles = miles
        this.currency = currency
    }

    // ---------------------------------------------------------------- distance and speed

    val distUnit: String get() = if (miles) "mi" else "km"
    val speedUnit: String get() = if (miles) "mph" else "km/h"

    /** A distance in km, in the chosen unit. */
    fun dist(km: Double): Double = if (miles) km / KM_PER_MILE else km

    /** «123 km» / «76 mi»; [decimals] 0 rounds, [grouped] writes 12,345. */
    fun distText(km: Double, decimals: Int = 0, grouped: Boolean = false): String {
        val v = dist(km)
        val f = "%" + (if (grouped) "," else "") + "." + decimals + "f"
        return String.format(Locale.getDefault(), f, v) + " " + distUnit
    }

    fun distInt(km: Double): Int = dist(km).roundToInt()

    fun speedText(kmh: Double): String = "${dist(kmh).roundToInt()} $speedUnit"

    // ---------------------------------------------------------------- consumption

    /** «kWh/100 km» or «mi/kWh». */
    val consUnit: String get() = if (miles) "mi/kWh" else "kWh/100 km"

    /** kWh/100 km as the chosen figure: the same, or miles per kWh (NaN when there is no consumption). */
    fun cons(kwhPer100Km: Double): Double = when {
        !miles -> kwhPer100Km
        kwhPer100Km.isNaN() || kwhPer100Km <= 0.0 -> Double.NaN
        else -> 100.0 / (kwhPer100Km * KM_PER_MILE)
    }

    /** «15.2 kWh/100 km» / «4.1 mi/kWh». */
    fun consText(kwhPer100Km: Double): String {
        val v = cons(kwhPer100Km)
        return if (v.isNaN()) "— $consUnit" else String.format(Locale.getDefault(), "%.1f %s", v, consUnit)
    }

    // ---------------------------------------------------------------- money

    val symbol: String get() = currency.symbol

    /** «12,30 €» / «£12.30». */
    fun money(v: Double, decimals: Int = 2): String {
        val n = String.format(Locale.getDefault(), "%.${decimals}f", v)
        return if (currency == Currency.GBP) "£$n" else "$n €"
    }

    private val amountEur = Regex("""([+\-~]?)(\d[\d.,]*)\s?€""")

    /**
     * Texts written in euros, shown in the chosen currency: «~2,30 €» → «~£2.30», «0,25 €/kWh» → «£0.25/kWh»,
     * «(€/L)» → «(£/L)». Unchanged in euros.
     */
    fun cur(text: String): String {
        if (currency == Currency.EUR) return text
        return amountEur.replace(text) { m -> m.groupValues[1] + currency.symbol + m.groupValues[2] }
            .replace("€", currency.symbol)
            .replace("💶", "💷")
    }
}
