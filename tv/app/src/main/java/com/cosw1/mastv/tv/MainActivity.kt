package com.cosw1.mastv.tv

import androidx.compose.animation.scaleIn

import android.app.Activity
import android.app.DownloadManager
import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.StatFs
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.util.Log
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.TrackSelectionDialogBuilder
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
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
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.URL
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.roundToInt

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
private data class SavedAccount(
    val serverName: String,
    val serverUrl: String,
    val username: String,
    val password: String,
    val expDateMillis: Long?,
)

private enum class LoginErrorType { EXPIRED, OFFLINE, CREDENTIALS, SERVER }
private data class LoginBannerError(val message: String, val type: LoginErrorType)
private class HttpStatusException(val statusCode: Int) : IOException()
private class InvalidPlayerResponseException : IOException()
private class NoInternetException : IOException()

private const val SAVED_ACCOUNTS_KEY = "saved_accounts_json"

private fun parseXtreamExpirationMillis(raw: String?): Long? {
    val value = raw?.trim()?.takeUnless { it.isEmpty() || it.equals("null", ignoreCase = true) } ?: return null
    val seconds = value.toLongOrNull()
    if (seconds != null) {
        if (seconds == 0L) return null
        return try {
            Math.multiplyExact(seconds, 1000L)
        } catch (_: ArithmeticException) {
            throw InvalidPlayerResponseException()
        }
    }
    listOf(
        "dd/MM/yyyy HH:mm",
        "dd/MM/yyyy",
        "dd-MM-yyyy HH:mm",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
    ).forEach { pattern ->
        val position = ParsePosition(0)
        val parsed = SimpleDateFormat(pattern, Locale.getDefault()).apply { isLenient = false }
            .parse(value, position)
        if (parsed != null && position.index == value.length) return parsed.time
    }
    throw InvalidPlayerResponseException()
}

private fun formatExpiration(millis: Long): String =
    SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(millis))

private fun loginBannerError(error: Throwable, authenticationRequest: Boolean = false): LoginBannerError {
    val causes = generateSequence(error) { it.cause }.toList()
    val status = causes.filterIsInstance<HttpStatusException>().firstOrNull()?.statusCode
    return when {
        status == 401 || status == 403 || (authenticationRequest && status == 404) -> LoginBannerError(
            "Usuario o contraseña incorrectos. Revisa tus datos e intenta nuevamente.",
            LoginErrorType.CREDENTIALS,
        )
        (status?.let { it in 500..599 } == true) || causes.any { it is SocketTimeoutException } ->
            LoginBannerError("El servidor no responde en este momento. Intenta más tarde.", LoginErrorType.SERVER)
        causes.any { it is NoInternetException || it is UnknownHostException || it is ConnectException || it is NoRouteToHostException } ->
            LoginBannerError(
                "Sin conexión a internet. Verifica tu Wi-Fi o datos móviles e intenta de nuevo.",
                LoginErrorType.OFFLINE,
            )
        else -> LoginBannerError("El servidor no responde en este momento. Intenta más tarde.", LoginErrorType.SERVER)
    }
}

private fun hasInternetConnection(context: Context): Boolean {
    val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val network = connectivity.activeNetwork ?: return false
    val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}

private fun loadSavedAccounts(prefs: android.content.SharedPreferences): List<SavedAccount> =
    try {
        val array = JSONArray(prefs.getString(SAVED_ACCOUNTS_KEY, "[]").orEmpty())
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            SavedAccount(
                serverName = item.optString("serverName"),
                serverUrl = item.optString("serverUrl"),
                username = item.optString("username"),
                password = item.optString("password"),
                expDateMillis = item.optLong("expDateMillis").takeIf { item.has("expDateMillis") && !item.isNull("expDateMillis") },
            ).takeIf { it.serverUrl.isNotBlank() && it.username.isNotBlank() }
        }
    } catch (_: JSONException) {
        Log.w("MASTV", "Ignoring malformed saved-account JSON")
        emptyList()
    }

private fun persistSavedAccounts(prefs: android.content.SharedPreferences, accounts: List<SavedAccount>) {
    val array = JSONArray()
    accounts.forEach { account ->
        array.put(JSONObject().apply {
            put("serverName", account.serverName)
            put("serverUrl", account.serverUrl)
            put("username", account.username)
            put("password", account.password)
            put("expDateMillis", account.expDateMillis ?: JSONObject.NULL)
        })
    }
    prefs.edit().putString(SAVED_ACCOUNTS_KEY, array.toString()).apply()
}

@Composable
private fun LoginErrorBanner(error: LoginBannerError?) {
    AnimatedVisibility(
        visible = error != null,
        enter = slideInVertically(
            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
            initialOffsetY = { it / 3 },
        ) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it / 3 }) + fadeOut(),
    ) {
        error?.let { banner ->
            val icon = when (banner.type) {
                LoginErrorType.EXPIRED -> Icons.Default.EventBusy
                LoginErrorType.OFFLINE -> Icons.Default.WifiOff
                LoginErrorType.CREDENTIALS -> Icons.Default.Lock
                LoginErrorType.SERVER -> Icons.Default.ErrorOutline
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = Color(0x33FF3B30),
                contentColor = Color.White,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Color(0xFFFF5500)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(icon, contentDescription = null, tint = Color(0xFFFF7043))
                    Spacer(Modifier.width(10.dp))
                    Text(banner.message, color = Color.White, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun SavedAccountsSection(
    accounts: List<SavedAccount>,
    onSelect: (SavedAccount) -> Unit,
    onDelete: (SavedAccount) -> Unit,
    onAdd: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().animateContentSize(),
        horizontalAlignment = Alignment.Start,
    ) {
        Text("Cuentas guardadas", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(Modifier.height(10.dp))
        if (accounts.isEmpty()) {
            AddAccountCard(onClick = onAdd)
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
            ) {
                items(accounts, key = { "${it.serverUrl}|${it.username}" }) { account ->
                    val active = account.expDateMillis == null || account.expDateMillis > System.currentTimeMillis()
                    Card(
                        modifier = Modifier.width(190.dp).height(116.dp).clickable { onSelect(account) },
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF191919)),
                        border = BorderStroke(1.dp, Color(0xFF393939)),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize().padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box {
                                Box(
                                    modifier = Modifier.size(42.dp).clip(CircleShape).background(Color(0xFF292929)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Default.Person, contentDescription = null, tint = OrangeMain)
                                }
                                Box(
                                    modifier = Modifier.align(Alignment.BottomEnd).size(11.dp)
                                        .background(if (active) Color(0xFF00E676) else Color(0xFFFF3B30), CircleShape)
                                        .border(1.dp, Color(0xFF191919), CircleShape),
                                )
                            }
                            Spacer(Modifier.width(9.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Cuenta", color = Color.LightGray, fontSize = 10.sp)
                                AnimatedContent(
                                    targetState = account.username,
                                    transitionSpec = {
                                        (fadeIn() + slideInVertically { it / 8 }) togetherWith fadeOut()
                                    },
                                    label = "saved-account-user",
                                ) { value ->
                                    Text(value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
                                }
                                Spacer(Modifier.height(5.dp))
                                Text(account.serverName, color = OrangeMain, fontSize = 10.sp, maxLines = 1)
                            }
                            IconButton(
                                onClick = { onDelete(account) },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Eliminar cuenta", tint = Color.LightGray, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                item { AddAccountCard(onClick = onAdd) }
            }
        }
    }
}

@Composable
private fun AddAccountCard(onClick: () -> Unit) {
    Box(
        modifier = Modifier.width(190.dp).height(116.dp).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) {
            drawRoundRect(
                color = OrangeMain,
                cornerRadius = CornerRadius(14.dp.toPx()),
                style = Stroke(
                    width = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 5.dp.toPx())),
                ),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Add, contentDescription = null, tint = OrangeMain)
            Spacer(Modifier.height(4.dp))
            Text("+ Agregar otra cuenta", color = Color.White, fontSize = 12.sp)
        }
    }
}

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
        setRequestProperty(
            "User-Agent",
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
        )
        connectTimeout = timeoutMs
        readTimeout = timeoutMs
    }
    try {
        if (conn.responseCode !in 200..299) throw HttpStatusException(conn.responseCode)
        conn.inputStream.bufferedReader().use { it.readText() }
    } finally {
        conn.disconnect()
    }
}

suspend fun drainResponse(urlStr: String, timeoutMs: Int = 12000) = withContext(Dispatchers.IO) {
    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
        setRequestProperty("User-Agent", "IPTVSmartersPlayer/1.0")
        connectTimeout = timeoutMs
        readTimeout = timeoutMs
    }
    try {
        if (conn.responseCode !in 200..299) throw HttpStatusException(conn.responseCode)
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
    var loginBusy by remember { mutableStateOf(false) }
    var loginError by remember { mutableStateOf<LoginBannerError?>(null) }
    var savedAccounts by remember { mutableStateOf(loadSavedAccounts(prefs)) }
    var expText by remember { mutableStateOf("--/--/----") }
    var accountType by remember { mutableStateOf("PREMIUM") }
    var expiresToday by remember { mutableStateOf(false) }
    var daysLeft by remember { mutableStateOf("--") }
    var consText by remember { mutableStateOf("0/1") }
    var showAccountDialog by remember { mutableStateOf(false) }
    var accountDialogSeconds by remember { mutableIntStateOf(8) }
    var syncMessage by remember { mutableStateOf("Descargando categorías...") }
    var currentTab by remember { mutableIntStateOf(0) }
    var m3uMap by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var fullscreenVideo by remember { mutableStateOf<Pair<String, String>?>(null) }
    var selectedLiveChannel by remember { mutableStateOf<StreamItem?>(null) }
    var fullscreenLive by remember { mutableStateOf(false) }
    var activeLiveUrl by remember { mutableStateOf<String?>(null) }
    var activeLiveMimeType by remember { mutableStateOf<String?>(null) }
    var liveFallbackAttempted by remember { mutableStateOf(false) }
    var livePlaybackBuffering by remember { mutableStateOf(false) }
    var livePlaybackError by remember { mutableStateOf<String?>(null) }
    val apiCache = remember { SessionApiCache() }

    val liveHttpDataSourceFactory = remember {
        DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent("IPTVSmartersPlayer")
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(15000)
    }
    val exoPlayer = remember {
        ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(DefaultMediaSourceFactory(liveHttpDataSourceFactory))
            .build()
            .apply { playWhenReady = true }
    }
    fun prepareLiveSource(url: String, mimeType: String) {
        val mediaItem = MediaItem.Builder().setUri(url).setMimeType(mimeType).build()
        val mediaSource = if (mimeType == MimeTypes.APPLICATION_M3U8) {
            HlsMediaSource.Factory(liveHttpDataSourceFactory).createMediaSource(mediaItem)
        } else {
            ProgressiveMediaSource.Factory(liveHttpDataSourceFactory).createMediaSource(mediaItem)
        }
        exoPlayer.setMediaSource(mediaSource)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }
    DisposableEffect(Unit) { onDispose { exoPlayer.release() } }
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (mediaItem?.localConfiguration?.uri?.toString() != activeLiveUrl) {
                    activeLiveUrl = null
                    livePlaybackBuffering = false
                    livePlaybackError = null
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                livePlaybackBuffering = activeLiveUrl != null && playbackState == Player.STATE_BUFFERING
            }

            override fun onPlayerError(error: PlaybackException) {
                val url = activeLiveUrl ?: return
                val fallbackUrl = when {
                    url.contains(Regex("""(?i)\.m3u8(?=[?#]|$)""")) ->
                        url.replace(Regex("""(?i)\.m3u8(?=[?#]|$)"""), ".ts")
                    url.contains(Regex("""(?i)\.ts(?=[?#]|$)""")) ->
                        url.replace(Regex("""(?i)\.ts(?=[?#]|$)"""), ".m3u8")
                    else -> null
                }
                if (fallbackUrl != null && !liveFallbackAttempted) {
                    liveFallbackAttempted = true
                    activeLiveUrl = fallbackUrl
                    val mimeType = if (fallbackUrl.contains(Regex("""(?i)\.m3u8(?=[?#]|$)"""))) {
                        MimeTypes.APPLICATION_M3U8
                    } else MimeTypes.VIDEO_MP2T
                    activeLiveMimeType = mimeType
                    livePlaybackBuffering = true
                    prepareLiveSource(fallbackUrl, mimeType)
                } else {
                    livePlaybackBuffering = false
                    livePlaybackError = "No se pudo reproducir este canal. Puede estar caído o usar un formato no compatible."
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }
    fun playUrl(url: String, isLive: Boolean = false) {
        activeLiveUrl = url.takeIf { isLive }
        liveFallbackAttempted = false
        livePlaybackError = null
        livePlaybackBuffering = isLive
        val mimeType = if (isLive) {
            if (url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)) {
                MimeTypes.APPLICATION_M3U8
            } else {
                MimeTypes.VIDEO_MP2T
            }
        } else {
            null
        }
        activeLiveMimeType = mimeType
        val mediaItem = MediaItem.Builder().setUri(url).apply {
            mimeType?.let { setMimeType(it) }
        }.build()
        if (isLive && mimeType != null) {
            prepareLiveSource(url, mimeType)
        } else {
            exoPlayer.setMediaItem(mediaItem)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }
    }

    fun applyAccountInfo(info: JSONObject, expirationMillis: Long?) {
        consText = "${info.optString("active_cons", "0")}/${info.optString("max_connections", "1")}"
        accountType = if (info.optString("is_trial") == "1") "DEMO" else "PREMIUM"
        if (expirationMillis != null) {
            val expiration = Date(expirationMillis)
            expText = formatExpiration(expirationMillis)
            expiresToday = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(expiration) ==
                SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())
            daysLeft = maxOf(0, ((expirationMillis - System.currentTimeMillis()) / 86400000L)).toString()
        } else {
            expText = "Ilimitado"
            expiresToday = false
            daysLeft = "∞"
        }
    }

    fun rememberAccount(server: ServerOption, user: String, pass: String, expirationMillis: Long?) {
        val account = SavedAccount(server.name, server.url, user, pass, expirationMillis)
        savedAccounts = (savedAccounts.filterNot { it.serverUrl == server.url && it.username == user } + account)
        persistSavedAccounts(prefs, savedAccounts)
        prefs.edit()
            .putString("user", user)
            .putString("pass", pass)
            .putString("server_url", server.url)
            .apply()
    }

    suspend fun authenticateAndLogin(server: ServerOption, rawUser: String, rawPass: String) {
        loginBusy = true
        loginError = null
        syncMessage = "Validando conexión..."
        val cleanUser = rawUser.trim()
        val cleanPass = rawPass.trim()
        var authenticating = true
        try {
            if (!hasInternetConnection(ctx)) throw NoInternetException()
            val authUrl = Uri.parse("${server.url}/player_api.php").buildUpon()
                .appendQueryParameter("username", cleanUser)
                .appendQueryParameter("password", cleanPass)
                .build().toString()
            val response = fetchText(authUrl)
            authenticating = false
            val info = JSONObject(response).optJSONObject("user_info") ?: throw InvalidPlayerResponseException()
            if (info.optInt("auth") != 1) {
                loginError = LoginBannerError(
                    "Usuario o contraseña incorrectos. Revisa tus datos e intenta nuevamente.",
                    LoginErrorType.CREDENTIALS,
                )
                return
            }
            if (!info.optString("status").equals("Active", ignoreCase = true)) {
                loginError = LoginBannerError(
                    "La cuenta no está activa. Revisa el estado de tu suscripción con tu proveedor.",
                    LoginErrorType.SERVER,
                )
                return
            }
            val expirationMillis = parseXtreamExpirationMillis(info.opt("exp_date")?.toString())
            if (expirationMillis != null && expirationMillis < System.currentTimeMillis()) {
                loginError = LoginBannerError(
                    "Tu cuenta venció el ${formatExpiration(expirationMillis)}. Renueva tu suscripción para continuar.",
                    LoginErrorType.EXPIRED,
                )
                return
            }

            applyAccountInfo(info, expirationMillis)
            suspend fun sync(action: String) {
                val url = Uri.parse("${server.url}/player_api.php").buildUpon()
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

            rememberAccount(server, cleanUser, cleanPass, expirationMillis)
            selectedServer = server
            username = cleanUser
            password = cleanPass
            loggedIn = true
            showAccountDialog = true
            scope.launch {
                try {
                    val m3u = fetchText("${server.url}/playlist/$cleanUser/$cleanPass/m3u")
                    val map = mutableMapOf<String, String>()
                    var last = ""
                    m3u.lineSequence().forEach { line ->
                        val value = line.trim()
                        if (value.startsWith("#EXTINF")) {
                            last = value.substringAfterLast(",").trim().lowercase()
                        } else if (value.startsWith("http") && last.isNotEmpty()) {
                            map[last] = value
                            last = ""
                        }
                    }
                    m3uMap = map
                } catch (_: Exception) {
                    // The optional playlist does not gate an authenticated Xtream session.
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            loginError = loginBannerError(error, authenticationRequest = authenticating)
        } finally {
            loginBusy = false
        }
    }

    LaunchedEffect(Unit) {
        if (username.isNotBlank() && password.isNotBlank()) {
            try {
                if (!hasInternetConnection(ctx)) throw NoInternetException()
                val response = fetchText(
                    Uri.parse("${selectedServer.url}/player_api.php").buildUpon()
                        .appendQueryParameter("username", username.trim())
                        .appendQueryParameter("password", password.trim())
                        .build().toString(),
                    5000,
                )
                val info = JSONObject(response).optJSONObject("user_info") ?: throw InvalidPlayerResponseException()
                if (info.optInt("auth") != 1) {
                    loginError = LoginBannerError(
                        "Usuario o contraseña incorrectos. Revisa tus datos e intenta nuevamente.",
                        LoginErrorType.CREDENTIALS,
                    )
                } else if (!info.optString("status").equals("Active", ignoreCase = true)) {
                    loginError = LoginBannerError(
                        "La cuenta no está activa. Revisa el estado de tu suscripción con tu proveedor.",
                        LoginErrorType.SERVER,
                    )
                } else {
                    val expirationMillis = parseXtreamExpirationMillis(info.opt("exp_date")?.toString())
                    if (expirationMillis != null && expirationMillis < System.currentTimeMillis()) {
                        loginError = LoginBannerError(
                            "Tu cuenta venció el ${formatExpiration(expirationMillis)}. Renueva tu suscripción para continuar.",
                            LoginErrorType.EXPIRED,
                        )
                    } else {
                        applyAccountInfo(info, expirationMillis)
                        rememberAccount(selectedServer, username.trim(), password.trim(), expirationMillis)
                        loggedIn = true
                        showAccountDialog = true
                    }
                }
            } catch (error: Exception) {
                loginError = loginBannerError(error, authenticationRequest = true)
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
        var showPass by remember { mutableStateOf(false) }
        var expandedSrv by remember { mutableStateOf(false) }
        var formTransition by remember { mutableIntStateOf(0) }
        val accountShake = remember { Animatable(0f) }
        val passwordShake = remember { Animatable(0f) }
        LaunchedEffect(loginError) {
            if (loginError != null) {
                repeat(2) {
                    accountShake.animateTo(9f, spring())
                    accountShake.animateTo(-9f, spring())
                    accountShake.animateTo(0f, spring())
                    passwordShake.animateTo(9f, spring())
                    passwordShake.animateTo(-9f, spring())
                    passwordShake.animateTo(0f, spring())
                }
            }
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
                        Box(
                            Modifier
                                .background(OrangeMain, RoundedCornerShape(16.dp))
                                .padding(horizontal = 22.dp, vertical = 10.dp)
                        ) {
                            Text(
                                "MASTV",
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Black,
                                fontStyle = FontStyle.Italic,
                                color = Color.White
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "SMART TV",
                            color = OrangeMain,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "Entretenimiento sin límites en tu televisor",
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Navega con tu control remoto por canales en vivo, deportes y estrenos.",
                        color = Color(0xFFB8BCC8),
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(20.dp))
                    SavedAccountsSection(
                        accounts = savedAccounts,
                        onSelect = { account ->
                            val server = ServerOption(account.serverName, account.serverUrl)
                            selectedServer = server
                            username = account.username
                            password = account.password
                            formTransition++
                            loginError = null
                            if (account.expDateMillis != null && account.expDateMillis < System.currentTimeMillis()) {
                                loginError = LoginBannerError(
                                    "Tu cuenta venció el ${formatExpiration(account.expDateMillis)}. Renueva tu suscripción para continuar.",
                                    LoginErrorType.EXPIRED
                                )
                            } else {
                                scope.launch { authenticateAndLogin(server, account.username, account.password) }
                            }
                        },
                        onDelete = { account ->
                            savedAccounts = savedAccounts.filterNot { it.serverUrl == account.serverUrl && it.username == account.username }
                            persistSavedAccounts(prefs, savedAccounts)
                            if (prefs.getString("server_url", null) == account.serverUrl &&
                                prefs.getString("user", null) == account.username
                            ) {
                                prefs.edit().remove("user").remove("pass").remove("server_url").apply()
                                restoringSession = false
                            }
                        },
                        onAdd = {
                            username = ""
                            password = ""
                            formTransition++
                            loginError = null
                        }
                    )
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
                    Text(
                        "Acceso a tu cuenta",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { expandedSrv = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .tvFocusAffordance(shape = RoundedCornerShape(12.dp), focusedScale = 1.03f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, OrangeMain)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Servidor: ${selectedServer.name}", color = Color.White, fontWeight = FontWeight.Bold)
                                Icon(Icons.Default.ArrowDropDown, null, tint = OrangeMain)
                            }
                        }
                        DropdownMenu(
                            expanded = expandedSrv,
                            onDismissRequest = { expandedSrv = false },
                            modifier = Modifier.background(CardDark)
                        ) {
                            servers.forEach { srv ->
                                DropdownMenuItem(
                                    text = { Text(srv.name, color = Color.White) },
                                    modifier = Modifier.tvFocusAffordance(),
                                    onClick = {
                                        selectedServer = srv
                                        prefs.edit().putString("server_url", srv.url).apply()
                                        expandedSrv = false
                                    }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    AnimatedContent(
                        targetState = formTransition,
                        transitionSpec = { (fadeIn() + slideInVertically { it / 10 }) togetherWith fadeOut() },
                        label = "login-form-transition"
                    ) {
                        Column {
                            OutlinedTextField(
                                value = username,
                                onValueChange = { username = it },
                                label = { Text("Cuenta") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .offset { IntOffset(accountShake.value.roundToInt(), 0) },
                                shape = RoundedCornerShape(12.dp)
                            )
                            Spacer(Modifier.height(12.dp))
                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                label = { Text("Contraseña") },
                                singleLine = true,
                                visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(
                                        onClick = { showPass = !showPass },
                                        modifier = Modifier.tvFocusAffordance(shape = CircleShape)
                                    ) {
                                        Icon(if (showPass) Icons.Default.VisibilityOff else Icons.Default.Visibility, null)
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .offset { IntOffset(passwordShake.value.roundToInt(), 0) },
                                shape = RoundedCornerShape(12.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    LoginErrorBanner(loginError)
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = { scope.launch { authenticateAndLogin(selectedServer, username, password) } },
                        enabled = !loginBusy && username.isNotBlank() && password.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = OrangeMain),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .tvFocusAffordance(shape = RoundedCornerShape(12.dp), focusedScale = 1.04f)
                    ) {
                        AnimatedContent(targetState = loginBusy, label = "login-button-content") { busy ->
                            if (busy) {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                            } else {
                                Text("Iniciar Sesión", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color.White)
                            }
                        }
                    }
                    if (loginBusy) {
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = OrangeMain,
                            trackColor = Color(0xFF292929)
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(syncMessage, color = Color.LightGray, fontSize = 12.sp)
                    }
                }
            }
        }
        return
    }

        Row(Modifier.fillMaxSize().background(BgDark)) {
            if (!(currentTab == 1 && fullscreenLive)) {
                val navs = listOf(
                    "INICIO" to Icons.Default.Home,
                    "VIVO" to Icons.Default.Tv,
                    "PARTIDOS" to Icons.Default.EmojiEvents,
                    "DRAMABOX" to Icons.Default.Movie,
                    "AJUSTES" to Icons.Default.Settings
                )
                Column(
                    modifier = Modifier
                        .width(185.dp)
                        .fillMaxHeight()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xFF141418), Color(0xFF0A0A0D))
                            )
                        )
                        .padding(vertical = 22.dp, horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, bottom = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "MAS",
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "TV",
                            color = OrangeMain,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    navs.forEachIndexed { idx, p ->
                        val isSelected = currentTab == idx
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isSelected) OrangeMain.copy(alpha = 0.22f)
                                    else Color.White.copy(alpha = 0.04f)
                                )
                                .tvControlClick(shape = RoundedCornerShape(12.dp), focusedScale = 1.04f) {
                                    if (idx != 1) {
                                        exoPlayer.pause()
                                        selectedLiveChannel = null
                                        fullscreenLive = false
                                    }
                                    currentTab = idx
                                }
                                .padding(horizontal = 14.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = p.second,
                                contentDescription = p.first,
                                tint = if (isSelected) OrangeMain else Color(0xFFB8BCC8),
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = p.first,
                                color = if (isSelected) Color.White else Color(0xFFB8BCC8),
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(Color.White.copy(alpha = 0.08f))
                )
            }
            Box(Modifier.weight(1f).fillMaxHeight().background(BgDark)) {
            when (currentTab) {
                0 -> VodHomeScreen(selectedServer.url, username, password, false, apiCache) { u, t -> fullscreenVideo = u to t; playUrl(u) }
                1 -> LiveTvScreen(
                    selectedServer.url,
                    username,
                    password,
                    m3uMap,
                    exoPlayer,
                    apiCache,
                    initialChannel = selectedLiveChannel,
                    onPlay = { playUrl(it, isLive = true) },
                    isBuffering = livePlaybackBuffering,
                    playbackError = livePlaybackError,
                    onFullscreenChanged = { fullscreenLive = it },
                    onEnterPip = {
                        try {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && exoPlayer.currentMediaItem != null) {
                                (ctx as? Activity)?.enterPictureInPictureMode(
                                    PictureInPictureParams.Builder()
                                        .setAspectRatio(Rational(16, 9))
                                        .build(),
                                )
                            }
                        } catch (_: IllegalArgumentException) {
                            fullscreenLive = false
                        } catch (_: IllegalStateException) {
                            fullscreenLive = false
                        }
                    },
                )
                2 -> SportsScreen(selectedServer.url, username, password, apiCache, prefs) { channel ->
                    selectedLiveChannel = channel
                    currentTab = 1
                    playUrl(m3uMap[channel.name.trim().lowercase(Locale.ROOT)] ?: "${selectedServer.url}/live/$username/$password/${channel.id}.m3u8", isLive = true)
                }
                3 -> VodHomeScreen(selectedServer.url, username, password, true, apiCache) { u, t -> fullscreenVideo = u to t; playUrl(u) }
                4 -> SettingsScreen(username, expText, daysLeft, consText, selectedServer.name, accountType) {
                    exoPlayer.stop()
                    apiCache.clear()
                    prefs.edit().remove("user").remove("pass").apply()
                    loggedIn = false
                }
            }
        }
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
    initialChannel: StreamItem?,
    onPlay: (String) -> Unit,
    isBuffering: Boolean,
    playbackError: String?,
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

    LaunchedEffect(activeCat) {
        val c = activeCat ?: return@LaunchedEffect
        try {
            val arr = JSONArray(apiCache.fetch("$dns/player_api.php?username=$user&password=$pass&action=get_live_streams&category_id=${c.id}", 5000))
            channels = (0 until arr.length()).map {
                val item = arr.getJSONObject(it)
                StreamItem(item.getString("stream_id"), item.getString("name"), item.optString("stream_icon", ""), categoryId = c.id)
            }
        } catch (_: Exception) {}
    }

    if (fullscreen) {
        Box(
            Modifier.fillMaxSize().background(Color.Black).pointerInput(fullscreen) {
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
            LivePlaybackStatus(isBuffering, playbackError, Modifier.fillMaxSize())
            if (controlsVisible) {
            Text(
                activeCh?.name ?: "MASTV EN VIVO",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                    .background(Color.Black.copy(0.6f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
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

    Column(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)
                .pointerInput(fullscreen) { detectTapGestures { showLiveControls() } },
        ) {
            if (activeCh == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "Selecciona un canal",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            } else {
                LivePlayerSurface(player, resizeMode, Modifier.fillMaxSize())
            }
            LivePlaybackStatus(isBuffering, playbackError, Modifier.fillMaxSize())
            if (controlsVisible) {
            Text(activeCh?.name ?: "MASTV EN VIVO", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(10.dp).background(Color.Black.copy(0.6f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp))
            Row(
                Modifier.align(Alignment.TopEnd).padding(6.dp)
                    .background(Color.Black.copy(0.68f), RoundedCornerShape(10.dp)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { showLiveControls(); onEnterPip() }, modifier = Modifier.size(42.dp)) {
                    Icon(Icons.Default.PictureInPictureAlt, "Imagen en imagen", tint = Color.White)
                }
                IconButton(onClick = { showLiveControls(); changeAspectRatio() }, modifier = Modifier.size(42.dp)) {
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
                Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)
                    .background(Color.Black.copy(0.68f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("● EN VIVO", color = OrangeMain, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            AspectModeLabel(aspectLabel)
            }
        }
        Row(Modifier.fillMaxWidth().background(Color(0xFF121212)).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${activeCat?.name ?: "CANALES"} >", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Buscar canal...", fontSize = 11.sp) },
                leadingIcon = { Icon(Icons.Default.Search, "Buscar", tint = Color.Gray) },
                singleLine = true,
                modifier = Modifier.width(175.dp).height(56.dp),
            )
        }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(0.36f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Brush.verticalGradient(listOf(Color(0xFF14141A), Color(0xFF0C0C10))))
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
                                    .padding(horizontal = 10.dp, vertical = 11.dp),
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

                val filtered = channels.filter { it.name.contains(search, ignoreCase = true) }
                Column(
                    modifier = Modifier
                        .weight(0.64f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF121217))
                        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = (activeCat?.name ?: "CANALES EN VIVO").uppercase(),
                        color = Color(0xFF8E92A4),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 6.dp, bottom = 8.dp)
                    )
                    AnimatedContent(
                        targetState = Pair(activeCat?.id, search),
                        transitionSpec = { (fadeIn(tween(220)) + slideInVertically { it / 16 }) togetherWith fadeOut(tween(150)) },
                        label = "live-channels-transition",
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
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
                                        .padding(horizontal = 10.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${idx + 1}",
                                        color = if (sel) OrangeMain else Color.Gray,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.width(26.dp)
                                    )
                                    AsyncImage(
                                        model = ch.icon,
                                        contentDescription = null,
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.White)
                                            .padding(3.dp),
                                        contentScale = ContentScale.Fit
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = ch.name,
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (sel) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(OrangeMain)
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text("EN VIVO", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
@Composable
private fun BoxScope.LivePlaybackStatus(
    isBuffering: Boolean,
    error: String?,
    modifier: Modifier = Modifier,
) {
    if (isBuffering || error != null) {
        Column(
            modifier = modifier,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (isBuffering) CircularProgressIndicator(color = OrangeMain)
            Text(
                error ?: "Conectando con el canal…",
                color = Color.White,
                fontSize = 13.sp,
                modifier = Modifier.padding(12.dp)
                    .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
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
fun VodHomeScreen(dns: String, user: String, pass: String, isDramaOnly: Boolean, apiCache: SessionApiCache, onPlayVod: (String, String) -> Unit) {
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

    var selectedSeriesItem by remember { mutableStateOf<StreamItem?>(null) }
    var seriesSeasons by remember { mutableStateOf<Map<String, List<JSONObject>>>(emptyMap()) }
    var selectedSeasonKey by remember { mutableStateOf<String?>(null) }
    var loadingSeriesInfo by remember { mutableStateOf(false) }
    val vodScope = rememberCoroutineScope()

    BackHandler(enabled = selectedSeriesItem != null) {
        selectedSeriesItem = null
        seriesSeasons = emptyMap()
        selectedSeasonKey = null
    }

    fun openVodOrSeries(item: StreamItem) {
        if (!isSeries) {
            onPlayVod("$dns/movie/$user/$pass/${item.id}.${item.ext}", item.name)
        } else {
            selectedSeriesItem = item
            loadingSeriesInfo = true
            seriesSeasons = emptyMap()
            selectedSeasonKey = null
            vodScope.launch {
                try {
                    val raw = apiCache.fetch("$dns/player_api.php?username=$user&password=$pass&action=get_series_info&series_id=${item.id}", 5000)
                    val obj = JSONObject(raw)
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
                } catch (_: Exception) {
                } finally {
                    loadingSeriesInfo = false
                }
            }
        }
    }

    Row(Modifier.fillMaxSize().background(BgDark)) {
        Column(
            modifier = Modifier
                .width(235.dp)
                .fillMaxHeight()
                .background(Brush.verticalGradient(listOf(Color(0xFF14141A), Color(0xFF0C0C10))))
                .padding(horizontal = 14.dp, vertical = 18.dp)
        ) {
            Text(
                text = if (isDramaOnly) "DRAMABOX" else "CATÁLOGO",
                color = OrangeMain,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(start = 6.dp, bottom = 10.dp)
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
                                    selectedSeriesItem = null
                                }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            Text(
                text = "CATEGORÍAS",
                color = Color(0xFF8E92A4),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 6.dp, bottom = 8.dp)
            )
            LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    val isAll = activeCat == null
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isAll) OrangeMain.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.04f))
                            .tvControlClick(shape = RoundedCornerShape(10.dp), focusedScale = 1.02f) {
                                categorySelectedExplicitly = false
                                activeCat = null
                                selectedSeriesItem = null
                            }
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isSeries) "Todas las Series" else "Todas las Películas",
                            color = if (isAll) Color.White else Color(0xFFB8BCC8),
                            fontSize = 12.sp,
                            fontWeight = if (isAll) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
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
                                categorySelectedExplicitly = true
                                activeCat = cat
                                selectedSeriesItem = null
                            }
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = cat.name,
                            color = if (sel) Color.White else Color(0xFFB8BCC8),
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (sel) Box(Modifier.size(7.dp).clip(CircleShape).background(OrangeMain))
                    }
                }
                Spacer(Modifier.weight(1f))
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Buscar título...", fontSize = 12.sp, color = Color.Gray) },
                    singleLine = true,
                    modifier = Modifier.width(240.dp).height(48.dp)
                )
            }
        }

        Box(Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.08f)))

        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 22.dp, vertical = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = (activeCat?.name ?: if (isSeries) "TODAS LAS SERIES" else "TODAS LAS PELÍCULAS").uppercase(),
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isSeries) "Selecciona una serie para ver temporadas y episodios" else "Presiona OK sobre cualquier título para reproducir",
                        color = Color(0xFF9CA0B0),
                        fontSize = 12.sp
                    )
                }
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Buscar...", fontSize = 12.sp, color = Color.Gray) },
                    singleLine = true,
                    modifier = Modifier.width(220.dp).height(48.dp)
                )
            }

            Spacer(Modifier.height(14.dp))

            val activeSeries = selectedSeriesItem
            if (activeSeries != null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFF14141B))
                        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
                        .padding(20.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.10f))
                                .tvControlClick(shape = RoundedCornerShape(10.dp), focusedScale = 1.04f) {
                                    selectedSeriesItem = null
                                }
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Volver", tint = OrangeMain, modifier = Modifier.size(18.dp))
                            Text("VOLVER", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            text = activeSeries.name,
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    if (loadingSeriesInfo) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = OrangeMain)
                        }
                    } else if (seriesSeasons.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("No se encontraron episodios disponibles para esta serie.", color = Color.LightGray)
                        }
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(seriesSeasons.keys.toList()) { seasonKey ->
                                val isSeasonSel = selectedSeasonKey == seasonKey
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isSeasonSel) OrangeMain else Color.White.copy(alpha = 0.08f))
                                        .tvControlClick(shape = RoundedCornerShape(10.dp), focusedScale = 1.04f) {
                                            selectedSeasonKey = seasonKey
                                        }
                                        .padding(horizontal = 16.dp, vertical = 9.dp)
                                ) {
                                    Text("Temporada $seasonKey", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        val episodes = seriesSeasons[selectedSeasonKey].orEmpty()
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.White.copy(alpha = 0.06f))
                                        .tvControlClick(shape = RoundedCornerShape(12.dp), focusedScale = 1.03f) {
                                            onPlayVod("$dns/series/$user/$pass/$epId.$epExt", "${activeSeries.name} - E$epNum $epTitle")
                                        }
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Default.PlayArrow, null, tint = OrangeMain, modifier = Modifier.size(22.dp))
                                    Text(
                                        text = "E$epNum · $epTitle",
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                val visibleItems = if (categorySelectedExplicitly) items else items.filterNot { item ->
                    isExcludedVodCategory(item.name) ||
                        cats.firstOrNull { it.id == item.categoryId }?.name?.let(::isExcludedVodCategory) == true
                }
                val filtered = visibleItems.filter { it.name.contains(search, ignoreCase = true) }.take(80)

                AnimatedContent(
                    targetState = Triple(isSeries, activeCat?.id, search),
                    transitionSpec = { (fadeIn(tween(240)) + scaleIn(initialScale = 0.98f, animationSpec = tween(240))) togetherWith fadeOut(tween(160)) },
                    label = "vod-catalog-transition",
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    if (filtered.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Cargando títulos o sin resultados...", color = Color.Gray, fontSize = 14.sp)
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(4),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(filtered) { item ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(CardDark)
                                        .tvControlClick(shape = RoundedCornerShape(14.dp), focusedScale = 1.05f) {
                                            openVodOrSeries(item)
                                        }
                                ) {
                                    Box(Modifier.fillMaxWidth().height(175.dp).background(Color(0xFF1C1C24))) {
                                        AsyncImage(
                                            model = item.icon,
                                            contentDescription = item.name,
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                        Box(
                                            Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(8.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color.Black.copy(alpha = 0.72f))
                                                .padding(horizontal = 7.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = if (isSeries) "SERIE" else "HD",
                                                color = OrangeMain,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                        }
                                    }
                                    Text(
                                        text = item.name,
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)
                                    )
                                }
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
