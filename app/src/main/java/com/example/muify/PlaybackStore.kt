@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.muify

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File

internal data class SavedPlayback(
    val items: List<MediaItem>,
    val index: Int,
    val positionMs: Long,
    val shuffle: Boolean,
    val repeat: Int
)

/** Last queue, kept under filesDir so it is still there after the app process is killed. */
internal object PlaybackStore {
    const val FILE_NAME = "playback.json"
    private val lock = Any()

    fun exists(context: Context): Boolean = file(context).isFile

    fun clear(context: Context) {
        synchronized(lock) {
            file(context).delete()
            File(context.applicationContext.filesDir, "$FILE_NAME.tmp").delete()
        }
    }

    fun read(context: Context): SavedPlayback? {
        val text = synchronized(lock) {
            runCatching { file(context).takeIf { it.isFile }?.readText() }.getOrNull()
        } ?: return null
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val items = root["items"]?.jsonArray?.mapNotNull { element ->
            runCatching { element.jsonObject.toMediaItem() }.getOrNull()
        }.orEmpty()
        if (items.isEmpty()) return null
        val index = root.longValue("index").toInt().coerceIn(0, items.lastIndex)
        return SavedPlayback(
            items = items,
            index = index,
            positionMs = root.longValue("position").coerceAtLeast(0),
            shuffle = root["shuffle"]?.jsonPrimitive?.booleanOrNull ?: false,
            repeat = root.longValue("repeat").toInt().let { mode ->
                when (mode) {
                    Player.REPEAT_MODE_ONE, Player.REPEAT_MODE_ALL -> mode
                    else -> Player.REPEAT_MODE_OFF
                }
            }
        )
    }

    /** Call on the player thread. An empty queue removes the saved song. */
    fun write(context: Context, player: Player) {
        synchronized(lock) {
            val target = file(context)
            if (player.mediaItemCount == 0) {
                target.delete()
                return
            }
            val index = player.currentMediaItemIndex.coerceIn(0, player.mediaItemCount - 1)
            val payload = buildJsonObject {
                put("index", index)
                put("position", player.currentPosition.coerceAtLeast(0))
                put("shuffle", player.shuffleModeEnabled)
                put("repeat", player.repeatMode)
                put("items", buildJsonArray {
                    for (position in 0 until player.mediaItemCount) add(player.getMediaItemAt(position).toJson())
                })
            }.toString()
            val temporary = File(target.parentFile, "$FILE_NAME.tmp")
            temporary.writeText(payload)
            if (!temporary.renameTo(target)) {
                target.writeText(payload)
                temporary.delete()
            }
        }
    }

    private fun file(context: Context) = File(context.applicationContext.filesDir, FILE_NAME)
}

internal fun trackCacheKey(id: String): String = "muify://track/${Uri.encode(id)}"

internal fun HomeTrack.toPlaybackItem(playlistName: String? = null): MediaItem = playbackMediaItem(
    id = id,
    title = title,
    artist = artist,
    album = album,
    artwork = artworkUrl,
    durationMs = duration,
    favourite = favourite,
    videoId = videoId.orEmpty(),
    suggested = false,
    pending = id.isBlank() || status != "ready",
    playlistName = playlistName,
    streamUrl = streamUrl,
    status = status
)

internal fun playbackMediaItem(
    id: String,
    title: String,
    artist: String,
    album: String,
    artwork: String?,
    durationMs: Long,
    favourite: Boolean,
    videoId: String,
    suggested: Boolean,
    pending: Boolean,
    playlistName: String? = null,
    streamUrl: String? = null,
    status: String = if (pending || id.isBlank()) "pending" else "ready"
): MediaItem {
    val video = videoId.takeIf { it.length == 11 }.orEmpty()
    val waiting = pending || id.isBlank()
    val itemId = if (waiting) "pending:$video" else id
    val uri = if (waiting) "muify://pending/${Uri.encode(video)}" else trackCacheKey(id)
    val builder = MediaItem.Builder()
        .setMediaId(itemId)
        .setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setArtworkUri(artwork?.takeIf { it.isNotBlank() }?.let(Uri::parse))
                .setExtras(Bundle().apply {
                    putLong("duration", durationMs)
                    putBoolean("favourite", favourite)
                    putString("album", album)
                    if (!playlistName.isNullOrBlank()) putString("playlistName", playlistName)
                    putString("videoId", video)
                    putBoolean("suggested", suggested)
                    if (!streamUrl.isNullOrBlank()) putString("streamUrl", streamUrl)
                    if (status.isNotBlank()) putString("status", status)
                })
                .build()
        )
    if (!waiting) builder.setCustomCacheKey(id)
    return builder.build()
}

internal const val PLAYBACK_TAP_TIME = "muify.playbackTapTime"
private const val DIRECT_MEDIA_ID_PREFIX = "direct:"

internal fun directMediaId(videoId: String): String = "$DIRECT_MEDIA_ID_PREFIX$videoId"

internal fun MediaItem.forPlaybackRace(tappedAt: Long? = null): MediaItem {
    val video = catalogVideoId()
    if (!video.matches(Regex("[A-Za-z0-9_-]{11}")) || !isMuifyTrack()) return this
    val uri = Uri.Builder().scheme("muify").authority("pending").appendPath(video)
        .appendQueryParameter("attempt", java.util.UUID.randomUUID().toString()).build()
    val extras = Bundle(mediaMetadata.extras ?: Bundle()).apply {
        if (tappedAt != null) putLong(PLAYBACK_TAP_TIME, tappedAt)
    }
    return buildUpon().setUri(uri).setTag(null)
        .setMediaMetadata(mediaMetadata.buildUpon().setExtras(extras).build()).build()
}

internal fun MediaItem.isMuifyTrack(): Boolean = localConfiguration?.uri?.scheme == "muify"

internal fun MediaItem.libraryId(): String? {
    val id = mediaId
    if (id.isBlank() || id.startsWith("pending:") || id.startsWith(DIRECT_MEDIA_ID_PREFIX)) return null
    return id
}

internal fun MediaItem.catalogVideoId(): String {
    val stored = mediaMetadata.extras?.getString("videoId").orEmpty()
    if (stored.length == 11) return stored
    val uri = localConfiguration?.uri
    if (uri?.scheme == "muify" && uri.host == "pending") {
        return Uri.decode(uri.lastPathSegment.orEmpty()).takeIf { it.length == 11 }.orEmpty()
    }
    return ""
}

internal fun MediaItem.isSuggestedTrack(): Boolean =
    mediaMetadata.extras?.getBoolean("suggested") ?: false

internal fun MediaItem.isPendingTrack(): Boolean =
    localConfiguration?.uri?.host == "pending" || mediaId.startsWith("pending:")

internal fun MediaItem.playlistName(): String? = mediaMetadata.extras?.getString("playlistName")

internal fun MediaItem.albumName(): String =
    mediaMetadata.albumTitle?.toString().orEmpty().ifBlank {
        mediaMetadata.extras?.getString("album").orEmpty()
    }

internal fun MediaItem.storedDurationMs(): Long =
    mediaMetadata.extras?.getLong("duration") ?: 0L

internal fun MediaItem.storedStreamUrl(): String? =
    mediaMetadata.extras?.getString("streamUrl")?.takeIf { it.isNotBlank() }

internal fun MediaItem.storedStatus(): String =
    mediaMetadata.extras?.getString("status")?.takeIf { it.isNotBlank() }
        ?: if (libraryId() != null) "ready" else "pending"

private fun MediaItem.toJson() = buildJsonObject {
    val meta = mediaMetadata
    val needsResolution = localConfiguration?.uri?.host == "hybrid" || mediaId.startsWith(DIRECT_MEDIA_ID_PREFIX)
    put("id", if (needsResolution) "pending:${catalogVideoId()}" else mediaId)
    put("title", meta.title?.toString().orEmpty())
    put("artist", meta.artist?.toString().orEmpty())
    put("artwork", meta.artworkUri?.toString().orEmpty())
    put("duration", storedDurationMs())
    put("favourite", meta.extras?.getBoolean("favourite") ?: false)
    put("album", albumName())
    playlistName()?.let { put("playlistName", it) }
    put("videoId", catalogVideoId())
    put("suggested", isSuggestedTrack())
    storedStreamUrl()?.let { put("streamUrl", it) }
    put("status", storedStatus())
}

private fun JsonObject.toMediaItem(): MediaItem {
    val id = this["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: throw IllegalArgumentException("missing id")
    val pending = id.startsWith("pending:")
    val videoId = this["videoId"]?.jsonPrimitive?.contentOrNull.orEmpty()
        .ifBlank { if (pending) id.removePrefix("pending:") else "" }
    return playbackMediaItem(
        id = if (pending) "" else id,
        title = this["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        artist = this["artist"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        album = this["album"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        artwork = this["artwork"]?.jsonPrimitive?.contentOrNull,
        durationMs = longValue("duration"),
        favourite = this["favourite"]?.jsonPrimitive?.booleanOrNull ?: false,
        videoId = videoId,
        suggested = this["suggested"]?.jsonPrimitive?.booleanOrNull ?: false,
        pending = pending,
        playlistName = this["playlistName"]?.jsonPrimitive?.contentOrNull,
        streamUrl = this["streamUrl"]?.jsonPrimitive?.contentOrNull,
        status = this["status"]?.jsonPrimitive?.contentOrNull ?: if (pending) "pending" else "ready"
    )
}

private fun JsonObject.longValue(key: String): Long {
    val value = this[key]?.jsonPrimitive ?: return 0L
    return value.longOrNull ?: value.contentOrNull?.toLongOrNull() ?: 0L
}
