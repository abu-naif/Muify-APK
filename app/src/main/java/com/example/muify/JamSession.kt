package com.example.muify

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class JamParticipant(
    val id: String,
    val username: String,
    val displayName: String,
    val isHost: Boolean,
    val client: String
)

data class JamTrack(
    val track: HomeTrack,
    val addedBy: String = ""
)

data class JamRoomState(
    val code: String,
    val hostId: String,
    val hostName: String,
    val isHost: Boolean,
    val guestsCanControl: Boolean,
    val canControl: Boolean,
    val queue: List<JamTrack>,
    val index: Int,
    val isPlaying: Boolean,
    val positionMs: Long,
    val updatedAtMs: Long,
    val version: Int,
    val participants: List<JamParticipant>
) {
    val participantCount: Int get() = participants.size
}

data class JamUiState(
    val room: JamRoomState? = null,
    val connected: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val notice: String? = null
)

internal object JamRuntime {
    @Volatile
    var active: Boolean = false
}

internal class JamClient(
    private val repository: HomeRepository,
    private val scope: CoroutineScope,
    private val onRemoteSync: (room: JamRoomState, targetPositionMs: Long, versionChanged: Boolean) -> Unit
) {
    private val mutableState = MutableStateFlow(JamUiState())
    val state = mutableState.asStateFlow()

    private val wsClient = repository.client.newBuilder()
        .pingInterval(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    @Volatile private var socket: WebSocket? = null
    @Volatile private var clockOffsetMs = 0L
    @Volatile private var hasClockSample = false
    @Volatile private var lastSyncSentAt = 0L
    @Volatile private var lastVersion = 0
    @Volatile private var intentionalClose = false
    @Volatile private var sessionGeneration = 0L
    private var connectJob: Job? = null
    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null

    fun shareLink(code: String): String = "${repository.serverOrigin().trimEnd('/')}/jam/$code"

    fun startJam(tracks: List<HomeTrack>, index: Int, positionMs: Long, isPlaying: Boolean) {
        if (mutableState.value.busy) return
        val previousCode = mutableState.value.room?.code
        val gen = ++sessionGeneration
        connectJob?.cancel()
        closeSocket(sendLeave = previousCode != null)
        if (previousCode != null) {
            scope.launch(Dispatchers.IO) { runCatching { restRequest("POST", "/api/jam/$previousCode/leave", buildJsonObject {}) } }
        }
        mutableState.update { it.copy(busy = true, error = null, notice = null) }
        connectJob = scope.launch {
            try {
                val payload = buildJsonObject {
                    put("tracks", buildJsonArray { tracks.forEach { add(trackToJson(it)) } })
                    put("index", index.coerceAtLeast(0))
                    put("positionMs", positionMs.coerceAtLeast(0))
                    put("isPlaying", isPlaying)
                    put("guestsCanControl", true)
                    put("client", "android")
                }
                val response = withContext(Dispatchers.IO) { restRequest("POST", "/api/jam", payload) }
                val room = parseRoom(response.getValue("room").jsonObject)
                if (gen != sessionGeneration) {
                    withContext(Dispatchers.IO) { runCatching { restRequest("POST", "/api/jam/${room.code}/leave", buildJsonObject {}) } }
                    return@launch
                }
                val serverTime = response["serverTimeMs"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
                clockOffsetMs = serverTime - System.currentTimeMillis()
                hasClockSample = true
                lastSyncSentAt = 0L
                lastVersion = 0
                JamRuntime.active = true
                mutableState.value = JamUiState(room = room, busy = false, notice = "Jam ${room.code} is live!")
                connectSocket(room.code, gen)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen == sessionGeneration) {
                    JamRuntime.active = false
                    mutableState.update { it.copy(busy = false, error = e.message ?: "Could not start Jam.") }
                }
            }
        }
    }

    fun joinJam(rawCode: String) {
        val code = rawCode.filter(Char::isLetterOrDigit).uppercase()
        if (code.length != 6) {
            mutableState.update { it.copy(error = "Enter a 6-character Jam code.") }
            return
        }
        if (mutableState.value.room?.code == code && mutableState.value.connected) return
        if (mutableState.value.busy) return
        val previousCode = mutableState.value.room?.code
        val gen = ++sessionGeneration
        connectJob?.cancel()
        if (previousCode != null && previousCode != code) {
            closeSocket(sendLeave = true)
            scope.launch(Dispatchers.IO) { runCatching { restRequest("POST", "/api/jam/$previousCode/leave", buildJsonObject {}) } }
        }
        mutableState.update { it.copy(busy = true, error = null, notice = null) }
        connectJob = scope.launch {
            try {
                val response = withContext(Dispatchers.IO) { restRequest("GET", "/api/jam/$code") }
                val room = parseRoom(response.getValue("room").jsonObject)
                if (gen != sessionGeneration) {
                    withContext(Dispatchers.IO) { runCatching { restRequest("POST", "/api/jam/${room.code}/leave", buildJsonObject {}) } }
                    return@launch
                }
                val serverTime = response["serverTimeMs"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
                lastVersion = 0
                hasClockSample = false
                lastSyncSentAt = 0L
                JamRuntime.active = true
                mutableState.value = JamUiState(room = room, busy = false, notice = "Joined Jam ${room.code}.")
                applyIncomingRoom(room, serverTime)
                connectSocket(room.code, gen)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen == sessionGeneration) {
                    JamRuntime.active = false
                    mutableState.update { it.copy(busy = false, error = e.message ?: "Jam session not found.") }
                }
            }
        }
    }

    fun leaveJam() {
        val code = mutableState.value.room?.code
        sessionGeneration++
        connectJob?.cancel()
        connectJob = null
        JamRuntime.active = false
        closeSocket(sendLeave = true)
        lastVersion = 0
        hasClockSample = false
        lastSyncSentAt = 0L
        mutableState.value = JamUiState(notice = "Left the Jam.")
        if (code != null) {
            scope.launch(Dispatchers.IO) { runCatching { restRequest("POST", "/api/jam/$code/leave", buildJsonObject {}) } }
        }
    }

    fun endJam() {
        val code = mutableState.value.room?.code
        sessionGeneration++
        connectJob?.cancel()
        connectJob = null
        JamRuntime.active = false
        val activeSocket = socket
        if (activeSocket != null) {
            activeSocket.send(buildJsonObject { put("type", "end") }.toString())
        } else if (code != null) {
            scope.launch(Dispatchers.IO) { runCatching { restRequest("DELETE", "/api/jam/$code") } }
        }
        closeSocket(sendLeave = false)
        lastVersion = 0
        hasClockSample = false
        lastSyncSentAt = 0L
        mutableState.value = JamUiState(notice = "Jam session ended.")
    }

    fun send(payload: JsonObject): Boolean {
        val ws = socket
        if (ws == null) {
            mutableState.update { it.copy(error = "Reconnecting to Jam…") }
            return false
        }
        return ws.send(payload.toString())
    }

    fun addTrack(track: HomeTrack) {
        send(buildJsonObject {
            put("type", "add_track")
            put("track", trackToJson(track))
        })
    }

    fun removeTrack(index: Int) {
        send(buildJsonObject {
            put("type", "remove_track")
            put("index", index)
        })
    }

    fun selectTrack(index: Int) {
        send(buildJsonObject {
            put("type", "set_track")
            put("index", index)
            put("positionMs", 0)
            put("isPlaying", true)
        })
    }

    fun toggleGuestControl() {
        val room = mutableState.value.room ?: return
        if (!room.isHost) return
        send(buildJsonObject {
            put("type", "set_permissions")
            put("guestsCanControl", !room.guestsCanControl)
        })
    }

    fun close() {
        sessionGeneration++
        connectJob?.cancel()
        connectJob = null
        JamRuntime.active = false
        closeSocket(sendLeave = false)
    }

    private fun closeSocket(sendLeave: Boolean = false) {
        intentionalClose = true
        heartbeatJob?.cancel()
        heartbeatJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        val active = socket
        socket = null
        if (active != null) {
            if (sendLeave) {
                runCatching { active.send(buildJsonObject { put("type", "leave") }.toString()) }
            }
            active.close(1000, "closed")
        }
    }

    private fun connectSocket(code: String, gen: Long) {
        closeSocket(sendLeave = false)
        if (gen != sessionGeneration) return
        intentionalClose = false
        val origin = repository.serverOrigin().toHttpUrl()
        val wsScheme = if (origin.isHttps) "wss" else "ws"
        val portPart = if ((origin.isHttps && origin.port != 443) || (!origin.isHttps && origin.port != 80)) ":${origin.port}" else ""
        val url = "$wsScheme://${origin.host}$portPart/api/jam/$code/ws?client=android"
        val request = Request.Builder().url(url).build()
        socket = wsClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (gen != sessionGeneration || intentionalClose || socket !== webSocket) {
                    webSocket.close(1000, "stale")
                    return
                }
                scope.launch(Dispatchers.Main) {
                    if (gen != sessionGeneration || intentionalClose || socket !== webSocket) return@launch
                    mutableState.update { it.copy(connected = true, error = null) }
                    heartbeatJob?.cancel()
                    heartbeatJob = scope.launch {
                        while (isActive && gen == sessionGeneration && !intentionalClose && socket === webSocket) {
                            delay(10_000)
                            if (gen != sessionGeneration || intentionalClose || socket !== webSocket) break
                            lastSyncSentAt = System.currentTimeMillis()
                            webSocket.send(buildJsonObject { put("type", "sync") }.toString())
                        }
                    }
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (gen != sessionGeneration || intentionalClose || socket !== webSocket) return
                val obj = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                val type = obj["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
                scope.launch(Dispatchers.Main) {
                    if (gen != sessionGeneration || intentionalClose || socket !== webSocket) return@launch
                    when (type) {
                        "state" -> {
                            val roomObj = obj["room"] as? JsonObject ?: return@launch
                            val room = runCatching { parseRoom(roomObj) }.getOrNull() ?: return@launch
                            val serverTime = obj["serverTimeMs"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
                            mutableState.update { it.copy(room = room, connected = true, error = null) }
                            applyIncomingRoom(room, serverTime)
                        }
                        "error" -> {
                            val msg = obj["message"]?.jsonPrimitive?.contentOrNull ?: "Jam action rejected."
                            mutableState.update { it.copy(error = msg) }
                        }
                        "ended" -> {
                            val reason = obj["reason"]?.jsonPrimitive?.contentOrNull ?: "Jam session ended."
                            sessionGeneration++
                            JamRuntime.active = false
                            closeSocket(sendLeave = false)
                            lastVersion = 0
                            hasClockSample = false
                            lastSyncSentAt = 0L
                            mutableState.value = JamUiState(notice = reason)
                        }
                    }
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                handleDisconnect(webSocket, code, gen)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                handleDisconnect(webSocket, response?.code ?: 0, gen)
            }
        })
    }

    private fun handleDisconnect(webSocket: WebSocket, closeCode: Int, gen: Long) {
        scope.launch(Dispatchers.Main) {
            if (socket === webSocket) {
                socket = null
                heartbeatJob?.cancel()
            }
            if (gen != sessionGeneration || intentionalClose) return@launch
            mutableState.update { it.copy(connected = false) }
            val currentCode = mutableState.value.room?.code
            if (currentCode != null && closeCode !in setOf(1000, 4401, 4404)) {
                reconnectJob?.cancel()
                reconnectJob = scope.launch {
                    delay(2_500)
                    if (gen == sessionGeneration && !intentionalClose && mutableState.value.room?.code == currentCode) {
                        connectSocket(currentCode, gen)
                    }
                }
            }
        }
    }

    private fun updateClockOffset(serverTimeMs: Long) {
        if (serverTimeMs <= 0L) return
        val now = System.currentTimeMillis()
        var sample = serverTimeMs - now
        val sentAt = lastSyncSentAt
        if (sentAt > 0L) {
            val rtt = now - sentAt
            lastSyncSentAt = 0L
            if (rtt in 0L..2_000L) {
                sample = serverTimeMs + rtt / 2L - now
            }
        }
        if (!hasClockSample || kotlin.math.abs(sample - clockOffsetMs) > 5_000L) {
            clockOffsetMs = sample
            hasClockSample = true
        } else {
            clockOffsetMs = (clockOffsetMs * 3L + sample) / 4L
        }
    }

    private fun applyIncomingRoom(room: JamRoomState, serverTimeMs: Long) {
        if (!JamRuntime.active || mutableState.value.room?.code != room.code) return
        updateClockOffset(serverTimeMs)
        if (room.version < lastVersion) return
        val versionChanged = room.version != lastVersion
        lastVersion = room.version
        val serverNow = System.currentTimeMillis() + clockOffsetMs
        val elapsed = if (room.isPlaying) (serverNow - room.updatedAtMs).coerceAtLeast(0) else 0L
        val targetMs = (room.positionMs + elapsed).coerceAtLeast(0)
        onRemoteSync(room, targetMs, versionChanged)
    }

    private suspend fun restRequest(method: String, path: String, body: JsonObject? = null): JsonObject {
        val builder = Request.Builder().url(repository.serverOrigin().trimEnd('/') + path)
        when {
            body != null -> builder.method(method, body.toString().toRequestBody("application/json".toMediaType()))
            method == "DELETE" -> builder.delete()
            else -> builder.get()
        }
        return suspendCancellableCoroutine { continuation ->
            val call = repository.client.newCall(builder.build())
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
                override fun onResponse(call: Call, response: Response) {
                    try {
                        val result = response.use {
                            val text = it.body?.string().orEmpty()
                            val json = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
                            if (!it.isSuccessful) {
                                val msg = json?.get("error")?.jsonPrimitive?.contentOrNull
                                    ?: json?.get("detail")?.jsonPrimitive?.contentOrNull
                                    ?: "Server returned HTTP ${it.code}."
                                throw HomeApiException(it.code, msg)
                            }
                            json ?: JsonObject(emptyMap())
                        }
                        if (continuation.isActive) continuation.resume(result)
                    } catch (e: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                    }
                }
            })
        }
    }

    private fun resolveUrl(value: String?): String? {
        if (value.isNullOrBlank()) return null
        return repository.serverOrigin().toHttpUrl().resolve(value)?.toString()
    }

    private fun parseRoom(obj: JsonObject): JamRoomState {
        val queue = (obj["queue"] as? JsonArray).orEmpty().mapNotNull { el ->
            val item = el as? JsonObject ?: return@mapNotNull null
            val durSec = (item["duration"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
            JamTrack(
                track = HomeTrack(
                    id = item["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    title = item["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    artist = item["artist"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    artworkUrl = resolveUrl(item["artworkUrl"]?.jsonPrimitive?.contentOrNull),
                    favourite = false,
                    duration = (durSec * 1000.0).toLong().coerceAtLeast(0L),
                    streamUrl = resolveUrl(item["streamUrl"]?.jsonPrimitive?.contentOrNull),
                    videoId = item["videoId"]?.jsonPrimitive?.contentOrNull?.ifBlank { null },
                    status = item["status"]?.jsonPrimitive?.contentOrNull ?: "ready",
                    album = item["album"]?.jsonPrimitive?.contentOrNull.orEmpty()
                ),
                addedBy = item["addedBy"]?.jsonPrimitive?.contentOrNull.orEmpty()
            )
        }
        val participants = (obj["participants"] as? JsonArray).orEmpty().mapNotNull { el ->
            val p = el as? JsonObject ?: return@mapNotNull null
            JamParticipant(
                id = p["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                username = p["username"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                displayName = p["displayName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                isHost = p["isHost"]?.jsonPrimitive?.booleanOrNull ?: false,
                client = p["client"]?.jsonPrimitive?.contentOrNull ?: "web"
            )
        }
        return JamRoomState(
            code = obj["code"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            hostId = obj["hostId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            hostName = obj["hostName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            isHost = obj["isHost"]?.jsonPrimitive?.booleanOrNull ?: false,
            guestsCanControl = obj["guestsCanControl"]?.jsonPrimitive?.booleanOrNull ?: true,
            canControl = obj["canControl"]?.jsonPrimitive?.booleanOrNull ?: false,
            queue = queue,
            index = obj["index"]?.jsonPrimitive?.intOrNull ?: 0,
            isPlaying = obj["isPlaying"]?.jsonPrimitive?.booleanOrNull ?: false,
            positionMs = obj["positionMs"]?.jsonPrimitive?.longOrNull ?: 0L,
            updatedAtMs = obj["updatedAtMs"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis(),
            version = obj["version"]?.jsonPrimitive?.intOrNull ?: 1,
            participants = participants
        )
    }

    internal fun trackToJson(track: HomeTrack): JsonObject = buildJsonObject {
        put("id", track.id)
        put("videoId", track.videoId.orEmpty())
        put("title", track.title)
        put("artist", track.artist)
        put("album", track.album)
        put("duration", track.duration / 1000.0)
        track.artworkUrl?.let { put("artworkUrl", it) }
        put("status", track.status)
    }
}
