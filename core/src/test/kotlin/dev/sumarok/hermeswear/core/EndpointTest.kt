package dev.sumarok.hermeswear.core

import kotlin.test.*

class EndpointTest {
    @Test fun preservesReverseProxyPrefix() {
        assertEquals("https://host.example/hermes", Endpoint.parse(" https://host.example/hermes/ ").base)
        assertEquals("wss://host.example/hermes/api/ws?ticket=a%2Bb", Endpoint.parse("https://host.example/hermes").webSocket("/api/ws", mapOf("ticket" to "a+b")))
    }
    @Test fun rejectsCredentialsAndUnexpectedSchemes() {
        listOf("https://user:pass@host", "https://host?token=secret", "https://host/#token", "file:///tmp/a", "javascript:alert(1)", "https://host/%2e%2e/a").forEach {
            assertFailsWith<IllegalArgumentException>(it) { Endpoint.parse(it) }
        }
    }
    @Test fun pairingRejectsSecretsAndUnknownFields() {
        assertEquals("https://host.example", Endpoint.fromQr("{\"endpoint\":\"https://host.example\",\"name\":\"Home\",\"id\":\"abc\"}").base)
        assertFailsWith<IllegalArgumentException> { Endpoint.fromQr("{\"endpoint\":\"https://host\",\"token\":\"secret\"}") }
        assertFailsWith<IllegalArgumentException> { Endpoint.fromQr("{\"endpoint\":\"https://host\",\"url\":\"https://other\"}") }
    }
}
