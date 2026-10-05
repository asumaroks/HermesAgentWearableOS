package dev.sumarok.hermeswear

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import dev.sumarok.hermeswear.core.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import java.io.File
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val runtime get() = (application as HermesApplication).runtime
    private var pendingDevice: Question?
        get() = runtime.pendingDevice
        set(value) { runtime.pendingDevice = value }
    private var cameraFile: File?
        get() = runtime.cameraFile
        set(value) { runtime.cameraFile = value }
    private var tts: TextToSpeech? = null
    private var russianVoice = false
    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(runtime::attach) }
    private val speech = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) {
            val spoken = it.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) runtime.draft(listOf(runtime.state.value.draft, spoken).filter { s -> s.isNotBlank() }.joinToString(" "))
        }
    }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { runtime.notifications(it) }
    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val q = pendingDevice
        if (q != null) {
            if (granted) locate(q) else runtime.answer(q, body("error" to "Location permission denied"))
            pendingDevice = null
        }
    }
    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val q = pendingDevice
        val file = cameraFile
        pendingDevice = null; cameraFile = null
        if (q != null && file != null) runtime.action {
            try {
                if (success) runtime.answer(q, body("value" to DeviceActions.image(file.readBytes()).toString()))
                else runtime.answer(q, body("error" to "Camera cancelled"))
            } finally { file.delete() }
        } else file?.delete()
    }
    private val projection = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val q = pendingDevice
        pendingDevice = null
        if (q != null) {
            if (it.resultCode == Activity.RESULT_OK && it.data != null) {
                val intent = Intent(this, ScreenCaptureService::class.java).putExtra("code", it.resultCode).putExtra("data", it.data).putExtra("request", q.id)
                ContextCompat.startForegroundService(this, intent)
            } else runtime.answer(q, body("error" to "Screen capture declined"))
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) russianVoice = (tts?.setLanguage(Locale.forLanguageTag("ru-RU")) ?: TextToSpeech.LANG_NOT_SUPPORTED) >= TextToSpeech.LANG_AVAILABLE
        }
        runtime.reconnectSaved()
        setContent {
            HermesScreen(runtime, onQr = ::scanQr, onVoice = ::recognize, onFile = { filePicker.launch(arrayOf("*/*")) },
                onOauth = { runtime.oauth { url -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
                onNotifications = ::toggleNotifications, onSpeak = ::speak, onDevice = ::device)
        }
    }
    override fun onStart() { super.onStart(); runtime.foreground(true) }
    override fun onStop() { runtime.foreground(false); super.onStop() }
    override fun onDestroy() { tts?.stop(); tts?.shutdown(); super.onDestroy() }
    private fun scanQr() {
        GmsBarcodeScanning.getClient(this).startScan().addOnSuccessListener { barcode ->
            runCatching { Endpoint.fromQr(barcode.rawValue.orEmpty()) }.onSuccess { runtime.editEndpoint(it.base) }.onFailure { runtime.error(it.message.orEmpty()) }
        }.addOnFailureListener { runtime.error("Сканер QR недоступен на этом устройстве. Введите адрес вручную.") }
    }
    private fun recognize() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU").putExtra(RecognizerIntent.EXTRA_PROMPT, "Сообщение Hermes")
        runCatching { speech.launch(intent) }.onFailure { runtime.error("На устройстве нет службы распознавания русской речи") }
    }
    private fun toggleNotifications(value: Boolean) {
        if (value && Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else runtime.notifications(value)
    }
    private fun speak(text: String) {
        if (!russianVoice) { runtime.error("Русский голос TTS недоступен. Установите русский голос в настройках устройства."); return }
        tts?.speak(text.take(TextToSpeech.getMaxSpeechInputLength()), TextToSpeech.QUEUE_FLUSH, null, "hermes-reply")
    }
    private fun device(q: Question) {
        if (pendingDevice != null || runtime.deviceJobs.isNotEmpty() || ScreenCaptureService.activeRequest != null) { runtime.error("Завершите текущий запрос устройства"); return }
        pendingDevice = q
        when (q.method) {
            "device.location" -> if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) { locate(q); pendingDevice = null } else locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            "device.camera" -> {
                val file = File(cacheDir, "captures/camera-${System.currentTimeMillis()}.jpg").apply { parentFile?.mkdirs() }
                cameraFile = file
                runCatching { camera.launch(FileProvider.getUriForFile(this, "$packageName.files", file)) }.onFailure {
                    file.delete(); cameraFile = null; pendingDevice = null
                    runtime.answer(q, body("error" to "Camera unavailable")); runtime.error("На устройстве нет доступной камеры")
                }
            }
            "device.screen" -> runCatching { projection.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent()) }.onFailure { pendingDevice = null; runtime.answer(q, body("error" to "Screen capture unavailable")) }
        }
    }
    private fun locate(q: Question) {
        runtime.deviceJobs[q.id] = runtime.scope.launch {
            try { runtime.answer(q, body("value" to DeviceActions.location(applicationContext).toString())) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { runtime.answer(q, body("error" to (e.message ?: "Location unavailable"))) }
            finally { runtime.deviceJobs.remove(q.id) }
        }
    }
}
