package com.headqlink.unit.bridge

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Canal de líneas UTF-8 sobre cualquier par de flujos (socket TCP o Bluetooth RFCOMM).
 * Escritura sincronizada: se puede escribir desde varios hilos.
 */
class LineChannel(
    private val input: InputStream,
    private val output: OutputStream,
    private val onClose: () -> Unit = {},
) : Closeable {

    private val bufferedInput: InputStream =
        if (input is java.io.BufferedInputStream) input else java.io.BufferedInputStream(input, 8192)
    private val writeLock = Any()

    @Volatile
    var isClosed: Boolean = false
        private set

    /** Set once the encrypted tunnel is up (#134): from then on every line is encrypted. */
    @Volatile
    private var crypto: LineCrypto? = null

    val isEncrypted: Boolean get() = crypto != null

    /** Switches this channel to the encrypted tunnel. Call from the handshake, before other threads write. */
    fun enableEncryption(c: LineCrypto) {
        synchronized(writeLock) { crypto = c }
    }

    /** Devuelve la siguiente línea (sin el `\n`), o `null` si el otro lado cerró. */
    @Throws(IOException::class)
    fun readLine(): String? {
        val raw = readRawLine() ?: return null
        val c = crypto ?: return raw
        return c.open(raw)
    }

    private fun readRawLine(): String? {
        val buf = ByteArrayOutputStream(256)
        // Encrypted lines are Base64: a third longer than the JSON inside.
        val max = if (crypto != null) BridgeConstants.MAX_LINE_BYTES / 3 * 4 + 1024 else BridgeConstants.MAX_LINE_BYTES
        while (true) {
            val b = bufferedInput.read()
            if (b < 0) {
                return if (buf.size() == 0) null else buf.toString("UTF-8")
            }
            if (b == '\n'.code) {
                return buf.toString("UTF-8").trimEnd('\r')
            }
            buf.write(b)
            if (buf.size() > max) {
                throw IOException("Línea demasiado larga en el puente")
            }
        }
    }

    @Throws(IOException::class)
    fun writeLine(line: String) {
        require(!line.contains('\n')) { "Una línea no puede contener saltos de línea" }
        synchronized(writeLock) {
            val out = crypto?.seal(line) ?: line
            output.write((out + "\n").toByteArray(Charsets.UTF_8))
            output.flush()
        }
    }

    fun send(msg: BridgeMessage) = writeLine(msg.encode())

    override fun close() {
        if (isClosed) return
        isClosed = true
        runCatching { bufferedInput.close() }
        runCatching { input.close() }
        runCatching { output.close() }
        runCatching { onClose() }
    }
}
