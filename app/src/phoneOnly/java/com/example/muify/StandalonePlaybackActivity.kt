package com.example.muify

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import okhttp3.Authenticator
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

@UnstableApi
class StandalonePlaybackActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: ExoPlayer? = null
    private var attempt: Job? = null
    private var client: OkHttpClient? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface {
                    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
                        var input by remember { mutableStateOf("") }
                        Text("Phone-only playback")
                        OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(),
                            label = { Text("Video ID or YouTube watch URL") }, singleLine = true)
                        Button(onClick = { start(input.trim()) }) { Text("Play") }
                        PlaybackTerminalView(Modifier.weight(1f).fillMaxWidth())
                    }
                }
            }
        }
    }

    private fun start(input: String) {
        val id = PlaybackTerminal.begin()
        fun log(text: String) = PlaybackTerminal.add(id, text)
        stopPlayback()
        val url = input.toHttpUrlOrNull()
        val video = (when (url?.host) {
            "www.youtube.com", "youtube.com", "m.youtube.com", "music.youtube.com" ->
                url.queryParameter("v")?.takeIf { url.encodedPath == "/watch" }
            "youtu.be" -> url.pathSegments.singleOrNull()
            else -> input
        })?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
        val access = PlaybackAudioResolvers.parseDirect(BuildConfig.NATIVE_DIRECT_CONFIGURATION)
        if (video == null || access == null) {
            log(if (video == null) "Enter a valid video ID or YouTube watch URL."
                else "Build with approved muify.nativeDirect upstream configuration.")
            return
        }
        val network = OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES)
            .authenticator(Authenticator.NONE).proxyAuthenticator(Authenticator.NONE)
            .followRedirects(false).followSslRedirects(false)
            .callTimeout(20, TimeUnit.SECONDS).build()
        client = network
        attempt = scope.launch {
            val started = System.nanoTime()
            var requestCount = 0
            var probe = 0L
            log("Looking up $video.")
            val extractor = DirectPlayerAudioExtractor(access, network, timeoutMs = 10_000,
                requestStarted = {
                    if (++requestCount == 2) {
                        probe = System.nanoTime()
                        log("Metadata lookup and selection took ${(probe - started) / 1_000_000} ms. Checking byte zero.")
                    }
                })
            val audio = try {
                extractor.resolve(video, null)
            } catch (error: DirectPlayerAudioExtractor.ExtractionException) {
                log("Lookup failed (${error.failure.code}${error.httpStatus?.let { ", HTTP $it" }.orEmpty()}).")
                return@launch
            }
            log("Selected AAC format ${audio.formatId}. Byte-zero check passed in ${(System.nanoTime() - probe) / 1_000_000} ms.")
            val first = AtomicBoolean(true)
            val factory = DataSource.Factory {
                StandaloneAudioSource(network, audio) { host ->
                    if (first.compareAndSet(true, false)) log("First playback bytes received from $host.")
                }
            }
            val exo = ExoPlayer.Builder(this@StandalonePlaybackActivity)
                .setLoadControl(NativeStartupLoadControl(minBufferMs = 9_000, maxBufferMs = 11_000)).build()
            player = exo
            val item = MediaItem.Builder().setUri("phone-only://audio/$video").setMimeType(audio.resource.mimeType)
                .setTag(NativeStartupGate { log("Playable startup buffer ready ($it).") }).build()
            exo.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    log("Playback failed (${error.errorCodeName}).")
                }
            })
            exo.setMediaSource(ProgressiveMediaSource.Factory(factory)
                .setContinueLoadingCheckIntervalBytes(32 * 1024).createMediaSource(item))
            exo.prepare()
            exo.play()
            while (isActive && exo.playerError == null) {
                if (exo.isPlaying && exo.currentPosition > 0) {
                    log("The playhead started advancing.")
                    break
                }
                delay(20)
            }
        }
    }

    private fun stopPlayback() {
        attempt?.cancel()
        client?.dispatcher?.cancelAll()
        player?.release()
        player = null
        client?.connectionPool?.evictAll()
    }

    override fun onDestroy() {
        stopPlayback()
        scope.cancel()
        super.onDestroy()
    }
}

