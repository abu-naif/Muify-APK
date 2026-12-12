package com.example.muify

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.muify.ui.theme.MuifyColors
import androidx.compose.ui.unit.sp

@Composable
private fun HomeSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(MuifyColors.Surface, RoundedCornerShape(36.dp)).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(title, color = MuifyColors.Foreground, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
        content()
    }
}

@Composable
fun DailyMixSection(songs: List<Song>) {
    var liked by remember { mutableStateOf(setOf<String>()) }
    HomeSection("Daily mix") {
        songs.forEach { song ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).background(MuifyColors.Placeholder, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("♪", color = MuifyColors.Accent, fontSize = 26.sp)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.title, color = MuifyColors.Foreground, fontSize = 15.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, color = MuifyColors.Muted, fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = {
                    liked = if (song.id in liked) liked - song.id else liked + song.id
                }) {
                    Text(if (song.id in liked) "♥" else "♡",
                        color = if (song.id in liked) MuifyColors.Accent else MuifyColors.Muted,
                        fontSize = 26.sp)
                }
            }
        }
    }
}

@Composable
fun ListeningSection(stats: ListeningStats) {
    HomeSection("Your listening") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(stats.plays to "Plays", stats.likes to "Likes", stats.songs to "Songs").forEach { (value, label) ->
                Column(
                    Modifier.weight(1f).background(MuifyColors.Placeholder, RoundedCornerShape(20.dp)).padding(vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(value.toString(), color = MuifyColors.Foreground, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text(label, color = MuifyColors.Muted, fontSize = 13.sp)
                }
            }
        }
        Text("${stats.minutes} min heard in this version of Muify.", color = MuifyColors.Muted, fontSize = 14.sp)
        Text("Statistics", color = MuifyColors.Accent, fontSize = 14.sp)
    }
}


