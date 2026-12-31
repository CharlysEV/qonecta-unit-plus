package com.headqlink.unit.guest

import android.os.Parcelable
import android.util.Log
import java.io.File
import java.lang.reflect.Method

/**
 * The part of the shared storage that is a guest's own (`Android/data/<app>`): the system only lets an installed
 * app have one. A guest's goes inside Unit+'s; the rest of the storage it sees as it is.
 */
internal object GuestDisk {
    lateinit var hostPackage: String

    /** `StorageManager.getVolumeList` on its way back to whoever builds the paths of an app's own folders. */
    fun volumes(method: Method, result: Any?): Any? {
        if (method.name != "getVolumeList" || result !is Array<*>) return result
        val asker = Throwable().stackTrace
        if (asker.none { it.className == "android.os.Environment\$UserEnvironment" && it.methodName.startsWith("buildExternalStorageApp") }) return result
        val main = result.firstOrNull { v -> v != null && v.javaClass.getMethod("isPrimary").invoke(v) == true } as? Parcelable ?: return result
        return runCatching {
            val field = main.javaClass.getDeclaredField("mPath").apply { isAccessible = true }
            field.set(main, File(field.get(main) as File, "Android/data/$hostPackage/files/sd"))
            java.lang.reflect.Array.newInstance(main.javaClass, 1).also { java.lang.reflect.Array.set(it, 0, main) }
        }.onFailure { Log.w(GuestStore.TAG, "guest storage: $it") }.getOrDefault(result)
    }
}
