package com.andrerinas.openheadunit.aap

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #153: el teclado de la Web y la tele no se cierra solo al recuperar la ventana el foco. */
class TypingFocusTest {
    @Test
    fun aVisibleTextFieldOrPageKeepsTheFocus() {
        assertTrue(TypingFocus.keep(shown = true, textEditor = true, webPage = false))
        assertTrue(TypingFocus.keep(shown = true, textEditor = false, webPage = true))
    }

    @Test
    fun anythingElseGoesBackToTheAaTouchLayer() {
        assertFalse(TypingFocus.keep(shown = true, textEditor = false, webPage = false))
        assertFalse("una web oculta (otra pestaña) no se queda el foco", TypingFocus.keep(shown = false, textEditor = true, webPage = true))
        assertFalse(TypingFocus.keep(null, null))
    }
}
