package eu.kanade.tachiyomi.data.recommendation

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.firstOrNull
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.recommendation.model.TasteProfile
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.repository.TrackRepository
import java.time.Instant

@Inject
@SingleIn(AppScope::class)
class MihonTasteBuilder(
    private val getLibraryManga: GetLibraryManga,
    private val mangaRepository: MangaRepository,
    private val historyRepository: HistoryRepository,
    private val trackRepository: TrackRepository,
) {

    suspend fun buildTasteProfile(): TasteProfile {
        val library = getLibraryManga.await()
        val tagWeights = mutableMapOf<String, Double>()
        val genreWeights = mutableMapOf<String, Double>()
        val authorWeights = mutableMapOf<String, Double>()
        val formatRawWeights = mutableMapOf<String, Double>()
        val completedTitles = mutableSetOf<String>()
        val libraryTitles = mutableSetOf<String>()
        val trackedAniListIds = mutableSetOf<String>()

        // Load tracked entries up front so scores/statuses/IDs enrich both exclusions and taste weights
        val tracks = try {
            trackRepository.getTracksAsFlow().firstOrNull() ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        val tracksByMangaId: Map<Long, List<Track>> = tracks.groupBy { it.mangaId }

        for (track in tracks) {
            libraryTitles.addAll(TitleNormalizer.extractVariants(track.title))
            if (track.trackerId == ANILIST_TRACKER_ID ||
                track.remoteUrl.contains("anilist.co/manga/", ignoreCase = true)
            ) {
                if (track.remoteId > 0L) {
                    trackedAniListIds.add(track.remoteId.toString())
                }
            }
            if (track.status == TRACK_STATUS_COMPLETED) {
                completedTitles.addAll(TitleNormalizer.extractVariants(track.title))
            }
        }

        // 1. Process Library Manga
        for (item in library) {
            val manga = item.manga
            libraryTitles.addAll(TitleNormalizer.extractVariants(manga.title))

            val total = item.totalChapters.coerceAtLeast(0)
            val read = item.readCount.coerceAtLeast(0)
            val completionRatio = if (total > 0) read.toDouble() / total.toDouble() else 0.0

            // Base preference weight based on actual reading completion
            var weight = when {
                completionRatio >= 0.90 -> 1.00
                completionRatio >= 0.70 -> 0.85
                completionRatio >= 0.40 -> 0.60
                completionRatio >= 0.20 -> 0.35
                read > 0 && total >= 10 && completionRatio < 0.15 -> -0.35 // Abandoned quickly
                else -> 0.25 // Added but unread or just started
            }

            if (item.hasBookmarks) {
                weight += 0.20
            }
            if (manga.favorite) {
                weight += 0.15
            }

            // Enrich with tracker score / dropped / completed status
            val mangaTracks = tracksByMangaId[manga.id].orEmpty()
            val bestScore = mangaTracks.mapNotNull { t ->
                t.score.takeIf { it > 0.0 }?.let { if (it > 10.0) it / 10.0 else it }
            }.maxOrNull()
            if (bestScore != null) {
                when {
                    bestScore >= 8.0 -> weight += 0.35
                    bestScore <= 4.5 -> weight -= 0.30
                }
            }
            if (mangaTracks.any { it.status == TRACK_STATUS_DROPPED }) {
                weight -= 0.30
            }
            if ((completionRatio >= 0.85 && total >= 5) ||
                mangaTracks.any { it.status == TRACK_STATUS_COMPLETED }
            ) {
                completedTitles.addAll(TitleNormalizer.extractVariants(manga.title))
            }

            // Parse genres / tags and infer format preference (KR / JP / CN)
            var inferredOrigin: String? = null
            manga.genre?.forEach { rawGenre ->
                val clean = rawGenre.trim()
                if (clean.isNotBlank()) {
                    tagWeights[clean] = (tagWeights[clean] ?: 0.0) + weight
                    genreWeights[clean] = (genreWeights[clean] ?: 0.0) + weight

                    if (inferredOrigin == null) {
                        inferredOrigin = inferOriginFromGenre(clean)
                    }
                }
            }
            inferredOrigin?.let { origin ->
                if (weight > 0.0) {
                    formatRawWeights[origin] = (formatRawWeights[origin] ?: 0.0) + weight
                }
            }

            // Author weights
            manga.author?.let { author ->
                val cleanAuthor = author.trim()
                if (cleanAuthor.isNotBlank()) {
                    authorWeights[cleanAuthor] = (authorWeights[cleanAuthor] ?: 0.0) + weight
                }
            }
        }

        // 2. Read manga not in library (e.g. read from Browse)
        try {
            val readNotInLibrary = mangaRepository.getReadMangaNotInLibrary()
            for (manga in readNotInLibrary) {
                libraryTitles.addAll(TitleNormalizer.extractVariants(manga.title))
            }
        } catch (_: Exception) {}

        // 3. Favorites
        try {
            val favorites = mangaRepository.getFavorites()
            for (manga in favorites) {
                libraryTitles.addAll(TitleNormalizer.extractVariants(manga.title))
            }
        } catch (_: Exception) {}

        // 4. Reading history
        try {
            val history = historyRepository.getHistory("").firstOrNull() ?: emptyList()
            for (entry in history) {
                libraryTitles.addAll(TitleNormalizer.extractVariants(entry.title))
            }
        } catch (_: Exception) {}

        // Normalize weights to [0.0 .. 1.0]
        val maxTagWeight = (tagWeights.values.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
        val normalizedTags = tagWeights.mapValues { (_, score) ->
            (score / maxTagWeight).coerceIn(0.0, 1.0)
        }

        val maxGenreWeight = (genreWeights.values.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
        val normalizedGenres = genreWeights.mapValues { (_, score) ->
            (score / maxGenreWeight).coerceIn(0.0, 1.0)
        }

        val maxFormatWeight = (formatRawWeights.values.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
        val normalizedFormats = formatRawWeights.mapValues { (_, score) ->
            (score / maxFormatWeight).coerceIn(0.0, 1.0)
        }

        val topTags = normalizedTags.entries
            .filter { it.value >= 0.35 }
            .sortedByDescending { it.value }
            .map { it.key }
            .take(15)

        // Identify top engaged and loved series to form a seed pool (top 20) for collaborative rotation
        val scoredLibrary = library
            .map { item ->
                val manga = item.manga
                val total = item.totalChapters.coerceAtLeast(0)
                val read = item.readCount.coerceAtLeast(0)
                val completionRatio = if (total > 0) read.toDouble() / total.toDouble() else 0.0
                val mangaTracks = tracksByMangaId[manga.id].orEmpty()
                val bestScore = mangaTracks.mapNotNull { t ->
                    t.score.takeIf { it > 0.0 }?.let { if (it > 10.0) it / 10.0 else it }
                }.maxOrNull()
                val isDropped = mangaTracks.any { it.status == TRACK_STATUS_DROPPED } ||
                    (read > 0 && total >= 10 && completionRatio < 0.15) ||
                    (bestScore != null && bestScore <= 4.5)

                var engagementScore = 0.0
                if (manga.favorite) engagementScore += 6.0
                if (item.hasBookmarks) engagementScore += 4.0
                engagementScore += completionRatio * 5.0
                if (read >= 10) engagementScore += 3.0
                if (read >= 30) engagementScore += 3.0
                if (bestScore != null && bestScore >= 8.0) engagementScore += 5.0
                if (isDropped) {
                    engagementScore -= 6.0
                }

                Triple(cleanTitleForSearch(manga.title), engagementScore, isDropped)
            }
            .filter { it.first.isNotBlank() }

        val seedPool = scoredLibrary
            .filter { it.second > 1.0 && !it.third }
            .sortedByDescending { it.second }
            .map { it.first }
            .distinct()
            .take(20)

        val droppedDisplayTitles = scoredLibrary
            .filter { it.third }
            .sortedBy { it.second }
            .map { it.first }
            .distinct()
            .take(5)

        return TasteProfile(
            tagWeights = normalizedTags,
            genreWeights = normalizedGenres,
            authorWeights = authorWeights,
            formatWeights = normalizedFormats,
            topTags = topTags,
            topFavoriteTitles = seedPool.take(6),
            seedPool = seedPool,
            lovedDisplayTitles = seedPool.take(15),
            droppedDisplayTitles = droppedDisplayTitles,
            completedMangaTitles = completedTitles,
            libraryMangaTitles = libraryTitles,
            trackedAniListIds = trackedAniListIds,
            dislikedMangaTitles = emptySet(),
            totalLibraryCount = library.size,
            lastProfileGeneratedAt = Instant.now(),
        )
    }

    private fun inferOriginFromGenre(genre: String): String? {
        val lower = genre.lowercase()
        return when {
            lower.contains("manhwa") || lower.contains("webtoon") || lower.contains("long strip") -> "KR"
            lower.contains("manhua") || lower.contains("wuxia") || lower.contains("cultivation") -> "CN"
            lower == "manga" -> "JP"
            else -> null
        }
    }

    fun cleanTitleForSearch(title: String): String {
        return TitleNormalizer.clean(title)
    }

    companion object {
        private const val ANILIST_TRACKER_ID = 2L
        private const val TRACK_STATUS_COMPLETED = 2L
        private const val TRACK_STATUS_DROPPED = 4L
    }
}
