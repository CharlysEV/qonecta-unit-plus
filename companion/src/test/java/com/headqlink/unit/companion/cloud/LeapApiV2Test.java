package com.headqlink.unit.companion.cloud;

import org.json.JSONObject;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** El protocolo nuevo de la nube (el de la app oficial V1.16.4-1): cuándo se prueba, qué cabeceras lleva y adónde va. */
public class LeapApiV2Test {
    private static final byte[] KEY = "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8);

    /** Transporte de mentira: apunta lo que se pide y contesta lo que se le diga. */
    private static final class Fake implements LeapApi.Transport {
        final List<String> calls = new ArrayList<>();
        final List<Map<String, String>> headers = new ArrayList<>();
        final List<String> bodies = new ArrayList<>();
        String answer = "{\"code\":0,\"data\":{}}";

        @Override
        public LeapApi.Response post(LeapTls.Identity id, String path, Map<String, String> h, String body) {
            calls.add("POST centro " + path);
            headers.add(h);
            bodies.add(body);
            return new LeapApi.Response(200, answer);
        }

        @Override
        public LeapApi.Response send(LeapTls.Identity id, String method, String origin, String pathAndQuery,
                                     Map<String, String> h, String body) {
            calls.add(method + " " + origin + pathAndQuery);
            headers.add(h);
            bodies.add(body);
            return new LeapApi.Response(200, answer);
        }
    }

    private static LeapApi api(LeapApi.Transport t, int proto) {
        LeapApi.Session s = new LeapApi.Session();
        s.proto = proto;
        s.userId = "42";
        s.accountId = "42";
        s.token = "tok-1";
        s.refreshToken = "rtok-1";
        s.deviceId = "dev-1";
        LeapApi a = new LeapApi(t, null, () -> 1_700_000_000_000L, new Random(7L), s.deviceId);
        a.restoreForTest(s, KEY, new LeapTls.Identity(null, null));
        return a;
    }

    @Test
    public void theNewLoginIsTriedOnlyWhenTheCloudDidNotLookAtThePassword() {
        assertTrue(LeapApi.triesNewLogin(new LeapApi.ApiException(200, -1, "Error occurred")));
        assertFalse(LeapApi.triesNewLogin(new LeapApi.ApiException(200, LeapApi.BAD_CREDENTIALS_CODE, "Incorrect account or password")));
        assertFalse(LeapApi.triesNewLogin(new LeapApi.ApiException(502, -1, "login: la respuesta no es JSON")));
        assertFalse(LeapApi.triesNewLogin(null));
    }

    @Test
    public void aNewSessionIsSavedAndReadBackAsNew() throws Exception {
        LeapApi.Session s = new LeapApi.Session();
        s.proto = 2;
        s.userId = "42";
        s.token = "t";
        s.base64Cert = "c";
        s.r2 = "AAAA";
        s.r3 = "BBBB";
        assertTrue(s.usable());
        LeapApi.Session back = LeapApi.Session.fromJson(new JSONObject(s.toJson().toString()));
        assertTrue(back.v2());
        assertEquals("AAAA", back.r2);
        assertEquals("BBBB", back.r3);
        assertTrue(back.usable());
        back.r3 = "";
        assertFalse(back.usable());
    }

    @Test
    public void anOldSavedSessionStaysOld() throws Exception {
        LeapApi.Session s = new LeapApi.Session();
        s.userId = "42";
        s.token = "t";
        s.base64Cert = "c";
        s.signIkm = "ikm";
        JSONObject o = s.toJson();
        assertFalse(o.has("proto"));
        LeapApi.Session back = LeapApi.Session.fromJson(o);
        assertFalse(back.v2());
        assertTrue(back.usable());
    }

    @Test
    public void aNewSessionSignsWithTheOfficialAppsHeaders() {
        LeapApi a = api(new Fake(), 2);
        Map<String, String> p = new LinkedHashMap<>();
        p.put("carvin", "VIN123");
        Map<String, String> h = a.signedHeaders(null, p);
        assertEquals("V1.16.4-1", h.get("version"));
        assertEquals("android", h.get("deviceType"));
        assertEquals("en-US", h.get("acceptLanguage"));
        assertEquals("2.0", h.get("x-api-signature-version"));
        assertEquals("EU", h.get("x-region"));
        assertEquals("VIN123", h.get("carvin"));
        assertEquals("B10", h.get("cartype"));
        assertEquals("dev-1", h.get("deviceId"));
        // La firma: HMAC-SHA256 de los valores ordenados por nombre de las ocho cabeceras y los campos del cuerpo.
        Map<String, String> f = new LinkedHashMap<>();
        for (String k : new String[]{"source", "channel", "acceptLanguage", "version", "deviceType", "nonce", "timestamp", "deviceId"}) {
            f.put(k, h.get(k));
        }
        f.put("carvin", "VIN123");
        assertEquals(LeapCrypto.sign(KEY, f), h.get("sign"));
    }

    @Test
    public void anOldSessionKeepsItsHeaders() {
        Map<String, String> h = api(new Fake(), 1).signedHeaders("VIN123", null);
        assertEquals(LeapCrypto.APP_VERSION, h.get("version"));
        assertEquals(LeapCrypto.DEVICE_TYPE, h.get("deviceType"));
        assertNull(h.get("x-api-signature-version"));
        assertNull(h.get("cartype"));
    }

    @Test
    public void aNewSessionListsTheCarsOnTheGlobalServer() throws Exception {
        Fake t = new Fake();
        t.answer = "{\"result\":\"0\",\"data\":{\"bindcars\":[],\"sharedcars\":[{\"vin\":\"VIN123\",\"carType\":\"C10\",\"nickName\":\"Coche\"}]}}";
        List<LeapApi.Vehicle> cars = api(t, 2).vehicles();
        assertEquals(1, cars.size());
        assertEquals("C10", cars.get(0).carType);
        assertTrue(cars.get(0).shared);
        assertEquals("GET " + LeapApi.V2_GLOBAL_ORIGIN + LeapApi.V2_PATH_VEHICLES, t.calls.get(0));
        assertEquals("tok-1", t.headers.get(0).get("token"));
        assertEquals("42", t.headers.get(0).get("userId"));
    }

    @Test
    public void aNewSessionReadsTheStatusAtTheUsualAddressWithTheCarsModel() throws Exception {
        Fake t = new Fake();
        api(t, 2).status("VIN123", "c10");
        assertEquals("POST centro " + LeapApi.PATH_STATUS + "c10", t.calls.get(0));
        assertEquals("vin=VIN123", t.bodies.get(0));
        assertEquals("C10", t.headers.get(0).get("cartype"));
        assertEquals("VIN123", t.headers.get(0).get("carvin"));
        assertEquals("application/x-www-form-urlencoded", t.headers.get(0).get("Content-Type"));
    }

    @Test
    public void aB03xWhoseC10StatusPathDoesNotExistTriesItsOwnAndRemembersIt() throws Exception {
        LeapApi.Transport t = new LeapApi.Transport() {
            final List<String> seen = new ArrayList<>();
            @Override
            public LeapApi.Response post(LeapTls.Identity id, String path, Map<String, String> h, String body) {
                seen.add(path);
                // La pasarela de Leapmotor, ante una ruta que no es la del modelo: sin «code», HTTP 404.
                if (path.endsWith("/c10")) return new LeapApi.Response(404, "{\"status\":404,\"message\":\"No message available\"}");
                return new LeapApi.Response(200, "{\"code\":0,\"data\":{\"soc\":80}}");
            }
            @Override
            public LeapApi.Response send(LeapTls.Identity id, String m, String o, String p, Map<String, String> h, String b) {
                throw new AssertionError("no se espera");
            }
        };
        LeapApi a = api(t, 2);
        assertEquals(80, a.status("VIN9", "B03X").optInt("soc"));
        assertEquals(80, a.status("VIN9", "B03X").optInt("soc"));
        assertEquals("b03x", LeapApi.statusPathAlternativeForTest("B03X", "c10"));
        assertEquals("c10", LeapApi.statusPathAlternativeForTest("b03x", "b03x"));
        assertNull(LeapApi.statusPathAlternativeForTest("C10", "c10"));
    }

    @Test
    public void aLeapmotorErrorWithItsOwnCodeIsNotRetriedElsewhere() throws Exception {
        List<String> seen = new ArrayList<>();
        LeapApi.Transport t = new LeapApi.Transport() {
            @Override
            public LeapApi.Response post(LeapTls.Identity id, String path, Map<String, String> h, String body) {
                seen.add(path);
                return new LeapApi.Response(200, "{\"code\":1234,\"message\":\"no\"}");
            }
            @Override
            public LeapApi.Response send(LeapTls.Identity id, String m, String o, String p, Map<String, String> h, String b) {
                throw new AssertionError("no se espera");
            }
        };
        try {
            api(t, 2).status("VIN8", "B05");
            fail();
        } catch (LeapApi.ApiException e) {
            assertEquals(1234, e.apiCode);
        }
        assertEquals(1, seen.size());
    }

    @Test
    public void anOldSessionListsTheCarsWhereItAlwaysDid() throws Exception {
        Fake t = new Fake();
        api(t, 1).vehicles();
        assertEquals("POST centro " + LeapApi.PATH_VEHICLES, t.calls.get(0));
    }

    @Test
    public void theRealTransportOnlyTalksToTheGlobalServersOwnPaths() throws Exception {
        LeapHttps h = new LeapHttps(null);
        for (String[] c : new String[][]{
                {"https://evil.example", LeapApi.V2_PATH_LOGIN},
                {LeapApi.BASE_URL, LeapApi.V2_PATH_LOGIN},
                {LeapApi.V2_GLOBAL_ORIGIN, "/otra/ruta"}}) {
            try {
                h.send(null, "POST", c[0], c[1], new LinkedHashMap<>(), "");
                fail("debía rechazar " + c[0] + c[1]);
            } catch (IOException e) {
                assertTrue(e.getMessage().contains("ruta no permitida"));
            }
        }
    }
}
