package com.headqlink.unit.guest

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log

/**
 * Where the system knocks when something a guest left for later comes due: an alarm, the button of a notice, a
 * download that ends. It can only call components it knows, so a guest's go out as these, with the guest's own
 * intent inside, and are handed over here. Same process as the guest, started by the system if it was gone.
 */
open class GuestRelayReceiver : BroadcastReceiver() {
    class S1 : GuestRelayReceiver()
    class S2 : GuestRelayReceiver()

    override fun onReceive(context: Context, intent: Intent) {
        val inner = GuestRelay.inner(context, intent) ?: return
        val name = inner.component ?: return
        GuestReceivers.receive(name, inner)
    }
}

open class GuestRelayService : Service() {
    class S1 : GuestRelayService()
    class S2 : GuestRelayService()

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Asked as a foreground service, it must show itself within seconds; the guest's own notice comes after.
        GuestNotices.hold(this)
        intent?.let { GuestRelay.inner(this, it) }?.let { GuestServices.startHere(it) }
        if (!GuestNotices.guestInForeground) { stopForeground(true); stopSelf(startId) }
        return START_NOT_STICKY
    }
}

internal object GuestRelay {
    fun inner(context: Context, intent: Intent): Intent? = runCatching {
        intent.setExtrasClassLoader(context.classLoader)
        val inner = intent.getParcelableExtra<Intent>(GuestStore.EXTRA_GUEST_INTENT) ?: return null
        // What the system adds when it goes off (which button, the text typed, how long it was late).
        intent.extras?.let { extra -> extra.remove(GuestStore.EXTRA_GUEST_INTENT); if (!extra.isEmpty) inner.putExtras(extra) }
        inner.sourceBounds = intent.sourceBounds
        inner
    }.onFailure { Log.w(GuestStore.TAG, "guest relay: $it") }.getOrNull()

    /** The intent the system will keep: ours, holding the guest's. Two that differ inside must differ outside too. */
    fun wrap(hostPackage: String, relay: Class<*>, inner: Intent): Intent =
        Intent().setClassName(hostPackage, relay.name).putExtra(GuestStore.EXTRA_GUEST_INTENT, inner)
            .setIdentifier(identity(inner)).addFlags(inner.flags and Intent.FLAG_RECEIVER_FOREGROUND)

    fun identity(inner: Intent): String =
        listOf(inner.component?.flattenToString(), inner.action, inner.dataString, inner.type, inner.categories?.sorted(), inner.identifier).joinToString("|")
}
