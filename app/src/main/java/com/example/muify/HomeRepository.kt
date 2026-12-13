package com.example.muify

import android.content.Context
import android.app.ActivityManager
import java.io.File
import coil.disk.DiskCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import coil.ImageLoader
import coil.memory.MemoryCache
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlin.coroutines.resumeWithException


data class HomeTrack(
    val id: String, val title: String, val artist: String,
    val artworkUrl: String?, val favourite: Boolean,
    val duration: Long = 0L, val streamUrl: String? = null,
    val videoId: String? = null, val status: String = "ready",
    val album: String = ""
)
data class LibraryPlaylist(
    val id: String, val name: String, val description: String,
    val count: Int, val artworkUrl: String?
)
data class ServerLibrary(
    val tracks: List<HomeTrack>, val playlists: List<LibraryPlaylist>,
    val favourites: List<HomeTrack>, val stored: Int, val limit: Int
)
data class Membership(
    val status: String, val startsAt: Double?, val expiresAt: Double?, val adminAccess: Boolean,
    val canRequest: Boolean = true, val requestMessage: String = "", val rejectionReason: String = "",
    val requestedAt: Double? = null, val retryAt: Double? = null
)
data class AuthConfig(
    val registrationEnabled: Boolean = true,
    val invitationRequired: Boolean = false,
    val firstUser: Boolean = false
)
data class MuifyUser(
    val id: String, val username: String, val displayName: String, val role: String,
    val email: String, val subscription: Membership?, val avatarUrl: String = ""
) {
    fun isPremium(): Boolean = true
}
data class AccountSnapshot(
    val user: MuifyUser, val autoDownload: Boolean, val songs: Int, val likes: Int, val plays: Int
)
data class AppSettingsInfo(
    val user: MuifyUser, val autoDownload: Boolean, val musicBytes: Long, val diskFree: Long,
    val diskTotal: Long, val maxTracks: Int, val storedTracks: Int, val build: String
)
data class HistoryEntry(val id: String, val listenedSeconds: Double, val track: HomeTrack)
data class RecommendedSong(
    val videoId: String, val trackId: String?, val title: String, val artist: String,
    val album: String, val durationMs: Long, val artworkUrl: String?, val status: String,
    val streamUrl: String? = null
)
data class HomeHero(val title: String, val subtitle: String, val kicker: String, val tracks: List<HomeTrack>)
data class HomeShelf(val title: String, val subtitle: String, val artworkUrl: String?)
data class ServerHome(
    val greeting: String, val name: String, val hero: HomeHero?,
    val shelf: List<HomeShelf>, val tracks: List<HomeTrack>,
    val stats: ListeningStats,
    val recent: List<HomeTrack> = emptyList()
)
class HomeApiException(val status: Int, message: String) : IOException(message)

class HomeRepository(context: Context? = null) {
    // Keep the server-issued session across process restarts without storing account passwords.
    private val sessionPreferences = context?.applicationContext?.getSharedPreferences(
        "muify_session", Context.MODE_PRIVATE
    )
    // filesDir survives a cache clear, so the last home can paint before the network returns.
    private val homeCacheFile = context?.applicationContext?.filesDir?.let { File(it, "home.json") }
    private val recommendationCacheFile = context?.applicationContext?.filesDir?.let { File(it, "recommendations.json") }
    private val recommendationPlaysFile = context?.applicationContext?.filesDir?.let { File(it, "recommendation-plays.txt") }
    private val homeRecommendationRefresh = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val recommendationRefresh = homeRecommendationRefresh.asSharedFlow()
    private val libraryCacheFile = context?.applicationContext?.filesDir?.let { File(it, "library.json") }
    private val popularCacheFile = context?.applicationContext?.filesDir?.let { File(it, "popular.json") }
    private val searchedCacheFile = context?.applicationContext?.filesDir?.let { File(it, "searched.json") }
    private val cacheLock = Any()
    private val cookies = object : CookieJar {
        private var restored = false
        private var stored = emptyList<Cookie>()

        // OkHttp calls the jar on its network threads. The first request restores the session.
        private fun restoreIfNeeded() {
            if (restored) return
            restored = true
            val cookie = sessionPreferences?.getString("cookie", null)
                ?.let { raw -> ServerConfig.baseUrl()?.let { Cookie.parse(it, raw) } }
            if (cookie != null) {
                if (cookie.expiresAt > System.currentTimeMillis()) stored = listOf(cookie)
                else sessionPreferences?.edit()?.remove("cookie")?.apply()
            }
        }

        @Synchronized override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            restoreIfNeeded()
            stored = stored.filterNot { old -> cookies.any { it.name == old.name && it.domain == old.domain && it.path == old.path } } + cookies
            stored.firstOrNull { it.name == "senak_session" }?.let { cookie ->
                sessionPreferences?.edit()?.putString("cookie", cookie.toString())?.apply()
            }
        }
        @Synchronized override fun loadForRequest(url: HttpUrl): List<Cookie> {
            restoreIfNeeded()
            val now = System.currentTimeMillis()
            if (stored.any { it.name == "senak_session" && it.expiresAt <= now }) {
                clearPersistedSession()
            }
            return stored.filter { it.expiresAt > now && it.matches(url) }
        }

        @Synchronized fun clearPersistedSession() {
            stored = stored.filterNot { it.name == "senak_session" }
            sessionPreferences?.edit()?.remove("cookie")?.apply()
        }

        @Synchronized fun clearSession() = clearPersistedSession()
    }
    val client = OkHttpClient.Builder().cookieJar(cookies)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS).followRedirects(false).build()

    fun imageLoader(context: Context): ImageLoader {
        val app = context.applicationContext
        val memory = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val lowRam = memory.isLowRamDevice
        val memoryBytes = (memory.memoryClass.toLong() * 1024 * 1024 / 10)
            .coerceIn(4L * 1024 * 1024, 24L * 1024 * 1024)
        return ImageLoader.Builder(app)
            .okHttpClient(client)
            .memoryCache { MemoryCache.Builder(app).maxSizeBytes(memoryBytes.toInt()).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(app.cacheDir, "artwork"))
                    .maxSizeBytes(if (lowRam) 16L * 1024 * 1024 else 32L * 1024 * 1024)
                    .build()
            }
            // One decoder keeps a core free for the scroll thread while covers fill in.
            // Artwork URLs are stable, so revalidating Cache-Control during a fling only stalls the list.
            .bitmapFactoryMaxParallelism(1)
            .respectCacheHeaders(false)
            .crossfade(false)
            .build()
    }

    private fun clearSession() = cookies.clearSession()

    /** True when a session cookie is already stored. Used before the first frame so a signed-out launch does not paint Home. */
    fun hasSession(): Boolean {
        val raw = sessionPreferences?.getString("cookie", null) ?: return false
        val base = ServerConfig.baseUrl() ?: return false
        val cookie = Cookie.parse(base, raw) ?: return false
        if (cookie.name != "senak_session" || cookie.expiresAt <= System.currentTimeMillis()) {
            sessionPreferences?.edit()?.remove("cookie")?.apply()
            return false
        }
        return true
    }

    private suspend fun request(path: String, body: JsonObject? = null, method: String = "POST"): JsonObject {
        val base = ServerConfig.baseUrl() ?: throw NoServerException()
        val builder = Request.Builder().url(base.toString().trimEnd('/') + path)
        if (body != null) {
            val encoded = body.toString().toRequestBody("application/json".toMediaType())
            if (method == "PATCH") builder.patch(encoded) else builder.post(encoded)
        } else if (method == "DELETE") {
            builder.delete()
        }
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(builder.build())
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
                override fun onResponse(call: Call, response: Response) {
                    try {
                        val payload = response.use {
                            val text = it.body?.string().orEmpty()
                            val json = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
                            if (!it.isSuccessful) {
                                if (it.code == 401) {
                                    clearSession()
                                    clearCachedHome()
                                    clearCachedLibrary()
                                    clearSavedPlayback()
                                }
                                throw HomeApiException(it.code, json?.text("error") ?: "Server returned HTTP ${it.code}.")
                            }
                            json ?: throw IOException("Could not read the server response.")
                        }
                        if (continuation.isActive) continuation.resume(payload)
                    } catch (e: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                    }
                }
            })
        }
    }

    suspend fun authConfig(): AuthConfig {
        val payload = request("/api/auth/config")
        return AuthConfig(
            registrationEnabled = payload["registrationEnabled"]?.jsonPrimitive?.booleanOrNull ?: true,
            invitationRequired = payload["invitationRequired"]?.jsonPrimitive?.booleanOrNull ?: false,
            firstUser = payload["firstUser"]?.jsonPrimitive?.booleanOrNull ?: false
        )
    }

    suspend fun signIn(username: String, password: String, otp: String): MuifyUser {
        val payload = request("/api/login", buildJsonObject {
            put("username", username.trim()); put("password", password)
            if (otp.isNotBlank()) put("otp", otp.trim())
        })
        return parseUser(payload.getValue("user").jsonObject)
    }

    suspend fun signUp(
        displayName: String, email: String, username: String, invitation: String, password: String
    ): MuifyUser {
        val payload = request("/api/signup", buildJsonObject {
            put("username", username.trim())
            put("password", password)
            put("displayName", displayName.trim())
            if (email.isNotBlank()) put("email", email.trim())
            if (invitation.isNotBlank()) put("invitation", invitation.trim())
        })
        return parseUser(payload.getValue("user").jsonObject)
    }

    suspend fun subscriptionStatus(): MuifyUser =
        parseUser(request("/api/subscription/status").getValue("user").jsonObject)

    suspend fun requestSubscription(): MuifyUser {
        request("/api/subscription/request", buildJsonObject {})
        return subscriptionStatus()
    }

    suspend fun toggleFavourite(id: String): Boolean {
        val payload = request("/api/favourites/${java.net.URLEncoder.encode(id, "UTF-8")}", buildJsonObject {})
        return payload["favourite"]?.jsonPrimitive?.booleanOrNull ?: false
    }

    suspend fun setFavourite(id: String, favourite: Boolean): Boolean {
        val payload = if (favourite) {
            request("/api/favourites", buildJsonObject { put("trackId", id) })
        } else {
            request("/api/favourites/${java.net.URLEncoder.encode(id, "UTF-8")}", method = "DELETE")
        }
        return payload["favourite"]?.jsonPrimitive?.booleanOrNull
            ?: throw IOException("The server did not confirm the favourite change.")
    }

    suspend fun changePassword(currentPassword: String, newPassword: String) {
        request("/api/account/password", buildJsonObject {
            put("currentPassword", currentPassword)
            put("newPassword", newPassword)
        })
    }

    suspend fun uploadAvatar(imageBytes: ByteArray): MuifyUser {
        val b64 = android.util.Base64.encodeToString(imageBytes, android.util.Base64.NO_WRAP)
        val payload = request("/api/account/avatar", buildJsonObject {
            put("imageBase64", b64)
        })
        return parseUser(payload.getValue("user").jsonObject)
    }

    suspend fun library(): ServerLibrary = withContext(Dispatchers.Default) {
        val trackElements = mutableListOf<JsonElement>()
        var offset = 0
        var total = Int.MAX_VALUE
        var stored = 0
        var limit = 0
        var pages = 0
        while (offset < total && pages < 20) {
            val page = request("/api/tracks?scope=library&limit=1000&offset=$offset")
            val rows = page.getValue("tracks").jsonArray
            if (rows.isEmpty()) break
            trackElements.addAll(rows)
            total = page.number("total").toInt()
            stored = page.number("stored").toInt()
            limit = page.number("limit").toInt()
            offset += rows.size
            pages++
        }
        val playlists = request("/api/playlists")
        val favourites = request("/api/favourites")
        val snapshot = buildJsonObject {
            put("tracks", JsonArray(trackElements))
            put("playlists", playlistsWithFirstTrackArtwork(playlists.getValue("playlists").jsonArray))
            put("favourites", favourites.getValue("tracks"))
            put("stored", stored)
            put("limit", limit)
        }
        withContext(Dispatchers.IO) { writeCachedLibrary(snapshot.toString()) }
        parseLibrary(snapshot)
    }

    fun cachedLibrary(): ServerLibrary? {
        val file = libraryCacheFile ?: return null
        val text = synchronized(cacheLock) {
            runCatching { if (file.isFile) file.readText() else null }.getOrNull()
        } ?: return null
        val parsed = runCatching { parseLibrary(Json.parseToJsonElement(text).jsonObject) }.getOrNull()
        if (parsed == null) clearCachedLibrary()
        return parsed
    }

    fun clearCachedLibrary() {
        val file = libraryCacheFile ?: return
        synchronized(cacheLock) {
            file.delete()
            File(file.parentFile, "library.json.tmp").delete()
        }
    }

    private suspend fun playlistTrackRows(id: String): JsonArray =
        request("/api/playlists/" + encoded(id)).getValue("tracks").jsonArray

    private suspend fun playlistsWithFirstTrackArtwork(playlists: JsonArray): JsonArray = coroutineScope {
        val requests = Semaphore(4)
        JsonArray(playlists.map { element ->
            async {
                val playlist = element.jsonObject
                val count = (playlist["count"] as? JsonPrimitive)?.intOrNull
                val firstArtwork = try {
                    if (count == 0) null else requests.withPermit {
                        playlistTrackRows(playlist.getValue("id").jsonPrimitive.content)
                            .firstOrNull()?.jsonObject?.text("artworkUrl")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    return@async playlist
                }
                JsonObject(playlist + ("artworkUrl" to (firstArtwork?.let(::JsonPrimitive) ?: JsonNull)))
            }
        }.awaitAll())
    }

    suspend fun playlistTracks(id: String): List<HomeTrack> = withContext(Dispatchers.Default) {
        playlistTrackRows(id).map { parseTrack(it.jsonObject) }
    }

    suspend fun createPlaylist(name: String, description: String = ""): LibraryPlaylist = withContext(Dispatchers.Default) {
        val payload = request("/api/playlists", buildJsonObject {
            put("name", name.trim())
            if (description.isNotBlank()) put("description", description.trim())
        })
        parsePlaylist(payload)
    }

    suspend fun addTrackToPlaylist(playlistId: String, trackId: String) = withContext(Dispatchers.Default) {
        request("/api/playlists/${encoded(playlistId)}/tracks", buildJsonObject {
            put("trackId", trackId)
        })
    }

    suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String) = withContext(Dispatchers.Default) {
        request("/api/playlists/${encoded(playlistId)}/tracks/${encoded(trackId)}", method = "DELETE")
    }

    private fun writeCachedLibrary(payload: String) {
        val file = libraryCacheFile ?: return
        synchronized(cacheLock) {
            val temporary = File(file.parentFile, "library.json.tmp")
            temporary.writeText(payload)
            if (!temporary.renameTo(file)) {
                file.writeText(payload)
                temporary.delete()
            }
        }
    }

    private fun parseLibrary(data: JsonObject) = ServerLibrary(
        tracks = data.getValue("tracks").jsonArray.map { parseTrack(it.jsonObject) },
        playlists = data.getValue("playlists").jsonArray.map { parsePlaylist(it.jsonObject) },
        favourites = data.getValue("favourites").jsonArray.map { parseTrack(it.jsonObject) },
        stored = data.number("stored").toInt(),
        limit = data.number("limit").toInt()
    )

    private fun parsePlaylist(card: JsonObject) = LibraryPlaylist(
        card.getValue("id").jsonPrimitive.content,
        card.text("name").orEmpty(),
        card.text("description").orEmpty(),
        (card["count"] as? JsonPrimitive)?.intOrNull ?: 0,
        artwork(card.text("artworkUrl"))
    )

    suspend fun home(): ServerHome = withContext(Dispatchers.Default) {
        val data = request("/api/home")
        val home = parseHome(data)
        withContext(Dispatchers.IO) { writeCachedHome(data.toString()) }
        home
    }

    /** Last successful `/api/home` body, or null when missing or unreadable. */
    fun cachedHome(): ServerHome? {
        val file = homeCacheFile ?: return null
        val text = synchronized(cacheLock) {
            runCatching { if (file.isFile) file.readText() else null }.getOrNull()
        } ?: return null
        val parsed = runCatching {
            parseHome(Json.parseToJsonElement(text).jsonObject)
        }.getOrNull()
        if (parsed == null) clearCachedHome()
        return parsed
    }

    fun cachedPopular(): List<HomeTrack> = readTrackCache(popularCacheFile)

    fun writeCachedPopular(tracks: List<HomeTrack>) {
        writeTrackCache(popularCacheFile, tracks.take(12))
    }

    fun cachedSearchedSongs(): List<HomeTrack> = readTrackCache(searchedCacheFile)

    fun writeCachedSearchedSongs(tracks: List<HomeTrack>) {
        writeTrackCache(searchedCacheFile, tracks.take(20))
    }

    private fun readTrackCache(file: File?): List<HomeTrack> {
        val target = file ?: return emptyList()
        val text = synchronized(cacheLock) {
            runCatching { if (target.isFile) target.readText() else null }.getOrNull()
        } ?: return emptyList()
        return runCatching {
            Json.parseToJsonElement(text).jsonArray.map { parseTrack(it.jsonObject) }
        }.getOrElse { emptyList() }
    }

    private fun writeTrackCache(file: File?, tracks: List<HomeTrack>) {
        val target = file ?: return
        val payload = buildJsonArray {
            tracks.forEach { track ->
                add(buildJsonObject {
                    put("id", track.id)
                    put("title", track.title)
                    put("artist", track.artist)
                    put("artworkUrl", track.artworkUrl.orEmpty())
                    put("favourite", track.favourite)
                    put("duration", track.duration / 1000.0)
                    put("videoId", track.videoId.orEmpty())
                    put("status", track.status)
                    put("album", track.album)
                })
            }
        }.toString()
        synchronized(cacheLock) {
            val temporary = File(target.parentFile, "${target.name}.tmp")
            temporary.writeText(payload)
            if (!temporary.renameTo(target)) {
                target.writeText(payload)
                temporary.delete()
            }
        }
    }

    fun cachedRecommendations(): List<HomeTrack> {
        val file = recommendationCacheFile ?: return emptyList()
        val text = synchronized(cacheLock) {
            runCatching { if (file.isFile) file.readText() else null }.getOrNull()
        } ?: return emptyList()
        return runCatching {
            Json.parseToJsonElement(text).jsonArray.map { parseTrack(it.jsonObject) }
        }.getOrElse { emptyList() }
    }

    fun writeCachedRecommendations(tracks: List<HomeTrack>) {
        val file = recommendationCacheFile ?: return
        val payload = buildJsonArray {
            tracks.take(20).forEach { track ->
                add(buildJsonObject {
                    put("id", track.id)
                    put("title", track.title)
                    put("artist", track.artist)
                    put("artworkUrl", track.artworkUrl.orEmpty())
                    put("favourite", track.favourite)
                    put("duration", track.duration / 1000.0)
                    put("videoId", track.videoId.orEmpty())
                    put("status", track.status)
                    put("album", track.album)
                })
            }
        }.toString()
        synchronized(cacheLock) {
            val temporary = File(file.parentFile, "recommendations.json.tmp")
            temporary.writeText(payload)
            if (!temporary.renameTo(file)) {
                file.writeText(payload)
                temporary.delete()
            }
            recommendationPlaysFile?.writeText("0")
        }
    }

    fun recommendationPlays(): Int {
        val file = recommendationPlaysFile ?: return 0
        return synchronized(cacheLock) {
            runCatching { if (file.isFile) file.readText().trim().toInt() else 0 }.getOrDefault(0)
        }
    }

    /** Count a heard song. After three, ask Home to fetch a new recommendation list. */
    fun noteRecommendationPlay() {
        val file = recommendationPlaysFile ?: return
        val count = synchronized(cacheLock) {
            val next = recommendationPlays() + 1
            file.writeText(next.toString())
            next
        }
        if (count >= 3) homeRecommendationRefresh.tryEmit(Unit)
    }

    fun clearCachedRecommendations() {
        synchronized(cacheLock) {
            recommendationCacheFile?.delete()
            recommendationPlaysFile?.delete()
        }
    }

    fun clearCachedHome() {
        val file = homeCacheFile ?: return
        synchronized(cacheLock) {
            file.delete()
            File(file.parentFile, "home.json.tmp").delete()
        }
    }

    private fun writeCachedHome(payload: String) {
        val file = homeCacheFile ?: return
        synchronized(cacheLock) {
            val temporary = File(file.parentFile, "home.json.tmp")
            temporary.writeText(payload)
            if (!temporary.renameTo(file)) {
                file.writeText(payload)
                temporary.delete()
            }
        }
    }

    private fun parseHome(data: JsonObject): ServerHome {
        val stats = data.getValue("stats").jsonObject
        val hero = (data["hero"] as? JsonObject)?.let {
            HomeHero(it.getValue("title").jsonPrimitive.content, it.text("subtitle").orEmpty(), it.text("kicker").orEmpty(), it.getValue("tracks").jsonArray.map { item -> parseTrack(item.jsonObject) })
        }
        return ServerHome(
            greeting = data.getValue("greeting").jsonPrimitive.content,
            name = data.getValue("name").jsonPrimitive.content,
            hero = hero,
            shelf = data.getValue("weekly").jsonArray.take(4).map {
                val card = it.jsonObject
                HomeShelf(card.text("title").orEmpty(), card.text("artist").orEmpty(), artwork(card.text("artworkUrl")))
            },
            tracks = data.getValue("dailyMix").jsonArray.map {
                val track = it.jsonObject
                parseTrack(track)
            },
            stats = ListeningStats(stats.number("plays").toInt(), stats.number("likes").toInt(),
                stats.number("tracks").toInt(), (stats.number("listenedSeconds") / 60).toInt()),
            recent = (data["recent"] as? JsonArray).orEmpty().map { parseTrack(it.jsonObject) }
                .distinctBy { it.id }
        )
    }

    suspend fun currentAccount(): AccountSnapshot = withContext(Dispatchers.Default) {
        parseAccount(request("/api/me"))
    }

    suspend fun appSettings(): AppSettingsInfo = withContext(Dispatchers.Default) {
        parseSettings(request("/api/settings"))
    }

    suspend fun saveAccount(displayName: String, email: String): MuifyUser = withContext(Dispatchers.Default) {
        val payload = request("/api/account", buildJsonObject {
            put("displayName", displayName.trim())
            put("email", email.trim())
        }, method = "PATCH")
        parseUser(payload.getValue("user").jsonObject)
    }

    suspend fun saveSettings(displayName: String, autoDownload: Boolean): AccountSnapshot = withContext(Dispatchers.Default) {
        request("/api/settings", buildJsonObject {
            put("displayName", displayName.trim())
            put("autoDownload", autoDownload)
        }, method = "PATCH")
        parseAccount(request("/api/me"))
    }

    suspend fun listeningHistory(): List<HistoryEntry> = withContext(Dispatchers.Default) {
        request("/api/history").getValue("history").jsonArray.map { item ->
            val event = item.jsonObject
            HistoryEntry(
                event.getValue("id").jsonPrimitive.content,
                (event["listenedSeconds"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                parseTrack(event.getValue("track").jsonObject)
            )
        }
    }

    suspend fun appVersion(): String = withContext(Dispatchers.Default) {
        request("/api/version").text("build").orEmpty()
    }

    suspend fun logout() {
        runCatching { request("/api/logout", buildJsonObject {}) }
        clearSession()
        clearCachedHome()
        clearCachedRecommendations()
        clearCachedLibrary()
        clearSavedPlayback()
    }

    /**
     * Forgets everything tied to the previous server: its session cookie, cached home, library,
     * recommendations, search caches and the saved player queue. Called when the address changes.
     */
    fun forgetServerData() {
        clearSession()
        clearCachedHome()
        clearCachedRecommendations()
        clearCachedLibrary()
        clearSavedPlayback()
        synchronized(cacheLock) { popularCacheFile?.delete() }
    }

    private fun clearSavedPlayback() {
        homeCacheFile?.parentFile?.let { File(it, PlaybackStore.FILE_NAME).delete() }
    }

    fun serverOrigin(): String = (ServerConfig.baseUrl() ?: throw NoServerException()).toString().trimEnd('/')

    fun streamUrl(id: String): String = (ServerConfig.baseUrl() ?: throw NoServerException()).newBuilder()
        .addPathSegment("api").addPathSegment("stream").addPathSegment(id).build().toString()

    suspend fun track(id: String): HomeTrack = withContext(Dispatchers.Default) {
        parseTrack(request("/api/tracks/" + encoded(id)).getValue("track").jsonObject)
    }

    suspend fun searchStored(query: String): List<HomeTrack> = withContext(Dispatchers.Default) {
        val data = request("/api/search?scope=local&q=" + encoded(query))
        data.getValue("local").jsonArray.map { parseTrack(it.jsonObject) }
    }

    /** Trending songs for the search page. Ranking stays on the server. */
    suspend fun exploreTrending(): List<HomeTrack> = withContext(Dispatchers.Default) {
        val data = request("/api/explore")
        data["trending"]?.jsonArray?.mapNotNull { element ->
            runCatching { parseTrack(element.jsonObject) }.getOrNull()
        }.orEmpty()
    }

    suspend fun importSearchSong(hit: MusicSearchHit): HomeTrack = withContext(Dispatchers.Default) {
        val response = request("/api/downloads", buildJsonObject {
            put("videoId", hit.id); put("title", hit.title); put("artist", hit.artist)
            put("album", hit.album); put("duration", hit.duration / 1000.0)
            put("artistId", hit.artistId); put("albumId", hit.albumId)
            hit.thumbnail?.let { put("thumbnail", it) }
        })
        parseTrack(response.getValue("track").jsonObject)
    }

    /** Server ranks the next songs. The player only asks for the number of slots it still has. */
    suspend fun recommendations(
        trackId: String, videoId: String, exclude: List<String>, limit: Int
    ): List<RecommendedSong> = withContext(Dispatchers.Default) {
        val params = ArrayList<String>(4)
        params.add("limit=" + limit.coerceIn(1, 20))
        if (trackId.isNotBlank()) params.add("trackId=" + encoded(trackId))
        if (videoId.length == 11) params.add("videoId=" + encoded(videoId))
        val hidden = exclude.filter { it.length == 11 }.distinct().take(40)
        if (hidden.isNotEmpty()) params.add("exclude=" + encoded(hidden.joinToString(",")))
        val data = request("/api/recommendations/next?" + params.joinToString("&"))
        data["recommendations"]?.jsonArray?.mapNotNull { element ->
            runCatching { parseRecommendation(element.jsonObject) }.getOrNull()
        }.orEmpty()
    }

    suspend fun postListeningEvent(
        type: String, videoId: String, trackId: String, fromVideoId: String, fromTrackId: String,
        source: String, positionSeconds: Double, durationSeconds: Double
    ) {
        request("/api/listening-events", buildJsonObject {
            put("type", type)
            if (videoId.isNotBlank()) put("videoId", videoId)
            if (trackId.isNotBlank()) put("trackId", trackId)
            if (fromVideoId.isNotBlank()) put("fromVideoId", fromVideoId)
            if (fromTrackId.isNotBlank()) put("fromTrackId", fromTrackId)
            put("source", source)
            put("position", positionSeconds)
            put("duration", durationSeconds)
        })
    }

    suspend fun beginPlay(id: String): String =
        request("/api/tracks/" + encoded(id) + "/play", buildJsonObject {}).getValue("historyId").jsonPrimitive.content

    suspend fun reportListening(historyId: String, seconds: Double) {
        request("/api/history/" + encoded(historyId), buildJsonObject { put("seconds", seconds) })
    }

    suspend fun offlineEnabled(): Boolean =
        request("/api/playback-settings").getValue("offline_enabled").jsonPrimitive.boolean

    private fun encoded(value: String) = java.net.URLEncoder.encode(value, "UTF-8")

    private fun parseAccount(data: JsonObject): AccountSnapshot {
        val stats = data["stats"] as? JsonObject
        val settings = data["settings"] as? JsonObject
        return AccountSnapshot(
            parseUser(data.getValue("user").jsonObject),
            settings?.get("autoDownload")?.jsonPrimitive?.booleanOrNull ?: true,
            stats?.number("tracks")?.toInt() ?: 0,
            stats?.number("likes")?.toInt() ?: 0,
            stats?.number("plays")?.toInt() ?: 0
        )
    }

    private fun parseSettings(data: JsonObject): AppSettingsInfo {
        val storage = data.getValue("storage").jsonObject
        val settings = data.getValue("settings").jsonObject
        return AppSettingsInfo(
            parseUser(data.getValue("user").jsonObject),
            settings["autoDownload"]?.jsonPrimitive?.booleanOrNull ?: true,
            storage.long("musicBytes"),
            storage.long("diskFree"),
            storage.long("diskTotal"),
            storage.long("maxTracks").toInt(),
            data.long("storedTracks").toInt(),
            data.text("build").orEmpty()
        )
    }

    private fun parseUser(user: JsonObject): MuifyUser {
        val subscription = user["subscription"] as? JsonObject
        val rawAvatar = user.text("avatarUrl").orEmpty()
        val resolvedAvatar = when {
            rawAvatar.isBlank() -> ""
            rawAvatar.startsWith("http://") || rawAvatar.startsWith("https://") -> rawAvatar
            rawAvatar.startsWith("/") -> "${ServerConfig.baseUrl()?.toString()?.trimEnd('/').orEmpty()}$rawAvatar"
            else -> rawAvatar
        }
        return MuifyUser(
            user.getValue("id").jsonPrimitive.content,
            user.text("username").orEmpty(),
            user.text("displayName").orEmpty(),
            user.text("role") ?: "user",
            user.text("email").orEmpty(),
            subscription?.let {
                Membership(
                    it.text("status") ?: "inactive",
                    (it["starts_at"] as? JsonPrimitive)?.doubleOrNull,
                    (it["expires_at"] as? JsonPrimitive)?.doubleOrNull,
                    it["admin_access"]?.jsonPrimitive?.booleanOrNull ?: false,
                    it["can_request"]?.jsonPrimitive?.booleanOrNull ?: true,
                    it.text("request_message").orEmpty(),
                    it.text("rejection_reason").orEmpty(),
                    (it["requested_at"] as? JsonPrimitive)?.doubleOrNull,
                    (it["retry_at"] as? JsonPrimitive)?.doubleOrNull
                )
            },
            resolvedAvatar
        )
    }

    private fun parseTrack(track: JsonObject) = HomeTrack(
        track.getValue("id").jsonPrimitive.content, track.text("title").orEmpty(),
        track.text("artist").orEmpty(), artwork(track.text("artworkUrl")),
        track["favourite"]?.jsonPrimitive?.booleanOrNull ?: false,
        ((track["duration"] as? JsonPrimitive)?.doubleOrNull?.times(1000))?.toLong() ?: 0L,
        artwork(track.text("streamUrl")), track.text("videoId"), track.text("status") ?: "ready",
        track.text("album").orEmpty()
    )

    private fun parseRecommendation(item: JsonObject): RecommendedSong? {
        val track = item["track"] as? JsonObject
        val videoId = (track?.text("videoId") ?: item.text("videoId")).orEmpty()
        if (videoId.length != 11) return null
        val trackId = track?.text("id").orEmpty().ifBlank { item.text("trackId").orEmpty() }.ifBlank { null }
        val seconds = (track?.get("duration") as? JsonPrimitive)?.doubleOrNull
            ?: (item["duration"] as? JsonPrimitive)?.doubleOrNull
            ?: 0.0
        return RecommendedSong(
            videoId = videoId,
            trackId = trackId,
            title = track?.text("title") ?: item.text("title").orEmpty().ifBlank { "Untitled" },
            artist = track?.text("artist") ?: item.text("artist").orEmpty(),
            album = track?.text("album") ?: item.text("album").orEmpty(),
            durationMs = (seconds.coerceAtLeast(0.0) * 1000).toLong(),
            artworkUrl = artwork(track?.text("artworkUrl") ?: item.text("thumbnail")),
            status = track?.text("status") ?: item.text("status") ?: "external",
            streamUrl = artwork(track?.text("streamUrl") ?: item.text("streamUrl"))
        )
    }

    private fun artwork(value: String?): String? =
        value?.takeIf { it.isNotBlank() }?.let { clientUrl ->
            ServerConfig.baseUrl()?.resolve(clientUrl)?.toString() ?: clientUrl.toHttpUrlOrNull()?.toString()
        }
}

private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull
private fun JsonObject.number(key: String): Long = getValue(key).jsonPrimitive.double.toLong()
private fun JsonObject.long(key: String): Long {
    val value = get(key) as? JsonPrimitive ?: return 0L
    return value.longOrNull ?: value.doubleOrNull?.toLong() ?: 0L
}
