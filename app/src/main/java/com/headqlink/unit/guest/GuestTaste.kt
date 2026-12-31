package com.headqlink.unit.guest

import android.content.Context

/** How the driver likes the guests: how big each one draws itself, and which two go together. */
internal object GuestTaste {
    const val NORMAL = 100
    private const val PAIRS = "together"
    private const val MOST = 6

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("guest_desk", Context.MODE_PRIVATE)

    /** Pure: one step bigger or smaller, in percent. */
    fun step(zoom: Int, up: Boolean): Int = (zoom + if (up) 10 else -10).coerceIn(60, 200)

    fun zoom(ctx: Context, pkg: String): Int = prefs(ctx).getInt("zoom $pkg", NORMAL)

    fun zoom(ctx: Context, pkg: String, percent: Int) = prefs(ctx).edit().apply {
        if (percent == NORMAL) remove("zoom $pkg") else putInt("zoom $pkg", percent)
    }.apply()

    /** Two guests that were side by side, and the share of the first. */
    data class Together(val first: String, val second: String, val share: Int) {
        fun has(pkg: String) = pkg == first || pkg == second
    }

    /** Pure. A pair keeps its place in the list, so that it is always found in the same spot; a new one goes first. */
    fun remember(known: List<Together>, now: Together): List<Together> {
        val at = known.indexOfFirst { it.has(now.first) && it.has(now.second) }
        return if (at >= 0) known.toMutableList().also { it[at] = now } else (listOf(now) + known).take(MOST)
    }

    /** Pure. */
    fun read(text: String): List<Together> = text.lines().mapNotNull { l ->
        l.split(' ').takeIf { it.size == 3 }?.let { p -> p[2].toIntOrNull()?.let { Together(p[0], p[1], it.coerceIn(25, 75)) } }
    }

    /** Pure. */
    fun write(pairs: List<Together>): String = pairs.joinToString("\n") { "${it.first} ${it.second} ${it.share}" }

    /** Those whose two apps are still here. */
    fun together(ctx: Context): List<Together> = read(prefs(ctx).getString(PAIRS, "").orEmpty())
        .filter { GuestStore.find(ctx, it.first) != null && GuestStore.find(ctx, it.second) != null }

    fun remember(ctx: Context, now: Together) = save(ctx, remember(together(ctx), now))
    fun forget(ctx: Context, pair: Together) = save(ctx, together(ctx) - pair)
    private fun save(ctx: Context, pairs: List<Together>) = prefs(ctx).edit().putString(PAIRS, write(pairs)).apply()
}
