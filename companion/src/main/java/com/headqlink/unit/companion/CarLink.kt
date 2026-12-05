package com.headqlink.unit.companion

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.headqlink.unit.bridge.BridgeConstants
import com.headqlink.unit.bridge.LineChannel
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Abre la conexión con Qonecta Unit (el coche), por Wi-Fi o por Bluetooth.
 *
 * - **Wi-Fi**: con Android Auto inalámbrico el móvil está en la red que crea el coche; el coche es la puerta de
 *   enlace de esa red. Se prueba la puerta de enlace de cada red Wi-Fi (atando el socket a esa red, porque no tiene
 *   Internet y Android mandaría el tráfico por datos móviles).
 * - **Bluetooth**: RFCOMM al coche emparejado. Funciona también con Android Auto por cable USB.
 */
class CarLink(private val context: Context) {

    companion object {
        private const val TAG = "CarLink"
        private const val BT_CONNECT_TIMEOUT_MS = 4_500L
        @Volatile var lastWifiAddr: InetAddress? = null
        @Volatile var lastWifiNetwork: android.net.Network? = null

        internal fun shouldFallbackAutoDiscoverBt(carBtAddress: String?): Boolean =
            carBtAddress.isNullOrBlank()
    }

    data class Opened(
        val channel: LineChannel,
        val transport: String,
        val btAddress: String? = null,
        val btName: String? = null,
        val wifiIp: String? = null,
    )

    fun hasBluetoothPermission(): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /**
     * Abre canal con el coche respetando estrictamente las casillas marcadas por el usuario en Qonecta Companion:
     * - Wi-Fi: prueba IPs conocidas/QR, descubrimiento UDP :5298 (incluyendo Hotspot del móvil y Wi-Fi local)
     *   y puertas de enlace de todas las redes Wi-Fi (incluyendo Wi-Fi Direct 5 GHz y Hotspot 4G del coche).
     * - Bluetooth: prueba primero RFCOMM insecure (evita bloqueos ACL en AAOS/LeapOS) y después RFCOMM estándar.
     */
    fun open(
        carBtAddress: String?,
        useWifi: Boolean = true,
        useBluetooth: Boolean = true,
        hintIps: List<String> = emptyList(),
        preferredBtName: String? = null,
    ): Opened? {
        if (useWifi) {
            openWifi(hintIps)?.let { return it }
        } else {
            lastWifiAddr = null
            lastWifiNetwork = null
        }
        if (useBluetooth) {
            if (!carBtAddress.isNullOrBlank()) {
                openBluetooth(carBtAddress)?.let { return it }
            } else if (shouldFallbackAutoDiscoverBt(carBtAddress)) {
                openAutoDiscoveredCarBluetooth(skipAddress = null, preferredName = preferredBtName)?.let { return it }
            }
        }
        return null
    }

    @Suppress("DEPRECATION")
    fun openWifi(hintIps: List<String> = emptyList()): Opened? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val wifiNetworks = cm?.allNetworks?.filter { net ->
            cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }.orEmpty()

        // 1. Probar IPs conocidas (QR, descubrimiento previo o última sesión) por socket directo y por cada red Wi-Fi
        val prioritizedHints = LinkedHashSet<String>()
        lastWifiAddr?.hostAddress?.takeIf { it.isNotBlank() }?.let { prioritizedHints.add(it) }
        hintIps.map { it.trim() }.filter { it.isNotBlank() }.forEach { prioritizedHints.add(it) }

        for (ipStr in prioritizedHints) {
            val addr = runCatching { InetAddress.getByName(ipStr) }.getOrNull() ?: continue
            // 1a. Primero sobre cada red Wi-Fi activa (imprescindible si el Wi-Fi Direct no tiene Internet)
            for (net in wifiNetworks) {
                tryConnectTcp(addr, net, timeoutMs = 800)?.let { return it }
            }
            // 1b. Luego socket por defecto (funciona cuando el MÓVIL hace de Hotspot y el coche es cliente en swlan0/ap0)
            tryConnectTcp(addr, network = null, timeoutMs = 800)?.let { return it }
        }

        // 2. Descubrimiento activo UDP :5298 en todas las interfaces (Hotspot del móvil, Hotspot 4G del coche, Wi-Fi Direct y Wi-Fi local)
        val discoveredIps = discoverCarViaUdp(wifiNetworks)
        for (ipStr in discoveredIps) {
            val addr = runCatching { InetAddress.getByName(ipStr) }.getOrNull() ?: continue
            for (net in wifiNetworks) {
                tryConnectTcp(addr, net, timeoutMs = 900)?.let { return it }
            }
            tryConnectTcp(addr, network = null, timeoutMs = 900)?.let { return it }
        }

        // 3. Puertas de enlace de redes Wi-Fi activas (Wi-Fi Direct 192.168.49.1 y Hotspot del coche, aunque tenga Internet 4G)
        if (cm != null) {
            for (network in wifiNetworks) {
                val lp = cm.getLinkProperties(network) ?: continue
                val candidates = LinkedHashSet<InetAddress>()
                if (lp.linkAddresses.any { it.address.hostAddress?.startsWith("192.168.49.") == true }) {
                    runCatching { candidates.add(InetAddress.getByName("192.168.49.1")) }
                }
                if (Build.VERSION.SDK_INT >= 30) lp.dhcpServerAddress?.let { candidates.add(it) }
                lp.routes.filter { it.isDefaultRoute }.mapNotNull { it.gateway }
                    .filter { it is Inet4Address && !it.isAnyLocalAddress }
                    .forEach { candidates.add(it) }

                for (addr in candidates) {
                    tryConnectTcp(addr, network, timeoutMs = 750)?.let { return it }
                }
            }
        }
        return null
    }

    private fun tryConnectTcp(addr: InetAddress, network: android.net.Network?, timeoutMs: Int): Opened? {
        val socket = runCatching {
            network?.socketFactory?.createSocket() ?: Socket()
        }.getOrNull() ?: return null
        return try {
            socket.connect(InetSocketAddress(addr, BridgeConstants.TCP_PORT), timeoutMs)
            socket.soTimeout = BridgeConstants.READ_TIMEOUT_MS
            socket.tcpNoDelay = true
            socket.keepAlive = true
            lastWifiAddr = addr
            lastWifiNetwork = network
            val ip = addr.hostAddress.orEmpty()
            android.util.Log.i(TAG, "TCP :${BridgeConstants.TCP_PORT} connected to $ip (net=${network != null})")
            Opened(socketChannel(socket), "Wi-Fi", wifiIp = ip)
        } catch (_: Exception) {
            runCatching { socket.close() }
            null
        }
    }

    /** Envía una sonda UDP :5298 a todas las subredes locales (incl. Hotspot móvil swlan0/ap0) y recoge la IP del coche. */
    private fun discoverCarViaUdp(wifiNetworks: List<android.net.Network>): List<String> {
        val found = LinkedHashSet<String>()
        val probeBytes = BridgeConstants.UDP_DISCOVERY_PROBE.toByteArray(Charsets.UTF_8)
        val targets = LinkedHashSet<InetAddress>()

        runCatching {
            val ifaces = java.net.NetworkInterface.getNetworkInterfaces()
            while (ifaces != null && ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                for (ia in nif.interfaceAddresses) {
                    val addr = ia.address
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        ia.broadcast?.let { targets.add(it) }
                    }
                }
            }
        }
        runCatching { targets.add(InetAddress.getByName("255.255.255.255")) }
        runCatching { targets.add(InetAddress.getByName("192.168.49.1")) }

        // Sondeo por socket por defecto (cubre Hotspot móvil swlan0/ap0 y red activa)
        runCatching {
            java.net.DatagramSocket().use { ds ->
                ds.broadcast = true
                ds.soTimeout = 550
                for (t in targets) {
                    runCatching {
                        ds.send(java.net.DatagramPacket(probeBytes, probeBytes.size, t, BridgeConstants.UDP_DISCOVERY_PORT))
                    }
                }
                val buf = ByteArray(512)
                val pkt = java.net.DatagramPacket(buf, buf.size)
                val deadline = System.currentTimeMillis() + 600L
                while (System.currentTimeMillis() < deadline) {
                    try {
                        pkt.length = buf.size
                        ds.receive(pkt)
                        parseDiscoveryReply(pkt, found)
                        if (found.isNotEmpty()) break
                    } catch (_: java.net.SocketTimeoutException) {
                        break
                    }
                }
            }
        }

        // Si hay redes Wi-Fi secundarias (p. ej. Wi-Fi Direct sin Internet mientras los datos móviles están activos)
        if (found.isEmpty()) {
            for (net in wifiNetworks) {
                runCatching {
                    java.net.DatagramSocket().use { ds ->
                        ds.broadcast = true
                        net.bindSocket(ds)
                        ds.soTimeout = 450
                        for (t in targets) {
                            runCatching {
                                ds.send(java.net.DatagramPacket(probeBytes, probeBytes.size, t, BridgeConstants.UDP_DISCOVERY_PORT))
                            }
                        }
                        val buf = ByteArray(512)
                        val pkt = java.net.DatagramPacket(buf, buf.size)
                        runCatching {
                            ds.receive(pkt)
                            parseDiscoveryReply(pkt, found)
                        }
                    }
                }
                if (found.isNotEmpty()) break
            }
        }
        if (found.isNotEmpty()) {
            android.util.Log.i(TAG, "UDP discovery found car IPs: $found")
        }
        return found.toList()
    }

    private fun parseDiscoveryReply(pkt: java.net.DatagramPacket, out: LinkedHashSet<String>) {
        val text = String(pkt.data, pkt.offset, pkt.length, Charsets.UTF_8).trim()
        if (!text.contains(BridgeConstants.UDP_DISCOVERY_REPLY_MAGIC)) return
        pkt.address?.hostAddress?.takeIf { it.isNotBlank() && !it.startsWith("127.") }?.let { out.add(it) }
        runCatching {
            val jo = org.json.JSONObject(text)
            val ips = jo.optJSONArray("ips")
            if (ips != null) {
                for (i in 0 until ips.length()) {
                    val ip = ips.optString(i).trim()
                    if (ip.matches(Regex("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$"))) out.add(ip)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun openBluetooth(address: String): Opened? {
        if (!hasBluetoothPermission()) {
            android.util.Log.w(TAG, "BT connect skipped: missing BLUETOOTH_CONNECT permission")
            return null
        }
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        if (!adapter.isEnabled) return null
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull() ?: return null
        if (Build.VERSION.SDK_INT < 31 || context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED) {
            runCatching { adapter.cancelDiscovery() }
        }
        val devName = runCatching { device.name }.getOrNull()

        // 1. Insecure RFCOMM en UUID dedicado (ideal en AAOS/LeapOS con HFP/A2DP activo; evita bloqueos de cifrado ACL)
        // 2. Insecure RFCOMM en UUID clásico
        // 3. Secure RFCOMM en UUID clásico (compatibilidad con versiones antiguas de Qonecta Unit)
        val attempts: List<Pair<String, () -> BluetoothSocket>> = listOf(
            "insecure-v2" to { device.createInsecureRfcommSocketToServiceRecord(BridgeConstants.RFCOMM_INSECURE_UUID) },
            "insecure-v1" to { device.createInsecureRfcommSocketToServiceRecord(BridgeConstants.RFCOMM_UUID) },
            "secure-v1" to { device.createRfcommSocketToServiceRecord(BridgeConstants.RFCOMM_UUID) },
        )
        for ((mode, factory) in attempts) {
            if (Thread.currentThread().isInterrupted) return null
            var socket: BluetoothSocket? = null
            val connectDone = java.util.concurrent.atomic.AtomicBoolean(false)
            val watchdog = kotlin.concurrent.thread(name = "carlink-bt-timeout", isDaemon = true) {
                try {
                    Thread.sleep(BT_CONNECT_TIMEOUT_MS)
                    if (!connectDone.get()) {
                        runCatching { socket?.close() }
                    }
                } catch (_: InterruptedException) {
                }
            }
            try {
                socket = factory()
                socket.connect()
                connectDone.set(true)
                watchdog.interrupt()
                val s = socket
                android.util.Log.i(TAG, "BT RFCOMM ($mode) connected to ${devName ?: address}")
                return Opened(
                    channel = LineChannel(s.inputStream, s.outputStream) { runCatching { s.close() } },
                    transport = "Bluetooth",
                    btAddress = device.address,
                    btName = devName,
                )
            } catch (e: Exception) {
                connectDone.set(true)
                watchdog.interrupt()
                android.util.Log.d(TAG, "BT RFCOMM ($mode) to ${devName ?: address} failed: ${e.message}")
                runCatching { socket?.close() }
            }
        }
        return null
    }

    /** Escucha pasivamente en UDP :5298 un beacon emitido al arrancar por Qonecta Unit para despertar al instante. */
    internal fun awaitCarUdpBeacon(timeoutMs: Long): String? {
        val waitMs = timeoutMs.coerceIn(250L, 6_000L).toInt()
        val found = LinkedHashSet<String>()
        runCatching {
            java.net.DatagramSocket(null).use { ds ->
                ds.reuseAddress = true
                ds.broadcast = true
                ds.bind(InetSocketAddress(BridgeConstants.UDP_DISCOVERY_PORT))
                ds.soTimeout = waitMs
                val buf = ByteArray(512)
                val pkt = java.net.DatagramPacket(buf, buf.size)
                ds.receive(pkt)
                parseDiscoveryReply(pkt, found)
            }
        }
        return found.firstOrNull()
    }

    @SuppressLint("MissingPermission")
    private fun openAutoDiscoveredCarBluetooth(skipAddress: String? = null, preferredName: String? = null): Opened? {
        if (!hasBluetoothPermission()) return null
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        if (!adapter.isEnabled) return null
        val bonded = runCatching { adapter.bondedDevices?.toList().orEmpty() }.getOrDefault(emptyList())
            .filter { skipAddress.isNullOrBlank() || !it.address.equals(skipAddress, ignoreCase = true) }
        if (bonded.isEmpty()) return null

        val carOnly = bonded.filter { d ->
            val n = runCatching { d.name }.getOrNull()
            val devClass = runCatching { d.bluetoothClass?.deviceClass ?: 0 }.getOrDefault(0)
            val isCarAudioClass = devClass == android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO ||
                devClass == android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE
            CarBluetoothMonitor.isCarDeviceName(n, preferredName) || isCarAudioClass
        }
        if (carOnly.isEmpty()) return null

        val prefLower = preferredName?.trim()?.lowercase().orEmpty()
        val prioritized = carOnly.sortedByDescending { d ->
            val n = runCatching { d.name.orEmpty().lowercase() }.getOrDefault("")
            val devClass = runCatching { d.bluetoothClass?.deviceClass ?: 0 }.getOrDefault(0)
            when {
                prefLower.isNotBlank() && (n == prefLower || n.contains(prefLower) || prefLower.contains(n)) -> 5
                n.contains("leap") || n.contains("c10") || n.contains("c16") || n.contains("b10") || n.contains("b05") || n.contains("b03") || n.contains("t03") || n.contains("qonecta") -> 4
                devClass == android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO ||
                    devClass == android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE -> 3
                else -> 1
            }
        }

        for (candidate in prioritized.take(3)) {
            if (Thread.currentThread().isInterrupted) break
            openBluetooth(candidate.address)?.let { return it }
        }
        return null
    }

    /**
     * Abre un socket TCP binario directo hacia el puerto OTA del coche (`tcpPort`),
     * probando primero la red Wi-Fi activa con el coche y luego clientes ARP del Hotspot.
     */
    @Suppress("DEPRECATION")
    fun openOtaTcpSocket(tcpPort: Int): Socket? {
        if (tcpPort <= 0) return null
        // 1. Si ya hay red Wi-Fi activa con el coche (Wi-Fi Direct 192.168.49.1 o puerta de enlace)
        val cachedAddr = lastWifiAddr
        val cachedNet = lastWifiNetwork
        if (cachedAddr != null) {
            val s = runCatching {
                val sock = cachedNet?.socketFactory?.createSocket() ?: Socket()
                sock.connect(InetSocketAddress(cachedAddr, tcpPort), 900)
                sock.soTimeout = 45_000
                sock.tcpNoDelay = true
                sock
            }.getOrNull()
            if (s != null) return s
        }

        // 2. Escanear todas las redes Wi-Fi activas
        val cm = context.getSystemService(ConnectivityManager::class.java)
        if (cm != null) {
            for (network in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(network) ?: continue
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
                val lp = cm.getLinkProperties(network) ?: continue
                val candidates = LinkedHashSet<InetAddress>()
                if (Build.VERSION.SDK_INT >= 30) lp.dhcpServerAddress?.let { candidates.add(it) }
                lp.routes.filter { it.isDefaultRoute }.mapNotNull { it.gateway }
                    .filter { it is Inet4Address && !it.isAnyLocalAddress }
                    .forEach { candidates.add(it) }
                if (lp.linkAddresses.any { it.address.hostAddress?.startsWith("192.168.49.") == true }) {
                    runCatching { candidates.add(InetAddress.getByName("192.168.49.1")) }
                }
                for (addr in candidates) {
                    val sock = runCatching {
                        val s = network.socketFactory.createSocket()
                        s.connect(InetSocketAddress(addr, tcpPort), 700)
                        s.soTimeout = 45_000
                        s.tcpNoDelay = true
                        s
                    }.getOrNull()
                    if (sock != null) return sock
                }
            }
        }

        // 2b. Wireless Android Auto: the phone joins the car's Wi-Fi Direct group (the car is 192.168.49.1),
        // which Android often keeps out of ConnectivityManager. Without this the APK fell back to Bluetooth,
        // which shares the radio with that Wi-Fi and took about ten minutes for the Extended APK.
        if (hasLocalAddressIn("192.168.49.")) {
            val sock = runCatching {
                val s = Socket()
                s.connect(InetSocketAddress("192.168.49.1", tcpPort), 900)
                s.soTimeout = 45_000
                s.tcpNoDelay = true
                s
            }.getOrNull()
            android.util.Log.i(TAG, "OTA via Wi-Fi Direct 192.168.49.1: ${if (sock != null) "connected" else "unreachable"}")
            if (sock != null) return sock
        }

        // 3. Si el móvil hace de Hotspot, probar IPs vecinas en tabla ARP (/proc/net/arp)
        val arpIps = runCatching {
            java.io.File("/proc/net/arp").takeIf { it.canRead() }?.readLines()?.drop(1)
                ?.mapNotNull { line -> line.trim().split(Regex("\\s+")).firstOrNull() }
                ?.filter { it.matches(Regex("\\d+\\.\\d+\\.\\d+\\.\\d+")) && !it.startsWith("127.") }
                .orEmpty()
        }.getOrDefault(emptyList())
        for (ip in arpIps) {
            val sock = runCatching {
                val s = Socket()
                s.connect(InetSocketAddress(ip, tcpPort), 700)
                s.soTimeout = 45_000
                s.tcpNoDelay = true
                s
            }.getOrNull()
            if (sock != null) return sock
        }
        return null
    }

    @SuppressLint("MissingPermission")
    fun openOtaBluetoothSocket(address: String?): BluetoothSocket? {
        if (address.isNullOrBlank() || !hasBluetoothPermission()) return null
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        if (!adapter.isEnabled) return null
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull() ?: return null
        var socket: BluetoothSocket? = null
        return try {
            if (Build.VERSION.SDK_INT < 31 || context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED) {
                runCatching { adapter.cancelDiscovery() }
            }
            socket = device.createRfcommSocketToServiceRecord(BridgeConstants.APK_PUSH_RFCOMM_UUID)
            socket.connect()
            socket
        } catch (_: Exception) {
            runCatching { socket?.close() }
            null
        }
    }

    private fun hasLocalAddressIn(prefix: String): Boolean = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().any { nif ->
            nif.isUp && nif.inetAddresses.toList().any { it is Inet4Address && it.hostAddress?.startsWith(prefix) == true }
        }
    }.getOrDefault(false)

    private fun socketChannel(s: Socket) =
        LineChannel(s.getInputStream(), s.getOutputStream()) { runCatching { s.close() } }
}
