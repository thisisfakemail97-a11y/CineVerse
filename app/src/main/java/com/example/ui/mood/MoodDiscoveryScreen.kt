package com.example.ui.mood

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AiRecommendationItem
import com.example.data.CineverseRepository
import com.example.data.MovieItem
import android.content.Context
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.example.ui.components.GlassCard
import com.example.ui.components.GlassIconButton
import com.example.ui.components.GlassPillButton
import com.example.ui.components.MoviePosterImage
import com.example.ui.components.RewatchSymbolCounterButton
import com.example.ui.components.holdToReorderItem
import com.example.ui.library.LibraryCompactRowCard
import com.example.ui.library.LibraryIconGridCard
import com.example.ui.library.LibraryViewMode
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.FrostWhite
import com.example.ui.theme.IcyBlue
import com.example.ui.theme.LocalHapticsEnabled
import com.example.ui.theme.MidnightNavy
import com.example.ui.theme.SteelBlue
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

data class PlasmaOrbSpec(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val primaryColor: Color,
    val secondaryColor: Color
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MoodDiscoveryScreen(
    allMovies: List<MovieItem>,
    initialTab: String = "mood",
    onMovieClick: (MovieItem) -> Unit,
    onAddToWatchlist: (MovieItem) -> Unit = {},
    onFeedback: (MovieItem, String) -> Unit = { _, _ -> },
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = LocalHapticsEnabled.current
    val prefs = remember { context.getSharedPreferences("cineverse_vault", Context.MODE_PRIVATE) }
    val repository = remember { CineverseRepository.getInstance(context) }
    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val refreshVersion by repository.refreshVersion.collectAsStateWithLifecycle()
    var isRefreshing by remember { mutableStateOf(false) }

    // Persistent 6-mode View Switcher for Mood Discovery
    var viewMode by remember {
        val savedName = prefs.getString("mood_view_mode", LibraryViewMode.DETAIL.name) ?: LibraryViewMode.DETAIL.name
        val parsed = LibraryViewMode.entries.find { it.name == savedName } ?: LibraryViewMode.DETAIL
        mutableStateOf(parsed)
    }
    var showViewModePicker by remember { mutableStateOf(false) }
    var selectedMoodMovieIds by remember { mutableStateOf(setOf<String>()) }
    var activeMultiDragAnchorId by remember { mutableStateOf<String?>(null) }

    // --- Watchlist-Only 2x2 Plasma Orb Mood State ---
    var selectedMoods by remember { mutableStateOf(listOf("Exciting")) }
    var customMoodText by remember { mutableStateOf("") }
    var selectedContentType by remember { mutableStateOf("All") }
    var feedbackNotice by remember { mutableStateOf<String?>(null) }

    val watchlistMoodMatches = remember(allMovies, selectedMoods, customMoodText, selectedContentType, refreshVersion) {
        repository.filterWatchlistByMood(
            userLibraryList = allMovies,
            selectedMoods = selectedMoods,
            naturalLanguageMood = customMoodText,
            contentTypePreference = selectedContentType
        )
    }

    val plasmaOrbs = remember {
        listOf(
            PlasmaOrbSpec(
                id = "Exciting",
                label = "Exciting",
                icon = Icons.Default.Bolt,
                primaryColor = Color(0xFF00F5D4),
                secondaryColor = Color(0xFF00E5FF)
            ),
            PlasmaOrbSpec(
                id = "Relaxing",
                label = "Relaxing",
                icon = Icons.Default.Bedtime,
                primaryColor = Color(0xFF00E5FF),
                secondaryColor = Color(0xFF00B4D8)
            ),
            PlasmaOrbSpec(
                id = "Thought-Provoking",
                label = "Thought-Provoking",
                icon = Icons.Default.Psychology,
                primaryColor = Color(0xFFD500F9),
                secondaryColor = Color(0xFF9D4EDD)
            ),
            PlasmaOrbSpec(
                id = "Escapist",
                label = "Escapist",
                icon = Icons.Default.RocketLaunch,
                primaryColor = Color(0xFF4361EE),
                secondaryColor = Color(0xFF7209B7)
            )
        )
    }

    val extraMoodNuances = remember {
        listOf(
            "Curious",
            "Nostalgic",
            "Suspenseful",
            "Light-hearted",
            "Adventurous",
            "Emotionally engaging"
        )
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            coroutineScope.launch {
                isRefreshing = true
                try {
                    repository.refreshFromBackend()
                } finally {
                    isRefreshing = false
                }
            }
        },
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(scrollState)
                .padding(bottom = 120.dp)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(14.dp))

            // Top Navigation Header (Watchlist Mood Discovery only — Categories removed)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassIconButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    size = 46.dp,
                    onClick = onBack
                )

                GlassPillButton(
                    text = "Watchlist Mood Filter",
                    icon = Icons.Default.Psychology,
                    isActive = true,
                    onClick = {}
                )
            }

            if (feedbackNotice != null) {
                Spacer(modifier = Modifier.height(10.dp))
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 14.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = feedbackNotice!!,
                            style = MaterialTheme.typography.labelMedium,
                            color = ElectricCyan,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { feedbackNotice = null }) {
                            Text("Dismiss", color = SteelBlue)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // ==================== 2x2 PLASMA ORB WATCHLIST MOOD FILTER UI ====================
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 28.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "What are you in the mood for?",
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontSize = 22.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = FrostWhite,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Select a mood orb or nuance below to filter movies exclusively from your saved Watchlist",
                        style = MaterialTheme.typography.bodySmall,
                        color = SteelBlue,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(22.dp))

                    // 2x2 Grid of Swirling Plasma Mood Orbs
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Row 1: Exciting + Relaxing
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            plasmaOrbs.take(2).forEach { orb ->
                                val isSelected = orb.id in selectedMoods
                                SwirlingPlasmaMoodOrb(
                                    spec = orb,
                                    isSelected = isSelected,
                                    onClick = {
                                        selectedMoods = listOf(orb.id)
                                    }
                                )
                            }
                        }

                        // Row 2: Thought-Provoking + Escapist
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            plasmaOrbs.drop(2).forEach { orb ->
                                val isSelected = orb.id in selectedMoods
                                SwirlingPlasmaMoodOrb(
                                    spec = orb,
                                    isSelected = isSelected,
                                    onClick = {
                                        selectedMoods = listOf(orb.id)
                                    }
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    // Secondary Nuance Mood Filter Chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        extraMoodNuances.forEach { nuance ->
                            val active = nuance in selectedMoods
                            GlassPillButton(
                                text = nuance,
                                isActive = active,
                                onClick = {
                                    selectedMoods = if (active && selectedMoods.size > 1) {
                                        selectedMoods - nuance
                                    } else {
                                        listOf(nuance)
                                    }
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Natural-Language Mood Input Bar
                    OutlinedTextField(
                        value = customMoodText,
                        onValueChange = { customMoodText = it },
                        placeholder = {
                            Text(
                                text = "Or type a mood filter for your Watchlist (e.g. cozy, mystery)...",
                                style = MaterialTheme.typography.bodySmall,
                                color = SteelBlue
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("natural_mood_input"),
                        shape = RoundedCornerShape(18.dp),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricCyan,
                            unfocusedBorderColor = SteelBlue.copy(alpha = 0.4f),
                            focusedTextColor = FrostWhite,
                            unfocusedTextColor = FrostWhite
                        )
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // Content Type Filter
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("All", "Movie", "Web Series", "Anime", "Documentary").forEach { type ->
                            GlassPillButton(
                                text = type,
                                isActive = selectedContentType == type,
                                onClick = { selectedContentType = type }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            val activeMoodLabel = (selectedMoods + listOfNotNull(customMoodText.takeIf { it.isNotBlank() })).joinToString(" + ")

            // ==================== FILTERED EXCLUSIVELY FROM USER'S WATCHLIST ====================
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "From Your Watchlist ($activeMoodLabel)",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = FrostWhite
                    )
                    Text(
                        text = "${watchlistMoodMatches.size} saved Watchlist title(s) • Hold to reorder",
                        style = MaterialTheme.typography.bodySmall,
                        color = IcyBlue
                    )
                }

                GlassPillButton(
                    text = viewMode.label,
                    icon = when (viewMode) {
                        LibraryViewMode.DETAIL -> Icons.Default.ViewAgenda
                        LibraryViewMode.LIST -> Icons.AutoMirrored.Filled.ViewList
                        LibraryViewMode.COMPACT -> Icons.Default.DensitySmall
                        LibraryViewMode.LARGE_ICONS -> Icons.Default.GridView
                        LibraryViewMode.MEDIUM_ICONS -> Icons.Default.Apps
                        LibraryViewMode.SMALL_ICONS -> Icons.Default.ViewCompact
                    },
                    isActive = showViewModePicker,
                    compact = true,
                    onClick = {
                        if (hapticsEnabled) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        showViewModePicker = !showViewModePicker
                    },
                    modifier = Modifier.testTag("toggle_mood_view_mode_btn")
                )
            }

            AnimatedVisibility(visible = showViewModePicker) {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .testTag("mood_view_mode_bar"),
                    cornerRadius = 18.dp
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "MOOD WATCHLIST VIEW MODE",
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.1.sp),
                            color = ElectricCyan
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LibraryViewMode.entries.forEach { mode ->
                                GlassPillButton(
                                    text = mode.label,
                                    icon = when (mode) {
                                        LibraryViewMode.DETAIL -> Icons.Default.ViewAgenda
                                        LibraryViewMode.LIST -> Icons.AutoMirrored.Filled.ViewList
                                        LibraryViewMode.COMPACT -> Icons.Default.DensitySmall
                                        LibraryViewMode.LARGE_ICONS -> Icons.Default.GridView
                                        LibraryViewMode.MEDIUM_ICONS -> Icons.Default.Apps
                                        LibraryViewMode.SMALL_ICONS -> Icons.Default.ViewCompact
                                    },
                                    isActive = viewMode == mode,
                                    compact = true,
                                    onClick = {
                                        if (hapticsEnabled) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        viewMode = mode
                                        prefs.edit().putString("mood_view_mode", mode.name).apply()
                                    },
                                    modifier = Modifier.testTag("mood_view_mode_${mode.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (watchlistMoodMatches.isEmpty()) {
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 18.dp
                ) {
                    Text(
                        text = if (allMovies.isEmpty()) {
                            "Your Watchlist is currently empty. Add movies from Search to filter your personal Watchlist by mood."
                        } else {
                            "None of your saved Watchlist titles match the \"$activeMoodLabel\" mood filter."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = SteelBlue,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                val columns = when (viewMode) {
                    LibraryViewMode.LARGE_ICONS -> 2
                    LibraryViewMode.MEDIUM_ICONS -> 3
                    LibraryViewMode.SMALL_ICONS -> 4
                    else -> 1
                }
                if (columns <= 1) {
                    Column(verticalArrangement = Arrangement.spacedBy(if (viewMode == LibraryViewMode.COMPACT) 6.dp else 12.dp)) {
                        watchlistMoodMatches.forEach { rec ->
                            val libMatch = allMovies.find { it.id == rec.movie.id || it.title.equals(rec.movie.title, ignoreCase = true) }
                            val movie = libMatch ?: rec.movie
                            val isSelected = selectedMoodMovieIds.contains(movie.id)
                            val draggedIds = if (isSelected && selectedMoodMovieIds.size > 1) selectedMoodMovieIds else setOf(movie.id)
                            val isPartOfMultiDrag = activeMultiDragAnchorId != null &&
                                activeMultiDragAnchorId != movie.id &&
                                selectedMoodMovieIds.contains(movie.id)

                            if (viewMode == LibraryViewMode.COMPACT) {
                                LibraryCompactRowCard(
                                    movie = movie,
                                    isSelectedForDeletion = isSelected,
                                    onToggleSelectForDeletion = {
                                        selectedMoodMovieIds = if (isSelected) selectedMoodMovieIds - movie.id else selectedMoodMovieIds + movie.id
                                    },
                                    onClick = { onMovieClick(movie) },
                                    onMoveWatched = {
                                        val r = if (movie.userRating > 0) movie.userRating else 8
                                        repository.markWatched(movie, rating = r, review = movie.userReview)
                                    },
                                    onMoveWatchlist = {
                                        repository.addToWatchlist(movie)
                                        onAddToWatchlist(movie)
                                    },
                                    onRewatch = {
                                        val r = if (movie.userRating > 0) movie.userRating else 8
                                        if (movie.userStatus == "Watched") {
                                            repository.logRewatch(movie, sessionRating = r, sessionNotes = "Logged rewatch from Mood Discovery")
                                        } else {
                                            repository.markWatched(movie, rating = r, review = movie.userReview)
                                        }
                                    },
                                    onRemove = { repository.removeFromLibrary(movie.id) },
                                    selectedCount = draggedIds.size,
                                    isPartOfActiveMultiDrag = isPartOfMultiDrag,
                                    onPickedUpChanged = { pickedUp ->
                                        activeMultiDragAnchorId = if (pickedUp && draggedIds.size > 1) movie.id else null
                                    },
                                    onGatherMultiSelected = {
                                        if (draggedIds.size > 1) {
                                            repository.gatherSelectedLibraryItemsToAnchor(
                                                anchorMovieId = movie.id,
                                                selectedMovieIds = draggedIds
                                            )
                                        }
                                    },
                                    onReorderByStep = { stepDelta ->
                                        repository.moveLibraryItemsByStep(
                                            anchorMovieId = movie.id,
                                            selectedMovieIds = draggedIds,
                                            stepDelta = stepDelta
                                        )
                                    }
                                )
                            } else {
                                ExplainableRecommendationCard(
                                    rec = if (libMatch != null) rec.copy(movie = libMatch) else rec,
                                    compactListMode = viewMode == LibraryViewMode.LIST,
                                    selectedCount = draggedIds.size,
                                    isPartOfActiveMultiDrag = isPartOfMultiDrag,
                                    onPickedUpChanged = { pickedUp ->
                                        activeMultiDragAnchorId = if (pickedUp && draggedIds.size > 1) movie.id else null
                                    },
                                    onGatherMultiSelected = {
                                        if (draggedIds.size > 1) {
                                            repository.gatherSelectedLibraryItemsToAnchor(
                                                anchorMovieId = movie.id,
                                                selectedMovieIds = draggedIds
                                            )
                                        }
                                    },
                                    onReorderByStep = { stepDelta ->
                                        repository.moveLibraryItemsByStep(
                                            anchorMovieId = movie.id,
                                            selectedMovieIds = draggedIds,
                                            stepDelta = stepDelta
                                        )
                                    },
                                    onMovieClick = { onMovieClick(movie) },
                                    onAddToWatchlist = {
                                        repository.addToWatchlist(movie)
                                        onAddToWatchlist(movie)
                                        feedbackNotice = "${rec.movie.title} updated in Watchlist."
                                    },
                                    onMarkWatched = {
                                        val r = if (movie.userRating > 0) movie.userRating else 8
                                        repository.markWatched(movie, rating = r, review = movie.userReview)
                                        feedbackNotice = "Marked ${movie.title} as Watched."
                                    },
                                    onIncrementRewatch = {
                                        val r = if (movie.userRating > 0) movie.userRating else 8
                                        if (movie.userStatus == "Watched") {
                                            repository.logRewatch(movie, sessionRating = r, sessionNotes = "Logged rewatch from Mood Discovery")
                                        } else {
                                            repository.markWatched(movie, rating = r, review = movie.userReview)
                                        }
                                        feedbackNotice = "Logged rewatch for ${movie.title}."
                                    },
                                    onRateChange = { newRating ->
                                        repository.updateRating(rec.movie.id, newRating)
                                        feedbackNotice = "Rated ${rec.movie.title} $newRating/10."
                                    },
                                    onFeedback = { fbType ->
                                        repository.recordRecommendationFeedback(rec.movie, fbType)
                                        onFeedback(rec.movie, fbType)
                                        feedbackNotice = "Recorded \"$fbType\" for ${rec.movie.title}."
                                    }
                                )
                            }
                        }
                    }
                } else {
                    val rows = watchlistMoodMatches.chunked(columns)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        rows.forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                rowItems.forEach { rec ->
                                    val libMatch = allMovies.find { it.id == rec.movie.id || it.title.equals(rec.movie.title, ignoreCase = true) }
                                    val movie = libMatch ?: rec.movie
                                    val isSelected = selectedMoodMovieIds.contains(movie.id)
                                    val draggedIds = if (isSelected && selectedMoodMovieIds.size > 1) selectedMoodMovieIds else setOf(movie.id)
                                    val isPartOfMultiDrag = activeMultiDragAnchorId != null &&
                                        activeMultiDragAnchorId != movie.id &&
                                        selectedMoodMovieIds.contains(movie.id)

                                    Box(modifier = Modifier.weight(1f)) {
                                        LibraryIconGridCard(
                                            movie = movie,
                                            columns = columns,
                                            isSelectedForDeletion = isSelected,
                                            onToggleSelectForDeletion = {
                                                selectedMoodMovieIds = if (isSelected) selectedMoodMovieIds - movie.id else selectedMoodMovieIds + movie.id
                                            },
                                            onClick = { onMovieClick(movie) },
                                            onMoveWatched = {
                                                val r = if (movie.userRating > 0) movie.userRating else 8
                                                repository.markWatched(movie, rating = r, review = movie.userReview)
                                            },
                                            onMoveWatchlist = {
                                                repository.addToWatchlist(movie)
                                                onAddToWatchlist(movie)
                                            },
                                            onRemove = { repository.removeFromLibrary(movie.id) },
                                            selectedCount = draggedIds.size,
                                            isPartOfActiveMultiDrag = isPartOfMultiDrag,
                                            onPickedUpChanged = { pickedUp ->
                                                activeMultiDragAnchorId = if (pickedUp && draggedIds.size > 1) movie.id else null
                                            },
                                            onGatherMultiSelected = {
                                                if (draggedIds.size > 1) {
                                                    repository.gatherSelectedLibraryItemsToAnchor(
                                                        anchorMovieId = movie.id,
                                                        selectedMovieIds = draggedIds
                                                    )
                                                }
                                            },
                                            onReorderByStep = { stepDelta ->
                                                repository.moveLibraryItemsByStep(
                                                    anchorMovieId = movie.id,
                                                    selectedMovieIds = draggedIds,
                                                    stepDelta = stepDelta
                                                )
                                            }
                                        )
                                    }
                                }
                                repeat(columns - rowItems.size) {
                                    Spacer(modifier = Modifier.weight(1f))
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
 * Animated Swirling Glowing Plasma Mood Orb with:
 * - Counter-rotating outer and inner orbital rings + orbiting plasma nodes.
 * - Real-time phase-animated swirling harmonic plasma wave paths.
 * - Breathing radial core and pulsing outer halo.
 */
@Composable
fun SwirlingPlasmaMoodOrb(
    spec: PlasmaOrbSpec,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val selectionScale by animateFloatAsState(
        targetValue = if (isSelected) 1.07f else 0.98f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 380f),
        label = "orb_select_scale"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "plasma_orb_${spec.id}")
    val orbitAngleDeg by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isSelected) 4200 else 6400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_outer_angle"
    )
    val counterOrbitDeg by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isSelected) 3400 else 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_counter_angle"
    )
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isSelected) 2400 else 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_wave_phase"
    )
    val coreBreath by infiniteTransition.animateFloat(
        initialValue = 0.84f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isSelected) 1500 else 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_core_breath"
    )

    Box(
        modifier = Modifier
            .size(142.dp)
            .scale(selectionScale)
            .testTag("mood_orb_${spec.id.lowercase()}")
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f
            val c = Offset(size.width / 2f, size.height / 2f)
            val innerR = radius * 0.82f

            val outerRad = Math.toRadians(orbitAngleDeg.toDouble())
            val outerCos = cos(outerRad).toFloat()
            val outerSin = sin(outerRad).toFloat()

            val innerRad = Math.toRadians(counterOrbitDeg.toDouble())
            val innerCos = cos(innerRad).toFloat()
            val innerSin = sin(innerRad).toFloat()

            // 1. Breathing outer atmospheric halo
            val haloBrush = Brush.radialGradient(
                colors = listOf(
                    spec.primaryColor.copy(alpha = ((if (isSelected) 0.62f else 0.34f) * coreBreath).coerceIn(0f, 1f)),
                    spec.secondaryColor.copy(alpha = ((if (isSelected) 0.30f else 0.14f) * coreBreath).coerceIn(0f, 1f)),
                    Color.Transparent
                ),
                center = c,
                radius = radius * 1.24f * coreBreath
            )
            drawCircle(brush = haloBrush, center = c, radius = radius * 1.24f)

            // 2. Breathing dark glass interior core
            val interiorBrush = Brush.radialGradient(
                colors = listOf(
                    spec.primaryColor.copy(alpha = (0.32f * coreBreath).coerceIn(0f, 1f)),
                    spec.secondaryColor.copy(alpha = (0.16f * coreBreath).coerceIn(0f, 1f)),
                    Color(0xFF0A0E17).copy(alpha = 0.92f),
                    Color(0xFF05070B)
                ),
                center = Offset(
                    x = c.x + outerCos * 4.dp.toPx(),
                    y = c.y + outerSin * 4.dp.toPx()
                ),
                radius = radius * 0.88f
            )
            drawCircle(brush = interiorBrush, center = c, radius = radius * 0.88f)

            // 3. Swirling harmonic plasma wave 1 (primary phase)
            val wavePath1 = Path().apply {
                val steps = 48
                for (i in 0..steps) {
                    val t = i.toFloat() / steps * (2f * Math.PI.toFloat())
                    val rMod = innerR * (0.78f + 0.10f * sin(3f * t + wavePhase) + 0.07f * cos(2f * t - wavePhase * 1.3f))
                    val px = c.x + rMod * cos(t)
                    val py = c.y + rMod * sin(t)
                    if (i == 0) moveTo(px, py) else lineTo(px, py)
                }
                close()
            }

            // 4. Swirling harmonic plasma wave 2 (counter-rotating secondary filament)
            val wavePath2 = Path().apply {
                val steps = 48
                for (i in 0..steps) {
                    val t = i.toFloat() / steps * (2f * Math.PI.toFloat())
                    val rMod = innerR * (0.72f + 0.08f * cos(4f * t - wavePhase * 1.2f) + 0.06f * sin(2f * t + wavePhase))
                    val px = c.x + rMod * cos(t)
                    val py = c.y + rMod * sin(t)
                    if (i == 0) moveTo(px, py) else lineTo(px, py)
                }
                close()
            }

            val waveBrush1 = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (isSelected) 0.92f else 0.65f),
                    spec.primaryColor.copy(alpha = 0.96f),
                    spec.secondaryColor.copy(alpha = 0.82f)
                ),
                start = Offset(c.x - outerCos * innerR, c.y - outerSin * innerR),
                end = Offset(c.x + outerCos * innerR, c.y + outerSin * innerR)
            )

            val waveBrush2 = Brush.linearGradient(
                colors = listOf(
                    spec.secondaryColor.copy(alpha = if (isSelected) 0.85f else 0.52f),
                    Color.White.copy(alpha = if (isSelected) 0.78f else 0.45f),
                    spec.primaryColor.copy(alpha = 0.72f)
                ),
                start = Offset(c.x - innerCos * innerR, c.y - innerSin * innerR),
                end = Offset(c.x + innerCos * innerR, c.y + innerSin * innerR)
            )

            drawPath(
                path = wavePath2,
                brush = waveBrush2,
                style = Stroke(width = if (isSelected) 1.9.dp.toPx() else 1.3.dp.toPx())
            )
            drawPath(
                path = wavePath1,
                brush = waveBrush1,
                style = Stroke(width = if (isSelected) 2.7.dp.toPx() else 1.9.dp.toPx())
            )

            // 5. Rotating outer orbital ring + orbiting satellite nodes
            val outerRingR = radius * 0.88f
            val ringBrush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (isSelected) 0.98f else 0.68f),
                    spec.primaryColor,
                    spec.secondaryColor,
                    Color.White.copy(alpha = 0.82f)
                ),
                start = Offset(c.x - outerCos * outerRingR, c.y - outerSin * outerRingR),
                end = Offset(c.x + outerCos * outerRingR, c.y + outerSin * outerRingR)
            )
            drawCircle(
                brush = ringBrush,
                center = c,
                radius = outerRingR,
                style = Stroke(width = (if (isSelected) 2.9.dp.toPx() else 1.9.dp.toPx()) * (0.92f + 0.12f * (coreBreath - 0.84f)))
            )

            // Orbiting plasma satellite nodes on the outer & inner rings
            val node1 = Offset(c.x + outerCos * outerRingR, c.y + outerSin * outerRingR)
            val node2 = Offset(c.x - outerCos * outerRingR, c.y - outerSin * outerRingR)
            drawCircle(
                color = Color.White.copy(alpha = if (isSelected) 0.95f else 0.75f),
                radius = (if (isSelected) 3.6.dp.toPx() else 2.6.dp.toPx()) * coreBreath,
                center = node1
            )
            drawCircle(
                color = spec.primaryColor.copy(alpha = if (isSelected) 0.92f else 0.72f),
                radius = (if (isSelected) 3.0.dp.toPx() else 2.2.dp.toPx()) * coreBreath,
                center = node2
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(14.dp)
        ) {
            Icon(
                imageVector = spec.icon,
                contentDescription = spec.label,
                tint = Color.White,
                modifier = Modifier
                    .size(30.dp)
                    .graphicsLayer {
                        val iconPulse = 0.96f + 0.06f * (coreBreath - 0.84f)
                        scaleX = iconPulse
                        scaleY = iconPulse
                    }
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = spec.label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 11.5.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                ),
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 2,
                softWrap = true,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExplainableRecommendationCard(
    rec: AiRecommendationItem,
    compactListMode: Boolean = false,
    selectedCount: Int = 1,
    isPartOfActiveMultiDrag: Boolean = false,
    onPickedUpChanged: ((Boolean) -> Unit)? = null,
    onGatherMultiSelected: (() -> Unit)? = null,
    onReorderByStep: ((Int) -> Unit)? = null,
    onMovieClick: () -> Unit,
    onAddToWatchlist: () -> Unit,
    onMarkWatched: () -> Unit = {},
    onIncrementRewatch: () -> Unit = {},
    onRateChange: (Int) -> Unit = {},
    onFeedback: (String) -> Unit
) {
    val movie = rec.movie
    val isWatched = movie.userStatus == "Watched"
    val isWatchlist = movie.userStatus == "Watchlist"
    var showFeedbackRow by remember { mutableStateOf(false) }
    var sliderRating by remember(movie.id, movie.userRating) {
        mutableStateOf(if (movie.userRating > 0) movie.userRating.toFloat() else 8f)
    }

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .holdToReorderItem(
                itemKey = movie.id,
                enabled = onReorderByStep != null,
                stepThresholdDp = if (compactListMode) 76.dp else 96.dp,
                selectedCount = selectedCount,
                isPartOfActiveMultiDrag = isPartOfActiveMultiDrag,
                onGatherMultiSelected = { onGatherMultiSelected?.invoke() },
                onPickedUpChanged = { onPickedUpChanged?.invoke(it) },
                onMoveByStep = { delta -> onReorderByStep?.invoke(delta) }
            ),
        cornerRadius = 22.dp,
        onClick = onMovieClick
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                MoviePosterImage(
                    posterUrl = movie.posterUrl,
                    title = movie.title,
                    signatureColorHex = movie.signatureColorHex,
                    releaseYear = movie.releaseYear,
                    movieId = movie.id,
                    modifier = Modifier
                        .width(if (compactListMode) 64.dp else 84.dp)
                        .height(if (compactListMode) 94.dp else 122.dp)
                        .clip(RoundedCornerShape(14.dp)),
                    contentScale = ContentScale.Crop
                )

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(ElectricCyan.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = rec.categoryTag,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = ElectricCyan
                            )
                        }

                        if (isWatched && movie.userRating > 0) {
                            Text(
                                text = "My Rating: ${movie.userRating}/10 ★",
                                style = MaterialTheme.typography.labelSmall,
                                color = ElectricCyan
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = "${movie.title} (${movie.releaseYear})",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 16.sp,
                            lineHeight = 20.sp
                        ),
                        color = FrostWhite,
                        maxLines = 3,
                        softWrap = true,
                        overflow = TextOverflow.Ellipsis
                    )

                    Text(
                        text = "${movie.contentType} • ${movie.runtime} • ${movie.language}",
                        style = MaterialTheme.typography.labelSmall,
                        color = SteelBlue
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    // Explainable non-spoiler match reason
                    Text(
                        text = rec.matchReason,
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                        color = FrostWhite.copy(alpha = 0.88f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Three Status Buttons + Tune AI in responsive FlowRow so buttons/icons never squish
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassPillButton(
                    text = if (isWatchlist) "Saved" else "Save",
                    icon = if (isWatchlist) Icons.Default.Bookmark else Icons.Default.BookmarkAdd,
                    isActive = isWatchlist,
                    onClick = onAddToWatchlist
                )
                GlassPillButton(
                    text = if (isWatched) "Watched" else "Watch",
                    icon = Icons.Default.CheckCircle,
                    isActive = isWatched,
                    onClick = onMarkWatched
                )
                RewatchSymbolCounterButton(
                    rewatchCount = if (isWatched) maxOf(1, movie.rewatchCount) else movie.rewatchCount,
                    isWatched = isWatched,
                    size = 46.dp,
                    onClick = onIncrementRewatch,
                    testTag = "mood_rewatch_btn_${movie.id}"
                )
                GlassPillButton(
                    text = "Tune AI",
                    icon = Icons.Default.Tune,
                    isActive = showFeedbackRow,
                    onClick = { showFeedbackRow = !showFeedbackRow }
                )
            }

            // 1 to 10 Rating Slider ONLY appears after Watched is clicked
            AnimatedVisibility(visible = isWatched) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Your Rating: ${sliderRating.toInt()} / 10",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = ElectricCyan
                        )
                        Text(
                            text = "1 — 10",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = SteelBlue
                        )
                    }
                    Slider(
                        value = sliderRating,
                        onValueChange = { sliderRating = kotlin.math.round(it) },
                        onValueChangeFinished = { onRateChange(sliderRating.toInt()) },
                        valueRange = 1f..10f,
                        steps = 8,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(24.dp)
                            .testTag("mood_card_rating_slider_${movie.id}"),
                        colors = SliderDefaults.colors(
                            thumbColor = ElectricCyan,
                            activeTrackColor = ElectricCyan,
                            inactiveTrackColor = SteelBlue.copy(alpha = 0.3f)
                        )
                    )
                }
            }

            AnimatedVisibility(visible = showFeedbackRow) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("More like this", "Less like this", "Already watched", "Not interested").forEach { fb ->
                        AssistChip(
                            onClick = {
                                onFeedback(fb)
                                showFeedbackRow = false
                            },
                            label = { Text(fb, fontSize = 11.sp, color = FrostWhite) },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = MidnightNavy.copy(alpha = 0.85f)
                            )
                        )
                    }
                }
            }
        }
    }
}
