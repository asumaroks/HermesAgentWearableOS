package dev.sumarok.hermeswear

import android.app.*
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.gson.JsonObject
import dev.sumarok.hermeswear.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.selects.select
import java.io.IOException
import java.util.Base64

data class SessionRow(val id: String, val title: String)
data class ModelRow(val id: String, val provider: String)
data class WearState(
    val endpoint: String = "", val allowHttp: Boolean = false, val phase: String = "Отключено",
    val connected: Boolean = false, val connecting: Boolean = false, val error: String = "",
    val conversation: Conversation = Conversation(), val sessions: List<SessionRow> = emptyList(),
    val draft: String = "", val uploading: Boolean = false, val sending: Boolean = false, val notifications: Boolean = false,
    val authRequired: Boolean = false, val nativeAuth: Boolean = false, val models: List<ModelRow> = emptyList(),
    val serverStatus: String = "", val terminal: Boolean = false
)

class HermesRuntime(private val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store = CredentialStore(context)
    private var saved = runCatching { store.load() }.getOrElse { SavedConnection() }
    private val mutable = MutableStateFlow(WearState(endpoint = saved.endpoint, allowHttp = saved.allowHttp, notifications = saved.notifications, draft = saved.draft))
    val state = mutable.asStateFlow()
    private val auth = DashboardAuth()
    private var gateway: GatewayClient? = null
    private var connectionJob: Job? = null
    private var nativeJob: Job? = null
    private var sessionEpoch = 0L
    private var foreground = false
    private val knownMethods = setOf("approval", "clarify", "sudo", "secret", "vault.code", "vault.unlock_prompt", "device.location", "device.camera", "device.screen")
    var pendingDevice: Question? = null
    var cameraFile: java.io.File? = null
    val deviceJobs = mutableMapOf<String, Job>()
    private fun cancelDevice(id: String) {
        deviceJobs.remove(id)?.cancel()
        if (pendingDevice?.id == id) { pendingDevice = null; cameraFile?.delete(); cameraFile = null }
        if (ScreenCaptureService.activeRequest == id) context.stopService(Intent(context, ScreenCaptureService::class.java))
    }

    init {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("hermes-events", "Ответы и запросы Hermes", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel("hermes-connection", "Подключение Hermes", NotificationManager.IMPORTANCE_LOW))
    }
    fun foreground(value: Boolean) { foreground = value }
    fun editEndpoint(value: String) { mutable.update { it.copy(endpoint = value, error = "", authRequired = false, nativeAuth = false) } }
    fun allowHttp(value: Boolean) { mutable.update { it.copy(allowHttp = value) } }
    fun draft(value: String) {
        mutable.update { it.copy(draft = value) }
        saved = saved.copy(draft = value)
        runCatching { persist() }.onFailure { error("Не удалось сохранить черновик") }
    }
    fun error(message: String) { mutable.update { it.copy(error = message) } }
    fun dismissError() { error("") }
    private fun persist() { store.save(saved) }
    private fun endpoint(): Endpoint {
        val ep = Endpoint.parse(state.value.endpoint)
        require(ep.secure || BuildConfig.ALLOW_INSECURE_HTTP) { "Версия Google Play требует HTTPS-адрес Dashboard" }
        require(ep.secure || state.value.allowHttp) { "Для HTTP включите согласие на незашифрованное подключение" }
        return ep
    }
    fun checkServer() = action {
        val ep = endpoint()
        val status = auth.get(ep, "/api/status")
        mutable.update { it.copy(authRequired = status.bool("auth_required"), nativeAuth = status.array("auth_flows").any { f -> f.isJsonPrimitive && f.asString == "native_pkce" }, serverStatus = "Dashboard доступен") }
    }
    fun connect(sessionToken: String = "") {
        if (sessionToken.isNotEmpty() && !BuildConfig.ALLOW_MANUAL_TOKEN) { error("Используйте вход через браузер"); return }
        val ep = runCatching { endpoint() }.getOrElse { error(it.message.orEmpty()); return }
        if (saved.endpoint != ep.base) saved = SavedConnection(endpoint = ep.base, notifications = state.value.notifications, allowHttp = state.value.allowHttp, draft = state.value.draft)
        if (sessionToken.isNotEmpty()) saved = saved.copy(credential = Credential(sessionToken = sessionToken))
        saved = saved.copy(endpoint = ep.base, reconnect = true, allowHttp = state.value.allowHttp)
        runCatching { persist() }.onFailure { error(it.message.orEmpty()); return }
        startConnection(ep)
    }
    fun oauth(openBrowser: (String) -> Unit) {
        nativeJob?.cancel()
        nativeJob = scope.launch {
            try {
                val ep = endpoint()
                mutable.update { it.copy(connecting = true, phase = "Вход через браузер", error = "") }
                val tokens = NativeLogin.authorize(ep, openBrowser)
                saved = if (saved.endpoint == ep.base) saved.copy(credential = tokens) else SavedConnection(endpoint = ep.base, credential = tokens, notifications = state.value.notifications, allowHttp = state.value.allowHttp, draft = state.value.draft)
                connect()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { mutable.update { it.copy(connecting = false, phase = "Отключено", error = e.message ?: "Не удалось войти") } }
        }
    }
    fun reconnectSaved() {
        if (saved.reconnect && saved.endpoint.isNotEmpty() && connectionJob?.isActive != true) connect()
    }
    private fun startConnection(ep: Endpoint) {
        connectionJob?.cancel()
        gateway?.close()
        sessionEpoch++
        mutable.update { it.copy(endpoint = ep.base, connecting = true, connected = false, error = "", terminal = false) }
        maintainService()
        connectionJob = scope.launch {
            var attempt = 0
            while (isActive && saved.reconnect && saved.endpoint == ep.base) {
                val client = GatewayClient()
                var events: Job? = null
                try {
                    mutable.update { it.copy(phase = if (attempt == 0) "Подключение…" else "Восстановление связи…", connecting = true, error = "") }
                    if (saved.credential.refreshToken.isNotEmpty() && saved.credential.expiresAt <= System.currentTimeMillis() / 1000 + 60) {
                        val refreshed = auth.refresh(ep, saved.credential)
                        saved = saved.copy(credential = refreshed); persist()
                    }
                    val (url, headers) = try { auth.socket(ep, "/api/ws", saved.credential) } catch (e: HttpFailure) {
                        if (e.status !in setOf(401, 403) || saved.credential.refreshToken.isEmpty()) throw e
                        val refreshed = auth.refresh(ep, saved.credential)
                        saved = saved.copy(credential = refreshed); persist()
                        auth.socket(ep, "/api/ws", saved.credential)
                    }
                    val ready = CompletableDeferred<Unit>()
                    val gone = CompletableDeferred<Unit>()
                    events = launch {
                        for (frame in client.frames) {
                            if (frame.string("method") == "gateway.ready") ready.complete(Unit)
                            else if (frame.string("method") == "client.disconnected") { gone.complete(Unit); break }
                            else handle(frame)
                        }
                    }
                    client.connect(url, headers)
                    gateway = client
                    withTimeout(20000) {
                        select<Unit> {
                            gone.onAwait { throw IOException("Gateway отключился до завершения подключения") }
                            ready.onAwait { }
                        }
                    }
                    client.call("client.capabilities", body("server_requests" to true))
                    val result = if (saved.session.isNotEmpty()) {
                        try { client.call("session.resume", body("session_id" to saved.session)) }
                        catch (e: RpcException) { if (e.code !in setOf(4007, 404)) throw e; mutable.update { it.copy(error = "Сохранённая сессия недоступна. Открыт новый чат.") }; client.call("session.create", body("source" to "mobile")) }
                    } else client.call("session.create", body("source" to "mobile"))
                    installSession(result)
                    mutable.update { it.copy(connected = true, connecting = false, phase = "На связи") }
                    attempt = 0
                    refreshSessions()
                    acknowledgeApprovals()
                    gone.await()
                } catch (e: TimeoutCancellationException) {
                    ensureActive()
                    error("Сервер не ответил вовремя. Повторяем подключение.")
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    if (e is HttpFailure && e.status in setOf(401, 403)) {
                        saved = saved.copy(reconnect = false); persist()
                        error("Учётные данные недействительны. Войдите снова.")
                    } else error(e.message ?: "Не удалось подключиться")
                } finally {
                    events?.cancel()
                    client.close()
                    if (gateway === client) gateway = null
                    mutable.update { it.copy(connected = false, connecting = false, terminal = false) }
                }
                if (!saved.reconnect) break
                delay((1000L shl attempt.coerceAtMost(5)).coerceAtMost(30000))
                attempt++
            }
            mutable.update { it.copy(phase = "Отключено", connecting = false) }
            maintainService()
        }
    }
    private fun installSession(result: JsonObject) {
        val restored = Conversation.restore(result)
        mutable.update { it.copy(conversation = restored, terminal = false) }
        saved = saved.copy(session = restored.storedId.ifEmpty { restored.liveId }); persist()
    }
    private fun handle(frame: JsonObject) {
        val method = frame.string("method")
        if (frame.has("id")) {
            if (method !in knownMethods) { gateway?.unsupported(frame.string("id")); return }
            mutable.update { it.copy(conversation = it.conversation.request(frame)) }
            acknowledgeApprovals()
            notify("Требуется ваше подтверждение", 42)
        } else {
            val params = frame.obj("params")
            val before = state.value.conversation
            mutable.update { it.copy(conversation = it.conversation.event(method, params)) }
            if (method == "request.cancel") cancelDevice(params.string("id"))
            if (method == "message.complete" && (params.string("session_id").isEmpty() || params.string("session_id") in setOf(before.liveId, before.storedId))) {
                notify("Ответ Hermes готов", 43)
                refreshSessions()
            }
            if (method in setOf("error", "client.error")) error(params.string("message", "Ошибка Gateway"))
        }
    }
    private fun acknowledgeApprovals() {
        state.value.conversation.requests.filter { it.method == "approval" }.forEach { q ->
            scope.launch { runCatching { rpc("approval.received", sessionParams("request_id" to q.params.string("request_id", q.id))) } }
        }
    }
    suspend fun rpc(method: String, params: JsonObject = JsonObject()): JsonObject = (gateway ?: throw IllegalStateException("Gateway не подключён")).call(method, params)
    private fun sessionParams(vararg extras: Pair<String, Any?>) = body("session_id" to state.value.conversation.liveId, *extras)
    fun action(block: suspend () -> Unit): Job = scope.launch {
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { error(e.message ?: "Ошибка") }
    }
    fun refreshSessions() = action {
        val result = rpc("session.list", body("limit" to 100))
        val rows = result.array("sessions").filter { it.isJsonObject }.map { it.asJsonObject }.map { SessionRow(it.string("id", it.string("session_id")), it.string("title").ifEmpty { it.string("first_message").take(60).ifEmpty { "Без названия" } }) }
        mutable.update { it.copy(sessions = rows) }
    }
    fun newSession(model: ModelRow? = null) = action {
        sessionEpoch++
        val params = body("source" to "mobile").apply { model?.let { addProperty("model", it.id); if (it.provider.isNotEmpty()) addProperty("provider", it.provider) } }
        val epoch = sessionEpoch; val result = rpc("session.create", params); if (epoch == sessionEpoch) { installSession(result); refreshSessions() }
    }
    fun selectSession(id: String) = action { sessionEpoch++; val epoch = sessionEpoch; val result = rpc("session.resume", body("session_id" to id)); if (epoch == sessionEpoch) { installSession(result); acknowledgeApprovals() } }
    fun send(steer: Boolean = false) = action {
        val before = state.value
        val text = before.draft.trim()
        require(text.isNotEmpty()) { "Введите сообщение" }
        require(!before.uploading) { "Дождитесь загрузки файла" }
        require(!before.sending) { "Дождитесь отправки" }
        val sid = before.conversation.liveId
        mutable.update { it.copy(sending = true, conversation = if (steer) it.conversation else it.conversation.copy(messages = it.conversation.messages + Message("user", text), streaming = true)) }
        try {
            val result = rpc(if (steer) "session.steer" else "prompt.submit", body("session_id" to sid, "text" to text))
            if (state.value.conversation.liveId != sid) return@action
            result.get("user_row_id")?.takeIf { !it.isJsonNull }?.asLong?.let { row ->
                mutable.update { value -> val index = value.conversation.messages.indexOfLast { it.role == "user" }; value.copy(conversation = value.conversation.copy(messages = value.conversation.messages.mapIndexed { i, message -> if (i == index) message.copy(rowId = row) else message })) }
            }
            require(result.string("status") != "rejected") { "Hermes отклонил уточнение" }
            mutable.update { it.copy(draft = if (it.draft == before.draft) "" else it.draft) }
            draft(state.value.draft)
            result.string("stored_session_id").takeIf { it.isNotEmpty() }?.let { saved = saved.copy(session = it); persist() }
        } catch (e: Exception) {
            if (!steer && state.value.conversation.liveId == sid && state.value.conversation.messages.lastOrNull() == Message("user", text)) mutable.update { it.copy(conversation = it.conversation.copy(messages = it.conversation.messages.dropLast(1), streaming = false)) }
            throw e
        } finally {
            mutable.update { it.copy(sending = false) }
        }
    }
    fun stop() = action { rpc("session.interrupt", sessionParams()) }
    fun continueReply() { draft("Продолжи, пожалуйста."); send() }
    fun rewrite(ordinal: Int, text: String) = action {
        var current = state.value.conversation
        if (current.messages.filter { it.role == "user" }.getOrNull(ordinal)?.rowId == null && current.storedId.isNotEmpty()) {
            installSession(rpc("session.resume", body("session_id" to current.storedId)))
            current = state.value.conversation
        }
        val row = current.messages.filter { it.role == "user" }.getOrNull(ordinal)?.rowId
        require(row != null || current.storedId.isEmpty()) { "Адрес сообщения ещё не сохранён. Повторите после завершения ответа." }
        if (current.streaming) rpc("session.interrupt", sessionParams())
        val params = sessionParams("text" to text, "truncate_before_user_ordinal" to ordinal, "confirm_truncate" to true, "confirm_empty_truncate" to (ordinal == 0))
        row?.let { params.addProperty("truncate_before_row_id", it) }
        var accepted = false
        for (attempt in 0..9) {
            try { rpc("prompt.submit", params); accepted = true; break }
            catch (e: RpcException) { if (e.code != 4009 || attempt == 9) throw e; delay(400) }
        }
        if (accepted) installSession(rpc("session.resume", body("session_id" to current.storedId.ifEmpty { current.liveId })))
    }
    fun answer(q: Question, result: JsonObject) = action {
        if (state.value.conversation.requests.none { it.id == q.id }) return@action
        if (q.fallback) rpc("approval.respond", sessionParams("request_id" to q.params.string("request_id", q.id), "choice" to result.string("choice")))
        else require(gateway?.reply(q.id, result) == true) { "Ответ не отправлен. Карточка сохранена." }
        mutable.update { it.copy(conversation = it.conversation.copy(requests = it.conversation.requests.filterNot { r -> r.id == q.id })) }
    }
    fun dismissDevice(q: Question) = answer(q, body("error" to "User declined"))
    fun attach(uri: Uri) = action {
        val before = state.value
        require(before.connected && !before.uploading) { "Подключитесь к серверу" }
        mutable.update { it.copy(uploading = true) }
        try {
            val (name, mime, bytes) = withContext(Dispatchers.IO) {
                val resolver = context.contentResolver
                val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else "file" } ?: "file"
                val mime = resolver.getType(uri) ?: "application/octet-stream"
                val bytes = resolver.openInputStream(uri)?.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var count = input.read(buffer)
                    while (count >= 0) {
                        require(output.size() + count <= 12 * 1024 * 1024) { "Файл больше 12 МБ" }
                        output.write(buffer, 0, count); count = input.read(buffer)
                    }
                    output.toByteArray()
                } ?: throw IllegalArgumentException("Не удалось открыть файл")
                Triple(name, mime, bytes)
            }
            require(bytes.isNotEmpty()) { "Файл пуст" }
            val b64 = Base64.getEncoder().encodeToString(bytes)
            val method = when { mime.startsWith("image/") -> "image.attach_bytes"; mime == "application/pdf" -> "pdf.attach"; else -> "file.attach" }
            val params = attachmentParams(method, before.conversation.liveId, name, mime, b64)
            val result = rpc(method, params)
            if (state.value.conversation.liveId == before.conversation.liveId) {
                val ref = result.string("ref_text", result.string("text", "[Вложение: $name]"))
                draft(listOf(state.value.draft, ref).filter { t -> t.isNotBlank() }.joinToString("\n"))
            }
        } finally { mutable.update { it.copy(uploading = false) } }
    }
    fun models() = action {
        val result = rpc("model.options", sessionParams())
        mutable.update { it.copy(models = modelOptions(result).map { model -> ModelRow(model.id, model.provider) }) }
    }
    fun switchModel(model: ModelRow) = action {
        rpc("command.dispatch", sessionParams("name" to "model", "arg" to "${if (model.provider.isNotEmpty()) model.provider + ":" else ""}${model.id}"))
        mutable.update { it.copy(conversation = it.conversation.copy(info = it.conversation.info.deepCopy().apply { addProperty("model", model.id) })) }
    }
    fun status() = action {
        val status = auth.get(Endpoint.parse(saved.endpoint), "/api/status", saved.credential)
        val usage = rpc("session.usage", sessionParams())
        mutable.update { it.copy(serverStatus = "Dashboard: ${status.string("status", "доступен")}\nМодель: ${it.conversation.info.string("model", "по умолчанию")}\nИспользование: ${usage}") }
    }
    suspend fun terminalConnection(): Pair<String, Map<String, String>> {
        require(state.value.connected) { "Нет подключения" }
        return auth.socket(Endpoint.parse(saved.endpoint), "/api/pty", saved.credential, mapOf("resume" to state.value.conversation.storedId.ifEmpty { state.value.conversation.liveId }))
    }
    fun terminal(value: Boolean) { mutable.update { it.copy(terminal = value) } }
    fun notifications(value: Boolean) {
        saved = saved.copy(notifications = value); persist()
        mutable.update { it.copy(notifications = value) }
        maintainService()
    }
    private fun maintainService() {
        val intent = Intent(context, ConnectionService::class.java)
        if (saved.notifications && saved.reconnect) runCatching { ContextCompat.startForegroundService(context, intent) }.onFailure { error("Не удалось запустить фоновую связь: ${it.message}") }
        else context.stopService(intent)
    }
    private fun notify(text: String, id: Int) {
        if (!state.value.notifications || foreground) return
        val pending = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(context, "hermes-events").setSmallIcon(dev.sumarok.hermeswear.R.drawable.ic_hermes).setContentTitle("Hermes Wear").setContentText(text).setContentIntent(pending).setAutoCancel(true).build()
        runCatching { context.getSystemService(NotificationManager::class.java).notify(id, notification) }
    }
    fun disconnect() {
        state.value.conversation.requests.forEach { cancelDevice(it.id) }
        nativeJob?.cancel(); connectionJob?.cancel(); gateway?.close(); gateway = null; sessionEpoch++
        saved = saved.copy(reconnect = false); persist()
        mutable.update { it.copy(connected = false, connecting = false, phase = "Отключено", terminal = false, conversation = it.conversation.copy(requests = emptyList())) }
        maintainService()
    }
    fun forget() {
        disconnect(); store.clear(); saved = SavedConnection()
        mutable.value = WearState()
    }
}
