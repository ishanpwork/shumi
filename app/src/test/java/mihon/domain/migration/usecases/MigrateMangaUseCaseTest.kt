package mihon.domain.migration.usecases

import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.source.Source
import io.kotest.matchers.result.shouldBeFailure
import io.kotest.matchers.result.shouldBeSuccess
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import mihon.domain.migration.models.MigrationFlag
import mihon.domain.source.interactor.UpdateMangaFromRemote
import mihon.domain.source.models.RemoteMangaUpdate
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.interactor.UpdateChapter
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.interactor.UpsertTrack
import kotlin.time.Instant

class MigrateMangaUseCaseTest {

    private fun createUseCase(
        sourceManager: SourceManager = mockk(relaxed = true),
        getChaptersByMangaId: GetChaptersByMangaId = mockk(relaxed = true),
        updateMangaFromRemote: UpdateMangaFromRemote = mockk(relaxed = true),
        updateManga: UpdateManga = mockk(relaxed = true),
        flags: Set<MigrationFlag> = setOf(MigrationFlag.CHAPTER, MigrationFlag.CATEGORY),
    ): MigrateMangaUseCase {
        val flagsPref = mockk<Preference<Set<MigrationFlag>>> {
            every { get() } returns flags
        }
        val sourcePreferences = mockk<SourcePreferences> {
            every { migrationFlags } returns flagsPref
        }
        val trackerManager = mockk<TrackerManager> {
            every { trackers } returns emptyList()
        }
        return MigrateMangaUseCase(
            scope = CoroutineScope(SupervisorJob()),
            sourcePreferences = sourcePreferences,
            trackerManager = trackerManager,
            sourceManager = sourceManager,
            downloadManager = mockk<DownloadManager>(relaxed = true),
            updateManga = updateManga,
            getChaptersByMangaId = getChaptersByMangaId,
            updateChapter = mockk<UpdateChapter>(relaxed = true),
            getCategories = mockk<GetCategories> {
                coEvery { await(any()) } returns emptyList()
            },
            setMangaCategories = mockk<SetMangaCategories>(relaxed = true),
            getTracks = mockk<GetTracks> {
                coEvery { await(any()) } returns emptyList()
            },
            upsertTrack = mockk<UpsertTrack>(relaxed = true),
            coverCache = mockk<CoverCache>(relaxed = true),
            updateMangaFromRemote = updateMangaFromRemote,
        )
    }

    private fun manga(id: Long, source: Long, favoriteAt: Instant? = null): Manga {
        return Manga.create().copy(
            id = id,
            source = source,
            title = "Series $id",
            favoriteAt = favoriteAt,
        )
    }

    @Test
    fun `skips redundant remote fetch when fetchTargetChapters is false and chapters exist`() = runTest {
        val sourceManager = mockk<SourceManager> {
            coEvery { get(1L) } returns mockk<Source>(relaxed = true)
            coEvery { get(2L) } returns mockk<Source>(relaxed = true)
        }
        val getChapters = mockk<GetChaptersByMangaId> {
            coEvery { await(10L) } returns listOf(Chapter.create().copy(id = 101L, number = "1", read = true))
            coEvery { await(20L) } returns listOf(Chapter.create().copy(id = 201L, number = "1"))
        }
        val updateMangaFromRemote = mockk<UpdateMangaFromRemote>()
        val updatesSlot = slot<List<MangaUpdate>>()
        val updateManga = mockk<UpdateManga> {
            coEvery { awaitAll(capture(updatesSlot)) } returns true
        }
        val useCase = createUseCase(
            sourceManager = sourceManager,
            getChaptersByMangaId = getChapters,
            updateMangaFromRemote = updateMangaFromRemote,
            updateManga = updateManga,
        )

        val current = manga(id = 10L, source = 1L, favoriteAt = Instant.fromEpochMilliseconds(1000L))
        val target = manga(id = 20L, source = 2L)

        val result = useCase(current = current, target = target, replace = true, fetchTargetChapters = false)

        result.shouldBeSuccess()
        coVerify(exactly = 0) { updateMangaFromRemote.invoke(any<Manga>(), any(), any(), any(), any()) }
        updatesSlot.captured.size shouldBe 2
        updatesSlot.captured[0].id shouldBe 10L
        updatesSlot.captured[0].favoriteAt shouldBe null
        updatesSlot.captured[1].id shouldBe 20L
        updatesSlot.captured[1].favoriteAt shouldBe current.favoriteAt
    }

    @Test
    fun `fetches remote chapters when fetchTargetChapters is false but target has no chapters`() = runTest {
        val sourceManager = mockk<SourceManager> {
            coEvery { get(1L) } returns mockk<Source>(relaxed = true)
            coEvery { get(2L) } returns mockk<Source>(relaxed = true)
        }
        val getChapters = mockk<GetChaptersByMangaId> {
            coEvery { await(10L) } returns emptyList()
            coEvery { await(20L) } returnsMany listOf(
                emptyList(),
                listOf(Chapter.create().copy(id = 201L, number = "1")),
            )
        }
        val current = manga(id = 10L, source = 1L, favoriteAt = Instant.fromEpochMilliseconds(1000L))
        val target = manga(id = 20L, source = 2L)
        val updateMangaFromRemote = mockk<UpdateMangaFromRemote> {
            coEvery { invoke(target, updateChapters = true) } returns
                Result.success(RemoteMangaUpdate(manga = target, newChapters = emptyList()))
        }
        val useCase = createUseCase(
            sourceManager = sourceManager,
            getChaptersByMangaId = getChapters,
            updateMangaFromRemote = updateMangaFromRemote,
        )

        val result = useCase(current = current, target = target, replace = true, fetchTargetChapters = false)

        result.shouldBeSuccess()
        coVerify(exactly = 1) { updateMangaFromRemote.invoke(target, updateChapters = true) }
    }

    @Test
    fun `returns failure when remote chapter fetch fails`() = runTest {
        val sourceManager = mockk<SourceManager> {
            coEvery { get(1L) } returns mockk<Source>(relaxed = true)
            coEvery { get(2L) } returns mockk<Source>(relaxed = true)
        }
        val current = manga(id = 10L, source = 1L, favoriteAt = Instant.fromEpochMilliseconds(1000L))
        val target = manga(id = 20L, source = 2L)
        val updateMangaFromRemote = mockk<UpdateMangaFromRemote> {
            coEvery { invoke(target, updateChapters = true) } returns Result.failure(RuntimeException("Rate limited"))
        }
        val useCase = createUseCase(
            sourceManager = sourceManager,
            updateMangaFromRemote = updateMangaFromRemote,
        )

        val result = useCase(current = current, target = target, replace = true, fetchTargetChapters = true)

        result.shouldBeFailure()
    }
}
