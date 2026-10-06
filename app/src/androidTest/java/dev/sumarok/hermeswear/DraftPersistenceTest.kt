package dev.sumarok.hermeswear

import android.content.Context
import android.content.ContextWrapper
import com.google.gson.Gson
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import dev.sumarok.hermeswear.core.Credential
import dev.sumarok.hermeswear.core.Endpoint
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert
import org.junit.Assume
import org.junit.Test
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class DraftPersistenceTest {
    @Test fun draftSurvivesSeparateProcess() {
        val args = InstrumentationRegistry.getArguments()
        val phase = args.getString("draftPhase").orEmpty()
        Assume.assumeTrue(phase.isNotEmpty())
        Assert.assertTrue(phase in setOf("seed", "restore"))
        val namespace = args.getString("draftNamespace").orEmpty()
        Assert.assertTrue(namespace.matches(Regex("draft-probe-[a-f0-9]{8,64}")))
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val isolated = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String, mode: Int) = target.getSharedPreferences("$namespace-$name", mode)
        }
        val runtime = HermesRuntime(isolated)
        try {
            if (phase == "seed") InstrumentationRegistry.getInstrumentation().runOnMainSync { runtime.draft("DRAFT_PROCESS_RESTORE Русский текст") }
            else {
                Assert.assertEquals("DRAFT_PROCESS_RESTORE Русский текст", runtime.state.value.draft)
                InstrumentationRegistry.getInstrumentation().runOnMainSync { runtime.draft("") }
                Assert.assertEquals("", CredentialStore(isolated).load().draft)
            }
        } finally {
            runtime.scope.cancel()
            if (phase == "restore") CredentialStore(isolated).clear()
        }
    }
    @Test fun tokenRefreshDoesNotOverwriteDraftTypedWhileWaiting() {
        for (expired in listOf(true, false)) {
            val target = InstrumentationRegistry.getInstrumentation().targetContext
            val namespace = "draft-refresh-${UUID.randomUUID()}"
            val isolated = object : ContextWrapper(target) {
                override fun getSharedPreferences(name: String, mode: Int) = target.getSharedPreferences("$namespace-$name", mode)
            }
            val started = CountDownLatch(1)
            val release = CountDownLatch(1)
            val server = MockWebServer()
            server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (request.path == "/auth/native/refresh") {
                        started.countDown()
                        if (!release.await(10, TimeUnit.SECONDS)) return MockResponse().setResponseCode(408)
                        return MockResponse().setBody("""{"access_token":"fixture-new","refresh_token":"fixture-refresh","expires_at":4102444800,"provider":"fixture"}""")
                    }
                    return MockResponse().setResponseCode(if (request.getHeader("Authorization") == "Bearer fixture-old") 401 else 422)
                }
            }
            server.start()
            val store = CredentialStore(isolated)
            store.save(SavedConnection(endpoint = Endpoint.parse(server.url("/").toString()).base, credential = Credential(accessToken = "fixture-old", refreshToken = "fixture-refresh", expiresAt = if (expired) 1 else 4102444800), allowHttp = true, draft = "До обновления"))
            val runtime = HermesRuntime(isolated)
            try {
                InstrumentationRegistry.getInstrumentation().runOnMainSync { runtime.connect() }
                Assert.assertTrue(started.await(10, TimeUnit.SECONDS))
                InstrumentationRegistry.getInstrumentation().runOnMainSync { runtime.draft("Введено во время обновления") }
                release.countDown()
                runBlocking { withTimeout(15000) { runtime.state.first { it.error.isNotEmpty() && !it.connecting } } }
                Assert.assertEquals("fixture-new", store.load().credential.accessToken)
                Assert.assertEquals("Введено во время обновления", store.load().draft)
            } finally {
                release.countDown()
                InstrumentationRegistry.getInstrumentation().runOnMainSync { runtime.disconnect(); runtime.scope.cancel() }
                store.clear()
                server.shutdown()
            }
        }
    }
    @Test fun previousSavedConnectionHasEmptyDraftAndKeepsCredentials() {
        val previous = Gson().fromJson("""{"endpoint":"https://example.test","credential":{"sessionToken":"fixture","accessToken":"","refreshToken":"","expiresAt":0,"provider":""},"session":"stored","notifications":true,"reconnect":true,"allowHttp":false}""", SavedConnection::class.java)
        Assert.assertEquals("", previous.draft)
        Assert.assertEquals("fixture", previous.credential.sessionToken)
        Assert.assertEquals("stored", previous.session)
        Assert.assertTrue(previous.reconnect)
    }
    @Test fun draftSurvivesRuntimeRestartAndClearsDurably() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val namespace = "draft-test-${UUID.randomUUID()}"
        val isolated = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String, mode: Int) = target.getSharedPreferences("$namespace-$name", mode)
        }
        val first = HermesRuntime(isolated)
        var restored: HermesRuntime? = null
        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { first.draft("PRIVATE_DRAFT Проверка русского черновика") }
            restored = HermesRuntime(isolated)
            Assert.assertEquals("PRIVATE_DRAFT Проверка русского черновика", restored.state.value.draft)
            val preferences = isolated.getSharedPreferences("connection", Context.MODE_PRIVATE)
            Assert.assertFalse(preferences.all.values.any { it.toString().contains("PRIVATE_DRAFT") })
            InstrumentationRegistry.getInstrumentation().runOnMainSync { restored.draft("") }
            val cleared = HermesRuntime(isolated)
            try { Assert.assertEquals("", cleared.state.value.draft) } finally { cleared.scope.cancel() }
        } finally {
            first.scope.cancel()
            restored?.scope?.cancel()
            isolated.getSharedPreferences("connection", Context.MODE_PRIVATE).edit().clear().commit()
        }
    }
}
