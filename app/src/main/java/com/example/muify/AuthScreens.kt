package com.example.muify

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.time.Duration.Companion.seconds
import com.example.muify.ui.theme.MuifyColors
import kotlinx.coroutines.delay

private val paper = MuifyColors.Foreground
private val mist = MuifyColors.Muted
private val gold = MuifyColors.Accent
private val accent = MuifyColors.Accent
private val inkText = MuifyColors.OnAccent
private val card = MuifyColors.Surface
private val fieldFill = Color.Black.copy(alpha = 0.25f)
private val hairline = Color.White.copy(alpha = 0.10f)

@Composable
fun SignedOutScreens(
    screen: String,
    busy: Boolean,
    error: String?,
    onShowLogin: () -> Unit,
    onShowSignup: () -> Unit,
    onSignIn: (String, String, String) -> Unit,
    onSignUp: (String, String, String, String, String) -> Unit,
    modifier: Modifier = Modifier,
    serverLabel: String = "",
    onServerSettings: () -> Unit = {},
    authConfig: AuthConfig = AuthConfig()
) {
    Box(modifier) {
        if (screen == "welcome") {
            WelcomeScreen(onShowLogin, onShowSignup, authConfig.registrationEnabled, Modifier.fillMaxSize())
        } else {
            AuthCard(
                signup = screen == "signup",
                busy = busy,
                error = error,
                authConfig = authConfig,
                onSubmitLogin = onSignIn,
                onSubmitSignup = onSignUp,
                onShowLogin = onShowLogin,
                onShowSignup = onShowSignup,
                modifier = Modifier.fillMaxSize()
            )
        }
        // Server address shortcut: the only way to fix a wrong address before signing in.
        Row(
            Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 14.dp)
                .clip(RoundedCornerShape(20.dp)).clickable(enabled = !busy, onClick = onServerSettings)
                .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (serverLabel.isNotBlank()) {
                Text(serverLabel, color = mist, fontSize = 12.sp, maxLines = 1, modifier = Modifier.widthIn(max = 180.dp))
                Spacer(Modifier.width(8.dp))
            }
            Icon(Icons.Outlined.Settings, contentDescription = "Server settings", tint = paper, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun WelcomeScreen(onSignIn: () -> Unit, onCreate: () -> Unit, registrationEnabled: Boolean, modifier: Modifier = Modifier) {
    val pagerState = rememberPagerState(pageCount = { welcomePages.size })
    Box(modifier.fillMaxSize().background(MuifyColors.Background)) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.radialGradient(
                    listOf(MuifyColors.WelcomeRadialStart, MuifyColors.WelcomeRadialMid, Color.Transparent),
                    center = Offset(size.width * 0.2f, 0f),
                    radius = size.height * 0.62f
                )
            )
        }
        Column(
            Modifier.fillMaxSize().padding(horizontal = 28.dp).padding(top = 28.dp, bottom = 20.dp)
        ) {
            Text("Muify", color = paper, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
            Spacer(Modifier.weight(1f))
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth().height(150.dp)) { page ->
                val copy = welcomePages[page]
                Column(Modifier.fillMaxWidth()) {
                    Text(copy.lead, color = paper, fontSize = 32.sp, fontWeight = FontWeight.SemiBold, lineHeight = 38.sp)
                    Text(copy.highlight, color = paper, fontSize = 32.sp, fontWeight = FontWeight.SemiBold, lineHeight = 38.sp)
                    Spacer(Modifier.height(12.dp))
                    Text(copy.body, color = mist, fontSize = 15.sp, lineHeight = 21.sp)
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                repeat(welcomePages.size) { index ->
                    val selected = pagerState.currentPage == index
                    Box(
                        Modifier.size(if (selected) 8.dp else 7.dp).clip(CircleShape)
                            .background(if (selected) Color.White else Color.White.copy(alpha = 0.28f))
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            if (registrationEnabled) {
                Row(
                    Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(24.dp))
                        .background(accent)
                        .clickable(onClick = onCreate),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Get Started", color = Color.Black, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                }
                Spacer(Modifier.height(12.dp))
            }
            Box(
                Modifier.fillMaxWidth().height(52.dp)
                    .then(
                        if (registrationEnabled) Modifier.muifyGlass(RoundedCornerShape(26.dp))
                        else Modifier.clip(RoundedCornerShape(24.dp)).background(accent)
                    )
                    .clickable(onClick = onSignIn),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "Log In",
                    color = if (registrationEnabled) paper else Color.Black,
                    fontWeight = if (registrationEnabled) FontWeight.Medium else FontWeight.SemiBold,
                    fontSize = 16.sp
                )
            }
        }
    }
}

private data class WelcomeCopy(val lead: String, val highlight: String, val body: String)

private val welcomePages = listOf(
    WelcomeCopy(
        "Your music,",
        "anywhere.",
        "A private, self-hosted music experience. Stream, organize, and enjoy your collection across all your devices."
    ),
    WelcomeCopy(
        "One library,",
        "every device.",
        "Desktop and Android play the same songs from this server."
    ),
    WelcomeCopy(
        "Search once,",
        "keep it here.",
        "Find a song and Muify stores it for the next time you press play."
    )
)

@Composable
private fun WelcomeWave(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val ribbon = Path().apply {
            moveTo(-w * 0.08f, h * 0.18f)
            cubicTo(w * 0.22f, h * 0.02f, w * 0.48f, h * 0.30f, w * 0.82f, h * 0.16f)
            cubicTo(w * 1.08f, h * 0.06f, w * 1.02f, h * 0.36f, w * 0.68f, h * 0.40f)
            cubicTo(w * 0.36f, h * 0.44f, w * 0.18f, h * 0.30f, -w * 0.06f, h * 0.44f)
            close()
        }
        drawPath(
            ribbon,
            brush = Brush.linearGradient(
                colors = listOf(MuifyColors.Accent, MuifyColors.Accent.copy(alpha = 0.85f), MuifyColors.Accent.copy(alpha = 0.20f)),
                start = Offset(0f, h * 0.08f),
                end = Offset(w, h * 0.42f)
            )
        )
        val glow = Path().apply {
            moveTo(-w * 0.1f, h * 0.28f)
            cubicTo(w * 0.20f, h * 0.20f, w * 0.55f, h * 0.50f, w * 0.98f, h * 0.32f)
            cubicTo(w * 0.64f, h * 0.56f, w * 0.24f, h * 0.40f, -w * 0.04f, h * 0.54f)
            close()
        }
        drawPath(
            glow,
            brush = Brush.linearGradient(
                colors = listOf(MuifyColors.Accent.copy(alpha = 0.40f), MuifyColors.Accent.copy(alpha = 0f)),
                start = Offset(0f, h * 0.26f),
                end = Offset(w * 0.8f, h * 0.52f)
            )
        )
    }
}

@Composable
private fun AuthCard(
    signup: Boolean,
    busy: Boolean,
    error: String?,
    authConfig: AuthConfig,
    onSubmitLogin: (String, String, String) -> Unit,
    onSubmitSignup: (String, String, String, String, String) -> Unit,
    onShowLogin: () -> Unit,
    onShowSignup: () -> Unit,
    modifier: Modifier = Modifier
) {
    var name by remember(signup) { mutableStateOf("") }
    var email by remember(signup) { mutableStateOf("") }
    var username by remember(signup) { mutableStateOf("") }
    var invitation by remember(signup) { mutableStateOf("") }
    var otp by remember(signup) { mutableStateOf("") }
    var password by remember(signup) { mutableStateOf("") }
    val inviteOk = !signup || !authConfig.invitationRequired || invitation.isNotBlank()
    val ready = username.isNotBlank() && password.isNotEmpty() && (!signup || name.isNotBlank()) && inviteOk
    AuthCenter(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(32.dp))
                .background(card)
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Muify", color = paper, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(16.dp))
            if (signup && !authConfig.registrationEnabled) {
                Text("Sign-up disabled", color = paper, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(
                    "New account registration is currently disabled by the administrator.",
                    color = mist, fontSize = 14.sp, textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(22.dp))
                Button(
                    onClick = onShowLogin,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = inkText)
                ) { Text("Sign in", fontWeight = FontWeight.SemiBold) }
                return@Column
            }
            Text(
                if (signup) "Create account" else "Welcome back",
                color = paper,
                fontSize = 30.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (signup) {
                    if (authConfig.firstUser) "The first account created on this server becomes the administrator."
                    else "A private shelf on this Muify server."
                } else "Sign in to your music on this server.",
                color = mist,
                fontSize = 14.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(22.dp))
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (signup) AuthField("Name", name, { if (it.length <= 40) name = it }, enabled = !busy)
                if (signup) AuthField(
                    "Email (optional)", email, { if (it.length <= 254) email = it },
                    enabled = !busy, keyboard = KeyboardType.Email
                )
                AuthField("Username", username, { username = it }, enabled = !busy)
                if (!signup) AuthField(
                    "Authenticator code (if enabled)", otp, { if (it.length <= 6) otp = it },
                    enabled = !busy, keyboard = KeyboardType.Number
                )
                if (signup && authConfig.invitationRequired) {
                    AuthField("Invitation code", invitation, { invitation = it }, enabled = !busy)
                }
                AuthField("Password", password, { password = it }, password = true, enabled = !busy)
            }
            if (!error.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(error, color = gold, fontSize = 14.sp, modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = {
                    if (signup) onSubmitSignup(name, email, username, if (authConfig.invitationRequired) invitation else "", password)
                    else onSubmitLogin(username, password, otp)
                },
                enabled = !busy && ready,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = accent,
                    contentColor = inkText,
                    disabledContainerColor = accent.copy(alpha = 0.4f),
                    disabledContentColor = inkText.copy(alpha = 0.7f)
                )
            ) {
                Text(
                    if (busy) "Please wait…" else if (signup) "Create account" else "Sign in",
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (signup || authConfig.registrationEnabled) {
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (signup) "Already have an account? " else "New here? ",
                        color = mist,
                        fontSize = 14.sp
                    )
                    Text(
                        if (signup) "Sign in" else "Create account",
                        color = gold,
                        fontSize = 14.sp,
                        modifier = Modifier.clickable(enabled = !busy) {
                            if (signup) onShowLogin() else onShowSignup()
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubscriptionGate(
    user: MuifyUser,
    busy: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onWatch: () -> Unit,
    onRequest: () -> Unit,
    onAccount: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier
) {
    val membership = user.subscription
    val status = membership?.status ?: "inactive"
    LaunchedEffect(user.id) {
        onWatch()
        while (true) {
            delay(15.seconds)
            onWatch()
        }
    }
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Muify", color = paper, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(24.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(32.dp))
                .background(Brush.linearGradient(listOf(MuifyColors.TopWashTop, MuifyColors.TopWashLow)))
                .border(1.dp, gold.copy(alpha = 0.15f), RoundedCornerShape(32.dp))
                .padding(24.dp)
        ) {
            Box(
                Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(gold.copy(alpha = 0.10f))
                    .border(1.dp, gold.copy(alpha = 0.25f), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.WorkspacePremium, contentDescription = null, tint = gold, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.height(20.dp))
            Text(
                "YOUR PRIVATE MUSIC MEMBERSHIP",
                color = gold,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 1.6.sp
            )
            Spacer(Modifier.height(10.dp))
            Text("Unlock Muify Premium", color = paper, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, lineHeight = 36.sp)
            Spacer(Modifier.height(14.dp))
            Text(membershipCopy(status), color = mist, fontSize = 15.sp, lineHeight = 22.sp)
            Spacer(Modifier.height(18.dp))
            FeatureLine(Icons.Outlined.MusicNote, "Stream your music")
            Spacer(Modifier.height(12.dp))
            FeatureLine(Icons.Outlined.Explore, "Discover songs and artists")
            Spacer(Modifier.height(12.dp))
            FeatureLine(Icons.AutoMirrored.Outlined.QueueMusic, "Create personal playlists")
            Spacer(Modifier.height(12.dp))
            FeatureLine(Icons.Outlined.Smartphone, "Listen across your devices")
            Spacer(Modifier.height(22.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.15f))
                    .border(1.dp, hairline, RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Membership status", color = mist, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text(
                        membershipLabel(status),
                        color = gold,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50.dp))
                            .background(gold.copy(alpha = 0.10f))
                            .border(1.dp, gold.copy(alpha = 0.20f), RoundedCornerShape(50.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                membership?.requestedAt?.let {
                    Spacer(Modifier.height(10.dp))
                    Text("Request submitted ${formatWhen(it)}", color = mist, fontSize = 12.sp)
                }
                val rejection = membership?.rejectionReason.orEmpty()
                if (rejection.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(rejection, color = gold, fontSize = 14.sp)
                }
                membership?.retryAt?.let {
                    Spacer(Modifier.height(10.dp))
                    Text("You can request again after ${formatWhen(it)}.", color = mist, fontSize = 12.sp)
                }
            }
            if (!error.isNullOrBlank()) {
                Spacer(Modifier.height(14.dp))
                Text(error, color = gold, fontSize = 14.sp)
            }
            Spacer(Modifier.height(18.dp))
            if (status == "pending") {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.05f)).padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Awaiting administrator approval", color = gold, fontSize = 14.sp, textAlign = TextAlign.Center)
                }
            } else {
                val canRequest = membership?.canRequest ?: true
                Button(
                    onClick = onRequest,
                    enabled = !busy && canRequest,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = inkText,
                        disabledContainerColor = accent.copy(alpha = 0.4f),
                        disabledContentColor = inkText.copy(alpha = 0.7f)
                    )
                ) {
                    Icon(Icons.Outlined.WorkspacePremium, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Request Subscription", fontWeight = FontWeight.SemiBold)
                }
                if (!canRequest && membership.requestMessage.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        membership.requestMessage,
                        color = mist,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TextButton(onClick = onRefresh, enabled = !busy, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, tint = gold, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (busy) "Checking…" else "Refresh Status", color = gold, fontSize = 13.sp)
                }
                Text(
                    "Account settings",
                    color = mist,
                    fontSize = 13.sp,
                    modifier = Modifier.clickable(onClick = onAccount)
                )
                TextButton(onClick = onLogout, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, tint = mist, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Logout", color = mist, fontSize = 13.sp)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "Memberships are managed by your administrator. No payment details required.",
            color = mist,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun AuthCenter(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(modifier.imePadding()) {
        val viewport = this.maxHeight
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = viewport)
                .padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            content = content
        )
    }
}

@Composable
private fun AuthField(
    label: String,
    value: String,
    onValue: (String) -> Unit,
    password: Boolean = false,
    enabled: Boolean = true,
    keyboard: KeyboardType = KeyboardType.Text
) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, color = mist, fontSize = 14.sp)
        Spacer(Modifier.height(6.dp))
        BasicTextField(
            value = value,
            onValueChange = onValue,
            enabled = enabled,
            singleLine = true,
            textStyle = TextStyle(color = paper, fontSize = 16.sp),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            cursorBrush = SolidColor(accent),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(fieldFill)
                .border(1.dp, hairline, RoundedCornerShape(16.dp))
                .padding(horizontal = 16.dp),
            decorationBox = { inner ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) { inner() }
            }
        )
    }
}

@Composable
private fun FeatureLine(icon: ImageVector, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = gold, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, color = paper, fontSize = 14.sp)
    }
}

private fun membershipCopy(status: String): String = when (status) {
    "pending" -> "Your request is with the administrator. This page checks for approval automatically."
    "rejected" -> "Your subscription request was not approved. You can request again when the administrator allows it."
    "revoked" -> "Your Premium access has been removed. Your account, playlists, favourites, and history are preserved."
    "expired" -> "Your membership has ended. Request a renewal or contact the administrator."
    "active" -> "Checking your membership…"
    else -> "Your account is ready. Request membership to unlock the music, or ask an administrator to grant access directly."
}
