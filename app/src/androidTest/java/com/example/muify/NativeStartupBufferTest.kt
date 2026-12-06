package com.example.muify

import android.media.MediaDataSource
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class NativeStartupBufferTest {
    @Test fun measuresRealAacContinuationAndRecognizesShortTail() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val bytes = context.assets.open("tone.m4a").use { it.readBytes() }
        val source = object : MediaDataSource() {
            override fun getSize() = bytes.size.toLong()
            override fun close() {}
            override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                if (size == 0) return 0
                if (position >= bytes.size) return -1
                val count = minOf(size, bytes.size - position.toInt())
                bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
                return count
            }
        }
        source.use {
            val middle = ServerAudioCoverage.probe(it, 10_000_000, 5_000_000)
            assertTrue(middle.playableUs >= 5_000_000 && !middle.reachedEnd)
            val tail = ServerAudioCoverage.probe(it, 33_000_000, 5_000_000)
            assertTrue(tail.playableUs in 1..2_100_000 && tail.reachedEnd)
        }
    }

    @Test fun realAacStartsWithTenSecondsOfPlayableBuffer() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val fixture = File.createTempFile("native-aac-", ".m4a", context.cacheDir)
        instrumentation.context.assets.open("tone.m4a").use { input ->
            fixture.outputStream().use { output -> input.copyTo(output) }
        }
        val initialBuffer = CompletableFuture<Long>()
        var player: ExoPlayer? = null
        try {
            instrumentation.runOnMainSync {
                val control = NativeStartupLoadControl()
                val engine = ExoPlayer.Builder(context).setLoadControl(control).build()
                player = engine
                engine.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (isPlaying) initialBuffer.complete(engine.bufferedPosition)
                    }
                })
                engine.setMediaItem(MediaItem.Builder().setUri(Uri.fromFile(fixture))
                    .setTag(NativeStartupGate {}).build())
                engine.prepare()
                engine.play()
            }
            assertTrue(initialBuffer.get(20, TimeUnit.SECONDS) >= NATIVE_STARTUP_BUFFER_MS)
        } finally {
            instrumentation.runOnMainSync { player?.release() }
            fixture.delete()
        }
    }
}
