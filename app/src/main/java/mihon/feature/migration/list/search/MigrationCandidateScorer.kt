package mihon.feature.migration.list.search

import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.service.missingChaptersCount
import kotlin.math.abs

object MigrationCandidateScorer {

    data class ChapterMetrics(
        val chapterCount: Int,
        val missingChapterCount: Int,
        val latestChapter: Double?,
        val latestUploadMs: Long,
    )

    data class ScoredCandidate<T>(
        val value: T,
        val metrics: ChapterMetrics,
        val titleSimilarity: Double,
    )

    sealed interface PickOutcome<out T> {
        data class UseCandidate<T>(val candidate: T) : PickOutcome<T>
        data object KeepCurrent : PickOutcome<Nothing>
        data object NotFound : PickOutcome<Nothing>
    }

    fun extractChapterMetrics(chapters: List<Chapter>): ChapterMetrics {
        if (chapters.isEmpty()) {
            return ChapterMetrics(
                chapterCount = 0,
                missingChapterCount = 0,
                latestChapter = null,
                latestUploadMs = 0L,
            )
        }
        val recognizedNumbers = chapters
            .filter { it.isRecognizedNumber }
            .map { it.chapterNumber }
        val missingCount = recognizedNumbers.missingChaptersCount()
        val latestChapter = recognizedNumbers.maxOrNull()
        val latestUploadMs = chapters.maxOfOrNull { it.dateUpload?.toEpochMilliseconds() ?: 0L } ?: 0L
        return ChapterMetrics(
            chapterCount = chapters.size,
            missingChapterCount = missingCount,
            latestChapter = latestChapter,
            latestUploadMs = latestUploadMs,
        )
    }

    /**
     * Scores a migration target cleanly:
     * 1. Strongly penalizes missing chapter gaps (`-20` per missing chapter)
     * 2. Rewards latest chapter progress (`* 1.5`) and recognized catalog depth (`* 1.0`)
     * 3. Breaks ties with title match similarity and upload recency
     */
    fun computeCandidateScore(metrics: ChapterMetrics, titleSimilarity: Double): Double {
        if (metrics.chapterCount <= 0) return Double.NEGATIVE_INFINITY
        val gapPenalty = metrics.missingChapterCount * 20.0
        val latestScore = (metrics.latestChapter ?: 0.0) * 1.5
        val countScore = metrics.chapterCount * 1.0
        val recencyScore = (metrics.latestUploadMs.coerceAtLeast(0L) / 86_400_000_000.0).coerceIn(0.0, 5.0)
        val titleScore = titleSimilarity.coerceIn(0.0, 1.0) * 15.0
        return latestScore + countScore + recencyScore + titleScore - gapPenalty
    }

    fun computeTitleSimilarity(targetTitle: String, candidateTitle: String): Double {
        val a = normalizeTitle(targetTitle)
        val b = normalizeTitle(candidateTitle)
        if (a.isEmpty() || b.isEmpty()) return 0.5
        if (a == b) return 1.0
        if (a.contains(b) || b.contains(a)) return 0.85
        val maxLen = maxOf(a.length, b.length)
        val common = a.toSet().intersect(b.toSet()).size
        return (common.toDouble() / maxLen.toDouble()).coerceIn(0.1, 0.8) -
            (abs(a.length - b.length).toDouble() / (maxLen * 3.0)).coerceAtMost(0.3)
    }

    fun <T> pickBestCandidate(
        current: ChapterMetrics,
        isCurrentHealthy: Boolean,
        keepCurrentIfNoBetter: Boolean,
        candidates: List<ScoredCandidate<T>>,
    ): PickOutcome<T> {
        val valid = candidates.filter { it.metrics.chapterCount > 0 }
        if (valid.isEmpty()) {
            return if (keepCurrentIfNoBetter && isCurrentHealthy && current.chapterCount > 0) {
                PickOutcome.KeepCurrent
            } else {
                PickOutcome.NotFound
            }
        }

        val best = valid.maxByOrNull { computeCandidateScore(it.metrics, it.titleSimilarity) }
            ?: return PickOutcome.NotFound

        if (keepCurrentIfNoBetter && isCurrentHealthy && current.chapterCount > 0) {
            val currentScore = computeCandidateScore(current, titleSimilarity = 1.0)
            val bestScore = computeCandidateScore(best.metrics, best.titleSimilarity)
            val introducesMoreGaps = best.metrics.missingChapterCount > current.missingChapterCount
            val hasFewerChaptersAndBehind = best.metrics.chapterCount < current.chapterCount &&
                (best.metrics.latestChapter ?: 0.0) <= (current.latestChapter ?: 0.0)

            if (introducesMoreGaps || hasFewerChaptersAndBehind || bestScore <= currentScore + 1.0) {
                return PickOutcome.KeepCurrent
            }
        }

        return PickOutcome.UseCandidate(best.value)
    }

    private fun normalizeTitle(raw: String): String {
        return raw.lowercase().replace(Regex("[^a-z0-9]"), "")
    }
}
