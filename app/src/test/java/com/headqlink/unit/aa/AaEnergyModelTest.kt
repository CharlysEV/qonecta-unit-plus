package com.headqlink.unit.aa

import com.andrerinas.openheadunit.aap.protocol.messages.EnergyModelSensorEvent
import com.andrerinas.openheadunit.aap.protocol.proto.Sensors
import com.google.protobuf.UnknownFieldSet
import com.headqlink.unit.extended.ChargeLogEngine
import com.headqlink.unit.extended.EvRouteEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The energy sheet that Google Maps gets from the car, and what it answers. */
class AaEnergyModelTest {
    private val proMax = ChargeLogEngine.PROFILE_C10_PROMAX
    private val bevs = listOf(
        ChargeLogEngine.PROFILE_C10_PRO, proMax, ChargeLogEngine.PROFILE_C10_PROMAX_AWD,
        ChargeLogEngine.PROFILE_B10_LIFE, ChargeLogEngine.PROFILE_B10_PRO, ChargeLogEngine.PROFILE_B10_PROMAX,
        ChargeLogEngine.PROFILE_B05_PRO, ChargeLogEngine.PROFILE_B05_PROMAX,
        ChargeLogEngine.PROFILE_B03X_PRO, ChargeLogEngine.PROFILE_B03X_PROMAX,
    )

    private fun UnknownFieldSet.sub(field: Int, index: Int = 0): UnknownFieldSet =
        UnknownFieldSet.parseFrom(getField(field).lengthDelimitedList[index])
    private fun UnknownFieldSet.num(field: Int): Int = getField(field).varintList[0].toInt()
    private fun UnknownFieldSet.real(field: Int): Float = Float.fromBits(getField(field).fixed32List[0])

    private fun capacity(p: ChargeLogEngine.VehicleChargeProfile) = AaEnergyFeed.capacityWh(p, Double.NaN)

    @Test
    fun carriesTheBatteryAndTheCar() {
        val sheet = UnknownFieldSet.parseFrom(AaEnergyModel.build(proMax, 81_900, 40_950, 12.0))
        val car = sheet.sub(1)
        assertEquals(40_950, car.sub(3).num(1))
        assertEquals(81_900, car.sub(4).num(1))
        assertTrue(car.sub(2).num(1) in 1_900..2_600)
        assertEquals(12f, car.real(7), 0.01f)
        assertEquals(220_000, car.num(9))
        assertEquals(180_000, car.num(10))
    }

    @Test
    fun neverSaysZeroNorMoreThanFull() {
        fun energy(wh: Int) = UnknownFieldSet.parseFrom(AaEnergyModel.build(proMax, 81_900, wh, 20.0)).sub(1).sub(3).num(1)
        assertEquals(1, energy(0))
        assertEquals(81_900, energy(90_000))
    }

    @Test
    fun spendsWhatOurPlannerSaysAt110() {
        for (p in bevs) {
            val road = AaEnergyModel.roadLoad(p, 20.0)
            val v = 110 / 3.6
            val battery = AaEnergyModel.batteryPowerW(v, (road.constantN + road.quadratic * v * v) * v, capacity(p), 20.0)
            assertEquals(p.id, AaEnergyModel.plannerKwhPer100(p), battery / 1000 / 110 * 100, 0.05)
            // And with believable physics behind it, not with any numbers that happen to match.
            assertTrue("${p.id} $road", road.constantN in 130.0..320.0 && road.quadratic in 0.28..0.60)
        }
    }

    @Test
    fun spendsMoreInTheCold() {
        val mild = AaEnergyModel.roadLoad(proMax, 20.0)
        val cold = AaEnergyModel.roadLoad(proMax, -5.0)
        assertTrue(cold.constantN > mild.constantN * 1.1)
        assertEquals(mild.quadratic, cold.quadratic, 1e-9)
        assertTrue(AaEnergyModel.auxW(-5.0) > AaEnergyModel.auxW(20.0) * 3)
        // A couple of degrees up or down must not make Maps plan the route again.
        assertEquals(AaEnergyModel.roadLoad(proMax, 8.0), AaEnergyModel.roadLoad(proMax, 6.0))
    }

    @Test
    fun chargesAsTheVariantDoes() {
        for (p in bevs) {
            val cap = capacity(p)
            for (charger in AaEnergyModel.CHARGER_WATTS) {
                val table = AaEnergyModel.chargeTable(p, cap, charger)
                assertEquals(cap, table.first().first)
                table.zipWithNext { a, b -> assertTrue("$charger", a.first > b.first && a.second > b.second) }
                assertTrue(table.last().second > 0)
            }
            val fast = AaEnergyModel.chargeTable(p, cap, 350_000)
            val minutes = (fast[6].second - fast[16].second) / 60.0 // 30 to 80 %
            assertEquals("${p.id} 30-80", p.charge30to80Min.toDouble(), minutes, 6.0)
        }
        // At home, a night: 81,9 kWh at 11 kW less losses.
        val home = AaEnergyModel.chargeTable(proMax, 81_900, 11_000).first().second / 3600.0
        assertTrue("$home h", home in 7.0..9.0)
    }

    @Test
    fun goesInTheSensorMessageMapsReads() {
        for (p in bevs) {
            val bytes = AaEnergyModel.build(p, capacity(p), capacity(p) / 2, 20.0)
            // One Android Auto frame carries 16 KB at most, encryption included.
            assertTrue("${p.id} ${bytes.size}", bytes.size in 2_000..12_000)
            val event = EnergyModelSensorEvent(bytes)
            assertEquals(23, event.sensorType)
            val batch = event.parse(Sensors.SensorBatch.newBuilder()).build()
            assertEquals(1, batch.energyModelCount)
            assertTrue(bytes.contentEquals(batch.getEnergyModel(0).toByteArray()))
        }
        System.getProperty("energy.dump")?.let { File(it).writeBytes(AaEnergyModel.build(proMax, 81_900, 67_158, 19.0)) }
    }

    @Test
    fun understandsThePhoneAskingForIt() {
        // type = 23, min_update_period = 0. Before, an unknown type broke the message and with it the connection.
        val request = Sensors.SensorRequest.parseFrom(byteArrayOf(0x08, 23, 0x10, 0))
        assertEquals(Sensors.SensorType.ENERGY_MODEL, request.type)
    }

    @Test
    fun sendsWhenSomethingChanges() {
        assertTrue(AaEnergyFeed.isDue(null, Double.NaN, 0, 50_000, 20.0))
        assertFalse(AaEnergyFeed.isDue(50_000, 20.0, 5_000, 50_050, 20.5))
        assertTrue(AaEnergyFeed.isDue(50_000, 20.0, 5_000, 49_181, 20.0))
        assertTrue(AaEnergyFeed.isDue(50_000, 20.0, 5_000, 50_000, 23.0))
        assertTrue(AaEnergyFeed.isDue(50_000, 20.0, 31_000, 50_000, 20.0))
        assertTrue(AaEnergyFeed.isDue(50_000, Double.NaN, 5_000, 50_000, 20.0))
        assertFalse(AaEnergyFeed.isDue(50_000, 20.0, 5_000, 50_000, Double.NaN))
    }

    // --- The answer ---

    private fun set(vararg fields: Pair<Int, Any>): UnknownFieldSet {
        val out = UnknownFieldSet.newBuilder()
        for ((n, v) in fields) {
            val f = UnknownFieldSet.Field.newBuilder()
            if (v is UnknownFieldSet) f.addLengthDelimited(v.toByteString()) else f.addVarint((v as Int).toLong())
            out.mergeField(n, f.build())
        }
        return out.build()
    }
    private fun parse(forecast: UnknownFieldSet): AaEnergyForecast? {
        val message = ByteArray(6) + set(1 to forecast).toByteArray()
        return AaEnergyForecast.parse(message, 6, message.size - 6)
    }

    @Test
    fun readsTheBatteryAtEachStop() {
        val f = parse(
            set(
                1 to set(1 to 180_000, 2 to 12_285),
                2 to set(1 to 230_000),
                3 to 1,
                5 to set(1 to set(1 to 180_000, 2 to 12_285, 4 to 6_000), 2 to set(1 to 40_000, 2 to 150_000, 3 to 1_320)),
                5 to set(1 to set(1 to 140_000, 2 to 20_475)),
            ),
        )!!
        assertEquals(listOf(12_285, 20_475), f.stops.map { it.energyWh })
        assertEquals(150_000, f.stops[0].chargerWatts)
        assertEquals(230_000, f.emptyAtMeters)
        assertEquals("15 % in 180 km (charge 22 min at 150 kW), 25 % in 140 km · empty in 230 km", AaEnergyFeed.describe(f, 81_900))
    }

    @Test
    fun readsTheOldFormatNegativesAndNonsense() {
        val old = parse(set(1 to set(1 to 300_000, 2 to -4_095)))!!
        assertEquals("-5 % in 300 km", AaEnergyFeed.describe(old, 81_900))
        val working = parse(set(1 to set(1 to 300_000)))!!
        assertNull(working.stops.single().energyWh)
        assertNull(parse(set(3 to 1)))
        assertNull(AaEnergyForecast.parse(byteArrayOf(0x0a, 0x7f, 1), 0, 3))
        assertNull(AaEnergyForecast.parse(ByteArray(0), 0, 0))
    }

    @Test
    fun plannerStillTellsTheVariantsApart() {
        // The sheet leans on this function; if it stopped depending on the variant, every car would get the same one.
        val pro = EvRouteEngine.estimateEvEnergy(110.0, 60.0, 0.0, 0.0, 100.0, profile = proMax).avgKwhPer100
        val awd = EvRouteEngine.estimateEvEnergy(110.0, 60.0, 0.0, 0.0, 100.0, profile = ChargeLogEngine.PROFILE_C10_PROMAX_AWD).avgKwhPer100
        assertTrue(awd > pro)
    }
}
