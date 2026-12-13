package com.example.muify

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import java.io.ByteArrayOutputStream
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

import com.example.muify.ui.theme.CanvasTheme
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
    loader: ImageLoader? = null,
    onTheme: (() -> Unit)? = null
) {
    val user = account?.user
    val initial = user?.displayName?.trim()?.take(1)?.uppercase().orEmpty().ifEmpty { "R" }
    val avatarUrl = user?.avatarUrl.orEmpty()
    val context = LocalContext.current
    Column(
        modifier
            .fillMaxHeight()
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
                if (avatarUrl.isNotBlank()) {
                    AsyncImage(
                        model = avatarUrl,
                        contentDescription = "Profile picture",
                        imageLoader = loader ?: coil.Coil.imageLoader(context),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Text(initial, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    user?.displayName.orEmpty().ifBlank { "Reso" },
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
        DrawerRow(Icons.Outlined.Person, "Account", onAccount)
        DrawerRow(Icons.Outlined.Settings, "Settings and privacy", onSettings)
        if (onTheme != null) DrawerRow(Icons.Outlined.Palette, "Theme", onTheme)
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        Spacer(Modifier.height(8.dp))
        DrawerRow(Icons.AutoMirrored.Outlined.Logout, "Log out", onLogout, gold)
    }
}

@Composable
internal fun ThemeDialog(
    selected: CanvasTheme,
    moving: Boolean,
    onMovingChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onSelect: (CanvasTheme) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = card,
        title = { Text("Theme", color = paper) },
        text = {
            Column {
                Column(Modifier.selectableGroup()) {
                    CanvasTheme.entries.forEach { theme ->
                        val isSelected = theme == selected
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .selectable(
                                    selected = isSelected,
                                    role = Role.RadioButton,
                                    onClick = { onSelect(theme) }
                                )
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(selectedColor = accent, unselectedColor = mist)
                            )
                            Spacer(Modifier.width(14.dp))
                            Text(theme.label, color = paper, fontSize = 16.sp)
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = paper.copy(alpha = 0.12f))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .toggleable(value = moving, role = Role.Switch, onValueChange = onMovingChange)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Moving", color = paper, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = moving,
                        onCheckedChange = null,
                        colors = SwitchDefaults.colors(checkedTrackColor = accent)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done", color = paper) }
        }
    )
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
    modifier: Modifier = Modifier
) {
    ProfileSidebarDrawer(account, onProfile, onProfile, onAccount, onSettings, onLogout, modifier)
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
    modifier: Modifier = Modifier,
    loader: ImageLoader? = null,
    saving: Boolean = false,
    message: String? = null,
    error: String? = null,
    onUploadAvatar: ((ByteArray) -> Unit)? = null
) {
    val user = account?.user
    val context = LocalContext.current
    val avatarUrl = user?.avatarUrl.orEmpty()
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null || onUploadAvatar == null) return@rememberLauncherForActivityResult
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching
            val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return@runCatching
            val maxDim = 512
            val scale = minOf(1f, maxDim.toFloat() / maxOf(bmp.width, bmp.height).coerceAtLeast(1))
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    bmp,
                    (bmp.width * scale).toInt().coerceAtLeast(1),
                    (bmp.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else bmp
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 86, out)
            onUploadAvatar(out.toByteArray())
        }
    }
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(
                Modifier
                    .size(84.dp)
                    .clickable(enabled = !saving && onUploadAvatar != null) { pickPhoto.launch("image/*") }
            ) {
                Box(
                    Modifier.fillMaxSize().clip(CircleShape).background(accent),
                    contentAlignment = Alignment.Center
                ) {
                    if (avatarUrl.isNotBlank()) {
                        AsyncImage(
                            model = avatarUrl,
                            contentDescription = "Profile picture",
                            imageLoader = loader ?: coil.Coil.imageLoader(context),
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Text(
                            user?.displayName?.trim()?.take(1)?.uppercase().orEmpty().ifEmpty { "R" },
                            color = Color.White,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                if (onUploadAvatar != null) {
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(MuifyColors.Surface)
                            .border(1.5.dp, Color.White.copy(alpha = 0.25f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Outlined.CameraAlt,
                            contentDescription = "Change profile picture",
                            tint = paper,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
            if (onUploadAvatar != null) {
                Box(
                    Modifier
                        .height(38.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.10f))
                        .clickable(enabled = !saving) { pickPhoto.launch("image/*") }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (saving) "Uploading…" else "Edit photo",
                        color = paper,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        message?.let { Text(it, color = gold, fontSize = 13.sp) }
        error?.let { Text(it, color = gold, fontSize = 13.sp) }
        Text(user?.displayName.orEmpty(), color = paper, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("@${user?.username.orEmpty()}", color = mist, fontSize = 14.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("${account?.songs ?: 0} Songs", Modifier.weight(1f), MuifyColors.ProfileStatTile)
            StatTile("${account?.likes ?: 0} Likes", Modifier.weight(1f), MuifyColors.ProfileStatTile)
            StatTile("${account?.plays ?: 0} Plays", Modifier.weight(1f), MuifyColors.ProfileStatTile)
        }
        ActionRow("Listening history", onHistory)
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
    onChangePassword: (String, String, () -> Unit) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val user = account?.user
    var name by remember(user?.id, user?.displayName) { mutableStateOf(user?.displayName.orEmpty()) }
    var email by remember(user?.id, user?.email) { mutableStateOf(user?.email.orEmpty()) }
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var pwError by remember { mutableStateOf<String?>(null) }
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .padding(bottom = LocalShellClearance.current),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Your account", color = paper, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(card).padding(18.dp),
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

        // Change password section
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(card).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Change password", color = paper, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text("Current password", color = mist, fontSize = 13.sp)
            PasswordField(currentPassword) { currentPassword = it; pwError = null }
            Text("New password", color = mist, fontSize = 13.sp)
            PasswordField(newPassword) { newPassword = it; pwError = null }
            Text("Confirm new password", color = mist, fontSize = 13.sp)
            PasswordField(confirmPassword) { confirmPassword = it; pwError = null }
            pwError?.let { Text(it, color = gold, fontSize = 13.sp) }
            Button(
                onClick = {
                    when {
                        newPassword.length < 8 -> pwError = "Use at least 8 characters for the new password."
                        newPassword != confirmPassword -> pwError = "New passwords do not match."
                        else -> {
                            pwError = null
                            onChangePassword(currentPassword, newPassword) {
                                currentPassword = ""
                                newPassword = ""
                                confirmPassword = ""
                            }
                        }
                    }
                },
                enabled = !saving && currentPassword.isNotEmpty() && newPassword.isNotEmpty() && confirmPassword.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White)
            ) { Text(if (saving) "Updating…" else "Update password", fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = paper,
            unfocusedTextColor = paper,
            focusedContainerColor = ink,
            unfocusedContainerColor = ink,
            focusedBorderColor = accent,
            unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
            cursorColor = accent
        )
    )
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
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .padding(bottom = LocalShellClearance.current),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Settings and privacy", color = paper, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        serverSection()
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
                modifier = Modifier.fillMaxWidth().height(42.dp),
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
        modifier.verticalScroll(rememberScrollState()).padding(16.dp).padding(bottom = LocalShellClearance.current),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Listening history", color = paper, fontSize = 28.sp, fontWeight = FontWeight.Bold)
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
