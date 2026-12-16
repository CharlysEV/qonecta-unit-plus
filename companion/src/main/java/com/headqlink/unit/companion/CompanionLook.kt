package com.headqlink.unit.companion

import android.app.Activity
import android.content.Context
import android.os.Build
import android.view.View
import com.headqlink.unit.companion.CompanionI18n.tr

/**
 * The look of the app: one palette per theme, read by every screen through the same names (BG, SURFACE, TEXT…),
 * and the layout of the Car tab. Chosen in ⚙️ Ajustes › Aspecto.
 */
object CompanionLook {
    data class Palette(
        val id: String,
        val light: Boolean,
        val bg: Int,
        val surface: Int,
        val surfaceTop: Int,
        val surfaceDeep: Int,
        val outline: Int,
        val text: Int,
        val dim: Int,
        val faint: Int,
        val accent: Int,
        val onAccent: Int,
        /** Background of a selected or highlighted item. */
        val accentSoft: Int,
        val ok: Int,
        val okSoft: Int,
        val warn: Int,
        val gold: Int,
        val bad: Int,
        val badSoft: Int,
    )

    private fun c(hex: Long): Int = (0xFF000000L or hex).toInt()

    val NOCHE = Palette(
        "noche", false, c(0x0D1614), c(0x131E1B), c(0x1A2824), c(0x0A110F), c(0x263832), c(0xEAF3EF), c(0xA3B8B0),
        c(0x86998F), c(0x19E0B5), c(0x06241D), c(0x0F2B26), c(0x4CFF9F), c(0x153624), c(0xFFB547), c(0xFFD166),
        c(0xFF6B7A), c(0x3A1820),
    )
    val CLARO = Palette(
        "claro", true, c(0xF4F6FA), c(0xFFFFFF), c(0xE9EEF8), c(0xE3E8F2), c(0xD2DAE8), c(0x0F1720), c(0x44506A),
        c(0x5A6675), c(0x1F4FE0), c(0xFFFFFF), c(0xE3EAFF), c(0x0E7A43), c(0xDFF3E8), c(0xA85B00), c(0x8A6A00),
        c(0xC62839), c(0xFBE3E6),
    )
    val INDIGO = Palette(
        "indigo", false, c(0x1B2242), c(0x232B52), c(0x2C3663), c(0x151B36), c(0x3A4679), c(0xF3F1EC), c(0xB9BFDA),
        c(0x9AA2C4), c(0xFF7A59), c(0x1B2242), c(0x3A2F4A), c(0x6BE8A8), c(0x1F3F47), c(0xFFC46B), c(0xFFD98A),
        c(0xFF8B9A), c(0x4A2740),
    )
    val LIMA = Palette(
        "lima", false, c(0x12160A), c(0x1A2010), c(0x232B16), c(0x0D1107), c(0x333E1F), c(0xF2F5E6), c(0xB3BC9C),
        c(0x97A080), c(0xD4F04C), c(0x12160A), c(0x2A3312), c(0x7CF29A), c(0x1B3620), c(0xFFB547), c(0xFFD166),
        c(0xFF7B86), c(0x3D1B20),
    )
    val GRAFITO = Palette(
        "grafito", false, c(0x121417), c(0x1A1D22), c(0x23272E), c(0x0C0E10), c(0x323842), c(0xEEF1F5), c(0xA9B1BD),
        c(0x8A93A0), c(0x5B9DFF), c(0x07162E), c(0x16263F), c(0x4CE39A), c(0x14332A), c(0xFFB547), c(0xFFD166),
        c(0xFF6B7A), c(0x3A1820),
    )
    val OCEANO = Palette(
        "oceano", false, c(0x071A2B), c(0x0D2438), c(0x143049), c(0x05131F), c(0x21425F), c(0xE8F4FB), c(0xA2BDD0),
        c(0x809DB3), c(0x38D6F5), c(0x04222B), c(0x0E3346), c(0x5CF0A8), c(0x113A33), c(0xFFB547), c(0xFFD166),
        c(0xFF7B86), c(0x3A1B28),
    )
    val CEREZA = Palette(
        "cereza", false, c(0x1C0F14), c(0x27151C), c(0x331C25), c(0x14090D), c(0x4A2A36), c(0xF8ECEF), c(0xCDB0B9),
        c(0xAD8E98), c(0xFF5C8A), c(0x2B0612), c(0x43192A), c(0x6BE8A8), c(0x1E3A2C), c(0xFFB547), c(0xFFD166),
        c(0xFF8B6B), c(0x4A2318),
    )
    val ARENA = Palette(
        "arena", true, c(0xF6F1E9), c(0xFFFDF9), c(0xEFE7DA), c(0xE9E0D1), c(0xDCCFBB), c(0x241C14), c(0x5E5244),
        c(0x746757), c(0xC2512B), c(0xFFFFFF), c(0xF8E2D8), c(0x2F6B3C), c(0xE0EFDF), c(0x9A5B00), c(0x866500),
        c(0xB3261E), c(0xF9DEDC),
    )
    val ALL = listOf(NOCHE, CLARO, INDIGO, LIMA, GRAFITO, OCEANO, CEREZA, ARENA)

    const val HOME_CLASSIC = "classic"
    const val HOME_TILES = "tiles"
    const val HOME_REMOTE = "remote"
    const val HOME_LIST = "list"
    val HOMES = listOf(HOME_CLASSIC, HOME_TILES, HOME_REMOTE, HOME_LIST)

    @Volatile
    var c: Palette = NOCHE
        private set

    /** Layout of every tab: the cards of always, tiles, the car as a remote, or a plain list. */
    @Volatile
    var home: String = HOME_CLASSIC
        private set

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("companion_look", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        val p = prefs(ctx)
        c = byId(p.getString("theme", NOCHE.id))
        home = p.getString("home", HOME_CLASSIC).takeIf { it in HOMES } ?: HOME_CLASSIC
    }

    fun byId(id: String?): Palette = ALL.firstOrNull { it.id == id } ?: NOCHE

    fun setTheme(ctx: Context, id: String) {
        c = byId(id)
        prefs(ctx).edit().putString("theme", c.id).apply()
    }

    fun setHome(ctx: Context, layout: String) {
        home = layout.takeIf { it in HOMES } ?: HOME_CLASSIC
        prefs(ctx).edit().putString("home", home).apply()
    }

    fun themeName(p: Palette): String = when (p.id) {
        "claro" -> tr("Claro", "Light", "Hell", "Chiaro", "Claro", "浅色")
        "indigo" -> tr("Índigo", "Indigo", "Indigo", "Indaco", "Índigo", "靛蓝")
        "lima" -> tr("Lima", "Lime", "Limette", "Lime", "Lima", "青柠")
        "grafito" -> tr("Grafito", "Graphite", "Graphit", "Grafite", "Grafite", "石墨")
        "oceano" -> tr("Océano", "Ocean", "Ozean", "Oceano", "Oceano", "海洋")
        "cereza" -> tr("Cereza", "Cherry", "Kirsche", "Ciliegia", "Cereja", "樱桃")
        "arena" -> tr("Arena", "Sand", "Sand", "Sabbia", "Areia", "沙色")
        else -> tr("Noche", "Night", "Nacht", "Notte", "Noite", "夜间")
    }

    fun homeName(layout: String): String = when (layout) {
        HOME_TILES -> tr("Baldosas", "Tiles", "Kacheln", "Riquadri", "Mosaico", "磁贴")
        HOME_REMOTE -> tr("Mando", "Remote", "Fernbedienung", "Telecomando", "Comando", "遥控")
        HOME_LIST -> tr("Lista", "List", "Liste", "Elenco", "Lista", "列表")
        else -> tr("Clásico", "Classic", "Klassisch", "Classico", "Clássico", "经典")
    }

    /** The style of full-screen dialogs: their own fields and switches must match a light or a dark page. */
    fun dialogTheme(): Int =
        if (c.light) android.R.style.Theme_DeviceDefault_Light_NoActionBar else android.R.style.Theme_DeviceDefault_NoActionBar

    /** Call before super.onCreate: the activity's own widgets (dialogs, fields) follow the theme. */
    fun applyTheme(activity: Activity) {
        load(activity)
        activity.setTheme(if (c.light) R.style.CompanionThemeLight else R.style.CompanionTheme)
    }

    /** System bars in the colour of the page, with dark icons on a light theme. */
    fun applyBars(activity: Activity) = applyBars(activity.window)

    /** Also for full-screen dialogs, which have their own window and would keep the system's grey bars. */
    fun applyBars(w: android.view.Window?) {
        w ?: return
        w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        w.statusBarColor = c.bg
        w.navigationBarColor = c.surface
        @Suppress("DEPRECATION")
        run {
            var flags = w.decorView.systemUiVisibility
            val lightStatus = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            val lightNav = if (Build.VERSION.SDK_INT >= 26) View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0
            flags = if (c.light) flags or lightStatus or lightNav else flags and (lightStatus or lightNav).inv()
            w.decorView.systemUiVisibility = flags
        }
    }
}
