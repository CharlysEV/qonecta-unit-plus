package com.headqlink.unit.companion.widget

import com.headqlink.unit.companion.CompanionUnits
import android.app.PendingIntent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.core.graphics.ColorUtils
import com.headqlink.unit.companion.CompanionLook
import com.headqlink.unit.companion.OwnCarPhoto
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.headqlink.unit.companion.BridgePrefsMode
import com.headqlink.unit.companion.BridgeState
import com.headqlink.unit.companion.ChargingUiFormatter
import com.headqlink.unit.companion.CompanionI18n
import com.headqlink.unit.companion.CompanionI18n.tr
import com.headqlink.unit.companion.CompanionPrefs
import com.headqlink.unit.companion.MainActivity
import com.headqlink.unit.companion.R
import com.headqlink.unit.companion.UnitTelemetry
import com.headqlink.unit.companion.cloud.CompanionCloud
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Construye las vistas del widget de Qonecta Companion con la misma estética «Eléctrico» y tamaños
 * adaptativos que Qonecta+:
 * - 2x2 (COMPACT / COMPACT_SHORT): botón grande + estado + icono abrir Coche + ciclo de transporte.
 * - 4x2 (WIDE / WIDE_SHORT): cabecera (marca + acceso coche + chip batería) + botón grande + selector BT / BT+Wi-Fi / Wi-Fi.
 * - 4x3 (WIDE_CAR): todo lo anterior + fila de órdenes remotas (Cerrar/Abrir inteligente, Maletero, Clima, Localizar/Cable y Voz).
 */
internal object CompanionWidgetViews {

    private const val RC_POWER = 200
    private const val RC_OPEN_CAR = 201
    private const val RC_REFRESH = 202
    private const val RC_TR_BT = 210
    private const val RC_TR_BOTH = 211
    private const val RC_TR_WIFI = 212
    private const val RC_TR_CYCLE = 213

    private const val WIDE_MIN_DP = 260
    private const val TALL_MIN_DP = 175
    private const val CAR_MIN_DP = 265
    private const val OFF_ALPHA = 0.45f

    enum class Size {
        COMPACT_SHORT,
        COMPACT,
        WIDE_SHORT,
        WIDE,
        WIDE_CAR;

        val compact: Boolean get() = this == COMPACT || this == COMPACT_SHORT
    }

    enum class Look { OFF, BUSY, LIVE, ERROR }

    data class Snapshot(
        val look: Look,
        val title: String,
        val detail: String,
        /** [detail] without the battery, for the sizes whose header chip already shows it. */
        val detailBrief: String,
        val extra: String,
        val actionLabel: String,
        val actionIsConnect: Boolean,
        val battery: Int?,
        val distance: String,
        val accent: Int,
        val photoStamp: Long,
        val hidden: Set<String>,
        val transportMode: BridgePrefsMode,
        val cableShown: Boolean,
        val cableSupported: Boolean,
        val chargingPhase: ChargingUiFormatter.Phase,
        val lockButton: CompanionCarOrders.LockButton,
        val climateMode: CompanionCloud.ClimateMode?,
        val carOrdersReady: Boolean,
        val sessionClosed: Boolean,
        val lastOrder: String,
        val langCode: String,
    ) {
        fun key(): String = listOf(
            look.name, title, detail, detailBrief, extra, actionLabel, battery.toString(), distance, accent.toString(),
            photoStamp.toString(), hidden.sorted().joinToString(","), transportMode.name,
            cableShown.toString(), cableSupported.toString(), chargingPhase.name,
            lockButton.key(), climateMode?.name ?: "",
            carOrdersReady.toString(), sessionClosed.toString(), lastOrder, langCode,
        ).joinToString("|")
    }

    fun capture(c: Context): Snapshot {
        CompanionI18n.init(c)
        val prefs = CompanionPrefs(c)
        val bridge = BridgeState.current
        val unit = UnitTelemetry.current
        val cloud = CompanionCloud.current
        val cd = cloud.data
        val chg = ChargingUiFormatter.resolve(cd, unit)
        val cableSupported = CompanionCarOrders.isCableSupported(c)

        val soc = chg.socPct.takeIf { it in 0.0..100.0 }
        val range = chg.rangeKm.takeIf { it.isFinite() && it >= 0.0 }
        val socRangeShort = when {
            soc != null && range != null -> "${soc.roundToInt()}% · ${CompanionUnits.distText(range)}"
            soc != null -> "${soc.roundToInt()}%"
            range != null -> CompanionUnits.distText(range)
            else -> ""
        }
        val batteryChip = when {
            chg.isCharging -> {
                val socStr = soc?.let { "${it.roundToInt()}%" } ?: ""
                val kwStr = ChargingUiFormatter.formatPowerKw(chg.powerKw)
                val joined = listOf(socStr, kwStr).filter { it.isNotEmpty() }.joinToString(" · ")
                if (joined.isEmpty()) "⚡ C10" else "⚡ $joined"
            }
            chg.phase == ChargingUiFormatter.Phase.COMPLETED -> {
                val socStr = soc?.let { "${it.roundToInt()}%" } ?: "100%"
                "✅ $socStr · 🔌"
            }
            else -> socRangeShort.ifEmpty { "C10" }
        }

        val defaultCar = prefs.carName?.takeIf { it.isNotBlank() }
            ?: prefs.carBtName?.takeIf { it.isNotBlank() }
            ?: "Leapmotor C10"
        val carDisplay = bridge.carName.ifBlank { defaultCar }

        val look = when {
            !prefs.isPaired -> Look.OFF
            !prefs.useBluetooth && !prefs.useWifi -> Look.ERROR
            bridge.phase == BridgeState.Phase.CONNECTED -> Look.LIVE
            bridge.phase == BridgeState.Phase.CONNECTING ||
                bridge.phase == BridgeState.Phase.SEARCHING ||
                bridge.phase == BridgeState.Phase.PAIRING -> Look.BUSY
            else -> Look.OFF
        }

        val title = when {
            !prefs.isPaired -> tr("Sin vincular", "Not paired", "Nicht gekoppelt", "Non associato", "Sem emparelhar")
            bridge.phase == BridgeState.Phase.CONNECTED -> carDisplay
            bridge.phase == BridgeState.Phase.CONNECTING -> tr("Conectando…", "Connecting…", "Verbinde…", "Connessione…", "A ligar…")
            bridge.phase == BridgeState.Phase.PAIRING -> tr("Emparejando…", "Pairing…", "Kopple…", "Associazione…", "A emparelhar…")
            bridge.phase == BridgeState.Phase.SEARCHING -> tr("Buscando coche…", "Searching car…", "Suche Fahrzeug…", "Ricerca auto…", "À procura…")
            else -> tr("En espera", "Standby", "Bereitschaft", "In attesa", "Em espera")
        }

        val actionIsConnect = !prefs.isPaired || bridge.phase == BridgeState.Phase.STOPPED
        val actionLabel = when {
            !prefs.isPaired -> tr("VINCULAR", "PAIR", "KOPPELN", "ASSOCIA", "LIGAR")
            actionIsConnect -> tr("CONECTAR", "CONNECT", "VERBINDEN", "CONNETTI", "LIGAR")
            else -> tr("PAUSAR", "PAUSE", "PAUSE", "PAUSA", "PAUSAR")
        }

        val liveSummary = if (chg.isCharging || chg.phase == ChargingUiFormatter.Phase.COMPLETED) batteryChip else socRangeShort
        fun detailWith(liveSummary: String) = when {
            !prefs.isPaired -> liveSummary.ifEmpty {
                tr("Toca para vincular", "Tap to pair", "Zum Koppeln tippen", "Tocca per associare", "Toca para ligar")
            }
            bridge.phase == BridgeState.Phase.CONNECTED -> {
                val trName = bridge.transport.ifBlank { tr("Conectado", "Connected", "Verbunden", "Connesso", "Ligado") }
                if (liveSummary.isNotEmpty()) "$trName · $liveSummary" else trName
            }
            bridge.phase == BridgeState.Phase.SEARCHING || bridge.phase == BridgeState.Phase.CONNECTING -> {
                liveSummary.ifEmpty {
                    bridge.detail.ifBlank { tr("Esperando al C10…", "Waiting for C10…", "Warte auf C10…", "In attesa della C10…", "A aguardar C10…") }
                }
            }
            else -> {
                if (liveSummary.isNotEmpty()) liveSummary
                else tr("Toca para conectar", "Tap to connect", "Tippen zum Verbinden", "Tocca per connettere", "Toca para ligar")
            }
        }
        val detail = detailWith(liveSummary)
        // Los tamaños con cabecera ya enseñan la batería arriba: repetirla aquí partía la línea y cortaba la tercera.
        val detailBrief = if (look == Look.OFF) "" else detailWith("")
        val palette = CompanionLook.savedPalette(c)
        val accent = if (palette.light && palette.id != CompanionLook.BRISA) ColorUtils.blendARGB(palette.accent, -1, .52f) else palette.accent

        // Tercera línea destacada (4x2 / 4x3): carga en curso, temperatura batería HV o cierre
        val extra = buildExtraLine(chg, cd, unit)

        val mode = BridgePrefsMode.from(prefs.useBluetooth, prefs.useWifi)
        return Snapshot(
            look = look,
            title = title,
            detail = detail,
            detailBrief = detailBrief,
            extra = extra,
            actionLabel = actionLabel,
            actionIsConnect = actionIsConnect,
            battery = soc?.roundToInt(),
            distance = range?.let { CompanionUnits.distText(it) } ?: "— ${CompanionUnits.distUnit}",
            accent = accent,
            photoStamp = if (OwnCarPhoto.inUse(c)) OwnCarPhoto.file(c).lastModified() else 0L,
            hidden = prefs.hiddenRemoteActions,
            transportMode = mode,
            cableShown = CompanionCarOrders.cableShown(c),
            cableSupported = cableSupported,
            chargingPhase = chg.phase,
            lockButton = CompanionCarOrders.lockButton(c),
            climateMode = CompanionCarOrders.activeClimateMode(c),
            carOrdersReady = CompanionCarOrders.enabled(c),
            sessionClosed = CompanionCarOrders.sessionClosed(c),
            lastOrder = CompanionCarOrders.lastOrder(c),
            langCode = CompanionI18n.currentLang().code,
        )
    }

    private fun buildExtraLine(
        chg: ChargingUiFormatter.ChargingViewState,
        cd: CompanionCloud.CarData?,
        unit: UnitTelemetry.Data?,
    ): String {
        if (chg.isCharging) {
            val kind = if (chg.phase == ChargingUiFormatter.Phase.CHARGING_DC) {
                tr("⚡ CC", "⚡ DC", "⚡ DC", "⚡ DC", "⚡ CC")
            } else {
                tr("⚡ CA", "⚡ AC", "⚡ AC", "⚡ CA", "⚡ CA")
            }
            val kw = ChargingUiFormatter.formatPowerKw(chg.powerKw)
            val dur = ChargingUiFormatter.formatDurationMin(chg.remainMin)
            val eta = ChargingUiFormatter.formatEtaClock(chg.remainMin, System.currentTimeMillis())
            val head = if (kw.isNotEmpty()) "$kind $kw" else {
                if (chg.phase == ChargingUiFormatter.Phase.CHARGING_DC) {
                    tr("⚡ Cargando CC", "⚡ DC Charging", "⚡ DC-Laden", "⚡ Ricarica DC", "⚡ A carregar CC")
                } else {
                    tr("⚡ Cargando CA", "⚡ AC Charging", "⚡ AC-Laden", "⚡ Ricarica CA", "⚡ A carregar CA")
                }
            }
            val timePart = when {
                dur.isNotEmpty() && eta.isNotEmpty() -> "$dur (~$eta)"
                dur.isNotEmpty() -> dur
                else -> ""
            }
            return listOf(head, timePart).filter { it.isNotEmpty() }.joinToString(" · ")
        }
        if (chg.phase == ChargingUiFormatter.Phase.COMPLETED) {
            return tr(
                "Carga completa · cable",
                "✅ Charge complete · 🔌 Cable",
                "✅ Voll geladen · 🔌 Kabel",
                "✅ Carica completa · 🔌 Cavo",
                "✅ Carga completa · 🔌 Cabo",
            )
        }
        if (chg.phase == ChargingUiFormatter.Phase.PLUGGED_PAUSED) {
            return tr(
                "Cable conectado · pausa",
                "🔌 Plugged in · paused",
                "🔌 Angesteckt · pausiert",
                "🔌 Collegato · in pausa",
                "🔌 Ligado · em pausa",
            )
        }
        if (cd != null && !cd.minBatteryTempC.isNaN()) {
            val t = String.format(Locale.getDefault(), "%.0f °C", cd.minBatteryTempC)
            val tag = when {
                (cd.batteryThermalRequest ?: 0) > 0 -> tr(" · 🔥 Acond.", " · 🔥 Precond.", " · 🔥 Vorkond.", " · 🔥 Precond.", " · 🔥 Pré-aq.")
                cd.minBatteryTempC < 10.0 -> tr(" · ❄️ Fría", " · ❄️ Cold", " · ❄️ Kalt", " · ❄️ Fredda", " · ❄️ Fria")
                else -> ""
            }
            return tr("Bat HV $t$tag", "HV Bat $t$tag", "HV-Bat $t$tag", "Batt. HV $t$tag", "Bat HV $t$tag")
        }
        if (unit != null && !unit.powerKw.isNaN()) {
            val p = String.format(Locale.getDefault(), "%+.1f kW", unit.powerKw)
            val cab = if (!unit.cabinC.isNaN()) String.format(Locale.getDefault(), " · %.1f °C", unit.cabinC) else ""
            return p + cab
        }
        return ""
    }

    /** The header (brand, car button, battery chip) shows in the wide sizes that are tall enough for it. */
    fun showsBatteryChip(size: Size): Boolean = size == Size.WIDE || size == Size.WIDE_CAR

    // With the car orders row there is room for three lines in the middle and no more: one each.
    fun titleLines(size: Size): Int = if (size == Size.WIDE || size == Size.COMPACT) 2 else 1
    fun detailLines(size: Size): Int = if (size == Size.WIDE || size == Size.COMPACT) 2 else 1

    // Se comparte una sola miniatura entre las variantes del launcher. Nunca se envía la foto original.
    private var cachedPhoto: Pair<Long, Bitmap>? = null
    private fun thumbnail(c: Context, stamp: Long): Bitmap? {
        cachedPhoto?.takeIf { it.first == stamp }?.let { return it.second }
        val original = OwnCarPhoto.load(c) ?: return null
        return Bitmap.createScaledBitmap(original, 320, 180, true).also { cachedPhoto = stamp to it }
    }

    private fun chargeStrip(percent: Int, color: Int): Bitmap {
        val strip = Bitmap.createBitmap(400, 14, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(strip)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(20) { i ->
            val start = i * 20f
            paint.color = 0xff34465a.toInt()
            canvas.drawRoundRect(start, 0f, start + 16f, 14f, 3f, 3f, paint)
            val fraction = (percent / 5f - i).coerceIn(0f, 1f)
            if (fraction > 0) {
                paint.color = color
                canvas.drawRoundRect(start, 0f, start + 16f * fraction, 14f, 3f, 3f, paint)
            }
        }
        return strip
    }

    fun build(c: Context, s: Snapshot, size: Size): RemoteViews {
        val compact = size.compact
        val tall = size == Size.WIDE || size == Size.WIDE_CAR || size == Size.COMPACT
        val rv = RemoteViews(c.packageName, if (compact) R.layout.qc_widget_compact else R.layout.qc_widget_wide)

        val palette = CompanionLook.savedPalette(c)
        val brisa = palette.id == CompanionLook.BRISA
        rv.setInt(android.R.id.background, "setBackgroundResource", when {
            !brisa -> R.drawable.qc_widget_bg
            palette.light -> R.drawable.qc_brisa_day
            else -> R.drawable.qc_brisa_night
        })
        rv.setTextColor(R.id.qc_w_detail, if (brisa) palette.dim else ContextCompat.getColor(c, R.color.qc_text_dim))
        if (!compact) {
            rv.setTextColor(R.id.qc_w_range, if (brisa) palette.text else ContextCompat.getColor(c, R.color.qc_text))
            rv.setInt(R.id.qc_w_car, "setBackgroundResource", if (brisa) R.drawable.qc_w_seg_track else 0)
        }
        rv.setImageViewResource(R.id.qc_w_power_icon, powerIcon(s.look))
        rv.setOnClickPendingIntent(R.id.qc_w_power, togglePending(c))
        rv.setContentDescription(R.id.qc_w_power, "${s.actionLabel}. ${s.title}")
        rv.setTextViewText(R.id.qc_w_title, s.title)
        rv.setTextColor(R.id.qc_w_title, if (brisa) when (s.look) {
            Look.OFF -> palette.text
            Look.LIVE -> palette.ok
            Look.BUSY -> palette.warn
            Look.ERROR -> palette.bad
        } else ContextCompat.getColor(c, lookColor(s.look)))
        val detail = if (showsBatteryChip(size)) s.detailBrief else s.detail
        rv.setTextViewText(R.id.qc_w_detail, detail)
        rv.setInt(R.id.qc_w_title, "setMaxLines", titleLines(size))
        rv.setInt(R.id.qc_w_detail, "setMaxLines", detailLines(size))
        rv.setViewVisibility(
            R.id.qc_w_detail,
            if (detail.isEmpty() || size == Size.COMPACT_SHORT) View.GONE else View.VISIBLE,
        )
        rv.setOnClickPendingIntent(R.id.qc_w_open_car, openAppPending(c, MainActivity.TAB_CAR))

        val showLevel = tall && s.battery != null
        rv.setViewVisibility(R.id.qc_w_level, if (showLevel) View.VISIBLE else View.GONE)
        val levelColor = when {
            (s.battery ?: 100) >= 20 -> s.accent
            brisa -> palette.warn
            else -> ContextCompat.getColor(c, R.color.qc_warn)
        }
        // El selector y los botones compactos conservan su propio fondo oscuro.
        val controlAccent = if (brisa) CompanionLook.resolve(CompanionLook.BRISA, true).accent else s.accent
        if (showLevel) rv.setImageViewBitmap(R.id.qc_w_level, chargeStrip(requireNotNull(s.battery), levelColor))
        if (compact) {
            rv.setInt(R.id.qc_w_link_cycle, "setColorFilter", controlAccent)
            rv.setInt(R.id.qc_w_open_car, "setColorFilter", controlAccent)
            rv.setImageViewResource(R.id.qc_w_link_cycle, transportIcon(s.transportMode))
            rv.setOnClickPendingIntent(R.id.qc_w_link_cycle, broadcastPending(c, RC_TR_CYCLE, CompanionWidget.ACTION_CYCLE, null))
            return rv
        }

        // 4x2 / 4x3 header & center
        rv.setViewVisibility(R.id.qc_w_header, if (tall) View.VISIBLE else View.GONE)
        rv.setOnClickPendingIntent(R.id.qc_w_brand, openAppPending(c, MainActivity.TAB_CAR))
        rv.setTextViewText(R.id.qc_w_range, s.distance)
        rv.setTextViewText(R.id.qc_w_percent, s.battery?.let { "$it%" } ?: "—%")
        rv.setTextColor(R.id.qc_w_percent, levelColor)
        rv.setTextColor(R.id.qc_w_brand, s.accent)
        val photo = if (tall && s.photoStamp != 0L) thumbnail(c, s.photoStamp) else null
        if (photo != null) rv.setImageViewBitmap(R.id.qc_w_open_car, photo)
        else rv.setImageViewResource(R.id.qc_w_open_car, R.drawable.qc_ln_car)
        rv.setContentDescription(R.id.qc_w_battery_chip,
            "${s.distance} · ${s.battery ?: "—"}% · " + tr("Actualizar", "Refresh", "Aktualisieren", "Aggiorna", "Atualizar", "刷新"))
        rv.setOnClickPendingIntent(R.id.qc_w_battery_chip, refreshPending(c))

        rv.setTextViewText(R.id.qc_w_action, s.actionLabel)
        rv.setTextColor(
            R.id.qc_w_action,
            if (s.actionIsConnect) s.accent else if (brisa) palette.dim else ContextCompat.getColor(c, R.color.qc_text_dim),
        )
        rv.setViewVisibility(R.id.qc_w_action, if (tall) View.VISIBLE else View.GONE)

        rv.setTextViewText(R.id.qc_w_extra, s.extra)
        val extraColor = when (s.chargingPhase) {
            ChargingUiFormatter.Phase.CHARGING_AC,
            ChargingUiFormatter.Phase.CHARGING_DC,
            ChargingUiFormatter.Phase.COMPLETED -> R.color.qc_ok
            ChargingUiFormatter.Phase.PLUGGED_PAUSED -> R.color.qc_warn
            ChargingUiFormatter.Phase.UNPLUGGED -> R.color.qc_accent
        }
        rv.setTextColor(R.id.qc_w_extra, if (brisa) when (extraColor) {
            R.color.qc_ok -> palette.ok
            R.color.qc_warn -> palette.warn
            else -> palette.accent
        } else ContextCompat.getColor(c, extraColor))
        rv.setViewVisibility(R.id.qc_w_extra, if (tall && s.extra.isNotEmpty()) View.VISIBLE else View.GONE)

        // Selector de transporte (Bluetooth · BT + Wi-Fi · Wi-Fi)
        bindSegment(
            c, controlAccent, rv, R.id.qc_w_tr_bt,
            "Bluetooth",
            s.transportMode == BridgePrefsMode.BT_ONLY,
            broadcastPending(c, RC_TR_BT, CompanionWidget.ACTION_TRANSPORT, BridgePrefsMode.BT_ONLY.name),
        )
        bindSegment(
            c, controlAccent, rv, R.id.qc_w_tr_both,
            "BT + Wi-Fi",
            s.transportMode == BridgePrefsMode.BT_AND_WIFI,
            broadcastPending(c, RC_TR_BOTH, CompanionWidget.ACTION_TRANSPORT, BridgePrefsMode.BT_AND_WIFI.name),
        )
        bindSegment(
            c, controlAccent, rv, R.id.qc_w_tr_wifi,
            "Wi-Fi",
            s.transportMode == BridgePrefsMode.WIFI_ONLY,
            broadcastPending(c, RC_TR_WIFI, CompanionWidget.ACTION_TRANSPORT, BridgePrefsMode.WIFI_ONLY.name),
        )

        bindCarOrdersRow(c, rv, s, show = size == Size.WIDE_CAR)
        return rv
    }

    private fun bindCarOrdersRow(c: Context, rv: RemoteViews, s: Snapshot, show: Boolean) {
        rv.setViewVisibility(R.id.qc_w_car, if (show) View.VISIBLE else View.GONE)
        if (!show) return

        val carWord = tr("Coche", "Car", "Fahrzeug", "Auto", "Carro")
        val statusSuffix = when {
            s.sessionClosed -> tr("Sesión Leapmotor caducada", "Leapmotor session expired", "Sitzung abgelaufen", "Sessione Leapmotor scaduta", "Sessão expirada")
            !s.carOrdersReady -> tr("Activa cuenta y PIN", "Set up account & PIN", "Konto & PIN einrichten", "Configura account e PIN", "Configurar conta e PIN")
            s.lastOrder.isNotEmpty() -> s.lastOrder
            else -> tr("Listo", "Ready", "Bereit", "Pronto", "Pronto")
        }
        val prefix = if (s.lastOrder.isNotEmpty() && s.carOrdersReady && !s.sessionClosed)
            tr("Última", "Last", "Zuletzt", "Ultima", "Última", "上次") else carWord
        rv.setTextViewText(R.id.qc_w_car_status, "$prefix · $statusSuffix")
        val active = s.carOrdersReady && !s.sessionClosed
        // A launcher before Android 12 refuses this call and shows no widget at all.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) rv.setFloat(R.id.qc_w_car_row, "setAlpha", if (active) 1f else OFF_ALPHA)
        if (!active) {
            rv.setOnClickPendingIntent(R.id.qc_w_car_status, CompanionCarOrders.tapOrderPending(c, "setup", 7))
        } else {
            rv.setOnClickPendingIntent(R.id.qc_w_car_status, openAppPending(c, MainActivity.TAB_CAR))
        }

        val hidden = s.hidden

        // Smart Lock / Unlock
        val lock = s.lockButton
        val one = lock.single
        val textCol = ContextCompat.getColor(c, R.color.qc_text)
        val lockColor = if (one) lock.color else textCol
        val lockKey = if (one && lock.what == "unlock") "unlock" else "lock"
        rv.setViewVisibility(R.id.qc_w_car_lock, if (lockKey in hidden) View.GONE else View.VISIBLE)
        rv.setViewVisibility(R.id.qc_w_car_unlock, if (one || "unlock" in hidden) View.GONE else View.VISIBLE)
        rv.setInt(R.id.qc_w_car_lock, "setBackgroundResource", if (one) lock.bgRes else R.drawable.qc_w_seg_off)
        rv.setImageViewResource(R.id.qc_w_car_lock_icon, if (one) lock.iconRes else R.drawable.qc_ic_lock)
        rv.setInt(R.id.qc_w_car_lock_icon, "setColorFilter", lockColor)
        rv.setTextViewText(R.id.qc_w_car_lock_label, if (one) lock.label else tr("Cerrar", "Lock", "Zu", "Blocca", "Trancar"))
        rv.setTextColor(R.id.qc_w_car_lock_label, lockColor)
        rv.setTextViewText(R.id.qc_w_car_unlock_label, tr("Abrir", "Unlock", "Auf", "Apri", "Abrir"))

        val busyLock = lock.busy("lock")
        val busyUnlock = !one && lock.busy("unlock")
        rv.setViewVisibility(R.id.qc_w_car_lock_icon, if (busyLock) View.GONE else View.VISIBLE)
        rv.setViewVisibility(R.id.qc_w_car_lock_busy, if (busyLock) View.VISIBLE else View.GONE)
        rv.setViewVisibility(R.id.qc_w_car_unlock_icon, if (busyUnlock) View.GONE else View.VISIBLE)
        rv.setViewVisibility(R.id.qc_w_car_unlock_busy, if (busyUnlock) View.VISIBLE else View.GONE)

        val lockTap = if (one && lock.what == "unlock") {
            CompanionCarOrders.tapOrderPending(c, "unlock", 2)
        } else {
            CompanionCarOrders.tapOrderPending(c, "lock", 1)
        }
        rv.setOnClickPendingIntent(R.id.qc_w_car_lock, lockTap)
        rv.setOnClickPendingIntent(R.id.qc_w_car_unlock, CompanionCarOrders.tapOrderPending(c, "unlock", 2))

        // Trunk (respeta si el usuario lo ocultó para no abrir contra una pared)
        rv.setViewVisibility(R.id.qc_w_car_trunk, if ("trunk" in hidden) View.GONE else View.VISIBLE)
        rv.setTextViewText(R.id.qc_w_car_trunk_label, tr("Portón", "Trunk", "Koffer", "Baule", "Mala"))
        rv.setOnClickPendingIntent(R.id.qc_w_car_trunk, CompanionCarOrders.tapOrderPending(c, "trunk", 3))

        // Climate
        rv.setViewVisibility(R.id.qc_w_car_climate, if ("climate" in hidden) View.GONE else View.VISIBLE)
        val clim = s.climateMode
        val climColor = when (clim) {
            CompanionCloud.ClimateMode.COLD -> ContextCompat.getColor(c, R.color.qc_climate_cold)
            CompanionCloud.ClimateMode.HEAT -> ContextCompat.getColor(c, R.color.qc_climate_heat)
            CompanionCloud.ClimateMode.AUTO -> ContextCompat.getColor(c, R.color.qc_climate_auto)
            null -> textCol
        }
        val climLabel = when (clim) {
            CompanionCloud.ClimateMode.COLD -> tr("Frío", "Cool", "Kühl", "Freddo", "Frio")
            CompanionCloud.ClimateMode.HEAT -> tr("Calor", "Heat", "Warm", "Caldo", "Calor")
            CompanionCloud.ClimateMode.AUTO -> "Auto"
            null -> tr("Clima", "Climate", "Klima", "Clima", "Clima")
        }
        rv.setInt(R.id.qc_w_car_climate_icon, "setColorFilter", climColor)
        rv.setTextColor(R.id.qc_w_car_climate_label, climColor)
        rv.setTextViewText(R.id.qc_w_car_climate_label, climLabel)
        rv.setOnClickPendingIntent(R.id.qc_w_car_climate, CompanionCarOrders.tapOrderPending(c, "climate", 4))

        // Botón dedicado «Cable» cuando Lock/Unlock ocupa solo 1 hueco (6 botones exactos), o intercambio inteligente si ocupa 2
        val okCol = ContextCompat.getColor(c, R.color.qc_ok)
        if (one && s.cableSupported) {
            rv.setViewVisibility(R.id.qc_w_car_find, if ("find" in hidden) View.GONE else View.VISIBLE)
            rv.setInt(R.id.qc_w_car_find, "setBackgroundResource", R.drawable.qc_w_seg_off)
            rv.setImageViewResource(R.id.qc_w_car_find_icon, R.drawable.qc_ic_find)
            rv.setInt(R.id.qc_w_car_find_icon, "setColorFilter", textCol)
            rv.setTextColor(R.id.qc_w_car_find_label, textCol)
            rv.setTextViewText(R.id.qc_w_car_find_label, tr("Ubicar", "Find", "Orten", "Trova", "Mapa"))
            rv.setOnClickPendingIntent(R.id.qc_w_car_find, CompanionCarOrders.tapOrderPending(c, "find", 5))

            val cableHighlight = s.chargingPhase != ChargingUiFormatter.Phase.UNPLUGGED
            val cableCol = if (cableHighlight) okCol else textCol
            rv.setViewVisibility(R.id.qc_w_car_cable, if ("cable" in hidden) View.GONE else View.VISIBLE)
            rv.setInt(R.id.qc_w_car_cable, "setBackgroundResource", if (cableHighlight) R.drawable.qc_w_car_locked else R.drawable.qc_w_seg_off)
            rv.setInt(R.id.qc_w_car_cable_icon, "setColorFilter", cableCol)
            rv.setTextColor(R.id.qc_w_car_cable_label, cableCol)
            rv.setTextViewText(R.id.qc_w_car_cable_label, tr("Cable", "Cable", "Kabel", "Cavo", "Cabo"))
            rv.setOnClickPendingIntent(R.id.qc_w_car_cable, CompanionCarOrders.tapOrderPending(c, "cable", 8))
        } else {
            rv.setViewVisibility(R.id.qc_w_car_cable, View.GONE)
            val effectiveKey = if (s.cableShown) "cable" else "find"
            rv.setViewVisibility(R.id.qc_w_car_find, if (effectiveKey in hidden) View.GONE else View.VISIBLE)
            val findCol = if (s.cableShown) okCol else textCol
            rv.setInt(R.id.qc_w_car_find, "setBackgroundResource", if (s.cableShown) R.drawable.qc_w_car_locked else R.drawable.qc_w_seg_off)
            rv.setImageViewResource(R.id.qc_w_car_find_icon, if (s.cableShown) R.drawable.qc_ic_cable else R.drawable.qc_ic_find)
            rv.setInt(R.id.qc_w_car_find_icon, "setColorFilter", findCol)
            rv.setTextColor(R.id.qc_w_car_find_label, findCol)
            rv.setTextViewText(
                R.id.qc_w_car_find_label,
                if (s.cableShown) tr("Cable", "Cable", "Kabel", "Cavo", "Cabo") else tr("Ubicar", "Find", "Orten", "Trova", "Mapa"),
            )
            rv.setOnClickPendingIntent(
                R.id.qc_w_car_find,
                if (s.cableShown) CompanionCarOrders.tapOrderPending(c, "cable", 8) else CompanionCarOrders.tapOrderPending(c, "find", 5),
            )
        }

        // Voice
        rv.setTextViewText(R.id.qc_w_car_voice_label, tr("Voz", "Voice", "Sprache", "Voce", "Voz"))
        rv.setOnClickPendingIntent(R.id.qc_w_car_voice, CompanionCarOrders.tapOrderPending(c, WidgetActionActivity.WHAT_VOICE, 6))
    }

    @RequiresApi(31)
    fun responsive(c: Context, s: Snapshot): RemoteViews {
        val m = HashMap<SizeF, RemoteViews>()
        m[SizeF(110f, 110f)] = build(c, s, Size.COMPACT_SHORT)
        m[SizeF(110f, TALL_MIN_DP.toFloat())] = build(c, s, Size.COMPACT)
        m[SizeF(WIDE_MIN_DP.toFloat(), 110f)] = build(c, s, Size.WIDE_SHORT)
        m[SizeF(WIDE_MIN_DP.toFloat(), TALL_MIN_DP.toFloat())] = build(c, s, Size.WIDE)
        m[SizeF(WIDE_MIN_DP.toFloat(), CAR_MIN_DP.toFloat())] = build(c, s, Size.WIDE_CAR)
        return RemoteViews(m)
    }

    fun forOptions(c: Context, s: Snapshot, options: Bundle?): RemoteViews {
        val w = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
        val h = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0
        val effectiveH = if (h > 0) h else TALL_MIN_DP
        val size = when {
            w in 1 until WIDE_MIN_DP -> if (effectiveH >= TALL_MIN_DP) Size.COMPACT else Size.COMPACT_SHORT
            effectiveH >= CAR_MIN_DP -> Size.WIDE_CAR
            effectiveH >= TALL_MIN_DP -> Size.WIDE
            else -> Size.WIDE_SHORT
        }
        return build(c, s, size)
    }

    private fun bindSegment(c: Context, accent: Int, rv: RemoteViews, id: Int, label: String, selected: Boolean, pi: PendingIntent) {
        rv.setTextViewText(id, label)
        rv.setTextColor(id, if (selected) accent else ContextCompat.getColor(c, R.color.qc_text_dim))
        rv.setInt(id, "setBackgroundResource", if (selected) R.drawable.qc_w_seg_on else R.drawable.qc_w_seg_off)
        rv.setOnClickPendingIntent(id, pi)
    }

    private fun powerIcon(look: Look): Int = when (look) {
        Look.LIVE -> R.drawable.qc_w_power_live
        Look.BUSY -> R.drawable.qc_w_power_busy
        Look.ERROR -> R.drawable.qc_w_power_error
        Look.OFF -> R.drawable.qc_w_power_off
    }

    private fun lookColor(look: Look): Int = when (look) {
        Look.LIVE -> R.color.qc_ok
        Look.BUSY -> R.color.qc_warn
        Look.ERROR -> R.color.qc_error
        Look.OFF -> R.color.qc_text
    }

    private fun transportIcon(mode: BridgePrefsMode): Int = when (mode) {
        BridgePrefsMode.BT_ONLY -> R.drawable.qc_ln_bt
        BridgePrefsMode.WIFI_ONLY -> R.drawable.qc_ln_wifi
        BridgePrefsMode.BT_AND_WIFI -> R.drawable.qc_ln_auto
    }

    private fun togglePending(c: Context): PendingIntent {
        val i = Intent(c, WidgetActionActivity::class.java)
            .setAction(WidgetActionActivity.ACTION_TOGGLE_BRIDGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        return PendingIntent.getActivity(c, RC_POWER, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun refreshPending(c: Context): PendingIntent {
        val i = Intent(c, WidgetActionActivity::class.java)
            .setAction(WidgetActionActivity.ACTION_REFRESH_CLOUD)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        return PendingIntent.getActivity(c, RC_REFRESH, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun openAppPending(c: Context, tab: Int): PendingIntent {
        val i = Intent(c, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_TAB, tab)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(c, RC_OPEN_CAR + tab, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun broadcastPending(c: Context, requestCode: Int, action: String, value: String?): PendingIntent {
        val i = Intent(c, CompanionWidget::class.java).setAction(action)
        if (value != null) i.putExtra(CompanionWidget.EXTRA_VALUE, value)
        return PendingIntent.getBroadcast(c, requestCode, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
