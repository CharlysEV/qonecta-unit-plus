package com.shilapi.xcertplay

import com.shilapi.xcertplay.iap2.body.Iap2BodyReader
import com.shilapi.xcertplay.iap2.message.Iap2Messages
import com.shilapi.xcertplay.iap2.session.Iap2Session
import com.shilapi.xcertplay.iap2.wire.Iap2Frame
import com.shilapi.xcertplay.iap2.wire.Iap2ParameterList
import com.shilapi.xcertplay.transport.BlockingDuplexByteStream
import com.shilapi.xcertplay.transport.Iap2ElectricVehicle
import com.shilapi.xcertplay.transport.Iap2IdentificationClient
import com.shilapi.xcertplay.transport.Iap2IdentificationConfig
import com.shilapi.xcertplay.transport.Iap2IdentificationException
import com.shilapi.xcertplay.transport.Iap2VehicleLink
import com.shilapi.xcertplay.transport.Iap2VehicleMessages
import com.shilapi.xcertplay.transport.Iap2VehicleProvider
import com.shilapi.xcertplay.transport.Iap2VehicleStatus
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The car in the CarPlay identification: what the iPhone gets, and that refusing it never costs the connection. */
class Iap2VehicleTest {
    private val config = Iap2IdentificationConfig(
        name = "LeapCarPlay", modelIdentifier = "C10", manufacturer = "Leapmotor", serialNumber = "1",
        firmwareVersion = "0.1.0", hardwareVersion = "1.0", carPlayUsbInterfaceNumber = 3,
        locationInformationEnabled = true,
    )
    private val car = Iap2ElectricVehicle("Leapmotor C10", ccs2Watts = 180_000, type2Watts = 11_000)
    private val status = Iap2VehicleStatus(
        energyWh = 67_158, capacityWh = 81_900, batteryPct = 82.0, rangeKm = 350, fullRangeKm = 430, outsideC = -3,
        charging = false,
    )

    private fun ids(reader: Iap2BodyReader) = reader.list().map { it.id }
    private fun group(frame: Iap2Frame, id: Int) =
        Iap2BodyReader.of(Iap2ParameterList.parse(Iap2BodyReader.of(frame).require(id).payload))
    private fun u16s(frame: Iap2Frame, id: Int) = Iap2BodyReader.of(frame).require(id).payload
        .toList().chunked(2).map { (a, b) -> ((a.toInt() and 0xff) shl 8) or (b.toInt() and 0xff) }

    @Test
    fun withoutTheCarNothingAboutItIsSaid() {
        val plain = Iap2IdentificationClient.identificationInformation(config)
        assertFalse(20 in ids(Iap2BodyReader.of(plain)) || 21 in ids(Iap2BodyReader.of(plain)))
        assertFalse(0xa101 in u16s(plain, 6))
        assertFalse(0xa100 in u16s(plain, 7) || 0xa102 in u16s(plain, 7))
    }

    @Test
    fun theCarIsAddedAndNothingElseChanges() {
        val plain = Iap2IdentificationClient.identificationInformation(config)
        val full = Iap2IdentificationClient.identificationInformation(config.copy(electricVehicle = car))
        assertEquals(u16s(plain, 6) + 0xa101, u16s(full, 6))
        assertEquals(u16s(plain, 7) + listOf(0xa100, 0xa102), u16s(full, 7))
        val same = { frame: Iap2Frame ->
            Iap2BodyReader.of(frame).list().filterNot { it.id in setOf(6, 7, 20, 21) }.map { it.id to it.payload.toList() }
        }
        assertEquals(same(plain), same(full))

        val information = group(full, 20)
        assertArrayEquals(byteArrayOf(2), information.require(2).payload)
        assertArrayEquals(byteArrayOf(1, 4), information.require(11).payload)
        assertArrayEquals(byteArrayOf(0, 2, 0xbf.toByte(), 0x20), information.require(13).payload)
        assertArrayEquals(byteArrayOf(0, 0, 0x2a, 0xf8.toByte()), information.require(16).payload)
        assertEquals(listOf(0, 1, 3, 4, 6, 11, 21, 30), ids(group(full, 21)))
    }

    @Test
    fun theBatteryTravelsInWattHoursAndThousandths() {
        val body = Iap2BodyReader.of(Iap2VehicleMessages.statusUpdate(status))
        fun number(id: Int) = body.require(id).payload.fold(0L) { sum, b -> (sum shl 8) or (b.toLong() and 0xff) }
        assertEquals(350L, number(3))
        assertEquals(0xfffdL, number(4)) // -3 as i16
        assertEquals(0L, number(6))
        assertEquals(350L, number(11))
        assertEquals(listOf(0L, 67_158L, 81_900L, 82_000L), (21..24).map(::number))
        assertEquals(0L, number(25))
        assertEquals(430L, number(30))
    }

    @Test
    fun onlyWhatThePhoneAsksForIsSent() {
        assertEquals(listOf(3, 4, 6), ids(Iap2BodyReader.of(Iap2VehicleMessages.statusUpdate(status, setOf(3, 4, 6)))))
        assertEquals((21..25).toList(), ids(Iap2BodyReader.of(Iap2VehicleMessages.statusUpdate(status, setOf(21)))))
        val unknown = status.copy(rangeKm = null, outsideC = null, charging = null, fullRangeKm = null)
        assertEquals(listOf(6, 21, 22, 23, 24), ids(Iap2BodyReader.of(Iap2VehicleMessages.statusUpdate(unknown))))
    }

    @Test
    fun aPhoneThatAcceptsTheCarGetsIt() {
        val provider = FakeCar()
        val received = talk(provider) { phone ->
            phone.send(Iap2Messages.buildRaw(0x1d00) {})
            listOf(phone.recv(5_000)!!).also { phone.send(Iap2Messages.buildRaw(0x1d02) {}) }
        }
        assertEquals(1, received.size)
        assertTrue(Iap2BodyReader.of(received[0]).has(20) && Iap2BodyReader.of(received[0]).has(21))
        assertEquals(listOf(true), provider.identified)
    }

    @Test
    fun aPhoneThatRefusesTheCarStillConnects() {
        val provider = FakeCar()
        val received = talk(provider) { phone ->
            phone.send(Iap2Messages.buildRaw(0x1d00) {})
            val first = phone.recv(5_000)!!
            phone.send(Iap2Messages.buildRaw(0x1d03) { void(20); void(21) })
            val second = phone.recv(5_000)!!
            phone.send(Iap2Messages.buildRaw(0x1d02) {})
            listOf(first, second)
        }
        assertEquals(2, received.size)
        assertArrayEquals(
            Iap2IdentificationClient.identificationInformation(config).payload,
            received[1].payload,
        )
        assertEquals(listOf(false), provider.identified)
    }

    @Test
    fun aPhoneThatRefusesUsWithoutTheCarIsStillAnError() {
        val failure = runCatching {
            talk(FakeCar(car = null)) { phone ->
                phone.send(Iap2Messages.buildRaw(0x1d00) {})
                listOf(phone.recv(5_000)!!).also { phone.send(Iap2Messages.buildRaw(0x1d03) { void(3) }) }
            }
        }.exceptionOrNull()
        assertTrue(generateSequence(failure) { it.cause }.any { it is Iap2IdentificationException.Rejected })
    }

    @Test
    fun updatesGoOnlyWhenAskedAndWhenSomethingChanges() {
        var now = 10_000L
        val provider = FakeCar()
        val link = Iap2VehicleLink(provider, { now }) {}
        assertNull(link.next())
        assertFalse(link.handle(Iap2Frame(0x5001, ByteArray(0))))
        assertTrue(link.handle(Iap2Messages.buildRaw(0xa100) { void(21) }))
        assertTrue(link.active && provider.started)
        assertNull("no reading yet", link.next())
        provider.status = status
        assertNotNull(link.next())
        now += 5_000
        assertNull("nothing changed", link.next())
        provider.status = status.copy(energyWh = 67_000)
        now += 100
        assertNotNull(link.next())
        provider.status = status.copy(energyWh = 66_900)
        now += 100
        assertNull("one a second at most", link.next())
        now += 1_000
        assertNotNull(link.next())
        assertTrue(link.handle(Iap2Messages.buildRaw(0xa102) {}))
        assertFalse(link.active || provider.started)
        assertNull(link.next())
    }

    @Test
    fun aFaultInTheCarsDataIsNotAFaultInCarPlay() {
        val link = Iap2VehicleLink(object : Iap2VehicleProvider {
            override fun vehicle() = error("no car")
            override fun onIdentified(accepted: Boolean) = error("no car")
            override fun start() = error("no car")
            override fun stop() = error("no car")
            override fun latest() = error("no car")
        }, { 0L }) {}
        assertTrue(link.handle(Iap2Messages.buildRaw(0xa100) {}))
        assertNull(link.next())
        link.close()
    }

    private inner class FakeCar(private val car: Iap2ElectricVehicle? = this@Iap2VehicleTest.car) : Iap2VehicleProvider {
        val identified = ArrayList<Boolean>()
        var started = false
        var status: Iap2VehicleStatus? = null
        override fun vehicle() = car
        override fun onIdentified(accepted: Boolean) { identified += accepted }
        override fun start() { started = true }
        override fun stop() { started = false }
        override fun latest() = status
    }

    /** Runs our identification against [phone] over a real iAP2 link in memory; returns what the phone received. */
    private fun talk(provider: Iap2VehicleProvider, phone: (Iap2Session) -> List<Iap2Frame>): List<Iap2Frame> {
        val toPhone = LinkedBlockingQueue<ByteArray>()
        val toCar = LinkedBlockingQueue<ByteArray>()
        val pool = Executors.newFixedThreadPool(2)
        val ours = Iap2Session.open(Pipe(incoming = toCar, outgoing = toPhone))
        val theirs = Iap2Session.openWireless(Pipe(incoming = toPhone, outgoing = toCar))
        try {
            val received = pool.submit(Callable {
                assertTrue("the simulated iPhone must negotiate the link", theirs.awaitReady(5_000))
                phone(theirs)
            })
            val identified = pool.submit(Callable {
                Iap2VehicleLink(provider) {}.identify(Iap2IdentificationClient(ours), config, 8_000)
            })
            identified.get(10, TimeUnit.SECONDS)
            return received.get(10, TimeUnit.SECONDS)
        } finally {
            runCatching { ours.close() }
            runCatching { theirs.close() }
            pool.shutdownNow()
        }
    }

    private class Pipe(
        private val incoming: LinkedBlockingQueue<ByteArray>,
        private val outgoing: LinkedBlockingQueue<ByteArray>,
    ) : BlockingDuplexByteStream {
        private var rest = ByteArray(0)
        override fun send(data: ByteArray) { outgoing.put(data.copyOf()) }
        override fun recv(maxBytes: Int, timeoutMillis: Long): ByteArray? {
            if (rest.isEmpty()) rest = incoming.poll(timeoutMillis, TimeUnit.MILLISECONDS) ?: return null
            val part = rest.copyOf(minOf(maxBytes, rest.size))
            rest = rest.copyOfRange(part.size, rest.size)
            return part
        }
        override fun close() = Unit
    }
}
