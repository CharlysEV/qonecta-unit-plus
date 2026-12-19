package com.headqlink.unit.update

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

/**
 * Updates are only downloaded over Wi-Fi (the phone's shared hotspot, or any Wi-Fi with internet), never over the
 * car's own data: Leapmotor gives 2 GB and one Unit+ APK is 80–280 MB. On the C10 the car's own connection is a
 * wired interface (eth0), so the download is bound to the Wi-Fi network even when that is not the default route.
 */
object UpdateNetwork {
    data class Candidate(val wifi: Boolean, val internet: Boolean, val validated: Boolean)

    /** Index of the network to download through: a Wi-Fi with internet, a validated one first; null = none. */
    fun pick(candidates: List<Candidate>): Int? {
        val usable = candidates.withIndex().filter { it.value.wifi && it.value.internet }
        return (usable.firstOrNull { it.value.validated } ?: usable.firstOrNull())?.index
    }

    /** The Wi-Fi network to download through, or null when the car has no Wi-Fi with internet. */
    @Suppress("DEPRECATION")
    fun wifiNetwork(ctx: Context): Network? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return null
        val nets = runCatching { cm.allNetworks.toList() }.getOrDefault(emptyList())
        val caps = nets.map { n ->
            val c = runCatching { cm.getNetworkCapabilities(n) }.getOrNull()
            Candidate(
                wifi = c?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true,
                internet = c?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
                validated = c?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
            )
        }
        return pick(caps)?.let { nets[it] }
    }
}
