package dev.sumarok.hermeswear

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import com.google.gson.JsonObject
import dev.sumarok.hermeswear.core.body
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlin.coroutines.resume
import kotlin.math.round

object DeviceActions {
    suspend fun location(context: Context): JsonObject = withContext(Dispatchers.Main) {
        require(ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) { "Нет разрешения на геопозицию" }
        val manager = context.getSystemService(LocationManager::class.java)
        val providers = manager.getProviders(true)
        require(providers.isNotEmpty()) { "Геолокация отключена" }
        val provider = providers.firstOrNull { it == LocationManager.NETWORK_PROVIDER } ?: providers.first()
        val current = withTimeoutOrNull(15000) {
            suspendCancellableCoroutine<Location?> { continuation ->
                val signal = CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                manager.getCurrentLocation(provider, signal, context.mainExecutor) { location -> if (continuation.isActive) continuation.resume(location) }
            }
        }
        val location = current ?: providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
            ?: throw IllegalStateException("Позиция ещё не определена. Выйдите на открытое место и повторите запрос.")
        body("latitude" to round(location.latitude * 1000) / 1000, "longitude" to round(location.longitude * 1000) / 1000,
            "accuracy_m" to location.accuracy, "age_seconds" to ((System.currentTimeMillis() - location.time) / 1000).coerceAtLeast(0), "approximate" to true)
    }
    suspend fun image(bytes: ByteArray): JsonObject = withContext(Dispatchers.IO) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Не удалось прочитать изображение" }
        var sample = 1
        while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: throw IllegalArgumentException("Не удалось декодировать изображение")
        try { bitmap(decoded) } finally { decoded.recycle() }
    }
    fun bitmap(source: Bitmap): JsonObject {
        val scale = minOf(1f, 1280f / maxOf(source.width, source.height))
        val resized = if (scale < 1f) Bitmap.createScaledBitmap(source, (source.width * scale).toInt(), (source.height * scale).toInt(), true) else source
        try {
            var quality = 85
            var bytes: ByteArray
            do {
                bytes = ByteArrayOutputStream().use { output -> resized.compress(Bitmap.CompressFormat.JPEG, quality, output); output.toByteArray() }
                quality -= 15
            } while (bytes.size > 2 * 1024 * 1024 && quality >= 25)
            require(bytes.size <= 2 * 1024 * 1024) { "Изображение больше 2 МБ" }
            return body("mime" to "image/jpeg", "content_base64" to Base64.getEncoder().encodeToString(bytes), "width" to resized.width, "height" to resized.height)
        } finally { if (resized !== source) resized.recycle() }
    }
}
