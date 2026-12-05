package com.headqlink.unit.look

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The home screen and the Extended panel each have their own personalisation: nothing chosen
 * inside the panel may change the home screen, and nothing chosen for the home screen may change
 * the panel. Source-level guard, like CoreSafetyInvariantsTest.
 */
class LookSeparationTest {

    private fun locateAppFile(relativePath: String): File =
        listOf(File(relativePath), File("app/$relativePath")).firstOrNull { it.exists() }
            ?: error("Could not locate $relativePath")

    private val src = "src/main/java/com/"

    /** PanelLook choices (state and setters). Its catalogues (PRESETS, constants, presetLabel, isDark) are fine. */
    private val panelState = Regex(
        """PanelLook\.(presetId|customHue|customAccentActive|preset\b|oledBlack|panelColor|darkenPct|uiScale|uiScalePct|""" +
            """borderStyle|cornerStyle|fontId|themeId|revision|corner\(|select\w+|set\w+|applyTo)""",
    )

    @Test
    fun homeScreenNeverReadsOrWritesThePanelLook() {
        val homeFiles = listOf(
            "headqlink/unit/look/LookApplier.kt",
            "headqlink/unit/look/HomeLook.kt",
            "headqlink/unit/look/HomeCustomizer.kt",
            "headqlink/unit/look/HomeEditOverlay.kt",
            "headqlink/unit/look/HomeLookDialogs.kt",
            "headqlink/unit/look/HomeBackgroundDrawable.kt",
            "headqlink/unit/look/HomeCarCardView.kt",
            "headqlink/unit/look/DriverPhotos.kt",
            "andrerinas/openheadunit/main/HomeFragment.kt",
            "andrerinas/openheadunit/main/QonectaSettingsFragment.kt",
        )
        for (f in homeFiles) {
            val text = locateAppFile(src + f).readText()
            // Comments may name PanelLook to explain the rule; only code counts.
            val code = text.lines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") || it.trimStart().startsWith("/**") }
            val hits = code.filter { panelState.containsMatchIn(it) }
            assertTrue("$f uses the Extended panel's look: ${hits.joinToString(" | ") { it.trim() }}", hits.isEmpty())
        }
    }

    @Test
    fun extendedPanelNeverReadsOrWritesTheHomeLook() {
        val dir = locateAppFile(src + "headqlink/unit/extended")
        val offenders = dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.mapNotNull { f ->
            val code = f.readLines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") || it.trimStart().startsWith("/**") }
            val bad = code.filter {
                it.contains("HomeLook.") || it.contains("applyToHome") || it.contains("markHomeCustom") ||
                    it.contains("LookApplier.apply(") || it.contains("LookApplier.accent")
            }
            if (bad.isEmpty()) null else "${f.name}: ${bad.joinToString(" | ") { it.trim() }}"
        }.toList()
        assertTrue("Extended panel uses the home look: $offenders", offenders.isEmpty())
    }

    @Test
    fun homeAndPanelKeepSeparatePreferenceFiles() {
        val home = locateAppFile(src + "headqlink/unit/look/HomeLook.kt").readText()
        val panel = locateAppFile(src + "headqlink/unit/extended/PanelLook.kt").readText()
        val prefsName = Regex("""PREFS\s*=\s*"([^"]+)"""")
        val h = prefsName.find(home)?.groupValues?.get(1)
        val p = prefsName.find(panel)?.groupValues?.get(1)
        assertTrue("both looks must name their preferences", h != null && p != null)
        assertTrue("home and panel looks must not share preferences ($h)", h != p)
    }
}
