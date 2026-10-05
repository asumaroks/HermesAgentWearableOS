package dev.sumarok.hermeswear

import android.app.*
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import androidx.core.app.NotificationCompat
import dev.sumarok.hermeswear.core.body
import kotlinx.coroutines.*

class ScreenCaptureService : Service() {
    companion object { @Volatile var activeRequest: String? = null; private set }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var closed = false
    private val runtime get() = (application as HermesApplication).runtime
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (activeRequest != null) return START_NOT_STICKY
        if (intent == null) { stopSelf(); return START_NOT_STICKY }
        activeRequest = intent.getStringExtra("request")
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("hermes-capture", "Снимок экрана", NotificationManager.IMPORTANCE_LOW))
        startForeground(44, NotificationCompat.Builder(this, "hermes-capture").setSmallIcon(R.drawable.ic_hermes).setContentTitle("Один снимок для Hermes").setContentText("Переключитесь на нужный экран").build())
        scope.launch {
            try {
                val result = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra("data", Intent::class.java) else @Suppress("DEPRECATION") intent.getParcelableExtra<Intent>("data")
                require(result != null) { "Нет разрешения на захват" }
                val q = runtime.state.value.conversation.requests.firstOrNull { it.id == activeRequest }
                require(q != null) { "Запрос уже отменён" }
                projection = getSystemService(MediaProjectionManager::class.java).getMediaProjection(intent.getIntExtra("code", Activity.RESULT_CANCELED), result)
                projection?.registerCallback(object : MediaProjection.Callback() { override fun onStop() { finish("Захват остановлен") } }, Handler(mainLooper))
                delay(4000)
                val metrics = resources.displayMetrics
                val width = metrics.widthPixels
                val height = metrics.heightPixels
                reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
                reader?.setOnImageAvailableListener({ source ->
                    val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                    image.use {
                        if (closed) return@use
                        val plane = image.planes[0]
                        val paddedWidth = plane.rowStride / plane.pixelStride
                        val padded = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
                        try {
                            padded.copyPixelsFromBuffer(plane.buffer)
                            val cropped = Bitmap.createBitmap(padded, 0, 0, width, height)
                            try {
                                val payload = DeviceActions.bitmap(cropped)
                                runtime.state.value.conversation.requests.firstOrNull { it.id == activeRequest }?.let { runtime.answer(it, body("value" to payload.toString())) }
                                finish(null)
                            } finally { if (cropped !== padded) cropped.recycle() }
                        } finally { padded.recycle() }
                    }
                }, Handler(mainLooper))
                display = projection?.createVirtualDisplay("Hermes single frame", width, height, metrics.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader?.surface, null, null)
                delay(12000)
                finish("Не удалось получить кадр")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { finish(e.message ?: "Захват недоступен") }
        }
        return START_NOT_STICKY
    }
    private fun finish(error: String?) {
        if (closed) return
        closed = true
        if (error != null) runtime.state.value.conversation.requests.firstOrNull { it.id == activeRequest }?.let { runtime.answer(it, body("error" to error)) }
        display?.release(); display = null
        reader?.close(); reader = null
        projection?.stop(); projection = null
        activeRequest = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy() { finish(null); scope.cancel(); super.onDestroy() }
}
