package com.expressive.keyboard

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger

/*
 * 12.1.0 beta 70, PocketLight MCP: the small HTTP server inside the app.
 *
 *   POST /<token>/mcp                         the JSON-RPC body goes to McpDispatcher; the answer is JSON
 *   POST /mcp   with  Authorization: Bearer <token>
 *   GET  /health                              "PocketLight MCP ok" (no token; says nothing about the project)
 *
 * It listens on 127.0.0.1 only (this beta has no switch for the Wi-Fi), so only an app on the same phone can reach it, and every request
 * needs the token. A wrong token gets 401; after [McpThrottle.LIMIT] wrong tokens in a minute every request gets 429 until the minute is
 * over. The Host header must be 127.0.0.1, localhost or [::1] (protects against a web page that points its own name at the phone).
 * The token is compared in constant time and is never logged. Bodies are limited to [MAX_BODY] bytes, a connection that is silent for
 * [TIMEOUT_MS] ms is dropped, at most [WORKERS] requests run at once. One request per connection (Connection: close), no streaming.
 *
 * No Android classes here, so it is unit-tested on a plain JVM with a real socket.
 */
class McpThrottle(private val limit: Int = LIMIT, private val windowMs: Long = 60_000, private val now: () -> Long = System::currentTimeMillis) {
    private val failures = ArrayList<Long>()

    /** True while too many wrong tokens were seen in the last minute. */
    @Synchronized fun blocked(): Boolean {
        prune()
        return failures.size >= limit
    }

    /** Returns true when this failure is the one that starts the block (so it is logged once, not for every request). */
    @Synchronized fun fail(): Boolean {
        prune()
        failures.add(now())
        return failures.size == limit
    }

    @Synchronized fun count(): Int { prune(); return failures.size }

    private fun prune() {
        val cut = now() - windowMs
        failures.removeAll { it < cut }
    }

    companion object { const val LIMIT = 10 }
}

class McpServer(
    private val dispatcher: McpDispatcher,
    private val console: McpConsole,
    /** The token right now: read for every request, so a new token works at once and the old one dies at once. */
    private val token: () -> String,
    private val throttle: McpThrottle = McpThrottle(),
    /** The dispatcher of the team slot whose token is given, or null (beta 25). The main token is checked first. */
    private val slotFor: (String) -> McpDispatcher? = { null }
) {
    @Volatile var port: Int = 0
        private set

    /** The address it really listens on (read from the socket, not assumed): always "127.0.0.1", the IPv4 loopback. */
    @Volatile var address: String = ""
        private set

    /** The result of the check that connects to the server's own address after a start: "ok", or why it failed; null until it ran. */
    @Volatile var selfCheckResult: String? = null
        private set

    private var socket: ServerSocket? = null
    private var pool: ExecutorService? = null
    private var acceptor: Thread? = null

    val running: Boolean get() = socket?.isClosed == false

    /**
     * Starts listening on 127.0.0.1, trying [preferred] and the 19 ports after it (0 picks any free port). Returns the port.
     * Throws [IOException] when none is free.
     */
    @Synchronized fun start(preferred: Int): Int {
        if (running) return port
        var lastError: IOException? = null
        val tries = if (preferred == 0) 1 else 20
        for (i in 0 until tries) {
            val p = if (preferred == 0) 0 else preferred + i
            try {
                // The IPv4 loopback by number. InetAddress.getLoopbackAddress() can be ::1 on Android, and a server on ::1 refuses
                // a client that connects to 127.0.0.1 at once ("Connection refused").
                val s = ServerSocket(p, 16, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
                socket = s
                port = s.localPort
                address = s.inetAddress?.hostAddress ?: "?"
                break
            } catch (e: IOException) {
                lastError = e
            }
        }
        val s = socket ?: throw (lastError ?: IOException("no free port"))
        val counter = AtomicInteger()
        pool = Executors.newFixedThreadPool(WORKERS, ThreadFactory { r -> Thread(r, "pocketlight-mcp-${counter.incrementAndGet()}").also { it.isDaemon = true } })
        acceptor = Thread({ acceptLoop(s) }, "pocketlight-mcp-accept").also { it.isDaemon = true; it.start() }
        selfCheckResult = null
        console.info("server", "started", "listening on $address:$port")
        Thread({
            val bad = selfCheck()
            selfCheckResult = bad ?: "ok"
            if (bad == null) console.info("server", "self-check", "connected to $address:$port and got an answer")
            else console.problem("server", "self-check", "E_FAILED", bad, "The server is listening but a client on this phone cannot reach it. Copy the console and report it.")
        }, "pocketlight-mcp-selfcheck").also { it.isDaemon = true; it.start() }
        return port
    }

    @Synchronized fun stop(reason: String = "stop was called") {
        val s = socket ?: return
        socket = null
        try { s.close() } catch (_: IOException) {}
        pool?.shutdownNow()
        pool = null
        port = 0
        console.info("server", "stopped", reason)
    }

    /** Connects to the server's own address the way a client on this phone does and asks /health. Null when it answered, else why not. */
    fun selfCheck(): String? {
        val p = port
        if (p == 0) return "the server is not running"
        return try {
            Socket().use { c ->
                c.connect(java.net.InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), p), 2000)
                c.soTimeout = 3000
                c.getOutputStream().write("GET /health HTTP/1.1\r\nHost: 127.0.0.1:$p\r\nConnection: close\r\n\r\n".toByteArray())
                c.getOutputStream().flush()
                val answer = c.getInputStream().readBytes().toString(Charsets.UTF_8)
                if (answer.contains("PocketLight MCP ok")) null else "127.0.0.1:$p answered, but not with the PocketLight health text"
            }
        } catch (e: IOException) {
            "could not connect to 127.0.0.1:$p (${e.message})"
        }
    }

    private fun acceptLoop(s: ServerSocket) {
        var failures = 0
        while (!s.isClosed) {
            val c = try { s.accept() } catch (e: IOException) {
                if (s.isClosed) return
                // an accept that fails while the socket is open (the system took a resource away): say so, wait a moment, try again
                failures++
                console.problem("server", "accept", "E_FAILED", "accept failed: ${e.message} (failure $failures)", "If this repeats the server gives up after 20; switch MCP off and on.")
                if (failures >= 20) { console.problem("server", "accept", "E_FAILED", "The server gave up listening after 20 failed accepts.", "Switch MCP off and on."); return }
                try { Thread.sleep(200) } catch (_: InterruptedException) { return }
                continue
            }
            val p = pool
            if (p == null) { closeQuietly(c); return }
            try { p.execute { serve(c) } } catch (_: Exception) { closeQuietly(c) }
        }
    }

    // ------------------------------------------------------------------------------------------------ one request

    private class Request(val method: String, val path: String, val headers: Map<String, String>, val body: ByteArray)

    private class Bad(val status: Int, val text: String) : Exception(text)

    private fun serve(c: Socket) {
        try {
            c.soTimeout = TIMEOUT_MS
            c.tcpNoDelay = true
            val out = c.getOutputStream()
            val peerOk = c.inetAddress?.isLoopbackAddress == true
            val req = try { read(c.getInputStream(), out) } catch (b: Bad) {
                console.problem("http", "request", "E_ARGS", b.text, "Send a normal HTTP/1.1 POST with a Content-Length.")
                reply(out, b.status, json("""{"error":"${b.text.replace("\"", "'")}"}"""))
                return
            } catch (_: SocketTimeoutException) {
                console.problem("http", "request", "E_ARGS", "The client sent nothing for ${TIMEOUT_MS / 1000} seconds.", "Send the whole request at once.")
                return
            } catch (_: IOException) { return }
            if (!peerOk) { reply(out, 403, json("""{"error":"local only"}""")); return }
            route(req, out)
        } catch (_: IOException) {
        } catch (e: Throwable) {
            console.problem("http", "server", "E_FAILED", e.toString(), "Copy the console and report it.")
        } finally {
            closeQuietly(c)
        }
    }

    private fun route(req: Request, out: java.io.OutputStream) {
        val host = req.headers["host"].orEmpty().lowercase()
        val hostOk = host.isEmpty() || host == "localhost:$port" || host == "127.0.0.1:$port" || host == "[::1]:$port" ||
            host == "localhost" || host == "127.0.0.1" || host == "[::1]"
        if (!hostOk) {
            console.problem("http", "host", "E_ARGS", "A request came with the Host \"${McpConsole.clip(host, 60)}\".", "Use http://127.0.0.1:$port/<token>/mcp.")
            reply(out, 403, json("""{"error":"bad host"}"""))
            return
        }
        val path = req.path.substringBefore('?')
        if (path == "/health" || path == "/") {
            if (req.method == "GET" || req.method == "HEAD") reply(out, 200, "PocketLight MCP ok\n", "text/plain; charset=utf-8", head = req.method == "HEAD")
            else reply(out, 405, json("""{"error":"use GET"}"""), allow = "GET, HEAD")
            return
        }
        val parts = path.trim('/').split('/')
        val viaPath = parts.size == 2 && parts[1] == "mcp"
        val viaHeader = parts.size == 1 && parts[0] == "mcp"
        if (!viaPath && !viaHeader) {
            reply(out, 404, json("""{"error":"not found"}"""))
            return
        }
        if (throttle.blocked()) {
            reply(out, 429, json("""{"error":"too many wrong tokens, wait a minute"}"""), retryAfter = 60)
            return
        }
        val given = if (viaPath) parts[0] else req.headers["authorization"].orEmpty().removePrefix("Bearer ").removePrefix("bearer ").trim()
        val target: McpDispatcher? = if (sameToken(given, token())) dispatcher else slotFor(given)
        if (target == null) {
            val startsBlock = throttle.fail()
            // one line for the first failures, and one when the block starts; never the token
            if (throttle.count() <= 3 || startsBlock) {
                console.problem(
                    "auth", "token", "E_ARGS",
                    if (startsBlock) "Too many wrong tokens: requests are refused for a minute." else "A request came with a wrong or missing token.",
                    "Copy the link again from the MCP page. After New token the old link stops working."
                )
            }
            reply(out, 401, json("""{"error":"unauthorized"}"""))
            return
        }
        if (req.method != "POST") {
            reply(out, 405, json("""{"error":"use POST"}"""), allow = "POST")
            return
        }
        val r = target.handle(String(req.body, Charsets.UTF_8))
        if (r.body == null) reply(out, r.status, "") else reply(out, r.status, r.body)
    }

    private fun sameToken(given: String, real: String): Boolean {
        if (real.isEmpty()) return false
        return MessageDigest.isEqual(given.toByteArray(Charsets.UTF_8), real.toByteArray(Charsets.UTF_8))
    }

    private fun json(s: String) = s

    // ------------------------------------------------------------------------------------------------ HTTP reading and writing

    private fun read(inp: InputStream, out: java.io.OutputStream): Request {
        val head = ByteArrayOutputStream()
        var last4 = 0
        while (true) {
            val b = inp.read()
            if (b < 0) throw IOException("closed")
            head.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) break
            if (head.size() > MAX_HEAD) throw Bad(431, "The request head is longer than $MAX_HEAD bytes.")
        }
        val lines = head.toString("ISO-8859-1").split("\r\n")
        val first = lines[0].split(' ')
        if (first.size < 3 || !first[2].startsWith("HTTP/")) throw Bad(400, "Not an HTTP request.")
        val headers = HashMap<String, String>()
        for (i in 1 until lines.size) {
            val l = lines[i]
            val k = l.indexOf(':')
            if (k > 0) headers[l.substring(0, k).trim().lowercase()] = l.substring(k + 1).trim()
        }
        if (headers["transfer-encoding"]?.contains("chunked", true) == true) throw Bad(411, "Chunked bodies are not supported; send a Content-Length.")
        val len = headers["content-length"]?.toLongOrNull() ?: 0L
        if (len < 0 || len > MAX_BODY) throw Bad(413, "The body is longer than $MAX_BODY bytes.")
        if (len > 0 && headers["expect"]?.contains("100-continue", true) == true) {
            out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray()); out.flush()
        }
        val body = ByteArray(len.toInt())
        var got = 0
        while (got < body.size) {
            val n = inp.read(body, got, body.size - got)
            if (n < 0) throw IOException("closed")
            got += n
        }
        return Request(first[0].uppercase(), first[1], headers, body)
    }

    private fun reply(
        out: java.io.OutputStream, status: Int, body: String, type: String = "application/json; charset=utf-8",
        allow: String? = null, retryAfter: Int? = null, head: Boolean = false
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(status).append(' ').append(reason(status)).append("\r\n")
        if (bytes.isNotEmpty() || status == 200) sb.append("Content-Type: ").append(type).append("\r\n")
        sb.append("Content-Length: ").append(bytes.size).append("\r\n")
        sb.append("Cache-Control: no-store\r\n")
        sb.append("X-Content-Type-Options: nosniff\r\n")
        if (allow != null) sb.append("Allow: ").append(allow).append("\r\n")
        if (retryAfter != null) sb.append("Retry-After: ").append(retryAfter).append("\r\n")
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        if (!head) out.write(bytes)
        out.flush()
    }

    private fun reason(s: Int) = when (s) {
        200 -> "OK"; 202 -> "Accepted"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 403 -> "Forbidden"; 404 -> "Not Found"
        405 -> "Method Not Allowed"; 411 -> "Length Required"; 413 -> "Payload Too Large"; 429 -> "Too Many Requests"
        431 -> "Request Header Fields Too Large"; 500 -> "Internal Server Error"; else -> "OK"
    }

    private fun closeQuietly(c: Socket) { try { c.close() } catch (_: IOException) {} }

    companion object {
        const val MAX_BODY = 1_000_000L
        const val MAX_HEAD = 16 * 1024
        const val TIMEOUT_MS = 10_000
        const val WORKERS = 4
        const val DEFAULT_PORT = 8765
    }
}
