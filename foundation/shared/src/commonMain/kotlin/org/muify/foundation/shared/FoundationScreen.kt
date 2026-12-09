package org.muify.foundation.shared

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun FoundationScreen() {
    var state by remember { mutableStateOf(FoundationState()) }
    MaterialTheme {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text("Muify", style = MaterialTheme.typography.headlineLarge)
                    Text(if (state.hasStarted) "Ready when you are." else "Your music, in one place.")
                    Button(onClick = { state = if (state.hasStarted) state.reset() else state.start() }) {
                        Text(if (state.hasStarted) "Start again" else "Get started")
                    }
                }
            }
        }
    }
}
