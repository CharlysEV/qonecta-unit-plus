package com.andrerinas.openheadunit.aap.protocol.messages

import com.andrerinas.openheadunit.aap.protocol.proto.Sensors
import com.google.protobuf.Message
import kotlin.math.roundToInt

/**
 * Eventos pasivos de sensores del vehículo hacia Android Auto (`Channel.ID_SEN`).
 *
 * 100 % pasivo para el coche: únicamente reenvía al teléfono conectado los datos ya leídos de
 * `SafeLeapBatteryProbe` para mejorar el posicionamiento en túneles (*dead reckoning* de Maps/Waze),
 * freno de estacionamiento, marcha y nivel de batería EV.
 *
 * `AapTransport.send(SensorEvent)` solo transmite estos mensajes si el teléfono ha solicitado
 * explícitamente cada tipo mediante `SENSOR_STARTREQUEST`.
 */
class CarSpeedSensorEvent(speedKmh: Double) :
    SensorEvent(Sensors.SensorType.CAR_SPEED_VALUE, buildSpeedProto(speedKmh)) {

    companion object {
        /** Convierte km/h a milímetros por segundo (`m/s × 1000`, formato estándar AAP SpeedData). */
        fun encodeSpeedMmPerSec(speedKmh: Double): Int {
            if (speedKmh.isNaN() || speedKmh < 0.0) return 0
            return ((speedKmh / 3.6) * 1000.0).roundToInt().coerceAtLeast(0)
        }

        private fun buildSpeedProto(speedKmh: Double): Message =
            Sensors.SensorBatch.newBuilder()
                .addSpeedData(
                    Sensors.SensorBatch.SpeedData.newBuilder()
                        .setSpeedE6(encodeSpeedMmPerSec(speedKmh)),
                )
                .build()
    }
}

class GearSensorEvent(autoSdkGear: Int) :
    SensorEvent(Sensors.SensorType.GEAR_VALUE, buildGearProto(autoSdkGear)) {

    companion object {
        fun mapAutoSdkGear(autoSdkGear: Int): Sensors.SensorBatch.GearData.GEAR = when (autoSdkGear) {
            0 -> Sensors.SensorBatch.GearData.GEAR.PARK
            1 -> Sensors.SensorBatch.GearData.GEAR.REVERSE
            2 -> Sensors.SensorBatch.GearData.GEAR.NEUTRAL
            3, 4 -> Sensors.SensorBatch.GearData.GEAR.DRIVE
            else -> Sensors.SensorBatch.GearData.GEAR.NEUTRAL
        }

        private fun buildGearProto(autoSdkGear: Int): Message =
            Sensors.SensorBatch.newBuilder()
                .addGearData(
                    Sensors.SensorBatch.GearData.newBuilder()
                        .setGear(mapAutoSdkGear(autoSdkGear)),
                )
                .build()
    }
}

class ParkingBrakeSensorEvent(engaged: Boolean) :
    SensorEvent(Sensors.SensorType.PARKING_BRAKE_VALUE, buildBrakeProto(engaged)) {

    companion object {
        private fun buildBrakeProto(engaged: Boolean): Message =
            Sensors.SensorBatch.newBuilder()
                .addParkingbrakeData(
                    Sensors.SensorBatch.ParkingBrakeData.newBuilder()
                        .setIsEngaged(engaged),
                )
                .build()
    }
}

class FuelLevelSensorEvent(socPct: Double, rangeKm: Double) :
    SensorEvent(Sensors.SensorType.FUEL_LEVEL_VALUE, buildFuelProto(socPct, rangeKm)) {

    companion object {
        private fun buildFuelProto(socPct: Double, rangeKm: Double): Message {
            val pctE3 = (socPct.coerceIn(0.0, 100.0) * 1000.0).roundToInt()
            val builder = Sensors.SensorBatch.FuelData.newBuilder()
                .setFuellevel(pctE3)
                .setLowfuel(socPct < 15.0)
            if (!rangeKm.isNaN() && rangeKm >= 0.0) {
                builder.setRange(rangeKm.roundToInt())
            }
            return Sensors.SensorBatch.newBuilder()
                .addFuelData(builder)
                .build()
        }
    }
}

/** The car's energy sheet for Google Maps, already written by `AaEnergyModel`. */
class EnergyModelSensorEvent(model: ByteArray) :
    SensorEvent(
        Sensors.SensorType.ENERGY_MODEL_VALUE,
        Sensors.SensorBatch.newBuilder().addEnergyModel(com.google.protobuf.ByteString.copyFrom(model)).build(),
    )

class OdometerSensorEvent(odometerKm: Double, tripKm: Double = Double.NaN) :
    SensorEvent(Sensors.SensorType.ODOMETER_VALUE, buildOdometerProto(odometerKm, tripKm)) {

    companion object {
        private fun buildOdometerProto(odometerKm: Double, tripKm: Double): Message {
            val builder = Sensors.SensorBatch.OdometerData.newBuilder()
            if (!odometerKm.isNaN() && odometerKm >= 0.0) {
                builder.setKmsEl((odometerKm * 10.0).roundToInt().coerceAtLeast(0))
            }
            if (!tripKm.isNaN() && tripKm >= 0.0) {
                builder.setTripKmsEl((tripKm * 10.0).roundToInt().coerceAtLeast(0))
            }
            return Sensors.SensorBatch.newBuilder()
                .addOdometerData(builder)
                .build()
        }
    }
}

class CompassSensorEvent(bearingDeg: Double, pitchDeg: Double = 0.0, rollDeg: Double = 0.0) :
    SensorEvent(Sensors.SensorType.COMPASS_VALUE, buildCompassProto(bearingDeg, pitchDeg, rollDeg)) {

    companion object {
        private fun buildCompassProto(bearingDeg: Double, pitchDeg: Double, rollDeg: Double): Message {
            val bearingE6 = ((if (bearingDeg.isNaN()) 0.0 else bearingDeg) * 1_000_000.0).roundToInt()
            val pitchE6 = ((if (pitchDeg.isNaN()) 0.0 else pitchDeg) * 1_000_000.0).roundToInt()
            val rollE6 = ((if (rollDeg.isNaN()) 0.0 else rollDeg) * 1_000_000.0).roundToInt()
            return Sensors.SensorBatch.newBuilder()
                .addCompassData(
                    Sensors.SensorBatch.CompassData.newBuilder()
                        .setBearingE6(bearingE6)
                        .setPitchE6(pitchE6)
                        .setRollE6(rollE6),
                )
                .build()
        }
    }
}

class EnvironmentSensorEvent(tempC: Double, pressureHpa: Double = Double.NaN) :
    SensorEvent(Sensors.SensorType.ENVIRONMENT_VALUE, buildEnvProto(tempC, pressureHpa)) {

    companion object {
        private fun buildEnvProto(tempC: Double, pressureHpa: Double): Message {
            val builder = Sensors.SensorBatch.EnvironmentData.newBuilder()
            if (!tempC.isNaN()) {
                builder.setTemperatureE3((tempC * 1000.0).roundToInt())
            }
            if (!pressureHpa.isNaN() && pressureHpa > 0.0) {
                builder.setPressureE3((pressureHpa * 1000.0).roundToInt())
            }
            return Sensors.SensorBatch.newBuilder()
                .addEnviormentData(builder)
                .build()
        }
    }
}

class HvacSensorEvent(targetTempC: Double, currentTempC: Double) :
    SensorEvent(Sensors.SensorType.HVAC_VALUE, buildHvacProto(targetTempC, currentTempC)) {

    companion object {
        private fun buildHvacProto(targetTempC: Double, currentTempC: Double): Message {
            val builder = Sensors.SensorBatch.HvacData.newBuilder()
            if (!targetTempC.isNaN()) {
                builder.setTargetTemperatureE3((targetTempC * 1000.0).roundToInt())
            }
            if (!currentTempC.isNaN()) {
                builder.setCurrentTemperatureE3((currentTempC * 1000.0).roundToInt())
            }
            return Sensors.SensorBatch.newBuilder()
                .addHvacData(builder)
                .build()
        }
    }
}

class DeadReckoningSensorEvent(steeringAngleDeg: Double, wheelSpeedKmh: Double) :
    SensorEvent(Sensors.SensorType.DEAD_RECONING_VALUE, buildDeadReckoningProto(steeringAngleDeg, wheelSpeedKmh)) {

    companion object {
        private fun buildDeadReckoningProto(steeringAngleDeg: Double, wheelSpeedKmh: Double): Message {
            val builder = Sensors.SensorBatch.DeadReckoningData.newBuilder()
            if (!steeringAngleDeg.isNaN()) {
                builder.setSteeringAngel((steeringAngleDeg * 10.0).roundToInt())
            }
            if (!wheelSpeedKmh.isNaN() && wheelSpeedKmh >= 0.0) {
                builder.setWheelSpeed(CarSpeedSensorEvent.encodeSpeedMmPerSec(wheelSpeedKmh))
            }
            return Sensors.SensorBatch.newBuilder()
                .addDeadReckoning(builder)
                .build()
        }
    }
}

class DoorSensorEvent(bootOpen: Boolean, doorsOpen: BooleanArray) :
    SensorEvent(Sensors.SensorType.DOOR_VALUE, buildDoorProto(bootOpen, doorsOpen)) {

    companion object {
        private fun buildDoorProto(bootOpen: Boolean, doorsOpen: BooleanArray): Message {
            val builder = Sensors.SensorBatch.DoorData.newBuilder()
                .setHoodOpen(false)
                .setBootOpen(bootOpen)
            for (open in doorsOpen) {
                builder.addDoorOpen(open)
            }
            return Sensors.SensorBatch.newBuilder()
                .addDoorData(builder)
                .build()
        }
    }
}

class LightSensorEvent(headlightsState: Int, turnSignalState: Int, hazardOn: Boolean = false) :
    SensorEvent(Sensors.SensorType.LIGHT_VALUE, buildLightProto(headlightsState, turnSignalState, hazardOn)) {

    companion object {
        fun mapHeadlightState(state: Int): Sensors.SensorBatch.LightData.HeadlightState = when (state) {
            1 -> Sensors.SensorBatch.LightData.HeadlightState.HEADLIGHT_1
            2 -> Sensors.SensorBatch.LightData.HeadlightState.HEADLIGHT_2
            3 -> Sensors.SensorBatch.LightData.HeadlightState.HEADLIGHT_3
            else -> Sensors.SensorBatch.LightData.HeadlightState.HEADLIGHT_0
        }

        fun mapTurnSignalState(state: Int): Sensors.SensorBatch.LightData.TurnIndicatorState = when (state) {
            1 -> Sensors.SensorBatch.LightData.TurnIndicatorState.INDICATOR_1
            2 -> Sensors.SensorBatch.LightData.TurnIndicatorState.INDICATOR_2
            3 -> Sensors.SensorBatch.LightData.TurnIndicatorState.INDICATOR_3
            else -> Sensors.SensorBatch.LightData.TurnIndicatorState.INDICATOR_0
        }

        private fun buildLightProto(headlightsState: Int, turnSignalState: Int, hazardOn: Boolean): Message =
            Sensors.SensorBatch.newBuilder()
                .addLightData(
                    Sensors.SensorBatch.LightData.newBuilder()
                        .setHeadlight(mapHeadlightState(headlightsState))
                        .setTurnIndicator(mapTurnSignalState(turnSignalState))
                        .setHazardLightOn(hazardOn),
                )
                .build()
    }
}
