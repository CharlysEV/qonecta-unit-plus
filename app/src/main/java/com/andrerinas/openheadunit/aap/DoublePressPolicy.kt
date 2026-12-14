package com.andrerinas.openheadunit.aap

/**
 * Tells a double press of one steering-wheel key (forum #180: double click of the scroll wheel for
 * the voice assistant) from a single press, without losing the single press or a long press.
 *
 * Only the key the user picked as the double-press trigger goes through here, so every other key
 * keeps reaching the phone with no delay at all. For that one key a single press reaches the phone
 * [WINDOW_MS] after it is released, as a press and a release; a key held longer than [WINDOW_MS] is
 * forwarded as soon as that is known, so long presses keep working.
 *
 * Pure: the caller keeps the [State], feeds it the deduplicated key edges and calls [onTimer] at
 * [Result.timerAt]. Times are any monotonic millisecond clock.
 */
object DoublePressPolicy {

    /** Gap allowed between the two presses, and how long a first press may be held. */
    const val WINDOW_MS = 320L

    /**
     * Duplicate window [KeyDebouncePolicy] uses for this key instead of its 300 ms, which would drop
     * the second press of a double press that comes with no downTime. One press reaching us by
     * several routes arrives well inside it; two human presses do not.
     */
    const val DEDUP_WINDOW_MS = 90L

    enum class Phase { IDLE, FIRST_HELD, WAITING_SECOND, SECOND_HELD, PASSTHROUGH_HELD }

    /** What reaches the phone: the key's own press or release, or the double-press action. */
    enum class Output { PRESS, RELEASE, DOUBLE }

    data class State(val phase: Phase = Phase.IDLE, val deadline: Long = 0L)

    data class Result(
        val state: State,
        val emit: List<Output> = emptyList(),
        /** When [onTimer] must run next, or null for no timer. */
        val timerAt: Long? = null,
    )

    fun onEdge(state: State, isPress: Boolean, now: Long): Result = when (state.phase) {
        Phase.IDLE ->
            if (isPress) firstPress(now) else Result(state) // stray release: nothing held
        Phase.FIRST_HELD ->
            if (isPress) Result(state, timerAt = state.deadline) // repeat of the held press
            else Result(State(Phase.WAITING_SECOND, now + WINDOW_MS), timerAt = now + WINDOW_MS)
        Phase.WAITING_SECOND ->
            when {
                !isPress -> Result(state, timerAt = state.deadline)
                now <= state.deadline -> Result(State(Phase.SECOND_HELD), listOf(Output.DOUBLE))
                else -> {
                    // The timer was late: the first tap was a single press, this is a new one.
                    val next = firstPress(now)
                    next.copy(emit = listOf(Output.PRESS, Output.RELEASE))
                }
            }
        Phase.SECOND_HELD ->
            if (isPress) Result(state) else Result(State())
        Phase.PASSTHROUGH_HELD ->
            if (isPress) Result(state) else Result(State(), listOf(Output.RELEASE))
    }

    fun onTimer(state: State, now: Long): Result = when (state.phase) {
        Phase.FIRST_HELD ->
            if (now < state.deadline) Result(state, timerAt = state.deadline)
            else Result(State(Phase.PASSTHROUGH_HELD), listOf(Output.PRESS)) // long press
        Phase.WAITING_SECOND ->
            if (now < state.deadline) Result(state, timerAt = state.deadline)
            else Result(State(), listOf(Output.PRESS, Output.RELEASE)) // single press
        else -> Result(state)
    }

    private fun firstPress(now: Long) =
        Result(State(Phase.FIRST_HELD, now + WINDOW_MS), timerAt = now + WINDOW_MS)
}
