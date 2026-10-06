package dev.sumarok.hermeswear

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import dev.sumarok.hermeswear.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import okhttp3.*
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

class ConnectionRecoveryTest {
    @Test fun closedSocketBeforeGreetingRetriesImmediately() = recovery(closeBeforeReady = true)

    @Test fun missingGreetingTimeoutRetriesInsteadOfStopping() = recovery(closeBeforeReady = false)

    @Test fun manualDisconnectCancelsGreetingWait() = recovery(closeBeforeReady = false, disconnectBeforeReady = true)

    private fun recovery(closeBeforeReady: Boolean, disconnectBeforeReady: Boolean = false) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val namespace = "recovery-${UUID.randomUUID()}"
        val isolated = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String, mode: Int) = target.getSharedPreferences("$namespace-$name", mode)
        }
        val connections = AtomicInteger()
        val resumed = AtomicInteger()
        val server = MockWebServer()
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(ws: WebSocket, response: Response) {
                    if (connections.incrementAndGet() == 1) {
                        if (closeBeforeReady) ws.close(1001, "fixture interrupted")
                    } else ws.send(body("method" to "gateway.ready").toString())
                }
                override fun onMessage(ws: WebSocket, text: String) {
                    val frame = json(text)
                    val result = if (frame.string("method") == "session.resume") {
                        assertEquals("stored-fixture", frame.obj("params").string("session_id"))
                        resumed.incrementAndGet()
                        body("session_id" to "live-fixture", "stored_session_id" to "stored-fixture", "messages" to emptyList<Any>())
                    } else body()
                    ws.send(body("jsonrpc" to "2.0", "id" to frame.get("id"), "result" to result).toString())
                }
                override fun onClosing(ws: WebSocket, code: Int, reason: String) { ws.close(code, reason) }
            })
        }
        server.start()
        val store = CredentialStore(isolated)
        store.save(SavedConnection(endpoint = Endpoint.parse(server.url("/").toString()).base, allowHttp = true, reconnect = true, session = "stored-fixture", draft = "Неотправленный текст"))
        val runtime = HermesRuntime(isolated)
        try {
            instrumentation.runOnMainSync { runtime.reconnectSaved() }
            if (disconnectBeforeReady) {
                runBlocking { withTimeout(8000) { while (connections.get() == 0) delay(50) } }
                instrumentation.runOnMainSync { runtime.disconnect() }
                runBlocking { delay(1500) }
                assertFalse(runtime.state.value.connected)
                assertFalse(runtime.state.value.connecting)
                assertFalse(store.load().reconnect)
                assertEquals(1, connections.get())
                assertEquals("Неотправленный текст", store.load().draft)
                return
            }
            runBlocking { withTimeout(if (closeBeforeReady) 8000 else 28000) { runtime.state.first { it.connected } } }
            assertEquals("", runtime.state.value.error)
            assertEquals(2, connections.get())
            assertEquals(1, resumed.get())
            assertEquals("stored-fixture", runtime.state.value.conversation.storedId)
            assertEquals("Неотправленный текст", runtime.state.value.draft)
            assertEquals("Неотправленный текст", store.load().draft)
            instrumentation.runOnMainSync { runtime.disconnect() }
            runBlocking { delay(1500) }
            assertFalse(runtime.state.value.connected)
            assertFalse(runtime.state.value.connecting)
            assertFalse(store.load().reconnect)
            assertEquals(2, connections.get())
        } finally {
            instrumentation.runOnMainSync { runtime.disconnect(); runtime.scope.cancel() }
            store.clear()
            server.shutdown()
        }
    }
}
