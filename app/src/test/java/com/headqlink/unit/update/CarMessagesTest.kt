package com.headqlink.unit.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarMessagesTest {
    private fun sent(id: String, at: String, reply: String = "Fixed", unread: Boolean = true) =
        UnitUpdateClient.Sent("bug", "It stops", "done", reply, at, id, unread)

    @Test
    fun `the oldest answer comes first and none comes twice`() {
        val all = listOf(sent("b", "2026-12-31T10:00:00Z"), sent("a", "2026-12-30T10:00:00Z"), sent("c", "2026-12-29T10:00:00Z", unread = false))
        assertEquals("a", CarMessages.next(all, emptySet())?.id)
        assertEquals("b", CarMessages.next(all, setOf("a"))?.id)
        assertNull(CarMessages.next(all, setOf("a", "b")))
    }

    @Test
    fun `without an answer there is no message`() {
        assertNull(CarMessages.next(listOf(sent("a", "2026-12-30T10:00:00Z", reply = "")), emptySet()))
        assertNull("an older hub gives no id", CarMessages.next(listOf(sent("", "2026-12-30T10:00:00Z")), emptySet()))
    }

    @Test
    fun `never while driving, and over the phone's screen only in P`() {
        assertFalse(CarMessages.mayShow(30.0, 3, needPark = false))
        assertTrue(CarMessages.mayShow(0.0, 3, needPark = false))
        assertTrue("the car says nothing yet", CarMessages.mayShow(Double.NaN, -1, needPark = false))
        assertFalse("a red light", CarMessages.mayShow(0.0, 3, needPark = true))
        assertFalse(CarMessages.mayShow(Double.NaN, -1, needPark = true))
        assertTrue(CarMessages.mayShow(0.0, 0, needPark = true))
    }

    @Test
    fun `an answer to our answer says which one it is about`() {
        assertEquals("Still there", SendDialog.withReference(null, "Still there"))
        assertEquals("↩ 12345678 It stops\nStill there", SendDialog.withReference(sent("1234567890", "x"), "Still there"))
    }
}
