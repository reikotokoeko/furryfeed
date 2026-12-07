package com.example.furryfeed.data

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import java.io.IOException
import java.net.URLEncoder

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

fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")

private fun snippet(text: String): String = text.trim().replace(Regex("\\s+"), " ").take(80)

/** Разбирает JSON; если сайт вернул не JSON (заглушку, страницу блокировки), показывает начало ответа. */
fun parseJson(body: String): JsonElement =
    try {
        JsonParser.parseString(body)
    } catch (e: JsonParseException) {
        throw IOException("ответ не JSON: ${snippet(body)}")
    }

fun JsonElement.requireObject(): JsonObject =
    if (isJsonObject) asJsonObject else throw IOException("неожиданный ответ: ${snippet(toString())}")

fun JsonElement.requireArray(): JsonArray =
    if (isJsonArray) asJsonArray else throw IOException("неожиданный ответ: ${snippet(toString())}")

/** Короткое понятное описание ошибки вместо технических сообщений. */
fun friendlyError(e: Throwable): String = when (e) {
    is java.net.UnknownHostException -> "нет связи с сайтом"
    is java.io.InterruptedIOException -> "сайт долго не отвечает"
    is HttpError -> "ошибка ${e.code}"
    is com.google.gson.JsonParseException, is IllegalStateException -> "сайт ответил в неожиданном формате"
    else -> e.message?.take(100) ?: "ошибка"
}

private val htmlTag = Regex("<[^>]*>")
private val htmlBreak = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)

/** Превращает кусок HTML (подписи Mastodon и Telegram) в обычный текст. */
fun stripHtml(html: String?): String {
    if (html == null) return ""
    return html
        .replace(htmlBreak, "\n")
        .replace(htmlTag, "")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&#33;", "!")
        .trim()
}
