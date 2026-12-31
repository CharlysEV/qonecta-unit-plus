package com.headqlink.unit.guest

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobService
import android.content.Context
import android.net.ConnectivityManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PersistableBundle
import android.util.Log
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * A guest's scheduled jobs (WorkManager's among them), run here while the guest is open: the system would look for
 * their service in a package it does not know. Waits, repeats and "with network" are honoured; what asks for the
 * car to be idle or charging is left waiting.
 */
internal object GuestJobs {
    private const val TAG = GuestStore.TAG
    private const val RETRY_MS = 30_000L

    private class Job(val info: JobInfo) { var running: JobService? = null; var tries = 0; var stopped = false }

    private val main = Handler(Looper.getMainLooper())
    private val jobs = LinkedHashMap<Int, Job>()

    lateinit var host: Context

    fun handle(method: Method, args: Array<Any?>?): Any? {
        val a = args ?: emptyArray()
        return when (method.name) {
            "schedule", "scheduleAsPackage", "enqueue" -> {
                (a.firstOrNull { it is JobInfo } as? JobInfo)?.let(::schedule)
                1 // RESULT_SUCCESS
            }
            "cancel" -> { (a.firstOrNull { it is Int } as? Int)?.let(::cancel); null }
            "cancelAll" -> { synchronized(jobs) { jobs.keys.toList() }.forEach(::cancel); null }
            "getAllPendingJobs" -> GuestInstaller.slice(synchronized(jobs) { jobs.values.map { it.info } })
            "getPendingJob" -> (a.firstOrNull { it is Int } as? Int)?.let { id -> synchronized(jobs) { jobs[id]?.info } }
            else -> GuestSystem.defaultFor(method)
        }
    }

    private fun schedule(info: JobInfo) {
        cancel(info.id)
        val job = Job(info)
        synchronized(jobs) { jobs[info.id] = job }
        plan(job, if (info.isPeriodic) info.intervalMillis - info.flexMillis else info.minLatencyMillis)
    }

    private fun plan(job: Job, delay: Long) {
        main.postDelayed({ run(job) }, delay.coerceIn(200L, 24 * 3_600_000L))
    }

    private fun cancel(id: Int) {
        val job = synchronized(jobs) { jobs.remove(id) } ?: return
        job.stopped = true
        main.post { job.running?.let { s -> runCatching { s.onStopJob(params(job)) }; done(job) } }
    }

    private fun ready(info: JobInfo): Boolean {
        if (info.isRequireDeviceIdle) return false
        if (info.requiredNetwork == null) return true
        return host.getSystemService(ConnectivityManager::class.java).activeNetwork != null
    }

    private fun run(job: Job) {
        if (job.stopped || job.running != null) return
        if (!ready(job.info)) { plan(job, RETRY_MS); return }
        val service = GuestServices.jobService(job.info.service) as? JobService
        if (service == null) { synchronized(jobs) { jobs.remove(job.info.id, job) }; return }
        job.running = service
        val more = runCatching { service.onStartJob(params(job)) }
            .onFailure { Log.w(TAG, "guest job ${job.info.service.shortClassName}", it) }.getOrDefault(false)
        if (!more) finished(job, false)
    }

    private fun finished(job: Job, again: Boolean) {
        if (job.running == null) return
        done(job)
        if (job.stopped) return
        when {
            again -> { job.tries++; plan(job, (job.info.initialBackoffMillis shl (job.tries - 1).coerceAtMost(5)).coerceAtLeast(10_000L)) }
            job.info.isPeriodic -> { job.tries = 0; plan(job, job.info.intervalMillis) }
            else -> synchronized(jobs) { jobs.remove(job.info.id, job) }
        }
    }

    private fun done(job: Job) {
        job.running = null
        GuestServices.jobServiceDone(job.info.service)
    }

    /** What the job is told of itself; "I have finished" comes back through [callback]. */
    private fun params(job: Job): JobParameters {
        val i = job.info
        val made = JobParameters::class.java.declaredConstructors.filter { c -> c.parameterTypes.none { it.name == "android.os.Parcel" } }
            .maxByOrNull { it.parameterTypes.size }!!.apply { isAccessible = true }
        var ints = 0
        return made.newInstance(*made.parameterTypes.map { t ->
            when {
                t == IBinder::class.java -> callback(job)
                t == Int::class.javaPrimitiveType -> if (ints++ == 0) i.id else 0
                t == PersistableBundle::class.java -> i.extras
                t == Bundle::class.java -> i.transientExtras
                t == Boolean::class.javaPrimitiveType -> false
                t == Long::class.javaPrimitiveType -> 0L
                t.name == "android.net.Network" && i.requiredNetwork != null ->
                    host.getSystemService(ConnectivityManager::class.java).activeNetwork
                else -> null
            }
        }.toTypedArray()) as JobParameters
    }

    private fun callback(job: Job): IBinder {
        val iface = Class.forName("android.app.job.IJobCallback")
        lateinit var binder: IBinder
        val answer = Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { _, m, a ->
            when (m.name) {
                "asBinder" -> binder
                "jobFinished" -> { val again = a?.lastOrNull() as? Boolean ?: false; main.post { finished(job, again) }; null }
                "completeWork" -> true
                else -> GuestSystem.defaultFor(m)
            }
        }
        binder = object : android.os.Binder() {}.apply { attachInterface(answer as android.os.IInterface, iface.name) }
        return binder
    }

}
