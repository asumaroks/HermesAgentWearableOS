package dev.sumarok.hermeswear.core

import com.google.gson.JsonObject
import com.google.gson.JsonElement

data class Message(val role: String, val text: String, val rowId: Long? = null)
data class Question(val id: String, val method: String, val params: JsonObject, val fallback: Boolean = false) {
    val choices: List<String> get() {
        val supplied = params.array("choices").mapNotNull {
            if (it.isJsonPrimitive) it.asString else if (it.isJsonObject) it.asJsonObject.string("value", it.asJsonObject.string("id")) else null
        }.filter { it in setOf("once", "session", "always", "deny") }
        return if (params.has("choices")) supplied else listOf("once", "session", "deny")
    }
}
data class Conversation(
    val liveId: String = "", val storedId: String = "", val messages: List<Message> = emptyList(),
    val streaming: Boolean = false, val requests: List<Question> = emptyList(), val tools: List<JsonObject> = emptyList(),
    val info: JsonObject = JsonObject(), val segmentSealed: Boolean = false
) {
    fun request(frame: JsonObject): Conversation {
        val params = frame.obj("params")
        val sid = params.string("session_id")
        if (sid.isNotEmpty() && sid != liveId) return this
        val q = Question(frame.string("id"), frame.string("method"), params)
        return copy(requests = requests.filterNot { it.id == q.id } + q)
    }
    fun event(method: String, params: JsonObject): Conversation {
        if (method == "request.cancel") return copy(requests = requests.filterNot { it.id == params.string("id") })
        val sid = params.string("session_id")
        if (sid.isNotEmpty() && sid != liveId && sid != storedId) return this
        return when (method) {
            "message.delta" -> {
                val text = params.string("text", params.string("delta"))
                val last = messages.lastOrNull()
                val next = if (streaming && !segmentSealed && last?.role == "assistant") messages.dropLast(1) + last.copy(text = last.text + text) else messages + Message("assistant", text)
                copy(messages = next, streaming = true, segmentSealed = false)
            }
            "message.interim" -> {
                val text = params.string("text")
                val next = if (streaming && !segmentSealed && messages.lastOrNull()?.role == "assistant") messages.dropLast(1) + messages.last().copy(text = text) else if (text.isNotEmpty()) messages + Message("assistant", text) else messages
                copy(messages = next, streaming = true, segmentSealed = true)
            }
            "message.complete" -> {
                val text = params.string("text").ifEmpty { messages.lastOrNull()?.takeIf { streaming && !segmentSealed && it.role == "assistant" }?.text ?: "" }
                val next = if (streaming && !segmentSealed && messages.lastOrNull()?.role == "assistant") messages.dropLast(1) + messages.last().copy(text = text) else if (text.isNotEmpty()) messages + Message("assistant", text) else messages
                val persisted = params.obj("persisted_turn")
                val userRow = persisted.get("user_row_id")?.takeIf { !it.isJsonNull }?.asLong
                val userIndex = next.indexOfLast { it.role == "user" }
                val addressed = next.mapIndexed { index, message -> if (index == userIndex && userRow != null) message.copy(rowId = userRow) else message }
                copy(messages = addressed, streaming = false, segmentSealed = false)
            }
            "tool.start", "tool.generating", "tool.complete" -> {
                val tool = params.deepCopy().apply { addProperty("phase", method) }
                val id = params.string("tool_id")
                copy(tools = (tools.filterNot { id.isNotEmpty() && it.string("tool_id") == id } + tool).takeLast(60))
            }
            "session.info" -> copy(info = params)
            "session.usage" -> copy(info = info.deepCopy().apply { add("usage", params.obj("usage")) })
            else -> this
        }
    }
    companion object {
        fun restore(result: JsonObject): Conversation {
            val history = result.array("messages").filter { it.isJsonObject }.map { it.asJsonObject }.filter { it.string("display_kind") != "hidden" }.mapNotNull { row ->
                val role = row.string("role")
                if (role !in setOf("user", "assistant") && row.string("display_kind").isEmpty()) return@mapNotNull null
                val text = if (row.string("display_kind").isNotEmpty()) row.obj("display_metadata").string("display_text") else contentText(row.get("content") ?: row.get("text"))
                if (text.isEmpty()) null else Message(role, text, row.get("row_id")?.takeIf { it.isJsonPrimitive }?.asLong ?: row.get("_row_id")?.takeIf { it.isJsonPrimitive }?.asLong)
            }.toMutableList()
            val inflight = result.obj("inflight")
            if (inflight.string("display_kind") != "hidden") {
                val user = contentText(inflight.get("user"))
                val assistant = contentText(inflight.get("assistant"))
                if (user.isNotEmpty() && !(history.lastOrNull()?.role == "user" && history.lastOrNull()?.text == user)) history += Message("user", user)
                if (assistant.isNotEmpty()) history += Message("assistant", assistant)
            }
            var state = Conversation(result.string("session_id"), result.string("stored_session_id", result.string("session_key", result.string("resumed"))), history, inflight.bool("streaming") || result.bool("running"), info = result.obj("info"))
            result.array("open_requests").filter { it.isJsonObject }.forEach { state = state.request(it.asJsonObject) }
            val approval = result.obj("pending_approval")
            if (approval.keySet().isNotEmpty() && state.requests.none { it.method == "approval" }) state = state.copy(requests = state.requests + Question(approval.string("request_id"), "approval", approval, true))
            return state
        }
        fun contentText(value: JsonElement?): String = when {
            value == null || value.isJsonNull -> ""
            value.isJsonPrimitive -> value.asString
            value.isJsonArray -> value.asJsonArray.map { contentText(it) }.filter { it.isNotEmpty() }.joinToString("\n")
            value.isJsonObject -> value.asJsonObject.string("text", value.asJsonObject.string("content"))
            else -> ""
        }
    }
}
