package org.muify.foundation.playback

import android.os.Looper
import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionResult
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.muify.foundation.shared.playback.PlaybackCoordinator
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@LooperMode(LooperMode.Mode.PAUSED)
class CoordinatorSessionPlayerTest {
    private val tracks = listOf("first", "first", "last").map {
        PlaybackCoordinator.Track("local-document", it)
    }

    @Test
    fun timelineUsesSharedShuffleTraversalAndRepeatRules() {
        val timeline = SimpleBasePlayer.State.Builder().setPlaylist((0..2).map {
            SimpleBasePlayer.MediaItemData.Builder(it).setMediaItem(MediaItem.Builder().setMediaId("$it").build()).build()
        }).build().timeline
        val shuffled = CoordinatorSessionPlayer.QueueTimeline(timeline, listOf(1, 2, 0))
        assertEquals(1, shuffled.getFirstWindowIndex(true))
        assertEquals(0, shuffled.getLastWindowIndex(true))
        assertEquals(2, shuffled.getNextWindowIndex(1, Player.REPEAT_MODE_OFF, true))
        assertEquals(C.INDEX_UNSET, shuffled.getNextWindowIndex(0, Player.REPEAT_MODE_OFF, true))
        assertEquals(1, shuffled.getNextWindowIndex(0, Player.REPEAT_MODE_ALL, true))
        assertEquals(0, shuffled.getPreviousWindowIndex(1, Player.REPEAT_MODE_ALL, true))
        assertEquals(2, shuffled.getNextWindowIndex(2, Player.REPEAT_MODE_ONE, true))
        assertEquals(1, shuffled.getNextWindowIndex(0, Player.REPEAT_MODE_OFF, false))
    }

    @Test
    fun nativePauseSeekAndNextUseThePreparingCoordinatorsLatestIntent() = session { owner, player ->
        runBlocking { owner.coordinator.selectQueue(tracks) }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Player.STATE_BUFFERING, player.playbackState)
        assertEquals(3, player.mediaItemCount)
        assertNotEquals(player.getMediaItemAt(0).mediaId, player.getMediaItemAt(1).mediaId)
        assertNull(player.getMediaItemAt(0).localConfiguration)
        player.pause()
        player.seekTo(1_234)
        assertFalse(owner.state.value.intent!!.play)
        assertEquals(1_234L, owner.state.value.intent!!.seekToMillis)
        player.seekToNextMediaItem()
        assertEquals(1, owner.state.value.index)
        assertFalse(owner.state.value.intent!!.play)
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.seekToNextMediaItem()
        assertEquals(2, owner.state.value.index)
        player.stop()
        assertEquals(PlaybackCoordinator.Snapshot(), owner.state.value)
    }

    @Test
    fun releasingSessionProjectionDoesNotStopOwnedPreparationOrQueue() = session { owner, player ->
        runBlocking { owner.coordinator.selectQueue(tracks) }
        shadowOf(Looper.getMainLooper()).idle()
        val ticket = owner.state.value.intent!!.ticket
        player.release()
        assertEquals(ticket, owner.state.value.intent!!.ticket)
        assertEquals(tracks, owner.state.value.queue)
        assertTrue(owner.scope.coroutineContext[kotlinx.coroutines.Job]!!.isActive)
        // A replacement UI/session projection observes the same owner without recreating playback.
        val replacement = CoordinatorSessionPlayer(owner)
        assertEquals(3, replacement.mediaItemCount)
        assertEquals(Player.STATE_BUFFERING, replacement.playbackState)
        replacement.release()
    }

    @Test
    fun serviceConstructsRegisteredSessionAndTerminatesWhenIdleTaskIsDismissed() {
        val controller = Robolectric.buildService(LocalPlaybackService::class.java).create()
        val service = controller.get()
        assertEquals(1, service.sessions.size)
        assertEquals(Player.STATE_IDLE, service.sessions.single().player.playbackState)
        service.onTaskRemoved(null)
        controller.destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun realControllerRoutesSelectionAndTransportCommandsAndRejectsNonDocuments() {
        val serviceController = Robolectric.buildService(PreparingService::class.java).create()
        val service = serviceController.get()
        val session = service.sessions.single()
        val connection = MediaController.Builder(service, session.token).buildAsync()
        var controller: MediaController? = null
        try {
            pumpUntil { connection.isDone }
            val connected = connection.get(1, TimeUnit.SECONDS)
            controller = connected
            val opened = connected.sendCustomCommand(LocalPlaybackService.OPEN, Bundle().apply {
                putStringArrayList(LocalPlaybackService.DOCUMENTS, arrayListOf("content://fixture/one", "content://fixture/two"))
            })
            pumpUntil { opened.isDone }
            assertEquals(SessionResult.RESULT_SUCCESS, opened.get().resultCode)
            pumpUntil { connected.mediaItemCount == 2 }
            connected.pause()
            connected.seekTo(987)
            pumpUntil { service.local.state.value.intent?.seekToMillis == 987L }
            assertFalse(service.local.state.value.intent!!.play)
            connected.seekToNextMediaItem()
            pumpUntil { service.local.state.value.index == 1 }
            val ticket = service.local.state.value.intent!!.ticket
            val invalid = connected.sendCustomCommand(LocalPlaybackService.OPEN, Bundle().apply {
                putStringArrayList(LocalPlaybackService.DOCUMENTS, arrayListOf("https://invalid.example/audio"))
            })
            pumpUntil { invalid.isDone }
            assertEquals(SessionResult.RESULT_ERROR_BAD_VALUE, invalid.get().resultCode)
            assertEquals(ticket, service.local.state.value.intent!!.ticket)
            connected.release()
            controller = null
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(ticket, service.local.state.value.intent!!.ticket)
            assertEquals(1, service.sessions.size)
        } finally {
            controller?.release()
            serviceController.destroy()
            pumpUntil { !service.local.scope.coroutineContext[kotlinx.coroutines.Job]!!.isActive }
        }
    }

    class PreparingService : LocalPlaybackService() {
        internal lateinit var local: LocalPlaybackSession
        override fun createPlaybackSession(): LocalPlaybackSession =
            LocalPlaybackSession(application) { awaitCancellation() }.also { local = it }
    }

    private fun pumpUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!condition() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.yield()
        }
        assertTrue("Android callback watchdog expired", condition())
    }

    private fun session(test: (LocalPlaybackSession, CoordinatorSessionPlayer) -> Unit) {
        val application = RuntimeEnvironment.getApplication()
        application.noBackupFilesDir.resolve("local-queue.json").delete()
        val owner = LocalPlaybackSession(application) { awaitCancellation() }
        val player = CoordinatorSessionPlayer(owner)
        try { test(owner, player) } finally {
            player.release()
            val shutdown = owner.close()
            val done = CountDownLatch(1)
            shutdown.invokeOnCompletion { done.countDown() }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!shutdown.isCompleted && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                done.await(5, TimeUnit.MILLISECONDS)
            }
            assertTrue("Local shutdown failed to drain", shutdown.isCompleted)
        }
    }
}
