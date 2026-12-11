package com.headqlink.unit.companion.cloud;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** La contraseña sale como la manda la app oficial (leapmotor-mate #482): sin espacios en los bordes y 16 como mucho. */
public class LeapPasswordTest {
    @Test
    public void aNormalPasswordIsSentAsTyped() {
        assertEquals("Abcd_1357", LeapPassword.asTheAppSends("Abcd_1357"));
        assertEquals("", LeapPassword.asTheAppSends(null));
    }

    @Test
    public void edgeSpacesAreRemovedAndInnerOnesKept() {
        assertEquals("Ab cd_1357", LeapPassword.asTheAppSends("  Ab cd_1357\n"));
    }

    @Test
    public void onlyTheFirstSixteenCharactersAreSent() {
        assertEquals("Abcd_13579Xyzw-2", LeapPassword.asTheAppSends("Abcd_13579Xyzw-24680"));
        assertEquals("Abcd_13579Xyzw-2", LeapPassword.asTheAppSends("Abcd_13579Xyzw-2"));
    }

    @Test
    public void theShapeNeverCarriesThePassword() {
        String s = LeapPassword.shape(" Secreto#Largo_1234567 ");
        assertFalse(s.contains("Secreto"));
        assertTrue(s, s.contains("21 caracteres"));
        assertTrue(s, s.contains("16 primeros"));
        assertTrue(s, s.contains("bordes"));
        assertTrue(s, s.contains("no admite"));
        assertEquals("contraseña de 9 caracteres", LeapPassword.shape("Abcd_1357"));
    }
}
