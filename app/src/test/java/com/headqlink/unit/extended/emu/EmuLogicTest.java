package com.headqlink.unit.extended.emu;

import android.view.KeyEvent;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Pruebas unitarias puras del trio de emuladores (NES, Mega Drive, Super Nintendo). */
public class EmuLogicTest {

    @Test
    public void consoleExtensionsAndTitleCleanup() {
        assertEquals(EmuConsole.NES, EmuConsole.of("Super Mario Bros.nes"));
        assertEquals(EmuConsole.SMS, EmuConsole.of("Alex Kidd.sms"));
        assertEquals(EmuConsole.SMS, EmuConsole.of("Sonic Chaos.gg"));
        assertEquals(EmuConsole.MD, EmuConsole.of("Sonic.gen"));
        assertEquals(EmuConsole.MD, EmuConsole.of("Streets.bin"));
        assertEquals(EmuConsole.SNES, EmuConsole.of("Chrono.sfc"));
        assertEquals(EmuConsole.SNES, EmuConsole.of("MarioWorld.SMC"));
        assertNull(EmuConsole.of("disc.chd"));

        assertTrue(EmuConsole.isZip("Contra.ZIP"));
        assertEquals("Super Mario Bros", EmuConsole.title("Super Mario Bros.nes"));
        assertEquals("Alex Kidd", EmuConsole.title("Alex Kidd.sms"));
        assertEquals("Chrono Trigger", EmuConsole.title("Chrono Trigger.zip"));
    }

    @Test
    public void keyMappingsPerConsole() {
        assertEquals(RetroPad.Btn.A, EmuConsole.NES.map(KeyEvent.KEYCODE_BUTTON_A));
        assertEquals(RetroPad.Btn.B, EmuConsole.NES.map(KeyEvent.KEYCODE_BUTTON_B));

        assertEquals(RetroPad.Btn.B, EmuConsole.SMS.map(KeyEvent.KEYCODE_BUTTON_A));
        assertEquals(RetroPad.Btn.A, EmuConsole.SMS.map(KeyEvent.KEYCODE_BUTTON_B));
        assertEquals(RetroPad.Btn.START, EmuConsole.SMS.map(KeyEvent.KEYCODE_BUTTON_START));
        assertEquals(0x10 | 0x80, SmsEngine.smsBits(
                RetroPad.mask(RetroPad.Btn.B) | RetroPad.mask(RetroPad.Btn.START)
        ));

        assertEquals(RetroPad.Btn.A, EmuConsole.MD.map(KeyEvent.KEYCODE_BUTTON_X));
        assertEquals(RetroPad.Btn.B, EmuConsole.MD.map(KeyEvent.KEYCODE_BUTTON_A));
        assertEquals(RetroPad.Btn.C, EmuConsole.MD.map(KeyEvent.KEYCODE_BUTTON_B));

        // SNES: cara sur (A Android) -> B SNES; cara este (B Android) -> A SNES
        assertEquals(RetroPad.Btn.B, EmuConsole.SNES.map(KeyEvent.KEYCODE_BUTTON_A));
        assertEquals(RetroPad.Btn.A, EmuConsole.SNES.map(KeyEvent.KEYCODE_BUTTON_B));
        assertEquals(RetroPad.Btn.L, EmuConsole.SNES.map(KeyEvent.KEYCODE_BUTTON_L1));
        assertEquals(RetroPad.Btn.R, EmuConsole.SNES.map(KeyEvent.KEYCODE_BUTTON_R1));
    }

    @Test
    public void retroPadStickyBitsAndNesConversion() {
        RetroPad pad = new RetroPad();
        pad.press(RetroPad.Btn.A);
        pad.release(RetroPad.Btn.A);
        pad.press(RetroPad.Btn.RIGHT);

        int firstFrame = pad.read();
        assertEquals(RetroPad.mask(RetroPad.Btn.A) | RetroPad.mask(RetroPad.Btn.RIGHT), firstFrame);
        assertEquals(0x01 | 0x80, RetroPad.nesBits(firstFrame));

        int secondFrame = pad.read();
        assertEquals(RetroPad.mask(RetroPad.Btn.RIGHT), secondFrame);

        pad.axes(-0.9f, 0.8f);
        int axesBits = pad.bits();
        assertTrue((axesBits & RetroPad.mask(RetroPad.Btn.LEFT)) != 0);
        assertTrue((axesBits & RetroPad.mask(RetroPad.Btn.DOWN)) != 0);

        final boolean[] triggered = {false};
        pad.setOnSelectStart(() -> triggered[0] = true);
        pad.press(RetroPad.Btn.SELECT);
        assertFalse(triggered[0]);
        pad.press(RetroPad.Btn.START);
        assertTrue(triggered[0]);
    }

    @Test
    public void snesPadLibretroBitConversion() {
        int bits = RetroPad.mask(RetroPad.Btn.B) | RetroPad.mask(RetroPad.Btn.L) | RetroPad.mask(RetroPad.Btn.START);
        int expected = (1 << SnesPad.J_B) | (1 << SnesPad.J_L) | (1 << SnesPad.J_START);
        assertEquals(expected, SnesPad.toLibretro(bits));
    }

    @Test
    public void padSlotsTwoPlayersAndThirdIgnored() {
        PadSlots slots = new PadSlots();
        assertEquals(0, slots.claim("padA", 10));
        assertEquals(1, slots.claim("padB", 11));
        assertEquals(PadSlots.NONE, slots.claim("padC", 12));
        assertEquals(1, slots.removed(11));
        assertFalse(slots.connected(1));
        assertEquals(1, slots.claim("padB", 22));
        assertTrue(slots.connected(1));
    }
}
