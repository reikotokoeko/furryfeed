package com.example.furryfeed.data

import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.io.IOException

// ---------- e621 ----------

data class PostsResponse(val posts: List<Post> = emptyList())

data class Post(
    val id: Long,
    val rating: String,
    val file: PostFile,
    val preview: PostPreview?,
    val tags: PostTags,
    val score: PostScore?,
)

data class PostFile(val ext: String?, val url: String?)
data class PostPreview(val url: String?)
data class PostScore(val total: Int = 0)

data class PostTags(
    val general: List<String> = emptyList(),
    val species: List<String> = emptyList(),
    val character: List<String> = emptyList(),
    val artist: List<String> = emptyList(),
    val meta: List<String> = emptyList(),
) {
    fun all(): List<String> = general + species + character + meta
}

interface E621Api {
    @GET("posts.json")
    suspend fun posts(
        @Query("tags") tags: String,
        @Query("limit") limit: Int = 40,
        @Query("page") page: Int? = null,
    ): PostsResponse
}

// ---------- общий HTTP-клиент ----------

class HttpError(val code: Int) : IOException("HTTP $code")

object Net {
    // e621 и Reddit требуют осмысленный User-Agent, иначе блокируют запросы
    const val USER_AGENT = "FurryFeed/1.0 (personal use Android app)"

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", USER_AGENT)
                        .build()
                )
            }
            .build()
    }

    fun e621Api(): E621Api =
        Retrofit.Builder()
            .baseUrl("https://e621.net/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(E621Api::class.java)
}

/** Выполняет запрос и возвращает тело ответа. Бросает [HttpError] при коде не 2xx. */
fun OkHttpClient.fetchBody(request: Request): String =
    newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw HttpError(response.code)
        response.body?.string().orEmpty()
    }
