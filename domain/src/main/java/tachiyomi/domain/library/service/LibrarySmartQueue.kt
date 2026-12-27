package tachiyomi.domain.library.service

import tachiyomi.domain.library.model.LibraryManga
import kotlin.math.ln
import kotlin.math.pow

enum class ReadingQueueBucket(val label: String) {
    ALL("All"),
    NOW("Now"),
    NEXT("Next"),
    LATER("Later"),
    CAUGHT_UP("Caught Up"),
}

/**
 * Computes engagement-weighted priority scores and Reading Queue buckets (`Now` / `Next` / `Later` / `Caught Up`)
 * from on-device library progress and reading history.
 */
object LibrarySmartQueue {

    const val READING_NOW_DAYS = 14.0
    const val UP_NEXT_DAYS = 45.0
    const val FRESH_ADD_DAYS = 21.0
    const val RECENCY_HALF_LIFE_DAYS = 21.0
    private const val MS_PER_DAY = 86_400_000.0

    fun classify(
        manga: LibraryManga,
        recentReads14d: Int = 0,
        nowMs: Long = System.currentTimeMillis(),
    ): ReadingQueueBucket {
        if (manga.unreadCount <= 0L) {
            return ReadingQueueBucket.CAUGHT_UP
        }

        val lastReadMs = manga.lastRead?.toEpochMilliseconds()
        if (lastReadMs == null && manga.readCount == 0L) {
            val addedMs = manga.manga.favoriteAt?.toEpochMilliseconds()
            val daysSinceAdded = if (addedMs != null) {
                ((nowMs - addedMs) / MS_PER_DAY).coerceAtLeast(0.0)
            } else {
                Double.MAX_VALUE
            }
            return if (daysSinceAdded <= FRESH_ADD_DAYS) {
                ReadingQueueBucket.NEXT
            } else {
                ReadingQueueBucket.LATER
            }
        }

        val effectiveLastReadMs = lastReadMs ?: manga.manga.favoriteAt?.toEpochMilliseconds() ?: 0L
        val daysSinceRead = ((nowMs - effectiveLastReadMs) / MS_PER_DAY).coerceAtLeast(0.0)
        return when {
            daysSinceRead <= READING_NOW_DAYS || recentReads14d >= 1 -> ReadingQueueBucket.NOW
            daysSinceRead <= UP_NEXT_DAYS -> ReadingQueueBucket.NEXT
            else -> ReadingQueueBucket.LATER
        }
    }

    /**
     * Higher score = higher priority when sorted descending:
     * - `[100.0, ~200.0)`: series with unread chapters, weighted by recent reading velocity & depth with
     *   exponential recency decay (`halfLife = 21d`) so untouched backlogs sink over time.
     * - `[0.0, 1.0)`: caught-up series (`unreadCount == 0`), ordered by most recently read.
     */
    fun computePriorityScore(
        manga: LibraryManga,
        recentReads14d: Int = 0,
        nowMs: Long = System.currentTimeMillis(),
    ): Double {
        val lastReadMs = manga.lastRead?.toEpochMilliseconds()
        if (manga.unreadCount <= 0L) {
            val tieBreaker = ((lastReadMs ?: 0L).toDouble() / 1e16).coerceIn(0.0, 0.99)
            return tieBreaker
        }

        if (lastReadMs == null && manga.readCount == 0L) {
            val addedMs = manga.manga.favoriteAt?.toEpochMilliseconds()
            val daysSinceAdded = if (addedMs != null) {
                ((nowMs - addedMs) / MS_PER_DAY).coerceAtLeast(0.0)
            } else {
                60.0
            }
            return 100.0 + (8.0 * 0.5.pow(daysSinceAdded / 14.0))
        }

        val effectiveLastReadMs = lastReadMs ?: manga.manga.favoriteAt?.toEpochMilliseconds() ?: 0L
        val daysSinceRead = ((nowMs - effectiveLastReadMs) / MS_PER_DAY).coerceAtLeast(0.0)
        val decay = 0.5.pow(daysSinceRead / RECENCY_HALF_LIFE_DAYS)

        val depthEngagement = (ln(1.0 + manga.readCount.toDouble()) / ln(1.0 + 150.0)).coerceIn(0.0, 1.0)
        val bingeVelocity = recentReads14d.coerceIn(0, 20) / 20.0
        val progressRatio = if (manga.totalChapters > 0L) {
            (manga.readCount.toDouble() / manga.totalChapters.toDouble()).coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        val unreadBonus = (ln(1.0 + manga.unreadCount.coerceIn(0L, 100L).toDouble()) / ln(101.0)) * 8.0

        val rawEngagement = 12.0 +
            (bingeVelocity * 35.0) +
            (depthEngagement * 28.0) +
            (progressRatio * 10.0) +
            unreadBonus

        return 100.0 + (rawEngagement * decay)
    }
}
