package com.example.ui.search

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.CineverseRepository
import com.example.data.ExtractedMediaMention
import com.example.data.MovieItem
import com.example.data.SocialDiscoveryRecord
import com.example.data.SocialExtractorResult
import com.example.ui.components.GlassCard
import com.example.ui.components.GlassIconButton
import com.example.ui.components.GlassPillButton
import com.example.ui.components.MoviePosterImage
import com.example.ui.components.RewatchSymbolCounterButton
import com.example.ui.components.holdToReorderItem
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    userLibrary: List<MovieItem> = emptyList(),
    onMovieClick: (MovieItem) -> Unit,
    onAddToWatchlist: (MovieItem) -> Unit = {},
    onMarkWatched: (MovieItem) -> Unit = {}
) {
    val context = LocalContext.current
    val repository = remember { CineverseRepository.getInstance(context) }
    val prefs = remember(context) { context.getSharedPreferences("cineverse_vault", Context.MODE_PRIVATE) }
    val coroutineScope = rememberCoroutineScope()
    val socialDiscoveries by repository.socialDiscoveries.collectAsStateWithLifecycle()
    val searchHistory by repository.searchHistory.collectAsStateWithLifecycle()

    // Persistent 6-mode View Switcher for Search Results & Social Mentions
    var currentViewMode by remember {
        mutableStateOf(
            LibraryViewMode.fromName(
                prefs.getString("search_view_mode", LibraryViewMode.DETAIL.name),
                LibraryViewMode.DETAIL
            )
        )
    }
    var showViewModeBar by remember { mutableStateOf(false) }
    var selectedSearchIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var activeDraggingAnchorId by remember { mutableStateOf<String?>(null) }

    var query by remember { mutableStateOf("") }
    var selectedContentType by remember { mutableStateOf("All") }
    var selectedGenre by remember { mutableStateOf("All") }
    var searchResults by remember { mutableStateOf<List<MovieItem>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }

    // Phase 5 Social Media URL & Caption Extractor State
    var showManualTextBox by remember { mutableStateOf(false) }
    var manualCaptionInput by remember { mutableStateOf("") }
    var isExtractingSocial by remember { mutableStateOf(false) }
    var socialExtractionResult by remember { mutableStateOf<SocialExtractorResult?>(null) }
    var extractedMentions by remember { mutableStateOf<List<ExtractedMediaMention>>(emptyList()) }
    var selectedMentionIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var skippedMentionIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var mentionActionLog by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var socialStatusBanner by remember { mutableStateOf<String?>(null) }
    var showSocialDiscoveriesVault by remember { mutableStateOf(false) }

    // Detect if input is a social media or web URL (even if pasted with surrounding share text)
    val isSocialUrl = remember(query) {
        val lower = query.trim().lowercase()
        lower.contains("http://") || lower.contains("https://") ||
            listOf(
                "instagram.com",
                "instagr.am",
                "youtube.com",
                "youtu.be",
                "reddit.com",
                "redd.it",
                "x.com",
                "twitter.com",
                "tiktok.com",
                "vt.tiktok.com",
                "vm.tiktok.com",
                "facebook.com",
                "fb.watch",
                "bit.ly",
                "t.co"
            ).any { domain -> lower.contains(domain) }
    }

    // Helper to run social link / caption extraction and auto-handle repeated titles
    suspend fun performSocialExtraction(rawUrlInput: String, rawManualText: String) {
        isExtractingSocial = true
        socialStatusBanner = null
        try {
            val extractedUrlToken = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
                .find(rawUrlInput)?.value ?: rawUrlInput.trim()
            val result = repository.extractFromSocialUrlOrText(
                urlInput = extractedUrlToken,
                manualTextInput = rawManualText
            )
            socialExtractionResult = result
            extractedMentions = result.mentions
            skippedMentionIds = emptySet()
            selectedMentionIds = result.mentions
                .filter { !it.isUncertain || it.isConfirmedByUser }
                .map { it.id }
                .toSet()

            // Auto-mark repeated movies as Watched if not already in user library
            val updatedActionLog = mentionActionLog.toMutableMap()
            result.mentions.forEach { m ->
                if (m.mentionCount > 1) {
                    val alreadySaved = userLibrary.any {
                        it.id == m.movie.id || it.title.equals(m.movie.title, ignoreCase = true)
                    }
                    if (!alreadySaved) {
                        repository.markWatched(
                            m.movie,
                            rating = 8,
                            review = "Repeated mention in ${result.platform} link"
                        )
                    }
                    updatedActionLog[m.movie.id] = "Watched"
                }
            }
            mentionActionLog = updatedActionLog

            if (!result.isAccessible && result.mentions.isEmpty()) {
                showManualTextBox = true
            }
            if (result.mentions.isNotEmpty()) {
                repository.saveSocialDiscovery(result, updatedActionLog)
            }
        } catch (e: Exception) {
            socialStatusBanner = "Extraction note: ${e.localizedMessage ?: "Please try again"}"
        } finally {
            isExtractingSocial = false
        }
    }

    // Real-time continuous letter-by-letter search (from 1st letter) OR automatic AI social link extraction when a link is pasted
    LaunchedEffect(query, selectedContentType, selectedGenre, isSocialUrl) {
        val trimmed = query.trim()
        if (isSocialUrl && trimmed.isNotEmpty()) {
            isSearching = false
            searchResults = emptyList()
            isExtractingSocial = true
            delay(200)
            performSocialExtraction(trimmed, manualCaptionInput)
            return@LaunchedEffect
        }
        if (trimmed.isEmpty() && selectedContentType == "All" && selectedGenre == "All") {
            searchResults = emptyList()
            isSearching = false
            searchError = null
            return@LaunchedEffect
        }

        // Clear any old social extraction list when typing a movie search query
        if (!isSocialUrl && trimmed.isNotEmpty()) {
            extractedMentions = emptyList()
            socialExtractionResult = null
        }

        // 1. Instant 0ms prefix & word-prefix match from the very first letter ('i', 'in', 'int', 'f', 't', etc.)
        val instantMatches = repository.searchInstantPrefix(trimmed, selectedContentType, selectedGenre)
        searchResults = instantMatches
        searchError = null

        // 2. Continuous live internet search merged smoothly as the user types letter-by-letter
        isSearching = true
        delay(120)

        try {
            val live = repository.searchRealTime(trimmed, selectedContentType, selectedGenre)
            val combined = (live + instantMatches).distinctBy { it.title.lowercase() }
            searchResults = combined
        } catch (e: Exception) {
            if (instantMatches.isEmpty()) {
                searchError = e.localizedMessage ?: "Network search error"
            }
        } finally {
            isSearching = false
        }

        // Automatically record non-trivial search queries into persistent Search History after user pauses typing
        if (trimmed.length >= 3 && !isSocialUrl) {
            delay(1200)
            repository.addSearchHistory(trimmed)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        // Main Prominent Liquid Glass Search & Social URL Bar
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 28.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (isSocialUrl) Icons.Default.Link else Icons.Default.Search,
                    contentDescription = "Search or Paste URL",
                    tint = ElectricCyan,
                    modifier = Modifier.size(24.dp)
                )

                Spacer(modifier = Modifier.width(12.dp))

                TextField(
                    value = query,
                    onValueChange = {
                        query = it
                        socialStatusBanner = null
                    },
                    placeholder = {
                        Text(
                            text = "Search titles or paste YouTube / Reddit / Instagram / Article URL...",
                            color = SteelBlue,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("main_search_input"),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedTextColor = FrostWhite,
                        unfocusedTextColor = FrostWhite
                    ),
                    singleLine = true
                )

                if (query.isNotEmpty()) {
                    IconButton(onClick = {
                        query = ""
                        socialExtractionResult = null
                        extractedMentions = emptyList()
                        socialStatusBanner = null
                    }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear",
                            tint = SteelBlue
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Quick Utility Row: Paste Caption / Social Discoveries Collection + 6-Mode View Switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassPillButton(
                text = if (showManualTextBox) "Hide Text" else "Paste Text",
                icon = Icons.Default.ContentPaste,
                isActive = showManualTextBox,
                onClick = { showManualTextBox = !showManualTextBox }
            )

            GlassPillButton(
                text = "Vault (${socialDiscoveries.size})",
                icon = Icons.Default.CollectionsBookmark,
                isActive = showSocialDiscoveriesVault,
                onClick = { showSocialDiscoveriesVault = !showSocialDiscoveriesVault }
            )

            GlassPillButton(
                text = currentViewMode.label,
                icon = currentViewMode.icon,
                isActive = showViewModeBar || currentViewMode != LibraryViewMode.DETAIL,
                onClick = { showViewModeBar = !showViewModeBar },
                modifier = Modifier.testTag("toggle_search_view_mode_btn")
            )
        }

        AnimatedVisibility(visible = showViewModeBar) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .horizontalScroll(rememberScrollState())
                    .testTag("search_view_mode_bar"),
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
                            prefs.edit().putString("search_view_mode", mode.name).apply()
                        },
                        modifier = Modifier.testTag("search_view_mode_${mode.name.lowercase()}")
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // ==================== SOCIAL MEDIA URL & CAPTION EXTRACTOR ====================
        AnimatedVisibility(visible = isSocialUrl || showManualTextBox || socialExtractionResult != null || isExtractingSocial) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                cornerRadius = 22.dp
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    val (detectedPlatform, detectedType) = remember(query) {
                        repository.phase5Engine.detectPlatformAndType(query)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = "AI Social Extractor",
                                tint = ElectricCyan,
                                modifier = Modifier.requiredSize(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isSocialUrl) "$detectedPlatform • $detectedType Detected" else "Social Reel & Caption Analyser",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = FrostWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (isExtractingSocial) "AI is thinking & extracting movies from this link..."
                                    else if (isSocialUrl) "Auto-extracts all movies mentioned in this link • Gemini AI"
                                    else "Paste any reel link, caption, review, or transcript",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SteelBlue,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        GlassPillButton(
                            text = if (isExtractingSocial) "Thinking..." else "Extract",
                            icon = Icons.Default.AutoAwesome,
                            isActive = true,
                            modifier = Modifier.testTag("analyse_with_ai_button"),
                            onClick = {
                                coroutineScope.launch {
                                    performSocialExtraction(query, manualCaptionInput)
                                }
                            }
                        )
                    }

                    if (isExtractingSocial) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(ElectricCyan.copy(alpha = 0.12f))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = ElectricCyan,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Loading reel & using AI to extract the list of movies...",
                                style = MaterialTheme.typography.labelMedium,
                                color = FrostWhite
                            )
                        }
                    }

                    // Show Manual Text Input when requested OR when URL is inaccessible (e.g. Instagram/TikTok login wall)
                    if (showManualTextBox || (socialExtractionResult != null && !socialExtractionResult!!.isAccessible)) {
                        Spacer(modifier = Modifier.height(12.dp))
                        if (socialExtractionResult != null && !socialExtractionResult!!.isAccessible) {
                            Text(
                                text = "🔒 ${socialExtractionResult!!.statusMessage}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF00E5FF)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        OutlinedTextField(
                            value = manualCaptionInput,
                            onValueChange = { manualCaptionInput = it },
                            label = {
                                Text(
                                    text = "Manual Input: Paste Caption, Transcript, Post Text, or Article Content",
                                    color = IcyBlue,
                                    fontSize = 11.sp
                                )
                            },
                            placeholder = {
                                Text(
                                    text = "e.g., Must watch Primer and Coherence! Barbie was reviewed 9/10 while American Psycho was compared to Nightcrawler...",
                                    fontSize = 12.sp,
                                    color = SteelBlue
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 84.dp)
                                .testTag("manual_social_text_input"),
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ElectricCyan,
                                unfocusedBorderColor = SteelBlue.copy(alpha = 0.45f),
                                focusedTextColor = FrostWhite,
                                unfocusedTextColor = FrostWhite
                            )
                        )
                    }

                    // Source Mode Indicator Banner (Clearly distinguishes Manual Input vs Public URL Retrieval)
                    if (socialExtractionResult != null) {
                        val res = socialExtractionResult!!
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (res.isManualInput) Color(0xFF7209B7).copy(alpha = 0.25f)
                                    else if (res.isAccessible) ElectricCyan.copy(alpha = 0.16f)
                                    else Color(0xFF4361EE).copy(alpha = 0.25f)
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (res.isManualInput) "SOURCE: MANUAL TEXT INPUT (${res.platform})"
                                else if (res.isAccessible) "SOURCE: PUBLIC URL METADATA (${res.platform} • ${res.urlType})"
                                else "SOURCE RESTRICTED (${res.platform}) — PASTE TEXT ABOVE",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = FrostWhite
                            )
                            Text(
                                text = "${extractedMentions.size} Titles",
                                style = MaterialTheme.typography.labelSmall,
                                color = ElectricCyan
                            )
                        }
                    }

                    if (socialStatusBanner != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = socialStatusBanner!!,
                            style = MaterialTheme.typography.labelMedium,
                            color = ElectricCyan
                        )
                    }

                    // Batch Controls: Select All + Add Selected
                    val activeVisibleMentions = extractedMentions.filter { it.id !in skippedMentionIds }
                    if (activeVisibleMentions.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassPillButton(
                                text = "Select All (${activeVisibleMentions.size})",
                                icon = Icons.Default.SelectAll,
                                onClick = {
                                    selectedMentionIds = activeVisibleMentions.map { it.id }.toSet()
                                }
                            )
                            GlassPillButton(
                                text = "Add Selected (${selectedMentionIds.size})",
                                icon = Icons.AutoMirrored.Filled.PlaylistAddCheck,
                                isActive = selectedMentionIds.isNotEmpty(),
                                onClick = {
                                    val selectedItems = activeVisibleMentions.filter { it.id in selectedMentionIds }
                                    val (added, skipped) = repository.addExtractedMentionsToLibrary(selectedItems, "Watchlist")
                                    val updatedActions = mentionActionLog.toMutableMap()
                                    selectedItems.forEach { m ->
                                        if (!m.isUncertain || m.isConfirmedByUser) {
                                            updatedActions[m.movie.id] = "Watchlist"
                                        }
                                    }
                                    mentionActionLog = updatedActions
                                    socialExtractionResult?.let { repository.saveSocialDiscovery(it, updatedActions) }
                                    socialStatusBanner = "Added $added title(s) to Watchlist" +
                                        if (skipped > 0) " ($skipped duplicate or unconfirmed match skipped)." else "."
                                }
                            )
                        }
                    }
                }
            }
        }

        // ==================== SOCIAL DISCOVERIES COLLECTION VAULT ====================
        AnimatedVisibility(visible = showSocialDiscoveriesVault) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                cornerRadius = 22.dp
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Social Discoveries Vault", style = MaterialTheme.typography.titleMedium, color = FrostWhite)
                            Text("Revisit extracted links, excerpts & saved titles", style = MaterialTheme.typography.bodySmall, color = SteelBlue)
                        }
                        IconButton(onClick = { showSocialDiscoveriesVault = false }) {
                            Icon(Icons.Default.ExpandLess, contentDescription = "Close", tint = ElectricCyan)
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    if (socialDiscoveries.isEmpty()) {
                        Text(
                            text = "No social discoveries saved yet. Paste a Reel, YouTube, Reddit, or article link above and tap 'Watch & Extract'.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SteelBlue
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            socialDiscoveries.take(5).forEach { record ->
                                SocialDiscoveryRecordItem(
                                    record = record,
                                    onReopen = {
                                        extractedMentions = record.matchedTitles
                                        socialExtractionResult = SocialExtractorResult(
                                            url = record.originalUrl,
                                            platform = record.platform,
                                            urlType = "Saved Discovery",
                                            isAccessible = true,
                                            isManualInput = record.originalUrl == "Manual Paste",
                                            statusMessage = "Loaded from Social Discoveries (${record.dateSaved})",
                                            extractedRawText = record.extractedExcerpt,
                                            mentions = record.matchedTitles
                                        )
                                        showSocialDiscoveriesVault = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Filter Pills Row (Content Type & Genres)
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

            listOf("Sci-Fi", "Action", "Thriller", "Drama", "Mystery").forEach { genre ->
                GlassPillButton(
                    text = genre,
                    isActive = selectedGenre == genre,
                    onClick = { selectedGenre = if (selectedGenre == genre) "All" else genre }
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // ==================== MAIN CONTENT AREA ====================
        val activeMentions = extractedMentions.filter { it.id !in skippedMentionIds }
        if (activeMentions.isNotEmpty()) {
            fun gatherSelectedMentions(anchorId: String) {
                val movingIds = if (selectedMentionIds.isNotEmpty()) selectedMentionIds + anchorId else setOf(anchorId)
                if (movingIds.size <= 1) return
                selectedMentionIds = movingIds
                val anchor = extractedMentions.find { it.id == anchorId } ?: return
                val bundle = listOf(anchor) + extractedMentions.filter { it.id in movingIds && it.id != anchorId }
                val updated = mutableListOf<ExtractedMediaMention>()
                var inserted = false
                for (m in extractedMentions) {
                    if (m.id == anchorId) {
                        updated.addAll(bundle)
                        inserted = true
                    } else if (m.id !in movingIds) {
                        updated.add(m)
                    }
                }
                if (!inserted) updated.addAll(bundle)
                extractedMentions = updated
            }

            fun moveMentionsByStep(anchorId: String, stepDelta: Int) {
                if (stepDelta == 0) return
                val movingIds = if (selectedMentionIds.isNotEmpty() && (anchorId in selectedMentionIds || selectedMentionIds.size > 1)) {
                    selectedMentionIds + anchorId
                } else {
                    setOf(anchorId)
                }
                if (movingIds.size > 1) gatherSelectedMentions(anchorId)
                val current = extractedMentions
                val bundle = current.filter { it.id in movingIds }
                val remaining = current.filterNot { it.id in movingIds }.toMutableList()
                if (bundle.isEmpty() || remaining.isEmpty()) return
                val firstIdx = current.indexOfFirst { it.id in movingIds }.coerceAtLeast(0)
                val beforeCount = current.take(firstIdx).count { it.id !in movingIds }
                val targetIdx = (beforeCount + stepDelta).coerceIn(0, remaining.size)
                remaining.addAll(targetIdx, bundle)
                extractedMentions = remaining
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 110.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(activeMentions, key = { it.id }) { mention ->
                    val existingItem = userLibrary.find {
                        it.id == mention.movie.id || it.title.equals(mention.movie.title, ignoreCase = true)
                    }
                    val libraryStatus = existingItem?.userStatus ?: "Not in Library"
                    val isSelected = mention.id in selectedMentionIds
                    val effectiveCount = if (selectedMentionIds.isNotEmpty()) (selectedMentionIds + mention.id).size else 1

                    ExtractedMentionCard(
                        mention = mention,
                        libraryStatus = libraryStatus,
                        isSelected = isSelected,
                        selectedCount = effectiveCount,
                        isPartOfActiveMultiDrag = activeDraggingAnchorId != null && activeDraggingAnchorId != mention.id && isSelected,
                        onPickedUpChanged = { pickedUp ->
                            activeDraggingAnchorId = if (pickedUp) mention.id else null
                        },
                        onGatherMultiSelected = { gatherSelectedMentions(mention.id) },
                        onReorderByStep = { stepDelta -> moveMentionsByStep(mention.id, stepDelta) },
                        onToggleSelect = {
                            selectedMentionIds = if (isSelected) selectedMentionIds - mention.id else selectedMentionIds + mention.id
                        },
                        onConfirmUncertain = {
                            extractedMentions = extractedMentions.map {
                                if (it.id == mention.id) it.copy(isConfirmedByUser = true) else it
                            }
                            selectedMentionIds = selectedMentionIds + mention.id
                        },
                        onAddToWatchlist = {
                            if (mention.isUncertain && !mention.isConfirmedByUser) {
                                socialStatusBanner = "Please tap 'Confirm Match' on uncertain title ${mention.movie.title} first."
                            } else {
                                val (added, _) = repository.addExtractedMentionsToLibrary(listOf(mention.copy(isConfirmedByUser = true)), "Watchlist")
                                onAddToWatchlist(mention.movie)
                                val updated = mentionActionLog + (mention.movie.id to "Watchlist")
                                mentionActionLog = updated
                                socialExtractionResult?.let { repository.saveSocialDiscovery(it, updated) }
                                socialStatusBanner = if (added > 0) "Added ${mention.movie.title} to Watchlist." else "${mention.movie.title} is already in your library (duplicate prevented)."
                            }
                        },
                        onMarkWatched = {
                            repository.markWatched(mention.movie, rating = 8, review = "Discovered via ${socialExtractionResult?.platform ?: "Social Link"}")
                            val updated = mentionActionLog + (mention.movie.id to "Watched")
                            mentionActionLog = updated
                            socialExtractionResult?.let { repository.saveSocialDiscovery(it, updated) }
                            socialStatusBanner = "Marked ${mention.movie.title} as Watched."
                        },
                        onSkip = {
                            skippedMentionIds = skippedMentionIds + mention.id
                            selectedMentionIds = selectedMentionIds - mention.id
                            val updated = mentionActionLog + (mention.movie.id to "Skipped")
                            mentionActionLog = updated
                            socialExtractionResult?.let { repository.saveSocialDiscovery(it, updated) }
                        },
                        onViewDetails = {
                            onMovieClick(mention.movie)
                        }
                    )
                }
            }
        } else if (query.isNotEmpty() && !isSocialUrl || selectedContentType != "All" || selectedGenre != "All") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isSearching) "Searching real-time internet..." else "Live Results (${searchResults.size}) • ${currentViewMode.label}",
                    style = MaterialTheme.typography.titleMedium,
                    color = SteelBlue
                )

                if (isSearching) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = ElectricCyan,
                        strokeWidth = 2.dp
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))

            if (!isSearching && searchResults.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.SearchOff,
                            contentDescription = "No Results",
                            tint = SteelBlue,
                            modifier = Modifier.size(54.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "No live matches found for \"$query\"",
                            style = MaterialTheme.typography.titleMedium,
                            color = FrostWhite
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Try searching full title name, director, or paste a social link to extract recommendations",
                            style = MaterialTheme.typography.bodySmall,
                            color = SteelBlue,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            } else {
                fun gatherSearchSelected(anchorId: String) {
                    val movingIds = if (selectedSearchIds.isNotEmpty()) selectedSearchIds + anchorId else setOf(anchorId)
                    if (movingIds.size <= 1) return
                    selectedSearchIds = movingIds
                    val anchor = searchResults.find { it.id == anchorId } ?: return
                    val bundle = listOf(anchor) + searchResults.filter { it.id in movingIds && it.id != anchorId }
                    val updated = mutableListOf<MovieItem>()
                    var inserted = false
                    for (m in searchResults) {
                        if (m.id == anchorId) {
                            updated.addAll(bundle)
                            inserted = true
                        } else if (m.id !in movingIds) {
                            updated.add(m)
                        }
                    }
                    if (!inserted) updated.addAll(bundle)
                    searchResults = updated
                }

                fun moveSearchResultsByStep(anchorId: String, stepDelta: Int) {
                    if (stepDelta == 0) return
                    val movingIds = if (selectedSearchIds.isNotEmpty() && (anchorId in selectedSearchIds || selectedSearchIds.size > 1)) {
                        selectedSearchIds + anchorId
                    } else {
                        setOf(anchorId)
                    }
                    if (movingIds.size > 1) gatherSearchSelected(anchorId)
                    val current = searchResults
                    val bundle = current.filter { it.id in movingIds }
                    val remaining = current.filterNot { it.id in movingIds }.toMutableList()
                    if (bundle.isEmpty() || remaining.isEmpty()) return
                    val firstIdx = current.indexOfFirst { it.id in movingIds }.coerceAtLeast(0)
                    val beforeCount = current.take(firstIdx).count { it.id !in movingIds }
                    val targetIdx = (beforeCount + stepDelta).coerceIn(0, remaining.size)
                    remaining.addAll(targetIdx, bundle)
                    searchResults = remaining
                }

                when (currentViewMode) {
                    LibraryViewMode.DETAIL -> {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(bottom = 110.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(searchResults, key = { it.id }) { movie ->
                                val existingItem = userLibrary.find { it.id == movie.id || it.title.equals(movie.title, ignoreCase = true) }
                                val isSaved = existingItem != null
                                val displayMovie = existingItem ?: movie
                                val isChecked = displayMovie.id in selectedSearchIds
                                val effectiveCount = if (selectedSearchIds.isNotEmpty()) (selectedSearchIds + displayMovie.id).size else 1

                                SearchResultCard(
                                    movie = displayMovie,
                                    isSaved = isSaved,
                                    selectedCount = effectiveCount,
                                    isPartOfActiveMultiDrag = activeDraggingAnchorId != null && activeDraggingAnchorId != displayMovie.id && isChecked,
                                    onPickedUpChanged = { pickedUp ->
                                        activeDraggingAnchorId = if (pickedUp) displayMovie.id else null
                                    },
                                    onGatherMultiSelected = { gatherSearchSelected(displayMovie.id) },
                                    onReorderByStep = { stepDelta -> moveSearchResultsByStep(displayMovie.id, stepDelta) },
                                    onClick = {
                                        if (query.isNotBlank() && !isSocialUrl) {
                                            repository.addSearchHistory(query.trim())
                                        } else {
                                            repository.addSearchHistory(movie.title)
                                        }
                                        onMovieClick(displayMovie)
                                    },
                                    onAdd = {
                                        if (query.isNotBlank() && !isSocialUrl) {
                                            repository.addSearchHistory(query.trim())
                                        }
                                        repository.addToWatchlist(displayMovie)
                                        onAddToWatchlist(displayMovie)
                                    },
                                    onMarkWatched = {
                                        if (query.isNotBlank() && !isSocialUrl) {
                                            repository.addSearchHistory(query.trim())
                                        }
                                        val r = if (displayMovie.userRating > 0) displayMovie.userRating else 8
                                        repository.markWatched(displayMovie, rating = r, review = displayMovie.userReview)
                                    },
                                    onIncrementRewatch = {
                                        val r = if (displayMovie.userRating > 0) displayMovie.userRating else 8
                                        if (displayMovie.userStatus == "Watched") {
                                            repository.logRewatch(displayMovie, sessionRating = r, sessionNotes = "Logged rewatch from Search")
                                        } else {
                                            repository.markWatched(displayMovie, rating = r, review = displayMovie.userReview)
                                        }
                                    },
                                    onRateChange = { newRating ->
                                        if (existingItem != null) {
                                            repository.updateRating(existingItem.id, newRating)
                                        } else {
                                            repository.markWatched(movie, rating = newRating, review = "")
                                        }
                                    }
                                )
                            }
                        }
                    }

                    LibraryViewMode.LIST -> {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 110.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(searchResults, key = { it.id }) { movie ->
                                val existingItem = userLibrary.find { it.id == movie.id || it.title.equals(movie.title, ignoreCase = true) }
                                val displayMovie = existingItem ?: movie
                                val isChecked = displayMovie.id in selectedSearchIds
                                val effectiveCount = if (selectedSearchIds.isNotEmpty()) (selectedSearchIds + displayMovie.id).size else 1
                                LibraryItemCard(
                                    movie = displayMovie,
                                    isCompactList = true,
                                    isSelectedForDeletion = isChecked,
                                    onToggleSelectForDeletion = {
                                        selectedSearchIds = if (isChecked) selectedSearchIds - displayMovie.id else selectedSearchIds + displayMovie.id
                                    },
                                    onClick = { onMovieClick(displayMovie) },
                                    onMoveWatched = {
                                        val r = if (displayMovie.userRating > 0) displayMovie.userRating else 8
                                        repository.markWatched(displayMovie, rating = r, review = displayMovie.userReview)
                                    },
                                    onMoveWatchlist = {
                                        repository.addToWatchlist(displayMovie)
                                        onAddToWatchlist(displayMovie)
                                    },
                                    onMoveDropped = { repository.updateStatus(displayMovie.id, "Dropped") },
                                    onRewatch = {
                                        val r = if (displayMovie.userRating > 0) displayMovie.userRating else 8
                                        repository.logRewatch(displayMovie, sessionRating = r, sessionNotes = "Logged rewatch from Search")
                                    },
                                    onSliderRatingChange = { repository.updateRating(displayMovie.id, it) },
                                    onRemove = { searchResults = searchResults.filterNot { it.id == movie.id } },
                                    selectedCount = effectiveCount,
                                    isPartOfActiveMultiDrag = activeDraggingAnchorId != null && activeDraggingAnchorId != displayMovie.id && isChecked,
                                    onPickedUpChanged = { pickedUp ->
                                        activeDraggingAnchorId = if (pickedUp) displayMovie.id else null
                                    },
                                    onGatherMultiSelected = { gatherSearchSelected(displayMovie.id) },
                                    onReorderByStep = { stepDelta -> moveSearchResultsByStep(displayMovie.id, stepDelta) },
                                    cardTagPrefix = "search_item_card_"
                                )
                            }
                        }
                    }

                    LibraryViewMode.COMPACT -> {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                            contentPadding = PaddingValues(bottom = 110.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("search_compact_list")
                        ) {
                            items(searchResults, key = { it.id }) { movie ->
                                val existingItem = userLibrary.find { it.id == movie.id || it.title.equals(movie.title, ignoreCase = true) }
                                val displayMovie = existingItem ?: movie
                                val isChecked = displayMovie.id in selectedSearchIds
                                val effectiveCount = if (selectedSearchIds.isNotEmpty()) (selectedSearchIds + displayMovie.id).size else 1
                                LibraryCompactRowCard(
                                    movie = displayMovie,
                                    isSelectedForDeletion = isChecked,
                                    onToggleSelectForDeletion = {
                                        selectedSearchIds = if (isChecked) selectedSearchIds - displayMovie.id else selectedSearchIds + displayMovie.id
                                    },
                                    onClick = { onMovieClick(displayMovie) },
                                    onMoveWatched = {
                                        val r = if (displayMovie.userRating > 0) displayMovie.userRating else 8
                                        repository.markWatched(displayMovie, rating = r, review = displayMovie.userReview)
                                    },
                                    onMoveWatchlist = {
                                        repository.addToWatchlist(displayMovie)
                                        onAddToWatchlist(displayMovie)
                                    },
                                    onRewatch = {
                                        val r = if (displayMovie.userRating > 0) displayMovie.userRating else 8
                                        repository.logRewatch(displayMovie, sessionRating = r, sessionNotes = "Logged rewatch from Search")
                                    },
                                    onRemove = { searchResults = searchResults.filterNot { it.id == movie.id } },
                                    selectedCount = effectiveCount,
                                    isPartOfActiveMultiDrag = activeDraggingAnchorId != null && activeDraggingAnchorId != displayMovie.id && isChecked,
                                    onPickedUpChanged = { pickedUp ->
                                        activeDraggingAnchorId = if (pickedUp) displayMovie.id else null
                                    },
                                    onGatherMultiSelected = { gatherSearchSelected(displayMovie.id) },
                                    onReorderByStep = { stepDelta -> moveSearchResultsByStep(displayMovie.id, stepDelta) },
                                    cardTagPrefix = "search_item_card_"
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
                                .testTag("search_icon_grid_$columns"),
                            contentPadding = PaddingValues(bottom = 110.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(searchResults, key = { it.id }) { movie ->
                                val existingItem = userLibrary.find { it.id == movie.id || it.title.equals(movie.title, ignoreCase = true) }
                                val displayMovie = existingItem ?: movie
                                val isChecked = displayMovie.id in selectedSearchIds
                                val effectiveCount = if (selectedSearchIds.isNotEmpty()) (selectedSearchIds + displayMovie.id).size else 1
                                LibraryIconGridCard(
                                    movie = displayMovie,
                                    columns = columns,
                                    isSelectedForDeletion = isChecked,
                                    onToggleSelectForDeletion = {
                                        selectedSearchIds = if (isChecked) selectedSearchIds - displayMovie.id else selectedSearchIds + displayMovie.id
                                    },
                                    onClick = { onMovieClick(displayMovie) },
                                    onMoveWatched = {
                                        val r = if (displayMovie.userRating > 0) displayMovie.userRating else 8
                                        repository.markWatched(displayMovie, rating = r, review = displayMovie.userReview)
                                    },
                                    onMoveWatchlist = {
                                        repository.addToWatchlist(displayMovie)
                                        onAddToWatchlist(displayMovie)
                                    },
                                    onRemove = { searchResults = searchResults.filterNot { it.id == movie.id } },
                                    selectedCount = effectiveCount,
                                    isPartOfActiveMultiDrag = activeDraggingAnchorId != null && activeDraggingAnchorId != displayMovie.id && isChecked,
                                    onPickedUpChanged = { pickedUp ->
                                        activeDraggingAnchorId = if (pickedUp) displayMovie.id else null
                                    },
                                    onGatherMultiSelected = { gatherSearchSelected(displayMovie.id) },
                                    onReorderByStep = { stepDelta -> moveSearchResultsByStep(displayMovie.id, stepDelta) },
                                    cardTagPrefix = "search_item_card_"
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // Zero-State: Persistent Search History Chips & Link Extractor Prompt
            Column(
                modifier = Modifier.fillMaxSize()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = "Search History",
                            tint = ElectricCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Search History",
                            style = MaterialTheme.typography.titleMedium,
                            color = FrostWhite
                        )
                    }
                    if (searchHistory.isNotEmpty()) {
                        TextButton(
                            onClick = { repository.clearSearchHistory() },
                            modifier = Modifier.testTag("clear_search_history_button")
                        ) {
                            Text("Clear All", color = ElectricCyan)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))

                if (searchHistory.isEmpty()) {
                    Text(
                        text = "Your recent movie searches will appear here for one-tap access.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SteelBlue
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                } else {
                    val histOpacity = (1f - com.example.ui.theme.LocalGlassTransparency.current).coerceIn(0f, 1f)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        searchHistory.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MidnightNavy.copy(alpha = (0.85f * histOpacity).coerceIn(0f, 1f)))
                                    .border(1.dp, ElectricCyan.copy(alpha = (0.35f * (0.25f + 0.75f * histOpacity)).coerceIn(0f, 1f)), RoundedCornerShape(14.dp))
                                    .clickable {
                                        query = item
                                        repository.addSearchHistory(item)
                                    }
                                    .padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp)
                                    .testTag("search_history_chip_$item"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.History,
                                    contentDescription = null,
                                    tint = IcyBlue,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = item,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = FrostWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { repository.removeSearchHistoryItem(item) }
                                        .testTag("delete_history_chip_$item"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Delete $item",
                                        tint = SteelBlue,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(20.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExtractedMentionCard(
    mention: ExtractedMediaMention,
    libraryStatus: String,
    isSelected: Boolean,
    selectedCount: Int = 1,
    isPartOfActiveMultiDrag: Boolean = false,
    onPickedUpChanged: ((Boolean) -> Unit)? = null,
    onGatherMultiSelected: (() -> Unit)? = null,
    onReorderByStep: ((Int) -> Unit)? = null,
    onToggleSelect: () -> Unit,
    onConfirmUncertain: () -> Unit,
    onAddToWatchlist: () -> Unit,
    onMarkWatched: () -> Unit,
    onSkip: () -> Unit,
    onViewDetails: () -> Unit
) {
    val movie = mention.movie
    val isInWatchlist = libraryStatus.equals("Watchlist", ignoreCase = true)
    val isWatched = libraryStatus.equals("Watched", ignoreCase = true)

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .holdToReorderItem(
                itemKey = mention.id,
                enabled = onReorderByStep != null,
                isGrid = false,
                selectedCount = selectedCount,
                isPartOfActiveMultiDrag = isPartOfActiveMultiDrag,
                onGatherMultiSelected = onGatherMultiSelected,
                onPickedUpChanged = onPickedUpChanged,
                onMoveByStep = { step -> onReorderByStep?.invoke(step) }
            ),
        cornerRadius = 20.dp,
        onClick = onViewDetails
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MoviePosterImage(
                    posterUrl = movie.posterUrl,
                    title = movie.title,
                    signatureColorHex = movie.signatureColorHex,
                    modifier = Modifier
                        .width(58.dp)
                        .height(86.dp)
                        .clip(RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Crop,
                    releaseYear = movie.releaseYear,
                    movieId = movie.id
                )

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = movie.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = FrostWhite,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(3.dp))

                    Text(
                        text = "${movie.releaseYear} • ${movie.contentType}",
                        style = MaterialTheme.typography.labelSmall,
                        color = SteelBlue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    if (isInWatchlist || isWatched) {
                        val badgeText = if (isWatched) "Already Watched" else "Already in Watchlist"
                        val badgeColor = if (isWatched) Color(0xFF00F5D4) else ElectricCyan
                        val badgeIcon = if (isWatched) Icons.Default.CheckCircle else Icons.Default.BookmarkAdded

                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(badgeColor.copy(alpha = 0.16f))
                                .border(1.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = badgeIcon,
                                contentDescription = badgeText,
                                tint = badgeColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp
                                ),
                                color = badgeColor
                            )
                        }
                    } else {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GlassPillButton(
                                text = "Add to List",
                                icon = Icons.Default.BookmarkAdd,
                                isActive = false,
                                onClick = onAddToWatchlist
                            )
                            GlassPillButton(
                                text = "Watch",
                                icon = Icons.Default.CheckCircle,
                                isActive = false,
                                onClick = onMarkWatched
                            )
                        }
                    }
                }
            }

            if (mention.isUncertain && !mention.isConfirmedByUser && !isInWatchlist && !isWatched) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ElectricCyan.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Uncertain title match — confirm to add",
                        style = MaterialTheme.typography.labelSmall,
                        color = IcyBlue,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onConfirmUncertain) {
                        Text("Confirm Match", color = ElectricCyan, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SocialDiscoveryRecordItem(
    record: SocialDiscoveryRecord,
    onReopen: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MidnightNavy.copy(alpha = 0.7f))
            .border(1.dp, ElectricCyan.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
            .clickable { onReopen() }
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${record.platform} • ${record.dateSaved}",
                style = MaterialTheme.typography.labelMedium,
                color = ElectricCyan
            )
            Text(
                text = record.originalUrl,
                style = MaterialTheme.typography.bodySmall,
                color = FrostWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Matched: ${record.matchedTitles.joinToString(", ") { it.movie.title }}",
                style = MaterialTheme.typography.labelSmall,
                color = IcyBlue,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text("Revisit →", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
    }
}

@Composable
fun SearchResultCard(
    movie: MovieItem,
    isSaved: Boolean = false,
    selectedCount: Int = 1,
    isPartOfActiveMultiDrag: Boolean = false,
    onPickedUpChanged: ((Boolean) -> Unit)? = null,
    onGatherMultiSelected: (() -> Unit)? = null,
    onReorderByStep: ((Int) -> Unit)? = null,
    onClick: () -> Unit,
    onAdd: () -> Unit = {},
    onMarkWatched: () -> Unit = {},
    onIncrementRewatch: () -> Unit = {},
    onRateChange: (Int) -> Unit = {}
) {
    val sigColor = remember(movie.signatureColorHex) {
        try {
            Color(android.graphics.Color.parseColor(movie.signatureColorHex))
        } catch (e: Exception) {
            ElectricCyan
        }
    }
    val isWatched = movie.userStatus == "Watched"
    val isWatchlist = movie.userStatus == "Watchlist" || (isSaved && !isWatched)
    var sliderVal by remember(movie.id, movie.userRating) {
        mutableStateOf(if (movie.userRating > 0) movie.userRating.toFloat() else 8f)
    }

    val cardOpacity = (1f - com.example.ui.theme.LocalGlassTransparency.current).coerceIn(0f, 1f)

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 160.dp)
            .holdToReorderItem(
                itemKey = movie.id,
                enabled = onReorderByStep != null,
                stepThresholdDp = 96.dp,
                selectedCount = selectedCount,
                isPartOfActiveMultiDrag = isPartOfActiveMultiDrag,
                onGatherMultiSelected = { onGatherMultiSelected?.invoke() },
                onPickedUpChanged = { onPickedUpChanged?.invoke(it) },
                onMoveByStep = { delta -> onReorderByStep?.invoke(delta) }
            ),
        cornerRadius = 24.dp,
        onClick = onClick
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            MoviePosterImage(
                posterUrl = movie.posterUrl,
                title = movie.title,
                signatureColorHex = movie.signatureColorHex,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
                alpha = 0.16f * cardOpacity,
                showFallbackTitle = false,
                releaseYear = movie.releaseYear,
                movieId = movie.id
            )

            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                MidnightNavy.copy(alpha = (0.95f * cardOpacity).coerceIn(0f, 1f)),
                                MidnightNavy.copy(alpha = (0.85f * cardOpacity).coerceIn(0f, 1f)),
                                sigColor.copy(alpha = (0.12f * cardOpacity).coerceIn(0f, 1f))
                            )
                        )
                    )
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MoviePosterImage(
                    posterUrl = movie.posterUrl,
                    title = movie.title,
                    signatureColorHex = movie.signatureColorHex,
                    modifier = Modifier
                        .width(92.dp)
                        .height(136.dp)
                        .clip(RoundedCornerShape(18.dp)),
                    contentScale = ContentScale.Crop,
                    releaseYear = movie.releaseYear,
                    movieId = movie.id
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp, end = 4.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = movie.title.uppercase(),
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, lineHeight = 19.sp, letterSpacing = 0.8.sp),
                            color = FrostWhite,
                            maxLines = 3,
                            softWrap = true,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 6.dp)
                        )

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(sigColor.copy(alpha = 0.18f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = movie.contentType,
                                color = sigColor,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                maxLines = 1
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${movie.releaseYear} • ${if (movie.director.isNotBlank()) movie.director else movie.language} • ${movie.genres.take(2).joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = SteelBlue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Three Buttons Directly Below Movie Title: Watchlist, Watched, Rewatch (with count inside)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GlassPillButton(
                            text = if (isWatchlist) "Saved" else "Save",
                            icon = if (isWatchlist) Icons.Default.Bookmark else Icons.Default.BookmarkAdd,
                            isActive = isWatchlist,
                            compact = true,
                            onClick = onAdd,
                            modifier = Modifier.weight(1f)
                        )
                        GlassPillButton(
                            text = if (isWatched) "Watched" else "Watch",
                            icon = Icons.Default.CheckCircle,
                            isActive = isWatched,
                            compact = true,
                            onClick = onMarkWatched,
                            modifier = Modifier.weight(1f)
                        )
                        RewatchSymbolCounterButton(
                            rewatchCount = if (isWatched) maxOf(1, movie.rewatchCount) else movie.rewatchCount,
                            size = 44.dp,
                            isWatched = isWatched,
                            compact = true,
                            onClick = onIncrementRewatch,
                            testTag = "search_rewatch_btn_${movie.id}"
                        )
                    }

                    // 1 to 10 Rating Slider ONLY appears after Watched is clicked
                    AnimatedVisibility(visible = isWatched) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "My Rating: ${sliderVal.toInt()}/10",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = ElectricCyan
                                )
                                Text(
                                    text = "1 — 10",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = IcyBlue
                                )
                            }
                            Slider(
                                value = sliderVal,
                                onValueChange = { sliderVal = kotlin.math.round(it) },
                                onValueChangeFinished = { onRateChange(sliderVal.toInt()) },
                                valueRange = 1f..10f,
                                steps = 8,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(22.dp)
                                    .testTag("search_card_rating_slider_${movie.id}"),
                                colors = SliderDefaults.colors(
                                    thumbColor = ElectricCyan,
                                    activeTrackColor = ElectricCyan,
                                    inactiveTrackColor = SteelBlue.copy(alpha = 0.3f)
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

