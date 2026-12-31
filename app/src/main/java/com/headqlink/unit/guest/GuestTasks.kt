package com.headqlink.unit.guest

import android.app.Activity
import android.app.Instrumentation
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.lang.ref.WeakReference

/**
 * "This screen exists only once": the system sees every guest screen as the same borrowed one, so it cannot tell
 * that the one asked for is already open and opens another. Decided here, among the guest's own screens.
 */
internal object GuestTasks {
    /** What an intent says about the screens already open. */
    const val SCREEN_FLAGS = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or
        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_PREVIOUS_IS_TOP

    enum class Way { NEW, NEW_OVER, REUSE }

    private val screens = ArrayList<WeakReference<Activity>>()
    private var leaving: List<Activity> = emptyList()
    private val main = Handler(Looper.getMainLooper())

    lateinit var instrumentation: Instrumentation

    fun created(activity: Activity) {
        synchronized(screens) { screens.removeAll { it.get() == null }; screens.add(WeakReference(activity)) }
        val old = leaving
        leaving = emptyList()
        if (old.isNotEmpty()) main.post { old.forEach { if (!it.isFinishing) it.finish() } }
    }

    fun destroyed(activity: Activity) {
        synchronized(screens) { screens.removeAll { it.get() == null || it.get() === activity } }
    }

    fun top(): Activity? = alive().lastOrNull()

    /** True while the first of the guest's open screens is a [className]. */
    fun beganWith(className: String): Boolean = alive().firstOrNull()?.javaClass?.name == className

    private fun alive(): List<Activity> =
        synchronized(screens) { screens.mapNotNull { it.get() } }.filter { !it.isFinishing && !it.isDestroyed }

    /**
     * What the system tells of the task the guest is in, with the guest's own screens in it instead of the borrowed
     * ones. Element took the borrowed screen for an intruder and started itself again and again.
     */
    fun disguise(info: Any?) {
        val open = alive()
        if (info == null || open.isEmpty()) return
        fun name(a: Activity) = ComponentName(a.packageName, a.javaClass.name)
        fun borrowed(c: ComponentName?) = c != null && c.packageName == hostPackage
        for ((field, screen) in listOf("topActivity" to open.last(), "baseActivity" to open.first(), "origActivity" to open.first(), "realActivity" to open.first())) runCatching {
            val f = info.javaClass.getField(field)
            if (borrowed(f.get(info) as? ComponentName)) f.set(info, name(screen))
        }
        runCatching {
            val base = info.javaClass.getField("baseIntent").get(info) as? Intent
            if (borrowed(base?.component)) base?.component = name(open.first())
        }
    }

    lateinit var hostPackage: String

    /** Pure: what to do when [index] is where the wanted screen already is among [count] (-1: nowhere). */
    fun way(index: Int, count: Int, launchMode: Int, flags: Int): Way {
        if (index < 0 || flags and Intent.FLAG_ACTIVITY_CLEAR_TASK != 0) return Way.NEW
        val single = launchMode >= ActivityInfo.LAUNCH_SINGLE_TASK
        val onTop = single || launchMode == ActivityInfo.LAUNCH_SINGLE_TOP || flags and Intent.FLAG_ACTIVITY_SINGLE_TOP != 0
        return when {
            single -> Way.REUSE
            flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0 -> if (onTop) Way.REUSE else Way.NEW_OVER
            onTop && index == count - 1 -> Way.REUSE
            else -> Way.NEW
        }
    }

    /** True when a screen already open took the intent; false when a new one must be opened. */
    fun reuse(target: ComponentName, info: ActivityInfo, intent: Intent, windowed: Boolean): Boolean {
        val all = alive().filter { it.packageName == target.packageName }
        val className = info.targetActivity ?: target.className
        val index = all.indexOfLast { it.javaClass.name == className }
        when (way(index, all.size, info.launchMode, intent.flags)) {
            Way.NEW -> {
                // In a place of Unit+ the task is Unit+'s and the system may not clear it: the guest's own screens go.
                if (windowed && intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK != 0) leaving = all
                return false
            }
            Way.NEW_OVER -> { leaving = all.drop(index); return false }
            Way.REUSE -> {
                val screen = all[index]
                val above = all.drop(index + 1)
                val given = Intent(intent).setComponent(ComponentName(target.packageName, className))
                main.post {
                    for (a in above.asReversed()) a.finish()
                    runCatching {
                        given.setExtrasClassLoader(screen.classLoader)
                        instrumentation.callActivityOnNewIntent(screen, given)
                    }.onFailure { Log.w(GuestStore.TAG, "guest screen ${screen.localClassName} refused its new intent", it) }
                }
                return true
            }
        }
    }
}
