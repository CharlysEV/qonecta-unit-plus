package com.headqlink.unit.companion.cloud;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** El 17 de la nube al renovar no cierra la sesión a la primera (como LMB10 beta.40, Z212). */
public class SessionRejectTest {
    private static final long MIN = 60_000L;

    private static LeapApi api(LeapApi.Transport t) {
        LeapApi.Session s = new LeapApi.Session();
        s.userId = "u";
        s.token = "tok-1";
        s.refreshToken = "rtok-1";
        s.deviceId = "dev";
        LeapApi a = new LeapApi(t, null, () -> 1_700_000_000_000L, new Random(1L), s.deviceId);
        a.restoreForTest(s, "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8), new LeapTls.Identity(null, null));
        LeapApi.refreshRetryDelayMs = 0;
        return a;
    }

    @Test
    public void code17IsATokenProblemEvenWithoutTheWord() {
        assertTrue(new LeapApi.ApiException(200, 17, "Generation error").tokenProblem());
        assertFalse(new LeapApi.ApiException(200, 5, "otra cosa").tokenProblem());
    }

    @Test
    public void refreshRetriesOnceAndSucceeds() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        LeapApi a = api((id, path, h, body) -> calls.incrementAndGet() == 1
                ? new LeapApi.Response(200, "{\"code\":17,\"message\":\"Token generation error\"}")
                : new LeapApi.Response(200, "{\"code\":0,\"data\":{\"token\":\"tok-2\",\"refreshToken\":\"rtok-2\"}}"));
        a.refresh();
        assertEquals(2, calls.get());
        assertEquals("tok-2", a.session().token);
    }

    @Test
    public void refreshRejectedTwiceCarriesTheCode() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        LeapApi a = api((id, path, h, body) -> {
            calls.incrementAndGet();
            return new LeapApi.Response(200, "{\"code\":17,\"message\":\"Token generation error\"}");
        });
        try {
            a.refresh();
            fail();
        } catch (LeapApi.SessionExpiredException e) {
            assertEquals(17, e.apiCode);
        }
        assertEquals(2, calls.get());
    }

    @Test
    public void oneRejectOrABriefBurstDoesNotClose() {
        SessionRejectPolicy.Run r = SessionRejectPolicy.next(null, 0);
        assertFalse(SessionRejectPolicy.closes(r));
        for (int i = 1; i < 20; i++) r = SessionRejectPolicy.next(r, i * MIN); // uno por minuto durante 20 min
        assertEquals(20, r.count);
        assertFalse(SessionRejectPolicy.closes(r));
    }

    @Test
    public void rejectsLastingAnHourClose() {
        SessionRejectPolicy.Run r = null;
        for (int i = 0; i <= 4; i++) r = SessionRejectPolicy.next(r, i * 15 * MIN); // cada 15 min: 0..60
        assertTrue(SessionRejectPolicy.closes(r));
    }

    @Test
    public void dozeSpacedRejectsStillClose() {
        // Con el móvil dormido, un intento cada 2 h: a la tercera se pide volver a entrar.
        SessionRejectPolicy.Run r = SessionRejectPolicy.next(null, 0);
        r = SessionRejectPolicy.next(r, 120 * MIN);
        assertFalse(SessionRejectPolicy.closes(r));
        r = SessionRejectPolicy.next(r, 240 * MIN);
        assertTrue(SessionRejectPolicy.closes(r));
    }

    @Test
    public void aLongQuietGapOrClockBackStartsOver() {
        SessionRejectPolicy.Run r = SessionRejectPolicy.next(null, 0);
        r = SessionRejectPolicy.next(r, 30 * MIN);
        r = SessionRejectPolicy.next(r, 30 * MIN + SessionRejectPolicy.GAP_RESET_MS + 1);
        assertEquals(1, r.count);
        r = SessionRejectPolicy.next(r, 0);
        assertEquals(1, r.count);
        assertFalse(SessionRejectPolicy.closes(null));
    }
}
