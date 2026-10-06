package dev.sumarok.hermeswear.core

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import kotlin.test.*

class ReportClientTest {
    private fun tlsServer(block: (MockWebServer, ReportClient) -> Unit) {
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").addSubjectAlternativeName("127.0.0.1").build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        MockWebServer().use { server ->
            server.useHttps(serverTls.sslSocketFactory(), false)
            server.start()
            block(server, ReportClient(OkHttpClient.Builder().sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager).build()))
        }
    }
    @Test fun sendsOnlyApprovedFieldsAndWaitsForReceipt() = tlsServer { server, reports ->
        server.enqueue(MockResponse().setBody("""{"receipt":"receipt-123"}"""))
        assertEquals("receipt-123", runBlocking { reports.submit(server.url("/v1/reports").newBuilder().host("localhost").build().toString(), "Выбранный ответ", "Причина", "0.2.0") })
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertNull(request.getHeader("Authorization"))
        assertNull(request.getHeader("Cookie"))
        assertNull(request.getHeader("X-Hermes-Session-Token"))
        val payload = json(request.body.readUtf8())
        assertEquals(setOf("message", "reason", "app_version"), payload.keySet())
        assertEquals("Выбранный ответ", payload.string("message"))
    }
    @Test fun rejectsRedirectAndMissingReceipt() = tlsServer { server, reports ->
        server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", "/another"))
        assertFails { runBlocking { reports.submit(server.url("/v1/reports").newBuilder().host("localhost").build().toString(), "Ответ", "Причина", "0.2.0") } }
        assertEquals(1, server.requestCount)
        server.enqueue(MockResponse().setBody("{}"))
        assertFails { runBlocking { reports.submit(server.url("/v1/reports").newBuilder().host("localhost").build().toString(), "Ответ", "Причина", "0.2.0") } }
    }
    @Test fun rejectsInsecureAndOversizeInput() {
        val reports = ReportClient()
        assertFails { runBlocking { reports.submit("http://example.com/v1/reports", "Ответ", "Причина", "0.2.0") } }
        assertFails { runBlocking { reports.submit("https://user:password@example.com/v1/reports", "Ответ", "Причина", "0.2.0") } }
        assertFails { runBlocking { reports.submit("https://example.com/v1/reports", "x".repeat(16001), "Причина", "0.2.0") } }
        assertFails { runBlocking { reports.submit("https://example.com/v1/reports", "Ответ", "", "0.2.0") } }
    }
}
