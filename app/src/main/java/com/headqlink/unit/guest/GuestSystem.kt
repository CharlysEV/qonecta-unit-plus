package com.headqlink.unit.guest

import android.os.Process
import android.util.Log
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * What a guest hears when it asks a system service about itself. The system knows nothing of a guest, and says so
 * with an exception where an installed app gets a plain answer: most apps do not expect it and close.
 */
internal object GuestSystem {
    private const val TAG = GuestStore.TAG

    /** The answer to a call taken over here; null means "ask the system". */
    class Answer(val value: Any?)

    private val told: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Services about things only an installed app has: widgets, launcher shortcuts, slices. A guest has none. */
    private val EMPTY = setOf("appwidget", "shortcut", "slice")

    fun answer(service: String, method: Method, args: Array<Any?>?): Answer? {
        when (service) {
            in EMPTY -> return Answer(if (method.name == "getMaxShortcutCountPerActivity") 5 else defaultFor(method))
            // The guest's own idea of its uid (see GuestRuntime.prepareApk) is not the one the space is counted by.
            "mount", "storagestats" -> args?.indices?.forEach { if (args[it] == Process.SYSTEM_UID) args[it] = Process.myUid() }
        }
        return null
    }

    /**
     * The system refused: when it is only because it does not know the guest, a harmless answer. A refusal for a
     * permission the app lacks goes on to the app, which is ready for that one.
     */
    fun refused(service: String, method: Method, e: Throwable): Answer? {
        if (e !is SecurityException && e !is IllegalArgumentException) return null
        val why = e.message.orEmpty()
        if (UNKNOWN.none { it.containsMatchIn(why) }) return null
        if (told.add("$service.${method.name}")) Log.i(TAG, "guest: $service.${method.name} answered here ($why)".take(220))
        return Answer(defaultFor(method))
    }

    private val UNKNOWN = listOf(
        "does not belong to", "doesn't belong to", "[Uu]id mismatch", "uid .* does not have .*STORAGE_INTERNAL",
        "[Uu]nknown package", "Unknown component", "Unknown calling package", "Failed to find provider",
        "is not owned by uid", "not owned by", "Bad call: specified package", "Package .* not found", "No such package",
        "Calling (uid|package)", "cannot be found", "Given calling package", "Invalid package", "not in the calling uid",
        "from provider com\\.google\\.android\\.gsf", "com\\.google\\.android\\.gsf\\.gservices",
    ).map { Regex(it) }

    /** Pure: a resource the system is to look up: Android's own stay, one of the guest's is none (0). */
    fun knownResource(id: Int): Int = if (id ushr 24 == 0x01) id else 0

    /** Pure: a feature or library of Android that only a car has. */
    fun carOnly(name: String?): Boolean =
        name != null && (name == "android.hardware.type.automotive" || CAR.any { name == it || name.startsWith("$it.") })

    private val CAR = listOf("android.car", "com.android.car", "android.software.car")

    /** A harmless answer of the type the caller expects. */
    fun defaultFor(method: Method): Any? {
        val type = method.returnType
        return when {
            type == java.lang.Boolean.TYPE -> false
            type == java.lang.Integer.TYPE -> 0
            type == java.lang.Long.TYPE -> 0L
            type == java.lang.Float.TYPE -> 0f
            type == java.lang.Double.TYPE -> 0.0
            type.isArray -> java.lang.reflect.Array.newInstance(type.componentType!!, 0)
            type == java.util.List::class.java -> emptyList<Any>()
            type == java.util.Map::class.java -> emptyMap<Any, Any>()
            type.name == "android.content.pm.ParceledListSlice" -> GuestInstaller.slice(emptyList())
            else -> null
        }
    }
}
