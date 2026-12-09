package org.muify.foundation.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun LocalPlaybackScreen(
    status: String,
    playLabel: String,
    hasSelection: Boolean,
    canSeek: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onSeekBackward: () -> Unit,
    onSeekForward: () -> Unit,
    onStop: () -> Unit,
    queuePosition: String,
    shuffled: Boolean,
    repeatLabel: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
) {
    MaterialTheme {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text("Muify", style = MaterialTheme.typography.headlineLarge)
                    Text(status, style = MaterialTheme.typography.bodyLarge)
                    Button(onClick = onOpen) { Text("Open audio files") }
                    if (hasSelection) {
                        Text(queuePosition)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onPrevious) { Text("Previous track") }
                            OutlinedButton(onClick = onNext) { Text("Next track") }
                            OutlinedButton(onClick = onShuffle) { Text(if (shuffled) "Shuffle: on" else "Shuffle: off") }
                            OutlinedButton(onClick = onRepeat) { Text(repeatLabel) }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onToggle) { Text(playLabel) }
                            OutlinedButton(onClick = onSeekBackward, enabled = canSeek) { Text("Back 10 s") }
                            OutlinedButton(onClick = onSeekForward, enabled = canSeek) { Text("Forward 10 s") }
                            OutlinedButton(onClick = onStop) { Text("Stop") }
                        }
                    }
                }
            }
        }
    }
}
