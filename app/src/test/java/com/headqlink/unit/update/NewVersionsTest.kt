package com.headqlink.unit.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NewVersionsTest {
    private val day = NewVersions.DAY_MS
    private val now = 1_800_000_000_000L
    private fun shown(on: Boolean = true, muted: String = "", of: String = "", times: Int = 0, at: Long = 0L) =
        NewVersions.Shown(on, muted, of, times, at)
    private fun row(v: String, file: String = "QonectaUnit_$v.apk", edition: String = "unit_plus") = NewVersions.Row(edition, v, file, "")

    @Test
    fun `once a day, three times per version, and never a silenced one`() {
        assertTrue(NewVersions.due("v2", shown(), now))
        assertFalse("turned off", NewVersions.due("v2", shown(on = false), now))
        assertFalse("silenced", NewVersions.due("v2", shown(muted = "v2"), now))
        assertTrue("silencing one says nothing of the next", NewVersions.due("v3", shown(muted = "v2"), now))
        assertFalse("already today", NewVersions.due("v2", shown(of = "v2", times = 1, at = now - 1000), now))
        assertFalse("another version, but already today", NewVersions.due("v3", shown(of = "v2", times = 1, at = now - 1000), now))
        assertTrue(NewVersions.due("v2", shown(of = "v2", times = 2, at = now - day), now))
        assertFalse("enough", NewVersions.due("v2", shown(of = "v2", times = 3, at = now - 9 * day), now))
        assertTrue("the next one starts again", NewVersions.due("v3", shown(of = "v2", times = 3, at = now - day), now))
        assertTrue("the car's clock went back", NewVersions.due("v2", shown(of = "v2", times = 1, at = now + 9 * day), now))
        assertFalse(NewVersions.due("", shown(), now))
    }

    @Test
    fun `each app follows its own versions`() {
        val rows = listOf(
            row("v0.6.216-extended"), row("v0.6.221-extended"), row("v0.6.222-extended-firefox", "QonectaUnit_0.6.222-extended-firefox.apk"),
            row("v0.6.230-extended-lab"), row("v1.1.26-core", edition = "core"),
        )
        assertEquals("v0.6.221-extended", NewVersions.latest(rows, "unit_plus", false, "0.6.201-extended")?.version)
        assertEquals("v0.6.222-extended-firefox", NewVersions.latest(rows, "unit_plus", true, "0.6.201-extended")?.version)
        assertEquals("v1.1.26-core", NewVersions.latest(rows, "core", false, "1.1.9-core")?.version)
        assertNull("up to date", NewVersions.latest(rows, "unit_plus", false, "0.6.221-extended"))
        assertNull("a newer lab is not asked to go back", NewVersions.latest(rows, "unit_plus", false, "0.6.222-extended-lab"))
    }

    @Test
    fun `only the headings of the notes`() {
        val md = "- 📞 **CarPlay calls without echo**: when you talk…\n- ⚠️ **Careful**: x\n- ⚙️ **You can switch it off**: y\n- 🧪 plain line\n- 🎤 **A more careful microphone**: z\n- **Fourth**"
        assertEquals(listOf("📞 CarPlay calls without echo", "⚙️ You can switch it off", "🎤 A more careful microphone"), NewVersions.highlights(md))
        assertEquals(listOf("Just text"), NewVersions.highlights("Intro\n- Just text"))
        assertEquals(emptyList<String>(), NewVersions.highlights(""))
    }
}
