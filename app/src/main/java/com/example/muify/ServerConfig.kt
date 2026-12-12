package com.example.muify

import android.content.Context
import android.content.SharedPreferences
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** How the app runs. UNSET means the first-launch choice has not been made yet. */
enum class ServerMode { UNSET, SERVER, STANDALONE }

data class ServerSettings(val mode: ServerMode = ServerMode.UNSET, val url: String = "") {
    val connected: Boolean get() = mode == ServerMode.SERVER && url.isNotBlank()
}

/** Thrown instead of making a request when no Muify server is configured. */
class NoServerException : IOException("Not connected to a Muify server.")

/**
 * The user-chosen Muify server address and run mode. Kept in its own preferences file so
 * clearing the session or caches never forgets which server the user picked.
 */
object ServerConfig {
    private const val PREFS = "muify_server"
    private const val KEY_MODE = "mode"
    private const val KEY_URL = "url"

    @Volatile private var preferences: SharedPreferences? = null
    private val mutableState = MutableStateFlow(ServerSettings())
    val state: StateFlow<ServerSettings> = mutableState.asStateFlow()

    fun initialize(context: Context) {
        if (preferences != null) return
        synchronized(this) {
            if (preferences != null) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val mode = runCatching { ServerMode.valueOf(prefs.getString(KEY_MODE, null).orEmpty()) }
                .getOrDefault(ServerMode.UNSET)
            val url = prefs.getString(KEY_URL, null).orEmpty()
            mutableState.value = ServerSettings(if (mode == ServerMode.SERVER && url.isBlank()) ServerMode.UNSET else mode, url)
            preferences = prefs
        }
    }

    fun current(): ServerSettings = mutableState.value

    /** Base URL for API calls, or null when running without a server. */
    fun baseUrl(): HttpUrl? = current().takeIf { it.connected }?.url?.toHttpUrlOrNull()

    fun useServer(url: HttpUrl) = save(ServerSettings(ServerMode.SERVER, url.toString().trimEnd('/')))

    /** Keeps the last address so the user can switch back without retyping it. */
    fun useStandalone() = save(ServerSettings(ServerMode.STANDALONE, current().url))

    private fun save(settings: ServerSettings) {
        preferences?.edit()?.putString(KEY_MODE, settings.mode.name)?.putString(KEY_URL, settings.url)?.apply()
        mutableState.value = settings
    }

    /**
     * Turns what the user typed into a server origin. Adds https:// when no scheme is given and
     * keeps only scheme, host and port, because every Muify API path starts at the root.
     */
    fun normalize(input: String): HttpUrl? {
        val trimmed = input.trim().trimEnd('/')
        if (trimmed.isEmpty() || trimmed.any(Char::isWhitespace)) return null
        val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        val parsed = withScheme.toHttpUrlOrNull() ?: return null
        if (parsed.host.isBlank()) return null
        return HttpUrl.Builder().scheme(parsed.scheme).host(parsed.host).port(parsed.port).build()
    }

    private val probeClient by lazy {
        OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS).build()
    }

    /**
     * Checks that [url] answers like a Muify server: `GET /api/version` must return a JSON object.
     * A 401/403 with a JSON body still counts, since some servers protect that route.
     */
    suspend fun probe(url: HttpUrl) {
        val target = url.newBuilder().addPathSegment("api").addPathSegment("version").build()
        val request = Request.Builder().url(target).header("Accept", "application/json").build()
        suspendCancellableCoroutine { continuation ->
            val call = probeClient.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(
                        IOException("Could not reach ${url.host}. Check the address and your connection.", e)
                    )
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = response.use {
                        val text = it.body?.string().orEmpty()
                        val json = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                        val accepted = json != null && (it.isSuccessful || it.code == 401 || it.code == 403)
                        if (accepted) Result.success(Unit)
                        else Result.failure(IOException("${url.host} did not answer like a Muify server (HTTP ${it.code})."))
                    }
                    if (!continuation.isActive) return
                    result.fold({ continuation.resume(Unit) }, { continuation.resumeWithException(it) })
                }
            })
        }
    }
}
