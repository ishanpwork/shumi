package eu.kanade.tachiyomi.data.recommendation

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.domain.recommendation.model.Recommendation
import tachiyomi.domain.recommendation.model.TasteProfile

@Inject
@SingleIn(AppScope::class)
class RecommendationScorer {

    fun score(
        candidate: CandidateManga,
        taste: TasteProfile,
        negativeTagPenalties: Map<String, Double> = emptyMap(),
    ): Recommendation {
        val candidateTags = (candidate.tags + candidate.genres).distinct()
        var accumulatedTagWeight = 0.0
        var totalPenalty = 0.0
        val matchedSignificantTags = mutableListOf<Pair<String, Double>>()

        candidateTags.forEach { rawTag ->
            val tag = rawTag.trim()
            val weight = taste.tagWeights[tag]
                ?: taste.tagWeights.entries.firstOrNull { it.key.equals(tag, ignoreCase = true) }?.value
                ?: 0.0

            if (weight > 0.25) {
                accumulatedTagWeight += weight
                matchedSignificantTags.add(tag to weight)
            }

            val penalty = negativeTagPenalties[tag.lowercase()] ?: 0.0
            if (penalty > 0.0) {
                totalPenalty += penalty
            }
        }

        // Tag matching score (35% weight)
        val tagScore = if (matchedSignificantTags.isNotEmpty()) {
            (accumulatedTagWeight / (matchedSignificantTags.size.coerceAtLeast(1))).coerceIn(0.0, 1.0)
        } else {
            0.15
        }

        // Quality rating boost (25% weight)
        val normalizedRating = when {
            candidate.rating != null && candidate.rating > 10.0 -> (candidate.rating / 100.0).coerceIn(0.0, 1.0)
            candidate.rating != null -> (candidate.rating / 10.0).coerceIn(0.0, 1.0)
            else -> 0.70 // Neutral baseline
        }

        // Catalog depth boost (10% weight)
        val chapterScore = when {
            candidate.chapterCount != null && candidate.chapterCount >= 50 -> 1.0
            candidate.chapterCount != null && candidate.chapterCount >= 20 -> 0.7
            else -> 0.5
        }

        // Breadth bonus for multiple strong trope matches (15% weight)
        val matchBreadthScore = (matchedSignificantTags.size / 4.0).coerceIn(0.0, 1.0)

        // Format affinity bonus (up to +0.08 when user has clear KR/JP/CN preference)
        val originAffinity = candidate.countryOfOrigin?.let { taste.formatWeights[it] } ?: 0.0
        val formatBoost = if (taste.formatWeights.isNotEmpty()) originAffinity * 0.08 else 0.0

        // Seed title boost (+25% for collaborative match) + cross-seed bonus (+0.08 per extra seed, up to +0.24)
        val seedBoost = if (!candidate.seedTitle.isNullOrBlank() || candidate.seedTitles.isNotEmpty()) 0.25 else 0.0
        val crossSeedBoost = ((candidate.seedMatchCount - 1).coerceIn(0, 3)) * 0.08

        // Gemini AI personalized recommendation bonus
        val aiBoost = if (!candidate.aiReason.isNullOrBlank()) 0.18 else 0.0

        // Negative feedback penalty (capped at 0.25)
        val negativePenalty = (totalPenalty * 0.15).coerceAtMost(0.25)

        // Combined deterministic score
        val rawFinalScore = (tagScore * 0.35) +
            (normalizedRating * 0.25) +
            (chapterScore * 0.10) +
            (matchBreadthScore * 0.15) +
            formatBoost +
            seedBoost +
            crossSeedBoost +
            aiBoost -
            negativePenalty

        val finalScore = rawFinalScore.coerceIn(0.20, 0.99)
        val matchPct = (finalScore * 100).toInt()

        // Generate explainability reasons
        val topMatchedTags = matchedSignificantTags
            .sortedByDescending { it.second }
            .map { it.first }
            .take(3)

        val reasons = mutableListOf<String>()
        if (!candidate.aiReason.isNullOrBlank()) {
            reasons.add(candidate.aiReason)
        }
        if (candidate.seedMatchCount >= 2) {
            val seedList = candidate.seedTitles.take(2).joinToString(", ")
            reasons.add(
                "Independently recommended by ${candidate.seedMatchCount} series you loved ($seedList).",
            )
        } else if (!candidate.seedTitle.isNullOrBlank()) {
            reasons.add("Community-voted top recommendation for readers of ${candidate.seedTitle}.")
        }
        if (topMatchedTags.isNotEmpty()) {
            reasons.add("Matches your reading preference for ${topMatchedTags.joinToString(", ")}.")
        } else if (candidate.seedTitle.isNullOrBlank() && candidate.aiReason.isNullOrBlank()) {
            reasons.add("Highly rated discovery matching trending reader favorites.")
        }

        if (originAffinity >= 0.65) {
            val label = when (candidate.countryOfOrigin) {
                "KR" -> "Korean Manhwa"
                "CN" -> "Chinese Manhua"
                "JP" -> "Japanese Manga"
                else -> null
            }
            if (label != null) {
                reasons.add("Matches your reading preference for $label.")
            }
        }

        candidate.rating?.let { r ->
            val normalizedTen = if (r > 10) r / 10.0 else r
            val displayRating = String.format("%.1f", normalizedTen)
            reasons.add("Rated $displayRating / 10 by community readers.")
        }

        if (candidate.chapterCount != null && candidate.chapterCount >= 30) {
            reasons.add("Established series with ${candidate.chapterCount} chapters available.")
        }

        val candVariants = mutableSetOf<String>()
        candVariants.addAll(TitleNormalizer.extractVariants(candidate.title))
        candidate.alternativeTitles.forEach { candVariants.addAll(TitleNormalizer.extractVariants(it)) }
        val inLibrary = taste.trackedAniListIds.contains(candidate.id) ||
            TitleNormalizer.isMatch(candVariants, taste.libraryMangaTitles)

        return Recommendation(
            id = candidate.id,
            title = candidate.title,
            alternativeTitles = candidate.alternativeTitles,
            coverUrl = candidate.coverUrl,
            synopsis = candidate.synopsis,
            status = candidate.status,
            chapterCount = candidate.chapterCount,
            score = finalScore,
            matchPercentage = matchPct,
            primaryMatchingTags = topMatchedTags,
            allTags = candidateTags.take(8),
            reasons = reasons,
            externalUrl = candidate.externalUrl,
            provider = candidate.provider,
            isInLibrary = inLibrary,
            seedMangaTitle = candidate.seedTitle ?: candidate.seedTitles.firstOrNull(),
            countryOfOrigin = candidate.countryOfOrigin,
        )
    }
}
