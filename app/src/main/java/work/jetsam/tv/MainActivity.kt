package work.jetsam.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.media3.common.MediaItem as PlayerMediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Button
import androidx.tv.material3.Card
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Ink = Color(0xFF09070D)
private val Panel = Color(0xFF17111F)
private val Purple = Color(0xFF8B5CF6)
private val Pink = Color(0xFFD946EF)
private val Muted = Color(0xFFB8AFC5)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { JetsamTvApp() } }
    }
}

@Composable
private fun JetsamTvApp() {
    val context = LocalContext.current
    val api = remember { JetsamApi(context) }
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var selected by remember { mutableStateOf<MediaItem?>(null) }
    var details by remember { mutableStateOf<ItemDetails?>(null) }
    var stream by remember { mutableStateOf<StreamSession?>(null) }
    var kidsMode by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var searchText by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var loginOpen by remember { mutableStateOf(false) }
    var loginUser by remember { mutableStateOf("") }
    var loginPassword by remember { mutableStateOf("") }
    var twoFactorCode by remember { mutableStateOf("") }
    var challenge by remember { mutableStateOf("") }
    var twoFactorOpen by remember { mutableStateOf(false) }
    var signedIn by remember { mutableStateOf(false) }
    var serverOpen by remember { mutableStateOf(false) }
    var serverUrl by remember { mutableStateOf(api.baseUrl) }
    var player by remember { mutableStateOf<ExoPlayer?>(null) }

    fun runRequest(block: suspend () -> Unit) {
        scope.launch {
            loading = true
            error = ""
            try { block() } catch (e: Exception) { error = e.message ?: "Something went wrong" }
            finally { loading = false }
        }
    }

    fun loadHome() = runRequest { items = api.home(); selected = null; details = null }
    fun loadKind(kind: String) = runRequest { items = api.browse(kind); selected = null; details = null }
    fun search() = runRequest { items = api.search(searchText); selected = null; details = null; searchOpen = false }

    LaunchedEffect(Unit) {
        try {
            signedIn = api.isSignedIn()
            kidsMode = api.kidsMode()
            items = api.home()
        } catch (e: Exception) {
            error = e.message ?: "Unable to load Jetsam"
        }
    }

    LaunchedEffect(stream) {
        val active = stream ?: return@LaunchedEffect
        while (stream?.id == active.id) {
            delay(8000)
            try { api.heartbeat(active) } catch (_: Exception) { }
        }
    }

    DisposableEffect(stream) {
        val active = stream
        if (active != null) {
            val headers = mutableMapOf<String, String>()
            val cookie = api.cookieHeader()
            if (cookie.isNotBlank()) headers["Cookie"] = cookie
            val httpFactory = DefaultHttpDataSource.Factory()
                .setDefaultRequestProperties(headers)
                .setAllowCrossProtocolRedirects(false)
            val dataSource = DefaultDataSource.Factory(context, httpFactory)
            val mediaSource = HlsMediaSource.Factory(dataSource)
                .createMediaSource(PlayerMediaItem.fromUri(active.playlistUrl))
            val createdPlayer = ExoPlayer.Builder(context).build()
            createdPlayer.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) stream = null
                }
                override fun onPlayerError(playbackError: androidx.media3.common.PlaybackException) {
                    scope.launch {
                        error = playbackError.message ?: "Playback failed"
                        stream = null
                    }
                }
            })
            createdPlayer.setMediaSource(mediaSource)
            createdPlayer.prepare()
            createdPlayer.playWhenReady = true
            player = createdPlayer
        }
        onDispose {
            player?.release()
            player = null
            if (active != null) scope.launch { try { api.stopStream(active) } catch (_: Exception) { } }
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        colors = androidx.tv.material3.SurfaceDefaults.colors(containerColor = Ink)
    ) {
        if (stream != null) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                val activePlayer = player
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { viewContext ->
                        PlayerView(viewContext).apply {
                            useController = true
                            this.player = activePlayer
                        }
                    },
                    update = { it.player = activePlayer }
                )
                Button(
                    onClick = { stream = null },
                    modifier = Modifier.align(Alignment.TopEnd).padding(28.dp)
                ) { Text("Back to Jetsam") }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(horizontal = 42.dp, vertical = 28.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Text("JETSAM", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
                    Text("TV", color = Pink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    if (kidsMode) Text("KIDS MODE", color = Color(0xFF86EFAC), fontWeight = FontWeight.Bold)
                    if (loading) Text("Loading...", color = Muted)
                }
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { loadHome() }) { Text("Home") }
                    Button(onClick = { loadKind("movie") }) { Text("Movies") }
                    Button(onClick = { loadKind("tv") }) { Text("TV") }
                    Button(onClick = { loadKind("anime") }) { Text("Anime") }
                    Button(onClick = { searchOpen = true }) { Text("Search") }
                    Button(onClick = {
                        runRequest { kidsMode = api.setKidsMode(!kidsMode); items = api.home() }
                    }) { Text(if (kidsMode) "Kids Mode: On" else "Kids Mode: Off") }
                    Button(onClick = {
                        if (signedIn) runRequest { api.logout(); signedIn = false }
                        else loginOpen = true
                    }) { Text(if (signedIn) "Sign Out" else "Sign In") }
                    Button(onClick = { serverUrl = api.baseUrl; serverOpen = true }) { Text("Settings") }
                }
                if (error.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(error, color = Color(0xFFFCA5A5))
                }
                if (selected != null && details != null) {
                    Spacer(Modifier.height(18.dp))
                    Text(details!!.item.title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text(details!!.item.overview, color = Muted, maxLines = 3)
                    Spacer(Modifier.height(8.dp))
                    Text("Choose a source", color = Purple, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        details!!.sources.forEach { source ->
                            Button(onClick = {
                                runRequest { stream = api.startStream(details!!.item, source) }
                            }) { Text(source.name) }
                        }
                    }
                    if (details!!.sources.isEmpty()) Text("No playable sources are available.", color = Muted)
                }
                Spacer(Modifier.height(16.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    items(items) { item ->
                        Card(
                            onClick = {
                                selected = item
                                runRequest { details = api.details(item.publicId) }
                            },
                            modifier = Modifier.width(178.dp).height(290.dp)
                        ) {
                            Column(Modifier.fillMaxSize().background(Panel)) {
                                AsyncImage(
                                    model = item.poster,
                                    contentDescription = item.title,
                                    modifier = Modifier.fillMaxWidth().weight(1f)
                                )
                                Text(
                                    item.title,
                                    color = Color.White,
                                    modifier = Modifier.padding(10.dp),
                                    maxLines = 2,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (searchOpen) {
        Dialog(onDismissRequest = { searchOpen = false }) {
            Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(24.dp)) {
                Text("Search Jetsam", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                TvInputField(searchText, { searchText = it }, "Title")
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { search() }) { Text("Search") }
                    Button(onClick = { searchOpen = false }) { Text("Cancel") }
                }
            }
        }
    }

    if (loginOpen) {
        Dialog(onDismissRequest = { loginOpen = false }) {
            Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(24.dp)) {
                Text("Jetsam account", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                TvInputField(loginUser, { loginUser = it }, "Username or email")
                TvInputField(loginPassword, { loginPassword = it }, "Password", password = true)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = {
                        runRequest {
                            val result = api.login(loginUser, loginPassword)
                            loginPassword = ""
                            if (result.optBoolean("requires2fa")) {
                                challenge = result.optString("challenge")
                                loginOpen = false
                                twoFactorOpen = true
                            } else {
                                signedIn = result.has("user")
                                loginOpen = false
                            }
                        }
                    }) { Text("Sign In") }
                    Button(onClick = { loginOpen = false; loginPassword = "" }) { Text("Cancel") }
                }
            }
        }
    }


    if (serverOpen) {
        Dialog(onDismissRequest = { serverOpen = false }) {
            Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(24.dp)) {
                Text("Jetsam server", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                TvInputField(serverUrl, { serverUrl = it }, "HTTPS server URL")
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = {
                        try {
                            api.setBaseUrl(serverUrl)
                            signedIn = false
                            kidsMode = false
                            serverOpen = false
                            loadHome()
                        } catch (e: Exception) {
                            error = e.message ?: "Invalid server URL"
                        }
                    }) { Text("Save") }
                    Button(onClick = { serverOpen = false }) { Text("Cancel") }
                }
            }
        }
    }

    if (twoFactorOpen) {
        Dialog(onDismissRequest = { twoFactorOpen = false }) {
            Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(24.dp)) {
                Text("Two-factor verification", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                TvInputField(twoFactorCode, { twoFactorCode = it }, "Authenticator or recovery code")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = {
                        runRequest {
                            api.verifyTwoFactor(challenge, twoFactorCode)
                            twoFactorCode = ""
                            signedIn = true
                            twoFactorOpen = false
                        }
                    }) { Text("Verify") }
                    Button(onClick = { twoFactorOpen = false; twoFactorCode = "" }) { Text("Cancel") }
                }
            }
        }
    }
}


@Composable
private fun TvInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    password: Boolean = false
) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, color = Muted, fontSize = 14.sp)
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier.fillMaxWidth()
                .background(Color(0xFF21182B), RoundedCornerShape(10.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            if (value.isEmpty()) Text(label, color = Muted)
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 18.sp),
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (password) KeyboardType.Password else KeyboardType.Text
                )
            )
        }
    }
}
