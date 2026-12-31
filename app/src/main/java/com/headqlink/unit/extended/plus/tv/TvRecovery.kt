package com.headqlink.unit.extended.plus.tv

/**
 * What to do when a channel fails, decided apart from the player so it can be proved. A channel is given up only after
 * trying what usually fixes it: waiting and reconnecting, presenting as another player, opening it as another format, and
 * the channel's other links.
 */
class TvRecovery(private val links: List<Link>) {

    /** [formats]: ways to open it, the likeliest first (null: let the player look). [agents]: how many identities there are to try. */
    class Link(val formats: List<String?>, val agents: Int)

    enum class Problem {
        /** Paused beyond what the channel keeps. */
        LEFT_BEHIND,
        /** What came is not what was expected. */
        FORMAT,
        /** 401, 403, 406…: the server does not want to. */
        REFUSED,
        /** 404, 410. */
        GONE,
        NETWORK,
        /** The car cannot decode it. */
        DECODER,
        DRM,
        /** The server closed a live channel. */
        CLOSED,
        /** No picture for a long while and no error. */
        STALLED,
    }

    sealed class Step {
        object BackToLive : Step()
        data class Try(val link: Int, val format: Int, val agent: Int, val delayMs: Long, val reconnecting: Boolean) : Step()
        data class GiveUp(val problem: Problem) : Step()
    }

    var link = 0
        private set
    var format = 0
        private set
    var agent = 0
        private set
    private var retries = 0
    private var decoderRetries = 0
    private var played = false
    private var worst: Problem? = null

    /** The channel has been playing well for a while: past troubles no longer count. */
    fun onPlayingWell() {
        played = true
        retries = 0
        decoderRetries = 0
    }

    fun onPictureShown() {
        played = true
    }

    /** The user picks another link by hand. */
    fun choose(index: Int) {
        reset(index.coerceIn(0, links.size - 1))
        worst = null
    }

    private fun reset(index: Int) {
        link = index
        format = 0
        agent = 0
        retries = 0
        decoderRetries = 0
        played = false
    }

    private fun again(delayMs: Long, reconnecting: Boolean) = Step.Try(link, format, agent, delayMs, reconnecting)

    fun on(problem: Problem): Step {
        val here = links[link]
        when (problem) {
            Problem.LEFT_BEHIND -> return Step.BackToLive
            Problem.FORMAT -> if (!played) {
                if (format + 1 < here.formats.size) {
                    format++
                    return again(0, false)
                }
            } else if (retries < WAITS_PLAYING.size) {
                return again(WAITS_PLAYING[retries++], true) // a damaged moment in the broadcast
            }
            Problem.REFUSED -> if (!played && agent + 1 < here.agents) {
                agent++
                return again(300, false)
            } else if (played && retries < 4) {
                return again(WAITS_PLAYING[retries++], true) // an address that expired: asking again gives a new one
            }
            Problem.GONE -> if (played && retries < 4) return again(WAITS_PLAYING[retries++], true)
            Problem.NETWORK, Problem.CLOSED, Problem.STALLED -> {
                val waits = if (played) WAITS_PLAYING else WAITS_OPENING
                if (retries < waits.size) return again(waits[retries++], played)
            }
            Problem.DECODER -> if (decoderRetries < 1) {
                decoderRetries++
                return again(500, played)
            }
            Problem.DRM -> Unit
        }
        // The first real reason is the one worth telling: the spare links usually fail for duller ones.
        if (worst == null) worst = problem
        if (link + 1 < links.size) {
            reset(link + 1)
            return again(0, false)
        }
        return Step.GiveUp(worst ?: problem)
    }

    companion object {
        val WAITS_OPENING = longArrayOf(800, 2_000)
        /** About three minutes: a tunnel, a garage, a phone changing cell. */
        val WAITS_PLAYING = longArrayOf(300, 1_000, 2_000, 4_000, 6_000, 8_000, 10_000, 15_000, 15_000, 20_000, 20_000, 30_000, 30_000)
    }
}
