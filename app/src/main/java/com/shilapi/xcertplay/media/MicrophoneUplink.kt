package com.shilapi.xcertplay.media

import android.media.AudioFormat as AndroidAudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.shilapi.xcertplay.airplay.AudioCodecKind
import com.shilapi.xcertplay.airplay.MicrophoneConfig
import com.shilapi.xcertplay.airplay.MicrophoneCounters
import com.shilapi.xcertplay.airplay.MicrophonePacketizer
import com.shilapi.xcertplay.airplay.toHexString
import com.andrerinas.openheadunit.decoder.MicOpenGuard
import com.andrerinas.openheadunit.utils.AppLog
import java.io.Closeable
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Captures one PCM microphone stream and sends it back to the phone as sealed CarPlay RTP.
 *
 * The recorder runs only while the matching audio stream is active, so callers start this after
 * the first downlink audio packet and close it on stream teardown.
 */
internal class MicrophoneUplink(
    private val config: MicrophoneConfig,
    private val enabled: Boolean = false,
    /** What the speakers play of this call; with it, its echo is taken out of the microphone. */
    private val echoReference: EchoReference? = null,
) : Closeable {
    private val running = AtomicBoolean(false)
    private val firstPacketLogged = AtomicBoolean(false)
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var socket: DatagramSocket? = null
    @Volatile private var opusEncoder: OpusEncoder? = null
    @Volatile private var echoPath: CallEchoPath? = null
    private var thread: Thread? = null
    private var sourceIndex = 0
    private var packetsSent = 0

    /** To the app log too: without it a report cannot say whether the car mic was heard. */
    private fun note(message: String) {
        Log.i(TAG, message)
        runCatching { AppLog.i("[CarPlayMic] $message") }
    }

    fun start(): Boolean {
        if (!enabled) {
            // Qonecta Unit safety invariant (Leapmotor C10):
            // Keep AudioRecord uplink OFF unless explicitly opted in via lab setting + permission.
            note("microphone uplink disabled (using phone/BT mic)")
            return false
        }
        return startWithVoiceCommunication()
    }

    private fun startWithVoiceCommunication(): Boolean {
        if (!running.compareAndSet(false, true)) return true

        MicOpenGuard.blockedReason()?.let {
            note("microphone not opened: $it")
            running.set(false)
            return false
        }
        val channelMask = if (config.channels >= 2) {
            AndroidAudioFormat.CHANNEL_IN_STEREO
        } else {
            AndroidAudioFormat.CHANNEL_IN_MONO
        }
        val minBuffer = AudioRecord.getMinBufferSize(
            config.sampleRate,
            channelMask,
            AndroidAudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) {
            note("microphone unavailable rate=${config.sampleRate} channels=${config.channels}")
            running.set(false)
            return false
        }

        // Qualcomm msmnile / Leapmotor C10 override (CPC200-CCPA): use VOICE_COMMUNICATION (7)
        // for CarPlay mic capture so Qualcomm HAL routes the cabin mic cleanly. If that input only
        // gives silence, capture() moves on to the next one in MicSourcePolicy.SOURCES.
        val nextEncoder = if (config.codec == AudioCodecKind.OPUS) {
            OpusEncoder(config.bitrate ?: 48_000).takeIf { it.available }
        } else {
            null
        }
        if (config.codec == AudioCodecKind.OPUS && nextEncoder == null) {
            note("microphone Opus encoder is unavailable")
            running.set(false)
            return false
        }
        val openingNs = System.nanoTime()
        val nextRecorder = createRecorder(MicSourcePolicy.SOURCES[sourceIndex])
        if (nextRecorder == null) {
            noteOpened(false, openingNs)
            nextEncoder?.close()
            running.set(false)
            return false
        }

        val nextSocket = try {
            DatagramSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(InetAddress.getByName("::"), 0))
            }
        } catch (error: Exception) {
            note("microphone socket creation failed: ${error.javaClass.simpleName}")
            nextRecorder.release()
            nextEncoder?.close()
            running.set(false)
            return false
        }

        recorder = nextRecorder
        socket = nextSocket
        opusEncoder = nextEncoder
        return try {
            echoPath = CallEchoPath.create(
                echoReference, config.audioType, config.sampleRate, config.channels, config.frameBytes, ::note,
            )?.also { it.attach(nextRecorder.audioSessionId) }
            nextRecorder.startRecording()
            noteOpened(nextRecorder.recordingState == AudioRecord.RECORDSTATE_RECORDING, openingNs)
            thread = Thread({ capture(nextRecorder, nextSocket) }, "carplay-mic").apply {
                isDaemon = true
                start()
            }
            note(
                "microphone uplink started type=${config.audioType} " +
                    "rate=${config.sampleRate} channels=${config.channels} " +
                    "frameMs=${config.frameMillis} codec=${config.codec} port=${config.port} " +
                    "source=${MicSourcePolicy.SOURCES[sourceIndex]}",
            )
            true
        } catch (error: Exception) {
            note("microphone recording failed: ${error.javaClass.simpleName}")
            noteOpened(false, openingNs)
            release()
            false
        }
    }

    private fun noteOpened(ok: Boolean, sinceNs: Long) {
        MicOpenGuard.opened(ok, (System.nanoTime() - sinceNs) / 1_000_000L)?.let(::note)
    }

    private fun createRecorder(source: Int): AudioRecord? {
        val channelMask = if (config.channels >= 2) {
            AndroidAudioFormat.CHANNEL_IN_STEREO
        } else {
            AndroidAudioFormat.CHANNEL_IN_MONO
        }
        val encoding = AndroidAudioFormat.ENCODING_PCM_16BIT
        return try {
            val minBuffer = AudioRecord.getMinBufferSize(config.sampleRate, channelMask, encoding)
            val created = AudioRecord.Builder()
                .setAudioSource(source)
                .setAudioFormat(
                    AndroidAudioFormat.Builder()
                        .setEncoding(encoding)
                        .setSampleRate(config.sampleRate)
                        .setChannelMask(channelMask)
                        .build(),
                )
                .setBufferSizeInBytes(maxOf(minBuffer * 2, config.frameBytes * 4))
                .build()
            if (created.state == AudioRecord.STATE_INITIALIZED) {
                created
            } else {
                note("microphone recorder failed to initialize source=$source")
                created.release()
                null
            }
        } catch (error: Exception) {
            note("microphone recorder creation failed source=$source: ${error.javaClass.simpleName}")
            null
        }
    }

    /** Swaps to the next microphone input; null when there is none left or the uplink is closing. */
    private fun switchToNextSource(silent: AudioRecord): AudioRecord? {
        while (running.get()) {
            // A car whose audio service struggles is left alone: no more inputs are tried.
            if (MicOpenGuard.blockedReason() != null) return null
            val next = MicSourcePolicy.next(sourceIndex) ?: return null
            sourceIndex = next
            val source = MicSourcePolicy.SOURCES[next]
            val openingNs = System.nanoTime()
            val created = createRecorder(source)
            if (created == null) {
                noteOpened(false, openingNs)
                return null
            }
            val started = runCatching {
                echoPath?.attach(created.audioSessionId)
                created.startRecording()
                created.recordingState == AudioRecord.RECORDSTATE_RECORDING
            }.getOrDefault(false)
            noteOpened(started, openingNs)
            val adopted = started && synchronized(this) {
                if (running.get() && recorder === silent) {
                    recorder = created
                    true
                } else {
                    false
                }
            }
            if (!adopted) {
                runCatching { created.release() }
                continue
            }
            runCatching { silent.stop() }
            runCatching { silent.release() }
            note("microphone only gave silence; trying source=$source")
            return created
        }
        return null
    }

    private fun clientSilenced(recorder: AudioRecord): String =
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            runCatching { recorder.activeRecordingConfiguration?.isClientSilenced?.toString() }.getOrNull() ?: "?"
        } else {
            "?"
        }

    private fun capture(firstRecorder: AudioRecord, socket: DatagramSocket) {
        var recorder = firstRecorder
        val policy = MicSourcePolicy()
        var windowPeak = 0
        var windowFrames = 0
        var windows = 0
        val framesPerWindow = maxOf(1, LEVEL_WINDOW_MILLIS / maxOf(1, config.frameMillis))
        val frame = ByteArray(config.frameBytes)
        val readBuffer = ByteArray(maxOf(frame.size, MIN_READ_BYTES))
        val counters = MicrophoneCounters()
        var filled = 0
        try {
            while (running.get()) {
                val count = recorder.read(readBuffer, 0, readBuffer.size, AudioRecord.READ_BLOCKING)
                if (count < 0) {
                    if (running.get()) {
                        note("microphone read failed code=$count")
                        if (count == AudioRecord.ERROR_DEAD_OBJECT) note(MicOpenGuard.serviceDied())
                    }
                    return
                }
                if (count == 0) {
                    continue
                }
                val echo = echoPath
                echo?.onRead(recorder, count / 2)
                var offset = 0
                while (offset < count && running.get()) {
                    val copied = minOf(frame.size - filled, count - offset)
                    readBuffer.copyInto(frame, filled, offset, offset + copied)
                    filled += copied
                    offset += copied
                    if (filled == frame.size) {
                        val (peak, _) = com.andrerinas.openheadunit.decoder.MicRecorder.measurePcm16(frame, frame.size)
                        windowPeak = maxOf(windowPeak, peak)
                        if (++windowFrames >= framesPerWindow) {
                            // Level only, never the sound: the first seconds and then every 10 s.
                            if (windows < 5 || windows % 10 == 0) {
                                note(
                                    "microphone level peak=$windowPeak source=${MicSourcePolicy.SOURCES[sourceIndex]} " +
                                        "silenced=${clientSilenced(recorder)} packets=$packetsSent",
                                )
                            }
                            windows++
                            windowFrames = 0
                            windowPeak = 0
                        }
                        echo?.process(frame, offset / 2)
                        sendFrame(socket, counters, frame)
                        filled = 0
                        if (policy.shouldSwitch(peak, config.frameMillis)) {
                            switchToNextSource(recorder)?.let { recorder = it }
                            break
                        }
                    }
                }
            }
        } catch (error: Exception) {
            if (running.get()) note("microphone capture failed: ${error.javaClass.simpleName}")
        } finally {
            note("microphone uplink ended packets=$packetsSent")
            running.set(false)
            release()
        }
    }

    private fun sendFrame(socket: DatagramSocket, counters: MicrophoneCounters, frame: ByteArray) {
        val bodies = if (config.codec == AudioCodecKind.OPUS) {
            opusEncoder?.encode(frame).orEmpty()
        } else {
            listOf(MicrophonePacketizer.toWirePcm(frame))
        }
        bodies.forEach { body ->
            sendPacket(
                socket = socket,
                counters = counters,
                body = body,
                samples = config.samplesPerPacket,
            )
        }
    }

    private fun sendPacket(
        socket: DatagramSocket,
        counters: MicrophoneCounters,
        body: ByteArray,
        samples: Int,
    ) {
        val packet = MicrophonePacketizer.sealPacket(
            key = config.key,
            payloadType = config.payloadType,
            counters = counters,
            body = body,
            samples = samples,
        )
        try {
            socket.send(DatagramPacket(packet, packet.size, config.host, config.port))
            packetsSent++
            if (firstPacketLogged.compareAndSet(false, true)) {
                Log.i(
                    TAG,
                    "microphone first packet bytes=${packet.size} body=${body.size} " +
                        "head=${packet.copyOf(minOf(packet.size, 16)).toHexString()} " +
                        "port=${config.port}",
                )
            }
        } catch (error: Exception) {
            if (running.get()) throw error
        }
    }

    override fun close() {
        if (!running.compareAndSet(true, false)) {
            release()
            return
        }
        try {
            recorder?.stop()
        } catch (_: Exception) {
            // Best effort; release below is authoritative.
        }
        try {
            socket?.close()
        } catch (_: Exception) {
            // Best effort.
        }
        thread?.let { worker ->
            try {
                worker.join(CLOSE_JOIN_MILLIS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            if (worker.isAlive) worker.interrupt()
        }
        release()
    }

    @Synchronized
    private fun release() {
        running.set(false)
        echoPath?.close()
        echoPath = null
        val currentRecorder = recorder
        recorder = null
        try {
            currentRecorder?.release()
        } catch (_: Exception) {
            // Best effort.
        }
        val currentSocket = socket
        socket = null
        try {
            currentSocket?.close()
        } catch (_: Exception) {
            // Best effort.
        }
        val currentEncoder = opusEncoder
        opusEncoder = null
        currentEncoder?.close()
    }

    private companion object {
        const val TAG = "xcertplay-usb"
        const val MIN_READ_BYTES = 2_048
        const val CLOSE_JOIN_MILLIS = 500L
        const val LEVEL_WINDOW_MILLIS = 1_000
    }
}

/**
 * Which microphone input to use on CarPlay calls. Starts with the one meant for calls and moves on
 * only when it gives nothing but digital silence: a live microphone always has some noise.
 */
internal class MicSourcePolicy {
    private var silentMillis = 0
    private var heard = false

    /** True when this input has been silent long enough to try the next one. Never after hearing something. */
    fun shouldSwitch(peak: Int, frameMillis: Int): Boolean {
        if (heard) return false
        if (peak > SILENCE_PEAK) {
            heard = true
            return false
        }
        silentMillis += frameMillis
        if (silentMillis < SILENT_LIMIT_MILLIS) return false
        silentMillis = 0
        return true
    }

    companion object {
        val SOURCES = listOf(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        )
        const val SILENCE_PEAK = 2
        const val SILENT_LIMIT_MILLIS = 1_500

        fun next(index: Int): Int? = (index + 1).takeIf { it < SOURCES.size }
    }
}
