package com.headqlink.unit.guest

import android.net.Uri
import android.os.IBinder
import android.util.Log
import java.lang.reflect.Method
import java.util.concurrent.CopyOnWriteArrayList

/**
 * "Tell me when this data changes" for a guest's own content providers. The system only keeps observers of
 * providers it knows; those of a guest live and are told here, in its own process.
 */
internal object GuestContent {
    private class Watcher(val uri: Uri, val below: Boolean, val observer: Any, val binder: IBinder?)

    private val watchers = CopyOnWriteArrayList<Watcher>()
    private val observerClass: Class<*> by lazy { Class.forName("android.database.IContentObserver") }

    /** Whether an authority is a guest's. */
    var owned: (String) -> Boolean = { false }

    fun handle(method: Method, args: Array<Any?>?): GuestSystem.Answer? {
        val a = args ?: return null
        when (method.name) {
            "registerContentObserver" -> {
                val uri = a.firstOrNull { it is Uri } as? Uri ?: return null
                if (!owned(uri.authority.orEmpty())) return null
                val observer = a.firstOrNull { observerClass.isInstance(it) } ?: return GuestSystem.Answer(null)
                watchers += Watcher(uri, a.firstOrNull { it is Boolean } as? Boolean ?: false, observer, binderOf(observer))
                return GuestSystem.Answer(null)
            }
            "unregisterContentObserver" -> {
                val binder = a.firstOrNull { observerClass.isInstance(it) }?.let(::binderOf) ?: return null
                val mine = watchers.filter { it.binder === binder }
                watchers.removeAll(mine.toSet())
                return if (mine.isEmpty()) null else GuestSystem.Answer(null)
            }
            "notifyChange" -> {
                val i = a.indexOfFirst { it is Uri || (it is Array<*> && it.isArrayOf<Uri>()) }
                if (i < 0) return null
                val all = (a[i] as? Uri)?.let { listOf(it) } ?: (a[i] as Array<*>).filterIsInstance<Uri>()
                val (mine, others) = all.partition { owned(it.authority.orEmpty()) }
                if (mine.isEmpty()) return null
                val from = a.firstOrNull { observerClass.isInstance(it) }?.let(::binderOf)
                val wantsOwn = a.firstOrNull { it is Boolean } as? Boolean ?: false
                for (uri in mine) tell(uri, from, wantsOwn)
                if (others.isEmpty()) return GuestSystem.Answer(null)
                a[i] = others.toTypedArray()
            }
        }
        return null
    }

    private fun tell(uri: Uri, from: IBinder?, wantsOwn: Boolean) {
        for (w in watchers) {
            if (!matches(w.uri, w.below, uri)) continue
            val own = from != null && w.binder === from
            if (own && !wantsOwn) continue
            runCatching {
                val etc = observerClass.methods.firstOrNull { it.name == "onChangeEtc" }
                if (etc != null) etc.invoke(w.observer, own, arrayOf(uri), 0, 0)
                else observerClass.methods.first { it.name == "onChange" }.invoke(w.observer, own, uri, 0)
            }.onFailure { Log.d(GuestStore.TAG, "guest observer: $it") }
        }
    }

    /** Pure: as the system: the same address, below it when asked, or above it (a parent hears of its children). */
    fun matches(watched: Uri, below: Boolean, changed: Uri): Boolean {
        if (watched.authority != changed.authority) return false
        val w = watched.pathSegments
        val c = changed.pathSegments
        if (w == c) return true
        if (c.size > w.size) return below && c.subList(0, w.size) == w
        return w.subList(0, c.size) == c
    }

    private fun binderOf(observer: Any): IBinder? =
        runCatching { observerClass.getMethod("asBinder").invoke(observer) as? IBinder }.getOrNull()
}
