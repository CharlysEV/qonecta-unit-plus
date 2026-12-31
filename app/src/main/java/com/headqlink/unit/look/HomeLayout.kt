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
    val HEADER_KEYS = listOf("brand", "car", "extended", "companion", "carbar", "cluster", "files", "coffee", "settings", "exit")

    /** The two big blocks of the home screen, top to bottom. */
    val SECTION_KEYS = listOf("hero", "paired")

    /** The two halves of the connection card (left to right in landscape). */
    val HERO_KEYS = listOf("heroMain", "ring")

    /** The title of the card and the car card (the clock) beside it. */
    val STATUS_KEYS = listOf("headline", "carcard")

    /** The blocks of the left half of the connection card, top to bottom. */
    val COLUMN_KEYS = listOf("tabs", "status", "connect", "transport")

    /** Everything that can be hidden. Settings never: it is the way back to all of this. */
    val HIDEABLE_KEYS = HEADER_KEYS.filter { it != "settings" } +
        listOf("version", "hwdots", "pin", "subtitle", "transport", "ring", "paired", "carcard", "tabs", "status", "connect")

    /** The containers: they are as big as what they hold, so there is nothing of their own to resize. */
    val NOT_RESIZABLE = setOf("hero", "heroMain")

    /** The sizes an item can take, in percent of its own. */
    val SIZE_STEPS = listOf(60, 70, 80, 90, 100, 115, 130, 150, 175, 200)

    /** The next size up or down from [current] (which may be a value no longer in the list). */
    fun stepSize(current: Int, up: Boolean): Int =
        if (up) SIZE_STEPS.firstOrNull { it > current } ?: SIZE_STEPS.last()
        else SIZE_STEPS.lastOrNull { it < current } ?: SIZE_STEPS.first()

    /** "ring:130,files:80" to a map, dropping what is not a size. */
    fun parseSizes(saved: String?): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        for (part in saved.orEmpty().split(',')) {
            val key = part.substringBefore(':').trim()
            val pct = part.substringAfter(':', "").trim().toIntOrNull() ?: continue
            if (key.isNotEmpty() && key !in NOT_RESIZABLE && pct != 100) out[key] = pct.coerceIn(SIZE_STEPS.first(), SIZE_STEPS.last())
        }
        return out
    }

    fun sizes(context: Context): Map<String, Int> = parseSizes(prefs(context).getString("sizes", null))

    fun sizePct(context: Context, key: String): Int = sizes(context)[key] ?: 100

    fun setSizePct(context: Context, key: String, pct: Int) {
        if (key in NOT_RESIZABLE) return
        val now = sizes(context).toMutableMap()
        if (pct == 100) now.remove(key) else now[key] = pct.coerceIn(SIZE_STEPS.first(), SIZE_STEPS.last())
        prefs(context).edit().putString("sizes", now.entries.joinToString(",") { "${it.key}:${it.value}" }).apply()
    }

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
    fun statusOrder(context: Context): List<String> = order(prefs(context).getString("status_order", null), STATUS_KEYS)
    fun columnOrder(context: Context): List<String> = order(prefs(context).getString("column_order", null), COLUMN_KEYS)

    fun setOrder(context: Context, group: String, keys: List<String>) {
        val name = when (group) {
            GROUP_HEADER -> "header_order"
            GROUP_SECTIONS -> "section_order"
            GROUP_HERO -> "hero_order"
            GROUP_COLUMN -> "column_order"
            GROUP_STATUS -> "status_order"
            else -> return
        }
        prefs(context).edit().putString(name, keys.joinToString(",")).apply()
    }

    const val GROUP_HEADER = "header"
    const val GROUP_SECTIONS = "sections"
    const val GROUP_HERO = "hero"
    const val GROUP_COLUMN = "column"
    const val GROUP_STATUS = "statusrow"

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

    fun background(context: Context): String {
        val p = prefs(context)
        val mode = p.getString("bg", BG_NONE) ?: BG_NONE
        if (!HomeLook.brisa) return mode
        return p.getString("brisa_bg", if (mode == BG_ROAD) BG_NONE else mode) ?: BG_NONE
    }

    fun setBackground(context: Context, mode: String) {
        prefs(context).edit().putString(if (HomeLook.brisa) "brisa_bg" else "bg", mode).apply()
    }

    /** 0..85 % black over the picture so the text stays readable. */
    fun dimPct(context: Context): Int = prefs(context).getInt("bg_dim", 45).coerceIn(0, 85)

    fun setDimPct(context: Context, pct: Int) {
        prefs(context).edit().putInt("bg_dim", pct.coerceIn(0, 85)).apply()
    }

    /** Colour of the lettering that sits straight on the background: one of [HomeInk.MODES]. */
    fun ink(context: Context): String =
        prefs(context).getString("bg_ink", HomeInk.AUTO)?.takeIf { it in HomeInk.MODES } ?: HomeInk.AUTO

    fun setInk(context: Context, mode: String) {
        if (mode in HomeInk.MODES) prefs(context).edit().putString("bg_ink", mode).apply()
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
            columnOrder(context) == COLUMN_KEYS && statusOrder(context) == STATUS_KEYS && sizes(context).isEmpty() &&
            background(context) == BG_NONE
}
