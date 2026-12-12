package com.example.muify

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object PlaybackTerminal {
    data class Trace(val id: Long = 0, val lines: List<String> = emptyList())
    private var started = 0L
    private val mutableTrace = MutableStateFlow(Trace())
    val trace = mutableTrace.asStateFlow()

    @Synchronized fun begin(startedAt: Long = System.nanoTime()): Long {
        started = startedAt
        val next = Trace(mutableTrace.value.id + 1)
        mutableTrace.value = next
        return next.id
    }

    @Synchronized fun add(attempt: Long, message: String) {
        val current = mutableTrace.value
        if (current.id != attempt) return
        val ms = (System.nanoTime() - started).coerceAtLeast(0) / 1_000_000_000.0
        val stamp = String.format(Locale.US, "%.3f", ms)
        mutableTrace.value = current.copy(lines = current.lines.takeLast(119) + "[+$stamp s] $message")
    }

    @Synchronized fun note(message: String) {
        val current = mutableTrace.value
        if (current.id == 0L) return
        val ms = (System.nanoTime() - started).coerceAtLeast(0) / 1_000_000_000.0
        val stamp = String.format(Locale.US, "%.3f", ms)
        mutableTrace.value = current.copy(lines = current.lines.takeLast(119) + "[+$stamp s] $message")
    }
}

@Composable
internal fun PlaybackTerminalView(modifier: Modifier = Modifier) {
    val trace by PlaybackTerminal.trace.collectAsState()
    key(trace.id) { TerminalLines(trace.lines, modifier) }
}

@Composable
private fun TerminalLines(lines: List<String>, modifier: Modifier) {
    val scroll = rememberScrollState()
    val context = LocalContext.current
    var previousMax by remember { mutableIntStateOf(0) }
    LaunchedEffect(lines) {
        val atBottom = scroll.value >= previousMax
        withFrameNanos { }
        if (atBottom) scroll.scrollTo(scroll.maxValue)
        previousMax = scroll.maxValue
    }
    Column(modifier.background(Color(0xFF0E1314))) {
        Row(
            Modifier.fillMaxWidth().background(Color(0xFF161E20)).padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            Text(
                "PLAYBACK TERMINAL",
                color = Color(0xFF8BB896),
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                enabled = lines.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                onClick = {
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                        ClipData.newPlainText("Muify playback diagnostics", lines.joinToString("\n")))
                }
            ) { Text("Copy", fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
        }
        SelectionContainer(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(12.dp)) {
            Text(lines.joinToString("\n").ifBlank { "Playback diagnostics will appear here." },
                color = Color(0xFFB7E5BF), fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp)
        }
    }
}
