package com.headqlink.unit.extended.emu;

import android.content.Context;
import android.util.Log;

/** Emulador de Sega Master System / Game Gear con el núcleo nativo Gearsystem (libhqlsms.so). */
public final class SmsEngine extends NativeCore {
    private static final boolean LIB;

    static {
        boolean ok;
        try {
            System.loadLibrary("hqlsms");
            ok = true;
        } catch (Throwable t) {
            Log.w(TAG, "Master System: la librería de Gearsystem no carga", t);
            ok = false;
        }
        LIB = ok;
    }

    private static native String nLoad(byte[] rom, byte[] sav, String romHint);

    private static native int nFrame(int[] argb, short[] audio, int buttons);

    private static native int nSize();

    private static native boolean nPal();

    private static native void nReset();

    private static native byte[] nUnload();

    private static native byte[] nSaveState();

    private static native boolean nLoadState(byte[] state);

    private boolean pal;
    private String romHint = "rom.sms";

    public SmsEngine(Context ctx) {
        super("Master System", 2, 1f);
    }

    public static boolean available() {
        return LIB;
    }

    /** Conserva la extensión real (.sms, .gg, .sg) para que Gearsystem seleccione paleta/vídeo exactos. */
    public void setRomHint(String name) {
        if (name != null && !name.isEmpty()) {
            this.romHint = name;
        }
    }

    @Override
    String nativeLoad(byte[] rom, byte[] sav) {
        if (!LIB) return "Librería nativa hqlsms no disponible";
        String err = nLoad(rom, sav, romHint);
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
        return smsBits(bits);
    }

    /** Convierte bits de RetroPad a máscara de Gearsystem GS_Keys (Up/Down/Left/Right/1/2/Start). */
    public static int smsBits(int bits) {
        int out = 0;
        if ((bits & RetroPad.mask(RetroPad.Btn.UP)) != 0) out |= 0x01;
        if ((bits & RetroPad.mask(RetroPad.Btn.DOWN)) != 0) out |= 0x02;
        if ((bits & RetroPad.mask(RetroPad.Btn.LEFT)) != 0) out |= 0x04;
        if ((bits & RetroPad.mask(RetroPad.Btn.RIGHT)) != 0) out |= 0x08;
        if ((bits & RetroPad.mask(RetroPad.Btn.B)) != 0) out |= 0x10;      // Botón 1 (principal / salto)
        if ((bits & RetroPad.mask(RetroPad.Btn.A)) != 0) out |= 0x20;      // Botón 2
        if ((bits & RetroPad.mask(RetroPad.Btn.START)) != 0) out |= 0x80;  // Pause SMS / Start GG
        return out;
    }

    @Override
    int consoleFps() {
        return pal ? 50 : 60;
    }

    @Override
    public String romInfo() {
        return "Gearsystem · " + (pal ? "PAL" : "NTSC");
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
