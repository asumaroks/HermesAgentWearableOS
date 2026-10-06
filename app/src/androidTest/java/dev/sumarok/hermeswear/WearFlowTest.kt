package dev.sumarok.hermeswear

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.sumarok.hermeswear.core.*
import okhttp3.*
import okio.ByteString.Companion.encodeUtf8
import okhttp3.mockwebserver.*
import org.junit.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.awaitCancellation
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class WearFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val server = MockWebServer()
    private val calls = LinkedBlockingQueue<com.google.gson.JsonObject>()
    private val replies = LinkedBlockingQueue<String>()
    private val ptyInputs = LinkedBlockingQueue<String>()
    private val ptyListener = object : WebSocketListener() {
        override fun onOpen(ws: WebSocket, response: Response) { ws.send("hermes-pty-fixture\r\n".encodeUtf8()) }
        override fun onMessage(ws: WebSocket, text: String) { ptyInputs.add(text) }
        override fun onClosing(ws: WebSocket, code: Int, reason: String) { ws.close(code, reason) }
    }
    @Volatile private var peer: WebSocket? = null
    private val listener = object : WebSocketListener() {
        override fun onOpen(ws: WebSocket, response: Response) {
            peer = ws
            event(ws, "gateway.ready", json("{}"), "")
        }
        override fun onMessage(ws: WebSocket, text: String) {
            val frame = json(text)
            if (!frame.has("method")) { replies.add(text); return }
            calls.add(frame)
            val method = frame.string("method")
            val id = frame.get("id")
            if (method == "prompt.submit" && frame.obj("params").string("text") == "slow-fixture") return
            val result = when(method) {
                "session.create", "session.resume" -> json("""{"session_id":"live","stored_session_id":"stored","messages":[],"info":{"model":"fixture-model"}}""")
                "session.list" -> json("""{"sessions":[{"id":"stored","title":"Тестовая сессия"}]}""")
                "model.options" -> json("""{"providers":[{"slug":"provider","name":"Fixture","models":["fixture"]}]}""")
                "client.capabilities" -> json("""{"server_requests":true}""")
                "prompt.submit" -> if (frame.obj("params").string("text") == "fixture-rejected") json("""{"status":"rejected"}""") else json("""{"status":"streaming","user_row_id":17}""")
                else -> json("{}")
            }
            ws.send(body("jsonrpc" to "2.0", "id" to id, "result" to result).toString())
            if (method == "prompt.submit" && result.string("status") != "rejected") {
                event(ws, "message.delta", body("text" to "Ответ "))
                event(ws, "message.delta", body("text" to "сервера"))
                event(ws, "message.complete", body("text" to "Ответ сервера", "persisted_turn" to mapOf("user_row_id" to 17, "row_ids" to listOf(17,18), "complete" to true)))
            }
        }
        override fun onClosing(ws: WebSocket, code: Int, reason: String) { ws.close(code, reason) }
    }
    private fun event(ws: WebSocket, type: String, payload: com.google.gson.JsonObject, sid: String = "live") {
        ws.send(body("jsonrpc" to "2.0", "method" to "event", "params" to mapOf("type" to type, "session_id" to sid, "payload" to payload)).toString())
    }
    @Before fun start() {
        compose.runOnUiThread {
            compose.activity.setTurnScreenOn(true)
            compose.activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = if (request.path == "/api/ws") MockResponse().withWebSocketUpgrade(listener) else if (request.path?.startsWith("/api/pty") == true) MockResponse().withWebSocketUpgrade(ptyListener) else MockResponse().setBody("""{"auth_required":false,"auth_flows":[],"status":"ok"}""")
        }
        server.start()
        compose.runOnUiThread { (compose.activity.application as HermesApplication).runtime.forget() }
        compose.waitUntil(20000) { runCatching { compose.onRoot().fetchSemanticsNode() }.isSuccess }
    }
    @After fun stop() {
        compose.runOnUiThread { (compose.activity.application as HermesApplication).runtime.forget() }
        peer?.close(1000, "test done")
        server.shutdown()
    }
    @Test fun rotaryScrollMovesSettingsBothWaysAndKeepsDraftEditing() {
        node("Меню").performClick()
        node("Настройки").performClick()
        val scroll = compose.onNode(hasScrollToIndexAction())
        scroll.performScrollToIndex(0)
        fun position() = scroll.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        val start = position()
        rotary(-4f)
        compose.waitUntil(5000) { position() > start }
        val after = position()
        rotary(4f)
        compose.waitUntil(5000) { position() < after }
        node("Черновик сообщения").performTextInput("Прокрутка и ввод")
        val editing = position()
        rotary(4f)
        compose.waitUntil(5000) { position() < editing }
        Assert.assertEquals("Прокрутка и ввод", (compose.activity.application as HermesApplication).runtime.state.value.draft)
    }
    @Test fun wearSwipeBackKeepsDraftAndShowsScrollIndicator() {
        node("Меню").performClick()
        node("Настройки").performClick()
        node("Черновик сообщения").performTextInput("Черновик для публикации")
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        compose.onRoot().performTouchInput { swipeRight() }
        compose.waitUntil(5000) { compose.onAllNodesWithText("Ваш агент. На запястье.").fetchSemanticsNodes().isNotEmpty() }
        Assert.assertEquals("Черновик для публикации", (compose.activity.application as HermesApplication).runtime.state.value.draft)
        compose.onNodeWithTag("wear-position-indicator").assertExists()
    }
    private fun rotary(delta: Float) {
        compose.runOnUiThread {
            val pointer = android.view.MotionEvent.PointerProperties().apply { id = 0 }
            val coordinates = android.view.MotionEvent.PointerCoords().apply { setAxisValue(android.view.MotionEvent.AXIS_SCROLL, delta) }
            val now = android.os.SystemClock.uptimeMillis()
            val event = android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_SCROLL, 1, arrayOf(pointer), arrayOf(coordinates), 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_ROTARY_ENCODER, 0)
            try { compose.activity.dispatchGenericMotionEvent(event) } finally { event.recycle() }
        }
    }
    @Test fun connectChatApprovalAndSessionMenuWorkOnRoundWearScreen() {
        saveImage("connect")
        node("Далее").assertHeightIsAtLeast(48.dp)
        node("Адрес Dashboard").performTextInput(server.url("/").toString())
        compose.runOnUiThread { (compose.activity.application as HermesApplication).runtime.allowHttp(true) }
        node("Далее").performClick()
        node("Session token").performTextInput("fixture-token")
        saveImage("token")
        node("Подключиться").performClick()
        compose.waitUntil(20000) { (compose.activity.application as HermesApplication).runtime.state.value.connected }
        node("Сообщение Hermes").performTextInput("Привет")
        node("Отправить").performClick()
        compose.waitUntil(10000) { (compose.activity.application as HermesApplication).runtime.state.value.conversation.messages.any { it.text == "Ответ сервера" } }
        compose.waitUntil(5000) { !(compose.activity.application as HermesApplication).runtime.state.value.sending }
        Assert.assertEquals("", CredentialStore(compose.activity).load().draft)
        val userTextImage = node("Привет").captureToImage().asAndroidBitmap()
        var readableTextPixels = 0
        for (y in 0 until userTextImage.height) for (x in 0 until userTextImage.width) {
            val pixel = userTextImage.getPixel(x, y)
            if (android.graphics.Color.red(pixel) > 180 && android.graphics.Color.green(pixel) > 180 && android.graphics.Color.blue(pixel) > 180) readableTextPixels++
        }
        Assert.assertTrue("User message text has insufficient contrast", readableTextPixels > 10)
        node("Ответ сервера").assertIsDisplayed()
        saveImage("chat")
        val runtime = (compose.activity.application as HermesApplication).runtime
        compose.runOnUiThread { runtime.models() }
        compose.waitUntil(5000) { runtime.state.value.models == listOf(ModelRow("fixture", "provider")) }
        calls.clear()
        compose.runOnUiThread { runtime.switchModel(ModelRow("fixture", "provider")) }
        compose.waitUntil(5000) { calls.any { it.string("method") == "command.dispatch" } }
        val modelCall = calls.first { it.string("method") == "command.dispatch" }.obj("params")
        Assert.assertEquals("model", modelCall.string("name"))
        Assert.assertEquals("provider:fixture", modelCall.string("arg"))
        calls.clear()
        compose.runOnUiThread { runtime.rewrite(0, "edited") }
        compose.waitUntil(5000) { calls.any { it.string("method") == "prompt.submit" } }
        val edit = calls.first { it.string("method") == "prompt.submit" }.obj("params")
        Assert.assertEquals(17L, edit.get("truncate_before_row_id").asLong)
        Assert.assertTrue(edit.bool("confirm_truncate"))
        val alien = MockWebServer()
        alien.start()
        val alienAddress = alien.url("/").toString()
        try {
            compose.runOnUiThread { runtime.editEndpoint(alienAddress); runtime.status() }
            compose.waitUntil(5000) { calls.any { it.string("method") == "session.usage" } }
            Assert.assertNull(alien.takeRequest(300, TimeUnit.MILLISECONDS))
        } finally { alien.shutdown() }

        peer!!.send("""{"jsonrpc":"2.0","id":"srq-test","method":"approval","params":{"session_id":"live","request_id":"request-test","command":"echo hello","choices":["once","deny"]}}""")
        compose.waitUntil(10000) { (compose.activity.application as HermesApplication).runtime.state.value.conversation.requests.isNotEmpty() }
        node("Разрешить один раз").assertIsDisplayed()
        compose.onNodeWithText("Разрешить для сессии").assertDoesNotExist()
        saveImage("approval")
        compose.onNodeWithText("Разрешить один раз").performClick()
        Assert.assertEquals("once", json(replies.poll(5, TimeUnit.SECONDS) ?: error("No approval reply")).obj("result").string("choice"))
        val deviceFrame = """{"jsonrpc":"2.0","id":"device-test","method":"device.location","params":{"session_id":"live","question":"fixture"}}"""
        peer!!.send(deviceFrame)
        compose.waitUntil(5000) { runtime.state.value.conversation.requests.any { it.id == "device-test" } }
        val pending = runtime.state.value.conversation.requests.first { it.id == "device-test" }
        lateinit var deviceJob: kotlinx.coroutines.Job
        compose.runOnUiThread {
            runtime.pendingDevice = pending
            deviceJob = runtime.scope.launch { awaitCancellation() }
            runtime.deviceJobs[pending.id] = deviceJob
        }
        compose.activityRule.scenario.recreate()
        compose.runOnUiThread { Assert.assertEquals(pending, runtime.pendingDevice) }
        event(peer!!, "request.cancel", body("id" to pending.id))
        compose.waitUntil(5000) { deviceJob.isCancelled && runtime.pendingDevice == null }
        calls.clear()
        peer!!.close(1001, "reconnect fixture")
        compose.waitUntil(15000) { calls.any { it.string("method") == "session.resume" } && runtime.state.value.connected }
        Assert.assertEquals("stored", calls.first { it.string("method") == "session.resume" }.obj("params").string("session_id"))
        node("Меню").performClick()
        node("Сессии").assertHeightIsAtLeast(48.dp)
        saveImage("menu")
        node("Сессии").performClick()
        compose.waitUntil(10000) { (compose.activity.application as HermesApplication).runtime.state.value.sessions.isNotEmpty() }
        node("Тестовая сессия").assertIsDisplayed()
        saveImage("sessions")
        node("Назад").performClick()
        node("Меню").performClick()
        node("Терминал").performClick()
        compose.waitUntil(10000) { ptyInputs.any { it.startsWith("\u001b[RESIZE:") } }
        fun findTerminal(view: View): TerminalDisplay? {
            if (view is TerminalDisplay) return view
            if (view is ViewGroup) for (i in 0 until view.childCount) findTerminal(view.getChildAt(i))?.let { return it }
            return null
        }
        val terminalText = java.util.concurrent.atomic.AtomicReference("")
        compose.runOnUiThread { terminalText.set(findTerminal(compose.activity.window.decorView)?.textSnapshot() ?: "") }
        Assert.assertTrue(terminalText.get(), terminalText.get().contains("hermes-pty-fixture"))
        compose.onNodeWithText("Ввод").performClick()
        compose.onNodeWithText("Ввод терминала").performTextInput("fixture-input")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Enter"))
        compose.onNodeWithText("Enter").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Enter").performClick()
        compose.waitUntil(5000) { ptyInputs.any { it == "fixture-input\r" } }
        val backImage = compose.onNodeWithText("← Чат").captureToImage().asAndroidBitmap()
        var visibleLabelPixels = 0
        for (y in 0 until backImage.height) for (x in 0 until backImage.width) {
            val pixel = backImage.getPixel(x, y)
            if (android.graphics.Color.red(pixel) > 120 && android.graphics.Color.green(pixel) > 180 && android.graphics.Color.blue(pixel) < 170) visibleLabelPixels++
        }
        Assert.assertTrue("Terminal back label is covered", visibleLabelPixels > 10)
        saveImage("terminal")
        compose.onNodeWithText("← Чат").performClick()
        compose.runOnUiThread { runtime.disconnect() }
        Assert.assertEquals("", node("Session token").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }
    @Test fun tokenFieldIsResetWhenSwitchingServer() {
        node("Адрес Dashboard").performTextInput(server.url("/").toString())
        val runtime = (compose.activity.application as HermesApplication).runtime
        compose.runOnUiThread { runtime.allowHttp(true) }
        node("Далее").performClick()
        node("Session token").performTextInput("fixture-token")
        compose.runOnUiThread { runtime.editEndpoint("https://new.example.com") }
        Assert.assertEquals("", node("Session token").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }
    @Test fun offlineVoiceSettingsPreserveDraftWithoutConnecting() {
        val runtime = (compose.activity.application as HermesApplication).runtime
        node("Меню").performClick()
        node("Настройки").assertHeightIsAtLeast(48.dp)
        node("Настройки").performClick()
        node("Проверить русский голос").assertIsEnabled()
        node("Голосовой ввод").assertIsEnabled()
        node("Черновик сообщения").performTextInput("Проверка на часах")
        Assert.assertEquals("Проверка на часах", runtime.state.value.draft)
        Assert.assertFalse(runtime.state.value.connected)
        compose.activityRule.scenario.recreate()
        Assert.assertEquals("Проверка на часах", node("Черновик сообщения").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        saveImage("offline-settings")
        node("Очистить черновик").performClick()
        Assert.assertEquals("", runtime.state.value.draft)
        Assert.assertFalse(runtime.state.value.connected)
    }
    @Test fun sendAcknowledgementKeepsNewDraftAndRejectionKeepsUnsentText() {
        val runtime = (compose.activity.application as HermesApplication).runtime
        val address = server.url("/").toString()
        compose.runOnUiThread {
            runtime.editEndpoint(address)
            runtime.allowHttp(true)
            runtime.connect("fixture-token")
        }
        compose.waitUntil(20000) { runtime.state.value.connected }
        compose.runOnUiThread { runtime.draft("slow-fixture"); runtime.send() }
        compose.waitUntil(5000) { calls.any { it.string("method") == "prompt.submit" } }
        val submission = calls.first { it.string("method") == "prompt.submit" }
        compose.runOnUiThread { runtime.draft("Следующее сообщение") }
        peer!!.send(body("jsonrpc" to "2.0", "id" to submission.get("id"), "result" to mapOf("status" to "streaming", "user_row_id" to 17)).toString())
        compose.waitUntil(5000) { !runtime.state.value.sending }
        Assert.assertEquals("Следующее сообщение", runtime.state.value.draft)
        Assert.assertEquals("Следующее сообщение", CredentialStore(compose.activity).load().draft)
        event(peer!!, "message.complete", body("text" to "Готово"))
        compose.waitUntil(5000) { !runtime.state.value.conversation.streaming }
        compose.runOnUiThread { runtime.draft("fixture-rejected"); runtime.send() }
        compose.waitUntil(5000) { !runtime.state.value.sending && runtime.state.value.error.isNotEmpty() }
        Assert.assertEquals("fixture-rejected", runtime.state.value.draft)
        Assert.assertEquals("fixture-rejected", CredentialStore(compose.activity).load().draft)
    }
    private fun node(text: String): SemanticsNodeInteraction {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))
        return compose.onNodeWithText(text)
    }
    private fun saveImage(name: String) {
        compose.waitForIdle()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.getExternalFilesDir(null), "evidence/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
