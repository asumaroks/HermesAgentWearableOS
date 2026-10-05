package dev.sumarok.hermeswear.core

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlinx.coroutines.*
import okhttp3.*
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.*

class GatewayTest {
    @Test fun roundTripsRequestsEventsAndRepliesOverRealWebSocket() = runBlocking {
        val server = MockWebServer()
        val received = LinkedBlockingQueue<String>()
        server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                ws.send("""{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","session_id":"","payload":{}}}""")
            }
            override fun onMessage(ws: WebSocket, text: String) {
                val msg = json(text)
                received.add(text)
                if (msg.string("method") == "session.create") {
                    ws.send("""{"jsonrpc":"2.0","id":${msg.get("id")},"result":{"session_id":"actual"}}""")
                    ws.send("""{"jsonrpc":"2.0","id":"srq-7","method":"approval","params":{"command":"echo hello"}}""")
                }
            }
            override fun onClosing(ws: WebSocket, code: Int, reason: String) { ws.close(code, reason) }
        }))
        server.start()
        val client = GatewayClient()
        try {
            client.connect(server.url("/api/ws").toString(), emptyMap())
            assertEquals("actual", client.call("session.create").string("session_id"))
            withTimeout(5000) {
                assertEquals("gateway.ready", client.frames.receive().string("method"))
                assertEquals("srq-7", client.frames.receive().string("id"))
            }
            assertTrue(client.reply("srq-7", json("""{"choice":"once"}""")))
            received.poll(5, TimeUnit.SECONDS)
            assertEquals("once", json(received.poll(5, TimeUnit.SECONDS)).obj("result").string("choice"))
        } finally { client.close(); server.shutdown() }
    }
    @Test fun connectionLossRejectsOutstandingCallsAndReplies() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onMessage(ws: WebSocket, text: String) { ws.close(1001, "gone") }
        }))
        server.start()
        val client = GatewayClient()
        try {
            client.connect(server.url("/api/ws").toString(), emptyMap())
            assertFails { withTimeout(5000) { client.call("session.create") } }
            assertFalse(client.reply("srq", json("{}")))
        } finally { client.close(); server.shutdown() }
    }
}
