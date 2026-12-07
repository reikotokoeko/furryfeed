package com.example.furryfeed.data

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

class HttpError(val code: Int) : IOException("HTTP $code")

object Net {
    // e621 требует осмысленный User-Agent, иначе блокирует запросы
    const val USER_AGENT = "FurryFeed/1.0 (personal use Android app)"

    // Reddit отвечает 403 на нестандартные User-Agent, поэтому для него используем браузерный
    const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/124.0.0.0 Mobile Safari/537.36"

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            // Короткие таймауты, чтобы один медленный сайт не задерживал всю ленту
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request()
                chain.proceed(
                    if (request.header("User-Agent") == null) {
                        request.newBuilder().header("User-Agent", USER_AGENT).build()
                    } else {
                        request
                    }
                )
            }
            .build()
    }
}

/** Выполняет запрос и возвращает тело ответа. Бросает [HttpError] при коде не 2xx. */
fun OkHttpClient.fetchBody(request: Request): String =
    newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw HttpError(response.code)
        response.body?.string().orEmpty()
    }
