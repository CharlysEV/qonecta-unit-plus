package com.headqlink.unit.extended

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #163: at 40:60 and 30:70 the split-share button showed the settings gear. */
class PanelIconsShareTest {
    @Test
    fun everyShareHasItsOwnIcon() {
        for (pct in SplitShare.STEPS) {
            val id = PanelIcons.shareId(pct)
            assertTrue(id, id in PanelIcons.SHARE_IDS)
            assertTrue(id, id in PanelIcons.ALL_IDS)
            assertEquals(pct, PanelIcons.sharePct(id))
        }
        assertNull(PanelIcons.sharePct(PanelIcons.ID_SETTINGS))
        assertNull(PanelIcons.sharePct("share45"))
    }
}
