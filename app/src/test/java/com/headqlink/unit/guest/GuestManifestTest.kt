package com.headqlink.unit.guest

import com.headqlink.unit.guest.GuestManifest.Component
import com.headqlink.unit.guest.GuestManifest.Filter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuestManifestTest {
    private val main = "android.intent.action.MAIN"
    private val launcher = "android.intent.category.LAUNCHER"

    @Test
    fun classNamesAreCompletedLikeAndroidDoes() {
        assertEquals("org.app.Main", GuestManifest.resolveName("org.app", ".Main"))
        assertEquals("org.app.Main", GuestManifest.resolveName("org.app", "Main"))
        assertEquals("other.lib.Screen", GuestManifest.resolveName("org.app", "other.lib.Screen"))
    }

    @Test
    fun launcherPrefersMainWithLauncherCategory() {
        val parsed = GuestManifest.Parsed("org.app", listOf(
            Component("activity", "org.app.Settings", emptyList()),
            Component("activity", "org.app.Debug", listOf(Filter(setOf(main), emptySet(), emptySet()))),
            Component("activity", "org.app.Home", listOf(Filter(setOf(main), setOf(launcher), emptySet()))),
        ))
        assertEquals("org.app.Home", parsed.launcher())
    }

    @Test
    fun launcherFallsBackToTheFirstScreenAndIgnoresServices() {
        val parsed = GuestManifest.Parsed("org.app", listOf(
            Component("service", "org.app.Player", listOf(Filter(setOf(main), setOf(launcher), emptySet()))),
            Component("activity", "org.app.Only", emptyList()),
        ))
        assertEquals("org.app.Only", parsed.launcher())
        assertNull(GuestManifest.Parsed("org.app", emptyList()).launcher())
    }

    @Test
    fun matchingNeedsTheActionEveryCategoryAndTheScheme() {
        val filter = Filter(setOf("org.app.OPEN"), setOf("org.app.CAT"), setOf("https"))
        assertTrue(GuestManifest.matches(filter, "org.app.OPEN", setOf("org.app.CAT"), "https"))
        // DEFAULT is added by Android to every startActivity: it never has to be declared to match here.
        assertTrue(GuestManifest.matches(filter, "org.app.OPEN", setOf("android.intent.category.DEFAULT"), "https"))
        assertFalse(GuestManifest.matches(filter, "org.app.OTHER", emptySet(), "https"))
        assertFalse(GuestManifest.matches(filter, null, emptySet(), "https"))
        assertFalse(GuestManifest.matches(filter, "org.app.OPEN", setOf("org.app.MISSING"), "https"))
        assertFalse(GuestManifest.matches(filter, "org.app.OPEN", emptySet(), null))
        assertFalse(GuestManifest.matches(filter, "org.app.OPEN", emptySet(), "geo"))
    }

    @Test
    fun activityForSkipsOtherKinds() {
        val parsed = GuestManifest.Parsed("org.app", listOf(
            Component("receiver", "org.app.Boot", listOf(Filter(setOf("org.app.GO"), emptySet(), emptySet()))),
            Component("activity", "org.app.Go", listOf(Filter(setOf("org.app.GO"), emptySet(), emptySet()))),
        ))
        assertEquals("org.app.Go", parsed.activityFor("org.app.GO", emptySet(), null))
        assertNull(parsed.serviceFor("org.app.GO"))
    }
}

/** Links of the guest's own, and the pages it opens in a browser. */
class GuestLinkTest {
    private val view = "android.intent.action.VIEW"
    private fun rule(kind: GuestManifest.PathKind, text: String) = GuestManifest.PathRule(kind, text)
    private fun parsed(vararg filters: Pair<String, Filter>) = GuestManifest.Parsed("org.app", filters.map { Component("activity", it.first, listOf(it.second)) })

    @Test
    fun aLinkGoesToTheScreenThatAsksForItsHostNotToTheFirstWithItsScheme() {
        val app = parsed(
            "org.app.Share" to Filter(setOf(view), emptySet(), setOf("app"), hosts = setOf("share")),
            "org.app.Login" to Filter(setOf(view), emptySet(), setOf("app"), hosts = setOf("login")),
        )
        assertEquals("org.app.Login", app.linkFor("app", "login", "/done")?.className)
        assertNull(app.linkFor("app", "other", null))
        assertNull(app.linkFor("other", "login", null))
        assertNull(app.linkFor("app", null, null))
    }

    @Test
    fun aWebAddressIsTheGuestsOnlyWhenItSaysItIsItsOwn() {
        val any = Filter(setOf(view), emptySet(), setOf("http", "https"), hosts = setOf("app.org"))
        assertNull(parsed("org.app.Page" to any).linkFor("https", "app.org", "/x"))
        assertEquals("org.app.Page", parsed("org.app.Page" to any.copy(verified = true)).linkFor("https", "APP.org", "/x")?.className)
    }

    @Test
    fun hostsAndPathsAsAndroidReadsThem() {
        val filter = Filter(setOf(view), emptySet(), setOf("https"), hosts = setOf("*.app.org"),
            paths = listOf(rule(GuestManifest.PathKind.WHOLE, "/in"), rule(GuestManifest.PathKind.START, "/back/"), rule(GuestManifest.PathKind.PATTERN, "/u/.*/ok")))
        assertTrue(GuestManifest.opens(filter, "https", "www.app.org", "/in"))
        assertTrue(GuestManifest.opens(filter, "https", "www.app.org", "/back/now"))
        assertTrue(GuestManifest.opens(filter, "https", "www.app.org", "/u/me/ok"))
        assertFalse(GuestManifest.opens(filter, "https", "www.app.org", "/in/side"))
        assertFalse(GuestManifest.opens(filter, "https", "www.other.org", "/in"))
        // The dot of a pattern is any letter, unless it is written with a bar before it.
        assertFalse(GuestManifest.glob("/a\\.b").matches("/axb"))
        assertTrue(GuestManifest.glob("/a\\.b").matches("/a.b"))
        assertTrue(GuestManifest.glob("/a+b").matches("/a+b"))
    }

    @Test
    fun onlyWebPagesAreOpenedAsPages() {
        assertTrue(GuestWeb.takes(view, "https", null))
        assertTrue(GuestWeb.takes(view, "HTTP", "text/html"))
        assertFalse(GuestWeb.takes(view, "https", "video/mp4"))
        assertFalse(GuestWeb.takes(view, "geo", null))
        assertFalse(GuestWeb.takes("android.intent.action.SEND", "https", null))
    }

    @Test
    fun aPageOfTheGuestsOwnSiteDoesNotBounceBackToIt() {
        val terms = "https://app.org/terms"
        assertFalse(GuestWeb.comesBack(terms, "app.org", terms, "app.org", narrow = false))
        assertFalse(GuestWeb.comesBack("https://app.org/privacy", "app.org", terms, "app.org", narrow = false))
        assertTrue(GuestWeb.comesBack("https://app.org/signed-in", "app.org", "https://login.com/", "login.com", narrow = false))
        assertTrue(GuestWeb.comesBack("https://app.org/back", "app.org", terms, "app.org", narrow = true))
    }

    @Test
    fun aPageSaysItIsInABrowser() {
        assertEquals("Mozilla/5.0 (Linux; Android 11; C10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36",
            GuestWeb.asBrowser("Mozilla/5.0 (Linux; Android 11; C10; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/120.0 Safari/537.36"))
    }
}
