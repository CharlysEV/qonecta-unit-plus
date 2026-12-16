package com.headqlink.unit.extended.plus

/**
 * Which of our own panel's players (the Web tab, TV) is open, so that Android Auto can tell «my own
 * video took the sound» from «the car's radio took it» (#191).
 *
 * Both reach Android Auto as the same permanent focus loss. For the radio the phone must stay quiet
 * until the driver asks for it; for a video of ours the phone has to be told when the sound is free
 * again, or its music plays on with no channel.
 */
object PanelMediaFocus {
    private val open = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    fun set(player: String, isOpen: Boolean) {
        if (isOpen) open.add(player) else open.remove(player)
    }

    fun anyOpen(): Boolean = open.isNotEmpty()

    /** What to do on each look while waiting for our own player to finish. */
    enum class Step { WAIT, GIVE_BACK, STOP }

    /**
     * @param quietLooks consecutive looks with nothing sounding in the car.
     * @param heardLooks looks that did hear something. The car's radio may not show up as sound at all,
     *                   so silence alone never counts: our player must have been heard first.
     * @param appInFront our screen is showing: with another app in front (the car's radio) the sound
     *                   is no longer ours to hand out.
     */
    fun step(quietLooks: Int, heardLooks: Int, appInFront: Boolean, inCall: Boolean, lostMs: Long): Step = when {
        lostMs > MAX_WAIT_MS || !appInFront -> Step.STOP
        inCall -> Step.WAIT
        quietLooks >= QUIET_LOOKS && heardLooks >= HEARD_LOOKS -> Step.GIVE_BACK
        else -> Step.WAIT
    }

    const val LOOK_MS = 1_000L
    /** Pauses between two videos or a buffering gap must not count as «finished». */
    const val QUIET_LOOKS = 4
    const val HEARD_LOOKS = 2
    const val MAX_WAIT_MS = 3 * 60 * 60_000L
}
