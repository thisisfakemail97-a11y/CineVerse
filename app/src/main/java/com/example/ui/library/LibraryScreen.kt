package com.example.ui.library

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CineverseRepository
import com.example.data.MovieFilterCriteria
import com.example.data.MovieItem
import com.example.ui.components.GlassCard
import com.example.ui.components.GlassIconButton
import com.example.ui.components.GlassPillButton
import com.example.ui.components.MoviePosterImage
import com.example.ui.components.RewatchSymbolCounterButton
import com.example.ui.components.holdToReorderItem
import com.example.ui.theme.DeepBlack
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.FrostWhite
import com.example.ui.theme.IcyBlue
import com.example.ui.theme.LocalHapticsEnabled
import com.example.ui.theme.MidnightNavy
import com.example.ui.theme.SteelBlue
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

enum class LibraryViewMode(val label: String, val icon: ImageVector) {
    DETAIL("Detail View", Icons.Default.ViewAgenda),
    LIST("List View", Icons.AutoMirrored.Filled.ViewList),
    COMPACT("Compact View", Icons.Default.Reorder),
    LARGE_ICONS("Large Icons", Icons.Default.GridView),
    MEDIUM_ICONS("Medium Icons", Icons.Default.ViewModule),
    SMALL_ICONS("Small Icons", Icons.Default.Apps);

    companion object {
        fun fromName(name: String?, default: LibraryViewMode = DETAIL): LibraryViewMode {
            if (name.isNullOrBlank()) return default
            return entries.find { it.name.equals(name, ignoreCase = true) } ?: default
        }
    }
}

/**
 * Smooth 'scale-in' and 'fade' entrance animation for movie tiles when the user swipes
 * between Home and Library pages or switches view modes, matching the fluid aesthetic
 * of the app's breathing soft-light background.
 */
@Composable
fun Modifier.fluidMovieTileEntrance(
    itemKey: Any,
    staggerIndex: Int = 0
): Modifier {
    var entered by remember(itemKey) { mutableStateOf(false) }
    LaunchedEffect(itemKey) {
        entered = true
    }
    val delayMs = (staggerIndex.coerceIn(0, 8)) * 22
    val animatedScale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.90f,
        animationSpec = tween(
            durationMillis = 360,
            delayMillis = delayMs,
            easing = FastOutSlowInEasing
        ),
        label = "movie_tile_scale_in"
    )
    val animatedAlpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(
            durationMillis = 320,
            delayMillis = delayMs,
            easing = FastOutSlowInEasing
        ),
        label = "movie_tile_fade_in"
    )
    val animatedTranslationY by animateFloatAsState(
        targetValue = if (entered) 0f else 18f,
        animationSpec = tween(
            durationMillis = 360,
            delayMillis = delayMs,
            easing = FastOutSlowInEasing
        ),
        label = "movie_tile_float_in"
    )
    return this.graphicsLayer {
        scaleX = animatedScale
        scaleY = animatedScale
        alpha = animatedAlpha
        translationY = animatedTranslationY
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    userLibrary: List<MovieItem>,
    onMovieClick: (MovieItem) -> Unit,
    onExploreClick: () -> Unit,
    onUpdateStatus: (String, String) -> Unit = { _, _ -> },
    onRemoveMovie: (String) -> Unit = {},
    onLogRewatch: (MovieItem, Int, String, String) -> Unit = { _, _, _, _ -> },
    onUpdateRating: (String, Int) -> Unit = { _, _ -> },
    isLockedFolderUnlocked: Boolean = false,
    openLockedFolderSignal: Int = 0,
    onRequestUnlockLockedFolder: () -> Unit = {},
    onLockNow: () -> Unit = {},
    onRequestChangePin: () -> Unit = {},
    onToggleLockMovie: ((MovieItem) -> Unit)? = null
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = LocalHapticsEnabled.current
    val repository = remember(context) { CineverseRepository.getInstance(context) }
    val prefs = remember(context) { context.getSharedPreferences("cineverse_vault", Context.MODE_PRIVATE) }
    val coroutineScope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }

    var filterCriteria by remember { mutableStateOf(MovieFilterCriteria(libraryStatus = "Watchlist", sortBy = "Custom Order")) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearchBubble by remember { mutableStateOf(false) }
    var showAdvancedFilterPanel by remember { mutableStateOf(false) }
    var biometricEnabled by remember { mutableStateOf(com.example.ui.components.LockedFolderAuthManager.isBiometricEnabled(context)) }
    val biometricsSupported = remember { com.example.ui.components.LockedFolderAuthManager.canUseBiometrics(context) }

    LaunchedEffect(openLockedFolderSignal, isLockedFolderUnlocked) {
        if (openLockedFolderSignal > 0 && isLockedFolderUnlocked) {
            filterCriteria = filterCriteria.copy(libraryStatus = "Locked")
        }
    }
    LaunchedEffect(isLockedFolderUnlocked) {
        if (!isLockedFolderUnlocked && filterCriteria.libraryStatus.equals("Locked", ignoreCase = true)) {
            filterCriteria = filterCriteria.copy(libraryStatus = "Watchlist")
        }
    }

    // Persistent Windows-Style 6 View Modes (Detail, List, Compact, Large/Medium/Small Icons)
    var currentViewMode by remember {
        mutableStateOf(
            LibraryViewMode.fromName(
                prefs.getString("library_view_mode", LibraryViewMode.DETAIL.name),
                LibraryViewMode.DETAIL
            )
        )
    }
    var showViewModeBar by remember { mutableStateOf(false) }

    // Single & Multi-Select Deletion + Multi-Item Hold-to-Drag State
    var selectedForDeletionIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var activeDraggingAnchorId by remember { mutableStateOf<String?>(null) }
    var showBatchDeleteConfirmDialog by remember { mutableStateOf(false) }
    var movieToRemove by remember { mutableStateOf<MovieItem?>(null) }
    var rewatchTargetMovie by remember { mutableStateOf<MovieItem?>(null) }

    val filteredMovies = remember(filterCriteria, searchQuery, userLibrary, isLockedFolderUnlocked) {
        if (filterCriteria.libraryStatus.equals("Locked", ignoreCase = true)) {
            if (!isLockedFolderUnlocked) {
                emptyList()
            } else {
                repository.filterAndSortMovies(
                    movies = userLibrary.filter { it.isLocked },
                    criteria = filterCriteria.copy(libraryStatus = "All"),
                    searchQuery = searchQuery
                )
            }
        } else {
            repository.filterAndSortMovies(
                movies = userLibrary,
                criteria = filterCriteria,
                searchQuery = searchQuery
            )
        }
    }

    val watchlistCount = remember(userLibrary) { userLibrary.count { it.userStatus.equals("Watchlist", true) || it.userStatus.isBlank() } }
    val watchedCount = remember(userLibrary) { userLibrary.count { it.userStatus.equals("Watched", true) } }
    val rewatchedCount = remember(userLibrary) { userLibrary.count { it.userStatus.equals("Watched", true) && it.rewatchCount >= 2 } }
    val droppedCount = remember(userLibrary) { userLibrary.count { it.userStatus.equals("Dropped", true) } }
    val lockedCount = remember(userLibrary, isLockedFolderUnlocked) {
        if (isLockedFolderUnlocked) userLibrary.count { it.isLocked } else 0
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        // Title Header + Pop-up Search Button + View Mode Button + Filter Button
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
                    text = "Your Library",
                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp),
                    color = FrostWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${filteredMovies.size} of ${userLibrary.size} titles • ${currentViewMode.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SteelBlue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("library_result_count_label")
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Subtle Lock Icon for Locked Folder (no badge count while locked)
                GlassIconButton(
                    icon = if (isLockedFolderUnlocked) Icons.Default.LockOpen else Icons.Default.Lock,
                    contentDescription = if (isLockedFolderUnlocked) "Lock Locked Folder" else "Open Locked Folder",
                    size = 44.dp,
                    tint = if (isLockedFolderUnlocked) ElectricCyan else SteelBlue.copy(alpha = 0.72f),
                    onClick = {
                        if (isLockedFolderUnlocked) {
                            onLockNow()
                        } else {
                            onRequestUnlockLockedFolder()
                        }
                    },
                    modifier = Modifier.testTag("watchlist_locked_folder_btn")
                )

                // Pop-up Search Bubble Trigger Button right beside View Mode button
                GlassIconButton(
                    icon = Icons.Default.Search,
                    contentDescription = "Search Library",
                    size = 44.dp,
                    tint = if (showSearchBubble || searchQuery.isNotBlank()) ElectricCyan else FrostWhite,
                    onClick = { showSearchBubble = !showSearchBubble },
                    modifier = Modifier.testTag("toggle_library_search_bubble_btn")
                )

                // View Mode Button right beside Filter button
                GlassIconButton(
                    icon = currentViewMode.icon,
                    contentDescription = "Change View Mode (${currentViewMode.label})",
                    size = 44.dp,
                    tint = if (showViewModeBar || currentViewMode != LibraryViewMode.DETAIL) ElectricCyan else FrostWhite,
                    onClick = { showViewModeBar = !showViewModeBar },
                    modifier = Modifier.testTag("toggle_library_view_mode_btn")
                )

                GlassIconButton(
                    icon = Icons.Default.Tune,
                    contentDescription = "Filters & Sort",
                    size = 44.dp,
                    tint = if (filterCriteria.hasActiveFilters() || showAdvancedFilterPanel) ElectricCyan else FrostWhite,
                    onClick = { showAdvancedFilterPanel = !showAdvancedFilterPanel },
                    modifier = Modifier.testTag("toggle_library_filters_btn")
                )
            }
        }

        // Pop-up Search Bubble (Only appears when Search button is clicked or query is active)
        val libOpacity = (1f - com.example.ui.theme.LocalGlassTransparency.current).coerceIn(0f, 1f)
        AnimatedVisibility(
            visible = showSearchBubble || searchQuery.isNotBlank(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .testTag("library_search_popup_bubble"),
                cornerRadius = 22.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search Library",
                        tint = ElectricCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search titles, directors, cast or year...", color = SteelBlue, fontSize = 13.sp) },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = {
                                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            searchQuery = ""
                                        },
                                        modifier = Modifier.testTag("clear_library_search_bubble_btn")
                                    ) {
                                        Icon(Icons.Default.Clear, contentDescription = "Clear Search", tint = IcyBlue)
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        searchQuery = ""
                                        showSearchBubble = false
                                    },
                                    modifier = Modifier.testTag("close_library_search_bubble_btn")
                                ) {
                                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Close Search Bubble", tint = SteelBlue)
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("library_filter_text_input"),
                        shape = RoundedCornerShape(18.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MidnightNavy.copy(alpha = (0.65f * libOpacity).coerceIn(0f, 1f)),
                            unfocusedContainerColor = Color.Transparent,
                            focusedBorderColor = ElectricCyan,
                            unfocusedBorderColor = Color.Transparent,
                            focusedTextColor = FrostWhite,
                            unfocusedTextColor = FrostWhite
                        ),
                        singleLine = true
                    )
                }
            }
        }

        // Windows-Style 6 View Mode Switcher Bar (Persisted in SharedPreferences)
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
                    .testTag("library_view_mode_bar"),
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
                            prefs.edit().putString("library_view_mode", mode.name).apply()
                        },
                        modifier = Modifier.testTag("library_view_mode_${mode.name.lowercase()}")
                    )
                }
            }
        }

        // Batch Multi-Select Deletion Action Bar
        AnimatedVisibility(
            visible = selectedForDeletionIds.isNotEmpty(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .testTag("library_batch_delete_bar"),
                cornerRadius = 16.dp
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
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = FrostWhite
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = {
                                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedForDeletionIds = filteredMovies.map { it.id }.toSet()
                            }
                        ) {
                            Text("Select All", color = IcyBlue, fontSize = 12.sp)
                        }
                        TextButton(
                            onClick = {
                                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedForDeletionIds = emptySet()
                            }
                        ) {
                            Text("Clear", color = SteelBlue, fontSize = 12.sp)
                        }
                        GlassPillButton(
                            text = "Delete (${selectedForDeletionIds.size})",
                            icon = Icons.Default.DeleteOutline,
                            compact = true,
                            isActive = true,
                            onClick = { showBatchDeleteConfirmDialog = true },
                            modifier = Modifier.testTag("lib_delete_selected_btn")
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Status Filter Row: All, Watchlist, Watched, Rewatched, Dropped (+ Locked Folder when unlocked)
        Row(
            modifier = Modifier
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val statusItems = buildList {
                add(Triple("All", Icons.Default.VideoLibrary, userLibrary.size))
                add(Triple("Watchlist", Icons.Default.Bookmark, watchlistCount))
                add(Triple("Watched", Icons.Default.CheckCircle, watchedCount))
                add(Triple("Rewatched", Icons.Default.Replay, rewatchedCount))
                add(Triple("Dropped", Icons.Default.DeleteOutline, droppedCount))
                if (isLockedFolderUnlocked) {
                    add(Triple("Locked", Icons.Default.LockOpen, lockedCount))
                }
            }

            statusItems.forEach { (status, icon, count) ->
                val isSelected = filterCriteria.libraryStatus.equals(status, ignoreCase = true)
                GlassPillButton(
                    text = "$count",
                    icon = icon,
                    compact = true,
                    isActive = isSelected,
                    onClick = {
                        filterCriteria = filterCriteria.copy(libraryStatus = status)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("library_status_tab_${status.lowercase()}")
                )
            }
        }

        // Unlocked Locked Folder Controls Strip (Lock Now, Change PIN, Face/Fingerprint toggle)
        AnimatedVisibility(
            visible = isLockedFolderUnlocked && filterCriteria.libraryStatus.equals("Locked", ignoreCase = true),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .testTag("locked_folder_banner"),
                cornerRadius = 18.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LockOpen,
                                contentDescription = "Locked Folder Unlocked",
                                tint = ElectricCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Column {
                                Text(
                                    text = "Locked Folder ($lockedCount)",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = FrostWhite
                                )
                                Text(
                                    text = "Hidden on Home • Auto-locks in background",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SteelBlue
                                )
                            }
                        }
                        GlassPillButton(
                            text = "Lock Now",
                            icon = Icons.Default.Lock,
                            compact = true,
                            isActive = true,
                            onClick = onLockNow,
                            modifier = Modifier.testTag("locked_folder_lock_now_btn")
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GlassPillButton(
                            text = "Change PIN",
                            icon = Icons.Default.Pin,
                            compact = true,
                            isActive = false,
                            onClick = onRequestChangePin,
                            modifier = Modifier.testTag("locked_folder_change_pin_btn")
                        )
                        if (biometricsSupported) {
                            GlassPillButton(
                                text = if (biometricEnabled) "Face / Fingerprint: ON" else "Face / Fingerprint: OFF",
                                icon = Icons.Default.Fingerprint,
                                compact = true,
                                isActive = biometricEnabled,
                                onClick = {
                                    val next = !biometricEnabled
                                    biometricEnabled = next
                                    com.example.ui.components.LockedFolderAuthManager.setBiometricEnabled(context, next)
                                },
                                modifier = Modifier.testTag("locked_folder_biometric_toggle_btn")
                            )
                        }
                    }
                }
            }
        }

        // VERTICALLY SCROLLABLE MULTI-DIMENSION MOVIE FILTERS & SORT PANEL
        AnimatedVisibility(
            visible = showAdvancedFilterPanel,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            MovieFiltersPanel(
                criteria = filterCriteria,
                resultCount = filteredMovies.size,
                onCriteriaChange = { filterCriteria = it },
                onClearFilters = {
                    filterCriteria = MovieFilterCriteria(libraryStatus = filterCriteria.libraryStatus)
                    searchQuery = ""
                },
                onClosePanel = { showAdvancedFilterPanel = false }
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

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
                .fillMaxWidth()
                .weight(1f)
        ) {
            if (filteredMovies.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .padding(horizontal = 24.dp, vertical = 48.dp)
                            .testTag("library_empty_result_state")
                    ) {
                        Icon(
                            imageVector = Icons.Default.BookmarkBorder,
                            contentDescription = "Empty",
                            tint = SteelBlue,
                            modifier = Modifier.size(56.dp)
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = if (searchQuery.isNotBlank() || filterCriteria.hasActiveFilters()) {
                                "No titles match your active filters"
                            } else {
                                "No titles in ${filterCriteria.libraryStatus}"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = FrostWhite,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (searchQuery.isNotBlank() || filterCriteria.hasActiveFilters()) {
                                "Try clearing one or more filter dimensions to broaden your results."
                            } else {
                                "Use the Search tab in the bottom dock to discover and add movies or series, or pull down to sync."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = SteelBlue,
                            textAlign = TextAlign.Center
                        )
                        if (searchQuery.isNotBlank() || filterCriteria.hasActiveFilters()) {
                            Spacer(modifier = Modifier.height(16.dp))
                            GlassPillButton(
                                text = "Clear Filters",
                                icon = Icons.Default.ClearAll,
                                isActive = true,
                                onClick = {
                                    filterCriteria = MovieFilterCriteria(libraryStatus = "All")
                                    searchQuery = ""
                                },
                                modifier = Modifier.testTag("empty_state_clear_filters_btn")
                            )
                        }
                    }
                }
            } else {
                val visibleMovieIds = remember(filteredMovies) { filteredMovies.map { it.id } }

                fun handleGatherMultiSelected(anchorMovie: MovieItem) {
                    if (selectedForDeletionIds.isNotEmpty()) {
                        val nextSelected = selectedForDeletionIds + anchorMovie.id
                        selectedForDeletionIds = nextSelected
                        if (filterCriteria.sortBy != "Custom Order") {
                            filterCriteria = filterCriteria.copy(sortBy = "Custom Order")
                        }
                        repository.gatherSelectedLibraryItemsToAnchor(anchorMovie.id, nextSelected)
                    }
                }

                fun handleReorderMovie(anchorMovie: MovieItem, stepDelta: Int) {
                    if (filterCriteria.sortBy != "Custom Order") {
                        filterCriteria = filterCriteria.copy(sortBy = "Custom Order")
                    }
                    repository.moveLibraryItemsByStep(
                        anchorMovieId = anchorMovie.id,
                        selectedMovieIds = selectedForDeletionIds,
                        stepDelta = stepDelta,
                        visibleMovieIds = visibleMovieIds
                    )
                }

                when (currentViewMode) {
                    LibraryViewMode.DETAIL, LibraryViewMode.LIST -> {
                        val isCompactList = currentViewMode == LibraryViewMode.LIST
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 110.dp),
                            verticalArrangement = Arrangement.spacedBy(if (isCompactList) 8.dp else 12.dp)
                        ) {
                            itemsIndexed(
                                items = filteredMovies,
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
                                    onMoveWatched = { onUpdateStatus(movie.id, "Watched") },
                                    onMoveWatchlist = { onUpdateStatus(movie.id, "Watchlist") },
                                    onMoveDropped = { onUpdateStatus(movie.id, "Dropped") },
                                    onRewatch = { rewatchTargetMovie = movie },
                                    onAdjustRewatchCount = { delta ->
                                        repository.adjustRewatchCount(movie.id, delta)
                                    },
                                    onSliderRatingChange = { newRating ->
                                        onUpdateRating(movie.id, newRating)
                                    },
                                    onRemove = { movieToRemove = movie },
                                    onToggleLock = onToggleLockMovie?.let { cb -> { cb(movie) } },
                                    selectedCount = effectiveSelectedCount,
                                    isPartOfActiveMultiDrag = activeDraggingAnchorId != null && activeDraggingAnchorId != movie.id && isChecked,
                                    onPickedUpChanged = { pickedUp ->
                                        activeDraggingAnchorId = if (pickedUp) movie.id else null
                                    },
                                    onGatherMultiSelected = { handleGatherMultiSelected(movie) },
                                    onReorderByStep = { stepDelta -> handleReorderMovie(movie, stepDelta) },
                                    staggerIndex = index
                                )
                            }
                        }
                    }

                    LibraryViewMode.COMPACT -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("library_compact_list"),
                            contentPadding = PaddingValues(bottom = 110.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            itemsIndexed(
                                items = filteredMovies,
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
                                    onMoveWatched = { onUpdateStatus(movie.id, "Watched") },
                                    onMoveWatchlist = { onUpdateStatus(movie.id, "Watchlist") },
                                    onRewatch = { rewatchTargetMovie = movie },
                                    onAdjustRewatchCount = { delta ->
                                        repository.adjustRewatchCount(movie.id, delta)
                                    },
                                    onRemove = { movieToRemove = movie },
                                    onToggleLock = onToggleLockMovie?.let { cb -> { cb(movie) } },
                                    selectedCount = effectiveSelectedCount,
                                    isPartOfActiveMultiDrag = activeDraggingAnchorId != null && activeDraggingAnchorId != movie.id && isChecked,
                                    onPickedUpChanged = { pickedUp ->
                                        activeDraggingAnchorId = if (pickedUp) movie.id else null
                                    },
                                    onGatherMultiSelected = { handleGatherMultiSelected(movie) },
                                    onReorderByStep = { stepDelta -> handleReorderMovie(movie, stepDelta) },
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
                            columns = GridCells.Fixed(columns),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("library_icon_grid_$columns"),
                            contentPadding = PaddingValues(bottom = 110.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            itemsIndexed(
                                items = filteredMovies,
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
                                    onMoveWatched = { onUpdateStatus(movie.id, "Watched") },
                                    onMoveWatchlist = { onUpdateStatus(movie.id, "Watchlist") },
                                    onRemove = { movieToRemove = movie },
                                    onToggleLock = onToggleLockMovie?.let { cb -> { cb(movie) } },
                                    selectedCount = effectiveSelectedCount,
                                    isPartOfActiveMultiDrag = activeDraggingAnchorId != null && activeDraggingAnchorId != movie.id && isChecked,
                                    onPickedUpChanged = { pickedUp ->
                                        activeDraggingAnchorId = if (pickedUp) movie.id else null
                                    },
                                    onGatherMultiSelected = { handleGatherMultiSelected(movie) },
                                    onReorderByStep = { stepDelta -> handleReorderMovie(movie, stepDelta) },
                                    staggerIndex = index
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Single Movie Delete Confirmation Dialog
    if (movieToRemove != null) {
        val target = movieToRemove!!
        AlertDialog(
            onDismissRequest = { movieToRemove = null },
            containerColor = MidnightNavy,
            title = { Text("Remove from Library?", color = FrostWhite) },
            text = {
                Text(
                    text = "Are you sure you want to remove \"${target.title}\" from your personal library?",
                    color = SteelBlue,
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRemoveMovie(target.id)
                        selectedForDeletionIds = selectedForDeletionIds - target.id
                        movieToRemove = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252)),
                    modifier = Modifier.testTag("confirm_remove_movie_btn")
                ) {
                    Text("Remove", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { movieToRemove = null }) {
                    Text("Cancel", color = FrostWhite)
                }
            }
        )
    }

    // Batch Multi-Select Delete Confirmation Dialog
    if (showBatchDeleteConfirmDialog && selectedForDeletionIds.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirmDialog = false },
            containerColor = MidnightNavy,
            title = { Text("Remove ${selectedForDeletionIds.size} Selected Title(s)?", color = FrostWhite) },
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
                    modifier = Modifier.testTag("confirm_batch_remove_btn")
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
                        onLogRewatch(target, sessionRating, sessionNotes, dateToday)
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
 * Compact View (Smaller than List View — No Poster):
 * Shows the clearly visible, multi-line wrapped movie name + compact year/type details on the left,
 * and Checkbox, Delete (Dustbin), Save/Saved, Watch/Watched, and Rewatch (Watch Again) on the right.
 * Each movie sits inside a distinct glass row so titles never blend together or get cut off.
 */
@Composable
fun LibraryCompactRowCard(
    movie: MovieItem,
    isSelectedForDeletion: Boolean,
    onToggleSelectForDeletion: () -> Unit,
    onClick: () -> Unit,
    onMoveWatched: () -> Unit,
    onMoveWatchlist: () -> Unit,
    onRewatch: () -> Unit,
    onAdjustRewatchCount: ((Int) -> Unit)? = null,
    onRemove: () -> Unit,
    onToggleLock: (() -> Unit)? = null,
    selectedCount: Int = 1,
    isPartOfActiveMultiDrag: Boolean = false,
    onPickedUpChanged: ((Boolean) -> Unit)? = null,
    onGatherMultiSelected: (() -> Unit)? = null,
    onReorderByStep: ((Int) -> Unit)? = null,
    cardTagPrefix: String = "library_item_card_",
    staggerIndex: Int = 0
) {
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = LocalHapticsEnabled.current
    val isWatched = movie.userStatus.equals("Watched", ignoreCase = true)
    val isInWatchlist = movie.userStatus.equals("Watchlist", ignoreCase = true) || movie.userStatus.isBlank()
    val btnOpacity = (1f - com.example.ui.theme.LocalGlassTransparency.current).coerceIn(0f, 1f)
    val btnRim = (0.25f + 0.75f * btnOpacity).coerceIn(0f, 1f)

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .fluidMovieTileEntrance(itemKey = "$cardTagPrefix${movie.id}", staggerIndex = staggerIndex)
            .holdToReorderItem(
                itemKey = movie.id,
                enabled = onReorderByStep != null,
                isGrid = false,
                stepThresholdDp = 48.dp,
                selectedCount = selectedCount,
                isPartOfActiveMultiDrag = isPartOfActiveMultiDrag,
                onGatherMultiSelected = onGatherMultiSelected,
                onPickedUpChanged = onPickedUpChanged,
                onMoveByStep = { step -> onReorderByStep?.invoke(step) }
            )
            .testTag("$cardTagPrefix${movie.id}"),
        cornerRadius = 14.dp,
        borderWidth = 1.1.dp,
        onClick = {
            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left: Checkbox + Clearly visible wrapped Movie Name + Year/Runtime
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF142438).copy(alpha = (0.85f * btnOpacity).coerceIn(0f, 1f)))
                        .clickable {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleSelectForDeletion()
                        }
                        .testTag("lib_select_checkbox_${movie.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isSelectedForDeletion) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                        contentDescription = "Select ${movie.title}",
                        tint = if (isSelectedForDeletion) ElectricCyan else SteelBlue,
                        modifier = Modifier.size(16.dp)
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = movie.title,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 13.5.sp,
                            lineHeight = 17.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = FrostWhite,
                        maxLines = 3,
                        softWrap = true,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append("${movie.releaseYear}")
                            if (movie.runtime.isNotBlank()) append(" • ${movie.runtime}")
                            if (isWatched && movie.userRating > 0) append(" • ★ ${movie.userRating}/10")
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = SteelBlue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Right: Compact Action Controls (Saved, Watched, Watch Again / Rewatch, Delete Dustbin)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                // 1. Saved / Watchlist toggle
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (isInWatchlist) ElectricCyan.copy(alpha = (0.30f * btnOpacity).coerceIn(0f, 1f))
                            else Color(0xFF15253A).copy(alpha = (0.90f * btnOpacity).coerceIn(0f, 1f))
                        )
                        .border(
                            1.dp,
                            if (isInWatchlist) ElectricCyan.copy(alpha = btnRim) else IcyBlue.copy(alpha = 0.30f * btnRim),
                            RoundedCornerShape(9.dp)
                        )
                        .clickable {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onMoveWatchlist()
                        }
                        .testTag("lib_watchlist_btn_${movie.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isInWatchlist) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                        contentDescription = "Save to Watchlist",
                        tint = if (isInWatchlist) ElectricCyan else FrostWhite,
                        modifier = Modifier.size(16.dp)
                    )
                }

                // 2. Watch / Watched toggle
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (isWatched) Color(0xFF00F5D4).copy(alpha = (0.30f * btnOpacity).coerceIn(0f, 1f))
                            else Color(0xFF15253A).copy(alpha = (0.90f * btnOpacity).coerceIn(0f, 1f))
                        )
                        .border(
                            1.dp,
                            if (isWatched) Color(0xFF00F5D4).copy(alpha = btnRim) else IcyBlue.copy(alpha = 0.30f * btnRim),
                            RoundedCornerShape(9.dp)
                        )
                        .clickable {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onMoveWatched()
                        }
                        .testTag("lib_watched_btn_${movie.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isWatched) Icons.Default.CheckCircle else Icons.Outlined.CheckCircle,
                        contentDescription = "Mark Watched",
                        tint = if (isWatched) Color(0xFF00F5D4) else FrostWhite,
                        modifier = Modifier.size(16.dp)
                    )
                }

                // 3. Watch Again / Rewatch counter + Direct Minus/Plus buttons when Rewatched
                if (isWatched && movie.rewatchCount >= 2 && onAdjustRewatchCount != null) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF15253A).copy(alpha = (0.92f * btnOpacity).coerceIn(0f, 1f)))
                            .border(1.dp, ElectricCyan.copy(alpha = 0.55f * btnRim), RoundedCornerShape(8.dp))
                            .clickable {
                                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onAdjustRewatchCount(-1)
                            }
                            .testTag("lib_rewatch_minus_btn_${movie.id}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Remove,
                            contentDescription = "Decrease Rewatch Count",
                            tint = FrostWhite,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                RewatchSymbolCounterButton(
                    rewatchCount = if (isWatched) movie.rewatchCount.coerceAtLeast(1) else 0,
                    size = 32.dp,
                    accentColor = ElectricCyan,
                    testTagName = "lib_rewatch_btn_${movie.id}",
                    isWatched = isWatched,
                    onClick = {
                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (!isWatched) {
                            onMoveWatched()
                        } else {
                            onRewatch()
                        }
                    }
                )

                if (isWatched && movie.rewatchCount >= 2 && onAdjustRewatchCount != null) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(ElectricCyan.copy(alpha = (0.28f * btnOpacity).coerceIn(0f, 1f)))
                            .border(1.dp, ElectricCyan.copy(alpha = 0.75f * btnRim), RoundedCornerShape(8.dp))
                            .clickable {
                                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onAdjustRewatchCount(1)
                            }
                            .testTag("lib_rewatch_plus_btn_${movie.id}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Increase Rewatch Count",
                            tint = ElectricCyan,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                // 4. Optional Lock / Unlock quick toggle for Locked Folder
                if (onToggleLock != null) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(
                                if (movie.isLocked) ElectricCyan.copy(alpha = (0.28f * btnOpacity).coerceIn(0f, 1f))
                                else Color(0xFF15253A).copy(alpha = (0.90f * btnOpacity).coerceIn(0f, 1f))
                            )
                            .border(
                                1.dp,
                                if (movie.isLocked) ElectricCyan.copy(alpha = btnRim) else IcyBlue.copy(alpha = 0.30f * btnRim),
                                RoundedCornerShape(9.dp)
                            )
                            .clickable {
                                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleLock()
                            }
                            .testTag("lib_lock_btn_${movie.id}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (movie.isLocked) Icons.Default.LockOpen else Icons.Default.Lock,
                            contentDescription = if (movie.isLocked) "Remove ${movie.title} from Locked Folder" else "Move ${movie.title} to Locked Folder",
                            tint = if (movie.isLocked) ElectricCyan else SteelBlue,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                // 5. Small Dustbin Delete button
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(Color(0xFF2A1622).copy(alpha = (0.85f * btnOpacity).coerceIn(0f, 1f)))
                        .border(1.dp, Color(0xFFFF6B6B).copy(alpha = 0.45f * btnRim), RoundedCornerShape(9.dp))
                        .clickable {
                            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onRemove()
                        }
                        .testTag("lib_dustbin_btn_${movie.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete ${movie.title}",
                        tint = Color(0xFFFF6B6B),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

/**
 * Windows-Style Icon Grid Card (Large Icons = 2 cols, Medium Icons = 3 cols, Small Icons = 4 cols)
 * Wraps movie titles across multiple lines so movie names are never cut off to a few letters.
 */
@Composable
fun LibraryIconGridCard(
    movie: MovieItem,
    columns: Int,
    isSelectedForDeletion: Boolean,
    onToggleSelectForDeletion: () -> Unit,
    onClick: () -> Unit,
    onMoveWatched: () -> Unit,
    onMoveWatchlist: () -> Unit,
    onRemove: () -> Unit,
    onToggleLock: (() -> Unit)? = null,
    selectedCount: Int = 1,
    isPartOfActiveMultiDrag: Boolean = false,
    onPickedUpChanged: ((Boolean) -> Unit)? = null,
    onGatherMultiSelected: (() -> Unit)? = null,
    onReorderByStep: ((Int) -> Unit)? = null,
    cardTagPrefix: String = "library_item_card_",
    staggerIndex: Int = 0
) {
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = LocalHapticsEnabled.current
    val isWatched = movie.userStatus.equals("Watched", ignoreCase = true)
    val isInWatchlist = movie.userStatus.equals("Watchlist", ignoreCase = true) || movie.userStatus.isBlank()
    val btnOpacity = (1f - com.example.ui.theme.LocalGlassTransparency.current).coerceIn(0f, 1f)
    val titleFontSize = when (columns) {
        2 -> 13.sp
        3 -> 11.5.sp
        else -> 10.5.sp
    }
    val titleLineHeight = when (columns) {
        2 -> 16.sp
        3 -> 14.5.sp
        else -> 13.sp
    }
    val actionHeight = when (columns) {
        2 -> 36.dp
        3 -> 30.dp
        else -> 26.dp
    }

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .fluidMovieTileEntrance(itemKey = "$cardTagPrefix${movie.id}_$columns", staggerIndex = staggerIndex)
            .holdToReorderItem(
                itemKey = movie.id,
                enabled = onReorderByStep != null,
                isGrid = true,
                selectedCount = selectedCount,
                isPartOfActiveMultiDrag = isPartOfActiveMultiDrag,
                onGatherMultiSelected = onGatherMultiSelected,
                onPickedUpChanged = onPickedUpChanged,
                onMoveByStep = { step -> onReorderByStep?.invoke(step) }
            )
            .testTag("$cardTagPrefix${movie.id}"),
        cornerRadius = if (columns >= 4) 12.dp else 16.dp,
        onClick = {
            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.68f)
            ) {
                MoviePosterImage(
                    posterUrl = movie.posterUrl,
                    title = movie.title,
                    signatureColorHex = movie.signatureColorHex,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    releaseYear = movie.releaseYear,
                    movieId = movie.id
                )

                // Top-left selection checkbox + Top-right small dustbin icon
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (columns >= 4) 22.dp else 26.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(DeepBlack.copy(alpha = 0.68f))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleSelectForDeletion()
                            }
                            .testTag("lib_select_checkbox_${movie.id}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isSelectedForDeletion) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                            contentDescription = "Select ${movie.title}",
                            tint = if (isSelectedForDeletion) ElectricCyan else FrostWhite,
                            modifier = Modifier.size(if (columns >= 4) 14.dp else 16.dp)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (onToggleLock != null) {
                            Box(
                                modifier = Modifier
                                    .size(if (columns >= 4) 22.dp else 26.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(DeepBlack.copy(alpha = 0.68f))
                                    .clickable {
                                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onToggleLock()
                                    }
                                    .testTag("lib_lock_btn_${movie.id}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (movie.isLocked) Icons.Default.LockOpen else Icons.Default.Lock,
                                    contentDescription = if (movie.isLocked) "Remove from Locked Folder" else "Move to Locked Folder",
                                    tint = if (movie.isLocked) ElectricCyan else FrostWhite,
                                    modifier = Modifier.size(if (columns >= 4) 13.dp else 14.dp)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .size(if (columns >= 4) 22.dp else 26.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(DeepBlack.copy(alpha = 0.68f))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onRemove()
                                }
                                .testTag("lib_dustbin_btn_${movie.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Delete ${movie.title}",
                                tint = Color(0xFFFF6B6B),
                                modifier = Modifier.size(if (columns >= 4) 14.dp else 15.dp)
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (columns >= 4) 6.dp else 8.dp, vertical = 6.dp)
            ) {
                Text(
                    text = movie.title,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = titleFontSize,
                        lineHeight = titleLineHeight,
                        fontWeight = FontWeight.Bold
                    ),
                    color = FrostWhite,
                    maxLines = if (columns >= 4) 3 else 2,
                    softWrap = true,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(actionHeight)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (isInWatchlist) ElectricCyan.copy(alpha = (0.30f * btnOpacity).coerceIn(0f, 1f))
                                else Color(0xFF15253A).copy(alpha = (0.90f * btnOpacity).coerceIn(0f, 1f))
                            )
                            .clickable { onMoveWatchlist() }
                            .testTag("lib_watchlist_btn_${movie.id}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isInWatchlist) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                            contentDescription = "Watchlist",
                            tint = if (isInWatchlist) ElectricCyan else FrostWhite,
                            modifier = Modifier.size(if (columns >= 4) 13.dp else 16.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(actionHeight)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (isWatched) Color(0xFF00F5D4).copy(alpha = (0.30f * btnOpacity).coerceIn(0f, 1f))
                                else Color(0xFF15253A).copy(alpha = (0.90f * btnOpacity).coerceIn(0f, 1f))
                            )
                            .clickable { onMoveWatched() }
                            .testTag("lib_watched_btn_${movie.id}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isWatched) Icons.Default.CheckCircle else Icons.Outlined.CheckCircle,
                            contentDescription = "Watched",
                            tint = if (isWatched) Color(0xFF00F5D4) else FrostWhite,
                            modifier = Modifier.size(if (columns >= 4) 13.dp else 16.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * VERTICALLY SCROLLABLE MULTI-DIMENSION MOVIE FILTERS & SORT PANEL
 * Allows scrolling up/down so Runtime, My Rating, and Sort By never get hidden below the bottom dock.
 */
@Composable
fun MovieFiltersPanel(
    criteria: MovieFilterCriteria,
    resultCount: Int,
    onCriteriaChange: (MovieFilterCriteria) -> Unit,
    onClearFilters: () -> Unit,
    onClosePanel: () -> Unit = {}
) {
    val filterScrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .testTag("movie_filters_panel"),
        cornerRadius = 22.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp)
                .verticalScroll(filterScrollState)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "MULTI-DIMENSION FILTERS ($resultCount matches)",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = ElectricCyan
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(
                        onClick = onClearFilters,
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.testTag("clear_all_filters_btn")
                    ) {
                        Text("Clear Filters", color = IcyBlue, style = MaterialTheme.typography.labelSmall)
                    }
                    IconButton(
                        onClick = onClosePanel,
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ExpandLess,
                            contentDescription = "Collapse Filters",
                            tint = ElectricCyan
                        )
                    }
                }
            }

            // 1. Content Type
            FilterChipRow(
                label = "Content Type",
                options = listOf("All", "Movie", "Web Series", "TV Show", "Documentary", "Anime"),
                selected = criteria.contentType,
                onSelect = { onCriteriaChange(criteria.copy(contentType = it)) }
            )

            // 2. Genre
            FilterChipRow(
                label = "Genre",
                options = listOf("All", "Sci-Fi", "Drama", "Thriller", "Action", "Mystery", "Comedy", "Adventure", "Crime"),
                selected = criteria.genre,
                onSelect = { onCriteriaChange(criteria.copy(genre = it)) }
            )

            // 3. Language
            FilterChipRow(
                label = "Language",
                options = listOf("All", "English", "Japanese", "Korean", "German", "French", "Hindi", "Spanish"),
                selected = criteria.language,
                onSelect = { onCriteriaChange(criteria.copy(language = it)) }
            )

            // 4. Country
            FilterChipRow(
                label = "Country",
                options = listOf("All", "USA", "UK", "Japan", "South Korea", "Germany", "France", "India", "Australia"),
                selected = criteria.country,
                onSelect = { onCriteriaChange(criteria.copy(country = it)) }
            )

            // 5. Release Year Range
            val yearLabel = when {
                criteria.minYear == 2020 -> "2020s"
                criteria.minYear == 2010 && criteria.maxYear == 2019 -> "2010s"
                criteria.minYear == 2000 && criteria.maxYear == 2009 -> "2000s"
                criteria.maxYear == 1999 -> "Pre-2000"
                else -> "All Years"
            }
            FilterChipRow(
                label = "Release Year",
                options = listOf("All Years", "2020s", "2010s", "2000s", "Pre-2000"),
                selected = yearLabel,
                onSelect = { sel ->
                    val (minY, maxY) = when (sel) {
                        "2020s" -> 2020 to 2026
                        "2010s" -> 2010 to 2019
                        "2000s" -> 2000 to 2009
                        "Pre-2000" -> 1950 to 1999
                        else -> 1950 to 2026
                    }
                    onCriteriaChange(criteria.copy(minYear = minY, maxYear = maxY))
                }
            )

            // 6. Runtime
            val runtimeLabel = when (criteria.maxRuntimeMinutes) {
                100 -> "Under 100m"
                150 -> "Under 150m"
                else -> "Any Runtime"
            }
            FilterChipRow(
                label = "Runtime",
                options = listOf("Any Runtime", "Under 100m", "Under 150m"),
                selected = runtimeLabel,
                onSelect = { sel ->
                    val maxR = when (sel) {
                        "Under 100m" -> 100
                        "Under 150m" -> 150
                        else -> 300
                    }
                    onCriteriaChange(criteria.copy(maxRuntimeMinutes = maxR))
                }
            )

            // 7. My Rating
            val ratingLabel = when {
                criteria.minPersonalRating >= 9 -> "My Rating 9+"
                criteria.minPersonalRating >= 8 -> "My Rating 8+"
                criteria.minPersonalRating >= 7 -> "My Rating 7+"
                else -> "Any Rating"
            }
            FilterChipRow(
                label = "My Rating",
                options = listOf("Any Rating", "My Rating 7+", "My Rating 8+", "My Rating 9+"),
                selected = ratingLabel,
                onSelect = { sel ->
                    when (sel) {
                        "My Rating 7+" -> onCriteriaChange(criteria.copy(minPersonalRating = 7, minPublicRating = 0.0))
                        "My Rating 8+" -> onCriteriaChange(criteria.copy(minPersonalRating = 8, minPublicRating = 0.0))
                        "My Rating 9+" -> onCriteriaChange(criteria.copy(minPersonalRating = 9, minPublicRating = 0.0))
                        else -> onCriteriaChange(criteria.copy(minPersonalRating = 0, minPublicRating = 0.0))
                    }
                }
            )

            // 8. Sort Option
            val sortDisplay = if (criteria.sortBy == "Personal Rating") "My Rating" else criteria.sortBy
            FilterChipRow(
                label = "Sort By",
                options = listOf("Custom Order", "Title", "Year", "My Rating", "Runtime"),
                selected = sortDisplay,
                onSelect = { sel ->
                    val mappedSort = if (sel == "My Rating") "Personal Rating" else sel
                    onCriteriaChange(criteria.copy(sortBy = mappedSort))
                }
            )

            // Bottom Scroll Up & Done Bar so bottom filter options are always comfortably above buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = {
                        coroutineScope.launch { filterScrollState.animateScrollTo(0) }
                    }
                ) {
                    Icon(Icons.Default.ArrowUpward, contentDescription = "Scroll to Top", tint = IcyBlue, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Scroll to Top", color = IcyBlue, style = MaterialTheme.typography.labelSmall)
                }

                GlassPillButton(
                    text = "Done",
                    icon = Icons.Default.Check,
                    compact = true,
                    isActive = true,
                    onClick = onClosePanel
                )
            }
        }
    }
}

@Composable
private fun FilterChipRow(
    label: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val chipOpacity = (1f - com.example.ui.theme.LocalGlassTransparency.current).coerceIn(0f, 1f)
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = SteelBlue
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { opt ->
                val isSelected = selected.equals(opt, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isSelected) ElectricCyan.copy(alpha = (0.34f * chipOpacity).coerceIn(0f, 1f))
                            else Color(0xFF132235).copy(alpha = (0.92f * chipOpacity).coerceIn(0f, 1f))
                        )
                        .border(
                            1.dp,
                            if (isSelected) ElectricCyan else IcyBlue.copy(alpha = 0.28f),
                            RoundedCornerShape(12.dp)
                        )
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(opt)
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = opt,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = if (isSelected) FrostWhite else IcyBlue,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Library Movie Card supporting Detail View & List View, with:
 * - Full multi-line wrapped Movie Title (never truncated to a single clipped line).
 * - Small Dustbin Icon & Selection Checkbox for fast single or multi-select removal with confirmation.
 * - Three buttons directly below the movie name: Watchlist, Watched, and Rewatch.
 * - Inline 1-to-10 Rating Slider that ONLY appears when Watched is clicked (`isWatched == true`).
 */
@Composable
fun LibraryItemCard(
    movie: MovieItem,
    isCompactList: Boolean = false,
    isSelectedForDeletion: Boolean = false,
    onToggleSelectForDeletion: () -> Unit = {},
    onClick: () -> Unit,
    onMoveWatched: () -> Unit,
    onMoveWatchlist: () -> Unit,
    onMoveDropped: () -> Unit,
    onRewatch: () -> Unit,
    onAdjustRewatchCount: ((Int) -> Unit)? = null,
    onSliderRatingChange: (Int) -> Unit = {},
    onRemove: () -> Unit,
    onToggleLock: (() -> Unit)? = null,
    selectedCount: Int = 1,
    isPartOfActiveMultiDrag: Boolean = false,
    onPickedUpChanged: ((Boolean) -> Unit)? = null,
    onGatherMultiSelected: (() -> Unit)? = null,
    onReorderByStep: ((Int) -> Unit)? = null,
    cardTagPrefix: String = "library_item_card_",
    staggerIndex: Int = 0
) {
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = LocalHapticsEnabled.current
    var showMenu by remember { mutableStateOf(false) }
    var sliderVal by remember(movie.id, movie.userRating) {
        mutableFloatStateOf((if (movie.userRating in 1..10) movie.userRating else 8).toFloat())
    }

    val isWatched = movie.userStatus.equals("Watched", ignoreCase = true)
    val isInWatchlist = movie.userStatus.equals("Watchlist", ignoreCase = true) || movie.userStatus.isBlank()

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .fluidMovieTileEntrance(itemKey = "$cardTagPrefix${movie.id}_$isCompactList", staggerIndex = staggerIndex)
            .holdToReorderItem(
                itemKey = movie.id,
                enabled = onReorderByStep != null,
                isGrid = false,
                selectedCount = selectedCount,
                isPartOfActiveMultiDrag = isPartOfActiveMultiDrag,
                onGatherMultiSelected = onGatherMultiSelected,
                onPickedUpChanged = onPickedUpChanged,
                onMoveByStep = { step -> onReorderByStep?.invoke(step) }
            )
            .testTag("$cardTagPrefix${movie.id}"),
        cornerRadius = if (isCompactList) 16.dp else 22.dp,
        onClick = {
            if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (isCompactList) 8.dp else 12.dp),
            verticalAlignment = if (isCompactList) Alignment.CenterVertically else Alignment.Top
        ) {
            MoviePosterImage(
                posterUrl = movie.posterUrl,
                title = movie.title,
                signatureColorHex = movie.signatureColorHex,
                modifier = Modifier
                    .width(if (isCompactList) 54.dp else 90.dp)
                    .height(if (isCompactList) 80.dp else 136.dp)
                    .clip(RoundedCornerShape(if (isCompactList) 10.dp else 16.dp)),
                contentScale = ContentScale.Crop,
                releaseYear = movie.releaseYear,
                movieId = movie.id
            )

            Spacer(modifier = Modifier.width(if (isCompactList) 10.dp else 12.dp))

            Column(
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = movie.title.uppercase(),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = if (isCompactList) 13.5.sp else 15.sp,
                            lineHeight = if (isCompactList) 17.sp else 19.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = FrostWhite,
                        maxLines = 3,
                        softWrap = true,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 4.dp)
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        // Selection Checkbox for multi-delete / multi-drag
                        IconButton(
                            onClick = {
                                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleSelectForDeletion()
                            },
                            modifier = Modifier
                                .size(28.dp)
                                .testTag("lib_select_checkbox_${movie.id}")
                        ) {
                            Icon(
                                imageVector = if (isSelectedForDeletion) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                                contentDescription = "Select ${movie.title}",
                                tint = if (isSelectedForDeletion) ElectricCyan else SteelBlue,
                                modifier = Modifier.size(17.dp)
                            )
                        }

                        // Small Dustbin Icon for direct fast removal
                        IconButton(
                            onClick = {
                                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onRemove()
                            },
                            modifier = Modifier
                                .size(28.dp)
                                .testTag("lib_dustbin_btn_${movie.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Delete ${movie.title}",
                                tint = Color(0xFFFF6B6B),
                                modifier = Modifier.size(17.dp)
                            )
                        }

                        Box {
                            IconButton(
                                onClick = { showMenu = true },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Options", tint = SteelBlue, modifier = Modifier.size(17.dp))
                            }

                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false },
                                modifier = Modifier.clip(RoundedCornerShape(12.dp))
                            ) {
                                if (onReorderByStep != null) {
                                    DropdownMenuItem(
                                        text = { Text("Move Up in List") },
                                        onClick = {
                                            showMenu = false
                                            onReorderByStep(-1)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Move Down in List") },
                                        onClick = {
                                            showMenu = false
                                            onReorderByStep(1)
                                        }
                                    )
                                }
                                if (onToggleLock != null) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (movie.isLocked) "Remove from Locked Folder" else "Move to Locked Folder",
                                                color = if (movie.isLocked) ElectricCyan else FrostWhite
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (movie.isLocked) Icons.Default.LockOpen else Icons.Default.Lock,
                                                contentDescription = null,
                                                tint = if (movie.isLocked) ElectricCyan else SteelBlue,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        },
                                        onClick = {
                                            showMenu = false
                                            onToggleLock()
                                        },
                                        modifier = Modifier.testTag("card_menu_lock_${movie.id}")
                                    )
                                }
                                if (!movie.userStatus.equals("Dropped", true)) {
                                    DropdownMenuItem(
                                        text = { Text("Move to Dropped") },
                                        onClick = {
                                            showMenu = false
                                            onMoveDropped()
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Remove from Library", color = Color(0xFFFF5252)) },
                                    onClick = {
                                        showMenu = false
                                        onRemove()
                                    }
                                )
                            }
                        }
                    }
                }

                if (!isCompactList && movie.inlineQuote.text.isNotBlank()) {
                    Text(
                        text = "“${movie.inlineQuote.text}”",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontStyle = FontStyle.Italic,
                            fontSize = 10.5.sp
                        ),
                        color = IcyBlue.copy(alpha = 0.80f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(3.dp))

                Text(
                    text = "${movie.releaseYear} • ${movie.contentType.uppercase()} • ${movie.runtime}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SteelBlue
                )

                Spacer(modifier = Modifier.height(if (isCompactList) 6.dp else 8.dp))

                val btnOpacity = (1f - com.example.ui.theme.LocalGlassTransparency.current).coerceIn(0f, 1f)
                val btnRim = (0.25f + 0.75f * btnOpacity).coerceIn(0f, 1f)
                val btnMinHeight = if (isCompactList) 36.dp else 44.dp
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 1. Watchlist Squircle Button
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = btnMinHeight)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (isInWatchlist) ElectricCyan.copy(alpha = (0.32f * btnOpacity).coerceIn(0f, 1f))
                                else Color(0xFF15253A).copy(alpha = (0.94f * btnOpacity).coerceIn(0f, 1f))
                            )
                            .border(
                                1.1.dp,
                                if (isInWatchlist) ElectricCyan.copy(alpha = btnRim) else IcyBlue.copy(alpha = 0.34f * btnRim),
                                RoundedCornerShape(14.dp)
                            )
                            .clickable { onMoveWatchlist() }
                            .padding(horizontal = 8.dp, vertical = if (isCompactList) 5.dp else 8.dp)
                            .testTag("lib_watchlist_btn_${movie.id}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (isInWatchlist) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                contentDescription = "Watchlist",
                                tint = if (isInWatchlist) ElectricCyan else FrostWhite,
                                modifier = Modifier.requiredSize(17.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (isInWatchlist) "Saved" else "Save",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = 14.sp
                                ),
                                color = FrostWhite,
                                maxLines = 2,
                                softWrap = true,
                                textAlign = TextAlign.Center,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 2. Watched Squircle Button
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = btnMinHeight)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (isWatched) Color(0xFF00F5D4).copy(alpha = (0.32f * btnOpacity).coerceIn(0f, 1f))
                                else Color(0xFF15253A).copy(alpha = (0.94f * btnOpacity).coerceIn(0f, 1f))
                            )
                            .border(
                                1.1.dp,
                                if (isWatched) Color(0xFF00F5D4).copy(alpha = btnRim) else IcyBlue.copy(alpha = 0.34f * btnRim),
                                RoundedCornerShape(14.dp)
                            )
                            .clickable { onMoveWatched() }
                            .padding(horizontal = 8.dp, vertical = if (isCompactList) 5.dp else 8.dp)
                            .testTag("lib_watched_btn_${movie.id}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (isWatched) Icons.Default.CheckCircle else Icons.Outlined.CheckCircle,
                                contentDescription = "Watched",
                                tint = if (isWatched) Color(0xFF00F5D4) else FrostWhite,
                                modifier = Modifier.requiredSize(17.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (isWatched) "Watched" else "Watch",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = 14.sp
                                ),
                                color = FrostWhite,
                                maxLines = 2,
                                softWrap = true,
                                textAlign = TextAlign.Center,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 3. Rewatch Squircle Button with the number inside it
                    RewatchSymbolCounterButton(
                        rewatchCount = if (isWatched) movie.rewatchCount.coerceAtLeast(1) else 0,
                        size = btnMinHeight,
                        accentColor = ElectricCyan,
                        testTagName = "lib_rewatch_btn_${movie.id}",
                        isWatched = isWatched,
                        onClick = {
                            if (!isWatched) {
                                onMoveWatched()
                            } else {
                                onRewatch()
                            }
                        }
                    )
                }

                // Direct Rewatch Count Minus (-) & Plus (+) Bar for Rewatched Movies (prevents/undos accidental rewatch taps)
                AnimatedVisibility(
                    visible = isWatched && movie.rewatchCount >= 2 && onAdjustRewatchCount != null,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF101E30).copy(alpha = (0.88f * btnOpacity).coerceIn(0f, 1f)))
                            .border(
                                1.dp,
                                ElectricCyan.copy(alpha = 0.42f * btnRim),
                                RoundedCornerShape(12.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("lib_rewatch_stepper_row_${movie.id}"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Replay,
                                contentDescription = "Rewatches",
                                tint = ElectricCyan,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Rewatched ${movie.rewatchCount}x",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = FrostWhite
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Minus (-) Button to reduce rewatch count (undo accidental touch)
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(Color(0xFF1A2E47).copy(alpha = (0.95f * btnOpacity).coerceIn(0f, 1f)))
                                    .border(1.dp, IcyBlue.copy(alpha = 0.55f * btnRim), RoundedCornerShape(9.dp))
                                    .clickable {
                                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onAdjustRewatchCount?.invoke(-1)
                                    }
                                    .testTag("lib_rewatch_minus_btn_${movie.id}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Remove,
                                    contentDescription = "Reduce Rewatch Count",
                                    tint = FrostWhite,
                                    modifier = Modifier.size(16.dp)
                                )
                            }

                            Text(
                                text = "${movie.rewatchCount}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                                color = ElectricCyan,
                                modifier = Modifier.testTag("lib_rewatch_count_value_${movie.id}")
                            )

                            // Plus (+) Button to increase rewatch count directly
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(ElectricCyan.copy(alpha = (0.28f * btnOpacity).coerceIn(0f, 1f)))
                                    .border(1.dp, ElectricCyan.copy(alpha = 0.80f * btnRim), RoundedCornerShape(9.dp))
                                    .clickable {
                                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onAdjustRewatchCount?.invoke(1)
                                    }
                                    .testTag("lib_rewatch_plus_btn_${movie.id}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "Increase Rewatch Count",
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                // Only when Watched is clicked (`isWatched == true`) does the 1-to-10 Rating Slider show up
                AnimatedVisibility(
                    visible = isWatched && !isCompactList,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = "Rating",
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Your Rating: ${sliderVal.roundToInt().coerceIn(1, 10)} / 10",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IcyBlue
                                )
                            }
                        }

                        Slider(
                            value = sliderVal,
                            onValueChange = { newVal ->
                                sliderVal = newVal
                            },
                            onValueChangeFinished = {
                                onSliderRatingChange(sliderVal.roundToInt().coerceIn(1, 10))
                            },
                            valueRange = 1f..10f,
                            steps = 8,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(26.dp)
                                .testTag("movie_list_review_slider_${movie.id}"),
                            colors = SliderDefaults.colors(
                                thumbColor = ElectricCyan,
                                activeTrackColor = ElectricCyan,
                                inactiveTrackColor = SteelBlue.copy(alpha = 0.28f)
                            )
                        )
                    }
                }
            }
        }
    }
}
