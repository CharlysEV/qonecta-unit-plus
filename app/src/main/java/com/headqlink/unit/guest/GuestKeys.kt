package com.headqlink.unit.guest

/**
 * Android keeps an app's secret keys by uid and name, and a guest shares Unit+'s uid: two that use the same name
 * (most do: it is the one Google's library gives) would break each other's. Each guest's go under its own name.
 */
internal object GuestKeys {
    const val SERVICE = "android.security.keystore"
    private val KINDS = listOf("USRPKEY_", "USRSKEY_", "USRCERT_", "CACERT_")

    /** Pure: the name a guest's key really has. */
    fun name(pkg: String, asked: String): String {
        val kind = KINDS.firstOrNull { asked.startsWith(it) } ?: return asked
        return "$kind$pkg/${asked.removePrefix(kind)}"
    }

    fun rename(pkg: String, args: Array<Any?>) {
        val i = args.indexOfFirst { it is String }
        if (i >= 0) args[i] = name(pkg, args[i] as String)
    }
}
