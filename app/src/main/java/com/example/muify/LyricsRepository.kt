package com.example.muify

import android.content.Context
import android.util.LruCache
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** One timed line of synced lyrics. Blank [text] marks an instrumental gap. */
data class LyricLine(val timeMs: Long, val text: String)

data class Lyrics(
    val synced: List<LyricLine>,
    val plain: String,
    val source: String,
    val instrumental: Boolean = false
) {
    val isSynced: Boolean get() = synced.isNotEmpty()
}

sealed class LyricsState {
    data object Idle : LyricsState()
    data object Loading : LyricsState()
    data class Found(val key: String, val lyrics: Lyrics) : LyricsState()
    data object Missing : LyricsState()
    data class Failed(val message: String) : LyricsState()
}

/**
 * Finds lyrics on the phone, with no server involved, so they also work in no-server mode.
 * Order: phone cache → LRCLIB exact match → LRCLIB search → YouTube Music. Lyrics are never
 * invented: when no source has them the result is null and the UI says so.
 */
object LyricsRepository {
    private const val LRCLIB = "https://lrclib.net/api"
    private const val MISSING_RETRY_MS = 3L * 24 * 60 * 60 * 1000
    private const val MAX_CACHED_FILES = 600

    private data class Remembered(val lyrics: Lyrics?)
    private val memory = LruCache<String, Remembered>(48)

    private val client by lazy {
        OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS).build()
    }

    fun key(track: HomeTrack): String? {
        track.videoId?.takeIf { it.length == 11 }?.let { return it }
        if (track.title.isBlank()) return null
        return "t:" + track.title.lowercase(Locale.ROOT).trim() + "|" + track.artist.lowercase(Locale.ROOT).trim()
    }

    /** Null means no source has lyrics for this song. Throws on network failure (not cached). */
    suspend fun lyrics(context: Context, track: HomeTrack): Lyrics? = withContext(Dispatchers.IO) {
        val key = key(track) ?: return@withContext null
        memory.get(key)?.let { return@withContext it.lyrics }
        val file = cacheFile(context, key)
        readCache(file)?.let { cached ->
            memory.put(key, cached)
            return@withContext cached.lyrics
        }
        val found = lookup(track)
        writeCache(file, found)
        memory.put(key, Remembered(found))
        found
    }

    private suspend fun lookup(track: HomeTrack): Lyrics? {
        val title = cleanLyricsTitle(track.title, track.artist)
        val artist = primaryArtist(track.artist)
        val durationSec = (track.duration / 1000).takeIf { it > 0 }
        var networkError: IOException? = null
        suspend fun <T> attempt(block: suspend () -> T?): T? = try {
            block()
        } catch (e: IOException) {
            networkError = e
            null
        }
        attempt { lrclibGet(title, artist, track.album, durationSec) }?.let { return it }
        attempt { lrclibSearch(title, artist, durationSec) }?.let { return it }
        track.videoId?.takeIf { it.length == 11 }?.let { video ->
            attempt { YouTubeMusicClient.shared.lyrics(video) }?.let { (text, source) ->
                return Lyrics(emptyList(), text, source.ifBlank { "YouTube Music" })
            }
        }
        // Every source failed to answer: report it so the result is not cached as "missing".
        networkError?.let { throw it }
        return null
    }

    private suspend fun lrclibGet(title: String, artist: String, album: String, durationSec: Long?): Lyrics? {
        if (durationSec == null || title.isBlank() || artist.isBlank()) return null
        val url = "$LRCLIB/get".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", title)
            .addQueryParameter("artist_name", artist)
            .apply { if (album.isNotBlank()) addQueryParameter("album_name", album) }
            .addQueryParameter("duration", durationSec.toString())
            .build()
        val json = getJson(url.toString()) as? JsonObject ?: return null
        return lrclibLyrics(json)
    }

    private suspend fun lrclibSearch(title: String, artist: String, durationSec: Long?): Lyrics? {
        if (title.isBlank()) return null
        val url = "$LRCLIB/search".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", title)
            .apply { if (artist.isNotBlank()) addQueryParameter("artist_name", artist) }
            .build()
        val results = (getJson(url.toString()) as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val best = pickLrclibMatch(results, title, artist, durationSec) ?: return null
        return lrclibLyrics(best)
    }

    private fun lrclibLyrics(json: JsonObject): Lyrics? {
        if (json.bool("instrumental")) return Lyrics(emptyList(), "", "LRCLIB", instrumental = true)
        val synced = parseLrc(json.str("syncedLyrics").orEmpty())
        val plain = json.str("plainLyrics").orEmpty().trim()
        if (synced.isEmpty() && plain.isEmpty()) return null
        return Lyrics(synced, plain.ifEmpty { synced.joinToString("\n") { it.text } }, "LRCLIB")
    }

    /** GET returning parsed JSON, or null on 404. Other failures throw IOException. */
    private suspend fun getJson(url: String): JsonElement? = suspendCancellableCoroutine { continuation ->
        val request = Request.Builder().url(url)
            // LRCLIB asks clients to identify themselves. No personal details are sent.
            .header("User-Agent", "Muify Android (lyrics)")
            .header("Accept", "application/json").build()
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use {
                        when {
                            it.code == 404 -> null
                            !it.isSuccessful -> throw IOException("Lyrics lookup failed (HTTP ${it.code}).")
                            else -> Json.parseToJsonElement(it.body?.string().orEmpty())
                        }
                    }
                }
                if (!continuation.isActive) return
                result.fold({ continuation.resume(it) }, {
                    continuation.resumeWithException(it as? IOException ?: IOException("Could not read lyrics.", it))
                })
            }
        })
    }

    private fun cacheFile(context: Context, key: String): File {
        val name = MessageDigest.getInstance("SHA-1").digest(key.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(File(context.filesDir, "lyrics"), "$name.json")
    }

    private fun readCache(file: File): Remembered? {
        if (!file.isFile) return null
        val json = runCatching { Json.parseToJsonElement(file.readText()).jsonObject }.getOrNull() ?: return null
        if (json.bool("missing")) {
            val at = (json["at"] as? JsonPrimitive)?.longOrNull ?: 0L
            return if (System.currentTimeMillis() - at < MISSING_RETRY_MS) Remembered(null) else null
        }
        val lyrics = Lyrics(
            synced = parseLrc(json.str("synced").orEmpty()),
            plain = json.str("plain").orEmpty(),
            source = json.str("source").orEmpty(),
            instrumental = json.bool("instrumental")
        )
        return Remembered(lyrics)
    }

    private fun writeCache(file: File, lyrics: Lyrics?) {
        runCatching {
            val dir = file.parentFile ?: return
            if (!dir.isDirectory) dir.mkdirs()
            val json = buildJsonObject {
                put("at", System.currentTimeMillis())
                if (lyrics == null) put("missing", true) else {
                    put("source", lyrics.source)
                    put("plain", lyrics.plain)
                    put("synced", toLrc(lyrics.synced))
                    put("instrumental", lyrics.instrumental)
                }
            }
            val temporary = File(dir, file.name + ".tmp")
            temporary.writeText(json.toString())
            temporary.renameTo(file)
            trim(dir)
        }
    }

    private fun trim(dir: File) {
        val files = dir.listFiles { f -> f.name.endsWith(".json") } ?: return
        if (files.size <= MAX_CACHED_FILES) return
        files.sortedBy { it.lastModified() }.take(files.size - MAX_CACHED_FILES).forEach { it.delete() }
    }
}

private fun JsonObject.str(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull
private fun JsonObject.bool(key: String) = (get(key) as? JsonPrimitive)?.booleanOrNull == true

private val lrcTimestamp = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")

/** Parses LRC text (`[mm:ss.xx] line`). Metadata tags are skipped; lines with several stamps repeat. */
internal fun parseLrc(text: String): List<LyricLine> {
    if (text.isBlank()) return emptyList()
    val lines = ArrayList<LyricLine>()
    for (raw in text.lineSequence()) {
        val stamps = lrcTimestamp.findAll(raw).toList()
        if (stamps.isEmpty()) continue
        val words = raw.substring(stamps.last().range.last + 1).trim()
        for (stamp in stamps) {
            val minutes = stamp.groupValues[1].toLong()
            val seconds = stamp.groupValues[2].toLong()
            val fraction = stamp.groupValues[3]
            val millis = when (fraction.length) {
                0 -> 0L
                1 -> fraction.toLong() * 100
                2 -> fraction.toLong() * 10
                else -> fraction.toLong()
            }
            lines += LyricLine(minutes * 60_000 + seconds * 1_000 + millis, words)
        }
    }
    return lines.sortedBy { it.timeMs }
}

internal fun toLrc(lines: List<LyricLine>): String = lines.joinToString("\n") { line ->
    val minutes = line.timeMs / 60_000
    val seconds = (line.timeMs / 1_000) % 60
    val centis = (line.timeMs % 1_000) / 10
    "[%02d:%02d.%02d]%s".format(Locale.ROOT, minutes, seconds, centis, line.text)
}

/**
 * Drops blank lines that only mark a short breath between lines; LRCLIB adds one at almost every
 * pause. Blank lines before a real break (intro, solo) stay and show as ♪.
 */
internal fun compactLyricLines(lines: List<LyricLine>, minGapMs: Long = 8_000): List<LyricLine> =
    lines.filterIndexed { index, line ->
        if (line.text.isNotBlank()) return@filterIndexed true
        val next = lines.getOrNull(index + 1) ?: return@filterIndexed false
        next.text.isNotBlank() && next.timeMs - line.timeMs >= minGapMs
    }

/** Index of the line being sung at [positionMs], or -1 before the first line. */
internal fun activeLyricIndex(lines: List<LyricLine>, positionMs: Long): Int {
    var low = 0
    var high = lines.size - 1
    var found = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (lines[mid].timeMs <= positionMs) {
            found = mid
            low = mid + 1
        } else high = mid - 1
    }
    return found
}

private val noiseInBrackets = Regex(
    """\s*[(\[](?:[^)\]]*\b(?:official|video|audio|lyrics?|visuali[sz]er|music video|hd|4k|hq|mv|m/v|remaster(?:ed)?|explicit|clean|full song|color coded)\b[^)\]]*)[)\]]""",
    RegexOption.IGNORE_CASE
)
private val featuring = Regex("""\s*[(\[]?\s*\b(?:feat\.?|ft\.?|featuring)\s+[^)\]]*[)\]]?""", RegexOption.IGNORE_CASE)

/** Strips YouTube decorations so the title matches lyric databases: "Song (Official Video)" → "Song". */
internal fun cleanLyricsTitle(title: String, artist: String): String {
    var clean = title.replace(noiseInBrackets, "").replace(featuring, "")
    val lead = primaryArtist(artist)
    if (lead.isNotBlank()) {
        val prefix = Regex("""^\s*${Regex.escape(lead)}\s*[-–—:|]\s*""", RegexOption.IGNORE_CASE)
        clean = clean.replace(prefix, "")
    }
    return clean.replace(Regex("""\s{2,}"""), " ").trim(' ', '-', '–', '|').ifBlank { title.trim() }
}

/** First credited artist, without YouTube's " - Topic" channel suffix. */
internal fun primaryArtist(artist: String): String =
    artist.replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "")
        .split(Regex("""\s*(?:,|&|\bfeat\.?|\bft\.?)\s*""", RegexOption.IGNORE_CASE))
        .firstOrNull { it.isNotBlank() }?.trim().orEmpty()

private fun normalized(value: String) = value.lowercase(Locale.ROOT).replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

/** Chooses the LRCLIB result for this song: length within 3 s when known, synced and exact names preferred. */
internal fun pickLrclibMatch(results: List<JsonObject>, title: String, artist: String, durationSec: Long?): JsonObject? {
    val wantedTitle = normalized(title)
    val wantedArtist = normalized(artist)
    return results.filter { result ->
        val length = (result["duration"] as? JsonPrimitive)?.doubleOrNull
        durationSec == null || length == null || abs(length - durationSec) <= 3.0
    }.filter { result ->
        // The title must match; LRCLIB search also returns loosely related songs.
        val name = normalized(result.str("trackName").orEmpty())
        name.isNotEmpty() && (name == wantedTitle || name.contains(wantedTitle) || wantedTitle.contains(name))
    }.filter { result ->
        result.bool("instrumental") || !result.str("syncedLyrics").isNullOrBlank() || !result.str("plainLyrics").isNullOrBlank()
    }.maxByOrNull { result ->
        var score = 0
        if (!result.str("syncedLyrics").isNullOrBlank()) score += 2
        val name = normalized(result.str("trackName").orEmpty())
        if (name == wantedTitle) score += 3 else if (name.contains(wantedTitle) || wantedTitle.contains(name)) score += 1
        val by = normalized(result.str("artistName").orEmpty())
        if (wantedArtist.isNotEmpty() && (by == wantedArtist || by.contains(wantedArtist))) score += 2
        score
    }
}
