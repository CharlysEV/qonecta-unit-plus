package com.headqlink.unit.companion.cloud;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Pruebas unitarias de detección de enchufe y carga en {@link LeapStatus}. */
public class LeapStatusTest {

    private static Map<String, Object> baseSignals() {
        Map<String, Object> m = new HashMap<>();
        m.put("soc", 61);
        m.put("preciseSoc", 61.0);
        m.put("liveRemainingRange", 252);
        m.put("gear", 0);
        m.put("speed", 0.0);
        m.put("bcmKeyPositionOn3", 0);
        return m;
    }

    @Test
    public void c10_800v_acCharging_withoutLegacyPlugFlags_isDetected() {
        Map<String, Object> m = baseSignals();
        m.put("chargeState", 1);
        m.put("acInputSlowCharge", 0);
        m.put("dcInputFastCharge", 0);
        m.put("batteryVoltage", 724.0);
        m.put("batteryCurrent", -2.699);
        m.put("chargeRemainTime", 1005);

        LeapStatus s = LeapStatus.fromMap(m);
        assertTrue(s.pluggedIn());
        assertTrue(s.charging());
        assertFalse(s.dcPlugged());
        assertEquals(-1.954, s.powerKw(), 0.01);
        assertTrue(s.logLine().contains("cargando CA, 2.0 kW"));
    }

    @Test
    public void legacyAcCharging_withoutCurrent_isDetected() {
        Map<String, Object> m = baseSignals();
        m.put("acInputSlowCharge", 1);
        m.put("dcInputFastCharge", 0);
        m.put("chargeState", 1);

        LeapStatus s = LeapStatus.fromMap(m);
        assertTrue(s.pluggedIn());
        assertTrue(s.charging());
        assertFalse(s.dcPlugged());
    }

    @Test
    public void dcFastCharging_withAndWithoutSignal1197_isDetected() {
        Map<String, Object> explicit = baseSignals();
        explicit.put("dcInputFastCharge", 1);
        explicit.put("chargeState", 2);
        explicit.put("batteryVoltage", 760.0);
        explicit.put("batteryCurrent", -120.0);
        explicit.put("chargeRemainTime", 18);
        LeapStatus s1 = LeapStatus.fromMap(explicit);
        assertTrue(s1.pluggedIn());
        assertTrue(s1.charging());
        assertTrue(s1.dcPlugged());

        Map<String, Object> inferred = baseSignals();
        inferred.put("dcInputFastCharge", 0);
        inferred.put("acInputSlowCharge", 0);
        inferred.put("chargeState", 2);
        inferred.put("batteryVoltage", 760.0);
        inferred.put("batteryCurrent", -120.0);
        inferred.put("chargeRemainTime", 18);
        LeapStatus s2 = LeapStatus.fromMap(inferred);
        assertTrue(s2.pluggedIn());
        assertTrue(s2.charging());
        assertTrue(s2.dcPlugged());
    }

    @Test
    public void pluggedPausedAndIdleGreyZone_arePluggedNotCharging() {
        Map<String, Object> scheduled = baseSignals();
        scheduled.put("chargeState", 4);
        scheduled.put("acInputSlowCharge", 0);
        scheduled.put("dcInputFastCharge", 0);
        scheduled.put("batteryCurrent", 0.0);
        scheduled.put("chargeRemainTime", 0);
        LeapStatus s1 = LeapStatus.fromMap(scheduled);
        assertTrue(s1.pluggedIn());
        assertFalse(s1.charging());

        Map<String, Object> greyIdle = baseSignals();
        greyIdle.put("chargeState", 1);
        greyIdle.put("batteryVoltage", 400.0);
        greyIdle.put("batteryCurrent", -1.5);
        greyIdle.put("chargeRemainTime", 0);
        LeapStatus s2 = LeapStatus.fromMap(greyIdle);
        assertTrue(s2.pluggedIn());
        assertFalse(s2.charging());
    }

    @Test
    public void completedCharge_withAndWithout3736_isPluggedNotCharging() {
        Map<String, Object> withFlag = baseSignals();
        withFlag.put("chargeState", 2);
        withFlag.put("chargeCompleted", 1);
        withFlag.put("batteryCurrent", 0.0);
        withFlag.put("chargeRemainTime", 0);
        LeapStatus s1 = LeapStatus.fromMap(withFlag);
        assertTrue(s1.pluggedIn());
        assertFalse(s1.charging());

        Map<String, Object> withoutFlag = baseSignals();
        withoutFlag.put("chargeState", 2);
        withoutFlag.put("batteryCurrent", 0.0);
        withoutFlag.put("chargeRemainTime", 0);
        LeapStatus s2 = LeapStatus.fromMap(withoutFlag);
        assertTrue(s2.pluggedIn());
        assertFalse(s2.charging());
    }

    @Test
    public void drivingWithRegen_isNeverPluggedOrCharging() {
        Map<String, Object> m = baseSignals();
        m.put("gear", 1);
        m.put("speed", 65.0);
        m.put("bcmKeyPositionOn3", 1);
        m.put("chargeState", 5);
        m.put("batteryVoltage", 720.0);
        m.put("batteryCurrent", -35.0);

        LeapStatus s = LeapStatus.fromMap(m);
        assertFalse(s.pluggedIn());
        assertFalse(s.charging());
        assertFalse(s.dcPlugged());
    }

    /** #104: C10 REEV aparcada sin cable; la nube deja la entrada CA a true (valores reales del report). */
    @Test
    public void reevUnplugged_withStuckAcInput_isNotPlugged() {
        Map<String, Object> m = baseSignals();
        m.put("fuelLevel", 40);
        m.put("chargeState", 0);
        m.put("acInputSlowCharge", 1);
        m.put("dcInputFastCharge", 0);
        m.put("batteryVoltage", 334.2);
        m.put("batteryCurrent", 0.1);

        LeapStatus s = LeapStatus.fromMap(m);
        assertFalse(s.pluggedIn());
        assertFalse(s.pluggedInOrWaiting());
        assertFalse(s.charging());

        // Same REEV really charging: current flows, so the AC input counts again.
        m.put("batteryCurrent", -16.0);
        m.put("chargeRemainTime", 180);
        assertTrue(LeapStatus.fromMap(m).pluggedIn());

        // A BEV gets the same stuck signal (#165 of Qonecta+, #219), so it isn't shown as plugged. Waiting for a
        // scheduled charge looks exactly like it, so the cable button and the parking alerts still count it.
        Map<String, Object> bev = baseSignals();
        bev.put("chargeState", 0);
        bev.put("acInputSlowCharge", 1);
        bev.put("batteryCurrent", 0.1);
        assertFalse(LeapStatus.fromMap(bev).pluggedIn());
        assertTrue(LeapStatus.fromMap(bev).pluggedInOrWaiting());

        // Really charging, the BEV is plugged; and driving with the signal stuck it never counts.
        bev.put("chargeState", 1);
        bev.put("batteryCurrent", -12.0);
        bev.put("chargeRemainTime", 240);
        assertTrue(LeapStatus.fromMap(bev).pluggedIn());
        bev.put("gear", 1);
        assertFalse(LeapStatus.fromMap(bev).pluggedInOrWaiting());
    }

    @Test
    public void unpluggedParked_isNotPluggedOrCharging() {
        Map<String, Object> m = baseSignals();
        m.put("chargeState", 0);
        m.put("acInputSlowCharge", 0);
        m.put("dcInputFastCharge", 0);
        m.put("batteryCurrent", 0.0);
        m.put("chargeRemainTime", 0);

        LeapStatus s = LeapStatus.fromMap(m);
        assertFalse(s.pluggedIn());
        assertFalse(s.charging());
    }

    @Test
    public void windowSignals_andGearLabels_areParsedAccurately() {
        Map<String, Object> closed = baseSignals();
        closed.put("windowFlPercent", 0);
        closed.put("windowFrPercent", 0);
        closed.put("windowRlState", 0);
        closed.put("windowRrState", 0);
        closed.put("gear", 0);
        LeapStatus sClosed = LeapStatus.fromMap(closed);
        assertEquals(Boolean.FALSE, sClosed.anyWindowOpen());
        assertEquals("P", sClosed.gearLabel());

        Map<String, Object> vented = baseSignals();
        vented.put("windowFlPercent", 10);
        vented.put("windowFrPercent", 0);
        vented.put("gear", 1);
        LeapStatus sOpen = LeapStatus.fromMap(vented);
        assertEquals(Boolean.TRUE, sOpen.windowOpen(0));
        assertEquals(Boolean.FALSE, sOpen.windowOpen(1));
        assertEquals(Boolean.TRUE, sOpen.anyWindowOpen());
        assertEquals("D", sOpen.gearLabel());

        Map<String, Object> reverse = baseSignals();
        reverse.put("gear", 2);
        assertEquals("R", LeapStatus.fromMap(reverse).gearLabel());

        Map<String, Object> missingWin = baseSignals();
        assertEquals(null, LeapStatus.fromMap(missingWin).anyWindowOpen());
    }

    @Test
    public void windowsCommands_andCarPicturePath_arePermitted() {
        assertTrue(LeapApi.allowed(LeapApi.PATH_CAR_PICTURE));
        assertTrue(LeapApi.COMMANDS.contains(LeapApi.CMD_WINDOWS));
        CarCommand openWin = new CarCommand(CarCommand.Kind.WINDOWS_OPEN);
        CarCommand closeWin = new CarCommand(CarCommand.Kind.WINDOWS_CLOSE);
        assertEquals("230", openWin.cmdId());
        assertEquals("230", closeWin.cmdId());
        assertTrue(openWin.needsConfirm());
        assertFalse(closeWin.needsConfirm());
        // Venting: step 2 (~20 %) on the 0-10 scale of B10/C10 (#142), 20 % on the T03.
        assertEquals("{\"value\":\"2\"}", openWin.content("C10", Double.NaN));
        assertEquals("{\"value\":\"2\"}", openWin.content("C10 REEV", Double.NaN));
        assertEquals("{\"value\":\"20\"}", openWin.content("T03", Double.NaN));
        assertEquals("{\"value\":\"2\"}", openWin.content("B10", Double.NaN));
        assertEquals("{\"value\":\"2\"}", openWin.content("B05", Double.NaN));
        assertEquals("{\"value\":\"2\"}", openWin.content("B03X", Double.NaN));
        assertEquals("{\"value\":\"0\"}", closeWin.content("B10", Double.NaN));
        // Half and full: 5 / 10 on the steps, 50 / 100 on the T03.
        CarCommand half = new CarCommand(CarCommand.Kind.WINDOWS_OPEN, 22, CarCommand.Mode.AUTO, 50);
        CarCommand full = new CarCommand(CarCommand.Kind.WINDOWS_OPEN, 22, CarCommand.Mode.AUTO, 100);
        assertEquals("{\"value\":\"5\"}", half.content("C10", Double.NaN));
        assertEquals("{\"value\":\"10\"}", full.content("B10", Double.NaN));
        assertEquals("{\"value\":\"50\"}", half.content("T03", Double.NaN));
        assertEquals("{\"value\":\"100\"}", full.content("T03", Double.NaN));
    }

    @Test
    public void reevSlowAc_bypassingCurrent_isDetectedByState2AndRemain() {
        Map<String, Object> m = baseSignals();
        m.put("fuelLevel", 50.0);
        m.put("chargeState", 2);
        m.put("batteryCurrent", 0.0);
        m.put("chargeRemainTime", 180);

        LeapStatus s = LeapStatus.fromMap(m);
        assertTrue(s.reev());
        assertTrue(s.pluggedIn());
        assertTrue(s.charging());
    }

    @Test
    public void climateActive_parsesHvacAndDefrostSignalsOrMissingNull() {
        Map<String, Object> on = baseSignals();
        on.put("climateSwitch", 1);
        assertEquals(Boolean.TRUE, LeapStatus.fromMap(on).climateActive);

        Map<String, Object> defrost = baseSignals();
        defrost.put("climateSwitch", 0);
        defrost.put("windshieldDefrost", 1);
        assertEquals(Boolean.TRUE, LeapStatus.fromMap(defrost).climateActive);

        Map<String, Object> off = baseSignals();
        off.put("climateSwitch", 0);
        off.put("windshieldDefrost", 0);
        assertEquals(Boolean.FALSE, LeapStatus.fromMap(off).climateActive);

        assertEquals(null, LeapStatus.fromMap(baseSignals()).climateActive);
    }

    @Test
    public void slowAcCharging_withRemainTimeAndMissingFlags_isDetected() {
        Map<String, Object> m = baseSignals();
        m.put("chargeState", 0);
        m.put("acInputSlowCharge", 0);
        m.put("dcInputFastCharge", 0);
        m.put("chargeRemainTime", 230);
        m.put("batteryVoltage", 400.0);
        m.put("batteryCurrent", -5.5);

        LeapStatus s = LeapStatus.fromMap(m);
        assertTrue(s.pluggedIn());
        assertTrue(s.charging());
        assertFalse(s.dcPlugged());
    }

    @Test
    public void stickyChargeCompletedFlag_overriddenByActiveFlowAndRemainTime() {
        Map<String, Object> m = baseSignals();
        m.put("chargeState", 1);
        m.put("chargeCompleted", 1);
        m.put("chargeRemainTime", 230);
        m.put("batteryVoltage", 400.0);
        m.put("batteryCurrent", -6.0);

        LeapStatus s = LeapStatus.fromMap(m);
        assertTrue(s.pluggedIn());
        assertTrue(s.charging());
        assertFalse(s.dcPlugged());
    }

    @Test
    public void anOldFrameThatSaysOnMeansTheCarWentSilent() {
        long now = 1_800_000_000_000L;
        long twoHoursAgo = now - 2 * 60 * 60_000L;
        assertTrue(LeapStatus.silentWhileOn(true, Double.NaN, twoHoursAgo, now));
        assertTrue(LeapStatus.silentWhileOn(null, 30.0, twoHoursAgo, now));
        // Un dato reciente es un coche en marcha de verdad; uno apagado, aparcado; sin hora, no se sabe.
        assertFalse(LeapStatus.silentWhileOn(true, 30.0, now - 60_000L, now));
        assertFalse(LeapStatus.silentWhileOn(false, 0.0, twoHoursAgo, now));
        assertFalse(LeapStatus.silentWhileOn(true, 30.0, 0L, now));
    }
}
