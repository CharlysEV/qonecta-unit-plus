package com.headqlink.unit.companion.cloud;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** #151: el widget de Companion entiende las órdenes por voz también en italiano, alemán y portugués. */
public class CarCommandVoiceTest {

    private static CarCommand.Kind kind(String phrase) {
        CarCommand c = CarCommand.parse(phrase);
        return c == null ? null : c.kind;
    }

    @Test
    public void italian() {
        assertEquals(CarCommand.Kind.LOCK, kind("chiudi l'auto"));
        assertEquals(CarCommand.Kind.LOCK, kind("chiedi l'auto"));
        assertEquals(CarCommand.Kind.UNLOCK, kind("apri l'auto"));
        assertEquals(CarCommand.Kind.TRUNK_OPEN, kind("apri il bagagliaio"));
        assertEquals(CarCommand.Kind.TRUNK_CLOSE, kind("chiudi il bagagliaio"));
        assertEquals(CarCommand.Kind.FIND, kind("trova l'auto"));
        assertEquals(CarCommand.Kind.DEFROST, kind("sbrina il parabrezza"));
        assertEquals(CarCommand.Kind.CLIMATE_OFF, kind("spegni il clima"));
        assertEquals(CarCommand.Kind.WINDOWS_CLOSE, kind("chiudi i finestrini"));
        CarCommand clima = CarCommand.parse("clima a 21");
        assertEquals(CarCommand.Kind.CLIMATE_ON, clima.kind);
        assertEquals(21, clima.tempC);
    }

    @Test
    public void italianWindowsOpenings() {
        assertEquals(100, CarCommand.parse("apri i finestrini").openPct);
        assertEquals(50, CarCommand.parse("apri i finestrini a metà").openPct);
        assertEquals(20, CarCommand.parse("ventila un po' i finestrini").openPct);
        assertEquals(CarCommand.Kind.WINDOWS_OPEN, kind("apri i finestrini"));
    }

    @Test
    public void germanAndPortuguese() {
        assertEquals(CarCommand.Kind.LOCK, kind("Auto abschließen"));
        assertEquals(CarCommand.Kind.UNLOCK, kind("schließ das Auto auf"));
        assertEquals(CarCommand.Kind.TRUNK_OPEN, kind("Kofferraum öffnen"));
        assertEquals(CarCommand.Kind.FIND, kind("wo ist mein Auto"));
        assertEquals(CarCommand.Kind.LOCK, kind("tranca o carro"));
        assertEquals(CarCommand.Kind.TRUNK_OPEN, kind("abre a bagageira"));
    }

    @Test
    public void spanishAndEnglishStillWork() {
        assertEquals(CarCommand.Kind.LOCK, kind("cierra el coche"));
        assertEquals(CarCommand.Kind.TRUNK_OPEN, kind("abre el maletero"));
        assertEquals(CarCommand.Kind.LOCK, kind("lock the car"));
        assertEquals(CarCommand.Kind.FIND, kind("find the car"));
        assertNull(kind("qué tiempo hace"));
    }
}
