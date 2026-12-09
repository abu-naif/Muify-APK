package org.muify.foundation

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModelProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import org.muify.foundation.playback.LocalPlaybackModel
import org.muify.foundation.shared.LocalPlaybackScreen
import org.muify.foundation.shared.playback.PlaybackCoordinator.Phase

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val playback = ViewModelProvider(this)[LocalPlaybackModel::class.java]
        val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            playback.open(uris)
        }
        setContent {
            val snapshot by playback.state.collectAsState()
            val persistenceMessage by playback.persistenceMessage.collectAsState()
            val playing = snapshot.playing
            val status = when (snapshot.phase) {
                Phase.Idle -> "Open an audio file to listen."
                Phase.Preparing -> "Opening audio…"
                Phase.Buffering -> "Buffering…"
                Phase.Ready -> if (playing) "Playing" else "Paused"
                Phase.Ended -> "Playback ended."
                Phase.Failed -> "Couldn’t play this audio file."
            }
            LocalPlaybackScreen(
                status = listOfNotNull(status, persistenceMessage).joinToString("\n"),
                playLabel = if (playing) "Pause" else "Play",
                hasSelection = snapshot.index >= 0,
                canSeek = snapshot.phase == Phase.Ready || snapshot.phase == Phase.Buffering,
                onOpen = { picker.launch(arrayOf("audio/*")) },
                onToggle = playback::toggle,
                onSeekBackward = { playback.seekBy(-10_000) },
                onSeekForward = { playback.seekBy(10_000) },
                onStop = playback::stop,
                queuePosition = if (snapshot.index >= 0) "Track ${snapshot.index + 1} of ${snapshot.queueSize}" else "",
                shuffled = snapshot.shuffled,
                repeatLabel = "Repeat: ${snapshot.repeat}",
                onPrevious = playback::previousEntry,
                onNext = playback::next,
                onShuffle = playback::shuffle,
                onRepeat = playback::repeat,
            )
        }
    }
}
