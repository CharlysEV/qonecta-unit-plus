package com.headqlink.unit.media

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.andrerinas.openheadunit.utils.Settings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

/**
 * Pure JVM safety and contract tests for [QonectaAlbumArtProvider]:
 * - Strict read-only PNG filename validation (`^art-[0-9a-f]{1,8}\.png$`)
 * - Manifest declaration (`${applicationId}.albumart`, exported) without MediaBrowserService
 * - Default-enabled `syncMediaSessionWithAaMetadata` setting + persistence
 */
class QonectaAlbumArtProviderTest {

    private fun fakeContext(): Context {
        val map = HashMap<String, Any?>()
        val editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "putBoolean", "putInt", "putString", "putFloat", "putLong", "putStringSet" -> {
                    map[args[0] as String] = args[1]
                    proxy
                }
                "remove" -> {
                    map.remove(args[0] as String)
                    proxy
                }
                "clear" -> {
                    map.clear()
                    proxy
                }
                "commit" -> true
                "apply" -> null
                else -> proxy
            }
        } as SharedPreferences.Editor

        val prefs = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getBoolean" -> (map[args[0] as String] as? Boolean) ?: (args[1] as Boolean)
                "getInt" -> (map[args[0] as String] as? Int) ?: (args[1] as Int)
                "getString" -> (map[args[0] as String] as? String) ?: (args[1] as? String)
                "getFloat" -> (map[args[0] as String] as? Float) ?: (args[1] as Float)
                "getLong" -> (map[args[0] as String] as? Long) ?: (args[1] as Long)
                "getStringSet" -> (map[args[0] as String] as? Set<*>) ?: (args[1] as? Set<*>)
                "contains" -> map.containsKey(args[0] as String)
                "edit" -> editor
                "getAll" -> map
                else -> null
            }
        } as SharedPreferences

        return object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
        }
    }

    private fun locateAppFile(relativePath: String): File =
        listOf(File(relativePath), File("app/$relativePath")).firstOrNull { it.exists() }
            ?: error("Could not locate $relativePath from ${File(".").absolutePath}")

    @Test
    fun albumArtFileNameValidationRejectsTraversalAndNonPng() {
        assertTrue(QonectaAlbumArtProvider.isValidFileName("art-1a2b3c4d.png"))
        assertTrue(QonectaAlbumArtProvider.isValidFileName("art-0.png"))
        assertTrue(QonectaAlbumArtProvider.isValidFileName("art-deadbeef.png"))

        assertFalse(QonectaAlbumArtProvider.isValidFileName("../art-1.png"))
        assertFalse(QonectaAlbumArtProvider.isValidFileName("art-123456789.png"))
        assertFalse(QonectaAlbumArtProvider.isValidFileName("art-xyz.png"))
        assertFalse(QonectaAlbumArtProvider.isValidFileName("cover.jpg"))
        assertFalse(QonectaAlbumArtProvider.isValidFileName(""))
        assertFalse(QonectaAlbumArtProvider.isValidFileName(null))
    }

    @Test
    fun manifestDeclaresAlbumArtProviderWithoutMediaBrowserService() {
        val rawXml = locateAppFile("src/main/AndroidManifest.xml").readText()
        val xml = rawXml.replace(Regex("<!--[\\s\\S]*?-->"), "")
        assertTrue(
            "AndroidManifest must declare QonectaAlbumArtProvider",
            xml.contains("com.headqlink.unit.media.QonectaAlbumArtProvider"),
        )
        assertTrue(
            "QonectaAlbumArtProvider must use \${applicationId}.albumart authority",
            xml.contains("android:authorities=\"\${applicationId}.albumart\""),
        )
        assertTrue(
            "QonectaAlbumArtProvider must be exported so LeapOS cluster/widget can read artwork",
            xml.contains("android:exported=\"true\""),
        )
        assertFalse(
            "Manifest must never declare a MediaBrowserService (steals steering wheel keys from Radio)",
            xml.contains("MediaBrowserService") || xml.contains("QonectaMediaBrowserService"),
        )
    }

    @Test
    fun syncMediaSessionWithAaMetadataDefaultsTrueAndPersistsToggle() {
        val settings = Settings(fakeContext())
        assertTrue(
            "syncMediaSessionWithAaMetadata should default to true so LeapOS cluster/widget displays AA metadata & artwork",
            settings.syncMediaSessionWithAaMetadata,
        )
        settings.syncMediaSessionWithAaMetadata = false
        assertFalse(settings.syncMediaSessionWithAaMetadata)
        settings.syncMediaSessionWithAaMetadata = true
        assertTrue(settings.syncMediaSessionWithAaMetadata)
    }
}
