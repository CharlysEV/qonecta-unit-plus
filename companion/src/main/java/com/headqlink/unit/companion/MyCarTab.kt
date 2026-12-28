package com.headqlink.unit.companion

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.headqlink.unit.companion.CompanionI18n.tr
import com.headqlink.unit.companion.cloud.CompanionCloud
import com.headqlink.unit.companion.widget.CompanionCarOrders
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Pestaña principal «Mi coche» rediseñada al estilo LeapMotor Mate / Cockpit Qonecta (ES / EN / DE / IT / PT / ZH):
 * - Selector multi-vehículo en 1 toque arriba (ej. B05 ↔ C10) + botón de refresco manual.
 * - Pipeline visual de conexión (● Companion ── ● Unit/Nube ── ● Coche).
 * - Tarjeta héroe de Batería & Autonomía (barra de progreso, estimación al 90 % y 100 %, 3 KPI Estado/Velocidad/Marcha,
 *   cuadrícula 2×2 y filas interactivas de Presión de neumáticos, Seguridad, READY y Última señal).
 * - Vitrina del vehículo con foto oficial real desde la nube (capas de puertas/maletero/ventanillas/carga) y conmutador Foto ↔ 3D,
 *   píldoras flotantes de ventanillas y puertas, 4 botones circulares rápidos (Abrir, Cerrar con brillo verde, Maletero, Ventanillas)
 *   y controles secundarios personalizables.
 * - Minimapa bajo demanda («Última posición conocida») 100 % privado: solo consulta coordenadas cuando el usuario lo pide.
 */
object MyCarTab {

    const val REQ_CERT = 21

    private val BG: Int get() = CompanionLook.c.bg
    private val SURFACE: Int get() = CompanionLook.c.surface
    private val SURFACE_TOP: Int get() = CompanionLook.c.surfaceTop
    private val SURFACE_DEEP: Int get() = CompanionLook.c.surfaceDeep
    private val OUTLINE: Int get() = CompanionLook.c.outline
    private val TEXT: Int get() = CompanionLook.c.text
    private val DIM: Int get() = CompanionLook.c.dim
    private val FAINT: Int get() = CompanionLook.c.faint
    private val ACCENT: Int get() = CompanionLook.c.accent
    private val ON_ACCENT: Int get() = CompanionLook.c.onAccent
    private val OK: Int get() = CompanionLook.c.ok
    private val WARN: Int get() = CompanionLook.c.warn
    private val GOLD: Int get() = CompanionLook.c.gold
    private val BAD: Int get() = CompanionLook.c.bad

    private var webView: WebView? = null
    private var webModelKey: String = ""
    @Volatile
    private var webReady = false
    private var paintHex = "#123c29"
    @Volatile
    private var busy = false
    @Volatile
    private var refreshingCloud = false
    @Volatile
    private var photoFetchInFlightKey: String? = null
    @Volatile
    private var photoFetchFailedKey: String? = null

    private var mapWebView: WebView? = null
    @Volatile
    private var mapLoadedKey: String? = null
    @Volatile
    private var lastPosVin: String = ""
    @Volatile
    private var lastKnownPos: CompanionCloud.CarPosition? = null
    @Volatile
    private var mapLoading = false
    @Volatile
    private var mapError = ""

    // =========================================================================

    fun build(
        activity: Activity,
        root: LinearLayout,
        onRefresh: () -> Unit,
        onOpenConnect: (() -> Unit)? = null,
        onOpenLanguage: (() -> Unit)? = null,
        onOpenSupport: (() -> Unit)? = null,
        onOpenEnergy: (() -> Unit)? = null,
        onSendApk: (() -> Unit)? = null,
    ) {
        val design = CompanionLook.home
        val garage = design == CompanionLook.HOME_CLASSIC
        val tiles = design == CompanionLook.HOME_TILES
        val cloud = CompanionCloud.current
        val unit = UnitTelemetry.current
        val cd = cloud.data
        val bridge = BridgeState.current
        val connected = bridge.phase == BridgeState.Phase.CONNECTED
        val companionPrefs = CompanionPrefs(activity)
        val cloudStore = runCatching { com.headqlink.unit.companion.cloud.CarCloudStore(activity) }.getOrNull()
        val effectiveSpec = LeapmotorVehicleCatalog.resolveEffective(
            profileId = companionPrefs.vehicleProfileId,
            cloudCarType = cloudStore?.carType(),
            cloudStoreProfile = cloudStore?.profile(),
        )
        val activeVin = CompanionCloud.activeVin(activity)
        val activeVinTail = CompanionCloud.activeVinTail(activity)
        if (activeVin != lastPosVin) {
            lastPosVin = activeVin
            lastKnownPos = null
            mapLoadedKey = null
            mapError = ""
            photoFetchFailedKey = null
            photoFetchInFlightKey = null
        }

        val cloudReady = cloud.state !in setOf(
            CompanionCloud.State.NO_CERT,
            CompanionCloud.State.NO_ACCOUNT,
            CompanionCloud.State.NEEDS_VEHICLE,
            CompanionCloud.State.EXPIRED,
        )
        val canSend = cloudReady && cloud.hasPin
        val appVer = BuildConfig.VERSION_NAME

        val headerRow = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
        }
        val ink = when { garage && CompanionLook.isBrisa -> TEXT; garage -> Color.WHITE; tiles -> ON_ACCENT; else -> TEXT }
        val brand = text(activity, if (garage) listOf("QONECTA", activeVinTail).filter { it.isNotBlank() }.joinToString("   /   ") else "QONECTA  /  COMPANION", 10f, if (tiles || garage) ink else ACCENT, true).apply {
            letterSpacing = 0.13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        // The heart shares the line of the brand, never the one of the car's name: with large text it squeezed the name
        // into a column of loose letters (#235).
        val supportRow = if (!garage && onOpenSupport != null) LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(brand, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 8) })
            addView(supportPill(activity, if (tiles) ink else null, onOpenSupport), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(activity, 40)))
        } else null
        val titleCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            if (supportRow == null) addView(brand)
        }
        val switcherPill = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(activity, 36)
            isClickable = true
            setOnClickListener {
                if (cloudReady) {
                    showQuickVehicleSwitcherDialog(activity, companionPrefs, effectiveSpec, activeVinTail, onRefresh)
                } else {
                    showVehicleCatalogDialog(activity, companionPrefs, effectiveSpec, onRefresh)
                }
            }
            val titleLabel = if (!garage && activeVinTail.isNotBlank()) {
                "${effectiveSpec.name} · $activeVinTail ▾"
            } else {
                "${effectiveSpec.name} ▾"
            }
            addView(text(activity, titleLabel.removePrefix("Leapmotor "), 23f, ink, bold = true).apply {
                letterSpacing = -0.025f
                if (garage && CompanionLook.isBrisa) {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setAutoSizeTextTypeUniformWithConfiguration(15, 30, 1, TypedValue.COMPLEX_UNIT_SP)
                } else if (garage) {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                    setAutoSizeTextTypeUniformWithConfiguration(14, 20, 1, TypedValue.COMPLEX_UNIT_SP)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                } else {
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                }
            })
        }
        titleCol.addView(switcherPill, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        headerRow.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            rightMargin = dp(activity, 8)
        })

        fun tool(kind: NavIcon.Kind, label: String, click: () -> Unit) {
            headerRow.addView(icon(activity, kind, ink, 21).apply {
                contentDescription = label
                scaleType = ImageView.ScaleType.CENTER
                setOnClickListener { click() }
            }, LinearLayout.LayoutParams(dp(activity, 44), dp(activity, 48)))
        }
        if (!CompanionCloud.unitIsMaster && cloudReady && !refreshingCloud) {
            tool(NavIcon.Kind.REFRESH, tr("Actualizar", "Refresh", "Aktualisieren", "Aggiorna", "Atualizar", "刷新")) {
                refreshingCloud = true
                onRefresh()
                CompanionCloud.readNow { ok ->
                    refreshingCloud = false
                    Toast.makeText(
                        activity,
                        if (ok) tr("✓ Datos actualizados", "✓ Data refreshed", "✓ Daten aktualisiert", "✓ Dati aggiornati", "✓ Dados atualizados")
                        else CompanionCloud.current.message,
                        Toast.LENGTH_SHORT,
                    ).show()
                    onRefresh()
                }
            }
        }
        if (onOpenLanguage != null) {
            headerRow.addView(text(activity, CompanionI18n.currentLang().badge, 13f, ink, true).apply {
                gravity = Gravity.CENTER
                setOnClickListener { onOpenLanguage() }
            }, LinearLayout.LayoutParams(dp(activity, 42), dp(activity, 48)))
        }
        headerRow.addView(settingsButton(activity) { showSettingsScreen(activity, onRefresh, onOpenSupport, onOpenConnect, onSendApk) }.apply {
            if (garage) {
                background = if (CompanionLook.isBrisa) rounded(activity, SURFACE, dp(activity, 22), OUTLINE)
                    else rounded(activity, 0x22FFFFFF, dp(activity, 22), 0x33FFFFFF)
                setCompoundDrawablesWithIntrinsicBounds(NavIcon(NavIcon.Kind.SETTINGS, ink, dp(activity, 21)), null, null, null)
            }
        })

        val header: LinearLayout = if (supportRow == null) headerRow else LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(supportRow)
            addView(headerRow)
        }

        // ---------------- Pipeline visual 3 nodos (Companion ── Unit/Nube ── Coche)
        // Toca la fila para abrir Conexión, que ya no tiene pestaña propia.
        val pipeline by lazy { buildPipelineRow(activity, connected, unit, cloud).apply {
            if (onOpenConnect != null) {
                isClickable = true
                setOnClickListener { onOpenConnect() }
                addView(text(activity, "›", 17f, DIM, bold = true).apply { setPadding(dp(activity, 10), 0, 0, 0) })
            }
        } }
        val scene = if (garage) GarageView(activity, headerRow).apply {
            val soc = unit?.socPct?.takeIf { it in 0.0..100.0 } ?: cd?.socPct?.takeIf { it in 0.0..100.0 }
            val range = unit?.rangeKm?.takeIf { it.isFinite() && it >= 0 } ?: cd?.rangeKm?.takeIf { it.isFinite() && it >= 0 }
            val source = when {
                connected -> "Qonecta Unit+  ·  " + tr("Conectado","Connected","Verbunden","Connesso","Ligado","已连接")
                cloud.state == CompanionCloud.State.ERROR || cloud.state == CompanionCloud.State.EXPIRED ||
                    cloud.state == CompanionCloud.State.SERVER_KEY -> tr("Revisar conexión","Check connection","Verbindung prüfen","Verifica connessione","Verificar ligação","检查连接")
                cd != null -> "Leapmotor  ·  " + ago(cd.carTimeMs.takeIf { it > 0 } ?: cloud.fetchedAtMs)
                else -> tr("Sin conexión","Offline","Offline","Offline","Sem ligação","离线") + "  ·  Qonecta Unit+"
            }
            readings(range,soc,effectiveSpec,source,connected || cloud.state == CompanionCloud.State.OK,onOpenConnect,onOpenSupport)
        } else null
        when (design) {
            CompanionLook.HOME_CLASSIC -> root.addView(scene, lp(activity).apply {
                leftMargin = -dp(activity,16)
                rightMargin = -dp(activity,16)
            })
            CompanionLook.HOME_TILES ->
                buildTilesTop(activity, root, header, pipeline, companionPrefs, cd, unit, cloud, cloudReady, canSend, onRefresh, onOpenEnergy)
            CompanionLook.HOME_LIST ->
                buildListTop(activity, root, header, pipeline, companionPrefs, cd, unit, cloudReady, canSend, onRefresh, onOpenEnergy)
            else -> {
                root.addView(header)
                root.addView(pipeline)
            }
        }

        val empty = unit == null && cd == null
        val showAccountFirst = garage && empty && !cloudReady
        val chargingFirst = garage && ChargingUiFormatter.resolve(cd, unit).phase != ChargingUiFormatter.Phase.UNPLUGGED
        val telemetry = buildHeroTelemetryCard(activity, cd, unit, cloud, effectiveSpec, onRefresh)
        val showcase = buildShowcaseAndControlsCard(
            activity, companionPrefs, cd, unit, cloudReady, canSend, activeVin, onRefresh,
            withControls = !tiles && design != CompanionLook.HOME_LIST && !showAccountFirst,
            garage = scene,
        )
        if (chargingFirst) root.addView(telemetry)
        if (design != CompanionLook.HOME_LIST) root.addView(showcase)
        if (!companionPrefs.isPaired && onOpenConnect != null) {
            root.addView(pill(activity, tr("Vincular con Qonecta Unit+", "Pair with Qonecta Unit+", "Mit Qonecta Unit+ koppeln",
                "Associa a Qonecta Unit+", "Emparelhar com Qonecta Unit+", "配对 Qonecta Unit+"), primary = true, onClick = onOpenConnect),
                lp(activity, top = 14))
        }
        if (showAccountFirst) root.addView(accountCard(activity, onRefresh))
        if (!chargingFirst) root.addView(telemetry)
        if (design == CompanionLook.HOME_LIST) root.addView(showcase)

        // ---------------- Última posición conocida (Minimapa bajo demanda 100 % privado)
        root.addView(buildLastPositionCard(activity, cloudReady, onRefresh))

        // ---------------- Ficha compacta del modelo
        val specKwhStr = String.format(Locale.getDefault(), "%.1f", effectiveSpec.nominalKwh)
        val modeTag = if (companionPrefs.vehicleProfileId.isBlank()) "Auto" else effectiveSpec.trim
        root.addView(
            LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(activity, SURFACE, dp(activity, 16), OUTLINE)
                setPadding(dp(activity, 14), dp(activity, 10), dp(activity, 14), dp(activity, 10))
                layoutParams = lp(activity, top = 12)
                isClickable = true
                setOnClickListener { showVehicleCatalogDialog(activity, companionPrefs, effectiveSpec, onRefresh) }
                addView(
                    text(
                        activity,
                        "$modeTag · $specKwhStr kWh · WLTP ${CompanionUnits.distText(effectiveSpec.wltpRangeKm.toDouble())} · DC ${effectiveSpec.dcMaxKw.roundToInt()} kW",
                        12f, DIM, bold = true,
                    ),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
                addView(
                    text(
                        activity,
                        tr("Ficha ▾", "Specs ▾", "Daten ▾", "Scheda ▾", "Ficha ▾"),
                        12f, ACCENT, bold = true,
                    ),
                )
            },
        )

        // ---------------- Cuenta Leapmotor: aquí solo hasta iniciar sesión; después, en ⚙️ Ajustes con las tarifas y los avisos.
        if (!cloudReady && !showAccountFirst) root.addView(accountCard(activity, onRefresh))
        if (garage && onOpenSupport != null) root.addView(pill(activity, tr("Apoyar Qonecta","Support Qonecta","Qonecta unterstützen","Sostieni Qonecta","Apoiar Qonecta","支持 Qonecta"), onClick=onOpenSupport),lp(activity,top=12))
        root.addView(text(activity, "Qonecta Companion  ·  $appVer", 11f, FAINT).apply {
            gravity = Gravity.CENTER
        }, lp(activity, top = 18))
    }

    // -------------------------------------------------------------------------
    // Diseño «Baldosas» de la pestaña Coche y apartado Aspecto (⚙️ Ajustes)
    // -------------------------------------------------------------------------

    /** One sentence that says how the car is, so nobody has to read the whole screen to know. */
    internal fun statusSentence(cd: CompanionCloud.CarData?, rangeText: String?): String {
        if (cd == null) {
            return tr("Sin datos del coche todavía.", "No car data yet.", "Noch keine Fahrzeugdaten.", "Ancora nessun dato dell'auto.", "Ainda sem dados do carro.", "暂无车辆数据。")
        }
        val doorOpen = cd.doorsOpen.any { it == true } || cd.bootOpen == true
        val first = when {
            cd.locked == false -> tr("Coche abierto.", "Car unlocked.", "Fahrzeug offen.", "Auto aperta.", "Carro aberto.", "车辆未上锁。")
            doorOpen -> tr("Puerta o maletero abierto.", "Door or trunk open.", "Tür oder Kofferraum offen.", "Porta o bagagliaio aperto.", "Porta ou bagageira aberta.", "车门或后备箱未关。")
            cd.anyWindowOpen == true -> tr("Ventanillas abiertas.", "Windows open.", "Fenster offen.", "Finestrini aperti.", "Vidros abertos.", "车窗未关。")
            cd.tyreWarn.any { it } -> tr("Revisa los neumáticos.", "Check the tyres.", "Reifen prüfen.", "Controlla le gomme.", "Verifica os pneus.", "请检查轮胎。")
            else -> tr("Todo en orden.", "All good.", "Alles in Ordnung.", "Tutto a posto.", "Tudo em ordem.", "一切正常。")
        }
        val second = when {
            cd.charging -> tr("Cargando.", "Charging.", "Lädt.", "In carica.", "A carregar.", "正在充电。")
            rangeText == null -> ""
            cd.locked == true -> tr("$rangeText y cerrado.", "$rangeText and locked.", "$rangeText und verriegelt.", "$rangeText e chiusa.", "$rangeText e fechado.", "$rangeText，已上锁。")
            else -> "$rangeText."
        }
        return if (second.isEmpty()) first else "$first\n$second"
    }

    private fun mix(a: Int, b: Int, t: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
    )

    private fun icon(ctx: Context, kind: NavIcon.Kind, color: Int, sizeDp: Int = 24): ImageView = ImageView(ctx).apply {
        setImageDrawable(NavIcon(kind, color, dp(ctx, sizeDp)))
    }

    private fun confirmAndSend(
        activity: Activity,
        o: CompanionCloud.Order,
        onRefresh: () -> Unit,
        temp: Int = 22,
        openPct: Int = CompanionCloud.WINDOW_VENT_PCT,
    ) {
        showStyledConfirmDialog(
            activity = activity,
            title = CompanionCloud.orderLabel(o, temp, openPct = openPct),
            message = if (o == CompanionCloud.Order.CABLE_UNLOCK) {
                tr(
                    "Se detendrá la carga si estaba activa y se liberará el conector del cargador.",
                    "Charging will stop if active and the charging connector will unlock.",
                    "Der Ladevorgang wird gestoppt und das Ladekabel entriegelt.",
                    "La ricarica verrà interrotta e il connettore di ricarica sarà sbloccato.",
                    "O carregamento será parado e o cabo será libertado.",
                )
            } else {
                tr(
                    "¿Seguro? La orden se envía al coche por la nube de Leapmotor.",
                    "Are you sure? This command will be sent to the car via Leapmotor Cloud.",
                    "Sicher? Der Befehl wird über die Leapmotor-Cloud ans Fahrzeug gesendet.",
                    "Sei sicuro? Il comando verrà inviato all'auto tramite Leapmotor Cloud.",
                    "Tens a certeza? O comando será enviado ao carro pela nuvem da Leapmotor.",
                )
            },
            confirmLabel = tr("Enviar", "Send", "Senden", "Invia", "Enviar"),
            onConfirm = { sendOrder(activity, o, temp, onRefresh, openPct) },
        )
    }

    /** Top of the Car tab in the tiles layout: a band that says how the car is, then the controls as tiles. */
    private fun buildTilesTop(
        activity: Activity,
        root: LinearLayout,
        headerRow: View,
        pipeline: View,
        prefs: CompanionPrefs,
        cd: CompanionCloud.CarData?,
        unit: UnitTelemetry.Data?,
        cloud: CompanionCloud.Snapshot,
        cloudReady: Boolean,
        canSend: Boolean,
        onRefresh: () -> Unit,
        onOpenEnergy: (() -> Unit)?,
    ) {
        val soc = unit?.socPct?.takeUnless { it.isNaN() } ?: cd?.socPct?.takeUnless { it.isNaN() }
        val range = unit?.rangeKm?.takeUnless { it.isNaN() } ?: cd?.rangeKm?.takeUnless { it.isNaN() }
        val rangeText = range?.let { CompanionUnits.distText(it) }
        val wrap = LinearLayout.LayoutParams.WRAP_CONTENT
        val match = LinearLayout.LayoutParams.MATCH_PARENT

        // ---- Band
        val band = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(activity, ACCENT, dp(activity, 26))
            setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 16))
        }
        band.addView(headerRow)
        band.addView(text(activity, statusSentence(cd, rangeText), 27f, ON_ACCENT, bold = true).apply {
            setPadding(dp(activity, 2), dp(activity, 14), 0, 0)
            setLineSpacing(0f, 1.05f)
        })
        val batRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 2), dp(activity, 14), 0, 0)
        }
        batRow.addView(text(activity, soc?.let { "${it.roundToInt()} %" } ?: "— %", 24f, ON_ACCENT, bold = true))
        val pct = (soc ?: 0.0).coerceIn(0.0, 100.0).toFloat()
        batRow.addView(
            LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                background = rounded(activity, mix(ACCENT, ON_ACCENT, 0.22f), dp(activity, 7))
                if (pct > 0f) addView(View(activity).apply { background = rounded(activity, ON_ACCENT, dp(activity, 7)) }, LinearLayout.LayoutParams(0, match, pct))
                addView(View(activity), LinearLayout.LayoutParams(0, match, 100f - pct))
            },
            LinearLayout.LayoutParams(0, dp(activity, 14), 1f).apply { leftMargin = dp(activity, 12) },
        )
        band.addView(batRow)
        val freshMs = if (unit == null && cd != null) (cd.carTimeMs.takeIf { it > 0L } ?: cloud.fetchedAtMs) else 0L
        val fresh = when {
            unit != null -> tr("En vivo desde el coche", "Live from the car", "Live vom Fahrzeug", "In diretta dall'auto", "Em direto do carro", "来自车辆的实时数据")
            freshMs > 0L -> tr("Dato de ${ago(freshMs)}", "Data from ${ago(freshMs)}", "Stand ${ago(freshMs)}", "Dato di ${ago(freshMs)}", "Dado de ${ago(freshMs)}", "数据时间：${ago(freshMs)}")
            else -> ""
        }
        val target = tr("Objetivo de carga ${prefs.chargeTargetPct} %", "Charge target ${prefs.chargeTargetPct}%", "Ladeziel ${prefs.chargeTargetPct} %", "Target di ricarica ${prefs.chargeTargetPct}%", "Limite de carga ${prefs.chargeTargetPct} %", "充电目标 ${prefs.chargeTargetPct}%")
        band.addView(text(activity, listOf(target, fresh).filter { it.isNotEmpty() }.joinToString("  ·  "), 12.5f, ON_ACCENT).apply {
            setPadding(dp(activity, 2), dp(activity, 8), 0, 0)
        })
        root.addView(band)
        root.addView(pipeline)

        // ---- Tiles
        val live = canSend && !busy
        fun tile(enabled: Boolean = true, onClick: (() -> Unit)? = null): LinearLayout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(activity, SURFACE, dp(activity, 22), OUTLINE)
            setPadding(dp(activity, 14), dp(activity, 14), dp(activity, 14), dp(activity, 14))
            alpha = if (enabled) 1f else 0.45f
            if (onClick != null) {
                isClickable = enabled
                setOnClickListener { if (enabled) onClick() }
            }
        }
        fun roundBtn(label: String, description: String, onClick: () -> Unit) = TextView(activity).apply {
            text = label
            contentDescription = description
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(TEXT)
            background = rounded(activity, SURFACE_TOP, dp(activity, 22), OUTLINE)
            isClickable = true
            setOnClickListener { onClick() }
        }

        // Climate: the temperature that will be sent, − / + and on / off.
        val temp = CompanionCarOrders.savedClimateTemp(activity)
        fun setTemp(t: Int) {
            CompanionCarOrders.saveClimatePrefs(activity, t, CompanionCarOrders.savedClimateMode(activity))
            onRefresh()
        }
        val climateOn = cd?.climateActive == true
        val climate = tile().apply {
            val top = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            top.addView(text(activity, tr("Clima", "Climate", "Klima", "Clima", "Clima"), 15f, TEXT, bold = true).apply { maxLines = 1 }, LinearLayout.LayoutParams(wrap, wrap).apply { rightMargin = dp(activity, 8) })
            val inside = cd?.interiorTempC?.takeUnless { it.isNaN() }
            top.addView(text(
                activity,
                when {
                    climateOn -> tr("Encendido", "On", "An", "Acceso", "Ligado", "已开启")
                    inside != null -> tr("${inside.roundToInt()} °C dentro", "${inside.roundToInt()} °C inside", "${inside.roundToInt()} °C innen", "${inside.roundToInt()} °C dentro", "${inside.roundToInt()} °C dentro", "车内 ${inside.roundToInt()} °C")
                    else -> ""
                },
                12.5f, if (climateOn) OK else DIM, bold = climateOn,
            ).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, wrap, 1f))
            addView(top)
            addView(text(activity, "$temp °C", 40f, TEXT, bold = true).apply { setPadding(0, dp(activity, 6), 0, dp(activity, 8)) })
            val pm = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            pm.addView(roundBtn("−", tr("Bajar temperatura", "Lower temperature", "Temperatur senken", "Abbassa temperatura", "Baixar temperatura", "降低温度")) { setTemp(temp - 1) },
                LinearLayout.LayoutParams(0, dp(activity, 44), 1f).apply { rightMargin = dp(activity, 8) })
            pm.addView(roundBtn("+", tr("Subir temperatura", "Raise temperature", "Temperatur erhöhen", "Alza temperatura", "Subir temperatura", "升高温度")) { setTemp(temp + 1) },
                LinearLayout.LayoutParams(0, dp(activity, 44), 1f))
            addView(pm)
            addView(
                pill(
                    activity,
                    if (climateOn) tr("Apagar", "Turn off", "Ausschalten", "Spegni", "Desligar", "关闭") else tr("Encender", "Turn on", "Einschalten", "Accendi", "Ligar", "打开"),
                    primary = !climateOn, enabled = live,
                ) {
                    sendOrder(activity, if (climateOn) CompanionCloud.Order.CLIMATE_OFF else CompanionCloud.Order.CLIMATE_ON, temp, onRefresh)
                },
                LinearLayout.LayoutParams(match, dp(activity, 44)).apply { topMargin = dp(activity, 8) },
            )
        }

        fun infoTile(kind: NavIcon.Kind, title: String, sub: String, enabled: Boolean = true, onClick: (() -> Unit)?): LinearLayout =
            tile(enabled, onClick).apply {
                addView(icon(activity, kind, ACCENT), LinearLayout.LayoutParams(dp(activity, 24), dp(activity, 24)))
                addView(text(activity, title, 15f, TEXT, bold = true).apply { setPadding(0, dp(activity, 10), 0, 0); maxLines = 1 })
                addView(text(activity, sub, 12.5f, DIM).apply { maxLines = 1 })
            }
        val lock = when (cd?.locked) {
            true -> infoTile(NavIcon.Kind.LOCK, tr("Cerrado", "Locked", "Verriegelt", "Chiusa", "Fechado", "已上锁"),
                tr("Toca para abrir", "Tap to unlock", "Tippen zum Öffnen", "Tocca per aprire", "Toca para abrir", "点按解锁"), live) {
                confirmAndSend(activity, CompanionCloud.Order.UNLOCK, onRefresh)
            }
            false -> infoTile(NavIcon.Kind.UNLOCK, tr("Abierto", "Unlocked", "Entriegelt", "Aperta", "Aberto", "已解锁"),
                tr("Toca para cerrar", "Tap to lock", "Tippen zum Schließen", "Tocca per chiudere", "Toca para fechar", "点按上锁"), live) {
                sendOrder(activity, CompanionCloud.Order.LOCK, 22, onRefresh)
            }
            null -> infoTile(NavIcon.Kind.LOCK, tr("Cerrar", "Lock", "Schließen", "Chiudi", "Fechar"),
                tr("Estado sin saber", "State unknown", "Zustand unbekannt", "Stato sconosciuto", "Estado desconhecido", "状态未知"), live) {
                sendOrder(activity, CompanionCloud.Order.LOCK, 22, onRefresh)
            }
        }
        val kw = cd?.chargePowerKw?.takeUnless { it.isNaN() || it <= 0.0 }
        val charge = infoTile(
            NavIcon.Kind.ENERGY,
            when {
                cd?.charging == true -> tr("Cargando", "Charging", "Lädt", "In carica", "A carregar", "充电中") +
                    (kw?.let { " · " + String.format(Locale.getDefault(), "%.1f kW", it) } ?: "")
                cd?.pluggedIn == true -> tr("Enchufado", "Plugged in", "Eingesteckt", "Collegata", "Ligado à tomada", "已插枪")
                else -> tr("Sin enchufar", "Not plugged in", "Nicht eingesteckt", "Non collegata", "Sem ficha", "未插枪")
            },
            tr("Cargas y tarifas", "Charges and tariffs", "Ladungen und Tarife", "Ricariche e tariffe", "Carregamentos e tarifas", "充电与电价"),
            onClick = onOpenEnergy,
        )
        val gap = dp(activity, 10)
        val grid = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = lp(activity, top = 12) }
        grid.addView(climate, LinearLayout.LayoutParams(0, match, 1f).apply { rightMargin = gap })
        grid.addView(
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(lock, LinearLayout.LayoutParams(match, 0, 1f).apply { bottomMargin = gap })
                addView(charge, LinearLayout.LayoutParams(match, 0, 1f))
            },
            LinearLayout.LayoutParams(0, match, 1f),
        )
        root.addView(grid)

        fun smallTile(kind: NavIcon.Kind, label: String, enabled: Boolean, onClick: () -> Unit): LinearLayout = tile(enabled, onClick).apply {
            gravity = Gravity.CENTER
            setPadding(dp(activity, 4), dp(activity, 12), dp(activity, 4), dp(activity, 10))
            addView(icon(activity, kind, TEXT), LinearLayout.LayoutParams(dp(activity, 24), dp(activity, 24)))
            // Four in a row on a phone: the label shrinks to fit instead of being cut («Desempañar»).
            addView(
                text(activity, label, 12.5f, TEXT).apply {
                    gravity = Gravity.CENTER
                    maxLines = 1
                    setAutoSizeTextTypeUniformWithConfiguration(8, 13, 1, TypedValue.COMPLEX_UNIT_SP)
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 20)).apply { topMargin = dp(activity, 6) },
            )
        }
        val small = listOf(
            "defrost" to smallTile(NavIcon.Kind.DEFROST, tr("Desempañar", "Defrost", "Entfrosten", "Sbrina", "Desembaciar"), live) {
                sendOrder(activity, CompanionCloud.Order.DEFROST, 22, onRefresh)
            },
            "windows" to smallTile(NavIcon.Kind.WINDOW, tr("Ventanillas", "Windows", "Fenster", "Finestrini", "Vidros", "车窗"), live) {
                showWindowsDialog(activity) { order, p -> confirmAndSend(activity, order, onRefresh, openPct = p) }
            },
            "trunk" to smallTile(NavIcon.Kind.TRUNK, tr("Maletero", "Trunk", "Kofferraum", "Bagagliaio", "Bagageira", "后备箱"), live) {
                confirmAndSend(activity, CompanionCloud.Order.TRUNK_OPEN, onRefresh)
            },
            "cable" to smallTile(NavIcon.Kind.PLUG, tr("Cable", "Cable", "Kabel", "Cavo", "Cabo"), live && !CompanionCloud.isT03(activity)) {
                confirmAndSend(activity, CompanionCloud.Order.CABLE_UNLOCK, onRefresh)
            },
        ).filter { (k, _) -> !prefs.isRemoteActionHidden(k) }.map { it.second }
        if (small.isNotEmpty()) {
            val rowSmall = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = lp(activity, top = 10) }
            small.forEachIndexed { i, v ->
                rowSmall.addView(v, LinearLayout.LayoutParams(0, wrap, 1f).apply { if (i < small.size - 1) rightMargin = gap })
            }
            root.addView(rowSmall)
        }

        // What stops an order from going out, or the last one sent.
        val lastOrder = CompanionCarOrders.lastOrder(activity)
        val note = when {
            busy -> tr("Enviando orden al coche…", "Sending command to the car…", "Sende Befehl ans Fahrzeug…", "Invio comando all'auto…", "A enviar comando…") to WARN
            !cloudReady -> tr("Configura la cuenta Leapmotor abajo para enviar órdenes", "Set up your Leapmotor account below to send commands", "Richte unten dein Leapmotor-Konto ein", "Configura l'account Leapmotor sotto", "Configura a tua conta abaixo", "请在下方设置零跑账号以发送指令") to WARN
            !canSend -> tr("Guarda el PIN del coche en ⚙️ Ajustes para enviar órdenes", "Save your vehicle PIN in ⚙️ Settings to send commands", "Speichere die Fahrzeug-PIN in ⚙️ Einstellungen", "Salva il PIN dell'auto in ⚙️ Impostazioni", "Guarda o PIN do carro em ⚙️ Definições", "请在 ⚙️ 设置中保存车辆 PIN 以发送指令") to WARN
            lastOrder.isNotBlank() -> lastOrder to DIM
            else -> null
        }
        if (note != null) {
            root.addView(text(activity, note.first, 12.5f, note.second).apply { gravity = Gravity.CENTER; setPadding(0, dp(activity, 10), 0, 0) })
        }

        // Departure routine
        val routine = DepartureRoutineStore.load(activity)
        val strip = tile(onClick = { showDepartureRoutineDialog(activity, onRefresh) }).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = lp(activity, top = 10)
            addView(icon(activity, NavIcon.Kind.CLOCK, ACCENT), LinearLayout.LayoutParams(dp(activity, 24), dp(activity, 24)).apply { rightMargin = dp(activity, 12) })
            val col = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            val hhmm = String.format(Locale.ROOT, "%02d:%02d", routine.hour, routine.minute)
            col.addView(text(
                activity,
                if (routine.enabled) tr("Salida a las $hhmm", "Leaving at $hhmm", "Abfahrt um $hhmm", "Partenza alle $hhmm", "Saída às $hhmm", "$hhmm 出发")
                else tr("Rutina de salida", "Departure routine", "Abfahrtsroutine", "Routine di partenza", "Rotina de saída", "出发计划"),
                15f, TEXT, bold = true,
            ))
            col.addView(text(
                activity,
                tr("Te avisa 15 min antes para preclimatizar", "Reminds you 15 min before to pre-condition", "Erinnert 15 Min. vorher ans Vorklimatisieren", "Ti avvisa 15 min prima per preclimatizzare", "Avisa 15 min antes para pré-climatizar", "提前 15 分钟提醒你预调空调"),
                12.5f, DIM,
            ))
            addView(col, LinearLayout.LayoutParams(0, wrap, 1f))
            addView(text(
                activity,
                when {
                    !routine.enabled -> tr("Activar", "Turn on", "Aktivieren", "Attiva", "Ativar", "开启")
                    routine.weekdaysOnly -> tr("L–V", "Mon–Fri", "Mo–Fr", "Lun–Ven", "Seg–Sex", "周一至周五")
                    else -> tr("Cada día", "Every day", "Täglich", "Ogni giorno", "Todos os dias", "每天")
                },
                12.5f, ACCENT, bold = true,
            ).apply { setPadding(dp(activity, 8), 0, 0, 0) })
        }
        root.addView(strip)
    }

    /** Top of the Car tab in the list design: one sentence, then each thing of the car on its own line with its action. */
    private fun buildListTop(
        activity: Activity,
        root: LinearLayout,
        headerRow: View,
        pipeline: View,
        prefs: CompanionPrefs,
        cd: CompanionCloud.CarData?,
        unit: UnitTelemetry.Data?,
        cloudReady: Boolean,
        canSend: Boolean,
        onRefresh: () -> Unit,
        onOpenEnergy: (() -> Unit)?,
    ) {
        val soc = unit?.socPct?.takeUnless { it.isNaN() } ?: cd?.socPct?.takeUnless { it.isNaN() }
        val range = unit?.rangeKm?.takeUnless { it.isNaN() } ?: cd?.rangeKm?.takeUnless { it.isNaN() }
        val rangeText = range?.let { CompanionUnits.distText(it) }
        val wrap = LinearLayout.LayoutParams.WRAP_CONTENT
        val live = canSend && !busy
        val dash = "—"

        root.addView(headerRow)
        root.addView(text(activity, statusSentence(cd, rangeText), 30f, TEXT, bold = true).apply {
            setPadding(dp(activity, 2), dp(activity, 16), 0, dp(activity, 4))
            setLineSpacing(0f, 1.05f)
        })
        root.addView(pipeline)

        val list = card(activity).apply { setPadding(dp(activity, 16), dp(activity, 4), dp(activity, 12), dp(activity, 4)) }
        var rows = 0
        fun row(kind: NavIcon.Kind, title: String, value: String, action: String?, enabled: Boolean = true, onClick: (() -> Unit)? = null) {
            if (rows++ > 0) list.addView(hairline(activity, top = 0, bottom = 0))
            val r = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(activity, 12), 0, dp(activity, 12))
            }
            r.addView(icon(activity, kind, ACCENT), LinearLayout.LayoutParams(dp(activity, 24), dp(activity, 24)).apply { rightMargin = dp(activity, 14) })
            val col = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            col.addView(text(activity, title, 15.5f, TEXT, bold = true))
            if (value.isNotEmpty()) col.addView(text(activity, value, 13f, DIM))
            r.addView(col, LinearLayout.LayoutParams(0, wrap, 1f))
            if (action != null && onClick != null) {
                r.addView(text(activity, action, 13.5f, ACCENT, bold = true).apply {
                    gravity = Gravity.CENTER
                    background = rounded(activity, CompanionLook.c.accentSoft, dp(activity, 18))
                    setPadding(dp(activity, 14), dp(activity, 9), dp(activity, 14), dp(activity, 9))
                    minWidth = dp(activity, 84)
                    alpha = if (enabled) 1f else 0.45f
                    isClickable = enabled
                    setOnClickListener { if (enabled) onClick() }
                })
            }
            list.addView(r)
        }

        val kw = cd?.chargePowerKw?.takeUnless { it.isNaN() || it <= 0.0 }
        val chargeWord = when {
            cd?.charging == true -> tr("cargando", "charging", "lädt", "in carica", "a carregar", "充电中") +
                (kw?.let { String.format(Locale.getDefault(), " %.1f kW", it) } ?: "")
            cd?.pluggedIn == true -> tr("enchufado", "plugged in", "eingesteckt", "collegata", "ligado à tomada", "已插枪")
            else -> ""
        }
        row(
            NavIcon.Kind.ENERGY,
            tr("Batería", "Battery", "Batterie", "Batteria", "Bateria", "电池"),
            listOf(soc?.let { "${it.roundToInt()} %" } ?: "$dash %", rangeText.orEmpty(), chargeWord).filter { it.isNotEmpty() }.joinToString(" · "),
            tr("Cargas", "Charges", "Ladungen", "Ricariche", "Cargas", "充电"),
            onClick = onOpenEnergy,
        )

        val temp = CompanionCarOrders.savedClimateTemp(activity)
        val climateOn = cd?.climateActive == true
        val inside = cd?.interiorTempC?.takeUnless { it.isNaN() }?.roundToInt()
        row(
            NavIcon.Kind.SNOW,
            tr("Clima", "Climate", "Klima", "Clima", "Clima"),
            listOf(
                if (climateOn) tr("Encendido", "On", "An", "Acceso", "Ligado", "已开启") else "",
                inside?.let { tr("$it °C dentro", "$it °C inside", "$it °C innen", "$it °C dentro", "$it °C dentro", "车内 $it °C") }.orEmpty(),
                tr("se pone a $temp °C", "sets $temp °C", "stellt $temp °C ein", "imposta $temp °C", "põe a $temp °C", "设为 $temp °C"),
            ).filter { it.isNotEmpty() }.joinToString(" · "),
            if (climateOn) tr("Apagar", "Turn off", "Aus", "Spegni", "Desligar", "关闭") else tr("Encender", "Turn on", "An", "Accendi", "Ligar", "打开"),
            live,
        ) { sendOrder(activity, if (climateOn) CompanionCloud.Order.CLIMATE_OFF else CompanionCloud.Order.CLIMATE_ON, temp, onRefresh) }

        when (cd?.locked) {
            true -> row(NavIcon.Kind.LOCK, tr("Cierre", "Locks", "Verriegelung", "Chiusura", "Fecho", "车锁"), tr("Cerrado", "Locked", "Verriegelt", "Chiusa", "Fechado", "已上锁"),
                tr("Abrir", "Unlock", "Öffnen", "Apri", "Abrir"), live) { confirmAndSend(activity, CompanionCloud.Order.UNLOCK, onRefresh) }
            false -> row(NavIcon.Kind.UNLOCK, tr("Cierre", "Locks", "Verriegelung", "Chiusura", "Fecho", "车锁"), tr("Abierto", "Unlocked", "Entriegelt", "Aperta", "Aberto", "已解锁"),
                tr("Cerrar", "Lock", "Schließen", "Chiudi", "Fechar"), live) { sendOrder(activity, CompanionCloud.Order.LOCK, 22, onRefresh) }
            null -> row(NavIcon.Kind.LOCK, tr("Cierre", "Locks", "Verriegelung", "Chiusura", "Fecho", "车锁"), dash,
                tr("Cerrar", "Lock", "Schließen", "Chiudi", "Fechar"), live) { sendOrder(activity, CompanionCloud.Order.LOCK, 22, onRefresh) }
        }
        row(
            NavIcon.Kind.WINDOW,
            tr("Ventanillas", "Windows", "Fenster", "Finestrini", "Vidros", "车窗"),
            when (cd?.anyWindowOpen) {
                true -> tr("Abiertas", "Open", "Offen", "Aperti", "Abertos", "已打开")
                false -> tr("Cerradas", "Closed", "Geschlossen", "Chiusi", "Fechados", "已关闭")
                null -> dash
            },
            tr("Mover", "Move", "Bewegen", "Muovi", "Mover", "移动"), live,
        ) { showWindowsDialog(activity) { order, p -> confirmAndSend(activity, order, onRefresh, openPct = p) } }
        if (!prefs.isRemoteActionHidden("trunk")) {
            row(
                NavIcon.Kind.TRUNK,
                tr("Maletero", "Trunk", "Kofferraum", "Bagagliaio", "Bagageira", "后备箱"),
                when (cd?.bootOpen) {
                    true -> tr("Abierto", "Open", "Offen", "Aperto", "Aberta", "已解锁")
                    false -> tr("Cerrado", "Closed", "Geschlossen", "Chiuso", "Fechada", "已上锁")
                    null -> dash
                },
                tr("Abrir", "Open", "Öffnen", "Apri", "Abrir"), live,
            ) { confirmAndSend(activity, CompanionCloud.Order.TRUNK_OPEN, onRefresh) }
        }
        if (!prefs.isRemoteActionHidden("defrost")) {
            row(NavIcon.Kind.DEFROST, tr("Desempañar", "Defrost", "Entfrosten", "Sbrina", "Desembaciar"), "",
                tr("Enviar", "Send", "Senden", "Invia", "Enviar"), live) { sendOrder(activity, CompanionCloud.Order.DEFROST, 22, onRefresh) }
        }
        if (!prefs.isRemoteActionHidden("cable") && !CompanionCloud.isT03(activity)) {
            row(NavIcon.Kind.PLUG, tr("Cable de carga", "Charging cable", "Ladekabel", "Cavo di ricarica", "Cabo de carga", "充电枪"), "",
                tr("Soltar", "Release", "Lösen", "Sblocca", "Soltar", "解锁"), live) { confirmAndSend(activity, CompanionCloud.Order.CABLE_UNLOCK, onRefresh) }
        }
        val routine = DepartureRoutineStore.load(activity)
        row(
            NavIcon.Kind.CLOCK,
            tr("Rutina de salida", "Departure routine", "Abfahrtsroutine", "Routine di partenza", "Rotina de saída", "出发计划"),
            if (routine.enabled) {
                String.format(Locale.ROOT, "%02d:%02d", routine.hour, routine.minute) + " · " +
                    if (routine.weekdaysOnly) tr("L–V", "Mon–Fri", "Mo–Fr", "Lun–Ven", "Seg–Sex", "周一至周五") else tr("cada día", "every day", "täglich", "ogni giorno", "todos os dias", "每天")
            } else {
                tr("Desactivada", "Off", "Aus", "Disattivata", "Desativada", "已关闭")
            },
            tr("Cambiar", "Change", "Ändern", "Cambia", "Alterar"),
        ) { showDepartureRoutineDialog(activity, onRefresh) }
        root.addView(list)

        val lastOrder = CompanionCarOrders.lastOrder(activity)
        val note = when {
            busy -> tr("Enviando orden al coche…", "Sending command to the car…", "Sende Befehl ans Fahrzeug…", "Invio comando all'auto…", "A enviar comando…") to WARN
            !cloudReady -> tr("Configura la cuenta Leapmotor abajo para enviar órdenes", "Set up your Leapmotor account below to send commands", "Richte unten dein Leapmotor-Konto ein", "Configura l'account Leapmotor sotto", "Configura a tua conta abaixo", "请在下方设置零跑账号以发送指令") to WARN
            !canSend -> tr("Guarda el PIN del coche en ⚙️ Ajustes para enviar órdenes", "Save your vehicle PIN in ⚙️ Settings to send commands", "Speichere die Fahrzeug-PIN in ⚙️ Einstellungen", "Salva il PIN dell'auto in ⚙️ Impostazioni", "Guarda o PIN do carro em ⚙️ Definições", "请在 ⚙️ 设置中保存车辆 PIN 以发送指令") to WARN
            lastOrder.isNotBlank() -> lastOrder to DIM
            else -> null
        }
        if (note != null) {
            root.addView(text(activity, note.first, 12.5f, note.second).apply { gravity = Gravity.CENTER; setPadding(0, dp(activity, 10), 0, 0) })
        }
    }

    /** ⚙️ Ajustes › Aspecto: the theme (colours) and the design of the tabs. */
    private fun lookCard(activity: Activity, onThemeChanged: () -> Unit, onRefresh: () -> Unit) = card(activity).apply {
        addView(text(activity, tr("Aspecto", "Look", "Aussehen", "Aspetto", "Aspeto", "外观"), 17.5f, TEXT, bold = true))
        addView(text(activity, tr("Tema", "Theme", "Design", "Tema", "Tema", "主题"), 12.5f, DIM).apply { setPadding(0, dp(activity, 6), 0, dp(activity, 6)) })
        CompanionLook.ALL.chunked(2).forEachIndexed { r, pair ->
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                pair.forEachIndexed { i, p ->
                    val selected = CompanionLook.c.id == p.id
                    addView(
                        LinearLayout(activity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(p.surfaceTop,p.bg)).apply {
                                cornerRadius = dp(activity,16).toFloat()
                                setStroke(dp(activity, if (selected) 2 else 1), if (selected) ACCENT else OUTLINE)
                            }
                            isSelected = selected
                            setPadding(dp(activity, 12), 0, dp(activity, 12), 0)
                            isClickable = true
                            contentDescription = CompanionLook.themeName(p)
                            setOnClickListener {
                                if (!selected) {
                                    CompanionLook.setTheme(activity, p.id)
                                    onThemeChanged()
                                }
                            }
                            addView(View(activity).apply { background = rounded(activity, p.accent, dp(activity, 9)) },
                                LinearLayout.LayoutParams(dp(activity, 18), dp(activity, 18)).apply { rightMargin = dp(activity, 10) })
                            addView(TextView(activity).apply {
                                text = CompanionLook.themeName(p) + if (selected) "  ✓" else ""
                                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                                setTextColor(p.text)
                            })
                        },
                        LinearLayout.LayoutParams(0, dp(activity, 48), 1f).apply { if (i == 0) rightMargin = dp(activity, 8) },
                    )
                }
            }, lp(activity, top = if (r == 0) 0 else 8))
        }
        addView(text(activity, tr("Diseño de las pestañas", "Design of the tabs", "Design der Seiten", "Design delle schede", "Design dos separadores", "标签页布局"), 12.5f, DIM).apply {
            setPadding(0, dp(activity, 14), 0, dp(activity, 6))
        })
        CompanionLook.HOMES.chunked(2).forEachIndexed { r, pair ->
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                pair.forEachIndexed { i, h ->
                    addView(pill(activity, CompanionLook.homeName(h), primary = CompanionLook.home == h) {
                        CompanionLook.setHome(activity, h); onRefresh()
                    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { if (i == 0) rightMargin = dp(activity, 8) })
                }
            }, lp(activity, top = if (r == 0) 0 else 8))
        }
        addView(text(
            activity,
            when (CompanionLook.home) {
                CompanionLook.HOME_TILES -> tr("Una banda de color con lo importante y los mandos en baldosas.", "A colour band with what matters and the controls as tiles.", "Ein Farbband mit dem Wichtigsten und Kacheln für die Befehle.", "Una fascia colorata con l'essenziale e i comandi a riquadri.", "Uma faixa de cor com o essencial e os comandos em mosaico.", "彩色横条显示要点，控制按钮以磁贴排列。")
                CompanionLook.HOME_REMOTE -> tr("El coche y sus botones lo primero.", "The car and its buttons first.", "Das Auto und seine Tasten zuerst.", "L'auto e i suoi pulsanti per primi.", "O carro e os seus botões primeiro.", "车辆和按钮优先显示。")
                CompanionLook.HOME_LIST -> tr("Una frase y cada cosa en su línea, con su botón.", "One sentence and each thing on its own line, with its button.", "Ein Satz und jede Sache in einer Zeile, mit ihrer Taste.", "Una frase e ogni cosa sulla sua riga, con il suo pulsante.", "Uma frase e cada coisa na sua linha, com o seu botão.", "一句话总结，每项单独一行并带按钮。")
                else -> tr("Vista panorámica con autonomía, batería y mandos.", "Panorama with range, battery and controls.", "Panorama mit Reichweite, Akku und Steuerung.", "Panorama con autonomia, batteria e comandi.", "Panorama com autonomia, bateria e comandos.", "全景、续航、电池和控制。")
            },
            12.5f, FAINT,
        ).apply { setPadding(0, dp(activity, 8), 0, 0) })
    }

    /** Botón redondo «⚙️» de las cabeceras (Coche y Conexión). */
    /** «Support the project»: a beating heart with its word (the icon alone went unseen). [ink] is the colour on a tinted header. */
    fun supportPill(activity: Activity, ink: Int?, onClick: () -> Unit): TextView = TextView(activity).apply {
        val heart = ink ?: SupportLook.heart
        text = tr("Apoyar", "Support", "Spenden", "Sostieni", "Apoiar", "支持")
        contentDescription = tr("Apoyar el proyecto", "Support the project", "Das Projekt unterstützen", "Sostieni il progetto", "Apoiar o projeto", "支持本项目")
        setTextColor(ink ?: SupportLook.text)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        maxLines = 1
        gravity = Gravity.CENTER_VERTICAL
        compoundDrawablePadding = dp(activity, 6)
        setCompoundDrawablesWithIntrinsicBounds(BeatingHeart(heart, dp(activity, 19)), null, null, null)
        background = rounded(activity, SupportLook.fill(heart), dp(activity, 20), SupportLook.stroke(heart))
        setPadding(dp(activity, 10), 0, dp(activity, 12), 0)
        setOnClickListener { onClick() }
    }

    fun settingsButton(activity: Activity, onClick: () -> Unit): TextView = TextView(activity).apply {
        gravity = Gravity.CENTER
        setCompoundDrawablesWithIntrinsicBounds(NavIcon(NavIcon.Kind.SETTINGS, TEXT, dp(activity, 21)), null, null, null)
        background = rounded(activity, SURFACE_TOP, dp(activity, 16))
        setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 12))
        contentDescription = tr("Ajustes", "Settings", "Einstellungen", "Impostazioni", "Definições", "设置")
        isClickable = true
        setOnClickListener { onClick() }
    }

    /**
     * ⚙️ Ajustes a pantalla completa: tarifas, cuenta Leapmotor (PIN, coche, sesión), avisos al móvil, rutina de salida y
     * apoyar el proyecto. Antes estaban sueltos al final de Coche y repetidos en Viajes.
     */
    fun showSettingsScreen(
        activity: Activity,
        onRefresh: () -> Unit,
        onOpenSupport: (() -> Unit)? = null,
        onOpenConnect: (() -> Unit)? = null,
        onSendApk: (() -> Unit)? = null,
    ) {
        val d = android.app.Dialog(activity, CompanionLook.dialogTheme())
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 16), dp(activity, 8), dp(activity, 16), dp(activity, 24))
        }
        var section = 0
        val scroll = android.widget.ScrollView(activity)
        fun fill() {
            content.removeAllViews()
            val refresh = {
                onRefresh()
                if (d.isShowing) fill()
            }
            content.addView(LookViews.sections(activity, listOf(
                tr("Aspecto","Look","Design","Aspetto","Aspeto","外观"),
                tr("Coche","Car","Auto","Auto","Carro","车辆"),
                tr("Cuenta","Account","Konto","Account","Conta","账户")
            ), section) {
                section = it
                fill()
                scroll.scrollTo(0,0)
            })
            if (section == 2) {
                content.addView(accountCard(activity,refresh))
                return
            }
            if (section == 0) {
                content.addView(lookCard(activity, onThemeChanged = { d.dismiss(); activity.recreate() }, onRefresh = refresh))
                content.addView(unitsCard(activity, refresh))
                if (onOpenSupport != null) {
                    content.addView(pill(activity, tr("Apoyar Qonecta","Support Qonecta","Qonecta unterstützen","Sostieni Qonecta","Apoiar Qonecta","支持 Qonecta"), onClick=onOpenSupport),lp(activity,top=14))
                }
                return
            }
            if (onOpenConnect != null) {
                content.addView(pill(activity, tr("Conexión con el coche", "Connection to the car", "Verbindung zum Fahrzeug", "Connessione con l'auto", "Ligação ao carro")) {
                    d.dismiss()
                    onOpenConnect()
                }, lp(activity, top = 12))
            }
            // Sending an APK from the phone to update Unit in the car: in plain sight, not only inside Conexión.
            if (onSendApk != null) {
                content.addView(pill(activity, tr("📦 Enviar APK del móvil al coche (actualizar Unit)", "📦 Send APK from phone to the car (update Unit)", "📦 APK vom Handy ans Auto senden (Unit aktualisieren)", "📦 Invia APK dal telefono all'auto (aggiorna Unit)", "📦 Enviar APK do telemóvel para o carro (atualizar Unit)")) {
                    d.dismiss()
                    onSendApk()
                }, lp(activity, top = 8))
            }
            content.addView(LeapCompanionHub.buildEnergyPricingCard(activity, refresh))
        }
        val top = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 16), dp(activity, 14), dp(activity, 10), dp(activity, 6))
            addView(
                text(activity, tr("Ajustes", "Settings", "Einstellungen", "Impostazioni", "Definições", "设置"), 26f, TEXT, bold = true),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(TextView(activity).apply {
                text = "✕"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                setTextColor(DIM)
                setPadding(dp(activity, 14), dp(activity, 6), dp(activity, 14), dp(activity, 6))
                contentDescription = tr("Cerrar", "Close", "Schließen", "Chiudi", "Fechar")
                isClickable = true
                setOnClickListener { d.dismiss() }
            })
        }
        val page = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            fitsSystemWindows = true
            addView(top)
            addView(scroll.apply { addView(content) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        fill()
        d.setContentView(page)
        d.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(BG))
        CompanionLook.applyBars(d.window)
        d.setOnDismissListener { onRefresh() }
        d.show()
    }

    // -------------------------------------------------------------------------
    // Pipeline de conexión + Tarjeta héroe de batería y telemetría
    // -------------------------------------------------------------------------

    private fun buildPipelineRow(
        activity: Activity,
        connected: Boolean,
        unit: UnitTelemetry.Data?,
        cloud: CompanionCloud.Snapshot,
    ): LinearLayout {
        val midLabel = if (connected) "Unit" else tr("Nube", "Cloud", "Cloud", "Cloud", "Nuvem")
        val carLive = (connected && unit != null) || cloud.state == CompanionCloud.State.OK
        val midColor = when {
            connected -> OK
            cloud.state == CompanionCloud.State.OK -> OK
            cloud.state == CompanionCloud.State.WAITING -> ACCENT
            cloud.state in setOf(CompanionCloud.State.ERROR, CompanionCloud.State.EXPIRED, CompanionCloud.State.SERVER_KEY) -> BAD
            else -> FAINT
        }
        val carColor = when {
            carLive -> OK
            connected -> ACCENT
            else -> FAINT
        }

        fun node(label: String, color: Int): LinearLayout = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                View(activity).apply { background = rounded(activity, color, dp(activity, 6)) },
                LinearLayout.LayoutParams(dp(activity, 8), dp(activity, 8)).apply { rightMargin = dp(activity, 5) },
            )
            addView(text(activity, label, 12f, TEXT, bold = true))
        }

        fun connector(color: Int): View = View(activity).apply {
            setBackgroundColor(color)
            alpha = 0.45f
            layoutParams = LinearLayout.LayoutParams(0, dp(activity, 1).coerceAtLeast(1), 1f).apply {
                leftMargin = dp(activity, 8)
                rightMargin = dp(activity, 8)
            }
        }

        return LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(activity, 40)
            setPadding(dp(activity, 3), 0, dp(activity, 3), 0)
            layoutParams = lp(activity, top = 10)
            addView(node("Companion", OK))
            addView(connector(midColor))
            addView(node(midLabel, midColor))
            addView(connector(carColor))
            addView(node(tr("Coche", "Car", "Fahrzeug", "Auto", "Carro"), carColor))
        }
    }

    private fun buildHeroTelemetryCard(
        activity: Activity,
        cd: CompanionCloud.CarData?,
        unit: UnitTelemetry.Data?,
        cloud: CompanionCloud.Snapshot,
        effectiveSpec: LeapmotorVehicleCatalog.VehicleSpec,
        onRefresh: () -> Unit,
    ): LinearLayout = card(activity).apply {
        // While plugged in, the live charge (power, time left, cost, cable) is part of this same card,
        // right under the battery bar and its single target selector.
        val charging = buildChargingSection(activity, cd, unit, cloud, onRefresh)
        val compact = charging != null && CompanionLook.home == CompanionLook.HOME_CLASSIC
        if (charging != null) {
            if (compact) {
                layoutParams = lp(activity, top = 2)
                setPadding(dp(activity, 14), dp(activity, 6), dp(activity, 14), dp(activity, 6))
                background = rounded(activity, mix(SURFACE, ACCENT, .055f), dp(activity, 20))
            } else {
                background = rounded(activity, SURFACE, dp(activity, 20), charging.borderColor)
            }
            addView(charging.header)
        }
        val soc = unit?.socPct?.takeUnless { it.isNaN() } ?: cd?.socPct?.takeUnless { it.isNaN() }
        val range = unit?.rangeKm?.takeUnless { it.isNaN() } ?: cd?.rangeKm?.takeUnless { it.isNaN() }
        val socColor = when {
            soc == null -> DIM
            soc < 20.0 -> WARN
            else -> OK
        }

        // Fila superior dual: BATERÍA | AUTONOMÍA
        val dualRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val leftCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        leftCol.addView(text(activity, tr("BATERÍA", "BATTERY", "BATTERIE", "BATTERIA", "BATERIA"), 11f, FAINT, bold = true))
        val socText = soc?.let {
            String.format(Locale.getDefault(), "%.1f %%", it)
        } ?: "— %"
        val numberSize = if (activity.resources.configuration.screenWidthDp < 360) 28f else 33f
        leftCol.addView(text(activity, socText, numberSize, socColor, bold = true))
        dualRow.addView(leftCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val rightCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        rightCol.addView(text(activity, tr("AUTONOMÍA", "RANGE", "REICHWEITE", "AUTONOMIA", "AUTONOMIA"), 11f, FAINT, bold = true).apply {
            gravity = Gravity.END
        })
        val rangeText = range?.let { CompanionUnits.distText(it) } ?: "— ${CompanionUnits.distUnit}"
        rightCol.addView(text(activity, rangeText, numberSize, TEXT, bold = true).apply { gravity = Gravity.END })
        dualRow.addView(rightCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (CompanionLook.home != CompanionLook.HOME_CLASSIC) addView(dualRow)

        // Barra de progreso batería con marcador dorado del objetivo en vivo
        val prefs = CompanionPrefs(activity)
        val targetPct = prefs.chargeTargetPct
        val barStartColor = if (soc != null && soc < 20.0) WARN else OK
        val barEndColor = if (soc != null && soc < 20.0) WARN else ACCENT
        val batteryBar = BatteryTargetBarView(
            context = activity,
            socRatio = ((soc ?: 0.0) / 100.0).toFloat(),
            initialTargetPct = targetPct,
            fillStartColor = barStartColor,
            fillEndColor = barEndColor,
        )
        addView(batteryBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 9)).apply {
            topMargin = dp(activity, 8)
            bottomMargin = dp(activity, 2)
        })
        charging?.details?.forEach { addView(it) }

        addView(
            buildChargeTargetSelectorRow(
                activity = activity,
                prefs = prefs,
                spec = effectiveSpec,
                currentSoc = soc,
                currentRangeKm = range,
                label = tr("Objetivo", "Target", "Ladeziel", "Target", "Alvo", "目标"),
                chipUnselectedBg = SURFACE_TOP,
                topPadDp = 8,
                bottomPadDp = 2,
                onLiveTargetChange = { livePct ->
                    batteryBar.setTargetPct(livePct)
                    charging?.onTargetChange?.invoke(livePct)
                },
                onRefresh = onRefresh,
            ),
        )
        charging?.footer?.forEach { addView(it) }

        if (unit == null && cd == null) return@apply

        // 3 KPI tiles: ESTADO | VELOCIDAD | MARCHA
        val speedVal = unit?.speedKmh?.takeUnless { it.isNaN() }
            ?: cd?.speedKmh?.takeUnless { it.isNaN() }
        val gearStr = when {
            unit != null && unit.gear.isNotBlank() -> unit.gear
            cd?.gear == 0 -> "P"
            cd?.gear == 1 -> "D"
            cd?.gear == 2 -> "R"
            cd?.gear == 3 -> "N"
            cd?.charging == true -> "P"
            else -> "—"
        }
        val isDriving = (speedVal != null && speedVal > 0.5) || (gearStr in setOf("D", "R"))
        val isCharging = unit?.charging == true || cd?.charging == true
        val statePair: Pair<String, Int> = when {
            isCharging -> tr("Cargando", "Charging", "Lädt", "In carica", "A carregar", "充电中") to OK
            isDriving -> tr("En marcha", "Driving", "Fährt", "In marcia", "Em andamento") to ACCENT
            else -> tr("Aparcado", "Parked", "Geparkt", "Parcheggiata", "Estacionado") to OK
        }
        val kpiRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = lp(activity, top = 12)
        }
        fun kpiTile(label: String, value: String, valueColor: Int): LinearLayout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(activity, SURFACE_TOP, dp(activity, 12), OUTLINE)
            setPadding(dp(activity, 8), dp(activity, 9), dp(activity, 8), dp(activity, 9))
            addView(text(activity, label, 10.5f, FAINT, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            addView(text(activity, value, 16f, valueColor, bold = true).apply {
                maxLines = 1
                setPadding(0, dp(activity, 3), 0, 0)
            })
        }
        kpiRow.addView(kpiTile(tr("ESTADO", "STATE", "STATUS", "STATO", "ESTADO"), statePair.first, statePair.second), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.18f).apply { rightMargin = dp(activity, 6) })
        val speedStr = CompanionUnits.speedText(speedVal ?: 0.0)
        kpiRow.addView(kpiTile(tr("VELOCIDAD", "SPEED", "TEMPO", "VELOCITÀ", "VELOCIDADE"), speedStr, TEXT), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.12f).apply { rightMargin = dp(activity, 6) })
        kpiRow.addView(kpiTile(tr("MARCHA", "GEAR", "GANG", "MARCIA", "MUDANÇA"), gearStr, TEXT), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.95f))
        addView(kpiRow)

        // Cuadrícula 2×2 de telemetría
        addView(hairline(activity, top = 12, bottom = 10))

        val odoStr = cd?.odometerKm?.takeUnless { it.isNaN() }?.let { CompanionUnits.distText(it, grouped = true) } ?: "—"
        val cabNum = unit?.cabinC?.takeUnless { it.isNaN() } ?: cd?.interiorTempC?.takeUnless { it.isNaN() }
        val cabStr = cabNum?.let { String.format(Locale.getDefault(), "%.0f °C", it) } ?: "—"

        fun statPairRow(l1: String, v1: String, c1: Int, l2: String, v2: String, c2: Int): LinearLayout = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            fun cell(lbl: String, valStr: String, col: Int) = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    text(activity, lbl, 11.5f, DIM).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, 0, dp(activity, 4), 0)
                    },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
                addView(text(activity, valStr, 13f, col, bold = true).apply { maxLines = 1 })
            }
            addView(cell(l1, v1, c1), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 8) })
            addView(cell(l2, v2, c2), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }

        addView(statPairRow(tr("Kilometraje", "Odometer", "Kilometer", "Chilometri", "Quilometragem"), odoStr, TEXT, tr("Interior", "Cabin", "Innen", "Interno", "Habitáculo"), cabStr, TEXT))

        val bt = cd?.minBatteryTempC?.takeUnless { it.isNaN() }
        val btStr = bt?.let { String.format(Locale.getDefault(), "%.0f °C", it) } ?: "—"
        val btCol = when {
            bt == null -> DIM
            (cd.batteryThermalRequest ?: 0) > 0 -> ACCENT
            bt < 10.0 -> WARN
            else -> TEXT
        }
        val pw = unit?.powerKw?.takeUnless { it.isNaN() } ?: cd?.chargePowerKw?.takeUnless { it.isNaN() || !cd.charging }
        val pwStr = pw?.let { String.format(Locale.getDefault(), "%.1f kW", it) } ?: if (cd != null) String.format(Locale.getDefault(), "%.1f kW", 0.0) else "—"
        val pwCol = if (pw != null && kotlin.math.abs(pw) >= 0.5) OK else DIM
        addView(statPairRow(tr("Temp. batería", "Battery temp", "Batterietemp.", "Temp. batteria", "Temp. bateria"), btStr, btCol, tr("Potencia", "Power", "Leistung", "Potenza", "Potência"), pwStr, pwCol).apply {
            setPadding(0, dp(activity, 8), 0, 0)
        })

        // #117: km since the last charge (as in Qonecta+), once unplugged.
        if (cd != null && !cd.charging && !cd.pluggedIn) {
            val mark = LastCharge.get(activity)
            val since = LastCharge.kmSince(mark, cd.odometerKm)
            if (mark != null && !since.isNaN()) {
                val day = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(mark.atMs))
                addView(LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(activity, 8), 0, 0)
                    addView(
                        text(activity, tr("Desde la última carga", "Since the last charge", "Seit dem letzten Laden", "Dall'ultima ricarica", "Desde o último carregamento"), 11.5f, DIM).apply {
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                        },
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    addView(text(activity, "${CompanionUnits.distText(since, grouped = true)} · $day", 13f, TEXT, bold = true).apply { maxLines = 1 })
                })
            }
        }

        // Filas finas inferiores: Neumáticos › · Seguridad · READY · Última señal
        addView(hairline(activity, top = 10, bottom = 8))

        val hasTyreData = cd?.tyreBars?.any { !it.isNaN() } == true
        val anyTyreWarn = (0..3).any { i ->
            val b = cd?.tyreBars?.getOrNull(i) ?: Double.NaN
            (cd?.tyreWarn?.getOrNull(i) == true) || effectiveSpec.tyreDeviationState(b, i) != 0
        }
        val recRangeLabel = if (effectiveSpec.tyreBarFrontCold == effectiveSpec.tyreBarRearCold) {
            String.format(Locale.getDefault(), "%.1f bar", effectiveSpec.tyreBarFrontCold)
        } else {
            String.format(Locale.getDefault(), "%.1f/%.1f bar", effectiveSpec.tyreBarFrontCold, effectiveSpec.tyreBarRearCold)
        }
        val tyreStatus = when {
            !hasTyreData -> tr("Rec. $recRangeLabel ›", "Rec. $recRangeLabel ›", "Empf. $recRangeLabel ›", "Racc. $recRangeLabel ›", "Rec. $recRangeLabel ›") to FAINT
            anyTyreWarn -> tr("⚠ Revisar ›", "⚠ Check ›", "⚠ Prüfen ›", "⚠ Controlla ›", "⚠ Verificar ›") to WARN
            else -> tr("Normal ›", "Normal ›", "Normal ›", "Normale ›", "Normal ›") to OK
        }
        addView(
            inlineInfoRow(
                activity,
                tr("Presión de los neumáticos", "Tyre pressure", "Reifendruck", "Pressione pneumatici", "Pressão dos pneus"),
                tyreStatus.first,
                tyreStatus.second,
            ).apply {
                isClickable = true
                setOnClickListener { showTyreDetailDialog(activity, cd, effectiveSpec) }
            },
        )

        val secPair = when (cd?.locked) {
            true -> tr("Activa", "Active", "Aktiv", "Attiva", "Ativa", "已开启") to OK
            false -> tr("Abierta", "Unlocked", "Entriegelt", "Aperta", "Destrancada", "已解锁") to WARN
            null -> "—" to FAINT
        }
        addView(inlineInfoRow(activity, tr("🔒 Seguridad", "🔒 Security", "🔒 Sicherheit", "🔒 Sicurezza", "🔒 Segurança"), secPair.first, secPair.second).apply {
            setPadding(0, dp(activity, 6), 0, 0)
        })

        val readyActive = cd?.powerOn == true || (unit != null && gearStr in setOf("D", "R", "N"))
        val readyText = if (readyActive) tr("Listo", "Ready", "Bereit", "Pronta", "Pronto") else tr("No listo", "Standby", "Nicht bereit", "Non pronta", "Em espera")
        addView(inlineInfoRow(activity, "READY", readyText, if (readyActive) OK else FAINT).apply {
            setPadding(0, dp(activity, 6), 0, 0)
        })

        val lastSigMs = if (unit == null && cd != null) (cd.carTimeMs.takeIf { it > 0L } ?: cloud.fetchedAtMs) else 0L
        val lastSigText = when {
            unit != null -> tr("En vivo (Unit)", "Live (Unit)", "Live (Unit)", "In diretta (Unit)", "Em direto (Unit)")
            lastSigMs > 0L -> ago(lastSigMs)
            else -> "—"
        }
        val sigRow = inlineInfoRow(activity, tr("Última señal", "Last signal", "Letztes Signal", "Ultimo segnale", "Último sinal"), lastSigText, TEXT).apply {
            setPadding(0, dp(activity, 6), 0, 0)
        }
        if (lastSigMs > 0L) {
            val valueTv = sigRow.getChildAt(1) as? TextView
            if (valueTv != null) {
                val tick = object : Runnable {
                    override fun run() {
                        if (!valueTv.isAttachedToWindow) return
                        valueTv.text = ago(lastSigMs)
                        val elapsedSec = (System.currentTimeMillis() - lastSigMs).coerceAtLeast(0L) / 1000L
                        valueTv.postDelayed(this, if (elapsedSec < 60L) 1000L else 15_000L)
                    }
                }
                valueTv.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        v.removeCallbacks(tick)
                        val elapsedSec = (System.currentTimeMillis() - lastSigMs).coerceAtLeast(0L) / 1000L
                        v.postDelayed(tick, if (elapsedSec < 60L) 1000L else 15_000L)
                    }

                    override fun onViewDetachedFromWindow(v: View) {
                        v.removeCallbacks(tick)
                    }
                })
            }
        }
        addView(sigRow)
        if (compact && charging != null) {
            // Solo se pliega el contenido ya construido. Se conservan los listeners y los datos.
            val look = activity.getSharedPreferences("companion_look", Context.MODE_PRIVATE)
            val arrow = text(activity, "", 18f, DIM).apply { gravity = Gravity.CENTER }
            charging.header.addView(arrow, LinearLayout.LayoutParams(dp(activity, 26), -2))
            fun expand(open: Boolean) {
                for (i in 1 until childCount) getChildAt(i).visibility = if (open) View.VISIBLE else View.GONE
                arrow.text = if (open) "⌃" else "⌄"
                charging.header.isSelected = open
                arrow.contentDescription = if (open)
                    tr("Ocultar detalles", "Hide details", "Details ausblenden", "Nascondi dettagli", "Ocultar detalhes", "收起详情")
                else tr("Ver detalles de carga", "Charge details", "Ladedetails", "Dettagli ricarica", "Detalhes da carga", "充电详情")
            }
            expand(look.getBoolean("garage_charge_expanded", false))
            charging.header.setOnClickListener {
                val open = !it.isSelected
                expand(open)
                look.edit().putBoolean("garage_charge_expanded", open).apply()
            }
        }
    }

    // -------------------------------------------------------------------------
    // Vitrina del vehículo (Foto real / 3D) + Píldoras + 4 Botones circulares
    // -------------------------------------------------------------------------

    private fun garageClimate(
        activity: Activity,
        prefs: CompanionPrefs,
        cd: CompanionCloud.CarData?,
        unit: UnitTelemetry.Data?,
        enabled: Boolean,
        onRefresh: () -> Unit,
    ) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(mix(SURFACE, ACCENT, .11f), SURFACE, SURFACE)).apply {
            cornerRadius = dp(activity, 24).toFloat()
        }
        setPadding(dp(activity, 16), dp(activity, 15), dp(activity, 16), dp(activity, 14))
        val inside = unit?.cabinC?.takeIf { it.isFinite() } ?: cd?.interiorTempC?.takeIf { it.isFinite() }
        val on = cd?.climateActive == true
        val title = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        val label = tr("Climatización", "Climate", "Klima", "Clima", "Climatização", "空调")
        title.addView(text(activity, label, 17f, TEXT, true).apply {
            setCompoundDrawablesWithIntrinsicBounds(NavIcon(NavIcon.Kind.SNOW, ACCENT, dp(activity, 21)), null, null, null)
            compoundDrawablePadding = dp(activity, 8)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (inside != null) {
            val cabin = tr("Interior", "Cabin", "Innen", "Interno", "Habitáculo", "车内")
            title.addView(text(activity, cabin + String.format(Locale.getDefault(), "  %.1f °C", inside), 13f, DIM))
        }
        addView(title)
        val start = !prefs.isRemoteActionHidden("climate")
        val stop = !prefs.isRemoteActionHidden("climate_off")
        var target = CompanionCarOrders.savedClimateTemp(activity)
        if (start) {
            val selector = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
            val value = text(activity, "$target °C", 34f, TEXT).apply {
                gravity = Gravity.CENTER
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
            fun adjust(delta: Int, description: String) = pill(activity, if (delta < 0) "−" else "+") {
                target = (target + delta).coerceIn(18, 32)
                CompanionCarOrders.saveClimatePrefs(activity, target, CompanionCarOrders.savedClimateMode(activity))
                value.text = CompanionUnits.cur("$target °C")
            }.apply {
                contentDescription = description
                textSize = 23f
                setPadding(0,0,0,0)
            }
            val side = dp(activity,48)
            selector.addView(adjust(-1, tr("Bajar temperatura","Lower temperature","Temperatur senken","Abbassa temperatura","Baixar temperatura","降低温度")), side, side)
            selector.addView(value, LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1f))
            selector.addView(adjust(1, tr("Subir temperatura","Raise temperature","Temperatur erhöhen","Alza temperatura","Subir temperatura","升高温度")), side, side)
            addView(selector, lp(activity, top=14))
        }
        val actions = mutableListOf<TextView>()
        if (start) {
            val action = if (on) tr("Aplicar", "Apply", "Übernehmen", "Applica", "Aplicar", "应用")
                else tr("Encender", "Turn on", "Einschalten", "Accendi", "Ligar", "打开")
            actions += pill(activity, action, primary = true, enabled = enabled) {
                sendOrder(activity, CompanionCloud.Order.CLIMATE_ON, target, onRefresh)
            }
        }
        if (stop) {
            actions += pill(activity, tr("Apagar", "Turn off", "Ausschalten", "Spegni", "Desligar", "关闭"), enabled = enabled) {
                sendOrder(activity, CompanionCloud.Order.CLIMATE_OFF, target, onRefresh)
            }
        }
        addView(row(activity, *actions.toTypedArray()), lp(activity, top=14))
    }

    private fun buildShowcaseAndControlsCard(
        activity: Activity,
        prefs: CompanionPrefs,
        cd: CompanionCloud.CarData?,
        unit: UnitTelemetry.Data?,
        cloudReady: Boolean,
        canSend: Boolean,
        activeVin: String,
        onRefresh: () -> Unit,
        withControls: Boolean = true,
        garage: GarageView?,
    ): LinearLayout = card(activity).apply {
        setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 14))

        // Barra superior: píldoras de ventanillas/puertas a la izquierda + conmutador Foto / 3D a la derecha
        val topRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
        }

        val pillsCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val winPill = when (cd?.anyWindowOpen) {
            true -> tr("🪟 Ventanillas abiertas", "🪟 Windows open", "🪟 Fenster offen", "🪟 Finestrini aperti", "🪟 Vidros abertos") to WARN
            false -> tr("🪟 Ventanillas cerradas", "🪟 Windows closed", "🪟 Fenster geschlossen", "🪟 Finestrini chiusi", "🪟 Vidros fechados") to OK
            null -> tr("🪟 Ventanillas —", "🪟 Windows —", "🪟 Fenster —", "🪟 Finestrini —", "🪟 Vidros —") to FAINT
        }
        val anyDoorOrBootOpen = (cd?.doorsOpen?.any { it == true } == true) || cd?.bootOpen == true
        val doorPill = when {
            cd == null || (!anyDoorOrBootOpen && (cd.doorsOpen.isEmpty() || cd.doorsOpen.any { it == null } || cd.bootOpen == null)) -> tr("🛡️ Puertas —", "🛡️ Doors —", "🛡️ Türen —", "🛡️ Porte —", "🛡️ Portas —") to FAINT
            anyDoorOrBootOpen -> tr("🔓 Puerta / maletero abierto", "🔓 Door / trunk open", "🔓 Tür / Kofferraum offen", "🔓 Porta / bagagliaio aperto", "🔓 Porta / bagageira aberta") to WARN
            else -> tr("🛡️ Puertas cerradas", "🛡️ Doors closed", "🛡️ Türen geschlossen", "🛡️ Porte chiuse", "🛡️ Portas fechadas") to OK
        }
        pillsCol.addView(statusChip(activity, winPill.first, winPill.second))
        pillsCol.addView(statusChip(activity, doorPill.first, doorPill.second), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(activity, 5)
        })
        topRow.addView(pillsCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val cloudStore = runCatching { com.headqlink.unit.companion.cloud.CarCloudStore(activity) }.getOrNull()
        val cardSpec = LeapmotorVehicleCatalog.resolveEffective(prefs.vehicleProfileId, cloudStore?.carType(), cloudStore?.profile())
        val supports3d = cardSpec.family.trim().equals("C10", ignoreCase = true)
        val modelKey = modelKeyForFamily(cardSpec.family)
        // «Mía» (#155): la foto del propio coche del conductor manda sobre la oficial y el 3D.
        val ownPhoto = OwnCarPhoto.inUse(activity)
        val use3d = supports3d && !prefs.preferCloudCarPhoto && !ownPhoto

        // Barra derecha: Foto | 3D (solo C10) + recarga de foto nube
        val toggleWrap = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(activity, SURFACE_DEEP, dp(activity, 16), OUTLINE)
            setPadding(dp(activity, 3), dp(activity, 3), dp(activity, 3), dp(activity, 3))
        }
        fun modeBtn(label: String, selected: Boolean, onClick: () -> Unit) = TextView(activity).apply {
            text = label
            gravity = Gravity.CENTER
            minimumHeight = dp(activity, 34)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(if (selected) ON_ACCENT else DIM)
            background = if (selected) rounded(activity, ACCENT, dp(activity, 13)) else null
            setPadding(dp(activity, 9), dp(activity, 5), dp(activity, 9), dp(activity, 5))
            isClickable = true
            setOnClickListener { onClick() }
        }
        toggleWrap.addView(modeBtn(tr("Foto", "Photo", "Foto", "Foto", "Foto", "照片"), !use3d && !ownPhoto) {
            if (!prefs.preferCloudCarPhoto || ownPhoto) {
                prefs.preferCloudCarPhoto = true
                prefs.useOwnCarPhoto = false
                BridgeService.pushCarPictureNow(activity)
                com.headqlink.unit.companion.widget.CompanionWidgetUpdater.poke(activity)
                onRefresh()
            }
        })
        toggleWrap.addView(modeBtn(tr("Mía", "Mine", "Meins", "Mia", "Minha", "我的"), ownPhoto) {
            if (!ownPhoto && OwnCarPhoto.exists(activity)) {
                prefs.useOwnCarPhoto = true
                BridgeService.pushCarPictureNow(activity)
                com.headqlink.unit.companion.widget.CompanionWidgetUpdater.poke(activity)
                onRefresh()
            } else {
                OwnCarPhoto.showMenu(activity, onRefresh)
            }
        })
        if (supports3d) {
            toggleWrap.addView(modeBtn("3D", use3d) {
                if (!use3d) {
                    prefs.preferCloudCarPhoto = false
                    if (ownPhoto) {
                        prefs.useOwnCarPhoto = false
                        BridgeService.pushCarPictureNow(activity)
                        com.headqlink.unit.companion.widget.CompanionWidgetUpdater.poke(activity)
                    }
                    onRefresh()
                }
            })
        }
        if (!use3d && !ownPhoto && cloudReady && activeVin.isNotBlank()) {
            toggleWrap.addView(modeBtn("↻", false) {
                val reqKey = "$activeVin|${cd?.doorsOpen?.joinToString()}|${cd?.bootOpen}|${cd?.pluggedIn}"
                photoFetchFailedKey = null
                photoFetchInFlightKey = reqKey
                Toast.makeText(
                    activity,
                    tr("Actualizando foto oficial del coche…", "Refreshing official car photo…", "Aktualisiere Fahrzeugfoto…", "Aggiorno foto dell'auto…", "A atualizar foto oficial…"),
                    Toast.LENGTH_SHORT,
                ).show()
                CompanionCloud.refreshCarImage(activity, cd) { bmp ->
                    photoFetchInFlightKey = null
                    photoFetchFailedKey = if (bmp == null) reqKey else null
                    onRefresh()
                }
            })
        }
        topRow.addView(toggleWrap)
        val classic = garage != null
        if (classic) {
            background = null
            setPadding(0,0,0,0)
            layoutParams = lp(activity)
            if (cd == null) pillsCol.removeAllViews()
        } else addView(topRow)

        // Escenario visual del vehículo (220dp)
        val stage = FrameLayout(activity).apply {
            background = rounded(activity, BG, dp(activity, 16))
            clipToOutline = true
            layoutParams = lp(activity, top = if (classic) 0 else 8).apply { height = dp(activity, 220) }
        }

        val tyreRow = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        if (use3d) {
            val wv = obtainWebView(activity, "c10")
            (wv.parent as? ViewGroup)?.removeView(wv)
            stage.addView(wv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            push3d()
        } else {
            val ownBmp = if (ownPhoto) OwnCarPhoto.load(activity) else null
            val cachedBmp = if (ownBmp == null && cloudReady && activeVin.isNotBlank()) {
                CompanionCloud.cachedCarImage(activity, cd)
            } else null
            val studio = supports3d && ownBmp == null && cachedBmp == null
            val displayBmp = ownBmp ?: cachedBmp ?: if (studio) null else CompanionCloud.bundledCarPhoto(activity, modelKey)

            if (studio) {
                stage.layoutParams.height = dp(activity, ((resources.configuration.screenWidthDp - 60) * 0.50f).toInt().coerceIn(136, 300))
                stage.background = if (classic) null else GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(mix(SURFACE, ACCENT, 0.05f), mix(SURFACE, ACCENT, 0.23f), SURFACE)).apply {
                    cornerRadius = dp(activity, 16).toFloat()
                }
                stage.addView(object : View(activity) {
                    private val shade = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                        if (w > 0) shade.shader = android.graphics.RadialGradient(
                            0f, 0f, w * 0.43f, 0x99000000.toInt(), Color.TRANSPARENT, android.graphics.Shader.TileMode.CLAMP)
                    }
                    override fun onDraw(canvas: android.graphics.Canvas) {
                        canvas.save()
                        canvas.translate(width * 0.48f, height * 0.79f)
                        canvas.rotate(-9f)
                        canvas.scale(1f, 0.22f)
                        canvas.drawPaint(shade)
                        canvas.restore()
                    }
                })
                stage.addView(ImageView(activity).apply {
                    setImageResource(R.drawable.qc_c10_studio)
                    if (classic) {
                        scaleX = 1.12f
                        scaleY = 1.12f
                        translationX = dp(activity, 9).toFloat()
                    }
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    contentDescription = cardSpec.name
                })
            } else if (displayBmp != null) {
                val iv = ImageView(activity).apply {
                    setImageBitmap(displayBmp)
                    val bundled = ownBmp == null && cachedBmp == null
                    scaleType = if (bundled) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
                    if (bundled) stage.layoutParams.height = dp(activity,
                        ((resources.configuration.screenWidthDp - 60) * 0.56f).toInt().coerceIn(138, 300))
                }
                stage.addView(iv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                // Bundled photos are real Wikimedia Commons photos: their licence asks for the credit.
                if (ownBmp == null && cachedBmp == null) {
                    val credit = com.headqlink.unit.companion.cloud.CarCloudImageStore.bundledPhotoCredit(modelKey)
                    if (credit.isNotBlank()) {
                        stage.addView(
                            TextView(activity).apply {
                                text = tr("Foto: ", "Photo: ", "Foto: ", "Foto: ", "Foto: ") + credit
                                setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
                                setTextColor(0xCCFFFFFF.toInt())
                                background = rounded(activity, 0x99000000.toInt(), dp(activity, 6), 0x00000000)
                                setPadding(dp(activity, 6), dp(activity, 2), dp(activity, 6), dp(activity, 2))
                            },
                            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                                bottomMargin = dp(activity, 6)
                            },
                        )
                    }
                }
            }

            // TPMS discreto en las 4 esquinas cuando hay presiones de ruedas
            val hasTpms = cd?.tyreBars?.any { !it.isNaN() } == true
            if (hasTpms) {
                val cornerGravities = intArrayOf(
                    Gravity.TOP or Gravity.START,
                    Gravity.TOP or Gravity.END,
                    Gravity.BOTTOM or Gravity.START,
                    Gravity.BOTTOM or Gravity.END,
                )
                val wheelTags = arrayOf(
                    tr("DI", "FL", "VL", "AS", "DE", "左前"),
                    tr("DD", "FR", "VR", "AD", "DD", "右前"),
                    tr("TI", "RL", "HL", "PS", "TE", "左后"),
                    tr("TD", "RR", "HR", "PD", "TD"),
                )
                for (i in 0..3) {
                    val bar = cd?.tyreBars?.getOrNull(i) ?: Double.NaN
                    if (bar.isNaN()) continue
                    val warn = (cd?.tyreWarn?.getOrNull(i) == true) || cardSpec.tyreDeviationState(bar, i) != 0
                    val chip = TextView(activity).apply {
                        text = String.format(Locale.getDefault(), "%s %.2f", wheelTags[i], bar)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                        setTextColor(if (warn) WARN else OK)
                        background = rounded(activity, SURFACE_DEEP, dp(activity, 10), if (warn) WARN else OUTLINE).apply { alpha = 225 }
                        setPadding(dp(activity, 7), dp(activity, 3), dp(activity, 7), dp(activity, 3))
                        isClickable = true
                        setOnClickListener { showTyreDetailDialog(activity, cd, cardSpec) }
                    }
                    if (classic) {
                        chip.apply {
                            background = null
                            gravity = Gravity.CENTER
                            setPadding(0, 0, 0, 0)
                            minimumHeight = dp(activity, 42)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                            setTextColor(if (warn) WARN else DIM)
                            text = (if (warn) "! " else "") + text
                            contentDescription = "$text bar"
                        }
                        tyreRow.addView(chip, LinearLayout.LayoutParams(0, -2, 1f))
                    } else stage.addView(
                        chip,
                        FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                            gravity = cornerGravities[i]
                            setMargins(dp(activity, 8), dp(activity, 8), dp(activity, 8), dp(activity, 8))
                        },
                    )
                }
            }

            if (ownBmp == null && cachedBmp == null && cloudReady && activeVin.isNotBlank()) {
                val reqKey = "$activeVin|${cd?.doorsOpen?.joinToString()}|${cd?.bootOpen}|${cd?.pluggedIn}"
                if (photoFetchInFlightKey != reqKey && photoFetchFailedKey != reqKey) {
                    photoFetchInFlightKey = reqKey
                    CompanionCloud.loadCarImage(activity, cd) { bmp ->
                        photoFetchInFlightKey = null
                        if (bmp != null) {
                            photoFetchFailedKey = null
                            onRefresh()
                        } else {
                            photoFetchFailedKey = reqKey
                            onRefresh()
                        }
                    }
                }
                val isFailed = photoFetchFailedKey == reqKey
                val cloudChip = TextView(activity).apply {
                    text = if (isFailed) "↻ ☁️" else "☁️ …"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    setTextColor(if (isFailed) WARN else DIM)
                    background = rounded(activity, SURFACE_DEEP, dp(activity, 10), OUTLINE).apply { alpha = 215 }
                    setPadding(dp(activity, 7), dp(activity, 3), dp(activity, 7), dp(activity, 3))
                    if (isFailed) {
                        isClickable = true
                        setOnClickListener {
                            photoFetchFailedKey = null
                            onRefresh()
                        }
                    }
                }
                stage.addView(
                    cloudChip,
                    FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                        bottomMargin = dp(activity, 6)
                    },
                )
            }
        }
        if (garage != null) {
            garage.mount(stage)
            if (tyreRow.childCount > 0) {
                tyreRow.addView(text(activity, "bar  ›", 11f, DIM).apply {
                    gravity = Gravity.CENTER
                    minimumHeight = dp(activity, 42)
                    setOnClickListener { showTyreDetailDialog(activity, cd, cardSpec) }
                }, LinearLayout.LayoutParams(dp(activity, 42), -2))
                garage.addView(tyreRow, LinearLayout.LayoutParams(-1, -2).apply {
                    marginStart = dp(activity, 14)
                    marginEnd = dp(activity, 14)
                })
            }
        } else addView(stage)
        if (classic) {
            topRow.gravity = Gravity.CENTER_VERTICAL
            addView(topRow, lp(activity, top = 8))
        }

        // Estado centrado sobre los 4 botones
        val vehicleCaption = when {
            unit?.charging == true || cd?.charging == true -> tr("Cargando", "Charging", "Lädt", "In carica", "A carregar", "充电中")
            // El último dato dice «en marcha» pero es viejo: el coche dejó de informar (sin cobertura o su módem parado).
            unit == null && cd != null && CompanionCloud.silentWhileOn(
                cd.powerOn, cd.speedKmh, cd.carTimeMs, System.currentTimeMillis()) -> ago(cd.carTimeMs).let { t ->
                tr("Sin señal del coche · último dato $t", "No signal from the car · last data $t",
                    "Kein Signal vom Auto · letzte Daten $t", "Nessun segnale dall’auto · ultimo dato $t",
                    "Sem sinal do carro · último dado $t", "车辆无信号 · 最后数据 $t")
            }
            cd?.powerOn == true || ((unit?.speedKmh ?: cd?.speedKmh ?: 0.0) > 0.5) -> tr("En marcha", "Driving", "Fährt", "In marcia", "Em andamento")
            else -> tr("Aparcado", "Parked", "Geparkt", "Parcheggiata", "Estacionado")
        }
        if (classic) {
            val title = if (unit != null || cd != null) vehicleCaption else tr("Vista del coche","Car view","Fahrzeugansicht","Vista auto","Vista do carro","车辆视图")
            if (cd?.anyWindowOpen == false && cd.doorsOpen.isNotEmpty() &&
                cd.doorsOpen.all { it == false } && cd.bootOpen == false) {
                pillsCol.removeAllViews()
                pillsCol.addView(text(activity, tr("Puertas y ventanillas cerradas","Doors and windows closed",
                    "Türen und Fenster geschlossen","Porte e finestrini chiusi","Portas e vidros fechados","车门和车窗已关闭"),12f,DIM))
            }
            pillsCol.setPadding(0,0,dp(activity,6),0)
            pillsCol.addView(text(activity, title, 16f, TEXT, true),0)
        }
        if (!classic && (cd != null || unit != null)) addView(text(activity, vehicleCaption, 13.5f, TEXT, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(activity, 10), 0, dp(activity, 10))
        })

        // 3 Botones circulares principales: Cierre (un solo botón: rojo = cerrado, verde = abierto) · Maletero · Ventanillas
        if (!withControls) return@apply
        val circlesRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
            weightSum = if (classic && !prefs.isRemoteActionHidden("find")) 4f else 3f
            if (classic) {
                background = rounded(activity, SURFACE, dp(activity,24))
                setPadding(dp(activity,4),dp(activity,10),dp(activity,4),dp(activity,10))
                layoutParams = lp(activity, top=12)
            }
        }

        fun circleBtn(
            kind: NavIcon.Kind,
            label: String,
            activeGlow: Boolean = false,
            enabled: Boolean = true,
            glowColor: Int = OK,
            glowFill: Int = CompanionLook.c.okSoft,
            onClick: () -> Unit,
        ): LinearLayout {
            val col = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                alpha = if (enabled) 1f else 0.65f
                isEnabled = enabled
                isClickable = enabled
                setOnClickListener { if (enabled) onClick() }
            }
            val fill = if (activeGlow) glowFill else if (CompanionLook.isBrisa) CompanionLook.c.accentSoft else SURFACE_TOP
            val stroke = if (activeGlow) glowColor else Color.TRANSPARENT
            val ring = FrameLayout(activity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(fill)
                    setStroke(dp(activity, if (activeGlow && !classic) 2 else 1), stroke)
                }
                addView(
                    icon(activity, kind, if (activeGlow) glowColor else if (CompanionLook.isBrisa) ACCENT else TEXT).apply {
                        scaleType = ImageView.ScaleType.CENTER
                    },
                    FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
                )
            }
            val ringSize = dp(activity, if (classic) 46 else 54)
            col.addView(ring, LinearLayout.LayoutParams(ringSize, ringSize))
            col.addView(
                text(activity, label, 12f, if (activeGlow) glowColor else DIM, bold = activeGlow).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(activity, 6), 0, 0)
                },
            )
            return col
        }

        fun sendWithConfirm(o: CompanionCloud.Order, temp: Int = 22, openPct: Int = CompanionCloud.WINDOW_VENT_PCT) {
            showStyledConfirmDialog(
                activity = activity,
                title = CompanionCloud.orderLabel(o, temp, openPct = openPct),
                message = if (o == CompanionCloud.Order.CABLE_UNLOCK) {
                    tr(
                        "Se detendrá la carga si estaba activa y se liberará el conector del cargador.",
                        "Charging will stop if active and the charging connector will unlock.",
                        "Der Ladevorgang wird gestoppt und das Ladekabel entriegelt.",
                        "La ricarica verrà interrotta e il connettore di ricarica sarà sbloccato.",
                        "O carregamento será parado e o cabo será libertado.",
                    )
                } else {
                    tr(
                        "¿Seguro? La orden se envía al coche por la nube de Leapmotor.",
                        "Are you sure? This command will be sent to the car via Leapmotor Cloud.",
                        "Sicher? Der Befehl wird über die Leapmotor-Cloud ans Fahrzeug gesendet.",
                        "Sei sicuro? Il comando verrà inviato all'auto tramite Leapmotor Cloud.",
                        "Tens a certeza? O comando será enviado ao carro pela nuvem da Leapmotor.",
                    )
                },
                confirmLabel = tr("Enviar", "Send", "Senden", "Invia", "Enviar"),
                onConfirm = { sendOrder(activity, o, temp, onRefresh, openPct) },
            )
        }

        val trunkHidden = prefs.isRemoteActionHidden("trunk")
        // El color describe el estado actual. La apertura sigue exigiendo confirmación.
        val lockButton = when (cd?.locked) {
            true -> circleBtn(
                NavIcon.Kind.LOCK,
                tr("Cerrado", "Locked", "Verriegelt", "Chiusa", "Fechado", "已上锁"),
                activeGlow = true,
                enabled = canSend && !busy,
                glowColor = if (classic) ACCENT else BAD,
                glowFill = if (classic) CompanionLook.c.accentSoft else CompanionLook.c.badSoft,
            ) { sendWithConfirm(CompanionCloud.Order.UNLOCK) }
            false -> circleBtn(
                NavIcon.Kind.UNLOCK,
                tr("Abierto", "Unlocked", "Entriegelt", "Aperta", "Aberto", "已解锁"),
                activeGlow = true,
                enabled = canSend && !busy,
                glowColor = if (classic) WARN else OK,
                glowFill = if (classic) mix(SURFACE, WARN, .12f) else CompanionLook.c.okSoft,
            ) { sendOrder(activity, CompanionCloud.Order.LOCK, 22, onRefresh) }
            null -> circleBtn(
                NavIcon.Kind.LOCK,
                tr("Cerrar", "Lock", "Schließen", "Chiudi", "Fechar"),
                enabled = canSend && !busy,
            ) { sendOrder(activity, CompanionCloud.Order.LOCK, 22, onRefresh) }
        }
        circlesRow.addView(lockButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        circlesRow.addView(
            circleBtn(
                NavIcon.Kind.TRUNK,
                if (trunkHidden) tr("Maletero*", "Trunk*", "Kofferr.*", "Bagag.*", "Bagag.*") else tr("Maletero", "Trunk", "Kofferraum", "Bagagliaio", "Bagageira", "后备箱"),
                enabled = canSend && !busy && !trunkHidden,
            ) {
                sendWithConfirm(CompanionCloud.Order.TRUNK_OPEN)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        circlesRow.addView(
            circleBtn(NavIcon.Kind.WINDOW, tr("Ventanillas", "Windows", "Fenster", "Finestrini", "Vidros", "车窗"), enabled = canSend && !busy) {
                showWindowsDialog(activity) { order, pct -> sendWithConfirm(order, openPct = pct) }
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        if (classic && !prefs.isRemoteActionHidden("find")) {
            circlesRow.addView(circleBtn(NavIcon.Kind.PIN, tr("Localizar","Locate","Orten","Localizza","Localizar","定位"),
                enabled = canSend && !busy) { sendOrder(activity, CompanionCloud.Order.FIND, 22, onRefresh) },
                LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1f))
        }
        if (classic && CompanionLook.isBrisa) {
            circlesRow.background = rounded(activity, SURFACE, dp(activity, 22), OUTLINE)
            circlesRow.setPadding(0, dp(activity, 12), 0, dp(activity, 12))
        }
        addView(circlesRow)

        // Controles secundarios (Clima, Apagar clima, Desempañar, Localizar, Soltar cable, ⚙️ Botones)
        if (!classic) addView(hairline(activity, top = 14, bottom = 10))
        fun shortcut(kind: NavIcon.Kind, label: String, enabled: Boolean = true, click: () -> Unit) =
            pill(activity, label.dropWhile { !it.isLetterOrDigit() }.ifEmpty { label }, enabled = enabled, onClick = click).apply {
                setCompoundDrawablesWithIntrinsicBounds(NavIcon(kind, if (CompanionLook.isBrisa) ACCENT else TEXT, dp(activity, 18)), null, null, null)
                compoundDrawablePadding = dp(activity, 4)
                setPadding(dp(activity, 10), dp(activity, 8), dp(activity, 8), dp(activity, 8))
            }
        val showClimate = classic && (!prefs.isRemoteActionHidden("climate") || !prefs.isRemoteActionHidden("climate_off"))
        if (showClimate) {
            addView(garageClimate(activity, prefs, cd, unit, canSend && !busy, onRefresh), lp(activity, top = 12))
        }
        val secButtons = listOf(
            "climate" to { shortcut(NavIcon.Kind.SNOW, tr("❄️ Clima 22 °C", "❄️ Climate 22 °C", "❄️ Klima 22 °C", "❄️ Clima 22 °C", "❄️ Clima 22 °C"), enabled = canSend && !busy) { sendOrder(activity, CompanionCloud.Order.CLIMATE_ON, 22, onRefresh) } },
            "climate_off" to { shortcut(NavIcon.Kind.POWER, tr("⛔ Apagar clima", "⛔ Climate off", "⛔ Klima aus", "⛔ Spegni clima", "⛔ Desligar clima"), enabled = canSend && !busy) { sendOrder(activity, CompanionCloud.Order.CLIMATE_OFF, 22, onRefresh) } },
            "defrost" to { shortcut(NavIcon.Kind.DEFROST, tr("🌫️ Desempañar", "🌫️ Defrost", "🌫️ Entfrosten", "🌫️ Sbrina", "🌫️ Desembaciar"), enabled = canSend && !busy) { sendOrder(activity, CompanionCloud.Order.DEFROST, 22, onRefresh) } },
            "find" to { shortcut(NavIcon.Kind.PIN, tr("📍 Localizar", "📍 Locate", "📍 Orten", "📍 Localizza", "📍 Localizar"), enabled = canSend && !busy) { sendOrder(activity, CompanionCloud.Order.FIND, 22, onRefresh) } },
            "cable" to { shortcut(NavIcon.Kind.PLUG, tr("🔌 Soltar cable", "🔌 Unlock cable", "🔌 Kabel lösen", "🔌 Sblocca cavo", "🔌 Soltar cabo"), enabled = canSend && !busy && !CompanionCloud.isT03(activity)) { sendWithConfirm(CompanionCloud.Order.CABLE_UNLOCK) } },
        ).filter { (k, _) -> !prefs.isRemoteActionHidden(k) }.filterNot { (k, _) -> classic && k in setOf("find", "climate", "climate_off") }.map { (_, b) -> b() } +
            listOf(shortcut(NavIcon.Kind.SETTINGS, tr("⚙️ Botones", "⚙️ Buttons", "⚙️ Tasten", "⚙️ Pulsanti", "⚙️ Botões")) {
                showCustomizeRemoteButtonsDialog(activity, onRefresh)
            })

        secButtons.chunked(2).forEachIndexed { idx, pair ->
            val r = if (pair.size == 2) row(activity, pair[0], pair[1]) else row(activity, pair[0])
            if (classic || idx > 0) r.setPadding(0, dp(activity, 8), 0, 0)
            addView(r)
        }

        // Pie de estado de comando (como «Listo para un comando nuevo»)
        val lastOrder = CompanionCarOrders.lastOrder(activity)
        val cmdStatus = when {
            busy -> tr("Enviando orden al coche…", "Sending command to the car…", "Sende Befehl ans Fahrzeug…", "Invio comando all'auto…", "A enviar comando…") to WARN
            !cloudReady -> tr("Configura la cuenta Leapmotor abajo para enviar órdenes", "Set up your Leapmotor account below to send commands", "Richte unten dein Leapmotor-Konto ein", "Configura l'account Leapmotor sotto", "Configura a tua conta abaixo", "请在下方设置零跑账号以发送指令") to WARN
            !canSend -> tr("Guarda el PIN del coche abajo para enviar órdenes", "Save your vehicle PIN below to send commands", "Speichere unten die Fahrzeug-PIN", "Salva il PIN dell'auto sotto", "Guarda o PIN do carro abaixo") to WARN
            lastOrder.isNotBlank() -> lastOrder to DIM
            else -> tr("Listo para un comando nuevo", "Ready for a new command", "Bereit für einen neuen Befehl", "Pronto per un nuovo comando", "Pronto para um novo comando") to OK
        }
        if (!classic || busy || !canSend || lastOrder.isNotBlank()) addView(text(activity, cmdStatus.first, 12f, cmdStatus.second, bold = cmdStatus.second == OK).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(activity, 12), 0, 0)
        })
    }

    // -------------------------------------------------------------------------
    // Última posición conocida — Minimapa bajo demanda (sin guardar ni loguear)
    // -------------------------------------------------------------------------

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildLastPositionCard(
        activity: Activity,
        cloudReady: Boolean,
        onRefresh: () -> Unit,
    ): LinearLayout = card(activity).apply {
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val pos = lastKnownPos
        val titleStr = if (pos != null && pos.dataMs > 0L) {
            tr(
                "ÚLTIMA POSICIÓN (${ago(pos.dataMs)})",
                "LAST POSITION (${ago(pos.dataMs)})",
                "LETZTE POSITION (${ago(pos.dataMs)})",
                "ULTIMA POSIZIONE (${ago(pos.dataMs)})",
                "ÚLTIMA POSIÇÃO (${ago(pos.dataMs)})",
            )
        } else {
            tr(
                "ÚLTIMA POSICIÓN CONOCIDA",
                "LAST KNOWN POSITION",
                "LETZTE BEKANNTE POSITION",
                "ULTIMA POSIZIONE NOTA",
                "ÚLTIMA POSIÇÃO CONHECIDA",
            )
        }
        header.addView(
            text(activity, titleStr, 12f, ACCENT, bold = true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        if (pos != null) {
            val coords = resolveSignedCoords(pos)
            header.addView(
                TextView(activity).apply {
                    text = tr("Abrir Maps →", "Open Maps →", "Maps öffnen →", "Apri Maps →", "Abrir Maps →")
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    setTextColor(ACCENT)
                    setPadding(dp(activity, 8), dp(activity, 4), dp(activity, 2), dp(activity, 4))
                    isClickable = true
                    setOnClickListener {
                        val uri = Uri.parse(String.format(Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f(Leapmotor)", coords.first, coords.second, coords.first, coords.second))
                        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                            .onFailure {
                                val web = Uri.parse(String.format(Locale.US, "https://www.openstreetmap.org/?mlat=%.6f&mlon=%.6f#map=16/%.6f/%.6f", coords.first, coords.second, coords.first, coords.second))
                                runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, web)) }
                            }
                    }
                },
            )
        }
        addView(header)

        if (pos != null) {
            val coords = resolveSignedCoords(pos)
            val key = String.format(Locale.US, "%.5f,%.5f", coords.first, coords.second)
            val mwv = obtainMapWebView(activity)
            (mwv.parent as? ViewGroup)?.removeView(mwv)
            if (mapLoadedKey != key) {
                mapLoadedKey = key
                mwv.loadDataWithBaseURL(
                    "https://www.openstreetmap.org/",
                    buildLeafletMapHtml(coords.first, coords.second),
                    "text/html",
                    "UTF-8",
                    null,
                )
            }
            val mapFrame = FrameLayout(activity).apply {
                background = rounded(activity, BG, dp(activity, 14), OUTLINE)
                layoutParams = lp(activity, top = 10).apply { height = dp(activity, 185) }
            }
            mapFrame.addView(mwv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(mapFrame)
        }

        if (mapError.isNotBlank()) {
            addView(text(activity, mapError, 12.5f, WARN).apply { setPadding(0, dp(activity, 8), 0, 0) })
        }

        val btnLabel = when {
            mapLoading -> tr("⏳ Consultando posición…", "⏳ Fetching location…", "⏳ Position wird geladen…", "⏳ Caricamento posizione…", "⏳ A obter localização…")
            pos != null -> tr("🔄 Actualizar posición", "🔄 Refresh position", "🔄 Position aktualisieren", "🔄 Aggiorna posizione", "🔄 Atualizar posição")
            else -> tr("📍 Ver última posición en el mapa", "📍 Show last position on map", "📍 Letzte Position auf Karte", "📍 Mostra ultima posizione", "📍 Ver última posição no mapa")
        }
        addView(
            pill(activity, btnLabel, primary = pos == null && cloudReady, enabled = cloudReady && !mapLoading) {
                mapLoading = true
                mapError = ""
                onRefresh()
                CompanionCloud.readPosition(activity) { res ->
                    mapLoading = false
                    res.onFailure { err ->
                        mapError = CompanionCloud.describe(err)
                    }.onSuccess { found ->
                        if (found == null) {
                            mapError = tr(
                                "El coche no ha enviado coordenadas GPS todavía.",
                                "The car has not reported GPS coordinates yet.",
                                "Das Fahrzeug hat noch keine GPS-Daten gesendet.",
                                "L'auto non ha ancora inviato coordinate GPS.",
                                "O carro ainda não enviou coordenadas GPS.",
                            )
                        } else {
                            lastKnownPos = found
                            mapError = ""
                        }
                    }
                    onRefresh()
                }
            },
            lp(activity, top = 10),
        )

        addView(hairline(activity, top = 12, bottom = 10))
        val memo = ParkingMemoStore.load(activity)
        if (memo == null) {
            addView(
                pill(
                    activity,
                    tr(
                        "🅿️ Guardar plaza / parquímetro",
                        "🅿️ Save parking spot / timer",
                        "🅿️ Parkplatz / Parkuhr speichern",
                        "🅿️ Salva posto / parcometro",
                        "🅿️ Guardar lugar / parquímetro",
                    ),
                ) {
                    showParkingMemoDialog(activity, null, onRefresh)
                },
            )
        } else {
            val nowMs = System.currentTimeMillis()
            val elapsedMin = ((nowMs - memo.parkedAtMs).coerceAtLeast(0L) / 60_000L).toInt()
            val rem = ParkingMemoStore.remainingMinutes(memo, nowMs)
            val memoCard = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(activity, SURFACE_DEEP, dp(activity, 14), if (rem != Int.MIN_VALUE && rem <= 10) WARN else OUTLINE)
                setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
            }
            val headText = if (memo.note.isNotBlank()) "🅿️ ${memo.note}" else tr("🅿️ Plaza guardada", "🅿️ Saved spot", "🅿️ Gespeicherter Platz", "🅿️ Posto salvato", "🅿️ Lugar guardado")
            memoCard.addView(text(activity, headText, 13.5f, TEXT, bold = true))
            val timerLine = when {
                rem == Int.MIN_VALUE -> tr(
                    "Aparcado hace $elapsedMin min",
                    "Parked $elapsedMin min ago",
                    "Vor $elapsedMin Min. geparkt",
                    "Parcheggiata $elapsedMin min fa",
                    "Estacionado há $elapsedMin min",
                )
                rem <= 0 -> tr(
                    "Aparcado hace $elapsedMin min · ⚠️ Tiempo agotado (${-rem} min)",
                    "Parked $elapsedMin min ago · ⚠️ Expired (${-rem} min)",
                    "Vor $elapsedMin Min. · ⚠️ Abgelaufen (${-rem} Min.)",
                    "Parcheggiata $elapsedMin min fa · ⚠️ Scaduto (${-rem} min)",
                    "Estacionado há $elapsedMin min · ⚠️ Esgotado (${-rem} min)",
                )
                else -> tr(
                    "Aparcado hace $elapsedMin min · ⏱️ Quedan $rem min",
                    "Parked $elapsedMin min ago · ⏱️ $rem min left",
                    "Vor $elapsedMin Min. · ⏱️ Noch $rem Min.",
                    "Parcheggiata $elapsedMin min fa · ⏱️ Mancano $rem min",
                    "Estacionado há $elapsedMin min · ⏱️ Faltam $rem min",
                )
            }
            memoCard.addView(text(activity, timerLine, 12f, if (rem != Int.MIN_VALUE && rem <= 10) WARN else DIM).apply {
                setPadding(0, dp(activity, 3), 0, dp(activity, 8))
            })
            val memoBtns = row(
                activity,
                pill(activity, tr("✏️ Editar", "✏️ Edit", "✏️ Bearbeiten", "✏️ Modifica", "✏️ Editar")) {
                    showParkingMemoDialog(activity, memo, onRefresh)
                },
                pill(activity, tr("✕ Borrar", "✕ Clear", "✕ Löschen", "✕ Cancella", "✕ Limpar")) {
                    ParkingMemoStore.clear(activity)
                    onRefresh()
                },
            )
            memoCard.addView(memoBtns)
            addView(memoCard)
        }
    }

    private fun showDepartureRoutineDialog(activity: Activity, onRefresh: () -> Unit) {
        val current = DepartureRoutineStore.load(activity)
        var enabled = current.enabled
        var weekdaysOnly = current.weekdaysOnly
        val hourEt = EditText(activity).apply {
            setText(String.format(Locale.US, "%02d", current.hour))
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextColor(TEXT)
            gravity = Gravity.CENTER
            background = rounded(activity, SURFACE_DEEP, dp(activity, 12), OUTLINE)
            setPadding(dp(activity, 10), dp(activity, 9), dp(activity, 10), dp(activity, 9))
        }
        val minEt = EditText(activity).apply {
            setText(String.format(Locale.US, "%02d", current.minute))
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextColor(TEXT)
            gravity = Gravity.CENTER
            background = rounded(activity, SURFACE_DEEP, dp(activity, 12), OUTLINE)
            setPadding(dp(activity, 10), dp(activity, 9), dp(activity, 10), dp(activity, 9))
        }

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(SURFACE)
                cornerRadius = dp(activity, 24).toFloat()
                setStroke(dp(activity, 1).coerceAtLeast(2), ACCENT)
            }
            setPadding(dp(activity, 20), dp(activity, 18), dp(activity, 20), dp(activity, 16))
        }
        root.addView(text(activity, tr("⏰ Rutina de salida", "⏰ Departure routine", "⏰ Abfahrtsroutine", "⏰ Routine di partenza", "⏰ Rotina de saída"), 17.5f, TEXT, bold = true))
        root.addView(text(activity, tr("Te avisa 15 min antes para pre-climatizar con 1 toque.", "Reminds you 15 min before to pre-climate in 1 tap.", "Erinnert dich 15 Min. vorher zum Vorklimatisieren.", "Ti avvisa 15 min prima per pre-climatizzare.", "Avisa 15 min antes para pré-climatizar num toque."), 12f, DIM).apply {
            setPadding(0, dp(activity, 3), 0, dp(activity, 12))
        })

        @SuppressLint("UseSwitchCompatOrMaterialCode")
        val enSwitch = Switch(activity).apply {
            isChecked = enabled
            text = tr("Activar recordatorio", "Enable reminder", "Erinnerung aktivieren", "Attiva promemoria", "Ativar lembrete")
            setTextColor(TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setOnCheckedChangeListener { _, isChecked -> enabled = isChecked }
        }
        root.addView(enSwitch)

        val presets = listOf(7 to 30, 7 to 45, 8 to 0, 8 to 30)
        val preRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = lp(activity, top = 10)
        }
        presets.forEachIndexed { idx, (hh, mm) ->
            val lbl = String.format(Locale.getDefault(), "%02d:%02d", hh, mm)
            val chip = TextView(activity).apply {
                text = lbl
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(TEXT)
                background = rounded(activity, SURFACE_TOP, dp(activity, 10), OUTLINE)
                setPadding(dp(activity, 6), dp(activity, 7), dp(activity, 6), dp(activity, 7))
                isClickable = true
                setOnClickListener {
                    hourEt.setText(String.format(Locale.US, "%02d", hh))
                    minEt.setText(String.format(Locale.US, "%02d", mm))
                    enSwitch.isChecked = true
                }
            }
            preRow.addView(chip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx < presets.lastIndex) rightMargin = dp(activity, 5)
            })
        }
        root.addView(preRow)

        val timeRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(activity, 10), 0, dp(activity, 10))
        }
        timeRow.addView(hourEt, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        timeRow.addView(text(activity, " : ", 18f, TEXT, bold = true))
        timeRow.addView(minEt, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(timeRow)

        val wdBtn = pill(activity, tr("Lunes a Viernes", "Mon–Fri", "Mo–Fr", "Lun–Ven", "Seg–Sex"), primary = weekdaysOnly) {}
        val allBtn = pill(activity, tr("Todos los días", "Every day", "Täglich", "Tutti i giorni", "Todos os dias"), primary = !weekdaysOnly) {}
        fun refreshDays() {
            wdBtn.background = rounded(activity, if (weekdaysOnly) ACCENT else SURFACE_TOP, dp(activity, 24), if (weekdaysOnly) ACCENT else OUTLINE)
            wdBtn.setTextColor(if (weekdaysOnly) ON_ACCENT else TEXT)
            allBtn.background = rounded(activity, if (!weekdaysOnly) ACCENT else SURFACE_TOP, dp(activity, 24), if (!weekdaysOnly) ACCENT else OUTLINE)
            allBtn.setTextColor(if (!weekdaysOnly) ON_ACCENT else TEXT)
        }
        wdBtn.setOnClickListener { weekdaysOnly = true; refreshDays() }
        allBtn.setOnClickListener { weekdaysOnly = false; refreshDays() }
        refreshDays()
        root.addView(row(activity, wdBtn, allBtn))

        val d = android.app.Dialog(activity)
        root.addView(
            row(
                activity,
                pill(activity, tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar")) { d.dismiss() },
                pill(activity, tr("Guardar", "Save", "Speichern", "Salva", "Guardar"), primary = true) {
                    val h = (hourEt.text?.toString()?.toIntOrNull() ?: current.hour).coerceIn(0, 23)
                    val m = (minEt.text?.toString()?.toIntOrNull() ?: current.minute).coerceIn(0, 59)
                    if (enabled && Build.VERSION.SDK_INT >= 33 &&
                        activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) {
                        activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 11)
                    }
                    DepartureRoutineStore.save(activity, DepartureRoutineStore.DepartureRoutine(enabled, h, m, weekdaysOnly))
                    d.dismiss()
                    onRefresh()
                },
            ).apply { setPadding(0, dp(activity, 14), 0, 0) },
        )
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        d.setContentView(root)
        d.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            val w = (activity.resources.displayMetrics.widthPixels * 0.90f).toInt().coerceAtMost(dp(activity, 420))
            setLayout(w, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.68f)
        }
        d.show()
    }

    private fun showParkingMemoDialog(
        activity: Activity,
        existing: ParkingMemoStore.ParkingMemo?,
        onRefresh: () -> Unit,
    ) {
        val noteEt = EditText(activity).apply {
            setText(existing?.note.orEmpty())
            hint = tr(
                "Ej. Planta -2 · Columna B14",
                "e.g. Level -2 · Bay B14",
                "z. B. Ebene -2 · Platz B14",
                "Es. Piano -2 · Colonna B14",
                "Ex. Piso -2 · Lugar B14",
            )
            setTextColor(TEXT)
            setHintTextColor(FAINT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            background = rounded(activity, SURFACE_DEEP, dp(activity, 12), OUTLINE)
            setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
        }
        var selectedMin = existing?.durationMin ?: 0
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(SURFACE)
                cornerRadius = dp(activity, 24).toFloat()
                setStroke(dp(activity, 1).coerceAtLeast(2), ACCENT)
            }
            setPadding(dp(activity, 20), dp(activity, 18), dp(activity, 20), dp(activity, 16))
        }
        root.addView(text(activity, tr("🅿️ Dónde aparqué", "🅿️ Parking spot & timer", "🅿️ Parkplatz & Parkuhr", "🅿️ Dove ho parcheggiato", "🅿️ Onde estacionei"), 17.5f, TEXT, bold = true))
        root.addView(noteEt, lp(activity, top = 10))

        val quickSpots = listOf(
            tr("Planta -1", "Level -1", "Ebene -1", "Piano -1", "Piso -1"),
            tr("Planta -2", "Level -2", "Ebene -2", "Piano -2", "Piso -2"),
            tr("Planta -3", "Level -3", "Ebene -3", "Piano -3", "Piso -3"),
            tr("Exterior", "Street", "Außen", "Esterno", "Exterior"),
        )
        val spotRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = lp(activity, top = 8)
        }
        quickSpots.forEachIndexed { idx, lbl ->
            val chip = TextView(activity).apply {
                text = lbl
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(TEXT)
                background = rounded(activity, SURFACE_TOP, dp(activity, 10), OUTLINE)
                setPadding(dp(activity, 8), dp(activity, 6), dp(activity, 8), dp(activity, 6))
                isClickable = true
                setOnClickListener { noteEt.setText(lbl) }
            }
            spotRow.addView(chip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx < quickSpots.lastIndex) rightMargin = dp(activity, 6)
            })
        }
        root.addView(spotRow)

        root.addView(text(activity, tr("PARQUÍMETRO (aviso 10 min antes)", "TIMER ALERT (10 min before)", "PARKUHR (Hinweis 10 Min. vorher)", "PARCOMETRO (avviso 10 min prima)", "PARQUÍMETRO (aviso 10 min antes)"), 11f, FAINT, bold = true).apply {
            setPadding(0, dp(activity, 12), 0, dp(activity, 6))
        })
        val durations = listOf(0, 30, 60, 120, 180)
        val durLabels = listOf(
            tr("Sin aviso", "None", "Kein", "No", "Sem"),
            "30m",
            "1h",
            "2h",
            "3h",
        )
        val durRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val durViews = ArrayList<TextView>(durations.size)
        fun refreshDurChips() {
            durViews.forEachIndexed { idx, tv ->
                val sel = durations[idx] == selectedMin
                tv.setTextColor(if (sel) ON_ACCENT else DIM)
                tv.background = rounded(activity, if (sel) ACCENT else SURFACE_TOP, dp(activity, 10), if (sel) ACCENT else OUTLINE)
            }
        }
        durations.forEachIndexed { idx, mins ->
            val chip = TextView(activity).apply {
                text = durLabels[idx]
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setPadding(dp(activity, 6), dp(activity, 7), dp(activity, 6), dp(activity, 7))
                isClickable = true
                setOnClickListener {
                    selectedMin = mins
                    refreshDurChips()
                }
            }
            durViews += chip
            durRow.addView(chip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx < durations.lastIndex) rightMargin = dp(activity, 5)
            })
        }
        refreshDurChips()
        root.addView(durRow)

        val d = android.app.Dialog(activity)
        root.addView(
            row(
                activity,
                pill(activity, tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar")) { d.dismiss() },
                pill(activity, tr("Guardar", "Save", "Speichern", "Salva", "Guardar"), primary = true) {
                    ParkingMemoStore.save(activity, noteEt.text?.toString().orEmpty(), selectedMin)
                    d.dismiss()
                    onRefresh()
                },
            ).apply { setPadding(0, dp(activity, 14), 0, 0) },
        )
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        d.setContentView(root)
        d.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            val w = (activity.resources.displayMetrics.widthPixels * 0.90f).toInt().coerceAtMost(dp(activity, 420))
            setLayout(w, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.68f)
        }
        d.show()
    }

    private fun resolveSignedCoords(pos: CompanionCloud.CarPosition): Pair<Double, Double> {
        if (pos.signed) return pos.lat to pos.lon
        val tz = TimeZone.getDefault().id.lowercase(Locale.ROOT)
        val latHint = if (tz.contains("america/argentina") || tz.contains("australia") || tz.contains("pacific/auckland")) -34.0 else 40.4
        val lonHint = if (tz.contains("madrid") || tz.contains("lisbon") || tz.contains("london") || tz.contains("dublin") || tz.contains("america/")) -3.7 else 10.0
        val near = pos.near(latHint, lonHint)
        return near[0] to near[1]
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun obtainMapWebView(activity: Activity): WebView {
        mapWebView?.let { if (it.context === activity) return it }
        val wv = WebView(activity).apply {
            setBackgroundColor(BG)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
        }
        mapWebView = wv
        return wv
    }

    private fun buildLeafletMapHtml(lat: Double, lon: Double): String {
        val latS = String.format(Locale.US, "%.6f", lat)
        val lonS = String.format(Locale.US, "%.6f", lon)
        return """
            <!doctype html>
            <html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
            <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css"/>
            <style>html,body,#m{margin:0;padding:0;width:100%;height:100%;background:#0a0e14;font-family:sans-serif;}</style>
            </head><body><div id="m"></div>
            <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
            <script>
              if(window.L){
                var map=L.map('m',{zoomControl:true,attributionControl:false}).setView([$latS,$lonS],15);
                L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png',{maxZoom:19}).addTo(map);
                L.circleMarker([$latS,$lonS],{radius:9,color:'#00E5C7',weight:3,fillColor:'#4CFF9F',fillOpacity:0.95}).addTo(map);
              }else{
                document.getElementById('m').innerHTML='<div style="color:#a3b3c2;padding:18px;text-align:center">Lat $latS · Lon $lonS</div>';
              }
            </script></body></html>
        """.trimIndent()
    }

    // -------------------------------------------------------------------------
    // Diálogos: cambio rápido de vehículo, ventanillas, TPMS 4 ruedas
    // -------------------------------------------------------------------------

    private fun showQuickVehicleSwitcherDialog(
        activity: Activity,
        prefs: CompanionPrefs,
        curSpec: LeapmotorVehicleCatalog.VehicleSpec,
        curVinTail: String,
        onRefresh: () -> Unit,
    ) {
        val d = android.app.Dialog(activity)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(SURFACE)
                cornerRadius = dp(activity, 24).toFloat()
                setStroke(dp(activity, 1).coerceAtLeast(2), ACCENT)
            }
            setPadding(dp(activity, 20), dp(activity, 18), dp(activity, 20), dp(activity, 14))
        }
        root.addView(text(
            activity,
            tr("🚗 Elegir vehículo", "🚗 Switch vehicle", "🚗 Fahrzeug wechseln", "🚗 Cambia veicolo", "🚗 Escolher veículo"),
            18f, TEXT, bold = true,
        ))
        val loadingView = text(
            activity,
            tr("Cargando garaje de tu cuenta…", "Loading garage from your account…", "Lade Fahrzeuge aus deinem Konto…", "Caricamento garage dal tuo account…", "A carregar garagem…"),
            12.5f, DIM,
        ).apply { setPadding(0, dp(activity, 6), 0, dp(activity, 10)) }
        root.addView(loadingView)

        val listCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        root.addView(listCol)

        root.addView(
            pill(activity, tr("📘 Ficha técnica y batería (${curSpec.name})", "📘 Tech specs & battery (${curSpec.name})", "📘 Technische Daten (${curSpec.name})", "📘 Scheda tecnica (${curSpec.name})", "📘 Ficha técnica (${curSpec.name})")) {
                d.dismiss()
                showVehicleCatalogDialog(activity, prefs, curSpec, onRefresh)
            },
            lp(activity, top = 12),
        )
        root.addView(
            TextView(activity).apply {
                text = tr("Cerrar", "Close", "Schließen", "Chiudi", "Fechar")
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(DIM)
                setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 4))
                setOnClickListener { d.dismiss() }
            },
            lp(activity, top = 4),
        )

        CompanionCloud.vehicles { res ->
            if (!d.isShowing || activity.isFinishing) return@vehicles
            res.onFailure { err ->
                loadingView.text = CompanionCloud.describe(err)
                loadingView.setTextColor(WARN)
            }.onSuccess { cars ->
                if (cars.isEmpty()) {
                    loadingView.text = tr("No hay vehículos en la cuenta.", "No vehicles found.", "Keine Fahrzeuge gefunden.", "Nessun veicolo trovato.", "Sem veículos.")
                    return@onSuccess
                }
                loadingView.visibility = View.GONE
                val activeVin = CompanionCloud.activeVin(activity)
                cars.forEachIndexed { idx, v ->
                    val isCurrent = v.vin == activeVin || (activeVin.isBlank() && curVinTail.endsWith(v.vin.takeLast(4)))
                    val rowBtn = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = rounded(activity, if (isCurrent) CompanionLook.c.accentSoft else SURFACE_TOP, dp(activity, 14), if (isCurrent) ACCENT else OUTLINE)
                        setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12))
                        setOnClickListener {
                            d.dismiss()
                            if (!isCurrent) {
                                // Resetea el perfil manual si estaba en modo auto o al cambiar de familia
                                prefs.vehicleProfileId = ""
                                CompanionCloud.chooseVehicle(v) { chRes ->
                                    chRes.onFailure { e ->
                                        Toast.makeText(activity, CompanionCloud.describe(e), Toast.LENGTH_LONG).show()
                                    }
                                    onRefresh()
                                }
                            }
                        }
                    }
                    rowBtn.addView(
                        text(activity, v.label, 14.5f, if (isCurrent) ACCENT else TEXT, bold = true),
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    rowBtn.addView(text(activity, if (isCurrent) "●" else "○", 15f, if (isCurrent) ACCENT else FAINT, bold = true))
                    listCol.addView(rowBtn, lp(activity, top = if (idx > 0) 8 else 2))
                }
            }
        }

        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        d.setContentView(root)
        d.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            val w = (activity.resources.displayMetrics.widthPixels * 0.90f).toInt().coerceAtMost(dp(activity, 420))
            setLayout(w, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.68f)
        }
        d.show()
    }

    private fun showWindowsDialog(activity: Activity, onChoose: (CompanionCloud.Order, Int) -> Unit) {
        val d = android.app.Dialog(activity)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(SURFACE)
                cornerRadius = dp(activity, 24).toFloat()
                setStroke(dp(activity, 1).coerceAtLeast(2), ACCENT)
            }
            setPadding(dp(activity, 22), dp(activity, 20), dp(activity, 22), dp(activity, 16))
        }
        root.addView(text(activity, tr("🪟 Ventanillas", "🪟 Windows", "🪟 Fenster", "🪟 Finestrini", "🪟 Vidros"), 18.5f, TEXT, bold = true))
        root.addView(text(
            activity,
            tr(
                "Elige cuánto bajar las ventanillas o ciérralas. El coche solo admite estos pasos.",
                "Choose how far to lower the windows, or close them. The car only takes these steps.",
                "Wähle, wie weit die Fenster öffnen, oder schließe sie. Das Auto kennt nur diese Stufen.",
                "Scegli quanto abbassare i finestrini, o chiudili. L'auto accetta solo questi livelli.",
                "Escolhe quanto abrir os vidros, ou fecha-os. O carro só aceita estes níveis.",
            ),
            13f, DIM,
        ).apply { setPadding(0, dp(activity, 6), 0, dp(activity, 14)) })
        root.addView(pill(activity, tr("🌬️ Ventilar (~20 %)", "🌬️ Vent (~20 %)", "🌬️ Lüften (~20 %)", "🌬️ Arieggia (~20 %)", "🌬️ Ventilar (~20 %)"), primary = true) {
            d.dismiss()
            onChoose(CompanionCloud.Order.WINDOWS_OPEN, 20)
        })
        root.addView(pill(activity, tr("↕️ A la mitad (~50 %)", "↕️ Halfway (~50 %)", "↕️ Halb (~50 %)", "↕️ A metà (~50 %)", "↕️ A meio (~50 %)")) {
            d.dismiss()
            onChoose(CompanionCloud.Order.WINDOWS_OPEN, 50)
        }, lp(activity, top = 8))
        root.addView(pill(activity, tr("⬇️ Del todo (100 %)", "⬇️ Fully (100 %)", "⬇️ Ganz (100 %)", "⬇️ Del tutto (100 %)", "⬇️ Por completo (100 %)")) {
            d.dismiss()
            onChoose(CompanionCloud.Order.WINDOWS_OPEN, 100)
        }, lp(activity, top = 8))
        root.addView(pill(activity, tr("⬆️ Cerrar ventanillas", "⬆️ Close windows", "⬆️ Fenster schließen", "⬆️ Chiudi finestrini", "⬆️ Fechar vidros")) {
            d.dismiss()
            onChoose(CompanionCloud.Order.WINDOWS_CLOSE, 0)
        }, lp(activity, top = 8))
        root.addView(TextView(activity).apply {
            text = tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar")
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(DIM)
            setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 6))
            setOnClickListener { d.dismiss() }
        }, lp(activity, top = 6))

        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        d.setContentView(root)
        d.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            val w = (activity.resources.displayMetrics.widthPixels * 0.90f).toInt().coerceAtMost(dp(activity, 420))
            setLayout(w, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.68f)
        }
        d.show()
    }

    private fun showTyreDetailDialog(
        activity: Activity,
        cd: CompanionCloud.CarData?,
        spec: LeapmotorVehicleCatalog.VehicleSpec,
    ) {
        val tags = arrayOf(
            tr("Delantera izq.", "Front left", "Vorne links", "Ant. sin.", "Diant. esq."),
            tr("Delantera der.", "Front right", "Vorne rechts", "Ant. des.", "Diant. dir."),
            tr("Trasera izq.", "Rear left", "Hinten links", "Post. sin.", "Tras. esq."),
            tr("Trasera der.", "Rear right", "Hinten rechts", "Post. des.", "Tras. dir."),
        )
        val normalText = if (spec.tyreBarFrontCold == spec.tyreBarRearCold) {
            tr(
                String.format(Locale.getDefault(), "Normal: %.1f bar (4 ruedas)", spec.tyreBarFrontCold),
                String.format(Locale.getDefault(), "Normal: %.1f bar (all 4 wheels)", spec.tyreBarFrontCold),
                String.format(Locale.getDefault(), "Normal: %.1f bar (alle 4 Räder)", spec.tyreBarFrontCold),
                String.format(Locale.getDefault(), "Normale: %.1f bar (4 ruote)", spec.tyreBarFrontCold),
                String.format(Locale.getDefault(), "Normal: %.1f bar (4 rodas)", spec.tyreBarFrontCold),
            )
        } else {
            tr(
                String.format(Locale.getDefault(), "Normal: Del. %.1f bar · Tras. %.1f bar", spec.tyreBarFrontCold, spec.tyreBarRearCold),
                String.format(Locale.getDefault(), "Normal: Front %.1f bar · Rear %.1f bar", spec.tyreBarFrontCold, spec.tyreBarRearCold),
                String.format(Locale.getDefault(), "Normal: Vorne %.1f bar · Hinten %.1f bar", spec.tyreBarFrontCold, spec.tyreBarRearCold),
                String.format(Locale.getDefault(), "Normale: Ant. %.1f bar · Post. %.1f bar", spec.tyreBarFrontCold, spec.tyreBarRearCold),
                String.format(Locale.getDefault(), "Normal: Diant. %.1f bar · Tras. %.1f bar", spec.tyreBarFrontCold, spec.tyreBarRearCold),
            )
        }
        val loadedText = if (spec.tyreBarFrontLoaded == spec.tyreBarRearLoaded) {
            tr(
                String.format(Locale.getDefault(), "Plena carga: %.1f bar", spec.tyreBarFrontLoaded),
                String.format(Locale.getDefault(), "Full load: %.1f bar", spec.tyreBarFrontLoaded),
                String.format(Locale.getDefault(), "Volllast: %.1f bar", spec.tyreBarFrontLoaded),
                String.format(Locale.getDefault(), "Pieno carico: %.1f bar", spec.tyreBarFrontLoaded),
                String.format(Locale.getDefault(), "Carga máxima: %.1f bar", spec.tyreBarFrontLoaded),
            )
        } else {
            tr(
                String.format(Locale.getDefault(), "Plena carga: Del. %.1f bar · Tras. %.1f bar", spec.tyreBarFrontLoaded, spec.tyreBarRearLoaded),
                String.format(Locale.getDefault(), "Full load: Front %.1f bar · Rear %.1f bar", spec.tyreBarFrontLoaded, spec.tyreBarRearLoaded),
                String.format(Locale.getDefault(), "Volllast: Vorne %.1f bar · Hinten %.1f bar", spec.tyreBarFrontLoaded, spec.tyreBarRearLoaded),
                String.format(Locale.getDefault(), "Pieno carico: Ant. %.1f bar · Post. %.1f bar", spec.tyreBarFrontLoaded, spec.tyreBarRearLoaded),
                String.format(Locale.getDefault(), "Carga máxima: Diant. %.1f bar · Tras. %.1f bar", spec.tyreBarFrontLoaded, spec.tyreBarRearLoaded),
            )
        }

        val d = android.app.Dialog(activity)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(SURFACE)
                cornerRadius = dp(activity, 24).toFloat()
                setStroke(dp(activity, 1).coerceAtLeast(2), ACCENT)
            }
            setPadding(dp(activity, 22), dp(activity, 20), dp(activity, 22), dp(activity, 16))
        }
        root.addView(text(activity, tr("🛞 Presión de los neumáticos", "🛞 Tyre pressures", "🛞 Reifendruck", "🛞 Pressione pneumatici", "🛞 Pressão dos pneus"), 18f, TEXT, bold = true))
        val subText = if (spec.tyres.isNotBlank()) "${spec.name} · ${spec.tyres}" else spec.name
        root.addView(text(activity, subText, 12f, DIM).apply { setPadding(0, dp(activity, 3), 0, dp(activity, 10)) })

        val recBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(activity, SURFACE_DEEP, dp(activity, 14), OUTLINE)
            setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
        }
        recBox.addView(text(activity, tr("PRESIÓN RECOMENDADA (EN FRÍO)", "RECOMMENDED COLD PRESSURE", "EMPFOHLENER KALTDRUCK", "PRESSIONE CONSIGLIATA (A FREDDO)", "PRESSÃO RECOMENDADA (A FRIO)"), 10.5f, ACCENT, bold = true))
        recBox.addView(text(activity, normalText, 13f, TEXT, bold = true).apply { setPadding(0, dp(activity, 4), 0, 0) })
        recBox.addView(text(activity, loadedText, 12.5f, DIM).apply { setPadding(0, dp(activity, 2), 0, 0) })
        recBox.addView(
            text(
                activity,
                tr(
                    "Medir en frío · Comprueba la pegatina del pilar B de tu puerta.",
                    "Measure cold · Check the B-pillar sticker inside your door.",
                    "Kalt messen · Prüfe den Aufkleber an der B-Säule.",
                    "Misura a freddo · Controlla l'adesivo sul montante B.",
                    "Medir a frio · Confirma o autocolante no pilar B da porta.",
                ),
                11f, FAINT,
            ).apply { setPadding(0, dp(activity, 4), 0, 0) },
        )
        root.addView(recBox, lp(activity).apply { bottomMargin = dp(activity, 10) })

        for (i in 0..3) {
            val bar = cd?.tyreBars?.getOrNull(i) ?: Double.NaN
            val tpmsWarn = cd?.tyreWarn?.getOrNull(i) == true
            val dev = spec.tyreDeviationState(bar, i)
            val rec = spec.recommendedTyreBar(i)
            val actualStr = if (bar.isNaN()) "—" else String.format(Locale.getDefault(), "%.2f bar", bar)
            val targetStr = String.format(Locale.getDefault(), "rec. %.1f", rec)
            val (badge, col) = when {
                bar.isNaN() -> "—" to DIM
                dev < 0 -> tr("⚠️ Baja ($targetStr)", "⚠️ Low ($targetStr)", "⚠️ Niedrig ($targetStr)", "⚠️ Bassa ($targetStr)", "⚠️ Baixa ($targetStr)") to WARN
                dev > 0 -> tr("⚠️ Alta ($targetStr)", "⚠️ High ($targetStr)", "⚠️ Hoch ($targetStr)", "⚠️ Alta ($targetStr)", "⚠️ Alta ($targetStr)") to WARN
                tpmsWarn -> tr("⚠️ TPMS ($targetStr)", "⚠️ TPMS ($targetStr)", "⚠️ TPMS ($targetStr)", "⚠️ TPMS ($targetStr)", "⚠️ TPMS ($targetStr)") to WARN
                else -> tr("✓ OK ($targetStr)", "✓ OK ($targetStr)", "✓ OK ($targetStr)", "✓ OK ($targetStr)", "✓ OK ($targetStr)") to OK
            }
            val rowLine = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(activity, 2), dp(activity, 4), dp(activity, 2), dp(activity, 4))
                addView(text(activity, tags[i], 13f, DIM), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(text(activity, "$actualStr  $badge", 13f, col, bold = true))
            }
            root.addView(rowLine)
        }

        root.addView(pill(activity, tr("Cerrar", "Close", "Schließen", "Chiudi", "Fechar"), primary = true) { d.dismiss() }, lp(activity, top = 12))
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        d.setContentView(root)
        d.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            val w = (activity.resources.displayMetrics.widthPixels * 0.90f).toInt().coerceAtMost(dp(activity, 420))
            setLayout(w, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.68f)
        }
        d.show()
    }

    // -------------------------------------------------------------------------
    // Carga en directo y órdenes remotas
    // -------------------------------------------------------------------------

    /** Live-charge parts that [buildHeroTelemetryCard] places around its battery bar and target selector. */
    private class ChargingSection(
        val borderColor: Int,
        val header: LinearLayout,
        val details: List<View>,
        val footer: List<View>,
        val onTargetChange: (Int) -> Unit,
    )

    private fun buildChargingSection(
        activity: Activity,
        cd: CompanionCloud.CarData?,
        unit: UnitTelemetry.Data?,
        cloud: CompanionCloud.Snapshot,
        onRefresh: () -> Unit,
    ): ChargingSection? {
        val chg = ChargingUiFormatter.resolve(cd, unit)
        val ready = cloud.state !in setOf(
            CompanionCloud.State.NO_CERT, CompanionCloud.State.NO_ACCOUNT,
            CompanionCloud.State.NEEDS_VEHICLE, CompanionCloud.State.EXPIRED,
        )
        val canSend = ready && cloud.hasPin
        if (chg.phase == ChargingUiFormatter.Phase.UNPLUGGED) return null

        val borderColor = if (chg.phase == ChargingUiFormatter.Phase.PLUGGED_PAUSED) WARN else OK

        // Header: "⚡ CARGANDO CA · hace 31 s"
        val topRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(activity, 10))
        }
        val badgeText = when (chg.phase) {
            ChargingUiFormatter.Phase.CHARGING_DC -> tr(
                "⚡ CARGANDO CC · RÁPIDA",
                "⚡ DC FAST CHARGING",
                "⚡ DC-SCHNELLLADEN",
                "⚡ RICARICA RAPIDA DC",
                "⚡ CARREGAMENTO RÁPIDO CC",
            )
            ChargingUiFormatter.Phase.CHARGING_AC -> tr(
                "⚡ CARGANDO CA",
                "⚡ AC CHARGING",
                "⚡ AC-LADEN",
                "⚡ RICARICA CA",
                "⚡ CARREGAMENTO CA",
            )
            ChargingUiFormatter.Phase.COMPLETED -> tr(
                "✅ CARGA COMPLETADA",
                "✅ CHARGING COMPLETE",
                "✅ LADEVORGANG BEENDET",
                "✅ RICARICA COMPLETATA",
                "✅ CARREGAMENTO CONCLUÍDO",
            )
            ChargingUiFormatter.Phase.PLUGGED_PAUSED -> tr(
                "🔌 CABLE CONECTADO · EN ESPERA",
                "🔌 PLUGGED IN · PAUSED",
                "🔌 ANGESTECKT · PAUSIERT",
                "🔌 CAVO COLLEGATO · IN PAUSA",
                "🔌 CABO LIGADO · EM PAUSA",
            )
            ChargingUiFormatter.Phase.UNPLUGGED -> ""
        }
        val ts = chg.updatedAtMs.takeIf { it > 0L } ?: cloud.fetchedAtMs
        if (CompanionLook.home == CompanionLook.HOME_CLASSIC) {
            topRow.setPadding(0, 0, 0, 0)
            topRow.minimumHeight = dp(activity, 52)
            topRow.addView(icon(activity, NavIcon.Kind.PLUG, ACCENT, 22).apply {
                scaleType = ImageView.ScaleType.CENTER
            }, LinearLayout.LayoutParams(dp(activity, 34), dp(activity, 42)))
            val summary = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(activity, 6), dp(activity, 3), 0, dp(activity, 3))
                val title = badgeText.dropWhile { !it.isLetterOrDigit() }
                    .lowercase(Locale.getDefault()).replaceFirstChar { it.titlecase(Locale.getDefault()) }
                    .replace(Regex("""\b(ca|cc|ac|dc)\b""")) { it.value.uppercase(Locale.ROOT) }
                addView(text(activity, title, 14f, TEXT, true))
                val info = listOf(ChargingUiFormatter.formatPowerKw(chg.powerKw),
                    ChargingUiFormatter.formatDurationMin(chg.remainMin),
                    if (ts > 0L) ago(ts) else "").filter { it.isNotBlank() }
                if (info.isNotEmpty()) addView(text(activity, info.joinToString("  ·  "), 12f, DIM))
            }
            topRow.addView(summary, LinearLayout.LayoutParams(0, -2, 1f))
        } else {
            topRow.addView(text(activity, badgeText, 12.5f, borderColor, bold = true),
                LinearLayout.LayoutParams(0, -2, 1f))
            if (ts > 0L) topRow.addView(text(activity, ago(ts), 11.5f, FAINT))
        }

        // Details under the battery bar: "2,4 kW · 713 V · 3,4 A" + time left.
        val details = ArrayList<View>()
        val kwStr = ChargingUiFormatter.formatPowerKw(chg.powerKw)
        val vaStr = ChargingUiFormatter.formatVoltsAmps(chg.voltageV, chg.currentA)
        if (kwStr.isNotEmpty() || vaStr.isNotEmpty()) {
            details += LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.BOTTOM
                setPadding(0, dp(activity, 8), 0, 0)
                if (kwStr.isNotEmpty()) addView(text(activity, kwStr, 22f, TEXT, bold = true))
                if (vaStr.isNotEmpty()) {
                    addView(text(activity, if (kwStr.isNotEmpty()) "  ·  $vaStr" else vaStr, 12.5f, DIM).apply {
                        setPadding(0, 0, 0, dp(activity, 3))
                    })
                }
            }
        }
        val durStr = ChargingUiFormatter.formatDurationMin(chg.remainMin)
        val etaStr = ChargingUiFormatter.formatEtaClock(chg.remainMin, System.currentTimeMillis())
        val statusDetail = when {
            durStr.isNotEmpty() && etaStr.isNotEmpty() -> tr(
                "⏱️ $durStr restantes · Fin aprox. $etaStr",
                "⏱️ $durStr left · Est. done $etaStr",
                "⏱️ Noch $durStr · Fertig ca. $etaStr",
                "⏱️ $durStr rimanenti · Fine circa $etaStr",
                "⏱️ $durStr restantes · Fim aprox. $etaStr",
            )
            durStr.isNotEmpty() -> tr(
                "⏱️ $durStr restantes",
                "⏱️ $durStr left",
                "⏱️ Noch $durStr",
                "⏱️ $durStr rimanenti",
                "⏱️ $durStr restantes",
            )
            chg.phase == ChargingUiFormatter.Phase.COMPLETED -> tr(
                "Batería lista: puedes desbloquear y retirar el cable.",
                "Battery ready: you can unlock and unplug the cable.",
                "Batterie fertig: Du kannst das Ladekabel jetzt entriegeln.",
                "Batteria pronta: puoi sbloccare e scollegare il cavo.",
                "Bateria pronta: podes destrancar e retirar o cabo.",
            )
            chg.phase == ChargingUiFormatter.Phase.PLUGGED_PAUSED -> tr(
                "Sin flujo de potencia activo en este momento.",
                "No active charging power flowing right now.",
                "Derzeit fließt keine Ladeleistung.",
                "Nessuna potenza di ricarica attiva in questo momento.",
                "Sem potência de carregamento ativa neste momento.",
            )
            else -> tr(
                "Leyendo tiempo restante desde el BMS…",
                "Reading remaining time from BMS…",
                "Lese verbleibende Ladezeit vom BMS…",
                "Lettura tempo rimanente dal BMS…",
                "A ler tempo restante do BMS…",
            )
        }
        details += text(activity, statusDetail, 13f, TEXT).apply { setPadding(0, dp(activity, 4), 0, 0) }

        // Footer under the target selector: cost to reach the target + cable / refresh buttons.
        val prefs = CompanionPrefs(activity)
        val cloudStore = runCatching { com.headqlink.unit.companion.cloud.CarCloudStore(activity) }.getOrNull()
        val spec = LeapmotorVehicleCatalog.resolveEffective(prefs.vehicleProfileId, cloudStore?.carType(), cloudStore?.profile())
        val pricing = LeapCompanionHub.loadEnergyPricing(activity)
        val targetPct = prefs.chargeTargetPct
        val estTv = text(activity, "", 11.5f, DIM)
        fun updateChargeEst(pct: Int) {
            val est = ChargeSessionJournal.estimateToTarget(chg.socPct, pct, spec.nominalKwh, pricing.homeElecEurKwh, pricing.dcFastElecEurKwh)
            if (est == null) {
                estTv.visibility = View.GONE
                return
            }
            estTv.visibility = View.VISIBLE
            if (est.missingPct <= 0.1) {
                estTv.text = tr("🎯 Objetivo del $pct % alcanzado", "🎯 $pct% target reached", "🎯 Ladeziel $pct % erreicht", "🎯 Obiettivo $pct% raggiunto", "🎯 Alvo dos $pct % atingido")
                estTv.setTextColor(OK)
            } else {
                estTv.text = CompanionUnits.cur(String.format(
                    Locale.getDefault(),
                    tr(
                        "Hasta %d %%: +%.1f kWh · ~%.2f € casa / ~%.2f € CC",
                        "To %d%%: +%.1f kWh · ~%.2f € home / ~%.2f € DC",
                        "Bis %d %%: +%.1f kWh · ~%.2f € Haus / ~%.2f € DC",
                        "Fino al %d%%: +%.1f kWh · ~%.2f € casa / ~%.2f € DC",
                        "Até %d %%: +%.1f kWh · ~%.2f € casa / ~%.2f € CC",
                    ),
                    pct, est.missingKwh, est.homeCostEur, est.dcCostEur,
                ))
                estTv.setTextColor(DIM)
            }
        }
        updateChargeEst(targetPct)

        val canCable = canSend && !busy && !CompanionCloud.isT03(activity)
        val btnUnlockCable = pill(
            activity,
            tr("🔌 Desbloquear cable", "🔌 Unlock cable", "🔌 Kabel entriegeln", "🔌 Sblocca cavo", "🔌 Soltar cabo"),
            primary = canCable,
            enabled = canCable,
        ) {
            showStyledConfirmDialog(
                activity = activity,
                title = CompanionCloud.orderLabel(CompanionCloud.Order.CABLE_UNLOCK),
                message = tr(
                    "Se detendrá la carga si estaba activa y se liberará el conector del cargador.",
                    "Charging will stop if active and the charging connector will unlock.",
                    "Der Ladevorgang wird gestoppt und das Ladekabel entriegelt.",
                    "La ricarica verrà interrotta e il connettore di ricarica sarà sbloccato.",
                    "O carregamento será parado e o cabo será libertado.",
                ),
                confirmLabel = tr("Soltar cable", "Unlock", "Entriegeln", "Sblocca", "Soltar"),
            ) {
                sendOrder(activity, CompanionCloud.Order.CABLE_UNLOCK, 22, onRefresh)
            }
        }
        val btnRefreshCharge = pill(
            activity,
            tr("🔄 Actualizar", "🔄 Refresh", "🔄 Aktualisieren", "🔄 Aggiorna", "🔄 Atualizar"),
            enabled = !CompanionCloud.unitIsMaster,
        ) {
            CompanionCloud.readNow { ok ->
                Toast.makeText(
                    activity,
                    if (ok) tr("✓ Carga actualizada", "✓ Charge status updated", "✓ Ladestatus aktualisiert", "✓ Stato ricarica aggiornato", "✓ Carregamento atualizado")
                    else CompanionCloud.current.message,
                    Toast.LENGTH_SHORT,
                ).show()
                onRefresh()
            }
        }
        val buttons = row(activity, btnUnlockCable, btnRefreshCharge).apply {
            setPadding(0, dp(activity, 10), 0, dp(activity, 4))
        }

        return ChargingSection(
            borderColor = borderColor,
            header = topRow,
            details = details,
            footer = listOf(estTv, buttons),
            onTargetChange = { pct -> updateChargeEst(pct) },
        )
    }

    private fun sendOrder(
        activity: Activity,
        o: CompanionCloud.Order,
        temp: Int,
        onRefresh: () -> Unit,
        openPct: Int = CompanionCloud.WINDOW_VENT_PCT,
    ) {
        PinGate.run(
            activity,
            onDenied = {
                Toast.makeText(activity, "✗ ${CompanionCloud.orderLabel(o, temp, openPct = openPct)}: ${CompanionCloud.pinLockedMessage()}", Toast.LENGTH_LONG).show()
            },
        ) { sendOrderNow(activity, o, temp, onRefresh, openPct) }
    }

    private fun sendOrderNow(
        activity: Activity,
        o: CompanionCloud.Order,
        temp: Int,
        onRefresh: () -> Unit,
        openPct: Int = CompanionCloud.WINDOW_VENT_PCT,
    ) {
        busy = true
        onRefresh()
        kotlin.concurrent.thread(name = "mycar-order", isDaemon = true) {
            val label = CompanionCloud.orderLabel(o, temp, openPct = openPct)
            val r = runCatching {
                CompanionCarOrders.sendBlocking(activity, o, temp, openPct = openPct)
            }
            val msg = r.fold(
                onSuccess = { ok ->
                    if (ok) {
                        tr(
                            "✓ $label: confirmado por el coche",
                            "✓ $label: confirmed by the car",
                            "✓ $label: vom Fahrzeug bestätigt",
                            "✓ $label: confirmado pelo carro",
                        )
                    } else {
                        tr(
                            "$label: enviada, pero el coche no la confirmó a tiempo",
                            "$label: sent, but the car did not confirm in time",
                            "$label: gesendet, aber das Fahrzeug hat nicht rechtzeitig bestätigt",
                            "$label: enviado, mas o carro não confirmou a tempo",
                        )
                    }
                },
                onFailure = { e -> "✗ $label: ${CompanionCloud.describe(e)}" },
            )
            CompanionCarOrders.setLastOrder(
                activity,
                if (r.isSuccess) "✓ $label" else "✗ $label",
            )
            activity.runOnUiThread {
                busy = false
                Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
                if (r.getOrNull() == true && !CompanionCloud.unitIsMaster) {
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ CompanionCloud.readNow() }, 4_000L)
                }
                onRefresh()
            }
        }
    }

    // ---------------------------------------------------------------- cuenta

    /** #169: km or miles, € or £ (UK drivers). Only what is shown changes; prices stay as typed. */
    private fun unitsCard(activity: Activity, onRefresh: () -> Unit) = card(activity).apply {
        addView(text(activity, tr("📏 Unidades", "📏 Units", "📏 Einheiten", "📏 Unità", "📏 Unidades"), 17.5f, TEXT, bold = true))
        addView(text(
            activity,
            tr(
                "Distancias, velocidad, consumo y moneda en viajes, autonomía y cargas. Los precios no se convierten: escribe los de tu tarifa.",
                "Distance, speed, consumption and currency in trips, range and charging. Prices aren't converted: type the ones of your tariff.",
                "Strecke, Tempo, Verbrauch und Währung bei Fahrten, Reichweite und Laden. Preise werden nicht umgerechnet: gib die deines Tarifs ein.",
                "Distanze, velocità, consumi e valuta in viaggi, autonomia e ricariche. I prezzi non vengono convertiti: scrivi quelli della tua tariffa.",
                "Distâncias, velocidade, consumo e moeda em viagens, autonomia e carregamentos. Os preços não são convertidos: escreve os da tua tarifa.",
            ),
            12.5f, DIM,
        ).apply { setPadding(0, dp(activity, 4), 0, dp(activity, 8)) })
        fun row(options: List<Pair<String, Boolean>>, pick: (Int) -> Unit) = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            options.forEachIndexed { i, (label, sel) ->
                addView(pill(activity, label, primary = sel) { pick(i); onRefresh() }.apply { text = label },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (i < options.size - 1) rightMargin = dp(activity, 6)
                    })
            }
        }
        val miles = CompanionUnits.miles
        addView(row(listOf(
            "km · kWh/100 km" to !miles,
            tr("millas · mi/kWh", "miles · mi/kWh", "Meilen · mi/kWh", "miglia · mi/kWh", "milhas · mi/kWh") to miles,
        )) { CompanionUnits.setMiles(activity, it == 1) })
        val gbp = CompanionUnits.currency == CompanionUnits.Currency.GBP
        addView(row(listOf("€ EUR" to !gbp, "£ GBP" to gbp)) {
            CompanionUnits.setCurrency(activity, if (it == 1) CompanionUnits.Currency.GBP else CompanionUnits.Currency.EUR)
        }, lp(activity, top = 6))
    }

    private fun accountCard(activity: Activity, onRefresh: () -> Unit) = card(activity).apply {
        val c = CompanionCloud.current
        addView(text(
            activity,
            tr("CUENTA LEAPMOTOR", "LEAPMOTOR ACCOUNT", "LEAPMOTOR-KONTO", "ACCOUNT LEAPMOTOR", "CONTA LEAPMOTOR"),
            12.5f, ACCENT, bold = true,
        ))
        val (statusText, color) = when (c.state) {
            CompanionCloud.State.NO_CERT -> tr(
                "Paso 1 de 3: importa el certificado de cliente",
                "Step 1 of 3: import client certificate",
                "Schritt 1 von 3: Client-Zertifikat importieren",
                "Passo 1 de 3: importa o certificado de cliente",
            ) to TEXT
            CompanionCloud.State.NO_ACCOUNT -> tr(
                "Paso 2 de 3: entra con tu cuenta",
                "Step 2 of 3: sign in to your account",
                "Schritt 2 von 3: mit deinem Konto anmelden",
                "Passo 2 de 3: entra com a tua conta",
            ) to TEXT
            CompanionCloud.State.NEEDS_VEHICLE -> tr(
                "Paso 3 de 3: elige tu coche",
                "Step 3 of 3: select your car",
                "Schritt 3 von 3: Fahrzeug auswählen",
                "Passo 3 de 3: escolhe o teu carro",
            ) to TEXT
            CompanionCloud.State.EXPIRED -> tr(
                "Sesión caducada: vuelve a entrar",
                "Session expired: sign in again",
                "Sitzung abgelaufen: neu anmelden",
                "Sessão expirada: volta a iniciar sessão",
            ) to BAD
            CompanionCloud.State.SERVER_KEY -> tr(
                "Clave del servidor desconocida",
                "Unknown server key",
                "Unbekannter Serverschlüssel",
                "Chave do servidor desconhecida",
            ) to BAD
            CompanionCloud.State.ERROR -> tr(
                "Último intento fallido",
                "Last attempt failed",
                "Letzter Versuch fehlgeschlagen",
                "Última tentativa falhou",
            ) to WARN
            CompanionCloud.State.PAUSED_BY_UNIT -> tr(
                "Activa · en pausa mientras manda Qonecta Unit",
                "Active · paused while Qonecta Unit is live",
                "Aktiv · pausiert solange Qonecta Unit verbunden ist",
                "Ativa · em pausa enquanto o Qonecta Unit está ligado",
            ) to OK
            CompanionCloud.State.WAITING -> tr(
                "Activa · leyendo…",
                "Active · reading…",
                "Aktiv · lese Daten…",
                "Ativa · a ler…",
            ) to ACCENT
            CompanionCloud.State.OK -> tr(
                "Activa · ${c.maskedEmail}",
                "Active · ${c.maskedEmail}",
                "Aktiv · ${c.maskedEmail}",
                "Ativa · ${c.maskedEmail}",
            ) to OK
        }
        addView(text(activity, statusText, 16f, color, bold = true).apply { setPadding(0, dp(activity, 8), 0, dp(activity, 6)) })
        if (c.state != CompanionCloud.State.NO_CERT && c.message.isNotBlank()) addView(text(activity, c.message, 13f, DIM).apply { setPadding(0, dp(activity, 2), 0, dp(activity, 8)) })

        when (c.state) {
            CompanionCloud.State.NO_CERT -> {
                addView(text(
                    activity,
                    tr(
                        "Es el mismo certificado que usas en Qonecta+. Elige el .crt y el .key a la vez, o un único .p12/.pfx.",
                        "Same client certificate used in Qonecta+. Select both .crt and .key together, or a single .p12/.pfx file.",
                        "Dasselbe Zertifikat wie in Qonecta+. Wähle .crt und .key gleichzeitig oder eine einzelne .p12/.pfx-Datei.",
                        "É o mesmo certificado que usas no Qonecta+. Seleciona o .crt e o .key ao mesmo tempo, ou um único .p12/.pfx.",
                    ),
                    12.5f, FAINT,
                ).apply { setPadding(0, 0, 0, dp(activity, 8)) })
                addView(pill(
                    activity,
                    tr("Importar certificado", "Import certificate", "Zertifikat importieren", "Importa certificato", "Importar certificado", "导入证书"),
                ) { pickCertificate(activity) })
            }
            CompanionCloud.State.NO_ACCOUNT, CompanionCloud.State.EXPIRED -> {
                addView(pill(
                    activity,
                    tr("🔑 Entrar con mi cuenta Leapmotor", "🔑 Sign in to Leapmotor", "🔑 Mit Leapmotor-Konto anmelden", "🔑 Accedi a Leapmotor", "🔑 Entrar na conta Leapmotor"),
                    primary = true,
                ) { showLogin(activity, onRefresh) })
                addView(pill(
                    activity,
                    tr("📄 Cambiar certificado", "📄 Change certificate", "📄 Zertifikat ändern", "📄 Cambia certificato", "📄 Alterar certificado"),
                ) { pickCertificate(activity) }, lp(activity, top = 8))
            }
            CompanionCloud.State.NEEDS_VEHICLE -> addView(pill(
                activity,
                tr("🚗 Elegir coche", "🚗 Select car", "🚗 Fahrzeug wählen", "🚗 Seleziona auto", "🚗 Escolher carro"),
                primary = true,
            ) { pickVehicle(activity, onRefresh) })
            CompanionCloud.State.SERVER_KEY -> addView(pill(
                activity,
                tr(
                    "Confiar en la clave nueva (${c.serverKeyFingerprint.take(17)}…)",
                    "Trust new server key (${c.serverKeyFingerprint.take(17)}…)",
                    "Neuem Schlüssel vertrauen (${c.serverKeyFingerprint.take(17)}…)",
                    "Confiar na chave nova (${c.serverKeyFingerprint.take(17)}…)",
                ),
                primary = true,
            ) {
                AlertDialog.Builder(activity)
                    .setTitle(tr("Clave del servidor de Leapmotor", "Leapmotor server key", "Leapmotor-Serverschlüssel", "Chiave del server Leapmotor", "Chave do servidor da Leapmotor"))
                    .setMessage(tr(
                        "El servidor presenta otra clave (huella ${c.serverKeyFingerprint}). Acéptala solo si sabes que Leapmotor ha cambiado su certificado.",
                        "The server presented a different key (fingerprint ${c.serverKeyFingerprint}). Accept it only if you know Leapmotor rotated its certificate.",
                        "Der Server präsentiert einen anderen Schlüssel (Fingerabdruck ${c.serverKeyFingerprint}). Nur akzeptieren, wenn Leapmotor sein Zertifikat erneuert hat.",
                        "O servidor apresenta outra chave (impressão ${c.serverKeyFingerprint}). Aceita-a apenas se souberes que a Leapmotor alterou o certificado.",
                    ))
                    .setPositiveButton(tr("Confiar", "Trust", "Vertrauen", "Fidati", "Confiar")) { _, _ -> CompanionCloud.acceptServerKey { onRefresh() } }
                    .setNegativeButton(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), null)
                    .show()
            })
            else -> {
                if (c.state == CompanionCloud.State.ERROR && c.sessionShaky) {
                    addView(pill(
                        activity,
                        tr("🔑 Volver a entrar", "🔑 Sign in again", "🔑 Neu anmelden", "🔑 Accedi di nuovo", "🔑 Entrar de novo"),
                    ) { showLogin(activity, onRefresh) })
                    addView(View(activity), LinearLayout.LayoutParams(1, dp(activity, 8)))
                }
                addView(row(
                    activity,
                    pill(
                        activity,
                        if (c.hasPin) tr("🔢 Cambiar PIN", "🔢 Change PIN", "🔢 PIN ändern", "🔢 Cambia PIN", "🔢 Alterar PIN")
                        else tr("🔢 Guardar PIN", "🔢 Save PIN", "🔢 PIN speichern", "🔢 Salva PIN", "🔢 Guardar PIN"),
                        primary = !c.hasPin,
                    ) { showPin(activity, onRefresh) },
                    pill(
                        activity,
                        tr("🔄 Leer ahora", "🔄 Refresh now", "🔄 Jetzt abrufen", "🔄 Aggiorna ora", "🔄 Ler agora"),
                        enabled = !CompanionCloud.unitIsMaster,
                    ) {
                        CompanionCloud.readNow { ok ->
                            Toast.makeText(
                                activity,
                                if (ok) tr("Estado leído", "Status updated", "Status aktualisiert", "Stato aggiornato", "Estado atualizado") else CompanionCloud.current.message,
                                Toast.LENGTH_SHORT,
                            ).show()
                            onRefresh()
                        }
                    },
                ))
                addView(row(
                    activity,
                    pill(activity, tr("🚗 Cambiar coche", "🚗 Change car", "🚗 Fahrzeug wechseln", "🚗 Cambia auto", "🚗 Mudar de carro")) { pickVehicle(activity, onRefresh) },
                    pill(activity, tr("Cerrar sesión", "Sign out", "Abmelden", "Esci", "Terminar sessão")) {
                        AlertDialog.Builder(activity)
                            .setTitle(tr("¿Cerrar la sesión de Leapmotor?", "Sign out of Leapmotor?", "Bei Leapmotor abmelden?", "Uscire da Leapmotor?", "Terminar sessão da Leapmotor?"))
                            .setMessage(tr(
                                "El certificado se queda guardado. Tendrás que volver a poner tu contraseña.",
                                "Your client certificate stays saved. You will need to enter your password again next time.",
                                "Das Zertifikat bleibt gespeichert. Du musst beim nächsten Mal dein Passwort erneut eingeben.",
                                "O certificado fica guardado. Terás de voltar a introduzir a tua palavra-passe.",
                            ))
                            .setPositiveButton(tr("Cerrar sesión", "Sign out", "Abmelden", "Esci", "Terminar sessão")) { _, _ -> CompanionCloud.logout() }
                            .setNegativeButton(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), null)
                            .show()
                    },
                ).apply { setPadding(0, dp(activity, 8), 0, 0) })

                val companionPrefs = CompanionPrefs(activity)
                fun addNotificationToggleRow(
                    titleText: String,
                    subtitleText: String,
                    checked: Boolean,
                    onToggle: (Boolean) -> Unit,
                ) {
                    val toggleRow = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = rounded(activity, SURFACE_TOP, dp(activity, 14), OUTLINE)
                        setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
                        layoutParams = lp(activity, top = 10)
                        isClickable = false
                    }
                    val textCol = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(text(activity, titleText, 13f, TEXT, bold = true))
                        addView(text(activity, subtitleText, 11.5f, DIM))
                    }
                    toggleRow.addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        rightMargin = dp(activity, 8)
                    })
                    @SuppressLint("UseSwitchCompatOrMaterialCode")
                    val sw = Switch(activity).apply {
                        isChecked = checked
                        fun tintSwitch(on: Boolean) {
                            thumbTintList = ColorStateList.valueOf(if (on) OK else DIM)
                            trackTintList = ColorStateList.valueOf(if (on) 0x554CFF9F else OUTLINE)
                        }
                        tintSwitch(isChecked)
                        setOnCheckedChangeListener { _, isChecked ->
                            tintSwitch(isChecked)
                            if (isChecked && Build.VERSION.SDK_INT >= 33 &&
                                activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            ) {
                                activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 11)
                            }
                            onToggle(isChecked)
                        }
                    }
                    toggleRow.addView(sw)
                    addView(toggleRow)
                }

                addNotificationToggleRow(
                    titleText = tr(
                        "🔔 Notificación de carga en tiempo real",
                        "🔔 Real-time charging notification",
                        "🔔 Echtzeit-Ladebenachrichtigung",
                        "🔔 Notifica ricarica in tempo reale",
                        "🔔 Notificação de carregamento em direto",
                    ),
                    subtitleText = tr(
                        "kW, % y aviso al terminar con botón para soltar cable",
                        "Live kW, % and finished alert with cable unlock button",
                        "Live-kW, % und Fertig-Hinweis inkl. Kabel-Entriegelung",
                        "kW, % e avviso di fine con tasto per sbloccare il cavo",
                        "kW, % e alerta de fim com botão para soltar o cabo",
                    ),
                    checked = companionPrefs.chargeNotificationsEnabled,
                ) { isChecked ->
                    companionPrefs.chargeNotificationsEnabled = isChecked
                    if (isChecked) {
                        ChargingLiveMonitor.syncJobSchedule(activity)
                        CompanionCloud.readNow {
                            ChargingLiveMonitor.onStateUpdated(activity, CompanionCloud.current.data, UnitTelemetry.current)
                            onRefresh()
                        }
                        Toast.makeText(
                            activity,
                            tr(
                                "🔔 Notificación de carga activada",
                                "🔔 Live charging notification enabled",
                                "🔔 Ladebenachrichtigung aktiviert",
                                "🔔 Notifica ricarica attivata",
                                "🔔 Notificação de carregamento ativada",
                            ),
                            Toast.LENGTH_SHORT,
                        ).show()
                    } else {
                        ChargingLiveMonitor.onStateUpdated(activity, null, null)
                        Toast.makeText(
                            activity,
                            tr(
                                "🔕 Notificación de carga desactivada",
                                "🔕 Live charging notification disabled",
                                "🔕 Ladebenachrichtigung deaktiviert",
                                "🔕 Notifica ricarica disattivata",
                                "🔕 Notificação de carregamento desativada",
                            ),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }

                addNotificationToggleRow(
                    titleText = tr(
                        "🛞 Aviso de presión baja en neumáticos",
                        "🛞 Low tyre pressure alert",
                        "🛞 Reifendruck-Warnung",
                        "🛞 Avviso pressione pneumatici bassa",
                        "🛞 Alerta de pressão baixa nos pneus",
                    ),
                    subtitleText = tr(
                        "Notificación al móvil si alguna rueda baja de la presión recomendada",
                        "Mobile alert when any tyre drops below recommended pressure",
                        "Handy-Hinweis, wenn ein Reifen unter den Sollwert fällt",
                        "Notifica sullo smartphone se una gomma scende sotto la soglia",
                        "Aviso no telemóvel se algum pneu baixar da pressão recomendada",
                    ),
                    checked = companionPrefs.tyreAlertNotificationsEnabled,
                ) { isChecked ->
                    companionPrefs.tyreAlertNotificationsEnabled = isChecked
                    ChargingLiveMonitor.syncJobSchedule(activity)
                    if (isChecked) {
                        TyrePressureAlertMonitor.onStateUpdated(activity, CompanionCloud.current.data)
                        CompanionCloud.readNow {
                            TyrePressureAlertMonitor.onStateUpdated(activity, CompanionCloud.current.data)
                            onRefresh()
                        }
                        Toast.makeText(
                            activity,
                            tr(
                                "🔔 Aviso de neumáticos activado",
                                "🔔 Tyre pressure alert enabled",
                                "🔔 Reifendruck-Warnung aktiviert",
                                "🔔 Avviso pneumatici attivato",
                                "🔔 Alerta de pneus ativado",
                            ),
                            Toast.LENGTH_SHORT,
                        ).show()
                    } else {
                        TyrePressureAlertMonitor.onStateUpdated(activity, null)
                        Toast.makeText(
                            activity,
                            tr(
                                "🔕 Aviso de neumáticos desactivado",
                                "🔕 Tyre pressure alert disabled",
                                "🔕 Reifendruck-Warnung deaktiviert",
                                "🔕 Avviso pneumatici disattivato",
                                "🔕 Alerta de pneus desativado",
                            ),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }

                addNotificationToggleRow(
                    titleText = tr(
                        "🔓 Aviso de coche sin cerrar / abierto",
                        "🔓 Unlocked / open car alert",
                        "🔓 Warnung: Fahrzeug offen / unverschlossen",
                        "🔓 Avviso auto aperta o sbloccata",
                        "🔓 Alerta de carro aberto ou destrancado",
                    ),
                    subtitleText = tr(
                        "Aparcado con puertas, ventanillas o maletero abiertos (+ botones de cierre). Con la app cerrada el coche se lee cada 15 min.",
                        "Parked with unlocked doors, open windows or trunk (+ lock actions). With the app closed the car is read every 15 min.",
                        "Geparkt mit offenen Türen, Fenstern oder Kofferraum. Bei geschlossener App wird das Auto alle 15 Min. gelesen.",
                        "In sosta con porte, finestrini o bagagliaio aperti (+ pulsanti di chiusura). Con l'app chiusa l'auto viene letta ogni 15 min.",
                        "Estacionado com portas, vidros ou bagageira abertos. Com a app fechada o carro é lido a cada 15 min.",
                    ),
                    checked = companionPrefs.safetyOpenAlertsEnabled,
                ) { isChecked ->
                    companionPrefs.safetyOpenAlertsEnabled = isChecked
                    ChargingLiveMonitor.syncJobSchedule(activity)
                    VehicleSafetyAlertMonitor.onStateUpdated(activity, CompanionCloud.current.data, UnitTelemetry.current)
                    if (isChecked) {
                        CompanionCloud.readNow { onRefresh() }
                    }
                }
                if (companionPrefs.safetyOpenAlertsEnabled) {
                    addView(text(
                        activity,
                        tr("Avisar tras…", "Alert after…", "Warnen nach…", "Avvisa dopo…", "Avisar após…"),
                        12f, DIM,
                    ).apply { setPadding(dp(activity, 4), dp(activity, 8), 0, dp(activity, 4)) })
                    val graceRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                    OPEN_ALERT_GRACE_CHOICES.forEachIndexed { i, min ->
                        val label = if (min == 0) {
                            tr("Al momento", "Right away", "Sofort", "Subito", "De imediato")
                        } else {
                            "$min min"
                        }
                        graceRow.addView(
                            pill(activity, label, primary = companionPrefs.openAlertGraceMin == min) {
                                companionPrefs.openAlertGraceMin = min
                                VehicleSafetyAlertMonitor.onStateUpdated(activity, CompanionCloud.current.data, UnitTelemetry.current)
                                onRefresh()
                            },
                            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                                if (i > 0) leftMargin = dp(activity, 8)
                            },
                        )
                    }
                    addView(graceRow)
                }

                addNotificationToggleRow(
                    titleText = tr(
                        "⚡ Aviso de carga interrumpida",
                        "⚡ Interrupted charging alert",
                        "⚡ Warnung bei Ladeabbruch",
                        "⚡ Avviso ricarica interrotta",
                        "⚡ Alerta de carregamento interrompido",
                    ),
                    subtitleText = tr(
                        "Si la carga CA/CC se detiene inesperadamente antes de tu objetivo (${companionPrefs.chargeTargetPct} %)",
                        "If AC/DC charging stops unexpectedly before your ${companionPrefs.chargeTargetPct}% target",
                        "Wenn AC/DC-Laden unerwartet vor deinem Ziel (${companionPrefs.chargeTargetPct} %) abbricht",
                        "Se la ricarica CA/DC si ferma prima del target (${companionPrefs.chargeTargetPct}%)",
                        "Se o carregamento CA/CC parar antes do teu limite (${companionPrefs.chargeTargetPct} %)",
                    ),
                    checked = companionPrefs.chargeInterruptedAlertsEnabled,
                ) { isChecked ->
                    companionPrefs.chargeInterruptedAlertsEnabled = isChecked
                    ChargingLiveMonitor.syncJobSchedule(activity)
                    VehicleSafetyAlertMonitor.onStateUpdated(activity, CompanionCloud.current.data, UnitTelemetry.current)
                }

                addNotificationToggleRow(
                    titleText = tr(
                        "❄️ Aviso de clima olvidado y batería baja",
                        "❄️ Climate left on & low battery alert",
                        "❄️ Klima-Vergessen- & Niedrigakku-Hinweis",
                        "❄️ Avviso clima acceso e batteria bassa",
                        "❄️ Alerta de clima ligado e bateria baixa",
                    ),
                    subtitleText = tr(
                        "Clima encendido >15 min sin cable (botón apagar) o batería <15 % aparcado",
                        "Climate running >15 min unplugged (off button) or battery <15% parked",
                        "Klima >15 Min. ohne Kabel aktiv oder Akku <15 % geparkt",
                        "Clima acceso >15 min senza cavo o batteria <15% in sosta",
                        "Clima ligado >15 min sem cabo ou bateria <15 % estacionado",
                    ),
                    checked = companionPrefs.climateLeftOnAlertsEnabled,
                ) { isChecked ->
                    companionPrefs.climateLeftOnAlertsEnabled = isChecked
                    ChargingLiveMonitor.syncJobSchedule(activity)
                    VehicleSafetyAlertMonitor.onStateUpdated(activity, CompanionCloud.current.data, UnitTelemetry.current)
                    if (isChecked) {
                        CompanionCloud.readNow { onRefresh() }
                    }
                }

                addNotificationToggleRow(
                    titleText = tr(
                        "🎯 Aviso de objetivo de carga",
                        "🎯 Charge target alert",
                        "🎯 Ladeziel-Erinnerung",
                        "🎯 Avviso obiettivo ricarica",
                        "🎯 Alerta de limite de carga",
                    ),
                    subtitleText = tr(
                        "Avisa ~10 min antes y al alcanzar tu límite configurado (${companionPrefs.chargeTargetPct} %)",
                        "Alerts ~10 min before and upon reaching your ${companionPrefs.chargeTargetPct}% target",
                        "Erinnert ~10 Min. vor und bei Erreichen von ${companionPrefs.chargeTargetPct} %",
                        "Avvisa ~10 min prima e al raggiungimento del ${companionPrefs.chargeTargetPct}%",
                        "Avisa ~10 min antes e ao atingir os ${companionPrefs.chargeTargetPct} %",
                    ),
                    checked = companionPrefs.chargeTargetAlertEnabled,
                ) { isChecked ->
                    companionPrefs.chargeTargetAlertEnabled = isChecked
                    ChargingLiveMonitor.syncJobSchedule(activity)
                }

                val routine = DepartureRoutineStore.load(activity)
                val routineStateText = if (routine.enabled) {
                    val days = if (routine.weekdaysOnly) tr("L–V", "Mon–Fri", "Mo–Fr", "Lun–Ven", "Seg–Sex", "周一至周五") else tr("Todos los días", "Every day", "Täglich", "Tutti i giorni", "Todos os dias")
                    String.format(Locale.getDefault(), "%s · %02d:%02d", days, routine.hour, routine.minute)
                } else {
                    tr("Desactivada ›", "Off ›", "Aus ›", "Disattiva ›", "Desativada ›")
                }
                val routineRow = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = rounded(activity, SURFACE_TOP, dp(activity, 14), OUTLINE)
                    setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
                    layoutParams = lp(activity, top = 10)
                    isClickable = true
                    setOnClickListener { showDepartureRoutineDialog(activity, onRefresh) }
                }
                val routineCol = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(text(activity, tr("⏰ Rutina de salida (pre-climatizar)", "⏰ Departure routine (pre-climate)", "⏰ Abfahrtsroutine (Vorklima)", "⏰ Routine di partenza (pre-clima)", "⏰ Rotina de saída (pré-clima)"), 13f, TEXT, bold = true))
                    addView(text(activity, tr("Aviso 15 min antes con botones de clima y desempañado", "15-min reminder with climate & defrost actions", "Erinnerung 15 Min. vorher inkl. Klima-Tasten", "Promemoria 15 min prima con tasti clima", "Lembrete 15 min antes com botões de clima"), 11.5f, DIM))
                }
                routineRow.addView(routineCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(activity, 8) })
                routineRow.addView(text(activity, routineStateText, 12f, if (routine.enabled) OK else FAINT, bold = routine.enabled))
                addView(routineRow)
            }
        }
        addView(text(
            activity,
            tr(
                "La contraseña no se guarda. El certificado, la sesión y el PIN se guardan cifrados con el Keystore del móvil.",
                "Your password is never stored. Certificate, session and PIN are encrypted with Android Keystore.",
                "Das Passwort wird nicht gespeichert. Zertifikat, Sitzung und PIN werden verschlüsselt im Android-Keystore gesichert.",
                "A palavra-passe não é guardada. O certificado, a sessão e o PIN são guardados cifrados no Keystore do telemóvel.",
            ),
            11.5f, FAINT,
        ).apply { setPadding(0, dp(activity, 10), 0, 0) })
    }

    private fun pickCertificate(activity: Activity) {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        runCatching { activity.startActivityForResult(i, REQ_CERT) }
            .onFailure {
                Toast.makeText(
                    activity,
                    tr("No hay selector de archivos en este móvil", "No file picker found on this phone", "Kein Dateimanager auf diesem Smartphone gefunden", "Nessun selettore di file trovato su questo telefono", "Não existe seletor de ficheiros neste telemóvel"),
                    Toast.LENGTH_LONG,
                ).show()
            }
    }

    fun onCertPicked(activity: Activity, data: Intent?, onRefresh: () -> Unit) {
        val uris = mutableListOf<Uri>()
        data?.clipData?.let { cd -> for (i in 0 until cd.itemCount) cd.getItemAt(i).uri?.let(uris::add) }
        if (uris.isEmpty()) data?.data?.let(uris::add)
        if (uris.isEmpty()) return
        val files = uris.mapNotNull { u -> runCatching { displayName(activity, u) to readUri(activity, u) }.getOrNull() }
        if (files.isEmpty()) {
            Toast.makeText(
                activity,
                tr("No se pudo leer el archivo", "Could not read file", "Datei konnte nicht gelesen werden", "Impossibile leggere il file", "Não foi possível ler o ficheiro"),
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        importWith(activity, files, null, onRefresh)
    }

    private fun importWith(activity: Activity, files: List<Pair<String, ByteArray>>, pw: CharArray?, onRefresh: () -> Unit) {
        CompanionCloud.importCertificate(files, pw) { r ->
            when (r) {
                CompanionCloud.ImportResult.Ok -> Toast.makeText(
                    activity,
                    tr("✓ Certificado guardado", "✓ Certificate saved", "✓ Zertifikat gespeichert", "✓ Certificato salvato", "✓ Certificado guardado"),
                    Toast.LENGTH_SHORT,
                ).show()
                CompanionCloud.ImportResult.NeedsPassword, CompanionCloud.ImportResult.WrongPassword -> {
                    val et = EditText(activity).apply {
                        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                        hint = tr("Contraseña del certificado", "Certificate password", "Zertifikatspasswort", "Password del certificato", "Palavra-passe do certificado")
                    }
                    AlertDialog.Builder(activity)
                        .setTitle(
                            if (r == CompanionCloud.ImportResult.WrongPassword) {
                                tr("Contraseña incorrecta", "Incorrect password", "Falsches Passwort", "Password errata", "Palavra-passe incorreta")
                            } else {
                                tr("El certificado tiene contraseña", "Certificate is password-protected", "Zertifikat ist passwortgeschützt", "Il certificato è protetto da password", "O certificado tem palavra-passe")
                            }
                        )
                        .setView(et)
                        .setPositiveButton(tr("Probar", "Try", "Prüfen", "Prova", "Tentar")) { _, _ -> importWith(activity, files, et.text.toString().toCharArray(), onRefresh) }
                        .setNegativeButton(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), null)
                        .show()
                }
                is CompanionCloud.ImportResult.Failed -> Toast.makeText(activity, r.why, Toast.LENGTH_LONG).show()
            }
            onRefresh()
        }
    }

    private fun showLogin(activity: Activity, onRefresh: () -> Unit) {
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(activity, 20), dp(activity, 8), dp(activity, 20), 0) }
        val email = EditText(activity).apply {
            hint = tr("Correo de Leapmotor", "Leapmotor email", "Leapmotor-E-Mail", "Email Leapmotor", "E-mail da Leapmotor")
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        }
        val pass = EditText(activity).apply {
            hint = tr("Contraseña", "Password", "Passwort", "Password", "Palavra-passe")
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        box.addView(email)
        box.addView(pass)
        AlertDialog.Builder(activity)
            .setTitle(tr("Entrar en Leapmotor", "Sign in to Leapmotor", "Bei Leapmotor anmelden", "Accedi a Leapmotor", "Iniciar sessão na Leapmotor"))
            .setView(box)
            .setPositiveButton(tr("Entrar", "Sign in", "Anmelden", "Accedi", "Entrar")) { _, _ ->
                val m = email.text.toString().trim()
                val p = pass.text.toString()
                if (m.isEmpty() || p.isEmpty()) {
                    Toast.makeText(
                        activity,
                        tr("Escribe correo y contraseña", "Enter email and password", "Bitte E-Mail und Passwort eingeben", "Inserisci email e password", "Introduz e-mail e palavra-passe"),
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@setPositiveButton
                }
                Toast.makeText(
                    activity,
                    tr("Entrando…", "Signing in…", "Anmeldung läuft…", "Accesso in corso…", "A iniciar sessão…"),
                    Toast.LENGTH_SHORT,
                ).show()
                CompanionCloud.login(m, p) { r ->
                    r.onSuccess { cars ->
                        when {
                            cars.isEmpty() -> Toast.makeText(
                                activity,
                                tr("La cuenta no tiene coches", "No vehicles found on this account", "Keine Fahrzeuge in diesem Konto gefunden", "Nessun veicolo trovato su questo account", "A conta não tem veículos"),
                                Toast.LENGTH_LONG,
                            ).show()
                            cars.size > 1 -> pickFrom(activity, cars, onRefresh)
                            else -> Toast.makeText(
                                activity,
                                tr(
                                    "✓ Sesión iniciada · ${cars[0].label}",
                                    "✓ Signed in · ${cars[0].label}",
                                    "✓ Angemeldet · ${cars[0].label}",
                                    "✓ Sessão iniciada · ${cars[0].label}",
                                ),
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                    }.onFailure { e ->
                        Toast.makeText(
                            activity,
                            tr(
                                "No se pudo entrar: ${CompanionCloud.describe(e)}",
                                "Could not sign in: ${CompanionCloud.describe(e)}",
                                "Anmeldung fehlgeschlagen: ${CompanionCloud.describe(e)}",
                                "Não foi possível entrar: ${CompanionCloud.describe(e)}",
                            ),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    onRefresh()
                }
            }
            .setNegativeButton(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), null)
            .show()
    }

    private fun pickVehicle(activity: Activity, onRefresh: () -> Unit) {
        CompanionCloud.vehicles { r ->
            r.onSuccess { pickFrom(activity, it, onRefresh) }
                .onFailure { e -> Toast.makeText(activity, CompanionCloud.describe(e), Toast.LENGTH_LONG).show() }
        }
    }

    private fun pickFrom(activity: Activity, cars: List<CompanionCloud.Vehicle>, onRefresh: () -> Unit) {
        AlertDialog.Builder(activity)
            .setTitle(tr("¿Cuál es tu coche?", "Which car is yours?", "Welches ist dein Fahrzeug?", "Qual è la tua auto?", "Qual é o teu carro?"))
            .setItems(cars.map { it.label }.toTypedArray()) { _, i ->
                CompanionPrefs(activity).vehicleProfileId = ""
                CompanionCloud.chooseVehicle(cars[i]) { r ->
                    r.onFailure { e -> Toast.makeText(activity, CompanionCloud.describe(e), Toast.LENGTH_LONG).show() }
                    onRefresh()
                }
            }
            .show()
    }

    private fun showPin(activity: Activity, onRefresh: () -> Unit) {
        val et = EditText(activity).apply {
            hint = tr("PIN del coche (app Leapmotor)", "Vehicle PIN (Leapmotor app)", "Fahrzeug-PIN (Leapmotor-App)", "PIN del veicolo (app Leapmotor)", "PIN do carro (app Leapmotor)")
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        AlertDialog.Builder(activity)
            .setTitle(tr("PIN de las órdenes remotas", "Remote command PIN", "PIN für Fernbefehle", "PIN per i comandi remoti", "PIN para comandos remotos"))
            .setMessage(tr(
                "El mismo PIN que pide la app oficial de Leapmotor para abrir, cerrar o poner el clima. Se guarda cifrado en este móvil y solo se usa tras confirmar con tu huella o el código del móvil.",
                "The same PIN requested by the official Leapmotor app to lock, unlock or start climate. Stored encrypted on this phone and only used after you confirm with your fingerprint or phone code.",
                "Dieselbe PIN wie in der offiziellen Leapmotor-App zum Öffnen, Schließen oder Klimatisieren. Wird verschlüsselt auf diesem Handy gespeichert und erst nach Bestätigung per Fingerabdruck oder Handy-Code verwendet.",
                "Lo stesso PIN richiesto dall'app ufficiale Leapmotor per aprire, chiudere o accendere il clima. Salvato cifrato su questo telefono e usato solo dopo la conferma con impronta o codice del telefono.",
                "O mesmo PIN pedido pela app oficial da Leapmotor para abrir, fechar ou ligar a climatização. Guardado cifrado neste telemóvel e só usado depois de confirmares com a impressão digital ou o código do telemóvel.",
                "与 Leapmotor 官方应用开关车门或开空调时要求的 PIN 相同。加密保存在此手机上，只有在你用指纹或手机密码确认后才会使用。",
            ))
            .setView(et)
            .setPositiveButton(tr("Guardar", "Save", "Speichern", "Salva", "Guardar")) { _, _ ->
                val typed = et.text.toString().trim()
                if (!typed.matches(Regex("[0-9]{4,12}"))) {
                    Toast.makeText(
                        activity,
                        tr("El PIN son de 4 a 12 cifras", "PIN must be 4 to 12 digits", "Die PIN muss 4 bis 12 Ziffern haben", "Il PIN deve avere da 4 a 12 cifre", "O PIN deve ter entre 4 e 12 dígitos"),
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@setPositiveButton
                }
                PinGate.runForSave(
                    activity,
                    onDenied = { Toast.makeText(activity, CompanionCloud.pinLockedMessage(), Toast.LENGTH_LONG).show() },
                ) { gate ->
                    // If this phone can't confirm the user, or its Keystore refuses the fingerprint-bound key even
                    // right after confirming, the PIN is saved like 0.2.38 did instead of never (#142, #146).
                    var ok = gate != PinGate.SaveGate.UNAVAILABLE && CompanionCloud.savePin(typed)
                    if (!ok && gate != PinGate.SaveGate.UNAVAILABLE) {
                        PinGate.log(activity, "PIN: saving with fingerprint failed after $gate (${CompanionCloud.lastPinError})")
                    }
                    if (!ok && gate != PinGate.SaveGate.NOT_NEEDED) {
                        ok = CompanionCloud.savePinWithoutUserLock(typed)
                        PinGate.log(
                            activity,
                            if (ok) "PIN: saved without fingerprint on this phone" else "PIN: saving without fingerprint failed too (${CompanionCloud.lastPinError})",
                        )
                    } else if (ok) {
                        PinGate.log(activity, "PIN: saved ($gate)")
                    }
                    Toast.makeText(
                        activity,
                        if (ok) tr("✓ PIN guardado", "✓ PIN saved", "✓ PIN gespeichert", "✓ PIN salvato", "✓ PIN guardado")
                        else CompanionCloud.pinLockedMessage(),
                        Toast.LENGTH_SHORT,
                    ).show()
                    onRefresh()
                }
            }
            .setNegativeButton(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), null)
            .show()
    }

    // ---------------------------------------------------------------- 3D

    private fun modelKeyForFamily(family: String): String = when (family.trim().uppercase(Locale.ROOT)) {
        "B10" -> "b10"
        "B05" -> "b05"
        "B03X", "A10" -> "b03x"
        "T03" -> "t03"
        "C16" -> "c16"
        else -> "c10"
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun obtainWebView(activity: Activity, modelKey: String): WebView {
        val url = "file:///android_asset/car3d.html?model=$modelKey"
        webView?.let { existing ->
            if (existing.context === activity) {
                if (webModelKey != modelKey) {
                    webModelKey = modelKey
                    webReady = false
                    existing.loadUrl(url)
                }
                return existing
            }
        }
        webModelKey = modelKey
        webReady = false
        val wv = WebView(activity).apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.allowFileAccess = true
            @Suppress("DEPRECATION")
            settings.allowFileAccessFromFileURLs = true
            addJavascriptInterface(object {
                @JavascriptInterface fun ready() {
                    webReady = true
                    paintHex = CompanionVehicleState.current.paintHex
                    post { push3d() }
                }
                @JavascriptInterface fun color(hex: String?) {
                    if (!hex.isNullOrBlank()) {
                        paintHex = hex.lowercase()
                        CompanionVehicleState.update(activity) { it.copy(paintHex = paintHex) }
                        BridgeService.sendConfigSyncToCar(activity, car3dColor = paintHex)
                    }
                }
                @JavascriptInterface fun doorToggled(@Suppress("UNUSED_PARAMETER") i: Int, @Suppress("UNUSED_PARAMETER") open: Boolean) { post { push3d() } }
                @JavascriptInterface fun bootToggled(@Suppress("UNUSED_PARAMETER") open: Boolean) { post { push3d() } }
                @JavascriptInterface fun snapshot(@Suppress("UNUSED_PARAMETER") d: String?) {}
                @JavascriptInterface fun failed(@Suppress("UNUSED_PARAMETER") why: String?) {}
            }, "HQL")
            loadUrl(url)
        }
        webView = wv
        return wv
    }

    fun push3d() {
        val wv = webView ?: return
        if (!webReady) return
        val cd = CompanionCloud.current.data
        val tags = arrayOf(
            tr("Del. izq", "Front L", "Vorne L", "Ant. S", "Fr. esq"),
            tr("Del. der", "Front R", "Vorne R", "Ant. D", "Fr. dir"),
            tr("Tras. izq", "Rear L", "Hinten L", "Post. S", "Tr. esq"),
            tr("Tras. der", "Rear R", "Hinten R", "Post. D", "Tr. dir"),
        )
        val tyres = JSONArray()
        for (i in 0..3) {
            val bar = cd?.tyreBars?.getOrNull(i) ?: Double.NaN
            tyres.put(
                JSONObject()
                    .put("text", if (bar.isNaN()) "—" else String.format(Locale.getDefault(), "%.2f", bar))
                    .put("unit", "bar")
                    .put("warn", cd?.tyreWarn?.getOrNull(i) == true)
                    .put("tag", tags[i]),
            )
        }
        val doors = JSONArray()
        for (i in 0..3) doors.put(cd?.doorsOpen?.getOrNull(i) == true)
        val payload = JSONObject()
            .put("tyres", tyres)
            .put("doors", doors)
            .put("boot", cd?.bootOpen == true)
            .put("color", paintHex)
            .put("hint", "")
            .put("light", CompanionLook.c.light)
        wv.evaluateJavascript("if(window.update)update($payload);", null)
    }

    // ---------------------------------------------------------------- utilidades

    private fun statusChip(ctx: Context, label: String, color: Int): TextView = TextView(ctx).apply {
        text = label.dropWhile { !it.isLetterOrDigit() }.ifEmpty { label }
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(color)
        val fill = (color and 0x00FFFFFF) or 0x1E000000
        background = rounded(ctx, fill, dp(ctx, 10))
        setPadding(dp(ctx, 10), dp(ctx, 4), dp(ctx, 10), dp(ctx, 4))
    }

    private fun inlineInfoRow(ctx: Context, label: String, value: String, valueColor: Int): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(text(ctx, label, 13f, DIM), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(text(ctx, value, 13.5f, valueColor, bold = valueColor != DIM))
    }

    private fun hairline(ctx: Context, top: Int = 10, bottom: Int = 10): View = View(ctx).apply {
        setBackgroundColor(OUTLINE)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 1).coerceAtLeast(1)).apply {
            topMargin = dp(ctx, top)
            bottomMargin = dp(ctx, bottom)
        }
    }

    private fun ago(ms: Long): String {
        if (ms <= 0) return "—"
        val s = (System.currentTimeMillis() - ms).coerceAtLeast(0) / 1000
        return when {
            s < 60 -> tr("hace ${s} s", "${s}s ago", "vor ${s} s", "${s} s fa", "há ${s} s")
            s < 3600 -> {
                val m = s / 60
                tr("hace $m min", "${m}m ago", "vor $m Min.", "$m min fa", "há $m min")
            }
            s < 172800 -> {
                val h = s / 3600
                tr("hace $h h", "${h}h ago", "vor $h Std.", "$h h fa", "há $h h")
            }
            else -> {
                val d = s / 86400
                tr("hace $d d", "${d}d ago", "vor $d T.", "$d g fa", "há $d d")
            }
        }
    }

    private fun displayName(ctx: Context, u: Uri): String = runCatching {
        ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: (u.lastPathSegment ?: "file")

    private fun readUri(ctx: Context, u: Uri): ByteArray {
        ctx.contentResolver.openInputStream(u).use { input ->
            requireNotNull(input)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                if (out.size() > 512 * 1024) break
            }
            return out.toByteArray()
        }
    }

    private fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    private fun lp(ctx: Context, top: Int = 0) = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(ctx, top) }

    private fun text(ctx: Context, s: String, sp: Float, color: Int, bold: Boolean = false) = TextView(ctx).apply {
        text = LookViews.caption(CompanionUnits.cur(s))
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun rounded(ctx: Context, fill: Int, radius: Int, stroke: Int = Color.TRANSPARENT) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius.toFloat()
        if (stroke != Color.TRANSPARENT) setStroke(dp(ctx, 1), stroke)
    }

    private fun card(ctx: Context) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = LookViews.panel(ctx)
        setPadding(dp(ctx, 16), dp(ctx, 14), dp(ctx, 16), dp(ctx, 14))
        layoutParams = lp(ctx, top = 12)
    }

    private fun pill(ctx: Context, label: String, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) = TextView(ctx).apply {
        text = LookViews.caption(CompanionUnits.cur(label))
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(if (primary) ON_ACCENT else TEXT)
        background = if (primary) rounded(ctx, ACCENT, dp(ctx, 15)) else rounded(ctx, SURFACE_TOP, dp(ctx, 15))
        applyActionFeedback()
        setPadding(dp(ctx, 12), dp(ctx, 11), dp(ctx, 12), dp(ctx, 11))
        alpha = if (enabled) 1f else 0.4f
        isEnabled = enabled
        isClickable = enabled
        setOnClickListener { if (enabled) onClick() }
    }

    private fun showCustomizeRemoteButtonsDialog(activity: Activity, onRefresh: () -> Unit) {
        val prefs = CompanionPrefs(activity)
        val draftHidden = prefs.hiddenRemoteActions.toMutableSet()

        val items = listOf(
            "lock" to tr("🔒 Cerrar coche", "🔒 Lock car", "🔒 Verriegeln", "🔒 Blocca auto", "🔒 Trancar carro"),
            "unlock" to tr("🔓 Abrir coche", "🔓 Unlock car", "🔓 Entriegeln", "🔓 Sblocca auto", "🔓 Destrancar carro"),
            "trunk" to tr("🧳 Abrir maletero", "🧳 Open trunk", "🧳 Kofferraum öffnen", "🧳 Apri bagagliaio", "🧳 Abrir bagageira"),
            "climate" to tr("❄️ Clima", "❄️ Climate", "❄️ Klima", "❄️ Clima", "❄️ Clima"),
            "climate_off" to tr("⛔ Apagar clima", "⛔ Climate off", "⛔ Klima aus", "⛔ Spegni clima", "⛔ Desligar clima"),
            "defrost" to tr("🌫️ Desempañar", "🌫️ Defrost", "🌫️ Entfrosten", "🌫️ Sbrina", "🌫️ Desembaciar"),
            "find" to tr("📍 Localizar", "📍 Locate", "📍 Orten", "📍 Localizza", "📍 Localizar"),
            "cable" to tr("🔌 Soltar cable", "🔌 Unlock cable", "🔌 Kabel lösen", "🔌 Sblocca cavo", "🔌 Soltar cabo"),
        )

        val d = android.app.Dialog(activity)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(SURFACE)
                cornerRadius = dp(activity, 24).toFloat()
                setStroke(dp(activity, 1).coerceAtLeast(2), ACCENT)
            }
            setPadding(dp(activity, 20), dp(activity, 18), dp(activity, 20), dp(activity, 16))
        }

        root.addView(text(
            activity,
            tr(
                "⚙️ Botones de control remoto",
                "⚙️ Remote control buttons",
                "⚙️ Fernbedienungstasten",
                "⚙️ Pulsanti controllo remoto",
                "⚙️ Botões de controlo remoto",
            ),
            18f, TEXT, bold = true,
        ))
        root.addView(text(
            activity,
            tr(
                "Activa o desactiva los botones que quieras ver (se aplica a esta pantalla y al Widget). Útil para ocultar «Abrir maletero» si aparcas pegado a una pared.",
                "Show or hide individual buttons (applies to this tab and the Home screen widget). Great for hiding 'Open trunk' if you park close to a wall.",
                "Blende einzelne Tasten ein oder aus (gilt für diese Ansicht und das Widget). Ideal, um „Kofferraum“ beim Parken an einer Wand auszublenden.",
                "Mostra o nascondi i singoli pulsanti (vale per questa scheda e per il Widget). Ideale per nascondere «Apri bagagliaio» se parcheggi vicino a un muro.",
                "Mostra ou oculta botões individuais (aplica-se a este ecrã e ao Widget). Útil para ocultar «Abrir bagageira» se estacionas junto a uma parede.",
            ),
            12.5f, DIM,
        ).apply {
            setLineSpacing(0f, 1.2f)
            setPadding(0, dp(activity, 6), 0, dp(activity, 12))
        })

        val scroll = android.widget.ScrollView(activity)
        val listCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        for ((key, label) in items) {
            val rowBox = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
                background = rounded(activity, SURFACE_TOP, dp(activity, 14), OUTLINE)
            }
            val lblTv = text(activity, label, 14.5f, TEXT, bold = true)
            val stateTv = TextView(activity).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setPadding(dp(activity, 10), dp(activity, 5), dp(activity, 10), dp(activity, 5))
            }
            fun paintRow() {
                val visible = key !in draftHidden
                lblTv.alpha = if (visible) 1f else 0.45f
                stateTv.text = if (visible) {
                    tr("Visible", "Visible", "Sichtbar", "Visibile", "Visível")
                } else {
                    tr("Oculto", "Hidden", "Aus", "Nascosto", "Oculto")
                }
                stateTv.setTextColor(if (visible) ON_ACCENT else DIM)
                stateTv.background = if (visible) {
                    rounded(activity, ACCENT, dp(activity, 10))
                } else {
                    rounded(activity, BG, dp(activity, 10), OUTLINE)
                }
            }
            paintRow()
            rowBox.addView(lblTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            rowBox.addView(stateTv)
            rowBox.setOnClickListener {
                if (key in draftHidden) draftHidden.remove(key) else draftHidden.add(key)
                paintRow()
            }
            listCol.addView(rowBox, lp(activity, top = 7))
        }
        scroll.addView(listCol)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            height = dp(activity, 330)
        })

        val saveBtn = pill(
            activity,
            tr("Guardar cambios", "Save changes", "Speichern", "Salva modifiche", "Guardar"),
            primary = true,
        ) {
            prefs.hiddenRemoteActions = draftHidden
            com.headqlink.unit.companion.widget.CompanionWidgetUpdater.forceRefresh(activity)
            d.dismiss()
            onRefresh()
        }
        val cancelBtn = TextView(activity).apply {
            text = tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar")
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(DIM)
            setPadding(dp(activity, 12), dp(activity, 11), dp(activity, 12), dp(activity, 6))
            setOnClickListener { d.dismiss() }
        }
        root.addView(saveBtn, lp(activity, top = 14))
        root.addView(cancelBtn, lp(activity, top = 4))

        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        d.setContentView(root)
        d.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            val w = (activity.resources.displayMetrics.widthPixels * 0.92f).toInt().coerceAtMost(dp(activity, 430))
            setLayout(w, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.68f)
        }
        d.show()
    }

    private fun showStyledConfirmDialog(
        activity: Activity,
        title: String,
        message: String,
        confirmLabel: String,
        onConfirm: () -> Unit,
    ) {
        val d = android.app.Dialog(activity)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(SURFACE)
                cornerRadius = dp(activity, 24).toFloat()
                setStroke(dp(activity, 1).coerceAtLeast(2), ACCENT)
            }
            setPadding(dp(activity, 22), dp(activity, 20), dp(activity, 22), dp(activity, 16))
        }
        root.addView(text(activity, title, 19f, TEXT, bold = true))
        root.addView(text(activity, message, 14f, DIM).apply {
            setLineSpacing(0f, 1.25f)
            setPadding(0, dp(activity, 8), 0, dp(activity, 16))
        })
        root.addView(pill(activity, confirmLabel, primary = true) {
            d.dismiss()
            onConfirm()
        })
        root.addView(TextView(activity).apply {
            text = tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar")
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            setTextColor(DIM)
            setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 6))
            setOnClickListener { d.dismiss() }
        }, lp(activity, top = 6))
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        d.setContentView(root)
        d.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            val w = (activity.resources.displayMetrics.widthPixels * 0.90f).toInt().coerceAtMost(dp(activity, 420))
            setLayout(w, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.68f)
        }
        d.show()
    }

    private fun row(ctx: Context, vararg views: TextView) = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        views.forEachIndexed { i, v ->
            addView(v, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) leftMargin = dp(ctx, 8) })
        }
    }

    private fun showVehicleCatalogDialog(
        activity: Activity,
        prefs: CompanionPrefs,
        curSpec: LeapmotorVehicleCatalog.VehicleSpec,
        onRefresh: () -> Unit,
    ) {
        val d = android.app.Dialog(activity)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(SURFACE)
                cornerRadius = dp(activity, 24).toFloat()
                setStroke(dp(activity, 1).coerceAtLeast(2), ACCENT)
            }
            setPadding(dp(activity, 18), dp(activity, 18), dp(activity, 18), dp(activity, 14))
        }

        root.addView(text(
            activity,
            tr("🚗 Modelo Leapmotor y Ficha Técnica", "🚗 Leapmotor Model & Tech Specs", "🚗 Leapmotor-Modell & Daten", "🚗 Modello Leapmotor e Scheda", "🚗 Modelo Leapmotor e Ficha Técnica"),
            17.5f, TEXT, bold = true,
        ))
        val z100 = String.format(Locale.getDefault(), "%.2f", curSpec.zeroTo100Sec).trimEnd('0').trimEnd('.', ',')
        val acLine = "${curSpec.acMode3Label} · M2 ${curSpec.acMode2Label}"
        val sheet = buildString {
            appendLine("${curSpec.name} (${curSpec.trim})")
            appendLine("🔋 ${curSpec.nominalKwh} kWh · WLTP ${CompanionUnits.distText(curSpec.wltpRangeKm.toDouble())} · ${CompanionUnits.consText(curSpec.wltpKwhPer100.toDouble())}")
            appendLine("⚡ DC ${curSpec.dcMaxKw.roundToInt()} kW (${curSpec.dcFastLabel}) · OBC ${curSpec.obcMaxKw} kW")
            appendLine("🔌 AC: $acLine")
            appendLine("🏎️ ${curSpec.horsePowerCv} CV (${curSpec.motorKw.roundToInt()} kW) · ${curSpec.torqueNm} Nm · ${curSpec.drivetrain} · 0–100 ${z100} s · ${CompanionUnits.speedText(curSpec.topSpeedKmh.toDouble())}")
            appendLine("📐 ${curSpec.dimensionsMm} · Batalla ${curSpec.wheelbaseMm} mm · Altura libre ${curSpec.groundClearanceMm} mm")
            append("🧳 Maletero ${curSpec.trunkLiters} · ${curSpec.weightKg} kg · ${curSpec.tyres}")
        }
        root.addView(
            text(activity, sheet, 12.5f, DIM).apply {
                setLineSpacing(0f, 1.25f)
                background = rounded(activity, SURFACE_TOP, dp(activity, 14), OUTLINE)
                setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(activity, 8)
                    bottomMargin = dp(activity, 10)
                }
            },
        )

        val scroll = android.widget.ScrollView(activity)
        val col = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val selectedId = prefs.vehicleProfileId
        val cloudStore = runCatching { com.headqlink.unit.companion.cloud.CarCloudStore(activity) }.getOrNull()
        val autoSpec = LeapmotorVehicleCatalog.resolveEffective("", cloudStore?.carType(), cloudStore?.profile())
        val entries: List<Pair<String, String>> = listOf("" to tr("🌐 Automático (según nube / ${autoSpec.name})", "🌐 Automatic (cloud / ${autoSpec.name})", "🌐 Automatisch (${autoSpec.name})", "🌐 Automatico (${autoSpec.name})", "🌐 Automático (${autoSpec.name})")) +
            LeapmotorVehicleCatalog.ALL.map { s ->
                val dcBadge = "${s.dcMaxKw.roundToInt()} kW"
                s.id to "${s.name} · ${s.nominalKwh} kWh · ${s.horsePowerCv} CV · DC $dcBadge"
            }

        for ((id, label) in entries) {
            val active = selectedId.equals(id, ignoreCase = true)
            val rowBtn = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
                background = rounded(activity, if (active) CompanionLook.c.accentSoft else SURFACE_TOP, dp(activity, 12), if (active) ACCENT else OUTLINE)
                setOnClickListener {
                    prefs.vehicleProfileId = id
                    if (id.isNotBlank()) {
                        runCatching {
                            com.headqlink.unit.companion.cloud.CarCloudStore(activity)
                                .setProfile(LeapmotorVehicleCatalog.cloudStoreProfileFor(id), 0.0)
                        }
                    }
                    d.dismiss()
                    onRefresh()
                }
            }
            rowBtn.addView(
                text(activity, (if (active) "✓ " else "") + label, 13f, if (active) ACCENT else TEXT, bold = active),
            )
            col.addView(rowBtn, lp(activity, top = 6))
        }
        scroll.addView(col)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            height = dp(activity, 280)
        })

        val closeBtn = TextView(activity).apply {
            text = tr("Cerrar", "Close", "Schließen", "Chiudi", "Fechar")
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(DIM)
            setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 4))
            setOnClickListener { d.dismiss() }
        }
        root.addView(closeBtn)

        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        d.setContentView(root)
        d.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setLayout((activity.resources.displayMetrics.widthPixels * 0.92f).roundToInt(), android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        d.show()
    }

    /** Estima la autonomía en km al alcanzar [targetPct] (50–100 %) a partir del SOC y rango actuales. */
    internal fun estimateRangeAtTargetKm(
        currentSoc: Double?,
        currentRangeKm: Double?,
        targetPct: Int,
        wltpRangeKm: Int,
    ): Int? {
        if (currentSoc == null || currentSoc.isNaN() || currentSoc < 5.0) return null
        if (currentRangeKm == null || currentRangeKm.isNaN() || currentRangeKm <= 0.0) return null
        val clampedPct = targetPct.coerceIn(50, 100)
        val maxKm = (wltpRangeKm * 1.5).roundToInt().coerceAtLeast(1)
        return ((currentRangeKm * clampedPct) / currentSoc).roundToInt().coerceIn(0, maxKm)
    }

    /** Barra de batería con degradado + marcador vertical dorado del objetivo ajustable en vivo. */
    private class BatteryTargetBarView(
        context: Context,
        private val socRatio: Float,
        initialTargetPct: Int,
        private val fillStartColor: Int,
        private val fillEndColor: Int,
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private var targetRatio: Float = initialTargetPct.coerceIn(50, 100) / 100f

        fun setTargetPct(pct: Int) {
            targetRatio = pct.coerceIn(50, 100) / 100f
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val radius = h / 2f

            paint.style = Paint.Style.FILL
            paint.shader = null
            paint.color = SURFACE_TOP
            rect.set(0f, 0f, w, h)
            canvas.drawRoundRect(rect, radius, radius, paint)

            val clampedSoc = socRatio.coerceIn(0f, 1f)
            if (clampedSoc > 0.005f) {
                val fillW = (w * clampedSoc).coerceAtLeast(h)
                paint.shader = LinearGradient(0f, 0f, fillW, 0f, fillStartColor, fillEndColor, Shader.TileMode.CLAMP)
                rect.set(0f, 0f, fillW, h)
                canvas.drawRoundRect(rect, radius, radius, paint)
            }

            paint.shader = null
            val d = resources.displayMetrics.density
            val glowHalfW = 3.5f * d
            val barHalfW = 1.5f * d
            val limX = (w * targetRatio).coerceIn(glowHalfW, (w - glowHalfW).coerceAtLeast(glowHalfW))

            paint.color = 0x55FFD166.toInt()
            rect.set(limX - glowHalfW, 0f, limX + glowHalfW, h)
            canvas.drawRoundRect(rect, glowHalfW, glowHalfW, paint)

            paint.color = GOLD
            rect.set(limX - barHalfW, 0f, limX + barHalfW, h)
            canvas.drawRoundRect(rect, barHalfW, barHalfW, paint)
        }
    }

    /** Selector integrado en línea 50–100 % con deslizador continuo en tiempo real + chips rápidos 70 / 80 / 90 / 100 %. */
    @SuppressLint("ClickableViewAccessibility")
    internal fun buildChargeTargetSelectorRow(
        activity: Activity,
        prefs: CompanionPrefs,
        spec: LeapmotorVehicleCatalog.VehicleSpec,
        currentSoc: Double?,
        currentRangeKm: Double?,
        label: String,
        chipUnselectedBg: Int = SURFACE_TOP,
        topPadDp: Int = 4,
        bottomPadDp: Int = 4,
        onLiveTargetChange: ((Int) -> Unit)? = null,
        onRefresh: () -> Unit,
    ): LinearLayout {
        var selectedPct = prefs.chargeTargetPct.coerceIn(50, 100)
        val presets = listOf(70, 80, 90, 100)
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(activity, topPadDp), 0, dp(activity, bottomPadDp))
        }
        if (topPadDp > 0) {
            box.addView(
                View(activity).apply { setBackgroundColor(0x2294B3D4.toInt()) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                    bottomMargin = dp(activity, 8)
                },
            )
        }

        val headerRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headerRow.addView(
            text(activity, "⚡ $label · 50–100 %", 11.5f, DIM, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(activity, 8)
            },
        )
        val targetBadgeTv = text(activity, "", 12.5f, GOLD, bold = true).apply {
            maxLines = 1
            gravity = Gravity.END
        }
        headerRow.addView(targetBadgeTv)
        box.addView(headerRow)

        val chipViews = LinkedHashMap<Int, TextView>()
        fun updateHeaderAndChips(pct: Int) {
            val estKm = estimateRangeAtTargetKm(currentSoc, currentRangeKm, pct, spec.wltpRangeKm)
            targetBadgeTv.text = if (estKm != null) "$pct % · ≈ ${CompanionUnits.distText(estKm.toDouble())}" else "$pct %"
            chipViews.forEach { (presetPct, tv) ->
                val sel = presetPct == pct
                tv.setTextColor(if (sel) ON_ACCENT else DIM)
                tv.background = rounded(activity, if (sel) ACCENT else chipUnselectedBg, dp(activity, 8), if (sel) ACCENT else OUTLINE)
            }
        }

        val thumbSize = dp(activity, 20)
        val thumbDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(thumbSize, thumbSize)
            setColor(0xFF5B6778.toInt())
            setStroke(dp(activity, 2).coerceAtLeast(2), 0xFFF1F5F9.toInt())
        }
        val seekBar = SeekBar(activity).apply {
            max = 50
            progress = selectedPct - 50
            splitTrack = false
            thumb = thumbDrawable
            thumbOffset = thumbSize / 2
            progressTintList = ColorStateList.valueOf(OK)
            progressBackgroundTintList = ColorStateList.valueOf(CompanionLook.c.outline)
            setPadding(dp(activity, 10), dp(activity, 6), dp(activity, 10), dp(activity, 6))
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                }
                false
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val nextPct = (50 + p).coerceIn(50, 100)
                    if (nextPct == selectedPct) return
                    selectedPct = nextPct
                    updateHeaderAndChips(nextPct)
                    onLiveTargetChange?.invoke(nextPct)
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}

                override fun onStopTrackingTouch(sb: SeekBar?) {
                    if (prefs.chargeTargetPct != selectedPct) {
                        prefs.chargeTargetPct = selectedPct
                        onRefresh()
                    }
                }
            })
        }
        box.addView(seekBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(activity, 2)
            bottomMargin = dp(activity, 4)
        })

        val presetRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        presets.forEachIndexed { idx, pctOpt ->
            val chip = TextView(activity).apply {
                text = "$pctOpt%"
                gravity = Gravity.CENTER
                maxLines = 1
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setPadding(dp(activity, 4), dp(activity, 4), dp(activity, 4), dp(activity, 4))
                isClickable = true
                setOnClickListener {
                    selectedPct = pctOpt
                    seekBar.progress = pctOpt - 50
                    updateHeaderAndChips(pctOpt)
                    onLiveTargetChange?.invoke(pctOpt)
                    if (prefs.chargeTargetPct != pctOpt) {
                        prefs.chargeTargetPct = pctOpt
                        onRefresh()
                    }
                }
            }
            chipViews[pctOpt] = chip
            presetRow.addView(chip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx < presets.lastIndex) rightMargin = dp(activity, 5)
            })
        }
        box.addView(presetRow)
        // Foro #197: people expected this to change the car's own charge limit. It can't (the cloud
        // has no command for it): say so where the setting is.
        box.addView(
            text(
                activity,
                tr(
                    "Solo para los cálculos y avisos de esta app. El límite de carga del coche se cambia en el coche o en la app de Leapmotor.",
                    "Only for this app's estimates and alerts. The car's own charge limit is set in the car or in the Leapmotor app.",
                    "Nur für Schätzungen und Hinweise dieser App. Das Ladelimit des Autos stellst du im Auto oder in der Leapmotor-App ein.",
                    "Solo per stime e avvisi di questa app. Il limite di ricarica dell'auto si imposta nell'auto o nell'app Leapmotor.",
                    "Só para as estimativas e avisos desta app. O limite de carga do carro define-se no carro ou na app da Leapmotor.",
                    "仅用于本应用的估算和提醒。车辆本身的充电上限请在车机或零跑 App 中设置。",
                ),
                10.5f,
                DIM,
            ),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(activity, 6)
            },
        )
        updateHeaderAndChips(selectedPct)
        return box
    }
}
