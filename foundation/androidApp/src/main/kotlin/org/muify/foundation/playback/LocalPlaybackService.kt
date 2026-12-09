package org.muify.foundation.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Process
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.launch
import org.muify.foundation.MainActivity

@OptIn(UnstableApi::class)
open class LocalPlaybackService : MediaSessionService() {
    private lateinit var owner: LocalPlaybackSession
    private lateinit var player: CoordinatorSessionPlayer
    private var session: MediaSession? = null
    private var foregroundIssue: String? = null

    override fun onCreate() {
        super.onCreate()
        owner = createPlaybackSession()
        setListener(object : MediaSessionService.Listener {
            override fun onForegroundServiceStartNotAllowedException() {
                foregroundIssue = "Open Muify to resume playback."
                player.pause()
                publishMessage()
            }
        })
        player = CoordinatorSessionPlayer(owner)
        session = MediaSession.Builder(this, player)
            .setSessionActivity(PendingIntent.getActivity(this, 0,
                Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setCallback(object : MediaSession.Callback {
                override fun onConnectAsync(session: MediaSession, controller: MediaSession.ControllerInfo): ListenableFuture<MediaSession.ConnectionResult> {
                    if (controller.uid != Process.myUid() && !controller.isTrusted) {
                        return Futures.immediateFuture(MediaSession.ConnectionResult.reject())
                    }
                    val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                    if (controller.uid == Process.myUid()) commands.add(OPEN)
                    return Futures.immediateFuture(MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                        .setAvailableSessionCommands(commands.build()).build())
                }

                override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand, args: Bundle,
                ): ListenableFuture<SessionResult> {
                    if (customCommand != OPEN || controller.uid != Process.myUid()) {
                        return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
                    }
                    val documents = args.getStringArrayList(DOCUMENTS)
                    if (documents == null || documents.size !in 1..10_000 ||
                        documents.any { it.length > 8192 || it.toUri().scheme != "content" }
                    ) return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
                    return owner.command {
                        // Called only for the app UID while its controller submits a document selection.
                        // Starting (without a foreground deadline) preserves preparation across UI unbind.
                        startService(Intent(this@LocalPlaybackService, LocalPlaybackService::class.java))
                        foregroundIssue = null
                        publishMessage()
                        owner.open(documents.map { it.toUri() })
                        SessionResult(SessionResult.RESULT_SUCCESS)
                    }
                }
            }).build()
        addSession(checkNotNull(session))
        owner.scope.launch {
            owner.persistenceMessage.collect {
                publishMessage()
            }
        }
    }

    internal open fun createPlaybackSession() = LocalPlaybackSession(application)

    private fun publishMessage() {
        session?.setSessionExtras(Bundle().apply {
            putString(PERSISTENCE_MESSAGE, foregroundIssue ?: owner.persistenceMessage.value)
        })
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        owner.checkpoint()
        // Preserve the original buffering/playing intent; paused or non-foreground owners stop.
        if (!isPlaybackOngoing || !player.playWhenReady || player.mediaItemCount == 0) {
            pauseAllPlayersAndStopSelf()
            session?.release() // Disconnect bound controllers so they cannot retain the stopped service.
            session = null
        }
    }

    override fun onDestroy() {
        session?.release()
        session = null
        player.release()
        owner.close()
        super.onDestroy()
    }

    companion object {
        internal val OPEN = SessionCommand("org.muify.foundation.OPEN_DOCUMENTS", Bundle.EMPTY)
        internal const val DOCUMENTS = "documents"
        internal const val PERSISTENCE_MESSAGE = "persistenceMessage"
    }
}
