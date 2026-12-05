package com.headqlink.unit.extended.emu;

import android.content.Context;
import android.util.Log;

/** Emulador de Super Nintendo con el núcleo nativo bsnes (libhqlsnes.so). */
public final class SnesEngine extends NativeCore {
    private static final boolean LIB;

    static {
        boolean ok;
        try {
            System.loadLibrary("hqlsnes");
            ok = true;
        } catch (Throwable t) {
            Log.w(TAG, "Super Nintendo: la librería de bsnes no carga", t);
            ok = false;
        }
        LIB = ok;
    }

    private static native String nLoad(String path, String saveDir);

    private static native int nFrame(int[] argb, short[] audio, int buttons);

    private static native int nSize();

    private static native int nFps100();

    private static native void nReset();

    private static native void nUnload();

    private static native byte[] nSaveState();

    private static native boolean nLoadState(byte[] state);

    private int fps = 60;

    public SnesEngine(Context ctx) {
        super("Super Nintendo", 2, 1f);
    }

    public static boolean available() {
        return LIB;
    }

    @Override
    public boolean loadsByPath() {
        return true;
    }

    @Override
    String nativeLoadPath(String path, String saveDir) {
        if (!LIB) return "Librería nativa hqlsnes no disponible";
        String err = nLoad(path, saveDir);
        if (err == null) fps = Math.max(1, Math.round(nFps100() / 100f));
        return err;
    }

    @Override
    String nativeLoad(byte[] rom, byte[] sav) {
        return "bsnes carga la ROM por su ruta";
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
        if (LIB) nUnload();
        return null;
    }

    @Override
    int padBits(int bits) {
        return SnesPad.toLibretro(bits);
    }

    @Override
    int consoleFps() {
        return fps;
    }

    @Override
    public String romInfo() {
        return "bsnes · " + (fps <= 50 ? "PAL" : "NTSC");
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
