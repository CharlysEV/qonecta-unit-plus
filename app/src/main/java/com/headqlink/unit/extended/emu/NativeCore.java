package com.headqlink.unit.extended.emu;

import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;

/**
 * Bucle común de los emuladores nativos: entrega vídeo por triple buffer Bitmap, audio bloqueante 44,1 kHz,
 * pausa automática fuera de pantalla o en movimiento y guardado en memoria/USB.
 */
public abstract class NativeCore implements EmuCore {
    protected static final String TAG = "QonectaEmu";
    public static final int RATE = 44100;
    private static final int MAX_PX = 1024 * 512;

    private final String name;
    private final int channels;
    private final float vol;
    private final RetroPad pad = new RetroPad();
    private final RetroPad pad2 = new RetroPad();
    private final int[] argb = new int[MAX_PX];
    private final short[] samples = new short[(RATE / 50 + 64) * 2];

    private Bitmap[] frames;
    private int framesW, framesH;
    private int frameIdx;
    private long emulated, statsAtNs, statsEmulated;

    private SaveSink saveSink;
    private Runnable tempCleanup;
    private boolean loaded;

    private AudioTrack track;
    private Thread thread;
    private volatile boolean running;
    private volatile boolean resetPending;
    private volatile boolean paused;
    private boolean audioPaused;

    private final Object stateLock = new Object();
    private byte[] pendingStateToLoad;
    private StateDone loadStateDone;
    private StateBytesDone saveStateDone;

    private int lastBits, loggedPad;
    private volatile Listener listener;

    NativeCore(String name, int channels, float vol) {
        this.name = name;
        this.channels = channels;
        this.vol = vol;
    }

    abstract String nativeLoad(byte[] rom, byte[] sav);

    String nativeLoadPath(String path, String saveDir) {
        return "sin carga por ruta";
    }

    abstract int nativeFrame(int[] argb, short[] samples, int padBits);

    abstract int nativeSize();

    abstract void nativeReset();

    abstract byte[] nativeUnload();

    abstract int padBits(int bits);

    abstract int consoleFps();

    byte[] nativeSaveState() {
        return null;
    }

    boolean nativeLoadState(byte[] state) {
        return false;
    }

    @Override
    public void saveStateBytes(StateBytesDone done) {
        synchronized (stateLock) {
            if (saveStateDone != null || loadStateDone != null) {
                done.done(null);
                return;
            }
            saveStateDone = done;
        }
    }

    @Override
    public void loadStateBytes(byte[] state, StateDone done) {
        if (state == null || state.length == 0) {
            done.done(false);
            return;
        }
        synchronized (stateLock) {
            if (saveStateDone != null || loadStateDone != null) {
                done.done(false);
                return;
            }
            pendingStateToLoad = state;
            loadStateDone = done;
        }
    }

    private void runStateRequest() {
        StateBytesDone sb;
        byte[] loadBytes;
        StateDone ld;
        synchronized (stateLock) {
            sb = saveStateDone;
            saveStateDone = null;
            loadBytes = pendingStateToLoad;
            pendingStateToLoad = null;
            ld = loadStateDone;
            loadStateDone = null;
        }
        if (sb != null) {
            byte[] out = null;
            try {
                out = nativeSaveState();
            } catch (Throwable t) {
                Log.w(TAG, name + ": no se pudo guardar estado", t);
            }
            sb.done(out);
        }
        if (ld != null) {
            boolean ok = false;
            try {
                if (loadBytes != null) ok = nativeLoadState(loadBytes);
            } catch (Throwable t) {
                Log.w(TAG, name + ": no se pudo cargar estado", t);
            }
            ld.done(ok);
        }
    }

    @Override
    public void setListener(Listener l) {
        listener = l;
    }

    @Override
    public RetroPad pad() {
        return pad;
    }

    @Override
    public RetroPad pad2() {
        return pad2;
    }

    static int twoPads(int p1, int p2) {
        return (p1 & 0xFFFF) | ((p2 & 0xFFFF) << 16);
    }

    @Override
    public synchronized String loadFromMemory(byte[] rom, byte[] sav, SaveSink sink) {
        try {
            saveSink = sink;
            tempCleanup = null;
            String err = nativeLoad(rom, sav);
            loaded = err == null;
            return err;
        } catch (Throwable t) {
            return String.valueOf(t);
        }
    }

    @Override
    public synchronized String loadFromTempPath(File tempRomFile, File saveDir, Runnable onTempCleanup) {
        try {
            saveSink = null;
            tempCleanup = onTempCleanup;
            if (saveDir != null) //noinspection ResultOfMethodCallIgnored
                saveDir.mkdirs();
            String err = nativeLoadPath(tempRomFile.getAbsolutePath(), saveDir != null ? saveDir.getAbsolutePath() : "");
            loaded = err == null;
            if (!loaded && tempCleanup != null) {
                try {
                    tempCleanup.run();
                } catch (Throwable ignored) {
                }
                tempCleanup = null;
            }
            return err;
        } catch (Throwable t) {
            if (onTempCleanup != null) {
                try {
                    onTempCleanup.run();
                } catch (Throwable ignored) {
                }
            }
            return String.valueOf(t);
        }
    }

    @Override
    public void start() {
        if (thread != null) return;
        running = true;
        thread = new Thread(this::loop, "hql-" + name);
        thread.start();
    }

    @Override
    public void reset() {
        resetPending = true;
    }

    @Override
    public void setPaused(boolean p) {
        if (paused == p) return;
        paused = p;
        Log.i(TAG, name + ": " + (p ? "en pausa" : "en marcha"));
    }

    @Override
    public void stop() {
        listener = null;
        running = false;
        Thread t = thread;
        thread = null;
        if (t != null) {
            try {
                t.join(1500);
            } catch (InterruptedException ignored) {
            }
        }
        if (t == null || !t.isAlive()) unload();
    }

    private void loop() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
        openAudio();
        long frameNs = 1_000_000_000L / Math.max(1, consoleFps());
        long next = System.nanoTime();
        while (running) {
            if (paused) {
                if (!audioPaused) {
                    audioPaused = true;
                    AudioTrack t = track;
                    if (t != null) {
                        try {
                            t.pause();
                            t.flush();
                        } catch (IllegalStateException ignored) {
                        }
                    }
                }
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    break;
                }
                next = System.nanoTime();
                continue;
            }
            if (audioPaused) {
                audioPaused = false;
                AudioTrack t = track;
                if (t != null) {
                    try {
                        t.play();
                    } catch (IllegalStateException ignored) {
                    }
                }
            }
            if (resetPending) {
                resetPending = false;
                nativeReset();
            }
            runStateRequest();
            int bits = pad.read();
            if (bits != lastBits && loggedPad < 6) {
                loggedPad++;
                Log.i(TAG, name + ": mando -> " + Integer.toBinaryString(bits));
            }
            lastBits = bits;
            int n = nativeFrame(argb, samples, twoPads(padBits(bits), padBits(pad2.read())));
            if (n < 0) break;
            int size = nativeSize();
            deliver(size >>> 16, size & 0xFFFF);
            writeAudio(n);
            next += frameNs;
            long wait = next - System.nanoTime();
            if (wait > 1_000_000L) {
                try {
                    Thread.sleep(wait / 1_000_000L, (int) (wait % 1_000_000L));
                } catch (InterruptedException e) {
                    break;
                }
            } else if (wait < -100_000_000L) {
                next = System.nanoTime();
            }
        }
        closeAudio();
        runStateRequest();
        unload();
    }

    private synchronized void unload() {
        if (!loaded) {
            runTempCleanup();
            return;
        }
        loaded = false;
        byte[] sav = null;
        try {
            sav = nativeUnload();
        } catch (Throwable t) {
            Log.w(TAG, name + ": error al descargar", t);
        }
        if (sav != null && sav.length > 0 && saveSink != null) {
            try {
                saveSink.onSaveBytes(sav);
                Log.i(TAG, name + ": partida guardada (" + sav.length + " bytes)");
            } catch (Throwable t) {
                Log.w(TAG, name + ": error guardando partida", t);
            }
        }
        saveSink = null;
        runTempCleanup();
    }

    private void runTempCleanup() {
        Runnable c = tempCleanup;
        tempCleanup = null;
        if (c != null) {
            try {
                c.run();
            } catch (Throwable ignored) {
            }
        }
    }

    private void deliver(int w, int h) {
        Listener l = listener;
        if (l == null || w <= 0 || h <= 0 || w * h > MAX_PX) return;
        emulated++;
        logStats(w, h);
        if (frames == null || framesW != w || framesH != h) {
            frames = new Bitmap[]{
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888),
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888),
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            };
            framesW = w;
            framesH = h;
            Log.i(TAG, name + ": vídeo " + w + "x" + h);
        }
        Bitmap b = frames[frameIdx];
        frameIdx = (frameIdx + 1) % frames.length;
        b.setPixels(argb, 0, w, 0, 0, w, h);
        l.onFrame(b);
    }

    private void logStats(int w, int h) {
        long now = System.nanoTime();
        if (statsAtNs == 0) {
            statsAtNs = now;
            return;
        }
        long dt = now - statsAtNs;
        if (dt < 5_000_000_000L) return;
        double s = dt / 1e9;
        Log.i(TAG, String.format(java.util.Locale.US, "%s: %.1f fps (%dx%d)", name, (emulated - statsEmulated) / s, w, h));
        statsAtNs = now;
        statsEmulated = emulated;
    }

    private void openAudio() {
        try {
            int mask = channels == 2 ? AudioFormat.CHANNEL_OUT_STEREO : AudioFormat.CHANNEL_OUT_MONO;
            int perFrame = RATE / 60 * channels;
            int min = AudioTrack.getMinBufferSize(RATE, mask, AudioFormat.ENCODING_PCM_16BIT);
            track = new AudioTrack(
                    new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    new AudioFormat.Builder()
                            .setSampleRate(RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(mask)
                            .build(),
                    Math.max(min, perFrame * 2 * 4),
                    AudioTrack.MODE_STREAM,
                    android.media.AudioManager.AUDIO_SESSION_ID_GENERATE
            );
            track.play();
        } catch (Exception e) {
            Log.w(TAG, name + ": sin audio", e);
            track = null;
        }
    }

    private void writeAudio(int n) {
        AudioTrack t = track;
        if (t == null || n <= 0) return;
        if (vol != 1f) {
            for (int i = 0; i < n; i++) {
                int v = Math.round(samples[i] * vol);
                samples[i] = (short) Math.max(-32768, Math.min(32767, v));
            }
        }
        try {
            t.write(samples, 0, n, AudioTrack.WRITE_BLOCKING);
        } catch (IllegalStateException ignored) {
        }
    }

    private void closeAudio() {
        AudioTrack t = track;
        track = null;
        if (t == null) return;
        try {
            t.stop();
        } catch (IllegalStateException ignored) {
        }
        t.release();
    }

    static byte[] read(File f) throws Exception {
        try (InputStream in = new FileInputStream(f)) {
            return readAll(in);
        }
    }

    static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }
}
