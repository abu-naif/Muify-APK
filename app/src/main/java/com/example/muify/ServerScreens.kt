package com.example.muify

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.muify.ui.theme.MuifyColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.HttpUrl

private val paper = MuifyColors.Foreground
private val mist = MuifyColors.Muted
private val accent = MuifyColors.Accent
private val card = MuifyColors.Surface
private val hairline = Color.White.copy(alpha = 0.10f)

/** Features that only work with a Muify server. Shown on the choice screen and in Settings. */
private val serverOnlyFeatures = "Library, playlists, favourites, listening history, recommendations and saving songs on this device"

/** First launch: decide whether this copy of Muify talks to a server. */
@Composable
fun ServerModeChoiceScreen(
    onUseServer: () -> Unit,
    onStandalone: () -> Unit,
    modifier: Modifier = Modifier
) {
    SetupColumn(modifier) {
        Text("Muify", color = paper, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(28.dp))
        Text("How do you want to listen?", color = paper, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, lineHeight = 36.sp)
        Spacer(Modifier.height(10.dp))
        Text("You can change this later in Settings.", color = mist, fontSize = 15.sp)
        Spacer(Modifier.height(28.dp))
        ChoiceCard(
            icon = Icons.Outlined.Dns,
            title = "Use my Muify server",
            body = "Sign in to your server for your library, playlists, favourites, history and recommendations.",
            onClick = onUseServer
        )
        Spacer(Modifier.height(12.dp))
        ChoiceCard(
            icon = Icons.Outlined.CloudOff,
            title = "Continue without a server",
            body = "Search YouTube Music and play songs directly on this phone. $serverOnlyFeatures stay off.",
            onClick = onStandalone
        )
    }
}

/**
 * Asks for the server address and checks it answers like a Muify server before saving it.
 * Used on first launch, from the login screen's settings button, and from Settings.
 */
@Composable
fun ServerAddressScreen(
    initialUrl: String,
    onConnected: (HttpUrl) -> Unit,
    onStandalone: () -> Unit,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    standaloneLabel: String = "Continue without a server"
) {
    var address by rememberSaveable { mutableStateOf(initialUrl) }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    fun connect() {
        if (checking) return
        val url = ServerConfig.normalize(address)
        if (url == null) {
            error = "Enter a server address, for example music.example.com."
            return
        }
        focus.clearFocus()
        checking = true
        error = null
        scope.launch {
            try {
                ServerConfig.probe(url)
                onConnected(url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Could not connect to this server."
            } finally {
                checking = false
            }
        }
    }
    SetupColumn(modifier) {
        if (onBack != null) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable(enabled = !checking, onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = paper)
            }
            Spacer(Modifier.height(16.dp))
        } else {
            Text("Muify", color = paper, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(28.dp))
        }
        Text("Server address", color = paper, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        Text(
            "Enter the address of your Muify server. You will sign in on the next screen.",
            color = mist, fontSize = 15.sp, lineHeight = 21.sp
        )
        Spacer(Modifier.height(24.dp))
        BasicTextField(
            value = address,
            onValueChange = { address = it.take(512); error = null },
            enabled = !checking,
            singleLine = true,
            textStyle = TextStyle(color = paper, fontSize = 16.sp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onGo = { connect() }),
            cursorBrush = SolidColor(accent),
            modifier = Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(16.dp))
                .background(Color.Black.copy(alpha = 0.25f))
                .border(1.dp, hairline, RoundedCornerShape(16.dp))
                .padding(horizontal = 16.dp),
            decorationBox = { inner ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                    if (address.isEmpty()) Text("https://music.example.com", color = mist.copy(alpha = 0.6f), fontSize = 16.sp)
                    inner()
                }
            }
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "https:// is added if you leave it out. http:// works for servers on your own network, but it is not encrypted.",
            color = mist, fontSize = 12.sp, lineHeight = 17.sp
        )
        error?.let {
            Spacer(Modifier.height(12.dp))
            Text(it, color = accent, fontSize = 14.sp)
        }
        Spacer(Modifier.height(22.dp))
        PrimaryButton(if (checking) "Checking server…" else "Connect", enabled = !checking && address.isNotBlank(), onClick = ::connect)
        Spacer(Modifier.height(12.dp))
        SecondaryButton(standaloneLabel, enabled = !checking, onClick = onStandalone)
    }
}

/** Server card at the top of Settings: shows where the app points and lets the user change it. */
@Composable
fun ServerSettingsSection(
    settings: ServerSettings,
    onChangeServer: () -> Unit,
    onStandalone: () -> Unit
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Server", color = paper, fontWeight = FontWeight.Medium)
        if (settings.connected) {
            Text(settings.url, color = mist, fontSize = 14.sp)
            Spacer(Modifier.height(4.dp))
            SecondaryButton("Change server address", onClick = onChangeServer, height = 44.dp)
            SecondaryButton("Use without a server", onClick = onStandalone, height = 44.dp)
            Text("Changing the address signs you out of this server.", color = mist, fontSize = 12.sp)
        } else {
            Text("Not connected. Search and playback work directly on this phone.", color = mist, fontSize = 14.sp)
            Text("Needs a server: $serverOnlyFeatures.", color = mist, fontSize = 13.sp, lineHeight = 18.sp)
            Spacer(Modifier.height(4.dp))
            PrimaryButton("Connect to a server", onClick = onChangeServer, height = 44.dp)
        }
    }
}

/** Settings when running without a server: there is no account, so only the server card applies. */
@Composable
fun StandaloneSettingsPage(
    settings: ServerSettings,
    onChangeServer: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(16.dp)
            .padding(bottom = LocalShellClearance.current),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Settings", color = paper, fontSize = 32.sp, fontWeight = FontWeight.SemiBold)
        ServerSettingsSection(settings, onChangeServer = onChangeServer, onStandalone = {})
    }
}

/** Placeholder for a tab whose data lives on the server, shown when running without one. */
@Composable
fun ServerRequiredScreen(
    title: String,
    body: String,
    onConnect: () -> Unit,
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit = {}
) {
    Column(modifier.padding(horizontal = 16.dp).padding(bottom = LocalShellClearance.current)) {
        header()
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    Modifier.size(72.dp).clip(RoundedCornerShape(22.dp)).background(card)
                        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(22.dp)),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Outlined.CloudOff, contentDescription = null, tint = accent, modifier = Modifier.size(34.dp)) }
                Text(title, color = paper, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(body, color = mist, fontSize = 14.sp, lineHeight = 20.sp)
                Spacer(Modifier.height(4.dp))
                PrimaryButton("Connect to a server", onClick = onConnect, height = 46.dp)
            }
        }
    }
}

/** Home panel shown without a server, in place of the server-driven shelves. */
@Composable
internal fun StandaloneHomePanel(onSearch: () -> Unit, onConnect: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(card).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.CloudOff, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("No server connected", color = paper, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(
            "Search for any song and it plays directly on this phone. Connect a Muify server for your library, favourites, history and recommendations.",
            color = mist, fontSize = 14.sp, lineHeight = 20.sp
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.weight(1f).height(44.dp).clip(CircleShape).background(accent).clickable(onClick = onSearch),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = MuifyColors.OnAccent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Search music", color = MuifyColors.OnAccent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            }
            Box(Modifier.weight(1f)) { SecondaryButton("Connect server", onClick = onConnect, height = 44.dp) }
        }
    }
}

@Composable
private fun SetupColumn(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxSize().background(MuifyColors.Background).imePadding()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp).padding(top = 28.dp, bottom = 24.dp),
            content = content
        )
    }
}

@Composable
private fun ChoiceCard(icon: ImageVector, title: String, body: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(card)
            .border(1.dp, hairline, RoundedCornerShape(22.dp)).clickable(onClick = onClick).padding(18.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) { Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp)) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = paper, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(body, color = mist, fontSize = 14.sp, lineHeight = 20.sp)
        }
    }
}

@Composable
private fun PrimaryButton(label: String, enabled: Boolean = true, height: androidx.compose.ui.unit.Dp = 52.dp, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(height).clip(CircleShape)
            .background(if (enabled) accent else accent.copy(alpha = 0.4f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(label, color = MuifyColors.OnAccent, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
}

@Composable
private fun SecondaryButton(label: String, enabled: Boolean = true, height: androidx.compose.ui.unit.Dp = 52.dp, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(height).muifyGlass(CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(label, color = if (enabled) paper else mist, fontWeight = FontWeight.Medium, fontSize = 15.sp) }
}
