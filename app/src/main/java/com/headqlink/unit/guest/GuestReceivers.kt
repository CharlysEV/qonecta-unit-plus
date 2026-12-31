package com.headqlink.unit.guest

import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log

/**
 * The receivers a guest declares in its manifest. The system cannot find them (it does not know the package), so a
 * message a guest sends to itself is handed over here; the ones it registers while running go through the system.
 */
internal object GuestReceivers {
    private const val TAG = GuestStore.TAG
    private val main = Handler(Looper.getMainLooper())

    /** The guest's Application, started if it was not, or null when there is no such guest. */
    lateinit var application: (String) -> Application?
    /** The receivers of the guests in this process an intent is for. */
    lateinit var targets: (Intent) -> List<ComponentName>

    /** Hands [intent] to every manifest receiver it is for. True when it named one of them, so the system must not see it. */
    fun deliver(intent: Intent, resultTo: Any? = null): Boolean {
        val found = targets(intent)
        val named = intent.component != null && found.isNotEmpty()
        if (found.isEmpty()) return false
        main.post {
            for (c in found) receive(c, Intent(intent))
            if (named && resultTo != null) runCatching {
                resultTo.javaClass.methods.first { it.name == "performReceive" && it.parameterTypes.size == 7 }
                    .invoke(resultTo, intent, -1, null, null, false, false, 0)
            }.onFailure { Log.d(TAG, "guest broadcast result: $it") }
        }
        return named
    }

    fun receive(name: ComponentName, intent: Intent) {
        val app = application(name.packageName) ?: return
        runCatching {
            val receiver = app.classLoader.loadClass(name.className).getDeclaredConstructor().apply { isAccessible = true }
                .newInstance() as BroadcastReceiver
            intent.setExtrasClassLoader(app.classLoader)
            intent.component = name
            pending()?.let { BroadcastReceiver::class.java.getMethod("setPendingResult", it.javaClass).invoke(receiver, it) }
            receiver.onReceive(app, intent)
        }.onFailure { Log.w(TAG, "guest receiver ${name.shortClassName} failed", it) }
    }

    /** What `goAsync()` hands back; made so that finishing it asks nothing of the system. */
    private fun pending(): Any? = runCatching {
        BroadcastReceiver.PendingResult::class.java.getDeclaredConstructor(
            Int::class.javaPrimitiveType, String::class.java, Bundle::class.java, Int::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, IBinder::class.java,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
        ).apply { isAccessible = true }.newInstance(0, null, null, 2 /* TYPE_UNREGISTERED */, false, false, null, 0, 0)
    }.getOrNull()
}
