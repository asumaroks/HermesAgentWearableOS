package dev.sumarok.hermeswear.core

import com.google.gson.JsonObject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.*
import okhttp3.*
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class RpcException(val code: Int, message: String) : IOException(message)

class GatewayClient(private val timeoutMs: Long = 45000) {
    private val http = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    private val sequence = AtomicLong()
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JsonObject>>()
    @Volatile private var socket: WebSocket? = null
    val frames = Channel<JsonObject>(Channel.UNLIMITED)
    suspend fun connect(url: String, headers: Map<String, String>) {
        val opened = CompletableDeferred<Unit>()
        val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        val ws = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) { socket = ws; opened.complete(Unit) }
            override fun onMessage(ws: WebSocket, text: String) {
                try {
                    val msg = json(text)
                    val id = msg.string("id")
                    if (msg.has("method")) {
                        if (msg.string("method") == "event") {
                            val envelope = msg.obj("params")
                            val payload = envelope.obj("payload").deepCopy().apply { if (!has("session_id")) addProperty("session_id", envelope.string("session_id")) }
                            frames.trySend(body("jsonrpc" to "2.0", "method" to envelope.string("type"), "params" to payload))
                        } else frames.trySend(msg)
                    }
                    else pending.remove(id)?.let { deferred ->
                        if (msg.has("error")) deferred.completeExceptionally(RpcException(msg.obj("error").get("code")?.asInt ?: -1, msg.obj("error").string("message", "Ошибка Hermes")))
                        else deferred.complete(msg.get("result")?.takeIf { it.isJsonObject }?.asJsonObject ?: body("value" to msg.get("result")))
                    }
                } catch (_: Exception) { frames.trySend(body("method" to "client.error", "params" to mapOf("message" to "Некорректное сообщение Gateway"))) }
            }
            override fun onClosing(ws: WebSocket, code: Int, reason: String) { ws.close(code, reason); lost(ws, IOException("Соединение закрыто ($code)")) }
            override fun onClosed(ws: WebSocket, code: Int, reason: String) { lost(ws, IOException("Соединение закрыто ($code)")) }
            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                opened.completeExceptionally(IOException("Не удалось открыть Gateway${response?.code?.let { " (HTTP $it)" } ?: ""}"))
                lost(ws, IOException("Соединение с Gateway потеряно", t))
            }
        })
        try { withTimeout(20000) { opened.await() } } catch (e: Throwable) { ws.cancel(); throw e }
    }
    private fun lost(ws: WebSocket, error: IOException) {
        if (socket != ws) return
        socket = null
        pending.values.forEach { it.completeExceptionally(error) }
        pending.clear()
        frames.trySend(body("method" to "client.disconnected", "params" to mapOf("message" to error.message)))
    }
    suspend fun call(method: String, params: JsonObject = JsonObject()): JsonObject {
        val id = "wear-${sequence.incrementAndGet()}"
        val result = CompletableDeferred<JsonObject>()
        pending[id] = result
        try {
            if (socket?.send(body("jsonrpc" to "2.0", "id" to id, "method" to method, "params" to params).toString()) != true) throw IOException("Gateway не подключён")
            return withTimeout(timeoutMs) { result.await() }
        } finally { pending.remove(id) }
    }
    fun reply(id: String, result: JsonObject): Boolean = socket?.send(body("jsonrpc" to "2.0", "id" to id, "result" to result).toString()) == true
    fun unsupported(id: String): Boolean = socket?.send(body("jsonrpc" to "2.0", "id" to id, "error" to mapOf("code" to -32601, "message" to "Unsupported request method")).toString()) == true
    fun close() {
        val ws = socket
        socket = null
        ws?.close(1000, "user disconnect")
        pending.values.forEach { it.completeExceptionally(IOException("Отключено")) }
        pending.clear()
        http.connectionPool.evictAll()
        http.dispatcher.executorService.shutdown()
    }
}
