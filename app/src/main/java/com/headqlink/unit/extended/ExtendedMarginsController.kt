package com.headqlink.unit.extended

import android.os.Handler
import android.os.Looper
import com.andrerinas.openheadunit.connection.CommManager
import com.andrerinas.openheadunit.decoder.VideoDecoder
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.HeadUnitScreenConfig

/**
 * Envía los márgenes por lado a Android Auto (`UpdateUiConfigRequest`, SOLO `margins` y nunca
 * `content_insets`) y confirma su aplicación con `UpdateUiConfigReply`.
 */
object ExtendedMarginsController {
    const val MARGIN_ACK_MS = 2500L
    const val MARGIN_TRIES = 4
    const val SEND_IN_FULLSCREEN = false
    private const val SAFETY_TICK_MS = 1000L

    interface Listener {
        fun onMarginsConfirmed(margins: AaMargins)
    }

    var listener: Listener? = null

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val sync = MarginsSync(SEND_IN_FULLSCREEN, MARGIN_TRIES)
    private var comm: CommManager? = null
    private var decoder: VideoDecoder? = null
    private var hooked: CommManager? = null
    private var label = ""
    private var lastLog = ""
    private var ticking = false

    val status: MarginsSync.Status
        get() = sync.status

    fun bind(commManager: CommManager, videoDecoder: VideoDecoder) {
        comm = commManager
        decoder = videoDecoder
        hookReply(commManager)
    }

    fun want(margins: AaMargins, label: String, reason: String) = onMain {
        this.label = label
        execute(sync.want(margins, link()), reason)
    }

    fun onTransportStarted() = onMain { execute(sync.update(link()), "transporte") }

    fun onDisconnected() = onMain {
        sync.onDisconnected()
        log("desconexión")
    }

    fun onFirstFrame() = onMain { execute(sync.update(link()), "primera imagen") }

    fun hookReply(commManager: CommManager) {
        if (hooked === commManager) return
        hooked = commManager
        val previous = commManager.onUpdateUiConfigReplyReceived
        commManager.onUpdateUiConfigReplyReceived = {
            AppLog.i("[QU-Margins] UpdateUiConfig reply received")
            main.post { onReply() }
            previous?.invoke()
        }
    }

    private fun onReply() {
        if (!sync.onAck()) return
        val margins = sync.sent ?: return
        log("respuesta de AA")
        listener?.onMarginsConfirmed(margins)
    }

    private fun onTimeout(seq: Int) {
        execute(sync.onTimeout(seq, link()), "sin respuesta en $MARGIN_ACK_MS ms")
    }

    private fun execute(decision: MarginsSync.Decision, reason: String) {
        if (decision is MarginsSync.Decision.Send) {
            val m = decision.margins
            comm?.sendUpdateUiConfigRequest(m.left, m.top, m.right, m.bottom)
            val seq = decision.seq
            main.postDelayed({ onTimeout(seq) }, MARGIN_ACK_MS)
        }
        log(reason)
        scheduleTick()
    }

    private fun link(): MarginsSync.Link {
        val cm = comm
        val started = cm?.connectionState?.value is CommManager.ConnectionState.TransportStarted
        val frames = decoder?.framesRenderedThisSession ?: 0L
        return MarginsSync.Link(
            generation = cm?.transportGeneration ?: MarginsSync.NO_GENERATION,
            transportStarted = started,
            videoSeen = started && frames > 0L,
            baseline = if (started) symmetricMargins() else null,
        )
    }

    private fun symmetricMargins() = AaMargins(
        HeadUnitScreenConfig.getLeftMargin(),
        HeadUnitScreenConfig.getTopMargin(),
        HeadUnitScreenConfig.getRightMargin(),
        HeadUnitScreenConfig.getBottomMargin(),
    )

    private val tick = Runnable {
        ticking = false
        execute(sync.update(link()), "red de seguridad")
    }

    private fun scheduleTick() {
        if (ticking) return
        val st = sync.status
        if (st != MarginsSync.Status.PENDING_TRANSPORT && st != MarginsSync.Status.PENDING_VIDEO) return
        if (comm?.isConnected != true) return
        ticking = true
        main.postDelayed(tick, SAFETY_TICK_MS)
    }

    private fun log(reason: String) {
        val margins = sync.desired ?: return
        val st = sync.status
        val text = when (st) {
            MarginsSync.Status.IDLE -> "sin márgenes"
            MarginsSync.Status.PENDING_TRANSPORT -> "pendiente (sin transporte)"
            MarginsSync.Status.PENDING_VIDEO -> "pendiente (sin imagen)"
            MarginsSync.Status.AS_NEGOTIATED -> "los del ServiceDiscovery"
            MarginsSync.Status.SENT -> if (sync.attempt == 0) "enviado" else "enviado · intento ${sync.attempt + 1}"
            MarginsSync.Status.CONFIRMED -> "confirmado"
            MarginsSync.Status.GAVE_UP -> "sin confirmar tras $MARGIN_TRIES"
        }
        val key = "$label|$margins|$text"
        if (key == lastLog) return
        lastLog = key
        val line = "[QU-Margins] $label · $margins · $text [$reason]"
        if (st == MarginsSync.Status.GAVE_UP || (st == MarginsSync.Status.SENT && sync.attempt > 0)) {
            AppLog.w(line)
        } else {
            AppLog.i(line)
        }
    }

    private inline fun onMain(crossinline block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post { block() }
    }
}
