package com.example.muify

import android.content.ComponentName
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun playerControlsShareTheServiceAndContinueInBackground() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val audio = File(context.cacheDir, "playback-test.wav")
        writeSilentWav(audio)
        val future = compose.runOnUiThread {
            MediaController.Builder(context,
                SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync()
        }
        val controller = future.get(15, TimeUnit.SECONDS)
        try {
            compose.runOnUiThread {
                controller.setMediaItems((1..2).map { index ->
                    MediaItem.Builder().setMediaId("playback-test-$index").setUri(Uri.fromFile(audio))
                        .setMediaMetadata(MediaMetadata.Builder().setTitle("Playback test $index").setArtist("Local test audio").build())
                        .build()
                })
                controller.prepare()
                controller.play()
            }
            awaitPlayer { controller.isPlaying }
            compose.onNodeWithContentDescription("Open now playing").performClick()
            compose.onNodeWithContentDescription("Close player").assertExists()
            compose.onAllNodesWithText("Playback test 1").onLast().assertExists()
            compose.onAllNodesWithContentDescription("Pause").onLast().performClick()
            awaitPlayer { !controller.playWhenReady }
            // The thumb must follow progress across the track, rather than remain at its centre.
            val seekBounds = compose.onAllNodesWithContentDescription("Seek song").onLast()
                .fetchSemanticsNode().boundsInRoot
            val startThumb = compose.onAllNodesWithContentDescription("Playback position", useUnmergedTree = true)
                .onLast().fetchSemanticsNode().boundsInRoot
            assertTrue("Thumb starts near the beginning", startThumb.center.x < seekBounds.left + seekBounds.width * 0.1f)
            compose.onAllNodesWithContentDescription("Seek song").onLast()
                .performSemanticsAction(SemanticsActions.SetProgress) { it(90000f) }
            awaitPlayer { controller.currentPosition in 89800L..90200L }
            val movedThumb = compose.onAllNodesWithContentDescription("Playback position", useUnmergedTree = true)
                .onLast().fetchSemanticsNode().boundsInRoot
            assertTrue("Thumb moves with playback", movedThumb.center.x > seekBounds.left + seekBounds.width * 0.7f)
            compose.onAllNodesWithContentDescription("Seek song").onLast()
                .performSemanticsAction(SemanticsActions.SetProgress) { it(4000f) }
            awaitPlayer { controller.currentPosition in 3800L..4200L }
            compose.onNodeWithContentDescription("Shuffle off").performClick()
            awaitPlayer { controller.shuffleModeEnabled }
            compose.onNodeWithContentDescription("Shuffle on").performClick()
            compose.onNodeWithContentDescription("Repeat off").performClick()
            awaitPlayer { controller.repeatMode == Player.REPEAT_MODE_ALL }
            compose.onNodeWithContentDescription("Repeat all").performClick()
            awaitPlayer { controller.repeatMode == Player.REPEAT_MODE_ONE }
            compose.onNodeWithContentDescription("Repeat one").performClick()
            compose.onNodeWithContentDescription("Next song").performClick()
            awaitPlayer { controller.currentMediaItemIndex == 1 }
            compose.onNodeWithContentDescription("Previous song").performClick()
            awaitPlayer { controller.currentMediaItemIndex == 0 }
            compose.onAllNodesWithContentDescription("Play").onLast().performClick()
            awaitPlayer { controller.isPlaying }
            // Pulling the cover down dismisses the player without stopping playback.
            compose.onNodeWithContentDescription("Playback test 1").performTouchInput { swipeDown() }
            compose.onNodeWithContentDescription("Close player").assertDoesNotExist()
            compose.onNodeWithContentDescription("Open now playing").assertExists()
            assertTrue(compose.runOnUiThread { controller.isPlaying })
            compose.onNodeWithContentDescription("Open now playing").performClick()
            compose.onNodeWithContentDescription("Close player").performClick()
            compose.onNodeWithContentDescription("Open now playing").assertExists()
            compose.activityRule.scenario.onActivity { it.moveTaskToBack(true) }
            Thread.sleep(1500)
            assertTrue(compose.runOnUiThread { controller.isPlaying })
        } finally {
            compose.runOnUiThread {
                controller.stop()
                controller.clearMediaItems()
                MediaController.releaseFuture(future)
            }
            audio.delete()
        }
    }

    private fun awaitPlayer(condition: () -> Boolean) {
        compose.waitUntil(timeoutMillis = 15000) { compose.runOnUiThread(condition) }
    }

    private fun writeSilentWav(file: File) {
        val dataSize = 8000 * 2 * 120
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + dataSize)
            .put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(8000).putInt(16000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(dataSize).array()
        file.outputStream().use { output ->
            output.write(header)
            output.write(ByteArray(dataSize))
        }
    }
}
