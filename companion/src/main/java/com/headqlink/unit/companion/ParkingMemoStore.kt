package com.headqlink.unit.companion

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.headqlink.unit.companion.CompanionI18n.tr
import kotlin.math.ceil

/**
 * Nota privada de «Dónde aparqué» + temporizador de parquímetro con aviso local 10 min antes de vencer.
 */
object ParkingMemoStore {

    private const val PREFS = "qc_parking_memo"
    private const val K_NOTE = "note"
    private const val K_PARKED_MS = "parked_ms"
    private const val K_DURATION_MIN = "duration_min"

    const val ACTION_PARKING_TIMER = "com.headqlink.unit.companion.PARKING_TIMER"
    private const val RC_ALARM = 4180
    private const val RC_OPEN_APP = 4182
    private const val NOTIF_ID_PARKING = 4181
    private const val COLOR_WARN = 0xFFFFB547.toInt()

    data class ParkingMemo(
        val note: String,
        val parkedAtMs: Long,
        val durationMin: Int,
    )

    internal fun remainingMinutes(memo: ParkingMemo, nowMs: Long): Int {
        if (memo.durationMin <= 0) return Int.MIN_VALUE
        val deadlineMs = memo.parkedAtMs + memo.durationMin.toLong() * 60_000L
        val diffMs = deadlineMs - nowMs
        return if (diffMs >= 0L) {
            ceil(diffMs / 60_000.0).toInt()
        } else {
            -(((-diffMs) + 59_999L) / 60_000L).toInt()
        }
    }

    fun load(ctx: Context): ParkingMemo? {
        val sp = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val note = sp.getString(K_NOTE, "")?.trim().orEmpty()
        val parkedAt = sp.getLong(K_PARKED_MS, 0L)
        val duration = sp.getInt(K_DURATION_MIN, 0)
        if (parkedAt <= 0L || (note.isBlank() && duration <= 0)) return null
        return ParkingMemo(note = note, parkedAtMs = parkedAt, durationMin = duration)
    }

    fun save(ctx: Context, note: String, durationMin: Int, nowMs: Long = System.currentTimeMillis()) {
        val app = ctx.applicationContext
        val cleanNote = note.trim()
        val cleanDur = durationMin.coerceAtLeast(0)
        if (cleanNote.isBlank() && cleanDur <= 0) {
            clear(app)
            return
        }
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(K_NOTE, cleanNote)
            .putLong(K_PARKED_MS, nowMs)
            .putInt(K_DURATION_MIN, cleanDur)
            .apply()
        scheduleAlarm(app, nowMs, cleanDur)
    }

    fun clear(ctx: Context) {
        val app = ctx.applicationContext
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        cancelAlarm(app)
        runCatching { app.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID_PARKING) }
    }

    private fun scheduleAlarm(ctx: Context, parkedAtMs: Long, durationMin: Int) {
        cancelAlarm(ctx)
        if (durationMin <= 0) return
        val leadMin = if (durationMin > 10) 10 else 0
        val fireAt = parkedAtMs + (durationMin - leadMin).toLong() * 60_000L
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = alarmPending(ctx)
        runCatching {
            if (Build.VERSION.SDK_INT >= 23) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pi)
            } else {
                am.set(AlarmManager.RTC_WAKEUP, fireAt, pi)
            }
        }
    }

    private fun cancelAlarm(ctx: Context) {
        runCatching { ctx.getSystemService(AlarmManager::class.java)?.cancel(alarmPending(ctx)) }
    }

    private fun alarmPending(ctx: Context): PendingIntent {
        val i = Intent(ctx, ParkingTimerReceiver::class.java).setAction(ACTION_PARKING_TIMER)
        return PendingIntent.getBroadcast(
            ctx,
            RC_ALARM,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    internal fun postTimerNotification(ctx: Context) {
        val app = ctx.applicationContext
        CompanionI18n.init(app)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val memo = load(app) ?: return
        val nm = app.getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(
            VehicleSafetyAlertMonitor.CHANNEL_VEHICLE_SAFETY,
            tr(
                "Seguridad y descuidos del coche",
                "Vehicle safety & oversight alerts",
                "Fahrzeug-Sicherheitshinweise",
                "Avvisi sicurezza auto",
                "Alertas de segurança do carro",
            ),
            NotificationManager.IMPORTANCE_HIGH,
        )
        nm.createNotificationChannel(ch)

        val rem = remainingMinutes(memo, System.currentTimeMillis())
        val title = if (rem <= 0) {
            tr(
                "🅿️ Tiempo de parquímetro agotado",
                "🅿️ Parking timer expired",
                "🅿️ Parkzeit abgelaufen",
                "🅿️ Tempo parcheggio scaduto",
                "🅿️ Tempo de estacionamento esgotado",
            )
        } else {
            tr(
                "🅿️ Parquímetro · quedan $rem min",
                "🅿️ Parking meter · $rem min left",
                "🅿️ Parkuhr · noch $rem Min.",
                "🅿️ Parcometro · mancano $rem min",
                "🅿️ Parquímetro · faltam $rem min",
            )
        }
        val noteLine = memo.note.ifBlank {
            tr("Plaza guardada en Mi coche", "Saved spot in My Car", "Gespeicherter Parkplatz", "Posto salvato in Auto", "Lugar guardado")
        }
        val openPending = PendingIntent.getActivity(
            app,
            RC_OPEN_APP,
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(app, VehicleSafetyAlertMonitor.CHANNEL_VEHICLE_SAFETY)
            .setSmallIcon(R.drawable.ic_stat_charge)
            .setColor(COLOR_WARN)
            .setContentTitle(title)
            .setContentText(noteLine)
            .setStyle(NotificationCompat.BigTextStyle().bigText(noteLine))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .build()
        runCatching { nm.notify(NOTIF_ID_PARKING, n) }
    }
}

class ParkingTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ParkingMemoStore.ACTION_PARKING_TIMER) return
        ParkingMemoStore.postTimerNotification(context)
    }
}
