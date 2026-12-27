package com.headqlink.unit.companion

/** Colours of the «support the project» heart, and its two addresses. */
object SupportLook {
    // Through qonecta.app, which sends on to Ko-fi or PayPal and only adds one to the day's count for this app.
    const val KOFI_URL = "https://qonecta.app/aportar/kofi?de=companion"
    const val PAYPAL_URL = "https://qonecta.app/aportar/paypal?de=companion"

    val heart: Int get() = if (CompanionLook.c.light) 0xFFD6294B.toInt() else 0xFFFF6B81.toInt()
    val text: Int get() = if (CompanionLook.c.light) 0xFFA3142F.toInt() else 0xFFFFC2CB.toInt()

    fun fill(color: Int): Int = (color and 0x00FFFFFF) or 0x2B000000
    fun stroke(color: Int): Int = (color and 0x00FFFFFF) or 0x73000000
}
