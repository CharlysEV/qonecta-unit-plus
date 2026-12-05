package com.headqlink.unit.extended.emu;

import android.content.Context;
import android.util.Log;

import java.io.InputStream;

/** Emulador NES con el núcleo nativo de Nestopia (libhqlnes.so). */
public final class NestopiaEngine extends NativeCore {
    private static final int W = 256;
    private static final int H = 224;
    private static final boolean LIB;
    private static boolean initDone;

    static {
        boolean ok;
        try {
            System.loadLibrary("hqlnes");
            ok = true;
        } catch (Throwable t) {
            Log.w(TAG, "NES: la librería de Nestopia no carga", t);
            ok = false;
        }
        LIB = ok;
    }

    private static native boolean nInit(byte[] db);

    private static native String nLoad(byte[] rom, byte[] sav, int rate);

    private static native int nFrame(int[] argb, short[] audio, int buttons);

    private static native void nReset();

    private static native byte[] nUnload();

    private static native byte[] nSaveState();

    private static native boolean nLoadState(byte[] state);

    private static native String nInfo();

    private final Context ctx;

    public NestopiaEngine(Context ctx) {
        super("NES (Nestopia)", 1, 13107 / 16384f);
        this.ctx = ctx.getApplicationContext();
    }

    public static boolean available() {
        return LIB;
    }

    @Override
    String nativeLoad(byte[] rom, byte[] sav) {
        if (!LIB) return "Librería nativa hqlnes no disponible";
        if (!initDone) {
            boolean db = nInit(asset("nes/NstDatabase.xml"));
            initDone = true;
            Log.i(TAG, "NES: Nestopia inicializado" + (db ? " con NstDatabase.xml" : " sin base de datos"));
        }
        return nLoad(rom, sav, RATE);
    }

    @Override
    int nativeFrame(int[] argb, short[] samples, int padBits) {
        return nFrame(argb, samples, padBits);
    }

    @Override
    int nativeSize() {
        return (W << 16) | H;
    }

    @Override
    void nativeReset() {
        nReset();
    }

    @Override
    byte[] nativeUnload() {
        return LIB && initDone ? nUnload() : null;
    }

    @Override
    int padBits(int bits) {
        return RetroPad.nesBits(bits);
    }

    @Override
    int consoleFps() {
        return 60;
    }

    @Override
    public String romInfo() {
        return LIB && initDone ? nInfo() : "";
    }

    private byte[] asset(String name) {
        try (InputStream in = ctx.getAssets().open(name)) {
            return readAll(in);
        } catch (Exception e) {
            Log.w(TAG, "NES: falta asset " + name, e);
            return null;
        }
    }

    @Override
    byte[] nativeSaveState() {
        return LIB && initDone ? nSaveState() : null;
    }

    @Override
    boolean nativeLoadState(byte[] state) {
        return LIB && initDone && nLoadState(state);
    }
}
