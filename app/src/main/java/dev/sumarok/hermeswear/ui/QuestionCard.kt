package dev.sumarok.hermeswear

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import com.google.gson.*
import dev.sumarok.hermeswear.core.*

@Composable
internal fun QuestionCard(q: Question, runtime: HermesRuntime, device: (Question) -> Unit) {
    Panel {
        Text(when(q.method) { "approval" -> "Подтверждение команды"; "clarify" -> "Вопрос Hermes"; "device.location" -> "Доступ к геопозиции"; "device.camera" -> "Снимок камерой"; "device.screen" -> "Снимок экрана"; else -> "Защищённый ввод" }, fontSize = 14.sp)
        val description = q.params.string("description", q.params.string("prompt", q.params.string("question")))
        if (description.isNotBlank()) Text(description, fontSize = 12.sp)
        when(q.method) {
            "approval" -> {
                Text(q.params.string("command"), fontSize = 12.sp)
                q.choices.forEach { choice ->
                    Action(when(choice) { "once" -> "Разрешить один раз"; "session" -> "Разрешить для сессии"; "always" -> "Разрешать всегда"; else -> "Запретить" }, secondary = choice == "deny") { runtime.answer(q, body("choice" to choice)) }
                }
            }
            "clarify" -> Clarify(q, runtime)
            "device.location", "device.camera", "device.screen" -> {
                Text(when(q.method) { "device.location" -> "Приблизительная позиция будет передана агенту."; "device.camera" -> "Откроется системная камера. Снимок будет передан агенту."; else -> "Android запросит разрешение. Через 4 секунды будет снят один кадр." }, fontSize = 11.sp)
                Action("Разрешить один раз") { device(q) }
                Action("Отказать", true) { runtime.dismissDevice(q) }
            }
            else -> {
                var value by remember(q.id) { mutableStateOf("") }
                Field(value, { value = it }, "Значение", password = true)
                Action("Передать", enabled = value.isNotEmpty()) { runtime.answer(q, body("value" to value)); value = "" }
                Action("Отмена", true) { runtime.answer(q, body("value" to "")); value = "" }
            }
        }
    }
}

@Composable
private fun Clarify(q: Question, runtime: HermesRuntime) {
    val questions = q.params.array("questions").filter { it.isJsonObject }.map { it.asJsonObject }.ifEmpty { listOf(q.params) }
    val answers = remember(q.id) { mutableStateMapOf<String, JsonElement>() }
    questions.forEachIndexed { index, question ->
        val id = question.string("qid", question.string("id", "q${index + 1}"))
        Text(question.string("question", question.string("text", question.string("header"))), fontSize = 12.sp)
        val multi = question.bool("multi_select") || question.bool("multiple")
        question.array(if (question.has("choices")) "choices" else "options").forEach { option ->
            val label = if (option.isJsonPrimitive) option.asString else option.asJsonObject.string("label", option.asJsonObject.string("value"))
            val value = if (option.isJsonPrimitive) option.asString else option.asJsonObject.string("value", label)
            val selected = if (multi) answers[id]?.takeIf { it.isJsonArray }?.asJsonArray?.any { it.asString == value } == true else answers[id]?.takeIf { it.isJsonPrimitive }?.asString == value
            Action((if (selected) "✓ " else "") + label, true) {
                if (multi) {
                    val values = answers[id]?.takeIf { it.isJsonArray }?.asJsonArray?.map { it.asString }.orEmpty().toMutableList()
                    if (value in values) values.remove(value) else values.add(value)
                    answers[id] = Gson().toJsonTree(values)
                } else answers[id] = JsonPrimitive(value)
            }
        }
        var custom by remember(q.id, id) { mutableStateOf("") }
        Field(custom, { custom = it; answers[id] = JsonPrimitive(it) }, "Свой ответ")
    }
    Action("Ответить", enabled = answers.isNotEmpty()) {
        val values = answers.mapValues { (_, value) -> if (value.isJsonArray) value.asJsonArray.map { it.asString } else listOf(value.asString) }
        runtime.answer(q, clarifyReply(q, values))
    }
    Action("Пропустить", true) { runtime.answer(q, JsonObject()) }
}
