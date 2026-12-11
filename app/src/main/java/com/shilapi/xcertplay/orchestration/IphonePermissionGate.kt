package com.shilapi.xcertplay.orchestration

/**
 * Android's "allow access to iPhone?" dialog, asked once per iPhone and answered only by the user.
 *
 * A wired iPhone is asked for permission, switched to its CarPlay configuration and then comes
 * back as a new USB device, which has to be asked again. On the way, the system can answer "no"
 * for a dialog nobody refused: the one for the iPhone as it was before it reconnected (closed
 * because that device is gone), or a second dialog for the same iPhone. Taking those as the
 * user's "no" stopped CarPlay with "permission was denied" while the next dialog was already up,
 * and the screen went round between the two (forum #158–161).
 */
internal object IphonePermissionGate {

    /** Whether to show the dialog for [device], given the one [pending] an answer (device names). */
    fun shouldAsk(pending: String?, device: String): Boolean = pending != device

    enum class Denial { USER, STALE }

    /**
     * What a "no" for [device] means. It is the user's only when it is for the iPhone whose
     * dialog is up ([pending]), that iPhone is still plugged in, permission is still missing and
     * CarPlay is still waiting for it ([waiting]).
     */
    fun denial(pending: String?, device: String, attached: Boolean, hasPermission: Boolean, waiting: Boolean): Denial =
        if (waiting && attached && !hasPermission && pending == device) Denial.USER else Denial.STALE
}
