package com.headqlink.unit.cloud;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Lectura directa de la nube en Unit+: un 17 suelto no borra la sesión (como LMB10 beta.40, Z212). */
public class SessionRejectPolicyTest {
    private static final long MIN = 60_000L;

    @Test
    public void code17IsATokenProblem() {
        assertTrue(new LeapApi.ApiException(200, 17, "Generation error").tokenProblem());
        assertFalse(new LeapApi.ApiException(200, 5, "otra cosa").tokenProblem());
    }

    @Test
    public void pollingEvery35sNeedsAnHourOfRejections() {
        SessionRejectPolicy.Run r = null;
        long t = 0;
        while (t < 59 * MIN) {
            r = SessionRejectPolicy.next(r, t);
            assertFalse("a los " + t / MIN + " min aún no", SessionRejectPolicy.closes(r));
            t += 35_000L;
        }
        r = SessionRejectPolicy.next(r, 61 * MIN);
        assertTrue(SessionRejectPolicy.closes(r));
    }

    @Test
    public void aQuietGapStartsOver() {
        SessionRejectPolicy.Run r = SessionRejectPolicy.next(null, 0);
        r = SessionRejectPolicy.next(r, SessionRejectPolicy.GAP_RESET_MS + 1);
        assertEquals(1, r.count);
    }
}
