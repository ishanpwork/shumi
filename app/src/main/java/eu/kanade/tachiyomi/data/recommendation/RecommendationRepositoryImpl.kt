package eu.kanade.tachiyomi.data.recommendation

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.foryou.ForYouPreferences
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import logcat.LogPriority
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.recommendation.model.Recommendation
import tachiyomi.domain.recommendation.model.TasteProfile
import tachiyomi.domain.recommendation.repository.RecommendationRepository
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class RecommendationRepositoryImpl(
    private val tasteBuilder: MihonTasteBuilder,
    private val metadataApi: RecommendationMetadataApi,
    private val geminiClient: GeminiRecommendationClient,
    private val scorer: RecommendationScorer,
    private val forYouPreferences: ForYouPreferences,
    preferenceStore: PreferenceStore,
) : RecommendationRepository {

    private val dismissedTitlesPref = preferenceStore.getStringSet("foryou_dismissed_titles", emptySet())
    private val dismissedSeriesPref = preferenceStore.getStringSet("foryou_dismissed_series", emptySet())
    private val dislikedTagsPref = preferenceStore.getStringSet("foryou_disliked_tags", emptySet())

    private val dismissedTitles = ConcurrentHashMap.newKeySet<String>().apply {
        addAll(dismissedTitlesPref.get())
    }
    private val dismissedSeries = ConcurrentHashMap.newKeySet<String>().apply {
        addAll(dismissedSeriesPref.get())
    }
    private val negativeTagPenalties = ConcurrentHashMap<String, Double>().apply {
        dislikedTagsPref.get().forEach { entry ->
            val parts = entry.split("|", limit = 2)
            if (parts.size == 2) {
                val tag = parts[0].trim().lowercase()
                val value = parts[1].toDoubleOrNull()
                if (tag.isNotBlank() && value != null) {
                    this[tag] = value
                }
            }
        }
    }
    private val likedTitles = ConcurrentHashMap.newKeySet<String>()
    private val refreshCounter = AtomicInteger(0)

    override suspend fun getTasteProfile(): TasteProfile {
        val baseProfile = tasteBuilder.buildTasteProfile()
        return baseProfile.copy(
            dislikedMangaTitles = dismissedTitles.toSet(),
        )
    }

    override suspend fun getRecommendations(forceRefresh: Boolean): List<Recommendation> {
        return getRecommendationFeed(forceRefresh).second
    }

    override suspend fun getRecommendationFeed(forceRefresh: Boolean): Pair<TasteProfile, List<Recommendation>> {
        val taste = getTasteProfile()
        val keywords = taste.topTags.take(6)

        val refreshIndex = if (forceRefresh) {
            refreshCounter.incrementAndGet()
        } else {
            refreshCounter.get()
        }
        val activeSeeds = selectSeeds(taste, refreshIndex)
        val page = (refreshIndex % 3) + 1

        val apiKey = forYouPreferences.geminiApiKey.get().trim()
        val useGemini = forYouPreferences.geminiEnabled.get() && apiKey.isNotBlank()
        val currentPenalties = negativeTagPenalties.toMap()

        val (baseCandidates, geminiCandidates) = coroutineScope {
            val baseJob = async {
                try {
                    metadataApi.fetchCandidates(
                        favoriteTitles = activeSeeds,
                        keywords = keywords,
                        page = page,
                        forceRefresh = forceRefresh,
                    )
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Failed to retrieve AniList candidates" }
                    emptyList()
                }
            }

            val geminiJob = async {
                if (!useGemini) {
                    emptyList()
                } else {
                    try {
                        geminiClient.fetchVerifiedRecommendations(
                            apiKey = apiKey,
                            taste = taste,
                            dislikedDisplayTitles = dismissedSeries.toList(),
                            negativeTagPenalties = currentPenalties,
                            forceRefresh = forceRefresh,
                            verifyOnAniList = { suggestions ->
                                metadataApi.verifyGeminiSuggestions(suggestions)
                            },
                        )
                    } catch (e: Exception) {
                        logcat(LogPriority.WARN, e) { "Gemini hybrid recommendation failed, falling back" }
                        emptyList()
                    }
                }
            }

            baseJob.await() to geminiJob.await()
        }

        val mergedCandidates = metadataApi.mergeCandidatesByAniListId(
            listOf(geminiCandidates, baseCandidates),
        )

        if (mergedCandidates.isEmpty()) {
            return taste to emptyList()
        }

        val recs = mergedCandidates
            .map { scorer.score(it, taste, currentPenalties) }
            .filterNot { rec ->
                if (rec.isInLibrary || taste.trackedAniListIds.contains(rec.id)) {
                    return@filterNot true
                }
                val candVariants = collectVariants(rec.title, rec.alternativeTitles)

                TitleNormalizer.isMatch(candVariants, taste.dislikedMangaTitles) ||
                    TitleNormalizer.isMatch(candVariants, taste.libraryMangaTitles) ||
                    TitleNormalizer.isMatch(candVariants, taste.completedMangaTitles)
            }
            .sortedByDescending { it.score }
            .take(60)

        return taste to recs
    }

    internal fun selectSeeds(taste: TasteProfile, refreshIndex: Int): List<String> {
        val pool = taste.seedPool.ifEmpty { taste.topFavoriteTitles }
        if (pool.size <= 5) {
            return pool
        }
        val offset = (refreshIndex * 3) % pool.size
        return (0 until 5).map { idx -> pool[(offset + idx) % pool.size] }.distinct()
    }

    override suspend fun dismissRecommendation(title: String) {
        val variants = TitleNormalizer.extractVariants(title)
        dismissedTitles.addAll(variants)
        dismissedTitlesPref.set(dismissedTitles.toSet())
        dismissedSeries.add(title)
        dismissedSeriesPref.set(dismissedSeries.toSet())
    }

    override suspend fun markAsAlreadyRead(recommendation: Recommendation) {
        val variants = collectVariants(recommendation.title, recommendation.alternativeTitles)
        dismissedTitles.addAll(variants)
        dismissedTitlesPref.set(dismissedTitles.toSet())
        dismissedSeries.add(recommendation.title)
        dismissedSeriesPref.set(dismissedSeries.toSet())
    }

    override suspend fun markNotInterested(recommendation: Recommendation) {
        val variants = collectVariants(recommendation.title, recommendation.alternativeTitles)
        dismissedTitles.addAll(variants)
        dismissedTitlesPref.set(dismissedTitles.toSet())
        dismissedSeries.add(recommendation.title)
        dismissedSeriesPref.set(dismissedSeries.toSet())

        // Down-weight up to 4 tags from disliked series so future rankings adapt
        recommendation.allTags.take(4).forEach { rawTag ->
            val key = rawTag.trim().lowercase()
            if (key.isNotBlank()) {
                val updated = ((negativeTagPenalties[key] ?: 0.0) + 0.25).coerceAtMost(0.75)
                negativeTagPenalties[key] = updated
            }
        }
        persistTagPenalties()
    }

    override suspend fun undoDismiss(recommendation: Recommendation) {
        val variants = collectVariants(recommendation.title, recommendation.alternativeTitles)
        dismissedTitles.removeAll(variants)
        dismissedTitlesPref.set(dismissedTitles.toSet())
        dismissedSeries.remove(recommendation.title)
        dismissedSeriesPref.set(dismissedSeries.toSet())
    }

    override suspend fun clearDismissed() {
        dismissedTitles.clear()
        dismissedTitlesPref.set(emptySet())
        dismissedSeries.clear()
        dismissedSeriesPref.set(emptySet())
        negativeTagPenalties.clear()
        dislikedTagsPref.set(emptySet())
    }

    override suspend fun getDismissedCount(): Int {
        return dismissedSeries.size
    }

    override suspend fun likeRecommendation(title: String) {
        val variants = TitleNormalizer.extractVariants(title)
        likedTitles.addAll(variants)
    }

    private fun collectVariants(title: String, alternativeTitles: List<String>): Set<String> {
        val variants = mutableSetOf<String>()
        variants.addAll(TitleNormalizer.extractVariants(title))
        for (alt in alternativeTitles) {
            variants.addAll(TitleNormalizer.extractVariants(alt))
        }
        return variants
    }

    private fun persistTagPenalties() {
        val encoded = negativeTagPenalties.entries.map { (k, v) -> "$k|$v" }.toSet()
        dislikedTagsPref.set(encoded)
    }
}
