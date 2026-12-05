package com.headqlink.unit.extended

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarginsSyncTest {

    private val full = AaMargins(0, 99, 0, 99)
    private val extended = AaMargins(0, 99, 96, 99)

    @Test
    fun waitsForTransportAndFirstFrameBeforeSendingAndConfirmsOnAck() {
        val sync = MarginsSync(sendInFullscreen = false, maxTries = 4)

        val d1 = sync.want(extended, MarginsSync.Link(0, transportStarted = false, videoSeen = false, baseline = null))
        assertEquals(MarginsSync.Decision.Wait, d1)
        assertEquals(MarginsSync.Status.PENDING_TRANSPORT, sync.status)

        val d2 = sync.update(MarginsSync.Link(1, transportStarted = true, videoSeen = false, baseline = full))
        assertEquals(MarginsSync.Decision.Wait, d2)
        assertEquals(MarginsSync.Status.PENDING_VIDEO, sync.status)

        val d3 = sync.update(MarginsSync.Link(1, transportStarted = true, videoSeen = true, baseline = full))
        assertTrue(d3 is MarginsSync.Decision.Send)
        assertEquals(extended, (d3 as MarginsSync.Decision.Send).margins)
        assertEquals(MarginsSync.Status.SENT, sync.status)

        assertTrue(sync.onAck())
        assertEquals(MarginsSync.Status.CONFIRMED, sync.status)
        assertFalse(sync.onAck())

        // Duplicate desired margins on the same generation do not re-send
        val d4 = sync.want(extended, MarginsSync.Link(1, transportStarted = true, videoSeen = true, baseline = full))
        assertEquals(MarginsSync.Decision.None, d4)
    }

    @Test
    fun retriesUntilMaxTriesAndGivesUp() {
        val sync = MarginsSync(sendInFullscreen = false, maxTries = 3)
        val link = MarginsSync.Link(1, transportStarted = true, videoSeen = true, baseline = full)

        val first = sync.want(extended, link) as MarginsSync.Decision.Send
        val second = sync.onTimeout(first.seq, link) as MarginsSync.Decision.Send
        assertEquals(1, second.attempt)
        val third = sync.onTimeout(second.seq, link) as MarginsSync.Decision.Send
        assertEquals(2, third.attempt)
        val gaveUp = sync.onTimeout(third.seq, link)
        assertEquals(MarginsSync.Decision.GiveUp(extended), gaveUp)
        assertEquals(MarginsSync.Status.GAVE_UP, sync.status)
    }

    @Test
    fun resendsOnNewTransportGeneration() {
        val sync = MarginsSync(sendInFullscreen = false, maxTries = 4)
        val gen1 = MarginsSync.Link(1, transportStarted = true, videoSeen = true, baseline = full)
        sync.want(extended, gen1)
        assertTrue(sync.onAck())

        val gen2 = MarginsSync.Link(2, transportStarted = true, videoSeen = true, baseline = full)
        val decision = sync.update(gen2)
        assertTrue(decision is MarginsSync.Decision.Send)
        assertEquals(extended, (decision as MarginsSync.Decision.Send).margins)
    }
}
