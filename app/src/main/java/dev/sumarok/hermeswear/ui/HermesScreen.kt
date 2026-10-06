package dev.sumarok.hermeswear

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.sumarok.hermeswear.core.*

private val Lime = Color(0xFFD4F27A)
private val Backdrop = Color(0xFF101310)
private val Surface = Color(0xFF1D231D)
private val Quiet = Color(0xFF9CA797)

@Composable
fun HermesScreen(runtime: HermesRuntime, onQr: () -> Unit, onVoice: () -> Unit, onFile: () -> Unit, onOauth: () -> Unit,
    onNotifications: (Boolean) -> Unit, onSpeak: (String) -> Unit, onDevice: (Question) -> Unit) {
    val state by runtime.state.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf("chat") }
    var step by rememberSaveable { mutableIntStateOf(0) }
    var token by remember(state.endpoint) { mutableStateOf("") }
    var rewrite by remember { mutableStateOf<Pair<Int, String>?>(null) }
    val round = androidx.compose.ui.platform.LocalConfiguration.current.isScreenRound
    MaterialTheme(colorScheme = darkColorScheme(primary = Lime, onPrimary = Backdrop, background = Backdrop, surface = Surface, onSurface = Color(0xFFE9EDE5), secondary = Quiet), typography = Typography(bodyMedium = androidx.compose.ui.text.TextStyle(fontSize = 13.sp), titleMedium = androidx.compose.ui.text.TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold))) {
        BackHandler(enabled = page != "chat" || step > 0 || state.terminal) {
            when { state.terminal -> runtime.terminal(false); page != "chat" -> page = "chat"; else -> step = 0 }
        }
        Box(Modifier.fillMaxSize().background(Backdrop)) {
            if (state.terminal) {
                Column(Modifier.fillMaxSize().padding(top = if (round) 32.dp else 12.dp, bottom = if (round) 30.dp else 0.dp)) {
                    TextButton(onClick = { runtime.terminal(false) }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("← Чат", fontSize = 12.sp) }
                    TerminalPane(runtime, Modifier.fillMaxWidth().weight(1f))
                }
            } else key(page, step, state.connected) {
                val list = rememberLazyListState()
                LazyColumn(state = list, modifier = Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(horizontal = if (round) 25.dp else 18.dp, vertical = if (round) 42.dp else 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text("HERMES", color = Lime, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                Text(if (page == "chat") state.phase else when(page) { "menu" -> "Управление"; "sessions" -> "Сессии"; "models" -> "Модели"; "tools" -> "Инструменты"; "settings" -> "Настройки"; else -> "Состояние" }, color = Quiet, fontSize = 10.sp)
                            }
                            TextButton(onClick = { page = if (page == "chat") "menu" else "chat" }, contentPadding = PaddingValues(4.dp)) { Text(if (page == "chat") "Меню" else "Назад", fontSize = 11.sp) }
                        }
                    }
                    if (state.error.isNotEmpty()) item {
                        Panel {
                            Text(state.error, color = Color(0xFFFFB3A7), fontSize = 12.sp)
                            TextButton(onClick = runtime::dismissError) { Text("Закрыть", fontSize = 11.sp) }
                        }
                    }
                    if (!state.connected && page == "chat") {
                        if (step == 0) {
                            item { Text("Ваш агент. На запястье.", color = Quiet, fontSize = 13.sp) }
                            item { Field(state.endpoint, runtime::editEndpoint, "Адрес Dashboard", keyboard = KeyboardType.Uri) }
                            item { if (state.endpoint.trim().startsWith("http://")) Toggle("Разрешить HTTP в доверенной сети", state.allowHttp, runtime::allowHttp) }
                            item { Action("Далее", enabled = state.endpoint.isNotBlank() && !state.connecting) { runtime.checkServer(); step = 1 } }
                            item { Action("Сканировать QR", secondary = true, onClick = onQr) }
                            item { Text("Укажите HTTPS-адрес или адрес LAN/VPN. Агент работает на вашем сервере.", color = Quiet, fontSize = 11.sp) }
                        } else {
                            item { Text(state.endpoint, color = Quiet, fontSize = 11.sp) }
                            item { Field(token, { token = it }, "Session token", password = true) }
                            item { Action(if (state.connecting) "Подключение…" else "Подключиться", enabled = !state.connecting) { runtime.connect(token); token = "" } }
                            if (state.nativeAuth) item { Action("Войти через браузер", secondary = true, enabled = !state.connecting, onClick = onOauth) }
                            item { Action(if (state.connecting) "Отмена" else "Изменить адрес", secondary = true) { runtime.disconnect(); step = 0 } }
                            item { Text("Token нужен для локального Dashboard. Для OAuth используйте вход через браузер. На часах без браузера можно использовать session token.", fontSize = 11.sp, color = Quiet) }
                        }
                    } else when(page) {
                        "menu" -> {
                            if (state.connected) {
                                item { Action("Новый чат") { runtime.newSession(); page = "chat" } }
                                item { Action("Сессии", true) { runtime.refreshSessions(); page = "sessions" } }
                                item { Action("Модели", true) { runtime.models(); page = "models" } }
                                item { Action("Инструменты", true) { page = "tools" } }
                                item { Action("Терминал", true) { runtime.terminal(true); page = "chat" } }
                                item { Action("Состояние", true) { runtime.status(); page = "status" } }
                            }
                            item { Action("Настройки", true) { page = "settings" } }
                        }
                        "sessions" -> {
                            item { Action("Обновить", true, onClick = { runtime.refreshSessions() }) }
                            if (state.sessions.isEmpty()) item { Text("Сохранённых сессий пока нет", color = Quiet) }
                            items(state.sessions) { row -> Panel { Text(row.title); Text(row.id.take(24), fontSize = 9.sp, color = Quiet); Action("Открыть", true) { runtime.selectSession(row.id); page = "chat" } } }
                        }
                        "models" -> {
                            item { Text("Текущая: ${state.conversation.info.string("model", "по умолчанию")}", fontSize = 12.sp, color = Quiet) }
                            if (state.models.isEmpty()) item { Text("Каталог пуст. Сменить модель можно командой /model в чате.", color = Quiet) }
                            items(state.models) { model -> Panel { Text(model.id, fontSize = 12.sp); Text(model.provider, color = Quiet, fontSize = 10.sp); Action("Выбрать", true) { runtime.switchModel(model); page = "chat" } } }
                        }
                        "tools" -> {
                            if (state.conversation.tools.isEmpty()) item { Text("Здесь появятся вызовы инструментов агента", color = Quiet) }
                            items(state.conversation.tools) { tool -> ToolCard(tool) }
                        }
                        "status" -> item { Panel { Text(state.serverStatus.ifBlank { "Загрузка…" }, fontSize = 12.sp) } }
                        "settings" -> {
                            item { Text(state.endpoint, color = Quiet, fontSize = 11.sp) }
                            item { Text("Проверка русского голоса", color = Lime, fontSize = 13.sp) }
                            item { Text("Dashboard не требуется. Голосовой ввод добавляет текст в черновик; отправка агенту выполняется отдельно.", color = Quiet, fontSize = 11.sp) }
                            item { Action("Проверить русский голос", true) { onSpeak("Здравствуйте! Это русский голос Hermes на ваших часах.") } }
                            item { Action("Голосовой ввод", true, onClick = onVoice) }
                            item { Field(state.draft, runtime::draft, "Черновик сообщения", multiline = true) }
                            item { Action("Очистить черновик", true, enabled = state.draft.isNotEmpty()) { runtime.draft("") } }
                            item { Toggle("Фоновая связь и уведомления", state.notifications, onNotifications) }
                            item { Text("Android может ограничивать работу в фоне. Принудительная остановка завершает подключение.", fontSize = 11.sp, color = Quiet) }
                            item { Action("Отключиться", true) { runtime.disconnect(); page = "chat"; step = 0 } }
                            item { Action("Забыть подключение", true) { runtime.forget(); token = ""; page = "chat"; step = 0 } }
                            item { Text("Hermes Wear ${BuildConfig.VERSION_NAME}\nРусская речь • ваш сервер", color = Quiet, fontSize = 10.sp) }
                        }
                        else -> {
                            items(state.conversation.messages) { msg -> MessageCard(msg, onSpeak) }
                            if (state.conversation.streaming) item { Text("Hermes работает…", color = Lime, fontSize = 11.sp) }
                            state.conversation.tools.lastOrNull()?.let { tool -> item { ToolCard(tool) } }
                            items(state.conversation.requests, key = { it.id }) { q -> QuestionCard(q, runtime, onDevice) }
                            item { Field(state.draft, runtime::draft, "Сообщение Hermes", multiline = true) }
                            item {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Action("Голос", true, modifier = Modifier.weight(1f), onClick = onVoice)
                                    Action("Файл", true, enabled = !state.uploading && !state.conversation.streaming, modifier = Modifier.weight(1f), onClick = onFile)
                                }
                            }
                            item { Action(if (state.uploading) "Загрузка…" else if (state.conversation.streaming) "Уточнить задачу" else "Отправить", enabled = state.draft.isNotBlank() && !state.uploading && !state.sending) { runtime.send(state.conversation.streaming) } }
                            if (state.conversation.streaming) item { Action("Остановить", true, onClick = { runtime.stop() }) }
                            else if (state.conversation.messages.any { it.role == "user" }) {
                                item { Action("Продолжить", true, onClick = runtime::continueReply) }
                                item {
                                    val users = state.conversation.messages.filter { it.role == "user" }
                                    Action("Изменить последний запрос", true) { rewrite = (users.size - 1) to users.last().text }
                                }
                            }
                            item { Spacer(Modifier.height(12.dp)) }
                        }
                    }
                }
            }
        }
        rewrite?.let { edit ->
            var text by remember(edit) { mutableStateOf(edit.second) }
            AlertDialog(onDismissRequest = { rewrite = null }, title = { Text("Повторить ответ?") }, text = {
                Column { Text("Последний запрос и ответ будут заменены.", fontSize = 12.sp); Field(text, { text = it }, "Запрос", multiline = true) }
            }, confirmButton = { TextButton(onClick = { runtime.rewrite(edit.first, text); rewrite = null }, enabled = text.isNotBlank()) { Text("Повторить") } }, dismissButton = { TextButton(onClick = { rewrite = null }) { Text("Отмена") } })
        }
    }
}

@Composable internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Surface)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}
@Composable internal fun Action(label: String, secondary: Boolean = false, enabled: Boolean = true, modifier: Modifier = Modifier.fillMaxWidth(), onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 38.dp), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp), colors = ButtonDefaults.buttonColors(containerColor = if (secondary) Surface else Lime, contentColor = if (secondary) Lime else Backdrop)) { Text(label, fontSize = 12.sp) }
}
@Composable internal fun Field(value: String, change: (String) -> Unit, label: String, password: Boolean = false, multiline: Boolean = false, keyboard: KeyboardType = KeyboardType.Text) {
    OutlinedTextField(value, change, modifier = Modifier.fillMaxWidth(), label = { Text(label, fontSize = 10.sp) }, textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp), singleLine = !multiline, minLines = if (multiline) 2 else 1, maxLines = if (multiline) 6 else 1,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None, keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard), shape = RoundedCornerShape(12.dp))
}
@Composable private fun Toggle(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(label, Modifier.weight(1f), fontSize = 11.sp); Switch(checked, change) }
}
@Composable private fun MessageCard(message: Message, speak: (String) -> Unit) {
    Panel {
        Text(if (message.role == "user") "ВЫ" else "HERMES", color = if (message.role == "user") Quiet else Lime, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        androidx.compose.foundation.text.selection.SelectionContainer { Text(message.text, fontSize = 13.sp) }
        if (message.role == "assistant" && message.text.isNotBlank()) TextButton(onClick = { speak(message.text) }, contentPadding = PaddingValues(0.dp)) { Text("Озвучить", fontSize = 10.sp) }
    }
}
@Composable private fun ToolCard(tool: com.google.gson.JsonObject) {
    var expanded by remember(tool.string("tool_id")) { mutableStateOf(false) }
    Panel {
        Text("↳ ${tool.string("name", "Инструмент")}", color = Lime, fontSize = 11.sp)
        Text(when(tool.string("phase")) { "tool.complete" -> "Завершено"; "tool.generating" -> "Подготовка…"; else -> "Выполняется…" }, color = Quiet, fontSize = 10.sp)
        TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) { Text(if (expanded) "Скрыть" else "Подробнее", fontSize = 10.sp) }
        if (expanded) Text(tool.toString().take(16000), fontSize = 10.sp)
    }
}
