package com.headqlink.unit.guest

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * One number of an APK's manifest: the oldest Android it accepts. Android refuses to read anything at all of an APK
 * made for a newer one, so it is looked up in the file itself.
 */
internal object GuestAxml {
    private const val MIN_SDK = 0x0101020c
    private const val RESOURCE_MAP = 0x0180
    private const val START_TAG = 0x0102

    /** Null when the manifest does not say (or is not one). */
    fun minSdk(manifest: ByteArray): Int? = runCatching {
        val b = ByteBuffer.wrap(manifest).order(ByteOrder.LITTLE_ENDIAN)
        var ids = IntArray(0)
        var at = 8 // past the file's own header
        while (at + 8 <= b.limit()) {
            val type = b.getShort(at).toInt() and 0xffff
            val head = b.getShort(at + 2).toInt() and 0xffff
            val size = b.getInt(at + 4)
            if (size < 8) return null
            if (type == RESOURCE_MAP) ids = IntArray((size - head) / 4) { b.getInt(at + head + it * 4) }
            if (type == START_TAG) {
                val body = at + head
                val first = body + (b.getShort(body + 8).toInt() and 0xffff)
                val each = b.getShort(body + 10).toInt() and 0xffff
                for (i in 0 until (b.getShort(body + 12).toInt() and 0xffff)) {
                    val attribute = first + i * each
                    // name's string, then its value: kind at +15, number at +16.
                    if (ids.getOrNull(b.getInt(attribute + 4)) == MIN_SDK && b.get(attribute + 15).toInt() == 0x10) return b.getInt(attribute + 16)
                }
            }
            at += size
        }
        null
    }.getOrNull()

    /** The Android a version number is, as people call it. */
    fun androidName(sdk: Int): String = when (sdk) {
        31 -> "12"
        32 -> "12L"
        in 33..Int.MAX_VALUE -> (sdk - 20).toString()
        else -> (sdk - 19).coerceAtLeast(5).toString()
    }
}
