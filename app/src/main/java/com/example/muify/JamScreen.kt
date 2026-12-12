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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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
import com.example.muify.ui.theme.MuifyColors

private val jamSheetBg = Color(0xFF120E18)
private val jamCard = Color(0xFF1B1524)
private val jamRaised = Color(0xFF251D31)
private val jamPaper = MuifyColors.Foreground
private val jamMist = MuifyColors.Muted
private val jamAccent = MuifyColors.Accent
private val jamPinkSoft = Color(0xFFFF7BC0)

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
    onSearchSongs: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var codeInput by remember { mutableStateOf("") }
    var copiedNotice by remember { mutableStateOf(false) }
    val room = state.room

    Column(
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight(0.84f)
            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .background(jamSheetBg)
            .navigationBarsPadding()
    ) {
        // Drag handle pill
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .width(40.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.24f))
            )
        }

        // Spotify-style sheet header
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (room != null) "Jam" else "Start a Jam",
                        color = jamPaper,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (room != null) {
                        val badgeColor = if (state.connected) Color(0xFF34D399) else Color(0xFFFBBF24)
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(badgeColor.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(badgeColor))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                if (state.connected) "Live" else "Reconnecting",
                                color = badgeColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                if (room != null) {
                    Text(
                        "${room.participantCount} listening · Code ${room.code}",
                        color = jamMist,
                        fontSize = 13.sp
                    )
                }
            }
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f))
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.Close, contentDescription = "Close Jam", tint = jamPaper, modifier = Modifier.size(18.dp))
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.07f))

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!state.error.isNullOrBlank()) {
                item(key = "error") {
                    Text(
                        state.error,
                        color = jamPinkSoft,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(jamAccent.copy(alpha = 0.14f))
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }

            if (room == null) {
                // Spotify-style Start a Jam hero card
                item(key = "start-hero") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(MuifyColors.TopColor, Color(0xFF210B1E), jamCard)
                                )
                            )
                            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(22.dp))
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        JamConnectIcon(
                            active = true,
                            tint = jamAccent,
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            "Listen together, in real time",
                            color = jamPaper,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Start a Jam and invite friends with a 6-character code or link. Everyone hears the same track in sync.",
                            color = jamMist,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                        Spacer(Modifier.height(2.dp))
                        Button(
                            onClick = onStart,
                            enabled = !state.busy,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = jamAccent, contentColor = Color.Black)
                        ) {
                            Text(
                                if (state.busy) "Starting Jam…" else "Start a Jam",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Join with code card
                item(key = "join-card") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(jamCard)
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Join a friend's Jam", color = jamPaper, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = codeInput,
                                onValueChange = { raw ->
                                    codeInput = raw.filter(Char::isLetterOrDigit).uppercase().take(6)
                                },
                                singleLine = true,
                                placeholder = { Text("ABC123", color = jamMist.copy(alpha = 0.5f)) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp),
                                textStyle = LocalTextStyle.current.copy(
                                    fontFamily = FontFamily.Monospace,
                                    letterSpacing = 2.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = jamPaper,
                                    unfocusedTextColor = jamPaper,
                                    focusedContainerColor = Color(0xFF0E0B13),
                                    unfocusedContainerColor = Color(0xFF0E0B13),
                                    focusedBorderColor = jamAccent,
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
                                    cursorColor = jamAccent
                                )
                            )
                            Button(
                                onClick = { onJoin(codeInput) },
                                enabled = !state.busy && codeInput.length == 6,
                                modifier = Modifier.height(54.dp),
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.White,
                                    contentColor = Color.Black,
                                    disabledContainerColor = Color.White.copy(alpha = 0.16f),
                                    disabledContentColor = jamMist
                                )
                            ) {
                                Text("Join", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            } else {
                // Active Spotify-style Jam controls & participants
                item(key = "active-jam-card") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(MuifyColors.TopColor.copy(alpha = 0.85f), jamCard)
                                )
                            )
                            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(22.dp))
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Participants avatar strip
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(room.participants, key = { it.id }) { member ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(
                                        Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .background(if (member.isHost) jamAccent else jamRaised)
                                            .border(
                                                width = if (member.isHost) 2.dp else 1.dp,
                                                color = if (member.isHost) Color.White else Color.White.copy(alpha = 0.18f),
                                                shape = CircleShape
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            member.displayName.trim().take(1).uppercase().ifEmpty { "M" },
                                            color = if (member.isHost) Color.Black else jamPaper,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        member.displayName,
                                        color = jamPaper,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 64.dp)
                                    )
                                }
                            }
                        }

                        // Invite & Leave/End action pills
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                                    .clickable {
                                        val link = shareLink(room.code)
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, "Join my Muify Jam (${room.code}): $link")
                                        }
                                        context.startActivity(Intent.createChooser(share, "Invite to Jam"))
                                    },
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.Share, contentDescription = null, tint = Color.Black, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Invite", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                            Row(
                                Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .clickable {
                                        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                                            ClipData.newPlainText("Muify Jam Code", room.code)
                                        )
                                        copiedNotice = true
                                    },
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = jamPaper, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (copiedNotice) "Copied!" else room.code, color = jamPaper, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Row(
                                Modifier
                                    .height(42.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                                    .clickable { if (room.isHost) onEnd() else onLeave() }
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    if (room.isHost) "End" else "Leave",
                                    color = jamPinkSoft,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        if (room.isHost) {
                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Let guests control playback", color = jamPaper, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                    Text(
                                        if (room.guestsCanControl) "Anyone can play, pause, skip, and seek."
                                        else "Only host controls playback. Guests can queue.",
                                        color = jamMist,
                                        fontSize = 12.sp
                                    )
                                }
                                Switch(
                                    checked = room.guestsCanControl,
                                    onCheckedChange = { onToggleGuestControl() },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.Black,
                                        checkedTrackColor = jamAccent
                                    )
                                )
                            }
                        }
                    }
                }

                // Add songs via normal Search
                item(key = "add-songs-cta") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(CircleShape)
                            .background(jamAccent)
                            .clickable(onClick = onSearchSongs),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, tint = Color.Black, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add songs from Search", color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Shared Jam Queue
                item(key = "queue-heading") {
                    Text(
                        "Up next in Jam (${room.queue.size})",
                        color = jamPaper,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (room.queue.isEmpty()) {
                    item(key = "queue-empty") {
                        Text(
                            "No songs queued yet. Tap 'Add songs from Search' to pick a track.",
                            color = jamMist,
                            fontSize = 13.sp
                        )
                    }
                } else {
                    itemsIndexed(room.queue, key = { idx, item -> "${item.track.id}:${item.track.videoId}:$idx" }) { idx, item ->
                        val active = idx == room.index
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) jamAccent.copy(alpha = 0.16f) else Color.Transparent)
                                .clickable(enabled = room.canControl) { onSelectTrack(idx) }
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = item.track.artworkUrl,
                                contentDescription = null,
                                imageLoader = loader,
                                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(jamRaised),
                                contentScale = ContentScale.Crop
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.track.title,
                                    color = if (active) jamAccent else jamPaper,
                                    fontSize = 15.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${item.track.artist}${item.addedBy.takeIf { it.isNotBlank() }?.let { " · Added by $it" } ?: ""}",
                                    color = jamMist,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (room.canControl) {
                                IconButton(onClick = { onRemoveTrack(idx) }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Remove", tint = jamMist, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
