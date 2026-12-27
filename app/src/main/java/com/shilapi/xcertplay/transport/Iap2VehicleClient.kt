package com.shilapi.xcertplay.transport

import com.shilapi.xcertplay.iap2.body.Iap2BodyBuilder
import com.shilapi.xcertplay.iap2.body.Iap2BodyReader
import com.shilapi.xcertplay.iap2.message.Iap2Messages
import com.shilapi.xcertplay.iap2.wire.Iap2Frame
import kotlin.math.roundToInt

/** The electric car this accessory belongs to, as introduced to the iPhone. Sockets with 0 W are left out. */
data class Iap2ElectricVehicle(
    val name: String,
    val ccs2Watts: Int,
    val type2Watts: Int,
) {
    init {
        require(name.isNotBlank() && '\u0000' !in name) { "The car needs a name without U+0000" }
    }
}

/** What the phone can use of the car right now. A null is a reading the car has not given. */
data class Iap2VehicleStatus(
    val energyWh: Int,
    val capacityWh: Int,
    val batteryPct: Double,
    val rangeKm: Int? = null,
    val fullRangeKm: Int? = null,
    val outsideC: Int? = null,
    val batteryLow: Boolean = false,
    val charging: Boolean? = null,
)

/** The car's side of the iAP2 vehicle messages. It is only ever read, never commanded. */
interface Iap2VehicleProvider {
    /** Asked right before every identification: the car to introduce, null to say nothing about it. */
    fun vehicle(): Iap2ElectricVehicle?

    /** The identification that introduced the car is over; not [accepted] when the phone wanted it without the car. */
    fun onIdentified(accepted: Boolean)

    /** The phone wants the status from now on, until [stop]. */
    fun start()

    fun stop()

    fun latest(): Iap2VehicleStatus?
}

/**
 * iAP2 vehicle components (identification parameters 20 and 21) and status messages (0xA100-0xA102).
 * The electric fields are the ones Apple Maps plans charging stops with.
 */
object Iap2VehicleMessages {
    const val START_VEHICLE_STATUS_UPDATES = 0xa100
    const val VEHICLE_STATUS_UPDATE = 0xa101
    const val STOP_VEHICLE_STATUS_UPDATES = 0xa102

    private const val ENGINE_ELECTRIC = 2
    private const val CONNECTOR_CCS2 = 1
    private const val CONNECTOR_TYPE2 = 4

    // The same numbers name a reading in the component, in the phone's request and in the update.
    private const val RANGE = 3
    private const val OUTSIDE_TEMPERATURE = 4
    private const val RANGE_WARNING = 6
    private const val RANGE_ELECTRIC = 11
    private const val ELECTRIC_CHARGE = 21
    private const val MAX_RANGE = 30
    private val ELECTRIC_CHARGE_FIELDS = 21..28
    private val OFFERED = listOf(RANGE, OUTSIDE_TEMPERATURE, RANGE_WARNING, RANGE_ELECTRIC, ELECTRIC_CHARGE, MAX_RANGE)

    /** Adds both components to an identification that is being built. */
    fun describe(body: Iap2BodyBuilder, vehicle: Iap2ElectricVehicle) {
        body.group(20) {
            u16(0, 43)
            string(1, vehicle.name)
            bytes(2, byteArrayOf(ENGINE_ELECTRIC.toByte()))
            string(6, vehicle.name)
            string(8, vehicle.name)
            // All the sockets travel together in one parameter, one byte each.
            val sockets = buildList {
                if (vehicle.ccs2Watts > 0) add(CONNECTOR_CCS2.toByte())
                if (vehicle.type2Watts > 0) add(CONNECTOR_TYPE2.toByte())
            }
            if (sockets.isNotEmpty()) bytes(11, sockets.toByteArray())
            if (vehicle.ccs2Watts > 0) u32(13, vehicle.ccs2Watts)
            if (vehicle.type2Watts > 0) u32(16, vehicle.type2Watts)
        }
        body.group(21) {
            u16(0, 44)
            string(1, vehicle.name)
            OFFERED.forEach(::void)
        }
    }

    /** What the phone asks for in 0xA100; empty means everything. */
    fun requested(frame: Iap2Frame): Set<Int> = Iap2BodyReader.of(frame).list().mapTo(LinkedHashSet()) { it.id }

    fun statusUpdate(status: Iap2VehicleStatus, requested: Set<Int> = emptySet()): Iap2Frame {
        fun wanted(field: Int) = requested.isEmpty() || field in requested
        val range = status.rangeKm?.coerceIn(0, 0xffff)
        return Iap2Messages.buildRaw(VEHICLE_STATUS_UPDATE) {
            if (wanted(RANGE)) optionalU16(RANGE, range)
            if (wanted(OUTSIDE_TEMPERATURE)) optionalI16(OUTSIDE_TEMPERATURE, status.outsideC?.coerceIn(-60, 80))
            if (wanted(RANGE_WARNING)) bool(RANGE_WARNING, status.batteryLow)
            if (wanted(RANGE_ELECTRIC)) optionalU16(RANGE_ELECTRIC, range)
            if (requested.isEmpty() || requested.any { it in ELECTRIC_CHARGE_FIELDS }) {
                u32(21, 0)
                u32(22, status.energyWh.coerceIn(0, status.capacityWh))
                u32(23, status.capacityWh)
                u32(24, (status.batteryPct.coerceIn(0.0, 100.0) * 1000).roundToInt())
                status.charging?.let { bool(25, it) }
            }
            if (wanted(MAX_RANGE)) optionalU16(MAX_RANGE, status.fullRangeKm?.coerceIn(0, 0xffff))
        }
    }
}

/**
 * The vehicle part of one iAP2 control loop, shared by the wired and the wireless one. Everything here is optional:
 * without a provider, or if the phone refuses the car, CarPlay goes on exactly as it does without it.
 */
internal class Iap2VehicleLink(
    private val provider: Iap2VehicleProvider?,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
    private val onProgress: (String) -> Unit,
) {
    var active = false
        private set
    private var requested: Set<Int> = emptySet()
    private var lastSent: Iap2VehicleStatus? = null
    private var lastSentAt = 0L

    fun identify(client: Iap2IdentificationClient, config: Iap2IdentificationConfig, timeoutMillis: Long) {
        val vehicle = safely("vehicle") { provider?.vehicle() }
        if (vehicle == null) {
            client.identify(config, timeoutMillis)
            return
        }
        onProgress("iap2 identification introduces the car: $vehicle")
        val accepted = client.identify(config.copy(electricVehicle = vehicle), timeoutMillis)
        onProgress(if (accepted) "iap2 car accepted by the phone" else "iap2 car refused by the phone, going on without it")
        safely("identified") { provider?.onIdentified(accepted) }
    }

    /** True when the message was about the car and is dealt with. */
    fun handle(frame: Iap2Frame): Boolean = when (frame.messageId) {
        Iap2VehicleMessages.START_VEHICLE_STATUS_UPDATES -> {
            requested = safely("request") { Iap2VehicleMessages.requested(frame) }.orEmpty()
            onProgress("iap2 rx=0xa100 start-vehicle-status fields=$requested")
            lastSent = null
            if (provider != null && !active) {
                active = true
                safely("start") { provider.start() }
            }
            true
        }
        Iap2VehicleMessages.STOP_VEHICLE_STATUS_UPDATES -> {
            onProgress("iap2 rx=0xa102 stop-vehicle-status")
            close()
            true
        }
        else -> false
    }

    /** The next update to send, only when something changed and never more than one a second. */
    fun next(): Iap2Frame? {
        if (!active) return null
        val now = nowMillis()
        if (lastSent != null && now - lastSentAt < MIN_INTERVAL_MILLIS) return null
        val status = safely("status") { provider?.latest() } ?: return null
        if (status == lastSent) return null
        val frame = safely("update") { Iap2VehicleMessages.statusUpdate(status, requested) } ?: return null
        if (lastSent == null) onProgress("iap2 tx=0xa101 vehicle-status $status")
        lastSent = status
        lastSentAt = now
        return frame
    }

    fun close() {
        if (!active) return
        active = false
        safely("stop") { provider?.stop() }
    }

    /** A fault in the car's data must never take CarPlay down with it. */
    private fun <T> safely(what: String, block: () -> T): T? = try {
        block()
    } catch (error: Exception) {
        onProgress("iap2 vehicle $what failed: ${error.message}")
        null
    }

    private companion object {
        const val MIN_INTERVAL_MILLIS = 1_000L
    }
}
