package com.headqlink.unit.companion.widget

import android.app.Activity
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.headqlink.unit.companion.BridgeService
import com.headqlink.unit.companion.BridgeState
import com.headqlink.unit.companion.CompanionI18n
import com.headqlink.unit.companion.CompanionI18n.tr
import com.headqlink.unit.companion.CompanionPrefs
import com.headqlink.unit.companion.MainActivity
import com.headqlink.unit.companion.cloud.CompanionCloud
import java.util.Locale

/**
 * Trampolín transparente y fuera de Recientes para los toques del widget de Qonecta Companion:
 * - Botón grande de encendido: arranca o pausa BridgeService (en Android 12+ una Activity permite iniciar FGS).
 * - Chip de batería: actualiza estado en vivo desde la nube Leapmotor.
 * - Órdenes remotas del coche (cerrar, abrir, maletero, clima con temperatura y modo, localizar en mapa + pitar,
 *   desbloquear cable y órdenes por voz con RecognizerIntent sin permiso de micrófono).
 * - Todos los diálogos usan diseño oscuro nativo estilo Qonecta (botones anchos apilados, cero recorte de texto).
 */
class WidgetActionActivity : Activity() {

    companion object {
        const val ACTION_TOGGLE_BRIDGE = "com.headqlink.unit.companion.widget.TOGGLE_BRIDGE"
        const val ACTION_REFRESH_CLOUD = "com.headqlink.unit.companion.widget.REFRESH_CLOUD"
        const val ACTION_CAR_ORDER = "com.headqlink.unit.companion.widget.CAR_ORDER"
        const val EXTRA_WHAT = "what"
        const val WHAT_VOICE = "voice"
        private const val REQ_SPEECH = 77
        private const val CLOSE_AFTER_MS = 2_400L

        private const val SURFACE = 0xFF101923.toInt()
        private const val SURFACE_TOP = 0xFF1A2634.toInt()
        private const val OUTLINE = 0xFF283A4E.toInt()
        private const val TEXT = 0xFFF0F6FC.toInt()
        private const val DIM = 0xFFA3B3C2.toInt()
        private const val ACCENT = 0xFF00E5C7.toInt()
        private const val ON_ACCENT = 0xFF031C18.toInt()
        private const val WARN = 0xFFFFB547.toInt()
    }

    private enum class ActionStyle { PRIMARY, SECONDARY, GHOST }

    private data class DialogAction(
        val label: String,
        val style: ActionStyle = ActionStyle.SECONDARY,
        val onClick: () -> Unit,
    )

    private val main = Handler(Looper.getMainLooper())
    private var dialog: Dialog? = null

    private fun px(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun pillBg(fill: Int, stroke: Int = Color.TRANSPARENT, radiusDp: Int = 14, strokeDp: Float = 1.2f) =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = (radiusDp * resources.displayMetrics.density)
            if (stroke != Color.TRANSPARENT) {
                setStroke((strokeDp * resources.displayMetrics.density).toInt().coerceAtLeast(1), stroke)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CompanionI18n.init(this)
        CompanionCloud.init(this)
        if (savedInstanceState != null) {
            finish()
            return
        }
        when (intent?.action) {
            ACTION_TOGGLE_BRIDGE -> handleToggleBridge()
            ACTION_REFRESH_CLOUD -> handleRefreshCloud()
            ACTION_CAR_ORDER -> handleCarOrder(intent.getStringExtra(EXTRA_WHAT))
            else -> finish()
        }
    }

    // ------------------------------------------------------------------ puente coche

    private fun handleToggleBridge() {
        val prefs = CompanionPrefs(this)
        if (!prefs.isPaired) {
            openMain(MainActivity.TAB_CONNECT)
            finish()
            return
        }
        val running = BridgeState.current.phase != BridgeState.Phase.STOPPED
        if (running) {
            prefs.enabled = false
            BridgeService.stop(this)
            Toast.makeText(
                this,
                tr("Conexión con el coche pausada", "Car link paused", "Fahrzeugverbindung pausiert", "Collegamento all'auto in pausa", "Ligação ao carro em pausa"),
                Toast.LENGTH_SHORT,
            ).show()
        } else {
            if (!prefs.useBluetooth && !prefs.useWifi) prefs.useBluetooth = true
            prefs.enabled = true
            BridgeService.reconnectNow(this)
            Toast.makeText(
                this,
                tr("Buscando tu C10…", "Searching for your C10…", "Suche deinen C10…", "Ricerca della tua C10…", "À procura do teu C10…"),
                Toast.LENGTH_SHORT,
            ).show()
        }
        CompanionWidgetUpdater.forceRefresh(this)
        finish()
    }

    private fun handleRefreshCloud() {
        if (CompanionCloud.unitIsMaster) {
            openMain(MainActivity.TAB_CAR)
            finish()
            return
        }
        if (!CompanionCarOrders.enabled(this) && CompanionCloud.current.state in setOf(
                CompanionCloud.State.NO_CERT,
                CompanionCloud.State.NO_ACCOUNT,
                CompanionCloud.State.NEEDS_VEHICLE,
                CompanionCloud.State.EXPIRED,
            )
        ) {
            openMain(MainActivity.TAB_CAR)
            finish()
            return
        }
        Toast.makeText(
            this,
            tr("Actualizando estado del coche…", "Refreshing car status…", "Aktualisiere Fahrzeugstatus…", "Aggiornamento dello stato dell'auto…", "A atualizar estado do carro…"),
            Toast.LENGTH_SHORT,
        ).show()
        CompanionCloud.readNow { ok ->
            CompanionWidgetUpdater.forceRefresh(this)
            Toast.makeText(
                this,
                if (ok) tr("✓ Estado actualizado", "✓ Status updated", "✓ Status aktualisiert", "✓ Stato aggiornato", "✓ Estado atualizado")
                else CompanionCloud.current.message.ifBlank { tr("No se pudo actualizar", "Could not refresh", "Aktualisierung fehlgeschlagen", "Impossibile aggiornare", "Não foi possível atualizar") },
                Toast.LENGTH_SHORT,
            ).show()
        }
        finish()
    }

    // ------------------------------------------------------------------ órdenes remotas

    private fun handleCarOrder(what: String?) {
        if (what != null && what != WHAT_VOICE && what != "setup" && CompanionPrefs(this).isRemoteActionHidden(what)) {
            Toast.makeText(
                this,
                tr(
                    "Acción oculta en Ajustes de control remoto",
                    "Action hidden in Remote control settings",
                    "Aktion in den Fernsteuerungs-Einstellungen ausgeblendet",
                    "Azione nascosta nelle impostazioni di controllo remoto",
                    "Ação ocultada nas definições de controlo remoto",
                ),
                Toast.LENGTH_SHORT,
            ).show()
            CompanionWidgetUpdater.forceRefresh(this)
            finish()
            return
        }

        if (CompanionCarOrders.sessionClosed(this)) {
            showQonectaDialog(
                title = tr("Sesión Leapmotor caducada", "Leapmotor session expired", "Leapmotor-Sitzung abgelaufen", "Sessione Leapmotor scaduta", "Sessão Leapmotor expirada"),
                message = tr(
                    "Tu sesión de Leapmotor ha caducado. Abre «Mi coche» para volver a iniciar sesión.",
                    "Your Leapmotor session expired. Open 'Car' to sign in again.",
                    "Deine Leapmotor-Sitzung ist abgelaufen. Öffne „Fahrzeug“, um dich erneut anzumelden.",
                    "A tua sessão Leapmotor expirou. Abre «Carro» para voltar a entrar.",
                ),
                actions = listOf(
                    DialogAction(tr("Abrir Mi coche", "Open Car", "Fahrzeug öffnen", "Apri Auto", "Abrir Carro"), ActionStyle.PRIMARY) {
                        openMain(MainActivity.TAB_CAR)
                        finish()
                    },
                    DialogAction(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), ActionStyle.GHOST) { finish() },
                ),
            )
            return
        }

        if (!CompanionCarOrders.enabled(this)) {
            showQonectaDialog(
                title = tr("Activar control remoto", "Enable remote controls", "Fernsteuerung aktivieren", "Attiva i comandi remoti", "Ativar controlo remoto"),
                message = tr(
                    "Para usar los botones del widget (cerrar, abrir, maletero, clima, localizar y voz), configura tu cuenta Leapmotor y guarda tu PIN en la pestaña «Coche».",
                    "To use widget car buttons (lock, unlock, trunk, climate, find & voice), set up your Leapmotor account and save your PIN in the 'Car' tab.",
                    "Um die Widget-Tasten zu nutzen, richte dein Leapmotor-Konto und deine PIN im Tab „Fahrzeug“ ein.",
                    "Para usar os botões do widget, configura a tua conta Leapmotor e guarda o teu PIN no separador «Carro».",
                ),
                actions = listOf(
                    DialogAction(tr("Configurar ahora", "Set up now", "Jetzt einrichten", "Configura ora", "Configurar agora"), ActionStyle.PRIMARY) {
                        openMain(MainActivity.TAB_CAR)
                        finish()
                    },
                    DialogAction(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), ActionStyle.GHOST) { finish() },
                ),
            )
            return
        }

        if (what == WHAT_VOICE) {
            listenVoice()
            return
        }

        when (what) {
            "lock" -> sendOrder(CompanionCloud.Order.LOCK)
            "unlock" -> confirmAndSend(CompanionCloud.Order.UNLOCK)
            "trunk" -> showTrunkDialog()
            "climate" -> showClimateDialog()
            "climate_off" -> sendOrder(CompanionCloud.Order.CLIMATE_OFF)
            "defrost" -> confirmAndSend(CompanionCloud.Order.DEFROST)
            "windows_close" -> sendOrder(CompanionCloud.Order.WINDOWS_CLOSE)
            "find" -> locateCar()
            "cable" -> confirmAndSend(CompanionCloud.Order.CABLE_UNLOCK)
            else -> {
                openMain(MainActivity.TAB_CAR)
                finish()
            }
        }
    }

    private fun showTrunkDialog() {
        val bootOpen = CompanionCloud.current.data?.bootOpen
        val closeFirst = bootOpen == true
        val primary = if (closeFirst) CompanionCloud.Order.TRUNK_CLOSE else CompanionCloud.Order.TRUNK_OPEN
        val other = if (closeFirst) CompanionCloud.Order.TRUNK_OPEN else CompanionCloud.Order.TRUNK_CLOSE
        val statusMsg = when (bootOpen) {
            true -> tr("Último estado conocido: abierto.", "Last known status: open.", "Letzter Status: offen.", "Ultimo stato noto: aperto.", "Último estado: aberto.")
            false -> tr("Último estado conocido: cerrado.", "Last known status: closed.", "Letzter Status: geschlossen.", "Ultimo stato noto: chiuso.", "Último estado: fechado.")
            null -> null
        }
        showQonectaDialog(
            title = tr("🧳 Maletero", "🧳 Trunk", "🧳 Kofferraum", "🧳 Bagagliaio", "🧳 Bagageira"),
            message = statusMsg,
            actions = listOf(
                DialogAction(CompanionCloud.orderLabel(primary), ActionStyle.PRIMARY) { sendOrder(primary) },
                DialogAction(CompanionCloud.orderLabel(other), ActionStyle.SECONDARY) { sendOrder(other) },
                DialogAction(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), ActionStyle.GHOST) { finish() },
            ),
        )
    }

    private fun showClimateDialog() {
        var temp = CompanionCarOrders.savedClimateTemp(this)
        var mode = CompanionCarOrders.savedClimateMode(this)

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, px(6), 0, px(4))
        }

        val tempRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val tempTv = TextView(this).apply {
            text = "$temp °C"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(TEXT)
            gravity = Gravity.CENTER
            minWidth = px(112)
        }
        fun stepBtn(label: String, delta: Int) = TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ACCENT)
            gravity = Gravity.CENTER
            background = pillBg(SURFACE_TOP, OUTLINE)
            setPadding(px(18), px(6), px(18), px(6))
            isClickable = true
            setOnClickListener {
                temp = (temp + delta).coerceIn(18, 32)
                tempTv.text = "$temp °C"
            }
        }
        tempRow.addView(stepBtn("−", -1))
        tempRow.addView(tempTv)
        tempRow.addView(stepBtn("+", +1))
        box.addView(tempRow)

        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = px(14) }
        }
        val modeEntries = listOf(
            CompanionCloud.ClimateMode.AUTO to "Auto",
            CompanionCloud.ClimateMode.COLD to tr("Frío", "Cool", "Kühl", "Raffredda", "Frio"),
            CompanionCloud.ClimateMode.HEAT to tr("Calor", "Heat", "Warm", "Riscalda", "Calor"),
        )
        val modeButtons = ArrayList<Pair<CompanionCloud.ClimateMode, TextView>>()
        fun paintModes() {
            for ((m, tv) in modeButtons) {
                val sel = m == mode
                tv.background = pillBg(if (sel) ACCENT else SURFACE_TOP, if (sel) ACCENT else OUTLINE)
                tv.setTextColor(if (sel) ON_ACCENT else DIM)
            }
        }
        modeEntries.forEachIndexed { idx, (m, lbl) ->
            val btn = TextView(this).apply {
                text = lbl
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setPadding(px(8), px(11), px(8), px(11))
                isClickable = true
                setOnClickListener {
                    mode = m
                    paintModes()
                }
            }
            modeButtons.add(m to btn)
            modeRow.addView(
                btn,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) leftMargin = px(6)
                },
            )
        }
        paintModes()
        box.addView(modeRow)

        showQonectaDialog(
            title = tr("❄️ Clima del coche", "❄️ Car climate", "❄️ Fahrzeugklima", "❄️ Clima dell'auto", "❄️ Climatização"),
            customBody = box,
            actions = listOf(
                DialogAction(tr("Encender clima", "Turn on climate", "Klima einschalten", "Accendi il clima", "Ligar climatização"), ActionStyle.PRIMARY) {
                    CompanionCarOrders.saveClimatePrefs(this, temp, mode)
                    sendOrder(CompanionCloud.Order.CLIMATE_ON, temp, mode)
                },
                DialogAction(tr("🌫️ Desempañar", "🌫️ Defrost", "🌫️ Entfrosten", "🌫️ Sbrinamento", "🌫️ Desembaciar"), ActionStyle.SECONDARY) {
                    sendOrder(CompanionCloud.Order.DEFROST)
                },
                DialogAction(tr("⛔ Apagar clima", "⛔ Turn off climate", "⛔ Klima aus", "⛔ Spegni il clima", "⛔ Desligar clima"), ActionStyle.SECONDARY) {
                    sendOrder(CompanionCloud.Order.CLIMATE_OFF)
                },
                DialogAction(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), ActionStyle.GHOST) { finish() },
            ),
        )
    }

    private fun locateCar() {
        showMessage(
            tr("Buscando la posición del coche…", "Locating your car…", "Suche Fahrzeugposition…", "Localizzazione dell'auto…", "A localizar o carro…"),
            working = true,
        )
        CompanionCloud.readPosition(this) { res ->
            if (isFinishing) return@readPosition
            res.onFailure { err ->
                showMessage(
                    tr("No se pudo localizar: ", "Could not locate: ", "Ortung fehlgeschlagen: ", "Impossibile localizzare: ", "Falha ao localizar: ") +
                        CompanionCloud.describe(err),
                    working = false,
                )
            }.onSuccess { pos ->
                if (pos == null) {
                    showQonectaDialog(
                        title = tr("📍 Localizar el coche", "📍 Find the car", "📍 Fahrzeug orten", "📍 Trova l'auto", "📍 Localizar o carro"),
                        message = tr(
                            "El coche no ha enviado coordenadas GPS ahora mismo. Puedes hacer sonar el claxon y parpadear las luces.",
                            "The car did not report GPS coordinates right now. You can honk and flash the lights.",
                            "Das Fahrzeug meldet derzeit keine GPS-Position. Du kannst Hupen und Blinken auslösen.",
                            "O carro não enviou coordenadas GPS agora. Podes acionar buzina e luzes.",
                        ),
                        actions = listOf(
                            DialogAction(tr("Pitar y luces", "Honk & lights", "Hupen & Blinken", "Clacson e luci", "Buzinar e luzes"), ActionStyle.PRIMARY) {
                                sendOrder(CompanionCloud.Order.FIND)
                            },
                            DialogAction(tr("Cerrar", "Close", "Schließen", "Chiudi", "Fechar"), ActionStyle.GHOST) { finish() },
                        ),
                    )
                    return@onSuccess
                }
                val coords = pos.near(Double.NaN, Double.NaN)
                val ageText = formatAge(pos.dataMs)
                showQonectaDialog(
                    title = tr("📍 Posición del coche", "📍 Car location", "📍 Fahrzeugposition", "📍 Posizione dell'auto", "📍 Posição do carro"),
                    message = tr(
                        "Última posición recibida $ageText.",
                        "Last location received $ageText.",
                        "Letzte Position empfangen $ageText.",
                        "Última posição recebida $ageText.",
                    ),
                    actions = listOf(
                        DialogAction(tr("🗺️ Ver en el mapa", "🗺️ Open in Maps", "🗺️ In Karte öffnen", "🗺️ Apri in Maps", "🗺️ Ver no mapa"), ActionStyle.PRIMARY) {
                            val at = String.format(Locale.ROOT, "%.6f,%.6f", coords[0], coords[1])
                            val u = Uri.parse("https://www.google.com/maps/dir/?api=1&travelmode=walking&destination=$at")
                            runCatching { startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            finish()
                        },
                        DialogAction(tr("📣 Pitar y luces", "📣 Honk & lights", "📣 Hupen & Blinken", "📣 Clacson e luci", "📣 Buzinar e luzes"), ActionStyle.SECONDARY) {
                            sendOrder(CompanionCloud.Order.FIND)
                        },
                        DialogAction(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), ActionStyle.GHOST) { finish() },
                    ),
                )
            }
        }
    }

    private fun listenVoice() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            .putExtra(
                RecognizerIntent.EXTRA_PROMPT,
                tr(
                    "Di: «cierra el coche», «abre el maletero», «clima a 21» o «localiza el coche»",
                    "Say: 'lock the car', 'open trunk', 'climate 21', or 'find the car'",
                    "Sage: „Auto abschließen“, „Kofferraum öffnen“, „Klima 21“ oder „Auto orten“",
                    "Di': «chiudi l'auto», «apri il bagagliaio», «clima a 21» o «trova l'auto»",
                    "Diz: «tranca o carro», «abre a bagageira», «clima a 21» ou «localiza o carro»",
                ),
            )
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, REQ_SPEECH)
        } catch (_: ActivityNotFoundException) {
            showMessage(
                tr(
                    "No hay reconocimiento de voz disponible en este móvil.",
                    "Voice recognition is not available on this phone.",
                    "Keine Spracherkennung auf diesem Smartphone verfügbar.",
                    "Il riconoscimento vocale non è disponibile su questo telefono.",
                    "Reconhecimento de voz indisponível neste telemóvel.",
                ),
                working = false,
            )
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_SPEECH) return
        val heard = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        if (resultCode != RESULT_OK || heard.isNullOrEmpty()) {
            finish()
            return
        }
        val defTemp = CompanionCarOrders.savedClimateTemp(this)
        val defMode = CompanionCarOrders.savedClimateMode(this)
        for (phrase in heard) {
            val parsed = CompanionCloud.parseVoiceCommand(phrase, defTemp, defMode)
            if (parsed != null) {
                if (parsed.order == CompanionCloud.Order.FIND) {
                    locateCar()
                } else {
                    if (parsed.order == CompanionCloud.Order.CLIMATE_ON) {
                        CompanionCarOrders.saveClimatePrefs(this, parsed.tempC, parsed.mode)
                    }
                    if (parsed.needsConfirm) confirmAndSend(parsed.order, parsed.tempC, parsed.mode, parsed.openPct)
                    else sendOrder(parsed.order, parsed.tempC, parsed.mode, parsed.openPct)
                }
                return
            }
        }
        showQonectaDialog(
            title = "«${heard[0]}»",
            message = tr(
                "No entendí la orden. Prueba con «cierra el coche», «abre el maletero», «clima a 21», «desempaña» o «localiza el coche».",
                "Command not understood. Try 'lock the car', 'open trunk', 'climate 21', 'defrost', or 'find car'.",
                "Befehl nicht verstanden. Versuche „Auto abschließen“, „Kofferraum öffnen“, „Klima 21“ oder „Auto orten“.",
                "Comando non capito. Prova con «chiudi l'auto», «apri il bagagliaio», «clima a 21», «sbrina» o «trova l'auto».",
                "Comando não reconhecido. Tenta «tranca o carro», «abre a bagageira», «clima a 21» ou «localiza o carro».",
            ),
            actions = listOf(
                DialogAction(tr("🎙️ Reintentar", "🎙️ Retry", "🎙️ Nochmal", "🎙️ Riprova", "🎙️ Tentar de novo"), ActionStyle.PRIMARY) { listenVoice() },
                DialogAction(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), ActionStyle.GHOST) { finish() },
            ),
        )
    }

    private fun confirmAndSend(
        order: CompanionCloud.Order,
        tempC: Int = 22,
        mode: CompanionCloud.ClimateMode = CompanionCloud.ClimateMode.AUTO,
        openPct: Int = CompanionCloud.WINDOW_VENT_PCT,
    ) {
        val label = CompanionCloud.orderLabel(order, tempC, mode, openPct)
        val msg = if (order == CompanionCloud.Order.CABLE_UNLOCK) {
            tr(
                "Se detendrá la carga si estaba activa y se liberará el conector del cargador.",
                "Charging will stop if active and the charging connector will unlock.",
                "Der Ladevorgang wird gestoppt und das Ladekabel entriegelt.",
                "La ricarica si fermerà, se era attiva, e il connettore verrà sbloccato.",
                "O carregamento será parado e o cabo será libertado.",
            )
        } else {
            tr(
                "La orden se enviará al coche a través de la nube de Leapmotor.",
                "This command will be sent to the car via Leapmotor Cloud.",
                "Der Befehl wird über die Leapmotor-Cloud ans Fahrzeug gesendet.",
                "Il comando verrà inviato all'auto tramite il cloud Leapmotor.",
                "O comando será enviado ao carro pela nuvem da Leapmotor.",
            )
        }
        showQonectaDialog(
            title = "$label?",
            message = msg,
            actions = listOf(
                DialogAction(label, ActionStyle.PRIMARY) { sendOrder(order, tempC, mode, openPct) },
                DialogAction(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), ActionStyle.GHOST) { finish() },
            ),
        )
    }

    private fun sendOrder(
        order: CompanionCloud.Order,
        tempC: Int = 22,
        mode: CompanionCloud.ClimateMode = CompanionCloud.ClimateMode.AUTO,
        openPct: Int = CompanionCloud.WINDOW_VENT_PCT,
    ) {
        val label = CompanionCloud.orderLabel(order, tempC, mode, openPct)
        com.headqlink.unit.companion.PinGate.run(
            this,
            onDenied = { if (!isFinishing) showMessage("✗ $label: ${CompanionCloud.pinLockedMessage()}", working = false) },
        ) { sendOrderNow(order, tempC, mode, label, openPct) }
    }

    private fun sendOrderNow(
        order: CompanionCloud.Order,
        tempC: Int,
        mode: CompanionCloud.ClimateMode,
        label: String,
        openPct: Int = CompanionCloud.WINDOW_VENT_PCT,
    ) {
        showMessage(
            tr("Enviando «$label»…", "Sending '$label'…", "Sende „$label“…", "Invio di '$label'…", "A enviar «$label»…"),
            working = true,
        )
        kotlin.concurrent.thread(name = "qc-widget-cmd", isDaemon = true) {
            var ok = false
            val text = try {
                ok = CompanionCarOrders.sendBlocking(this, order, tempC, mode, openPct)
                if (ok) {
                    tr("✓ $label", "✓ $label", "✓ $label", "✓ $label", "✓ $label")
                } else {
                    tr(
                        "$label enviada (sin confirmación inmediata)",
                        "$label sent (no immediate confirmation)",
                        "$label gesendet (ohne sofortige Bestätigung)",
                        "$label inviato (senza conferma immediata)",
                        "$label enviada (sem confirmação imediata)",
                    )
                }
            } catch (e: Exception) {
                ok = false
                "✗ $label: ${CompanionCloud.describe(e)}"
            }
            CompanionCarOrders.setLastOrder(this, text)
            if (ok && !CompanionCloud.unitIsMaster) {
                main.postDelayed({ CompanionCloud.readNow() }, 4_000L)
            }
            main.post {
                if (isFinishing) return@post
                showMessage(text, working = false)
                if (ok) main.postDelayed({ if (!isFinishing) finish() }, CLOSE_AFTER_MS)
            }
        }
    }

    private fun formatAge(dataMs: Long): String {
        if (dataMs <= 0L) return tr("hace un momento", "just now", "gerade eben", "proprio ora", "agora mesmo")
        val min = ((System.currentTimeMillis() - dataMs) / 60_000L).coerceAtLeast(0L)
        return when {
            min < 2L -> tr("ahora mismo", "just now", "gerade eben", "proprio ora", "agora mesmo")
            min < 60L -> tr("hace $min min", "$min min ago", "vor $min Min.", "$min min fa", "há $min min")
            min < 48L * 60L -> tr("hace ${min / 60L} h", "${min / 60L} h ago", "vor ${min / 60L} Std.", "${min / 60L} h fa", "há ${min / 60L} h")
            else -> tr("hace ${min / (24L * 60L)} d", "${min / (24L * 60L)} d ago", "vor ${min / (24L * 60L)} T.", "${min / (24L * 60L)} g fa", "há ${min / (24L * 60L)} d")
        }
    }

    private fun openMain(tab: Int) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_TAB, tab)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
    }

    private fun showMessage(msg: String, working: Boolean) {
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(6), 0, px(4))
            if (working) {
                addView(
                    ProgressBar(this@WidgetActionActivity).apply {
                        isIndeterminate = true
                        indeterminateTintList = android.content.res.ColorStateList.valueOf(ACCENT)
                    },
                    LinearLayout.LayoutParams(px(28), px(28)).apply { rightMargin = px(14) },
                )
            }
            addView(
                TextView(this@WidgetActionActivity).apply {
                    text = msg
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                    setTextColor(if (msg.startsWith("✗")) WARN else TEXT)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setLineSpacing(0f, 1.2f)
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
        }
        val acts = if (working) emptyList() else listOf(
            DialogAction(tr("Aceptar", "OK", "OK", "OK", "OK"), ActionStyle.PRIMARY) { finish() },
        )
        showQonectaDialog(
            title = if (working) tr("Qonecta Companion", "Qonecta Companion", "Qonecta Companion", "Qonecta Companion", "Qonecta Companion") else null,
            customBody = body,
            actions = acts,
            cancelable = !working,
        )
    }

    private fun showQonectaDialog(
        title: String? = null,
        message: String? = null,
        customBody: View? = null,
        actions: List<DialogAction> = emptyList(),
        cancelable: Boolean = true,
    ) {
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBg(SURFACE, ACCENT, radiusDp = 24, strokeDp = 1.5f)
            setPadding(px(22), px(20), px(22), px(18))
        }

        if (!title.isNullOrBlank()) {
            root.addView(
                TextView(this).apply {
                    text = title
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 19.5f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    setTextColor(TEXT)
                },
            )
        }

        if (!message.isNullOrBlank()) {
            root.addView(
                TextView(this).apply {
                    text = message
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                    setTextColor(DIM)
                    setLineSpacing(0f, 1.25f)
                    setPadding(0, if (title.isNullOrBlank()) 0 else px(8), 0, 0)
                },
            )
        }

        if (customBody != null) {
            root.addView(
                customBody,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = if (title.isNullOrBlank() && message.isNullOrBlank()) 0 else px(10) },
            )
        }

        if (actions.isNotEmpty()) {
            val btnCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = px(18) }
            }
            actions.forEachIndexed { idx, act ->
                val bg = when (act.style) {
                    ActionStyle.PRIMARY -> pillBg(ACCENT, ACCENT, radiusDp = 14)
                    ActionStyle.SECONDARY -> pillBg(SURFACE_TOP, OUTLINE, radiusDp = 14)
                    ActionStyle.GHOST -> pillBg(Color.TRANSPARENT, Color.TRANSPARENT, radiusDp = 14)
                }
                val fg = when (act.style) {
                    ActionStyle.PRIMARY -> ON_ACCENT
                    ActionStyle.SECONDARY -> TEXT
                    ActionStyle.GHOST -> DIM
                }
                val btn = TextView(this).apply {
                    text = act.label
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (act.style == ActionStyle.GHOST) 14.5f else 15.5f)
                    typeface = Typeface.create("sans-serif-medium", if (act.style == ActionStyle.GHOST) Typeface.NORMAL else Typeface.BOLD)
                    setTextColor(fg)
                    background = bg
                    minHeight = px(if (act.style == ActionStyle.GHOST) 44 else 50)
                    setPadding(px(16), px(12), px(16), px(12))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { act.onClick() }
                }
                btnCol.addView(
                    btn,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { if (idx > 0) topMargin = px(9) },
                )
            }
            root.addView(btnCol)
        }

        val d = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(root)
            setCancelable(cancelable)
            setCanceledOnTouchOutside(cancelable)
            window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                val widthPx = (resources.displayMetrics.widthPixels * 0.90f).toInt().coerceAtMost(px(420))
                setLayout(widthPx, WindowManager.LayoutParams.WRAP_CONTENT)
                setDimAmount(0.68f)
            }
            setOnDismissListener {
                if (it === dialog && !isChangingConfigurations) finish()
            }
        }
        dialog = d
        d.show()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        super.onDestroy()
    }
}
