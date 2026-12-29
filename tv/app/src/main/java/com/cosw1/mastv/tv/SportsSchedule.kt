package com.cosw1.mastv.tv

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Event
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

private const val SPORTS_REMINDERS_KEY = "sports_reminders"
private const val SPORTS_NOTIFICATION_CHANNEL = "sports_events"
private val SportsOrange = Color(0xFFFF6B00)
private val espnScheduleCache = ConcurrentHashMap<String, List<ScheduledSportEvent>>()
private val espnStandingsCache = ConcurrentHashMap<String, List<SportStandingRow>>()
private val espnLeagues = listOf(
    "soccer/eng.1", "soccer/esp.1", "soccer/ita.1", "soccer/ger.1", "soccer/fra.1",
    "soccer/por.1", "soccer/eng.2", "soccer/uefa.champions", "soccer/conmebol.libertadores",
    "soccer/conmebol.sudamericana", "soccer/arg.1", "soccer/bra.1", "soccer/col.1",
    "soccer/chi.1", "soccer/uru.1", "soccer/ecu.1", "soccer/per.1",
    "basketball/nba", "basketball/euroleague", "basketball/bra.1", "football/nfl", "mma/ufc",
)

private data class ScheduledSportEvent(
    val id: String,
    val channel: StreamItem?,
    val title: String,
    val league: String,
    val startUtc: Long,
    val endUtc: Long?,
    val leaguePath: String = "",
    val homeTeam: String = "",
    val awayTeam: String = "",
    val homeLogo: String = "",
    val awayLogo: String = "",
    val leagueLogo: String = "",
    val country: String = "",
    val venue: String = "",
    val round: String = "",
    val gameState: String = "",
)

private data class SportStandingRow(
    val rank: String,
    val team: String,
    val logo: String,
    val played: String,
    val difference: String,
    val points: String,
)

class SportsReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    SPORTS_NOTIFICATION_CHANNEL,
                    "Recordatorios deportivos",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(context, SPORTS_NOTIFICATION_CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }
        manager.notify(
            intent.getStringExtra("event_id").orEmpty().hashCode(),
            builder.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(intent.getStringExtra("title") ?: "Evento deportivo")
                .setContentText("Comienza ahora en ${intent.getStringExtra("channel").orEmpty()}")
                .setAutoCancel(true)
                .build(),
        )
    }
}

private fun reminderIntent(
    context: Context,
    id: String,
    title: String,
    channelName: String,
): PendingIntent {
    val intent = Intent(context, SportsReminderReceiver::class.java).apply {
        action = "com.cosw1.mastv.SPORTS_REMINDER"
        data = Uri.parse("mastv-tv://sports-reminder/${Uri.encode(id)}")
        putExtra("event_id", id)
        putExtra("title", title)
        putExtra("channel", channelName)
    }
    return PendingIntent.getBroadcast(
        context,
        id.hashCode(),
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

private fun scheduleReminder(context: Context, event: ScheduledSportEvent) {
    if (event.startUtc <= System.currentTimeMillis()) return
    val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    alarm.setAndAllowWhileIdle(
        AlarmManager.RTC_WAKEUP,
        event.startUtc,
        reminderIntent(context, event.id, event.title, event.channel?.name ?: event.league),
    )
}

private fun cancelReminder(context: Context, event: ScheduledSportEvent) {
    val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    alarm.cancel(reminderIntent(context, event.id, event.title, event.channel?.name ?: event.league))
}

private fun queryValue(value: String): String =
    URLEncoder.encode(value, StandardCharsets.UTF_8.name())

private fun decodeProgrammeTitle(raw: String): String {
    if (raw.length < 8 || !raw.matches(Regex("[A-Za-z0-9+/]+=*"))) return raw
    val decoded = runCatching {
        String(Base64.decode(raw, Base64.DEFAULT), StandardCharsets.UTF_8).trim()
    }.getOrNull() ?: return raw
    return decoded.takeIf { it.isNotBlank() && it.none { char -> char.isISOControl() } } ?: raw
}

private fun epgTimestamp(value: String?): Long? {
    if (value.isNullOrBlank()) return null
    value.toLongOrNull()?.let { return if (it < 1_000_000_000_000L) it * 1000 else it }
    val patterns = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss")
    return patterns.firstNotNullOfOrNull { pattern ->
        runCatching {
            SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }.parse(value)?.time
        }.getOrNull()
    }
}

private fun parseEvents(channel: StreamItem, category: String, response: JSONObject): List<ScheduledSportEvent> {
    val listings = response.optJSONArray("epg_listings") ?: return emptyList()
    return (0 until listings.length()).mapNotNull { index ->
        val item = listings.optJSONObject(index) ?: return@mapNotNull null
        val title = decodeProgrammeTitle(item.optString("title", item.optString("name"))).trim()
        val start = epgTimestamp(item.optString("start_timestamp").takeIf { it != "null" }
            ?: item.optString("start").takeIf { it != "null" }) ?: return@mapNotNull null
        if (title.isBlank()) return@mapNotNull null
        val end = epgTimestamp(item.optString("stop_timestamp").takeIf { it != "null" }
            ?: item.optString("end").takeIf { it != "null" })
        ScheduledSportEvent("${channel.id}:$start:$title", channel, title, category, start, end)
    }
}

private suspend fun fetchChannelEvents(
    dns: String,
    credentials: String,
    channel: StreamItem,
    category: String,
    apiCache: SessionApiCache,
): List<ScheduledSportEvent> {
    val simple = try {
        JSONObject(
            apiCache.fetch(
                "$dns/player_api.php?$credentials&action=get_simple_data_table&stream_id=${queryValue(channel.id)}",
                5000,
            ),
        )
    } catch (exception: CancellationException) {
        throw exception
    } catch (_: Exception) {
        null
    }
    val simpleListings = simple?.optJSONArray("epg_listings")
        ?: simple?.optJSONArray("epg_listings_data")
    if (simpleListings != null && simpleListings.length() > 0) {
        return parseEvents(channel, category, JSONObject().put("epg_listings", simpleListings))
    }
    val short = JSONObject(
        apiCache.fetch(
            "$dns/player_api.php?$credentials&action=get_short_epg&stream_id=${queryValue(channel.id)}&limit=20",
            5000,
        ),
    )
    return parseEvents(channel, category, short)
}

private fun espnDateKey(calendar: Calendar): String =
    SimpleDateFormat("yyyyMMdd", Locale.US).format(calendar.time)

private suspend fun fetchEspnStandings(leaguePath: String): List<SportStandingRow> {
    espnStandingsCache[leaguePath]?.let { return it }
    val payload = JSONObject(
        fetchText("https://site.api.espn.com/apis/site/v2/sports/$leaguePath/standings", 10_000),
    )
    val groups = payload.optJSONArray("children")
    val entries = mutableListOf<JSONObject>()
    payload.optJSONObject("standings")?.optJSONArray("entries")?.let { rootEntries ->
        for (index in 0 until rootEntries.length()) rootEntries.optJSONObject(index)?.let(entries::add)
    }
    if (groups != null) {
        for (groupIndex in 0 until groups.length()) {
            groups.optJSONObject(groupIndex)?.optJSONObject("standings")?.optJSONArray("entries")?.let { groupEntries ->
                for (index in 0 until groupEntries.length()) groupEntries.optJSONObject(index)?.let(entries::add)
            }
        }
    }
    val uniqueEntries = entries.distinctBy { entry ->
        val team = entry.optJSONObject("team")
        team?.optString("id")?.takeIf { it.isNotBlank() && it != "null" }
            ?: team?.optString("displayName").orEmpty()
    }
    val standings = uniqueEntries.mapIndexedNotNull { index, entry ->
        val team = entry.optJSONObject("team") ?: return@mapIndexedNotNull null
        val stats = entry.optJSONArray("stats") ?: JSONArray()
        fun stat(vararg names: String): String {
            for (i in 0 until stats.length()) {
                val item = stats.optJSONObject(i) ?: continue
                if (names.any { it.equals(item.optString("name"), ignoreCase = true) || it.equals(item.optString("abbreviation"), ignoreCase = true) }) {
                    return item.optString("displayValue").takeIf(String::isNotBlank)
                        ?: item.opt("value")?.toString()?.takeIf { it != "null" }.orEmpty()
                }
            }
            return "—"
        }
        SportStandingRow(
            rank = stat("rank", "playoffSeed").let { it.takeUnless { value -> value == "—" }.orEmpty().ifBlank { (index + 1).toString() } },
            team = team.optString("displayName").ifBlank { team.optString("name") },
            logo = team.optJSONArray("logos")?.optJSONObject(0)?.optString("href").orEmpty()
                .ifBlank { team.optString("logo") },
            played = stat("gamesPlayed", "GP"),
            difference = stat("pointDifferential", "DIFF"),
            points = stat("points", "PTS"),
        )
    }
    espnStandingsCache[leaguePath] = standings
    return standings
}

private fun channelsForEvent(event: ScheduledSportEvent, channels: List<StreamItem>): List<StreamItem> {
    val keywords = when {
        event.leaguePath.startsWith("basketball/") -> listOf("espn", "nba tv", "eventos", "fox sports")
        event.leaguePath == "football/nfl" -> listOf("espn", "nfl", "eventos", "fox sports")
        event.leaguePath == "mma/ufc" -> listOf("ufc", "espn", "eventos")
        event.country == "Argentina" -> listOf("espn", "d sports", "dsports", "fox sports", "tyc", "tnt sports", "eventos")
        event.country == "Colombia" -> listOf("espn", "d sports", "dsports", "win sports", "eventos")
        else -> listOf("espn", "d sports", "dsports", "fox sports", "tnt sports", "tyc", "win sports", "goltv", "bein", "eventos")
    }
    return channels.filter { channel -> keywords.any { channel.name.contains(it, ignoreCase = true) } }
        .distinctBy(StreamItem::id)
}

private fun leagueCountry(leaguePath: String): String = when {
    leaguePath.startsWith("soccer/eng") -> "England"
    leaguePath == "soccer/esp.1" -> "Spain"
    leaguePath == "soccer/ita.1" -> "Italy"
    leaguePath == "soccer/ger.1" -> "Germany"
    leaguePath == "soccer/fra.1" -> "France"
    leaguePath == "soccer/por.1" -> "Portugal"
    leaguePath.contains("uefa") -> "Europe"
    leaguePath.contains("conmebol") -> "South America"
    leaguePath == "soccer/arg.1" -> "Argentina"
    leaguePath == "soccer/bra.1" || leaguePath == "basketball/bra.1" -> "Brazil"
    leaguePath == "soccer/col.1" -> "Colombia"
    leaguePath == "soccer/chi.1" -> "Chile"
    leaguePath == "soccer/uru.1" -> "Uruguay"
    leaguePath == "soccer/ecu.1" -> "Ecuador"
    leaguePath == "soccer/per.1" -> "Peru"
    leaguePath == "basketball/nba" -> "USA"
    leaguePath == "basketball/euroleague" -> "Europe"
    leaguePath == "football/nfl" -> "USA"
    else -> "Deportes"
}

private suspend fun fetchEspnDate(date: String, semaphore: Semaphore): List<ScheduledSportEvent> {
    espnScheduleCache[date]?.let { return it }
    val events = coroutineScope {
        espnLeagues.map { leaguePath ->
            async {
                semaphore.withPermit {
                    try {
                        val payload = JSONObject(
                            fetchText(
                                "https://site.api.espn.com/apis/site/v2/sports/$leaguePath/scoreboard?dates=$date",
                                10_000,
                            ),
                        )
                        val league = payload.optJSONArray("leagues")?.optJSONObject(0)
                            ?.optString("name")?.takeIf(String::isNotBlank)
                            ?: leaguePath.substringAfter('/')
                        val leagueLogo = payload.optJSONArray("leagues")?.optJSONObject(0)
                            ?.optJSONArray("logos")?.optJSONObject(0)?.optString("href").orEmpty()
                        val items = payload.optJSONArray("events") ?: return@withPermit emptyList()
                        (0 until items.length()).mapNotNull { index ->
                            val item = items.optJSONObject(index) ?: return@mapNotNull null
                            val start = listOf(
                                "yyyy-MM-dd'T'HH:mm:ss.SSSX",
                                "yyyy-MM-dd'T'HH:mm:ssX",
                                "yyyy-MM-dd'T'HH:mmX",
                            ).firstNotNullOfOrNull { pattern ->
                                runCatching {
                                    SimpleDateFormat(pattern, Locale.US)
                                        .apply { timeZone = TimeZone.getTimeZone("UTC"); isLenient = false }
                                        .parse(item.optString("date"))?.time
                                }.getOrNull()
                            } ?: return@mapNotNull null
                            val competition = item.optJSONArray("competitions")?.optJSONObject(0)
                            val competitors = competition?.optJSONArray("competitors")
                            val competitorList = (0 until (competitors?.length() ?: 0))
                                .mapNotNull { competitors?.optJSONObject(it) }
                            val home = competitorList.firstOrNull { it.optString("homeAway") == "home" }
                                ?: competitorList.getOrNull(0)
                            val away = competitorList.firstOrNull { it.optString("homeAway") == "away" }
                                ?: competitorList.getOrNull(1)
                            fun competitorName(competitor: JSONObject?): String {
                                val participant = competitor?.optJSONObject("team") ?: competitor?.optJSONObject("athlete")
                                return participant?.optString("displayName").orEmpty()
                                    .ifBlank { competitor?.optString("displayName").orEmpty() }
                            }
                            val homeTeam = competitorName(home)
                            val awayTeam = competitorName(away)
                            val title = if (homeTeam.isNotBlank() && awayTeam.isNotBlank()) {
                                "$homeTeam vs $awayTeam"
                            } else item.optString("name").takeIf(String::isNotBlank) ?: return@mapNotNull null
                            val week = item.optJSONObject("week")?.optString("text").orEmpty()
                            val note = competition?.optJSONArray("notes")?.optJSONObject(0)
                                ?.optString("headline").orEmpty()
                            val status = item.optJSONObject("status")?.optJSONObject("type")
                            val venue = competition?.optJSONObject("venue")
                            val venueName = listOfNotNull(
                                venue?.optString("fullName")?.takeIf(String::isNotBlank),
                                venue?.optJSONObject("address")?.optString("city")?.takeIf(String::isNotBlank),
                            ).joinToString(" · ")
                            ScheduledSportEvent(
                                id = "espn:${item.optString("id")}",
                                channel = null,
                                title = title,
                                league = league,
                                startUtc = start,
                                endUtc = null,
                                leaguePath = leaguePath,
                                homeTeam = homeTeam,
                                awayTeam = awayTeam,
                                homeLogo = (home?.optJSONObject("team") ?: home?.optJSONObject("athlete"))
                                    ?.optString("logo").orEmpty().ifBlank { home?.optString("logo").orEmpty() },
                                awayLogo = (away?.optJSONObject("team") ?: away?.optJSONObject("athlete"))
                                    ?.optString("logo").orEmpty().ifBlank { away?.optString("logo").orEmpty() },
                                leagueLogo = leagueLogo,
                                country = leagueCountry(leaguePath),
                                venue = venueName,
                                round = note.ifBlank { week },
                                gameState = status?.optString("state").orEmpty(),
                            )
                        }
                    } catch (exception: CancellationException) {
                        throw exception
                    } catch (exception: Exception) {
                        Log.w("SportsSchedule", "ESPN schedule request failed for $leaguePath: ${exception.javaClass.simpleName}")
                        emptyList()
                    }
                }
            }
        }.awaitAll().flatten().distinctBy(ScheduledSportEvent::id).sortedBy(ScheduledSportEvent::startUtc)
    }
    espnScheduleCache[date] = events
    return events
}

private suspend fun fetchEspnEvents(): List<ScheduledSportEvent> {
    val start = Calendar.getInstance()
    start.set(Calendar.HOUR_OF_DAY, 0)
    start.set(Calendar.MINUTE, 0)
    start.set(Calendar.SECOND, 0)
    start.set(Calendar.MILLISECOND, 0)
    val dates = (0..6).map { offset ->
        val day = (start.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, offset) }
        espnDateKey(day)
    }
    val semaphore = Semaphore(8)
    return coroutineScope {
        dates.map { date -> async { fetchEspnDate(date, semaphore) } }
            .awaitAll().flatten().distinctBy(ScheduledSportEvent::id)
            .sortedBy(ScheduledSportEvent::startUtc)
    }
}

private fun dateKey(time: Long): Pair<Int, Int> =
    Calendar.getInstance().apply { timeInMillis = time }.let {
        it.get(Calendar.YEAR) to it.get(Calendar.DAY_OF_YEAR)
    }

@Composable
fun SportsScreen(
    dns: String,
    user: String,
    pass: String,
    apiCache: SessionApiCache,
    reminderPrefs: SharedPreferences,
    onSelectMatch: (StreamItem) -> Unit,
) {
    val context = LocalContext.current
    var events by remember { mutableStateOf<List<ScheduledSportEvent>>(emptyList()) }
    var sportsChannels by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var selectedTab by remember { mutableStateOf("HORARIO") }
    var selectedDay by remember { mutableIntStateOf(0) }
    var selectedMatch by remember { mutableStateOf<ScheduledSportEvent?>(null) }
    var reminders by remember {
        mutableStateOf(reminderPrefs.getStringSet(SPORTS_REMINDERS_KEY, emptySet()).orEmpty().toSet())
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    val days = remember {
        (0..6).map { offset ->
            Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                add(Calendar.DAY_OF_YEAR, offset)
            }
        }
    }

    LaunchedEffect(dns, user, pass) {
        loading = true
        error = null
        events = emptyList()
        sportsChannels = emptyList()
        try {
            val credentials = "username=${queryValue(user)}&password=${queryValue(pass)}"
            val sportsRegex = Regex(
                "deportes|eventos|espn|fox\\s*sports|d\\s*sports|dsports|tyc|win\\s*sports|gol\\s*tv|nba\\s*tv|nfl|ufc|tnt\\s*sports|bein",
                RegexOption.IGNORE_CASE,
            )
            val channelsByCategory = try {
                withTimeout(15_000) {
                    val categoriesJson = JSONArray(apiCache.fetch("$dns/player_api.php?$credentials&action=get_live_categories", 12_000))
                    val categories = (0 until categoriesJson.length()).mapNotNull { index ->
                        val category = categoriesJson.optJSONObject(index) ?: return@mapNotNull null
                        CategoryItem(category.optString("category_id"), category.optString("category_name"))
                    }
                    val sportsCategories = categories.filter { sportsRegex.containsMatchIn(it.name) }
                    val cachedChannels = categories.filterNot { sportsRegex.containsMatchIn(it.name) }.mapNotNull { category ->
                        val url = "$dns/player_api.php?$credentials&action=get_live_streams&category_id=${queryValue(category.id)}"
                        val cached = apiCache.cached(url) ?: return@mapNotNull null
                        val array = JSONArray(cached)
                        val matches = (0 until array.length()).mapNotNull { index ->
                            val item = array.optJSONObject(index) ?: return@mapNotNull null
                            val name = item.optString("name")
                            if (!sportsRegex.containsMatchIn(name)) return@mapNotNull null
                            StreamItem(item.optString("stream_id"), name, item.optString("stream_icon"), categoryId = category.id)
                        }
                        if (matches.isEmpty()) null else category to matches
                    }
                    coroutineScope {
                        cachedChannels + sportsCategories.map { category ->
                            async {
                                try {
                                    val url = "$dns/player_api.php?$credentials&action=get_live_streams&category_id=${queryValue(category.id)}"
                                    val channelJson = JSONArray(apiCache.fetch(url, 12_000))
                                    category to (0 until channelJson.length()).mapNotNull { index ->
                                        val item = channelJson.optJSONObject(index) ?: return@mapNotNull null
                                        val name = item.optString("name")
                                        if (!sportsRegex.containsMatchIn(name) && !sportsRegex.containsMatchIn(category.name)) {
                                            return@mapNotNull null
                                        }
                                        StreamItem(
                                            id = item.optString("stream_id"),
                                            name = name,
                                            icon = item.optString("stream_icon"),
                                            categoryId = category.id,
                                        )
                                    }
                                } catch (exception: CancellationException) {
                                    throw exception
                                } catch (exception: Exception) {
                                    Log.w("SportsSchedule", "Xtream channel lookup failed for ${category.name}: ${exception.javaClass.simpleName}")
                                    category to emptyList()
                                }
                            }
                        }.awaitAll()
                    }
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                Log.w("SportsSchedule", "Xtream sports channel lookup failed: ${exception.javaClass.simpleName}")
                emptyList()
            }
            sportsChannels = channelsByCategory.flatMap { it.second }.distinctBy(StreamItem::id)
            val orderedEvents = withTimeoutOrNull(75_000) { fetchEspnEvents() }
                .orEmpty().sortedBy(ScheduledSportEvent::startUtc)
            events = orderedEvents
            val savedReminders = reminderPrefs.getStringSet(SPORTS_REMINDERS_KEY, emptySet()).orEmpty()
            orderedEvents.filter { it.id in savedReminders }.forEach { scheduleReminder(context, it) }
        } catch (exception: Exception) {
            if (exception is CancellationException) throw exception
            error = exception.message ?: "No se pudo cargar la programación deportiva"
        } finally {
            loading = false
        }
    }

    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val dayFormat = remember { SimpleDateFormat("EEE", Locale("es")) }
    val dateFormat = remember { SimpleDateFormat("dd/MM", Locale.getDefault()) }
    val now = System.currentTimeMillis()
    val selectedKey = days.getOrNull(selectedDay)?.timeInMillis?.let(::dateKey)
    val visibleEvents = when (selectedTab) {
        "DÍAS", "LIGAS" -> events.filter { dateKey(it.startUtc) == selectedKey }
        else -> events
    }
    val grouped = remember(visibleEvents) {
        visibleEvents.groupBy { "${it.country} • ${it.league}" }.toSortedMap()
    }
    var expandedLeagues by remember(visibleEvents) { mutableStateOf(grouped.keys.toSet()) }

    Column(Modifier.fillMaxSize().background(BgDark).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.EmojiEvents, contentDescription = null, tint = SportsOrange)
            Spacer(Modifier.width(8.dp))
            Text("PARTIDOS", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black)
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            listOf("HORARIO", "LIGAS", "DÍAS").forEach { tab ->
                Column(
                    Modifier.weight(1f).tvFocusAffordance().clickable { selectedTab = tab },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        tab,
                        color = if (selectedTab == tab) SportsOrange else Color.Gray,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                    Box(
                        Modifier.fillMaxWidth().height(2.dp)
                            .background(if (selectedTab == tab) SportsOrange else Color.Transparent),
                    )
                }
            }
        }
        if (selectedTab == "DÍAS") {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                days.forEachIndexed { index, day ->
                    val label = when (index) {
                        0 -> "Hoy"
                        1 -> "Mañana"
                        else -> dayFormat.format(day.time).replaceFirstChar { it.uppercase() }
                    }
                    Column(
                        Modifier.tvFocusAffordance(shape = RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selectedDay == index) SportsOrange else CardDark)
                            .clickable { selectedDay = index }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(dateFormat.format(day.time), color = Color.White.copy(alpha = 0.8f), fontSize = 10.sp)
                    }
                }
            }
        }
        if (selectedMatch != null) {
            val match = selectedMatch!!
            val channelsToShow = (channelsForEvent(match, sportsChannels) + listOfNotNull(match.channel))
                .distinctBy(StreamItem::id)
            SportMatchDetail(
                match,
                channelsToShow,
                timeFormat,
                onLoadStandings = ::fetchEspnStandings,
                onClose = { selectedMatch = null },
                onPlay = onSelectMatch,
            )
        } else when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = SportsOrange)
            }
            error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(error.orEmpty(), color = Color.LightGray)
            }
            events.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Event, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(34.dp))
                    Text("No hay partidos este día", color = Color.Gray, modifier = Modifier.padding(top = 8.dp))
                }
            }
            selectedTab == "LIGAS" -> LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                grouped.forEach { (league, leagueEvents) ->
                    item(key = "league-$league") {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF18110C))
                                .tvFocusAffordance(shape = RoundedCornerShape(12.dp))
                                .clickable {
                                    expandedLeagues = if (league in expandedLeagues) {
                                        expandedLeagues - league
                                    } else {
                                        expandedLeagues + league
                                    }
                                }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val representative = leagueEvents.first()
                            if (representative.leagueLogo.isNotBlank()) {
                                AsyncImage(representative.leagueLogo, contentDescription = null, modifier = Modifier.size(28.dp))
                            } else {
                                Icon(Icons.Default.EmojiEvents, contentDescription = null, tint = SportsOrange, modifier = Modifier.size(24.dp))
                            }
                            Text(league, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 8.dp))
                            Text(
                                "${leagueEvents.size}",
                                color = Color.White,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier.clip(CircleShape).background(SportsOrange).padding(horizontal = 9.dp, vertical = 5.dp),
                            )
                            Icon(
                                if (league in expandedLeagues) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = SportsOrange,
                            )
                        }
                    }
                    if (league in expandedLeagues) {
                        items(leagueEvents.sortedBy(ScheduledSportEvent::startUtc), key = ScheduledSportEvent::id) { event ->
                            SportEventRow(
                                event, reminders, now, timeFormat, reminderPrefs, context,
                                requestPermission = { permission -> permissionLauncher.launch(permission) },
                                onRemindersChanged = { reminders = it },
                                onOpenDetail = { selectedMatch = event },
                            ) { channelsForEvent(event, sportsChannels).firstOrNull()?.let(onSelectMatch) }
                        }
                    }
                }
            }
            visibleEvents.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Event, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(34.dp))
                    Text("No hay partidos este día", color = Color.Gray, modifier = Modifier.padding(top = 8.dp))
                }
            }
            else -> LazyColumn(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(visibleEvents, key = ScheduledSportEvent::id) { event ->
                    SportEventRow(
                        event, reminders, now, timeFormat, reminderPrefs, context,
                        requestPermission = { permission -> permissionLauncher.launch(permission) },
                        onRemindersChanged = { reminders = it },
                        onOpenDetail = { selectedMatch = event },
                    ) { channelsForEvent(event, sportsChannels).firstOrNull()?.let(onSelectMatch) }
                }
            }
        }
    }
}

@Composable
private fun SportEventRow(
    event: ScheduledSportEvent,
    reminders: Set<String>,
    now: Long,
    timeFormat: SimpleDateFormat,
    prefs: SharedPreferences,
    context: Context,
    requestPermission: (String) -> Unit,
    onRemindersChanged: (Set<String>) -> Unit,
    onOpenDetail: () -> Unit,
    onPlay: () -> Unit,
) {
    val isLive = event.gameState == "in" || event.endUtc?.let { event.startUtc <= now && it > now } == true
    val isFinished = event.gameState == "post" || event.endUtc?.let { it <= now } == true
    val reminded = event.id in reminders
    val today = dateKey(now)
    val eventKey = dateKey(event.startUtc)
    val tomorrow = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, 1) }.let { dateKey(it.timeInMillis) }
    val dayLabel = when {
        eventKey == today -> "Hoy"
        eventKey == tomorrow -> "Mañana"
        else -> SimpleDateFormat("dd/MM", Locale.getDefault()).format(Date(event.startUtc))
    }
    val teams = event.title.split(Regex("\\s+(?:vs\\.?|v\\.?|contra|[-–—])\\s+", RegexOption.IGNORE_CASE), limit = 2)
    val homeTeam = event.homeTeam.ifBlank { teams.firstOrNull()?.trim().orEmpty() }
    val awayTeam = event.awayTeam.ifBlank { teams.getOrNull(1)?.trim().orEmpty() }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .background(CardDark, RoundedCornerShape(12.dp))
            .tvFocusAffordance(shape = RoundedCornerShape(12.dp))
            .clickable(onClick = onOpenDetail)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(54.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(dayLabel, color = Color.LightGray, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(timeFormat.format(Date(event.startUtc)), color = SportsOrange, fontSize = 11.sp, fontWeight = FontWeight.Black)
        }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (homeTeam.isNotBlank() && awayTeam.isNotBlank()) {
                    if (event.homeLogo.isNotBlank()) {
                        AsyncImage(event.homeLogo, contentDescription = homeTeam, modifier = Modifier.size(24.dp))
                    }
                    Text(homeTeam, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(" vs ", color = Color.Gray, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    if (event.awayLogo.isNotBlank()) {
                        AsyncImage(event.awayLogo, contentDescription = awayTeam, modifier = Modifier.size(24.dp))
                    }
                    Text(awayTeam, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else {
                    Text(event.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${event.country} · ${event.league}", color = Color.Gray, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (isLive || isFinished) {
                    Text(if (isLive) "EN VIVO" else "FINALIZADO", color = if (isLive) Color(0xFF4ADE80) else Color.Gray, fontSize = 8.sp, fontWeight = FontWeight.Black)
                }
            }
        }
        IconButton(
            onClick = {
                if (reminded) {
                    cancelReminder(context, event)
                    val updated = reminders - event.id
                    prefs.edit().putStringSet(SPORTS_REMINDERS_KEY, updated).apply()
                    onRemindersChanged(updated)
                } else {
                    scheduleReminder(context, event)
                    val updated = reminders + event.id
                    prefs.edit().putStringSet(SPORTS_REMINDERS_KEY, updated).apply()
                    onRemindersChanged(updated)
                    if (Build.VERSION.SDK_INT >= 33 &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) requestPermission(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
            enabled = reminded || event.startUtc > now,
            modifier = Modifier.size(38.dp).tvFocusAffordance(shape = CircleShape),
        ) {
            Icon(
                if (reminded) Icons.Default.Notifications else Icons.Default.NotificationsOff,
                contentDescription = if (reminded) "Desactivar recordatorio" else "Activar recordatorio",
                tint = if (reminded) SportsOrange else Color.Gray,
                modifier = Modifier.size(20.dp),
            )
        }
        IconButton(onClick = onPlay, modifier = Modifier.size(38.dp).tvFocusAffordance(shape = CircleShape).clip(CircleShape).background(SportsOrange)) {
            Icon(Icons.Default.PlayArrow, contentDescription = "Reproducir evento", tint = Color.White)
        }
    }
}

@Composable
private fun SportMatchDetail(
    event: ScheduledSportEvent,
    channels: List<StreamItem>,
    timeFormat: SimpleDateFormat,
    onLoadStandings: suspend (String) -> List<SportStandingRow>,
    onClose: () -> Unit,
    onPlay: (StreamItem) -> Unit,
) {
    var standings by remember(event.leaguePath) { mutableStateOf<List<SportStandingRow>?>(null) }
    var standingsLoading by remember(event.leaguePath) { mutableStateOf(true) }
    var now by remember(event.id) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(event.id) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    LaunchedEffect(event.leaguePath) {
        if (event.leaguePath.isBlank()) {
            standingsLoading = false
            return@LaunchedEffect
        }
        try {
            standings = onLoadStandings(event.leaguePath)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Log.w("SportsSchedule", "ESPN standings lookup failed for ${event.leaguePath}: ${exception.javaClass.simpleName}")
            standings = emptyList()
        } finally {
            standingsLoading = false
        }
    }
    val minutesUntilStart = ((event.startUtc - now) / 60_000).coerceAtLeast(0)
    val statusLabel = when {
        event.gameState == "in" -> "EN VIVO"
        event.gameState == "post" -> "Finalizado"
        minutesUntilStart >= 1440 -> "Empieza en ${(minutesUntilStart + 1439) / 1440} días"
        else -> "Empieza en $minutesUntilStart min"
    }
    val fullDate = SimpleDateFormat("EEEE d 'de' MMMM '·' HH:mm", Locale("es")).format(Date(event.startUtc))
    Column(
        Modifier.fillMaxSize().background(BgDark).verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(SportsOrange).padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose, modifier = Modifier.tvFocusAffordance(shape = CircleShape)) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Volver a partidos", tint = Color.White)
            }
            Text(
                "${event.country} • ${event.league}${event.round.takeIf(String::isNotBlank)?.let { " - $it" }.orEmpty()}",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Black,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CardDark).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                val teams = listOf(
                    event.homeTeam to event.homeLogo,
                    event.awayTeam to event.awayLogo,
                )
                if (teams.all { it.first.isNotBlank() }) {
                    teams.forEachIndexed { index, (team, logo) ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            if (logo.isNotBlank()) {
                                AsyncImage(logo, contentDescription = team, modifier = Modifier.size(56.dp))
                            } else {
                                Box(Modifier.size(56.dp).clip(CircleShape).background(Color(0xFF27272A)), contentAlignment = Alignment.Center) {
                                    Text(team.take(2).uppercase(Locale.ROOT), color = Color.White, fontWeight = FontWeight.Black)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(team, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                        }
                        if (index == 0) Text("vs", color = Color.Gray, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                } else {
                    Text(event.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Black)
                }
            }
            Text(
                timeFormat.format(Date(event.startUtc)),
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier.padding(top = 12.dp),
            )
            Text(statusLabel, color = SportsOrange, fontSize = 11.sp, fontWeight = FontWeight.Black)
            Text(fullDate.replaceFirstChar { it.uppercase() }, color = Color.Gray, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            if (event.venue.isNotBlank()) Text(event.venue, color = Color.LightGray, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
        }
        Text("DÓNDE VERLO", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black)
        if (channels.isEmpty()) {
            Text("No hay canales disponibles para esta competición.", color = Color.Gray, fontSize = 11.sp)
        } else {
            channels.forEach { channel ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(SportsOrange)
                        .tvFocusAffordance(shape = RoundedCornerShape(12.dp))
                        .clickable { onPlay(channel) }.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
                    Text(channel.name.uppercase(Locale.ROOT), color = Color.White, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
                }
            }
        }
        Text("POSICIONES", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black)
        if (standingsLoading) {
            CircularProgressIndicator(color = SportsOrange, modifier = Modifier.size(24.dp))
        } else if (standings.isNullOrEmpty()) {
            Text("Tabla de posiciones no disponible.", color = Color.Gray, fontSize = 11.sp)
        } else {
            Row(Modifier.fillMaxWidth().background(Color(0xFF20170F)).padding(8.dp)) {
                Text("#", color = SportsOrange, modifier = Modifier.width(24.dp))
                Text("Equipo", color = SportsOrange, modifier = Modifier.weight(1f))
                Text("PJ", color = SportsOrange, modifier = Modifier.width(32.dp))
                Text("DG", color = SportsOrange, modifier = Modifier.width(36.dp))
                Text("Pts", color = SportsOrange, modifier = Modifier.width(36.dp))
            }
            standings.orEmpty().forEach { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(row.rank, color = Color.Gray, modifier = Modifier.width(24.dp))
                    if (row.logo.isNotBlank()) AsyncImage(row.logo, contentDescription = row.team, modifier = Modifier.size(18.dp))
                    Text(row.team, color = Color.White, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 4.dp))
                    Text(row.played, color = Color.LightGray, modifier = Modifier.width(32.dp))
                    Text(row.difference, color = Color.LightGray, modifier = Modifier.width(36.dp))
                    Text(row.points, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.width(36.dp))
                }
            }
        }
    }
}
