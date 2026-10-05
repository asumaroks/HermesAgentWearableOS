package dev.sumarok.hermeswear.core

import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.URI

class Endpoint private constructor(val base: String) {
    val secure: Boolean get() = base.startsWith("https://")
    fun http(path: String): String = base + "/" + path.trimStart('/')
    fun webSocket(path: String, query: Map<String, String> = emptyMap()): String {
        val builder = http(path).toHttpUrl().newBuilder()
        query.forEach { (k, v) -> if (v.isNotEmpty()) builder.addQueryParameter(k, v) }
        return builder.build().toString().replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
    }
    companion object {
        fun parse(raw: String): Endpoint {
            val trimmed = raw.trim()
            val uri = try { URI(trimmed) } catch (_: Exception) { throw IllegalArgumentException("Некорректный адрес сервера") }
            require(uri.scheme in setOf("https", "http") && !uri.host.isNullOrEmpty()) { "Введите http:// или https:// и адрес сервера" }
            require(uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null) { "Адрес не должен содержать пароль, параметры или фрагмент" }
            require(!uri.path.split('/').any { it == ".." || it == "." } && !uri.path.contains('\\')) { "Некорректный путь сервера" }
            val parsed = trimmed.toHttpUrl()
            return Endpoint(parsed.toString().trimEnd('/'))
        }
        fun fromQr(raw: String): Endpoint {
            if (!raw.trim().startsWith("{")) return parse(raw)
            val payload = try { json(raw) } catch (_: Exception) { throw IllegalArgumentException("Некорректный QR-код") }
            require(payload.keySet().all { it in setOf("endpoint", "url", "name", "id") }) { "QR содержит неподдерживаемые поля или секреты" }
            require(!(payload.has("url") && payload.has("endpoint"))) { "В QR два адреса сервера" }
            return parse(payload.string("endpoint", payload.string("url")))
        }
    }
}
