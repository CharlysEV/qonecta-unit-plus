package com.headqlink.unit.companion.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.headqlink.unit.companion.CompanionI18n.tr
import com.headqlink.unit.companion.R
import com.headqlink.unit.companion.cloud.CompanionCloud
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Estado persistente de órdenes remotas del widget y de «Mi coche» (portado del diseño de Qonecta+):
 * - Cierre conocido durante 6 h (colapsa «Cerrar» y «Abrir» en un único botón con color de estado).
 * - Progreso en curso mientras se envía lock/unlock + comprobación automática si el coche no confirma a tiempo.
 * - Clima encendido durante 30 min (colorea el botón Clima en azul frío / rojo calor / amarillo auto).
 * - Última orden enviada con hora.
 * - «Cable» sustituye automáticamente a «Localizar» cuando el cable de carga está enchufado.
 */
object CompanionCarOrders {
    private const val PREFS = "qc_widget_orders"
    private const val K_LOCK = "known_lock"
    private const val K_LAST = "last_order"
    private const val K_CLIMATE_ON = "climate_on"
    private const val K_CLIMATE_TEMP = "climate_temp"
    private const val K_CLIMATE_MODE = "climate_mode"

    private const val LOCK_KNOWN_MS = 6 * 3600_000L
    private const val CLIMATE_SHOW_MS = 30 * 60_000L
    private const val VERIFY_DELAY_MS = 8_000L
    private const val RC_BASE = 7900

    const val LOCKED_COLOR = 0xFF4CFF9F.toInt()
    const val UNLOCKED_COLOR = 0xFFFF6B7A.toInt()

    enum class LockState { LOCKED, UNLOCKED, UNKNOWN }

    data class LockButton(
        val state: LockState,
        val sending: String?,
    ) {
        val single: Boolean get() = state != LockState.UNKNOWN
        val what: String get() = if (state == LockState.LOCKED) "unlock" else "lock"
        val label: String
            get() = if (state == LockState.LOCKED) {
                tr("Abrir", "Unlock", "Auf", "Sblocca", "Abrir")
            } else {
                tr("Cerrar", "Lock", "Zu", "Blocca", "Trancar")
            }
        val iconRes: Int get() = if (state == LockState.LOCKED) R.drawable.qc_ic_lock else R.drawable.qc_ic_unlock
        val color: Int get() = if (state == LockState.LOCKED) LOCKED_COLOR else UNLOCKED_COLOR
        val bgRes: Int get() = if (state == LockState.LOCKED) R.drawable.qc_w_car_locked else R.drawable.qc_w_car_unlocked
        fun busy(action: String): Boolean = sending != null && (single || sending == action)
        fun key(): String = (if (state == LockState.UNKNOWN) "" else state.name) + (if (sending == null) "" else ":$sending")

        companion object {
            val UNKNOWN = LockButton(LockState.UNKNOWN, null)
        }
    }

    @Volatile
    private var sendingLockAction: String? = null

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(c: Context): Boolean = CompanionCloud.canSendOrders(c)

    fun sessionClosed(c: Context): Boolean = CompanionCloud.isSessionExpired(c)

    fun lastOrder(c: Context): String = sp(c).getString(K_LAST, "").orEmpty()

    fun setLastOrder(c: Context, text: String) {
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        sp(c).edit().putString(K_LAST, "$text · $time").apply()
        CompanionWidgetUpdater.poke(c)
    }

    fun clearLastOrder(c: Context) {
        sp(c).edit().remove(K_LAST).apply()
        CompanionWidgetUpdater.poke(c)
    }

    fun savedClimateTemp(c: Context): Int = sp(c).getInt(K_CLIMATE_TEMP, 22).coerceIn(18, 32)

    fun savedClimateMode(c: Context): CompanionCloud.ClimateMode = runCatching {
        CompanionCloud.ClimateMode.valueOf(sp(c).getString(K_CLIMATE_MODE, "AUTO") ?: "AUTO")
    }.getOrDefault(CompanionCloud.ClimateMode.AUTO)

    fun saveClimatePrefs(c: Context, tempC: Int, mode: CompanionCloud.ClimateMode) {
        sp(c).edit()
            .putInt(K_CLIMATE_TEMP, tempC.coerceIn(18, 32))
            .putString(K_CLIMATE_MODE, mode.name)
            .apply()
    }

    fun noteClimateOrder(c: Context, order: CompanionCloud.Order, mode: CompanionCloud.ClimateMode) {
        val v = when (order) {
            CompanionCloud.Order.CLIMATE_OFF -> ""
            CompanionCloud.Order.DEFROST -> "${CompanionCloud.ClimateMode.HEAT.name},${System.currentTimeMillis()}"
            CompanionCloud.Order.CLIMATE_ON -> "${mode.name},${System.currentTimeMillis()}"
            else -> return
        }
        sp(c).edit().putString(K_CLIMATE_ON, v).apply()
        CompanionWidgetUpdater.poke(c)
    }

    fun activeClimateMode(c: Context): CompanionCloud.ClimateMode? {
        val raw = sp(c).getString(K_CLIMATE_ON, "").orEmpty()
        if (raw.isEmpty()) return null
        val parts = raw.split(',')
        if (parts.size != 2) return null
        val ts = parts[1].toLongOrNull() ?: return null
        if (System.currentTimeMillis() - ts > CLIMATE_SHOW_MS) return null
        return runCatching { CompanionCloud.ClimateMode.valueOf(parts[0]) }.getOrNull()
    }

    fun isCableSupported(c: Context): Boolean = !CompanionCloud.isT03(c)

    fun cableShown(c: Context): Boolean {
        val cd = CompanionCloud.current.data ?: return false
        return (cd.maybePlugged || cd.charging || cd.chargeCompleted) && isCableSupported(c)
    }

    private fun parseLockFields(raw: String): LongArray? {
        if (raw.isEmpty()) return null
        val f = raw.split(',')
        if (f.size != 3 || (f[0] != "1" && f[0] != "0")) return null
        val a = f[0].toLongOrNull() ?: return null
        val b = f[1].toLongOrNull() ?: return null
        val c = f[2].toLongOrNull() ?: return null
        return longArrayOf(a, b, c)
    }

    private fun lockStateFrom(raw: String, nowMs: Long): LockState {
        val f = parseLockFields(raw) ?: return LockState.UNKNOWN
        if (nowMs - f[2] > LOCK_KNOWN_MS) return LockState.UNKNOWN
        return if (f[0] == 1L) LockState.LOCKED else LockState.UNLOCKED
    }

    fun lockButton(c: Context): LockButton {
        if (!enabled(c) || sessionClosed(c)) return LockButton.UNKNOWN
        val st = lockStateFrom(sp(c).getString(K_LOCK, "").orEmpty(), System.currentTimeMillis())
        return LockButton(st, sendingLockAction)
    }

    fun noteLock(c: Context, locked: Boolean, dataMs: Long) {
        val prefs = sp(c)
        val before = prefs.getString(K_LOCK, "").orEmpty()
        val now = System.currentTimeMillis()
        val f = parseLockFields(before)
        val after = if (f != null && dataMs < f[1] && now - f[2] <= LOCK_KNOWN_MS) {
            if ((f[0] == 1L) == locked) "${f[0]},${f[1]},$now" else before
        } else {
            "${if (locked) "1" else "0"},$dataMs,$now"
        }
        if (after == before) return
        prefs.edit().putString(K_LOCK, after).apply()
        if (lockStateFrom(before, now) != lockStateFrom(after, now)) {
            CompanionWidgetUpdater.poke(c)
        }
    }

    fun observeCloud(c: Context, data: CompanionCloud.CarData?) {
        val locked = data?.locked ?: return
        val ts = data.carTimeMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        noteLock(c, locked, ts)
    }

    fun forgetLock(c: Context) {
        sp(c).edit().remove(K_LOCK).remove(K_CLIMATE_ON).remove(K_LAST).apply()
        CompanionWidgetUpdater.poke(c)
    }

    /** Ejecuta una orden en hilo de fondo con tracking de candado y clima para el widget. */
    @Throws(Exception::class)
    fun sendBlocking(
        ctx: Context,
        order: CompanionCloud.Order,
        tempC: Int = 22,
        mode: CompanionCloud.ClimateMode = CompanionCloud.ClimateMode.AUTO,
        openPct: Int = CompanionCloud.WINDOW_VENT_PCT,
    ): Boolean {
        val app = ctx.applicationContext
        if (order != CompanionCloud.Order.LOCK && order != CompanionCloud.Order.UNLOCK) {
            val ok = CompanionCloud.sendSync(app, order, tempC, mode, openPct)
            if (order == CompanionCloud.Order.CLIMATE_ON || order == CompanionCloud.Order.CLIMATE_OFF || order == CompanionCloud.Order.DEFROST) {
                noteClimateOrder(app, order, mode)
            }
            return ok
        }
        val isLock = order == CompanionCloud.Order.LOCK
        sendingLockAction = if (isLock) "lock" else "unlock"
        CompanionWidgetUpdater.poke(app)
        val ok = try {
            CompanionCloud.sendSync(app, order, tempC, mode)
        } catch (e: Exception) {
            sendingLockAction = null
            CompanionWidgetUpdater.poke(app)
            throw e
        }
        if (ok) {
            noteLock(app, isLock, System.currentTimeMillis())
            sendingLockAction = null
            CompanionWidgetUpdater.poke(app)
        } else {
            kotlin.concurrent.thread(name = "qc-lock-verify", isDaemon = true) {
                try {
                    Thread.sleep(VERIFY_DELAY_MS)
                    val verified = CompanionCloud.readLockedSync(app)
                    if (verified != null && verified == isLock) {
                        noteLock(app, isLock, System.currentTimeMillis())
                    }
                } catch (_: Throwable) {
                } finally {
                    sendingLockAction = null
                    CompanionWidgetUpdater.poke(app)
                }
            }
        }
        return ok
    }

    fun tapOrderPending(c: Context, what: String, code: Int): PendingIntent {
        val i = Intent(c, WidgetActionActivity::class.java)
            .setAction(WidgetActionActivity.ACTION_CAR_ORDER)
            .putExtra(WidgetActionActivity.EXTRA_WHAT, what)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        return PendingIntent.getActivity(
            c,
            RC_BASE + code,
            i,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
