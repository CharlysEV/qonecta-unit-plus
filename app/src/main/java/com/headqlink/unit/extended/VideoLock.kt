package com.headqlink.unit.extended

/**
 * #244: an optional lock (off unless the owner turns it on) that keeps the TV and the videos of the
 * Web tab off the screen while the car is being driven, for a car shared with other people.
 *
 * It closes above [START_KMH] and opens again in P, not at every red light. A car that does not tell
 * its gear opens it when it stops.
 */
object VideoLock {
    const val START_KMH = 10.0
    private const val STOPPED_KMH = 1.0
    private const val GEAR_P = 0

    fun next(locked: Boolean, enabled: Boolean, demo: Boolean, speedKmh: Double, gear: Int): Boolean {
        if (!enabled || demo) return false
        if (speedKmh >= START_KMH) return true
        val stopped = speedKmh < STOPPED_KMH
        return when {
            gear == GEAR_P && (stopped || speedKmh.isNaN()) -> false
            gear < 0 && stopped -> false
            else -> locked
        }
    }

    /** Pages the driver uses to get there: they stay, or the lock would take the route planner away. */
    fun isMapPage(url: String?): Boolean {
        val uri = runCatching { java.net.URI(url.orEmpty().trim().substringBefore('?').substringBefore('#')) }.getOrNull() ?: return false
        val host = uri.host?.lowercase()?.removePrefix("www.") ?: return false
        if (MAP_HOSTS.any { host == it || host.endsWith(".$it") }) return true
        val google = GOOGLE.matches(host)
        return google && (host.startsWith("maps.") || uri.path.orEmpty().let { it == "/maps" || it.startsWith("/maps/") })
    }

    private val GOOGLE = Regex("(maps\\.)?google\\.[a-z]{2,3}(\\.[a-z]{2})?")

    private val MAP_HOSTS = listOf(
        "abetterrouteplanner.com",
        "electromaps.com",
        "chargemap.com",
        "plugshare.com",
        "goingelectric.de",
        "openchargemap.org",
        "waze.com",
        "openstreetmap.org",
        "maps.apple.com",
        "wego.here.com",
    )
}
