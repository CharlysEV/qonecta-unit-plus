package com.andrerinas.openheadunit.aap

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayStallPolicyTest {

    @Test
    fun `the first frame after a quiet spell is not a freeze`() {
        // Forum #228: last drawing 8939 ms old, the stream had only just come back.
        assertFalse(DisplayStallPolicy.isFrozen(sinceDrawnMs = 8939, inputFlowingMs = 40))
    }

    @Test
    fun `a stream that flows and is not drawn is a freeze`() {
        assertFalse(DisplayStallPolicy.isFrozen(sinceDrawnMs = 4999, inputFlowingMs = 60000))
        assertTrue(DisplayStallPolicy.isFrozen(sinceDrawnMs = 5000, inputFlowingMs = 5000))
    }

    @Test
    fun `pauses of a quiet Android Auto screen are not a collapse`() {
        // Forum #228: 20 pauses piled up while a web page covered Android Auto.
        assertFalse(DisplayStallPolicy.isCollapsed(longFramesInWindow = 20, inputFlowingMs = 300))
    }

    @Test
    fun `two second frames under a steady stream are a collapse`() {
        assertTrue(DisplayStallPolicy.isCollapsed(longFramesInWindow = 5, inputFlowingMs = 10000))
        assertFalse(DisplayStallPolicy.isCollapsed(longFramesInWindow = 3, inputFlowingMs = 60000))
    }
}
