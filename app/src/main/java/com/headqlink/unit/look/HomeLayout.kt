package com.headqlink.unit.look

import android.content.Context
import java.io.File

/**
 * What the driver chose for the home screen (Android Auto and CarPlay share it): which buttons and
 * sections show, their order in fixed slots, and the background.
 *
 * Items move between fixed slots (the header row, the two sections, the two halves of the
 * connection card) rather than anywhere on the screen, so the layout still fits every car screen
 * size and nothing ends up under the system bars.
 */
object HomeLayout {

    private const val PREFS = "qonecta_home_layout"

    /** Header buttons, in their original order. Settings can move but never hide. */
    val HEADER_KEYS = listOf("car", "extended", "companion", "carbar", "cluster", "files", "coffee", "settings", "exit")

    /** The two big blocks of the home screen, top to bottom. */
    val SECTION_KEYS = listOf("hero", "paired")

    /** The two halves of the connection card (left to right in landscape). */
    val HERO_KEYS = listOf("heroMain", "ring")

    /** Everything that can be hidden. */
    val HIDEABLE_KEYS = HEADER_KEYS.filter { it != "settings" } +
        listOf("version", "hwdots", "pin", "subtitle", "transport", "ring", "paired", "carcard")

    const val BG_NONE = "none"
    const val BG_IMAGE = "image"
    const val BG_AURORA = "aurora"
    const val BG_ROAD = "road"
    const val BG_CONTOUR = "contour"
    val BG_PATTERNS = listOf(BG_AURORA, BG_ROAD, BG_CONTOUR)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hidden(context: Context): Set<String> =
        prefs(context).getStringSet("hidden", emptySet())?.toSet() ?: emptySet()

    fun setHidden(context: Context, key: String, hide: Boolean) {
        if (key !in HIDEABLE_KEYS) return
        val now = hidden(context).toMutableSet()
        if (hide) now += key else now -= key
        prefs(context).edit().putStringSet("hidden", now).apply()
    }

    fun headerOrder(context: Context): List<String> = order(prefs(context).getString("header_order", null), HEADER_KEYS)
    fun sectionOrder(context: Context): List<String> = order(prefs(context).getString("section_order", null), SECTION_KEYS)
    fun heroOrder(context: Context): List<String> = order(prefs(context).getString("hero_order", null), HERO_KEYS)

    fun setOrder(context: Context, group: String, keys: List<String>) {
        val name = when (group) {
            GROUP_HEADER -> "header_order"
            GROUP_SECTIONS -> "section_order"
            GROUP_HERO -> "hero_order"
            else -> return
        }
        prefs(context).edit().putString(name, keys.joinToString(",")).apply()
    }

    const val GROUP_HEADER = "header"
    const val GROUP_SECTIONS = "sections"
    const val GROUP_HERO = "hero"

    /**
     * A saved order with unknown keys dropped and missing ones (new buttons in a later version)
     * put back where they are by default.
     */
    fun order(saved: String?, defaults: List<String>): List<String> {
        val kept = saved?.split(',')?.map { it.trim() }?.filter { it in defaults }?.distinct().orEmpty()
        if (kept.isEmpty()) return defaults
        val out = kept.toMutableList()
        for ((i, k) in defaults.withIndex()) {
            if (k !in out) out.add(i.coerceAtMost(out.size), k)
        }
        return out
    }

    /** Moves [key] to slot [toIndex] of [order] (the index counts the list without [key]). */
    fun move(order: List<String>, key: String, toIndex: Int): List<String> {
        if (key !in order) return order
        val rest = order.filter { it != key }.toMutableList()
        rest.add(toIndex.coerceIn(0, rest.size), key)
        return rest
    }

    fun background(context: Context): String = prefs(context).getString("bg", BG_NONE) ?: BG_NONE

    fun setBackground(context: Context, mode: String) {
        prefs(context).edit().putString("bg", mode).apply()
    }

    /** 0..85 % black over the picture so the text stays readable. */
    fun dimPct(context: Context): Int = prefs(context).getInt("bg_dim", 45).coerceIn(0, 85)

    fun setDimPct(context: Context, pct: Int) {
        prefs(context).edit().putInt("bg_dim", pct.coerceIn(0, 85)).apply()
    }

    fun imageFile(context: Context): File = File(context.applicationContext.filesDir, "home_background.jpg")

    /** Layout back to the original: everything shown, original order, no background. The theme stays. */
    fun reset(context: Context) {
        prefs(context).edit().clear().apply()
        runCatching { imageFile(context).delete() }
    }

    fun isDefault(context: Context): Boolean =
        hidden(context).isEmpty() && headerOrder(context) == HEADER_KEYS &&
            sectionOrder(context) == SECTION_KEYS && heroOrder(context) == HERO_KEYS &&
            background(context) == BG_NONE
}
