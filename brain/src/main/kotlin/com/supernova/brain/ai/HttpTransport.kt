package com.supernova.brain.ai

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class HttpResponse(val code: Int, val body: String, val headers: Map<String, String> = emptyMap())

/** Sends web requests. It's an interface so tests can fake the AI and weather services. */
interface HttpTransport {
    suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse

    /** A plain GET request (used for the weather). */
    suspend fun get(url: String): HttpResponse = throw UnsupportedOperationException("GET isn't supported here")
}

class OkHttpTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build(),
) : HttpTransport {

    override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse =
        execute(
            Request.Builder()
                .url(url)
                .apply { headers.forEach { (name, value) -> header(name, value) } }
                .post(body.toRequestBody(JSON))
                .build(),
        )

    override suspend fun get(url: String): HttpResponse = execute(Request.Builder().url(url).get().build())

    private suspend fun execute(request: Request): HttpResponse =
        suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val result = response.use { r ->
                            HttpResponse(r.code, r.body.string(), r.headers.associate { it.first.lowercase() to it.second })
                        }
                        if (cont.isActive) cont.resume(result)
                    } catch (e: IOException) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }
                }
            })
        }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
