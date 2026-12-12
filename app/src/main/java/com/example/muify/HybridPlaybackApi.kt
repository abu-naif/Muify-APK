package com.example.muify

import java.io.IOException
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

internal class HybridPlaybackApi(private val originProvider: () -> HttpUrl?, authenticatedClient: OkHttpClient) {
    constructor(origin: HttpUrl, authenticatedClient: OkHttpClient) : this({ origin }, authenticatedClient)
    // Read on every call: the user can change the server while the playback service is running.
    constructor(repository: HomeRepository) : this({ ServerConfig.baseUrl() }, repository.client)

    private val client = authenticatedClient.newBuilder().followRedirects(false)
        .followSslRedirects(false).build()
    val upstreamClient: OkHttpClient = client.newBuilder().cookieJar(CookieJar.NO_COOKIES)
        .authenticator(Authenticator.NONE).proxyAuthenticator(Authenticator.NONE).build()

    suspend fun prepare(
        videoId: String, formats: List<String>, requestId: UUID
    ): JsonObject {
        require(videoId.matches(Regex("[A-Za-z0-9_-]{11}")))
        return request("POST", "/api/playback/prepare/$videoId", buildJsonObject {
            put("requestId", requestId.toString())
            put("client", "android")
            put("hybridVersion", 1)
            put("supportedRepresentations", JsonArray(formats.map(::JsonPrimitive)))
        })
    }

    suspend fun status(id: String) = request("GET", sessionPath(id))
    suspend fun heartbeat(id: String) = request("POST", sessionPath(id) + "/heartbeat")
    suspend fun release(id: String) {
        request("DELETE", sessionPath(id))
    }

    suspend fun manifest(id: String, path: String): JsonObject {
        if (path != sessionPath(id) + "/manifest") throw IOException("Invalid hybrid manifest path")
        return request("GET", path)
    }

    fun originalRequest(id: String, representationId: String, path: String): Request.Builder {
        val expected = "/api/stream/original/${segment(id)}/${segment(representationId)}"
        if (path != expected) throw IOException("Invalid hybrid original stream path")
        return Request.Builder().url(serverUrl(path))
    }

    fun originalCall(request: Request): Call = client.newCall(request)

    private fun sessionPath(id: String) = "/api/playback/sessions/${segment(id)}"

    private fun segment(id: String): String {
        if (!id.matches(Regex("[A-Za-z0-9_-]{1,128}"))) throw IOException("Invalid hybrid identifier")
        return id
    }

    private fun serverUrl(path: String): HttpUrl {
        val origin = originProvider() ?: throw NoServerException()
        val url = origin.resolve(path) ?: throw IOException("Invalid hybrid endpoint")
        if (url.host != origin.host || url.port != origin.port || url.scheme != origin.scheme) {
            throw IOException("Unexpected hybrid endpoint origin")
        }
        return url
    }

    private suspend fun request(method: String, path: String, body: JsonObject? = null): JsonObject =
        suspendCancellableCoroutine { continuation ->
            val payload = when {
                body != null -> body.toString().toRequestBody("application/json".toMediaType())
                method == "POST" -> ByteArray(0).toRequestBody()
                else -> null
            }
            val call = client.newCall(Request.Builder().url(serverUrl(path)).method(method, payload).build())
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(IOException("Hybrid request failed"))
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val result = response.use {
                            if (!it.isSuccessful) throw HomeApiException(it.code, "Hybrid endpoint returned HTTP ${it.code}")
                            if (it.code == 204) JsonObject(emptyMap())
                            else Json.parseToJsonElement(it.body?.string().orEmpty()).jsonObject
                        }
                        if (continuation.isActive) continuation.resume(result)
                    } catch (error: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
                }
            })
        }
}
