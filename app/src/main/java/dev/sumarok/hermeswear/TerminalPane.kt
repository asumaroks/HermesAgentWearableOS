package dev.sumarok.hermeswear

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalOutput
import dev.sumarok.hermeswear.core.json
import dev.sumarok.hermeswear.core.string
import kotlinx.coroutines.*
import okhttp3.*
import okio.ByteString
import java.util.concurrent.TimeUnit

class TerminalDisplay(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE; textSize = 12 * resources.displayMetrics.scaledDensity }
    private val cellWidth = paint.measureText("M")
    private val cellHeight = paint.fontSpacing
    var send: (ByteArray) -> Unit = {}
    private val output = object : TerminalOutput() {
        override fun write(data: ByteArray, offset: Int, count: Int) { send(data.copyOfRange(offset, offset + count)) }
        override fun titleChanged(oldTitle: String?, newTitle: String?) {}
        override fun onCopyTextToClipboard(text: String?) {}
        override fun onPasteTextFromClipboard() {}
        override fun onBell() {}
        override fun onColorsChanged() { invalidate() }
    }
    private val emulator = TerminalEmulator(output, 40, 12, cellWidth.toInt(), cellHeight.toInt(), 2000, null)
    var resize: (Int, Int) -> Unit = { _, _ -> }
    private var columns = 40
    private var rows = 12
    fun dimensions(): Pair<Int, Int> = columns to rows
    fun feed(bytes: ByteArray) { emulator.append(bytes, bytes.size); invalidate() }
    fun textSnapshot(): String = emulator.screen.getSelectedText(0, 0, columns - 1, rows - 1)
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        columns = (w / cellWidth).toInt().coerceAtLeast(10)
        rows = (h / cellHeight).toInt().coerceAtLeast(4)
        emulator.resize(columns, rows, cellWidth.toInt(), cellHeight.toInt())
        resize(columns, rows)
    }
    override fun onDraw(canvas: Canvas) {
        val checkpoint = canvas.save()
        canvas.clipRect(0, 0, width, height)
        canvas.drawColor(android.graphics.Color.BLACK)
        paint.color = android.graphics.Color.rgb(212, 242, 122)
        for (row in 0 until rows) {
            val line = emulator.screen.getSelectedText(0, row, columns - 1, row)
            canvas.drawText(line, 0f, row * cellHeight - paint.fontMetrics.ascent, paint)
        }
        if (emulator.shouldCursorBeVisible()) {
            val x = emulator.cursorCol * cellWidth
            val y = emulator.cursorRow * cellHeight
            paint.alpha = 100
            canvas.drawRect(x, y, x + cellWidth, y + cellHeight, paint)
            paint.alpha = 255
        }
        canvas.restoreToCount(checkpoint)
    }
}

@Composable
fun TerminalPane(runtime: HermesRuntime, modifier: Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val display = remember { TerminalDisplay(context) }
    val client = remember { OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build() }
    val scope = rememberCoroutineScope()
    val socket = remember { java.util.concurrent.atomic.AtomicReference<WebSocket?>() }
    var input by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    fun send(text: String) { socket.get()?.send(text) }
    DisposableEffect(Unit) {
        display.send = { socket.get()?.send(ByteString.of(*it)) }
        display.resize = { cols, rows -> send("\u001b[RESIZE:$cols;$rows]") }
        val job = scope.launch {
            try {
                val (address, headers) = runtime.terminalConnection()
                socket.set(client.newWebSocket(Request.Builder().url(address).apply { headers.forEach { (k, v) -> header(k, v) } }.build(), object : WebSocketListener() {
                    override fun onOpen(ws: WebSocket, response: Response) {
                        val (cols, rows) = display.dimensions()
                        ws.send("\u001b[RESIZE:$cols;$rows]")
                    }
                    override fun onMessage(ws: WebSocket, bytes: ByteString) { display.post { display.feed(bytes.toByteArray()) } }
                    override fun onMessage(ws: WebSocket, text: String) {
                        val control = runCatching { json(text) }.getOrNull()
                        if (control?.string("type") !in setOf("resume", "ready", "session")) display.post { display.feed(text.toByteArray()) }
                    }
                    override fun onClosing(ws: WebSocket, code: Int, reason: String) { ws.close(code, reason); display.post { display.feed("\r\nТерминал отключён ($code)\r\n".toByteArray()) } }
                    override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) { display.post { display.feed("\r\nТерминал недоступен\r\n".toByteArray()) } }
                }))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { display.feed("\r\n${e.message}\r\n".toByteArray()) }
        }
        onDispose { job.cancel(); socket.getAndSet(null)?.close(1000, "pane closed"); display.send = {}; display.resize = { _, _ -> }; client.dispatcher.executorService.shutdown(); client.connectionPool.evictAll() }
    }
    Column(modifier) {
        AndroidView(factory = { display }, modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp))
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), horizontalArrangement = Arrangement.Center) {
            TextButton(onClick = { editing = true }, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp), contentPadding = PaddingValues(2.dp)) { Text("Ввод", fontSize = 12.sp) }
            TextButton(onClick = { send("\u0003") }, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp), contentPadding = PaddingValues(2.dp)) { Text("Ctrl+C", fontSize = 12.sp) }
            TextButton(onClick = { send("\u001b") }, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp), contentPadding = PaddingValues(2.dp)) { Text("Esc", fontSize = 12.sp) }
        }
    }
    if (editing) androidx.compose.ui.window.Dialog(onDismissRequest = { editing = false }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        val controls = rememberLazyListState()
        Surface(Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color.Black) {
            Box {
            LazyColumn(state = controls, modifier = Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(horizontal = 22.dp, vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { OutlinedTextField(input, { input = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("Ввод терминала", fontSize = 12.sp) }, textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp)) }
                item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    TextButton(onClick = { send(input + "\r"); input = ""; editing = false }, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp), contentPadding = PaddingValues(4.dp)) { Text("Enter", fontSize = 12.sp) }
                    TextButton(onClick = { editing = false }, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp), contentPadding = PaddingValues(4.dp)) { Text("Отмена", fontSize = 12.sp) }
                } }
                listOf("←" to "\u001b[D", "↑" to "\u001b[A", "↓" to "\u001b[B", "→" to "\u001b[C", "Tab" to "\t").chunked(3).forEach { buttons ->
                    item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        buttons.forEach { (label, sequence) -> TextButton(onClick = { send(sequence) }, contentPadding = PaddingValues(2.dp), modifier = Modifier.size(48.dp)) { Text(label, fontSize = 12.sp) } }
                    } }
                }
            }
            androidx.wear.compose.material.PositionIndicator(lazyListState = controls)
            }
        }
    }
}
