package com.headqlink.unit.extended.emu;

/** Asignación dinámica de hasta 2 mandos Bluetooth por partida. */
public final class PadSlots {
    public static final int PLAYERS = 2;
    public static final int NONE = -1;

    private final String[] keys = new String[PLAYERS];
    private final int[] ids = new int[PLAYERS];
    private final boolean[] gone = new boolean[PLAYERS];

    public synchronized int seatOf(String key) {
        if (key == null) return NONE;
        for (int i = 0; i < PLAYERS; i++) if (key.equals(keys[i])) return i;
        return NONE;
    }

    public synchronized int claim(String key, int id) {
        if (key == null) return NONE;
        int s = seatOf(key);
        if (s == NONE) {
            for (int i = 0; i < PLAYERS && s == NONE; i++) if (keys[i] == null) s = i;
            for (int i = 0; i < PLAYERS && s == NONE; i++) if (gone[i]) s = i;
            if (s == NONE) return NONE;
            keys[s] = key;
        }
        ids[s] = id;
        gone[s] = false;
        return s;
    }

    public synchronized int removed(int id) {
        for (int i = 0; i < PLAYERS; i++) {
            if (keys[i] != null && !gone[i] && ids[i] == id) {
                gone[i] = true;
                return i;
            }
        }
        return NONE;
    }

    public synchronized boolean taken(int seat) {
        return keys[seat] != null;
    }

    public synchronized boolean connected(int seat) {
        return keys[seat] != null && !gone[seat];
    }

    public synchronized int count() {
        int n = 0;
        for (String k : keys) if (k != null) n++;
        return n;
    }

    public synchronized void clear() {
        for (int i = 0; i < PLAYERS; i++) {
            keys[i] = null;
            ids[i] = 0;
            gone[i] = false;
        }
    }
}
