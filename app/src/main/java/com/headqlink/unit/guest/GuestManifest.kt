package com.headqlink.unit.guest

import org.xmlpull.v1.XmlPullParser

/**
 * The part of a guest APK's manifest that `PackageManager.getPackageArchiveInfo` does not give: which
 * screen opens the app and which intents each component answers.
 */
object GuestManifest {
    const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    private const val ACTION_VIEW = "android.intent.action.VIEW"
    private const val ACTION_MAIN = "android.intent.action.MAIN"
    private const val CATEGORY_LAUNCHER = "android.intent.category.LAUNCHER"
    private const val CATEGORY_LEANBACK = "android.intent.category.LEANBACK_LAUNCHER"
    private const val CATEGORY_DEFAULT = "android.intent.category.DEFAULT"

    /** How a `<data>` asks for the path of a link. */
    enum class PathKind { WHOLE, START, PATTERN }
    data class PathRule(val kind: PathKind, val text: String)

    /** [verified]: `autoVerify`, the app says those web addresses are its own (and the system then opens them with it). */
    data class Filter(
        val actions: Set<String>, val categories: Set<String>, val schemes: Set<String>,
        val hosts: Set<String> = emptySet(), val paths: List<PathRule> = emptyList(), val verified: Boolean = false,
    )

    /** [kind]: activity, service, receiver or provider. [className]: the class that really runs (an alias gives its target). */
    data class Component(val kind: String, val className: String, val filters: List<Filter>)

    /** [libraries]: the system's optional code it asks for (`uses-library`). */
    data class Parsed(val pkg: String, val components: List<Component>, val libraries: List<String> = emptyList()) {
        /** The screen a launcher would open: MAIN + LAUNCHER, else MAIN alone, else the first screen. */
        fun launcher(): String? {
            val screens = components.filter { it.kind == "activity" }
            fun withMain(category: String?) = screens.firstOrNull { c ->
                c.filters.any { ACTION_MAIN in it.actions && (category == null || category in it.categories) }
            }
            return (withMain(CATEGORY_LAUNCHER) ?: withMain(CATEGORY_LEANBACK) ?: withMain(null) ?: screens.firstOrNull())?.className
        }

        /** The screen that answers an intent sent inside the app without naming a class. */
        fun activityFor(action: String?, categories: Set<String>, scheme: String?): String? =
            components.firstOrNull { c -> c.kind == "activity" && c.filters.any { matches(it, action, categories, scheme) } }?.className

        /**
         * The screen that opens a link, as the system would choose it with the app installed. For a web address, only
         * one the app says is its own: any other is for a browser.
         */
        fun linkFor(scheme: String, host: String?, path: String?): Link? {
            val web = scheme == "http" || scheme == "https"
            for (c in components) if (c.kind == "activity") for (f in c.filters)
                if (ACTION_VIEW in f.actions && (f.verified || !web) && opens(f, scheme, host, path)) return Link(c.className, f.paths.isNotEmpty())
            return null
        }

        /** Every component of one kind that answers an intent sent inside the app without naming a class. */
        fun all(kind: String, action: String?, categories: Set<String>, scheme: String?): List<String> =
            components.filter { c -> c.kind == kind && c.filters.any { matches(it, action, categories, scheme) } }.map { it.className }.distinct()

        fun serviceFor(action: String?): String? =
            components.firstOrNull { c -> c.kind == "service" && c.filters.any { action != null && action in it.actions } }?.className
    }

    /** [narrow]: it asks for a certain path, not for the whole site. */
    data class Link(val className: String, val narrow: Boolean)

    /** Pure: whether a filter's `<data>` takes a link. */
    fun opens(filter: Filter, scheme: String, host: String?, path: String?): Boolean {
        if (scheme !in filter.schemes) return false
        if (filter.hosts.isEmpty()) return true
        val at = host?.lowercase() ?: return false
        if (filter.hosts.none { h -> if (h.startsWith("*")) at.endsWith(h.drop(1).lowercase()) else h.equals(at, ignoreCase = true) }) return false
        return filter.paths.isEmpty() || filter.paths.any { r ->
            val p = path.orEmpty()
            when (r.kind) {
                PathKind.WHOLE -> p == r.text
                PathKind.START -> p.startsWith(r.text)
                PathKind.PATTERN -> glob(r.text).matches(p)
            }
        }
    }

    /** Pure: Android's `pathPattern` ("." any letter, "*" as many as there are of the one before, "\\" as it is written). */
    fun glob(pattern: String): Regex = Regex(buildString {
        var i = 0
        while (i < pattern.length) {
            when (val c = pattern[i]) {
                '.', '*' -> append(c)
                '\\' -> if (i + 1 < pattern.length) append(Regex.escape(pattern[++i].toString()))
                else -> append(Regex.escape(c.toString()))
            }
            i++
        }
    })

    /** Pure: Android's short forms of a class name in a manifest (".Main", "Main") against the package. */
    fun resolveName(pkg: String, raw: String): String = when {
        raw.isEmpty() -> raw
        raw.startsWith(".") -> pkg + raw
        '.' !in raw -> "$pkg.$raw"
        else -> raw
    }

    /** Pure: the subset of Android's intent matching that apps use for their own screens. */
    fun matches(filter: Filter, action: String?, categories: Set<String>, scheme: String?): Boolean {
        if (action == null || action !in filter.actions) return false
        if (!filter.categories.containsAll(categories - CATEGORY_DEFAULT)) return false
        return if (scheme == null) filter.schemes.isEmpty() else scheme in filter.schemes
    }

    /** [text]: what a value written as a resource ("@123") really says; the address Facebook's login comes back to is one. */
    fun parse(parser: XmlPullParser, text: (String) -> String? = { it }): Parsed {
        var pkg = ""
        val components = ArrayList<Component>()
        val libraries = ArrayList<String>()
        var kind: String? = null
        var className = ""
        var filters = ArrayList<Filter>()
        var actions: MutableSet<String>? = null
        var categories: MutableSet<String>? = null
        var schemes: MutableSet<String>? = null
        val hosts = HashSet<String>()
        val paths = ArrayList<PathRule>()
        var verified = false
        fun value(name: String): String? = parser.getAttributeValue(ANDROID_NS, name)?.let(text)?.takeIf { it.isNotEmpty() }
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "manifest" -> pkg = parser.getAttributeValue(null, "package").orEmpty()
                    "activity", "activity-alias", "service", "receiver", "provider" -> {
                        val target = parser.getAttributeValue(ANDROID_NS, "targetActivity")
                        val name = target ?: parser.getAttributeValue(ANDROID_NS, "name").orEmpty()
                        kind = if (parser.name == "activity-alias") "activity" else parser.name
                        className = resolveName(pkg, name)
                        filters = ArrayList()
                    }
                    "uses-library" -> parser.getAttributeValue(ANDROID_NS, "name")?.let { libraries.add(it) }
                    "intent-filter" -> if (kind != null) {
                        actions = HashSet(); categories = HashSet(); schemes = HashSet()
                        hosts.clear(); paths.clear()
                        verified = parser.getAttributeValue(ANDROID_NS, "autoVerify").let { it == "true" || it == "-1" }
                    }
                    "action" -> parser.getAttributeValue(ANDROID_NS, "name")?.let { actions?.add(it) }
                    "category" -> parser.getAttributeValue(ANDROID_NS, "name")?.let { categories?.add(it) }
                    "data" -> if (schemes != null) {
                        value("scheme")?.let { schemes?.add(it) }
                        value("host")?.let { hosts.add(it) }
                        value("path")?.let { paths.add(PathRule(PathKind.WHOLE, it)) }
                        value("pathPrefix")?.let { paths.add(PathRule(PathKind.START, it)) }
                        value("pathPattern")?.let { paths.add(PathRule(PathKind.PATTERN, it)) }
                    }
                }
                XmlPullParser.END_TAG -> when (parser.name) {
                    "intent-filter" -> {
                        val a = actions
                        if (a != null) filters.add(Filter(a, categories.orEmpty(), schemes.orEmpty(), hosts.toSet(), paths.toList(), verified))
                        actions = null; categories = null; schemes = null
                    }
                    "activity", "activity-alias", "service", "receiver", "provider" -> {
                        val k = kind
                        if (k != null && className.isNotEmpty()) components.add(Component(k, className, filters))
                        kind = null
                    }
                }
            }
            event = parser.next()
        }
        return Parsed(pkg, components, libraries)
    }
}
