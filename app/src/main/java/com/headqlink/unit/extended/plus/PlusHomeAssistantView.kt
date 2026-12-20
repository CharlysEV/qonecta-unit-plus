package com.headqlink.unit.extended.plus

import com.headqlink.unit.extended.InterfaceStyle

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.extended.PanelFormat
import com.headqlink.unit.extended.PanelScale
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import com.headqlink.unit.extended.PanelLook

/**
 * Pantalla **Casa (Home Assistant)** de **Qonecta Unit+**:
 * - Conexión directa a la API REST oficial de Home Assistant (`/api/states` y `/api/services/...`)
 *   con URL + Token de larga duración guardados localmente en la unidad (nunca en logs).
 * - Tarjetas táctiles 2.5K: 1 toque para luces/enchufes/wallbox/escenas y diálogo de confirmación
 *   de seguridad para puertas de garaje, persianas y cerraduras.
 * - Modo **Lovelace Web** en 1 toque para ver tu panel completo de Home Assistant directamente.
 * - Incluye **Casa DEMO interactiva** si todavía no has introducido tu servidor, para que puedas
 *   probar la interfaz desde el primer segundo.
 */
class PlusHomeAssistantView(
    context: Context,
    private val settings: Settings,
) : LinearLayout(context) {

    data class HaEntity(
        val id: String,
        val domain: String,
        val name: String,
        var state: String,
        val unit: String = "",
    ) {
        val isOn: Boolean get() = state in setOf("on", "open", "opening", "unlocked", "heat", "cool", "home")
        val needsConfirm: Boolean get() = domain in setOf("cover", "lock", "alarm_control_panel")
        fun icon(): String = when (domain) {
            "light" -> if (isOn) "💡" else "🌑"
            "switch", "input_boolean" -> if (id.contains("wallbox", true) || id.contains("carg", true)) "🔌" else "⚡"
            "cover" -> if (isOn) "🚪" else "🏠"
            "lock" -> if (isOn) "🔓" else "🔒"
            "climate" -> "🌡️"
            "scene", "script", "button" -> "✨"
            "sensor" -> "📊"
            else -> "🏡"
        }
    }

    private val sf = PanelScale.factor(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private val statusTv: TextView
    private val modeToggleBtn: TextView
    private val bodyHost: FrameLayout
    private val tilesScroll: ScrollView
    private val tilesGrid: GridLayout
    private var lovelaceWebView: WebView? = null

    private var entities: MutableList<HaEntity> = mutableListOf()
    private var showingLovelace = false
    private var compactMode = false
    private var visible = false
    private var destroyed = false

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (visible && !destroyed && isConfigured() && !showingLovelace) {
                fetchStatesAsync()
                mainHandler.postDelayed(this, 6_000L)
            }
        }
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(PanelFormat.BG)
        setPadding(u(16), u(12), u(16), u(14))
        isClickable = true

        val topBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (PanelLook.interfaceStyle) {
            topBar.setPadding(u(20), u(17), u(20), u(17))
            topBar.background = com.headqlink.unit.extended.InterfaceBackdrop(
                context, R.drawable.qc_home, u(18).toFloat(), 150)
        }
        val titleCol = LinearLayout(context).apply { orientation = VERTICAL }
        titleCol.addView(
            TextView(context).apply {
                text = InterfaceStyle.label("🏠 Home Assistant")
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 21f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            },
        )
        statusTv = TextView(context).apply {
            text = ""
            setTextColor(PanelFormat.ACCENT)
            setScaledTextSize(sf, 13.5f)
        }
        titleCol.addView(statusTv)
        topBar.addView(titleCol, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        modeToggleBtn = pillBtn("🌐 Lovelace", accent = false) { toggleLovelaceMode() }
        topBar.addView(modeToggleBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = u(8) })

        val cfgBtn = pillBtn("⚙ ${context.getString(R.string.qu_plus_ha_config)}", accent = true) { showConfigDialog() }
        topBar.addView(cfgBtn)
        addView(topBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(12) })

        bodyHost = FrameLayout(context)
        tilesScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val cols = if (resources.displayMetrics.widthPixels >= 2000) 4 else 3
        tilesGrid = GridLayout(context).apply { columnCount = cols }
        tilesScroll.addView(tilesGrid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        bodyHost.addView(tilesScroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(bodyHost, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        loadInitial()
    }

    fun setCompactMode(compact: Boolean) {
        if (compactMode == compact) return
        compactMode = compact
        val pad = if (compact) u(10) else u(16)
        setPadding(pad, u(10), pad, u(10))
        // Empty the grid first: after layout each tile holds a fixed column, and lowering columnCount
        // below it throws (crash going from full screen to split screen, #145). rebuildTiles() refills it.
        tilesGrid.removeAllViews()
        tilesGrid.columnCount = if (compact) 2 else if (resources.displayMetrics.widthPixels >= 2000) 4 else 3
        rebuildTiles()
    }

    fun onShown() {
        visible = true
        if (showingLovelace) {
            lovelaceWebView?.onResume()
            com.headqlink.unit.extended.WebViewTimers.set("ha", true, lovelaceWebView)
        } else if (isConfigured()) {
            fetchStatesAsync()
            mainHandler.removeCallbacks(pollRunnable)
            mainHandler.postDelayed(pollRunnable, 6_000L)
        }
    }

    fun onHidden() {
        visible = false
        mainHandler.removeCallbacks(pollRunnable)
        lovelaceWebView?.onPause()
        com.headqlink.unit.extended.WebViewTimers.set("ha", false, lovelaceWebView)
    }

    fun destroy() {
        destroyed = true
        visible = false
        com.headqlink.unit.extended.WebViewTimers.set("ha", false, null)
        mainHandler.removeCallbacksAndMessages(null)
        ioExecutor.shutdownNow()
        val w = lovelaceWebView ?: return
        lovelaceWebView = null
        bodyHost.removeView(w)
        runCatching {
            w.stopLoading()
            w.onPause()
            w.destroy()
        }
    }

    private fun isConfigured(): Boolean =
        settings.haUrl.startsWith("http") && settings.haToken.isNotBlank()

    private fun loadInitial() {
        if (isConfigured()) {
            statusTv.text = context.getString(R.string.qu_plus_ha_connecting)
            fetchStatesAsync()
        } else {
            statusTv.text = context.getString(R.string.qu_plus_ha_demo_hint)
            entities = DEMO_ENTITIES.map { it.copy() }.toMutableList()
            rebuildTiles()
        }
    }

    private fun toggleLovelaceMode() {
        if (!isConfigured()) {
            showConfigDialog()
            return
        }
        showingLovelace = !showingLovelace
        if (showingLovelace) {
            tilesScroll.visibility = View.GONE
            val w = ensureLovelaceWebView()
            w.visibility = View.VISIBLE
            w.onResume()
            com.headqlink.unit.extended.WebViewTimers.set("ha", true, w)
            w.loadUrl(settings.haUrl)
            modeToggleBtn.text = context.getString(R.string.qy_ha_cards)
        } else {
            lovelaceWebView?.onPause()
            lovelaceWebView?.visibility = View.GONE
            tilesScroll.visibility = View.VISIBLE
            modeToggleBtn.text = InterfaceStyle.label("🌐 Lovelace")
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureLovelaceWebView(): WebView {
        lovelaceWebView?.let { return it }
        val w = WebView(context).apply {
            setBackgroundColor(Color.parseColor("#0A0E14"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            webViewClient = WebViewClient()
        }
        lovelaceWebView = w
        bodyHost.addView(w, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return w
    }

    private fun showConfigDialog() {
        HaConfigDialog.show(context, settings, onSaved = { loadInitial() }, onDemo = {
            settings.haUrl = ""
            settings.haToken = ""
            if (showingLovelace) toggleLovelaceMode()
            loadInitial()
        })
    }

    private fun fetchStatesAsync() {
        val baseUrl = settings.haUrl.trimEnd('/')
        val token = settings.haToken
        if (!baseUrl.startsWith("http") || token.isBlank()) return
        ioExecutor.execute {
            val raw = haRequest("GET", "$baseUrl/api/states", token, null)
            val parsed = if (raw != null) parseStates(raw) else null
            mainHandler.post {
                if (destroyed) return@post
                if (parsed != null) {
                    entities = parsed.toMutableList()
                    statusTv.text = context.getString(R.string.qy_ha_connected, entities.size.toString())
                    statusTv.setTextColor(PanelFormat.ACCENT)
                    rebuildTiles()
                } else {
                    statusTv.text = context.getString(R.string.qy_ha_failed)
                    statusTv.setTextColor(PanelFormat.AMBER)
                }
            }
        }
    }

    private fun onTapEntity(e: HaEntity) {
        if (e.domain == "sensor") return
        if (e.needsConfirm) {
            com.google.android.material.dialog.MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
                .setTitle("${e.icon()} ${e.name}")
                .setMessage(context.getString(R.string.qu_plus_ha_confirm_msg, e.name))
                .setPositiveButton(android.R.string.ok) { _, _ -> executeToggle(e) }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        } else {
            executeToggle(e)
        }
    }

    private fun executeToggle(e: HaEntity) {
        if (!isConfigured()) {
            // Interacción instantánea en Casa DEMO
            e.state = when (e.domain) {
                "cover" -> if (e.isOn) "closed" else "open"
                "lock" -> if (e.isOn) "locked" else "unlocked"
                "scene" -> "activated"
                else -> if (e.isOn) "off" else "on"
            }
            rebuildTiles()
            return
        }
        val (domain, service) = serviceFor(e)
        val baseUrl = settings.haUrl.trimEnd('/')
        val token = settings.haToken
        ioExecutor.execute {
            val payload = JSONObject().put("entity_id", e.id).toString()
            haRequest("POST", "$baseUrl/api/services/$domain/$service", token, payload)
            mainHandler.postDelayed({ if (!destroyed) fetchStatesAsync() }, 450L)
        }
    }

    private fun rebuildTiles() {
        tilesGrid.removeAllViews()
        for (e in entities.take(24)) {
            val active = e.isOn
            val card = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(u(16), u(14), u(16), u(14))
                isClickable = true
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(u(18).toFloat())
                    setColor(if (active) com.headqlink.unit.extended.PanelTheme.activeRowBg() else PanelFormat.SURFACE)
                    if (!PanelLook.interfaceStyle) setStroke(u(if (active) 2 else 1).coerceAtLeast(1), if (active) PanelFormat.ACCENT else PanelFormat.OUTLINE)
                }
                setOnClickListener { onTapEntity(e) }
            }
            card.addView(
                if (PanelLook.interfaceStyle) android.widget.ImageView(context).apply {
                    val glyph = when (e.domain) {
                        "light", "cover", "lock", "climate" -> e.domain
                        "sensor" -> "chart"
                        "switch", "input_boolean" -> if (e.icon() == "🔌") "plug" else "bolt"
                        "scene", "script", "button" -> "scene"
                        else -> "home"
                    }
                    setImageDrawable(InterfaceStyle.icon(glyph, if (active) PanelFormat.ACCENT else PanelFormat.DIM))
                    layoutParams = LayoutParams(u(28), u(28))
                } else TextView(context).apply {
                    text = e.icon()
                    setScaledTextSize(sf, 26f)
                },
            )
            card.addView(
                TextView(context).apply {
                    text = e.name
                    setTextColor(PanelFormat.TEXT)
                    setScaledTextSize(sf, 16f)
                    typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(6) },
            )
            val stateLabel = when {
                e.unit.isNotBlank() -> "${e.state} ${e.unit}"
                PanelLook.interfaceStyle && com.headqlink.unit.extended.ExtendedI18n.currentLang(context) == "es" -> when (e.state) {
                    "closed" -> "Cerrado"
                    "open" -> "Abierto"
                    "locked" -> "Bloqueada"
                    "unlocked" -> "Desbloqueada"
                    "on" -> "Encendido"
                    "off" -> "Apagado"
                    "unavailable" -> "Sin conexión"
                    "listo" -> "Listo"
                    else -> e.state
                }
                else -> e.state.uppercase()
            }
            card.addView(
                TextView(context).apply {
                    text = stateLabel
                    setTextColor(if (active) PanelFormat.TAB_ACTIVE_BG else PanelFormat.FAINT)
                    setScaledTextSize(sf, 13.5f)
                    typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = u(4) },
            )
            val lp = GridLayout.LayoutParams().apply {
                width = 0
                height = u(130)
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(u(6), u(6), u(6), u(6))
            }
            tilesGrid.addView(card, lp)
        }
    }

    private fun pillBtn(label: String, accent: Boolean, onClick: () -> Unit): TextView = TextView(context).apply {
        text = InterfaceStyle.label(label)
        setTextColor(if (accent) PanelFormat.TAB_ACTIVE_TEXT else PanelFormat.TEXT)
        setScaledTextSize(sf, 14.5f)
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        setPadding(u(16), u(9), u(16), u(9))
        isClickable = true
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = PanelLook.corner(u(18).toFloat())
            if (accent) setColor(PanelFormat.TAB_ACTIVE_BG)
            else {
                setColor(PanelFormat.SURFACE_HI)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
            }
        }
        setOnClickListener { onClick() }
    }

    private fun u(v: Int): Int = (v * sf).roundToInt()

    companion object {
        private val SUPPORTED_DOMAINS = setOf("cover", "lock", "light", "switch", "climate", "scene", "script", "button", "input_boolean")

        fun serviceFor(e: HaEntity): Pair<String, String> = when (e.domain) {
            "cover" -> "cover" to if (e.isOn) "close_cover" else "open_cover"
            "lock" -> "lock" to if (e.isOn) "lock" else "unlock"
            "scene" -> "scene" to "turn_on"
            "script" -> "script" to "turn_on"
            "button" -> "button" to "press"
            else -> e.domain to "toggle"
        }

        fun parseStates(rawJson: String): List<HaEntity> {
            val arr = runCatching { JSONArray(rawJson) }.getOrNull() ?: return emptyList()
            val out = ArrayList<HaEntity>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("entity_id")
                val domain = id.substringBefore('.', "")
                if (domain !in SUPPORTED_DOMAINS) continue
                val attrs = o.optJSONObject("attributes")
                val name = attrs?.optString("friendly_name")?.ifBlank { id } ?: id
                val state = o.optString("state", "unknown")
                val unit = attrs?.optString("unit_of_measurement", "").orEmpty()
                out.add(HaEntity(id = id, domain = domain, name = name, state = state, unit = unit))
            }
            return out.sortedBy {
                when (it.domain) {
                    "cover" -> 0
                    "lock" -> 1
                    "switch" -> 2
                    "light" -> 3
                    "climate" -> 4
                    else -> 5
                }
            }
        }

        private fun haRequest(method: String, urlStr: String, token: String, body: String?): String? {
            // #162: when the request goes through the phone (Home Assistant over Tailscale), the phone trims the
            // state list to what the tiles read before sending it over Bluetooth. HA itself ignores the header.
            val headers = if (method == "GET" && urlStr.endsWith("/api/states")) {
                mapOf("Authorization" to "Bearer $token", "X-Qonecta-Compact" to "ha-states")
            } else {
                mapOf("Authorization" to "Bearer $token")
            }
            return com.headqlink.unit.bridgehost.UnitHttpBridge.request(
                urlStr = urlStr,
                method = method,
                body = body,
                contentType = "application/json",
                headers = headers,
                timeoutMs = if (com.headqlink.unit.bridgehost.UnitHttpBridge.isTailnetUrl(urlStr)) 15_000 else 7_000,
            )?.body
        }

        private val DEMO_ENTITIES = listOf(
            HaEntity("cover.puerta_garaje", "cover", "Puerta del Garaje", "closed"),
            HaEntity("switch.wallbox_c10", "switch", "Wallbox C10 (7,4 kW)", "on"),
            HaEntity("light.entrada", "light", "Luces Entrada", "on"),
            HaEntity("light.salon", "light", "Salón Principal", "off"),
            HaEntity("lock.puerta_casa", "lock", "Cerradura Casa", "locked"),
            HaEntity("climate.salon", "climate", "Clima Salón", "21.5", "°C"),
            HaEntity("scene.llegando_a_casa", "scene", "Llegando a casa", "listo"),
            HaEntity("sensor.solar_casa", "sensor", "Placas Solares", "3.4", "kW"),
        )
    }
}
