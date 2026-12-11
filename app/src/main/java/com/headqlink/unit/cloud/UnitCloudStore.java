package com.headqlink.unit.cloud;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Almacén privado en Android del cliente mTLS y sesión de lectura Leapmotor Cloud en Qonecta Unit+.
 * Nunca guarda la contraseña del usuario; sella tokens y clave privada con Android KeyStore (AES-256-GCM).
 * Si el KeyStore no funciona, no guarda nada (la sesión dura lo que dure la app abierta): nunca en claro.
 * Lo que versiones anteriores guardaron en claro ("P1:") se lee una vez, se vuelve a guardar cifrado o se borra.
 */
final class UnitCloudStore {
    private static final String PREFS = "qu_unit_direct_cloud";
    private static final String KEY_CLIENT_ID = "client_id";
    private static final String KEY_CERT_SUBJECT = "cert_subject";
    private static final String KEY_SAVED = "saved_session";
    private static final String KEY_EXTRA_PINS = "extra_pins";
    private static final String KEYSTORE_ALIAS = "qu_unit_direct_cloud_aes";

    static final class SavedVehicle {
        final String vin;
        final String carType;
        final String nickName;
        final boolean shared;

        SavedVehicle(String vin, String carType, String nickName, boolean shared) {
            this.vin = vin == null ? "" : vin;
            this.carType = carType == null ? "" : carType;
            this.nickName = nickName == null ? "" : nickName;
            this.shared = shared;
        }
    }

    static final class SavedState {
        String email = "";
        String vin = "";
        String carType = "";
        String nickName = "";
        String deviceId = "";
        LeapApi.Session session;
        List<SavedVehicle> vehicles = new ArrayList<>();

        boolean hasSession() {
            return session != null && session.usable();
        }
    }

    private final SharedPreferences prefs;

    UnitCloudStore(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    synchronized boolean hasClientIdentity() {
        String raw = prefs.getString(KEY_CLIENT_ID, "");
        return raw != null && !raw.isEmpty();
    }

    synchronized String certLabel() {
        return prefs.getString(KEY_CERT_SUBJECT, "");
    }

    synchronized void saveClientIdentity(LeapTls.Identity id) throws GeneralSecurityException {
        String raw = id.toJson().toString();
        String cn = id.commonName();
        String label = (cn != null && !cn.isEmpty()) ? cn : id.leaf().getSubjectX500Principal().getName();
        prefs.edit()
                .putString(KEY_CLIENT_ID, seal(raw))
                .putString(KEY_CERT_SUBJECT, label)
                .apply();
    }

    synchronized LeapTls.Identity loadClientIdentity() {
        String stored = prefs.getString(KEY_CLIENT_ID, "");
        if (stored == null || stored.isEmpty()) return null;
        try {
            String plain = open(stored);
            if (plain == null || plain.isEmpty()) return null;
            resealLegacy(KEY_CLIENT_ID, stored, plain);
            return LeapTls.Identity.fromJson(new JSONObject(plain));
        } catch (Exception e) {
            L.e("No se pudo abrir la identidad cliente", e);
            return null;
        }
    }

    synchronized void saveState(SavedState st) {
        try {
            JSONObject o = new JSONObject();
            o.put("email", st.email == null ? "" : st.email);
            o.put("vin", st.vin == null ? "" : st.vin);
            o.put("carType", st.carType == null ? "" : st.carType);
            o.put("nickName", st.nickName == null ? "" : st.nickName);
            o.put("deviceId", st.deviceId == null ? "" : st.deviceId);
            if (st.session != null) {
                o.put("session", st.session.toJson());
            }
            JSONArray va = new JSONArray();
            for (SavedVehicle v : st.vehicles) {
                JSONObject vo = new JSONObject();
                vo.put("vin", v.vin);
                vo.put("carType", v.carType);
                vo.put("nickName", v.nickName);
                vo.put("shared", v.shared);
                va.put(vo);
            }
            o.put("vehicles", va);
            prefs.edit().putString(KEY_SAVED, seal(o.toString())).apply();
        } catch (GeneralSecurityException e) {
            // Sin KeyStore no se guarda: mejor volver a entrar que dejar los tokens en claro.
            prefs.edit().remove(KEY_SAVED).apply();
            L.w("KeyStore no disponible: la sesión Leapmotor Cloud no se guarda en disco");
        } catch (Exception e) {
            L.e("Error guardando sesión Leapmotor Cloud", e);
        }
    }

    synchronized SavedState loadState() {
        SavedState st = new SavedState();
        String stored = prefs.getString(KEY_SAVED, "");
        if (stored == null || stored.isEmpty()) return st;
        try {
            String plain = open(stored);
            if (plain == null || plain.isEmpty()) return st;
            resealLegacy(KEY_SAVED, stored, plain);
            JSONObject o = new JSONObject(plain);
            st.email = o.optString("email");
            st.vin = o.optString("vin");
            st.carType = o.optString("carType");
            st.nickName = o.optString("nickName");
            st.deviceId = o.optString("deviceId");
            JSONObject so = o.optJSONObject("session");
            if (so != null) st.session = LeapApi.Session.fromJson(so);
            JSONArray va = o.optJSONArray("vehicles");
            if (va != null) {
                for (int i = 0; i < va.length(); i++) {
                    JSONObject vo = va.optJSONObject(i);
                    if (vo == null) continue;
                    st.vehicles.add(new SavedVehicle(
                            vo.optString("vin"),
                            vo.optString("carType"),
                            vo.optString("nickName"),
                            vo.optBoolean("shared", false)));
                }
            }
        } catch (Exception e) {
            L.e("Error leyendo sesión Leapmotor Cloud", e);
        }
        return st;
    }

    /** Racha de renovaciones rechazadas sin dar aún la sesión por cerrada (SessionRejectPolicy): solo cuentas y horas. */
    private static final String KEY_REJECT_COUNT = "reject_count";
    private static final String KEY_REJECT_FIRST = "reject_first_ms";
    private static final String KEY_REJECT_LAST = "reject_last_ms";

    synchronized SessionRejectPolicy.Run rejectRun() {
        int n = prefs.getInt(KEY_REJECT_COUNT, 0);
        if (n <= 0) return null;
        return new SessionRejectPolicy.Run(n, prefs.getLong(KEY_REJECT_FIRST, 0), prefs.getLong(KEY_REJECT_LAST, 0));
    }

    synchronized void saveRejectRun(SessionRejectPolicy.Run r) {
        prefs.edit().putInt(KEY_REJECT_COUNT, r.count).putLong(KEY_REJECT_FIRST, r.firstMs)
                .putLong(KEY_REJECT_LAST, r.lastMs).apply();
    }

    synchronized void clearRejectRun() {
        if (!prefs.contains(KEY_REJECT_COUNT)) return;
        prefs.edit().remove(KEY_REJECT_COUNT).remove(KEY_REJECT_FIRST).remove(KEY_REJECT_LAST).apply();
    }

    synchronized void clearSessionOnly() {
        prefs.edit().remove(KEY_SAVED).remove(KEY_REJECT_COUNT).remove(KEY_REJECT_FIRST).remove(KEY_REJECT_LAST).apply();
    }

    synchronized void clearAll() {
        prefs.edit().clear().apply();
    }

    synchronized Set<String> extraPins() {
        String s = prefs.getString(KEY_EXTRA_PINS, "");
        if (s == null || s.isEmpty()) return Collections.emptySet();
        Set<String> out = new LinkedHashSet<>();
        for (String p : s.split(",")) {
            String t = p.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    synchronized void addExtraPin(String pin) {
        if (pin == null || pin.trim().isEmpty()) return;
        Set<String> cur = new LinkedHashSet<>(extraPins());
        cur.add(pin.trim());
        prefs.edit().putString(KEY_EXTRA_PINS, String.join(",", cur)).apply();
    }

    static String maskEmail(String email) {
        if (email == null) return "";
        String e = email.trim().toLowerCase(Locale.ROOT);
        int at = e.indexOf('@');
        if (at <= 1) return e;
        String user = e.substring(0, at);
        String domain = e.substring(at + 1);
        return user.substring(0, Math.min(2, user.length())) + "***@" + domain;
    }

    /** Guardado en claro por versiones anteriores: se vuelve a guardar cifrado, o se borra si no se puede. */
    private void resealLegacy(String key, String stored, String plain) {
        if (!stored.startsWith("P1:")) return;
        try {
            prefs.edit().putString(key, seal(plain)).apply();
        } catch (GeneralSecurityException e) {
            prefs.edit().remove(key).apply();
        }
    }

    private String seal(String plain) throws GeneralSecurityException {
        byte[] bytes = plain.getBytes(StandardCharsets.UTF_8);
        try {
            SecretKey key = ensureKey();
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = c.getIV();
            byte[] ct = c.doFinal(bytes);
            byte[] out = new byte[1 + iv.length + ct.length];
            out[0] = (byte) iv.length;
            System.arraycopy(iv, 0, out, 1, iv.length);
            System.arraycopy(ct, 0, out, 1 + iv.length, ct.length);
            return "K1:" + Base64.encodeToString(out, Base64.NO_WRAP);
        } catch (GeneralSecurityException e) {
            throw e;
        } catch (Throwable t) {
            throw new GeneralSecurityException("KeyStore no disponible", t);
        } finally {
            java.util.Arrays.fill(bytes, (byte) 0);
        }
    }

    private String open(String stored) {
        if (stored.startsWith("K1:")) {
            byte[] packed = Base64.decode(stored.substring(3), Base64.NO_WRAP);
            int ivLen = packed[0] & 0xFF;
            byte[] iv = new byte[ivLen];
            byte[] ct = new byte[packed.length - 1 - ivLen];
            System.arraycopy(packed, 1, iv, 0, ivLen);
            System.arraycopy(packed, 1 + ivLen, ct, 0, ct.length);
            try {
                SecretKey key = loadKey();
                if (key == null) return null;
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
                return new String(c.doFinal(ct), StandardCharsets.UTF_8);
            } catch (Throwable t) {
                return null;
            }
        }
        if (stored.startsWith("P1:")) {
            return new String(Base64.decode(stored.substring(3), Base64.NO_WRAP), StandardCharsets.UTF_8);
        }
        return null;
    }

    private static SecretKey loadKey() throws GeneralSecurityException, java.io.IOException {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        return (SecretKey) ks.getKey(KEYSTORE_ALIAS, null);
    }

    private static SecretKey ensureKey() throws GeneralSecurityException, java.io.IOException {
        SecretKey existing = loadKey();
        if (existing != null) return existing;
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return kg.generateKey();
    }
}
