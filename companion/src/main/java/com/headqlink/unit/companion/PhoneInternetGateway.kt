package com.headqlink.unit.companion

import android.util.Log
import com.headqlink.unit.bridge.BridgeMessage
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Lends the phone's internet to Qonecta Unit in the car, so its web, TV, radio and route lookups
 * stop spending the car's small data plan.
 *
 * A plain HTTP proxy (CONNECT for HTTPS, absolute-URI requests for HTTP) listening on the phone's
 * local addresses: the Wi‑Fi Direct link of wireless Android Auto (the car is 192.168.49.1) or the
 * phone's hotspot. It only serves the car: connections from any other address are dropped. The
 * phone's own default network (mobile data) carries the traffic out.
 */
object PhoneInternetGateway {

    private const val TAG = "PhoneGateway"
    private const val MAX_HEAD_BYTES = 32 * 1024
    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val IDLE_TIMEOUT_MS = 120_000

    @Volatile private var server: ServerSocket? = null
    @Volatile private var allowedPeers: Set<String> = emptySet()
    /** #143: every local address the car reported over the bridge (its web engine may use any of them). */
    @Volatile private var carReportedPeers: Set<String> = emptySet()
    private var pool: ExecutorService? = null

    /** Starts the proxy if needed and returns the offer to send to the car, or null when there is no local link. */
    @Synchronized
    fun offer(carAddresses: Collection<String>): BridgeMessage.InternetGateway? {
        val hosts = localLinkAddresses()
        if (hosts.isEmpty()) return null
        val port = start((carAddresses + "192.168.49.1").filter { it.isNotBlank() }.toSet()) ?: return null
        return BridgeMessage.InternetGateway(hosts = hosts, port = port, token = "")
    }

    /** Starts the proxy (once) for the given peers and returns its port. */
    @Synchronized
    internal fun start(peers: Set<String>): Int? {
        allowedPeers = peers
        val s = server ?: runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(0))
            }
        }.getOrNull()?.also { srv ->
            server = srv
            val p = Executors.newCachedThreadPool { r -> Thread(r, "PhoneGateway").apply { isDaemon = true } }
            pool = p
            p.execute { acceptLoop(srv) }
            runCatching { Log.i(TAG, "listening on port ${srv.localPort} for ${allowedPeers.joinToString()}") }
        } ?: return null
        return s.localPort
    }

    /** The car's local addresses, from its telemetry. Only private IPv4 addresses are kept. */
    fun onCarAddresses(ips: Collection<String>) {
        val kept = ips.map { it.trim() }.filter { isPrivateIpv4(it) }.toSet()
        if (kept.isNotEmpty() && kept != carReportedPeers) {
            carReportedPeers = kept
            runCatching { Log.i(TAG, "car addresses: ${kept.joinToString()}") }
        }
    }

    internal fun isPrivateIpv4(ip: String): Boolean {
        val p = ip.split('.').map { it.toIntOrNull() ?: return false }
        if (p.size != 4 || p.any { it !in 0..255 }) return false
        return p[0] == 10 || (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168)
    }

    internal fun isAllowedPeer(peer: String): Boolean = peer in allowedPeers || peer in carReportedPeers

    @Synchronized
    fun stop() {
        carReportedPeers = emptySet()
        runCatching { server?.close() }
        server = null
        pool?.shutdownNow()
        pool = null
    }

    /** IPv4 addresses of the phone on local links (Wi‑Fi Direct, hotspot, Wi‑Fi), never mobile data or VPN. */
    internal fun localLinkAddresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { nif -> nif.isUp && !nif.isLoopback && LOCAL_IFACE.any { nif.name.startsWith(it) } }
            .flatMap { nif -> nif.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .filter { it.isSiteLocalAddress }
            .mapNotNull { it.hostAddress }
            // The Wi‑Fi Direct link of Android Auto first: it is the one the car always reaches.
            .sortedByDescending { it.startsWith("192.168.49.") }
    }.getOrDefault(emptyList())

    private val LOCAL_IFACE = listOf("p2p", "wlan", "swlan", "ap", "softap", "wifi")

    private fun acceptLoop(srv: ServerSocket) {
        while (!srv.isClosed) {
            val client = runCatching { srv.accept() }.getOrNull() ?: break
            val peer = client.inetAddress?.hostAddress.orEmpty()
            if (peer !in allowedPeers && peer !in carReportedPeers && !isSameSubnetAsCar(client.inetAddress)) {
                runCatching { Log.w(TAG, "refused connection from $peer") }
                runCatching { client.close() }
                continue
            }
            pool?.execute { serve(client) } ?: runCatching { client.close() }
        }
    }

    /** Hotspot case: the car's address is not known up front, but it shares the /24 with a known car address. */
    private fun isSameSubnetAsCar(addr: InetAddress?): Boolean {
        val ip = addr?.hostAddress ?: return false
        val prefix = ip.substringBeforeLast('.')
        return allowedPeers.any { it.substringBeforeLast('.') == prefix && !it.startsWith("192.168.49.") }
    }

    private fun serve(client: Socket) {
        client.use { c ->
            c.soTimeout = IDLE_TIMEOUT_MS
            c.tcpNoDelay = true
            val input = c.getInputStream()
            val head = readHead(input) ?: return
            val lines = head.split("\r\n")
            val parts = lines.first().split(" ")
            if (parts.size < 3) return
            val (method, target, version) = Triple(parts[0], parts[1], parts[2])
            if (method.equals("CONNECT", ignoreCase = true)) {
                val (host, port) = splitHostPort(target, 443) ?: return
                val upstream = open(host, port) ?: run {
                    c.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".toByteArray())
                    return
                }
                upstream.use { up ->
                    c.getOutputStream().write("HTTP/1.1 200 Connection established\r\n\r\n".toByteArray())
                    c.getOutputStream().flush()
                    relay(c, up)
                }
                return
            }
            // Plain HTTP: absolute URI → origin form, one request per connection.
            val url = runCatching { java.net.URL(target) }.getOrNull() ?: return
            val port = if (url.port > 0) url.port else 80
            val upstream = open(url.host, port) ?: run {
                c.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".toByteArray())
                return
            }
            upstream.use { up ->
                val path = (url.file ?: "").ifEmpty { "/" }
                val rebuilt = StringBuilder("$method $path $version\r\n")
                lines.drop(1)
                    .filter { it.isNotEmpty() }
                    .filterNot { it.startsWith("Proxy-", ignoreCase = true) || it.startsWith("Connection:", ignoreCase = true) }
                    .forEach { rebuilt.append(it).append("\r\n") }
                rebuilt.append("Connection: close\r\n\r\n")
                up.getOutputStream().write(rebuilt.toString().toByteArray(Charsets.ISO_8859_1))
                up.getOutputStream().flush()
                relay(c, up)
            }
        }
    }

    private fun open(host: String, port: Int): Socket? = runCatching {
        Socket().apply {
            connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            soTimeout = IDLE_TIMEOUT_MS
            tcpNoDelay = true
        }
    }.onFailure { runCatching { Log.w(TAG, "upstream $host:$port failed: ${it.message}") } }.getOrNull()

    /** Copies both directions until either side closes. */
    private fun relay(a: Socket, b: Socket) {
        val back = pool?.submit { pump(b.getInputStream(), a.getOutputStream()); runCatching { a.shutdownOutput() } }
        pump(a.getInputStream(), b.getOutputStream())
        runCatching { b.shutdownOutput() }
        runCatching { back?.get() }
    }

    private fun pump(from: InputStream, to: OutputStream) {
        val buf = ByteArray(32 * 1024)
        runCatching {
            while (true) {
                val n = from.read(buf)
                if (n < 0) break
                to.write(buf, 0, n)
                to.flush()
            }
        }
    }

    private fun readHead(input: InputStream): String? {
        val out = ByteArrayOutputStream(1024)
        var matched = 0
        val end = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte())
        while (out.size() < MAX_HEAD_BYTES) {
            val b = input.read()
            if (b < 0) return null
            out.write(b)
            matched = if (b.toByte() == end[matched]) matched + 1 else if (b.toByte() == end[0]) 1 else 0
            if (matched == 4) return out.toString(Charsets.ISO_8859_1.name()).removeSuffix("\r\n\r\n")
        }
        return null
    }

    internal fun splitHostPort(target: String, defaultPort: Int): Pair<String, Int>? {
        val t = target.trim()
        if (t.isEmpty()) return null
        if (t.startsWith("[")) {
            val close = t.indexOf(']')
            if (close < 0) return null
            val host = t.substring(1, close)
            val port = t.substring(close + 1).removePrefix(":").toIntOrNull() ?: defaultPort
            return host to port
        }
        val colon = t.lastIndexOf(':')
        if (colon < 0) return t to defaultPort
        val port = t.substring(colon + 1).toIntOrNull() ?: return null
        return t.substring(0, colon) to port
    }
}
