package com.headqlink.unit.guest

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.io.File

/**
 * A process for each open guest, as in any Android: one that crashes does not take the others with it, and the music
 * of one goes on while another is on screen. There are [COUNT]; when all are busy, the guest used longest ago that is
 * not working in the background leaves its place.
 */
object GuestSlots {
    const val COUNT = 3
    /** Processes each guest can ask for on top of its own (a browser draws each page in one). */
    const val CHILDREN = 8

    class Slot internal constructor(
        val index: Int, val screen: Class<*>, val window: Class<*>,
        val receiver: Class<*>, val relay: Class<*>, val hold: Class<*>,
    ) {
        val process = if (index == 0) ":guest" else ":guest$index"
        val children = (index * CHILDREN until (index + 1) * CHILDREN).map { ":guestc$it" }
    }

    val all = listOf(
        Slot(0, GuestStubActivity::class.java, GuestWindowStubActivity::class.java, GuestRelayReceiver::class.java, GuestRelayService::class.java, GuestHoldService::class.java),
        Slot(1, GuestStubActivity.S1::class.java, GuestWindowStubActivity.S1::class.java, GuestRelayReceiver.S1::class.java, GuestRelayService.S1::class.java, GuestHoldService.S1::class.java),
        Slot(2, GuestStubActivity.S2::class.java, GuestWindowStubActivity.S2::class.java, GuestRelayReceiver.S2::class.java, GuestRelayService.S2::class.java, GuestHoldService.S2::class.java),
    )

    /**
     * The place this process is (its own children count as it). Known from the start: once a guest is in, the process
     * answers to the guest's name, and its next screens would go to the first place, another guest's.
     */
    @Volatile lateinit var mine: Slot
        private set

    /** First thing in a guest's process, before it takes the guest's name. */
    fun settle(process: String = Application.getProcessName()) {
        check(process.contains(":guest")) { "not a guest's process: $process" }
        mine = all[indexOf(process)]
        Log.i(GuestStore.TAG, "guest place ${mine.index}")
    }

    /** Pure: the place a process name belongs to; 0 for any other process. */
    fun indexOf(process: String): Int {
        val tail = process.substringAfter(":guest", "")
        val child = tail.startsWith("c")
        val n = tail.removePrefix("c").toIntOrNull() ?: return 0
        return (if (child) n / CHILDREN else n).coerceIn(0, COUNT - 1)
    }

    /** One place as Unit+ sees it: who was last in it, when, and whether it is alive or working in the background. */
    data class Seat(val pkg: String?, val used: Long, val alive: Boolean, val working: Boolean, val inView: Boolean = false)

    /** Pure: where [pkg] goes. Its own place, else a free one (an empty one before another app's), else the one that matters least. */
    fun choose(seats: List<Seat>, pkg: String): Int {
        seats.indexOfFirst { it.pkg == pkg }.let { if (it >= 0) return it }
        seats.indices.filter { !seats[it].alive }.minByOrNull { if (seats[it].pkg == null) Long.MIN_VALUE else seats[it].used }?.let { return it }
        return seats.indices.minWith(compareBy({ seats[it].inView }, { seats[it].working }, { seats[it].used }))
    }

    /** The guests the driver is looking at: they never leave to make room. */
    @Volatile var inView: Set<String> = emptySet()

    private var owners: Array<Pair<String, Long>?>? = null
    private fun file(ctx: Context) = File(GuestStore.root(ctx).apply { mkdirs() }, "slots.txt")

    private fun owners(ctx: Context): Array<Pair<String, Long>?> = owners ?: arrayOfNulls<Pair<String, Long>>(COUNT).also { list ->
        runCatching {
            file(ctx).takeIf { it.isFile }?.readLines()?.forEach { l -> l.split(' ').let { list[it[0].toInt()] = it[1] to it[2].toLong() } }
        }
        owners = list
    }

    internal fun processes(ctx: Context): List<ActivityManager.RunningAppProcessInfo> =
        runCatching { ctx.getSystemService(ActivityManager::class.java).runningAppProcesses }.getOrNull().orEmpty()

    private fun seats(ctx: Context, keep: Set<String> = emptySet()): List<Seat> {
        val who = owners(ctx)
        val running = processes(ctx)
        return all.map { slot ->
            val p = running.firstOrNull { it.processName == ctx.packageName + slot.process }
            val pkg = who[slot.index]?.first
            Seat(pkg, who[slot.index]?.second ?: 0L, p != null,
                p != null && p.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE, pkg in inView || pkg in keep)
        }
    }

    /** The guest that would have to close for [pkg] to open while those in [keep] stay; null when there is room. */
    @Synchronized
    fun leavesFor(ctx: Context, pkg: String, keep: Set<String>): String? {
        val seats = seats(ctx, keep)
        return seats[choose(seats, pkg)].takeIf { it.alive && it.pkg != pkg }?.pkg
    }

    /** The driver has [pkg] in front now. */
    @Synchronized
    fun used(ctx: Context, pkg: String) {
        val slot = place(ctx, pkg) ?: return
        owners(ctx)[slot.index] = pkg to System.currentTimeMillis()
        save(ctx)
    }

    private fun save(ctx: Context) = runCatching {
        file(ctx).writeText(owners(ctx).withIndex().filter { it.value != null }.joinToString("\n") { "${it.index} ${it.value!!.first} ${it.value!!.second}" })
    }

    /** Memory of each open guest with the processes it asked for, in MB. Slow: not from the screen's thread. */
    fun memoryMb(ctx: Context): Map<String, Int> {
        val running = processes(ctx)
        return all.mapNotNull { slot ->
            val pkg = place(slot) ?: return@mapNotNull null
            val names = (slot.children + slot.process).map { ctx.packageName + it }
            val pids = running.filter { it.processName in names }.map { it.pid }.toIntArray()
            if (pids.isEmpty()) null
            else pkg to ctx.getSystemService(ActivityManager::class.java).getProcessMemoryInfo(pids).sumOf { it.totalPss } / 1024
        }.toMap()
    }

    @Synchronized
    private fun place(slot: Slot): String? = owners?.get(slot.index)?.first

    /** Unit+ is about to open [pkg]: its place, emptied first when another guest was in it. */
    @Synchronized
    fun take(ctx: Context, pkg: String): Slot {
        val who = owners(ctx)
        val seats = seats(ctx)
        val slot = all[choose(seats, pkg)]
        if (seats[slot.index].alive && seats[slot.index].pkg != pkg) {
            Log.i(GuestStore.TAG, "guest place ${slot.index}: ${seats[slot.index].pkg} leaves, $pkg comes in")
            GuestDiary.collectNow(ctx)
            empty(ctx, slot)
        }
        who[slot.index] = pkg to System.currentTimeMillis()
        save(ctx)
        return slot
    }

    /** The place [pkg] was last given, still its own; null when another took it. */
    @Synchronized
    fun place(ctx: Context, pkg: String): Slot? = all.firstOrNull { owners(ctx)[it.index]?.first == pkg }

    /** The place where [pkg] is alive right now, or null. */
    fun alive(ctx: Context, pkg: String): Slot? =
        place(ctx, pkg)?.takeIf { slot -> processes(ctx).any { p -> p.processName == ctx.packageName + slot.process } }

    /** Closes a guest for good (its screens, its process and those it had asked for). */
    fun stop(ctx: Context, pkg: String) {
        place(ctx, pkg)?.let { empty(ctx, it) }
    }

    private fun tasks(ctx: Context, slot: Slot) = ctx.getSystemService(ActivityManager::class.java).appTasks.filter {
        runCatching { it.taskInfo?.baseIntent?.component?.className == slot.screen.name }.getOrDefault(false)
    }

    /** Brings a guest left in the background back as it was; false when it has nothing open. */
    fun bringBack(ctx: Context, pkg: String): Boolean = runCatching {
        val slot = alive(ctx, pkg) ?: return false
        val task = tasks(ctx, slot).firstOrNull { (it.taskInfo?.numActivities ?: 0) > 0 } ?: return false
        task.moveToFront()
        true
    }.getOrDefault(false)

    private fun empty(ctx: Context, slot: Slot) {
        runCatching { tasks(ctx, slot).forEach { it.finishAndRemoveTask() } }
        val names = (slot.children + slot.process).map { ctx.packageName + it }
        processes(ctx).filter { it.processName in names }.forEach { Process.killProcess(it.pid) }
        // The system must have seen it go before another is asked for in the same place.
        val limit = SystemClock.uptimeMillis() + 600
        while (SystemClock.uptimeMillis() < limit && processes(ctx).any { it.processName in names }) SystemClock.sleep(20)
    }
}
