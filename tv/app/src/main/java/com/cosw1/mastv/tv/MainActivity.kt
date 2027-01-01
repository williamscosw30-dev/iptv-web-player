package com.cosw1.mastv.tv
import androidx.media3.common.PlaybackException
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.foundation.focusable
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Person
import android.content.SharedPreferences
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode

import androidx.compose.animation.scaleIn

import android.app.Activity
import android.app.DownloadManager
import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.StatFs
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.TrackSelectionDialogBuilder
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*

val OrangeMain = Color(0xFFFF5500)
val BgDark = Color(0xFF0D0D0D)
val CardDark = Color(0xFF141414)
private val tvDramaKeywords = listOf("dramabox", "drama", "novela")

private fun String.matchesDramaContent(): Boolean =
    tvDramaKeywords.any { contains(it, ignoreCase = true) }

private fun isExcludedVodCategory(value: String): Boolean {
    val normalized = value.lowercase(Locale.ROOT)
        .replace('á', 'a').replace('é', 'e').replace('í', 'i')
        .replace('ó', 'o').replace('ú', 'u').replace('ü', 'u')
    return listOf("karaoke", "videos musicales", "video musical", "concierto", "audiolibro", "adultos")
        .any(normalized::contains)
}

data class ServerOption(val name: String, val url: String)
data class CategoryItem(val id: String, val name: String)
data class StreamItem(
    val id: String,
    val name: String,
    val icon: String,
    val ext: String = "mp4",
    val categoryId: String = "",
)

class SessionApiCache {
    private val responses = mutableMapOf<String, String>()
    private val locks = mutableMapOf<String, Mutex>()

    suspend fun fetch(url: String, timeoutMs: Int = 12000): String {
        val lock = synchronized(locks) { locks.getOrPut(url) { Mutex() } }
        return lock.withLock {
            synchronized(responses) { responses[url] } ?: fetchText(url, timeoutMs).also { response ->
                synchronized(responses) { responses[url] = response }
            }
        }
    }

    fun cached(url: String): String? = synchronized(responses) { responses[url] }

    fun clear() {
        synchronized(responses) { responses.clear() }
        synchronized(locks) { locks.clear() }
    }
}

@UnstableApi
internal fun createLivePlayerView(context: Context): PlayerView =
    LayoutInflater.from(context).inflate(R.layout.live_player_view, null, false) as PlayerView



private fun loadFavIds(prefs: SharedPreferences, key: String): Set<String> =
    prefs.getStringSet(key, emptySet())?.toSet() ?: emptySet()

private fun toggleFavId(prefs: SharedPreferences, key: String, id: String): Set<String> {
    val next = loadFavIds(prefs, key).toMutableSet()
    if (!next.add(id)) next.remove(id)
    prefs.edit().putStringSet(key, next).apply()
    return next
}

private data class SavedTvUser(val serverName: String, val serverUrl: String, val username: String, val password: String, val expText: String)

private fun loadSavedTvUsers(prefs: SharedPreferences): List<SavedTvUser> {
    val raw = prefs.getString("saved_tv_users_json", null) ?: return emptyList()
    return try {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val u = o.optString("username")
            val url = o.optString("serverUrl")
            if (u.isBlank() || url.isBlank()) null
            else SavedTvUser(o.optString("serverName", "Servidor"), url, u, o.optString("password"), o.optString("expText", ""))
        }
    } catch (_: Exception) { emptyList() }
}

private fun saveTvUser(prefs: SharedPreferences, user: SavedTvUser) {
    val list = loadSavedTvUsers(prefs).filterNot { it.serverUrl == user.serverUrl && it.username == user.username }.toMutableList()
    list.add(0, user)
    val arr = JSONArray()
    list.take(10).forEach {
        arr.put(JSONObject().apply {
            put("serverName", it.serverName)
            put("serverUrl", it.serverUrl)
            put("username", it.username)
            put("password", it.password)
            put("expText", it.expText)
        })
    }
    prefs.edit().putString("saved_tv_users_json", arr.toString()).apply()
}

private fun deleteTvUser(prefs: SharedPreferences, user: SavedTvUser) {
    val list = loadSavedTvUsers(prefs).filterNot { it.serverUrl == user.serverUrl && it.username == user.username }
    val arr = JSONArray()
    list.forEach {
        arr.put(JSONObject().apply {
            put("serverName", it.serverName)
            put("serverUrl", it.serverUrl)
            put("username", it.username)
            put("password", it.password)
            put("expText", it.expText)
        })
    }
    prefs.edit().putString("saved_tv_users_json", arr.toString()).apply()
}

class MainActivity : ComponentActivity() {
    var isPipMode by mutableStateOf(false)
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = OrangeMain, background = BgDark, surface = CardDark)) {
                Surface(modifier = Modifier.fillMaxSize(), color = BgDark) { MastvMobileApp() }
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isPipMode = isInPictureInPictureMode
    }
}

suspend fun fetchText(urlStr: String, timeoutMs: Int = 12000): String = withContext(Dispatchers.IO) {
    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
        setRequestProperty("User-Agent", "IPTVSmartersPlayer/1.0")
        connectTimeout = timeoutMs; readTimeout = timeoutMs
    }
    conn.inputStream.bufferedReader().use { it.readText() }
}

suspend fun drainResponse(urlStr: String, timeoutMs: Int = 12000) = withContext(Dispatchers.IO) {
    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
        setRequestProperty("User-Agent", "IPTVSmartersPlayer/1.0")
        connectTimeout = timeoutMs
        readTimeout = timeoutMs
    }
    try {
        if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
        conn.inputStream.use { input ->
            val buffer = ByteArray(8192)
            while (input.read(buffer) != -1) Unit
        }
    } finally {
        conn.disconnect()
    }
}

@OptIn(UnstableApi::class)
@Composable
fun MastvMobileApp() {
    val ctx = LocalContext.current
    val isPipMode = (ctx as? MainActivity)?.isPipMode == true
    val prefs = remember { ctx.getSharedPreferences("mastv_prefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val servers = remember {
        listOf(
            ServerOption("Mas tv", "http://mtv.bo:80"),
            ServerOption("GX MAX", "http://gxmax.biz:80"),
            ServerOption("ZONA TV", "https://flowpremium.digital:2087"),
        )
    }

    var loggedIn by remember { mutableStateOf(false) }
    var selectedServer by remember {
        mutableStateOf(servers.firstOrNull { it.url == prefs.getString("server_url", null) } ?: servers[0])
    }
    var username by remember { mutableStateOf(prefs.getString("user", "") ?: "") }
    var password by remember { mutableStateOf(prefs.getString("pass", "") ?: "") }
    var restoringSession by remember { mutableStateOf(username.isNotBlank() && password.isNotBlank()) }
    var expText by remember { mutableStateOf("--/--/----") }
    var accountType by remember { mutableStateOf("PREMIUM") }
    var expiresToday by remember { mutableStateOf(false) }
    var daysLeft by remember { mutableStateOf("--") }
    var consText by remember { mutableStateOf("0/1") }
    var showUsersDialog by remember { mutableStateOf(false) }
        var savedTvUsers by remember { mutableStateOf(loadSavedTvUsers(prefs)) }
        var showAccountDialog by remember { mutableStateOf(false) }
    var accountDialogSeconds by remember { mutableIntStateOf(8) }
    var syncMessage by remember { mutableStateOf("Descargando categorías...") }
    var currentTab by remember { mutableIntStateOf(0) }
    var m3uMap by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var fullscreenVideo by remember { mutableStateOf<Pair<String, String>?>(null) }
    var selectedLiveChannel by remember { mutableStateOf<StreamItem?>(null) }
    var fullscreenLive by remember { mutableStateOf(false) }
    val apiCache = remember { SessionApiCache() }

    val exoPlayer = remember {
        val ds = DefaultHttpDataSource.Factory().setUserAgent("IPTVSmartersPlayer/1.0").setAllowCrossProtocolRedirects(true)
        ExoPlayer.Builder(ctx).setMediaSourceFactory(DefaultMediaSourceFactory(ds)).build().apply { playWhenReady = true }
    }
    DisposableEffect(Unit) { onDispose { exoPlayer.release() } }
    var currentStreamUrl by remember { mutableStateOf("") }
    var triedFallbackFormat by remember { mutableStateOf(false) }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val u = currentStreamUrl
                if (u.contains("/live/") && !triedFallbackFormat) {
                    triedFallbackFormat = true
                    val altUrl = when {
                        u.endsWith(".m3u8", ignoreCase = true) -> u.dropLast(5) + ".ts"
                        u.endsWith(".ts", ignoreCase = true) -> u.dropLast(3) + ".m3u8"
                        else -> "$u.ts"
                    }
                    currentStreamUrl = altUrl
                    exoPlayer.setMediaItem(MediaItem.fromUri(altUrl))
                    exoPlayer.prepare()
                    exoPlayer.play()
                } else if (u.contains("/live/")) {
                    exoPlayer.prepare()
                    exoPlayer.play()
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }

    fun playUrl(url: String) {
        currentStreamUrl = url
        triedFallbackFormat = false
        exoPlayer.setMediaItem(MediaItem.fromUri(url))
        exoPlayer.prepare()
        exoPlayer.play()
    }

    LaunchedEffect(Unit) {
        if (username.isNotBlank() && password.isNotBlank()) {
            try {
                val response = fetchText(
                    Uri.parse("${selectedServer.url}/player_api.php").buildUpon()
                        .appendQueryParameter("username", username.trim())
                        .appendQueryParameter("password", password.trim())
                        .build().toString(),
                    5000,
                )
                val info = JSONObject(response).optJSONObject("user_info")
                if (info?.optInt("auth") == 1) {
                    consText = "${info.optString("active_cons", "0")}/${info.optString("max_connections", "1")}"
                    accountType = if (info.optString("is_trial") == "1") "DEMO" else "PREMIUM"
                    val exp = info.optLong("exp_date", 0L)
                    if (exp > 0) {
                        val expiration = Date(exp * 1000)
                        expText = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(expiration)
                        expiresToday = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(expiration) ==
                            SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())
                        daysLeft = maxOf(0, ((exp * 1000 - System.currentTimeMillis()) / 86400000L)).toString()
                    } else {
                        expText = "Ilimitado"
                        daysLeft = "∞"
                    }
                    loggedIn = true
                    showAccountDialog = true
                }
            } catch (_: Exception) {
                // Retain credentials and show login if the server is temporarily unavailable.
            } finally {
                restoringSession = false
            }
        }
    }

    if (isPipMode) {
        AndroidView(
            factory = { createLivePlayerView(it).apply { player = exoPlayer } },
            modifier = Modifier.fillMaxSize().background(Color.Black),
        )
        return
    }

    val fullVideo = fullscreenVideo
    if (fullVideo != null) {
        TvFullscreenPlayer(
            player = exoPlayer,
            title = fullVideo.second,
            onExit = {
                exoPlayer.stop()
                fullscreenVideo = null
            },
        )
        return
    }

    if (restoringSession) {
        Box(Modifier.fillMaxSize().background(BgDark), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = OrangeMain)
        }
        return
    }

    if (!loggedIn) {
        var loading by remember { mutableStateOf(false) }
        var errorMsg by remember { mutableStateOf<String?>(null) }
        var showPass by remember { mutableStateOf(false) }
        var expandedSrv by remember { mutableStateOf(false) }

        if (loading) {
            Column(
                Modifier.fillMaxSize().background(BgDark).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(Modifier.background(OrangeMain, RoundedCornerShape(18.dp)).padding(horizontal = 24.dp, vertical = 10.dp)) {
                    Text("MASTV", fontSize = 28.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, color = Color.White)
                }
                Spacer(Modifier.height(28.dp))
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = OrangeMain,
                    trackColor = Color(0xFF292929),
                )
                Spacer(Modifier.height(18.dp))
                Text(syncMessage, color = Color.White, fontWeight = FontWeight.Bold)
            }
            return
        }

        val glowTransition = rememberInfiniteTransition(label = "tv-login-glow")
        val glowAlpha by glowTransition.animateFloat(
            initialValue = 0.16f,
            targetValue = 0.36f,
            animationSpec = infiniteRepeatable(tween(2400), RepeatMode.Reverse),
            label = "tv-glow-alpha"
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(OrangeMain.copy(alpha = glowAlpha), Color(0xFF0E0E14), BgDark),
                        radius = 1100f
                    )
                )
                .padding(horizontal = 36.dp, vertical = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(28.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(0.45f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.background(OrangeMain, RoundedCornerShape(16.dp)).padding(horizontal = 22.dp, vertical = 10.dp)) {
                            Text("MASTV", fontSize = 28.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, color = Color.White)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text("SMART TV", color = OrangeMain, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("Entretenimiento sin límites en tu televisor", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text("Navega con tu control remoto por canales en vivo, deportes y estrenos.", color = Color(0xFFB8BCC8), fontSize = 13.sp)
                }
                Column(
                    modifier = Modifier
                        .weight(0.55f)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xFF14141B).copy(alpha = 0.94f))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(22.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(26.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("Acceso a tu cuenta", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { expandedSrv = true }, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, OrangeMain)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Servidor: ${selectedServer.name}", color = Color.White, fontWeight = FontWeight.Bold)
                        Icon(Icons.Default.ArrowDropDown, null, tint = OrangeMain)
                    }
                }
                DropdownMenu(expanded = expandedSrv, onDismissRequest = { expandedSrv = false }, modifier = Modifier.background(CardDark)) {
                    servers.forEach { srv -> DropdownMenuItem(text = { Text(srv.name, color = Color.White) }, onClick = { selectedServer = srv; prefs.edit().putString("server_url", srv.url).apply(); expandedSrv = false }) }
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Cuenta") }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp))
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Contraseña") }, singleLine = true, visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(), trailingIcon = { IconButton(onClick = { showPass = !showPass }) { Icon(if (showPass) Icons.Default.VisibilityOff else Icons.Default.Visibility, null) } }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp))
            errorMsg?.let { Spacer(Modifier.height(8.dp)); Text(it, color = Color(0xFFFF5252), fontSize = 12.sp) }
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = {
                    scope.launch {
                        loading = true; errorMsg = null
                        try {
                            val cleanUser = username.trim()
                            val cleanPass = password.trim()
                            val authUrl = Uri.parse("${selectedServer.url}/player_api.php").buildUpon()
                                .appendQueryParameter("username", cleanUser)
                                .appendQueryParameter("password", cleanPass)
                                .build().toString()
                            val res = fetchText(authUrl)
                            val info = JSONObject(res).getJSONObject("user_info")
                            if (info.optInt("auth") == 1) {
                                prefs.edit()
                                    .putString("user", cleanUser)
                                    .putString("pass", cleanPass)
                                    .putString("server_url", selectedServer.url)
                                    .apply()
                                consText = "${info.optString("active_cons", "0")}/${info.optString("max_connections", "1")}"
                                accountType = if (info.optString("is_trial") == "1") "DEMO" else "PREMIUM"
                                val exp = info.optLong("exp_date", 0L)
                                if (exp > 0) {
                                    val expiration = Date(exp * 1000)
                                    expText = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(expiration)
                                    expiresToday = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(expiration) ==
                                        SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())
                                    daysLeft = maxOf(0, ((exp * 1000 - System.currentTimeMillis()) / 86400000L)).toString()
                                } else {
                                    expText = "Ilimitado"
                                    expiresToday = false
                                }
                                suspend fun sync(action: String) {
                                    val url = Uri.parse("${selectedServer.url}/player_api.php").buildUpon()
                                        .appendQueryParameter("username", cleanUser)
                                        .appendQueryParameter("password", cleanPass)
                                        .appendQueryParameter("action", action)
                                        .build().toString()
                                    drainResponse(url)
                                }
                                syncMessage = "Descargando categorías..."
                                sync("get_vod_categories")
                                sync("get_series_categories")
                                sync("get_live_categories")
                                syncMessage = "Descargando películas..."
                                sync("get_vod_streams")
                                syncMessage = "Descargando series..."
                                sync("get_series")
                                syncMessage = "Descargando canales en vivo..."
                                sync("get_live_streams")
                                loggedIn = true
                                showAccountDialog = true
                                launch {
                                    try {
                                        val m3u = fetchText("${selectedServer.url}/playlist/${username.trim()}/${password.trim()}/m3u")
                                        val map = mutableMapOf<String, String>(); var last = ""
                                        m3u.lineSequence().forEach { l -> val t = l.trim(); if (t.startsWith("#EXTINF")) last = t.substringAfterLast(",").trim().lowercase() else if (t.startsWith("http") && last.isNotEmpty()) { map[last] = t; last = "" } }
                                        m3uMap = map
                                    } catch (_: Exception) {}
                                }
                            } else errorMsg = "Usuario o contraseña incorrectos"
                        } catch (e: Exception) { errorMsg = "Error: ${e.message}" }
                        loading = false
                    }
                },
                enabled = !loading && username.isNotBlank() && password.isNotBlank(), colors = ButtonDefaults.buttonColors(containerColor = OrangeMain), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().height(52.dp)
            ) { Text("Iniciar Sesión", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color.White) }
                }
            }
        }
        return
    }

        var syncToast by remember { mutableStateOf<String?>(null) }
        var menuCompact by remember { mutableStateOf(false) }
        LaunchedEffect(syncToast) {
            if (syncToast != null) {
                delay(2600)
                syncToast = null
            }
        }
        Box(Modifier.fillMaxSize().background(BgDark)) {
            Row(Modifier.fillMaxSize()) {
                if (!(currentTab == 1 && fullscreenLive)) {
                    val navItems = listOf(
                        Triple(0, "PELÍCULAS", Icons.Default.Movie),
                        Triple(1, "VIVO", Icons.Default.Tv),
                        Triple(2, "PARTIDOS", Icons.Default.EmojiEvents),
                        Triple(3, "DRAMABOX", Icons.Default.Home),
                        Triple(5, "ACTUALIZACIÓN", Icons.Default.Refresh),
                        Triple(6, "USUARIOS", Icons.Default.Person),
                        Triple(4, "AJUSTES", Icons.Default.Settings),
                    )
                    Column(
                        modifier = Modifier
                            .width(if (menuCompact) 66.dp else 190.dp)
                            .fillMaxHeight()
                            .background(Brush.verticalGradient(listOf(Color(0xFF15151C), Color(0xFF0A0A0E))))
                            .padding(horizontal = if (menuCompact) 10.dp else 12.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = if (menuCompact) Alignment.CenterHorizontally else Alignment.Start
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .tvControlClick(shape = RoundedCornerShape(10.dp), focusedScale = 1.04f) {
                                    menuCompact = !menuCompact
                                }
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                        ) {
                            Text(if (menuCompact) "M" else "MASTV", color = OrangeMain, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, fontSize = 22.sp)
                            if (!menuCompact) {
                                Spacer(Modifier.width(6.dp))
                                Text("TV", color = Color.White.copy(alpha = 0.7f), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        navItems.forEach { (tabId, label, icon) ->
                            val selected = currentTab == tabId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) OrangeMain.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.04f))
                                    .tvControlClick(shape = RoundedCornerShape(12.dp), focusedScale = 1.05f) {
                                        if (tabId == 5) {
                                            apiCache.clear()
                                            syncToast = "Catálogo actualizado correctamente"
                                            currentTab = 0
                                            menuCompact = true
                                        } else if (tabId == 6) {
                                            savedTvUsers = loadSavedTvUsers(prefs)
                                            showUsersDialog = true
                                        } else {
                                            if (tabId != 1) {
                                                exoPlayer.pause()
                                                selectedLiveChannel = null
                                                fullscreenLive = false
                                            }
                                            currentTab = tabId
                                            menuCompact = true
                                        }
                                    }
                                    .padding(horizontal = if (menuCompact) 0.dp else 12.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = if (menuCompact) Arrangement.Center else Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(icon, contentDescription = label, tint = if (selected) OrangeMain else Color(0xFFB0B4C3), modifier = Modifier.size(20.dp))
                                if (!menuCompact) {
                                    Text(label, color = if (selected) Color.White else Color(0xFFD0D4E0), fontSize = 11.sp, fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    Box(Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.08f)))
                }
                Box(Modifier.weight(1f).fillMaxHeight().background(BgDark)) {
                    when (currentTab) {
                        0 -> VodHomeScreen(selectedServer.url, username, password, false, apiCache, prefs) { u, t -> fullscreenVideo = u to t; playUrl(u) }
                        1 -> LiveTvScreen(
                            selectedServer.url,
                            username,
                            password,
                            m3uMap,
                            exoPlayer,
                            apiCache,
                            prefs,
                            initialChannel = selectedLiveChannel,
                            onPlay = { playUrl(it) },
                            onFullscreenChanged = { fullscreenLive = it },
                            onEnterPip = {
                                try {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && exoPlayer.currentMediaItem != null) {
                                        (ctx as? Activity)?.enterPictureInPictureMode(
                                            PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
                                        )
                                    }
                                } catch (_: IllegalArgumentException) {
                                    fullscreenLive = false
                                } catch (_: IllegalStateException) {
                                    fullscreenLive = false
                                }
                            }
                        )
                        2 -> SportsScreen(selectedServer.url, username, password, apiCache, prefs) { channel ->
                            selectedLiveChannel = channel
                            currentTab = 1
                            playUrl(m3uMap[channel.name.trim().lowercase(Locale.ROOT)] ?: "${selectedServer.url}/live/$username/$password/${channel.id}.m3u8")
                        }
                        3 -> VodHomeScreen(selectedServer.url, username, password, true, apiCache, prefs) { u, t -> fullscreenVideo = u to t; playUrl(u) }
                        4 -> SettingsScreen(username, expText, daysLeft, consText, selectedServer.name, accountType) {
                            exoPlayer.stop()
                            apiCache.clear()
                            prefs.edit().remove("user").remove("pass").apply()
                            loggedIn = false
                        }
                    }
                }
            }
            syncToast?.let { msg ->
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(20.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(OrangeMain)
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text(msg, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }
            if (showUsersDialog) {
            AlertDialog(
                onDismissRequest = { showUsersDialog = false },
                containerColor = Color(0xFF16161E),
                title = {
                    Column {
                        Text("Usuarios Guardados (Multi-DNS)", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                        Text("Selecciona una cuenta para cambiar o agrega un nuevo usuario", color = Color.Gray, fontSize = 12.sp)
                    }
                },
                text = {
                    Column(Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (savedTvUsers.isEmpty()) {
                            Text("No hay usuarios guardados aún.", color = Color.LightGray, fontSize = 13.sp)
                        } else {
                            savedTvUsers.forEach { item ->
                                val isCurrent = item.username == username && item.serverUrl == selectedServer.url
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (isCurrent) OrangeMain.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
                                        .tvControlClick(shape = RoundedCornerShape(12.dp), focusedScale = 1.02f) {
                                            val srv = servers.firstOrNull { it.url == item.serverUrl } ?: ServerOption(item.serverName, item.serverUrl)
                                            selectedServer = srv
                                            username = item.username
                                            password = item.password
                                            prefs.edit().putString("user", item.username).putString("pass", item.password).putString("server_url", item.serverUrl).apply()
                                            apiCache.clear()
                                            exoPlayer.stop()
                                            showUsersDialog = false
                                        }
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Default.Person, null, tint = OrangeMain)
                                    Column(Modifier.weight(1f)) {
                                        Text(item.username, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        Text("${item.serverName} · ${if (item.expText.isNotBlank()) "Vence: ${item.expText}" else item.serverUrl}", color = Color(0xFFB8BCC8), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (!isCurrent) {
                                        IconButton(
                                            onClick = {
                                                deleteTvUser(prefs, item)
                                                savedTvUsers = loadSavedTvUsers(prefs)
                                            },
                                            modifier = Modifier.tvFocusAffordance(shape = CircleShape)
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = "Eliminar", tint = Color(0xFFFF5252))
                                        }
                                    } else {
                                        Text("ACTIVO", color = OrangeMain, fontWeight = FontWeight.ExtraBold, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showUsersDialog = false
                            exoPlayer.stop()
                            apiCache.clear()
                            username = ""
                            password = ""
                            prefs.edit().remove("user").remove("pass").apply()
                            loggedIn = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = OrangeMain),
                        modifier = Modifier.tvFocusAffordance(shape = RoundedCornerShape(10.dp), focusedScale = 1.04f)
                    ) {
                        Text("+ Agregar otro usuario", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showUsersDialog = false },
                        modifier = Modifier.tvFocusAffordance(shape = RoundedCornerShape(10.dp))
                    ) {
                        Text("Cerrar", color = Color.LightGray)
                    }
                }
            )
        }
if (showAccountDialog) {
        LaunchedEffect(showAccountDialog) {
            accountDialogSeconds = 8
            while (accountDialogSeconds > 0 && showAccountDialog) {
                delay(1000)
                accountDialogSeconds--
            }
            showAccountDialog = false
        }
        AccountStatusDialog(
            username = username,
            accountType = accountType,
            expiration = expText,
            expiresToday = expiresToday,
            connections = consText,
            daysLeft = daysLeft,
            seconds = accountDialogSeconds,
            onClose = { showAccountDialog = false },
        )
    }
}

@Composable
private fun AccountStatusDialog(
    username: String,
    accountType: String,
    expiration: String,
    expiresToday: Boolean,
    connections: String,
    daysLeft: String,
    seconds: Int,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = CardDark,
        title = { Text("Estado de cuenta", color = Color.White, fontWeight = FontWeight.Black) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Usuario: $username", color = Color.White)
                Text("Tipo: $accountType", color = OrangeMain, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Vence: $expiration", color = Color.LightGray)
                    if (expiresToday) {
                        Text(
                            "Vence hoy",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.background(OrangeMain, RoundedCornerShape(50))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                Text("Conexiones: $connections en uso", color = Color.LightGray)
                Text(
                    if (daysLeft == "0") "Tu cuenta vence hoy. Renueva para evitar interrupciones."
                    else if (daysLeft != "--" && daysLeft != "∞") "Tu cuenta vence en $daysLeft días."
                    else "Tu cuenta no tiene fecha de vencimiento.",
                    color = Color.Gray,
                    fontSize = 12.sp,
                )
            }
        },
        confirmButton = {
            Button(onClick = onClose, colors = ButtonDefaults.buttonColors(containerColor = OrangeMain)) {
                Text("Cerrar ($seconds)", color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
    )
}

@OptIn(UnstableApi::class)
@Composable
private fun TvFullscreenPlayer(
    player: ExoPlayer,
    title: String,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val playFocus = remember { FocusRequester() }
    val consumedKeys = remember { mutableSetOf<Int>() }
    var controlsVisible by remember { mutableStateOf(true) }
    var resizeMode by remember {
        mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT)
    }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(player.isPlaying) }
    var lastInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }

    DisposableEffect(Unit) {
        val activity = context as? Activity
        val controller = activity?.window?.let { WindowInsetsControllerCompat(it, it.decorView) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player) {
        while (true) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            durationMs = player.duration.takeIf { it > 0L } ?: 0L
            delay(500)
        }
    }
    LaunchedEffect(controlsVisible, isPlaying, lastInteraction) {
        if (!controlsVisible) return@LaunchedEffect
        delay(3_000)
        if (controlsVisible) controlsVisible = false
    }
    LaunchedEffect(controlsVisible) {
        if (controlsVisible && title.isNotBlank()) {
            withFrameNanos { }
            playFocus.requestFocus()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusable()
            .onPreviewKeyEvent { event ->
                val code = event.nativeKeyEvent.keyCode
                if (event.type == KeyEventType.KeyUp) {
                    return@onPreviewKeyEvent consumedKeys.remove(code)
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (controlsVisible && title.isNotBlank()) {
                    lastInteraction = System.currentTimeMillis()
                    return@onPreviewKeyEvent false
                }

                when (code) {
                    KeyEvent.KEYCODE_DPAD_LEFT,
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        val delta = if (code == KeyEvent.KEYCODE_DPAD_LEFT) -10_000L else 10_000L
                        if (durationMs > 0L) {
                            val target = (positionMs + delta).coerceIn(0L, durationMs)
                            player.seekTo(target)
                            positionMs = target
                        }
                        lastInteraction = System.currentTimeMillis()
                        consumedKeys += code
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        if (event.nativeKeyEvent.repeatCount == 0) {
                            if (player.isPlaying) player.pause() else player.play()
                            controlsVisible = true
                            lastInteraction = System.currentTimeMillis()
                        }
                        consumedKeys += code
                        true
                    }
                    else -> false
                }
            },
    ) {
        AndroidView(
            factory = { viewContext ->
                createLivePlayerView(viewContext).apply {
                    this.player = player
                    useController = false
                    isFocusable = false
                    isFocusableInTouchMode = false
                    this.resizeMode = resizeMode
                }
            },
            update = { view ->
                view.player = player
                view.resizeMode = resizeMode
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (controlsVisible) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.84f))
                    .padding(horizontal = 28.dp, vertical = 16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TvPlaybackButton(
                        label = "Volver",
                        icon = Icons.Default.ArrowBack,
                        onClick = onExit,
                    )
                    Spacer(Modifier.width(14.dp))
                    Text(
                        title,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TvPlaybackButton(
                        label = if (isPlaying) "Pausar" else "Reproducir",
                        icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        focusRequester = playFocus,
                        onClick = {
                            if (player.isPlaying) player.pause() else player.play()
                            lastInteraction = System.currentTimeMillis()
                        },
                    )
                    TvPlaybackButton(
                        label = "−10 s",
                        icon = Icons.Default.Replay10,
                        onClick = {
                            if (durationMs > 0L) {
                                player.seekTo(
                                    (player.currentPosition - 10_000L).coerceAtLeast(0L),
                                )
                            }
                            lastInteraction = System.currentTimeMillis()
                        },
                    )
                    TvPlaybackButton(
                        label = "+10 s",
                        icon = Icons.Default.Forward10,
                        onClick = {
                            if (durationMs > 0L) {
                                player.seekTo(
                                    (player.currentPosition + 10_000L).coerceAtMost(durationMs),
                                )
                            }
                            lastInteraction = System.currentTimeMillis()
                        },
                    )
                    TvPlaybackButton(
                        label = "Audio",
                        icon = Icons.Default.Audiotrack,
                        onClick = {
                            TrackSelectionDialogBuilder(
                                context,
                                "Audio",
                                player,
                                C.TRACK_TYPE_AUDIO,
                            ).setShowDisableOption(false).build().show()
                            lastInteraction = System.currentTimeMillis()
                        },
                    )
                    TvPlaybackButton(
                        label = "Subtítulos",
                        icon = Icons.Default.Subtitles,
                        onClick = {
                            TrackSelectionDialogBuilder(
                                context,
                                "Subtítulos",
                                player,
                                C.TRACK_TYPE_TEXT,
                            ).setShowDisableOption(true).build().show()
                            lastInteraction = System.currentTimeMillis()
                        },
                    )
                    TvPlaybackButton(
                        label = when (resizeMode) {
                            AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Rellenar"
                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"
                            else -> "Ajustar"
                        },
                        icon = Icons.Default.AspectRatio,
                        onClick = {
                            resizeMode = when (resizeMode) {
                                AspectRatioFrameLayout.RESIZE_MODE_FIT ->
                                    AspectRatioFrameLayout.RESIZE_MODE_FILL
                                AspectRatioFrameLayout.RESIZE_MODE_FILL ->
                                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                            lastInteraction = System.currentTimeMillis()
                        },
                    )
                }

                if (durationMs > 0L) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onPreviewKeyEvent { event ->
                                val code = event.nativeKeyEvent.keyCode
                                if (event.type == KeyEventType.KeyUp) {
                                    return@onPreviewKeyEvent consumedKeys.remove(code)
                                }
                                if (event.type != KeyEventType.KeyDown) {
                                    return@onPreviewKeyEvent false
                                }
                                when (code) {
                                    KeyEvent.KEYCODE_DPAD_LEFT,
                                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                        val delta =
                                            if (code == KeyEvent.KEYCODE_DPAD_LEFT) -10_000L
                                            else 10_000L
                                        val target =
                                            (positionMs + delta).coerceIn(0L, durationMs)
                                        player.seekTo(target)
                                        positionMs = target
                                        lastInteraction = System.currentTimeMillis()
                                        consumedKeys += code
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_CENTER,
                                    KeyEvent.KEYCODE_ENTER,
                                    KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                                        if (event.nativeKeyEvent.repeatCount == 0) {
                                            if (player.isPlaying) player.pause() else player.play()
                                            lastInteraction = System.currentTimeMillis()
                                        }
                                        consumedKeys += code
                                        true
                                    }
                                    else -> false
                                }
                            },
                    ) {
                        Text(
                            text = formatPlayerTime(positionMs),
                            color = Color.White,
                            fontSize = 12.sp,
                        )
                        Slider(
                            value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                            onValueChange = {
                                positionMs = it.toLong()
                                player.seekTo(positionMs)
                                lastInteraction = System.currentTimeMillis()
                            },
                            valueRange = 0f..durationMs.toFloat(),
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = formatPlayerTime(durationMs),
                            color = Color.White,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvPlaybackButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    TextButton(
        onClick = onClick,
        modifier = Modifier
            .onFocusChanged { focused = it.isFocused }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .border(
                width = if (focused) 2.dp else 0.dp,
                color = if (focused) OrangeMain else Color.Transparent,
                shape = RoundedCornerShape(10.dp),
            ),
    ) {
        Icon(icon, contentDescription = null, tint = Color.White)
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            color = Color.White,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun formatPlayerTime(timeMs: Long): String {
    val totalSeconds = (timeMs.coerceAtLeast(0L) / 1_000L)
    val hours = totalSeconds / 3_600
    val minutes = (totalSeconds % 3_600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

@Composable
@OptIn(UnstableApi::class)
fun LiveTvScreen(
    dns: String,
    user: String,
    pass: String,
    m3uMap: Map<String, String>,
    player: ExoPlayer,
    apiCache: SessionApiCache,
    prefs: SharedPreferences,
    initialChannel: StreamItem?,
    onPlay: (String) -> Unit,
    onFullscreenChanged: (Boolean) -> Unit,
    onEnterPip: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    var cats by remember { mutableStateOf<List<CategoryItem>>(emptyList()) }
    var activeCat by remember { mutableStateOf<CategoryItem?>(null) }
    var channels by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var activeCh by remember { mutableStateOf<StreamItem?>(null) }
    var search by remember { mutableStateOf("") }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var fullscreen by remember { mutableStateOf(false) }
    var channelDigits by remember { mutableStateOf("") }
    var showChannelOsd by remember { mutableStateOf(true) }

    LaunchedEffect(activeCh?.id, fullscreen) {
        if (activeCh != null) {
            showChannelOsd = true
            delay(4000)
            showChannelOsd = false
        }
    }

    var isPlaying by remember { mutableStateOf(player.isPlaying) }
    var controlsVisible by remember { mutableStateOf(true) }
    var lastControlInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var aspectLabel by remember { mutableStateOf<String?>(null) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(controlsVisible, lastControlInteraction, fullscreen) {
        if (!controlsVisible) return@LaunchedEffect
        delay(3000)
        if (System.currentTimeMillis() - lastControlInteraction >= 3000) controlsVisible = false
    }

    LaunchedEffect(aspectLabel) {
        if (aspectLabel != null) {
            delay(2_000)
            aspectLabel = null
        }
    }

    fun showLiveControls() {
        controlsVisible = true
        lastControlInteraction = System.currentTimeMillis()
    }

    DisposableEffect(fullscreen) {
        val window = activity?.window
        val controller = window?.let { WindowInsetsControllerCompat(it, it.decorView) }
        if (fullscreen) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            controller?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    fun changeAspectRatio() {
        resizeMode = when (resizeMode) {
            AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            AspectRatioFrameLayout.RESIZE_MODE_FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        aspectLabel = when (resizeMode) {
            AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Rellenar"
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"
            else -> "Ajustar"
        }
    }

    fun setFullscreen(enabled: Boolean) {
        fullscreen = enabled
        showLiveControls()
        onFullscreenChanged(enabled)
    }

    DisposableEffect(Unit) {
        onDispose { onFullscreenChanged(false) }
    }

    fun playChannelAt(index: Int) {
        if (channels.isEmpty()) return
        val channel = channels[index.coerceIn(channels.indices)]
        activeCh = channel
        onPlay(m3uMap[channel.name.trim().lowercase(Locale.ROOT)] ?: "$dns/live/$user/$pass/${channel.id}.m3u8")
    }

    LaunchedEffect(channelDigits) {
        if (channelDigits.isNotEmpty()) {
            delay(1500)
            val num = channelDigits.toIntOrNull()
            channelDigits = ""
            if (num != null && num in 1..channels.size) {
                playChannelAt(num - 1)
            }
        }
    }

    fun stepChannel(delta: Int) {
        val index = channels.indexOf(activeCh)
        val nextIndex = if (index >= 0) {
            index + delta
        } else if (delta > 0) {
            0
        } else {
            channels.lastIndex
        }
        if (channels.isNotEmpty()) playChannelAt(nextIndex)
    }

    LaunchedEffect(Unit) {
        try {
            val arr = JSONArray(apiCache.fetch("$dns/player_api.php?username=$user&password=$pass&action=get_live_categories", 5000))
            cats = (0 until arr.length()).map { CategoryItem(arr.getJSONObject(it).getString("category_id"), arr.getJSONObject(it).getString("category_name")) }
            activeCat = cats.firstOrNull { it.id == initialChannel?.categoryId } ?: cats.firstOrNull()
            activeCh = initialChannel
        } catch (_: Exception) {}
    }

    var favLiveIds by remember { mutableStateOf(loadFavIds(prefs, "fav_live_ids")) }
    var allLiveChannelsCache by remember { mutableStateOf<List<StreamItem>>(emptyList()) }

    LaunchedEffect(activeCat) {
        val c = activeCat ?: return@LaunchedEffect
        if (c.id == "__fav__") {
            if (allLiveChannelsCache.isEmpty()) {
                try {
                    val arr = JSONArray(apiCache.fetch("$dns/player_api.php?username=$user&password=$pass&action=get_live_streams", 7000))
                    allLiveChannelsCache = (0 until arr.length()).map {
                        val o = arr.getJSONObject(it)
                        StreamItem(o.optString("stream_id"), o.optString("name"), o.optString("stream_icon"), categoryId = o.optString("category_id"))
                    }
                } catch (_: Exception) {}
            }
            channels = allLiveChannelsCache.filter { it.id in favLiveIds }
            return@LaunchedEffect
        }
        try {
            val arr = JSONArray(apiCache.fetch("$dns/player_api.php?username=$user&password=$pass&action=get_live_streams&category_id=${c.id}", 5000))
            channels = (0 until arr.length()).map {
                val item = arr.getJSONObject(it)
                StreamItem(item.getString("stream_id"), item.getString("name"), item.optString("stream_icon", ""), categoryId = c.id)
            }
        } catch (_: Exception) {}
    }

        if (fullscreen) {
            val fsFocusRequester = remember { FocusRequester() }
            LaunchedEffect(Unit) { try { fsFocusRequester.requestFocus() } catch (_: Exception) {} }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .focusRequester(fsFocusRequester)
                    .focusable()
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown) {
                            when (ev.key) {
                                Key.DirectionUp, Key.ChannelUp -> { showChannelOsd = true; showLiveControls(); stepChannel(-1); true }
                                Key.DirectionDown, Key.ChannelDown -> { showChannelOsd = true; showLiveControls(); stepChannel(1); true }
                                Key.DirectionCenter, Key.Enter -> { showChannelOsd = true; showLiveControls(); false }
                                Key.Zero, Key.NumPad0 -> { if (channelDigits.length < 4) channelDigits += "0"; true }
                                Key.One, Key.NumPad1 -> { if (channelDigits.length < 4) channelDigits += "1"; true }
                                Key.Two, Key.NumPad2 -> { if (channelDigits.length < 4) channelDigits += "2"; true }
                                Key.Three, Key.NumPad3 -> { if (channelDigits.length < 4) channelDigits += "3"; true }
                                Key.Four, Key.NumPad4 -> { if (channelDigits.length < 4) channelDigits += "4"; true }
                                Key.Five, Key.NumPad5 -> { if (channelDigits.length < 4) channelDigits += "5"; true }
                                Key.Six, Key.NumPad6 -> { if (channelDigits.length < 4) channelDigits += "6"; true }
                                Key.Seven, Key.NumPad7 -> { if (channelDigits.length < 4) channelDigits += "7"; true }
                                Key.Eight, Key.NumPad8 -> { if (channelDigits.length < 4) channelDigits += "8"; true }
                                Key.Nine, Key.NumPad9 -> { if (channelDigits.length < 4) channelDigits += "9"; true }
                                else -> false
                            }
                        } else false
                    }
                    .pointerInput(fullscreen) {
                detectTapGestures {
                    showLiveControls()
                }
            },
        ) {
            if (activeCh == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Selecciona un canal", color = Color.White, fontWeight = FontWeight.Bold)
                }
            } else {
                LivePlayerSurface(player, resizeMode, Modifier.fillMaxSize())
            }
            if (controlsVisible) {
                if (channelDigits.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(22.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF14141C).copy(alpha = 0.94f))
                            .border(1.5.dp, OrangeMain, RoundedCornerShape(14.dp))
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Text("CH $channelDigits", color = OrangeMain, fontSize = 24.sp, fontWeight = FontWeight.Black)
                    }
                }
                val chIdx = channels.indexOfFirst { it.id == activeCh?.id }
                if (showChannelOsd || controlsVisible) Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(18.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Brush.horizontalGradient(listOf(Color(0xFF14141C).copy(alpha = 0.94f), Color(0xFF0B0B10).copy(alpha = 0.86f))))
                        .border(1.dp, OrangeMain.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (chIdx >= 0) {
                        Box(Modifier.clip(RoundedCornerShape(8.dp)).background(OrangeMain).padding(horizontal = 8.dp, vertical = 4.dp)) {
                            Text("CH ${chIdx + 1}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black)
                        }
                    }
                    if (!activeCh?.icon.isNullOrBlank()) {
                        AsyncImage(
                            model = activeCh?.icon,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Color.White).padding(3.dp),
                            contentScale = ContentScale.Fit
                        )
                    }
                    Column {
                        Text(activeCh?.name ?: "MASTV EN VIVO", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("● EN VIVO", color = OrangeMain, fontSize = 10.sp, fontWeight = FontWeight.Black)
                            Text(activeCat?.name ?: "Señal HD", color = Color(0xFFB8BCC8), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            Row(
                Modifier.align(Alignment.TopEnd).padding(8.dp)
                    .background(Color.Black.copy(0.68f), RoundedCornerShape(10.dp)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { showLiveControls(); onEnterPip() }) {
                    Icon(Icons.Default.PictureInPictureAlt, "Imagen en imagen", tint = Color.White)
                }
                IconButton(onClick = { showLiveControls(); changeAspectRatio() }) {
                    Icon(Icons.Default.AspectRatio, "Cambiar relación de aspecto", tint = Color.White)
                }
                LiveFullscreenToggle(fullscreen) { setFullscreen(!fullscreen) }
            }
            TvLiveChannelControls(
                isPlaying = isPlaying,
                onPrevious = { showLiveControls(); stepChannel(-1) },
                onTogglePlay = { showLiveControls(); if (player.isPlaying) player.pause() else player.play() },
                onNext = { showLiveControls(); stepChannel(1) },
                modifier = Modifier.align(Alignment.Center),
            )
            Row(
                Modifier.align(Alignment.BottomCenter).padding(16.dp)
                    .background(Color.Black.copy(0.68f), RoundedCornerShape(10.dp)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("● EN VIVO", color = OrangeMain, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp))
                IconButton(onClick = { showLiveControls(); changeAspectRatio() }) {
                    Icon(Icons.Default.AspectRatio, "Cambiar relación de aspecto", tint = Color.White)
                }
                LiveFullscreenToggle(fullscreen) { setFullscreen(!fullscreen) }
            }
            AspectModeLabel(aspectLabel)
            }
        }
        return
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Columna 1: Categorias TV
        Column(
            modifier = Modifier
                .weight(0.24f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(16.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF14141C), Color(0xFF0C0C10))))
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                .padding(10.dp)
        ) {
            Text(
                text = "CATEGORÍAS TV",
                color = OrangeMain,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(start = 6.dp, bottom = 8.dp)
            )
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item(key = "__fav__") {
                    val sel = activeCat?.id == "__fav__"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (sel) OrangeMain.copy(alpha = 0.28f) else OrangeMain.copy(alpha = 0.10f))
                            .tvControlClick(shape = RoundedCornerShape(10.dp), focusedScale = 1.03f) {
                                favLiveIds = loadFavIds(prefs, "fav_live_ids")
                                activeCat = CategoryItem("__fav__", "★ MIS FAVORITOS (${favLiveIds.size})")
                            }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("★ MIS FAVORITOS (${favLiveIds.size})", color = if (sel) Color.White else OrangeMain, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    }
                }
                items(cats, key = { it.id }) { cat ->
                    val sel = cat.id == activeCat?.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (sel) OrangeMain.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.04f))
                            .tvControlClick(shape = RoundedCornerShape(10.dp), focusedScale = 1.03f) {
                                activeCat = cat
                            }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = cat.name,
                            color = if (sel) Color.White else Color(0xFFB8BCC8),
                            fontSize = 11.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (sel) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(OrangeMain))
                        }
                    }
                }
            }
        }

        // Columna 2: Canales en Vivo
        val filtered = channels.filter { it.name.contains(search, ignoreCase = true) }
        Column(
            modifier = Modifier
                .weight(0.36f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF121218))
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                .padding(10.dp)
        ) {
            Text(
                text = (activeCat?.name ?: "CANALES EN VIVO").uppercase(),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
            )
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Buscar canal...", fontSize = 11.sp, color = Color.Gray) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().height(46.dp)
            )
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(filtered) { idx, ch ->
                    val sel = ch.id == activeCh?.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (sel) OrangeMain.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.04f))
                            .tvControlClick(shape = RoundedCornerShape(12.dp), focusedScale = 1.02f) {
                                playChannelAt(channels.indexOf(ch))
                            }
                            .padding(horizontal = 9.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = String.format(Locale.ROOT, "%02d", idx + 1),
                            color = if (sel) OrangeMain else Color.Gray,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.width(24.dp)
                        )
                        AsyncImage(
                            model = ch.icon,
                            contentDescription = null,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White)
                                .padding(3.dp),
                            contentScale = ContentScale.Fit
                        )
                        Spacer(Modifier.width(9.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = ch.name,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (sel) {
                                Text("● EN VIVO", color = OrangeMain, fontSize = 9.sp, fontWeight = FontWeight.Black)
                            }
                        }
                    }
                }
            }
        }

        // Columna 3: Vista previa en vivo + Pantalla Completa
        Column(
            modifier = Modifier
                .weight(0.40f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF14141C))
                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(16.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.62f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black)
                    .tvControlClick(shape = RoundedCornerShape(14.dp), focusedScale = 1.02f) {
                        if (activeCh != null) setFullscreen(true)
                    }
            ) {
                if (activeCh == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Selecciona un canal de la lista", color = Color.LightGray, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    LivePlayerSurface(player, resizeMode, Modifier.fillMaxSize())
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.72f))
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Text("● EN VIVO · ${activeCh?.name.orEmpty()}", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.38f),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = activeCh?.name ?: "Ningún canal seleccionado",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${activeCat?.name ?: "TV en Vivo"} · Usa Arriba/Abajo o CH+/CH- en pantalla completa",
                        color = Color(0xFF9CA0B0),
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (activeCh != null) OrangeMain else Color.White.copy(alpha = 0.12f))
                            .tvControlClick(shape = RoundedCornerShape(12.dp), focusedScale = 1.04f) {
                                if (activeCh != null) setFullscreen(true)
                            }
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("PANTALLA COMPLETA", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black)
                    }
                    val isChFav = activeCh?.id != null && activeCh?.id in favLiveIds
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isChFav) OrangeMain.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.10f))
                            .tvControlClick(shape = RoundedCornerShape(12.dp), focusedScale = 1.04f) {
                                val id = activeCh?.id ?: return@tvControlClick
                                favLiveIds = toggleFavId(prefs, "fav_live_ids", id)
                                if (activeCat?.id == "__fav__") {
                                    channels = allLiveChannelsCache.filter { it.id in favLiveIds }
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(if (isChFav) "★ GUARDADO" else "☆ FAVORITO", color = if (isChFav) OrangeMain else Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }
    }
}
@Composable
private fun TvLiveChannelControls(
    isPlaying: Boolean,
    onPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.background(Color.Black.copy(alpha = 0.68f), RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TvPlaybackButton("|<", Icons.Default.SkipPrevious, onPrevious)
        TvPlaybackButton(
            if (isPlaying) "Pausar" else "Reproducir",
            if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
            onTogglePlay,
        )
        TvPlaybackButton(">|", Icons.Default.SkipNext, onNext)
    }
}

@Composable
@OptIn(UnstableApi::class)
private fun LivePlayerSurface(
    player: ExoPlayer,
    resizeMode: Int,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        factory = { createLivePlayerView(it).apply { this.player = player } },
        update = { view ->
            view.player = player
            view.resizeMode = resizeMode
        },
        modifier = modifier,
    )
}

@Composable
private fun LiveFullscreenToggle(fullscreen: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(42.dp)) {
        Icon(
            if (fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
            contentDescription = if (fullscreen) "Salir de pantalla completa" else "Pantalla completa",
            tint = Color.White,
        )
    }
}

@Composable
private fun BoxScope.AspectModeLabel(label: String?) {
    if (label != null) {
        Text(
            label,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.Center)
                .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(8.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

@Composable
fun VodHomeScreen(dns: String, user: String, pass: String, isDramaOnly: Boolean, apiCache: SessionApiCache, prefs: SharedPreferences, onPlayVod: (String, String) -> Unit) {
    var isSeries by remember { mutableStateOf(isDramaOnly) }
    var cats by remember { mutableStateOf<List<CategoryItem>>(emptyList()) }
    var activeCat by remember { mutableStateOf<CategoryItem?>(null) }
    var items by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var showCategoryDrawer by remember { mutableStateOf(false) }
    var categorySearch by remember { mutableStateOf("") }
    var categorySelectedExplicitly by remember { mutableStateOf(false) }

    BackHandler(enabled = showCategoryDrawer) { showCategoryDrawer = false }

    LaunchedEffect(isSeries, isDramaOnly) {
        try {
            if (isDramaOnly) {
                withTimeoutOrNull(5000) {
                    coroutineScope {
                        val seriesCategoriesRequest = async {
                            apiCache.fetch("$dns/player_api.php?username=$user&password=$pass&action=get_series_categories", 5000)
                        }
                        val vodCategoriesRequest = async {
                            apiCache.fetch("$dns/player_api.php?username=$user&password=$pass&action=get_vod_categories", 5000)
                        }
                        val seriesRequest = async {
                            apiCache.fetch("$dns/player_api.php?username=$user&password=$pass&action=get_series", 5000)
                        }
                        val vodRequest = async {
                            apiCache.fetch("$dns/player_api.php?username=$user&password=$pass&action=get_vod_streams", 5000)
                        }
                        fun parseCategories(json: String) = JSONArray(json).let { array ->
                            (0 until array.length()).mapNotNull { index ->
                                val category = array.optJSONObject(index) ?: return@mapNotNull null
                                CategoryItem(category.optString("category_id"), category.optString("category_name"))
                            }
                        }
                        fun parseItems(json: String) = JSONArray(json).let { array ->
                            (0 until array.length()).mapNotNull { index ->
                                val item = array.optJSONObject(index) ?: return@mapNotNull null
                                StreamItem(
                                    item.optString("stream_id", item.optString("series_id")),
                                    item.optString("name"),
                                    item.optString("stream_icon", item.optString("cover", "")),
                                    item.optString("container_extension", "mp4"),
                                    item.optString("category_id"),
                                )
                            }
                        }
                        val dramaCategories = (
                            parseCategories(seriesCategoriesRequest.await()) +
                                parseCategories(vodCategoriesRequest.await())
                            ).filter { it.name.matchesDramaContent() }
                        val categoryIds = dramaCategories.mapTo(mutableSetOf()) { it.id }
                        cats = dramaCategories
                        activeCat = null
                        items = (
                            parseItems(seriesRequest.await()) +
                                parseItems(vodRequest.await())
                            ).filter { it.categoryId in categoryIds || it.name.matchesDramaContent() }
                    }
                }
                return@LaunchedEffect
            }
            val act = if (isSeries) "get_series_categories" else "get_vod_categories"
            val arr = JSONArray(apiCache.fetch("$dns/player_api.php?username=$user&password=$pass&action=$act", 5000))
            cats = (0 until arr.length()).map { CategoryItem(arr.getJSONObject(it).getString("category_id"), arr.getJSONObject(it).getString("category_name")) }
            categorySelectedExplicitly = false
            activeCat = cats.firstOrNull { !isExcludedVodCategory(it.name) } ?: cats.firstOrNull()
        } catch (_: Exception) {}
    }
    LaunchedEffect(activeCat, isSeries) {
        if (isDramaOnly) return@LaunchedEffect
        if (cats.isEmpty()) return@LaunchedEffect
        try {
            val act = if (isSeries) "get_series" else "get_vod_streams"
            val url = activeCat?.let {
                "$dns/player_api.php?username=$user&password=$pass&action=$act&category_id=${it.id}"
            } ?: "$dns/player_api.php?username=$user&password=$pass&action=$act"
            val arr = JSONArray(apiCache.fetch(url, 5000))
            items = (0 until arr.length()).map { val o = arr.getJSONObject(it); StreamItem(o.optString("stream_id", o.optString("series_id")), o.getString("name"), o.optString("stream_icon", o.optString("cover", "")), o.optString("container_extension", "mp4"), o.optString("category_id")) }
        } catch (_: Exception) {}
    }

    var selectedDetailItem by remember { mutableStateOf<StreamItem?>(null) }
    var favVodIds by remember { mutableStateOf(loadFavIds(prefs, if (isSeries) "fav_series_ids" else "fav_vod_ids")) }
    var onlyFavVod by remember { mutableStateOf(false) }

    LaunchedEffect(isSeries) {
        favVodIds = loadFavIds(prefs, if (isSeries) "fav_series_ids" else "fav_vod_ids")
        onlyFavVod = false
    }
    var detailPlot by remember { mutableStateOf("") }
    var detailMeta by remember { mutableStateOf("") }
    var detailBackdrop by remember { mutableStateOf("") }
    var seriesSeasons by remember { mutableStateOf<Map<String, List<JSONObject>>>(emptyMap()) }
    var selectedSeasonKey by remember { mutableStateOf<String?>(null) }
    var loadingDetail by remember { mutableStateOf(false) }
    val vodScope = rememberCoroutineScope()

    BackHandler(enabled = selectedDetailItem != null) {
        selectedDetailItem = null
        seriesSeasons = emptyMap()
        selectedSeasonKey = null
    }

    fun openDetail(item: StreamItem) {
        selectedDetailItem = item
        loadingDetail = true
        detailPlot = "Cargando sinopsis..."
        detailMeta = if (isSeries) "SERIE · HD" else "PELÍCULA · HD"
        detailBackdrop = item.icon
        seriesSeasons = emptyMap()
        selectedSeasonKey = null
        vodScope.launch {
            try {
                if (!isSeries) {
                    val raw = apiCache.fetch("$dns/player_api.php?username=$user&password=$pass&action=get_vod_info&vod_id=${item.id}", 5000)
                    val info = JSONObject(raw).optJSONObject("info")
                    val plot = info?.optString("plot").orEmpty().ifBlank { info?.optString("description").orEmpty() }
                    val genre = info?.optString("genre").orEmpty()
                    val year = info?.optString("releasedate").orEmpty().take(4)
                    val rating = info?.optString("rating").orEmpty()
                    detailPlot = plot.ifBlank { "Disfruta de ${item.name} en alta definición en MASTV." }
                    detailMeta = listOfNotNull(
                        year.takeIf { it.isNotBlank() },
                        genre.takeIf { it.isNotBlank() },
                        rating.takeIf { it.isNotBlank() && it != "0" }?.let { "★ $it" }
                    ).joinToString(" · ").ifBlank { "PELÍCULA · HD" }
                    val bg = info?.optJSONArray("backdrop_path")?.optString(0).orEmpty()
                    if (bg.isNotBlank()) detailBackdrop = bg
                } else {
                    val raw = apiCache.fetch("$dns/player_api.php?username=$user&password=$pass&action=get_series_info&series_id=${item.id}", 5000)
                    val obj = JSONObject(raw)
                    val info = obj.optJSONObject("info")
                    val plot = info?.optString("plot").orEmpty()
                    val genre = info?.optString("genre").orEmpty()
                    val year = info?.optString("releaseDate").orEmpty().take(4)
                    detailPlot = plot.ifBlank { "Selecciona una temporada y episodio de ${item.name} para reproducir." }
                    detailMeta = listOfNotNull(year.takeIf { it.isNotBlank() }, genre.takeIf { it.isNotBlank() }).joinToString(" · ").ifBlank { "SERIE · HD" }
                    val epsObj = obj.optJSONObject("episodes")
                    val map = linkedMapOf<String, List<JSONObject>>()
                    if (epsObj != null) {
                        val keys = epsObj.keys().asSequence().toList().sortedBy { it.toIntOrNull() ?: 999 }
                        for (k in keys) {
                            val arr = epsObj.optJSONArray(k) ?: continue
                            val list = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                            if (list.isNotEmpty()) map[k] = list
                        }
                    }
                    seriesSeasons = map
                    selectedSeasonKey = map.keys.firstOrNull()
                }
            } catch (_: Exception) {
                detailPlot = "Disfruta de ${item.name} en MASTV."
            } finally {
                loadingDetail = false
            }
        }
    }

    Row(Modifier.fillMaxSize().background(BgDark)) {
        Column(
            modifier = Modifier
                .width(210.dp)
                .fillMaxHeight()
                .background(Brush.verticalGradient(listOf(Color(0xFF14141A), Color(0xFF0C0C10))))
                .padding(horizontal = 12.dp, vertical = 16.dp)
        ) {
            Text(
                text = if (isDramaOnly) "DRAMABOX" else "CATÁLOGO",
                color = OrangeMain,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(start = 6.dp, bottom = 8.dp)
            )
            if (!isDramaOnly) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("PELÍCULAS" to false, "SERIES" to true).forEach { (label, mode) ->
                        val active = isSeries == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (active) OrangeMain else Color.Transparent)
                                .tvControlClick(shape = RoundedCornerShape(9.dp), focusedScale = 1.03f) {
                                    isSeries = mode
                                    selectedDetailItem = null
                                }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            Text("CATEGORÍAS", color = Color(0xFF8E92A4), fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp, bottom = 6.dp))
            LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (onlyFavVod) OrangeMain.copy(alpha = 0.28f) else OrangeMain.copy(alpha = 0.10f))
                            .tvControlClick(shape = RoundedCornerShape(10.dp), focusedScale = 1.02f) {
                                favVodIds = loadFavIds(prefs, if (isSeries) "fav_series_ids" else "fav_vod_ids")
                                onlyFavVod = true
                                categorySelectedExplicitly = false
                                activeCat = null
                                selectedDetailItem = null
                            }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("★ MIS FAVORITOS (${favVodIds.size})", color = if (onlyFavVod) Color.White else OrangeMain, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                item {
                    val isAll = activeCat == null && !onlyFavVod
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isAll) OrangeMain.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.04f))
                            .tvControlClick(shape = RoundedCornerShape(10.dp), focusedScale = 1.02f) {
                                onlyFavVod = false
                                categorySelectedExplicitly = false
                                activeCat = null
                                selectedDetailItem = null
                            }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(if (isSeries) "Todas las Series" else "Todas las Películas", color = if (isAll) Color.White else Color(0xFFB8BCC8), fontSize = 11.sp, fontWeight = if (isAll) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                items(cats, key = { it.id }) { cat ->
                    val sel = activeCat?.id == cat.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (sel) OrangeMain.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.04f))
                            .tvControlClick(shape = RoundedCornerShape(10.dp), focusedScale = 1.02f) {
                                onlyFavVod = false
                                categorySelectedExplicitly = true
                                activeCat = cat
                                selectedDetailItem = null
                            }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(cat.name, color = if (sel) Color.White else Color(0xFFB8BCC8), fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (sel) Box(Modifier.size(6.dp).clip(CircleShape).background(OrangeMain))
                    }
                }
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.08f)))
        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 20.dp, vertical = 14.dp)) {
            val detail = selectedDetailItem
            if (detail != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFF14141C))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
                ) {
                    AsyncImage(
                        model = detailBackdrop.ifBlank { detail.icon },
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        alpha = 0.16f
                    )
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF121218).copy(alpha = 0.85f), Color(0xFF0C0C10).copy(alpha = 0.96f)))))
                    Column(Modifier.fillMaxSize().padding(20.dp)) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.10f))
                                .tvControlClick(shape = RoundedCornerShape(10.dp), focusedScale = 1.04f) {
                                    selectedDetailItem = null
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Volver", tint = OrangeMain, modifier = Modifier.size(18.dp))
                            Text("VOLVER AL CATÁLOGO", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.fillMaxWidth()) {
                            AsyncImage(
                                model = detail.icon,
                                contentDescription = detail.name,
                                modifier = Modifier
                                    .width(155.dp)
                                    .height(225.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF1E1E28)),
                                contentScale = ContentScale.Crop
                            )
                            Column(Modifier.weight(1f)) {
                                Text(detailMeta, color = OrangeMain, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                                Spacer(Modifier.height(4.dp))
                                Text(detail.name, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(10.dp))
                                Text("Resumen:", color = Color(0xFF9CA0B0), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(4.dp))
                                Text(detailPlot, color = Color(0xFFE0E2EC), fontSize = 13.sp, maxLines = 5, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(16.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (!isSeries) {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(OrangeMain)
                                                .tvControlClick(shape = RoundedCornerShape(12.dp), focusedScale = 1.05f) {
                                                    onPlayVod("$dns/movie/$user/$pass/${detail.id}.${detail.ext}", detail.name)
                                                }
                                                .padding(horizontal = 22.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(22.dp))
                                            Text("REPRODUCIR PELÍCULA", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black)
                                        }
                                    }
                                    val favKey = if (isSeries) "fav_series_ids" else "fav_vod_ids"
                                    val isItemFav = detail.id in favVodIds
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (isItemFav) OrangeMain.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.10f))
                                            .tvControlClick(shape = RoundedCornerShape(12.dp), focusedScale = 1.05f) {
                                                favVodIds = toggleFavId(prefs, favKey, detail.id)
                                            }
                                            .padding(horizontal = 18.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(if (isItemFav) "★ EN FAVORITOS" else "☆ AGREGAR A FAVORITOS", color = if (isItemFav) OrangeMain else Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                }
                            }
                        }
                        if (isSeries) {
                            Spacer(Modifier.height(14.dp))
                            if (loadingDetail) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = OrangeMain) }
                            } else if (seriesSeasons.isEmpty()) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No hay episodios disponibles.", color = Color.LightGray) }
                            } else {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(seriesSeasons.keys.toList()) { seasonKey ->
                                        val isSeasonSel = selectedSeasonKey == seasonKey
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (isSeasonSel) OrangeMain else Color.White.copy(alpha = 0.08f))
                                                .tvControlClick(shape = RoundedCornerShape(10.dp), focusedScale = 1.04f) { selectedSeasonKey = seasonKey }
                                                .padding(horizontal = 14.dp, vertical = 8.dp)
                                        ) {
                                            Text("Temporada $seasonKey", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                val episodes = seriesSeasons[selectedSeasonKey].orEmpty()
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(3),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    items(episodes) { ep ->
                                        val epId = ep.optString("id")
                                        val epNum = ep.optString("episode_num")
                                        val epTitle = ep.optString("title").ifBlank { "Episodio $epNum" }
                                        val epExt = ep.optString("container_extension", "mp4")
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color.White.copy(alpha = 0.06f))
                                                .tvControlClick(shape = RoundedCornerShape(10.dp), focusedScale = 1.03f) {
                                                    onPlayVod("$dns/series/$user/$pass/$epId.$epExt", "${detail.name} - E$epNum $epTitle")
                                                }
                                                .padding(11.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(Icons.Default.PlayArrow, null, tint = OrangeMain, modifier = Modifier.size(19.dp))
                                            Text("E$epNum · $epTitle", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text((activeCat?.name ?: if (isSeries) "TODAS LAS SERIES" else "TODAS LAS PELÍCULAS").uppercase(), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Presiona OK en cualquier título para ver su resumen y reproducir", color = Color(0xFF9CA0B0), fontSize = 11.sp)
                    }
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Buscar...", fontSize = 12.sp, color = Color.Gray) },
                        singleLine = true,
                        modifier = Modifier.width(210.dp).height(46.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
                val visibleItems = if (categorySelectedExplicitly) items else items.filterNot { item ->
                    isExcludedVodCategory(item.name) ||
                        cats.firstOrNull { it.id == item.categoryId }?.name?.let(::isExcludedVodCategory) == true
                }
                val filtered = (if (onlyFavVod) items.filter { it.id in favVodIds } else visibleItems).filter { it.name.contains(search, ignoreCase = true) }.take(80)
                if (filtered.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("Cargando títulos o sin resultados...", color = Color.Gray, fontSize = 14.sp)
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) {
                        items(filtered) { item ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(CardDark)
                                    .tvControlClick(shape = RoundedCornerShape(14.dp), focusedScale = 1.05f) {
                                        openDetail(item)
                                    }
                            ) {
                                Box(Modifier.fillMaxWidth().height(185.dp).background(Color(0xFF1C1C24))) {
                                    AsyncImage(model = item.icon, contentDescription = item.name, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    Box(
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(8.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color.Black.copy(alpha = 0.72f))
                                            .padding(horizontal = 7.dp, vertical = 3.dp)
                                    ) {
                                        Text(if (isSeries) "SERIE" else "HD", color = OrangeMain, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                }
                                Text(item.name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(user: String, exp: String, days: String, cons: String, serverName: String, accountType: String, onLogout: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("mastv_prefs", Context.MODE_PRIVATE) }
    var pipEnabled by remember { mutableStateOf(prefs.getBoolean("pip_enabled", true)) }
    var parentalVisible by remember { mutableStateOf(!prefs.getBoolean("parental_hidden", false)) }
    var downloadsWifiOnly by remember { mutableStateOf(prefs.getBoolean("downloads_wifi_only", true)) }
    var showDownloads by remember { mutableStateOf(false) }
    var downloadRows by remember { mutableStateOf(emptyList<Pair<String, Long>>()) }
    val today = days == "0" || days.equals("HOY", ignoreCase = true)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(OrangeMain, Color(0xFFFF8800))), RoundedCornerShape(18.dp)).padding(20.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(user, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black)
                        Text(if (accountType == "DEMO") "CUENTA DEMO" else "ACTIVA", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black, modifier = Modifier.background(Color.Black.copy(alpha = 0.25f), RoundedCornerShape(50)).padding(horizontal = 7.dp, vertical = 3.dp).tvFocusAffordance())
                    }
                    Text("Vence: $exp", color = Color.White.copy(0.9f), fontSize = 12.sp)
                    Text("Dispositivos: $cons en uso", color = Color.White.copy(0.9f), fontSize = 12.sp)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (today) "HOY" else days, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
                    Text(if (today) "vence" else "días", color = Color.White, fontSize = 12.sp)
                }
            }
        }
        item { Text("APLICACIÓN", color = Color.Gray, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        item {
            TvSettingsAction("Verificar actualizaciones") {}
            TvSettingsAction("Actualizar listas de contenido") {}
        }
        item { Text("DESCARGAS E HISTORIAL", color = Color.Gray, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        item {
            TvSettingsAction("Mis descargas") {
                downloadRows = queryTvDownloadRows(ctx)
                showDownloads = true
            }
            Row(
                Modifier.fillMaxWidth().padding(12.dp).tvFocusAffordance(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Descargar solo con WiFi", color = Color.White, fontWeight = FontWeight.Bold)
                    Text("Con datos móviles, la descarga espera al WiFi", color = Color.Gray, fontSize = 11.sp)
                }
                Switch(
                    checked = downloadsWifiOnly,
                    onCheckedChange = {
                        downloadsWifiOnly = it
                        prefs.edit().putBoolean("downloads_wifi_only", it).apply()
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = OrangeMain),
                )
            }
            TvSettingsAction("Borrar historial") {}
        }
        item { Text("REPRODUCTOR", color = Color.Gray, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        item {
            TvSettingsAction("Directo: Auto · Exo · MPV") {}
            TvSettingsAction("Directo · Nativo / HW/SW") {}
            TvSettingsAction("Cine: Auto · Exo · MPV") {}
            TvSettingsAction("Cine · Nativo / HW/SW") {}
            TvSettingsAction("Series: Auto · Exo · MPV") {}
            TvSettingsAction("Series · Nativo / HW/SW") {}
            Row(Modifier.fillMaxWidth().padding(12.dp).tvFocusAffordance(), verticalAlignment = Alignment.CenterVertically) {
                Text("Ventana flotante (PiP)", color = Color.White, modifier = Modifier.weight(1f))
                Switch(checked = pipEnabled, onCheckedChange = { pipEnabled = it; prefs.edit().putBoolean("pip_enabled", it).apply() })
            }
        }
        item { Text("CUENTA", color = Color.Gray, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        item {
            TvSettingsAction("Información del usuario") {}
            Row(Modifier.fillMaxWidth().padding(12.dp).tvFocusAffordance(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Control parental", color = Color.White)
                    Text(if (parentalVisible) "Visible" else "Oculto", color = Color.Gray, fontSize = 11.sp)
                }
                Switch(checked = parentalVisible, onCheckedChange = { parentalVisible = it; prefs.edit().putBoolean("parental_hidden", !it).apply() })
            }
            TvSettingsAction("Limpiar Caché") {}
        }
        item {
            Button(onClick = onLogout, colors = ButtonDefaults.buttonColors(containerColor = OrangeMain), modifier = Modifier.fillMaxWidth().height(50.dp).tvFocusAffordance(), shape = RoundedCornerShape(12.dp)) { Text("CERRAR SESIÓN", color = Color.White, fontWeight = FontWeight.Black) }
        }
    }
    if (showDownloads) {
        val usedBytes = downloadRows.sumOf { it.second.coerceAtLeast(0L) }
        val freeBytes = StatFs(ctx.filesDir.path).availableBytes
        AlertDialog(
            onDismissRequest = { showDownloads = false },
            title = { Text("Mis descargas") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Descargas: ${formatTvBytes(usedBytes)} · Libre: ${String.format(Locale.US, "%.1f GB", freeBytes / 1024.0 / 1024.0 / 1024.0)}",
                        color = Color.Gray,
                        fontSize = 12.sp,
                    )
                    if (downloadRows.isEmpty()) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(Modifier.size(56.dp).background(CardDark, CircleShape), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Download, contentDescription = null, tint = OrangeMain)
                            }
                            Text(
                                "Todavía no descargaste nada. En una película toca 'Descargar', o la flecha al lado de cada capítulo.",
                                color = Color.White,
                                fontSize = 12.sp,
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            downloadRows.forEach { (title, bytes) ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Download, contentDescription = null, tint = OrangeMain)
                                    Text(title, color = Color.White, modifier = Modifier.weight(1f).padding(horizontal = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(formatTvBytes(bytes), color = Color.Gray, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDownloads = false }) { Text("Cerrar", color = OrangeMain) }
            },
            containerColor = CardDark,
        )
    }
}

private fun queryTvDownloadRows(context: Context): List<Pair<String, Long>> {
    val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    return manager.query(DownloadManager.Query()).use { cursor ->
        buildList {
            val titleColumn = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)
            val downloadedColumn = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            while (cursor.moveToNext()) {
                add(cursor.getString(titleColumn).orEmpty() to cursor.getLong(downloadedColumn))
            }
        }
    }
}

private fun formatTvBytes(bytes: Long): String =
    if (bytes >= 1024 * 1024) String.format(Locale.US, "%.1f MB", bytes / 1024f / 1024f)
    else String.format(Locale.US, "%d KB", (bytes.coerceAtLeast(0L) + 1023L) / 1024L)

@Composable
private fun TvSettingsAction(title: String, onClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardDark),
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).tvFocusAffordance().clickable(onClick = onClick),
    ) {
        Text(title, color = Color.White, modifier = Modifier.padding(14.dp), fontWeight = FontWeight.Bold)
    }
}
