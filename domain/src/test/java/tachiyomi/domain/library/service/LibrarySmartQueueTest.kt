package tachiyomi.domain.library.service

import io.kotest.matchers.doubles.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.Manga
import kotlin.time.Instant

class LibrarySmartQueueTest {

    private val dayMs = 86_400_000L
    private val nowMs = 1_800_000_000_000L

    private fun makeLibraryManga(
        id: Long,
        title: String,
        totalChapters: Long,
        readCount: Long,
        daysSinceRead: Long?,
        daysSinceAdded: Long = 100L,
    ): LibraryManga {
        val lastRead = daysSinceRead?.let { Instant.fromEpochMilliseconds(nowMs - (it * dayMs)) }
        val favoriteAt = Instant.fromEpochMilliseconds(nowMs - (daysSinceAdded * dayMs))
        return LibraryManga(
            manga = Manga.create().copy(
                id = id,
                title = title,
                favoriteAt = favoriteAt,
            ),
            categories = listOf(0L),
            totalChapters = totalChapters,
            readCount = readCount,
            bookmarkCount = 0L,
            latestUpload = null,
            chapterFetchedAt = null,
            lastRead = lastRead,
        )
    }

    @Test
    fun `actively read series outranks dormant series with hundreds of unread chapters`() {
        val activeRead = makeLibraryManga(
            id = 1L,
            title = "Active Binge",
            totalChapters = 61L,
            readCount = 14L,
            daysSinceRead = 1L,
        )
        val dormantBacklog = makeLibraryManga(
            id = 2L,
            title = "Dormant Giant",
            totalChapters = 570L,
            readCount = 10L,
            daysSinceRead = 250L,
        )

        val activeScore = LibrarySmartQueue.computePriorityScore(activeRead, recentReads14d = 10, nowMs = nowMs)
        val dormantScore = LibrarySmartQueue.computePriorityScore(dormantBacklog, recentReads14d = 0, nowMs = nowMs)

        activeScore shouldBeGreaterThan dormantScore
        LibrarySmartQueue.classify(activeRead, recentReads14d = 10, nowMs = nowMs) shouldBe ReadingQueueBucket.NOW
        LibrarySmartQueue.classify(dormantBacklog, recentReads14d = 0, nowMs = nowMs) shouldBe ReadingQueueBucket.LATER
    }

    @Test
    fun `classifies reading buckets across now next later and caught up`() {
        val nowItem = makeLibraryManga(1L, "Now", 100L, 80L, daysSinceRead = 5L)
        val nextItem = makeLibraryManga(2L, "Next", 100L, 20L, daysSinceRead = 28L)
        val freshAddItem = makeLibraryManga(3L, "Fresh Add", 50L, 0L, daysSinceRead = null, daysSinceAdded = 4L)
        val staleNeverRead = makeLibraryManga(4L, "Stale New", 50L, 0L, daysSinceRead = null, daysSinceAdded = 90L)
        val caughtUpItem = makeLibraryManga(5L, "Caught Up", 120L, 120L, daysSinceRead = 2L)

        LibrarySmartQueue.classify(nowItem, nowMs = nowMs) shouldBe ReadingQueueBucket.NOW
        LibrarySmartQueue.classify(nextItem, nowMs = nowMs) shouldBe ReadingQueueBucket.NEXT
        LibrarySmartQueue.classify(freshAddItem, nowMs = nowMs) shouldBe ReadingQueueBucket.NEXT
        LibrarySmartQueue.classify(staleNeverRead, nowMs = nowMs) shouldBe ReadingQueueBucket.LATER
        LibrarySmartQueue.classify(caughtUpItem, nowMs = nowMs) shouldBe ReadingQueueBucket.CAUGHT_UP

        val unreadDormantScore = LibrarySmartQueue.computePriorityScore(staleNeverRead, nowMs = nowMs)
        val caughtUpScore = LibrarySmartQueue.computePriorityScore(caughtUpItem, nowMs = nowMs)
        unreadDormantScore shouldBeGreaterThan caughtUpScore
    }
}
