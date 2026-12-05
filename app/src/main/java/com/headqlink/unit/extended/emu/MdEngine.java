package com.headqlink.unit.extended.emu;

import android.content.Context;
import android.util.Log;

/** Emulador de Mega Drive con el núcleo nativo ClownMDEmu (libhqlmd.so). */
public final class MdEngine extends NativeCore {
    private static final boolean LIB;

    static {
        boolean ok;
        try {
            System.loadLibrary("hqlmd");
            ok = true;
        } catch (Throwable t) {
            Log.w(TAG, "Mega Drive: la librería de ClownMDEmu no carga", t);
            ok = false;
        }
        LIB = ok;
    }

    private static native String nLoad(byte[] rom, byte[] sav);

    private static native int nFrame(int[] argb, short[] audio, int buttons);

    private static native int nSize();

    private static native boolean nPal();

    private static native void nReset();

    private static native byte[] nUnload();

    private static native byte[] nSaveState();

    private static native boolean nLoadState(byte[] state);

    private boolean pal;

    public MdEngine(Context ctx) {
        super("Mega Drive", 2, 1f);
    }

    public static boolean available() {
        return LIB;
    }

    @Override
    String nativeLoad(byte[] rom, byte[] sav) {
        if (!LIB) return "Librería nativa hqlmd no disponible";
        String err = nLoad(rom, sav);
        if (err == null) pal = nPal();
        return err;
    }

    @Override
    int nativeFrame(int[] argb, short[] samples, int padBits) {
        return nFrame(argb, samples, padBits);
    }

    @Override
    int nativeSize() {
        return nSize();
    }

    @Override
    void nativeReset() {
        nReset();
    }

    @Override
    byte[] nativeUnload() {
        return LIB ? nUnload() : null;
    }

    @Override
    int padBits(int bits) {
        return bits;
    }

    @Override
    int consoleFps() {
        return pal ? 50 : 60;
    }

    @Override
    public String romInfo() {
        return "ClownMDEmu · " + (pal ? "PAL" : "NTSC");
    }

    @Override
    byte[] nativeSaveState() {
        return LIB ? nSaveState() : null;
    }

    @Override
    boolean nativeLoadState(byte[] state) {
        return LIB && nLoadState(state);
    }
}
