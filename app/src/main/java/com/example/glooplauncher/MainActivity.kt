package com.example.glooplauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// Local coordinates (Failsworth / Greater Manchester) — edit if needed
private const val WEATHER_LAT = 53.5048
private const val WEATHER_LON = -2.1657

data class WeatherState(
    val temperatureC: Int? = null,
    val conditionLabel: String = "",
    val isRaining: Boolean = false,
    val sunriseMinutes: Int = 7 * 60,      // fallback 07:00
    val sunsetMinutes: Int = 16 * 60 + 30  // fallback 16:30
)

enum class SkyPhase {
    DAY,
    SUNSET,
    NIGHT
}

data class ActivePlayback(
    val title: String = "",
    val artist: String = "",
    val art: Bitmap? = null,
    val isPlaying: Boolean = false,
    val controller: MediaController? = null
)

class GloopNotificationListener : NotificationListenerService() {
    companion object {
        private val _currentMedia = MutableStateFlow<ActivePlayback?>(null)
        val currentMedia = _currentMedia.asStateFlow()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        syncActiveSessions()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        syncActiveSessions()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        syncActiveSessions()
    }

    fun syncActiveSessions() {
        try {
            val sessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            val component = ComponentName(this, GloopNotificationListener::class.java)
            val controllers = sessionManager?.getActiveSessions(component)

            if (!controllers.isNullOrEmpty()) {
                val active = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                    ?: controllers.firstOrNull()

                if (active != null) {
                    val metadata = active.metadata
                    val playbackState = active.playbackState
                    val isPlaying = playbackState?.state == PlaybackState.STATE_PLAYING

                    val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                        ?: active.queueTitle?.toString()
                        ?: "Playing on TV"
                    val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
                    val art = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                        ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)

                    _currentMedia.value = ActivePlayback(
                        title = title,
                        artist = artist,
                        art = art,
                        isPlaying = isPlaying,
                        controller = active
                    )
                }
            }
        } catch (e: Exception) {}
    }
}

class MainActivity : ComponentActivity() {
    private val lastInteractionTime = mutableLongStateOf(System.currentTimeMillis())

    override fun dispatchKeyEvent(event: AndroidKeyEvent?): Boolean {
        if (event != null && event.action == AndroidKeyEvent.ACTION_DOWN) {
            lastInteractionTime.longValue = System.currentTimeMillis()
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            GloopTVApp(
                lastInteractionTime = lastInteractionTime.longValue,
                onUserInteract = { lastInteractionTime.longValue = System.currentTimeMillis() }
            )
        }
    }
}

data class AppModel(
    val label: String,
    val packageName: String,
    val icon: Drawable? = null
)

enum class HatType {
    NONE,
    PARTY,
    CHRISTMAS,
    SCROOGE_NIGHTCAP
}

val dvdBounceColors = listOf(
    Color(0xFF10B981), // Emerald (default)
    Color(0xFF06B6D4), // Cyan
    Color(0xFFEC4899), // Pink
    Color(0xFFF59E0B), // Amber
    Color(0xFF8B5CF6), // Purple
    Color(0xFFEF4444)  // Coral Red
)

private suspend fun fetchLocalWeather(): WeatherState? = withContext(Dispatchers.IO) {
    try {
        val url = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=$WEATHER_LAT&longitude=$WEATHER_LON" +
            "&current=temperature_2m,precipitation,rain,showers,weather_code" +
            "&daily=sunrise,sunset" +
            "&timezone=auto&forecast_days=1"

        val responseText = URL(url).readText()
        val json = JSONObject(responseText)

        val current = json.getJSONObject("current")
        val temp = current.getDouble("temperature_2m").roundToInt()
        val code = current.getInt("weather_code")
        val precip = current.optDouble("precipitation", 0.0)
        val rainVal = current.optDouble("rain", 0.0)
        val showersVal = current.optDouble("showers", 0.0)

        // WMO Weather codes for drizzle, rain, showers, or thunderstorms
        val rainCodes = setOf(51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82, 95, 96, 99)
        val isRaining = code in rainCodes || precip > 0.0 || rainVal > 0.0 || showersVal > 0.0

        val conditionLabel = when (code) {
            0 -> "Clear"
            1, 2 -> "Partly Cloudy"
            3 -> "Overcast"
            45, 48 -> "Foggy"
            in 51..57 -> "Drizzle"
            in 61..67 -> "Rain"
            in 71..77, 85, 86 -> "Snow"
            in 80..82 -> "Showers"
            in 95..99 -> "Thunderstorm"
            else -> if (isRaining) "Rain" else "Cloudy"
        }

        val daily = json.getJSONObject("daily")
        val sunriseStr = daily.getJSONArray("sunrise").getString(0) // e.g., "2026-11-14T07:32"
        val sunsetStr = daily.getJSONArray("sunset").getJSONArray().let { "" } // fallback guard

        val sunriseMinutes = parseIsoMinutes(sunriseStr) ?: (7 * 60)
        val sunsetMinutes = parseIsoMinutes(daily.getJSONArray("sunset").getString(0)) ?: (16 * 60 + 30)

        WeatherState(
            temperatureC = temp,
            conditionLabel = conditionLabel,
            isRaining = isRaining,
            sunriseMinutes = sunriseMinutes,
            sunsetMinutes = sunsetMinutes
        )
    } catch (e: Exception) {
        null
    }
}

private fun parseIsoMinutes(isoString: String): Int? {
    return try {
        val timePart = isoString.substringAfter("T")
        val parts = timePart.split(":")
        parts[0].toInt() * 60 + parts[1].toInt()
    } catch (e: Exception) {
        null
    }
}

@Composable
fun GloopTVApp(
    lastInteractionTime: Long,
    onUserInteract: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current

    val sortedApps: List<AppModel> = remember {
        val pm = context.packageManager

        val standardIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val standardApps = pm.queryIntentActivities(standardIntent, 0)

        val leanbackIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        }
        val leanbackApps = pm.queryIntentActivities(leanbackIntent, 0)

        val installedApps = (standardApps + leanbackApps)
            .filter { it.activityInfo.packageName != context.packageName }
            .map {
                val bannerOrIcon = it.activityInfo.loadBanner(pm) ?: it.loadIcon(pm)
                AppModel(
                    label = it.loadLabel(pm).toString(),
                    packageName = it.activityInfo.packageName,
                    icon = bannerOrIcon
                )
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase(Locale.getDefault()) }

        val settingsTile = AppModel(
            label = "TV Settings",
            packageName = "com.android.tv.settings",
            icon = ContextCompat.getDrawable(context, android.R.drawable.ic_menu_preferences)
        )

        listOf(settingsTile) + installedApps
    }

    val favoriteApps: List<AppModel> = remember(sortedApps) {
        val preferredKeywords = listOf(
            listOf("now tv", "nowtv", "sky.now"),
            listOf("prime video", "amazon.video", "amazon.avod", "amazon instant video"),
            listOf("disney", "disneyplus"),
            listOf("spotify"),
            listOf("paramount", "cbs.app", "cbs")
        )

        val matchedFavorites = mutableListOf<AppModel>()
        for (keywords in preferredKeywords) {
            val found = sortedApps.firstOrNull { app ->
                val labelLower = app.label.lowercase(Locale.getDefault())
                val packageLower = app.packageName.lowercase(Locale.getDefault())
                keywords.any { k -> labelLower.contains(k) || packageLower.contains(k) }
            }
            if (found != null && !matchedFavorites.contains(found)) {
                matchedFavorites.add(found)
            }
        }

        val fallbackApps = sortedApps.filter { app ->
            app.packageName != "com.android.tv.settings" && !matchedFavorites.contains(app)
        }
        (matchedFavorites + fallbackApps).take(5)
    }

    val activePlayback by GloopNotificationListener.currentMedia.collectAsState()

    var isAudioActive by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val sessionManager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
        val component = ComponentName(context, GloopNotificationListener::class.java)

        while (true) {
            isAudioActive = audioManager?.isMusicActive == true
            try {
                val controllers = sessionManager?.getActiveSessions(component)
                if (!controllers.isNullOrEmpty()) {
                    val active = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                        ?: controllers.firstOrNull()
                    if (active != null) {
                        val metadata = active.metadata
                        val playbackState = active.playbackState
                        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                            ?: active.queueTitle?.toString()
                            ?: "Spotify"
                        val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
                        val art = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                            ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)

                        val field = GloopNotificationListener::class.java.getDeclaredField("_currentMedia")
                        field.isAccessible = true
                        @Suppress("UNCHECKED_CAST")
                        val stateFlow = field.get(null) as? MutableStateFlow<ActivePlayback?>
                        stateFlow?.value = ActivePlayback(
                            title = title,
                            artist = artist,
                            art = art,
                            isPlaying = playbackState?.state == PlaybackState.STATE_PLAYING,
                            controller = active
                        )
                    }
                }
            } catch (e: Exception) {}

            delay(1500)
        }
    }

    val isMusicPlaying = activePlayback?.isPlaying == true || isAudioActive

    // Live Local Weather Polling (Updates every 15 minutes)
    var weatherState by remember { mutableStateOf(WeatherState()) }
    LaunchedEffect(Unit) {
        while (true) {
            val updated = fetchLocalWeather()
            if (updated != null) {
                weatherState = updated
            }
            delay(15 * 60 * 1000L)
        }
    }

    // Hat, Sleep State (9 PM - 6 AM), and Astronomical Sky Phase
    var currentHat by remember { mutableStateOf(HatType.NONE) }
    var isSleeping by remember { mutableStateOf(false) }
    var skyPhase by remember { mutableStateOf(SkyPhase.SUNSET) }

    LaunchedEffect(weatherState) {
        while (true) {
            val cal = Calendar.getInstance()
            val month = cal.get(Calendar.MONTH)
            val day = cal.get(Calendar.DAY_OF_MONTH)
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            val minute = cal.get(Calendar.MINUTE)
            val nowMinutes = hour * 60 + minute

            val nightTime = hour >= 21 || hour < 6
            isSleeping = nightTime

            currentHat = when {
                nightTime -> HatType.SCROOGE_NIGHTCAP
                (month == Calendar.MAY && day == 16) || (month == Calendar.NOVEMBER && day == 27) -> HatType.PARTY
                month == Calendar.DECEMBER && day in 1..26 -> HatType.CHRISTMAS
                else -> HatType.NONE
            }

            // Determine accurate local sky phase from fetched sunrise/sunset
            val sunriseStart = weatherState.sunriseMinutes - 30
            val sunriseEnd = weatherState.sunriseMinutes + 45
            val sunsetStart = weatherState.sunsetMinutes - 45
            val sunsetEnd = weatherState.sunsetMinutes + 35

            skyPhase = when {
                nowMinutes in sunriseStart..sunriseEnd -> SkyPhase.SUNSET
                nowMinutes in sunsetStart..sunsetEnd -> SkyPhase.SUNSET
                nowMinutes > sunriseEnd && nowMinutes < sunsetStart -> SkyPhase.DAY
                else -> SkyPhase.NIGHT
            }

            delay(15000)
        }
    }

    var isDrawerOpen by remember { mutableStateOf(false) }
    var focusedIndex by remember { mutableIntStateOf(0) }
    var popTrigger by remember { mutableIntStateOf(0) }

    // Screen Saver / DVD Idle State
    var isScreenSaverActive by remember { mutableStateOf(false) }
    val fiveMinutesMillis = 5 * 60 * 1000L

    LaunchedEffect(lastInteractionTime, isDrawerOpen) {
        while (true) {
            val elapsed = System.currentTimeMillis() - lastInteractionTime
            if (elapsed >= fiveMinutesMillis && !isDrawerOpen) {
                isScreenSaverActive = true
            } else {
                isScreenSaverActive = false
            }
            delay(1000)
        }
    }

    // DVD physics variables
    var containerWidthPx by remember { mutableFloatStateOf(0f) }
    var containerHeightPx by remember { mutableFloatStateOf(0f) }
    val mascotBoxSizeDp = 150.dp
    val mascotBoxSizePx = with(density) { mascotBoxSizeDp.toPx() }

    var posX by remember { mutableFloatStateOf(60f) }
    var posY by remember { mutableFloatStateOf(60f) }
    var velocityX by remember { mutableFloatStateOf(4.2f) }
    var velocityY by remember { mutableFloatStateOf(3.4f) }
    var colorIndex by remember { mutableIntStateOf(0) }

    val animatedMascotColor by animateColorAsState(
        targetValue = if (isScreenSaverActive) dvdBounceColors[colorIndex] else Color(0xFF10B981),
        animationSpec = tween(400),
        label = "mascotColor"
    )

    LaunchedEffect(isScreenSaverActive, containerWidthPx, containerHeightPx) {
        if (isScreenSaverActive && containerWidthPx > 0f && containerHeightPx > 0f) {
            val maxX = (containerWidthPx - mascotBoxSizePx).coerceAtLeast(0f)
            val maxY = (containerHeightPx - mascotBoxSizePx).coerceAtLeast(0f)

            while (isActive && isScreenSaverActive) {
                withFrameNanos {
                    posX += velocityX
                    posY += velocityY

                    var hitEdge = false

                    if (posX <= 0f) {
                        posX = 0f
                        velocityX = -velocityX
                        hitEdge = true
                    } else if (posX >= maxX) {
                        posX = maxX
                        velocityX = -velocityX
                        hitEdge = true
                    }

                    if (posY <= 0f) {
                        posY = 0f
                        velocityY = -velocityY
                        hitEdge = true
                    } else if (posY >= maxY) {
                        posY = maxY
                        velocityY = -velocityY
                        hitEdge = true
                    }

                    if (hitEdge) {
                        colorIndex = (colorIndex + 1) % dvdBounceColors.size
                    }
                }
            }
        }
    }

    val drawerFirstItemFocusRequester = remember { FocusRequester() }
    val homeFirstItemFocusRequester = remember { FocusRequester() }

    BackHandler(enabled = isDrawerOpen) {
        onUserInteract()
        isDrawerOpen = false
    }

    fun launchApp(packageName: String) {
        onUserInteract()
        popTrigger++
        coroutineScope.launch {
            delay(220)
            if (packageName == "com.android.tv.settings") {
                try {
                    context.startActivity(Intent(Settings.ACTION_SETTINGS))
                } catch (e: Exception) {
                    try {
                        context.startActivity(Intent("android.settings.SETTINGS"))
                    } catch (e2: Exception) {}
                }
            } else {
                val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
                    ?: context.packageManager.getLeanbackLaunchIntentForPackage(packageName)
                if (launchIntent != null) {
                    context.startActivity(launchIntent)
                }
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged {
                containerWidthPx = it.width.toFloat()
                containerHeightPx = it.height.toFloat()
            },
        color = Color(0xFF090814)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            val total = if (favoriteApps.isNotEmpty()) favoriteApps.size else 1
            val focusRatio = (focusedIndex.toFloat() / (total - 1).coerceAtLeast(1))

            // 1. Live Weather & Sunset-Synced Mountain Landscape
            MountainLandscapeBackground(
                focusRatio = focusRatio,
                skyPhase = skyPhase,
                isRaining = weatherState.isRaining
            )

            // 2. Main Home Screen UI Layer
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 40.dp, vertical = 28.dp)
            ) {
                ClockHeader(
                    weather = weatherState,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(top = 8.dp, start = 8.dp)
                )

                // Gloop perched on the foreground mountain peak when screensaver is inactive
                if (!isScreenSaverActive) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 56.dp, bottom = 36.dp)
                    ) {
                        GloopMascot(
                            eyeTargetRatio = focusRatio,
                            popTrigger = popTrigger,
                            isDancing = isMusicPlaying && !isSleeping,
                            hatType = currentHat,
                            isSleeping = isSleeping,
                            mascotColor = Color(0xFF10B981)
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                ) {
                    if (activePlayback != null) {
                        NowPlayingWidget(
                            playback = activePlayback!!,
                            modifier = Modifier.padding(bottom = 12.dp, start = 14.dp)
                        )
                    } else if (isMusicPlaying) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .padding(bottom = 14.dp, start = 14.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xE61E293B))
                                .border(2.dp, Color(0xFF10B981), RoundedCornerShape(14.dp))
                                .clickable {
                                    onUserInteract()
                                    try {
                                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                    } catch (e: Exception) {}
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF10B981))
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Spotify Audio Active",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        favoriteApps.forEachIndexed { index: Int, app: AppModel ->
                            AppIconTile(
                                app = app,
                                width = 155.dp,
                                height = 90.dp,
                                focusRequester = if (index == 0) homeFirstItemFocusRequester else null,
                                onFocused = {
                                    onUserInteract()
                                    focusedIndex = index
                                },
                                onClick = {
                                    onUserInteract()
                                    launchApp(app.packageName)
                                },
                                onKeyCode = { keyCode ->
                                    onUserInteract()
                                    if (keyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN) {
                                        isDrawerOpen = true
                                        coroutineScope.launch {
                                            delay(100)
                                            drawerFirstItemFocusRequester.requestFocus()
                                        }
                                        true
                                    } else {
                                        false
                                    }
                                }
                            )
                        }
                    }
                }
            }

            // 3. DVD Screensaver Overlay Layer
            if (isScreenSaverActive) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset(posX.roundToInt(), posY.roundToInt()) }
                        .size(mascotBoxSizeDp)
                ) {
                    GloopMascot(
                        eyeTargetRatio = 0.5f,
                        popTrigger = 0,
                        isDancing = isMusicPlaying,
                        hatType = currentHat,
                        isSleeping = isSleeping,
                        mascotColor = animatedMascotColor
                    )
                }
            }

            // 4. App Drawer Overlay Layer
            AnimatedVisibility(
                visible = isDrawerOpen,
                enter = slideInVertically(
                    initialOffsetY = { it },
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                ) + fadeIn(),
                exit = slideOutVertically(
                    targetOffsetY = { it },
                    animationSpec = tween(220)
                ) + fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color(0xF8020617),
                                    Color(0xFF090D1A)
                                )
                            )
                        )
                        .padding(horizontal = 48.dp, vertical = 36.dp)
                ) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(5),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(sortedApps) { index: Int, app: AppModel ->
                            val isTopRow = index < 5
                            AppIconTile(
                                app = app,
                                width = 150.dp,
                                height = 90.dp,
                                focusRequester = if (index == 0) drawerFirstItemFocusRequester else null,
                                onFocused = { onUserInteract() },
                                onClick = {
                                    onUserInteract()
                                    isDrawerOpen = false
                                    launchApp(app.packageName)
                                },
                                onKeyCode = { keyCode ->
                                    onUserInteract()
                                    if (keyCode == AndroidKeyEvent.KEYCODE_DPAD_UP && isTopRow) {
                                        isDrawerOpen = false
                                        coroutineScope.launch {
                                            delay(100)
                                            homeFirstItemFocusRequester.requestFocus()
                                        }
                                        true
                                    } else {
                                        false
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class RainDropSeed(
    val xRatio: Float,
    val yOffsetRatio: Float,
    val lengthDp: Float,
    val speedMultiplier: Float
)

@Composable
fun MountainLandscapeBackground(
    focusRatio: Float,
    skyPhase: SkyPhase,
    isRaining: Boolean
) {
    val infiniteTransition = rememberInfiniteTransition(label = "skyAnimation")

    val slowCloudProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 68000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "slowClouds"
    )

    val fastCloudProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 42000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "fastClouds"
    )

    val rainProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 950, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "rainLoop"
    )

    val rainDrops = remember {
        List(75) { i ->
            RainDropSeed(
                xRatio = ((i * 73) % 100) / 100f,
                yOffsetRatio = ((i * 37) % 100) / 100f,
                lengthDp = 14f + (i % 4) * 6f,
                speedMultiplier = 0.85f + (i % 3) * 0.2f
            )
        }
    }

    val parallaxOffset by animateFloatAsState(
        targetValue = (focusRatio - 0.5f) * -45f,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "mountainParallax"
    )

    // Sky Colors driven by actual local sunrise/sunset + rain conditions
    val targetTopColor = when {
        isRaining && skyPhase != SkyPhase.NIGHT -> Color(0xFF1E293B)
        skyPhase == SkyPhase.DAY -> Color(0xFF1E3A8A)
        skyPhase == SkyPhase.SUNSET -> Color(0xFF1E1B4B)
        else -> Color(0xFF060818)
    }

    val targetMidColor = when {
        isRaining && skyPhase != SkyPhase.NIGHT -> Color(0xFF334155)
        skyPhase == SkyPhase.DAY -> Color(0xFF3B82F6)
        skyPhase == SkyPhase.SUNSET -> Color(0xFF7C2D12)
        else -> Color(0xFF131836)
    }

    val targetHorizonColor = when {
        isRaining && skyPhase != SkyPhase.NIGHT -> Color(0xFF475569)
        skyPhase == SkyPhase.DAY -> Color(0xFF93C5FD)
        skyPhase == SkyPhase.SUNSET -> Color(0xFFF59E0B)
        else -> Color(0xFF1E293B)
    }

    val skyTopColor by animateColorAsState(targetValue = targetTopColor, animationSpec = tween(1500), label = "skyTop")
    val skyMidColor by animateColorAsState(targetValue = targetMidColor, animationSpec = tween(1500), label = "skyMid")
    val skyHorizonColor by animateColorAsState(targetValue = targetHorizonColor, animationSpec = tween(1500), label = "skyHorizon")

    val farMountainColor by animateColorAsState(
        targetValue = when {
            skyPhase == SkyPhase.NIGHT -> Color(0xFF171E36)
            isRaining -> Color(0xFF283548)
            skyPhase == SkyPhase.DAY -> Color(0xFF312E81)
            else -> Color(0xFF4C1D95)
        },
        animationSpec = tween(1500),
        label = "farMountain"
    )
    val midMountainColor by animateColorAsState(
        targetValue = when {
            skyPhase == SkyPhase.NIGHT -> Color(0xFF0F1426)
            isRaining -> Color(0xFF1E293B)
            skyPhase == SkyPhase.DAY -> Color(0xFF1E1B4B)
            else -> Color(0xFF2E1065)
        },
        animationSpec = tween(1500),
        label = "midMountain"
    )
    val nearRidgeColor by animateColorAsState(
        targetValue = if (skyPhase == SkyPhase.NIGHT) Color(0xFF070A14) else Color(0xFF110C24),
        animationSpec = tween(1500),
        label = "nearRidge"
    )

    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        // 1. Sky Gradient
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(skyTopColor, skyMidColor, skyHorizonColor),
                startY = 0f,
                endY = h * 0.78f
            )
        )

        // 2. Celestial Bodies (Hidden behind storm cover if raining)
        if (!isRaining) {
            when (skyPhase) {
                SkyPhase.NIGHT -> {
                    val starPositions = listOf(
                        Offset(w * 0.14f, h * 0.12f),
                        Offset(w * 0.28f, h * 0.22f),
                        Offset(w * 0.42f, h * 0.09f),
                        Offset(w * 0.56f, h * 0.18f),
                        Offset(w * 0.68f, h * 0.11f),
                        Offset(w * 0.85f, h * 0.15f),
                        Offset(w * 0.22f, h * 0.34f),
                        Offset(w * 0.61f, h * 0.29f)
                    )
                    starPositions.forEach { star ->
                        drawCircle(
                            color = Color(0xCCFFFFFF),
                            radius = 2.dp.toPx(),
                            center = star
                        )
                    }
                    drawCircle(
                        color = Color(0x33E2E8F0),
                        radius = 48.dp.toPx(),
                        center = Offset(w * 0.34f, h * 0.24f)
                    )
                    drawCircle(
                        color = Color(0xFFF8FAFC),
                        radius = 28.dp.toPx(),
                        center = Offset(w * 0.34f, h * 0.24f)
                    )
                }

                SkyPhase.SUNSET -> {
                    // Low golden sunset disc behind the peaks
                    drawCircle(
                        color = Color(0x44FDE68A),
                        radius = 95.dp.toPx(),
                        center = Offset(w * 0.36f, h * 0.46f)
                    )
                    drawCircle(
                        color = Color(0xFFFEF3C7),
                        radius = 52.dp.toPx(),
                        center = Offset(w * 0.36f, h * 0.46f)
                    )
                }

                SkyPhase.DAY -> {
                    // Higher bright daytime sun
                    drawCircle(
                        color = Color(0x33FEF9C3),
                        radius = 78.dp.toPx(),
                        center = Offset(w * 0.36f, h * 0.22f)
                    )
                    drawCircle(
                        color = Color(0xFFFEF9C3),
                        radius = 40.dp.toPx(),
                        center = Offset(w * 0.36f, h * 0.22f)
                    )
                }
            }
        }

        // 3. Far Mountain Range
        val farShift = parallaxOffset * 0.35f
        val farPath = Path().apply {
            moveTo(-100f + farShift, h)
            lineTo(-100f + farShift, h * 0.56f)
            lineTo(w * 0.16f + farShift, h * 0.36f)
            lineTo(w * 0.34f + farShift, h * 0.50f)
            lineTo(w * 0.54f + farShift, h * 0.28f)
            lineTo(w * 0.74f + farShift, h * 0.48f)
            lineTo(w * 0.92f + farShift, h * 0.34f)
            lineTo(w + 100f + farShift, h * 0.52f)
            lineTo(w + 100f + farShift, h)
            close()
        }
        drawPath(path = farPath, color = farMountainColor)

        // 4. High Drifting Clouds (Thicker and darker when raining)
        val cloudColorHigh = when {
            isRaining -> Color(0x6694A3B8)
            skyPhase == SkyPhase.NIGHT -> Color(0x2894A3B8)
            skyPhase == SkyPhase.DAY -> Color(0x55FFFFFF)
            else -> Color(0x44FDBA74)
        }
        val spanW = w + 420f
        val c1X = ((slowCloudProgress * spanW) % spanW) - 220f
        val c2X = (((slowCloudProgress + 0.48f) * spanW) % spanW) - 220f

        drawStylizedCloud(center = Offset(c1X, h * 0.24f), scale = if (isRaining) 1.45f else 1.15f, color = cloudColorHigh)
        drawStylizedCloud(center = Offset(c2X, h * 0.35f), scale = if (isRaining) 1.25f else 0.85f, color = cloudColorHigh)

        // 5. Mid Mountain Range
        val midShift = parallaxOffset * 0.65f
        val midPath = Path().apply {
            moveTo(-120f + midShift, h)
            lineTo(-120f + midShift, h * 0.64f)
            lineTo(w * 0.10f + midShift, h * 0.48f)
            lineTo(w * 0.28f + midShift, h * 0.62f)
            lineTo(w * 0.46f + midShift, h * 0.42f)
            lineTo(w * 0.65f + midShift, h * 0.58f)
            lineTo(w * 0.84f + midShift, h * 0.44f)
            lineTo(w + 120f + midShift, h * 0.60f)
            lineTo(w + 120f + midShift, h)
            close()
        }
        drawPath(path = midPath, color = midMountainColor)

        // 6. Low Valley Mist / Clouds
        val cloudColorLow = when {
            isRaining -> Color(0x5564748B)
            skyPhase == SkyPhase.NIGHT -> Color(0x2264748B)
            skyPhase == SkyPhase.DAY -> Color(0x44E2E8F0)
            else -> Color(0x38FED7AA)
        }
        val c3X = ((fastCloudProgress * spanW) % spanW) - 220f
        val c4X = (((fastCloudProgress + 0.55f) * spanW) % spanW) - 220f

        drawStylizedCloud(center = Offset(c3X, h * 0.54f), scale = if (isRaining) 1.55f else 1.35f, color = cloudColorLow)
        drawStylizedCloud(center = Offset(c4X, h * 0.49f), scale = 0.95f, color = cloudColorLow)

        // 7. Foreground Cliff & Gloop's Perch
        val nearShift = parallaxOffset
        val nearPath = Path().apply {
            moveTo(-140f + nearShift, h)
            lineTo(-140f + nearShift, h * 0.72f)
            lineTo(w * 0.22f + nearShift, h * 0.66f)
            lineTo(w * 0.52f + nearShift, h * 0.74f)
            lineTo(w * 0.76f + nearShift, h * 0.58f)
            lineTo(w * 0.94f + nearShift, h * 0.58f)
            lineTo(w + 140f + nearShift, h * 0.68f)
            lineTo(w + 140f + nearShift, h)
            close()
        }
        drawPath(path = nearPath, color = nearRidgeColor)

        // 8. Live Falling Rain Overlay (When local weather is rainy)
        if (isRaining) {
            val windSlantPx = 10.dp.toPx()
            rainDrops.forEach { drop ->
                val progress = (rainProgress * drop.speedMultiplier + drop.yOffsetRatio) % 1f
                val startY = progress * (h + 60f) - 30f
                val startX = (drop.xRatio * (w + 120f)) - 40f - (progress * windSlantPx * 2.5f)
                val len = drop.lengthDp.dp.toPx()

                drawLine(
                    color = Color(0x66CBD5E1),
                    start = Offset(startX, startY),
                    end = Offset(startX - windSlantPx * 0.4f, startY + len),
                    strokeWidth = 1.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        // Ground bottom gradient fade for high icon contrast
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, Color(0xE605050D)),
                startY = h * 0.72f,
                endY = h
            )
        )
    }
}

private fun DrawScope.drawStylizedCloud(
    center: Offset,
    scale: Float,
    color: Color
) {
    val baseW = 190.dp.toPx() * scale
    val baseH = 34.dp.toPx() * scale

    drawRoundRect(
        color = color,
        topLeft = Offset(center.x - baseW * 0.5f, center.y),
        size = Size(baseW, baseH),
        cornerRadius = CornerRadius(baseH * 0.5f, baseH * 0.5f)
    )

    drawCircle(
        color = color,
        radius = baseH * 0.85f,
        center = Offset(center.x - baseW * 0.14f, center.y + baseH * 0.12f)
    )
    drawCircle(
        color = color,
        radius = baseH * 0.68f,
        center = Offset(center.x + baseW * 0.15f, center.y + baseH * 0.22f)
    )
}

@Composable
fun NowPlayingWidget(
    playback: ActivePlayback,
    modifier: Modifier = Modifier
) {
    val artBitmap = remember(playback.art) { playback.art?.asImageBitmap() }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xE61E293B))
            .border(1.5.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        if (artBitmap != null) {
            Image(
                bitmap = artBitmap,
                contentDescription = "Cover",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
            Spacer(modifier = Modifier.width(12.dp))
        }

        Column(
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.widthIn(max = 210.dp)
        ) {
            Text(
                text = playback.title,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (playback.artist.isNotEmpty()) {
                Text(
                    text = playback.artist,
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MediaControlButton(
                onClick = {
                    try {
                        playback.controller?.transportControls?.skipToPrevious()
                    } catch (e: Exception) {}
                },
                label = "⏮"
            )

            MediaControlButton(
                onClick = {
                    try {
                        if (playback.isPlaying) {
                            playback.controller?.transportControls?.pause()
                        } else {
                            playback.controller?.transportControls?.play()
                        }
                    } catch (e: Exception) {}
                },
                label = if (playback.isPlaying) "⏸" else "▶",
                isPrimary = true
            )

            MediaControlButton(
                onClick = {
                    try {
                        playback.controller?.transportControls?.skipToNext()
                    } catch (e: Exception) {}
                },
                label = "⏭"
            )
        }
    }
}

@Composable
fun MediaControlButton(
    onClick: () -> Unit,
    label: String,
    isPrimary: Boolean = false
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.18f else 1.0f,
        label = "btnScale"
    )

    val bgColor = when {
        isFocused -> Color(0xFF10B981)
        isPrimary -> Color(0xFF334155)
        else -> Color(0xFF1E293B)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(34.dp)
            .scale(scale)
            .clip(CircleShape)
            .background(bgColor)
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) Color.White else Color(0x33FFFFFF),
                shape = CircleShape
            )
            .focusable(interactionSource = interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun AppIconTile(
    app: AppModel,
    width: Dp,
    height: Dp,
    focusRequester: FocusRequester? = null,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onKeyCode: ((Int) -> Boolean)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    LaunchedEffect(isFocused) {
        if (isFocused) {
            onFocused()
        }
    }

    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.12f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "tileScale"
    )

    val borderColor = if (isFocused) Color(0xFF60A5FA) else Color.Transparent

    val appBitmap = remember(app.packageName) {
        try {
            app.icon?.toBitmap(width = 360, height = 210)?.asImageBitmap()
        } catch (e: Exception) {
            null
        }
    }

    Box(
        modifier = Modifier
            .size(width = width, height = height)
            .scale(scale)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF1E293B))
            .border(3.dp, borderColor, RoundedCornerShape(14.dp))
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusable(interactionSource = interactionSource)
            .onKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown && onKeyCode != null) {
                    onKeyCode(keyEvent.nativeKeyEvent.keyCode)
                } else {
                    false
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    onFocused()
                    onClick()
                }
            )
    ) {
        if (appBitmap != null) {
            Image(
                bitmap = appBitmap,
                contentDescription = app.label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun ClockHeader(
    weather: WeatherState,
    modifier: Modifier = Modifier
) {
    var currentTime by remember { mutableStateOf("") }
    var currentDayAndDate by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
        val dayDateFormat = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault())
        while (true) {
            val now = Date()
            currentTime = timeFormat.format(now)
            currentDayAndDate = dayDateFormat.format(now)
            delay(1000)
        }
    }

    Column(modifier = modifier) {
        Text(
            text = currentTime,
            color = Color.White,
            fontSize = 42.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = currentDayAndDate,
            color = Color(0xFFE2E8F0),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
        if (weather.temperatureC != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "${weather.temperatureC}°C • ${weather.conditionLabel}",
                color = Color(0xFFCBD5E1),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun GloopMascot(
    eyeTargetRatio: Float,
    popTrigger: Int,
    isDancing: Boolean = false,
    hatType: HatType = HatType.NONE,
    isSleeping: Boolean = false,
    mascotColor: Color = Color(0xFF10B981)
) {
    val infiniteTransition = rememberInfiniteTransition(label = "mascotMotion")
    val animDuration = when {
        isSleeping -> 2600
        isDancing -> 480
        else -> 1400
    }

    val idleOffsetY by infiniteTransition.animateFloat(
        initialValue = if (isSleeping) -2f else (if (isDancing) -26f else -8f),
        targetValue = if (isSleeping) 2f else (if (isDancing) 10f else 4f),
        animationSpec = infiniteRepeatable(
            animation = tween(animDuration, easing = if (isDancing) FastOutLinearInEasing else EaseInOutSine),
            repeatMode = RepeatMode.Reverse
        ),
        label = "idleOffset"
    )

    val idleRotation by infiniteTransition.animateFloat(
        initialValue = if (isSleeping) -1f else (if (isDancing) -12f else -3f),
        targetValue = if (isSleeping) 1f else (if (isDancing) 12f else 3f),
        animationSpec = infiniteRepeatable(
            animation = tween(if (isDancing) animDuration * 2 else animDuration + 400, easing = EaseInOutSine),
            repeatMode = RepeatMode.Reverse
        ),
        label = "idleRotation"
    )

    val danceScaleY by infiniteTransition.animateFloat(
        initialValue = if (isDancing) 0.88f else (if (isSleeping) 0.98f else 1.0f),
        targetValue = if (isDancing) 1.12f else (if (isSleeping) 1.02f else 1.0f),
        animationSpec = infiniteRepeatable(
            animation = tween(animDuration, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "danceScaleY"
    )

    val blinkProgress by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.05f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 3600
                1f at 0
                1f at 3400
                0.05f at 3500
                1f at 3600
            },
            repeatMode = RepeatMode.Restart
        ),
        label = "blink"
    )

    val pupilOffsetX by animateFloatAsState(
        targetValue = (eyeTargetRatio - 0.5f) * 10f,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "pupilX"
    )

    val popScale = remember { Animatable(1f) }
    LaunchedEffect(popTrigger) {
        if (popTrigger > 0 && !isSleeping) {
            popScale.animateTo(1.32f, animationSpec = tween(100, easing = FastOutLinearInEasing))
            popScale.animateTo(0.85f, animationSpec = tween(90, easing = LinearOutSlowInEasing))
            popScale.animateTo(1.0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .offset(y = idleOffsetY.dp)
            .rotate(idleRotation)
            .scale(scaleX = popScale.value, scaleY = popScale.value * danceScaleY)
            .size(150.dp)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp)
                .size(110.dp)
                .background(
                    color = mascotColor,
                    shape = RoundedCornerShape(
                        topStart = 48.dp,
                        topEnd = 48.dp,
                        bottomStart = 34.dp,
                        bottomEnd = 34.dp
                    )
                )
        )

        Canvas(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp)
                .size(100.dp)
        ) {
            val eyeWidth = 7.dp.toPx()

            if (isSleeping) {
                drawArc(
                    color = Color(0x99000000),
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(size.width * 0.33f - eyeWidth, size.height * 0.40f),
                    size = Size(eyeWidth * 2, eyeWidth),
                    style = Stroke(width = 3.dp.toPx())
                )
                drawArc(
                    color = Color(0x99000000),
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(size.width * 0.67f - eyeWidth, size.height * 0.40f),
                    size = Size(eyeWidth * 2, eyeWidth),
                    style = Stroke(width = 3.dp.toPx())
                )
                drawArc(
                    color = Color(0x99000000),
                    startAngle = 20f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(size.width * 0.42f, size.height * 0.55f),
                    size = Size(size.width * 0.16f, size.height * 0.10f),
                    style = Stroke(width = 3.dp.toPx())
                )
            } else {
                val eyeHeight = (7.dp.toPx()) * blinkProgress
                val pupilShift = pupilOffsetX.dp.toPx()
                val lookDownY = 3.dp.toPx()

                drawOval(
                    color = Color.White,
                    topLeft = Offset(size.width * 0.33f - eyeWidth, size.height * 0.40f - eyeHeight),
                    size = Size(eyeWidth * 2, eyeHeight * 2)
                )
                if (blinkProgress > 0.35f) {
                    drawCircle(
                        color = Color.Black,
                        radius = eyeWidth * 0.52f,
                        center = Offset(size.width * 0.33f + pupilShift, size.height * 0.40f + lookDownY)
                    )
                }

                drawOval(
                    color = Color.White,
                    topLeft = Offset(size.width * 0.67f - eyeWidth, size.height * 0.40f - eyeHeight),
                    size = Size(eyeWidth * 2, eyeHeight * 2)
                )
                if (blinkProgress > 0.35f) {
                    drawCircle(
                        color = Color.Black,
                        radius = eyeWidth * 0.52f,
                        center = Offset(size.width * 0.67f + pupilShift, size.height * 0.40f + lookDownY)
                    )
                }

                val isExcited = popScale.value > 1.05f || isDancing
                if (isExcited) {
                    drawOval(
                        color = Color(0x99000000),
                        topLeft = Offset(size.width * 0.41f, size.height * 0.54f),
                        size = Size(size.width * 0.18f, size.height * 0.19f)
                    )
                } else {
                    drawArc(
                        color = Color(0x99000000),
                        startAngle = 15f,
                        sweepAngle = 150f,
                        useCenter = false,
                        topLeft = Offset(size.width * 0.38f, size.height * 0.52f),
                        size = Size(size.width * 0.24f, size.height * 0.16f),
                        style = Stroke(width = 4.dp.toPx())
                    )
                }
            }
        }

        if (isSleeping) {
            val zzzOffset by infiniteTransition.animateFloat(
                initialValue = 0f,
                targetValue = -16f,
                animationSpec = infiniteRepeatable(
                    animation = tween(2200, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "zzzAnim"
            )
            Text(
                text = "z z Z",
                color = Color(0x99FFFFFF),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 10.dp, y = (10 + zzzOffset).dp)
            )
        }

        if (hatType != HatType.NONE) {
            Canvas(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .size(width = 110.dp, height = 55.dp)
                    .offset(y = (-6).dp)
            ) {
                when (hatType) {
                    HatType.PARTY -> {
                        val hatPath = Path().apply {
                            moveTo(size.width * 0.50f, 4f)
                            lineTo(size.width * 0.28f, size.height * 0.88f)
                            lineTo(size.width * 0.72f, size.height * 0.88f)
                            close()
                        }
                        drawPath(path = hatPath, color = Color(0xFFF59E0B))
                        drawCircle(
                            color = Color(0xFFEC4899),
                            radius = 6.dp.toPx(),
                            center = Offset(size.width * 0.50f, 4f)
                        )
                    }

                    HatType.CHRISTMAS -> {
                        val santaPath = Path().apply {
                            moveTo(size.width * 0.24f, size.height * 0.74f)
                            cubicTo(
                                size.width * 0.30f, size.height * 0.15f,
                                size.width * 0.65f, size.height * 0.10f,
                                size.width * 0.82f, size.height * 0.35f
                            )
                            lineTo(size.width * 0.76f, size.height * 0.74f)
                            close()
                        }
                        drawPath(path = santaPath, color = Color(0xFFDC2626))
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(size.width * 0.20f, size.height * 0.68f),
                            size = Size(size.width * 0.60f, size.height * 0.22f),
                            cornerRadius = CornerRadius(10.dp.toPx())
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 7.dp.toPx(),
                            center = Offset(size.width * 0.84f, size.height * 0.38f)
                        )
                    }

                    HatType.SCROOGE_NIGHTCAP -> {
                        val nightcapPath = Path().apply {
                            moveTo(size.width * 0.24f, size.height * 0.75f)
                            cubicTo(
                                size.width * 0.28f, size.height * 0.05f,
                                size.width * 0.75f, size.height * 0.05f,
                                size.width * 0.86f, size.height * 0.65f
                            )
                            lineTo(size.width * 0.76f, size.height * 0.75f)
                            close()
                        }
                        drawPath(path = nightcapPath, color = Color(0xFF1E3A8A))
                        drawRoundRect(
                            color = Color(0xFFE2E8F0),
                            topLeft = Offset(size.width * 0.20f, size.height * 0.70f),
                            size = Size(size.width * 0.60f, size.height * 0.20f),
                            cornerRadius = CornerRadius(8.dp.toPx())
                        )
                        drawCircle(
                            color = Color(0xFFE2E8F0),
                            radius = 6.dp.toPx(),
                            center = Offset(size.width * 0.86f, size.height * 0.68f)
                        )
                    }

                    HatType.NONE -> {}
                }
            }
        }
    }
}
