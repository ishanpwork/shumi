package mihon.feature.migration.list.search

import io.kotest.matchers.doubles.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import mihon.feature.migration.list.search.MigrationCandidateScorer.ChapterMetrics
import mihon.feature.migration.list.search.MigrationCandidateScorer.PickOutcome
import mihon.feature.migration.list.search.MigrationCandidateScorer.ScoredCandidate
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter
import kotlin.time.Instant

class MigrationCandidateScorerTest {

    private fun chapter(num: String, uploadMs: Long = 1_750_000_000_000L): Chapter {
        return Chapter.create().copy(
            number = num,
            dateUpload = Instant.fromEpochMilliseconds(uploadMs),
        )
    }

    @Test
    fun `extractChapterMetrics detects missing chapter gaps and latest upload`() {
        val chapters = listOf(
            chapter("1", 1_000L),
            chapter("2", 2_000L),
            chapter("5", 5_000L),
        )
        val metrics = MigrationCandidateScorer.extractChapterMetrics(chapters)
        metrics.chapterCount shouldBe 3
        metrics.missingChapterCount shouldBe 2
        metrics.latestChapter shouldBe 5.0
        metrics.latestUploadMs shouldBe 5_000L
    }

    @Test
    fun `complete source without missing chapters beats sparse source with higher latest number`() {
        val completeMetrics = ChapterMetrics(
            chapterCount = 99,
            missingChapterCount = 0,
            latestChapter = 99.0,
            latestUploadMs = 1_760_000_000_000L,
        )
        val sparseDmcaMetrics = ChapterMetrics(
            chapterCount = 4,
            missingChapterCount = 96,
            latestChapter = 100.0,
            latestUploadMs = 1_760_000_000_000L,
        )

        val completeScore = MigrationCandidateScorer.computeCandidateScore(completeMetrics, 1.0)
        val sparseScore = MigrationCandidateScorer.computeCandidateScore(sparseDmcaMetrics, 1.0)

        completeScore shouldBeGreaterThan sparseScore
    }

    @Test
    fun `keeps healthy current source when no candidate improves completeness`() {
        val current = ChapterMetrics(
            chapterCount = 120,
            missingChapterCount = 0,
            latestChapter = 120.0,
            latestUploadMs = 1_760_000_000_000L,
        )
        val worseCandidate = ScoredCandidate(
            value = "LaggingSource",
            metrics = ChapterMetrics(
                chapterCount = 90,
                missingChapterCount = 0,
                latestChapter = 90.0,
                latestUploadMs = 1_750_000_000_000L,
            ),
            titleSimilarity = 1.0,
        )
        val gappedCandidate = ScoredCandidate(
            value = "GappedSource",
            metrics = ChapterMetrics(
                chapterCount = 115,
                missingChapterCount = 10,
                latestChapter = 125.0,
                latestUploadMs = 1_765_000_000_000L,
            ),
            titleSimilarity = 1.0,
        )

        val outcome = MigrationCandidateScorer.pickBestCandidate(
            current = current,
            isCurrentHealthy = true,
            keepCurrentIfNoBetter = true,
            candidates = listOf(worseCandidate, gappedCandidate),
        )

        outcome shouldBe PickOutcome.KeepCurrent
    }

    @Test
    fun `migrates away from broken or orphaned source even if candidate matches same progress`() {
        val deadCurrent = ChapterMetrics(
            chapterCount = 60,
            missingChapterCount = 0,
            latestChapter = 60.0,
            latestUploadMs = 1_700_000_000_000L,
        )
        val replacement = ScoredCandidate(
            value = "HealthyMirror",
            metrics = ChapterMetrics(
                chapterCount = 60,
                missingChapterCount = 0,
                latestChapter = 60.0,
                latestUploadMs = 1_765_000_000_000L,
            ),
            titleSimilarity = 1.0,
        )

        val outcome = MigrationCandidateScorer.pickBestCandidate(
            current = deadCurrent,
            isCurrentHealthy = false,
            keepCurrentIfNoBetter = true,
            candidates = listOf(replacement),
        )

        val chosen = outcome.shouldBeInstanceOf<PickOutcome.UseCandidate<String>>()
        chosen.candidate shouldBe "HealthyMirror"
    }
}
