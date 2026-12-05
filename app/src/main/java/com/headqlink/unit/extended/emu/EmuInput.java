package com.headqlink.unit.extended.emu;

import android.content.Context;
import android.hardware.input.InputManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.util.concurrent.CopyOnWriteArrayList;

/** Entrada compartida de mando Bluetooth (hasta 2 jugadores) y botones táctiles para los emuladores. */
public final class EmuInput {
    private static final String TAG = "QonectaEmu";

    private EmuInput() {
    }

    public interface PadsListener {
        void onPadsChanged(String notice);
    }

    public static volatile RetroPad pad;
    public static volatile RetroPad pad2;
    public static volatile EmuConsole console = EmuConsole.NES;
    public static final PadSlots slots = new PadSlots();
    private static volatile boolean loggedKey;
    private static volatile boolean loggedAxis;
    private static volatile boolean loggedThird;
    private static volatile boolean remoteActive0;
    private static volatile boolean remoteActive1;
    private static volatile String remoteLabel0 = "";
    private static volatile String remoteLabel1 = "";

    private static final CopyOnWriteArrayList<PadsListener> listeners = new CopyOnWriteArrayList<>();
    private static InputManager inputManager;

    public static boolean isGamepad(InputDevice d) {
        if (d == null) return false;
        int s = d.getSources();
        return (s & (InputDevice.SOURCE_GAMEPAD | InputDevice.SOURCE_JOYSTICK)) != 0;
    }

    public static void newGame(RetroPad p, RetroPad p2, EmuConsole c) {
        console = c;
        slots.clear();
        pad2 = p2;
        pad = p;
        loggedKey = false;
        loggedAxis = false;
        loggedThird = false;
        notifyPads(null);
    }

    public static void endGame() {
        if (pad == null) return;
        pad = null;
        pad2 = null;
        slots.clear();
        unwatch();
        notifyPads(null);
    }

    /** Recibe el estado del mando Companion (físico conectado al móvil o mando táctil). */
    public static void applyRemotePad(int player, int mask, boolean active, String deviceName) {
        int slot = player == 1 ? 1 : 0;
        String clean = safeName(deviceName);
        if ("?".equals(clean)) clean = "";
        boolean stateChanged;
        if (slot == 0) {
            stateChanged = remoteActive0 != active || (active && !clean.isEmpty() && !clean.equals(remoteLabel0));
            remoteActive0 = active;
            if (active && !clean.isEmpty()) remoteLabel0 = clean;
            if (!active) remoteLabel0 = "";
            RetroPad p = pad;
            if (p != null) p.setRemoteMask(active ? mask : 0);
        } else {
            stateChanged = remoteActive1 != active || (active && !clean.isEmpty() && !clean.equals(remoteLabel1));
            remoteActive1 = active;
            if (active && !clean.isEmpty()) remoteLabel1 = clean;
            if (!active) remoteLabel1 = "";
            RetroPad p2 = pad2;
            if (p2 != null) p2.setRemoteMask(active ? mask : 0);
        }
        if (stateChanged) {
            if (active) {
                String label = clean.isEmpty() ? "Companion" : clean;
                notifyPads(slot == 1
                        ? "🎮 Jugador 2 via Companion (" + label + ")"
                        : "🎮 Mando Companion (" + label + ")");
            } else {
                notifyPads(null);
            }
        }
    }

    public static void clearRemotePads() {
        boolean hadRemote = remoteActive0 || remoteActive1;
        remoteActive0 = false;
        remoteActive1 = false;
        remoteLabel0 = "";
        remoteLabel1 = "";
        RetroPad p1 = pad;
        RetroPad p2 = pad2;
        if (p1 != null) p1.releaseAll();
        if (p2 != null) p2.releaseAll();
        if (hadRemote) notifyPads(null);
    }

    public static boolean hasRemotePad() {
        return remoteActive0 || remoteActive1;
    }

    public static int remoteCount() {
        return (remoteActive0 ? 1 : 0) + (remoteActive1 ? 1 : 0);
    }

    public static String remotePadLabel() {
        if (remoteActive0 && remoteActive1) return "Companion M1·M2";
        String lbl = remoteActive0 ? remoteLabel0 : remoteLabel1;
        if (lbl != null && !lbl.isEmpty()) return lbl;
        return "Companion";
    }

    public static boolean key(KeyEvent e) {
        if (pad == null || e == null) return false;
        InputDevice d = e.getDevice();
        boolean gamepad = isGamepad(d);
        // Nunca secuestrar KEYCODE_BACK del sistema/coche; solo si viene de un mando Bluetooth.
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK && !gamepad) return false;
        return key(
                e.getKeyCode(),
                e.getAction(),
                deviceKey(d, e.getDeviceId()),
                e.getDeviceId(),
                gamepad,
                d != null ? d.getName() : null
        );
    }

    public static boolean key(int keyCode, int action, String devKey, int devId, boolean gamepad, String name) {
        if (pad == null) return false;
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) return false;
        RetroPad.Btn b = console.map(keyCode);
        if (b == null) return false;
        if (!loggedKey && action == KeyEvent.ACTION_DOWN) {
            loggedKey = true;
            Log.i(TAG, "Mando: primer botón " + KeyEvent.keyCodeToString(keyCode) + " -> " + b + " (" + console.title + ")");
        }
        RetroPad p = padFor(devKey, devId, gamepad, action == KeyEvent.ACTION_DOWN, name);
        if (p == null) return true;
        if (action == KeyEvent.ACTION_DOWN) p.press(b);
        else p.release(b);
        return true;
    }

    public static boolean motion(MotionEvent e) {
        if (pad == null || e == null) return false;
        if ((e.getSource() & (InputDevice.SOURCE_JOYSTICK | InputDevice.SOURCE_DPAD)) == 0) return false;
        float x = e.getAxisValue(MotionEvent.AXIS_HAT_X);
        float y = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
        if (Math.abs(x) < 0.5f && Math.abs(y) < 0.5f) {
            x = e.getAxisValue(MotionEvent.AXIS_X);
            y = e.getAxisValue(MotionEvent.AXIS_Y);
        }
        InputDevice d = e.getDevice();
        return axes(x, y, deviceKey(d, e.getDeviceId()), e.getDeviceId(), isGamepad(d), d != null ? d.getName() : null);
    }

    public static boolean axes(float x, float y, String devKey, int devId, boolean gamepad, String name) {
        if (pad == null) return false;
        boolean moved = Math.abs(x) > 0.5f || Math.abs(y) > 0.5f;
        if (!loggedAxis && moved) {
            loggedAxis = true;
            Log.i(TAG, "Mando: cruceta o stick por ejes (" + safeName(name) + ")");
        }
        RetroPad p = padFor(devKey, devId, gamepad, moved, name);
        if (p != null) p.axes(x, y);
        return true;
    }

    public static void press(RetroPad.Btn b) {
        RetroPad p = pad;
        if (p != null) p.press(b);
    }

    public static void release(RetroPad.Btn b) {
        RetroPad p = pad;
        if (p != null) p.release(b);
    }

    private static RetroPad padFor(String devKey, int devId, boolean gamepad, boolean claim, String name) {
        RetroPad p1 = pad;
        RetroPad p2 = pad2;
        if (p2 == null || !gamepad || devKey == null) return p1;
        int before = slots.seatOf(devKey);
        boolean wasOn = before != PadSlots.NONE && slots.connected(before);
        int s = claim ? slots.claim(devKey, devId) : before;
        if (s == PadSlots.NONE) {
            if (claim && !loggedThird) {
                loggedThird = true;
                Log.i(TAG, "Un tercer mando (" + safeName(name) + ") se ignora");
            }
            return null;
        }
        if (claim && !wasOn) {
            boolean back = before == s;
            Log.i(TAG, "Mando " + (s + 1) + (back ? " de vuelta" : " asignado") + " (" + safeName(name) + ")");
            if (back) {
                notifyPads("🎮 Mando " + (s + 1) + " reconectado");
            } else if (s == 1) {
                notifyPads("🎮 Jugador 2 listo");
            } else {
                notifyPads(null);
            }
        }
        return s == 0 ? p1 : p2;
    }

    public static String deviceKey(InputDevice d, int id) {
        String k = d != null ? d.getDescriptor() : null;
        return k != null && !k.isEmpty() ? k : "id:" + id;
    }

    public static String safeName(String name) {
        if (name == null || name.trim().isEmpty()) return "?";
        String s = name.replaceAll("(?i)\\b(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}\\b", "").trim();
        if (s.length() > 40) s = s.substring(0, 40);
        return s.isEmpty() ? "?" : s;
    }

    private static final InputManager.InputDeviceListener devices = new InputManager.InputDeviceListener() {
        @Override
        public void onInputDeviceAdded(int deviceId) {
            notifyPads(null);
        }

        @Override
        public void onInputDeviceRemoved(int deviceId) {
            int s = slots.removed(deviceId);
            if (s != PadSlots.NONE) {
                RetroPad p = s == 0 ? pad : pad2;
                if (p != null) p.releaseAll();
                Log.i(TAG, "Mando " + (s + 1) + " desconectado");
                notifyPads("🎮 Mando " + (s + 1) + " desconectado");
            } else {
                notifyPads(null);
            }
        }

        @Override
        public void onInputDeviceChanged(int deviceId) {
        }
    };

    public static void watch(Context c) {
        if (c == null || inputManager != null) return;
        inputManager = (InputManager) c.getApplicationContext().getSystemService(Context.INPUT_SERVICE);
        if (inputManager != null) {
            inputManager.registerInputDeviceListener(devices, new Handler(Looper.getMainLooper()));
        }
    }

    private static void unwatch() {
        InputManager im = inputManager;
        inputManager = null;
        if (im != null) im.unregisterInputDeviceListener(devices);
    }

    public static void addPadsListener(PadsListener l) {
        listeners.addIfAbsent(l);
    }

    public static void removePadsListener(PadsListener l) {
        listeners.remove(l);
    }

    private static void notifyPads(String notice) {
        for (PadsListener l : listeners) l.onPadsChanged(notice);
    }

    public static boolean hasGamepadConnected(Context c) {
        if (c == null) return false;
        InputManager im = (InputManager) c.getSystemService(Context.INPUT_SERVICE);
        if (im == null) return false;
        for (int id : im.getInputDeviceIds()) {
            if (isGamepad(im.getInputDevice(id))) return true;
        }
        return false;
    }
}
