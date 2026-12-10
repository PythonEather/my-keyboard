package com.expressive.keyboard

import org.json.JSONObject
import java.io.*
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/*
 * 12.1.0 beta 72: the phone's side of the PocketLight relay. A small WebSocket client (the app has no WebSocket library) that keeps
 * wss://<host>/<token>/phone open, answers each {"t":"req"} with the dispatcher's reply, sends "ping" every 30 s and reconnects.
 * The token is part of the address, so no line of the console may contain the address or an exception message that could.
 */
class McpRelay(
    private val dispatcher: McpDispatcher,
    private val console: McpConsole,
    private val token: String,
    private val host: String = HOST,
    private val port: Int = 443,
    private val secure: Boolean = true,
    private val onState: (String) -> Unit = {}
) {
    @Volatile private var running = true
    @Volatile private var socket: Socket? = null
    private val random = SecureRandom()
    private val workers = Executors.newFixedThreadPool(2)
    private val pinger = Executors.newSingleThreadScheduledExecutor()
    private val thread = Thread({ loop() }, "mcp-relay").apply { isDaemon = true }

    fun start() = thread.start()

    fun stop() {
        running = false
        // not on the caller's thread: closing TLS writes to the network, which Android forbids on the main thread
        val open = socket
        Thread { runCatching { open?.close() } }.start()
        thread.interrupt()
        workers.shutdown()
        pinger.shutdownNow()
    }

    private fun state(s: String) { if (running) onState(s) }

    private fun loop() {
        var wait = 1L
        while (running) {
            state(CONNECTING)
            var connectedAt = 0L
            try {
                val s = open()
                if (!running) return
                val input = BufferedInputStream(s.getInputStream())
                val output = s.getOutputStream()
                handshake(input, output)
                connectedAt = System.currentTimeMillis()
                state(CONNECTED)
                console.info("relay", "connected", host)
                val ping = pinger.scheduleWithFixedDelay({ runCatching { send(output, 1, "ping".toByteArray()) }.onFailure { runCatching { s.close() } } }, 30, 30, TimeUnit.SECONDS)
                try {
                    if (read(input, output) == REPLACED) {
                        console.problem("relay", "closed", "E_REPLACED", "Another connection with this token took over.", "Switch the public link off and on, or make a new token.")
                        state(REPLACED_STATE)
                        return
                    }
                } finally { ping.cancel(false) }
                throw IOException("the relay closed the connection")
            } catch (e: Exception) {
                if (!running) return
                // a connection that lasted a minute starts the waiting over
                if (connectedAt > 0 && System.currentTimeMillis() - connectedAt > 60_000) wait = 1
                console.problem("relay", "disconnected", "E_RELAY", e.javaClass.simpleName, "Trying again in $wait s. Check the internet connection.")
            } finally {
                runCatching { socket?.close() }
            }
            try { Thread.sleep(wait * 1000) } catch (_: InterruptedException) { return }
            wait = minOf(wait * 2, 30)
        }
    }

    private fun open(): Socket {
        val plain = Socket()
        socket = plain
        plain.connect(InetSocketAddress(host, port), 15_000)
        plain.soTimeout = 75_000 // two missed pongs
        if (!secure) return plain
        val tls = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(plain, host, port, true) as SSLSocket
        // without this line the certificate's host name is not checked
        tls.sslParameters = tls.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
        socket = tls
        tls.startHandshake()
        return tls
    }

    private fun line(input: InputStream): String {
        val b = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) throw EOFException()
            if (c == '\n'.code) return b.toString().trimEnd('\r')
            if (b.length > 8192) throw IOException("header too long")
            b.append(c.toChar())
        }
    }

    private fun handshake(input: InputStream, output: OutputStream) {
        val key = Base64.getEncoder().encodeToString(ByteArray(16).also { random.nextBytes(it) })
        output.write(("GET /$token/phone HTTP/1.1\r\nHost: $host\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
            "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n\r\n").toByteArray())
        output.flush()
        val status = line(input)
        if (status.split(" ").getOrNull(1) != "101") throw IOException("no upgrade")
        var accept = ""
        while (true) {
            val h = line(input)
            if (h.isEmpty()) break
            if (h.startsWith("sec-websocket-accept:", true)) accept = h.substringAfter(':').trim()
        }
        val expected = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + GUID).toByteArray()))
        if (accept != expected) throw IOException("bad accept")
    }

    /** One masked frame, as a client must send it. */
    private fun send(output: OutputStream, opcode: Int, data: ByteArray) {
        val frame = ByteArrayOutputStream(data.size + 14)
        val d = DataOutputStream(frame)
        d.write(0x80 or opcode)
        when {
            data.size < 126 -> d.write(0x80 or data.size)
            data.size < 65536 -> { d.write(0x80 or 126); d.writeShort(data.size) }
            else -> { d.write(0x80 or 127); d.writeLong(data.size.toLong()) }
        }
        val mask = ByteArray(4).also { random.nextBytes(it) }
        d.write(mask)
        for (i in data.indices) d.write(data[i].toInt() xor mask[i and 3].toInt())
        synchronized(output) { output.write(frame.toByteArray()); output.flush() }
    }

    /** Reads until the connection ends; returns the close code (0 if none). */
    private fun read(input: InputStream, output: OutputStream): Int {
        val d = DataInputStream(input)
        val message = ByteArrayOutputStream()
        while (true) {
            val first = d.readUnsignedByte()
            val second = d.readUnsignedByte()
            var length = (second and 0x7f).toLong()
            if (length == 126L) length = d.readUnsignedShort().toLong() else if (length == 127L) length = d.readLong()
            if (length < 0 || length + message.size() > MAX_MESSAGE || second and 0x80 != 0) throw IOException("bad frame")
            val data = ByteArray(length.toInt()).also { d.readFully(it) }
            when (first and 0x0f) {
                8 -> return if (data.size >= 2) (data[0].toInt() and 0xff shl 8) or (data[1].toInt() and 0xff) else 0
                9 -> send(output, 10, data)
                0, 1 -> {
                    message.write(data)
                    if (first and 0x80 != 0) {
                        answer(message.toString("UTF-8"), output)
                        message.reset()
                    }
                }
            }
        }
    }

    private fun answer(text: String, output: OutputStream) {
        if (text == "pong") return
        val m = runCatching { JSONObject(text) }.getOrNull() ?: return
        if (m.optString("t") != "req") return
        val rid = m.optString("rid")
        val body = m.optString("body")
        workers.execute {
            try {
                val r = dispatcher.handle(body)
                val res = JSONObject().put("t", "res").put("rid", rid).put("status", r.status).put("body", r.body ?: "")
                send(output, 1, res.toString().toByteArray())
            } catch (e: Exception) {
                console.problem("relay", "answer", "E_FAILED", e.javaClass.simpleName, "Send the request again.")
            }
        }
    }

    companion object {
        const val HOST = "relay.pocketlight.workers.dev"
        const val CONNECTING = "connecting"
        const val CONNECTED = "connected"
        const val REPLACED_STATE = "replaced"
        private const val REPLACED = 4000
        private const val MAX_MESSAGE = 6_000_000
        private const val GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
    }
}
