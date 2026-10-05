package dev.sumarok.hermeswear.core

import com.google.gson.*

fun json(text: String): JsonObject = JsonParser.parseString(text).asJsonObject
fun JsonObject.string(key: String, default: String = ""): String = get(key)?.takeIf { it.isJsonPrimitive }?.asString ?: default
fun JsonObject.obj(key: String): JsonObject = get(key)?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
fun JsonObject.array(key: String): List<JsonElement> = get(key)?.takeIf { it.isJsonArray }?.asJsonArray?.toList() ?: emptyList()
fun JsonObject.bool(key: String): Boolean = get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean ?: false
fun body(vararg pairs: Pair<String, Any?>): JsonObject = Gson().toJsonTree(mapOf(*pairs)).asJsonObject
