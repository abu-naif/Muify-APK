package com.example.muify

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

private val jamPaper = Color(0xFFF7F2F6)
private val jamMist = Color(0xFFA898A8)
private val jamAccent = Color(0xFFFF2D78)
private val jamPinkSoft = Color(0xFFFF6B9D)
private val jamCard = Color(0xFF1C121C)
private val jamRaised = Color(0xFF2A1524)

@Composable
fun JamPage(
    state: JamUiState,
    loader: ImageLoader,
    shareLink: (String) -> String,
    onBack: () -> Unit,
    onStart: () -> Unit,
    onJoin: (String) -> Unit,
    onLeave: () -> Unit,
    onEnd: () -> Unit,
    onToggleGuestControl: () -> Unit,
    onSelectTrack: (Int) -> Unit,
    onRemoveTrack: (Int) -> Unit,
    onAddTrack: (HomeTrack) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var codeInput by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<HomeTrack>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }

    LaunchedEffect(searchQuery) {
        val term = searchQuery.trim()
        if (term.isEmpty()) {
            searchResults = emptyList()
            searching = false
            return@LaunchedEffect
        }
        delay(300)
        searching = true
        searchResults = runCatching {
            val local = runCatching { MuifyBackend.repository.searchStored(term) }.getOrDefault(emptyList())
            val remote = runCatching { YouTubeMusicClient.shared.search(term, MusicSearchKind.SONG) }.getOrDefault(emptyList())
            val seen = local.mapNotNullTo(HashSet()) { it.videoId }
            val extra = remote.filter { it.id !in seen }.take(8).map { hit ->
                HomeTrack(
                    id = "",
                    title = hit.title.ifBlank { "Untitled" },
                    artist = hit.artist,
                    artworkUrl = hit.thumbnail,
                    favourite = false,
                    duration = hit.duration,
                    videoId = hit.id.takeIf { it.length == 11 },
                    status = "external",
                    album = hit.album
                )
            }
            local.take(6) + extra
        }.getOrDefault(emptyList())
        searching = false
    }

    val room = state.room
    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp + LocalShellClearance.current),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "back") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack, contentPadding = PaddingValues(0.dp)) {
                    Text("←  Back", color = jamPinkSoft)
                }
                Spacer(Modifier.weight(1f))
                if (room != null) {
                    val badgeColor = if (state.connected) Color(0xFF34D399) else Color(0xFFFBBF24)
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(badgeColor.copy(alpha = 0.14f))
                            .border(1.dp, badgeColor.copy(alpha = 0.35f), CircleShape)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(badgeColor))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (state.connected) "Synced Live" else "Reconnecting…",
                            color = badgeColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        item(key = "title") {
            Text("Jam Session", color = jamPaper, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text(
                "Listen together in real-time sync across Web and Android.",
                color = jamMist,
                fontSize = 14.sp
            )
        }

        state.error?.let { err ->
            item(key = "error") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(jamAccent.copy(alpha = 0.15f))
                        .border(1.dp, jamAccent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                        .padding(14.dp)
                ) {
                    Text(err, color = jamPinkSoft, fontSize = 13.sp)
                }
            }
        }

        if (state.error == null && !state.notice.isNullOrBlank()) {
            item(key = "notice") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(jamCard)
                        .padding(14.dp)
                ) {
                    Text(state.notice, color = jamPaper, fontSize = 13.sp)
                }
            }
        }

        if (room == null) {
            item(key = "start-card") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(jamCard)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Start a Jam", color = jamPaper, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Creates a 6-character code from your current queue so friends can join and control playback together.",
                        color = jamMist,
                        fontSize = 13.sp
                    )
                    Button(
                        onClick = onStart,
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = jamAccent, contentColor = Color.White)
                    ) {
                        Text(if (state.busy) "Starting…" else "Start a Jam", fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            item(key = "join-card") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(jamCard)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Join with Code", color = jamPaper, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { raw ->
                            codeInput = raw.filter(Char::isLetterOrDigit).uppercase().take(6)
                        },
                        singleLine = true,
                        placeholder = { Text("ABC123", color = jamMist.copy(alpha = 0.6f)) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = jamPaper,
                            unfocusedTextColor = jamPaper,
                            focusedContainerColor = Color(0xFF242126),
                            unfocusedContainerColor = Color(0xFF242126),
                            focusedBorderColor = jamAccent,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
                            cursorColor = jamAccent
                        )
                    )
                    Button(
                        onClick = { onJoin(codeInput) },
                        enabled = !state.busy && codeInput.length == 6,
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White.copy(alpha = 0.14f),
                            contentColor = jamPaper
                        )
                    ) {
                        Text("Join Jam", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        } else {
            item(key = "room-header") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(jamCard)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("INVITE CODE", color = jamMist, fontSize = 11.sp, letterSpacing = 1.4.sp)
                            Text(
                                room.code,
                                color = jamPaper,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = 4.sp
                            )
                        }
                        if (room.isHost) {
                            TextButton(onClick = onEnd) {
                                Text("End Jam", color = jamPinkSoft, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            TextButton(onClick = onLeave) {
                                Text("Leave", color = jamPaper, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            Modifier
                                .weight(1f)
                                .height(40.dp)
                                .muifyGlass(RoundedCornerShape(20.dp))
                                .clickable {
                                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                                        ClipData.newPlainText("Muify Jam Code", room.code)
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Copy Code", color = jamPaper, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .height(40.dp)
                                .muifyGlass(RoundedCornerShape(20.dp))
                                .clickable {
                                    val link = shareLink(room.code)
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, "Join my Muify Jam (${room.code}): $link")
                                    }
                                    context.startActivity(Intent.createChooser(share, "Share Jam invite"))
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Share Link", color = jamPaper, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }

                    Text("${room.participantCount} listening", color = jamMist, fontSize = 12.sp)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(room.participants, key = { it.id }) { member ->
                            Row(
                                Modifier
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    (if (member.isHost) "♕ " else "") + member.displayName +
                                        " · " + if (member.client == "android") "APK" else "Web",
                                    color = jamPaper,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }

                    if (room.isHost) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Guests can control playback", color = jamPaper, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    if (room.guestsCanControl) "Anyone in the Jam can play, pause, skip, and seek."
                                    else "Host-only playback. Guests can still add songs.",
                                    color = jamMist,
                                    fontSize = 12.sp
                                )
                            }
                            Switch(
                                checked = room.guestsCanControl,
                                onCheckedChange = { onToggleGuestControl() },
                                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = jamAccent)
                            )
                        }
                    }
                }
            }

            item(key = "add-search") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(jamCard)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Add to Jam Queue", color = jamPaper, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it.take(120) },
                        singleLine = true,
                        placeholder = { Text("Search songs to add…", color = jamMist) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = CircleShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = jamPaper,
                            unfocusedTextColor = jamPaper,
                            focusedContainerColor = Color(0xFF242126),
                            unfocusedContainerColor = Color(0xFF242126),
                            focusedBorderColor = jamAccent,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
                            cursorColor = jamAccent
                        )
                    )
                    if (searching) {
                        Text("Searching…", color = jamMist, fontSize = 12.sp)
                    }
                    searchResults.forEach { hit ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onAddTrack(hit)
                                    searchQuery = ""
                                    searchResults = emptyList()
                                }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = hit.artworkUrl,
                                contentDescription = null,
                                imageLoader = loader,
                                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(jamRaised),
                                contentScale = ContentScale.Crop
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(hit.title, color = jamPaper, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(hit.artist, color = jamMist, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("+ Add", color = jamPinkSoft, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 8.dp))
                        }
                    }
                }
            }

            item(key = "queue-heading") {
                Text("Shared Queue (${room.queue.size})", color = jamPaper, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            }

            if (room.queue.isEmpty()) {
                item(key = "queue-empty") {
                    Text("No songs in this Jam yet. Search above to add the first track.", color = jamMist, fontSize = 14.sp)
                }
            } else {
                itemsIndexed(room.queue, key = { idx, item -> "${item.track.id}:${item.track.videoId}:$idx" }) { idx, item ->
                    val active = idx == room.index
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (active) jamAccent.copy(alpha = 0.16f) else jamCard)
                            .clickable(enabled = room.canControl) { onSelectTrack(idx) }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = item.track.artworkUrl,
                            contentDescription = null,
                            imageLoader = loader,
                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(jamRaised),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                item.track.title,
                                color = if (active) jamPinkSoft else jamPaper,
                                fontSize = 14.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                buildString {
                                    append(item.track.artist)
                                    if (item.addedBy.isNotBlank()) append(" · Added by ${item.addedBy}")
                                },
                                color = jamMist,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (room.canControl) {
                            IconButton(onClick = { onRemoveTrack(idx) }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Remove track", tint = jamMist, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
