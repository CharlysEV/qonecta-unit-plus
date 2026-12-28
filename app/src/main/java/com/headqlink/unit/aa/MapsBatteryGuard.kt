package com.headqlink.unit.aa

import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.Settings

/**
 * The battery for Google Maps is one more sensor in our introduction to the phone, and some Android Auto boxes may close
 * the session because of it. After [MAX_FAILED] sessions in a row without a picture we introduce ourselves without it:
 * if that one works it stays off, and if it fails too the sensor was not to blame and it is offered again.
 */
object MapsBatteryGuard {
    const val MAX_FAILED = 3
    /** Android Auto works without the sensor and did not with it. */
    const val REFUSED = MAX_FAILED + 1

    /** Whether the current session was offered the sensor; null until we have introduced ourselves. */
    @Volatile
    private var offered: Boolean? = null

    fun mayOffer(state: Int): Boolean = state < MAX_FAILED

    /** What to remember after a session. Below [MAX_FAILED] it counts the failed ones. */
    fun next(state: Int, offered: Boolean, picture: Boolean): Int = when {
        offered -> if (picture) 0 else (state + 1).coerceAtMost(MAX_FAILED)
        state == MAX_FAILED -> if (picture) REFUSED else 0
        else -> state
    }

    fun onIntroduced(offered: Boolean) {
        this.offered = offered
    }

    fun onSessionEnded(settings: Settings, picture: Boolean) {
        val wasOffered = offered ?: return
        offered = null
        if (!settings.mapsBatteryEnabled) return
        val before = settings.mapsBatteryFailed
        val after = next(before, wasOffered, picture)
        if (after == before) return
        settings.mapsBatteryFailed = after
        AppLog.i("[QU-Energy] session ended (sensor offered=$wasOffered, picture=$picture): state $before -> $after")
    }
}
