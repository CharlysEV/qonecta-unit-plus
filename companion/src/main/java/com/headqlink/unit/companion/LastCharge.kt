package com.headqlink.unit.companion

import android.content.Context

/**
 * The car's odometer at the last charge (#117, «km seit dem letzten Laden», as in Qonecta+ LastCharge). Every cloud read
 * with the car charging (or done and still plugged in) stores the odometer and the time of the data; «My car» shows the
 * km since then once unplugged. The background check (every 15 min) sees any charge even with the app closed.
 */
object LastCharge {
    private const val PREFS = "qc_last_charge"
    private const val K_ODO = "odo"
    private const val K_AT = "at"

    data class Mark(val odoKm: Double, val atMs: Long)

    /** Counts as a charge: charging, or done and still plugged in. */
    fun charged(charging: Boolean, pluggedIn: Boolean, completed: Boolean): Boolean =
        charging || (pluggedIn && completed)

    /** The mark after a reading: the new one if it is a charge with km; otherwise (or older data) the previous one. */
    fun next(prev: Mark?, charged: Boolean, odoKm: Double, dataMs: Long): Mark? {
        if (!charged || odoKm.isNaN() || odoKm <= 0.0 || dataMs <= 0L) return prev
        if (prev != null && dataMs < prev.atMs) return prev
        return Mark(odoKm, dataMs)
    }

    /** Km since the last charge, or NaN (no mark, no km, or the odometer went back: another car). */
    fun kmSince(m: Mark?, odoNowKm: Double): Double {
        if (m == null || odoNowKm.isNaN() || odoNowKm < m.odoKm) return Double.NaN
        return odoNowKm - m.odoKm
    }

    /** With every cloud read. */
    fun observe(ctx: Context, d: com.headqlink.unit.companion.cloud.CompanionCloud.CarData, dataMs: Long) {
        val sp = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val prev = stored(sp)
        val m = next(prev, charged(d.charging, d.pluggedIn, d.chargeCompleted), d.odometerKm, dataMs)
        if (m == null || m == prev) return
        sp.edit().putLong(K_ODO, Math.round(m.odoKm)).putLong(K_AT, m.atMs).apply()
    }

    fun get(ctx: Context): Mark? =
        stored(ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

    private fun stored(sp: android.content.SharedPreferences): Mark? {
        val at = sp.getLong(K_AT, 0L)
        return if (at <= 0L) null else Mark(sp.getLong(K_ODO, 0L).toDouble(), at)
    }
}
