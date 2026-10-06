package dev.sumarok.hermeswear

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onPreRotaryScrollEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.sumarok.hermeswear.core.*
import kotlinx.coroutines.launch

private val Lime = Color(0xFFC6EF92)
private val Backdrop = Color.Black
private val Surface = Color(0xFF171D19)
private val Quiet = Color(0xFFAFB9B1)

@Composable
fun HermesScreen(runtime: HermesRuntime, onQr: () -> Unit, onVoice: () -> Unit, onFile: () -> Unit, onOauth: () -> Unit,
    onNotifications: (Boolean) -> Unit, onSpeak: (String) -> Unit, onDevice: (Question) -> Unit) {
    val state by runtime.state.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf("chat") }
    var step by rememberSaveable { mutableIntStateOf(0) }
    var token by remember(state.endpoint) { mutableStateOf("") }
    var rewrite by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var reportedText by rememberSaveable { mutableStateOf("") }
    val round = androidx.compose.ui.platform.LocalConfiguration.current.isScreenRound
    val context = LocalContext.current
    val navigateBack: () -> Unit = {
        when {
            state.terminal -> runtime.terminal(false)
            page != "chat" -> page = "chat"
            step > 0 -> step = 0
            else -> (context as? android.app.Activity)?.finish()
        }
    }
    MaterialTheme(colorScheme = darkColorScheme(primary = Lime, onPrimary = Backdrop, background = Backdrop, surface = Surface, onSurface = Color(0xFFE9EDE5), secondary = Quiet), typography = Typography(bodyMedium = androidx.compose.ui.text.TextStyle(fontSize = 13.sp), titleMedium = androidx.compose.ui.text.TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold))) {
        BackHandler(enabled = page != "chat" || step > 0 || state.terminal) {
            when { state.terminal -> runtime.terminal(false); page != "chat" -> page = "chat"; else -> step = 0 }
        }
        androidx.wear.compose.material.SwipeToDismissBox(onDismissed = navigateBack) { background ->
        if (background) Box(Modifier.fillMaxSize().background(Backdrop)) else Box(Modifier.fillMaxSize().background(Backdrop)) {
            if (state.terminal) {
                Column(Modifier.fillMaxSize().padding(top = if (round) 32.dp else 12.dp, bottom = if (round) 30.dp else 0.dp)) {
                    TextButton(onClick = { runtime.terminal(false) }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("← Чат", fontSize = 12.sp) }
                    TerminalPane(runtime, Modifier.fillMaxWidth().weight(1f))
                }
            } else if (page == "report") {
                ReportPane(reportedText, onBack = { page = "chat" }) { text, reason -> ReportClient().submit(BuildConfig.REPORT_URL, text, reason, BuildConfig.VERSION_NAME) }
            } else key(page, step, state.connected) {
                val list = rememberLazyListState()
                val focus = remember { FocusRequester() }
                val scrollScope = rememberCoroutineScope()
                LaunchedEffect(focus) { focus.requestFocus() }
                LazyColumn(state = list, modifier = Modifier.fillMaxSize().imePadding().onPreRotaryScrollEvent { event ->
                    if (event.verticalScrollPixels == 0f) false else {
                        scrollScope.launch { list.scrollBy(event.verticalScrollPixels) }
                        true
                    }
                }.focusRequester(focus).focusable(), contentPadding = PaddingValues(start = if (round) 22.dp else 18.dp, end = if (round) 22.dp else 18.dp, top = if (round) 36.dp else 18.dp, bottom = if (round) 52.dp else 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text("HERMES", color = Lime, fontWeight = FontWeight.Bold, fontSize = 16.sp, letterSpacing = 1.sp)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Box(Modifier.size(5.dp).background(if (state.connected) Lime else Quiet, CircleShape))
                                    Text(if (page == "chat") state.phase else when(page) { "menu" -> "Управление"; "sessions" -> "Сессии"; "models" -> "Модели"; "tools" -> "Инструменты"; "settings" -> "Настройки"; else -> "Состояние" }, color = Quiet, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            TextButton(onClick = { page = if (page == "chat") "menu" else "chat" }, modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 6.dp)) {
                                Icon(if (page == "chat") Icons.Rounded.Menu else Icons.AutoMirrored.Rounded.ArrowBack, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (page == "chat") "Меню" else "Назад", fontSize = 12.sp)
                            }
                        }
                    }
                    if (state.error.isNotEmpty()) item {
                        Panel {
                            Text(state.error, color = Color(0xFFFFB3A7), fontSize = 12.sp)
                            TextButton(onClick = runtime::dismissError) { Text("Закрыть", fontSize = 12.sp) }
                        }
                    }
                    if (!state.connected && page == "chat") {
                        if (step == 0) {
                            item { Text("Ваш агент. На запястье.", color = Quiet, fontSize = 13.sp) }
                            item { Field(state.endpoint, runtime::editEndpoint, "Адрес Dashboard", keyboard = KeyboardType.Uri) }
                            item { if (BuildConfig.ALLOW_INSECURE_HTTP && state.endpoint.trim().startsWith("http://")) Toggle("Разрешить HTTP в доверенной сети", state.allowHttp, runtime::allowHttp) }
                            item { Action("Далее", enabled = state.endpoint.isNotBlank() && !state.connecting) { runtime.checkServer(); step = 1 } }
                            item { Action("Сканировать QR", secondary = true, onClick = onQr) }
                            item { Text("Укажите HTTPS-адрес или адрес LAN/VPN. Агент работает на вашем сервере.", color = Quiet, fontSize = 12.sp) }
                        } else {
                            item { Text(state.endpoint, color = Quiet, fontSize = 12.sp) }
                            if (BuildConfig.ALLOW_MANUAL_TOKEN) item { Field(token, { token = it }, "Session token", password = true) }
                            if (BuildConfig.ALLOW_MANUAL_TOKEN || !state.authRequired) item { Action(if (state.connecting) "Подключение…" else "Подключиться", enabled = !state.connecting) { runtime.connect(token); token = "" } }
                            if (state.nativeAuth) item { Action("Войти через браузер", secondary = true, enabled = !state.connecting, onClick = onOauth) }
                            item { Action(if (state.connecting) "Отмена" else "Изменить адрес", secondary = true) { runtime.disconnect(); step = 0 } }
                            item { Text(if (BuildConfig.ALLOW_MANUAL_TOKEN) "Token нужен для локального Dashboard. Для OAuth используйте вход через браузер. На часах без браузера можно использовать session token." else "Для защищённого Dashboard требуется native PKCE и браузер на часах. Пароль вводится только в форме сервера. Если native PKCE недоступен, обратитесь к владельцу Dashboard.", fontSize = 12.sp, color = Quiet) }
                        }
                    } else when(page) {
                        "menu" -> {
                            if (state.connected) {
                                item { Action("Новый чат") { runtime.newSession(); page = "chat" } }
                                item { NavigationAction("Сессии", "История разговоров", Icons.AutoMirrored.Rounded.Chat) { runtime.refreshSessions(); page = "sessions" } }
                                item { NavigationAction("Модели", "Модель ответа", Icons.Rounded.AutoAwesome) { runtime.models(); page = "models" } }
                                item { NavigationAction("Инструменты", "Действия Hermes", Icons.Rounded.Build) { page = "tools" } }
                                item { NavigationAction("Терминал", "Командная строка", Icons.Rounded.Terminal) { runtime.terminal(true); page = "chat" } }
                                item { NavigationAction("Состояние", "Связь с сервером", Icons.Rounded.Info) { runtime.status(); page = "status" } }
                            }
                            item { NavigationAction("Настройки", "Голос и подключение", Icons.Rounded.Settings) { page = "settings" } }
                        }
                        "sessions" -> {
                            item { Action("Обновить", true, onClick = { runtime.refreshSessions() }) }
                            if (state.sessions.isEmpty()) item { Text("Сохранённых сессий пока нет", color = Quiet) }
                            items(state.sessions) { row -> Panel { Text(row.title); Text(row.id.take(24), fontSize = 10.sp, color = Quiet); Action("Открыть", true) { runtime.selectSession(row.id); page = "chat" } } }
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
                        "privacy" -> {
                            item { Text("Конфиденциальность", fontSize = 16.sp) }
                            item { Text("Сообщения и выбранные файлы отправляются на Dashboard, который вы указали, и обрабатываются его моделью. Агент может выполнять инструменты после ваших подтверждений. Не отправляйте данные, которые не хотите передавать серверу.", fontSize = 12.sp) }
                            item { Text("Вход и черновик хранятся зашифрованно на часах. «Забыть подключение» удаляет локальный вход и черновик; история на сервере при этом сохраняется. Для удаления серверных данных обратитесь к владельцу Dashboard.", fontSize = 12.sp) }
                            item { Text("Голос обрабатывается системной речевой службой. Геопозиция, камера и один снимок экрана передаются только после согласия. Рекламы нет. Google-сканер QR может передавать Google технические сведения и идентификаторы для диагностики.", fontSize = 12.sp) }
                            item { Text("Жалоба на ответ отправляется издателю только по вашей кнопке: выбранный текст, причина и версия приложения. Пароли и история разговора автоматически не прикладываются.", fontSize = 12.sp) }
                            if (BuildConfig.SUPPORT_EMAIL.isNotBlank()) item { Text("Поддержка: ${BuildConfig.SUPPORT_EMAIL}", fontSize = 12.sp) }
                            if (BuildConfig.PRIVACY_URL.isNotBlank()) item { Action("Полная политика", secondary = true) {
                                runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(BuildConfig.PRIVACY_URL))) }.onFailure { runtime.error("Нет браузера для открытия полной политики") }
                            } }
                        }
                        "settings" -> {
                            item { Text(state.endpoint, color = Quiet, fontSize = 12.sp) }
                            item { Text("Проверка русского голоса", color = Lime, fontSize = 13.sp) }
                            item { Text("Dashboard не требуется. Голосовой ввод добавляет текст в черновик; отправка агенту выполняется отдельно.", color = Quiet, fontSize = 12.sp) }
                            item { Action("Проверить русский голос", true) { onSpeak("Здравствуйте! Это русский голос Hermes на ваших часах.") } }
                            item { Action("Голосовой ввод", true, onClick = onVoice) }
                            item { Field(state.draft, runtime::draft, "Черновик сообщения", multiline = true) }
                            item { Action("Очистить черновик", true, enabled = state.draft.isNotEmpty()) { runtime.draft("") } }
                            item { NavigationAction("Конфиденциальность", "Данные и их удаление", Icons.Rounded.PrivacyTip) { page = "privacy" } }
                            item { Text("Подключение", color = Lime, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                            item { Toggle("Фоновая связь и уведомления", state.notifications, onNotifications) }
                            item { Text("Android может ограничивать работу в фоне. Принудительная остановка завершает подключение.", fontSize = 12.sp, color = Quiet) }
                            item { Action("Отключиться", true) { runtime.disconnect(); page = "chat"; step = 0 } }
                            item { Action("Забыть подключение", true) { runtime.forget(); token = ""; page = "chat"; step = 0 } }
                            item { Text("Hermes Wear ${BuildConfig.VERSION_NAME}\nРусская речь • ваш сервер", color = Quiet, fontSize = 10.sp) }
                        }
                        else -> {
                            if (state.conversation.messages.isEmpty()) item {
                                Panel {
                                    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(26.dp), tint = Lime)
                                    Text("Чем помочь?", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                                    Text("Скажите задачу или напишите сообщение.", color = Quiet, fontSize = 12.sp, lineHeight = 17.sp)
                                }
                            }
                            items(state.conversation.messages) { msg -> MessageCard(msg, onSpeak) { reportedText = it; page = "report" } }
                            if (state.conversation.streaming) item { Text("Hermes работает…", color = Lime, fontSize = 12.sp) }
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
                androidx.wear.compose.material.PositionIndicator(lazyListState = list, modifier = Modifier.testTag("wear-position-indicator"))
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

@Composable internal fun Panel(containerColor: Color = Surface, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = containerColor, contentColor = MaterialTheme.colorScheme.onSurface)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}
@Composable internal fun Action(label: String, secondary: Boolean = false, enabled: Boolean = true, modifier: Modifier = Modifier.fillMaxWidth(), onClick: () -> Unit) {
    val icon = when (label) {
        "Голос", "Голосовой ввод" -> Icons.Rounded.Mic
        "Файл" -> Icons.Rounded.AttachFile
        "Отправить" -> Icons.Rounded.ArrowUpward
        "Новый чат" -> Icons.Rounded.Add
        "Сканировать QR" -> Icons.Rounded.QrCodeScanner
        else -> null
    }
    Button(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp), colors = ButtonDefaults.buttonColors(containerColor = if (secondary) Surface else Lime, contentColor = if (secondary) Lime else Backdrop)) {
        icon?.let { Icon(it, null, Modifier.size(18.dp)); Spacer(Modifier.width(5.dp)) }
        Text(label, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    }
}
@Composable private fun NavigationAction(label: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = Surface) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, Modifier.size(20.dp), tint = Lime)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(subtitle, fontSize = 10.sp, lineHeight = 14.sp, color = Quiet)
            }
        }
    }
}
@Composable internal fun Field(value: String, change: (String) -> Unit, label: String, password: Boolean = false, multiline: Boolean = false, keyboard: KeyboardType = KeyboardType.Text) {
    OutlinedTextField(value, change, modifier = Modifier.fillMaxWidth(), label = { Text(label, fontSize = 12.sp) }, textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, lineHeight = 19.sp), singleLine = !multiline, minLines = if (multiline) 2 else 1, maxLines = if (multiline) 6 else 1,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None, keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard), shape = RoundedCornerShape(18.dp))
}
@Composable private fun Toggle(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Text(label, Modifier.weight(1f), fontSize = 12.sp, lineHeight = 17.sp); Switch(checked, change) }
}
@Composable private fun MessageCard(message: Message, speak: (String) -> Unit, report: (String) -> Unit) {
    Panel(containerColor = if (message.role == "user") Color(0xFF1D2922) else Surface) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(if (message.role == "user") Icons.Rounded.Person else Icons.Rounded.AutoAwesome, null, Modifier.size(14.dp), tint = if (message.role == "user") Quiet else Lime)
            Text(if (message.role == "user") "ВЫ" else "HERMES", color = if (message.role == "user") Quiet else Lime, fontSize = 10.sp, letterSpacing = 0.8.sp, fontWeight = FontWeight.Bold)
        }
        androidx.compose.foundation.text.selection.SelectionContainer { Text(message.text, fontSize = 14.sp, lineHeight = 20.sp) }
        if (message.role == "assistant" && message.text.isNotBlank()) TextButton(onClick = { speak(message.text) }, modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(0.dp)) {
            Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text("Озвучить", fontSize = 12.sp)
        }
        if (message.role == "assistant" && message.text.isNotBlank()) TextButton(onClick = { report(message.text) }, modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(0.dp)) { Text("Пожаловаться", fontSize = 12.sp) }
    }
}
@Composable private fun ToolCard(tool: com.google.gson.JsonObject) {
    var expanded by remember(tool.string("tool_id")) { mutableStateOf(false) }
    Panel {
        Text("↳ ${tool.string("name", "Инструмент")}", color = Lime, fontSize = 12.sp)
        Text(when(tool.string("phase")) { "tool.complete" -> "Завершено"; "tool.generating" -> "Подготовка…"; else -> "Выполняется…" }, color = Quiet, fontSize = 10.sp)
        TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) { Text(if (expanded) "Скрыть" else "Подробнее", fontSize = 10.sp) }
        if (expanded) Text(tool.toString().take(16000), fontSize = 10.sp)
    }
}
