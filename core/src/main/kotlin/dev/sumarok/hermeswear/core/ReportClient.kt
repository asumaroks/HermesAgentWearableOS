package dev.sumarok.hermeswear.core

import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class ReportClient(client: OkHttpClient = OkHttpClient()) {
    private val transport = client.newBuilder().followRedirects(false).followSslRedirects(false).callTimeout(20, TimeUnit.SECONDS).build()
    suspend fun submit(address: String, message: String, reason: String, version: String): String = withContext(Dispatchers.IO) {
        val url = address.toHttpUrl()
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.fragment == null) { "Для жалобы нужен HTTPS-адрес издателя" }
        require(message.isNotBlank() && message.length <= 16000 && reason.isNotBlank() && reason.length <= 2000 && version.length in 1..32) { "Проверьте текст и причину жалобы" }
        val payload = body("message" to message, "reason" to reason, "app_version" to version).toString()
        transport.newCall(Request.Builder().url(url).post(payload.toRequestBody("application/json; charset=utf-8".toMediaType())).build()).execute().use { response ->
            check(response.isSuccessful) { "Издатель не принял жалобу (HTTP ${response.code})" }
            val source = response.body?.source() ?: error("Издатель не подтвердил получение жалобы")
            source.request(4097)
            check(source.buffer.size <= 4096) { "Некорректный ответ издателя" }
            val raw = source.readUtf8()
            val receipt = json(raw).string("receipt")
            check(receipt.isNotBlank() && receipt.length <= 64) { "Издатель не подтвердил получение жалобы" }
            receipt
        }
    }
}
