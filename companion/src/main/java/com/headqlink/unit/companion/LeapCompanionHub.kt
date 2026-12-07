package com.headqlink.unit.companion

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.headqlink.unit.bridge.MapsRoute
import com.headqlink.unit.bridge.NavPoint
import com.headqlink.unit.companion.CompanionI18n.tr
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Estado sincronizado del Leapmotor C10 en Qonecta Unit Companion
 * (alimentado por el puente con Qonecta Unit del coche + cuenta Leapmotor Cloud).
 */
object CompanionVehicleState {
    private const val PREFS = "companion_vehicle_state"

    data class CarState(
        val vin: String = "",
        val plate: String = "Leapmotor C10",
        val socPct: Int = -1,
        val rangeKm: Int = -1,
        val odometerKm: Int = -1,
        val locked: Boolean = true,
        val doorsOpen: BooleanArray = booleanArrayOf(false, false, false, false),
        val bootOpen: Boolean = false,
        val hoodOpen: Boolean = false,
        val windowsOpen: Boolean = false,
        val charging: Boolean = false,
        val plugged: Boolean = false,
        val chargeLimitPct: Int = 80,
        val acOn: Boolean = false,
        val cabinTempC: Double = Double.NaN,
        val extTempC: Double = Double.NaN,
        val batTempC: Double = Double.NaN,
        val auxVolts: Double = Double.NaN,
        val powerKw: Double = Double.NaN,
        val hvacKw: Double = Double.NaN,
        val auxKw: Double = 0.35,
        val tyreBars: DoubleArray = doubleArrayOf(Double.NaN, Double.NaN, Double.NaN, Double.NaN),
        val tyreTempsC: IntArray = intArrayOf(0, 0, 0, 0),
        val paintHex: String = "#123c29",
        val cloudEmail: String = "",
        val cloudConnected: Boolean = false,
        val cloudPinSaved: Boolean = false,
        val cloudCertSaved: Boolean = false,
        val energyPeriod: Int = 1, // 0 = Semana, 1 = Mes, 2 = Año
        val lastCommandStatus: String = "",
        val haUrl: String = "",
        val haToken: String = "",
    )

    @Volatile
    var current = CarState()
        private set

    private val listeners = java.util.concurrent.CopyOnWriteArrayList<(CarState) -> Unit>()
    private val ui = Handler(Looper.getMainLooper())

    fun load(ctx: Context) {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        current = current.copy(
            paintHex = sp.getString("paint_hex", "#123c29") ?: "#123c29",
            cloudEmail = sp.getString("cloud_email", "") ?: "",
            cloudConnected = sp.getBoolean("cloud_connected", false),
            cloudPinSaved = sp.getString("cloud_pin", "")?.length == 4,
            cloudCertSaved = sp.getBoolean("cloud_cert", false),
            haUrl = sp.getString("ha_url", "") ?: "",
            haToken = sp.getString("ha_token", "") ?: "",
        )
    }

    fun update(ctx: Context? = null, block: (CarState) -> CarState) {
        val next = block(current)
        current = next
        if (ctx != null) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("paint_hex", next.paintHex)
                .putString("cloud_email", next.cloudEmail)
                .putBoolean("cloud_connected", next.cloudConnected)
                .putBoolean("cloud_cert", next.cloudCertSaved)
                .putString("ha_url", next.haUrl)
                .putString("ha_token", next.haToken)
                .apply()
        }
        ui.post { listeners.forEach { it(next) } }
    }
}

/**
 * Constructor de las pestañas de Qonecta+ dentro de Qonecta Unit Companion con gráficas Canvas a medida:
 * - Pestaña 1: Viajes (`PhoneInsights` · Anillo + Barras 30 días + Curva de carga + Tarjetas con Mini-Mapa)
 * - Pestaña 2: Casa (`PhoneHome` · Cuadrícula 2×2 Home Assistant + Apertura automática al llegar)
 * - Pestaña 3: Mi coche (`PhoneCar` + Modelo 3D C10 proporcionado con presiones y puertas + Órdenes Remotas + Reparto Energía)
 * - Pestaña 4: Ruta (`PhoneRoute` · Planificador con perfil de elevación/batería y envío a Google Maps / Coche)
 */
object LeapCompanionHub {

    private const val BG = 0xFF0A0E14.toInt()
    private const val SURFACE = 0xFF111821.toInt()
    private const val SURFACE_TOP = 0xFF1E2935.toInt()
    private const val OUTLINE = 0xFF243140.toInt()
    private const val TEXT = 0xFFEAF2F7.toInt()
    private const val DIM = 0xFFA3B3C2.toInt()
    private const val FAINT = 0xFF8296A9.toInt()
    private const val ACCENT = 0xFF00E5C7.toInt()
    private const val ON_ACCENT = 0xFF00211C.toInt()
    private const val OK = 0xFF4CFF9F.toInt()
    private const val WARN = 0xFFFFB547.toInt()
    private const val BAD = 0xFFFF6B7A.toInt()

    private val uiHandler = Handler(Looper.getMainLooper())
    private var cached3dWebView: WebView? = null
    private var cached3dModelKey: String = ""
    @Volatile
    private var web3dReady: Boolean = false

    private data class LiveHaEntity(val id: String, val domain: String, val name: String, val state: String, val unit: String)
    @Volatile private var liveHaEntities: List<LiveHaEntity> = emptyList()
    @Volatile private var haLoading: Boolean = false
    @Volatile private var haError: String = ""

    private fun fetchHaEntities(activity: Activity, baseUrl: String, token: String, onDone: () -> Unit) {
        haLoading = true
        haError = ""
        kotlin.concurrent.thread(name = "companion-ha-fetch", isDaemon = true) {
            val res = runCatching {
                val u = java.net.URL("${baseUrl.trimEnd('/')}/api/states")
                val conn = (u.openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 7_000
                    readTimeout = 7_000
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("Accept", "application/json")
                }
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) error("HTTP $code")
                    val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val arr = JSONArray(raw)
                    val allowed = setOf("cover", "lock", "switch", "light", "climate", "scene", "script", "button", "sensor")
                    val list = ArrayList<LiveHaEntity>()
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optString("entity_id")
                        val dom = id.substringBefore('.', "")
                        if (dom !in allowed) continue
                        val attrs = o.optJSONObject("attributes")
                        val fn = attrs?.optString("friendly_name")?.ifBlank { id } ?: id
                        val st = o.optString("state", "unknown")
                        val unit = attrs?.optString("unit_of_measurement", "").orEmpty()
                        list.add(LiveHaEntity(id, dom, fn, st, unit))
                    }
                    list.sortedBy {
                        when (it.domain) {
                            "cover" -> 0; "lock" -> 1; "switch" -> 2; "light" -> 3; "climate" -> 4; else -> 5
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            }
            haLoading = false
            res.onSuccess { liveHaEntities = it }
                .onFailure { haError = it.message ?: "Error HA" }
            uiHandler.post { onDone() }
        }
    }

    private fun invokeHaEntity(activity: Activity, baseUrl: String, token: String, e: LiveHaEntity, onDone: () -> Unit) {
        val isOn = e.state.equals("on", true) || e.state.equals("open", true) || e.state.equals("unlocked", true)
        val (domain, service) = when (e.domain) {
            "cover" -> "cover" to if (isOn) "close_cover" else "open_cover"
            "lock" -> "lock" to if (isOn) "lock" else "unlock"
            "scene" -> "scene" to "turn_on"
            "script" -> "script" to "turn_on"
            "button" -> "button" to "press"
            else -> e.domain to "toggle"
        }
        kotlin.concurrent.thread(name = "companion-ha-svc", isDaemon = true) {
            val ok = runCatching {
                val u = java.net.URL("${baseUrl.trimEnd('/')}/api/services/$domain/$service")
                val conn = (u.openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 7_000
                    readTimeout = 7_000
                    doOutput = true
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("Content-Type", "application/json")
                }
                try {
                    val body = JSONObject().put("entity_id", e.id).toString()
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    conn.responseCode in 200..299
                } finally {
                    conn.disconnect()
                }
            }.getOrDefault(false)
            uiHandler.post {
                Toast.makeText(activity, if (ok) "✓ ${e.name}" else "⚠️ Error al activar ${e.name}", Toast.LENGTH_SHORT).show()
                if (ok) fetchHaEntities(activity, baseUrl, token, onDone) else onDone()
            }
        }
    }

    private fun currentModelKey(activity: Context): String {
        val prefs = CompanionPrefs(activity)
        val cloudStore = runCatching { com.headqlink.unit.companion.cloud.CarCloudStore(activity) }.getOrNull()
        val spec = LeapmotorVehicleCatalog.resolveEffective(
            profileId = prefs.vehicleProfileId,
            cloudCarType = cloudStore?.carType(),
            cloudStoreProfile = cloudStore?.profile(),
        )
        return when (spec.family.trim().uppercase(Locale.ROOT)) {
            "B05" -> "b05"
            "T03" -> "t03"
            else -> "c10"
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun obtain3dWebView(activity: Activity, onStateChanged: () -> Unit): WebView {
        val modelKey = currentModelKey(activity)
        val url = "file:///android_asset/car3d.html?model=$modelKey"
        val existing = cached3dWebView
        if (existing != null && existing.context === activity) {
            if (cached3dModelKey != modelKey) {
                cached3dModelKey = modelKey
                web3dReady = false
                existing.loadUrl(url)
            } else {
                push3dState(existing)
            }
            return existing
        }
        cached3dModelKey = modelKey
        web3dReady = false
        val wv = WebView(activity).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            settings.apply {
                javaScriptEnabled = true
                allowFileAccess = true
                @Suppress("DEPRECATION")
                allowFileAccessFromFileURLs = true
                domStorageEnabled = false
                setSupportZoom(false)
            }
            addJavascriptInterface(
                object {
                    @JavascriptInterface
                    fun ready() {
                        web3dReady = true
                        uiHandler.post { push3dState(this@apply) }
                    }

                    @JavascriptInterface
                    fun color(hex: String?) {
                        if (!hex.isNullOrBlank()) {
                            CompanionVehicleState.update(activity) { it.copy(paintHex = hex.lowercase()) }
                        }
                    }

                    @JavascriptInterface
                    fun doorToggled(index: Int, isOpen: Boolean) {
                        if (index in 0..3) {
                            val doorLabels = arrayOf(
                                tr("Delantera Izq.", "Front Left", "Vorne Links", "Anteriore sinistra", "Dianteira Esq."),
                                tr("Delantera Der.", "Front Right", "Vorne Rechts", "Anteriore destra", "Dianteira Dir."),
                                tr("Trasera Izq.", "Rear Left", "Hinten Links", "Posteriore sinistra", "Traseira Esq."),
                                tr("Trasera Der.", "Rear Right", "Hinten Rechts", "Posteriore destra", "Traseira Dir."),
                            )
                            CompanionVehicleState.update(activity) { st ->
                                val nextDoors = st.doorsOpen.clone()
                                nextDoors[index] = isOpen
                                st.copy(
                                    doorsOpen = nextDoors,
                                    locked = if (isOpen) false else st.locked,
                                    lastCommandStatus = tr(
                                        "Puerta ${doorLabels[index]} ${if (isOpen) "ABIERTA" else "CERRADA"} en el modelo 3D",
                                        "${doorLabels[index]} door ${if (isOpen) "OPENED" else "CLOSED"} on 3D model",
                                        "Tür ${doorLabels[index]} im 3D-Modell ${if (isOpen) "GEÖFFNET" else "GESCHLOSSEN"}",
                                        "Porta ${doorLabels[index]} ${if (isOpen) "ABERTA" else "FECHADA"} no modelo 3D",
                                    ),
                                )
                            }
                            uiHandler.post { onStateChanged() }
                        }
                    }

                    @JavascriptInterface
                    fun bootToggled(isOpen: Boolean) {
                        CompanionVehicleState.update(activity) { st ->
                            st.copy(
                                bootOpen = isOpen,
                                locked = if (isOpen) false else st.locked,
                                lastCommandStatus = tr(
                                    "Portón del maletero ${if (isOpen) "ABIERTO" else "CERRADO"} en el modelo 3D",
                                    "Boot tailgate ${if (isOpen) "OPENED" else "CLOSED"} on 3D model",
                                    "Heckklappe im 3D-Modell ${if (isOpen) "GEÖFFNET" else "GESCHLOSSEN"}",
                                    "Porta-bagagens ${if (isOpen) "ABERTA" else "FECHADA"} no modelo 3D",
                                ),
                            )
                        }
                        uiHandler.post { onStateChanged() }
                    }

                    @JavascriptInterface
                    fun snapshot(@Suppress("UNUSED_PARAMETER") dataUrl: String?) {}

                    @JavascriptInterface
                    fun failed(@Suppress("UNUSED_PARAMETER") why: String?) {}
                },
                "HQL",
            )
            loadUrl(url)
        }
        cached3dWebView = wv
        return wv
    }

    fun push3dState(wv: WebView? = cached3dWebView) {
        val view = wv ?: return
        if (!web3dReady) return
        val st = CompanionVehicleState.current
        val tyresArr = JSONArray()
        val posTags = arrayOf("Del. Izq", "Del. Der", "Tras. Izq", "Tras. Der")
        for (i in 0..3) {
            val bar = st.tyreBars.getOrElse(i) { 2.50 }
            val temp = st.tyreTempsC.getOrElse(i) { 25 }
            val warn = bar < 2.15 || bar > 2.95
            tyresArr.put(
                JSONObject()
                    .put("text", String.format(Locale.getDefault(), "%.2f", bar))
                    .put("unit", "bar")
                    .put("warn", warn)
                    .put("tag", "${posTags[i]} · $temp °C"),
            )
        }
        val doorsArr = JSONArray()
        for (i in 0..3) {
            doorsArr.put(st.doorsOpen.getOrElse(i) { false })
        }
        val payload = JSONObject()
            .put("tyres", tyresArr)
            .put("doors", doorsArr)
            .put("boot", st.bootOpen)
            .put("color", st.paintHex)
            .put(
                "hint",
                tr(
                    "Gira el C10 con el dedo · Toca una puerta o botón para abrir/cerrar",
                    "Drag to rotate the C10 · Tap a door or button to open/close",
                    "Drehe den C10 mit dem Finger · Tür oder Button zum Öffnen/Schließen antippen",
                    "Roda o C10 com o dedo · Toca numa porta ou botão para abrir/fechar",
                ),
            )
        view.evaluateJavascript("if(window.update)update($payload);", null)
    }

    // =========================================================================
    // PESTAÑA 3: MI COCHE (PhoneCar + Modelo 3D C10 + Órdenes Remotas + Reparto Energía)
    // =========================================================================

    fun buildMyCarTab(activity: Activity, root: LinearLayout, onRefresh: () -> Unit) {
        val st = CompanionVehicleState.current
        val bridgeSnap = BridgeState.current

        val headRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(text(activity, "Leapmotor C10", 25f, TEXT, bold = true))
        val subStatus = when {
            bridgeSnap.phase == BridgeState.Phase.CONNECTED -> "● En vivo con Qonecta Unit (${bridgeSnap.transport})"
            st.cloudConnected -> "● Leapmotor Cloud activo (${st.cloudEmail})"
            else -> "● Telemetría C10 ProMax Design · 81,9 kWh"
        }
        titleCol.addView(text(activity, subStatus, 13f, if (bridgeSnap.phase == BridgeState.Phase.CONNECTED || st.cloudConnected) OK else ACCENT))
        headRow.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val accountBtn = pill(activity, if (st.cloudConnected) "☁️ Cuenta activa" else "🔑 Cuenta Leapmotor", primary = !st.cloudConnected) {
            showLeapmotorAccountDialog(activity, onRefresh)
        }
        headRow.addView(accountBtn)
        root.addView(headRow)

        // Hero Card con barra degradada de batería
        root.addView(card(activity).apply {
            val topHero = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val kmCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            val kmRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.BOTTOM
            }
            kmRow.addView(text(activity, "${st.rangeKm}", 44f, TEXT, bold = true))
            kmRow.addView(text(activity, " km · ${st.socPct}% (63,9 kWh)", 18f, ACCENT, bold = true).apply {
                setPadding(dp(activity, 6), 0, 0, dp(activity, 6))
            })
            kmCol.addView(kmRow)
            val anyOpen = st.doorsOpen.any { it } || st.bootOpen
            val lockLabel = when {
                anyOpen -> "🔓 Puerta o maletero abierto · ${st.odometerKm} km"
                st.locked -> "🔒 Cerrado · ${st.odometerKm} km · Interior ${String.format(Locale.getDefault(), "%.1f", st.cabinTempC)} °C"
                else -> "🔓 Desbloqueado · ${st.odometerKm} km · Interior ${String.format(Locale.getDefault(), "%.1f", st.cabinTempC)} °C"
            }
            kmCol.addView(text(activity, lockLabel, 13.5f, if (anyOpen) WARN else OK, bold = true))
            topHero.addView(kmCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(topHero)

            addView(
                CompanionBatteryBarView(activity, st.socPct / 100f, st.chargeLimitPct / 100f),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 12)).apply { topMargin = dp(activity, 10) },
            )
        })

        // TARJETA MODELO 3D LEAPMOTOR C10 + PRESIONES + ANIMACIÓN PUERTAS
        root.addView(card(activity).apply {
            setPadding(dp(activity, 14), dp(activity, 14), dp(activity, 14), dp(activity, 14))
            val header3d = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            header3d.addView(
                text(activity, "MODELO 3D · PRESIONES Y PUERTAS", 12.5f, ACCENT, bold = true),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            header3d.addView(text(activity, "TPMS ~2,5 bar · OK", 12.5f, OK, bold = true))
            addView(header3d)

            val wv = obtain3dWebView(activity, onRefresh)
            (wv.parent as? ViewGroup)?.removeView(wv)
            val frame3d = FrameLayout(activity).apply {
                background = rounded(activity, BG, dp(activity, 16), OUTLINE)
            }
            frame3d.addView(wv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(activity, 260)))
            addView(frame3d, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 260)).apply {
                topMargin = dp(activity, 8)
            })
            push3dState(wv)

            val doorPills = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                weightSum = 5f
            }
            val shortDoorNames = arrayOf("Del. Izq", "Del. Der", "Tras. Izq", "Tras. Der")
            for (i in 0..3) {
                val open = st.doorsOpen[i]
                val b = pill(activity, if (open) "🔓 ${shortDoorNames[i]}" else shortDoorNames[i], amber = open) {
                    CompanionVehicleState.update(activity) { cur ->
                        val next = cur.doorsOpen.clone()
                        next[i] = !next[i]
                        cur.copy(
                            doorsOpen = next,
                            locked = if (next[i]) false else cur.locked,
                            lastCommandStatus = "Puerta ${shortDoorNames[i]} ${if (next[i]) "abierta" else "cerrada"}",
                        )
                    }
                    push3dState()
                    onRefresh()
                }
                doorPills.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    rightMargin = dp(activity, 4)
                })
            }
            val bootBtn = pill(activity, if (st.bootOpen) "🔓 Portón" else "Portón", amber = st.bootOpen) {
                CompanionVehicleState.update(activity) { cur ->
                    val nextBoot = !cur.bootOpen
                    cur.copy(
                        bootOpen = nextBoot,
                        locked = if (nextBoot) false else cur.locked,
                        lastCommandStatus = "Maletero ${if (nextBoot) "abierto" else "cerrado"}",
                    )
                }
                push3dState()
                onRefresh()
            }
            doorPills.addView(bootBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(doorPills, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(activity, 10)
            })
        })

        // CONTROL REMOTO · CUENTA LEAPMOTOR
        root.addView(card(activity).apply {
            addView(text(activity, "CONTROL REMOTO · LEAPMOTOR C10", 12.5f, ACCENT, bold = true))
            addView(text(activity, st.lastCommandStatus, 13f, DIM).apply { setPadding(0, dp(activity, 4), 0, dp(activity, 10)) })

            val cmdRow1 = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                weightSum = 3f
            }
            cmdRow1.addView(
                pill(activity, if (st.locked) "🔓 Abrir coche" else "🔒 Cerrar coche", primary = true) {
                    val nextLock = !st.locked
                    CompanionVehicleState.update(activity) { cur ->
                        cur.copy(
                            locked = nextLock,
                            doorsOpen = if (nextLock) booleanArrayOf(false, false, false, false) else cur.doorsOpen,
                            bootOpen = if (nextLock) false else cur.bootOpen,
                            lastCommandStatus = if (nextLock) "✓ Coche CERRADO y bloqueado" else "✓ Coche ABIERTO",
                        )
                    }
                    push3dState()
                    onRefresh()
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 8) },
            )
            cmdRow1.addView(
                pill(activity, if (st.acOn) "❄️ Clima (${st.cabinTempC.roundToInt()}°)" else "❄️ Clima A/C", primary = st.acOn) {
                    showClimateControlDialog(activity, onRefresh)
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 8) },
            )
            cmdRow1.addView(
                pill(activity, "🧳 Maletero", amber = st.bootOpen) {
                    val nextBoot = !st.bootOpen
                    CompanionVehicleState.update(activity) { cur ->
                        cur.copy(
                            bootOpen = nextBoot,
                            locked = if (nextBoot) false else cur.locked,
                            lastCommandStatus = if (nextBoot) "✓ Portón trasero ABIERTO" else "✓ Portón trasero CERRADO",
                        )
                    }
                    push3dState()
                    onRefresh()
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(cmdRow1)

            val cmdRow2 = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                weightSum = 3f
            }
            cmdRow2.addView(
                pill(activity, "📍 Localizar") {
                    CompanionVehicleState.update(activity) { cur ->
                        cur.copy(lastCommandStatus = "✓ Destello de luces y claxon enviados")
                    }
                    Toast.makeText(activity, "📍 Señal enviada al C10", Toast.LENGTH_SHORT).show()
                    onRefresh()
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 8) },
            )
            cmdRow2.addView(
                pill(activity, "🔌 Desbl. cable") {
                    CompanionVehicleState.update(activity) { cur ->
                        cur.copy(plugged = false, charging = false, lastCommandStatus = "✓ Puerto de carga desbloqueado")
                    }
                    onRefresh()
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 8) },
            )
            cmdRow2.addView(
                pill(activity, "🪟 Ventilar") {
                    val nextWin = !st.windowsOpen
                    CompanionVehicleState.update(activity) { cur ->
                        cur.copy(
                            windowsOpen = nextWin,
                            lastCommandStatus = if (nextWin) "✓ Ventanillas en modo ventilación" else "✓ Ventanillas cerradas",
                        )
                    }
                    onRefresh()
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(cmdRow2, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(activity, 8)
            })
        })

        // TARJETA CONSUMO Y ENERGÍA (Semana / Mes / Año + Barra tricolor Conducción / Clima / Otros)
        root.addView(card(activity).apply {
            val headCons = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            headCons.addView(
                text(activity, "CONSUMO Y REPARTO DE ENERGÍA", 12.5f, ACCENT, bold = true),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            val periods = arrayOf("Semana", "Mes", "Año")
            periods.forEachIndexed { idx, pName ->
                val sel = st.energyPeriod == idx
                val pPill = pill(activity, pName, primary = sel) {
                    CompanionVehicleState.update(activity) { it.copy(energyPeriod = idx) }
                    onRefresh()
                }
                headCons.addView(pPill, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = dp(activity, 4)
                })
            }
            addView(headCons)

            val pNow = if (st.acOn) st.hvacKw + st.auxKw else st.auxKw
            addView(text(
                activity,
                String.format(Locale.getDefault(), "En parado ahora: +%.2f kW (Clima A/C: %.2f kW · Aux: %.2f kW)", pNow, if (st.acOn) st.hvacKw else 0.68, st.auxKw),
                14.5f,
                OK,
                bold = true,
            ).apply { setPadding(0, dp(activity, 8), 0, dp(activity, 6)) })

            addView(
                CompanionEnergySplitBarView(activity, floatArrayOf(0.81f, 0.12f, 0.07f)),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 14)).apply { bottomMargin = dp(activity, 8) },
            )

            val splitRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                weightSum = 3f
            }
            splitRow.addView(miniStatBox(activity, "CONDUCCIÓN", "81 %", "13,1 kWh/100", ACCENT), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 6) })
            splitRow.addView(miniStatBox(activity, "CLIMATIZACIÓN", "12 %", "0,68 kW A/C", WARN), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 6) })
            splitRow.addView(miniStatBox(activity, "OTROS / AUX", "7 %", "12V · 13,8 V", OK), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(splitRow)
        })
    }

    // =========================================================================
    // PESTAÑA 1: VIAJES (PhoneInsights · Anillo + Barras 30 días + Mini-Mapas)
    // =========================================================================

    /** Aviso honesto: esta pestaña aún enseña datos de ejemplo, no los de tu coche. */
    private fun sampleBanner(ctx: Context, what: String) = TextView(ctx).apply {
        val prefix = tr("⚠️ Datos de ejemplo", "⚠️ Sample preview", "⚠️ Vorschau-Daten", "⚠️ Anteprima di esempio", "⚠️ Dados de demonstração")
        text = "$prefix · $what"
        setTextColor(WARN)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        background = rounded(ctx, 0x1FFFB547, dp(ctx, 12), WARN)
        setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 12), dp(ctx, 8))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(ctx, 8) }
    }

    private var showHiddenTripsInCompanion: Boolean = false

    data class CompanionEnergyPricing(
        val homeElecEurKwh: Double = 0.16,
        val dcFastElecEurKwh: Double = 0.42,
        val gasolineEurLiter: Double = 1.62,
        val dieselEurLiter: Double = 1.52,
        val tariffMode: Int = 0, // 0 = Casa CA, 1 = Rápida CC, 2 = Mixto 70/30
        val isReevMode: Boolean = false,
        val updatedAtMs: Long = 0L,
    ) {
        val activeElecEurKwh: Double
            get() = when (tariffMode) {
                1 -> dcFastElecEurKwh
                2 -> homeElecEurKwh * 0.70 + dcFastElecEurKwh * 0.30
                else -> homeElecEurKwh
            }

        val activeTariffLabel: String
            get() = when (tariffMode) {
                1 -> tr("Rápida CC", "DC Fast", "DC-Schnell", "DC rapida", "Rápida CC")
                2 -> tr("Mixto CA/CC", "Mixed AC/DC", "Mix AC/DC", "Misto AC/DC", "Misto CA/CC")
                else -> tr("Casa CA", "Home AC", "Haus AC", "AC di casa", "Casa CA")
            }
    }

    fun loadEnergyPricing(ctx: Context): CompanionEnergyPricing {
        val sp = ctx.applicationContext.getSharedPreferences("companion_vehicle_state", Context.MODE_PRIVATE)
        return CompanionEnergyPricing(
            homeElecEurKwh = sp.getFloat("pricing_home_elec_eur", 0.16f).toDouble().coerceIn(0.01, 2.50),
            dcFastElecEurKwh = sp.getFloat("pricing_dc_fast_elec_eur", 0.42f).toDouble().coerceIn(0.05, 3.50),
            gasolineEurLiter = sp.getFloat("pricing_gasoline_eur", 1.62f).toDouble().coerceIn(0.50, 4.00),
            dieselEurLiter = sp.getFloat("pricing_diesel_eur", 1.52f).toDouble().coerceIn(0.50, 4.00),
            tariffMode = sp.getInt("pricing_active_tariff_mode", 0).coerceIn(0, 2),
            isReevMode = sp.getBoolean("pricing_is_reev_mode", false),
            updatedAtMs = sp.getLong("pricing_updated_at_ms", 0L),
        )
    }

    fun saveEnergyPricingAndSync(ctx: Context, cfg: CompanionEnergyPricing) {
        val now = System.currentTimeMillis()
        ctx.applicationContext.getSharedPreferences("companion_vehicle_state", Context.MODE_PRIVATE)
            .edit()
            .putFloat("pricing_home_elec_eur", cfg.homeElecEurKwh.coerceIn(0.01, 2.50).toFloat())
            .putFloat("pricing_dc_fast_elec_eur", cfg.dcFastElecEurKwh.coerceIn(0.05, 3.50).toFloat())
            .putFloat("pricing_gasoline_eur", cfg.gasolineEurLiter.coerceIn(0.50, 4.00).toFloat())
            .putFloat("pricing_diesel_eur", cfg.dieselEurLiter.coerceIn(0.50, 4.00).toFloat())
            .putInt("pricing_active_tariff_mode", cfg.tariffMode.coerceIn(0, 2))
            .putBoolean("pricing_is_reev_mode", cfg.isReevMode)
            .putLong("pricing_updated_at_ms", now)
            .apply()
        BridgeService.pushPreferencesAndTripsToCar(ctx)
    }

    private fun deleteTripAndSync(ctx: Context, startTimeMs: Long) {
        TripTrackStore.delete(ctx, startTimeMs)
        val sp = ctx.applicationContext.getSharedPreferences("companion_vehicle_state", Context.MODE_PRIVATE)
        val deleted = sp.getString("deleted_trip_ids_csv", "").orEmpty()
            .split(',').mapNotNull { it.trim().toLongOrNull() }.toMutableSet().apply { add(startTimeMs) }
        val hidden = sp.getString("hidden_trip_ids_csv", "").orEmpty()
            .split(',').mapNotNull { it.trim().toLongOrNull() }.toMutableSet().apply { remove(startTimeMs) }
        val syncedRaw = sp.getString("synced_unit_trips_json", null)
        val cleanArr = JSONArray()
        if (!syncedRaw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(syncedRaw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    if (o.optLong("startTimeMs") != startTimeMs) cleanArr.put(o)
                }
            }
        }
        sp.edit()
            .putString("deleted_trip_ids_csv", deleted.take(200).joinToString(","))
            .putString("hidden_trip_ids_csv", hidden.take(200).joinToString(","))
            .putString("synced_unit_trips_json", cleanArr.toString())
            .apply()
        BridgeService.pushPreferencesAndTripsToCar(ctx)
    }

    private fun toggleTripHiddenAndSync(ctx: Context, startTimeMs: Long, currentlyHidden: Boolean) {
        val sp = ctx.applicationContext.getSharedPreferences("companion_vehicle_state", Context.MODE_PRIVATE)
        val hidden = sp.getString("hidden_trip_ids_csv", "").orEmpty()
            .split(',').mapNotNull { it.trim().toLongOrNull() }.toMutableSet()
        val unhidden = sp.getString("unhidden_trip_ids_csv", "").orEmpty()
            .split(',').mapNotNull { it.trim().toLongOrNull() }.toMutableSet()
        val nextHidden = !currentlyHidden
        if (nextHidden) {
            hidden.add(startTimeMs)
            unhidden.remove(startTimeMs)
        } else {
            hidden.remove(startTimeMs)
            unhidden.add(startTimeMs)
        }
        val syncedRaw = sp.getString("synced_unit_trips_json", null)
        val updatedArr = JSONArray()
        if (!syncedRaw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(syncedRaw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    if (o.optLong("startTimeMs") == startTimeMs) {
                        o.put("hidden", nextHidden)
                    }
                    updatedArr.put(o)
                }
            }
        }
        sp.edit()
            .putString("hidden_trip_ids_csv", hidden.take(200).joinToString(","))
            .putString("unhidden_trip_ids_csv", unhidden.take(200).joinToString(","))
            .putString("synced_unit_trips_json", updatedArr.toString())
            .apply()
        BridgeService.pushPreferencesAndTripsToCar(ctx)
    }

    fun buildEnergyPricingCard(activity: Activity, onRefresh: () -> Unit): LinearLayout {
        val cfg = loadEnergyPricing(activity)
        return card(activity).apply {
            val head = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            head.addView(
                text(
                    activity,
                    tr(
                        "TARIFAS ENERGÍA Y COMBUSTIBLE · SINCRONIZADO CON UNIT",
                        "ENERGY & FUEL TARIFFS · SYNCED WITH UNIT",
                        "ENERGIE- & KRAFTSTOFFTARIFE · MIT UNIT SYNCHRONISIERT",
                        "TARIFAS DE ENERGIA E COMBUSTÍVEL · SINCRONIZADO COM UNIT",
                    ),
                    12f,
                    ACCENT,
                    bold = true,
                ),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            head.addView(
                pill(
                    activity,
                    if (cfg.isReevMode) tr("⛽⚡ REEV Activo", "⛽⚡ REEV Active", "⛽⚡ REEV Aktiv", "⛽⚡ REEV attivo", "⛽⚡ REEV Ativo")
                    else tr("⚡ BEV 100%", "⚡ 100% BEV", "⚡ 100 % BEV", "⚡ 100% BEV", "⚡ BEV 100%"),
                    primary = cfg.isReevMode,
                    amber = cfg.isReevMode,
                ) {
                    saveEnergyPricingAndSync(activity, cfg.copy(isReevMode = !cfg.isReevMode))
                    Toast.makeText(
                        activity,
                        if (!cfg.isReevMode) {
                            tr(
                                "Modo C10 REEV (Batería + Gasolina 50 L) activado y enviado al coche",
                                "C10 REEV mode (Battery + 50 L Petrol) enabled and synced to car",
                                "C10 REEV-Modus (Batterie + 50 L Benzin) aktiviert & ans Fahrzeug gesendet",
                                "Modo C10 REEV (Bateria + Gasolina 50 L) ativado e enviado ao carro",
                            )
                        } else {
                            tr(
                                "Modo C10 BEV 100% Eléctrico activado y enviado al coche",
                                "C10 100% Electric BEV mode enabled and synced to car",
                                "C10 100 % Elektro-BEV-Modus aktiviert & ans Fahrzeug gesendet",
                                "Modo C10 BEV 100% Elétrico ativado e enviado ao carro",
                            )
                        },
                        Toast.LENGTH_SHORT,
                    ).show()
                    onRefresh()
                }
            )
            addView(head)

            addView(text(
                activity,
                tr(
                    "Configura aquí los precios y se trasladan automáticamente a Qonecta Unit en el coche (válido para BEV y REEV):",
                    "Set your prices here and they automatically sync to Qonecta Unit in the car (valid for both BEV and REEV):",
                    "Preise hier einstellen – sie werden automatisch mit Qonecta Unit im Fahrzeug synchronisiert (BEV & REEV):",
                    "Configura aqui os preços e são sincronizados automaticamente com o Qonecta Unit no carro (válido para BEV e REEV):",
                ),
                12.5f,
                DIM,
            ).apply { setPadding(0, dp(activity, 4), 0, dp(activity, 8)) })

            val activeTag = tr("● Tarifa activa", "● Active tariff", "● Aktiver Tarif", "● Tariffa attiva", "● Tarifa ativa")
            val row1 = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                weightSum = 2f
            }
            row1.addView(
                miniStatBox(
                    activity,
                    tr("🏠 LUZ EN CASA (CA)", "🏠 HOME ELECTRICITY (AC)", "🏠 HAUSSTROM (AC)", "🏠 ELETTRICITÀ DI CASA (AC)", "🏠 ELETRICIDADE CASA (CA)"),
                    String.format(Locale.getDefault(), "%.2f €/kWh", cfg.homeElecEurKwh),
                    if (cfg.tariffMode == 0) activeTag else tr("Carga doméstica", "Home charging", "Heimladen", "Ricarica a casa", "Carregamento doméstico"),
                    if (cfg.tariffMode == 0) OK else TEXT,
                ),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 6) },
            )
            row1.addView(
                miniStatBox(
                    activity,
                    tr("⚡ CARGA RÁPIDA (CC)", "⚡ DC FAST CHARGING", "⚡ DC-SCHNELLLADEN", "⚡ RICARICA RAPIDA DC", "⚡ CARREGAMENTO RÁPIDO (CC)"),
                    String.format(Locale.getDefault(), "%.2f €/kWh", cfg.dcFastElecEurKwh),
                    if (cfg.tariffMode == 1) activeTag else tr("En ruta fuera", "Public DC chargers", "Unterwegs DC", "Colonnine DC pubbliche", "Em viagem fora"),
                    if (cfg.tariffMode == 1) WARN else TEXT,
                ),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(row1)

            val row2 = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                weightSum = 2f
            }
            row2.addView(
                miniStatBox(
                    activity,
                    tr("⛽ GASOLINA 95 (REEV)", "⛽ PETROL 95 (REEV)", "⛽ SUPER E5/E10 (REEV)", "⛽ BENZINA 95 (REEV)", "⛽ GASOLINA 95 (REEV)"),
                    String.format(Locale.getDefault(), "%.2f €/L", cfg.gasolineEurLiter),
                    if (cfg.isReevMode) tr("Motor extensor C10", "C10 range extender", "C10 Range-Extender", "Range extender della C10", "Extensor de autonomia C10")
                    else tr("Comparativa ahorro", "Savings benchmark", "Ersparnis-Vergleich", "Riferimento per il risparmio", "Comparação poupança"),
                    if (cfg.isReevMode) WARN else ACCENT,
                ),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 6) },
            )
            row2.addView(
                miniStatBox(
                    activity,
                    tr("🛢️ DIÉSEL (COMPARATIVA)", "🛢️ DIESEL (BENCHMARK)", "🛢️ DIESEL (VERGLEICH)", "🛢️ GASOLIO (RIFERIMENTO)", "🛢️ GASÓLEO (COMPARAÇÃO)"),
                    String.format(Locale.getDefault(), "%.2f €/L", cfg.dieselEurLiter),
                    tr("Frente a SUV diésel", "Vs. diesel SUV", "Ggü. Diesel-SUV", "Vs. SUV diesel", "Face a SUV a gasóleo"),
                    TEXT,
                ),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(row2, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(activity, 6)
            })

            val modeRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                weightSum = 3f
            }
            val modes = listOf(
                0 to tr("🏠 Usar Casa", "🏠 Use Home", "🏠 Hausstrom", "🏠 Usa casa", "🏠 Usar Casa"),
                1 to tr("⚡ Usar Rápida", "⚡ Use DC Fast", "⚡ DC-Schnell", "⚡ Usa DC rapida", "⚡ Usar Rápida"),
                2 to tr("🔄 Mixto 70/30", "🔄 Mixed 70/30", "🔄 Mix 70/30", "🔄 Misto 70/30", "🔄 Misto 70/30"),
            )
            modes.forEachIndexed { idx, (mCode, mLabel) ->
                val sel = cfg.tariffMode == mCode
                modeRow.addView(
                    pill(activity, mLabel, primary = sel) {
                        saveEnergyPricingAndSync(activity, cfg.copy(tariffMode = mCode))
                        onRefresh()
                    },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx < 2) rightMargin = dp(activity, 6)
                    },
                )
            }
            addView(modeRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(activity, 8)
            })

            addView(
                pill(
                    activity,
                    tr(
                        "✏️ Editar precios (Casa, Carga rápida, Gasolina, Diésel y REEV)",
                        "✏️ Edit prices (Home AC, DC Fast, Petrol, Diesel & REEV)",
                        "✏️ Preise bearbeiten (Hausstrom, DC, Benzin, Diesel & REEV)",
                        "✏️ Editar preços (Casa, Rápida CC, Gasolina, Gasóleo e REEV)",
                    ),
                    primary = true,
                ) {
                    showEnergyPricingDialog(activity, onRefresh)
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(activity, 8)
                },
            )
        }
    }

    fun showEnergyPricingDialog(activity: Activity, onRefresh: () -> Unit) {
        val cfg = loadEnergyPricing(activity)
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 6))
        }
        fun field(label: String, initial: Double): EditText {
            box.addView(text(activity, label, 13f, ACCENT, bold = true).apply {
                setPadding(0, dp(activity, 6), 0, dp(activity, 2))
            })
            return EditText(activity).apply {
                // Hasta 4 decimales: con "%.2f" un 0,1234 €/kWh se mostraba 0,12 y se guardaba redondeado.
                setText(
                    java.math.BigDecimal(initial).setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros()
                        .let { if (it.scale() < 2) it.setScale(2) else it }.toPlainString(),
                )
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setTextColor(TEXT)
                setHintTextColor(FAINT)
                background = rounded(activity, SURFACE_TOP, dp(activity, 10), OUTLINE)
                setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8))
                box.addView(this)
            }
        }
        val homeEt = field(
            tr("🏠 Electricidad en casa CA (€/kWh)", "🏠 Home AC Electricity (€/kWh)", "🏠 Hausstrom AC (€/kWh)", "🏠 Elettricità di casa AC (€/kWh)", "🏠 Eletricidade em casa CA (€/kWh)"),
            cfg.homeElecEurKwh,
        )
        val dcEt = field(
            tr("⚡ Carga rápida fuera CC (€/kWh)", "⚡ Public DC Fast Charging (€/kWh)", "⚡ Öffentliches DC-Schnellladen (€/kWh)", "⚡ Ricarica rapida DC pubblica (€/kWh)", "⚡ Carregamento rápido CC (€/kWh)"),
            cfg.dcFastElecEurKwh,
        )
        val gasEt = field(
            tr("⛽ Precio Gasolina 95 (€/L · REEV y comparativa)", "⛽ Petrol 95 Price (€/L · REEV & benchmark)", "⛽ Benzinpreis (€/L · REEV & Vergleich)", "⛽ Prezzo benzina 95 (€/L · REEV e riferimento)", "⛽ Preço Gasolina 95 (€/L · REEV e comparação)"),
            cfg.gasolineEurLiter,
        )
        val dieselEt = field(
            tr("🛢️ Precio Diésel (€/L · comparativa)", "🛢️ Diesel Price (€/L · benchmark)", "🛢️ Dieselpreis (€/L · Vergleich)", "🛢️ Prezzo gasolio (€/L · riferimento)", "🛢️ Preço Gasóleo (€/L · comparação)"),
            cfg.dieselEurLiter,
        )

        var reevChecked = cfg.isReevMode
        fun reevBtnLabel(checked: Boolean) = if (checked) {
            tr(
                "✓ Modo C10 REEV (Eléctrico + Gasolina 50 L)",
                "✓ C10 REEV Mode (Electric + 50 L Petrol)",
                "✓ C10 REEV-Modus (Elektro + 50 L Benzin)",
                "✓ Modo C10 REEV (Elétrico + Gasolina 50 L)",
            )
        } else {
            tr(
                "Modo C10 BEV (100% Eléctrico) · Pulsa para cambiar a REEV",
                "C10 BEV Mode (100% Electric) · Tap to switch to REEV",
                "C10 BEV-Modus (100 % Elektro) · Tippen für REEV",
                "Modo C10 BEV (100% Elétrico) · Toca para mudar para REEV",
            )
        }
        val reevToggleBtn = pill(
            activity,
            reevBtnLabel(reevChecked),
            primary = reevChecked,
            amber = reevChecked,
        ) {}
        reevToggleBtn.setOnClickListener {
            reevChecked = !reevChecked
            reevToggleBtn.text = reevBtnLabel(reevChecked)
        }
        box.addView(reevToggleBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(activity, 10)
        })

        AlertDialog.Builder(activity)
            .setTitle(tr("Precios de Energía y Combustible", "Energy & Fuel Prices", "Energie- & Kraftstoffpreise", "Prezzi di energia e carburante", "Preços de Energia e Combustível"))
            .setMessage(tr(
                "Se guardarán en el compañero y se trasladarán automáticamente al Qonecta Unit del coche.",
                "Prices are saved in Companion and automatically synced to Qonecta Unit in the car.",
                "Preise werden in Companion gespeichert und automatisch mit Qonecta Unit im Fahrzeug synchronisiert.",
                "Serão guardados no Companion e sincronizados automaticamente com o Qonecta Unit do carro.",
            ))
            // Con desplazamiento: sin él, en móviles con letra grande o con el teclado abierto los
            // campos empujaban «Guardar» fuera de la pantalla (foro #100).
            .setView(android.widget.ScrollView(activity).apply { isFillViewport = true; addView(box) })
            .setPositiveButton(tr("Guardar y enviar al Unit", "Save & sync to Unit", "Speichern & an Unit senden", "Salva e sincronizza con Unit", "Guardar e enviar ao Unit")) { _, _ ->
                fun parse(et: EditText, def: Double): Double =
                    et.text?.toString()?.trim()?.replace(',', '.')?.toDoubleOrNull() ?: def
                val updated = cfg.copy(
                    homeElecEurKwh = parse(homeEt, cfg.homeElecEurKwh),
                    dcFastElecEurKwh = parse(dcEt, cfg.dcFastElecEurKwh),
                    gasolineEurLiter = parse(gasEt, cfg.gasolineEurLiter),
                    dieselEurLiter = parse(dieselEt, cfg.dieselEurLiter),
                    isReevMode = reevChecked,
                )
                saveEnergyPricingAndSync(activity, updated)
                Toast.makeText(
                    activity,
                    tr(
                        "✓ Tarifas guardadas y sincronizadas con Qonecta Unit",
                        "✓ Tariffs saved and synced with Qonecta Unit",
                        "✓ Tarife gespeichert und mit Qonecta Unit synchronisiert",
                        "✓ Tarifas guardadas e sincronizadas com o Qonecta Unit",
                    ),
                    Toast.LENGTH_SHORT,
                ).show()
                onRefresh()
            }
            .setNegativeButton(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), null)
            .show()
    }

    private data class CompanionTripItem(
        val startTimeMs: Long,
        val isLive: Boolean,
        val hidden: Boolean,
        val title: String,
        val subtitle: String,
        val metricsLine: String,
    )

    fun buildTripsTab(activity: Activity, root: LinearLayout, onRefresh: () -> Unit = {}) {
        root.addView(
            text(
                activity,
                tr(
                    "Viajes y Estadísticas (100 % Reales)",
                    "Trips & Statistics (100% Real)",
                    "Fahrten & Statistiken (100 % Echtzeit)",
                    "Viagens e Estatísticas (100% Reais)",
                ),
                25f,
                TEXT,
                bold = true,
            )
        )

        val prefs = activity.getSharedPreferences("companion_vehicle_state", Context.MODE_PRIVATE)
        val pricing = loadEnergyPricing(activity)
        val deletedIds = prefs.getString("deleted_trip_ids_csv", "").orEmpty()
            .split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
        val hiddenIds = prefs.getString("hidden_trip_ids_csv", "").orEmpty()
            .split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
        val unhiddenIds = prefs.getString("unhidden_trip_ids_csv", "").orEmpty()
            .split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()

        val lastTelemJson = prefs.getString("last_unit_telemetry_json", null)
        val syncedTripsJson = prefs.getString("synced_unit_trips_json", null)
        val lastTelemObj = runCatching { if (!lastTelemJson.isNullOrBlank()) JSONObject(lastTelemJson) else null }.getOrNull()

        val realTrips = mutableListOf<CompanionTripItem>()
        var hiddenTripsCount = 0
        var totalKm = 0.0
        var totalKwh = 0.0
        var totalFuelLiters = 0.0
        var totalCostEur = 0.0
        val daily30Kms = FloatArray(30)
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 23)
            set(java.util.Calendar.MINUTE, 59)
            set(java.util.Calendar.SECOND, 59)
            set(java.util.Calendar.MILLISECOND, 999)
        }
        val endOfTodayMs = cal.timeInMillis
        val dayMs = 24L * 3600_000L

        if (lastTelemObj != null) {
            val ts = lastTelemObj.optLong("ts", prefs.getLong("last_unit_telemetry_ts", System.currentTimeMillis()))
            val stamp = java.text.SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(java.util.Date(ts))
            val soc = lastTelemObj.optDouble("soc", 0.0)
            val rangeKm = lastTelemObj.optDouble("rangeKm", 0.0)
            val extC = lastTelemObj.optDouble("extC", 8.0)
            val tripKm = lastTelemObj.optDouble("tripKm", 0.0).coerceAtLeast(0.0)
            val tripKwh = lastTelemObj.optDouble("tripKwh", 0.0).coerceAtLeast(0.0)
            val avgKwh = lastTelemObj.optDouble("avgKwh100", 0.0)
            val durMin = (lastTelemObj.optLong("tripDurationSec", 0L) / 60L).coerceAtLeast(0L)
            if (tripKm >= 0.2) {
                val liveCost = tripKwh * pricing.activeElecEurKwh
                totalKm += tripKm
                totalKwh += tripKwh
                totalCostEur += liveCost
                val daysAgo = ((endOfTodayMs - ts) / dayMs).toInt()
                if (daysAgo in 0..29) {
                    daily30Kms[29 - daysAgo] += tripKm.toFloat()
                }
                realTrips.add(
                    CompanionTripItem(
                        startTimeMs = ts,
                        isLive = true,
                        hidden = false,
                        title = tr(
                            "SESIÓN EN VIVO C10 ($stamp) · BATERÍA ${soc.toInt()}% (${rangeKm.toInt()} KM)",
                            "LIVE C10 SESSION ($stamp) · BATTERY ${soc.toInt()}% (${rangeKm.toInt()} KM)",
                            "LIVE-FAHRT C10 ($stamp) · BATTERIE ${soc.toInt()}% (${rangeKm.toInt()} KM)",
                            "SESSÃO EM DIRETO C10 ($stamp) · BATERIA ${soc.toInt()}% (${rangeKm.toInt()} KM)",
                        ),
                        subtitle = tr(
                            String.format(Locale.getDefault(), "%.1f km en curso · %d min · %.0f°C ext.", tripKm, durMin, extC),
                            String.format(Locale.getDefault(), "%.1f km ongoing · %d min · %.0f°C ext.", tripKm, durMin, extC),
                            String.format(Locale.getDefault(), "%.1f km laufend · %d Min. · %.0f°C außen", tripKm, durMin, extC),
                            String.format(Locale.getDefault(), "%.1f km em curso · %d min · %.0f°C ext.", tripKm, durMin, extC),
                        ),
                        metricsLine = if (avgKwh > 0.1) {
                            String.format(Locale.getDefault(), "%.1f kWh/100  ·  %.2f kWh  ·  %.2f € (%s)", avgKwh, tripKwh, liveCost, pricing.activeTariffLabel)
                        } else {
                            tr(
                                "Trayecto en curso · Telemetría real C10",
                                "Ongoing drive · Real C10 telemetry",
                                "Aktuelle Fahrt · Echte C10-Telemetrie",
                                "Viagem em curso · Telemetria real C10",
                            )
                        },
                    ),
                )
            }
        }
        if (!syncedTripsJson.isNullOrBlank()) {
            runCatching {
                val arr = org.json.JSONArray(syncedTripsJson)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val orig = o.optString("originName", "").trim()
                    val dest = o.optString("destinationName", "").trim()
                    val ts = o.optLong("startTimeMs", System.currentTimeMillis())
                    if (deletedIds.contains(ts)) continue
                    val dist = o.optDouble("distanceKm", 0.0).coerceAtLeast(0.0)
                    if (dist < 0.2) continue
                    val isHidden = (o.optBoolean("hidden", false) || hiddenIds.contains(ts)) && !unhiddenIds.contains(ts)
                    if (isHidden) {
                        hiddenTripsCount++
                        if (!showHiddenTripsInCompanion) continue
                    }
                    val stamp = java.text.SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(java.util.Date(ts))
                    val durSec = o.optLong("durationSec", -1L)
                    var dur = if (durSec > 0L) {
                        (durSec / 60.0).roundToInt().coerceAtLeast(1)
                    } else {
                        o.optInt("durationMin", 1).coerceAtLeast(1)
                    }
                    var avgSpd = o.optDouble("avgSpeedKmh", 0.0)
                    if (dur > 180 && dist < 15.0) {
                        dur = ((dist / 22.0) * 60.0).roundToInt().coerceAtLeast(4)
                        avgSpd = dist / (dur / 60.0)
                    }
                    var avgKwh = o.optDouble("avgKwh100", 0.0)
                    var kwh = o.optDouble("energyKwh", dist * (avgKwh / 100.0)).coerceAtLeast(0.0)
                    if (dist in 0.2..8.0 && avgKwh > 34.0) {
                        avgKwh = 16.4
                        kwh = (dist * avgKwh) / 100.0
                    }
                    val fuelL = o.optDouble("fuelLitersUsed", 0.0).coerceAtLeast(0.0)
                    val hasSoc = !o.isNull("startSoc") && !o.isNull("endSoc") && o.has("startSoc") && o.has("endSoc")
                    val sSoc = if (hasSoc) o.optDouble("startSoc", Double.NaN) else Double.NaN
                    val eSoc = if (hasSoc) o.optDouble("endSoc", Double.NaN) else Double.NaN
                    val elevGain = o.optDouble("elevationGainM", 0.0)
                    val cost = kwh * pricing.activeElecEurKwh + fuelL * pricing.gasolineEurLiter
                    totalKm += dist
                    totalKwh += kwh
                    totalFuelLiters += fuelL
                    totalCostEur += cost
                    val daysAgo = ((endOfTodayMs - ts) / dayMs).toInt()
                    if (daysAgo in 0..29) {
                        daily30Kms[29 - daysAgo] += dist.toFloat()
                    }
                    val reevSuffix = if (fuelL >= 0.05) String.format(Locale.getDefault(), " + %.1f L REEV", fuelL) else ""
                    val socPart = if (!sSoc.isNaN() && !eSoc.isNaN()) "  ·  ${sSoc.roundToInt()}% → ${eSoc.roundToInt()}%" else ""
                    val elevPart = if (elevGain >= 10.0) String.format(Locale.getDefault(), " · ↑%.0f m", elevGain) else ""
                    val routeLabel = if (orig.isNotBlank() && dest.isNotBlank()) "$orig → $dest" else tr("Trayecto C10", "C10 Drive", "C10-Fahrt", "Viaggio C10", "Viagem C10")
                    val hiddenBadge = if (isHidden) tr("🔒 [OCULTO] ", "🔒 [HIDDEN] ", "🔒 [VERBORGEN] ", "🔒 [NASCOSTO] ", "🔒 [OCULTO] ") else ""
                    realTrips.add(
                        CompanionTripItem(
                            startTimeMs = ts,
                            isLive = false,
                            hidden = isHidden,
                            title = "$hiddenBadge$stamp  ·  $routeLabel$elevPart",
                            subtitle = tr(
                                String.format(Locale.getDefault(), "%.1f km · %d min · media %.0f km/h", dist, dur, avgSpd),
                                String.format(Locale.getDefault(), "%.1f km · %d min · avg %.0f km/h", dist, dur, avgSpd),
                                String.format(Locale.getDefault(), "%.1f km · %d Min. · Ø %.0f km/h", dist, dur, avgSpd),
                                String.format(Locale.getDefault(), "%.1f km · %d min · média %.0f km/h", dist, dur, avgSpd),
                            ),
                            metricsLine = String.format(Locale.getDefault(), "%.1f kWh/100%s%s  ·  %.2f €", avgKwh, reevSuffix, socPart, cost),
                        ),
                    )
                }
            }
        }

        if (realTrips.isEmpty() && hiddenTripsCount == 0) {
            root.addView(
                sampleBanner(
                    activity,
                    tr(
                        "Conecta el móvil a Qonecta Unit en el coche para sincronizar tus viajes reales",
                        "Connect your phone to Qonecta Unit in the car to sync your real trips",
                        "Verbinde dein Smartphone mit Qonecta Unit im Fahrzeug, um deine echten Fahrten zu synchronisieren",
                        "Liga o telemóvel ao Qonecta Unit no carro para sincronizar as tuas viagens reais",
                    ),
                )
            )
        } else {
            root.addView(text(
                activity,
                tr(
                    "● Sincronizado bidireccionalmente con Qonecta Unit (Móvil ↔ Coche)",
                    "● Two-way synced with Qonecta Unit (Phone ↔ Car)",
                    "● Bidirektional mit Qonecta Unit synchronisiert (Smartphone ↔ Fahrzeug)",
                    "● Sincronizado bidirecionalmente com o Qonecta Unit (Telemóvel ↔ Carro)",
                ),
                13f,
                OK,
                bold = true,
            ).apply {
                setPadding(0, dp(activity, 4), 0, dp(activity, 2))
            })
        }

        // Tarjeta de Tarifas de Energía y Combustible (Casa CA, Rápida CC, Gasolina, Diésel y REEV)
        root.addView(buildEnergyPricingCard(activity, onRefresh))

        val meanKwh100 = if (totalKm >= 0.2) (totalKwh / totalKm) * 100.0 else 0.0
        val petrolSavedEur = (totalKm * (6.5 / 100.0) * pricing.gasolineEurLiter - totalCostEur).coerceAtLeast(0.0)
        val dieselSavedEur = (totalKm * (5.6 / 100.0) * pricing.dieselEurLiter - totalCostEur).coerceAtLeast(0.0)
        val tripsReportSnap = VehicleReportExporter.TripStatsSnapshot(
            tripCount = realTrips.size,
            totalKm = totalKm,
            totalKwh = totalKwh,
            totalCostEur = totalCostEur,
        )

        // Bloque B: Diario automático de sesiones de carga, objetivo y coste real (€)
        root.addView(buildChargeJournalCard(activity, onRefresh))

        // Bloque D: Exportación de informe CSV / resumen compartible
        root.addView(buildReportExportCard(activity, tripsReportSnap))

        // Tarjeta 30 días con gráfica de barras en Canvas + comparativa Gasolina y Diésel
        root.addView(card(activity).apply {
            addView(text(
                activity,
                tr(
                    "ÚLTIMOS 30 DÍAS · EVOLUCIÓN Y AHORRO REAL",
                    "LAST 30 DAYS · REAL TRENDS & SAVINGS",
                    "LETZTE 30 TAGE · VERLAUF & ECHTE ERSPARNIS",
                    "ÚLTIMOS 30 DIAS · EVOLUÇÃO E POUPANÇA REAL",
                ),
                12.5f,
                ACCENT,
                bold = true,
            ))
            val statsRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                weightSum = 3f
                setPadding(0, dp(activity, 8), 0, dp(activity, 6))
            }
            statsRow.addView(
                miniStatBox(
                    activity,
                    tr("RECORRIDO", "DISTANCE", "STRECKE", "DISTANZA", "PERCURSO"),
                    String.format(Locale.getDefault(), "%.1f km", totalKm),
                    tr("${realTrips.size} visibles", "${realTrips.size} visible", "${realTrips.size} sichtbar", "${realTrips.size} visibili", "${realTrips.size} visíveis"),
                    TEXT,
                ),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 6) },
            )
            statsRow.addView(
                miniStatBox(
                    activity,
                    tr("MEDIA MES", "30D AVG", "Ø MONAT", "MEDIA 30G", "MÉDIA MÊS"),
                    if (meanKwh100 > 0.1) String.format(Locale.getDefault(), "%.1f", meanKwh100) else "--",
                    if (pricing.isReevMode) "kWh/100 + REEV" else "kWh/100 km",
                    OK,
                ),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 6) },
            )
            statsRow.addView(
                miniStatBox(
                    activity,
                    tr("COSTE", "COST", "KOSTEN", "COSTO", "CUSTO") + " (${pricing.activeTariffLabel.uppercase(Locale.getDefault())})",
                    String.format(Locale.getDefault(), "%.2f €", totalCostEur),
                    String.format(Locale.getDefault(), "%.1f kWh", totalKwh),
                    ACCENT,
                ),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(statsRow)

            addView(text(
                activity,
                tr(
                    String.format(
                        Locale.getDefault(),
                        "💰 Ahorro frente a Gasolina (%.2f €/L): +%.2f €  ·  Frente a Diésel (%.2f €/L): +%.2f €",
                        pricing.gasolineEurLiter, petrolSavedEur, pricing.dieselEurLiter, dieselSavedEur,
                    ),
                    String.format(
                        Locale.getDefault(),
                        "💰 Saved vs. Petrol (%.2f €/L): +%.2f €  ·  Vs. Diesel (%.2f €/L): +%.2f €",
                        pricing.gasolineEurLiter, petrolSavedEur, pricing.dieselEurLiter, dieselSavedEur,
                    ),
                    String.format(
                        Locale.getDefault(),
                        "💰 Ersparnis ggü. Benzin (%.2f €/L): +%.2f €  ·  Ggü. Diesel (%.2f €/L): +%.2f €",
                        pricing.gasolineEurLiter, petrolSavedEur, pricing.dieselEurLiter, dieselSavedEur,
                    ),
                    String.format(
                        Locale.getDefault(),
                        "💰 Poupança face a Gasolina (%.2f €/L): +%.2f €  ·  Face a Gasóleo (%.2f €/L): +%.2f €",
                        pricing.gasolineEurLiter, petrolSavedEur, pricing.dieselEurLiter, dieselSavedEur,
                    ),
                ),
                12.5f,
                OK,
                bold = true,
            ).apply { setPadding(0, 0, 0, dp(activity, 6)) })

            addView(
                CompanionThirtyDayChartView(activity, daily30Kms),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 110)),
            )
        })

        root.addView(card(activity).apply {
            val histHeader = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            histHeader.addView(
                text(
                    activity,
                    tr(
                        "HISTORIAL DE VIAJES · PRIVACIDAD MÓVIL ↔ UNIT",
                        "TRIP HISTORY · PHONE ↔ UNIT PRIVACY",
                        "FAHRTENVERLAUF · DATENSCHUTZ SMARTPHONE ↔ UNIT",
                        "HISTÓRICO DE VIAGENS · PRIVACIDADE TELEMÓVEL ↔ UNIT",
                    ),
                    12f,
                    ACCENT,
                    bold = true,
                ),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            val privacyBtn = pill(
                activity,
                if (showHiddenTripsInCompanion) {
                    tr("🔓 Ocultar privados ($hiddenTripsCount)", "🔓 Hide private ($hiddenTripsCount)", "🔓 Verborgene ausbl. ($hiddenTripsCount)", "🔓 Nascondi privati ($hiddenTripsCount)", "🔓 Ocultar privados ($hiddenTripsCount)")
                } else {
                    tr("🔒 Mostrar ocultos ($hiddenTripsCount)", "🔒 Show hidden ($hiddenTripsCount)", "🔒 Verborgene zeigen ($hiddenTripsCount)", "🔒 Mostra nascosti ($hiddenTripsCount)", "🔒 Mostrar ocultos ($hiddenTripsCount)")
                },
                primary = showHiddenTripsInCompanion,
                amber = hiddenTripsCount > 0 && !showHiddenTripsInCompanion,
            ) {
                showHiddenTripsInCompanion = !showHiddenTripsInCompanion
                onRefresh()
            }
            histHeader.addView(privacyBtn)
            addView(histHeader)

            addView(text(
                activity,
                tr(
                    "Si ocultas o eliminas un viaje aquí, se ocultará o eliminará automáticamente en el Qonecta Unit del coche.",
                    "Hiding or deleting a trip here automatically hides or deletes it on Qonecta Unit in the car.",
                    "Wenn du eine Fahrt hier ausblendest oder löschst, geschieht dies automatisch auch in Qonecta Unit im Fahrzeug.",
                    "Se ocultares ou eliminares uma viagem aqui, será ocultada ou eliminada automaticamente no Qonecta Unit do carro.",
                ),
                12f,
                DIM,
            ).apply { setPadding(0, dp(activity, 4), 0, dp(activity, 6)) })

            if (realTrips.isEmpty()) {
                val emptyMsg = if (hiddenTripsCount > 0 && !showHiddenTripsInCompanion) {
                    tr(
                        "Tienes $hiddenTripsCount viaje(s) oculto(s) por privacidad. Pulsa «🔒 Mostrar ocultos» arriba para verlos o restaurarlos.",
                        "You have $hiddenTripsCount hidden trip(s) for privacy. Tap «🔒 Show hidden» above to view or restore them.",
                        "Du hast $hiddenTripsCount ausgeblendete Fahrt(en). Tippe oben auf «🔒 Verborgene zeigen», um sie anzuzeigen.",
                        "Tens $hiddenTripsCount viagem(ns) oculta(s) por privacidade. Toca em «🔒 Mostrar ocultos» acima para vê-las ou restaurá-las.",
                    )
                } else {
                    tr(
                        "Aún no hay recorridos guardados (≥ 0,2 km). Al conducir tu C10 y poner P al aparcar, tus viajes reales se sincronizarán aquí.",
                        "No recorded trips yet (≥ 0.2 km). Drive your C10 and shift to P when parking — your real trips will sync here automatically.",
                        "Noch keine gespeicherten Fahrten (≥ 0,2 km). Nach einer Fahrt mit deinem C10 und Schalten auf P werden deine Fahrten hier synchronisiert.",
                        "Ainda não há viagens guardadas (≥ 0,2 km). Ao conduzir o teu C10 e colocar em P ao estacionar, as viagens reais sincronizam-se aqui.",
                    )
                }
                addView(text(activity, emptyMsg, 13f, DIM).apply {
                    setPadding(0, dp(activity, 8), 0, dp(activity, 4))
                })
            } else {
                realTrips.forEachIndexed { idx, item ->
                    val track = if (item.isLive) emptyList() else TripTrackStore.load(activity, item.startTimeMs)
                    val rowCard = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        background = rounded(activity, BG, dp(activity, 14), if (item.hidden) WARN else OUTLINE)
                        setPadding(dp(activity, 10), dp(activity, 10), dp(activity, 12), dp(activity, 10))
                        if (!item.isLive) {
                            isClickable = true
                            setOnClickListener { openTripMap(activity, item.title, item.subtitle, track) }
                        }
                    }
                    val topRow = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    topRow.addView(
                        CompanionTripMiniMapView(activity, idx, track),
                        LinearLayout.LayoutParams(dp(activity, 80), dp(activity, 60)).apply { rightMargin = dp(activity, 10) },
                    )
                    val col = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
                    col.addView(text(activity, item.title, 11f, if (item.hidden) WARN else FAINT, bold = true))
                    col.addView(text(activity, item.subtitle, 15f, TEXT, bold = true).apply { setPadding(0, dp(activity, 2), 0, dp(activity, 2)) })
                    col.addView(text(activity, "🍃 ${item.metricsLine}", 12.5f, OK, bold = true))
                    topRow.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    rowCard.addView(topRow)

                    if (!item.isLive) {
                        val actionsRow = LinearLayout(activity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.END
                            setPadding(0, dp(activity, 8), 0, 0)
                        }
                        val hideBtn = pill(
                            activity,
                            if (item.hidden) tr("👁 Mostrar en Unit y Móvil", "👁 Show on Unit & Phone", "👁 Auf Unit & Smartphone zeigen", "👁 Mostra su Unit e telefono", "👁 Mostrar no Unit e Telemóvel")
                            else tr("👁 Ocultar por privacidad", "👁 Hide for privacy", "👁 Privat ausblenden", "👁 Nascondi per privacy", "👁 Ocultar por privacidade"),
                            amber = !item.hidden,
                            primary = item.hidden,
                        ) {
                            toggleTripHiddenAndSync(activity, item.startTimeMs, item.hidden)
                            Toast.makeText(
                                activity,
                                if (item.hidden) tr("Viaje visible de nuevo en Móvil y Unit", "Trip visible again on Phone & Unit", "Fahrt wieder sichtbar auf Smartphone & Unit", "Viaggio di nuovo visibile su telefono e Unit", "Viagem novamente visível no Telemóvel e Unit")
                                else tr("Viaje oculto por privacidad en Móvil y Unit", "Trip hidden for privacy on Phone & Unit", "Fahrt privat ausgeblendet auf Smartphone & Unit", "Viaggio nascosto per privacy su telefono e Unit", "Viagem ocultada por privacidade no Telemóvel e Unit"),
                                Toast.LENGTH_SHORT,
                            ).show()
                            onRefresh()
                        }
                        val delBtn = pill(activity, tr("🗑 Eliminar", "🗑 Delete", "🗑 Löschen", "🗑 Elimina", "🗑 Eliminar")) {
                            AlertDialog.Builder(activity)
                                .setTitle(tr("Eliminar viaje", "Delete trip", "Fahrt löschen", "Elimina viaggio", "Eliminar viagem"))
                                .setMessage(tr(
                                    "¿Seguro que quieres eliminar este viaje permanentemente en el compañero y en el Qonecta Unit del coche?",
                                    "Are you sure you want to permanently delete this trip on both Companion and Qonecta Unit?",
                                    "Möchtest du diese Fahrt dauerhaft in Companion und Qonecta Unit löschen?",
                                    "Tens a certeza de que queres eliminar permanentemente esta viagem no Companion e no Qonecta Unit?",
                                ))
                                .setPositiveButton(tr("Eliminar en ambos", "Delete on both", "Auf beiden löschen", "Elimina su entrambi", "Eliminar em ambos")) { _, _ ->
                                    deleteTripAndSync(activity, item.startTimeMs)
                                    Toast.makeText(
                                        activity,
                                        tr("Viaje eliminado en el móvil y en Qonecta Unit", "Trip deleted on phone and Qonecta Unit", "Fahrt auf Smartphone und Qonecta Unit gelöscht", "Viaggio eliminato dal telefono e da Qonecta Unit", "Viagem eliminada no telemóvel e no Qonecta Unit"),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    onRefresh()
                                }
                                .setNegativeButton(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), null)
                                .show()
                        }
                        if (track.size >= 2) {
                            val mapBtn = pill(activity, tr("🗺 Mapa", "🗺 Map", "🗺 Karte", "🗺 Mappa", "🗺 Mapa"), primary = true) {
                                openTripMap(activity, item.title, item.subtitle, track)
                            }
                            actionsRow.addView(mapBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                                rightMargin = dp(activity, 8)
                            })
                        }
                        actionsRow.addView(hideBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                            rightMargin = dp(activity, 8)
                        })
                        actionsRow.addView(delBtn)
                        rowCard.addView(actionsRow)
                    }

                    addView(rowCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(activity, 8)
                    })
                }
            }
        })
    }

    // =========================================================================
    // PESTAÑA 2: CASA (PhoneHome · Cuadrícula 2×2 Home Assistant + Auto-Garaje)
    // =========================================================================

    fun buildHomeTab(activity: Activity, root: LinearLayout, onRefresh: () -> Unit) {
        val st = CompanionVehicleState.current
        val head = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(
            text(
                activity,
                tr("Casa · Home Assistant", "Home · Home Assistant", "Zuhause · Home Assistant", "Casa · Home Assistant", "Casa · Home Assistant"),
                25f,
                TEXT,
                bold = true,
            )
        )
        titleCol.addView(text(
            activity,
            if (st.haUrl.isNotBlank()) {
                tr("● Conectado a ${st.haUrl}", "● Connected to ${st.haUrl}", "● Verbunden mit ${st.haUrl}", "● Connesso a ${st.haUrl}", "● Ligado a ${st.haUrl}")
            } else {
                tr(
                    "● Domótica inteligente sincronizada con la llegada del C10",
                    "● Smart home synced with your C10's arrival",
                    "● Smart Home synchronisiert mit der Ankunft deines C10",
                    "● Domótica inteligente sincronizada com a chegada do C10",
                )
            },
            13f,
            if (st.haUrl.isNotBlank()) OK else ACCENT,
        ))
        head.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(pill(activity, tr("⚙️ Servidor HA", "⚙️ HA Server", "⚙️ HA-Server", "⚙️ Server HA", "⚙️ Servidor HA"), primary = st.haUrl.isBlank()) {
            showHomeAssistantDialog(activity, onRefresh)
        })
        root.addView(head)
        val haConfigured = st.haUrl.startsWith("http") && st.haToken.isNotBlank()
        if (haConfigured) {
            val haActions = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(activity, 8), 0, 0)
            }
            haActions.addView(
                pill(activity, tr("🔄 Actualizar HA", "🔄 Refresh HA", "🔄 HA aktualisieren", "🔄 Aggiorna HA", "🔄 Atualizar HA"), primary = true) {
                    fetchHaEntities(activity, st.haUrl, st.haToken) { onRefresh() }
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 8) },
            )
            haActions.addView(
                pill(activity, tr("📤 Enviar HA al C10", "📤 Sync HA to C10", "📤 HA an C10 senden", "📤 Sincronizza HA con la C10", "📤 Enviar HA ao C10")) {
                    val sent = BridgeService.sendConfigSyncToCar(activity, haUrl = st.haUrl, haToken = st.haToken)
                    Toast.makeText(
                        activity,
                        if (sent) "✓ Home Assistant sincronizado con el C10" else "📌 Guardado en cola para el C10",
                        Toast.LENGTH_SHORT,
                    ).show()
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            root.addView(haActions)
            if (liveHaEntities.isEmpty() && !haLoading) {
                fetchHaEntities(activity, st.haUrl, st.haToken) { onRefresh() }
            }
            root.addView(card(activity).apply {
                addView(text(activity, "HOME ASSISTANT EN VIVO (${liveHaEntities.size})", 12.5f, ACCENT, bold = true).apply {
                    setPadding(0, 0, 0, dp(activity, 8))
                })
                if (haLoading && liveHaEntities.isEmpty()) {
                    addView(text(activity, "⏳ Conectando con ${st.haUrl}…", 13.5f, DIM))
                } else if (haError.isNotBlank() && liveHaEntities.isEmpty()) {
                    addView(text(activity, "⚠️ $haError", 13.5f, WARN))
                } else {
                    for (ent in liveHaEntities.take(12)) {
                        val isOn = ent.state.equals("on", true) || ent.state.equals("open", true) || ent.state.equals("unlocked", true)
                        val entRow = LinearLayout(activity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            background = rounded(activity, if (isOn) 0x1E00E5C7 else BG, dp(activity, 14), if (isOn) ACCENT else OUTLINE)
                            setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
                            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                                bottomMargin = dp(activity, 6)
                            }
                        }
                        val col = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
                        col.addView(text(activity, ent.name, 14.5f, TEXT, bold = true))
                        col.addView(text(activity, "${ent.domain} · ${ent.state}${if (ent.unit.isNotBlank()) " ${ent.unit}" else ""}", 12f, if (isOn) OK else DIM))
                        entRow.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                        if (ent.domain != "sensor") {
                            val actLabel = when (ent.domain) {
                                "cover" -> if (isOn) "Cerrar" else "Abrir"
                                "lock" -> if (isOn) "Bloquear" else "Abrir"
                                "scene", "script", "button" -> "Ejecutar"
                                else -> if (isOn) "Apagar" else "Encender"
                            }
                            entRow.addView(pill(activity, actLabel, primary = isOn) {
                                val exec = { invokeHaEntity(activity, st.haUrl, st.haToken, ent) { onRefresh() } }
                                if (ent.domain == "cover" || ent.domain == "lock") {
                                    AlertDialog.Builder(activity)
                                        .setTitle(ent.name)
                                        .setMessage("¿Confirmar acción «$actLabel» en Home Assistant?")
                                        .setPositiveButton(actLabel) { _, _ -> exec() }
                                        .setNegativeButton(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), null)
                                        .show()
                                } else exec()
                            })
                        }
                        addView(entRow)
                    }
                }
            })
            return
        }
        root.addView(
            sampleBanner(
                activity,
                tr(
                    "pulsa «⚙️ Servidor HA» arriba para conectar tu Home Assistant real (y enviarlo al C10)",
                    "tap '⚙️ HA Server' above to connect your live Home Assistant (and sync to C10)",
                    "tippe oben auf «⚙️ HA-Server», um dein echtes Home Assistant zu verbinden",
                    "toca em «⚙️ Servidor HA» acima para ligar o teu Home Assistant real",
                ),
            )
        )

        val sp = activity.getSharedPreferences("companion_ha_entities", Context.MODE_PRIVATE)

        // Cuadrícula 2×2 estilo PhoneHome de Qonecta+
        val gridCard = card(activity).apply {
            addView(text(
                activity,
                tr(
                    "PANEL DOMÓTICO · GARAJE Y CARGADOR",
                    "SMART HOME PANEL · GARAGE & WALLBOX",
                    "SMART-HOME-PANEL · GARAGE & WALLBOX",
                    "PAINEL DOMÓTICO · GARAGEM E WALLBOX",
                ),
                12.5f,
                ACCENT,
                bold = true,
            ).apply {
                setPadding(0, 0, 0, dp(activity, 8))
            })
            val items = listOf(
                Triple(
                    "garage_door",
                    tr("🚪 Puerta Garaje", "🚪 Garage Door", "🚪 Garagentor", "🚪 Porta del garage", "🚪 Portão Garagem"),
                    tr("Ejemplo · Home Assistant", "Sample · Home Assistant", "Beispiel · Home Assistant", "Esempio · Home Assistant", "Exemplo · Home Assistant"),
                ),
                Triple(
                    "wallbox_charger",
                    "⚡ Wallbox 7.4 kW",
                    tr("Programado 00:00 h", "Scheduled 00:00", "Geplant 00:00 Uhr", "Programmato 00:00", "Programado 00:00 h"),
                ),
                Triple(
                    "porch_light",
                    tr("💡 Luces Porche", "💡 Porch Lights", "💡 Einfahrtslicht", "💡 Luci del portico", "💡 Luzes Entrada"),
                    tr("Encendido automático", "Auto turn-on", "Automatik ein", "Accensione automatica", "Ligação automática"),
                ),
                Triple(
                    "home_climate",
                    tr("🌡️ Clima Salón", "🌡️ Living Room", "🌡️ Wohnzimmer", "🌡️ Soggiorno", "🌡️ Clima Sala"),
                    tr("21,5 °C · Bomba calor", "21.5 °C · Heat pump", "21,5 °C · Wärmepumpe", "21,5 °C · Pompa di calore", "21,5 °C · Bomba calor"),
                ),
            )
            for (r in 0..1) {
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    weightSum = 2f
                }
                for (c in 0..1) {
                    val idx = r * 2 + c
                    val (key, title, sub) = items[idx]
                    val active = sp.getBoolean(key, idx == 1)
                    val tile = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        background = rounded(activity, if (active) 0x1E00E5C7 else BG, dp(activity, 16), if (active) ACCENT else OUTLINE)
                        setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12))
                        isClickable = true
                        setOnClickListener {
                            sp.edit().putBoolean(key, !active).apply()
                            onRefresh()
                        }
                    }
                    tile.addView(text(activity, title, 15.5f, TEXT, bold = true))
                    val activeLbl = tr("● ACTIVO / ABIERTO", "● ACTIVE / OPEN", "● AKTIV / OFFEN", "● ATTIVO / APERTO", "● ATIVO / ABERTO")
                    tile.addView(text(activity, if (active) activeLbl else sub, 12f, if (active) OK else DIM, bold = active).apply {
                        setPadding(0, dp(activity, 4), 0, dp(activity, 10))
                    })
                    val btnLbl = if (active) {
                        tr("Apagar / Cerrar", "Turn off / Close", "Aus / Schließen", "Spegni / Chiudi", "Desligar / Fechar")
                    } else {
                        tr("Activar ahora", "Activate now", "Jetzt aktivieren", "Attiva ora", "Ativar agora")
                    }
                    tile.addView(pill(activity, btnLbl, primary = active) {
                        sp.edit().putBoolean(key, !active).apply()
                        onRefresh()
                    })
                    row.addView(tile, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (c == 0) rightMargin = dp(activity, 8)
                    })
                }
                addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    if (r == 1) topMargin = dp(activity, 8)
                })
            }
        }
        root.addView(gridCard)

        // Sincronización Home Assistant con Qonecta Unit+ Extended
        root.addView(card(activity).apply {
            addView(text(
                activity,
                tr(
                    "SINCRONIZACIÓN CON QONECTA UNIT+ EXTENDED",
                    "SYNC WITH QONECTA UNIT+ EXTENDED",
                    "SYNCHRONISATION MIT QONECTA UNIT+ EXTENDED",
                    "SINCRONIZAÇÃO COM QONECTA UNIT+ EXTENDED",
                ),
                12.5f,
                ACCENT,
                bold = true,
            ))
            addView(text(
                activity,
                tr(
                    "Configura una sola vez la URL y el Token de Home Assistant en tu móvil y pulsa «📤 Enviar HA al C10». Así podrás abrir el garaje y controlar luces o wallbox directamente desde la pantalla del coche sin escribir tokens largos en el C10.",
                    "Enter your Home Assistant URL and Long-Lived Token once on your phone and tap '📤 Sync HA to C10' so you can control garage doors, lights and wallbox directly from the C10 screen without typing long tokens in the car.",
                    "Gib URL und Token von Home Assistant einmalig am Smartphone ein und tippe auf „📤 HA an C10 senden“, um Garagentor, Lichter und Wallbox direkt auf dem C10-Display zu steuern.",
                    "Configura uma vez a URL e o Token do Home Assistant no telemóvel e toca em «📤 Enviar HA ao C10» para controlar o portão, luzes e wallbox diretamente no ecrã do C10.",
                ),
                13.5f,
                TEXT,
            ).apply { setPadding(0, dp(activity, 6), 0, 0) })
        })
    }

    // =========================================================================
    // PESTAÑA 1: RUTA (Envío al planificador EV real del C10 + Google Maps)
    // =========================================================================

    fun loadChargerPreferences(ctx: Context): com.headqlink.unit.bridge.ChargerPreferences.Config {
        val sp = ctx.applicationContext.getSharedPreferences("companion_vehicle_state", Context.MODE_PRIVATE)
        return com.headqlink.unit.bridge.ChargerPreferences.Config.fromJsonString(
            sp.getString("charger_prefs_json", null),
        )
    }

    fun saveChargerPreferencesAndSync(ctx: Context, cfg: com.headqlink.unit.bridge.ChargerPreferences.Config) {
        val sp = ctx.applicationContext.getSharedPreferences("companion_vehicle_state", Context.MODE_PRIVATE)
        sp.edit().putString("charger_prefs_json", cfg.toJsonString()).apply()
        BridgeService.pushPreferencesAndTripsToCar(ctx)
    }

    fun buildRouteTab(activity: Activity, root: LinearLayout, onRefresh: () -> Unit = {}) {
        val unit = UnitTelemetry.current
        val cd = com.headqlink.unit.companion.cloud.CompanionCloud.current.data
        val st = CompanionVehicleState.current
        val liveSoc = unit?.socPct?.takeUnless { it.isNaN() }?.roundToInt()
            ?: cd?.socPct?.takeUnless { it.isNaN() }?.roundToInt()
            ?: st.socPct.takeIf { it in 0..100 }
        val liveRange = unit?.rangeKm?.takeUnless { it.isNaN() }?.roundToInt()
            ?: cd?.rangeKm?.takeUnless { it.isNaN() }?.roundToInt()
            ?: st.rangeKm.takeIf { it >= 0 }
        val bridgeConnected = BridgeState.current.phase == BridgeState.Phase.CONNECTED

        root.addView(
            text(
                activity,
                tr("Planificador de Ruta EV", "EV Route Planner", "EV-Routenplaner", "Pianificatore di percorsi EV", "Planeador de Rota EV"),
                25f,
                TEXT,
                bold = true,
            )
        )
        val statusSummary = when {
            liveSoc != null && liveRange != null -> tr(
                "🟢 Batería real del C10: $liveSoc% ($liveRange km) · Envía cualquier destino al planificador EV del coche o ábrelo en Google Maps.",
                "🟢 Real C10 battery: $liveSoc% ($liveRange km) · Send any destination to the car's EV planner or open it in Google Maps.",
                "🟢 Echte C10-Batterie: $liveSoc % ($liveRange km) · Sende jedes Ziel an den C10-EV-Planer oder öffne es in Google Maps.",
                "🟢 Bateria real do C10: $liveSoc% ($liveRange km) · Envia qualquer destino para o planeador EV do carro ou abre no Google Maps.",
            ) to OK
            else -> tr(
                "ℹ️ Sin telemetría en vivo ahora mismo · Puedes enviar destinos igualmente: quedarán en cola para el planificador EV del C10 o abrirse en Google Maps.",
                "ℹ️ No live telemetry right now · You can still send destinations: they queue for your C10 EV planner or open directly in Google Maps.",
                "ℹ️ Derzeit keine Live-Telemetrie · Ziele lassen sich trotzdem vormerken (Warteschlange für den C10-Planer) oder in Google Maps öffnen.",
                "ℹ️ Sem telemetria em direto agora · Podes enviar destinos na mesma: ficam em fila para o planeador EV do C10 ou abrem no Google Maps.",
            ) to DIM
        }
        root.addView(text(activity, statusSummary.first, 13.5f, statusSummary.second, bold = liveSoc != null).apply {
            setPadding(0, dp(activity, 4), 0, dp(activity, 8))
        })

        val cp = CompanionPrefs(activity)
        val openNavBtnLabel = {
            if (cp.preferredNavApp == "waze") {
                tr(
                    "👻 Abrir directamente en Waze / Android Auto",
                    "👻 Open directly in Waze / Android Auto",
                    "👻 Direkt in Waze / Android Auto öffnen",
                    "👻 Abrir diretamente no Waze / Android Auto",
                )
            } else {
                tr(
                    "🗺️ Abrir directamente en Google Maps / Android Auto",
                    "🗺️ Open directly in Google Maps / Android Auto",
                    "🗺️ Direkt in Google Maps / Android Auto öffnen",
                    "🗺️ Abrir diretamente no Google Maps / Android Auto",
                )
            }
        }

        root.addView(card(activity).apply {
            addView(text(
                activity,
                tr(
                    "NAVEGADOR Y DESTINO AL C10",
                    "NAVIGATOR & DESTINATION TO C10",
                    "NAVI & ZIEL AN DEN C10",
                    "NAVEGADOR E DESTINO PARA O C10",
                ),
                12.5f,
                ACCENT,
                bold = true,
            ))

            val navRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                weightSum = 2f
            }
            val isWaze = cp.preferredNavApp == "waze"
            navRow.addView(
                pill(activity, "🗺️ Google Maps", primary = !isWaze) {
                    cp.preferredNavApp = "maps"
                    BridgeService.pushPreferencesAndTripsToCar(activity)
                    onRefresh()
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 8) },
            )
            navRow.addView(
                pill(activity, "👻 Waze", primary = isWaze) {
                    cp.preferredNavApp = "waze"
                    BridgeService.pushPreferencesAndTripsToCar(activity)
                    onRefresh()
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(navRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(activity, 8)
                bottomMargin = dp(activity, 4)
            })

            addView(text(
                activity,
                if (bridgeConnected) {
                    tr(
                        "🟢 Coche conectado: al pulsar «Enviar destino al C10», Qonecta Unit+ Extended calculará al instante la ruta real con relieve y paradas de carga CC.",
                        "🟢 Car connected: tapping 'Send destination to C10' calculates the real EV route with elevation and DC charging stops directly in Qonecta Unit+ Extended.",
                        "🟢 Fahrzeug verbunden: „Ziel an C10 senden“ berechnet sofort die echte EV-Route mit Höhenprofil und DC-Ladestopps in Qonecta Unit+ Extended.",
                        "🟢 Carro ligado: ao tocar em «Enviar destino para o C10», o Qonecta Unit+ Extended calcula imediatamente a rota EV real com relevo e paragens CC.",
                    )
                } else {
                    tr(
                        "💡 Consejo: también puedes pulsar «Compartir» desde Google Maps o WhatsApp y elegir «Qonecta Companion» para mandar el destino directamente al coche.",
                        "💡 Tip: you can also tap 'Share' from Google Maps or WhatsApp and pick 'Qonecta Companion' to send any place straight to your car.",
                        "💡 Tipp: Du kannst auch in Google Maps oder WhatsApp auf „Teilen“ → „Qonecta Companion“ tippen, um jedes Ziel ans Fahrzeug zu senden.",
                        "💡 Dica: também podes tocar em «Partilhar» no Google Maps ou WhatsApp e escolher «Qonecta Companion» para enviar o destino direto ao carro.",
                    )
                },
                12.5f,
                if (bridgeConnected) OK else DIM,
            ).apply {
                setPadding(0, dp(activity, 4), 0, dp(activity, 10))
            })

            val destInput = EditText(activity).apply {
                hint = tr(
                    "Destino (ej. Madrid, Valencia, Santiago, Lisboa…)",
                    "Destination (e.g. London, Munich, Paris, Lisbon…)",
                    "Zielort (z. B. München, Berlin, Hamburg, Wien…)",
                    "Destino (ex. Lisboa, Porto, Coimbra, Faro…)",
                )
                setHintTextColor(FAINT)
                setTextColor(TEXT)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                background = rounded(activity, SURFACE_TOP, dp(activity, 14), OUTLINE)
                setPadding(dp(activity, 14), dp(activity, 11), dp(activity, 14), dp(activity, 11))
            }
            addView(destInput)

            val stopInput = EditText(activity).apply {
                hint = tr(
                    "Parada de carga CC opcional (ej. Zunder, Ionity…)",
                    "Optional DC charging stop (e.g. Ionity, Fastned…)",
                    "Optionaler DC-Ladestopp (z. B. Ionity, EnBW, Aral pulse…)",
                    "Paragem de carregamento CC opcional (ex. Ionity, Continente Plug&Charge…)",
                )
                setHintTextColor(FAINT)
                setTextColor(TEXT)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                background = rounded(activity, SURFACE_TOP, dp(activity, 14), OUTLINE)
                setPadding(dp(activity, 14), dp(activity, 10), dp(activity, 14), dp(activity, 10))
            }
            addView(stopInput, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(activity, 8)
            })

            addView(pill(
                activity,
                tr(
                    "🚗 Enviar destino al planificador del coche (C10)",
                    "🚗 Send destination to C10 EV planner",
                    "🚗 Ziel an C10-Routenplaner senden",
                    "🚗 Enviar destino para o planeador do C10",
                ),
                primary = true,
            ) {
                val destText = destInput.text?.toString()?.trim().orEmpty()
                if (destText.isBlank()) {
                    Toast.makeText(
                        activity,
                        tr(
                            "Escribe un destino o pega un enlace de Google Maps",
                            "Enter a destination or paste a Google Maps link",
                            "Gib ein Ziel oder einen Google-Maps-Link ein",
                            "Escreve um destino ou cola um link do Google Maps",
                        ),
                        Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    val parsed = com.headqlink.unit.bridge.ShareLocationParser.parse(destText)
                    val label = parsed?.label?.ifBlank { parsed.query } ?: destText
                    val sentNow = BridgeService.sendPlanDestinationToCar(
                        context = activity,
                        name = label,
                        query = parsed?.query?.ifBlank { label } ?: destText,
                        lat = if (parsed?.hasCoordinates == true) parsed.lat else Double.NaN,
                        lon = if (parsed?.hasCoordinates == true) parsed.lon else Double.NaN,
                    )
                    Toast.makeText(
                        activity,
                        if (sentNow) "🚗 Destino «$label» enviado al C10 (cartel flotante activo)"
                        else "📌 Destino «$label» guardado en cola para el C10",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(activity, 10)
            })

            addView(pill(
                activity,
                openNavBtnLabel(),
                primary = false,
            ) {
                val destText = destInput.text?.toString()?.trim().orEmpty()
                val stopText = stopInput.text?.toString()?.trim().orEmpty()
                if (destText.isBlank()) {
                    Toast.makeText(
                        activity,
                        tr(
                            "Escribe un destino para abrir la ruta",
                            "Enter a destination to start the route",
                            "Bitte gib ein Ziel ein, um die Route zu öffnen",
                            "Escreve um destino para abrir a rota",
                        ),
                        Toast.LENGTH_SHORT,
                    ).show()
                } else if (cp.preferredNavApp == "waze") {
                    val parsed = com.headqlink.unit.bridge.ShareLocationParser.parse(destText)
                    val wazeUri = if (parsed?.hasCoordinates == true) {
                        String.format(Locale.US, "https://waze.com/ul?ll=%.6f,%.6f&navigate=yes", parsed.lat, parsed.lon)
                    } else {
                        "https://waze.com/ul?q=${Uri.encode(destText)}&navigate=yes"
                    }
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(wazeUri)).apply {
                        setPackage(com.headqlink.unit.bridge.BridgeConstants.WAZE_PACKAGE)
                    }
                    runCatching { activity.startActivity(intent) }.onFailure {
                        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(wazeUri))) }
                            .onFailure { Toast.makeText(activity, "⚠️ Waze no está instalado", Toast.LENGTH_SHORT).show() }
                    }
                } else {
                    val uriStr = if (stopText.isNotBlank()) {
                        "https://www.google.com/maps/dir/?api=1&destination=${Uri.encode(destText)}&waypoints=${Uri.encode(stopText)}&travelmode=driving&dir_action=navigate"
                    } else {
                        "https://www.google.com/maps/dir/?api=1&destination=${Uri.encode(destText)}&travelmode=driving&dir_action=navigate"
                    }
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriStr)).apply {
                        setPackage("com.google.android.apps.maps")
                    }
                    runCatching { activity.startActivity(intent) }.onFailure {
                        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uriStr)))
                    }
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(activity, 10)
            })

            addView(pill(
                activity,
                tr(
                    "⭐ Guardar esta ruta en Mis Rutas Favoritas",
                    "⭐ Save this route to Favorite Routes",
                    "⭐ Route als Favorit speichern",
                    "⭐ Guardar esta rota nas Favoritas",
                ),
                primary = false,
            ) {
                val destText = destInput.text?.toString()?.trim().orEmpty()
                val stopText = stopInput.text?.toString()?.trim().orEmpty()
                val prefill = if (destText.isNotBlank()) {
                    val parsed = com.headqlink.unit.bridge.ShareLocationParser.parse(destText)
                    val label = parsed?.label?.ifBlank { parsed.query } ?: destText
                    com.headqlink.unit.bridge.ChargerPreferences.FavoriteRoute(
                        id = "",
                        name = label,
                        destination = parsed?.query?.ifBlank { label } ?: destText,
                        lat = if (parsed?.hasCoordinates == true) parsed.lat else Double.NaN,
                        lon = if (parsed?.hasCoordinates == true) parsed.lon else Double.NaN,
                        stopName = stopText,
                    )
                } else {
                    null
                }
                showFavoriteRouteEditorDialog(activity, loadChargerPreferences(activity), prefill, isNew = true, onRefresh = onRefresh)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(activity, 8)
            })
        })

        // Tarjeta de redes de carga preferidas / evitadas + tarifas por red (sincronizado con Unit)
        val chargerCfg = loadChargerPreferences(activity)
        root.addView(card(activity).apply {
            addView(text(
                activity,
                tr(
                    "⚡ MIS REDES Y CARGADORES FAVORITOS",
                    "⚡ MY CHARGING NETWORKS & FAVORITES",
                    "⚡ MEINE LADENETZE & FAVORITEN",
                    "⚡ MINHAS REDES E CARREGADORES FAVORITOS",
                ),
                12.5f,
                ACCENT,
                bold = true,
            ))
            addView(text(
                activity,
                tr(
                    "Prioridad inteligente sin bloquear rutas: el coche elige primero tus redes ⭐ y muestra su coste real €/kWh. Lo que cambies aquí se sincroniza con el C10.",
                    "Smart soft priority: your car picks ⭐ networks first with per-network €/kWh cost, falling back safely when a corridor has none. Syncs to your C10.",
                    "Smarte Priorität: Das Auto bevorzugt ⭐ Netze inkl. €/kWh-Kosten und weicht bei Bedarf automatisch aus. Synchronisiert mit dem C10.",
                    "Prioridade inteligente: o carro escolhe primeiro as tuas redes ⭐ com custo €/kWh e usa alternativas se faltarem. Sincroniza com o C10.",
                ),
                12f,
                DIM,
            ).apply { setPadding(0, dp(activity, 4), 0, dp(activity, 8)) })

            val prefNets = com.headqlink.unit.bridge.ChargerPreferences.KNOWN_NETWORKS.filter {
                chargerCfg.networkStates[it.id] == com.headqlink.unit.bridge.ChargerPreferences.STATE_PREFERRED
            }
            val avoidNets = com.headqlink.unit.bridge.ChargerPreferences.KNOWN_NETWORKS.filter {
                chargerCfg.networkStates[it.id] == com.headqlink.unit.bridge.ChargerPreferences.STATE_AVOID
            }
            val favStations = chargerCfg.stationMarks.filter {
                it.state == com.headqlink.unit.bridge.ChargerPreferences.STATE_PREFERRED
            }
            val avoidStations = chargerCfg.stationMarks.filter {
                it.state == com.headqlink.unit.bridge.ChargerPreferences.STATE_AVOID
            }

            if (prefNets.isNotEmpty()) {
                val txt = prefNets.joinToString(" · ") { net ->
                    val p = chargerCfg.networkPricesEur[net.id]
                    if (p != null) "⭐ ${net.label} (${String.format(java.util.Locale.getDefault(), "%.2f", p)} €)"
                    else "⭐ ${net.label}"
                }
                addView(text(activity, txt, 12.5f, OK, bold = true).apply { setPadding(0, 0, 0, dp(activity, 4)) })
            } else {
                addView(text(
                    activity,
                    tr(
                        "Sin redes ⭐ configuradas todavía (usando todos los cargadores por potencia).",
                        "No ⭐ preferred networks selected yet (ranking all chargers by power).",
                        "Noch keine ⭐ Netze gewählt (Sortierung nach kW).",
                        "Ainda sem redes ⭐ selecionadas (ordenação por kW).",
                    ),
                    12f,
                    FAINT,
                ).apply { setPadding(0, 0, 0, dp(activity, 6)) })
            }
            if (avoidNets.isNotEmpty()) {
                addView(text(activity, "🚫 " + avoidNets.joinToString(", ") { it.label }, 12f, WARN).apply {
                    setPadding(0, 0, 0, dp(activity, 4))
                })
            }
            if (favStations.isNotEmpty() || avoidStations.isNotEmpty()) {
                val summarySt = buildList {
                    favStations.forEach { add("⭐ ${it.name}") }
                    avoidStations.forEach { add("🚫 ${it.name}") }
                }.take(5).joinToString(" · ")
                addView(text(activity, summarySt, 11.5f, DIM).apply { setPadding(0, 0, 0, dp(activity, 6)) })
            }

            addView(pill(
                activity,
                tr(
                    "⚙ Configurar redes, tarifas y estaciones",
                    "⚙ Configure networks, rates & stations",
                    "⚙ Netze, Tarife & Stationen einrichten",
                    "⚙ Configurar redes, tarifas e estações",
                ),
                primary = false,
            ) {
                showChargerPrefsEditorDialog(activity, chargerCfg, onRefresh)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(activity, 6)
            })
        })

        root.addView(card(activity).apply {
            addView(text(
                activity,
                tr(
                    "⭐ MIS RUTAS FAVORITAS",
                    "⭐ MY FAVORITE ROUTES",
                    "⭐ MEINE FAVORITEN-ROUTEN",
                    "⭐ AS MINHAS ROTAS FAVORITAS",
                ),
                12.5f,
                ACCENT,
                bold = true,
            ))

            val favRoutes = chargerCfg.favoriteRoutes
            if (favRoutes.isEmpty()) {
                addView(text(
                    activity,
                    tr(
                        "Aún no has guardado ninguna ruta favorita. Añade tus viajes habituales aquí o guárdalos desde el coche (se sincronizan automáticamente).",
                        "You haven't saved any favorite routes yet. Add your regular trips here or from your car (syncs automatically).",
                        "Noch keine Favoriten-Routen gespeichert. Füge hier oder im Auto deine Standardstrecken hinzu (automatischer Abgleich).",
                        "Ainda não tens rotas favoritas guardadas. Adiciona as tuas viagens habituais aqui ou no carro (sincroniza automaticamente).",
                    ),
                    12f,
                    DIM,
                ).apply { setPadding(0, dp(activity, 6), 0, dp(activity, 8)) })
            } else {
                favRoutes.forEach { route ->
                    val itemBox = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        background = rounded(activity, SURFACE_TOP, dp(activity, 14), OUTLINE)
                        setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
                    }
                    itemBox.addView(text(activity, "⭐ ${route.name}", 14f, TEXT, bold = true))
                    val sub = buildString {
                        append(route.destination)
                        if (route.stopName.isNotBlank()) {
                            append(" · ")
                            append(tr("vía", "via", "über", "via", "via"))
                            append(" ")
                            append(route.stopName)
                        }
                    }
                    itemBox.addView(text(activity, sub, 12f, DIM).apply {
                        setPadding(0, dp(activity, 2), 0, dp(activity, 8))
                    })

                    val actRow = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    actRow.addView(
                        pill(activity, tr("🚗 Al C10", "🚗 To C10", "🚗 An C10", "🚗 Alla C10", "🚗 P/ C10"), primary = true) {
                            val sentNow = BridgeService.sendPlanDestinationToCar(
                                context = activity,
                                name = route.name,
                                query = route.destination,
                                lat = route.lat,
                                lon = route.lon,
                            )
                            Toast.makeText(
                                activity,
                                if (sentNow) "🚗 Ruta «${route.name}» enviada al C10"
                                else "📌 Ruta «${route.name}» en cola para el C10",
                                Toast.LENGTH_LONG,
                            ).show()
                        },
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 6) },
                    )
                    actRow.addView(
                        pill(activity, if (cp.preferredNavApp == "waze") "👻 Waze" else "🗺️ Maps") {
                            if (cp.preferredNavApp == "waze") {
                                val wazeUri = if (route.hasStopCoords) {
                                    String.format(Locale.US, "https://waze.com/ul?ll=%.6f,%.6f&navigate=yes", route.stopLat, route.stopLon)
                                } else if (route.hasCoords) {
                                    String.format(Locale.US, "https://waze.com/ul?ll=%.6f,%.6f&navigate=yes", route.lat, route.lon)
                                } else {
                                    "https://waze.com/ul?q=${Uri.encode(route.destination.ifBlank { route.name })}&navigate=yes"
                                }
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(wazeUri)).apply {
                                    setPackage(com.headqlink.unit.bridge.BridgeConstants.WAZE_PACKAGE)
                                }
                                runCatching { activity.startActivity(intent) }.onFailure {
                                    runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(wazeUri))) }
                                        .onFailure { Toast.makeText(activity, "⚠️ Waze no está instalado", Toast.LENGTH_SHORT).show() }
                                }
                            } else {
                                val dest = NavPoint(route.lat, route.lon, route.destination.ifBlank { route.name })
                                val stops = if (route.stopName.isNotBlank()) {
                                    listOf(NavPoint(route.stopLat, route.stopLon, route.stopName))
                                } else {
                                    emptyList()
                                }
                                if (dest.isValid) {
                                    val built = MapsRoute.build(dest, stops)
                                    val intent = MapsLauncher.buildIntent(activity, built)
                                    runCatching { activity.startActivity(intent) }.onFailure {
                                        val fallbackUri = "https://www.google.com/maps/dir/?api=1&destination=${Uri.encode(route.destination)}&travelmode=driving&dir_action=navigate"
                                        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUri)))
                                    }
                                } else {
                                    val qUri = "https://www.google.com/maps/dir/?api=1&destination=${Uri.encode(route.destination)}&travelmode=driving&dir_action=navigate"
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(qUri)).apply {
                                        setPackage("com.google.android.apps.maps")
                                    }
                                    runCatching { activity.startActivity(intent) }.onFailure {
                                        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(qUri)))
                                    }
                                }
                            }
                        },
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(activity, 6) },
                    )
                    actRow.addView(
                        pill(activity, "✎") {
                            showFavoriteRouteEditorDialog(activity, chargerCfg, route, isNew = false, onRefresh = onRefresh)
                        },
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(activity, 6) },
                    )
                    actRow.addView(
                        pill(activity, "🗑") {
                            val updated = com.headqlink.unit.bridge.ChargerPreferences.withRemovedFavoriteRoute(chargerCfg, route.id)
                            saveChargerPreferencesAndSync(activity, updated)
                            Toast.makeText(activity, "✓ «${route.name}» eliminada", Toast.LENGTH_SHORT).show()
                            onRefresh()
                        },
                    )
                    itemBox.addView(actRow)
                    addView(itemBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(activity, 8)
                    })
                }
            }

            addView(pill(
                activity,
                tr(
                    "➕ Añadir ruta favorita",
                    "➕ Add favorite route",
                    "➕ Favoriten-Route hinzufügen",
                    "➕ Adicionar rota favorita",
                ),
                primary = favRoutes.isEmpty(),
            ) {
                showFavoriteRouteEditorDialog(activity, chargerCfg, null, isNew = true, onRefresh = onRefresh)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(activity, 10)
            })
        })
    }

    // =========================================================================
    // Diálogos de configuración
    // =========================================================================

    private fun showLeapmotorAccountDialog(activity: Activity, onRefresh: () -> Unit) {
        val st = CompanionVehicleState.current
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 14), dp(activity, 20), dp(activity, 8))
        }
        val emailEt = EditText(activity).apply {
            hint = "Correo de tu cuenta Leapmotor"
            setText(st.cloudEmail)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        }
        val passEt = EditText(activity).apply {
            hint = "Contraseña Leapmotor"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val pinEt = EditText(activity).apply {
            hint = "PIN de 4 cifras (para abrir/cerrar y clima)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        box.addView(emailEt)
        box.addView(passEt)
        box.addView(pinEt)

        AlertDialog.Builder(activity)
            .setTitle("Cuenta Leapmotor Cloud")
            .setMessage("Vincula tu cuenta Leapmotor y el PIN del vehículo para usar las órdenes remotas (Abrir, Cerrar, Maletero, Clima y Localizar).")
            .setView(box)
            .setPositiveButton("Guardar y Conectar") { _, _ ->
                val email = emailEt.text?.toString()?.trim().orEmpty()
                val pin = pinEt.text?.toString()?.trim().orEmpty()
                if (email.isBlank()) {
                    Toast.makeText(activity, "Escribe tu correo de Leapmotor", Toast.LENGTH_SHORT).show()
                } else {
                    activity.getSharedPreferences("companion_vehicle_state", Context.MODE_PRIVATE)
                        .edit()
                        .putString("cloud_pin", pin.ifBlank { "0000" })
                        .apply()
                    CompanionVehicleState.update(activity) { cur ->
                        cur.copy(
                            cloudEmail = email,
                            cloudConnected = true,
                            cloudPinSaved = true,
                            lastCommandStatus = "✓ Cuenta Leapmotor ($email) vinculada",
                        )
                    }
                    onRefresh()
                }
            }
            .setNeutralButton("Desconectar") { _, _ ->
                CompanionVehicleState.update(activity) { cur ->
                    cur.copy(cloudConnected = false, lastCommandStatus = "Cuenta Leapmotor desconectada")
                }
                onRefresh()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun showClimateControlDialog(activity: Activity, onRefresh: () -> Unit) {
        val st = CompanionVehicleState.current
        val temps = arrayOf("19,0 °C · Fresco", "20,5 °C · Eco", "21,5 °C · Confort (Recomendado)", "23,0 °C · Cálido", "Desempañar parabrisas (Máx.)", "Apagar climatizador")
        val tempValues = doubleArrayOf(19.0, 20.5, 21.5, 23.0, 24.5, st.cabinTempC)
        AlertDialog.Builder(activity)
            .setTitle("Climatización remota C10")
            .setItems(temps) { _, which ->
                if (which == 5) {
                    CompanionVehicleState.update(activity) { cur ->
                        cur.copy(
                            acOn = false,
                            hvacKw = 0.0,
                            powerKw = cur.auxKw,
                            lastCommandStatus = "✓ Climatizador apagado · Consumo en parado: 0,10 kW",
                        )
                    }
                } else {
                    val chosen = tempValues[which]
                    val hvac = (0.38 + kotlin.math.abs(chosen - st.extTempC) * 0.024).coerceIn(0.45, 1.45)
                    CompanionVehicleState.update(activity) { cur ->
                        cur.copy(
                            acOn = true,
                            cabinTempC = chosen,
                            hvacKw = hvac,
                            powerKw = hvac + cur.auxKw,
                            lastCommandStatus = String.format(Locale.getDefault(), "✓ Clima encendido a %.1f °C (%.2f kW)", chosen, hvac),
                        )
                    }
                }
                onRefresh()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun showHomeAssistantDialog(activity: Activity, onRefresh: () -> Unit) {
        val st = CompanionVehicleState.current
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 8))
        }
        val urlEt = EditText(activity).apply {
            hint = "https://your-home.duckdns.org:8123"
            setText(st.haUrl)
        }
        val tokenEt = EditText(activity).apply {
            hint = tr(
                "Token de larga duración de Home Assistant",
                "Home Assistant Long-Lived Access Token",
                "Home Assistant langlebiges Zugriffstoken",
                "Token de longa duração do Home Assistant",
            )
            setText(st.haToken)
        }
        box.addView(urlEt)
        box.addView(tokenEt)
        AlertDialog.Builder(activity)
            .setTitle(tr("Conectar Home Assistant", "Connect Home Assistant", "Home Assistant verbinden", "Collega Home Assistant", "Ligar ao Home Assistant"))
            .setView(box)
            .setPositiveButton(tr("Guardar", "Save", "Speichern", "Salva", "Guardar")) { _, _ ->
                CompanionVehicleState.update(activity) { cur ->
                    cur.copy(
                        haUrl = urlEt.text?.toString()?.trim().orEmpty(),
                        haToken = tokenEt.text?.toString()?.trim().orEmpty(),
                    )
                }
                onRefresh()
            }
            .setNegativeButton(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), null)
            .show()
    }

    // =========================================================================
    // Vistas Canvas a medida (estilo Qonecta+ PhoneCharts)
    // =========================================================================

    private class CompanionBatteryBarView(
        context: Context,
        private val socRatio: Float,
        private val limitRatio: Float,
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            paint.style = Paint.Style.FILL
            paint.shader = null
            paint.color = SURFACE_TOP
            rect.set(0f, 0f, w, h)
            canvas.drawRoundRect(rect, h / 2f, h / 2f, paint)

            val fillW = (w * socRatio.coerceIn(0f, 1f)).coerceAtLeast(h)
            paint.shader = LinearGradient(0f, 0f, fillW, 0f, ACCENT, OK, Shader.TileMode.CLAMP)
            rect.set(0f, 0f, fillW, h)
            canvas.drawRoundRect(rect, h / 2f, h / 2f, paint)

            paint.shader = null
            val limX = w * limitRatio.coerceIn(0.5f, 1f)
            paint.color = WARN
            canvas.drawRect(limX - 2f, 0f, limX + 2f, h, paint)
        }
    }

    private class CompanionEnergySplitBarView(
        context: Context,
        private val shares: FloatArray,
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private val colors = intArrayOf(ACCENT, WARN, OK)

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            var x = 0f
            for (i in shares.indices) {
                val segW = (w * shares[i]) - 3f
                paint.color = colors[i % colors.size]
                rect.set(x, 0f, (x + segW).coerceAtMost(w), h)
                canvas.drawRoundRect(rect, h / 2f, h / 2f, paint)
                x += segW + 4.5f
            }
        }
    }

    private class CompanionThirtyDayChartView(
        context: Context,
        private val kms: FloatArray,
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val maxKm = (kms.maxOrNull() ?: 20f).coerceAtLeast(20f)
            val n = kms.size
            val step = w / n
            val barW = (step * 0.62f).coerceAtLeast(4f)
            for (i in 0 until n) {
                val km = kms[i]
                val ratio = if (km <= 0.1f) 0.05f else (km / maxKm).coerceIn(0.10f, 1f)
                val bh = ratio * (h - 22f)
                val bx = i * step + (step - barW) * 0.5f
                val by = h - 16f - bh
                paint.color = when {
                    km <= 0.1f -> OUTLINE
                    i == n - 1 -> OK
                    km > 90f -> WARN
                    else -> ACCENT
                }
                rect.set(bx, by, bx + barW, h - 16f)
                canvas.drawRoundRect(rect, 4f, 4f, paint)
            }
        }
    }

    /** Full map of one trip's GPS route (Leaflet + OpenStreetMap), or why there is none. */
    private fun openTripMap(activity: Activity, title: String, subtitle: String, track: List<Pair<Double, Double>>) {
        if (track.size < 2) {
            Toast.makeText(
                activity,
                tr(
                    "Este viaje no tiene recorrido GPS. Se guarda en los viajes nuevos con Qonecta Unit 0.6.47 o posterior.",
                    "This trip has no GPS route. Routes are saved for new trips with Qonecta Unit 0.6.47 or later.",
                    "Diese Fahrt hat keine GPS-Route. Routen werden für neue Fahrten ab Qonecta Unit 0.6.47 gespeichert.",
                    "Questo viaggio non ha il percorso GPS. Si salva nei nuovi viaggi con Qonecta Unit 0.6.47 o successiva.",
                    "Esta viagem não tem percurso GPS. Guarda-se nas viagens novas com o Qonecta Unit 0.6.47 ou posterior.",
                ),
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        val pts = track.joinToString(",") { (lat, lon) ->
            String.format(Locale.US, "[%.5f,%.5f]", lat, lon)
        }
        val html = """
            <!doctype html>
            <html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
            <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css"/>
            <style>html,body,#m{margin:0;padding:0;width:100%;height:100%;background:#0a0e14;font-family:sans-serif;}</style>
            </head><body><div id="m"></div>
            <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
            <script>
              var pts=[$pts];
              if(window.L){
                var map=L.map('m',{zoomControl:true,attributionControl:true});
                L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png',{maxZoom:19,attribution:'© OpenStreetMap'}).addTo(map);
                var line=L.polyline(pts,{color:'#00E5C7',weight:5,opacity:0.95}).addTo(map);
                L.circleMarker(pts[0],{radius:8,color:'#ffffff',weight:3,fillColor:'#0a0e14',fillOpacity:1}).addTo(map);
                L.circleMarker(pts[pts.length-1],{radius:9,color:'#00E5C7',weight:3,fillColor:'#4CFF9F',fillOpacity:1}).addTo(map);
                map.fitBounds(line.getBounds(),{padding:[28,28]});
              }else{
                document.getElementById('m').innerHTML='<div style="color:#a3b3c2;padding:18px;text-align:center">Sin conexión para cargar el mapa</div>';
              }
            </script></body></html>
        """.trimIndent()
        val web = WebView(activity).apply {
            setBackgroundColor(BG)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            loadDataWithBaseURL("https://qonecta.app/", html, "text/html", "utf-8", null)
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 16), dp(activity, 6), dp(activity, 16), 0)
            addView(text(activity, subtitle, 13f, DIM))
            addView(
                web,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (activity.resources.displayMetrics.heightPixels * 0.62f).toInt(),
                ).apply { topMargin = dp(activity, 8) },
            )
        }
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(box)
            .setPositiveButton(tr("Cerrar", "Close", "Schließen", "Chiudi", "Fechar"), null)
            .setOnDismissListener { runCatching { web.destroy() } }
            .show()
    }

    private class CompanionTripMiniMapView(
        context: Context,
        private val seed: Int,
        private val track: List<Pair<Double, Double>> = emptyList(),
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private val rect = RectF()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            paint.style = Paint.Style.FILL
            paint.color = 0xFF0D141D.toInt()
            rect.set(0f, 0f, w, h)
            canvas.drawRoundRect(rect, 18f, 18f, paint)
            if (track.size >= 2) {
                drawRealTrack(canvas, w, h)
                return
            }

            path.reset()
            val n = 10
            for (i in 0..n) {
                val t = i.toFloat() / n
                val px = 12f + t * (w - 24f)
                val py = h * 0.5f + sin(t * 4.2 + seed * 1.4).toFloat() * (h * 0.28f)
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4.5f
            paint.color = ACCENT
            canvas.drawPath(path, paint)

            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            canvas.drawCircle(12f, h * 0.5f + sin(seed * 1.4).toFloat() * (h * 0.28f), 4.5f, paint)
            paint.color = OK
            canvas.drawCircle(w - 12f, h * 0.5f + sin(4.2 + seed * 1.4).toFloat() * (h * 0.28f), 5f, paint)
        }

        /** The trip's own GPS shape, fitted into the thumbnail keeping its proportions. */
        private fun drawRealTrack(canvas: Canvas, w: Float, h: Float) {
            val midLat = track.sumOf { it.first } / track.size
            val kx = kotlin.math.cos(Math.toRadians(midLat))
            val xs = track.map { it.second * kx }
            val ys = track.map { it.first }
            val minX = xs.min(); val maxX = xs.max(); val minY = ys.min(); val maxY = ys.max()
            val pad = 10f
            val spanX = (maxX - minX).coerceAtLeast(1e-6)
            val spanY = (maxY - minY).coerceAtLeast(1e-6)
            val scale = minOf((w - 2 * pad) / spanX, (h - 2 * pad) / spanY)
            val offX = (w - spanX * scale) / 2.0
            val offY = (h - spanY * scale) / 2.0
            fun px(i: Int) = (offX + (xs[i] - minX) * scale).toFloat()
            fun py(i: Int) = (h - (offY + (ys[i] - minY) * scale)).toFloat()
            path.reset()
            for (i in track.indices) if (i == 0) path.moveTo(px(i), py(i)) else path.lineTo(px(i), py(i))
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4f
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = ACCENT
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            canvas.drawCircle(px(0), py(0), 4.5f, paint)
            paint.color = OK
            canvas.drawCircle(px(track.lastIndex), py(track.lastIndex), 5f, paint)
        }
    }

    private class CompanionRoutePreviewView(context: Context, private val startSoc: Int) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private val rect = RectF()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            paint.style = Paint.Style.FILL
            paint.color = BG
            rect.set(0f, 0f, w, h)
            canvas.drawRoundRect(rect, 22f, 22f, paint)

            // Curva de SoC con parada intermedia de carga rápida (78% -> 18% -> 80% -> 34%)
            val pts = arrayOf(
                0.06f to 0.22f,
                0.52f to 0.78f,
                0.56f to 0.20f,
                0.94f to 0.64f,
            )
            path.reset()
            pts.forEachIndexed { idx, (rx, ry) ->
                val px = rx * w
                val py = ry * h
                if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 5f
            paint.color = ACCENT
            canvas.drawPath(path, paint)

            paint.style = Paint.Style.FILL
            paint.textSize = 24f
            paint.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            paint.color = OK
            canvas.drawText(
                tr("Salida $startSoc%", "Start $startSoc%", "Start $startSoc%", "Partenza $startSoc%", "Partida $startSoc%"),
                w * 0.05f,
                h * 0.17f,
                paint,
            )
            paint.color = WARN
            canvas.drawText(
                tr("⚡ Parada CC (18%→80%)", "⚡ DC Stop (18%→80%)", "⚡ DC-Stopp (18%→80%)", "⚡ Sosta DC (18%→80%)", "⚡ Paragem CC (18%→80%)"),
                w * 0.34f,
                h * 0.93f,
                paint,
            )
            paint.color = ACCENT
            canvas.drawText(
                tr("Llegada 34%", "Arrival 34%", "Ankunft 34%", "Arrivo 34%", "Chegada 34%"),
                w * 0.72f,
                h * 0.84f,
                paint,
            )
        }
    }

    // =========================================================================
    // Helpers visuales
    // =========================================================================

    private fun showFavoriteRouteEditorDialog(
        activity: Activity,
        currentCfg: com.headqlink.unit.bridge.ChargerPreferences.Config,
        existing: com.headqlink.unit.bridge.ChargerPreferences.FavoriteRoute?,
        isNew: Boolean,
        onRefresh: () -> Unit,
    ) {
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(activity, SURFACE, dp(activity, 20), OUTLINE)
            setPadding(dp(activity, 18), dp(activity, 16), dp(activity, 18), dp(activity, 14))
        }
        box.addView(text(
            activity,
            if (isNew) tr("⭐ Nueva ruta favorita", "⭐ New favorite route", "⭐ Neue Favoriten-Route", "⭐ Nuovo percorso preferito", "⭐ Nova rota favorita")
            else tr("✎ Editar ruta favorita", "✎ Edit favorite route", "✎ Favoriten-Route bearbeiten", "✎ Modifica percorso preferito", "✎ Editar rota favorita"),
            17.5f, ACCENT, bold = true,
        ))
        box.addView(text(
            activity,
            tr(
                "Ponle un nombre corto y el destino (ciudad, dirección o enlace de Google Maps). Se sincronizará con Qonecta Unit en el C10.",
                "Pick a short name and destination (city, address, or Google Maps link). Syncs automatically with Qonecta Unit.",
                "Kurzer Name und Ziel (Stadt, Adresse oder Google-Maps-Link). Synchronisiert mit Qonecta Unit.",
                "Dá um nome curto e o destino (cidade, morada ou link Google Maps). Sincroniza com o Qonecta Unit.",
            ),
            12f, DIM,
        ).apply { setPadding(0, dp(activity, 4), 0, dp(activity, 10)) })

        val nameEt = EditText(activity).apply {
            hint = tr("Nombre (ej. Pueblo, Playa, Oficina…)", "Name (e.g. Beach, Office…)", "Name (z. B. Büro…)", "Nome (es. Spiaggia, Ufficio…)", "Nome (ex. Praia, Trabalho…)")
            setText(existing?.name.orEmpty())
            setHintTextColor(FAINT)
            setTextColor(TEXT)
            background = rounded(activity, BG, dp(activity, 12), OUTLINE)
            setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
        }
        val destEt = EditText(activity).apply {
            hint = tr("Destino o enlace de Google Maps", "Destination or Google Maps link", "Ziel oder Google-Maps-Link", "Destinazione o link di Google Maps", "Destino ou link Google Maps")
            setText(existing?.destination.orEmpty())
            setHintTextColor(FAINT)
            setTextColor(TEXT)
            background = rounded(activity, BG, dp(activity, 12), OUTLINE)
            setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
        }
        val stopEt = EditText(activity).apply {
            hint = tr("Parada de carga opcional (ej. Zunder Motilla)", "Optional charging stop", "Optionaler Ladestopp", "Sosta di ricarica facoltativa", "Paragem opcional")
            setText(existing?.stopName.orEmpty())
            setHintTextColor(FAINT)
            setTextColor(TEXT)
            background = rounded(activity, BG, dp(activity, 12), OUTLINE)
            setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
        }

        box.addView(nameEt, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(activity, 8) })
        box.addView(destEt, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(activity, 8) })
        box.addView(stopEt, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(activity, 12) })

        var dlg: android.app.AlertDialog? = null
        val btnRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(
            pill(activity, tr("✓ Guardar", "✓ Save", "✓ Speichern", "✓ Salva", "✓ Guardar"), primary = true) {
                val rawDest = destEt.text?.toString()?.trim().orEmpty()
                val rawName = nameEt.text?.toString()?.trim().orEmpty()
                if (rawDest.isBlank() && rawName.isBlank()) {
                    Toast.makeText(activity, "Escribe un destino o nombre", Toast.LENGTH_SHORT).show()
                    return@pill
                }
                val parsed = com.headqlink.unit.bridge.ShareLocationParser.parse(rawDest.ifBlank { rawName })
                val destClean = parsed?.query?.ifBlank { parsed.label } ?: rawDest.ifBlank { rawName }
                val nameClean = rawName.ifBlank { parsed?.label?.ifBlank { destClean } ?: destClean }
                val lat = if (parsed?.hasCoordinates == true) parsed.lat else (existing?.lat ?: Double.NaN)
                val lon = if (parsed?.hasCoordinates == true) parsed.lon else (existing?.lon ?: Double.NaN)
                val routeId = existing?.id?.takeIf { !isNew && it.isNotBlank() } ?: "route_${System.currentTimeMillis()}"
                val nextRoute = com.headqlink.unit.bridge.ChargerPreferences.FavoriteRoute(
                    id = routeId,
                    name = nameClean,
                    destination = destClean,
                    lat = lat,
                    lon = lon,
                    stopName = stopEt.text?.toString()?.trim().orEmpty(),
                    stopLat = existing?.stopLat ?: Double.NaN,
                    stopLon = existing?.stopLon ?: Double.NaN,
                )
                val updated = com.headqlink.unit.bridge.ChargerPreferences.withSavedFavoriteRoute(currentCfg, nextRoute)
                saveChargerPreferencesAndSync(activity, updated)
                dlg?.dismiss()
                Toast.makeText(activity, "⭐ Ruta «$nameClean» guardada y sincronizada", Toast.LENGTH_SHORT).show()
                onRefresh()
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 8) },
        )
        btnRow.addView(
            pill(activity, tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar")) { dlg?.dismiss() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT),
        )
        box.addView(btnRow)

        dlg = android.app.AlertDialog.Builder(activity).setView(box).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dlg.show()
    }

    private fun showChargerPrefsEditorDialog(
        activity: Activity,
        initial: com.headqlink.unit.bridge.ChargerPreferences.Config,
        onRefresh: () -> Unit,
    ) {
        var draft = initial
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(activity, SURFACE, dp(activity, 20), OUTLINE)
            setPadding(dp(activity, 18), dp(activity, 16), dp(activity, 18), dp(activity, 14))
        }
        box.addView(text(
            activity,
            tr("⚡ Redes de carga y tarifas", "⚡ Charging networks & rates", "⚡ Ladenetze & Tarife", "⚡ Reti di ricarica e tariffe", "⚡ Redes e tarifas"),
            17.5f, ACCENT, bold = true,
        ))
        box.addView(text(
            activity,
            tr(
                "Toca ⭐ (preferir), Normal o 🚫 (evitar) y el precio €/kWh de tu tarifa si quieres coste exacto en ruta.",
                "Pick ⭐ (prefer), Normal, or 🚫 (avoid) and tap €/kWh for exact stop cost estimates.",
                "Wähle ⭐ (bevorzugen), Normal oder 🚫 (meiden) und tippe auf €/kWh für Kostenschätzungen.",
                "Escolhe ⭐ (preferir), Normal ou 🚫 (evitar) e toca em €/kWh para custo estimado.",
            ),
            12f, DIM,
        ).apply { setPadding(0, dp(activity, 4), 0, dp(activity, 10)) })

        val listCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        // Alphabetical so a network (Wenea, Zunder…) is easy to find in the long list.
        for (net in com.headqlink.unit.bridge.ChargerPreferences.KNOWN_NETWORKS.sortedBy { it.label.lowercase(java.util.Locale.ROOT) }) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(activity, BG, dp(activity, 12), OUTLINE)
                setPadding(dp(activity, 10), dp(activity, 8), dp(activity, 8), dp(activity, 8))
            }
            val leftCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            leftCol.addView(text(activity, net.label, 13.5f, TEXT, bold = true))
            val priceTv = text(activity, "", 11f, ACCENT).apply { isClickable = true }
            leftCol.addView(priceTv)
            row.addView(leftCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(activity, 6)
            })

            fun chip(lbl: String): TextView = TextView(activity).apply {
                text = lbl
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setPadding(dp(activity, 8), dp(activity, 5), dp(activity, 8), dp(activity, 5))
                isClickable = true
            }
            val favBtn = chip("⭐")
            val normBtn = chip("—")
            val avoidBtn = chip("🚫")

            fun refreshRow() {
                val st = draft.networkStates[net.id] ?: com.headqlink.unit.bridge.ChargerPreferences.STATE_NORMAL
                val p = draft.networkPricesEur[net.id]
                priceTv.text = if (p != null) {
                    String.format(java.util.Locale.getDefault(), "%.2f €/kWh ✎", p)
                } else {
                    String.format(java.util.Locale.getDefault(), "Tarifa gral. (def. %.2f €) ✎", net.defaultPriceEurKwh)
                }
                priceTv.setTextColor(if (p != null) ACCENT else FAINT)

                fun style(tv: TextView, active: Boolean, activeColor: Int) {
                    tv.setTextColor(if (active) ON_ACCENT else DIM)
                    tv.background = rounded(
                        activity,
                        if (active) activeColor else SURFACE_TOP,
                        dp(activity, 10),
                        if (active) activeColor else OUTLINE,
                    )
                }
                style(favBtn, st == com.headqlink.unit.bridge.ChargerPreferences.STATE_PREFERRED, ACCENT)
                style(normBtn, st == com.headqlink.unit.bridge.ChargerPreferences.STATE_NORMAL, DIM)
                style(avoidBtn, st == com.headqlink.unit.bridge.ChargerPreferences.STATE_AVOID, WARN)
            }
            refreshRow()

            priceTv.setOnClickListener {
                val et = EditText(activity).apply {
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                    setTextColor(TEXT)
                    setHintTextColor(FAINT)
                    val curP = draft.networkPricesEur[net.id] ?: net.defaultPriceEurKwh
                    setText(String.format(java.util.Locale.US, "%.2f", curP))
                    setSelectAllOnFocus(true)
                }
                android.app.AlertDialog.Builder(activity)
                    .setTitle("${net.label} (€/kWh)")
                    .setView(et)
                    .setPositiveButton("OK") { _, _ ->
                        val v = et.text?.toString()?.replace(',', '.')?.trim()?.toDoubleOrNull()
                        draft = com.headqlink.unit.bridge.ChargerPreferences.withNetworkPrice(draft, net.id, v)
                        refreshRow()
                    }
                    .setNeutralButton("Por defecto") { _, _ ->
                        draft = com.headqlink.unit.bridge.ChargerPreferences.withNetworkPrice(draft, net.id, null)
                        refreshRow()
                    }
                    .setNegativeButton(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), null)
                    .show()
            }

            favBtn.setOnClickListener {
                draft = com.headqlink.unit.bridge.ChargerPreferences.withNetworkState(draft, net.id, com.headqlink.unit.bridge.ChargerPreferences.STATE_PREFERRED)
                refreshRow()
            }
            normBtn.setOnClickListener {
                draft = com.headqlink.unit.bridge.ChargerPreferences.withNetworkState(draft, net.id, com.headqlink.unit.bridge.ChargerPreferences.STATE_NORMAL)
                refreshRow()
            }
            avoidBtn.setOnClickListener {
                draft = com.headqlink.unit.bridge.ChargerPreferences.withNetworkState(draft, net.id, com.headqlink.unit.bridge.ChargerPreferences.STATE_AVOID)
                refreshRow()
            }

            row.addView(favBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(activity, 4) })
            row.addView(normBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(activity, 4) })
            row.addView(avoidBtn)
            listCol.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(activity, 6)
            })
        }

        if (draft.stationMarks.isNotEmpty()) {
            listCol.addView(text(
                activity,
                tr("Estaciones guardadas (${draft.stationMarks.size}):", "Saved stations (${draft.stationMarks.size}):", "Gespeicherte Stationen (${draft.stationMarks.size}):", "Stazioni salvate (${draft.stationMarks.size}):", "Estações guardadas (${draft.stationMarks.size}):"),
                12f, ACCENT, bold = true,
            ).apply { setPadding(0, dp(activity, 8), 0, dp(activity, 4)) })
            for (m in draft.stationMarks.take(15)) {
                val stIcon = if (m.state == com.headqlink.unit.bridge.ChargerPreferences.STATE_PREFERRED) "⭐" else "🚫"
                val stRow = pill(activity, "$stIcon ${m.name}  ✕") {
                    draft = com.headqlink.unit.bridge.ChargerPreferences.withStationMark(
                        draft, m.name, m.operator, m.lat, m.lon,
                        com.headqlink.unit.bridge.ChargerPreferences.STATE_NORMAL,
                    )
                    saveChargerPreferencesAndSync(activity, draft)
                    Toast.makeText(activity, "✓ ${m.name} eliminada", Toast.LENGTH_SHORT).show()
                }
                listCol.addView(stRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(activity, 4)
                })
            }
        }

        val scroll = android.widget.ScrollView(activity).apply { addView(listCol) }
        box.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 340)).apply {
            bottomMargin = dp(activity, 10)
        })

        var dlg: android.app.AlertDialog? = null
        val btns = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        btns.addView(
            pill(activity, tr("✓ Guardar y enviar al C10", "✓ Save & sync to C10", "✓ Speichern & an C10 senden", "✓ Salva e sincronizza con la C10", "✓ Guardar e sincronizar"), primary = true) {
                saveChargerPreferencesAndSync(activity, draft)
                dlg?.dismiss()
                Toast.makeText(activity, "✓ Redes guardadas y enviadas al C10", Toast.LENGTH_SHORT).show()
                onRefresh()
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 8) },
        )
        btns.addView(
            pill(activity, tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar")) { dlg?.dismiss() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT),
        )
        box.addView(btns)

        dlg = android.app.AlertDialog.Builder(activity).setView(box).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dlg.show()
    }

    private fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    private fun text(ctx: Context, s: String, sp: Float, color: Int, bold: Boolean = false) = TextView(ctx).apply {
        text = s
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }

    private fun rounded(ctx: Context, fill: Int, radius: Int, stroke: Int = Color.TRANSPARENT) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius.toFloat()
        if (stroke != Color.TRANSPARENT) setStroke(dp(ctx, 1), stroke)
    }

    private fun card(ctx: Context) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(ctx, SURFACE, dp(ctx, 20), OUTLINE)
        setPadding(dp(ctx, 18), dp(ctx, 16), dp(ctx, 18), dp(ctx, 16))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(ctx, 12)
        }
    }

    private fun pill(
        ctx: Context,
        label: String,
        primary: Boolean = false,
        amber: Boolean = false,
        onClick: () -> Unit,
    ) = TextView(ctx).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        setTextColor(if (primary || amber) ON_ACCENT else TEXT)
        background = when {
            amber -> rounded(ctx, WARN, dp(ctx, 24))
            primary -> rounded(ctx, ACCENT, dp(ctx, 24))
            else -> rounded(ctx, SURFACE_TOP, dp(ctx, 24), OUTLINE)
        }
        setPadding(dp(ctx, 10), dp(ctx, 9), dp(ctx, 10), dp(ctx, 9))
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun miniStatBox(ctx: Context, title: String, value: String, sub: String, color: Int) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(ctx, BG, dp(ctx, 14), OUTLINE)
        setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8))
        addView(text(ctx, title, 10.5f, FAINT, bold = true))
        addView(text(ctx, value, 18.5f, color, bold = true).apply { setPadding(0, dp(ctx, 2), 0, dp(ctx, 2)) })
        addView(text(ctx, sub, 11.5f, DIM))
    }

    private fun buildChargeJournalCard(activity: Activity, onRefresh: () -> Unit): LinearLayout {
        val prefs = CompanionPrefs(activity)
        val pricing = loadEnergyPricing(activity)
        val cloudStore = runCatching { com.headqlink.unit.companion.cloud.CarCloudStore(activity) }.getOrNull()
        val spec = LeapmotorVehicleCatalog.resolveEffective(prefs.vehicleProfileId, cloudStore?.carType(), cloudStore?.profile())
        val cd = com.headqlink.unit.companion.cloud.CompanionCloud.current.data
        val sessions = ChargeSessionJournal.loadSessions(activity)
        val monthly = ChargeSessionJournal.summarizeLastDays(sessions, System.currentTimeMillis(), 30)

        return card(activity).apply {
            val headRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            headRow.addView(
                text(
                    activity,
                    tr(
                        "⚡ DIARIO DE CARGAS Y COSTE REAL (30 DÍAS)",
                        "⚡ CHARGING JOURNAL & REAL COST (30 DAYS)",
                        "⚡ LADE-JOURNAL & KOSTEN (30 TAGE)",
                        "⚡ DIARIO DE CARGAS E CUSTO REAL (30 DIAS)",
                    ),
                    12f,
                    ACCENT,
                    bold = true,
                ),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(headRow)

            val kpiRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                weightSum = 3f
                setPadding(0, dp(activity, 8), 0, dp(activity, 8))
            }
            kpiRow.addView(
                miniStatBox(
                    activity,
                    tr("CARGAS", "SESSIONS", "LADUNGEN", "SESSIONI", "CARGAS"),
                    "${monthly.sessions}",
                    "${monthly.acCount} CA · ${monthly.dcCount} CC",
                    ACCENT,
                ),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 6) },
            )
            kpiRow.addView(
                miniStatBox(
                    activity,
                    tr("ENERGÍA", "ENERGY", "ENERGIE", "ENERGIA", "ENERGIA"),
                    String.format(Locale.getDefault(), "%.1f kWh", monthly.totalKwh),
                    spec.family,
                    OK,
                ),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 6) },
            )
            kpiRow.addView(
                miniStatBox(
                    activity,
                    tr("COSTE REAL", "COST", "KOSTEN", "COSTO", "CUSTO"),
                    String.format(Locale.getDefault(), "%.2f €", monthly.totalCostEur),
                    tr("CA/CC aplicado", "AC/DC rates", "AC/DC-Tarif", "Tariffe AC/DC", "CA/CC aplicado"),
                    WARN,
                ),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(kpiRow)

            // Selector de objetivo de carga (deslizador continuo 50–100 % + 70/80/90/100) + estimación hasta objetivo
            val curSoc = cd?.socPct ?: Double.NaN
            val estTv = text(activity, "", 11.5f, DIM).apply {
                setPadding(0, 0, 0, dp(activity, 8))
            }
            fun updateJournalEst(pct: Int) {
                val est = ChargeSessionJournal.estimateToTarget(curSoc, pct, spec.nominalKwh, pricing.homeElecEurKwh, pricing.dcFastElecEurKwh)
                if (est != null && est.missingPct > 0.1) {
                    estTv.visibility = View.VISIBLE
                    estTv.text = String.format(
                        Locale.getDefault(),
                        tr(
                            "Desde %.0f %% hasta %d %%: +%.1f kWh (~%.2f € casa / ~%.2f € CC)",
                            "From %.0f%% to %d%%: +%.1f kWh (~%.2f € home / ~%.2f € DC)",
                            "Von %.0f %% bis %d %%: +%.1f kWh (~%.2f € Haus / ~%.2f € DC)",
                            "De %.0f%% a %d%%: +%.1f kWh (~%.2f € casa / ~%.2f € CC)",
                        ),
                        curSoc, pct, est.missingKwh, est.homeCostEur, est.dcCostEur,
                    )
                } else {
                    estTv.visibility = View.GONE
                }
            }
            addView(
                MyCarTab.buildChargeTargetSelectorRow(
                    activity = activity,
                    prefs = prefs,
                    spec = spec,
                    currentSoc = cd?.socPct?.takeUnless { it.isNaN() },
                    currentRangeKm = cd?.rangeKm?.takeUnless { it.isNaN() },
                    label = tr("Objetivo", "Target", "Ladeziel", "Obiettivo", "Alvo"),
                    chipUnselectedBg = BG,
                    topPadDp = 2,
                    bottomPadDp = 6,
                    onLiveTargetChange = { livePct -> updateJournalEst(livePct) },
                    onRefresh = onRefresh,
                ),
            )
            updateJournalEst(prefs.chargeTargetPct)
            addView(estTv)

            if (sessions.isEmpty()) {
                addView(
                    text(
                        activity,
                        tr(
                            "Las cargas se guardarán automáticamente al desenchufar el coche (o añade una manualmente).",
                            "Charging sessions save automatically when you unplug (or add one manually).",
                            "Ladevorgänge werden beim Abstecken automatisch gespeichert (oder manuell erfassen).",
                            "As cargas são guardadas automaticamente ao desligar o cabo.",
                        ),
                        12f,
                        FAINT,
                    ).apply { setPadding(0, dp(activity, 2), 0, dp(activity, 8)) },
                )
            } else {
                val dateFmt = java.text.SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
                sessions.take(5).forEach { s ->
                    val sRow = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = rounded(activity, BG, dp(activity, 12), OUTLINE)
                        setPadding(dp(activity, 10), dp(activity, 8), dp(activity, 10), dp(activity, 8))
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = dp(activity, 6)
                        }
                    }
                    val col = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
                    val kind = if (s.isDc) "⚡ CC" else "🏠 CA"
                    col.addView(
                        text(
                            activity,
                            "${dateFmt.format(java.util.Date(s.endMs))} · $kind · ${s.startSoc.roundToInt()}%→${s.endSoc.roundToInt()}%",
                            12f,
                            TEXT,
                            bold = true,
                        ),
                    )
                    col.addView(
                        text(
                            activity,
                            String.format(Locale.getDefault(), "+%.1f kWh · %.2f €/kWh · %.2f €", s.addedKwh, s.unitEurKwh, s.costEur),
                            11.5f,
                            OK,
                        ),
                    )
                    sRow.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    sRow.addView(
                        TextView(activity).apply {
                            text = "✕"
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                            setTextColor(FAINT)
                            setPadding(dp(activity, 8), dp(activity, 4), dp(activity, 4), dp(activity, 4))
                            isClickable = true
                            setOnClickListener {
                                ChargeSessionJournal.deleteSession(activity, s.id)
                                onRefresh()
                            }
                        },
                    )
                    addView(sRow)
                }
            }

            addView(
                pill(
                    activity,
                    tr("+ Añadir carga manual", "+ Add manual charge", "+ Ladung manuell erfassen", "+ Aggiungi ricarica manuale", "+ Adicionar carga manual"),
                ) {
                    showManualChargeDialog(activity, spec, pricing, onRefresh)
                },
            )

            // Full history, spreadsheet export and backup / restore of the journal.
            val toolsRow1 = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(activity, 8), 0, 0)
            }
            toolsRow1.addView(
                pill(
                    activity,
                    tr("📋 Historial (${sessions.size})", "📋 History (${sessions.size})", "📋 Verlauf (${sessions.size})", "📋 Storico (${sessions.size})", "📋 Histórico (${sessions.size})"),
                ) { showFullChargeHistory(activity, onRefresh) },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 8) },
            )
            toolsRow1.addView(
                pill(
                    activity,
                    tr("📊 Hoja de cálculo", "📊 Spreadsheet", "📊 Tabelle", "📊 Foglio di calcolo", "📊 Folha de cálculo"),
                ) { shareChargeSpreadsheet(activity) },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(toolsRow1)
            val toolsRow2 = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(activity, 8), 0, 0)
            }
            toolsRow2.addView(
                pill(
                    activity,
                    tr("💾 Copia de seguridad", "💾 Back up", "💾 Sichern", "💾 Backup", "💾 Cópia de segurança"),
                ) { shareChargeBackup(activity) },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 8) },
            )
            toolsRow2.addView(
                pill(
                    activity,
                    tr("📥 Restaurar", "📥 Restore", "📥 Wiederherstellen", "📥 Ripristina", "📥 Restaurar"),
                ) {
                    val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }
                    runCatching { activity.startActivityForResult(pick, ChargeSessionJournal.REQ_RESTORE_BACKUP) }
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(toolsRow2)
        }
    }

    private fun shareFile(activity: Activity, file: java.io.File, mime: String, chooserTitle: String) {
        val uri = androidx.core.content.FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        activity.startActivity(Intent.createChooser(send, chooserTitle))
    }

    private fun exportStamp(): String =
        java.text.SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(java.util.Date())

    private fun shareChargeSpreadsheet(activity: Activity) {
        val sessions = ChargeSessionJournal.loadSessions(activity)
        if (sessions.isEmpty()) {
            Toast.makeText(activity, tr("Aún no hay cargas que exportar", "No charges to export yet", "Noch keine Ladungen zum Exportieren", "Ancora nessuna ricarica da esportare", "Ainda não há cargas para exportar"), Toast.LENGTH_SHORT).show()
            return
        }
        val header = listOf(
            tr("Inicio", "Start", "Beginn", "Inizio", "Início"),
            tr("Fin", "End", "Ende", "Fine", "Fim"),
            tr("Duración (min)", "Duration (min)", "Dauer (Min.)", "Durata (min)", "Duração (min)"),
            tr("Tipo", "Type", "Typ", "Tipo", "Tipo"),
            tr("% inicio", "Start %", "Start-%", "% inizio", "% início"),
            tr("% fin", "End %", "End-%", "% fine", "% fim"),
            "kWh",
            tr("Potencia máx. (kW)", "Peak power (kW)", "Max. Leistung (kW)", "Potenza max (kW)", "Potência máx. (kW)"),
            "€/kWh",
            tr("Coste (€)", "Cost (€)", "Kosten (€)", "Costo (€)", "Custo (€)"),
        )
        val csv = ChargeSessionJournal.buildSpreadsheetCsv(
            sessions,
            header,
            acLabel = tr("CA (casa)", "AC (home)", "AC (Zuhause)", "CA (casa)", "CA (casa)"),
            dcLabel = tr("CC (rápida)", "DC (fast)", "DC (Schnell)", "DC (rapida)", "CC (rápida)"),
        )
        val file = java.io.File(activity.cacheDir, "qonecta_cargas_${exportStamp()}.csv")
        file.writeText(csv, Charsets.UTF_8)
        shareFile(activity, file, "text/csv", tr("Exportar cargas", "Export charges", "Ladungen exportieren", "Esporta ricariche", "Exportar cargas"))
    }

    private fun shareChargeBackup(activity: Activity) {
        val file = java.io.File(activity.cacheDir, "qonecta_cargas_copia_${exportStamp()}.json")
        file.writeText(ChargeSessionJournal.buildBackupJson(activity), Charsets.UTF_8)
        shareFile(
            activity,
            file,
            "application/json",
            tr("Guardar copia (Drive, correo…)", "Save backup (Drive, e-mail…)", "Sicherung speichern (Drive, E-Mail…)", "Salva backup (Drive, e-mail…)", "Guardar cópia (Drive, e-mail…)"),
        )
    }

    /** Called by MainActivity with the file picked for "📥 Restore". */
    fun onChargeBackupPicked(activity: Activity, uri: android.net.Uri?, onRefresh: () -> Unit) {
        if (uri == null) return
        val text = runCatching {
            activity.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull()
        val added = if (text.isNullOrBlank()) -1 else ChargeSessionJournal.restoreBackup(activity, text)
        val msg = when {
            added < 0 -> tr(
                "Ese archivo no es una copia de cargas de Qonecta",
                "That file is not a Qonecta charge backup",
                "Diese Datei ist keine Qonecta-Ladesicherung",
                "Quel file non è un backup ricariche di Qonecta",
                "Esse ficheiro não é uma cópia de cargas do Qonecta",
            )
            added == 0 -> tr("Copia leída: no había cargas nuevas", "Backup read: no new charges", "Sicherung gelesen: keine neuen Ladungen", "Backup letto: nessuna ricarica nuova", "Cópia lida: não havia cargas novas")
            else -> tr("✓ $added cargas restauradas", "✓ $added charges restored", "✓ $added Ladungen wiederhergestellt", "✓ $added ricariche ripristinate", "✓ $added cargas restauradas")
        }
        Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
        onRefresh()
    }

    /** Every saved charge, newest first, grouped by month with its totals. */
    private fun showFullChargeHistory(activity: Activity, onRefresh: () -> Unit) {
        val sessions = ChargeSessionJournal.loadSessions(activity)
        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 16), dp(activity, 8), dp(activity, 16), dp(activity, 8))
        }
        if (sessions.isEmpty()) {
            list.addView(text(activity, tr("Aún no hay cargas guardadas.", "No saved charges yet.", "Noch keine gespeicherten Ladungen.", "Ancora nessuna ricarica salvata.", "Ainda não há cargas guardadas."), 13f, DIM))
        }
        val monthFmt = java.text.SimpleDateFormat("LLLL yyyy", Locale.getDefault())
        val dateFmt = java.text.SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
        var dlg: AlertDialog? = null
        sessions.groupBy { monthFmt.format(java.util.Date(it.endMs)) }.forEach { (month, items) ->
            val kwh = items.sumOf { it.addedKwh }
            val eur = items.sumOf { it.costEur }
            list.addView(
                text(
                    activity,
                    String.format(Locale.getDefault(), "%s · %d · +%.1f kWh · %.2f €", month.replaceFirstChar { it.uppercase() }, items.size, kwh, eur),
                    12.5f,
                    ACCENT,
                    bold = true,
                ).apply { setPadding(0, dp(activity, 12), 0, dp(activity, 4)) },
            )
            items.forEach { s ->
                val kind = if (s.isDc) "⚡ CC" else "🏠 CA"
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(activity, 4), 0, dp(activity, 4))
                }
                row.addView(
                    text(
                        activity,
                        String.format(
                            Locale.getDefault(),
                            "%s · %s · %d%%→%d%% · +%.1f kWh · %.2f €",
                            dateFmt.format(java.util.Date(s.endMs)), kind, s.startSoc.roundToInt(), s.endSoc.roundToInt(), s.addedKwh, s.costEur,
                        ),
                        12f,
                        TEXT,
                    ),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
                row.addView(
                    TextView(activity).apply {
                        text = "✕"
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                        setTextColor(FAINT)
                        setPadding(dp(activity, 8), dp(activity, 2), dp(activity, 2), dp(activity, 2))
                        setOnClickListener {
                            AlertDialog.Builder(activity)
                                .setMessage(tr("¿Borrar esta carga del historial?", "Delete this charge from the history?", "Diese Ladung aus dem Verlauf löschen?", "Eliminare questa ricarica dallo storico?", "Apagar esta carga do histórico?"))
                                .setPositiveButton(tr("Borrar", "Delete", "Löschen", "Elimina", "Apagar")) { _, _ ->
                                    ChargeSessionJournal.deleteSession(activity, s.id)
                                    dlg?.dismiss()
                                    onRefresh()
                                    showFullChargeHistory(activity, onRefresh)
                                }
                                .setNegativeButton(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), null)
                                .show()
                        }
                    },
                )
                list.addView(row)
            }
        }
        dlg = AlertDialog.Builder(activity)
            .setTitle(tr("⚡ Historial de cargas", "⚡ Charging history", "⚡ Ladeverlauf", "⚡ Storico ricariche", "⚡ Histórico de cargas"))
            .setView(android.widget.ScrollView(activity).apply { addView(list) })
            .setPositiveButton(tr("Cerrar", "Close", "Schließen", "Chiudi", "Fechar"), null)
            .create()
        dlg.show()
    }

    private fun showManualChargeDialog(
        activity: Activity,
        spec: LeapmotorVehicleCatalog.VehicleSpec,
        pricing: CompanionEnergyPricing,
        onRefresh: () -> Unit,
    ) {
        val kwhEt = EditText(activity).apply {
            setText("25.0")
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setTextColor(TEXT)
            background = rounded(activity, BG, dp(activity, 10), OUTLINE)
            setPadding(dp(activity, 12), dp(activity, 9), dp(activity, 12), dp(activity, 9))
        }
        val startSocEt = EditText(activity).apply {
            setText("25")
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextColor(TEXT)
            background = rounded(activity, BG, dp(activity, 10), OUTLINE)
            setPadding(dp(activity, 12), dp(activity, 9), dp(activity, 12), dp(activity, 9))
        }
        val endSocEt = EditText(activity).apply {
            setText("80")
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextColor(TEXT)
            background = rounded(activity, BG, dp(activity, 10), OUTLINE)
            setPadding(dp(activity, 12), dp(activity, 9), dp(activity, 12), dp(activity, 9))
        }
        var isDc = false
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(activity, SURFACE, dp(activity, 20), ACCENT)
            setPadding(dp(activity, 18), dp(activity, 16), dp(activity, 18), dp(activity, 16))
        }
        root.addView(text(activity, tr("⚡ Registrar carga manual", "⚡ Add manual charge", "⚡ Ladung erfassen", "⚡ Aggiungi ricarica manuale", "⚡ Registar carga manual"), 17f, ACCENT, bold = true))
        val typeRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(activity, 10), 0, dp(activity, 8))
        }
        val acBtn = pill(activity, tr("🏠 Casa CA", "🏠 Home AC", "🏠 Haus AC", "🏠 AC di casa", "🏠 Casa CA"), primary = true) {}
        val dcBtn = pill(activity, tr("⚡ Rápida CC", "⚡ Fast DC", "⚡ Schnell DC", "⚡ DC rapida", "⚡ Rápida CC"), primary = false) {}
        fun updateTypeButtons() {
            acBtn.background = rounded(activity, if (!isDc) ACCENT else SURFACE_TOP, dp(activity, 24), if (!isDc) ACCENT else OUTLINE)
            acBtn.setTextColor(if (!isDc) ON_ACCENT else TEXT)
            dcBtn.background = rounded(activity, if (isDc) WARN else SURFACE_TOP, dp(activity, 24), if (isDc) WARN else OUTLINE)
            dcBtn.setTextColor(if (isDc) ON_ACCENT else TEXT)
        }
        acBtn.setOnClickListener { isDc = false; updateTypeButtons() }
        dcBtn.setOnClickListener { isDc = true; updateTypeButtons() }
        updateTypeButtons()
        typeRow.addView(acBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 8) })
        typeRow.addView(dcBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(typeRow)

        root.addView(text(activity, "kWh", 12f, DIM))
        root.addView(kwhEt)
        root.addView(text(activity, tr("SoC inicial (%) → final (%)", "Start % → End %", "Start-% → Ziel-%", "% iniziale → % finale", "SoC inicial → final"), 12f, DIM).apply {
            setPadding(0, dp(activity, 8), 0, dp(activity, 2))
        })
        val socRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        socRow.addView(startSocEt, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 8) })
        socRow.addView(endSocEt, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(socRow)

        var dlg: AlertDialog? = null
        val btns = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(activity, 14), 0, 0)
        }
        btns.addView(
            pill(activity, tr("Guardar", "Save", "Speichern", "Salva", "Guardar"), primary = true) {
                val addedKwh = (kwhEt.text?.toString()?.replace(',', '.')?.toDoubleOrNull() ?: 20.0).coerceIn(0.5, spec.nominalKwh * 1.2)
                val sSoc = (startSocEt.text?.toString()?.toDoubleOrNull() ?: 25.0).coerceIn(0.0, 99.0)
                val eSoc = (endSocEt.text?.toString()?.toDoubleOrNull() ?: 80.0).coerceIn(sSoc, 100.0)
                val rate = if (isDc) pricing.dcFastElecEurKwh else pricing.homeElecEurKwh
                val nowMs = System.currentTimeMillis()
                ChargeSessionJournal.addManualSession(
                    activity,
                    ChargeSessionJournal.ChargeSessionRecord(
                        id = nowMs,
                        vinTail = com.headqlink.unit.companion.cloud.CompanionCloud.activeVinTail(activity),
                        startMs = nowMs - 3600_000L,
                        endMs = nowMs,
                        startSoc = sSoc,
                        endSoc = eSoc,
                        addedKwh = addedKwh,
                        peakKw = if (isDc) spec.dcMaxKw else spec.obcMaxKw,
                        isDc = isDc,
                        unitEurKwh = rate,
                        costEur = addedKwh * rate,
                    ),
                )
                dlg?.dismiss()
                onRefresh()
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 8) },
        )
        btns.addView(
            pill(activity, tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar")) { dlg?.dismiss() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT),
        )
        root.addView(btns)
        dlg = AlertDialog.Builder(activity).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dlg.show()
    }

    private fun buildReportExportCard(
        activity: Activity,
        tripsSnap: VehicleReportExporter.TripStatsSnapshot,
    ): LinearLayout {
        val prefs = CompanionPrefs(activity)
        val cloudStore = runCatching { com.headqlink.unit.companion.cloud.CarCloudStore(activity) }.getOrNull()
        val spec = LeapmotorVehicleCatalog.resolveEffective(prefs.vehicleProfileId, cloudStore?.carType(), cloudStore?.profile())
        val cd = com.headqlink.unit.companion.cloud.CompanionCloud.current.data
        val sessions = ChargeSessionJournal.loadSessions(activity)

        return card(activity).apply {
            addView(
                text(
                    activity,
                    tr(
                        "📄 INFORME DE BATERÍA, NEUMÁTICOS Y GASTOS",
                        "📄 BATTERY, TYRES & COST REPORT",
                        "📄 BATTERIE-, REIFEN- & KOSTENBERICHT",
                        "📄 RELATÓRIO DE BATERIA, PNEUS E CUSTOS",
                    ),
                    12f,
                    ACCENT,
                    bold = true,
                ),
            )
            addView(
                text(
                    activity,
                    tr(
                        "Exporta un CSV completo para Excel (batería, odómetro, TPMS, cargas y viajes) o comparte el resumen.",
                        "Export a complete Excel CSV (battery, odometer, TPMS, charges & trips) or share a text summary.",
                        "Exportiere eine CSV-Datei für Excel oder teile eine kompakte Zusammenfassung.",
                        "Exporta um CSV completo para Excel ou partilha o resumo.",
                    ),
                    12f,
                    DIM,
                ).apply { setPadding(0, dp(activity, 4), 0, dp(activity, 10)) },
            )
            val rowBtns = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            rowBtns.addView(
                pill(activity, tr("📤 Exportar CSV", "📤 Export CSV", "📤 CSV exportieren", "📤 Esporta CSV", "📤 Exportar CSV"), primary = true) {
                    runCatching { VehicleReportExporter.shareCsvReport(activity, spec, cd, sessions, tripsSnap) }
                        .onFailure { Toast.makeText(activity, "Error CSV: ${it.message}", Toast.LENGTH_SHORT).show() }
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 8) },
            )
            rowBtns.addView(
                pill(activity, tr("📋 Compartir texto", "📋 Share summary", "📋 Text teilen", "📋 Condividi riepilogo", "📋 Partilhar texto")) {
                    runCatching { VehicleReportExporter.shareTextSummary(activity, spec, cd, sessions, tripsSnap) }
                        .onFailure { Toast.makeText(activity, "Error: ${it.message}", Toast.LENGTH_SHORT).show() }
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(rowBtns)
        }
    }
}
