package com.headqlink.unit.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/** Encrypted car ↔ phone bridge (#134): pairing, reconnecting, pinning and older apps on either side. */
class BridgeTunnelTest {

    private class MemStore : TokenStore {
        @Volatile var map: Map<String, String> = emptyMap()
        override fun loadTokens() = map
        override fun saveTokens(tokens: Map<String, String>) { map = tokens }
    }

    /** Car side on a loopback socket; returns the session once the handshake ends (null if refused). */
    private class Car(val reg: PairingRegistry, val key: java.security.KeyPair?) {
        val server = ServerSocket(0, 4, InetAddress.getLoopbackAddress())
        /** Everything the car wrote on the wire, to check nothing travels in the clear. */
        val wire = StringBuffer()
        fun acceptOne(): Pair<CountDownLatch, AtomicReference<BridgeServerSession?>> {
            val done = CountDownLatch(1)
            val ref = AtomicReference<BridgeServerSession?>()
            thread(isDaemon = true) {
                val s = server.accept()
                val tap = object : java.io.OutputStream() {
                    val out = s.getOutputStream()
                    override fun write(b: Int) { wire.append(b.toChar()); out.write(b) }
                    override fun write(b: ByteArray, off: Int, len: Int) { wire.append(String(b, off, len, Charsets.UTF_8)); out.write(b, off, len) }
                    override fun flush() = out.flush()
                }
                val session = BridgeServerSession(LineChannel(s.getInputStream(), tap) { s.close() }, "tcp", reg, "Leapmotor C10", carKey = key)
                val ok = runCatching { session.handshake() }.getOrDefault(false)
                if (ok) ref.set(session)
                done.countDown()
                if (ok) session.runLoop()
            }
            return done to ref
        }
        fun connect(): BridgeClientSession {
            val sock = Socket(InetAddress.getLoopbackAddress(), server.localPort)
            return BridgeClientSession(LineChannel(sock.getInputStream(), sock.getOutputStream()) { sock.close() }, "tcp")
        }
    }

    private val carKey = BridgeCrypto.newKeyPair()
    private val carFp = BridgeCrypto.fingerprint(BridgeCrypto.publicB64(carKey))

    @Test fun pairThroughTheTunnelThenReconnectWithThePinnedKey() {
        val reg = PairingRegistry(MemStore())
        val car = Car(reg, carKey)
        val code = reg.startPairing()

        val (done, ref) = car.acceptOne()
        val phone = car.connect()
        val r = phone.handshakeSecure(BridgeMessage.Hello(1, "Pixel 9", "0.2.39", pairCode = code), expectedCarKey = carFp)
        r as BridgeClientSession.SecureHandshake.Done
        val welcome = r.reply as BridgeMessage.Welcome
        assertTrue(welcome.newlyPaired)
        assertEquals(carFp, r.carKeyFingerprint)
        assertEquals(BridgeCrypto.SECURE_VERSION, welcome.sec)
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertTrue(ref.get()!!.isEncrypted)
        assertTrue(phone.channel.isEncrypted)
        // Neither the code nor the new token went over the wire in the clear.
        assertFalse(car.wire.contains(welcome.token))
        assertFalse(car.wire.contains("Leapmotor C10"))

        // The session works both ways inside the tunnel.
        val got = AtomicReference<BridgeMessage.Navigate?>()
        thread(isDaemon = true) { phone.runLoop { nav -> got.set(nav); BridgeMessage.NavResult(nav.id, ok = true, viaSent = 0) } }
        val nav = ref.get()!!.navigate(NavPoint(40.4168, -3.7038, "Madrid"), emptyList(), timeoutMs = 5_000)
        assertNotNull(nav)
        assertTrue(nav!!.ok)
        phone.channel.close()

        // Later: the token, inside the tunnel, with the key pinned the first time.
        val (done2, _) = car.acceptOne()
        val phone2 = car.connect()
        val again = phone2.handshakeSecure(BridgeMessage.Hello(1, "Pixel 9", "0.2.39", token = welcome.token), carFp)
        again as BridgeClientSession.SecureHandshake.Done
        assertTrue(again.reply is BridgeMessage.Welcome && !(again.reply as BridgeMessage.Welcome).newlyPaired)
        assertTrue(done2.await(5, TimeUnit.SECONDS))
        assertFalse(car.wire.contains(welcome.token))
        phone2.channel.close()
        car.server.close()
    }

    @Test fun aCarWithAnotherKeyIsRefused() {
        val reg = PairingRegistry(MemStore())
        val impostor = Car(reg, BridgeCrypto.newKeyPair())
        impostor.acceptOne()
        val phone = impostor.connect()
        val r = phone.handshakeSecure(BridgeMessage.Hello(1, "Pixel 9", "0.2.39", token = "secret-token"), expectedCarKey = carFp)
        assertTrue(r is BridgeClientSession.SecureHandshake.KeyMismatch)
        assertTrue(phone.channel.isClosed)
        assertFalse("the token never left the phone", impostor.wire.contains("secret-token"))
        impostor.server.close()
    }

    @Test fun anOlderCarAnswersInPlainTextAndTheTokenIsNotSent() {
        val store = MemStore()
        val reg = PairingRegistry(store)
        val old = Car(reg, key = null)
        old.acceptOne()
        val phone = old.connect()
        val r = phone.handshakeSecure(BridgeMessage.Hello(1, "Pixel 9", "0.2.39", token = "secret-token"), expectedCarKey = null)
        assertTrue(r is BridgeClientSession.SecureHandshake.NotSupported)
        old.server.close()
    }

    @Test fun anOlderPhoneStillConnectsInPlainTextAndLearnsTheCarCanEncrypt() {
        val reg = PairingRegistry(MemStore())
        val car = Car(reg, carKey)
        val code = reg.startPairing()
        val (done, ref) = car.acceptOne()
        val phone = car.connect()
        val w = phone.handshake(BridgeMessage.Hello(1, "Old phone", "0.2.30", pairCode = code)) as BridgeMessage.Welcome
        assertTrue(w.newlyPaired)
        assertEquals(BridgeCrypto.SECURE_VERSION, w.sec)
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertFalse(ref.get()!!.isEncrypted)
        car.server.close()
    }

    @Test fun aWrongCodeInsideTheTunnelIsDenied() {
        val reg = PairingRegistry(MemStore())
        val car = Car(reg, carKey)
        reg.startPairing()
        val (done, ref) = car.acceptOne()
        val phone = car.connect()
        val r = phone.handshakeSecure(BridgeMessage.Hello(1, "Pixel 9", "0.2.39", pairCode = "000000"), carFp)
        r as BridgeClientSession.SecureHandshake.Done
        assertEquals(BridgeMessage.Denied(BridgeMessage.Denied.BAD_CODE), r.reply)
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(null, ref.get())
        car.server.close()
    }

    @Test fun tamperedReplayedOrPlainLinesBreakTheTunnel() {
        val k1 = ByteArray(32) { 1 }
        val k2 = ByteArray(32) { 2 }
        val a = LineCrypto(k1, k2)
        val b = LineCrypto(k2, k1)
        val first = a.seal("{\"t\":\"ping\"}")
        val second = a.seal("{\"t\":\"pong\"}")
        assertEquals("{\"t\":\"ping\"}", b.open(first))
        fun broken(block: () -> Unit) = try { block(); fail("should break") } catch (e: IOException) {}
        broken { b.open(first) }                       // replay
        val c = LineCrypto(k2, k1)
        broken { c.open(second) }                      // out of order
        val d = LineCrypto(k2, k1)
        val flipped = first.substring(0, first.length - 3) + (if (first[first.length - 3] == 'A') 'B' else 'A') + first.takeLast(2)
        broken { d.open(flipped) }                     // tampered
        broken { LineCrypto(k2, k1).open("{\"t\":\"ping\"}") } // plain text
    }

    @Test fun encryptedChannelCarriesLargeLines() {
        val k1 = ByteArray(32) { 3 }
        val k2 = ByteArray(32) { 4 }
        val out = ByteArrayOutputStream()
        val w = LineChannel(ByteArrayInputStream(ByteArray(0)), out).apply { enableEncryption(LineCrypto(k1, k2)) }
        val big = "x".repeat(1_500_000)
        w.writeLine(big)
        val r = LineChannel(ByteArrayInputStream(out.toByteArray()), ByteArrayOutputStream()).apply { enableEncryption(LineCrypto(k2, k1)) }
        assertEquals(big, r.readLine())
    }

    @Test fun qrCarriesTheCarKeyFingerprint() {
        val uri = CompanionQrPayload.encode(CompanionQrPayload.Payload(pairCode = "123456", carKey = carFp))
        assertEquals(carFp, CompanionQrPayload.decode(uri)!!.carKey)
        assertEquals("", CompanionQrPayload.decode("qonecta-pair://v1?code=123456&k=../../x")!!.carKey)
    }
}
