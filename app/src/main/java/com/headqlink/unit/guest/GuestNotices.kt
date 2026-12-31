package com.headqlink.unit.guest

import com.andrerinas.openheadunit.R
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.os.IBinder
import android.util.Log

/**
 * A guest's notices, posted as Unit+'s. The system draws a notice with the resources of the package that sent it and
 * a guest's are out of its reach, so its pictures are drawn here first and its custom layouts give way to the
 * standard one. A guest with a foreground service (a player) also keeps its process alive this way.
 */
internal object GuestNotices {
    private const val TAG = GuestStore.TAG
    private const val CHANNEL = "qu_guest"
    private const val HOLD_ID = 0x51475545

    lateinit var host: Application
    /** The Application of a guest in this process, to read its pictures. */
    var guestContext: () -> Context? = { null }

    @Volatile var guestInForeground = false
        private set

    private val posted = HashSet<Pair<String?, Int>>()

    /** The names of a guest's notices and Unit+'s must not meet: "close all" from a guest closes only its own. */
    @Synchronized
    fun handle(method: java.lang.reflect.Method, args: Array<Any?>): GuestSystem.Answer? {
        when (method.name) {
            // (package, package, tag, id, notification, user) and (package, package, tag, id, user)
            "enqueueNotificationWithTag", "cancelNotificationWithTag" -> {
                val at = args.indexOfFirst { it is Int }
                if (at < 1) return null
                args[at - 1] = "guest:" + (args[at - 1] as? String).orEmpty()
                val key = args[at - 1] as String to args[at] as Int
                val notice = args.firstOrNull { it is Notification } as? Notification ?: run { posted -= key; return null }
                adopt(notice)
                posted += key
            }
            "cancelAllNotifications" -> {
                val manager = host.getSystemService(NotificationManager::class.java)
                val mine = posted.toList().also { posted.clear() }
                main.post { for ((tag, id) in mine) manager.cancel(tag?.removePrefix("guest:"), id) }
                return GuestSystem.Answer(null)
            }
        }
        return null
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** Rewrites a guest's notification in place so that the system can show it. */
    fun adopt(n: Notification) {
        val guest = guestContext()
        val small = picture(guest, n.smallIcon) ?: Icon.createWithResource(host, android.R.drawable.stat_notify_more)
        set(n, "mSmallIcon", small)
        n.icon = 0
        n.getLargeIcon()?.let { set(n, "mLargeIcon", picture(guest, it)) }
        @Suppress("DEPRECATION")
        run { n.contentView = null; n.bigContentView = null; n.headsUpContentView = null; n.tickerView = null; n.sound = null }
        n.extras?.let { e ->
            e.putParcelable("android.appInfo", host.applicationInfo)
            (e.get(Notification.EXTRA_LARGE_ICON_BIG) as? Icon)?.let { e.putParcelable(Notification.EXTRA_LARGE_ICON_BIG, picture(guest, it)) }
            // A style with a layout of its own needs the guest's resources; the media one does not.
            if (e.getString(Notification.EXTRA_TEMPLATE)?.contains("Decorated") == true) e.remove(Notification.EXTRA_TEMPLATE)
        }
        n.actions?.forEach { action -> runCatching { set(action, "mIcon", picture(guest, action.getIcon())) } }
    }

    private fun picture(guest: Context?, icon: Icon?): Icon? {
        icon ?: return null
        if (runCatching { icon.type }.getOrDefault(-1) == Icon.TYPE_BITMAP) return icon
        val drawable = runCatching { icon.loadDrawable(guest ?: host) }.getOrNull() ?: return null
        val size = (48 * host.resources.displayMetrics.density).toInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(Canvas(bitmap))
        return Icon.createWithBitmap(bitmap)
    }

    private fun set(target: Any, field: String, value: Any?) {
        runCatching { target.javaClass.getDeclaredField(field).apply { isAccessible = true }.set(target, value) }
            .onFailure { Log.d(TAG, "guest notice $field: $it") }
    }

    /** A guest's service said "I am in the foreground" (or no longer): Unit+ holds the process for it. */
    fun foreground(on: Boolean) {
        if (on == guestInForeground) return
        guestInForeground = on
        // Off: the service itself leaves. Stopped from here before it had shown itself, the system would close the guest.
        runCatching { if (on) host.startForegroundService(Intent(host, GuestSlots.mine.hold)) else GuestHoldService.running?.stopSelf() }
            .onFailure { Log.w(TAG, "guest in foreground=$on: $it") }
        Log.i(TAG, "guest working in the background: $on")
    }

    fun hold(service: Service) {
        val manager = host.getSystemService(NotificationManager::class.java)
        runCatching { manager.createNotificationChannel(NotificationChannel(CHANNEL, host.qg(R.string.qg_apps), NotificationManager.IMPORTANCE_LOW)) }
        val name = guestContext()?.let { c -> runCatching { c.applicationInfo.loadLabel(c.packageManager).toString() }.getOrNull() }
        val n = Notification.Builder(host, CHANNEL).setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(name ?: host.qg(R.string.qg_apps)).setContentText(host.qg(R.string.qg_running)).setOngoing(true).build()
        runCatching { service.startForeground(HOLD_ID + GuestSlots.mine.index, n) }.onFailure { Log.w(TAG, "guest hold: $it") }
    }
}

/** Keeps the guests' process going while one of them works in the background (music, a download). */
open class GuestHoldService : Service() {
    class S1 : GuestHoldService()
    class S2 : GuestHoldService()

    companion object { @Volatile internal var running: GuestHoldService? = null }
    override fun onDestroy() { running = null; super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        GuestNotices.hold(this)
        running = this
        if (!GuestNotices.guestInForeground) stopSelf()
        return START_NOT_STICKY
    }
}
