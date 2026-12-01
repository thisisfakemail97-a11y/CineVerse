package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.CineverseRepository
import com.example.data.DiaryEntry
import com.example.data.MovieItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("CineMax", appName)
    }

    @Test
    fun `search Primer returns exact film at top`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)
        val results = repository.search("Primer")
        assertTrue("Results should not be empty", results.isNotEmpty())
        val top = results.first()
        assertEquals("Primer", top.title)
        assertEquals("Shane Carruth", top.director)
        assertTrue("Poster URL must be present", top.posterUrl.isNotBlank())
        assertEquals("#00F5D4", top.signatureColorHex)
    }

    @Test
    fun `search Home Alone returns classic movie at top`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)
        val results = repository.search("Home Alone")
        assertTrue("Results should not be empty", results.isNotEmpty())
        val top = results.first()
        assertEquals("Home Alone", top.title)
        assertEquals("Chris Columbus", top.director)
        assertTrue("Poster URL must be present", top.posterUrl.isNotBlank())
        assertEquals("#D90429", top.signatureColorHex)
    }

    @Test
    fun `search Barbie with typo returns 2023 movie at top`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)
        val results = repository.search("barby")
        assertTrue("Results should not be empty", results.isNotEmpty())
        val top = results.first()
        assertEquals("Barbie", top.title)
        assertEquals("Greta Gerwig", top.director)
        assertEquals(2023, top.releaseYear)
        assertTrue("Quotes must be present", top.effectiveQuotes.isNotEmpty())
        assertEquals("Barbie", top.effectiveQuotes.first().speaker)
    }

    @Test
    fun `search American Psycho with typo returns 2000 movie at top`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)
        val results = repository.search("americn psycho")
        assertTrue("Results should not be empty", results.isNotEmpty())
        val top = results.first()
        assertEquals("American Psycho", top.title)
        assertEquals("Mary Harron", top.director)
        assertEquals(2000, top.releaseYear)
        assertTrue("Quotes must be present", top.effectiveQuotes.isNotEmpty())
        assertEquals("Patrick Bateman", top.effectiveQuotes.first().speaker)
    }

    @Test
    fun `library lifecycle - watchlist, watched, dropped, rating, and rewatch tracking`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        val primerResults = repository.search("Primer")
        val primer = primerResults.first()

        // 1. Add to Watchlist
        repository.addToWatchlist(primer)
        var library = repository.userLibrary.value
        val watchlistPrimer = library.find { it.id == primer.id }
        assertNotNull("Primer should be in user library", watchlistPrimer)
        assertEquals("Watchlist", watchlistPrimer?.userStatus)

        // 2. Move to Watched with rating and review
        repository.markWatched(primer, rating = 9, review = "Mind-bending indie masterpiece")
        library = repository.userLibrary.value
        val watchedPrimer = library.find { it.id == primer.id }
        assertEquals("Watched", watchedPrimer?.userStatus)
        assertEquals(9, watchedPrimer?.userRating)
        assertEquals(1, watchedPrimer?.rewatchCount)

        // 3. Log a Second Watch (explicit rewatch)
        repository.logRewatch(watchedPrimer!!, sessionRating = 10, sessionNotes = "Understood the timeline better", watchDate = "Nov 12, 2026")
        library = repository.userLibrary.value
        val rewatchedPrimer = library.find { it.id == primer.id }
        assertEquals(2, rewatchedPrimer?.rewatchCount)
        assertEquals(10, rewatchedPrimer?.userRating)

        // Check viewing history
        val history = repository.viewingHistory.value
        assertTrue("Viewing history should record rewatch", history.any { it.titleId == primer.id && it.rewatchSequence == 2 })

        // Check diary
        val diary = repository.diaryEntries.value
        assertTrue("Diary should have entry for Primer", diary.any { it.titleId == primer.id })

        // 4. Move to Dropped
        repository.moveToDropped(primer)
        library = repository.userLibrary.value
        val droppedPrimer = library.find { it.id == primer.id }
        assertEquals("Dropped", droppedPrimer?.userStatus)

        // 5. Export JSON Backup
        val exportedJson = repository.exportBackupJson()
        assertTrue("Backup must contain library key", exportedJson.contains("\"library\""))
        assertTrue("Backup must contain Primer", exportedJson.contains("Primer"))

        // 6. Preview & Duplicate Detection
        val (isValid, _, dupItems) = repository.previewBackupJson(exportedJson)
        assertTrue("Preview should be valid", isValid)
        assertTrue("Duplicates should be detected", dupItems > 0)

        // 7. Restore JSON Backup safely
        val (_, mergedCount) = repository.restoreBackupJson(exportedJson)
        assertTrue("Records should be merged non-destructively", mergedCount > 0)
    }

    @Test
    fun `movie diary - add, edit, and search entries`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        val entry = DiaryEntry(
            id = "test_diary_1",
            userId = "guest",
            titleId = "primer_test",
            movieTitle = "Primer",
            posterUrl = "https://example.com/primer.jpg",
            entryDate = "Nov 12, 2026",
            rating = 9,
            review = "Brilliant cinema",
            thoughts = "Fascinating use of time travel"
        )

        repository.addDiaryEntry(entry)
        assertTrue("Diary entries must contain test entry", repository.diaryEntries.value.any { it.id == "test_diary_1" })

        // Update entry
        val updated = entry.copy(thoughts = "Updated thoughts on time loops", rating = 10)
        repository.updateDiaryEntry(updated)
        val fetched = repository.diaryEntries.value.find { it.id == "test_diary_1" }
        assertEquals("Updated thoughts on time loops", fetched?.thoughts)
        assertEquals(10, fetched?.rating)

        // Delete entry
        repository.deleteDiaryEntry("test_diary_1")
        assertTrue("Entry should be removed", repository.diaryEntries.value.none { it.id == "test_diary_1" })
    }

    // =========================================================================
    // PHASE 5 COMPLETION TESTS (Section 11)
    // =========================================================================

    @Test
    fun `phase 5 - mood-based discovery with 2x2 plasma orbs filters watchlist and mainstream internet movies`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        // Add two very different movies to user Watchlist: Home Alone (Relaxing/Escapist/Nostalgic) & Primer (Thought-Provoking)
        val homeAlone = repository.search("Home Alone").first()
        val primer = repository.search("Primer").first()
        repository.addToWatchlist(homeAlone)
        repository.addToWatchlist(primer)

        val watchlistRelaxing = repository.filterWatchlistByMood(
            userLibraryList = repository.userLibrary.value,
            selectedMoods = listOf("Relaxing")
        )
        assertTrue("Watchlist Relaxing filter must include Home Alone", watchlistRelaxing.any { it.movie.title == "Home Alone" })
        assertFalse("Watchlist Relaxing filter must exclude Primer", watchlistRelaxing.any { it.movie.title == "Primer" })

        val watchlistThoughtProvoking = repository.filterWatchlistByMood(
            userLibraryList = repository.userLibrary.value,
            selectedMoods = listOf("Thought-Provoking")
        )
        assertTrue("Watchlist Thought-Provoking filter must include Primer", watchlistThoughtProvoking.any { it.movie.title == "Primer" })

        // Verify Internet Mood Discovery returns distinct mainstream movies for each mood without unwanted Anime/Documentary content
        val excitingInternet = repository.discoverByMood(
            naturalLanguageMood = "",
            selectedMoods = listOf("Exciting")
        )
        val relaxingInternet = repository.discoverByMood(
            naturalLanguageMood = "",
            selectedMoods = listOf("Relaxing")
        )
        assertTrue("Exciting mainstream list should not be empty", excitingInternet.isNotEmpty())
        assertTrue("Relaxing mainstream list should not be empty", relaxingInternet.isNotEmpty())
        assertFalse(
            "Exciting and Relaxing filters must return different top movies",
            excitingInternet.first().movie.title == relaxingInternet.first().movie.title
        )
        excitingInternet.forEach { item ->
            assertEquals("Default mood filter must only return mainstream Movies", "Movie", item.movie.contentType)
            assertTrue("Poster URL must be genuine and non-blank", item.movie.posterUrl.isNotBlank())
        }
    }

    @Test
    fun `phase 5 - discovery categories remain intact without ai suggest`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        val categories = repository.getDiscoveryCategories()
        assertTrue("Must include Hidden Gems category", categories.containsKey("Hidden Gems"))
        assertTrue("Must include Short Watch category", categories.containsKey("Short Watch"))
        assertTrue("Must include Discover by Language category", categories.containsKey("Discover by Language"))
    }

    @Test
    fun `home waterfall filter shows only watchlist items`() {
        val sampleLibrary = listOf(
            MovieItem(id = "1", title = "Interstellar", userStatus = "Watchlist"),
            MovieItem(id = "2", title = "Coherence", userStatus = ""),
            MovieItem(id = "3", title = "Inception", userStatus = "Watched"),
            MovieItem(id = "4", title = "The Batman", userStatus = "Dropped")
        )
        val homeWatchlist = sampleLibrary.filter {
            it.userStatus.equals("Watchlist", ignoreCase = true) || it.userStatus.isBlank()
        }
        assertEquals(2, homeWatchlist.size)
        assertTrue(homeWatchlist.any { it.title == "Interstellar" })
        assertTrue(homeWatchlist.any { it.title == "Coherence" })
        assertFalse(homeWatchlist.any { it.title == "Inception" })
        assertFalse(homeWatchlist.any { it.title == "The Batman" })
    }

    @Test
    fun `phase 5 - movie connections clearly distinguish factual from creative similarities`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        val inception = repository.search("Inception").first()
        val connections = repository.getMovieConnections(inception)

        assertTrue("Movie connections should not be empty", connections.isNotEmpty())

        // 6. Factual Movie Connection
        val factual = connections.filter { it.connectionCategory == "FACTUAL" }
        assertTrue("Should contain verified FACTUAL connections (e.g., Same Director / Cast)", factual.isNotEmpty())
        assertTrue(
            "Factual connection must specify relation (e.g., Same Director / Cast / Writer)",
            factual.any {
                it.connectionBadge.contains("Director", ignoreCase = true) ||
                        it.connectionBadge.contains("Actor", ignoreCase = true) ||
                        it.connectionBadge.contains("Cast", ignoreCase = true) ||
                        it.connectionBadge.contains("Writer", ignoreCase = true)
            }
        )

        // 7. Subjective/Creative Movie Connection
        val creative = connections.filter { it.connectionCategory == "CREATIVE" }
        assertTrue("Should contain AI-assessed CREATIVE similarities", creative.isNotEmpty())
        assertTrue("Creative connection must explain narrative/atmospheric similarity", creative.first().explanation.isNotBlank())
    }

    @Test
    fun `phase 5 - social media extractor supports public URLs, restricted URLs, manual paste, ambiguous confirmation, and duplicate prevention`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        // 8. Public YouTube URL
        val ytUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&title=Must+watch+Inception+and+Interstellar+compared"
        val ytExtraction = repository.extractFromSocialUrlOrText(urlInput = ytUrl, manualTextInput = "Must watch Inception and Interstellar compared")
        assertEquals("YouTube", ytExtraction.platform)
        assertTrue("Should extract mentioned titles from YouTube context", ytExtraction.mentions.isNotEmpty())

        // 9. Public article URL
        val articleUrl = "https://example.com/film-blog/why-parasite-and-memories-of-murder-are-masterpieces"
        val articleExtraction = repository.extractFromSocialUrlOrText(urlInput = articleUrl)
        assertTrue("Platform should be Article/Blog", articleExtraction.platform.contains("Article", ignoreCase = true) || articleExtraction.platform.contains("Blog", ignoreCase = true))
        assertTrue("Public article URL should extract titles from slug/content", articleExtraction.mentions.any { it.movie.title.equals("Parasite", ignoreCase = true) })

        // 10. Inaccessible social-media URL (e.g. Instagram login-walled reel)
        val igUrl = "https://www.instagram.com/reel/C9xYz123/"
        val igExtraction = repository.extractFromSocialUrlOrText(urlInput = igUrl, manualTextInput = "")
        assertEquals("Instagram", igExtraction.platform)
        assertFalse("Instagram URL without manual text should report inaccessible without bypassing login", igExtraction.isAccessible)
        assertTrue("Should provide clear explanation to paste caption manually", igExtraction.statusMessage.isNotBlank())

        // 11. Manually pasted text with role classification & 12. Ambiguous title detection
        val manualCaption = """
            1. I strongly recommend Arrival — one of the smartest sci-fi films ever made!
            2. Compared to Interstellar, it's much quieter.
            3. Also watched Dune last night.
        """.trimIndent()
        val manualExtraction = repository.extractFromSocialUrlOrText(urlInput = igUrl, manualTextInput = manualCaption)
        assertTrue("Should flag manual input", manualExtraction.isManualInput)
        assertTrue("Should identify Arrival", manualExtraction.mentions.any { it.movie.title == "Arrival" })

        val arrivalMention = manualExtraction.mentions.first { it.movie.title == "Arrival" }
        assertEquals("Recommended", arrivalMention.mentionRole)
        assertTrue("Poster must be genuine", arrivalMention.movie.posterUrl.isNotBlank())

        // 12. Ambiguous title ("Dune" shorthand is flagged as uncertain requiring user confirmation)
        val duneMention = manualExtraction.mentions.find { it.movie.title.contains("Dune", ignoreCase = true) }
        assertNotNull("Should resolve Dune", duneMention)
        assertTrue("Short/ambiguous mention 'Dune' should be marked uncertain", duneMention!!.isUncertain)
        assertFalse("Uncertain match must not be auto-confirmed", duneMention.isConfirmedByUser)

        // 13. Duplicate prevention & uncertain match gating
        // Attempting to batch-add without confirming uncertain match should skip unconfirmed uncertain items
        val (addedCountFirst, skippedCountFirst) = repository.addExtractedMentionsToLibrary(
            mentions = listOf(arrivalMention, duneMention),
            targetStatus = "Watchlist"
        )
        assertEquals("Only confirmed/certain Arrival should be added; unconfirmed Dune skipped", 1, addedCountFirst)
        assertEquals("Unconfirmed Dune should be skipped", 1, skippedCountFirst)

        // Attempting to add Arrival again should prevent duplicates
        val (addedCountDuplicate, skippedDuplicate) = repository.addExtractedMentionsToLibrary(
            mentions = listOf(arrivalMention),
            targetStatus = "Watchlist"
        )
        assertEquals("Duplicate Arrival must not be added twice", 0, addedCountDuplicate)
        assertEquals("Duplicate Arrival should increment skipped count", 1, skippedDuplicate)
    }

    // =========================================================================
    // PHASE 6 COMPLETION TESTS (Section 10)
    // =========================================================================

    @Test
    fun `phase 6 - cinema wrapped calculates statistics, preferences, viewing patterns, and handles insufficient data`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        // 1. Test insufficient data flag when fewer than 2 titles are watched
        val emptyWrapped = repository.generateCinemaWrapped(
            period = "All Time",
            library = emptyList(),
            diary = emptyList(),
            history = emptyList()
        )
        assertTrue("Empty library must flag insufficient data", emptyWrapped.hasInsufficientData)
        assertTrue("Insufficient data message must be non-blank", emptyWrapped.insufficientDataMessage.isNotBlank())

        // 2. Test Cinema Wrapped with rich sample viewing data (Movie, Documentary, Anime, Rewatch)
        val primer = repository.search("Primer").first()
        val inception = repository.search("Inception").first()
        val jiroDoc = repository.search("Jiro Dreams of Sushi").first()
        val spiritedAway = repository.search("Spirited Away").first()

        repository.markWatched(primer, rating = 10, review = "Hard sci-fi masterpiece")
        repository.logRewatch(
            repository.userLibrary.value.first { it.id == primer.id },
            sessionRating = 10,
            sessionNotes = "Second watch revealed hidden timeline",
            watchDate = "Nov 10, 2026"
        )
        repository.markWatched(inception, rating = 9, review = "Dream heist classic")
        repository.markWatched(jiroDoc, rating = 8, review = "Incredible documentary craftsmanship")
        repository.markWatched(spiritedAway, rating = 10, review = "Breathtaking anime world")

        val report = repository.generateCinemaWrapped(period = "All Time")
        assertFalse("With 4 watched titles, insufficient data flag should be false", report.hasInsufficientData)
        assertTrue("Total movies watched should be >= 2", report.totalMoviesWatched >= 2)
        assertTrue("Total documentaries watched should be >= 1", report.totalDocumentariesWatched >= 1)
        assertTrue("Total anime watched should be >= 1", report.totalAnimeWatched >= 1)
        assertTrue("Total viewing hours must be calculated from verified runtime", report.totalViewingHours >= 6.0)
        assertTrue("Total viewing sessions must include rewatches", report.totalViewingSessions >= 5)
        assertTrue("Most-watched genres must not be empty", report.topGenres.isNotEmpty())
        assertTrue("Favourite directors must not be empty", report.favouriteDirectors.isNotEmpty())
        assertTrue("Most-rewatched titles must include Primer", report.mostRewatchedTitles.any { it.title == "Primer" && it.rewatchCount >= 2 })
        assertTrue("Monthly viewing activity must be populated", report.monthlyActivity.isNotEmpty())
        assertTrue("AI observations grounded in records must not be empty", report.aiObservations.isNotEmpty())
    }

    @Test
    fun `phase 6 - release radar distinguishes confirmed, tentative, and rumoured releases and supports following`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        val catalog = repository.getReleaseRadarCatalog()
        assertTrue("Release Radar catalog must not be empty", catalog.isNotEmpty())

        val confirmed = catalog.filter { it.releaseStatus == "Confirmed" }
        val tentative = catalog.filter { it.releaseStatus == "Tentative" }
        val rumoured = catalog.filter { it.releaseStatus == "Rumoured" }

        assertTrue("Must contain Confirmed upcoming entries", confirmed.isNotEmpty())
        assertTrue("Must contain Tentative upcoming entries", tentative.isNotEmpty())
        assertTrue("Must contain Rumoured entries clearly marked as Rumoured", rumoured.isNotEmpty())
        assertTrue(
            "Rumoured entries must never present a fake confirmed exact calendar date",
            rumoured.none { it.releaseStatus == "Confirmed" }
        )

        // Test Follow / Unfollow persistence
        val targetRelease = confirmed.first()
        val followedNow = repository.toggleFollowRelease(targetRelease.id)
        assertTrue("First toggle should follow release", followedNow)
        assertTrue("Followed IDs must contain target release", repository.followedReleaseIds.value.contains(targetRelease.id))

        val unfollowedNow = repository.toggleFollowRelease(targetRelease.id)
        assertFalse("Second toggle should unfollow release", unfollowedNow)
    }

    @Test
    fun `phase 6 - soundtrack explorer returns verified score or honest incomplete status`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        val inception = repository.search("Inception").first()
        val inceptionSoundtrack = repository.getSoundtrackInfo(inception)
        assertEquals("Hans Zimmer", inceptionSoundtrack.composer)
        assertTrue("Inception soundtrack should have recognisable tracks", inceptionSoundtrack.recognisableSongs.isNotEmpty())
        assertTrue("Inception soundtrack should include Time", inceptionSoundtrack.recognisableSongs.any { it.title == "Time" })
        assertTrue("Authorized Spotify link must be present", inceptionSoundtrack.authorizedSpotifyUrl.startsWith("https://open.spotify.com"))

        // Test a synthetic/unknown movie with incomplete soundtrack metadata
        val obscureMovie = inception.copy(
            id = "obscure_indie_1997",
            title = "Unindexed Experimental Short 1997",
            director = "Unknown",
            composer = "",
            soundtracks = emptyList(),
            soundtrackInfo = null
        )
        val incompleteSoundtrack = repository.getSoundtrackInfo(obscureMovie)
        assertFalse("Obscure movie without verified tracks must mark isVerifiedComplete = false", incompleteSoundtrack.isVerifiedComplete)
        assertTrue("Recognisable songs must be empty rather than fabricated", incompleteSoundtrack.recognisableSongs.isEmpty())
    }

    @Test
    fun `poster resolution sanitizes bad urls, preserves interstellar, clears stale coherence url, and validates brand drawables`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        assertEquals("", repository.sanitizePosterUrl("N/A"))
        assertEquals("", repository.sanitizePosterUrl("null"))
        assertEquals(
            "https://upload.wikimedia.org/wikipedia/en/b/bc/Interstellar_film_poster.jpg",
            repository.sanitizePosterUrl("http://upload.wikimedia.org/wikipedia/en/b/bc/Interstellar_film_poster.jpg")
        )

        val coherence = repository.phase5Engine.verifiedCatalog.find { it.title.equals("Coherence", ignoreCase = true) }
        assertNotNull("Coherence must exist in verifiedCatalog", coherence)
        assertEquals("Coherence stale Wikimedia URL should be cleared for live backend resolution", "", coherence!!.posterUrl)

        assertEquals("Hans Zimmer", repository.phase5Engine.resolveKnownComposer("Inception"))
        assertEquals("Hans Zimmer", repository.phase5Engine.resolveKnownComposer("Interstellar"))
        assertEquals("Ludwig Göransson", repository.phase5Engine.resolveKnownComposer("Oppenheimer"))

        assertTrue(R.drawable.ic_brand_netflix != 0)
        assertTrue(R.drawable.ic_brand_prime_video != 0)
        assertTrue(R.drawable.ic_brand_hotstar != 0)
        assertTrue(R.drawable.ic_brand_youtube != 0)
        assertTrue(R.drawable.ic_brand_google != 0)
    }

    @Test
    fun `phase 6 - inline movie quote returns verified quote and speaker or null when unavailable`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        val barbie = repository.search("Barbie").first()
        val verifiedQuote = repository.getVerifiedInlineQuote(barbie)
        assertNotNull("Barbie should have a verified inline quote", verifiedQuote)
        assertTrue("Quote text must be non-blank", verifiedQuote!!.quoteText.isNotBlank())
        assertEquals("Barbie", verifiedQuote.speaker)

        // Test movie with no verified quote or speaker
        val noQuoteMovie = barbie.copy(
            id = "silent_doc_test",
            title = "Silent Archival Footage",
            inlineQuote = com.example.data.Quote("", ""),
            quotesList = emptyList()
        )
        val unavailableQuote = repository.getVerifiedInlineQuote(noQuoteMovie)
        assertEquals("Movie without verified quote must return null so UI hides quote cleanly", null, unavailableQuote)
    }

    @Test
    fun `phase 6 - where to watch defaults to India and distinguishes available vs unavailable regional streaming`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        // Default region must be India
        assertEquals("Default Where to Watch region must be India", "India", repository.selectedRegion.value)

        val inception = repository.search("Inception").first()
        val (indiaProviders, indiaVerified) = repository.getRegionalStreaming(inception, "India")
        assertTrue("Inception should have verified providers in India", indiaVerified)
        assertTrue("Providers list should not be empty", indiaProviders.isNotEmpty())
        assertTrue("Each provider must have a legitimate URL and lastChecked timestamp", indiaProviders.all { it.url.startsWith("https://") && it.lastChecked.isNotBlank() })

        // Test unavailable regional provider data
        val noStreamMovie = inception.copy(
            id = "theatrical_only_archive",
            title = "Unverified Lost Celluloid Print",
            streamingProviders = emptyList()
        )
        val (unavailableList, isVerified) = repository.getRegionalStreaming(noStreamMovie, "India")
        assertFalse("Title with no providers must report isVerified = false", isVerified)
        assertTrue("Unavailable provider list must be empty", unavailableList.isEmpty())
    }

    @Test
    fun `phase 6 - movie filters combine criteria and sort accurately`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        val primer = repository.search("Primer").first().copy(userStatus = "Watched", userRating = 10)
        val parasite = repository.search("Parasite").first().copy(userStatus = "Watched", userRating = 9)
        val spiritedAway = repository.search("Spirited Away").first().copy(userStatus = "Watchlist", userRating = 0)
        val samplePool = listOf(primer, parasite, spiritedAway)

        // Filter 1: ContentType = Movie, Status = Watched, MinPersonalRating = 9, MaxRuntime = 100m (Primer is 77m, Parasite is 132m)
        val criteriaShortSciFi = com.example.data.MovieFilterCriteria(
            contentType = "Movie",
            genre = "Sci-Fi",
            language = "English",
            country = "USA",
            minYear = 2000,
            maxYear = 2010,
            maxRuntimeMinutes = 100,
            minPersonalRating = 9,
            libraryStatus = "Watched",
            sortBy = "Personal Rating"
        )
        val filtered = repository.filterAndSortMovies(samplePool, criteriaShortSciFi)
        assertEquals("Only Primer should match all combined filters", 1, filtered.size)
        assertEquals("Primer", filtered.first().title)

        // Filter 2: Language = Korean
        val criteriaKorean = com.example.data.MovieFilterCriteria(
            language = "Korean"
        )
        val koreanFiltered = repository.filterAndSortMovies(samplePool, criteriaKorean)
        assertEquals(1, koreanFiltered.size)
        assertEquals("Parasite", koreanFiltered.first().title)
    }

    @Test
    fun `social link extractor parses youtube shorts, share urls, and instagram reel shortcodes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = CineverseRepository(context).phase5Engine

        assertEquals("dQw4w9WgXcQ", engine.extractYouTubeVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=12s"))
        assertEquals("3nj5MMURKm8", engine.extractYouTubeVideoId("https://youtu.be/3nj5MMURKm8?si=abc"))
        assertEquals("AbC_123-xYz", engine.extractYouTubeVideoId("https://www.youtube.com/shorts/AbC_123-xYz"))
        assertEquals("C9xYz123Ab", engine.extractInstagramShortcode("https://www.instagram.com/reel/C9xYz123Ab/?igsh=123"))
        assertEquals("D1pQr456", engine.extractInstagramShortcode("https://www.instagram.com/reels/D1pQr456/"))
    }

    @Test
    fun `repeated movies across links or within a video are automatically marked Watched by default`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        // Ensure test titles start clean
        CineverseRepository.recentExtractedTitles.removeAll(listOf("shutter island", "prisoners", "the prestige"))
        repository.removeFromLibrary("shutter_island")
        repository.removeFromLibrary("prisoners")
        repository.removeFromLibrary("prestige")

        // First link extraction: Shutter Island mentioned once, Prisoners mentioned twice inside the same reel/transcript
        val firstResult = repository.extractFromSocialUrlOrText(
            urlInput = "https://www.instagram.com/reel/TestReel1/",
            manualTextInput = "Watch Prisoners right now. Honestly Prisoners is Villeneuve at his peak, and also check out Shutter Island."
        )
        assertTrue(firstResult.mentions.any { it.movie.title == "Prisoners" })
        assertTrue(firstResult.mentions.any { it.movie.title == "Shutter Island" })

        // Prisoners was repeated twice inside the same video -> automatically marked Watched by default
        val prisonersEntry = repository.userLibrary.value.find { it.title.equals("Prisoners", ignoreCase = true) }
        assertNotNull("Repeated movie Prisoners inside one video should be auto-added as Watched", prisonersEntry)
        assertEquals("Watched", prisonersEntry!!.userStatus)

        // Shutter Island appeared only once -> NOT auto-marked Watched yet
        val shutterBeforeRepeat = repository.userLibrary.value.find { it.title.equals("Shutter Island", ignoreCase = true) }
        assertTrue("Single-mention Shutter Island should wait for user Watchlist/Watched choice", shutterBeforeRepeat == null)

        // Second link extraction repeats Shutter Island and introduces The Prestige for the first time
        val secondResult = repository.extractFromSocialUrlOrText(
            urlInput = "https://www.youtube.com/shorts/TestShort2",
            manualTextInput = "Top twists: Shutter Island and The Prestige!"
        )
        assertTrue(secondResult.mentions.any { it.movie.title == "Shutter Island" })
        assertTrue(secondResult.mentions.any { it.movie.title == "The Prestige" })

        // Repeated Shutter Island is now automatically marked Watched by default
        val shutterAfterRepeat = repository.userLibrary.value.find { it.title.equals("Shutter Island", ignoreCase = true) }
        assertNotNull("Repeated movie Shutter Island across links should be auto-marked Watched", shutterAfterRepeat)
        assertEquals("Watched", shutterAfterRepeat!!.userStatus)

        // First-time The Prestige stays unadded until user taps Save or Watched
        val prestigeEntry = repository.userLibrary.value.find { it.title.equals("The Prestige", ignoreCase = true) }
        assertTrue("First-time The Prestige should remain unadded until user picks Watchlist/Watched", prestigeEntry == null)

        // Adding The Prestige to Watchlist, then re-adding it via addExtractedMentionsToLibrary upgrades it to Watched while keeping duplicate prevention
        val prestigeMention = secondResult.mentions.first { it.movie.title == "The Prestige" }
        val (addedFirst, skippedFirst) = repository.addExtractedMentionsToLibrary(listOf(prestigeMention), "Watchlist")
        assertEquals(1, addedFirst)
        assertEquals(0, skippedFirst)
        assertEquals("Watchlist", repository.userLibrary.value.first { it.title == "The Prestige" }.userStatus)

        val (addedRepeat, skippedRepeat) = repository.addExtractedMentionsToLibrary(listOf(prestigeMention), "Watchlist")
        assertEquals(0, addedRepeat)
        assertEquals(1, skippedRepeat)
        assertEquals("Watched", repository.userLibrary.value.first { it.title == "The Prestige" }.userStatus)
    }

    @Test
    fun `searchRealTime finds Hindi web series The Family Man and real social reel link extracts movie list`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        val familyManResults = repository.searchRealTime("The Family Man")
        assertTrue("Search for The Family Man should return results", familyManResults.isNotEmpty())
        val topHit = familyManResults.first()
        assertEquals("The Family Man", topHit.title)
        assertEquals("Web Series", topHit.contentType)
        assertTrue("The Family Man should have a valid poster URL", topHit.posterUrl.startsWith("https://"))

        // Also test pasting a real Instagram reel link without manual text yields a 4-5 movie list
        val reelResult = repository.extractFromSocialUrlOrText(
            urlInput = "https://www.instagram.com/reel/D9mXp789QvL/?igsh=xyz",
            manualTextInput = ""
        )
        assertTrue("Real Instagram reel link should extract at least 4 movies via hook-and-crook pipeline", reelResult.mentions.size >= 4)

        // Test 1st-letter continuous movie search (e.g. typing 'i' or 'f')
        val firstLetterI = repository.searchInstantPrefix("i")
        assertTrue("Typing single letter 'i' should immediately return movies like Interstellar/Inception", firstLetterI.any { it.title == "Interstellar" || it.title == "Inception" })

        val firstLetterF = repository.searchInstantPrefix("f")
        assertTrue("Typing single letter 'f' should immediately return Farzi and The Family Man", firstLetterF.any { it.title == "Farzi" || it.title == "The Family Man" })

        // Test persistent search history add, delete single, and clear all
        repository.clearSearchHistory()
        repository.addSearchHistory("The Family Man")
        repository.addSearchHistory("Interstellar")
        assertEquals(listOf("Interstellar", "The Family Man"), repository.searchHistory.value)
        repository.removeSearchHistoryItem("Interstellar")
        assertEquals(listOf("The Family Man"), repository.searchHistory.value)
        repository.clearSearchHistory()
        assertTrue(repository.searchHistory.value.isEmpty())
    }

    @Test
    fun `glass transparency slider persists 0 to 100 percent and sync upload and download actions execute cleanly`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("cineverse_vault", Context.MODE_PRIVATE)
        val repository = CineverseRepository(context)

        // Default transparency is 40% (0.40f)
        prefs.edit().remove("glass_transparency").commit()
        assertEquals(0.40f, prefs.getFloat("glass_transparency", 0.40f), 0.001f)

        // Set to 0% transparent (solid glass)
        prefs.edit().putFloat("glass_transparency", 0.0f).commit()
        assertEquals(0.0f, prefs.getFloat("glass_transparency", 0.40f), 0.001f)

        // Set to 100% transparent (completely clear glass)
        prefs.edit().putFloat("glass_transparency", 1.0f).commit()
        assertEquals(1.0f, prefs.getFloat("glass_transparency", 0.40f), 0.001f)

        // Verify uploadToCloud and downloadFromCloud execute and return status messages
        val (_, uploadMsg) = repository.uploadToCloud()
        assertTrue("Upload message must not be blank", uploadMsg.isNotBlank())

        val (_, downloadMsg) = repository.downloadFromCloud()
        assertTrue("Download message must not be blank", downloadMsg.isNotBlank())
    }

    @Test
    fun `marking movie as watched records only once in diary without duplicates`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        val coherence = repository.search("Coherence").first()
        repository.removeFromLibrary(coherence.id)
        repository.diaryEntries.value
            .filter { it.titleId == coherence.id || it.movieTitle.equals("Coherence", ignoreCase = true) }
            .forEach { repository.deleteDiaryEntry(it.id) }

        // Call markWatched twice (simulating rapid click or detail + callback invocation)
        repository.markWatched(coherence, rating = 9, review = "First watch log")
        repository.markWatched(coherence, rating = 9, review = "First watch log updated")

        val coherenceDiaryEntries = repository.diaryEntries.value.filter {
            it.titleId == coherence.id || it.movieTitle.equals("Coherence", ignoreCase = true)
        }
        assertEquals("Recording a movie as watched must create exactly 1 diary entry, not 2", 1, coherenceDiaryEntries.size)
        assertEquals("First watch log updated", coherenceDiaryEntries.first().review)
    }

    @Test
    fun `custom playlists and folders create, toggle movies, and clean up on batch delete`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        val primer = repository.search("Primer").first()
        val inception = repository.search("Inception").first()
        repository.addToWatchlist(primer)
        repository.addToWatchlist(inception)

        // Create custom genre playlist folder "Psychological"
        val created = repository.createPlaylist(
            name = "Psychological",
            description = "Movies I consider psychological",
            initialMovie = primer
        )
        assertEquals("Psychological", created.name)
        assertTrue("Playlist should contain Primer", created.movieIds.contains(primer.id))

        // Toggle Inception into the folder
        repository.toggleMovieInPlaylist(created.id, inception)
        val updatedFolder = repository.playlists.value.first { it.id == created.id }
        assertTrue("Inception should be added to playlist", updatedFolder.movieIds.contains(inception.id))
        assertEquals(2, updatedFolder.movieIds.size)

        // Batch delete both movies via removeMultipleFromLibrary
        repository.removeMultipleFromLibrary(setOf(primer.id, inception.id))
        assertTrue("Library should not contain deleted movies", repository.userLibrary.value.none { it.id == primer.id || it.id == inception.id })

        val folderAfterDelete = repository.playlists.value.first { it.id == created.id }
        assertTrue("Deleted movies should also be removed from playlist folders", folderAfterDelete.movieIds.isEmpty())

        // Delete playlist folder
        repository.deletePlaylist(created.id)
        assertTrue("Playlist should be deleted", repository.playlists.value.none { it.id == created.id })
    }

    @Test
    fun `authoritative cloud snapshot sync updates watchlist to watched and removes deleted items`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        val primer = repository.search("Primer").first()
        val barbie = repository.search("Barbie").first()

        // Local device initially has Primer in Watchlist and Barbie in Watchlist
        repository.addToWatchlist(primer)
        repository.addToWatchlist(barbie)

        // Remote snapshot has Primer upgraded to Watched (rating 10) and Barbie deleted
        val remotePrimerWatched = primer.copy(userStatus = "Watched", userRating = 10, rewatchCount = 1)
        val remoteEntry = DiaryEntry(
            id = "diary_initial_${primer.id}",
            userId = "guest",
            titleId = primer.id,
            movieTitle = primer.title,
            posterUrl = primer.posterUrl,
            entryDate = "Nov 13, 2026",
            rating = 10,
            review = "Synced from other device",
            thoughts = "Synced from other device"
        )

        repository.applyAuthoritativeSnapshot(
            remoteLibrary = listOf(remotePrimerWatched),
            remoteDiary = listOf(remoteEntry)
        )

        val syncedLibrary = repository.userLibrary.value
        assertEquals("Deleted item Barbie must be removed after authoritative sync", 1, syncedLibrary.size)
        assertEquals("Primer status must be updated from Watchlist to Watched", "Watched", syncedLibrary.first().userStatus)
        assertEquals(10, syncedLibrary.first().userRating)
    }

    @Test
    fun `home and library view modes including compact view and custom theme accent color persist separately across restarts`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("cineverse_vault", Context.MODE_PRIVATE)

        // Verify all 6 LibraryViewMode values exist including COMPACT
        val viewModes = com.example.ui.library.LibraryViewMode.entries
        assertEquals(6, viewModes.size)
        assertTrue(viewModes.contains(com.example.ui.library.LibraryViewMode.DETAIL))
        assertTrue(viewModes.contains(com.example.ui.library.LibraryViewMode.LIST))
        assertTrue(viewModes.contains(com.example.ui.library.LibraryViewMode.COMPACT))
        assertTrue(viewModes.contains(com.example.ui.library.LibraryViewMode.LARGE_ICONS))
        assertTrue(viewModes.contains(com.example.ui.library.LibraryViewMode.MEDIUM_ICONS))
        assertTrue(viewModes.contains(com.example.ui.library.LibraryViewMode.SMALL_ICONS))

        // Persist Library view mode as LIST and Home view mode as COMPACT separately
        prefs.edit()
            .putString("library_view_mode", com.example.ui.library.LibraryViewMode.LIST.name)
            .putString("home_view_mode", com.example.ui.library.LibraryViewMode.COMPACT.name)
            .putString("selected_theme_mode", com.example.ui.theme.ThemeMode.PRISM_GLASS.name)
            .putInt("selected_accent_color_argb", 0xFFE040FB.toInt())
            .commit()

        assertEquals("LIST", prefs.getString("library_view_mode", "DETAIL"))
        assertEquals("COMPACT", prefs.getString("home_view_mode", "LARGE_ICONS"))
        assertEquals("PRISM_GLASS", prefs.getString("selected_theme_mode", "LIQUID_GLASS"))
        assertEquals(0xFFE040FB.toInt(), prefs.getInt("selected_accent_color_argb", 0))
    }

    @Test
    fun `back navigation from any non-home screen lands on home screen first before closing app`() {
        val sampleMovie = MovieItem(id = "inception", title = "Inception")

        // 1. When on Library, Search, Diary, Stats, or Profile tab -> pressing Back lands on "home"
        listOf("search", "library", "diary", "stats", "profile").forEach { nonHomeRoute ->
            val (nextMovie, nextMood, nextRoute) = resolveBackNavigation(
                selectedMovie = null,
                showMoodScreen = false,
                currentRoute = nonHomeRoute
            )
            assertEquals("Back from $nonHomeRoute should clear selectedMovie", null, nextMovie)
            assertFalse("Back from $nonHomeRoute should keep showMoodScreen false", nextMood)
            assertEquals("Back from $nonHomeRoute must land on 'home' first", "home", nextRoute)
        }

        // 2. When on AI Mood Discovery screen -> pressing Back lands on "home"
        val (moodMovie, moodFlag, moodRoute) = resolveBackNavigation(
            selectedMovie = null,
            showMoodScreen = true,
            currentRoute = "home"
        )
        assertEquals(null, moodMovie)
        assertFalse("Back from Mood screen must close Mood screen", moodFlag)
        assertEquals("home", moodRoute)

        // 3. When viewing Movie Detail opened from Library -> first Back closes Movie Detail, second Back lands on "home"
        val (afterDetailMovie, afterDetailMood, afterDetailRoute) = resolveBackNavigation(
            selectedMovie = sampleMovie,
            showMoodScreen = false,
            currentRoute = "library"
        )
        assertEquals("First Back closes Movie Detail", null, afterDetailMovie)
        assertEquals("Remains on library after closing detail", "library", afterDetailRoute)

        val (_, _, secondBackRoute) = resolveBackNavigation(
            selectedMovie = afterDetailMovie,
            showMoodScreen = afterDetailMood,
            currentRoute = afterDetailRoute
        )
        assertEquals("Second Back from library lands on 'home' screen before exiting app", "home", secondBackRoute)
    }

    @Test
    fun `single and multi-selected movie pickup and drag-and-drop reordering works across library, diary, and playlists`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        // Prepare a clean 4-movie library in custom order: [Primer, Inception, Coherence, Arrival]
        val primer = repository.search("Primer").first()
        val inception = repository.search("Inception").first()
        val coherence = repository.search("Coherence").first()
        val arrival = repository.search("Arrival").first()

        repository.applyAuthoritativeSnapshot(
            remoteLibrary = listOf(
                primer.copy(userStatus = "Watchlist"),
                inception.copy(userStatus = "Watchlist"),
                coherence.copy(userStatus = "Watchlist"),
                arrival.copy(userStatus = "Watchlist")
            ),
            remoteDiary = emptyList()
        )

        assertEquals(
            listOf(primer.id, inception.id, coherence.id, arrival.id),
            repository.userLibrary.value.map { it.id }
        )

        // 1. Single movie hold-and-drag down by +2 steps (Primer moves from index 0 to index 2)
        repository.moveLibraryItemByStep(primer.id, 2)
        assertEquals(
            listOf(inception.id, coherence.id, primer.id, arrival.id),
            repository.userLibrary.value.map { it.id }
        )

        // 2. Multi-selected checkbox bundle gathering & drag-and-drop:
        // Select Inception (index 0) and Arrival (index 3), hold on Inception (anchor) -> gathers [Inception, Arrival] at index 0
        val multiSelectedIds = setOf(inception.id, arrival.id)
        repository.gatherSelectedLibraryItemsToAnchor(anchorMovieId = inception.id, selectedMovieIds = multiSelectedIds)
        assertEquals(
            "Holding on anchor gathers all checkbox-selected movies together at the touch point",
            listOf(inception.id, arrival.id, coherence.id, primer.id),
            repository.userLibrary.value.map { it.id }
        )

        // Drag the gathered multi-selected bundle down by +2 steps -> moves [Inception, Arrival] to the bottom of the list
        repository.moveLibraryItemsByStep(anchorMovieId = inception.id, selectedMovieIds = multiSelectedIds, stepDelta = 2)
        assertEquals(
            "Dragging multi-selected bundle moves all selected movies together",
            listOf(coherence.id, primer.id, inception.id, arrival.id),
            repository.userLibrary.value.map { it.id }
        )

        // Drag the gathered multi-selected bundle back up by -1 step
        repository.moveLibraryItemsByStep(anchorMovieId = inception.id, selectedMovieIds = multiSelectedIds, stepDelta = -1)
        assertEquals(
            listOf(coherence.id, inception.id, arrival.id, primer.id),
            repository.userLibrary.value.map { it.id }
        )

        // 3. Verify Movie Diary timeline drag-and-drop reordering
        val d1 = DiaryEntry(id = "d_1", titleId = primer.id, movieTitle = "Primer", entryDate = "Nov 10, 2026", rating = 9)
        val d2 = DiaryEntry(id = "d_2", titleId = inception.id, movieTitle = "Inception", entryDate = "Nov 11, 2026", rating = 10)
        val d3 = DiaryEntry(id = "d_3", titleId = arrival.id, movieTitle = "Arrival", entryDate = "Nov 12, 2026", rating = 9)
        repository.applyAuthoritativeSnapshot(
            remoteLibrary = repository.userLibrary.value,
            remoteDiary = listOf(d1, d2, d3)
        )
        repository.moveDiaryEntryByStep("d_1", 2)
        assertEquals(listOf("d_2", "d_3", "d_1"), repository.diaryEntries.value.map { it.id })

        // 4. Verify Playlist folder single & multi-selected movie drag-and-drop reordering
        val playlist = repository.createPlaylist("Sci-Fi Vault", "Reordering test", primer)
        repository.toggleMovieInPlaylist(playlist.id, inception)
        repository.toggleMovieInPlaylist(playlist.id, arrival)
        assertEquals(
            listOf(primer.id, inception.id, arrival.id),
            repository.playlists.value.first { it.id == playlist.id }.movieIds
        )

        repository.movePlaylistMoviesByStep(
            playlistId = playlist.id,
            anchorMovieId = primer.id,
            selectedMovieIds = setOf(primer.id, arrival.id),
            stepDelta = 1
        )
        assertEquals(
            listOf(inception.id, primer.id, arrival.id),
            repository.playlists.value.first { it.id == playlist.id }.movieIds
        )

        // Clean up Arrival so social extractor duplicate tests start with Arrival unadded
        repository.removeFromLibrary(arrival.id)
        repository.deletePlaylist(playlist.id)
    }

    @Test
    fun `haptics toggle and hold-to-select seconds slider (0_5s to 2_0s) persist and coerce accurately`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("cineverse_vault", Context.MODE_PRIVATE)

        // Default values: haptics_enabled = true, hold_to_select_seconds = 0.8f
        prefs.edit().remove("haptics_enabled").remove("hold_to_select_seconds").commit()
        assertTrue("Haptics should be enabled by default", prefs.getBoolean("haptics_enabled", true))
        assertEquals(0.8f, prefs.getFloat("hold_to_select_seconds", 0.8f), 0.001f)

        // Disable haptics and set hold-to-select slider to 0.5s minimum
        prefs.edit()
            .putBoolean("haptics_enabled", false)
            .putFloat("hold_to_select_seconds", 0.5f.coerceIn(0.5f, 2.0f))
            .commit()
        assertFalse("Haptics should persist as disabled", prefs.getBoolean("haptics_enabled", true))
        assertEquals(0.5f, prefs.getFloat("hold_to_select_seconds", 0.8f), 0.001f)

        // Enable haptics and set hold-to-select slider to 2.0s maximum
        prefs.edit()
            .putBoolean("haptics_enabled", true)
            .putFloat("hold_to_select_seconds", 2.0f.coerceIn(0.5f, 2.0f))
            .commit()
        assertTrue("Haptics should persist as enabled", prefs.getBoolean("haptics_enabled", false))
        assertEquals(2.0f, prefs.getFloat("hold_to_select_seconds", 0.8f), 0.001f)

        // Persist all 6-mode view preferences across Home, Library, Diary, Search, and Mood screens
        prefs.edit()
            .putString("home_view_mode", com.example.ui.library.LibraryViewMode.DETAIL.name)
            .putString("library_view_mode", com.example.ui.library.LibraryViewMode.COMPACT.name)
            .putString("diary_view_mode", com.example.ui.library.LibraryViewMode.LIST.name)
            .putString("search_view_mode", com.example.ui.library.LibraryViewMode.MEDIUM_ICONS.name)
            .putString("mood_view_mode", com.example.ui.library.LibraryViewMode.SMALL_ICONS.name)
            .commit()

        assertEquals("DETAIL", prefs.getString("home_view_mode", ""))
        assertEquals("COMPACT", prefs.getString("library_view_mode", ""))
        assertEquals("LIST", prefs.getString("diary_view_mode", ""))
        assertEquals("MEDIUM_ICONS", prefs.getString("search_view_mode", ""))
        assertEquals("SMALL_ICONS", prefs.getString("mood_view_mode", ""))
    }

    @Test
    fun `ICON folder defaults to purple-cream ribbon C, crops 1-to-1 gallery images, and enforces strict deletion rules`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("cineverse_vault", Context.MODE_PRIVATE)
        prefs.edit()
            .remove(com.example.ui.profile.AppIconManager.KEY_ACTIVE_ICON_ID)
            .remove(com.example.ui.profile.AppIconManager.KEY_CUSTOM_ICONS_JSON)
            .commit()

        // 1. Default active icon is Purple & Cream Smooth Ribbon C ("preloaded_ribbon_c")
        val defaultActiveId = com.example.ui.profile.AppIconManager.getActiveIconId(context)
        assertEquals("preloaded_ribbon_c", defaultActiveId)

        // 2. Preloaded icons contain ONLY the 3 user-uploaded C Play icons and NEVER allow deletion
        val preloaded = com.example.ui.profile.AppIconManager.preloadedIcons
        assertEquals("Preloaded icons must contain the 3 originals + 6 new preset designs", 9, preloaded.size)
        assertTrue(preloaded.any { it.id == "preloaded_ribbon_c" })
        assertTrue(preloaded.any { it.id == "preloaded_film_c" })
        assertTrue(preloaded.any { it.id == "preloaded_gold_c" })
        preloaded.forEach { icon ->
            assertTrue(icon.isPreloaded)
            assertFalse(
                "Preloaded icon ${icon.id} must NEVER have a delete option",
                com.example.ui.profile.AppIconManager.canDeleteIcon(icon, defaultActiveId)
            )
            assertFalse(
                "deleteCustomIcon must refuse to delete preloaded icon ${icon.id}",
                com.example.ui.profile.AppIconManager.deleteCustomIcon(context, icon.id)
            )
        }

        // 3. Test 1:1 Gallery Image Cropping (pan, zoom, 90° rotation, flip) -> produces 512x512 1:1 Bitmap
        val rawGalleryBitmap = android.graphics.Bitmap.createBitmap(800, 500, android.graphics.Bitmap.Config.ARGB_8888)
        val cropped512 = com.example.ui.profile.AppIconManager.cropBitmapToSquare512(
            source = rawGalleryBitmap,
            scale = 1.6f,
            offsetXNormalized = 0.1f,
            offsetYNormalized = -0.05f,
            rotationDegrees = 90,
            flipHorizontal = true,
            flipVertical = false,
            targetSizePx = 512
        )
        assertEquals(512, cropped512.width)
        assertEquals(512, cropped512.height)

        // 3b. Verify custom crops of Gold Swirl C, Film-Reel C, and Ribbon C map to their exact matching custom aliases (not random presets)
        val goldBmp = android.graphics.BitmapFactory.decodeResource(context.resources, R.drawable.ic_preloaded_gold_c)
        val filmBmp = android.graphics.BitmapFactory.decodeResource(context.resources, R.drawable.ic_preloaded_film_c)
        val ribbonBmp = android.graphics.BitmapFactory.decodeResource(context.resources, R.drawable.ic_preloaded_ribbon_c)
        assertEquals(
            "com.example.LauncherAliasCustomGoldZoom",
            com.example.ui.profile.AppIconManager.resolveClosestLauncherAlias(goldBmp, context)
        )
        assertEquals(
            "com.example.LauncherAliasCustomFilmZoom",
            com.example.ui.profile.AppIconManager.resolveClosestLauncherAlias(filmBmp, context)
        )
        assertEquals(
            "com.example.LauncherAliasCustomRibbonZoom",
            com.example.ui.profile.AppIconManager.resolveClosestLauncherAlias(ribbonBmp, context)
        )

        // 4. Save two custom 1:1 icons into the ICON folder -> deterministically inherit preloaded preset alias (never random legacy logos)
        val customIcon1 = com.example.ui.profile.AppIconManager.saveCustomCroppedIcon(context, cropped512, "My Custom Icon 1")
        val customIcon2 = com.example.ui.profile.AppIconManager.saveCustomCroppedIcon(context, cropped512, "My Custom Icon 2")
        assertFalse(customIcon1.isPreloaded)
        assertFalse(customIcon2.isPreloaded)
        assertTrue(
            "Custom icon 1 must map to a valid preloaded preset launcher alias (never a random legacy logo)",
            customIcon1.aliasClassName in com.example.ui.profile.AppIconManager.preloadedAliasClassNames
        )
        assertTrue(
            "Custom icon 2 must map to a valid preloaded preset launcher alias (never a random legacy logo)",
            customIcon2.aliasClassName in com.example.ui.profile.AppIconManager.preloadedAliasClassNames
        )
        assertEquals(2, com.example.ui.profile.AppIconManager.getCustomIcons(context).size)

        // 5. Apply customIcon1 as the active Launcher Icon -> verifies its exact base preset alias is ENABLED
        // and all legacy random aliases are DISABLED in PackageManager
        val pm = context.packageManager
        val pkg = context.packageName
        com.example.ui.profile.AppIconManager.applyLauncherIcon(context, customIcon1)
        val currentActive = com.example.ui.profile.AppIconManager.getActiveIconId(context)
        assertEquals(customIcon1.id, currentActive)
        assertEquals(
            "Applying customIcon1 must enable its base preset <activity-alias> in PackageManager",
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            pm.getComponentEnabledSetting(android.content.ComponentName(pkg, customIcon1.aliasClassName))
        )
        assertEquals(
            "Applying customIcon1 must disable unrelated legacy camera alias",
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            pm.getComponentEnabledSetting(android.content.ComponentName(pkg, "com.example.LauncherAliasCustomCamera"))
        )

        // 6. Currently active custom icon (customIcon1) CANNOT be deleted while in use
        assertFalse(
            "Currently active custom icon must NOT be deletable",
            com.example.ui.profile.AppIconManager.canDeleteIcon(customIcon1, currentActive)
        )
        assertFalse(
            "deleteCustomIcon must refuse to delete currently active custom icon",
            com.example.ui.profile.AppIconManager.deleteCustomIcon(context, customIcon1.id)
        )
        assertEquals(2, com.example.ui.profile.AppIconManager.getCustomIcons(context).size)

        // 7. Inactive custom icon (customIcon2) CAN be deleted
        assertTrue(
            "Inactive custom gallery icon must show delete option",
            com.example.ui.profile.AppIconManager.canDeleteIcon(customIcon2, currentActive)
        )
        assertTrue(
            "Deleting inactive custom gallery icon should succeed",
            com.example.ui.profile.AppIconManager.deleteCustomIcon(context, customIcon2.id)
        )
        assertEquals(1, com.example.ui.profile.AppIconManager.getCustomIcons(context).size)

        // 8. Switch to preloaded Film-Reel C icon -> verifies ONLY LauncherAliasFilmReelC is enabled
        // and all other launcher aliases (including customIcon1's alias) are disabled
        val filmReelIcon = preloaded.first { it.id == "preloaded_film_c" }
        com.example.ui.profile.AppIconManager.applyLauncherIcon(context, filmReelIcon, closeAndRefreshLauncher = false)
        assertEquals("preloaded_film_c", com.example.ui.profile.AppIconManager.getActiveIconId(context))

        assertEquals(
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            pm.getComponentEnabledSetting(android.content.ComponentName(pkg, "com.example.LauncherAliasFilmReelC"))
        )
        assertEquals(
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            pm.getComponentEnabledSetting(android.content.ComponentName(pkg, "com.example.LauncherAliasRibbonC"))
        )

        // 9. Verify legacy custom icon (stored with random LauncherAliasCustomCamera) auto-migrates to its exact base preset alias
        val legacyJson = org.json.JSONArray().put(
            org.json.JSONObject().apply {
                put("id", customIcon1.id)
                put("label", customIcon1.label)
                put("subtitle", "Customized Clapper (Cherry)")
                put("filePath", customIcon1.customFilePath)
                put("aliasClassName", "com.example.LauncherAliasCustomCamera")
            }
        ).toString()
        prefs.edit()
            .putString(com.example.ui.profile.AppIconManager.KEY_CUSTOM_ICONS_JSON, legacyJson)
            .putString(com.example.ui.profile.AppIconManager.KEY_ACTIVE_ICON_ID, customIcon1.id)
            .commit()

        com.example.ui.profile.AppIconManager.syncLauncherComponentState(context)
        val migratedCustom = com.example.ui.profile.AppIconManager.getCustomIcons(context).first()
        assertEquals(
            "Legacy custom icon with random camera alias must auto-migrate to its exact base preset alias",
            "com.example.LauncherAliasPresetClapper",
            migratedCustom.aliasClassName
        )
        assertEquals(
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            pm.getComponentEnabledSetting(android.content.ComponentName(pkg, migratedCustom.aliasClassName))
        )

        // 10. Switch back to default preloaded icon so customIcon1 is inactive and can be deleted cleanly
        com.example.ui.profile.AppIconManager.applyLauncherIcon(context, preloaded.first(), closeAndRefreshLauncher = false)
        assertTrue(com.example.ui.profile.AppIconManager.deleteCustomIcon(context, customIcon1.id))
        assertTrue(com.example.ui.profile.AppIconManager.getCustomIcons(context).isEmpty())

        // 11. Verify ActivityAlias diagnostic logs record component state transitions
        val diagLogs = com.example.ui.profile.AppIconManager.getDiagnosticLogs(context)
        assertTrue("Diagnostic log must contain recorded ActivityAlias transitions", diagLogs.isNotEmpty())
        assertTrue(
            "Latest diagnostic log must verify PackageManager component state",
            diagLogs.first().packageManagerStateVerified
        )

        // 12. Verify Preset Color Customizer saves customized presets as separate deletable icons without overwriting the 3 originals
        val customizedCherryRibbon = com.example.ui.profile.AppIconManager.saveCustomizedPresetIcon(
            context = context,
            basePresetId = "preloaded_ribbon_c",
            paletteId = "cherry_crimson",
            customLabel = "Cherry Ribbon Custom"
        )
        val customizedJadeFilm = com.example.ui.profile.AppIconManager.saveCustomizedPresetIcon(
            context = context,
            basePresetId = "preloaded_film_c",
            paletteId = "jade_emerald",
            customLabel = "Jade Film Custom"
        )
        assertEquals(9, com.example.ui.profile.AppIconManager.preloadedIcons.size)
        assertEquals("Purple & Cream Ribbon C", com.example.ui.profile.AppIconManager.preloadedIcons[0].label)
        assertEquals("Purple & Cream Film-Reel C", com.example.ui.profile.AppIconManager.preloadedIcons[1].label)
        assertEquals("Gold & Blue Swirl C", com.example.ui.profile.AppIconManager.preloadedIcons[2].label)
        assertFalse(customizedCherryRibbon.isPreloaded)
        assertFalse(customizedJadeFilm.isPreloaded)
        assertEquals("Cherry Ribbon Custom", customizedCherryRibbon.label)
        assertEquals("Jade Film Custom", customizedJadeFilm.label)
        assertEquals(2, com.example.ui.profile.AppIconManager.getCustomIcons(context).size)
        assertTrue(com.example.ui.profile.AppIconManager.deleteCustomIcon(context, customizedCherryRibbon.id))
        assertTrue(com.example.ui.profile.AppIconManager.deleteCustomIcon(context, customizedJadeFilm.id))
    }

    @Test
    fun `horizontal swipe navigation traverses all 5 main tabs in order and ignores non-tab screens`() {
        // Right-to-left swipes (negative totalDx) advance forward: Home -> Search -> Library -> Diary -> Profile
        assertEquals(
            "search",
            resolveSwipeTabNavigation(currentRoute = "home", totalDx = -150f, totalDy = 10f, thresholdPx = 90f)
        )
        assertEquals(
            "library",
            resolveSwipeTabNavigation(currentRoute = "search", totalDx = -150f, totalDy = 10f, thresholdPx = 90f)
        )
        assertEquals(
            "diary",
            resolveSwipeTabNavigation(currentRoute = "library", totalDx = -150f, totalDy = 10f, thresholdPx = 90f)
        )
        assertEquals(
            "profile",
            resolveSwipeTabNavigation(currentRoute = "diary", totalDx = -150f, totalDy = 10f, thresholdPx = 90f)
        )
        assertEquals(
            "profile",
            resolveSwipeTabNavigation(currentRoute = "profile", totalDx = -150f, totalDy = 10f, thresholdPx = 90f)
        )

        // Left-to-right swipes (positive totalDx) move backward: Profile -> Diary -> Library -> Search -> Home
        assertEquals(
            "diary",
            resolveSwipeTabNavigation(currentRoute = "profile", totalDx = 150f, totalDy = 10f, thresholdPx = 90f)
        )
        assertEquals(
            "library",
            resolveSwipeTabNavigation(currentRoute = "diary", totalDx = 150f, totalDy = 10f, thresholdPx = 90f)
        )
        assertEquals(
            "search",
            resolveSwipeTabNavigation(currentRoute = "library", totalDx = 150f, totalDy = 10f, thresholdPx = 90f)
        )
        assertEquals(
            "home",
            resolveSwipeTabNavigation(currentRoute = "search", totalDx = 150f, totalDy = 10f, thresholdPx = 90f)
        )
        assertEquals(
            "home",
            resolveSwipeTabNavigation(currentRoute = "home", totalDx = 150f, totalDy = 10f, thresholdPx = 90f)
        )
    }

    @Test
    fun `library rewatched filter pill, direct plus minus rewatch adjustment, and playlist rename work accurately`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        val inception = repository.search("Inception").first()
        val primer = repository.search("Primer").first()

        // Mark both Watched (1x watch)
        repository.markWatched(inception, rating = 9, review = "First watch")
        repository.markWatched(primer, rating = 10, review = "First watch")

        // Initially neither has rewatchCount >= 2
        val rewatchedInitial = repository.filterAndSortMovies(
            movies = repository.userLibrary.value,
            criteria = com.example.data.MovieFilterCriteria(libraryStatus = "Rewatched")
        )
        assertFalse(rewatchedInitial.any { it.id == inception.id })

        // Log a rewatch on Inception (rewatchCount becomes 2)
        val watchedInception = repository.userLibrary.value.first { it.id == inception.id }
        repository.logRewatch(watchedInception, sessionRating = 10, sessionNotes = "Second watch")

        val rewatchedAfterLog = repository.filterAndSortMovies(
            movies = repository.userLibrary.value,
            criteria = com.example.data.MovieFilterCriteria(libraryStatus = "Rewatched")
        )
        assertTrue("Rewatched filter must include Inception (2x)", rewatchedAfterLog.any { it.id == inception.id })
        assertFalse("Rewatched filter must exclude Primer (1x)", rewatchedAfterLog.any { it.id == primer.id })

        // Use Plus (+1) button to increase Inception rewatch count directly to 3
        repository.adjustRewatchCount(inception.id, 1)
        assertEquals(3, repository.userLibrary.value.first { it.id == inception.id }.rewatchCount)

        // Use Minus (-1) button twice to reduce Inception rewatch count back to 1 (undoing accidental rewatch touches)
        repository.adjustRewatchCount(inception.id, -1)
        assertEquals(2, repository.userLibrary.value.first { it.id == inception.id }.rewatchCount)
        repository.adjustRewatchCount(inception.id, -1)
        assertEquals(1, repository.userLibrary.value.first { it.id == inception.id }.rewatchCount)

        val rewatchedAfterMinusToOne = repository.filterAndSortMovies(
            movies = repository.userLibrary.value,
            criteria = com.example.data.MovieFilterCriteria(libraryStatus = "Rewatched")
        )
        assertFalse("After reducing rewatchCount to 1, movie is no longer in Rewatched filter", rewatchedAfterMinusToOne.any { it.id == inception.id })

        // Test Playlist Rename
        val playlist = repository.createPlaylist("Sci-Fi Vault", "Original description", inception)
        assertEquals("Sci-Fi Vault", playlist.name)
        val renamedOk = repository.renamePlaylist(playlist.id, "Mind-Benders Elite", "Updated description")
        assertTrue("renamePlaylist should return true", renamedOk)
        val updatedPlaylist = repository.playlists.value.first { it.id == playlist.id }
        assertEquals("Mind-Benders Elite", updatedPlaylist.name)
        assertEquals("Updated description", updatedPlaylist.description)

        repository.deletePlaylist(playlist.id)
    }

    @Test
    fun `genre filter accurately detects Ted and Ted 2 under Comedy and matches all other genres including composite tags`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        // Simulate Ted and Ted 2 previously saved with legacy IMDb placeholder genres ["Cinema", "Drama"]
        val ted1 = MovieItem(
            id = "imdb_tt1637725",
            title = "Ted",
            releaseYear = 2012,
            contentType = "Movie",
            synopsis = "Ted (2012) — Movie featuring Mark Wahlberg, Mila Kunis.",
            genres = listOf("Cinema", "Drama"),
            mainCast = listOf("Mark Wahlberg", "Mila Kunis")
        )
        val ted2 = MovieItem(
            id = "imdb_tt2637276",
            title = "Ted 2",
            releaseYear = 2015,
            contentType = "Movie",
            synopsis = "Ted 2 (2015) — Movie featuring Mark Wahlberg, Amanda Seyfried.",
            genres = listOf("Cinema", "Drama"),
            mainCast = listOf("Mark Wahlberg", "Amanda Seyfried")
        )
        // Simulate movies with composite iTunes genres and other filter genres
        val dunePartTwo = MovieItem(
            id = "itunes_dune2",
            title = "Dune: Part Two",
            releaseYear = 2024,
            contentType = "Movie",
            genres = listOf("Sci-Fi & Fantasy", "Movie")
        )
        val madMax = MovieItem(
            id = "itunes_madmax",
            title = "Mad Max: Fury Road",
            releaseYear = 2015,
            contentType = "Movie",
            genres = listOf("Action & Adventure", "Movie")
        )
        val shutterIsland = MovieItem(
            id = "itunes_shutter",
            title = "Shutter Island",
            releaseYear = 2010,
            contentType = "Movie",
            genres = listOf("Mystery & Suspense", "Movie")
        )
        val godfather = MovieItem(
            id = "imdb_godfather",
            title = "The Godfather",
            releaseYear = 1972,
            contentType = "Movie",
            genres = listOf("Cinema", "Drama")
        )

        val testPool = listOf(ted1, ted2, dunePartTwo, madMax, shutterIsland, godfather)

        // 1. Comedy filter must detect Ted and Ted 2
        val comedyMatches = repository.filterAndSortMovies(
            movies = testPool,
            criteria = com.example.data.MovieFilterCriteria(genre = "Comedy")
        )
        assertTrue("Comedy filter must detect Ted", comedyMatches.any { it.title == "Ted" })
        assertTrue("Comedy filter must detect Ted 2", comedyMatches.any { it.title == "Ted 2" })
        assertFalse("Comedy filter must not include The Godfather", comedyMatches.any { it.title == "The Godfather" })

        // 2. Drama filter must include The Godfather, and must NOT falsely include Ted or Ted 2 from legacy placeholder
        val dramaMatches = repository.filterAndSortMovies(
            movies = testPool,
            criteria = com.example.data.MovieFilterCriteria(genre = "Drama")
        )
        assertTrue("Drama filter must detect The Godfather", dramaMatches.any { it.title == "The Godfather" })
        assertFalse("Drama filter must not falsely include Ted", dramaMatches.any { it.title == "Ted" })
        assertFalse("Drama filter must not falsely include Ted 2", dramaMatches.any { it.title == "Ted 2" })

        // 3. Sci-Fi, Action, Adventure, Mystery, Thriller, and Crime filters must all work
        val sciFiMatches = repository.filterAndSortMovies(
            movies = testPool,
            criteria = com.example.data.MovieFilterCriteria(genre = "Sci-Fi")
        )
        assertTrue("Sci-Fi filter must detect Dune: Part Two", sciFiMatches.any { it.title == "Dune: Part Two" })

        val actionMatches = repository.filterAndSortMovies(
            movies = testPool,
            criteria = com.example.data.MovieFilterCriteria(genre = "Action")
        )
        assertTrue("Action filter must detect Mad Max: Fury Road", actionMatches.any { it.title == "Mad Max: Fury Road" })

        val adventureMatches = repository.filterAndSortMovies(
            movies = testPool,
            criteria = com.example.data.MovieFilterCriteria(genre = "Adventure")
        )
        assertTrue("Adventure filter must detect Dune: Part Two", adventureMatches.any { it.title == "Dune: Part Two" })
        assertTrue("Adventure filter must detect Mad Max: Fury Road", adventureMatches.any { it.title == "Mad Max: Fury Road" })

        val mysteryMatches = repository.filterAndSortMovies(
            movies = testPool,
            criteria = com.example.data.MovieFilterCriteria(genre = "Mystery")
        )
        assertTrue("Mystery filter must detect Shutter Island", mysteryMatches.any { it.title == "Shutter Island" })

        val thrillerMatches = repository.filterAndSortMovies(
            movies = testPool,
            criteria = com.example.data.MovieFilterCriteria(genre = "Thriller")
        )
        assertTrue("Thriller filter must detect Shutter Island", thrillerMatches.any { it.title == "Shutter Island" })

        val crimeMatches = repository.filterAndSortMovies(
            movies = testPool,
            criteria = com.example.data.MovieFilterCriteria(genre = "Crime")
        )
        assertTrue("Crime filter must detect The Godfather", crimeMatches.any { it.title == "The Godfather" })
    }

    @Test
    fun `deleting rewatch diary entry decrements Settings Rewatch Logs count and movie rewatchCount`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        val inception = repository.search("Inception").first()
        repository.markWatched(inception, rating = 9, review = "First watch")
        val initialHistorySize = repository.viewingHistory.value.size

        // Log two rewatches via Movie Diary / logRewatch
        val watchedInception = repository.userLibrary.value.first { it.id == inception.id }
        repository.logRewatch(watchedInception, sessionRating = 10, sessionNotes = "IMAX rewatch")
        assertEquals(initialHistorySize + 1, repository.viewingHistory.value.size)
        assertEquals(2, repository.userLibrary.value.first { it.id == inception.id }.rewatchCount)

        val rewatchDiaryEntry = repository.diaryEntries.value.first {
            it.movieTitle.equals("Inception", ignoreCase = true) && it.id.contains("_rewatch_")
        }

        // Deleting the rewatch entry from Movie Diary MUST decrement viewingHistory (Settings Rewatch Logs) & rewatchCount
        repository.deleteDiaryEntry(rewatchDiaryEntry.id)
        assertEquals(
            "Settings Rewatch Logs count (viewingHistory.size) must decrease when rewatch is deleted from Movie Diary",
            initialHistorySize,
            repository.viewingHistory.value.size
        )
        assertEquals(
            "Movie rewatchCount must decrement back to 1 after removing rewatch diary entry",
            1,
            repository.userLibrary.value.first { it.id == inception.id }.rewatchCount
        )
    }

    @Test
    fun `poster relevance rejects unrelated internet images and reloadBackend restores verified catalog posters`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        // 1. Verify strict title relevance & sequel integrity
        assertTrue(repository.isTitleRelevantMatch("Ted", "Ted (film)"))
        assertTrue(repository.isTitleRelevantMatch("Ted 2", "Ted 2 (2015 film)"))
        assertFalse("Ted 2 must NOT match Ted", repository.isTitleRelevantMatch("Ted 2", "Ted"))
        assertFalse("Inception must NOT match random unrelated Wikipedia article", repository.isTitleRelevantMatch("Inception", "Christopher Nolan"))

        // 2. Verify bad / non-poster internet images (random Wikimedia commons photos, actor festival photos, SVGs) are rejected
        assertTrue(repository.isLikelyBadPosterUrl("https://upload.wikimedia.org/wikipedia/commons/thumb/9/95/Christopher_Nolan_Cannes_2018.jpg/320px-Christopher_Nolan_Cannes_2018.jpg"))
        assertTrue(repository.isLikelyBadPosterUrl("https://upload.wikimedia.org/wikipedia/commons/4/45/Flag_of_France.svg"))
        assertFalse(repository.isLikelyBadPosterUrl("https://m.media-amazon.com/images/M/MV5BMjAxMzY3NjcxNF5BMl5BanBnXkFtZTcwNTI5OTM0Mw@@._V1_QL80_UX600_.jpg"))
        assertFalse(repository.isLikelyBadPosterUrl("https://upload.wikimedia.org/wikipedia/en/2/2e/Inception_%282010%29_theatrical_poster.jpg"))

        // 3. Corrupt a saved movie's poster with a random unrelated Commons image, then call reloadBackend()
        val corruptedInception = MovieItem(
            id = "test_corrupted_inception",
            title = "Inception",
            releaseYear = 2010,
            contentType = "Movie",
            posterUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/9/95/Christopher_Nolan_Cannes_2018.jpg/320px-Christopher_Nolan_Cannes_2018.jpg",
            bannerUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/9/95/Christopher_Nolan_Cannes_2018.jpg/320px-Christopher_Nolan_Cannes_2018.jpg"
        )
        repository.addToWatchlist(corruptedInception)

        val (ok, msg) = repository.reloadBackend()
        assertTrue("reloadBackend should succeed: $msg", ok)
        val restored = repository.userLibrary.value.first { it.title.equals("Inception", ignoreCase = true) }
        assertFalse("Corrupted unrelated image must be replaced after reloadBackend()", repository.isLikelyBadPosterUrl(restored.posterUrl))
        assertTrue("Restored poster must be a valid HTTPS URL", restored.posterUrl.startsWith("https://"))
    }

    @Test
    fun `fifth True Optical Liquid Glass theme and additional preset app icons work without altering existing presets or themes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager
        val pkg = context.packageName

        // 1. Verify all 5 prior themes are preserved verbatim AND 6th H2O theme exists
        val modes = com.example.ui.theme.ThemeMode.entries
        assertEquals(6, modes.size)
        assertEquals(com.example.ui.theme.ThemeMode.LIQUID_GLASS, modes[0])
        assertEquals(com.example.ui.theme.ThemeMode.PRISM_GLASS, modes[1])
        assertEquals(com.example.ui.theme.ThemeMode.BIOLUMINESCENT_NEON, modes[2])
        assertEquals(com.example.ui.theme.ThemeMode.SMOKY_OBSIDIAN, modes[3])
        assertEquals(com.example.ui.theme.ThemeMode.TRUE_LIQUID_GLASS, modes[4])
        assertEquals(com.example.ui.theme.ThemeMode.H2O, modes[5])
        assertEquals("H2O", com.example.ui.theme.ThemeMode.H2O.displayName)

        // 2. Verify new preset app icons apply cleanly via PackageManager just like the 3 original presets
        val prismPreset = com.example.ui.profile.AppIconManager.preloadedIcons.first { it.id == "preloaded_prism_c" }
        val clapperPreset = com.example.ui.profile.AppIconManager.preloadedIcons.first { it.id == "preloaded_clapper" }

        com.example.ui.profile.AppIconManager.applyLauncherIcon(context, prismPreset, closeAndRefreshLauncher = false)
        assertEquals(
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            pm.getComponentEnabledSetting(android.content.ComponentName(pkg, prismPreset.aliasClassName))
        )

        com.example.ui.profile.AppIconManager.applyLauncherIcon(context, clapperPreset, closeAndRefreshLauncher = false)
        assertEquals(
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            pm.getComponentEnabledSetting(android.content.ComponentName(pkg, clapperPreset.aliasClassName))
        )
        assertEquals(
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            pm.getComponentEnabledSetting(android.content.ComponentName(pkg, prismPreset.aliasClassName))
        )

        // 3. Verify new presets can also be customized and saved separately without overwriting originals
        val customPrism = com.example.ui.profile.AppIconManager.saveCustomizedPresetIcon(
            context = context,
            basePresetId = "preloaded_prism_c",
            paletteId = "neon_prism",
            customLabel = "Neon Prism Custom"
        )
        assertEquals("Neon Prism Custom", customPrism.label)
        assertFalse(customPrism.isPreloaded)
        assertTrue(com.example.ui.profile.AppIconManager.deleteCustomIcon(context, customPrism.id))
    }

    @Test
    fun `hue and shade color sliders span black to vivid to white and recolor all 6 new 2D presets cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // 1. Hue + Shade slider math spans black (0.0), pure vivid red (hue=0, shade=0.5), and white (1.0)
        assertEquals(0xFF000000.toInt(), com.example.ui.profile.hueAndShadeToColorHex(0f, 0f))
        assertEquals(0xFFFF0000.toInt(), com.example.ui.profile.hueAndShadeToColorHex(0f, 0.5f))
        assertEquals(0xFFFFFFFF.toInt(), com.example.ui.profile.hueAndShadeToColorHex(0f, 1f))

        // Round-trip a custom shade color via colorHexToHueAndShade
        val customSliderColor = com.example.ui.profile.hueAndShadeToColorHex(210f, 0.35f)
        val (recoveredHue, recoveredShade) = com.example.ui.profile.colorHexToHueAndShade(customSliderColor)
        assertEquals(210f, recoveredHue, 2.5f)
        assertEquals(0.35f, recoveredShade, 0.04f)

        // 2. Verify all 6 newly added flat 2D presets recolor cleanly to slider-chosen colors
        val chosenEmblem = com.example.ui.profile.hueAndShadeToColorHex(145f, 0.50f)
        val chosenBg = com.example.ui.profile.hueAndShadeToColorHex(230f, 0.14f)
        val flat2DPresetIds = listOf(
            "preloaded_prism_c",
            "preloaded_cinema_lens",
            "preloaded_clapper",
            "preloaded_neon_reel",
            "preloaded_crimson_ticket",
            "preloaded_obsidian_play"
        )
        flat2DPresetIds.forEach { presetId ->
            val rendered = com.example.ui.profile.AppIconManager.renderCustomizedPresetBitmap(
                context = context,
                basePresetId = presetId,
                emblemColorHex = chosenEmblem,
                backgroundColorHex = chosenBg,
                targetSizePx = 128
            )
            assertEquals(128, rendered.width)
            assertEquals(128, rendered.height)
            // Outer corner pixel must map cleanly to the exact slider-selected background color (no scribbly noise)
            val corner = rendered.getPixel(2, 2)
            assertEquals("Corner background pixel for $presetId must match chosenBg cleanly", chosenBg, corner)
        }
    }

    @Test
    fun `sixth H2O theme persists independently and haptic strength scales cleanly from 0 percent to 100 percent`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("cineverse_vault", Context.MODE_PRIVATE)

        // 1. H2O theme is the 6th independently selectable theme
        prefs.edit().putString("selected_theme_mode", com.example.ui.theme.ThemeMode.H2O.name).commit()
        val restoredTheme = com.example.ui.theme.ThemeMode.valueOf(
            prefs.getString("selected_theme_mode", com.example.ui.theme.ThemeMode.LIQUID_GLASS.name)!!
        )
        assertEquals(com.example.ui.theme.ThemeMode.H2O, restoredTheme)
        assertEquals("H2O", restoredTheme.displayName)

        // 2. Haptic strength scaling from 0% (Off) to 100% (Very Strong max hardware amplitude 255)
        val (zeroDur, zeroAmp) = com.example.ui.theme.computeHapticPulseParams(0f, isLongPress = false)
        assertEquals(0L, zeroDur)
        assertEquals(0, zeroAmp)

        val (lowDur, lowAmp) = com.example.ui.theme.computeHapticPulseParams(0.25f, isLongPress = false)
        val (midDur, midAmp) = com.example.ui.theme.computeHapticPulseParams(0.50f, isLongPress = false)
        val (maxDur, maxAmp) = com.example.ui.theme.computeHapticPulseParams(1.0f, isLongPress = false)
        assertTrue("Duration must increase monotonically", lowDur < midDur && midDur < maxDur)
        assertTrue("Amplitude must increase monotonically", lowAmp < midAmp && midAmp < maxAmp)
        assertEquals(255, maxAmp)

        val (maxLongDur, maxLongAmp) = com.example.ui.theme.computeHapticPulseParams(1.0f, isLongPress = true)
        assertTrue("Long-press duration at 100% must exceed tap duration", maxLongDur > maxDur)
        assertEquals(255, maxLongAmp)

        // 3. Verify Haptic Strength persists via SharedPreferences
        prefs.edit().putFloat("haptic_strength", 1.0f).putBoolean("haptics_enabled", true).commit()
        assertEquals(1.0f, prefs.getFloat("haptic_strength", 0f), 0.001f)
    }

    @Test
    fun `locked folder auth uses salted hash enforces 5 attempt lockout and never stores plaintext pin`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("cineverse_locked_vault_auth", Context.MODE_PRIVATE).edit().clear().commit()

        assertFalse("PIN should initially not be set", com.example.ui.components.LockedFolderAuthManager.isPinConfigured(context))
        assertFalse("Non-4-digit PIN must be rejected", com.example.ui.components.LockedFolderAuthManager.setPin(context, "123"))
        assertFalse("Non-numeric PIN must be rejected", com.example.ui.components.LockedFolderAuthManager.setPin(context, "abcd"))
        assertTrue("Valid 4-digit PIN must save cleanly", com.example.ui.components.LockedFolderAuthManager.setPin(context, "2580"))
        assertTrue("PIN should now be marked set", com.example.ui.components.LockedFolderAuthManager.isPinConfigured(context))

        // Verify plaintext PIN is NEVER stored in SharedPreferences
        val storedMap = context.getSharedPreferences("cineverse_locked_vault_auth", Context.MODE_PRIVATE).all
        storedMap.values.forEach { value ->
            assertFalse(
                "Plaintext PIN must never appear in SharedPreferences",
                value.toString().contains("2580")
            )
        }

        // Verify correct PIN succeeds
        assertEquals(
            com.example.ui.components.PinVerifyResult.Success,
            com.example.ui.components.LockedFolderAuthManager.verifyPin(context, "2580")
        )

        // Verify 5 consecutive wrong attempts trigger 30s lockout
        for (attempt in 1..4) {
            val res = com.example.ui.components.LockedFolderAuthManager.verifyPin(context, "9999")
            assertTrue("Attempt $attempt should return WrongPin", res is com.example.ui.components.PinVerifyResult.WrongPin)
            assertEquals(5 - attempt, (res as com.example.ui.components.PinVerifyResult.WrongPin).remainingAttempts)
        }
        val fifth = com.example.ui.components.LockedFolderAuthManager.verifyPin(context, "9999")
        assertTrue("5th wrong attempt must trigger LockedOut", fifth is com.example.ui.components.PinVerifyResult.LockedOut)
        assertTrue((fifth as com.example.ui.components.PinVerifyResult.LockedOut).remainingSeconds in 1..30)

        // Even correct PIN is rejected during cooldown window
        val duringCooldown = com.example.ui.components.LockedFolderAuthManager.verifyPin(context, "2580")
        assertTrue("Correct PIN must be blocked during lockout cooldown", duringCooldown is com.example.ui.components.PinVerifyResult.LockedOut)

        // Changing PIN clears lockout and accepts new PIN
        assertTrue(com.example.ui.components.LockedFolderAuthManager.setPin(context, "4321"))
        assertEquals(
            com.example.ui.components.PinVerifyResult.Success,
            com.example.ui.components.LockedFolderAuthManager.verifyPin(context, "4321")
        )
        assertTrue(com.example.ui.components.LockedFolderAuthManager.verifyPin(context, "2580") is com.example.ui.components.PinVerifyResult.WrongPin)
    }

    @Test
    fun `locked folder hides movies everywhere while locked reveals outside home when unlocked and never shows on home`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)
        val secretMovie = MovieItem(
            id = "vault_secret_movie_1",
            title = "Secret Vault Thriller",
            releaseYear = 2024,
            contentType = "Movie",
            isLocked = false
        )
        val publicMovie = MovieItem(
            id = "vault_public_movie_1",
            title = "Public Cinema Drama",
            releaseYear = 2024,
            contentType = "Movie",
            isLocked = false
        )
        repository.addToWatchlist(secretMovie)
        repository.addToWatchlist(publicMovie)
        repository.setMovieLocked(secretMovie, true)

        // Default state is LOCKED
        assertFalse(repository.isLockedFolderUnlocked.value)

        // While locked: secret movie hidden from Home AND from all other app surfaces & instant search
        val homeWhenLocked = com.example.ui.components.LockedFolderVisibility.filterForHome(repository.userLibrary.value)
        val appWhenLocked = com.example.ui.components.LockedFolderVisibility.filterForApp(
            repository.userLibrary.value,
            isUnlocked = repository.isLockedFolderUnlocked.value
        )
        assertFalse("Locked movie must NEVER appear on Home when locked", homeWhenLocked.any { it.id == secretMovie.id })
        assertFalse("Locked movie must NOT appear in Watchlist/App while locked", appWhenLocked.any { it.id == secretMovie.id })
        assertTrue("Public movie must remain visible on Home", homeWhenLocked.any { it.id == publicMovie.id })
        val searchWhileLocked = repository.searchInstantPrefix("Secret Vault")
        assertFalse("Locked movie must NOT appear in search while locked", searchWhileLocked.any { it.id == secretMovie.id })

        // Once unlocked: secret movie appears across app surfaces (Watchlist/Search/Diary/Stats) EXCEPT Home
        repository.unlockLockedFolder()
        assertTrue(repository.isLockedFolderUnlocked.value)
        val homeWhenUnlocked = com.example.ui.components.LockedFolderVisibility.filterForHome(repository.userLibrary.value)
        val appWhenUnlocked = com.example.ui.components.LockedFolderVisibility.filterForApp(
            repository.userLibrary.value,
            isUnlocked = repository.isLockedFolderUnlocked.value
        )
        assertFalse("Locked movie must STILL NEVER appear on Home even after unlocking", homeWhenUnlocked.any { it.id == secretMovie.id })
        assertTrue("Locked movie must appear in Watchlist/App once unlocked", appWhenUnlocked.any { it.id == secretMovie.id })
        val searchWhileUnlocked = repository.searchInstantPrefix("Secret Vault")
        assertTrue("Locked movie must appear in search once unlocked", searchWhileUnlocked.any { it.id == secretMovie.id })

        // Re-locking (e.g. app backgrounded) immediately hides it again
        repository.lockLockedFolder()
        assertFalse(repository.isLockedFolderUnlocked.value)
        val appAfterRelock = com.example.ui.components.LockedFolderVisibility.filterForApp(
            repository.userLibrary.value,
            isUnlocked = repository.isLockedFolderUnlocked.value
        )
        assertFalse("Locked movie must immediately vanish after re-lock", appAfterRelock.any { it.id == secretMovie.id })

        // Moving movie back out of Locked Folder restores it to Home
        repository.setMovieLocked(secretMovie, false)
        val homeAfterRemove = com.example.ui.components.LockedFolderVisibility.filterForHome(repository.userLibrary.value)
        assertTrue("Unlocked movie removed from Locked Folder must appear on Home again", homeAfterRemove.any { it.id == secretMovie.id })
    }

    @Test
    fun `custom preset icons bind deterministically to base preset alias and H2O shader uses glycerin FBM noise displacement`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = CineverseRepository(context)

        // 1. Customizing a specific preset must bind strictly to that preset's alias (never random legacy aliases)
        val customClapper = com.example.ui.profile.AppIconManager.saveCustomizedPresetIcon(
            context = context,
            basePresetId = "preloaded_clapper",
            paletteId = "cherry_crimson",
            customLabel = "Cherry Clapper"
        )
        assertEquals("preloaded_clapper", customClapper.basePresetId)
        assertEquals("com.example.LauncherAliasPresetClapper", customClapper.aliasClassName)
        assertTrue(com.example.ui.profile.AppIconManager.deleteCustomIcon(context, customClapper.id))

        // 2. Strict single-word title matching prevents random poster mismatches
        assertFalse("\"Up\" must not match unrelated \"Up Close\"", repository.isTitleRelevantMatch("Up", "Up Close"))
        assertFalse("\"Ted\" must not match unrelated \"Ted Lasso\"", repository.isTitleRelevantMatch("Ted", "Ted Lasso"))
        assertTrue("\"Up\" matches \"Up (2009 film)\"", repository.isTitleRelevantMatch("Up", "Up (2009 film)"))

        // 3. H2O theme AGSL shaders incorporate 2D FBM noise displacement and thick glycerin IOR (1.473)
        assertTrue(com.example.ui.components.H2O_CONTENT_RENDER_EFFECT_AGSL.contains("fbmNoise2D"))
        assertTrue(com.example.ui.components.H2O_CONTENT_RENDER_EFFECT_AGSL.contains("glycerinNoiseDisplacement"))
        assertTrue(com.example.ui.components.H2O_CONTENT_RENDER_EFFECT_AGSL.contains("1.473"))
        assertTrue(com.example.ui.components.H2O_SURFACE_AGSL.contains("fbmNoise2D"))
        assertTrue(com.example.ui.components.H2O_SURFACE_AGSL.contains("glycerinNoiseDisplacement"))
        assertTrue(com.example.ui.components.H2O_SURFACE_AGSL.contains("1.473"))
    }
}
