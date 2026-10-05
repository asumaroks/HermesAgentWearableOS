package dev.sumarok.hermeswear.core

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class AuthTest {
    @Test fun verifiesStateBeforeRedeemingCallback() {
        assertEquals("abc", NativeLogin.callbackCode("/callback?state=ok&code=abc", "ok"))
        assertFailsWith<IllegalArgumentException> { NativeLogin.callbackCode("/callback?state=wrong&code=abc", "ok") }
        assertFailsWith<IllegalArgumentException> { NativeLogin.callbackCode("/callback?code=abc", "") }
    }
    @Test fun sendsSessionCredentialOnlyToSelectedServer() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("{\"ok\":true}"))
        server.start()
        try {
            val auth = DashboardAuth()
            auth.get(Endpoint.parse(server.url("/").toString()), "/api/status", Credential(sessionToken = "local-secret"))
            assertEquals("local-secret", server.takeRequest(2, java.util.concurrent.TimeUnit.SECONDS)?.getHeader("X-Hermes-Session-Token"))
        } finally { server.shutdown() }
    }
    @Test fun doesNotFollowRedirectWithCredential() = runBlocking {
        val server = MockWebServer()
        val other = MockWebServer()
        other.start()
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", other.url("/steal")))
        server.start()
        try {
            assertFails { DashboardAuth().get(Endpoint.parse(server.url("/").toString()), "/api/status", Credential(sessionToken = "secret")) }
            assertEquals(0, other.requestCount)
        } finally { server.shutdown(); other.shutdown() }
    }
}
