package com.headqlink.unit.extended

/**
 * Máquina de estados pura para sincronizar los márgenes de Android Auto (`UpdateUiConfigRequest`).
 * Portada de Qonecta+ (`AaPassthroughSource.sendMargins` y `marginsForNewAa`):
 * - Sin `TransportStarted` o sin primera imagen de la sesión actual, los márgenes quedan pendientes.
 * - Cada generación de transporte arranca con los márgenes simétricos del ServiceDiscovery (`baseline`).
 * - Sin confirmación (`UpdateUiConfigReply`) a tiempo, se reintenta hasta [maxTries] veces.
 * - Nunca se repiten márgenes idénticos dentro de la misma generación para evitar parpadeos de AA.
 */
class MarginsSync(
    private val sendInFullscreen: Boolean,
    private val maxTries: Int,
) {
    data class Link(
        val generation: Int,
        val transportStarted: Boolean,
        val videoSeen: Boolean,
        val baseline: AaMargins?,
    )

    sealed class Decision {
        object None : Decision()
        object Wait : Decision()
        data class Send(val margins: AaMargins, val seq: Int, val attempt: Int) : Decision()
        data class GiveUp(val margins: AaMargins) : Decision()
    }

    enum class Status {
        IDLE,
        PENDING_TRANSPORT,
        PENDING_VIDEO,
        AS_NEGOTIATED,
        SENT,
        CONFIRMED,
        GAVE_UP,
    }

    var desired: AaMargins? = null
        private set

    var generation = NO_GENERATION
        private set

    var sent: AaMargins? = null
        private set

    var attempt = 0
        private set

    private var transportUp = false
    private var videoSeen = false
    private var baseline: AaMargins? = null
    private var confirmed = false
    private var gaveUp = false
    private var seq = 0

    val status: Status
        get() = when {
            desired == null -> Status.IDLE
            !transportUp -> Status.PENDING_TRANSPORT
            !videoSeen -> Status.PENDING_VIDEO
            sent == null -> Status.AS_NEGOTIATED
            confirmed -> Status.CONFIRMED
            gaveUp -> Status.GAVE_UP
            else -> Status.SENT
        }

    fun want(margins: AaMargins, link: Link): Decision {
        desired = margins
        return update(link)
    }

    fun update(link: Link): Decision {
        if (!link.transportStarted) {
            onDisconnected()
            return if (desired == null) Decision.None else Decision.Wait
        }
        if (link.generation != generation) {
            generation = link.generation
            baseline = link.baseline
            videoSeen = false
            sent = null
            confirmed = false
            gaveUp = false
            attempt = 0
            seq++
        }
        transportUp = true
        if (link.videoSeen) videoSeen = true
        val want = desired ?: return Decision.None
        if (!videoSeen) return Decision.Wait
        if (want == sent) return Decision.None
        if (sent == null && !sendInFullscreen && want == baseline) return Decision.None
        return startSend(want)
    }

    fun onAck(): Boolean {
        if (sent == null || confirmed || !transportUp) return false
        confirmed = true
        gaveUp = false
        return true
    }

    fun onTimeout(seq: Int, link: Link): Decision {
        if (seq != this.seq) return Decision.None
        if (!link.transportStarted || link.generation != generation) return update(link)
        val margins = sent ?: return Decision.None
        if (confirmed || gaveUp) return Decision.None
        if (attempt + 1 >= maxTries) {
            gaveUp = true
            return Decision.GiveUp(margins)
        }
        attempt++
        this.seq++
        return Decision.Send(margins, this.seq, attempt)
    }

    fun onDisconnected() {
        if (!transportUp) return
        transportUp = false
        seq++
    }

    private fun startSend(margins: AaMargins): Decision {
        sent = margins
        confirmed = false
        gaveUp = false
        attempt = 0
        seq++
        return Decision.Send(margins, seq, 0)
    }

    companion object {
        const val NO_GENERATION = -1
    }
}
