package com.example.ui.home

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.CineverseRepository
import com.example.data.MovieItem
import com.example.ui.components.GlassCard
import com.example.ui.components.GlassIconButton
import com.example.ui.components.GlassPillButton
import com.example.ui.library.LibraryCompactRowCard
import com.example.ui.library.LibraryIconGridCard
import com.example.ui.library.LibraryItemCard
import com.example.ui.library.LibraryViewMode
import com.example.ui.theme.DeepBlack
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.FrostWhite
import com.example.ui.theme.IcyBlue
import com.example.ui.theme.MidnightNavy
import com.example.ui.theme.SteelBlue
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.example.ui.theme.LocalHapticStrength
import com.example.ui.theme.LocalHapticsEnabled
import com.example.ui.theme.triggerScaledHapticPulse
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    userLibrary: List<MovieItem>,
    onMovieClick: (MovieItem) -> Unit,
    onSearchClick: () -> Unit,
    onMoodClick: () -> Unit,
    onWatchlistClick: () -> Unit,
    onUpdateRating: (String, Int) -> Unit = { _, _ -> },
    onSecretLockedFolderTrigger: () -> Unit = {},
    onToggleLockMovie: ((MovieItem) -> Unit)? = null
) {
    val context = LocalContext.current
    val repository = remember(context) { CineverseRepository.getInstance(context) }
    val prefs = remember(context) { context.getSharedPreferences("cineverse_vault", Context.MODE_PRIVATE) }
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = LocalHapticsEnabled.current
    val hapticStrength = LocalHapticStrength.current

    val refreshVersion by repository.refreshVersion.collectAsStateWithLifecycle()
    var isRefreshing by remember { mutableStateOf(false) }

    // Persistent 6-Mode View Selection for Home Screen (saved separately from Library)
    var currentViewMode by remember {
        mutableStateOf(
            LibraryViewMode.fromName(
                prefs.getString("home_view_mode", LibraryViewMode.DETAIL.name),
                LibraryViewMode.DETAIL
            )
        )
    }
    var showViewModeBar by remember { mutableStateOf(false) }

    // Single & Multi-Select Deletion with Confirmation + Rewatch Dialog + Multi-Drag State
    var selectedForDeletionIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var activeDraggingAnchorId by remember { mutableStateOf<String?>(null) }
    var movieToDelete by remember { mutableStateOf<MovieItem?>(null) }
    var showBatchDeleteConfirmDialog by remember { mutableStateOf(false) }
    var rewatchTargetMovie by remember { mutableStateOf<MovieItem?>(null) }

    // Defense-in-depth: Home screen NEVER displays locked movies (even when the Locked Folder is unlocked)
    val safeHomeLibrary = remember(userLibrary) {
        userLibrary.filterNot { it.isLocked }
    }
    val watchlistOnly = remember(safeHomeLibrary, refreshVersion) {
        safeHomeLibrary.filter {
            !it.userStatus.equals("Watched", ignoreCase = true) &&
                !it.userStatus.equals("Dropped", ignoreCase = true)
        }
    }

    // Scroll states for all 6 view modes + empty state so bottom pull-up-and-hold works everywhere on Home
    val emptyScrollState = rememberScrollState()
    val detailListState = rememberLazyListState()
    val compactListState = rememberLazyListState()
    val gridState = rememberLazyGridState()

    val isAtBottom by remember(currentViewMode, watchlistOnly.size) {
        derivedStateOf {
            when {
                watchlistOnly.isEmpty() -> !emptyScrollState.canScrollForward
                currentViewMode == LibraryViewMode.DETAIL || currentViewMode == LibraryViewMode.LIST -> !detailListState.canScrollForward
                currentViewMode == LibraryViewMode.COMPACT -> !compactListState.canScrollForward
                else -> !gridState.canScrollForward
            }
        }
    }
    val latestIsAtBottom by rememberUpdatedState(isAtBottom)
    val latestSecretTrigger by rememberUpdatedState(onSecretLockedFolderTrigger)
    var isHoldingBottomPullUp by remember { mutableStateOf(false) }
    var secretHoldProgress by remember { mutableFloatStateOf(0f) }

    // Secret 2.0-second bottom pull-up hold timer:
    // Silent for first 350ms, discreet progress ring + gentle ticks 0.35s..2.0s, triggers Locked Folder at 2.0s
    LaunchedEffect(isHoldingBottomPullUp) {
        if (!isHoldingBottomPullUp) {
            secretHoldProgress = 0f
            return@LaunchedEffect
        }
        val totalMs = 2000L
        val stepMs = 25L
        var elapsed = 0L
        var tick1 = false
        var tick2 = false
        var tick3 = false
        while (elapsed < totalMs) {
            delay(stepMs)
            elapsed += stepMs
            secretHoldProgress = (elapsed.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
            if (hapticsEnabled && hapticStrength > 0.005f) {
                if (!tick1 && elapsed >= 650L) {
                    tick1 = true
                    if (!triggerScaledHapticPulse(context, hapticStrength * 0.45f)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                } else if (!tick2 && elapsed >= 1200L) {
                    tick2 = true
                    if (!triggerScaledHapticPulse(context, hapticStrength * 0.65f)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                } else if (!tick3 && elapsed >= 1700L) {
                    tick3 = true
                    if (!triggerScaledHapticPulse(context, hapticStrength * 0.85f)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
            }
        }
        if (hapticsEnabled && hapticStrength > 0.005f) {
            if (!triggerScaledHapticPulse(context, hapticStrength, isLongPress = true)) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
        isHoldingBottomPullUp = false
        secretHoldProgress = 0f
        latestSecretTrigger()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(14.dp))

        // Header: Watchlist Title + All Button + View Mode Button + AI Mood Button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp)
            ) {
                Text(
                    text = "Watchlist",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.3.sp
                    ),
                    color = FrostWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${watchlistOnly.size} queued • ${currentViewMode.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SteelBlue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassIconButton(
                    icon = currentViewMode.icon,
                    contentDescription = "Change View Mode (${currentViewMode.label})",
                    size = 44.dp,
                    tint = if (showViewModeBar || currentViewMode != LibraryViewMode.DETAIL) ElectricCyan else FrostWhite,
                    onClick = { showViewModeBar = !showViewModeBar },
                    modifier = Modifier.testTag("toggle_home_view_mode_btn")
                )

                GlassPillButton(
                    text = "All (${safeHomeLibrary.size})",
                    icon = Icons.Default.Bookmark,
                    compact = true,
                    isActive = safeHomeLibrary.isNotEmpty(),
                    onClick = onWatchlistClick
                )

                PlasmaMoodTriggerButton(
                    onClick = onMoodClick
                )
            }
        }

        // Persistent 6-Mode View Switcher Bar (Detail, List, Compact, Large/Medium/Small Icons)
        AnimatedVisibility(
            visible = showViewModeBar,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .horizontalScroll(rememberScrollState())
                    .testTag("home_view_mode_bar"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LibraryViewMode.entries.forEach { mode ->
                    GlassPillButton(
                        text = mode.label,
                        icon = mode.icon,
                        compact = true,
                        isActive = currentViewMode == mode,
                        onClick = {
                            currentViewMode = mode
                            prefs.edit().putString("home_view_mode", mode.name).apply()
                        },
                        modifier = Modifier.testTag("home_view_mode_${mode.name.lowercase()}")
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Centered Search Bar
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("home_centered_search_button"),
            cornerRadius = 18.dp,
            borderWidth = 1.4.dp,
            onClick = onSearchClick
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "Search",
                    tint = ElectricCyan,
                    modifier = Modifier.requiredSize(22.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "Search movies, series or reel URL...",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                    color = SteelBlue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Batch Multi-Select Delete Bar
        AnimatedVisibility(
            visible = selectedForDeletionIds.isNotEmpty(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .testTag("home_batch_delete_bar"),
                cornerRadius = 14.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${selectedForDeletionIds.size} selected",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = FrostWhite
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = {
                                selectedForDeletionIds = watchlistOnly.map { it.id }.toSet()
                            }
                        ) {
                            Text("Select All", color = IcyBlue, fontSize = 12.sp)
                        }
                        TextButton(onClick = { selectedForDeletionIds = emptySet() }) {
                            Text("Clear", color = SteelBlue, fontSize = 12.sp)
                        }
                        GlassPillButton(
                            text = "Delete (${selectedForDeletionIds.size})",
                            icon = Icons.Default.DeleteOutline,
                            compact = true,
                            isActive = true,
                            onClick = { showBatchDeleteConfirmDialog = true },
                            modifier = Modifier.testTag("home_delete_selected_btn")
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                // Secret Locked Folder Gesture: Pull up and hold steadily for 2.0 seconds below the end of the movies list
                .pointerInput(Unit) {
                    val pullUpThresholdPx = 36.dp.toPx()
                    awaitPointerEventScope {
                        var startY: Float? = null
                        var startX: Float? = null
                        var armedFromBottom = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Final)
                            val change = event.changes.firstOrNull() ?: continue
                            if (change.pressed) {
                                if (startY == null) {
                                    startY = change.position.y
                                    startX = change.position.x
                                    armedFromBottom = latestIsAtBottom
                                } else {
                                    if (!armedFromBottom && latestIsAtBottom) {
                                        // User scrolled to the end of the list during the drag and continues pulling up
                                        startY = change.position.y
                                        startX = change.position.x
                                        armedFromBottom = true
                                    }
                                    if (armedFromBottom && latestIsAtBottom) {
                                        val pullUpPx = (startY ?: change.position.y) - change.position.y
                                        val horizPx = kotlin.math.abs(change.position.x - (startX ?: change.position.x))
                                        isHoldingBottomPullUp = pullUpPx >= pullUpThresholdPx && pullUpPx >= horizPx * 1.15f
                                    } else {
                                        isHoldingBottomPullUp = false
                                    }
                                }
                            } else {
                                startY = null
                                startX = null
                                armedFromBottom = false
                                isHoldingBottomPullUp = false
                            }
                        }
                    }
                }
        ) {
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
            modifier = Modifier
                .fillMaxSize()
                .testTag("home_watchlist_waterfall_grid")
        ) {
            if (watchlistOnly.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(emptyScrollState),
                    contentAlignment = Alignment.TopCenter
                ) {
                    GlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        cornerRadius = 20.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(26.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.BookmarkBorder,
                                contentDescription = "Empty Watchlist",
                                tint = ElectricCyan,
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Your Watchlist is Empty",
                                style = MaterialTheme.typography.titleMedium,
                                color = FrostWhite,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Search for movies or paste a reel link to start filling your personal Watchlist.",
                                style = MaterialTheme.typography.bodySmall,
                                color = SteelBlue,
                                textAlign = TextAlign.Center,
                                lineHeight = 18.sp
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            GlassPillButton(
                                text = "Find Movies",
                                icon = Icons.Default.Search,
                                isActive = true,
                                onClick = onSearchClick
                            )
                        }
                    }
                }
            } else {
                val visibleWatchlistIds = remember(watchlistOnly) { watchlistOnly.map { it.id } }

                fun handleGatherHomeSelected(anchorMovie: MovieItem) {
                    if (selectedForDeletionIds.isNotEmpty()) {
                        val nextSelected = selectedForDeletionIds + anchorMovie.id
                        selectedForDeletionIds = nextSelected
                        repository.gatherSelectedLibraryItemsToAnchor(anchorMovie.id, nextSelected)
                    }
                }

                fun handleReorderHomeMovie(anchorMovie: MovieItem, stepDelta: Int) {
                    repository.moveLibraryItemsByStep(
                        anchorMovieId = anchorMovie.id,
                        selectedMovieIds = selectedForDeletionIds,
                        stepDelta = stepDelta,
                        visibleMovieIds = visibleWatchlistIds
                    )
                }

                when (currentViewMode) {
                    LibraryViewMode.DETAIL, LibraryViewMode.LIST -> {
                        val isCompactList = currentViewMode == LibraryViewMode.LIST
                        LazyColumn(
                            state = detailListState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 120.dp),
                            verticalArrangement = Arrangement.spacedBy(if (isCompactList) 8.dp else 12.dp)
                        ) {
                            itemsIndexed(
                                items = watchlistOnly,
                                key = { _, it -> it.id },
                                contentType = { _, _ -> currentViewMode.name }
                            ) { index, movie ->
                                val isChecked = movie.id in selectedForDeletionIds
                                val effectiveSelectedCount = if (selectedForDeletionIds.isNotEmpty()) {
                                    (selectedForDeletionIds + movie.id).size
                                } else 1
                                LibraryItemCard(
                                    movie = movie,
                                    isCompactList = isCompactList,
                                    isSelectedForDeletion = isChecked,
                                    onToggleSelectForDeletion = {
                                        selectedForDeletionIds = if (isChecked) {
                                            selectedForDeletionIds - movie.id
                                        } else {
                                            selectedForDeletionIds + movie.id
                                        }
                                    },
                                    onClick = { onMovieClick(movie) },
                                    onMoveWatched = {
                                        val nextRating = movie.userRating.coerceAtLeast(8)
                                        repository.markWatched(movie, rating = nextRating)
                                        onUpdateRating(movie.id, nextRating)
                                    },
                                    onMoveWatchlist = {
                                        repository.updateStatus(movie.id, "Watchlist")
                                    },
                                    onMoveDropped = {
                                        repository.updateStatus(movie.id, "Dropped")
                                    },
                                    onRewatch = { rewatchTargetMovie = movie },
                                    onSliderRatingChange = { newRating ->
                                        repository.updateRating(movie.id, newRating)
                                        onUpdateRating(movie.id, newRating)
                                    },
                                    onRemove = { movieToDelete = movie },
                                    onToggleLock = onToggleLockMovie?.let { cb -> { cb(movie) } },
                                    selectedCount = effectiveSelectedCount,
                                    isPartOfActiveMultiDrag = activeDraggingAnchorId != null && activeDraggingAnchorId != movie.id && isChecked,
                                    onPickedUpChanged = { pickedUp ->
                                        activeDraggingAnchorId = if (pickedUp) movie.id else null
                                    },
                                    onGatherMultiSelected = { handleGatherHomeSelected(movie) },
                                    onReorderByStep = { stepDelta -> handleReorderHomeMovie(movie, stepDelta) },
                                    cardTagPrefix = "watchlist_waterfall_card_",
                                    staggerIndex = index
                                )
                            }
                        }
                    }

                    LibraryViewMode.COMPACT -> {
                        LazyColumn(
                            state = compactListState,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("home_compact_list"),
                            contentPadding = PaddingValues(bottom = 120.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            itemsIndexed(
                                items = watchlistOnly,
                                key = { _, it -> it.id },
                                contentType = { _, _ -> "COMPACT_ROW" }
                            ) { index, movie ->
                                val isChecked = movie.id in selectedForDeletionIds
                                val effectiveSelectedCount = if (selectedForDeletionIds.isNotEmpty()) {
                                    (selectedForDeletionIds + movie.id).size
                                } else 1
                                LibraryCompactRowCard(
                                    movie = movie,
                                    isSelectedForDeletion = isChecked,
                                    onToggleSelectForDeletion = {
                                        selectedForDeletionIds = if (isChecked) {
                                            selectedForDeletionIds - movie.id
                                        } else {
                                            selectedForDeletionIds + movie.id
                                        }
                                    },
                                    onClick = { onMovieClick(movie) },
                                    onMoveWatched = {
                                        val nextRating = movie.userRating.coerceAtLeast(8)
                                        repository.markWatched(movie, rating = nextRating)
                                        onUpdateRating(movie.id, nextRating)
                                    },
                                    onMoveWatchlist = {
                                        repository.updateStatus(movie.id, "Watchlist")
                                    },
                                    onRewatch = { rewatchTargetMovie = movie },
                                    onRemove = { movieToDelete = movie },
                                    onToggleLock = onToggleLockMovie?.let { cb -> { cb(movie) } },
                                    selectedCount = effectiveSelectedCount,
                                    isPartOfActiveMultiDrag = activeDraggingAnchorId != null && activeDraggingAnchorId != movie.id && isChecked,
                                    onPickedUpChanged = { pickedUp ->
                                        activeDraggingAnchorId = if (pickedUp) movie.id else null
                                    },
                                    onGatherMultiSelected = { handleGatherHomeSelected(movie) },
                                    onReorderByStep = { stepDelta -> handleReorderHomeMovie(movie, stepDelta) },
                                    cardTagPrefix = "watchlist_waterfall_card_",
                                    staggerIndex = index
                                )
                            }
                        }
                    }

                    LibraryViewMode.LARGE_ICONS, LibraryViewMode.MEDIUM_ICONS, LibraryViewMode.SMALL_ICONS -> {
                        val columns = when (currentViewMode) {
                            LibraryViewMode.LARGE_ICONS -> 2
                            LibraryViewMode.MEDIUM_ICONS -> 3
                            LibraryViewMode.SMALL_ICONS -> 4
                            else -> 2
                        }
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(columns),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("home_icon_grid_$columns"),
                            contentPadding = PaddingValues(bottom = 120.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            itemsIndexed(
                                items = watchlistOnly,
                                key = { _, it -> it.id },
                                contentType = { _, _ -> "ICON_GRID_$columns" }
                            ) { index, movie ->
                                val isChecked = movie.id in selectedForDeletionIds
                                val effectiveSelectedCount = if (selectedForDeletionIds.isNotEmpty()) {
                                    (selectedForDeletionIds + movie.id).size
                                } else 1
                                LibraryIconGridCard(
                                    movie = movie,
                                    columns = columns,
                                    isSelectedForDeletion = isChecked,
                                    onToggleSelectForDeletion = {
                                        selectedForDeletionIds = if (isChecked) {
                                            selectedForDeletionIds - movie.id
                                        } else {
                                            selectedForDeletionIds + movie.id
                                        }
                                    },
                                    onClick = { onMovieClick(movie) },
                                    onMoveWatched = {
                                        val nextRating = movie.userRating.coerceAtLeast(8)
                                        repository.markWatched(movie, rating = nextRating)
                                        onUpdateRating(movie.id, nextRating)
                                    },
                                    onMoveWatchlist = {
                                        repository.updateStatus(movie.id, "Watchlist")
                                    },
                                    onRemove = { movieToDelete = movie },
                                    onToggleLock = onToggleLockMovie?.let { cb -> { cb(movie) } },
                                    selectedCount = effectiveSelectedCount,
                                    isPartOfActiveMultiDrag = activeDraggingAnchorId != null && activeDraggingAnchorId != movie.id && isChecked,
                                    onPickedUpChanged = { pickedUp ->
                                        activeDraggingAnchorId = if (pickedUp) movie.id else null
                                    },
                                    onGatherMultiSelected = { handleGatherHomeSelected(movie) },
                                    onReorderByStep = { stepDelta -> handleReorderHomeMovie(movie, stepDelta) },
                                    cardTagPrefix = "watchlist_waterfall_card_",
                                    staggerIndex = index
                                )
                            }
                        }
                    }
                }
            }
        }

        // Discreet radial progress ring (only visible after 350ms of continuous bottom pull-up hold)
        val ringVisualProgress = ((secretHoldProgress - 0.175f) / 0.825f).coerceIn(0f, 1f)
        if (ringVisualProgress > 0f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 114.dp)
                    .size(44.dp)
                    .testTag("home_secret_hold_ring"),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeW = 3.dp.toPx()
                    drawCircle(
                        color = Color.White.copy(alpha = 0.14f * ringVisualProgress),
                        style = Stroke(width = strokeW)
                    )
                    drawArc(
                        color = ElectricCyan.copy(alpha = (0.35f + 0.65f * ringVisualProgress).coerceIn(0f, 1f)),
                        startAngle = -90f,
                        sweepAngle = 360f * ringVisualProgress,
                        useCenter = false,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                }
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = ElectricCyan.copy(alpha = (0.35f + 0.65f * ringVisualProgress).coerceIn(0f, 1f)),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        }
    }

    // Single Movie Delete Confirmation Dialog
    if (movieToDelete != null) {
        val target = movieToDelete!!
        AlertDialog(
            onDismissRequest = { movieToDelete = null },
            containerColor = MidnightNavy,
            title = { Text("Remove from Watchlist?", color = FrostWhite) },
            text = {
                Text(
                    text = "Are you sure you want to remove \"${target.title}\" from your library?",
                    color = SteelBlue,
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        repository.removeFromLibrary(target.id)
                        selectedForDeletionIds = selectedForDeletionIds - target.id
                        movieToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252)),
                    modifier = Modifier.testTag("home_confirm_remove_btn")
                ) {
                    Text("Remove", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { movieToDelete = null }) {
                    Text("Cancel", color = FrostWhite)
                }
            }
        )
    }

    // Multi-Select Delete Confirmation Dialog
    if (showBatchDeleteConfirmDialog && selectedForDeletionIds.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirmDialog = false },
            containerColor = MidnightNavy,
            title = { Text("Remove ${selectedForDeletionIds.size} Selected Movie(s)?", color = FrostWhite) },
            text = {
                Text(
                    text = "Are you sure you want to remove the ${selectedForDeletionIds.size} selected movie(s) from your library?",
                    color = SteelBlue,
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        repository.removeMultipleFromLibrary(selectedForDeletionIds)
                        selectedForDeletionIds = emptySet()
                        showBatchDeleteConfirmDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252)),
                    modifier = Modifier.testTag("home_confirm_batch_remove_btn")
                ) {
                    Text("Delete Selected", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirmDialog = false }) {
                    Text("Cancel", color = FrostWhite)
                }
            }
        )
    }

    // Rewatch Dialog for Home Screen
    if (rewatchTargetMovie != null) {
        val target = rewatchTargetMovie!!
        var sessionSliderValue by remember(target.id) {
            mutableFloatStateOf((if (target.userRating in 1..10) target.userRating else 8).toFloat())
        }
        val sessionRating = sessionSliderValue.roundToInt().coerceIn(1, 10)
        var sessionNotes by remember { mutableStateOf("") }
        val dateToday = remember { SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date()) }

        AlertDialog(
            onDismissRequest = { rewatchTargetMovie = null },
            containerColor = MidnightNavy,
            title = {
                Text("Log Rewatch #${target.rewatchCount.coerceAtLeast(1) + 1}", color = FrostWhite)
            },
            text = {
                Column {
                    Text(
                        text = "Recording a new viewing session for ${target.title}",
                        style = MaterialTheme.typography.bodySmall,
                        color = SteelBlue
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Session Rating:", color = FrostWhite, style = MaterialTheme.typography.labelMedium)
                        Text("$sessionRating / 10", color = ElectricCyan, style = MaterialTheme.typography.titleMedium)
                    }
                    Slider(
                        value = sessionSliderValue,
                        onValueChange = { sessionSliderValue = it },
                        valueRange = 1f..10f,
                        steps = 8,
                        modifier = Modifier.fillMaxWidth(),
                        colors = SliderDefaults.colors(
                            thumbColor = ElectricCyan,
                            activeTrackColor = ElectricCyan,
                            inactiveTrackColor = SteelBlue.copy(alpha = 0.3f)
                        )
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Viewing Notes (Optional):", color = FrostWhite, style = MaterialTheme.typography.labelSmall)
                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedTextField(
                        value = sessionNotes,
                        onValueChange = { sessionNotes = it },
                        placeholder = { Text("Did you notice something new this viewing?") },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricCyan,
                            unfocusedBorderColor = SteelBlue,
                            focusedTextColor = FrostWhite,
                            unfocusedTextColor = FrostWhite
                        ),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        repository.logRewatch(target, sessionRating, sessionNotes, dateToday)
                        rewatchTargetMovie = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan)
                ) {
                    Text("Record Rewatch", color = DeepBlack)
                }
            },
            dismissButton = {
                TextButton(onClick = { rewatchTargetMovie = null }) {
                    Text("Cancel", color = FrostWhite)
                }
            }
        )
    }
}

/**
 * Animated Squircle Plasma Mood Button with rotating plasma ring, orbiting light node,
 * and breathing neon halo around `Icons.Default.Psychology`.
 */
@Composable
fun PlasmaMoodTriggerButton(
    onClick: () -> Unit
) {
    val glassTransparency = com.example.ui.theme.LocalGlassTransparency.current.coerceIn(0f, 1f)
    val opacityFactor = (1f - glassTransparency).coerceIn(0f, 1f)
    val rimFactor = (0.30f + 0.70f * opacityFactor).coerceIn(0f, 1f)
    val squircleCorner = 15.dp
    val squircleShape = remember { RoundedCornerShape(squircleCorner) }

    val infiniteTransition = rememberInfiniteTransition(label = "plasma_mood_btn_anim")
    val ringAngleDeg by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "plasma_mood_ring_angle"
    )
    val breathPulse by infiniteTransition.animateFloat(
        initialValue = 0.82f,
        targetValue = 1.22f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1650, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "plasma_mood_breath"
    )

    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(squircleShape)
            .testTag("ai_mood_orb_button")
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val rPx = squircleCorner.toPx()
            val rad = Math.toRadians(ringAngleDeg.toDouble())
            val cosA = kotlin.math.cos(rad).toFloat()
            val sinA = kotlin.math.sin(rad).toFloat()
            val reach = size.maxDimension * 0.72f

            // Breathing plasma core background
            drawRoundRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFD500F9).copy(alpha = (0.50f * opacityFactor * breathPulse).coerceIn(0f, 1f)),
                        Color(0xFF00E5FF).copy(alpha = (0.32f * opacityFactor * breathPulse).coerceIn(0f, 1f)),
                        Color(0xFF0A111D).copy(alpha = (0.94f * opacityFactor).coerceIn(0f, 1f))
                    ),
                    center = Offset(
                        x = center.x + cosA * 3.dp.toPx(),
                        y = center.y + sinA * 3.dp.toPx()
                    ),
                    radius = size.maxDimension * 0.68f * breathPulse
                ),
                cornerRadius = CornerRadius(rPx, rPx)
            )

            // Rotating inner orbital ring around the icon
            val innerRingRadius = size.minDimension * 0.34f * (0.94f + 0.08f * (breathPulse - 0.82f))
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = (0.78f * rimFactor).coerceIn(0f, 1f)),
                        Color(0xFF00F5D4).copy(alpha = (0.85f * rimFactor).coerceIn(0f, 1f)),
                        Color(0xFFD500F9).copy(alpha = (0.85f * rimFactor).coerceIn(0f, 1f)),
                        Color.Transparent
                    ),
                    start = Offset(center.x - cosA * innerRingRadius, center.y - sinA * innerRingRadius),
                    end = Offset(center.x + cosA * innerRingRadius, center.y + sinA * innerRingRadius)
                ),
                radius = innerRingRadius,
                center = center,
                style = Stroke(width = 1.35.dp.toPx())
            )

            // Orbiting luminous particle on the ring
            val orbiterPos = Offset(
                x = center.x + cosA * innerRingRadius,
                y = center.y + sinA * innerRingRadius
            )
            drawCircle(
                color = Color(0xFF00F5D4).copy(alpha = (0.92f * rimFactor).coerceIn(0f, 1f)),
                radius = 2.4.dp.toPx() * breathPulse,
                center = orbiterPos
            )

            // Rotating & breathing outer squircle plasma border
            val sw = 1.95.dp.toPx() * (0.92f + 0.14f * (breathPulse - 0.82f))
            val borderColors = listOf(
                Color.White.copy(alpha = (0.95f * rimFactor).coerceIn(0f, 1f)),
                Color(0xFF00F5D4).copy(alpha = (0.95f * rimFactor).coerceIn(0f, 1f)),
                Color(0xFF00E5FF).copy(alpha = (0.90f * rimFactor).coerceIn(0f, 1f)),
                Color(0xFFD500F9).copy(alpha = (0.92f * rimFactor).coerceIn(0f, 1f)),
                Color(0xFF4361EE).copy(alpha = (0.88f * rimFactor).coerceIn(0f, 1f)),
                Color.White.copy(alpha = (0.90f * rimFactor).coerceIn(0f, 1f))
            )
            val haloSw = sw * 2.3f
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = borderColors.map { it.copy(alpha = (it.alpha * 0.32f * breathPulse).coerceIn(0f, 1f)) },
                    start = Offset(center.x - cosA * reach, center.y - sinA * reach),
                    end = Offset(center.x + cosA * reach, center.y + sinA * reach)
                ),
                topLeft = Offset(haloSw / 2f, haloSw / 2f),
                size = Size(size.width - haloSw, size.height - haloSw),
                cornerRadius = CornerRadius(rPx, rPx),
                style = Stroke(width = haloSw)
            )
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = borderColors,
                    start = Offset(center.x - cosA * reach, center.y - sinA * reach),
                    end = Offset(center.x + cosA * reach, center.y + sinA * reach)
                ),
                topLeft = Offset(sw / 2f, sw / 2f),
                size = Size(size.width - sw, size.height - sw),
                cornerRadius = CornerRadius(rPx, rPx),
                style = Stroke(width = sw)
            )
        }
        Icon(
            imageVector = Icons.Default.Psychology,
            contentDescription = "AI Mood Orbs",
            tint = Color.White,
            modifier = Modifier
                .requiredSize(22.dp)
                .graphicsLayer {
                    val iconScale = 0.96f + 0.06f * (breathPulse - 0.82f)
                    scaleX = iconScale
                    scaleY = iconScale
                }
        )
    }
}
