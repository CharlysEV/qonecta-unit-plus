package com.headqlink.unit.companion.cloud;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Pruebas unitarias de metadatos (/carpicture/key) y descarga binaria (/carpicture/package). */
public class CarPictureTest {

    private static LeapApi newTestApi(LeapApi.Transport transport) {
        LeapApi.Session s = new LeapApi.Session();
        s.userId = "u-test";
        s.token = "tok-1";
        s.refreshToken = "rtok-1";
        s.deviceId = "dev-test-123";
        LeapApi api = new LeapApi(transport, null, () -> 1_700_000_000_000L, new Random(7L), s.deviceId);
        api.restoreForTest(
                s,
                "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8),
                new LeapTls.Identity(null, null)
        );
        return api;
    }

    @Test
    public void carPicturePackagePath_isAllowlistedForReadOnlyTransport() {
        assertTrue(LeapApi.allowed(LeapApi.PATH_CAR_PICTURE));
        assertTrue(LeapApi.allowed(LeapApi.PATH_CAR_PICTURE_PACKAGE));
        assertTrue(LeapApi.ALLOWED_PATHS.contains(LeapApi.PATH_CAR_PICTURE_PACKAGE));
    }

    @Test
    public void carPictureInfo_parsesKeyAndShareBindUrl() throws Exception {
        List<String> paths = new ArrayList<>();
        List<String> bodies = new ArrayList<>();
        LeapApi api = newTestApi((id, path, headers, body) -> {
            paths.add(path);
            bodies.add(body);
            assertEquals("u-test", headers.get("userId"));
            assertEquals("tok-1", headers.get("token"));
            assertTrue(headers.containsKey("sign"));
            return new LeapApi.Response(
                    200,
                    "{\"code\":0,\"data\":{\"key\":\"carpic-key-b05\",\"shareBindUrl\":\"https://cdn.leapmotor.test/b05.png\"}}"
            );
        });

        LeapApi.CarPictureInfo info = api.carPictureInfo("LPE1234567890TEST");
        assertEquals(LeapApi.PATH_CAR_PICTURE, paths.get(0));
        assertTrue(bodies.get(0).contains("deviceID=dev-test-123"));
        assertTrue(bodies.get(0).contains("vin=LPE1234567890TEST"));
        assertEquals("carpic-key-b05", info.key);
        assertEquals("https://cdn.leapmotor.test/b05.png", info.shareBindUrl);
        assertEquals("https://cdn.leapmotor.test/b05.png", api.carPictureUrl("LPE1234567890TEST"));
    }

    @Test
    public void carPicturePackage_downloadsBinaryZip_andRefreshesTokenOnExpiry() throws Exception {
        byte[] fakeZip = new byte[]{'P', 'K', 0x03, 0x04, 0x14, 0x00, 0x01, 0x02};
        AtomicInteger pkgCalls = new AtomicInteger(0);
        AtomicInteger refreshCalls = new AtomicInteger(0);

        LeapApi.Transport transport = new LeapApi.Transport() {
            @Override
            public LeapApi.Response post(LeapTls.Identity id, String path, Map<String, String> headers, String body) {
                if (LeapApi.PATH_REFRESH.equals(path)) {
                    refreshCalls.incrementAndGet();
                    return new LeapApi.Response(200, "{\"code\":0,\"data\":{\"token\":\"tok-2\",\"refreshToken\":\"rtok-2\"}}");
                }
                return new LeapApi.Response(404, "{}");
            }

            @Override
            public LeapApi.BinaryResponse postBinary(LeapTls.Identity id, String path, Map<String, String> headers, String body) {
                assertEquals(LeapApi.PATH_CAR_PICTURE_PACKAGE, path);
                assertEquals("key=pic%2Fkey%201", body);
                int call = pkgCalls.incrementAndGet();
                if (call == 1) {
                    assertEquals("tok-1", headers.get("token"));
                    return new LeapApi.BinaryResponse(
                            200,
                            "{\"code\":401,\"message\":\"Invalid token\"}".getBytes(StandardCharsets.UTF_8)
                    );
                }
                assertEquals("tok-2", headers.get("token"));
                return new LeapApi.BinaryResponse(200, fakeZip);
            }
        };

        LeapApi api = newTestApi(transport);
        byte[] downloaded = api.carPicturePackage("pic/key 1");
        assertArrayEquals(fakeZip, downloaded);
        assertEquals(2, pkgCalls.get());
        assertEquals(1, refreshCalls.get());
    }

    @Test
    public void carPicturePackage_rejectsNonZipPayloadAndEmptyKey() throws Exception {
        LeapApi.Transport badTransport = new LeapApi.Transport() {
            @Override
            public LeapApi.Response post(LeapTls.Identity id, String path, Map<String, String> headers, String body) {
                return new LeapApi.Response(200, "{}");
            }

            @Override
            public LeapApi.BinaryResponse postBinary(LeapTls.Identity id, String path, Map<String, String> headers, String body) {
                return new LeapApi.BinaryResponse(200, "not a zip".getBytes(StandardCharsets.UTF_8));
            }
        };

        LeapApi api = newTestApi(badTransport);
        try {
            api.carPicturePackage("   ");
            fail("Expected empty key rejection");
        } catch (IOException ignored) {
        }

        try {
            api.carPicturePackage("valid-key");
            fail("Expected ApiException on non-ZIP response");
        } catch (LeapApi.ApiException e) {
            assertFalse(e.getMessage().isEmpty());
        }
    }
}
