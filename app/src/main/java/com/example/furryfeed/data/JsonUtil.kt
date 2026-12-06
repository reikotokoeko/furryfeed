package com.example.furryfeed.data

import com.google.gson.JsonArray
import com.google.gson.JsonObject

fun JsonObject.str(name: String): String? =
    get(name)?.takeIf { it.isJsonPrimitive }?.asString

fun JsonObject.obj(name: String): JsonObject? =
    get(name)?.takeIf { it.isJsonObject }?.asJsonObject

fun JsonObject.arr(name: String): JsonArray? =
    get(name)?.takeIf { it.isJsonArray }?.asJsonArray

fun JsonObject.bool(name: String): Boolean =
    get(name)?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false

fun JsonObject.int(name: String): Int =
    get(name)?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
