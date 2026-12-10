package com.expressive.keyboard

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.Socket

/** 12.1.0 beta 70, PocketLight MCP: the HTTP server, tried with a real socket on a free port of this computer. */
class McpServerTest {
    private val console = McpConsole()
    private val toolbox = McpToolbox(FakeCommands(), console)
    private val dispatcher = McpDispatcher(toolbox, console) { "test" }
    private var token = "A".repeat(40)
    private var throttleNow = 0L
    private val throttle = McpThrottle(now = { throttleNow })
    private val server = McpServer(dispatcher, console, { token }, throttle)
    private var port = 0

    @Before fun up() { port = server.start(0) }
    @After fun down() { server.stop() }

    /** Sends raw text, returns (status, headers text, body). */
    private fun raw(request: String): Triple<Int, String, String> {
        Socket("127.0.0.1", port).use { s ->
            s.soTimeout = 5000
            s.getOutputStream().write(request.toByteArray(Charsets.UTF_8))
            s.getOutputStream().flush()
            val all = s.getInputStream().readBytes().toString(Charsets.UTF_8)
            val head = all.substringBefore("\r\n\r\n")
            val body = all.substringAfter("\r\n\r\n", "")
            return Triple(head.lineSequence().first().split(' ')[1].toInt(), head, body)
        }
    }

    private fun post(path: String, body: String, extra: String = "", host: String = "127.0.0.1:$port"): Triple<Int, String, String> =
        raw("POST $path HTTP/1.1\r\nHost: $host\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\n$extra\r\n$body")

    private val list = """{"jsonrpc":"2.0","id":1,"method":"tools/list"}"""

    @Test fun healthNeedsNoToken() {
        val r = raw("GET /health HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n")
        assertEquals(200, r.first)
        assertTrue(r.third.contains("PocketLight MCP ok"))
    }

    @Test fun aRightTokenInThePathGetsTheToolList() {
        val r = post("/$token/mcp", list)
        assertEquals(200, r.first)
        assertTrue(r.second.contains("Content-Type: application/json"))
        assertEquals(toolbox.tools.size, JSONObject(r.third).getJSONObject("result").getJSONArray("tools").length())
    }

    @Test fun aBearerTokenWorksOnTheShortPath() {
        assertEquals(200, post("/mcp", list, "Authorization: Bearer $token\r\n").first)
        assertEquals(401, post("/mcp", list).first)
    }

    @Test fun aWrongTokenIs401AndTheTokenIsNeverInTheConsole() {
        val r = post("/${"B".repeat(40)}/mcp", list)
        assertEquals(401, r.first)
        assertFalse(console.text().contains("B".repeat(40)))
        assertTrue(console.errors().any { it.kind == "auth" })
    }

    @Test fun aNewTokenKillsTheOldLinkAtOnce() {
        val old = token
        assertEquals(200, post("/$old/mcp", list).first)
        token = "C".repeat(40)
        assertEquals(401, post("/$old/mcp", list).first)
        assertEquals(200, post("/$token/mcp", list).first)
    }

    @Test fun tooManyWrongTokensGive429UntilTheMinuteIsOver() {
        repeat(McpThrottle.LIMIT) { assertEquals(401, post("/${"D".repeat(40)}/mcp", list).first) }
        val blocked = post("/$token/mcp", list)
        assertEquals(429, blocked.first)
        assertTrue(blocked.second.contains("Retry-After: 60"))
        throttleNow += 61_000
        assertEquals(200, post("/$token/mcp", list).first)
    }

    @Test fun theConsoleDoesNotFloodOnManyWrongTokens() {
        repeat(McpThrottle.LIMIT) { post("/${"E".repeat(40)}/mcp", list) }
        assertTrue(console.errors().count { it.kind == "auth" } <= 4)
    }

    @Test fun aForeignHostNameIsRefused() {
        assertEquals(403, post("/$token/mcp", list, host = "evil.example.com").first)
    }

    @Test fun getOnTheMcpAddressIs405WithAValidTokenAndUnknownPathsAre404() {
        assertEquals(405, raw("GET /$token/mcp HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n").first)
        assertEquals(404, raw("GET /nothing/here/at/all HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n").first)
    }

    @Test fun aNotificationGets202WithNoBody() {
        val r = post("/$token/mcp", """{"jsonrpc":"2.0","method":"notifications/initialized"}""")
        assertEquals(202, r.first)
        assertEquals("", r.third)
    }

    @Test fun badBodiesAreAnsweredAndNeverCrashTheServer() {
        assertEquals(400, post("/$token/mcp", "{oops").first)
        assertEquals(411, raw("POST /$token/mcp HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nTransfer-Encoding: chunked\r\n\r\n0\r\n\r\n").first)
        assertEquals(413, raw("POST /$token/mcp HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nContent-Length: 99999999\r\n\r\n").first)
        assertEquals(400, raw("hello there\r\n\r\n").first)
        assertEquals(200, post("/$token/mcp", list).first)
    }

    @Test fun aToolCallWorksOverTheWire() {
        val r = post("/$token/mcp", """{"jsonrpc":"2.0","id":7,"method":"tools/call","params":{"name":"list_projects","arguments":{}}}""")
        assertEquals(200, r.first)
        val text = JSONObject(r.third).getJSONObject("result").getJSONArray("content").getJSONObject(0).getString("text")
        assertEquals(2, JSONObject(text).getInt("count"))
    }

    @Test fun itListensOnTheIpv4LoopbackAndSaysSo() {
        assertEquals("127.0.0.1", server.address)
        Socket(java.net.InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port).use { assertTrue(it.isConnected) }
        assertTrue(console.text().contains("listening on 127.0.0.1:$port"))
    }

    @Test fun theSelfCheckConnectsToItsOwnAddress() {
        assertEquals(null, server.selfCheck())
        var waited = 0
        while (server.selfCheckResult == null && waited < 3000) { Thread.sleep(50); waited += 50 }
        assertEquals("ok", server.selfCheckResult)
        assertTrue(console.text().contains("self-check"))
        server.stop("test")
        assertEquals("the server is not running", server.selfCheck())
        server.start(0)
    }

    @Test fun stoppingSaysWhy() {
        server.stop("the switch was turned off")
        assertTrue(console.text().contains("the switch was turned off"))
        server.start(0)
    }

    @Test fun itSkipsABusyPortAndStopsCleanly() {
        val second = McpServer(dispatcher, console, { token })
        val p = second.start(port)
        assertTrue("took $p while $port was busy", p > port && p <= port + 19)
        second.stop()
        assertFalse(second.running)
        server.stop()
        assertFalse(server.running)
        server.start(0)
    }
}
