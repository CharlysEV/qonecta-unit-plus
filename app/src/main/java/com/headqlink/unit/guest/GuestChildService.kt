package com.headqlink.unit.guest

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.Process
import android.util.Log

/**
 * A process of its own for the services a guest wants apart (a browser draws each page in one): the system starts
 * one of these, and the guest's service is put to work inside.
 */
open class GuestChildService : Service() {
    override fun onBind(intent: Intent): IBinder? {
        val inner = GuestRelay.inner(this, intent) ?: return null
        return runCatching { GuestRuntime.childBinder(inner) }
            .onFailure { Log.e(GuestStore.TAG, "guest child ${inner.component?.shortClassName}", it) }.getOrNull()
    }

    override fun onDestroy() {
        super.onDestroy()
        // The next page starts from scratch: a browser's process is good for one life only.
        Process.killProcess(Process.myPid())
    }

    class C0 : GuestChildService()
    class C1 : GuestChildService()
    class C2 : GuestChildService()
    class C3 : GuestChildService()
    class C4 : GuestChildService()
    class C5 : GuestChildService()
    class C6 : GuestChildService()
    class C7 : GuestChildService()
    class C8 : GuestChildService()
    class C9 : GuestChildService()
    class C10 : GuestChildService()
    class C11 : GuestChildService()
    class C12 : GuestChildService()
    class C13 : GuestChildService()
    class C14 : GuestChildService()
    class C15 : GuestChildService()
    class C16 : GuestChildService()
    class C17 : GuestChildService()
    class C18 : GuestChildService()
    class C19 : GuestChildService()
    class C20 : GuestChildService()
    class C21 : GuestChildService()
    class C22 : GuestChildService()
    class C23 : GuestChildService()
}

/** Which of the borrowed processes does which of the guest's services. */
internal object GuestChildren {
    /** Those of this guest's place ([GuestSlots]): two browsers open at once never share one. */
    private val SLOTS = Array<Class<*>>(GuestSlots.CHILDREN) {
        Class.forName(GuestChildService::class.java.name + "\$C" + (GuestSlots.mine.index * GuestSlots.CHILDREN + it))
    }
    private val taken = arrayOfNulls<String>(SLOTS.size)
    private val byConnection = HashMap<IBinder, Int>()

    /** The service the system must start for [wanted], or null when all are busy. */
    @Synchronized
    fun assign(context: Context, wanted: ComponentName, instance: String?, connection: IBinder?, inner: Intent): Intent? {
        val who = wanted.flattenToString() + "#" + instance.orEmpty()
        var slot = taken.indexOf(who)
        if (slot < 0) slot = taken.indexOf(null)
        if (slot < 0) { Log.w(GuestStore.TAG, "guest child: no process left for ${wanted.shortClassName}"); return null }
        taken[slot] = who
        connection?.let { byConnection[it] = slot }
        Log.i(GuestStore.TAG, "guest child ${wanted.shortClassName} in process $slot")
        return GuestRelay.wrap(context.packageName, SLOTS[slot], Intent(inner).setComponent(wanted))
    }

    @Synchronized
    fun released(connection: IBinder?) {
        val slot = byConnection.remove(connection ?: return) ?: return
        if (slot !in byConnection.values) taken[slot] = null
    }
}
