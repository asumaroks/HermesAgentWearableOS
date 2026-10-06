package dev.sumarok.hermeswear

import androidx.compose.runtime.Composable
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onPreRotaryScrollEvent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable internal fun ReportPane(message: String, onBack: () -> Unit, configured: Boolean = BuildConfig.REPORT_URL.isNotBlank(), send: suspend (String, String) -> String) {
    var text by rememberSaveable(message) { mutableStateOf(message.take(16000)) }
    var reason by rememberSaveable(message) { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var receipt by rememberSaveable(message) { mutableStateOf("") }
    var error by rememberSaveable(message) { mutableStateOf("") }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { focus.requestFocus() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        LazyColumn(state = list, modifier = Modifier.fillMaxSize().imePadding().onPreRotaryScrollEvent {
            scope.launch { list.scrollBy(it.verticalScrollPixels) }; true
        }.focusRequester(focus).focusable(), contentPadding = PaddingValues(horizontal = 22.dp, vertical = 40.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text("Жалоба на ответ", fontSize = 16.sp) }
            item { Text("Издателю отправятся только выбранный текст, причина и версия приложения. Удалите личные данные перед отправкой.", fontSize = 12.sp) }
            if (receipt.isNotEmpty()) {
                item { Text("Жалоба получена издателем", fontSize = 14.sp) }
                item { Text("Номер: $receipt", fontSize = 12.sp) }
            } else {
                item { Field(text, { text = it.take(16000) }, "Выбранный ответ", multiline = true) }
                item { Field(reason, { reason = it.take(2000) }, "Причина жалобы", multiline = true) }
                if (error.isNotEmpty()) item { Text(error, fontSize = 12.sp, color = Color(0xFFFFB3A7)) }
                if (!configured) item { Text("Приём жалоб издателем ещё не настроен.", fontSize = 12.sp) }
                item { Action(if (sending) "Отправка…" else "Отправить жалобу", enabled = configured && !sending && text.isNotBlank() && reason.isNotBlank()) {
                    sending = true; error = ""
                    scope.launch {
                        try { receipt = send(text, reason) }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) { error = e.message ?: "Отправка не удалась" }
                        finally { sending = false }
                    }
                } }
            }
            item { Action("Назад", secondary = true, enabled = !sending, onClick = onBack) }
        }
        androidx.wear.compose.material.PositionIndicator(lazyListState = list)
    }
}
