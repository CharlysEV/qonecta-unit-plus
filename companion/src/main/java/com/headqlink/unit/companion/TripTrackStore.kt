package com.headqlink.unit.companion

import android.content.Context
import org.json.JSONArray
import java.io.File

/**
 * GPS routes of the trips recorded by Qonecta Unit in the car, keyed by the trip's start time.
 *
 * The car sends each route once per connection (a few per telemetry packet), so they are kept
 * here apart from the trips list, which the car resends in full and only for its latest 30 trips.
 * One small JSON file per trip in the app's private storage, capped at [MAX_TRACKS].
 */
object TripTrackStore {

    private const val DIR = "trip_tracks"
    const val MAX_TRACKS = 300

    private fun dir(ctx: Context): File = File(ctx.applicationContext.filesDir, DIR).apply { mkdirs() }

    private fun file(ctx: Context, startTimeMs: Long) = File(dir(ctx), "$startTimeMs.json")

    /** Keeps a route sent by the car; returns true when it was new. */
    fun save(ctx: Context, startTimeMs: Long, track: JSONArray): Boolean {
        if (startTimeMs <= 0L || parse(track).size < 2) return false
        val f = file(ctx, startTimeMs)
        val isNew = !f.exists()
        runCatching { f.writeText(track.toString()) }
        if (isNew) prune(ctx)
        return isNew
    }

    fun has(ctx: Context, startTimeMs: Long): Boolean = file(ctx, startTimeMs).exists()

    fun load(ctx: Context, startTimeMs: Long): List<Pair<Double, Double>> {
        val f = file(ctx, startTimeMs)
        if (!f.exists()) return emptyList()
        return runCatching { parse(JSONArray(f.readText())) }.getOrDefault(emptyList())
    }

    fun delete(ctx: Context, startTimeMs: Long) {
        runCatching { file(ctx, startTimeMs).delete() }
    }

    internal fun parse(arr: JSONArray): List<Pair<Double, Double>> {
        val out = ArrayList<Pair<Double, Double>>(arr.length())
        for (i in 0 until arr.length()) {
            val p = arr.optJSONArray(i) ?: continue
            val lat = p.optDouble(0, Double.NaN)
            val lon = p.optDouble(1, Double.NaN)
            if (lat.isNaN() || lon.isNaN() || lat !in -90.0..90.0 || lon !in -180.0..180.0) continue
            if (lat == 0.0 && lon == 0.0) continue
            out += lat to lon
        }
        return out
    }

    private fun prune(ctx: Context) {
        val files = dir(ctx).listFiles()?.filter { it.name.endsWith(".json") } ?: return
        if (files.size <= MAX_TRACKS) return
        files.sortedBy { it.name.removeSuffix(".json").toLongOrNull() ?: 0L }
            .take(files.size - MAX_TRACKS)
            .forEach { runCatching { it.delete() } }
    }
}
