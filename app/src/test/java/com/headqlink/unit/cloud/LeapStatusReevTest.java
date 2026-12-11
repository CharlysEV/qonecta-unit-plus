package com.headqlink.unit.cloud;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #165 (and #104 in Companion): a C10 (REEV or BEV) parked without the cable, with the cloud's AC input stuck at true. */
public class LeapStatusReevTest {

    private static Map<String, Object> parked() {
        Map<String, Object> m = new HashMap<>();
        m.put("soc", 45);
        m.put("gear", 0);
        m.put("speed", 0.0);
        return m;
    }

    @Test
    public void reevUnplugged_withStuckAcInput_isNotPlugged() {
        Map<String, Object> m = parked();
        m.put("fuelLevel", 40);
        m.put("chargeState", 0);
        m.put("acInputSlowCharge", 1);
        m.put("dcInputFastCharge", 0);
        m.put("batteryVoltage", 334.2);
        m.put("batteryCurrent", 0.1);
        assertFalse(LeapStatus.fromMap(m).pluggedIn());
        assertFalse(LeapStatus.fromMap(m).charging());

        // The same REEV really charging: current flows and there is time left, so the AC input counts again.
        m.put("batteryCurrent", -16.0);
        m.put("chargeRemainTime", 180);
        assertTrue(LeapStatus.fromMap(m).pluggedIn());

        // #165: a BEV C10 gets the same stuck AC input from the cloud, so it isn't plugged either.
        Map<String, Object> bev = parked();
        bev.put("chargeState", 0);
        bev.put("acInputSlowCharge", 1);
        bev.put("batteryCurrent", 0.1);
        assertFalse(LeapStatus.fromMap(bev).pluggedIn());

        // ...but a BEV really charging is.
        bev.put("chargeState", 1);
        bev.put("batteryCurrent", -12.0);
        bev.put("chargeRemainTime", 240);
        assertTrue(LeapStatus.fromMap(bev).pluggedIn());
    }
}
