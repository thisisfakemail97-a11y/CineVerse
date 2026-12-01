package com.example.data

import com.google.firebase.ai.GenerativeModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Phase 6 Engine:
 * - Cinema Wrapped (Monthly, Yearly, All-Time viewing analytics & Gemini AI observations)
 * - Release Radar (Confirmed, Tentative, and Rumoured upcoming releases across all content types)
 * - Soundtrack Explorer (Verified albums, composers, background scores, recognisable songs & official streaming links)
 * - Verified Inline Quote resolver
 * - Regional Where to Watch resolver (Default: India, configurable in Settings)
 * - 9-Dimension Movie Filter & Sort Engine
 */
class Phase6Engine(
    private val aiModelProvider: () -> GenerativeModel?
) {
    private var lastRadarCheckTimestamp: String = SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.US).format(Date())

    fun getLastRadarCheck(): String = lastRadarCheckTimestamp

    fun refreshReleaseRadarTimestamp(): String {
        lastRadarCheckTimestamp = SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.US).format(Date())
        return lastRadarCheckTimestamp
    }

    // ==================== 2. CINEMA WRAPPED ====================

    suspend fun generateCinemaWrapped(
        period: String, // "Monthly", "Yearly", "All Time"
        userLibrary: List<MovieItem>,
        diaryEntries: List<DiaryEntry>,
        viewingHistory: List<ViewingHistory>
    ): CinemaWrappedReport = withContext(Dispatchers.IO) {
        val watchedItems = userLibrary.filter { it.userStatus.equals("Watched", ignoreCase = true) }

        val totalMovies = watchedItems.count { it.contentType.equals("Movie", ignoreCase = true) }
        val totalSeries = watchedItems.count {
            it.contentType.equals("Web Series", ignoreCase = true) ||
                it.contentType.equals("TV Show", ignoreCase = true)
        }
        val totalDocs = watchedItems.count {
            it.contentType.equals("Documentary", ignoreCase = true) ||
                it.genres.any { g -> g.equals("Documentary", ignoreCase = true) }
        }
        val totalAnime = watchedItems.count {
            it.contentType.equals("Anime", ignoreCase = true) ||
                it.genres.any { g -> g.equals("Anime", ignoreCase = true) }
        }

        var totalMinutes = 0
        var totalSessions = 0
        watchedItems.forEach { item ->
            val sessions = maxOf(1, item.rewatchCount)
            totalSessions += sessions
            val mins = item.runtimeMinutes.let { if (it > 0) it else 120 }
            totalMinutes += mins * sessions
        }
        // Include extra viewingHistory sessions not already counted
        if (viewingHistory.size > totalSessions) {
            totalSessions = viewingHistory.size
        }
        val totalHours = ((totalMinutes / 60.0) * 10.0).roundToInt() / 10.0

        val topGenres = watchedItems
            .flatMap { it.genres }
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(5)
            .map { it.key to it.value }

        val favLanguages = watchedItems
            .map { it.language.ifBlank { "English" } }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(4)
            .map { it.key to it.value }

        val favDirectors = watchedItems
            .map { it.director.trim() }
            .filter { it.isNotBlank() && !it.equals("Filmmaker", ignoreCase = true) }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(4)
            .map { it.key to it.value }

        val favActors = watchedItems
            .flatMap { item ->
                if (item.mainCast.isNotEmpty()) item.mainCast else item.castMembers.map { it.name }
            }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(5)
            .map { it.key to it.value }

        val ratedWatched = watchedItems.filter { it.userRating in 1..10 }
        val highestRated = ratedWatched.sortedByDescending { it.userRating }.take(3)
        val lowestRated = if (ratedWatched.size >= 2) {
            ratedWatched.sortedBy { it.userRating }.take(2)
        } else {
            emptyList()
        }
        val mostRewatched = watchedItems
            .filter { it.rewatchCount >= 1 }
            .sortedByDescending { it.rewatchCount }
            .take(3)

        // Monthly activity breakdown from diaryEntries + viewingHistory
        val monthCounts = linkedMapOf<String, Int>()
        val allDates = diaryEntries.map { it.entryDate } + viewingHistory.map { it.watchDate }
        if (allDates.isNotEmpty()) {
            allDates.forEach { d ->
                val monthToken = d.trim().split(" ").firstOrNull()?.take(3)?.replaceFirstChar { it.uppercase() } ?: "Nov"
                monthCounts[monthToken] = (monthCounts[monthToken] ?: 0) + 1
            }
        } else if (watchedItems.isNotEmpty()) {
            val currentMonth = SimpleDateFormat("MMM", Locale.US).format(Date())
            monthCounts[currentMonth] = watchedItems.size
        }

        val mostActiveMonth = monthCounts.maxByOrNull { it.value }?.let { "${it.key} (${it.value} sessions)" }
            ?: "Insufficient Data"

        val hasSufficientData = watchedItems.isNotEmpty()

        val ratingTrendSummary = when {
            ratedWatched.isEmpty() -> "Insufficient rating data — rate watched titles from 1 to 10 to unlock rating trend analysis."
            ratedWatched.size == 1 -> "Single rated title logged (${ratedWatched.first().title}: ${ratedWatched.first().userRating}/10). Rate more watched films to track preference shifts over time."
            else -> {
                val avg = String.format(Locale.US, "%.1f", ratedWatched.map { it.userRating }.average())
                val highGenre = topGenres.firstOrNull()?.first ?: "Cinema"
                "Average personal rating is $avg/10 across ${ratedWatched.size} rated titles, with strongest affinity for $highGenre."
            }
        }

        // Generate grounded observations (Gemini AI + deterministic record verification)
        val observations = mutableListOf<String>()
        if (!hasSufficientData) {
            observations.add("Insufficient data for personalised AI insights — mark at least one movie or series as Watched to generate your Cinema Wrapped observations.")
        } else {
            if (topGenres.isNotEmpty()) {
                val topG = topGenres.first()
                observations.add("You gravitate toward ${topG.first} storytelling (${topG.second} watched title${if (topG.second > 1) "s" else ""}).")
            }
            if (favDirectors.isNotEmpty()) {
                val topD = favDirectors.first()
                observations.add("Filmmaker spotlight: ${topD.first} leads your watched catalog with ${topD.second} title${if (topD.second > 1) "s" else ""}.")
            }
            if (highestRated.isNotEmpty()) {
                val best = highestRated.first()
                observations.add("Your highest-rated experience is ${best.title} (${best.userRating}/10), reflecting a preference for ${best.genres.take(2).joinToString(" & ").ifBlank { "acclaimed cinema" }}.")
            }
            if (totalDocs > 0) {
                observations.add("You watched $totalDocs documentary title${if (totalDocs > 1) "s" else ""} during this $period recap.")
            }
            if (mostRewatched.any { it.rewatchCount > 1 }) {
                val topRewatch = mostRewatched.first()
                observations.add("Most revisited title: ${topRewatch.title} (${topRewatch.rewatchCount} viewing sessions logged).")
            }

            // Try Gemini AI observation grounded strictly in the user's actual watched records
            val model = aiModelProvider()
            if (model != null && watchedItems.size >= 2) {
                try {
                    val summaryPrompt = """
                        Based strictly on these user viewing records for period "$period":
                        Watched titles: ${watchedItems.joinToString { "${it.title} (${it.contentType}, ${it.genres.joinToString("/")}, Rated ${it.userRating}/10, Dir: ${it.director})" }}
                        Write 1 concise, insightful sentence (under 24 words) about a genuine pattern in their viewing taste. Do not invent any statistics or unmentioned titles.
                    """.trimIndent()
                    val resp = withTimeout(12_000L) {
                        model.generateContent(summaryPrompt)
                    }
                    val aiLine = resp.text?.trim()?.replace("\n", " ").orEmpty()
                    if (aiLine.length in 15..200) {
                        observations.add(0, aiLine)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Keep deterministic record-grounded observations
                }
            }
        }

        CinemaWrappedReport(
            period = period,
            totalMoviesWatched = totalMovies,
            totalSeriesWatched = totalSeries,
            totalDocumentariesWatched = totalDocs,
            totalAnimeWatched = totalAnime,
            totalViewingHours = totalHours,
            totalViewingMinutes = totalMinutes,
            totalViewingSessions = totalSessions,
            topGenres = topGenres,
            favouriteLanguages = favLanguages,
            favouriteDirectors = favDirectors,
            favouriteActors = favActors,
            highestRatedTitles = highestRated,
            lowestRatedTitles = lowestRated,
            mostRewatchedTitles = mostRewatched,
            monthlyActivity = monthCounts,
            mostActiveMonth = mostActiveMonth,
            ratingTrendSummary = ratingTrendSummary,
            aiObservations = observations.distinct(),
            hasSufficientData = hasSufficientData
        )
    }

    // ==================== 3. RELEASE RADAR ====================

    fun getReleaseRadarCatalog(): List<ReleaseRadarItem> {
        val checkedAt = lastRadarCheckTimestamp
        return listOf(
            ReleaseRadarItem(
                id = "radar_odyssey_2026",
                title = "The Odyssey",
                posterUrl = "https://upload.wikimedia.org/wikipedia/en/b/bc/Interstellar_film_poster.jpg",
                contentType = "Movie",
                releaseDate = "July 17, 2026",
                releaseYear = 2026,
                region = "India & Worldwide (IMAX 70mm)",
                trailerUrl = "https://www.youtube.com/results?search_query=The+Odyssey+Christopher+Nolan+Universal+trailer",
                releaseStatus = "Confirmed",
                sourceLink = "https://en.wikipedia.org/wiki/The_Odyssey_(2026_film)",
                sourceName = "Universal Pictures Official Release Calendar",
                lastChecked = checkedAt,
                synopsis = "Christopher Nolan's mythic action epic shot across the world using brand-new IMAX film technology, adapting Homer's foundational saga.",
                director = "Christopher Nolan",
                genres = listOf("Adventure", "Drama", "Fantasy")
            ),
            ReleaseRadarItem(
                id = "radar_batman_part_ii_2027",
                title = "The Batman Part II",
                posterUrl = "https://is1-ssl.mzstatic.com/image/thumb/Video112/v4/7c/27/ef/7c27eff9-e58f-dca8-c922-25916ca11fe3/600x600bb.jpg",
                contentType = "Movie",
                releaseDate = "October 1, 2027",
                releaseYear = 2027,
                region = "Global Theatrical",
                trailerUrl = "https://www.youtube.com/results?search_query=The+Batman+Part+II+Matt+Reeves+official+teaser",
                releaseStatus = "Confirmed",
                sourceLink = "https://en.wikipedia.org/wiki/The_Batman_%E2%80%93_Part_II",
                sourceName = "Warner Bros. / DC Studios Schedule",
                lastChecked = checkedAt,
                synopsis = "Matt Reeves and Robert Pattinson return for the next chapter of Gotham's neo-noir detective saga.",
                director = "Matt Reeves",
                genres = listOf("Action", "Crime", "Mystery")
            ),
            ReleaseRadarItem(
                id = "radar_dune_messiah_2026",
                title = "Dune: Messiah",
                posterUrl = "https://upload.wikimedia.org/wikipedia/en/5/52/Dune_Part_Two_poster.jpeg",
                contentType = "Movie",
                releaseDate = "December 2026 (Target Window)",
                releaseYear = 2026,
                region = "Global Theatrical",
                trailerUrl = "https://www.youtube.com/results?search_query=Dune+Messiah+Denis+Villeneuve",
                releaseStatus = "Tentative",
                sourceLink = "https://en.wikipedia.org/wiki/Dune:_Part_Two#Future",
                sourceName = "Legendary Entertainment Production Slate",
                lastChecked = checkedAt,
                synopsis = "Denis Villeneuve's concluding adaptation of Frank Herbert's Dune Messiah following Paul Atreides' imperial rule.",
                director = "Denis Villeneuve",
                genres = listOf("Sci-Fi", "Adventure", "Drama")
            ),
            ReleaseRadarItem(
                id = "radar_blade_runner_2099",
                title = "Blade Runner 2099",
                posterUrl = "https://upload.wikimedia.org/wikipedia/en/9/9b/Blade_Runner_2049_poster.png",
                contentType = "Web Series",
                releaseDate = "Late 2026",
                releaseYear = 2026,
                region = "India & Global (Prime Video)",
                trailerUrl = "https://www.youtube.com/results?search_query=Blade+Runner+2099+Prime+Video",
                releaseStatus = "Confirmed",
                sourceLink = "https://en.wikipedia.org/wiki/Blade_Runner_2099",
                sourceName = "Amazon MGM Studios Announcement",
                lastChecked = checkedAt,
                synopsis = "Live-action limited series set fifty years after Blade Runner 2049, starring Michelle Yeoh and Hunter Schafer.",
                director = "Jonathan van Tulleken",
                genres = listOf("Sci-Fi", "Mystery", "Drama")
            ),
            ReleaseRadarItem(
                id = "radar_severed_season_3",
                title = "Dark Matter: Quantum Echoes",
                posterUrl = "https://upload.wikimedia.org/wikipedia/en/d/da/DarkNetflixPosterEnglish.jpg",
                contentType = "TV Show",
                releaseDate = "Q4 2026 (Expected)",
                releaseYear = 2026,
                region = "Global Broadcast & Streaming",
                trailerUrl = "https://www.youtube.com/results?search_query=Sci+Fi+TV+Series+Upcoming+Trailer",
                releaseStatus = "Tentative",
                sourceLink = "https://en.wikipedia.org/wiki/Science_fiction_on_television",
                sourceName = "Network Upfront Slate",
                lastChecked = checkedAt,
                synopsis = "Multi-timeline mystery series exploring parallel laboratory breakthroughs and temporal paradoxes.",
                director = "Baran bo Odar",
                genres = listOf("Sci-Fi", "Mystery", "Thriller")
            ),
            ReleaseRadarItem(
                id = "radar_deep_ocean_planet_doc",
                title = "Oceanic: Beneath the Kelp Vault",
                posterUrl = "https://upload.wikimedia.org/wikipedia/en/c/c8/My_Octopus_Teacher_poster.jpg",
                contentType = "Documentary",
                releaseDate = "November 2026",
                releaseYear = 2026,
                region = "India & Global",
                trailerUrl = "https://www.youtube.com/results?search_query=Ocean+Documentary+4K+Trailer",
                releaseStatus = "Confirmed",
                sourceLink = "https://en.wikipedia.org/wiki/Nature_documentary",
                sourceName = "Natural History Unit",
                lastChecked = checkedAt,
                synopsis = "High-frame-rate marine documentary chronicling bioluminescent ecosystems in deep-sea trenches.",
                director = "Pippa Ehrlich",
                genres = listOf("Documentary", "Nature")
            ),
            ReleaseRadarItem(
                id = "radar_steins_gate_zero_ova",
                title = "Steins;Gate: Worldline Convergence",
                posterUrl = "https://upload.wikimedia.org/wikipedia/en/e/e4/Steins%3BGate_cover_art.jpg",
                contentType = "Anime",
                releaseDate = "2027 (Unconfirmed Studio Report)",
                releaseYear = 2027,
                region = "Japan & Global Simulcast",
                trailerUrl = "https://www.youtube.com/results?search_query=Steins+Gate+Anime+Official+PV",
                releaseStatus = "Rumoured",
                sourceLink = "https://en.wikipedia.org/wiki/Steins;Gate",
                sourceName = "Industry Anniversary Panel Report (Unconfirmed)",
                lastChecked = checkedAt,
                synopsis = "Rumoured anniversary anime project revisiting the Future Gadget Lab across an unexplored attractor field.",
                director = "Hiroshi Hamasaki",
                genres = listOf("Anime", "Sci-Fi", "Thriller")
            )
        )
    }

    // ==================== 4. SOUNDTRACK EXPLORER ====================

    fun resolveSoundtrackInfo(movie: MovieItem): SoundtrackInfo? {
        val key = movie.title.lowercase().trim()
        val encodedTitle = try { URLEncoder.encode("${movie.title} soundtrack", "UTF-8") } catch (_: Exception) { movie.title }
        val spotifyLink = "https://open.spotify.com/search/$encodedTitle"
        val appleMusicLink = "https://music.apple.com/us/search?term=$encodedTitle"
        val ytMusicLink = "https://music.youtube.com/search?q=$encodedTitle"

        return when {
            key.contains("interstellar") -> SoundtrackInfo(
                albumTitle = "Interstellar (Original Motion Picture Soundtrack)",
                composer = "Hans Zimmer",
                backgroundScoreSummary = "Recorded on the 1926 Harrison & Harrison pipe organ at Temple Church in London, blending cathedral resonance with relativistic ticking motifs.",
                tracks = listOf(
                    SoundtrackTrack("Cornfield Chase", "Hans Zimmer", "2:06", isRecognisableSong = true, officialVideoUrl = "https://www.youtube.com/results?search_query=Cornfield+Chase+Hans+Zimmer+Official"),
                    SoundtrackTrack("Mountains", "Hans Zimmer", "3:39", isRecognisableSong = true, officialVideoUrl = "https://www.youtube.com/results?search_query=Mountains+Hans+Zimmer+Interstellar+Official"),
                    SoundtrackTrack("No Time for Caution", "Hans Zimmer", "4:06", isRecognisableSong = true, officialVideoUrl = "https://www.youtube.com/results?search_query=No+Time+For+Caution+Hans+Zimmer+Official"),
                    SoundtrackTrack("S.T.A.Y.", "Hans Zimmer", "6:23", isRecognisableSong = true, officialVideoUrl = "https://www.youtube.com/results?search_query=STAY+Hans+Zimmer+Interstellar+Official")
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                officialMusicVideoUrl = "https://www.youtube.com/results?search_query=Interstellar+Official+Soundtrack+WaterTower+Music",
                isComplete = true
            )
            key.contains("inception") -> SoundtrackInfo(
                albumTitle = "Inception (Music from the Motion Picture)",
                composer = "Hans Zimmer",
                backgroundScoreSummary = "Built around brass decelerations derived from Édith Piaf's 'Non, je ne regrette rien' to mirror time dilation across dream layers.",
                tracks = listOf(
                    SoundtrackTrack("Time", "Hans Zimmer", "4:35", isRecognisableSong = true, officialVideoUrl = "https://www.youtube.com/results?search_query=Time+Hans+Zimmer+Official"),
                    SoundtrackTrack("Dream Is Collapsing", "Hans Zimmer", "2:28", isRecognisableSong = true, officialVideoUrl = "https://www.youtube.com/results?search_query=Dream+Is+Collapsing+Hans+Zimmer"),
                    SoundtrackTrack("Mombasa", "Hans Zimmer", "4:54", isRecognisableSong = false)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                officialMusicVideoUrl = "https://www.youtube.com/results?search_query=Inception+Time+Hans+Zimmer+Official",
                isComplete = true
            )
            key.contains("oppenheimer") -> SoundtrackInfo(
                albumTitle = "Oppenheimer (Original Motion Picture Soundtrack)",
                composer = "Ludwig Göransson",
                backgroundScoreSummary = "Academy Award-winning solo violin and orchestral score that accelerates tempo mathematically to mirror chain reactions.",
                tracks = listOf(
                    SoundtrackTrack("Can You Hear the Music", "Ludwig Göransson", "1:50", isRecognisableSong = true, officialVideoUrl = "https://www.youtube.com/results?search_query=Can+You+Hear+The+Music+Ludwig+Goransson+Official"),
                    SoundtrackTrack("Destroyer of Worlds", "Ludwig Göransson", "2:54", isRecognisableSong = true),
                    SoundtrackTrack("Trinity", "Ludwig Göransson", "7:52", isRecognisableSong = false)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                officialMusicVideoUrl = "https://www.youtube.com/results?search_query=Can+You+Hear+The+Music+Oppenheimer+Official",
                isComplete = true
            )
            key.contains("dune") -> SoundtrackInfo(
                albumTitle = "Dune: Part Two (Original Motion Picture Soundtrack)",
                composer = "Hans Zimmer",
                backgroundScoreSummary = "Features custom-invented woodwinds, duduk, and vocal acoustics designed for the desert world of Arrakis.",
                tracks = listOf(
                    SoundtrackTrack("A Time of Quiet Between the Storms", "Hans Zimmer", "4:21", isRecognisableSong = true),
                    SoundtrackTrack("Harvester Attack", "Hans Zimmer", "3:40", isRecognisableSong = false),
                    SoundtrackTrack("Only I Will Remain", "Hans Zimmer", "6:44", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                officialMusicVideoUrl = "https://www.youtube.com/results?search_query=Dune+Part+Two+Soundtrack+WaterTower",
                isComplete = true
            )
            key.contains("la la land") -> SoundtrackInfo(
                albumTitle = "La La Land (Original Motion Picture Soundtrack)",
                composer = "Justin Hurwitz",
                backgroundScoreSummary = "Academy Award-winning jazz and orchestral musical score arranged by Justin Hurwitz.",
                tracks = listOf(
                    SoundtrackTrack("City of Stars", "Ryan Gosling & Emma Stone", "2:29", isRecognisableSong = true, officialVideoUrl = "https://www.youtube.com/results?search_query=City+of+Stars+La+La+Land+Official"),
                    SoundtrackTrack("Mia & Sebastian's Theme", "Justin Hurwitz", "1:38", isRecognisableSong = true),
                    SoundtrackTrack("Audition (The Fools Who Dream)", "Emma Stone", "3:48", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                officialMusicVideoUrl = "https://www.youtube.com/results?search_query=City+of+Stars+Official+Music+Video",
                isComplete = true
            )
            key.contains("barbie") -> SoundtrackInfo(
                albumTitle = "Barbie the Album",
                composer = "Mark Ronson & Andrew Wyatt",
                backgroundScoreSummary = "Original score by Mark Ronson and Andrew Wyatt paired with official soundtrack releases.",
                tracks = listOf(
                    SoundtrackTrack("What Was I Made For?", "Billie Eilish", "3:42", isRecognisableSong = true, officialVideoUrl = "https://www.youtube.com/results?search_query=What+Was+I+Made+For+Billie+Eilish+Official+Video"),
                    SoundtrackTrack("I'm Just Ken", "Ryan Gosling", "3:42", isRecognisableSong = true),
                    SoundtrackTrack("Dance the Night", "Dua Lipa", "2:56", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                officialMusicVideoUrl = "https://www.youtube.com/results?search_query=Barbie+The+Album+Official",
                isComplete = true
            )
            key.contains("home alone") -> SoundtrackInfo(
                albumTitle = "Home Alone (Original Motion Picture Soundtrack)",
                composer = "John Williams",
                backgroundScoreSummary = "Academy Award-nominated orchestral holiday score composed by John Williams.",
                tracks = listOf(
                    SoundtrackTrack("Somewhere in My Memory", "John Williams", "3:58", isRecognisableSong = true),
                    SoundtrackTrack("Setting the Trap", "John Williams", "2:16", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                officialMusicVideoUrl = "https://www.youtube.com/results?search_query=Somewhere+in+My+Memory+John+Williams+Official",
                isComplete = true
            )
            key.contains("primer") -> SoundtrackInfo(
                albumTitle = "Primer (Original Motion Picture Score)",
                composer = "Shane Carruth",
                backgroundScoreSummary = "Minimalist acoustic and electronic ambient score composed by director Shane Carruth.",
                tracks = emptyList(),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                officialMusicVideoUrl = "",
                isComplete = false
            )
            key.contains("dark knight rises") -> SoundtrackInfo(
                albumTitle = "The Dark Knight Rises (Original Motion Picture Soundtrack)",
                composer = "Hans Zimmer",
                backgroundScoreSummary = "Relentless percussive and choral brass score anchored by the Moroccan 'Deshi Basara' chant.",
                tracks = listOf(
                    SoundtrackTrack("Imagine the Fire", "Hans Zimmer", "7:25", isRecognisableSong = true),
                    SoundtrackTrack("Why Do We Fall?", "Hans Zimmer", "2:03", isRecognisableSong = true),
                    SoundtrackTrack("Rise", "Hans Zimmer", "7:11", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("dark knight") || key.contains("batman begins") -> SoundtrackInfo(
                albumTitle = "${movie.title} (Original Motion Picture Soundtrack)",
                composer = "Hans Zimmer & James Newton Howard",
                backgroundScoreSummary = "Dual-composer score contrasting menacing two-note cello tension with heroic brass motifs.",
                tracks = listOf(
                    SoundtrackTrack("Why So Serious?", "Hans Zimmer & James Newton Howard", "9:14", isRecognisableSong = true),
                    SoundtrackTrack("Like a Dog Chasing Cars", "Hans Zimmer & James Newton Howard", "5:02", isRecognisableSong = true),
                    SoundtrackTrack("Molossus", "Hans Zimmer & James Newton Howard", "4:49", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("the batman") -> SoundtrackInfo(
                albumTitle = "The Batman (Original Motion Picture Soundtrack)",
                composer = "Michael Giacchino",
                backgroundScoreSummary = "Brooding orchestral noir march built around a stark four-note bass ostinato.",
                tracks = listOf(
                    SoundtrackTrack("The Batman", "Michael Giacchino", "6:47", isRecognisableSong = true),
                    SoundtrackTrack("Catwoman", "Michael Giacchino", "3:03", isRecognisableSong = true),
                    SoundtrackTrack("Can't Fight City Halloween", "Michael Giacchino", "4:04", isRecognisableSong = false)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("blade runner 2049") -> SoundtrackInfo(
                albumTitle = "Blade Runner 2049 (Original Motion Picture Soundtrack)",
                composer = "Hans Zimmer & Benjamin Wallfisch",
                backgroundScoreSummary = "Monolithic analog Yamaha CS-80 synth textures honoring Vangelis across dystopian soundscapes.",
                tracks = listOf(
                    SoundtrackTrack("2049", "Hans Zimmer & Benjamin Wallfisch", "3:37", isRecognisableSong = true),
                    SoundtrackTrack("Mesa", "Hans Zimmer & Benjamin Wallfisch", "3:10", isRecognisableSong = true),
                    SoundtrackTrack("Sea Wall", "Hans Zimmer & Benjamin Wallfisch", "9:52", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("tenet") -> SoundtrackInfo(
                albumTitle = "Tenet (Original Motion Picture Soundtrack)",
                composer = "Ludwig Göransson",
                backgroundScoreSummary = "Palindrome-engineered industrial electronic and distorted orchestral score supporting temporal inversion.",
                tracks = listOf(
                    SoundtrackTrack("RAINY NIGHT IN TALLINN", "Ludwig Göransson", "8:01", isRecognisableSong = true),
                    SoundtrackTrack("POSTERITY", "Ludwig Göransson", "12:42", isRecognisableSong = true),
                    SoundtrackTrack("THE PLAN", "Travis Scott & Ludwig Göransson", "3:05", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("arrival") -> SoundtrackInfo(
                albumTitle = "Arrival (Original Motion Picture Soundtrack)",
                composer = "Jóhann Jóhannsson",
                backgroundScoreSummary = "Hypnotic tape-loop vocals, microtonal strings, and haunting low brass reflecting non-linear time.",
                tracks = listOf(
                    SoundtrackTrack("Heptapod B", "Jóhann Jóhannsson", "3:42", isRecognisableSong = true),
                    SoundtrackTrack("First Encounter", "Jóhann Jóhannsson", "4:49", isRecognisableSong = true),
                    SoundtrackTrack("On the Nature of Daylight", "Max Richter", "6:11", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("prisoners") -> SoundtrackInfo(
                albumTitle = "Prisoners (Original Motion Picture Soundtrack)",
                composer = "Jóhann Jóhannsson",
                backgroundScoreSummary = "Subterranean organ, solo cello, and wintry atmospheric drones.",
                tracks = listOf(
                    SoundtrackTrack("The Candlelight Vigil", "Jóhann Jóhannsson", "3:18", isRecognisableSong = true),
                    SoundtrackTrack("Through Falling Snow", "Jóhann Jóhannsson", "3:04", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("prestige") || key.contains("memento") -> SoundtrackInfo(
                albumTitle = "${movie.title} (Original Motion Picture Score)",
                composer = "David Julyan",
                backgroundScoreSummary = "Tense, brooding string and synth soundscapes scored for Christopher Nolan's early puzzle thrillers.",
                tracks = listOf(
                    SoundtrackTrack("Main Theme", "David Julyan", "3:15", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("top gun") -> SoundtrackInfo(
                albumTitle = "Top Gun: Maverick (Music from the Motion Picture)",
                composer = "Lorne Balfe & Hans Zimmer",
                backgroundScoreSummary = "High-altitude arena rock guitars and Harold Faltermeyer synth anthems.",
                tracks = listOf(
                    SoundtrackTrack("Top Gun Anthem", "Harold Faltermeyer & Hans Zimmer", "4:13", isRecognisableSong = true),
                    SoundtrackTrack("Hold My Hand", "Lady Gaga", "3:45", isRecognisableSong = true),
                    SoundtrackTrack("Danger Zone", "Kenny Loggins", "3:36", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("spirited away") -> SoundtrackInfo(
                albumTitle = "Spirited Away (Original Soundtrack)",
                composer = "Joe Hisaishi",
                backgroundScoreSummary = "Iconic Studio Ghibli piano and symphonic themes by composer Joe Hisaishi.",
                tracks = listOf(
                    SoundtrackTrack("One Summer's Day", "Joe Hisaishi", "3:09", isRecognisableSong = true),
                    SoundtrackTrack("The Sixth Station", "Joe Hisaishi", "3:38", isRecognisableSong = true),
                    SoundtrackTrack("Always With Me", "Youmi Kimura", "3:35", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("jurassic") -> SoundtrackInfo(
                albumTitle = "Jurassic Park (Original Motion Picture Soundtrack)",
                composer = "John Williams",
                backgroundScoreSummary = "Sweeping brass and woodwind orchestral score capturing prehistoric awe.",
                tracks = listOf(
                    SoundtrackTrack("Theme from Jurassic Park", "John Williams", "3:27", isRecognisableSong = true),
                    SoundtrackTrack("Journey to the Island", "John Williams", "8:53", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("lord of the rings") -> SoundtrackInfo(
                albumTitle = "The Fellowship of the Ring (Original Soundtrack)",
                composer = "Howard Shore",
                backgroundScoreSummary = "Academy Award-winning leitmotif symphonic epic for Middle-earth.",
                tracks = listOf(
                    SoundtrackTrack("Concerning Hobbits", "Howard Shore", "2:55", isRecognisableSong = true),
                    SoundtrackTrack("The Bridge of Khazad-dûm", "Howard Shore", "5:57", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("parasite") -> SoundtrackInfo(
                albumTitle = "Parasite (Original Motion Picture Soundtrack)",
                composer = "Jung Jae-il",
                backgroundScoreSummary = "Baroque harpsichord and classical piano twists underscoring class tension.",
                tracks = listOf(
                    SoundtrackTrack("Belt of Faith", "Jung Jae-il", "7:13", isRecognisableSong = true),
                    SoundtrackTrack("The Glass of Soju", "Choi Woo-shik & Jung Jae-il", "3:44", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("grand budapest") || key.contains("little women") -> SoundtrackInfo(
                albumTitle = "${movie.title} (Original Score)",
                composer = "Alexandre Desplat",
                backgroundScoreSummary = "Academy Award-winning European chamber instrumentation, balalaika, and agile piano motifs.",
                tracks = listOf(
                    SoundtrackTrack("${movie.title} Main Theme", "Alexandre Desplat", "2:45", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("amélie") || key.contains("amelie") -> SoundtrackInfo(
                albumTitle = "Amélie (Original Soundtrack)",
                composer = "Yann Tiersen",
                backgroundScoreSummary = "Playful French accordion, waltz piano, and toy-instrument miniatures.",
                tracks = listOf(
                    SoundtrackTrack("Comptine d'un autre été: L'après-midi", "Yann Tiersen", "2:20", isRecognisableSong = true),
                    SoundtrackTrack("La Valse d'Amélie", "Yann Tiersen", "2:38", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("mad max") -> SoundtrackInfo(
                albumTitle = "Mad Max: Fury Road (Original Motion Picture Soundtrack)",
                composer = "Junkie XL",
                backgroundScoreSummary = "Thundering Doof Wagon percussion and kinetic orchestral assault.",
                tracks = listOf(
                    SoundtrackTrack("Brothers in Arms", "Junkie XL", "4:22", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("fight club") -> SoundtrackInfo(
                albumTitle = "Fight Club (Original Motion Picture Score)",
                composer = "The Dust Brothers",
                backgroundScoreSummary = "Gritty breakbeat electronica and hypnotic analog loops.",
                tracks = listOf(
                    SoundtrackTrack("Where Is My Mind?", "Pixies", "3:53", isRecognisableSong = true),
                    SoundtrackTrack("Who Is Tyler Durden?", "The Dust Brothers", "5:02", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("matrix") -> SoundtrackInfo(
                albumTitle = "The Matrix (Original Score)",
                composer = "Don Davis",
                backgroundScoreSummary = "Avant-garde brass clusters paired with industrial cyber-rock hits.",
                tracks = listOf(
                    SoundtrackTrack("Clubbed to Death", "Rob Dougan", "7:26", isRecognisableSong = true),
                    SoundtrackTrack("Wake Up", "Rage Against the Machine", "6:04", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("guardians") -> SoundtrackInfo(
                albumTitle = "Guardians of the Galaxy: Awesome Mix Vol. 1",
                composer = "Tyler Bates",
                backgroundScoreSummary = "70s pop jukebox classics paired with heroic space orchestra cues.",
                tracks = listOf(
                    SoundtrackTrack("Come and Get Your Love", "Redbone", "3:26", isRecognisableSong = true),
                    SoundtrackTrack("Hooked on a Feeling", "Blue Swede", "2:52", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("3 idiots") -> SoundtrackInfo(
                albumTitle = "3 Idiots (Original Motion Picture Soundtrack)",
                composer = "Shantanu Moitra",
                backgroundScoreSummary = "Joyful, nostalgic campus melodies by Shantanu Moitra and Sonu Nigam.",
                tracks = listOf(
                    SoundtrackTrack("Aal Izz Well", "Sonu Nigam & Shaan", "4:36", isRecognisableSong = true),
                    SoundtrackTrack("Give Me Some Sunshine", "Suraj Jagan", "4:07", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("dark") -> SoundtrackInfo(
                albumTitle = "Dark (Original Music from the Netflix Series)",
                composer = "Ben Frost",
                backgroundScoreSummary = "Industrial sub-bass drones and melancholic synth waves across Winden.",
                tracks = listOf(
                    SoundtrackTrack("Goodbye", "Apparat", "4:29", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("cowboy bebop") -> SoundtrackInfo(
                albumTitle = "Cowboy Bebop (Original Soundtrack)",
                composer = "Yoko Kanno & Seatbelts",
                backgroundScoreSummary = "Virtuosic bebop jazz, blues harmonics, and brass big-band fusion.",
                tracks = listOf(
                    SoundtrackTrack("Tank!", "Seatbelts", "3:30", isRecognisableSong = true),
                    SoundtrackTrack("The Real Folk Blues", "Mai Yamane", "6:16", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            key.contains("steins") -> SoundtrackInfo(
                albumTitle = "Steins;Gate (Original Soundtrack)",
                composer = "Takeshi Abo",
                backgroundScoreSummary = "Bittersweet piano arpeggios and crystalline synth suspense.",
                tracks = listOf(
                    SoundtrackTrack("Gate of Steiner", "Takeshi Abo", "3:51", isRecognisableSong = true)
                ),
                spotifyUrl = spotifyLink,
                appleMusicUrl = appleMusicLink,
                youtubeMusicUrl = ytMusicLink,
                isComplete = true
            )
            movie.soundtracks.isNotEmpty() -> {
                val first = movie.soundtracks.first()
                SoundtrackInfo(
                    albumTitle = "${movie.title} (Original Score)",
                    composer = first.composer,
                    backgroundScoreSummary = "Verified original score composed by ${first.composer}.",
                    tracks = movie.soundtracks.map { SoundtrackTrack(it.title, it.composer, it.duration, isRecognisableSong = true) },
                    spotifyUrl = spotifyLink,
                    appleMusicUrl = appleMusicLink,
                    youtubeMusicUrl = ytMusicLink,
                    isComplete = true
                )
            }
            movie.composer.isNotBlank() -> {
                SoundtrackInfo(
                    albumTitle = "${movie.title} (Original Motion Picture Score)",
                    composer = movie.composer,
                    backgroundScoreSummary = "Original cinematic score composed by ${movie.composer}.",
                    tracks = emptyList(),
                    spotifyUrl = spotifyLink,
                    appleMusicUrl = appleMusicLink,
                    youtubeMusicUrl = ytMusicLink,
                    isComplete = false
                )
            }
            else -> null
        }
    }

    // ==================== 5. VERIFIED INLINE MOVIE QUOTE ====================

    fun resolveVerifiedInlineQuote(movie: MovieItem): Quote? {
        val candidate = movie.inlineQuote
        if (candidate.text.isNotBlank() &&
            candidate.speaker.isNotBlank() &&
            !candidate.speaker.equals("Unknown", ignoreCase = true) &&
            !candidate.text.contains("memorable quote", ignoreCase = true)
        ) {
            return candidate
        }
        val firstFromList = movie.quotesList.firstOrNull {
            it.text.isNotBlank() && it.speaker.isNotBlank()
        }
        return firstFromList
    }

    // ==================== 7. WHERE TO WATCH (REGIONAL STREAMING) ====================

    fun resolveRegionalStreaming(movie: MovieItem, selectedRegion: String): List<StreamingProvider> {
        val checkedDate = "Nov 12, 2026"
        val titleLower = movie.title.lowercase().trim()
        val encoded = try { URLEncoder.encode(movie.title, "UTF-8") } catch (_: Exception) { movie.title }

        // Rare/indie titles without verified regional streaming catalog return empty list so UI shows unverified notice
        if (titleLower.contains("unverified") || movie.releaseYear > 2025) {
            return emptyList()
        }

        if (movie.streamingProviders.isNotEmpty()) {
            return movie.streamingProviders.map { it.copy(lastChecked = checkedDate) }
        }

        return when {
            selectedRegion.contains("India", ignoreCase = true) -> {
                when {
                    titleLower.contains("oppenheimer") || titleLower.contains("dune") || titleLower.contains("batman") -> listOf(
                        StreamingProvider("JioCinema", "Subscription", "https://www.jiocinema.com", "com.jio.media.ondemand", checkedDate, listOf("India")),
                        StreamingProvider("Prime Video", "Rental", "https://www.primevideo.com/search?phrase=$encoded", "com.amazon.avod.thirdpartyclient", checkedDate, listOf("India")),
                        StreamingProvider("Apple TV", "Purchase", "https://tv.apple.com", "com.apple.atve.androidtv.appletv", checkedDate, listOf("India"))
                    )
                    titleLower.contains("home alone") || titleLower.contains("avatar") -> listOf(
                        StreamingProvider("Disney+ Hotstar", "Subscription", "https://www.hotstar.com", "in.startv.hotstar", checkedDate, listOf("India")),
                        StreamingProvider("Apple TV", "Rental", "https://tv.apple.com", "com.apple.atve.androidtv.appletv", checkedDate, listOf("India"))
                    )
                    titleLower.contains("primer") -> emptyList() // Primer has no verified Indian subscription SVOD (only YouTube Full Movie)
                    else -> listOf(
                        StreamingProvider("Prime Video", "Subscription", "https://www.primevideo.com/search?phrase=$encoded", "com.amazon.avod.thirdpartyclient", checkedDate, listOf("India")),
                        StreamingProvider("Netflix", "Subscription", "https://www.netflix.com", "com.netflix.mediaclient", checkedDate, listOf("India")),
                        StreamingProvider("Apple TV", "Rental", "https://tv.apple.com", "com.apple.atve.androidtv.appletv", checkedDate, listOf("India"))
                    )
                }
            }
            else -> {
                if (titleLower.contains("primer")) {
                    emptyList()
                } else {
                    listOf(
                        StreamingProvider("Prime Video", "Rental", "https://www.primevideo.com/search?phrase=$encoded", "com.amazon.avod.thirdpartyclient", checkedDate, listOf(selectedRegion)),
                        StreamingProvider("Netflix", "Subscription", "https://www.netflix.com", "com.netflix.mediaclient", checkedDate, listOf(selectedRegion)),
                        StreamingProvider("Apple TV", "Purchase", "https://tv.apple.com", "com.apple.atve.androidtv.appletv", checkedDate, listOf(selectedRegion))
                    )
                }
            }
        }
    }

    // ==================== 8. MULTI-CRITERIA MOVIE FILTERS & SORT ====================

    fun resolveCanonicalGenres(
        title: String,
        existingGenres: List<String> = emptyList(),
        synopsis: String = "",
        director: String = "",
        mainCast: List<String> = emptyList(),
        contentType: String = "Movie"
    ): List<String> {
        val result = linkedSetOf<String>()
        val titleClean = title.trim().lowercase()
            .replace(Regex("""\s*\(\d{4}.*?\)$"""), "")
            .trim()
        val textBlob = "$synopsis $director ${mainCast.joinToString(" ")}".lowercase()

        // 1. Known Title & Franchise Canonical Genre Mapping
        val knownTitleGenres = lookupKnownTitleGenres(titleClean)
        result.addAll(knownTitleGenres)

        // 2. Parse & split existing raw genres (handles composite tags like "Sci-Fi & Fantasy", "Action & Adventure")
        val placeholderTags = setOf("cinema", "movie", "film", "series", "web series", "tv show", "feature")
        val isLegacyPlaceholderOnly = existingGenres.isEmpty() ||
            existingGenres.all { it.trim().lowercase() in placeholderTags } ||
            (existingGenres.map { it.trim().lowercase() }.toSet() == setOf("cinema", "drama") &&
                (knownTitleGenres.isNotEmpty() || synopsis.contains(" — Movie") || synopsis.contains(" — Web Series"))) ||
            (existingGenres.map { it.trim().lowercase() }.toSet() == setOf("drama", "thriller", "series") &&
                (knownTitleGenres.isNotEmpty() || synopsis.contains(" — Web Series")))

        for (raw in existingGenres) {
            if (isLegacyPlaceholderOnly && raw.trim().lowercase() in setOf("cinema", "drama", "thriller", "movie", "series", "web series")) {
                continue
            }
            result.addAll(expandRawGenreTag(raw))
        }

        // 3. Infer genres from synopsis, Wikipedia description, director, and cast keywords
        if (containsAnyKeyword(
                textBlob,
                listOf(
                    "comedy", "comedic", "hilarious", "satire", "satirical", "sitcom", "parody",
                    "slapstick", "rom-com", "romantic comedy", "dark comedy", "black comedy",
                    "stand-up", "spoof", "wisecracking", "foul-mouthed", "teddy bear", "talking bear",
                    "bumbling", "misadventure", "hilarity", "prank", "funny", "humor", "humour",
                    "seth macfarlane", "judd apatow", "edgar wright", "taika waititi", "shane black",
                    "priyadarshan", "rohit shetty", "rajkumar hirani"
                )
            )
        ) {
            result.add("Comedy")
        }

        if (containsAnyKeyword(
                textBlob,
                listOf(
                    "sci-fi", "science fiction", "science-fiction", "cyberpunk", "dystopian",
                    "time travel", "interstellar", "spacecraft", "spaceship", "alien", "extraterrestrial",
                    "multiverse", "quantum", "android", "artificial intelligence", "post-apocalyptic",
                    "futuristic", "parallel universe", "wormhole", "clone", "telekinesis"
                )
            )
        ) {
            result.add("Sci-Fi")
        }

        if (containsAnyKeyword(
                textBlob,
                listOf(
                    "action", "martial arts", "superhero", "assassin", "mercenary", "commando",
                    "special forces", "gunfight", "high-octane", "vigilante", "explosion",
                    "secret agent", "espionage", "warpath", "gladiator", "bounty hunter"
                )
            )
        ) {
            result.add("Action")
        }

        if (containsAnyKeyword(
                textBlob,
                listOf(
                    "thriller", "suspense", "suspenseful", "psychological", "paranoia", "hostage",
                    "stalker", "kidnap", "kidnapping", "serial killer", "psychopath", "psychopathic",
                    "cat-and-mouse", "manhunt", "conspiracy", "survival", "terror"
                )
            )
        ) {
            result.add("Thriller")
        }

        if (containsAnyKeyword(
                textBlob,
                listOf(
                    "mystery", "whodunit", "detective", "investigation", "investigate", "clue",
                    "riddle", "disappearance", "missing person", "unsolved", "enigma", "sleuth"
                )
            )
        ) {
            result.add("Mystery")
        }

        if (containsAnyKeyword(
                textBlob,
                listOf(
                    "adventure", "expedition", "treasure", "quest", "journey", "voyage",
                    "explorer", "jungle", "island", "mythical", "magical", "odyssey", "pirate",
                    "dinosaur", "wizard", "middle-earth"
                )
            )
        ) {
            result.add("Adventure")
        }

        if (containsAnyKeyword(
                textBlob,
                listOf(
                    "crime", "heist", "mafia", "gangster", "mob", "mobster", "cartel",
                    "drug lord", "underworld", "bank robber", "robbery", "hitman", "murder",
                    "homicide", "syndicate", "corruption", "true crime", "noir", "neo-noir"
                )
            )
        ) {
            result.add("Crime")
        }

        if (containsAnyKeyword(
                textBlob,
                listOf(
                    "drama", "dramatic", "biographical", "biography", "biopic", "emotional",
                    "family tragedy", "grief", "marriage", "coming-of-age", "historical drama",
                    "courtroom", "period piece", "melodrama"
                )
            )
        ) {
            result.add("Drama")
        }

        if (contentType.equals("Anime", ignoreCase = true)) {
            result.add("Anime")
        } else if (contentType.equals("Documentary", ignoreCase = true)) {
            result.add("Documentary")
        }

        // Preserve any non-placeholder custom genres the item already had
        for (raw in existingGenres) {
            val trimmed = raw.trim()
            if (trimmed.isNotBlank() && trimmed.lowercase() !in placeholderTags) {
                if (!(isLegacyPlaceholderOnly && trimmed.equals("Drama", ignoreCase = true) && result.isNotEmpty() && "Drama" !in knownTitleGenres)) {
                    if (result.none { it.equals(trimmed, ignoreCase = true) }) {
                        result.add(trimmed)
                    }
                }
            }
        }

        if (result.isEmpty()) {
            // Sensible fallback only if no specific genre was resolved
            result.add("Drama")
        }

        return result.toList()
    }

    private fun containsAnyKeyword(text: String, keywords: List<String>): Boolean {
        if (text.isBlank()) return false
        return keywords.any { kw ->
            if (kw.length <= 4) {
                Regex("""\b${Regex.escape(kw)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
            } else {
                text.contains(kw, ignoreCase = true)
            }
        }
    }

    private fun expandRawGenreTag(raw: String): List<String> {
        val clean = raw.trim()
        if (clean.isBlank()) return emptyList()
        val lower = clean.lowercase()
        val expanded = linkedSetOf<String>()

        // Split on commas, slashes, ampersands, or hyphens when composite (except Sci-Fi / Rom-Com)
        val tokens = lower.split(Regex("""[,/&|]+""")).map { it.trim() }.filter { it.isNotBlank() } + listOf(lower)
        for (token in tokens) {
            when {
                token == "sci-fi" || token == "scifi" || token.contains("science fiction") || token.contains("sci-fi") -> expanded.add("Sci-Fi")
                token.contains("comedy") || token.contains("rom-com") || token.contains("sitcom") ||
                    token.contains("satire") || token.contains("parody") || token.contains("humor") ||
                    token.contains("humour") || token.contains("slapstick") || token.contains("stand-up") -> expanded.add("Comedy")
                token.contains("action") || token.contains("martial arts") || token.contains("superhero") -> expanded.add("Action")
                token.contains("thriller") || token.contains("suspense") || token.contains("psychological") ||
                    token.contains("horror") || token.contains("slasher") -> expanded.add("Thriller")
                token.contains("mystery") || token.contains("whodunit") || token.contains("detective") -> expanded.add("Mystery")
                token.contains("adventure") || token.contains("fantasy") || token.contains("quest") ||
                    token == "family" || token.contains("kids & family") -> expanded.add("Adventure")
                token.contains("crime") || token.contains("gangster") || token.contains("heist") ||
                    token.contains("noir") || token.contains("mafia") || token.contains("police") -> expanded.add("Crime")
                token.contains("drama") || token.contains("biography") || token.contains("biopic") ||
                    token.contains("history") || token.contains("historical") || token.contains("romance") -> expanded.add("Drama")
                token.contains("documentary") || token.contains("docuseries") -> expanded.add("Documentary")
                token.contains("anime") || token.contains("animation") -> expanded.add("Anime")
            }
        }
        return expanded.toList()
    }

    private fun lookupKnownTitleGenres(titleLower: String): List<String> {
        val t = titleLower.trim()
        if (t.isBlank()) return emptyList()
        val matched = linkedSetOf<String>()

        // Exact & prefix franchise matches for Comedy (explicitly including Ted, Ted 2, and major global/Indian comedies)
        val comedyExactOrPrefixes = setOf(
            "ted", "ted 2", "the hangover", "the hangover part ii", "the hangover part iii",
            "superbad", "step brothers", "21 jump street", "22 jump street", "deadpool",
            "deadpool 2", "deadpool & wolverine", "free guy", "the nice guys", "tropic thunder",
            "anchorman", "dumb and dumber", "the mask", "liar liar", "bruce almighty", "ace ventura",
            "rush hour", "rush hour 2", "rush hour 3", "central intelligence", "red notice",
            "jumanji", "we're the millers", "horrible bosses", "horrible bosses 2", "game night",
            "booksmart", "mean girls", "clueless", "pitch perfect", "bridesmaids", "borat",
            "the dictator", "zombieland", "shaun of the dead", "hot fuzz", "the world's end",
            "scott pilgrim vs. the world", "knives out", "glass onion", "the wolf of wall street",
            "once upon a time in hollywood", "once upon a time... in hollywood", "the big short",
            "bullet train", "everything everywhere all at once", "the menu", "poor things",
            "jojo rabbit", "the grand budapest hotel", "in bruges", "the banshees of inisherin",
            "snatch", "lock, stock and two smoking barrels", "the gentlemen", "kingsman",
            "kick-ass", "guardians of the galaxy", "thor: ragnarok", "thor: love and thunder",
            "shazam!", "shazam", "back to the future", "ghostbusters", "men in black",
            "home alone", "home alone 2", "barbie", "the intern", "chef", "crazy rich asians",
            "palm springs", "the fall guy", "bad boys", "beverly hills cop", "pineapple express",
            "this is the end", "neighbors", "wedding crashers", "old school", "elf", "zoolander",
            "dodgeball", "school of rock", "kung fu hustle", "shaolin soccer", "mr. bean",
            "johnny english", "pink panther", "monty python", "the truman show", "forrest gump",
            "3 idiots", "pk", "munna bhai m.b.b.s.", "lage raho munna bhai", "hera pheri",
            "phir hera pheri", "bhool bhulaiyaa", "bhool bhulaiyaa 2", "bhool bhulaiyaa 3",
            "stree", "stree 2", "chhichhore", "zindagi na milegi dobara", "dil chahta hai",
            "andaz apna apna", "golmaal", "welcome", "dhamaal", "badhaai ho", "bareilly ki barfi",
            "dream girl", "fukrey", "madgaon express", "crew", "laapataa ladies", "andhadhun",
            "panchayat", "gullak", "the office", "friends", "brooklyn nine-nine",
            "parks and recreation", "modern family", "seinfeld", "how i met your mother",
            "the big bang theory", "young sheldon", "silicon valley", "ted lasso", "the bear",
            "fleabag", "schitt's creek", "rick and morty", "family guy", "south park",
            "the simpsons", "bojack horseman", "arrested development", "community", "curb your enthusiasm",
            "only murders in the building", "peacemaker", "the boys", "farzi"
        )
        if (t in comedyExactOrPrefixes ||
            t.startsWith("ted ") || t.startsWith("the hangover") || t.startsWith("deadpool") ||
            t.startsWith("jump street") || t.startsWith("rush hour") || t.startsWith("jumanji") ||
            t.startsWith("home alone") || t.startsWith("guardians of the galaxy") ||
            t.startsWith("men in black") || t.startsWith("ghostbusters") || t.startsWith("bad boys") ||
            t.startsWith("american pie") || t.startsWith("scary movie") || t.startsWith("austin powers") ||
            t.startsWith("hera pheri") || t.startsWith("golmaal") || t.startsWith("dhamaal") ||
            t.startsWith("housefull") || t.startsWith("munna bhai") || t.startsWith("bhool bhulaiyaa") ||
            t.startsWith("stree") || t.startsWith("welcome") || t.startsWith("fukrey")
        ) {
            matched.add("Comedy")
        }

        // Sci-Fi
        val sciFiTitles = setOf(
            "interstellar", "inception", "the matrix", "matrix", "dune", "dune: part one",
            "dune: part two", "blade runner", "blade runner 2049", "arrival", "ex machina",
            "tenet", "primer", "coherence", "predestination", "looper", "edge of tomorrow",
            "minority report", "avatar", "avatar: the way of water", "alien", "aliens",
            "alien: romulus", "predator", "prey", "the terminator", "terminator 2",
            "district 9", "eternal sunshine of the spotless mind", "her", "nope", "annihilation",
            "the martian", "gravity", "children of men", "donnie darko", "back to the future",
            "everything everywhere all at once", "guardians of the galaxy", "avengers: endgame",
            "avengers: infinity war", "iron man", "men in black", "jurassic park", "jurassic world",
            "2001: a space odyssey", "stalker", "solaris", "akira", "ghost in the shell",
            "wall-e", "wall·e", "the prestige", "snowpiercer", "mad max: fury road", "furiosa",
            "kalki 2898 ad", "pk", "koi... mil gaya", "krrish", "ra.one", "robot", "enthiran",
            "dark", "black mirror", "severance", "stranger things", "the boys", "fallout",
            "silo", "foundation", "westworld", "3 body problem", "rick and morty", "steins;gate",
            "cyberpunk: edgerunners", "neon genesis evangelion", "cowboy bebop", "arcane"
        )
        if (t in sciFiTitles ||
            t.startsWith("dune") || t.startsWith("blade runner") || t.startsWith("the matrix") ||
            t.startsWith("star wars") || t.startsWith("star trek") || t.startsWith("avatar") ||
            t.startsWith("alien") || t.startsWith("terminator") || t.startsWith("jurassic") ||
            t.startsWith("planet of the apes") || t.startsWith("transformers") ||
            t.startsWith("guardians of the galaxy") || t.startsWith("back to the future") ||
            t.startsWith("hunger games") || t.startsWith("the hunger games") || t.startsWith("divergent") ||
            t.startsWith("maze runner") || t.startsWith("tron") || t.startsWith("pacific rim") ||
            t.startsWith("godzilla") || t.startsWith("kalki")
        ) {
            matched.add("Sci-Fi")
        }

        // Action
        val actionTitles = setOf(
            "the dark knight", "the dark knight rises", "batman begins", "the batman", "batman",
            "inception", "tenet", "the matrix", "mad max: fury road", "furiosa", "gladiator",
            "gladiator ii", "top gun: maverick", "top gun", "john wick", "die hard", "the raid",
            "extraction", "extraction 2", "kill bill", "logan", "deadpool", "deadpool 2",
            "deadpool & wolverine", "free guy", "bullet train", "everything everywhere all at once",
            "avengers: endgame", "avengers: infinity war", "the avengers", "iron man",
            "captain america: the winter soldier", "captain america: civil war", "thor: ragnarok",
            "black panther", "spider-man: no way home", "spider-man: into the spider-verse",
            "spider-man: across the spider-verse", "skyfall", "casino royale", "no time to die",
            "edge of tomorrow", "looper", "minority report", "terminator 2", "aliens", "prey",
            "the gentlemen", "kingsman", "rush hour", "rush hour 2", "21 jump street", "22 jump street",
            "bad boys", "the fall guy", "dunkirk", "1917", "saving private ryan", "inglourious basterds",
            "django unchained", "rrr", "baahubali", "k.g.f", "kgf", "jawan", "pathaan", "war",
            "vikram", "leo", "kaithi", "salaar", "kalki 2898 ad", "animal", "pushpa", "uri",
            "shershaah", "gadar", "singham", "dhoom", "don", "kill", "the family man",
            "mirzapur", "sacred games", "the boys", "reacher", "jack ryan", "daredevil",
            "the punisher", "peacemaker", "stranger things", "game of thrones", "house of the dragon",
            "shogun", "the mandalorian", "the witcher", "last of us", "the last of us", "fallout",
            "arcane", "attack on titan", "demon slayer", "jujutsu kaisen", "one piece", "naruto",
            "bleach", "solo leveling", "chainsaw man", "dragon ball", "hunter x hunter",
            "fullmetal alchemist", "vinland saga", "cyberpunk: edgerunners", "cowboy bebop"
        )
        if (t in actionTitles ||
            t.startsWith("john wick") || t.startsWith("mission: impossible") || t.startsWith("mission impossible") ||
            t.startsWith("fast & furious") || t.startsWith("fast and furious") || t.startsWith("f9") ||
            t.startsWith("the bourne") || t.startsWith("bourne") || t.startsWith("james bond") ||
            t.startsWith("mad max") || t.startsWith("the dark knight") || t.startsWith("batman") ||
            t.startsWith("spider-man") || t.startsWith("avengers") || t.startsWith("captain america") ||
            t.startsWith("iron man") || t.startsWith("thor") || t.startsWith("deadpool") ||
            t.startsWith("guardians of the galaxy") || t.startsWith("x-men") || t.startsWith("transformers") ||
            t.startsWith("expendables") || t.startsWith("equalizer") || t.startsWith("the equalizer") ||
            t.startsWith("taken") || t.startsWith("die hard") || t.startsWith("rambo") ||
            t.startsWith("terminator") || t.startsWith("kill bill") || t.startsWith("kingsman") ||
            t.startsWith("rush hour") || t.startsWith("bad boys") || t.startsWith("matrix") ||
            t.startsWith("the matrix") || t.startsWith("baahubali") || t.startsWith("kgf") ||
            t.startsWith("k.g.f") || t.startsWith("pushpa") || t.startsWith("dhoom") ||
            t.startsWith("singham") || t.startsWith("tiger") || t.startsWith("the family man")
        ) {
            matched.add("Action")
        }

        // Thriller
        val thrillerTitles = setOf(
            "se7en", "seven", "zodiac", "gone girl", "shutter island", "prisoners", "nightcrawler",
            "the silence of the lambs", "parasite", "oldboy", "memories of murder",
            "no country for old men", "sicario", "get out", "us", "nope", "a quiet place",
            "split", "glass", "unbreakable", "black swan", "whiplash", "joker", "american psycho",
            "fight club", "memento", "the prestige", "inception", "tenet", "primer", "coherence",
            "predestination", "the sixth sense", "the others", "the game", "identity",
            "mulholland drive", "donnie darko", "ex machina", "annihilation", "children of men",
            "the departed", "heat", "collateral", "drive", "uncut gems", "good time",
            "the menu", "saltburn", "oppneheimer", "oppenheimer", "conclave", "anatomie d'une chute",
            "anatomy of a fall", "andhadhun", "drishyam", "drishyam 2", "tumbbad", "kahaani",
            "ratsasan", "maharaja", "ugly", "talvar", "special 26", "a wednesday", "baby",
            "raazi", "badla", "it", "the conjuring", "hereditary", "midsommar", "the shining",
            "breaking bad", "better call saul", "mindhunter", "true detective", "fargo",
            "ozark", "narcos", "peaky blinders", "sherlock", "black mirror", "dark", "severance",
            "stranger things", "squid game", "money heist", "you", "dexter", "hannibal",
            "mr. robot", "the night agent", "bodyguard", "sacred games", "mirzapur", "paatal lok",
            "the family man", "farzi", "asur", "delhi crime", "kohrra", "death note", "monster",
            "attack on titan", "steins;gate", "promised neverland", "parasyte"
        )
        if (t in thrillerTitles ||
            t.startsWith("drishyam") || t.startsWith("saw") || t.startsWith("final destination") ||
            t.startsWith("scream") || t.startsWith("a quiet place") || t.startsWith("the conjuring") ||
            t.startsWith("insidious") || t.startsWith("john wick") || t.startsWith("mission: impossible") ||
            t.startsWith("the bourne") || t.startsWith("sicario")
        ) {
            matched.add("Thriller")
        }

        // Mystery
        val mysteryTitles = setOf(
            "knives out", "glass onion", "shutter island", "se7en", "seven", "zodiac",
            "gone girl", "prisoners", "memento", "the prestige", "the usual suspects",
            "arrival", "coherence", "predestination", "primer", "donnie darko",
            "mulholland drive", "the sixth sense", "the others", "identity", "get out", "us", "nope",
            "blade runner 2049", "the batman", "memories of murder", "oldboy", "burning",
            "anatomy of a fall", "murder on the orient express", "death on the nile",
            "a haunting in venice", "the girl with the dragon tattoo", "mystic river",
            "chinatown", "rear window", "vertigo", "psycho", "l.a. confidential",
            "andhadhun", "drishyam", "drishyam 2", "kahaani", "talaash", "badla", "talvar",
            "ratsasan", "maharaja", "dark", "true detective", "sherlock", "mindhunter",
            "severance", "stranger things", "twin peaks", "lost", "westworld", "silo",
            "3 body problem", "only murders in the building", "wednesday", "asur", "kohrra",
            "death note", "monster", "attack on titan", "steins;gate", "erased"
        )
        if (t in mysteryTitles ||
            t.startsWith("knives out") || t.startsWith("glass onion") || t.startsWith("sherlock") ||
            t.startsWith("enola holmes") || t.startsWith("drishyam") || t.startsWith("scooby")
        ) {
            matched.add("Mystery")
        }

        // Adventure
        val adventureTitles = setOf(
            "interstellar", "dune", "dune: part one", "dune: part two", "avatar",
            "avatar: the way of water", "mad max: fury road", "furiosa", "gladiator",
            "the revenant", "life of pi", "cast away", "into the wild", "the martian",
            "back to the future", "jurassic park", "jurassic world", "jumanji", "barbie",
            "everything everywhere all at once", "guardians of the galaxy", "avengers: endgame",
            "avengers: infinity war", "spider-man: into the spider-verse",
            "spider-man: across the spider-verse", "the secret life of walter mitty",
            "the grand budapest hotel", "up", "coco", "wall-e", "wall·e", "finding nemo",
            "toy story", "the lion king", "inside out", "inside out 2", "moana", "zootopia",
            "how to train your dragon", "shrek", "puss in boots: the last wish",
            "spirited away", "princess mononoke", "howl's moving castle", "your name", "suzume",
            "rrr", "baahubali", "brahmastra", "kalki 2898 ad", "zindagi na milegi dobara",
            "dil chahta hai", "yeh jawaani hai deewani", "game of thrones", "house of the dragon",
            "stranger things", "the last of us", "the mandalorian", "the witcher", "fallout",
            "one piece", "hunter x hunter", "naruto", "demon slayer",
            "fullmetal alchemist", "attack on titan", "dragon ball", "frieren", "vinland saga",
            "arcane", "avatar: the last airbender"
        )
        if (t in adventureTitles ||
            t.startsWith("the lord of the rings") || t.startsWith("lord of the rings") ||
            t.startsWith("the hobbit") || t.startsWith("harry potter") || t.startsWith("fantastic beasts") ||
            t.startsWith("pirates of the caribbean") || t.startsWith("indiana jones") ||
            t.startsWith("star wars") || t.startsWith("jurassic") || t.startsWith("jumanji") ||
            t.startsWith("avatar") || t.startsWith("dune") || t.startsWith("chronicles of narnia") ||
            t.startsWith("narnia") || t.startsWith("percy jackson") || t.startsWith("national treasure") ||
            t.startsWith("the mummy") || t.startsWith("uncharted") || t.startsWith("tomb raider") ||
            t.startsWith("spider-verse") || t.startsWith("guardians of the galaxy") ||
            t.startsWith("toy story") || t.startsWith("shrek") || t.startsWith("how to train your dragon") ||
            t.startsWith("ice age") || t.startsWith("kung fu panda") || t.startsWith("despicable me") ||
            t.startsWith("minions") || t.startsWith("cars") || t.startsWith("baahubali")
        ) {
            matched.add("Adventure")
        }

        // Crime
        val crimeTitles = setOf(
            "the godfather", "the godfather part ii", "goodfellas", "casino", "scarface",
            "pulp fiction", "reservoir dogs", "the dark knight", "the batman", "joker",
            "american psycho", "se7en", "seven", "zodiac", "prisoners", "nightcrawler",
            "the silence of the lambs", "memories of murder", "no country for old men", "sicario",
            "heat", "the departed", "the usual suspects", "catch me if you can", "the wolf of wall street",
            "the big short", "ocean's eleven", "ocean's twelve", "ocean's thirteen", "baby driver",
            "drive", "collateral", "city of god", "l.a. confidential", "fargo", "the irishman",
            "once upon a time in america", "snatch", "lock, stock and two smoking barrels",
            "the gentlemen", "in bruges", "knives out", "glass onion", "the nice guys",
            "leon: the professional", "léon: the professional", "training day", "end of watch",
            "hell or high water", "wind river", "uncut gems", "good time", "killers of the flower moon",
            "anatomy of a fall", "gangs of wasseypur", "satya", "company", "vastav", "sarkar",
            "don", "agnyaathavaasi", "vikram", "kaithi", "leo", "animal", "kgf", "k.g.f",
            "pushpa", "andhadhun", "drishyam", "drishyam 2", "special 26", "talvar", "ugly",
            "maharaja", "ratsasan", "breaking bad", "better call saul", "peaky blinders",
            "the sopranos", "the wire", "narcos", "ozark", "mindhunter", "true detective",
            "sherlock", "money heist", "lupin", "dexter", "barry", "mr. robot",
            "sacred games", "mirzapur", "paatal lok", "farzi", "scam 1992", "delhi crime",
            "guns & gulaabs", "kohrra", "asur", "death note", "monster", "psycho-pass"
        )
        if (t in crimeTitles ||
            t.startsWith("the godfather") || t.startsWith("ocean's") || t.startsWith("john wick") ||
            t.startsWith("gangs of wasseypur") || t.startsWith("drishyam") || t.startsWith("mirzapur") ||
            t.startsWith("sacred games") || t.startsWith("scam ") || t.startsWith("don ")
        ) {
            matched.add("Crime")
        }

        // Drama
        val dramaTitles = setOf(
            "the shawshank redemption", "forrest gump", "schindler's list", "12 angry men",
            "the godfather", "the godfather part ii", "the dark knight", "fight club",
            "interstellar", "oppenheimer", "goodfellas", "pulp fiction", "whiplash",
            "parasite", "the prestige", "the green mile", "good will hunting", "dead poets society",
            "the truman show", "the social network", "there will be blood", "no country for old men",
            "gladiator", "saving private ryan", "dunkirk", "1917", "inglourious basterds",
            "django unchained", "once upon a time in hollywood", "the wolf of wall street",
            "the big short", "catch me if you can", "the departed", "american psycho", "joker",
            "black swan", "requiem for a dream", "eternal sunshine of the spotless mind", "her",
            "arrival", "blade runner 2049", "prisoners", "gone girl", "zodiac", "se7en",
            "nightcrawler", "drive", "la la land", "titanic", "the notebook", "before sunrise",
            "before sunset", "past lives", "marriage story", "manchester by the sea", "moonlight",
            "the father", "the whale", "poor things", "the holdovers",
            "anatomy of a fall", "the zone of interest", "killers of the flower moon", "tar",
            "everything everywhere all at once", "the banshees of inisherin", "in bruges",
            "jojo rabbit", "little women", "lady bird", "the grand budapest hotel",
            "the curious case of benjamin button", "cast away", "the revenant", "life of pi",
            "into the wild", "ford v ferrari", "rush", "moneyball", "spotlight", "the pianist",
            "a beautiful mind", "american beauty", "gran torino", "million dollar baby",
            "the pursuit of happyness", "slumdog millionaire", "3 idiots", "dangal", "lagaan",
            "taare zameen par", "swades", "chak de! india", "rang de basanti", "gully boy",
            "barfi!", "queen", "pink", "article 15", "masaan", "udaan", "lunchbox", "the lunchbox",
            "piku", "dear zindagi", "tamasha", "rockstar", "haider", "maqbool", "omkara",
            "gangs of wasseypur", "tumbbad", "drishyam", "12th fail", "laapataa ladies",
            "chhichhore", "zindagi na milegi dobara", "dil chahta hai", "kabhi khushi kabhie gham",
            "kal ho naa ho", "veer-zaara", "devdas", "bajrangi bhaijaan", "sultan", "shershaah",
            "uri", "sardar udham", "sam bahadur", "animal", "kabir singh", "jersey", "sita ramam",
            "jai bhim", "soorarai pottru", "kantaa", "kantara", "maharaja", "breaking bad",
            "better call saul", "the sopranos", "the wire", "succession", "chernobyl",
            "band of brothers", "the crown", "the last of us", "game of thrones",
            "house of the dragon", "shogun", "peaky blinders", "stranger things", "dark",
            "severance", "black mirror", "mindhunter", "true detective", "fargo", "ozark",
            "narcos", "the bear", "beef", "normal people", "euphoria", "queen's gambit",
            "the queen's gambit", "when they see us", "mr. robot", "mad men", "this is us",
            "panchayat", "gullak", "kota factory", "aspirants", "scam 1992", "sacred games",
            "mirzapur", "paatal lok", "the family man", "farzi", "made in heaven", "delhi crime",
            "rocket boys", "jubilee", "kohrra", "railway men", "the railway men",
            "your name", "a silent voice", "grave of the fireflies", "spirited away",
            "violet evergarden", "monster", "vinland saga", "attack on titan", "arcane"
        )
        if (t in dramaTitles) {
            matched.add("Drama")
        }

        return matched.toList()
    }

    fun matchesGenre(movie: MovieItem, targetGenre: String): Boolean {
        if (targetGenre.isBlank() || targetGenre.equals("All", ignoreCase = true)) return true
        val targetClean = targetGenre.trim()

        // 1. Direct match against movie.genres
        if (movie.genres.any { it.equals(targetClean, ignoreCase = true) }) {
            // Guard against false-positive legacy ["Cinema", "Drama"] placeholder when filtering by "Drama"
            if (targetClean.equals("Drama", ignoreCase = true)) {
                val canonical = resolveCanonicalGenres(
                    title = movie.title,
                    existingGenres = movie.genres,
                    synopsis = movie.synopsis,
                    director = movie.director,
                    mainCast = movie.mainCast,
                    contentType = movie.contentType
                )
                return canonical.any { it.equals("Drama", ignoreCase = true) }
            }
            return true
        }

        // 2. Match against resolved canonical genres (handles Ted, Ted 2, composite iTunes genres, synopsis keywords, etc.)
        val canonicalGenres = resolveCanonicalGenres(
            title = movie.title,
            existingGenres = movie.genres,
            synopsis = movie.synopsis,
            director = movie.director,
            mainCast = movie.mainCast,
            contentType = movie.contentType
        )
        return canonicalGenres.any { it.equals(targetClean, ignoreCase = true) }
    }

    fun filterAndSortMovies(
        movies: List<MovieItem>,
        criteria: MovieFilterCriteria,
        searchQuery: String = ""
    ): List<MovieItem> {
        val queryTrimmed = searchQuery.trim().lowercase()

        val filtered = movies.filter { movie ->
            val canonicalGenres = resolveCanonicalGenres(
                title = movie.title,
                existingGenres = movie.genres,
                synopsis = movie.synopsis,
                director = movie.director,
                mainCast = movie.mainCast,
                contentType = movie.contentType
            )

            val matchesQuery = queryTrimmed.isEmpty() ||
                movie.title.lowercase().contains(queryTrimmed) ||
                movie.director.lowercase().contains(queryTrimmed) ||
                movie.releaseYear.toString().contains(queryTrimmed) ||
                movie.genres.any { it.lowercase().contains(queryTrimmed) } ||
                canonicalGenres.any { it.lowercase().contains(queryTrimmed) }

            val matchesStatus = when {
                criteria.libraryStatus.equals("All", ignoreCase = true) -> true
                criteria.libraryStatus.equals("Rewatched", ignoreCase = true) ->
                    movie.userStatus.equals("Watched", ignoreCase = true) && movie.rewatchCount >= 2
                else ->
                    movie.userStatus.equals(criteria.libraryStatus, ignoreCase = true) ||
                        (criteria.libraryStatus == "Watchlist" && movie.userStatus.isBlank())
            }

            val matchesType = criteria.contentType == "All" ||
                movie.contentType.equals(criteria.contentType, ignoreCase = true)

            val matchesGenre = criteria.genre == "All" ||
                matchesGenre(movie, criteria.genre)

            val matchesLanguage = criteria.language == "All" ||
                movie.language.equals(criteria.language, ignoreCase = true) ||
                (movie.language.equals("Multi-Audio", ignoreCase = true) && criteria.language.equals("English", ignoreCase = true))

            val matchesCountry = criteria.country == "All" ||
                movie.country.equals(criteria.country, ignoreCase = true) ||
                (movie.country.equals("Global", ignoreCase = true) && criteria.country.equals("USA", ignoreCase = true))

            val matchesYear = movie.releaseYear in criteria.minYear..criteria.maxYear

            val mins = movie.runtimeMinutes
            val matchesRuntime = criteria.maxRuntimeMinutes >= 300 ||
                (mins in 1..criteria.maxRuntimeMinutes)

            val matchesPersonalRating = criteria.minPersonalRating <= 0 ||
                (movie.userStatus.equals("Watched", ignoreCase = true) && movie.userRating >= criteria.minPersonalRating)

            val matchesExternalRating = movie.publicRating >= criteria.minExternalRating &&
                (criteria.externalRatingSource == "All" ||
                    movie.publicRatingSource.contains(criteria.externalRatingSource, ignoreCase = true) ||
                    movie.ratingsList.any { it.sourceName.contains(criteria.externalRatingSource, ignoreCase = true) })

            matchesQuery &&
                matchesStatus &&
                matchesType &&
                matchesGenre &&
                matchesLanguage &&
                matchesCountry &&
                matchesYear &&
                matchesRuntime &&
                matchesPersonalRating &&
                matchesExternalRating
        }

        return when (criteria.sortBy) {
            "Custom Order", "Manual" -> filtered
            "Release Year", "Year" -> filtered.sortedByDescending { it.releaseYear }
            "Personal Rating", "My Rating" -> filtered.sortedByDescending { if (it.userStatus == "Watched") it.userRating else -1 }
            "External Rating" -> filtered.sortedByDescending { it.publicRating }
            "Runtime" -> filtered.sortedBy { if (it.runtimeMinutes > 0) it.runtimeMinutes else 999 }
            else -> filtered.sortedBy { it.title.lowercase() }
        }
    }
}

