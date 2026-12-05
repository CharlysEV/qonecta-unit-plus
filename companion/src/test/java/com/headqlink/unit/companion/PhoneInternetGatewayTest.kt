package com.headqlink.unit.companion

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

class PhoneInternetGatewayTest {

    @After
    fun tearDown() = PhoneInternetGateway.stop()

    /** A tiny origin server that records the request head and answers "hello". */
    private fun origin(): Pair<ServerSocket, () -> String> {
        val srv = ServerSocket(0)
        var seen = ""
        thread(isDaemon = true) {
            srv.accept().use { s ->
                val head = StringBuilder()
                val input = s.getInputStream()
                while (!head.endsWith("\r\n\r\n")) {
                    val b = input.read(); if (b < 0) break; head.append(b.toChar())
                }
                seen = head.toString()
                s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 5\r\nConnection: close\r\n\r\nhello".toByteArray())
            }
        }
        return srv to { seen }
    }

    @Test
    fun relaysPlainHttpRewritingTheRequestLine() {
        val (srv, seen) = origin()
        val port = PhoneInternetGateway.start(setOf("127.0.0.1"))!!
        val conn = java.net.URL("http://127.0.0.1:${srv.localPort}/path?q=1")
            .openConnection(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", port))) as java.net.HttpURLConnection
        assertEquals(200, conn.responseCode)
        assertEquals("hello", conn.inputStream.bufferedReader().readText())
        assertTrue(seen(), seen().startsWith("GET /path?q=1 HTTP/1.1"))
        assertTrue(seen(), !seen().contains("Proxy-Connection", ignoreCase = true))
    }

    @Test
    fun tunnelsConnect() {
        val (srv, _) = origin()
        val port = PhoneInternetGateway.start(setOf("127.0.0.1"))!!
        Socket("127.0.0.1", port).use { s ->
            s.getOutputStream().write("CONNECT 127.0.0.1:${srv.localPort} HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
            val reader = s.getInputStream().bufferedReader()
            assertTrue(reader.readLine().startsWith("HTTP/1.1 200"))
            reader.readLine() // blank line
            s.getOutputStream().write("GET / HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
            assertTrue(reader.readText().endsWith("hello"))
        }
    }

    @Test
    fun refusesStrangers() {
        val port = PhoneInternetGateway.start(setOf("192.168.49.1"))!!
        Socket("127.0.0.1", port).use { s ->
            s.soTimeout = 3000
            s.getOutputStream().write("CONNECT example.com:443 HTTP/1.1\r\n\r\n".toByteArray())
            assertEquals(-1, s.getInputStream().read())
        }
    }

    @Test
    fun splitsHostAndPort() {
        assertEquals("example.com" to 443, PhoneInternetGateway.splitHostPort("example.com:443", 80))
        assertEquals("::1" to 8443, PhoneInternetGateway.splitHostPort("[::1]:8443", 80))
        assertEquals("example.com" to 80, PhoneInternetGateway.splitHostPort("example.com", 80))
    }
}
