package com.example.muify

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import java.text.DateFormat
import java.util.Date

import com.example.muify.ui.theme.MuifyColors
private val ink = MuifyColors.Background
private val card = MuifyColors.Surface
private val paper = MuifyColors.Foreground
private val mist = MuifyColors.Muted
private val gold = MuifyColors.Accent
private val accent = MuifyColors.Accent
private val menu = MuifyColors.OverflowMenu

@Composable
fun ProfileSidebarDrawer(
    account: AccountSnapshot?,
    onProfile: () -> Unit,
    onHistory: () -> Unit,
    onAccount: () -> Unit,
    onSettings: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
    onJam: (() -> Unit)? = null,
    jamLabel: String = "Jam session"
) {
    val user = account?.user
    val initial = user?.displayName?.trim()?.take(1)?.uppercase().orEmpty().ifEmpty { "M" }
    Column(
        modifier
            .fillMaxHeight()
            .fillMaxWidth(0.82f)
            .widthIn(max = 320.dp)
            .background(MuifyColors.BottomNav)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 18.dp)
    ) {
        // Spotify-style profile header card (Image 4)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(card)
                .clickable(onClick = onProfile)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(accent),
                contentAlignment = Alignment.Center
            ) {
                Text(initial, color = Color.Black, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    user?.displayName.orEmpty().ifBlank { "Muify" },
                    color = paper,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text("View profile", color = mist, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        Spacer(Modifier.height(12.dp))
        DrawerRow(Icons.Outlined.History, "Recents", onHistory)
        if (onJam != null) DrawerRow(Icons.Outlined.Group, jamLabel, onJam)
        DrawerRow(Icons.Outlined.Person, "Account", onAccount)
        DrawerRow(Icons.Outlined.Settings, "Settings and privacy", onSettings)
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        Spacer(Modifier.height(8.dp))
        DrawerRow(Icons.AutoMirrored.Outlined.Logout, "Log out", onLogout, gold)
    }
}

@Composable
private fun DrawerRow(icon: ImageVector, label: String, onClick: () -> Unit, color: Color = paper) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, color = color, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ProfileMenu(
    account: AccountSnapshot?,
    onProfile: () -> Unit,
    onAccount: () -> Unit,
    onSettings: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
    onJam: (() -> Unit)? = null,
    jamLabel: String = "Jam session"
) {
    ProfileSidebarDrawer(account, onProfile, onProfile, onAccount, onSettings, onLogout, modifier, onJam, jamLabel)
}

@Composable
private fun MenuRow(label: String, onClick: () -> Unit, color: Color = paper) {
    Text(
        label,
        color = color,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 11.dp)
    )
}

@Composable
fun ProfilePage(
    account: AccountSnapshot?,
    confirmLogout: Boolean,
    onSettings: () -> Unit,
    onHistory: () -> Unit,
    onAskLogout: () -> Unit,
    onStay: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier
) {
    val user = account?.user
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            Modifier.size(72.dp).background(accent, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(user?.displayName?.trim()?.take(1)?.uppercase().orEmpty().ifEmpty { "M" }, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(user?.displayName.orEmpty(), color = paper, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("@${user?.username.orEmpty()}", color = mist, fontSize = 14.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("${account?.songs ?: 0} Songs", Modifier.weight(1f), MuifyColors.ProfileStatTile)
            StatTile("${account?.likes ?: 0} Likes", Modifier.weight(1f), MuifyColors.ProfileStatTile)
            StatTile("${account?.plays ?: 0} Plays", Modifier.weight(1f), MuifyColors.ProfileStatTile)
        }
        ActionRow("Settings", onSettings)
        ActionRow("Listening history", onHistory)
        if (!confirmLogout) {
            ActionRow("Log out", onAskLogout)
        } else {
            Text("Log out of Muify on this device?", color = paper, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.height(40.dp).muifyGlass(RoundedCornerShape(20.dp)).clickable(onClick = onStay).padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center
                ) { Text("Stay", color = paper) }
                Box(
                    Modifier.height(40.dp).muifyGlass(RoundedCornerShape(20.dp)).clickable(onClick = onLogout).padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center
                ) { Text("Log out", color = paper) }
            }
        }
    }
}

@Composable
fun AccountPage(
    account: AccountSnapshot?,
    saving: Boolean,
    message: String?,
    error: String?,
    onBack: () -> Unit,
    onSave: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val user = account?.user
    var name by remember(user?.id, user?.displayName) { mutableStateOf(user?.displayName.orEmpty()) }
    var email by remember(user?.id, user?.email) { mutableStateOf(user?.email.orEmpty()) }
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        TextButton(onClick = onBack, contentPadding = PaddingValues(0.dp)) {
            Text("←  Back", color = gold)
        }
        Text("Your account", color = paper, fontSize = 32.sp, fontWeight = FontWeight.SemiBold)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(card).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Display name", color = mist, fontSize = 14.sp)
            AccountField(name) { if (it.length <= 40) name = it }
            Text("Email (optional)", color = mist, fontSize = 14.sp)
            AccountField(email) { if (it.length <= 254) email = it }
            Text("Your email helps the administrator identify your account.", color = mist, fontSize = 13.sp)
            message?.let { Text(it, color = gold, fontSize = 14.sp) }
            error?.let { Text(it, color = gold, fontSize = 14.sp) }
            Button(
                onClick = { onSave(name, email) },
                enabled = !saving && name.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White)
            ) { Text(if (saving) "Saving…" else "Save account", fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
fun SettingsPage(
    account: AccountSnapshot?,
    settings: AppSettingsInfo?,
    saving: Boolean,
    message: String?,
    error: String?,
    onAccount: () -> Unit,
    onProfile: () -> Unit,
    onSave: (String, Boolean) -> Unit,
    onCheckUpdate: () -> Unit,
    modifier: Modifier = Modifier,
    serverSection: @Composable () -> Unit = {}
) {
    val user = settings?.user ?: account?.user
    val savedName = user?.displayName.orEmpty()
    val savedAuto = settings?.autoDownload ?: account?.autoDownload ?: true
    var name by remember(user?.id, savedName) { mutableStateOf(savedName) }
    var auto by remember(savedAuto) { mutableStateOf(savedAuto) }
    val dirty = name != savedName || auto != savedAuto
    Column(modifier) {
    Column(
        Modifier
            .weight(1f)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Settings", color = paper, fontSize = 32.sp, fontWeight = FontWeight.SemiBold)
        serverSection()
        Text(
            "Account details  →",
            color = gold,
            fontSize = 14.sp,
            modifier = Modifier.clickable(onClick = onAccount)
        )
        Text("Display name", color = mist, fontSize = 14.sp)
        AccountField(name) { if (it.length <= 40) name = it }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(card).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Download when you press play", color = paper, fontWeight = FontWeight.Medium)
                Text("Songs already stored play immediately.", color = mist, fontSize = 13.sp)
            }
            Checkbox(
                checked = auto,
                onCheckedChange = { auto = it },
                colors = CheckboxDefaults.colors(checkedColor = accent, checkmarkColor = Color.White, uncheckedColor = mist)
            )
        }
        settings?.let { info ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(card).padding(16.dp)) {
                Text("${formatBytes(info.musicBytes)} of music stored", color = mist, fontSize = 14.sp)
                Text("${info.storedTracks} / ${info.maxTracks} songs", color = mist, fontSize = 14.sp)
                Text("${formatBytes(info.diskFree)} free of ${formatBytes(info.diskTotal)}", color = mist, fontSize = 14.sp)
            }
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(card).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Check for update", color = paper, fontWeight = FontWeight.Medium)
            Text("Version ${settings?.build ?: "…"}", color = mist, fontSize = 14.sp)
            Text("Compares this copy with the version on your server.", color = mist, fontSize = 14.sp)
            message?.let { Text(it, color = gold, fontSize = 14.sp) }
            error?.let { Text(it, color = gold, fontSize = 14.sp) }
            Button(
                onClick = onCheckUpdate,
                enabled = !saving,
                modifier = Modifier.fillMaxWidth().height(40.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White.copy(alpha = 0.08f),
                    contentColor = paper,
                    disabledContainerColor = Color.White.copy(alpha = 0.04f),
                    disabledContentColor = mist
                )
            ) { Text(if (saving) "Checking…" else "Check for update", fontSize = 14.sp) }
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 12.dp + LocalShellClearance.current),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Button(
            onClick = { onSave(name, auto) },
            enabled = !saving && dirty && name.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = accent,
                contentColor = Color.Black,
                disabledContainerColor = MuifyColors.Placeholder,
                disabledContentColor = mist
            )
        ) { Text(if (saving) "Saving…" else "Save", fontWeight = FontWeight.SemiBold) }
        Text(
            "Profile",
            color = gold,
            modifier = Modifier.clickable(onClick = onProfile).padding(8.dp)
        )
    }
    }
}

@Composable
fun HistoryPage(
    history: List<HistoryEntry>,
    loading: Boolean,
    error: String?,
    onBack: () -> Unit,
    onPlay: (HomeTrack) -> Unit,
    modifier: Modifier = Modifier,
    loader: ImageLoader? = null
) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack, contentPadding = PaddingValues(0.dp)) { Text("←  Back", color = gold) }
        Text("Listening history", color = paper, fontSize = 32.sp, fontWeight = FontWeight.SemiBold)
        error?.let { Text(it, color = gold) }
        if (loading && history.isEmpty()) {
            Text("Loading your plays…", color = mist)
        }
        if (!loading && history.isEmpty() && error == null) {
            Text("Plays you start from now on are listed here.", color = mist)
        }
        history.forEach { event ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(card).clickable { onPlay(event.track) }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = event.track.artworkUrl,
                    contentDescription = event.track.title,
                    imageLoader = loader ?: coil.Coil.imageLoader(androidx.compose.ui.platform.LocalContext.current),
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(MuifyColors.Placeholder),
                    contentScale = ContentScale.Crop
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(event.track.title, color = paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(event.track.artist, color = mist, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(formatListen(event.listenedSeconds), color = mist, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun MembershipCard(user: MuifyUser?) {
    val membership = user?.subscription
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(card).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Your membership", color = paper, fontWeight = FontWeight.Medium)
            if (user?.isPremium() == true) PremiumBadge()
        }
        MembershipLine("Status", membershipLabel(membership?.status))
        MembershipLine("Started", formatWhen(membership?.startsAt))
        MembershipLine(
            "Expires",
            if (membership?.startsAt != null && membership.expiresAt == null) "Lifetime membership" else formatWhen(membership?.expiresAt)
        )
        if (user != null && user.role != "user") {
            Text("Your administrator access is independent of membership.", color = mist, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
private fun MembershipLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = mist, fontSize = 14.sp)
        Text(value, color = mist, fontSize = 14.sp)
    }
}

@Composable
private fun PremiumBadge() {
    Text(
        "♕  PREMIUM",
        color = gold,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
        modifier = Modifier.border(1.dp, gold.copy(alpha = 0.35f), CircleShape)
            .background(gold.copy(alpha = 0.12f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

@Composable
private fun StatTile(label: String, modifier: Modifier, tint: Color) {
    Box(
        modifier.height(72.dp).clip(RoundedCornerShape(16.dp)).background(tint),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = paper, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ActionRow(label: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = paper, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text("›", color = mist, fontSize = 20.sp)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
    }
}

@Composable
private fun AccountField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = paper,
            unfocusedTextColor = paper,
            focusedContainerColor = ink,
            unfocusedContainerColor = ink,
            focusedBorderColor = Color.White.copy(alpha = 0.12f),
            unfocusedBorderColor = Color.White.copy(alpha = 0.08f),
            cursorColor = accent
        )
    )
}

internal fun membershipLabel(status: String?): String = when (status) {
    "pending" -> "Pending approval"
    "active" -> "Active"
    "rejected" -> "Request rejected"
    "revoked" -> "Access revoked"
    "expired" -> "Expired"
    else -> "Inactive"
}

internal fun formatWhen(seconds: Double?): String {
    if (seconds == null) return "—"
    return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date((seconds * 1000).toLong()))
}

private fun formatListen(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    val minutes = total / 60
    val remain = total % 60
    return "$minutes:${remain.toString().padStart(2, '0')}"
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var size = bytes.toDouble()
    var unit = 0
    while (size >= 1024 && unit < units.lastIndex) {
        size /= 1024
        unit++
    }
    val digits = if (unit == 0 || size >= 100) 0 else if (size >= 10) 1 else 2
    return "%.${digits}f %s".format(size, units[unit])
}
