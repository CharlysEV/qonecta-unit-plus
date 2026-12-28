package com.headqlink.unit.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkBannerTest {
    @Test
    fun asksOnlyWhenTheCarIsNotLinkedAndNobodySaidNo() {
        assertTrue(LinkBanner.shouldShow(linked = false, never = false, skipped = false))
        assertFalse(LinkBanner.shouldShow(linked = true, never = false, skipped = false))
        assertFalse(LinkBanner.shouldShow(linked = false, never = true, skipped = false))
        assertFalse(LinkBanner.shouldShow(linked = false, never = false, skipped = true))
    }
}
