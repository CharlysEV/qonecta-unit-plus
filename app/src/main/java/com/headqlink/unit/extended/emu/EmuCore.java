package com.headqlink.unit.extended.emu;

import android.content.Context;
import android.graphics.Bitmap;

import java.io.File;

/** Interfaz común para los 3 núcleos nativos (Nestopia, ClownMDEmu y bsnes). */
public interface EmuCore {
    interface Listener {
        void onFrame(Bitmap frame);
        void onMessage(String text);
    }

    interface SaveSink {
        void onSaveBytes(byte[] sav);
    }

    interface StateDone {
        void done(boolean ok);
    }

    interface StateBytesDone {
        void done(byte[] state);
    }

    void setListener(Listener l);

    RetroPad pad();

    default RetroPad pad2() {
        return null;
    }

    default boolean loadsByPath() {
        return false;
    }

    /** Carga la ROM desde RAM (NES / Mega Drive) sin escribir archivos permanentes en el coche. */
    String loadFromMemory(byte[] rom, byte[] sav, SaveSink saveSink);

    /** Carga la ROM desde archivo temporal (SNES bsnes) y ejecuta limpieza/guardado al descargar. */
    String loadFromTempPath(File tempRomFile, File saveDir, Runnable onTempCleanup);

    void start();

    void reset();

    void stop();

    default void setPaused(boolean paused) {
    }

    String romInfo();

    default void saveStateBytes(StateBytesDone done) {
        done.done(null);
    }

    default void loadStateBytes(byte[] state, StateDone done) {
        done.done(false);
    }

    static EmuCore create(Context c, EmuConsole console) {
        switch (console) {
            case SMS:
                return new SmsEngine(c);
            case MD:
                return new MdEngine(c);
            case SNES:
                return new SnesEngine(c);
            case NES:
            default:
                return new NestopiaEngine(c);
        }
    }
}
