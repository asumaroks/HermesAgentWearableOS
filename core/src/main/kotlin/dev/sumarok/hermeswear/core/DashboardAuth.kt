package dev.sumarok.hermeswear.core

import com.google.gson.JsonObject
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit

data class Credential(val sessionToken: String = "", val accessToken: String = "", val refreshToken: String = "", val expiresAt: Long = 0, val provider: String = "")
class HttpFailure(val status: Int) : IOException("Ошибка сервера: HTTP $status")
class DashboardAuth {
    private val http = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    private fun headers(builder: Request.Builder, credential: Credential): Request.Builder = builder.apply {
        if (credential.accessToken.isNotEmpty()) header("Authorization", "Bearer ${credential.accessToken}")
        else if (credential.sessionToken.isNotEmpty()) header("X-Hermes-Session-Token", credential.sessionToken)
    }
    suspend fun get(endpoint: Endpoint, path: String, credential: Credential = Credential()): JsonObject = request(headers(Request.Builder().url(endpoint.http(path)), credential).build())
    suspend fun post(endpoint: Endpoint, path: String, data: JsonObject, credential: Credential = Credential()): JsonObject = request(headers(Request.Builder().url(endpoint.http(path)), credential).post(data.toString().toRequestBody("application/json".toMediaType())).build())
    private suspend fun request(request: Request): JsonObject = withContext(Dispatchers.IO) {
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HttpFailure(response.code)
            json(response.body?.string() ?: "{}")
        }
    }
    suspend fun refresh(endpoint: Endpoint, credential: Credential): Credential {
        val tokens = post(endpoint, "/auth/native/refresh", body("refresh_token" to credential.refreshToken, "provider" to credential.provider))
        return tokens(tokens)
    }
    fun tokens(data: JsonObject): Credential {
        require(data.string("access_token").isNotEmpty()) { "Сервер не вернул access_token" }
        return Credential(accessToken = data.string("access_token"), refreshToken = data.string("refresh_token"), expiresAt = data.get("expires_at")?.asLong ?: 0, provider = data.string("provider"))
    }
    suspend fun socket(endpoint: Endpoint, path: String, credential: Credential, extra: Map<String, String> = emptyMap()): Pair<String, Map<String, String>> {
        if (credential.accessToken.isNotEmpty()) {
            val ticket = post(endpoint, "/api/auth/ws-ticket", JsonObject(), credential).string("ticket")
            require(ticket.isNotEmpty()) { "Сервер не выдал WebSocket ticket" }
            return endpoint.webSocket(path, extra + ("ticket" to ticket)) to emptyMap()
        }
        return endpoint.webSocket(path, extra) to if (credential.sessionToken.isNotEmpty()) mapOf("X-Hermes-Session-Token" to credential.sessionToken) else emptyMap()
    }
}
object NativeLogin {
    fun callbackCode(path: String, expectedState: String): String {
        val url = ("http://127.0.0.1" + path).toHttpUrl()
        require(url.encodedPath == "/callback" && expectedState.isNotEmpty() && url.queryParameter("state") == expectedState) { "Неверный OAuth state" }
        require(url.queryParameter("error") == null) { "Вход отклонён" }
        return url.queryParameter("code")?.takeIf { it.isNotEmpty() } ?: throw IllegalArgumentException("Нет кода авторизации")
    }
    private fun random(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).apply { SecureRandom().nextBytes(this) })
    suspend fun authorize(endpoint: Endpoint, openBrowser: (String) -> Unit): Credential = withContext(Dispatchers.IO) {
        val verifier = random()
        val state = random()
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).use { listener ->
            listener.soTimeout = 180000
            val authorize = endpoint.http("/auth/native/authorize").toHttpUrl().newBuilder().addQueryParameter("code_challenge", challenge).addQueryParameter("code_challenge_method", "S256").addQueryParameter("state", state).addQueryParameter("redirect_uri", "http://127.0.0.1:${listener.localPort}/callback").build()
            withContext(Dispatchers.Main) { openBrowser(authorize.toString()) }
            var code = ""
            val deadline = System.currentTimeMillis() + 180000
            while (code.isEmpty() && System.currentTimeMillis() < deadline) {
                ensureActive()
                listener.soTimeout = 1000
                val incoming = try { listener.accept() } catch (_: java.net.SocketTimeoutException) { continue }
                incoming.use { connection ->
                    connection.soTimeout = 3000
                    val line = connection.getInputStream().bufferedReader().readLine().orEmpty().take(8192)
                    val path = line.split(' ').getOrNull(1).orEmpty()
                    val result = runCatching { callbackCode(path, state) }
                    val html = if (result.isSuccess) "<html><meta charset='utf-8'><body>Вход завершён. Вернитесь в Hermes Wear.</body></html>" else "<html><body>Invalid callback</body></html>"
                    val bytes = html.toByteArray()
                    connection.getOutputStream().write(("HTTP/1.1 ${if (result.isSuccess) "200 OK" else "400 Bad Request"}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray() + bytes)
                    if (result.isSuccess) code = result.getOrThrow()
                }
            }
            require(code.isNotEmpty()) { "Время входа истекло" }
            val auth = DashboardAuth()
            auth.tokens(auth.post(endpoint, "/auth/native/token", body("code" to code, "code_verifier" to verifier)))
        }
    }
}
