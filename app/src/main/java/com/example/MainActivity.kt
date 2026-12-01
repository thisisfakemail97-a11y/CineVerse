package com.example

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.CineverseRepository
import com.example.data.MovieItem
import com.example.ui.components.CineverseBottomNavBar
import com.example.ui.components.LiquidGlassAtmosphere
import com.example.ui.components.LockedFolderAuthDialog
import com.example.ui.components.LockedFolderAuthManager
import com.example.ui.components.LockedFolderAuthRequest
import com.example.ui.components.LockedFolderVisibility
import com.example.ui.detail.MovieDetailScreen
import com.example.ui.diary.DiaryScreen
import com.example.ui.home.HomeScreen
import com.example.ui.library.LibraryScreen
import com.example.ui.mood.MoodDiscoveryScreen
import com.example.ui.profile.ProfileScreen
import com.example.ui.search.SearchScreen
import com.example.ui.stats.StatsScreen
import com.example.ui.theme.CineverseTheme
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.triggerScaledHapticPulse
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import kotlinx.coroutines.delay
import kotlin.math.abs

private const val TAG = "AppCheckInit"
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

val ORDERED_SWIPE_TAB_ROUTES: List<String> = listOf(
    "home",
    "search",
    "library",
    "diary",
    "profile"
)

/**
 * Resolves the next tab route when the user swipes horizontally across the screen:
 * - Swiping right-to-left (`totalDx <= -thresholdPx`) advances: Home -> Search -> Library -> Movie Diary -> Settings
 * - Swiping left-to-right (`totalDx >= thresholdPx`) goes back: Settings -> Movie Diary -> Library -> Search -> Home
 */
fun resolveSwipeTabNavigation(
    currentRoute: String,
    totalDx: Float,
    totalDy: Float = 0f,
    thresholdPx: Float = 110f
): String {
    val currentIndex = ORDERED_SWIPE_TAB_ROUTES.indexOf(currentRoute)
    if (currentIndex == -1) return currentRoute
    if (abs(totalDx) < thresholdPx || abs(totalDx) < abs(totalDy) * 1.35f) {
        return currentRoute
    }
    return if (totalDx < 0f) {
        // Right-to-left swipe -> go to the next tab on the right
        ORDERED_SWIPE_TAB_ROUTES[(currentIndex + 1).coerceAtMost(ORDERED_SWIPE_TAB_ROUTES.lastIndex)]
    } else {
        // Left-to-right swipe -> go to the previous tab on the left
        ORDERED_SWIPE_TAB_ROUTES[(currentIndex - 1).coerceAtLeast(0)]
    }
}

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        // 1. Ensure FirebaseApp is initialized
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }

        if (BuildConfig.DEBUG) {
            // 2. Debug: Read debug token from Intent extra
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)

            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = FirebaseApp.getInstance().persistenceKey
                val prefs = context.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // CRITICAL: MUST use commit() instead of apply() so the secret is written
                // synchronously before DebugAppCheckProviderFactory reads it.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                Log.d(TAG, "App Check debug secret configured successfully.")
            } else {
                Log.w(TAG, "No debug token found in Intent extra.")
            }

            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            Log.d(TAG, "DebugAppCheckProviderFactory installed.")
        } else {
            // 3. Release: Look up recaptcha_site_key safely without throwing Resources.NotFoundException
            val resId = context.resources.getIdentifier(RECAPTCHA_SITE_KEY_RES, "string", context.packageName)
            if (resId != 0) {
                val siteKey = context.getString(resId)
                if (siteKey.isNotBlank()) {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                    )
                    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
                } else {
                    Log.e(TAG, "recaptcha_site_key resource string is blank.")
                }
            } else {
                Log.e(TAG, "recaptcha_site_key string resource not found in package.")
            }
        }
    } catch (e: Exception) {
        // Log explicitly to keep App Check attestation failures visible
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}

class MainActivity : FragmentActivity() {
    override fun onStop() {
        super.onStop()
        // Auto-relock the Locked Folder whenever the app goes to background or closes
        CineverseRepository.getInstance(this).lockLockedFolder()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before any UI or Firebase operations
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        // Request smooth 90fps+ display refresh rate when supported by the device display
        try {
            window.attributes = window.attributes.apply {
                preferredRefreshRate = 90f
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val modes = display?.supportedModes.orEmpty()
                    val best90OrHigher = modes
                        .filter { it.refreshRate >= 89f }
                        .minByOrNull { kotlin.math.abs(it.refreshRate - 90f) }
                        ?: modes.maxByOrNull { it.refreshRate }
                    if (best90OrHigher != null) {
                        preferredDisplayModeId = best90OrHigher.modeId
                    }
                }
            }
        } catch (_: Exception) {
            // Fallback to default system refresh rate
        }

        val repository = CineverseRepository.getInstance(this)
        val prefs = getSharedPreferences("cineverse_vault", Context.MODE_PRIVATE)
        val savedThemeName = prefs.getString("selected_theme_mode", ThemeMode.LIQUID_GLASS.name) ?: ThemeMode.LIQUID_GLASS.name
        val initialThemeMode = try {
            ThemeMode.valueOf(savedThemeName)
        } catch (e: Exception) {
            ThemeMode.LIQUID_GLASS
        }
        val initialGlassTransparency = prefs.getFloat("glass_transparency", 0.40f).coerceIn(0f, 1f)
        val defaultAccentArgb = Color(0xFF54C8F5).toArgb()
        val savedAccentArgb = prefs.getInt("selected_accent_color_argb", defaultAccentArgb)
        val initialAccentColor = Color(savedAccentArgb)
        val initialHapticsEnabled = prefs.getBoolean("haptics_enabled", true)
        val initialHapticStrength = prefs.getFloat(
            "haptic_strength",
            if (initialHapticsEnabled) 0.75f else 0f
        ).coerceIn(0f, 1f)
        val initialHoldToSelectSeconds = prefs.getFloat("hold_to_select_seconds", 0.8f).coerceIn(0.5f, 2.0f)
        com.example.ui.profile.AppIconManager.syncLauncherComponentState(this)

        setContent {
            var currentThemeMode by remember { mutableStateOf(initialThemeMode) }
            var glassTransparency by remember { mutableFloatStateOf(initialGlassTransparency) }
            var customAccentColor by remember { mutableStateOf(initialAccentColor) }
            var hapticsEnabled by remember { mutableStateOf(initialHapticsEnabled) }
            var hapticStrength by remember { mutableFloatStateOf(initialHapticStrength) }
            var lastNonZeroHapticStrength by remember {
                mutableFloatStateOf(if (initialHapticStrength > 0.005f) initialHapticStrength else 0.75f)
            }
            var holdToSelectSeconds by remember { mutableFloatStateOf(initialHoldToSelectSeconds) }
            var currentRoute by remember { mutableStateOf("home") }
            var selectedMovie by remember { mutableStateOf<MovieItem?>(null) }
            var showMoodScreen by remember { mutableStateOf(false) }
            var moodInitialTab by remember { mutableStateOf("mood") }

            // Live persistent user library, diary timeline, viewing history, and Firebase user
            val userLibrary by repository.userLibrary.collectAsStateWithLifecycle()
            val diaryEntries by repository.diaryEntries.collectAsStateWithLifecycle()
            val viewingHistory by repository.viewingHistory.collectAsStateWithLifecycle()
            val activeSoundtrack by repository.activeSoundtrack.collectAsStateWithLifecycle()
            val currentFirebaseUser by repository.currentUser.collectAsStateWithLifecycle()
            val isLockedFolderUnlocked by repository.isLockedFolderUnlocked.collectAsStateWithLifecycle()

            // Locked Folder modal authentication state
            var activeVaultAuthRequest by remember { mutableStateOf<LockedFolderAuthRequest?>(null) }
            var pendingLockMovie by remember { mutableStateOf<MovieItem?>(null) }
            var openLockedFolderOnUnlock by remember { mutableStateOf(false) }
            var libraryOpenLockedFolderSignal by remember { mutableIntStateOf(0) }

            // Centralized strict visibility rules:
            // - Home ALWAYS hides locked movies (even when the Locked Folder is unlocked)
            // - All other surfaces hide locked movies while locked, and reveal them once unlocked
            val homeLibrary = remember(userLibrary) {
                LockedFolderVisibility.filterForHome(userLibrary)
            }
            val visibleLibrary = remember(userLibrary, isLockedFolderUnlocked) {
                LockedFolderVisibility.filterForApp(userLibrary, isLockedFolderUnlocked)
            }
            val visibleDiary = remember(diaryEntries, userLibrary, isLockedFolderUnlocked) {
                LockedFolderVisibility.filterDiaryEntries(diaryEntries, userLibrary, isLockedFolderUnlocked)
            }
            val visibleHistory = remember(viewingHistory, userLibrary, isLockedFolderUnlocked) {
                LockedFolderVisibility.filterViewingHistory(viewingHistory, userLibrary, isLockedFolderUnlocked)
            }

            // If the Locked Folder auto-relocks while viewing a locked movie's detail page, exit cleanly
            LaunchedEffect(isLockedFolderUnlocked, selectedMovie, userLibrary) {
                val openMovie = selectedMovie
                if (!isLockedFolderUnlocked && openMovie != null) {
                    val liveItem = userLibrary.find { it.id == openMovie.id || it.title.equals(openMovie.title, ignoreCase = true) }
                    if (liveItem?.isLocked == true || openMovie.isLocked) {
                        selectedMovie = null
                    }
                }
            }

            val requestToggleMovieLocked: (MovieItem) -> Unit = { target ->
                val liveItem = userLibrary.find { it.id == target.id || it.title.equals(target.title, ignoreCase = true) } ?: target
                if (!liveItem.isLocked) {
                    if (!LockedFolderAuthManager.isPinConfigured(this@MainActivity)) {
                        pendingLockMovie = liveItem
                        openLockedFolderOnUnlock = false
                        activeVaultAuthRequest = LockedFolderAuthRequest.SETUP_NEW_PIN
                    } else {
                        repository.setMovieLocked(liveItem, true)
                        Toast.makeText(this@MainActivity, "Moved \"${liveItem.title}\" to Locked Folder", Toast.LENGTH_SHORT).show()
                        if (selectedMovie?.id == liveItem.id && !isLockedFolderUnlocked) {
                            selectedMovie = null
                        } else if (selectedMovie?.id == liveItem.id) {
                            selectedMovie = liveItem.copy(isLocked = true)
                        }
                    }
                } else {
                    repository.setMovieLocked(liveItem, false)
                    Toast.makeText(this@MainActivity, "Removed \"${liveItem.title}\" from Locked Folder", Toast.LENGTH_SHORT).show()
                    if (selectedMovie?.id == liveItem.id) {
                        selectedMovie = liveItem.copy(isLocked = false)
                    }
                }
            }

            // Silent auto-login only after first frame + SurfaceSyncGroup settles and only if user previously opted in
            LaunchedEffect(Unit) {
                if (repository.getCurrentUserId() == null && prefs.getBoolean("google_auto_signin_opted_in", false)) {
                    withFrameNanos { }
                    delay(1500)
                    if (repository.getCurrentUserId() == null) {
                        try {
                            val googleIdOption = GetGoogleIdOption.Builder()
                                .setFilterByAuthorizedAccounts(true)
                                .setServerClientId(getString(R.string.default_web_client_id))
                                .setAutoSelectEnabled(true)
                                .build()
                            val request = GetCredentialRequest.Builder()
                                .addCredentialOption(googleIdOption)
                                .build()
                            val result = CredentialManager.create(this@MainActivity)
                                .getCredential(this@MainActivity, request)
                            val cred = result.credential
                            if (cred is CustomCredential &&
                                cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                            ) {
                                val googleCred = GoogleIdTokenCredential.createFrom(cred.data)
                                repository.signInWithGoogleIdToken(googleCred.idToken)
                            }
                        } catch (_: Exception) {
                            // Silent attempt only; user can explicitly sign in via Personal Hub
                        }
                    }
                }
            }

            val haptic = LocalHapticFeedback.current
            val latestRoute by rememberUpdatedState(currentRoute)
            val latestHaptics by rememberUpdatedState(hapticsEnabled)
            val latestHapticStrength by rememberUpdatedState(hapticStrength)

            // Handle system back gesture:
            // Whenever on any screen other than Home (or inside Movie Detail / Mood overlay),
            // pressing Back lands on the Home screen first instead of closing the app directly.
            // Once on the Home screen, BackHandler is disabled so pressing Back closes the app.
            BackHandler(enabled = selectedMovie != null || showMoodScreen || currentRoute != "home") {
                if (hapticsEnabled && hapticStrength > 0.005f) {
                    if (!triggerScaledHapticPulse(this@MainActivity, hapticStrength)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
                val (nextMovie, nextMood, nextRoute) = resolveBackNavigation(
                    selectedMovie = selectedMovie,
                    showMoodScreen = showMoodScreen,
                    currentRoute = currentRoute
                )
                selectedMovie = nextMovie
                showMoodScreen = nextMood
                currentRoute = nextRoute
            }

            CineverseTheme(
                themeMode = currentThemeMode,
                glassTransparency = glassTransparency,
                accentColor = customAccentColor,
                hapticsEnabled = hapticsEnabled,
                hapticStrength = hapticStrength,
                holdToSelectSeconds = holdToSelectSeconds
            ) {
                LiquidGlassAtmosphere(
                    accentColor = customAccentColor,
                    overlay = {
                        if (selectedMovie == null && !showMoodScreen) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .widthIn(max = 680.dp)
                                    .fillMaxWidth()
                            ) {
                                CineverseBottomNavBar(
                                    currentRoute = currentRoute,
                                    accentColor = customAccentColor,
                                    onNavigate = { route ->
                                        currentRoute = route
                                        selectedMovie = null
                                        showMoodScreen = false
                                    }
                                )
                            }
                        }
                    }
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        Box(
                            modifier = Modifier
                                .widthIn(max = 680.dp)
                                .fillMaxSize()
                                // Horizontal left/right swipe across all 5 main tabs:
                                // Home <-> Search <-> Library <-> Movie Diary <-> Settings
                                // Observes unconsumed horizontal gestures on PointerEventPass.Final so child
                                // Sliders, LazyRows, and drag-and-drop gestures work without interference.
                                .pointerInput(selectedMovie == null && !showMoodScreen) {
                                    if (selectedMovie != null || showMoodScreen) return@pointerInput
                                    val minSwipeDistancePx = 76.dp.toPx()
                                    awaitPointerEventScope {
                                        var startPos: Offset? = null
                                        var latestPos: Offset? = null
                                        var consumedByChild = false

                                        while (true) {
                                            val event = awaitPointerEvent(PointerEventPass.Final)
                                            val change = event.changes.firstOrNull() ?: continue

                                            if (change.pressed) {
                                                if (startPos == null) {
                                                    startPos = change.position
                                                    latestPos = change.position
                                                    consumedByChild = false
                                                } else {
                                                    latestPos = change.position
                                                    // If a horizontal child widget (e.g. Slider, LazyRow, Reorderable item)
                                                    // consumed the horizontal movement, do not trigger a tab swipe
                                                    val stepDx = abs(change.position.x - change.previousPosition.x)
                                                    val stepDy = abs(change.position.y - change.previousPosition.y)
                                                    if (change.isConsumed && stepDx > stepDy) {
                                                        consumedByChild = true
                                                    }
                                                }
                                            } else {
                                                val s = startPos
                                                val e = latestPos ?: change.position
                                                if (s != null && !consumedByChild) {
                                                    val totalDx = e.x - s.x
                                                    val totalDy = e.y - s.y
                                                    val nextTab = resolveSwipeTabNavigation(
                                                        currentRoute = latestRoute,
                                                        totalDx = totalDx,
                                                        totalDy = totalDy,
                                                        thresholdPx = minSwipeDistancePx
                                                    )
                                                    if (nextTab != latestRoute) {
                                                        if (latestHaptics && latestHapticStrength > 0.005f) {
                                                            if (!triggerScaledHapticPulse(this@MainActivity, latestHapticStrength)) {
                                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            }
                                                        }
                                                        currentRoute = nextTab
                                                    }
                                                }
                                                startPos = null
                                                latestPos = null
                                                consumedByChild = false
                                            }
                                        }
                                    }
                                }
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize()
                            ) {
                                when {
                                    selectedMovie != null -> {
                                        val rawMovie = selectedMovie!!
                                        val movie = userLibrary.find {
                                            it.id == rawMovie.id || it.title.equals(rawMovie.title, ignoreCase = true)
                                        } ?: rawMovie
                                        val inWatchlist = userLibrary.any {
                                            (it.id == movie.id || it.title.equals(movie.title, ignoreCase = true)) &&
                                                    (it.userStatus.equals("Watchlist", ignoreCase = true) || it.userStatus.isBlank())
                                        }
                                        val isWatched = userLibrary.any {
                                            (it.id == movie.id || it.title.equals(movie.title, ignoreCase = true)) &&
                                                    it.userStatus.equals("Watched", ignoreCase = true)
                                        }

                                        MovieDetailScreen(
                                            movie = movie,
                                            onBack = { selectedMovie = null },
                                            isInWatchlist = inWatchlist,
                                            isWatched = isWatched,
                                            isLocked = movie.isLocked,
                                            onToggleLocked = { requestToggleMovieLocked(it) },
                                            onToggleWatchlist = { target ->
                                                val existing = userLibrary.find { it.id == target.id || it.title.equals(target.title, ignoreCase = true) }
                                                if (existing != null && existing.userStatus == "Watchlist") {
                                                    repository.removeFromLibrary(existing.id)
                                                } else {
                                                    repository.addToWatchlist(target)
                                                }
                                            },
                                            onLogWatched = { target, rating, review ->
                                                repository.markWatched(target, rating, review)
                                            },
                                            onLogRewatch = { target, rating, notes, date ->
                                                repository.logRewatch(target, rating, notes, date)
                                            },
                                            onRelatedMovieClick = { title ->
                                                val found = visibleLibrary.find { it.title.equals(title, ignoreCase = true) }
                                                if (found != null) selectedMovie = found
                                            },
                                            onConnectedMovieSelect = { connected ->
                                                selectedMovie = connected
                                            }
                                        )
                                    }
                                    showMoodScreen -> {
                                        MoodDiscoveryScreen(
                                            allMovies = visibleLibrary,
                                            onMovieClick = { selectedMovie = it },
                                            onAddToWatchlist = { repository.addToWatchlist(it) },
                                            onFeedback = { movie, fb -> repository.recordRecommendationFeedback(movie, fb) },
                                            onBack = { showMoodScreen = false },
                                            initialTab = moodInitialTab
                                        )
                                    }
                                    else -> {
                                        AnimatedContent(
                                            targetState = currentRoute,
                                            transitionSpec = {
                                                val initialIdx = ORDERED_SWIPE_TAB_ROUTES.indexOf(initialState)
                                                val targetIdx = ORDERED_SWIPE_TAB_ROUTES.indexOf(targetState)
                                                val isMovingRight = targetIdx >= initialIdx
                                                if (isMovingRight) {
                                                    (slideInHorizontally(
                                                        animationSpec = tween(300, easing = FastOutSlowInEasing),
                                                        initialOffsetX = { fullWidth -> fullWidth / 4 }
                                                    ) + scaleIn(
                                                        initialScale = 0.94f,
                                                        animationSpec = tween(320, easing = FastOutSlowInEasing)
                                                    ) + fadeIn(tween(260))) togetherWith
                                                            (slideOutHorizontally(
                                                                animationSpec = tween(280, easing = FastOutSlowInEasing),
                                                                targetOffsetX = { fullWidth -> -fullWidth / 4 }
                                                            ) + scaleOut(
                                                                targetScale = 0.95f,
                                                                animationSpec = tween(260, easing = FastOutSlowInEasing)
                                                            ) + fadeOut(tween(200)))
                                                } else {
                                                    (slideInHorizontally(
                                                        animationSpec = tween(300, easing = FastOutSlowInEasing),
                                                        initialOffsetX = { fullWidth -> -fullWidth / 4 }
                                                    ) + scaleIn(
                                                        initialScale = 0.94f,
                                                        animationSpec = tween(320, easing = FastOutSlowInEasing)
                                                    ) + fadeIn(tween(260))) togetherWith
                                                            (slideOutHorizontally(
                                                                animationSpec = tween(280, easing = FastOutSlowInEasing),
                                                                targetOffsetX = { fullWidth -> fullWidth / 4 }
                                                            ) + scaleOut(
                                                                targetScale = 0.95f,
                                                                animationSpec = tween(260, easing = FastOutSlowInEasing)
                                                            ) + fadeOut(tween(200)))
                                                }
                                            },
                                            label = "main_tab_swipe_transition"
                                        ) { activeRoute ->
                                            when (activeRoute) {
                                                "home" -> HomeScreen(
                                                    userLibrary = homeLibrary,
                                                    onMovieClick = { selectedMovie = it },
                                                    onSearchClick = { currentRoute = "search" },
                                                    onMoodClick = {
                                                        moodInitialTab = "mood"
                                                        showMoodScreen = true
                                                    },
                                                    onWatchlistClick = { currentRoute = "library" },
                                                    onSecretLockedFolderTrigger = {
                                                        if (isLockedFolderUnlocked) {
                                                            currentRoute = "library"
                                                            libraryOpenLockedFolderSignal += 1
                                                        } else {
                                                            openLockedFolderOnUnlock = true
                                                            activeVaultAuthRequest = LockedFolderAuthRequest.UNLOCK
                                                        }
                                                    },
                                                    onToggleLockMovie = { requestToggleMovieLocked(it) }
                                                )
                                                "search" -> SearchScreen(
                                                    userLibrary = visibleLibrary,
                                                    onMovieClick = { selectedMovie = it },
                                                    onAddToWatchlist = { repository.addToWatchlist(it) },
                                                    onMarkWatched = { repository.markWatched(it, rating = 8, review = "Watched via Social Extractor") }
                                                )
                                                "library" -> LibraryScreen(
                                                    userLibrary = visibleLibrary,
                                                    onMovieClick = { selectedMovie = it },
                                                    onExploreClick = { currentRoute = "search" },
                                                    onUpdateStatus = { id, status -> repository.updateStatus(id, status) },
                                                    onRemoveMovie = { id -> repository.removeFromLibrary(id) },
                                                    onLogRewatch = { movie, rating, notes, date ->
                                                        repository.logRewatch(movie, rating, notes, date)
                                                    },
                                                    onUpdateRating = { id, rating -> repository.updateRating(id, rating) },
                                                    isLockedFolderUnlocked = isLockedFolderUnlocked,
                                                    openLockedFolderSignal = libraryOpenLockedFolderSignal,
                                                    onRequestUnlockLockedFolder = {
                                                        openLockedFolderOnUnlock = true
                                                        activeVaultAuthRequest = LockedFolderAuthRequest.UNLOCK
                                                    },
                                                    onLockNow = {
                                                        repository.lockLockedFolder()
                                                        Toast.makeText(this@MainActivity, "Locked Folder locked", Toast.LENGTH_SHORT).show()
                                                    },
                                                    onRequestChangePin = {
                                                        activeVaultAuthRequest = LockedFolderAuthRequest.CHANGE_PIN
                                                    },
                                                    onToggleLockMovie = { requestToggleMovieLocked(it) }
                                                )
                                                "diary" -> DiaryScreen(
                                                    diaryEntries = visibleDiary,
                                                    userLibrary = visibleLibrary,
                                                    onMovieClick = { selectedMovie = it },
                                                    onExploreClick = { currentRoute = "search" },
                                                    onAddEntry = { repository.addDiaryEntry(it) },
                                                    onUpdateEntry = { repository.updateDiaryEntry(it) },
                                                    onDeleteEntry = { repository.deleteDiaryEntry(it) }
                                                )
                                                "stats" -> StatsScreen(
                                                    userLibrary = visibleLibrary,
                                                    onExploreClick = { currentRoute = "search" }
                                                )
                                                "profile" -> ProfileScreen(
                                                    currentThemeMode = currentThemeMode,
                                                    onThemeModeChange = { newMode ->
                                                        currentThemeMode = newMode
                                                        prefs.edit().putString("selected_theme_mode", newMode.name).apply()
                                                    },
                                                    currentAccentColor = customAccentColor,
                                                    onAccentColorChange = { newColor ->
                                                        customAccentColor = newColor
                                                        prefs.edit().putInt("selected_accent_color_argb", newColor.toArgb()).apply()
                                                    },
                                                    glassTransparency = glassTransparency,
                                                    onGlassTransparencyChange = { newTransparency ->
                                                        val clamped = newTransparency.coerceIn(0f, 1f)
                                                        glassTransparency = clamped
                                                        prefs.edit().putFloat("glass_transparency", clamped).apply()
                                                    },
                                                    hapticsEnabled = hapticsEnabled,
                                                    onHapticsEnabledChange = { enabled ->
                                                        hapticsEnabled = enabled
                                                        if (enabled && hapticStrength <= 0.005f) {
                                                            hapticStrength = lastNonZeroHapticStrength.coerceIn(0.25f, 1f)
                                                            prefs.edit().putFloat("haptic_strength", hapticStrength).apply()
                                                        }
                                                        prefs.edit().putBoolean("haptics_enabled", enabled).apply()
                                                    },
                                                    hapticStrength = if (hapticsEnabled) hapticStrength else 0f,
                                                    onHapticStrengthChange = { newStrength ->
                                                        val clamped = newStrength.coerceIn(0f, 1f)
                                                        hapticStrength = clamped
                                                        if (clamped > 0.005f) {
                                                            lastNonZeroHapticStrength = clamped
                                                        }
                                                        val enabledNow = clamped > 0.005f
                                                        hapticsEnabled = enabledNow
                                                        prefs.edit()
                                                            .putFloat("haptic_strength", clamped)
                                                            .putBoolean("haptics_enabled", enabledNow)
                                                            .apply()
                                                    },
                                                    holdToSelectSeconds = holdToSelectSeconds,
                                                    onHoldToSelectSecondsChange = { seconds ->
                                                        val clamped = seconds.coerceIn(0.5f, 2.0f)
                                                        holdToSelectSeconds = clamped
                                                        prefs.edit().putFloat("hold_to_select_seconds", clamped).apply()
                                                    },
                                                    userLibraryCount = visibleLibrary.size,
                                                    diaryCount = visibleDiary.size,
                                                    historyCount = visibleHistory.size,
                                                    currentUserId = currentFirebaseUser?.uid,
                                                    onExportBackup = { repository.exportBackupJson() },
                                                    onPreviewBackup = { repository.previewBackupJson(it) },
                                                    onRestoreBackup = { repository.restoreBackupJson(it) }
                                                )
                                            }
                                        }
                                    }
                                }

                                // Unified Locked Folder PIN + Face / Fingerprint Authentication Dialog
                                val currentAuthReq = activeVaultAuthRequest
                                if (currentAuthReq != null) {
                                    LockedFolderAuthDialog(
                                        request = currentAuthReq,
                                        subtitleOverride = pendingLockMovie?.let {
                                            "Create a 4-digit PIN to move \"${it.title}\" into your Locked Folder"
                                        },
                                        onAuthenticated = {
                                            when (currentAuthReq) {
                                                LockedFolderAuthRequest.SETUP_NEW_PIN -> {
                                                    val movieToLock = pendingLockMovie
                                                    pendingLockMovie = null
                                                    if (movieToLock != null) {
                                                        repository.setMovieLocked(movieToLock, true)
                                                        Toast.makeText(
                                                            this@MainActivity,
                                                            "PIN set • Moved \"${movieToLock.title}\" to Locked Folder",
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                        if (selectedMovie?.id == movieToLock.id && !isLockedFolderUnlocked) {
                                                            selectedMovie = null
                                                        }
                                                    } else {
                                                        repository.unlockLockedFolder()
                                                        if (openLockedFolderOnUnlock) {
                                                            currentRoute = "library"
                                                            libraryOpenLockedFolderSignal += 1
                                                        }
                                                    }
                                                }
                                                LockedFolderAuthRequest.UNLOCK -> {
                                                    repository.unlockLockedFolder()
                                                    if (openLockedFolderOnUnlock) {
                                                        currentRoute = "library"
                                                        libraryOpenLockedFolderSignal += 1
                                                    }
                                                }
                                                LockedFolderAuthRequest.CHANGE_PIN -> {
                                                    Toast.makeText(this@MainActivity, "Locked Folder PIN updated", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                            openLockedFolderOnUnlock = false
                                            activeVaultAuthRequest = null
                                        },
                                        onDismiss = {
                                            pendingLockMovie = null
                                            openLockedFolderOnUnlock = false
                                            activeVaultAuthRequest = null
                                        }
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

/**
 * Resolves system back navigation so that whenever the user is on any page other than the Home screen,
 * pressing Back first lands on the Home screen ("home"), and only when already on the Home screen
 * does pressing Back close the app.
 */
fun resolveBackNavigation(
    selectedMovie: MovieItem?,
    showMoodScreen: Boolean,
    currentRoute: String
): Triple<MovieItem?, Boolean, String> {
    return when {
        selectedMovie != null -> Triple(null, showMoodScreen, currentRoute)
        showMoodScreen -> Triple(null, false, "home")
        currentRoute != "home" -> Triple(null, false, "home")
        else -> Triple(null, false, "home")
    }
}
