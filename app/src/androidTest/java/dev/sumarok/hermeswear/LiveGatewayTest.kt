package dev.sumarok.hermeswear

import android.graphics.Bitmap
import android.view.WindowManager
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.test.platform.app.InstrumentationRegistry
import androidx.lifecycle.Lifecycle
import dev.sumarok.hermeswear.core.Endpoint
import org.junit.Assert
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import java.io.File

class LiveGatewayTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun rotaryScrollMovesConnectedMenu() {
        val address = InstrumentationRegistry.getArguments().getString("liveEndpoint").orEmpty()
        Assume.assumeTrue(address.isNotEmpty())
        val runtime = (compose.activity.application as HermesApplication).runtime
        Assert.assertEquals(Endpoint.parse(address).base, Endpoint.parse(runtime.state.value.endpoint).base)
        compose.waitUntil(60000) { runtime.state.value.connected }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        compose.onNodeWithText("Меню").performClick()
        val scroll = compose.onNode(hasScrollToIndexAction())
        fun position() = scroll.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        fun rotate(delta: Float) {
            compose.runOnUiThread {
                val pointer = android.view.MotionEvent.PointerProperties().apply { id = 0 }
                val coordinates = android.view.MotionEvent.PointerCoords().apply { setAxisValue(android.view.MotionEvent.AXIS_SCROLL, delta) }
                val now = android.os.SystemClock.uptimeMillis()
                val event = android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_SCROLL, 1, arrayOf(pointer), arrayOf(coordinates), 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_ROTARY_ENCODER, 0)
                try { compose.activity.dispatchGenericMotionEvent(event) } finally { event.recycle() }
            }
        }
        val start = position()
        rotate(-4f)
        compose.waitUntil(5000) { position() > start }
        val after = position()
        rotate(4f)
        compose.waitUntil(5000) { position() < after }
        Assert.assertTrue(runtime.state.value.connected)
    }

    @Test fun backgroundConnectionSurvivesActivityStop() {
        val address = InstrumentationRegistry.getArguments().getString("liveEndpoint").orEmpty()
        Assume.assumeTrue(address.isNotEmpty())
        val runtime = (compose.activity.application as HermesApplication).runtime
        Assert.assertEquals(Endpoint.parse(address).base, Endpoint.parse(runtime.state.value.endpoint).base)
        compose.waitUntil(60000) { runtime.state.value.connected }
        val before = runtime.state.value
        try {
            compose.runOnUiThread { runtime.notifications(true) }
            compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            Thread.sleep(25000)
            Assert.assertTrue(runtime.state.value.error, runtime.state.value.connected)
            Assert.assertEquals(before.conversation.storedId, runtime.state.value.conversation.storedId)
            Assert.assertEquals(before.draft, runtime.state.value.draft)
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            compose.waitUntil(10000) { runtime.state.value.connected }
        } finally {
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            compose.runOnUiThread { runtime.notifications(before.notifications) }
        }
    }

    @Test fun savedLoginRestoresRealReply() {
        val address = InstrumentationRegistry.getArguments().getString("liveEndpoint").orEmpty()
        Assume.assumeTrue(address.isNotEmpty())
        val runtime = (compose.activity.application as HermesApplication).runtime
        Assert.assertEquals(Endpoint.parse(address).base, Endpoint.parse(runtime.state.value.endpoint).base)
        compose.runOnUiThread { compose.activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        try {
            compose.waitUntil(60000) { runtime.state.value.connected }
            Assert.assertTrue(runtime.state.value.conversation.messages.any { it.role == "assistant" && it.text.contains("HERMES_WEAR_LIVE_OK") })
            val reply = hasText("HERMES_WEAR_LIVE_OK", substring = true) and !hasText("Проверка подключения Hermes Wear.", substring = true)
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(reply)
            compose.onNode(reply).assertIsDisplayed()
            val image = File(compose.activity.getExternalFilesDir(null), "evidence/live-restored.png").apply { parentFile!!.mkdirs() }
            image.outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            compose.runOnUiThread { compose.activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
    }

    @Test fun nativeLoginAndRealReply() {
        val args = InstrumentationRegistry.getArguments()
        val address = args.getString("liveEndpoint").orEmpty()
        Assume.assumeTrue(address.isNotEmpty())
        Assert.assertTrue(Endpoint.parse(address).secure)
        val runtime = (compose.activity.application as HermesApplication).runtime
        val authorize = File(compose.activity.filesDir, "live-authorize-url")
        authorize.delete()
        compose.runOnUiThread {
            compose.activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            runtime.editEndpoint(address)
            runtime.oauth { authorize.writeText(it, Charsets.UTF_8) }
        }
        try {
            compose.waitUntil(200000) { runtime.state.value.connected || (!runtime.state.value.connecting && runtime.state.value.error.isNotEmpty()) }
            Assert.assertTrue(runtime.state.value.error, runtime.state.value.connected)
            compose.runOnUiThread {
                runtime.draft("Проверка подключения Hermes Wear. Ответь только HERMES_WEAR_LIVE_OK. Не вызывай инструменты.")
                runtime.send(false)
            }
            compose.waitUntil(120000) {
                (!runtime.state.value.conversation.streaming && runtime.state.value.conversation.messages.any { it.role == "assistant" && it.text.contains("HERMES_WEAR_LIVE_OK") }) || runtime.state.value.error.isNotEmpty()
            }
            Assert.assertTrue(runtime.state.value.error, runtime.state.value.conversation.messages.any { it.role == "assistant" && it.text.contains("HERMES_WEAR_LIVE_OK") })
            Assert.assertFalse(runtime.state.value.conversation.streaming)
            val image = File(compose.activity.getExternalFilesDir(null), "evidence/live-gateway.png").apply { parentFile!!.mkdirs() }
            image.outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            authorize.delete()
            compose.runOnUiThread { compose.activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
    }
}
