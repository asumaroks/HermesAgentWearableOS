package dev.sumarok.hermeswear.core

import com.google.gson.JsonObject

fun attachmentParams(method: String, sid: String, name: String, mime: String, base64: String): JsonObject = when(method) {
    "image.attach_bytes", "pdf.attach" -> body("session_id" to sid, "filename" to name, "content_base64" to base64)
    "file.attach" -> body("session_id" to sid, "name" to name, "data_url" to "data:$mime;base64,$base64")
    else -> throw IllegalArgumentException("Неподдерживаемое вложение")
}
fun clarifyReply(question: Question, answers: Map<String, List<String>>): JsonObject {
    val strings = answers.mapValues { (_, values) -> values.joinToString(", ") }
    return if (question.params.array("questions").isEmpty()) body("answer" to strings.values.firstOrNull().orEmpty()) else body("answers" to strings)
}

data class ModelOption(val id: String, val provider: String)
fun modelOptions(result: JsonObject): List<ModelOption> = result.array("providers").filter { it.isJsonObject }.flatMap { entry ->
    val provider = entry.asJsonObject
    val slug = provider.string("slug")
    provider.array("models").filter { it.isJsonPrimitive && it.asJsonPrimitive.isString }.map { ModelOption(it.asString, slug) }
}.filter { it.id.isNotBlank() && it.provider.isNotBlank() }.distinct()
