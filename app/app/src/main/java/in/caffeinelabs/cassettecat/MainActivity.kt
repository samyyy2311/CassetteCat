package `in`.caffeinelabs.cassettecat

import kotlinx.coroutines.flow.first
import `in`.caffeinelabs.cassettecat.data.OnboardingRepository
import androidx.compose.runtime.produceState
import android.os.SystemClock
import android.app.Activity
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferencesRepository
import `in`.caffeinelabs.cassettecat.data.settings.AppTheme
import `in`.caffeinelabs.cassettecat.data.settings.shownTheme
import androidx.compose.foundation.isSystemInDarkTheme
import `in`.caffeinelabs.cassettecat.data.settings.accentColor
import `in`.caffeinelabs.cassettecat.data.settings.wallpaperAccentColor
import `in`.caffeinelabs.cassettecat.ui.widget.CassetteWidgetProvider
import `in`.caffeinelabs.cassettecat.ui.navigation.CassetteCatNavHost
import `in`.caffeinelabs.cassettecat.ui.theme.CassetteCatTheme
import `in`.caffeinelabs.cassettecat.ui.util.LocalAppPreferences
import `in`.caffeinelabs.cassettecat.ui.util.LocalEffectsLevel
import `in`.caffeinelabs.cassettecat.ui.util.layoutScale
import `in`.caffeinelabs.cassettecat.ui.util.withSizeFor
import `in`.caffeinelabs.cassettecat.ui.util.rememberEffectsLevel
import `in`.caffeinelabs.cassettecat.ui.util.ScreenshotCaptureEvents
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

object AppShortcutAction {
    const val SHUFFLE_ALL = "in.caffeinelabs.cassettecat.action.SHUFFLE_ALL"
    const val PLAY_FAVORITES = "in.caffeinelabs.cassettecat.action.PLAY_FAVORITES"
    const val PLAY_RADIO_FAVORITES = "in.caffeinelabs.cassettecat.action.PLAY_RADIO_FAVORITES"
    const val PLAY_MEDIA = "in.caffeinelabs.cassettecat.action.PLAY_MEDIA"
    const val OPEN_REWIND = "in.caffeinelabs.cassettecat.action.OPEN_REWIND"
    const val OPEN_UPDATE = "in.caffeinelabs.cassettecat.action.OPEN_UPDATE"
    // Never trusted from an incoming intent's action.
    const val PLAY_FILE = "in.caffeinelabs.cassettecat.action.PLAY_FILE"
    val all = setOf(SHUFFLE_ALL, PLAY_FAVORITES, PLAY_RADIO_FAVORITES, PLAY_MEDIA, OPEN_REWIND, OPEN_UPDATE)
}

private const val REQUEST_WAITING = "request_waiting"
private const val SPLASH_TIMEOUT_MS = 3_000L

class MainActivity : ComponentActivity() {
    private val shortcutAction = mutableStateOf<String?>(null)
    private val shortcutQuery = mutableStateOf<String?>(null)
    private val shortcutMediaType = mutableStateOf<String?>(null)
    private val shortcutArtist = mutableStateOf<String?>(null)
    // ScreenCaptureCallback crashes on class verification below API 34.
    private val screenshotCallback: Activity.ScreenCaptureCallback? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Activity.ScreenCaptureCallback { ScreenshotCaptureEvents.notifyCaptured() }
        } else {
            null
        }

    private var layoutScale = 1f
    private var lightTheme = false
    private var preferencesLoaded = false
    private val systemBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { !lightTheme }

    private fun applySystemBars(lightTheme: Boolean) {
        this.lightTheme = lightTheme
        enableEdgeToEdge(statusBarStyle = systemBarStyle, navigationBarStyle = systemBarStyle)
    }

    override fun attachBaseContext(newBase: Context) {
        layoutScale = newBase.layoutScale()
        if (layoutScale != 1f) {
            // Set before super, as Huawei reads the resources there and it's too late after that.
            applyOverrideConfiguration(Configuration().apply {
                // A new Configuration has a font scale of 1; 0 keeps the one the user chose.
                fontScale = 0f
                densityDpi = (newBase.resources.configuration.densityDpi * layoutScale).roundToInt()
            })
        }
        super.attachBaseContext(newBase)
    }

    // A foldable's other screen may need another scale.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (layoutScale() != layoutScale) recreate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        applySystemBars(lightTheme = false)
        super.onCreate(savedInstanceState)
        // Android redelivers the request when it recreates the activity.
        val unhandled = savedInstanceState?.getBoolean(REQUEST_WAITING) ?: (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0)
        if (unhandled) handleShortcutIntent(intent)
        keepOpenOnBack()
        requestHighestRefreshRate()
        holdSplashUntilPreferencesLoad()
        lifecycleScope.launch {
            AppPreferencesRepository(applicationContext).preferences
                .map { it.accentColor(wallpaperAccentColor(applicationContext)).toInt() }
                .distinctUntilChanged()
                .collect { CassetteWidgetProvider.setAccent(applicationContext, it) }
        }
        setContent {
            val context = LocalContext.current
            val appPreferencesRepository = remember { AppPreferencesRepository(context) }
            val onboardingCompleted by produceState<Boolean?>(null) { value = OnboardingRepository(context).onboardingCompleted.first() }
            // Avoids a frame of the default theme before the saved one loads.
            val preferences = appPreferencesRepository.preferences.collectAsStateWithLifecycle(initialValue = null).value
                ?: return@setContent
            val completed = onboardingCompleted ?: return@setContent
            SideEffect { preferencesLoaded = true }
            val theme = preferences.shownTheme(isSystemInDarkTheme())
            val lightTheme = theme == AppTheme.LIGHT
            LaunchedEffect(lightTheme) { applySystemBars(lightTheme) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                LaunchedEffect(preferences.appTheme) {
                    splashScreen.setSplashScreenTheme(
                        when (preferences.appTheme) {
                            AppTheme.LIGHT -> R.style.Theme_CassetteCat_SplashLight
                            AppTheme.SYSTEM -> R.style.Theme_CassetteCat_SplashSystem
                            AppTheme.DARK, AppTheme.PURE_BLACK -> R.style.Theme_CassetteCat
                        }
                    )
                }
            }

            val configuration = LocalConfiguration.current
            CompositionLocalProvider(
                LocalConfiguration provides remember(configuration) { configuration.withSizeFor(layoutScale) },
                LocalAppPreferences provides preferences,
                LocalEffectsLevel provides rememberEffectsLevel(preferences)
            ) {
                CassetteCatTheme(
                    accent = preferences.themeAccent,
                    customAccentColor = preferences.customAccentColor,
                    appTheme = theme,
                    appFontFamily = preferences.appFontFamily
                ) {
                    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        CassetteCatNavHost(
                            onboardingCompleted = completed,
                            shortcutAction = shortcutAction.value,
                            shortcutQuery = shortcutQuery.value,
                            shortcutMediaType = shortcutMediaType.value,
                            shortcutArtist = shortcutArtist.value,
                            onShortcutHandled = {
                                shortcutAction.value = null
                                shortcutQuery.value = null
                                shortcutMediaType.value = null
                                shortcutArtist.value = null
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }

    // Back from the first page only backgrounds the app, so autoplay and the sleep timer keep running.
    private fun keepOpenOnBack() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) return
        // Added before the pages' callbacks, so it only gets the presses they leave.
        onBackPressedDispatcher.addCallback(this) {
            if (isTaskRoot) moveTaskToBack(true) else finish()
        }
    }

    private fun holdSplashUntilPreferencesLoad() {
        val giveUpAt = SystemClock.elapsedRealtime() + SPLASH_TIMEOUT_MS
        val content = findViewById<View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (!preferencesLoaded && SystemClock.elapsedRealtime() < giveUpAt) return false
                content.viewTreeObserver.removeOnPreDrawListener(this)
                return true
            }
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(REQUEST_WAITING, shortcutAction.value != null)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShortcutIntent(intent)
    }

    private fun handleShortcutIntent(intent: Intent?) {
        // Voice assistants send "Play ... on CassetteCat" as a media search in SearchManager.QUERY.
        val openedFile = intent?.data?.takeIf { intent.action == Intent.ACTION_VIEW }
        if (openedFile != null) {
            shortcutAction.value = AppShortcutAction.PLAY_FILE
            shortcutQuery.value = openedFile.toString()
            shortcutMediaType.value = null
            shortcutArtist.value = null
            return
        }
        if (intent?.action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) {
            val artist = intent.getStringExtra(MediaStore.EXTRA_MEDIA_ARTIST)
            val (mediaType, query) = when (intent.getStringExtra(MediaStore.EXTRA_MEDIA_FOCUS)) {
                MediaStore.Audio.Media.ENTRY_CONTENT_TYPE -> "SONG" to intent.getStringExtra(MediaStore.EXTRA_MEDIA_TITLE)
                MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE -> "ALBUM" to intent.getStringExtra(MediaStore.EXTRA_MEDIA_ALBUM)
                MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE -> "ARTIST" to artist
                MediaStore.Audio.Playlists.ENTRY_CONTENT_TYPE -> "PLAYLIST" to intent.getStringExtra(MediaStore.EXTRA_MEDIA_PLAYLIST)
                else -> null to null
            }
            shortcutAction.value = AppShortcutAction.PLAY_MEDIA
            shortcutQuery.value = query ?: intent.getStringExtra(SearchManager.QUERY)
            shortcutMediaType.value = mediaType.takeIf { query != null }
            shortcutArtist.value = artist.takeIf { mediaType == "SONG" }
            return
        }
        shortcutAction.value = intent?.action?.takeIf { it in AppShortcutAction.all }
        shortcutQuery.value = intent?.getStringExtra("query")
        shortcutMediaType.value = intent?.getStringExtra("mediaType")
        shortcutArtist.value = null
    }

    private fun requestHighestRefreshRate() {
        @Suppress("DEPRECATION")
        val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display else windowManager.defaultDisplay
        val highestRefreshRate = display?.supportedModes?.maxOfOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.apply { preferredRefreshRate = highestRefreshRate }
    }

    override fun onStart() {
        super.onStart()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            screenshotCallback?.let { runCatching { registerScreenCaptureCallback(mainExecutor, it) } }
        }
    }

    override fun onResume() {
        super.onResume()
        requestHighestRefreshRate()
    }

    override fun onStop() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            screenshotCallback?.let { runCatching { unregisterScreenCaptureCallback(it) } }
        }
        super.onStop()
    }
}
