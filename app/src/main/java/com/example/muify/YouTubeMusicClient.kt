package com.example.muify

import android.os.SystemClock
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private val musicVideoId = Regex("[A-Za-z0-9_-]{11}")
private val musicDuration = Regex("\\d{1,3}:\\d{2}(?::\\d{2})?")
private val metadataSeparators = setOf("Song", "Album", "Single", "EP", " • ", " · ")

enum class MusicSearchKind(val filter: String) { SONG("II"), ARTIST("Ig"), ALBUM("IY") }

data class MusicSearchHit(
    val id: String, val kind: MusicSearchKind, val title: String, val artist: String,
    val thumbnail: String?, val duration: Long = 0, val album: String = "",
    val artistId: String = "", val albumId: String = ""
)

/** Public catalogue lookup from the device. No Muify session cookies are sent to Google. */
class YouTubeMusicClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(CookieJar.NO_COOKIES)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS).build()
) {
    private data class Cached(val time: Long, val hits: List<MusicSearchHit>)
    private val cache = LruCache<String, Cached>(48)
    private val albumCache = LruCache<String, Cached>(32)
    private val version = SimpleDateFormat("yyyyMMdd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date()).let { "1.$it.01.00" }
    @Volatile private var visitorData: String? = null

    suspend fun search(query: String, kind: MusicSearchKind): List<MusicSearchHit> =
        withContext(Dispatchers.Default) {
            val key = "${kind.name}:${query.lowercase(Locale.ROOT)}"
            cache.get(key)?.takeIf { SystemClock.elapsedRealtime() - it.time < 5 * 60_000 }
                ?.let { return@withContext it.hits }
            // Same WEB_REMIX filters used by ytmusicapi. This is an unofficial, changeable API.
            val body = buildJsonObject {
                putJsonObject("context") {
                    putJsonObject("client") {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", version)
                        put("hl", "en")
                        put("gl", Locale.getDefault().country.takeIf { it.length == 2 } ?: "US")
                        visitorData?.let { put("visitorData", it) }
                    }
                    putJsonObject("user") {}
                }
                put("query", query)
                put("params", "EgWKAQ${kind.filter}AWoMEA4QChADEAQQCRAF")
            }
            val request = Request.Builder()
                .url("https://music.youtube.com/youtubei/v1/search?alt=json")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
                .header("Origin", "https://music.youtube.com")
                .header("X-Youtube-Client-Name", "67")
                .header("X-Youtube-Client-Version", version)
                .apply { visitorData?.let { header("X-Goog-Visitor-Id", it) } }
                .post(body.toString().toRequestBody("application/json".toMediaType())).build()
            val response = execute(request)
            response.obj("responseContext")?.str("visitorData")?.let { visitorData = it }
            if (response["error"] != null || response["contents"] == null)
                throw IOException("YouTube Music returned an unexpected search response.")
            val hits = parseMusicSearch(response, kind)
            cache.put(key, Cached(SystemClock.elapsedRealtime(), hits))
            hits
        }

    suspend fun albumTracks(albumName: String, artistName: String): List<MusicSearchHit> =
        withContext(Dispatchers.Default) {
            val cleanAlbum = albumName.trim()
            if (cleanAlbum.isBlank()) return@withContext emptyList()
            val cleanArtist = artistName.trim().takeUnless { it.equals("Unknown artist", ignoreCase = true) }.orEmpty()
            val key = "${cleanAlbum.lowercase(Locale.ROOT)}|${cleanArtist.lowercase(Locale.ROOT)}"
            albumCache.get(key)?.takeIf { SystemClock.elapsedRealtime() - it.time < 15 * 60_000 }
                ?.let { return@withContext it.hits }
            val query = listOf(cleanAlbum, cleanArtist).filter { it.isNotBlank() }.joinToString(" ")
            val albumHits = search(query, MusicSearchKind.ALBUM)
            val bestAlbum = albumHits.firstOrNull {
                it.title.equals(cleanAlbum, ignoreCase = true) &&
                    (cleanArtist.isBlank() || it.artist.contains(cleanArtist, ignoreCase = true))
            } ?: albumHits.firstOrNull { it.title.equals(cleanAlbum, ignoreCase = true) }
                ?: albumHits.firstOrNull()
                ?: return@withContext emptyList()
            val browseId = bestAlbum.albumId.ifBlank { bestAlbum.id }
            if (browseId.isBlank()) return@withContext emptyList()
            val body = buildJsonObject {
                putJsonObject("context") {
                    putJsonObject("client") {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", version)
                        put("hl", "en")
                        put("gl", Locale.getDefault().country.takeIf { it.length == 2 } ?: "US")
                        visitorData?.let { put("visitorData", it) }
                    }
                    putJsonObject("user") {}
                }
                put("browseId", browseId)
            }
            val request = Request.Builder()
                .url("https://music.youtube.com/youtubei/v1/browse?alt=json")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
                .header("Origin", "https://music.youtube.com")
                .header("X-Youtube-Client-Name", "67")
                .header("X-Youtube-Client-Version", version)
                .apply { visitorData?.let { header("X-Goog-Visitor-Id", it) } }
                .post(body.toString().toRequestBody("application/json".toMediaType())).build()
            val response = execute(request)
            response.obj("responseContext")?.str("visitorData")?.let { visitorData = it }
            val parsed = parseAlbumBrowse(response, bestAlbum.title.ifBlank { cleanAlbum }, bestAlbum.artist.ifBlank { cleanArtist }, bestAlbum.thumbnail)
            if (parsed.isNotEmpty()) {
                albumCache.put(key, Cached(SystemClock.elapsedRealtime(), parsed))
            }
            parsed
        }

    private suspend fun execute(request: Request): JsonObject = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val json = response.use {
                        if (!it.isSuccessful) throw IOException("YouTube Music search failed (HTTP ${it.code}).")
                        Json.parseToJsonElement(it.body?.string().orEmpty()).jsonObject
                    }
                    if (continuation.isActive) continuation.resume(json)
                } catch (e: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            }
        })
    }

    /**
     * Plain-text lyrics from YouTube Music, as (text, source). The watch page's lyrics tab
     * carries an MPLY browse ID; browsing it returns the lyrics shelf. Null when there are none.
     */
    suspend fun lyrics(videoId: String): Pair<String, String>? = withContext(Dispatchers.Default) {
        val next = execute(musicRequest("next", buildJsonObject { put("videoId", videoId) }))
        val browseId = findLyricsBrowseId(next) ?: return@withContext null
        val page = execute(musicRequest("browse", buildJsonObject { put("browseId", browseId) }))
        page.obj("responseContext")?.str("visitorData")?.let { visitorData = it }
        parseLyricsShelf(page)
    }

    private fun musicRequest(endpoint: String, fields: JsonObject): Request {
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", version)
                    put("hl", "en")
                    put("gl", Locale.getDefault().country.takeIf { it.length == 2 } ?: "US")
                    visitorData?.let { put("visitorData", it) }
                }
                putJsonObject("user") {}
            }
            fields.forEach { (key, value) -> put(key, value) }
        }
        return Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/$endpoint?alt=json")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
            .header("Origin", "https://music.youtube.com")
            .header("X-Youtube-Client-Name", "67")
            .header("X-Youtube-Client-Version", version)
            .apply { visitorData?.let { header("X-Goog-Visitor-Id", it) } }
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
    }

    companion object { val shared: YouTubeMusicClient by lazy { YouTubeMusicClient() } }
}

/** The lyrics tab's browse ID (starts with MPLY) anywhere in a `next` response. */
internal fun findLyricsBrowseId(element: JsonElement): String? = when (element) {
    is JsonObject -> element.obj("browseEndpoint")?.str("browseId")?.takeIf { it.startsWith("MPLY") }
        ?: element.values.firstNotNullOfOrNull(::findLyricsBrowseId)
    is JsonArray -> element.firstNotNullOfOrNull(::findLyricsBrowseId)
    else -> null
}

/** Lyrics text and its credited source from a lyrics `browse` page. */
internal fun parseLyricsShelf(page: JsonObject): Pair<String, String>? {
    fun find(element: JsonElement): JsonObject? = when (element) {
        is JsonObject -> element.obj("musicDescriptionShelfRenderer") ?: element.values.firstNotNullOfOrNull(::find)
        is JsonArray -> element.firstNotNullOfOrNull(::find)
        else -> null
    }
    fun runs(value: JsonObject?) = (value?.get("runs") as? JsonArray).orEmpty()
        .joinToString("") { (it as? JsonObject)?.str("text").orEmpty() }
    val shelf = find(page) ?: return null
    val text = runs(shelf.obj("description")).trim()
    if (text.isEmpty()) return null
    val source = runs(shelf.obj("footer")).removePrefix("Source:").trim()
    return text to source
}

/** Parse result renderers only; menu commands and recommendations cannot become duplicate hits. */
internal fun parseMusicSearch(root: JsonObject, kind: MusicSearchKind): List<MusicSearchHit> {
    val hits = LinkedHashMap<String, MusicSearchHit>()
    fun visit(element: JsonElement) {
        when (element) {
            is JsonArray -> element.forEach(::visit)
            is JsonObject -> {
                val row = element.obj("musicResponsiveListItemRenderer")
                if (row == null) {
                    element.values.forEach(::visit)
                } else {
                    parseMusicRow(row, kind)?.let { hits.putIfAbsent(it.id, it) }
                }
            }
            else -> Unit
        }
    }
    visit(root["contents"] ?: return emptyList())
    return hits.values.take(if (kind == MusicSearchKind.SONG) 20 else 8)
}

internal fun parseAlbumBrowse(
    root: JsonObject,
    albumTitle: String,
    fallbackArtist: String,
    albumThumb: String?
): List<MusicSearchHit> {
    val hits = LinkedHashMap<String, MusicSearchHit>()
    fun visit(element: JsonElement) {
        when (element) {
            is JsonArray -> element.forEach(::visit)
            is JsonObject -> {
                val row = element.obj("musicResponsiveListItemRenderer")
                if (row == null) {
                    element.values.forEach(::visit)
                } else {
                    parseMusicRow(row, MusicSearchKind.SONG)?.let { parsed ->
                        val enriched = parsed.copy(
                            artist = parsed.artist.ifBlank { fallbackArtist },
                            thumbnail = parsed.thumbnail ?: albumThumb,
                            album = parsed.album.ifBlank { albumTitle }
                        )
                        hits.putIfAbsent(enriched.id, enriched)
                    }
                }
            }
            else -> Unit
        }
    }
    visit(root["contents"] ?: return emptyList())
    return hits.values.take(60)
}

private fun parseMusicRow(row: JsonObject, kind: MusicSearchKind): MusicSearchHit? {
    val columns = row["flexColumns"] as? JsonArray ?: return null
    fun runs(index: Int): List<JsonObject> = (columns.getOrNull(index) as? JsonObject)
        ?.obj("musicResponsiveListItemFlexColumnRenderer")?.obj("text")
        ?.get("runs")?.jsonArray?.mapNotNull { it as? JsonObject }.orEmpty()
    val titleRuns = runs(0)
    val title = titleRuns.joinToString("") { it.str("text").orEmpty() }.trim()
    if (title.isBlank()) return null
    val metadata = runs(1)
    fun browse(run: JsonObject): String? = run.obj("navigationEndpoint")?.obj("browseEndpoint")?.str("browseId")
    val browseId = row.obj("navigationEndpoint")?.obj("browseEndpoint")?.str("browseId")
        ?: titleRuns.firstNotNullOfOrNull(::browse)
    val videoId = row.obj("playlistItemData")?.str("videoId")
        ?: titleRuns.firstNotNullOfOrNull { it.obj("navigationEndpoint")?.obj("watchEndpoint")?.str("videoId") }
        ?: row.obj("overlay")?.obj("musicItemThumbnailOverlayRenderer")?.obj("content")
            ?.obj("musicPlayButtonRenderer")?.obj("playNavigationEndpoint")?.obj("watchEndpoint")?.str("videoId")
    val id = if (kind == MusicSearchKind.SONG) videoId?.takeIf { it.matches(musicVideoId) }
        else browseId
    if (id.isNullOrBlank()) return null
    val artistRuns = metadata.filter { browse(it)?.startsWith("UC") == true }
    val artist = artistRuns.joinToString(", ") { it.str("text").orEmpty() }.ifBlank {
        metadata.firstOrNull { it.str("text") !in metadataSeparators }
            ?.str("text").orEmpty()
    }
    val albumRun = metadata.firstOrNull { browse(it)?.startsWith("MPRE") == true }
    val duration = metadata.firstNotNullOfOrNull {
        it.str("text")?.takeIf { value -> value.matches(musicDuration) }
    }?.split(":")?.fold(0L) { total, part -> total * 60 + part.toLong() }?.times(1000) ?: 0L
    val thumbs = row.obj("thumbnail")?.obj("musicThumbnailRenderer")?.obj("thumbnail")?.get("thumbnails") as? JsonArray
    val thumb = thumbs?.asSequence()
        ?.filterIsInstance<JsonObject>()
        ?.mapNotNull { candidate ->
            val url = candidate.str("url")?.takeIf { it.startsWith("https://") && it.length > 8 }
                ?: return@mapNotNull null
            val width = candidate.str("width")?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val height = candidate.str("height")?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            url to (width.toLong() * height)
        }
        ?.reduceOrNull { best, next -> if (next.second >= best.second) next else best }
        ?.first
    return MusicSearchHit(id, kind, title, if (kind == MusicSearchKind.ARTIST) title else artist,
        thumb, duration, albumRun?.str("text").orEmpty(), artistRuns.firstOrNull()?.let(::browse).orEmpty(),
        if (kind == MusicSearchKind.ALBUM) id else albumRun?.let(::browse).orEmpty())
}

private fun JsonObject.obj(key: String) = get(key) as? JsonObject
private fun JsonObject.str(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull
