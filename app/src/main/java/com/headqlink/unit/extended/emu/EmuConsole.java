package com.headqlink.unit.extended.emu;

import android.view.KeyEvent;

import java.util.Locale;

/** Consolas retro soportadas inicialmente (cartuchos 8-bit y 16-bit: NES, Master System, Mega Drive y Super Nintendo). */
public enum EmuConsole {
    NES("NES", "nes", "8-BIT", "Nestopia", new String[]{".nes"}),
    SMS("Master System", "sms", "8-BIT", "Gearsystem", new String[]{".sms", ".gg", ".sg"}),
    MD("Mega Drive", "md", "16-BIT", "ClownMDEmu", new String[]{".md", ".gen", ".bin", ".smd"}),
    SNES("Super Nintendo", "snes", "16-BIT", "bsnes", new String[]{".sfc", ".smc"});

    /** Límite por extensión para no confundir pistas .bin de CD (>16 MB) con cartuchos Mega Drive. */
    public static final long MD_MAX_BYTES = 16L * 1024 * 1024;

    public final String title;
    public final String dir;
    public final String bitsTag;
    public final String coreName;
    private final String[] exts;

    EmuConsole(String title, String dir, String bitsTag, String coreName, String[] exts) {
        this.title = title;
        this.dir = dir;
        this.bitsTag = bitsTag;
        this.coreName = coreName;
        this.exts = exts;
    }

    public boolean accepts(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        for (String e : exts) if (n.endsWith(e)) return true;
        return false;
    }

    public static boolean isZip(String name) {
        return name != null && name.toLowerCase(Locale.ROOT).endsWith(".zip");
    }

    public static EmuConsole of(String name) {
        if (name == null) return null;
        for (EmuConsole c : values()) if (c.accepts(name)) return c;
        return null;
    }

    public static String title(String name) {
        if (name == null) return "";
        return name.replaceAll("(?i)\\.(zip|nes|sms|gg|sg|md|gen|bin|smd|sfc|smc)$", "");
    }

    /** Mapea una tecla Android al botón correspondiente de la consola. */
    public RetroPad.Btn map(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                return RetroPad.Btn.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return RetroPad.Btn.DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return RetroPad.Btn.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return RetroPad.Btn.RIGHT;
            case KeyEvent.KEYCODE_BUTTON_START:
            case KeyEvent.KEYCODE_MENU:
                return RetroPad.Btn.START;
            case KeyEvent.KEYCODE_BUTTON_SELECT:
            case KeyEvent.KEYCODE_BACK:
                return RetroPad.Btn.SELECT;
            default:
                break;
        }
        if (this == SNES) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_BUTTON_A:
                case KeyEvent.KEYCODE_DPAD_CENTER:
                    return RetroPad.Btn.B;
                case KeyEvent.KEYCODE_BUTTON_B:
                    return RetroPad.Btn.A;
                case KeyEvent.KEYCODE_BUTTON_X:
                    return RetroPad.Btn.Y;
                case KeyEvent.KEYCODE_BUTTON_Y:
                    return RetroPad.Btn.X;
                case KeyEvent.KEYCODE_BUTTON_L1:
                    return RetroPad.Btn.L;
                case KeyEvent.KEYCODE_BUTTON_R1:
                    return RetroPad.Btn.R;
                default:
                    return null;
            }
        }
        if (this == NES || this == SMS) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_BUTTON_A:
                case KeyEvent.KEYCODE_BUTTON_Y:
                case KeyEvent.KEYCODE_DPAD_CENTER:
                    return this == SMS ? RetroPad.Btn.B : RetroPad.Btn.A;
                case KeyEvent.KEYCODE_BUTTON_B:
                case KeyEvent.KEYCODE_BUTTON_X:
                    return this == SMS ? RetroPad.Btn.A : RetroPad.Btn.B;
                default:
                    return null;
            }
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_BUTTON_X:
                return RetroPad.Btn.A;
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_DPAD_CENTER:
                return RetroPad.Btn.B;
            case KeyEvent.KEYCODE_BUTTON_B:
                return RetroPad.Btn.C;
            case KeyEvent.KEYCODE_BUTTON_L1:
                return RetroPad.Btn.X;
            case KeyEvent.KEYCODE_BUTTON_Y:
                return RetroPad.Btn.Y;
            case KeyEvent.KEYCODE_BUTTON_R1:
                return RetroPad.Btn.Z;
            default:
                return null;
        }
    }
}
