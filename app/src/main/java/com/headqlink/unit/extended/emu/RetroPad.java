package com.headqlink.unit.extended.emu;

/**
 * Mando de un jugador (el 1 o el 2) de cualquier consola: cruceta, botones de Mega Drive (A, B, C, X, Y, Z, Start,
 * Select/Mode) y L/R de Super Nintendo. El orden de bits coincide con ClownMDEmu.
 */
public final class RetroPad {
    public enum Btn {UP, DOWN, LEFT, RIGHT, A, B, C, X, Y, Z, START, SELECT, L, R, L2, R2}

    private int bits;
    private int sticky;
    private int hatX, hatY;
    private volatile Runnable onSelectStart;

    public static int mask(Btn b) {
        return 1 << b.ordinal();
    }

    public void setOnSelectStart(Runnable r) {
        onSelectStart = r;
    }

    public synchronized void press(Btn b) {
        int before = bits;
        bits |= mask(b);
        sticky |= mask(b);
        Runnable r = onSelectStart;
        if (r != null && selectStart(before, bits)) r.run();
    }

    /** True cuando Select y Start acaban de quedar pulsados simultáneamente. */
    public static boolean selectStart(int before, int now) {
        int both = mask(Btn.SELECT) | mask(Btn.START);
        return (now & both) == both && (before & both) != both;
    }

    public synchronized void release(Btn b) {
        bits &= ~mask(b);
    }

    /** Aplica una máscara completa procedente de Companion, conservando pulsaciones breves en sticky. */
    public synchronized void setRemoteMask(int mask) {
        int before = bits;
        bits = mask;
        sticky |= (mask & ~before);
        Runnable r = onSelectStart;
        if (r != null && selectStart(before, bits)) r.run();
    }

    public synchronized void releaseAll() {
        bits = 0;
        sticky = 0;
        hatX = 0;
        hatY = 0;
    }

    /** Pulsación activa más toques cortos desde el último fotograma. */
    public synchronized int read() {
        int r = bits | sticky;
        sticky = 0;
        return r;
    }

    public synchronized int bits() {
        return bits;
    }

    /** Ejes de cruceta o stick (-1..1) a direcciones digitales. */
    public synchronized void axes(float x, float y) {
        int nx = x < -0.5f ? -1 : x > 0.5f ? 1 : 0;
        int ny = y < -0.5f ? -1 : y > 0.5f ? 1 : 0;
        if (nx != hatX) {
            release(Btn.LEFT);
            release(Btn.RIGHT);
            if (nx < 0) press(Btn.LEFT);
            if (nx > 0) press(Btn.RIGHT);
            hatX = nx;
        }
        if (ny != hatY) {
            release(Btn.UP);
            release(Btn.DOWN);
            if (ny < 0) press(Btn.UP);
            if (ny > 0) press(Btn.DOWN);
            hatY = ny;
        }
    }

    /** Convierte bits de RetroPad a máscara de NES (A, B, Select, Start, arriba, abajo, izquierda, derecha). */
    public static int nesBits(int bits) {
        int out = 0;
        if ((bits & mask(Btn.A)) != 0) out |= 0x01;
        if ((bits & mask(Btn.B)) != 0) out |= 0x02;
        if ((bits & mask(Btn.SELECT)) != 0) out |= 0x04;
        if ((bits & mask(Btn.START)) != 0) out |= 0x08;
        if ((bits & mask(Btn.UP)) != 0) out |= 0x10;
        if ((bits & mask(Btn.DOWN)) != 0) out |= 0x20;
        if ((bits & mask(Btn.LEFT)) != 0) out |= 0x40;
        if ((bits & mask(Btn.RIGHT)) != 0) out |= 0x80;
        return out;
    }
}
