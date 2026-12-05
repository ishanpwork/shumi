package eu.kanade.tachiyomi.data.recommendation

import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.repository.TrackRepository
import kotlin.time.Instant

class MihonTasteBuilderTest {

    private val getLibraryManga: GetLibraryManga = mockk()
    private val mangaRepository: MangaRepository = mockk()
    private val historyRepository: HistoryRepository = mockk()
    private val trackRepository: TrackRepository = mockk()
    private val tasteBuilder = MihonTasteBuilder(
        getLibraryManga = getLibraryManga,
        mangaRepository = mangaRepository,
        historyRepository = historyRepository,
        trackRepository = trackRepository,
    )

    @Test
    fun `builds taste profile with higher weights for completed series`() = runTest {
        val mangaCompleted = Manga.create().copy(
            id = 1L,
            title = "Solo Leveling",
            genre = listOf("Action", "System", "Dungeon"),
            favoriteAt = Instant.fromEpochMilliseconds(1000L),
        )
        val itemCompleted = LibraryManga(
            manga = mangaCompleted,
            categories = emptyList(),
            totalChapters = 200L,
            readCount = 200L, // 100% completed
            bookmarkCount = 5L,
            latestUpload = null,
            chapterFetchedAt = null,
            lastRead = Instant.fromEpochMilliseconds(1000L),
        )

        val mangaAbandoned = Manga.create().copy(
            id = 2L,
            title = "Boring Generic Story",
            genre = listOf("Harem", "Isekai"),
            favoriteAt = null,
        )
        val itemAbandoned = LibraryManga(
            manga = mangaAbandoned,
            categories = emptyList(),
            totalChapters = 50L,
            readCount = 2L, // dropped after 2 chapters
            bookmarkCount = 0L,
            latestUpload = null,
            chapterFetchedAt = null,
            lastRead = Instant.fromEpochMilliseconds(500L),
        )

        coEvery { getLibraryManga.await() } returns listOf(itemCompleted, itemAbandoned)
        coEvery { mangaRepository.getReadMangaNotInLibrary() } returns emptyList()
        coEvery { mangaRepository.getFavorites() } returns emptyList()
        every { historyRepository.getHistory("") } returns flowOf(emptyList())
        every { trackRepository.getTracksAsFlow() } returns flowOf(emptyList())

        val profile = tasteBuilder.buildTasteProfile()

        profile.totalLibraryCount shouldBe 2
        profile.completedMangaTitles.contains("sololeveling") shouldBe true
        profile.libraryMangaTitles.contains("sololeveling") shouldBe true

        // Completed genre tags should have top normalized weight (1.0)
        profile.tagWeights["System"] shouldBe 1.0
        profile.tagWeights["Dungeon"] shouldBe 1.0

        // Abandoned tags should have negligible / zero weight
        (profile.tagWeights["Isekai"] ?: 0.0) shouldBe 0.0
        profile.topTags.contains("System") shouldBe true
        profile.topFavoriteTitles.contains("Solo Leveling") shouldBe true
    }

    @Test
    fun `includes read-not-in-library, history, and tracked titles in libraryMangaTitles`() = runTest {
        coEvery { getLibraryManga.await() } returns emptyList()
        coEvery { mangaRepository.getReadMangaNotInLibrary() } returns listOf(
            Manga.create().copy(id = 10L, title = "[Asura Scans] Omniscient Reader's Viewpoint"),
        )
        coEvery { mangaRepository.getFavorites() } returns emptyList()
        every { historyRepository.getHistory("") } returns flowOf(
            listOf(
                mockk<HistoryWithRelations> {
                    every { title } returns "Tower of God: Season 2"
                },
            ),
        )
        every { trackRepository.getTracksAsFlow() } returns flowOf(
            listOf(
                Track(
                    id = 1L,
                    mangaId = 20L,
                    trackerId = 1L,
                    remoteId = 100L,
                    libraryId = null,
                    title = "The Beginning After the End",
                    lastChapterRead = 150.0,
                    totalChapters = 200L,
                    status = 1L,
                    score = 9.0,
                    remoteUrl = "",
                    startDate = null,
                    finishDate = null,
                    private = false,
                ),
            ),
        )

        val profile = tasteBuilder.buildTasteProfile()

        profile.libraryMangaTitles.contains("omniscientreadersviewpoint") shouldBe true
        profile.libraryMangaTitles.contains("towerofgod") shouldBe true
        profile.libraryMangaTitles.contains("beginningaftertheend") shouldBe true
    }

    @Test
    fun `computes formatWeights and tracker score adjustments`() = runTest {
        val manhwa = Manga.create().copy(
            id = 30L,
            title = "Solo Max-Level Newbie",
            genre = listOf("Manhwa", "Action", "Fantasy"),
            favoriteAt = Instant.fromEpochMilliseconds(1000L),
        )
        val droppedManga = Manga.create().copy(
            id = 31L,
            title = "Dropped Romance",
            genre = listOf("Manga", "Romance"),
            favoriteAt = Instant.fromEpochMilliseconds(500L),
        )
        coEvery { getLibraryManga.await() } returns listOf(
            LibraryManga(
                manga = manhwa,
                categories = emptyList(),
                totalChapters = 100L,
                readCount = 80L,
                bookmarkCount = 2L,
                latestUpload = null,
                chapterFetchedAt = null,
                lastRead = null,
            ),
            LibraryManga(
                manga = droppedManga,
                categories = emptyList(),
                totalChapters = 50L,
                readCount = 2L,
                bookmarkCount = 0L,
                latestUpload = null,
                chapterFetchedAt = null,
                lastRead = null,
            ),
        )
        coEvery { mangaRepository.getReadMangaNotInLibrary() } returns emptyList()
        coEvery { mangaRepository.getFavorites() } returns emptyList()
        every { historyRepository.getHistory("") } returns flowOf(emptyList())
        every { trackRepository.getTracksAsFlow() } returns flowOf(
            listOf(
                Track(
                    id = 10L,
                    mangaId = 30L,
                    trackerId = 2L,
                    remoteId = 200L,
                    libraryId = null,
                    title = "Solo Max-Level Newbie",
                    lastChapterRead = 80.0,
                    totalChapters = 100L,
                    status = 1L,
                    score = 9.0,
                    remoteUrl = "https://anilist.co/manga/200",
                    startDate = null,
                    finishDate = null,
                    private = false,
                ),
                Track(
                    id = 11L,
                    mangaId = 31L,
                    trackerId = 1L,
                    remoteId = 201L,
                    libraryId = null,
                    title = "Dropped Romance",
                    lastChapterRead = 2.0,
                    totalChapters = 50L,
                    status = 4L,
                    score = 3.0,
                    remoteUrl = "",
                    startDate = null,
                    finishDate = null,
                    private = false,
                ),
            ),
        )

        val profile = tasteBuilder.buildTasteProfile()

        profile.formatWeights["KR"] shouldBe 1.0
        profile.trackedAniListIds.contains("200") shouldBe true
        profile.seedPool.contains("Solo Max-Level Newbie") shouldBe true
        profile.seedPool.contains("Dropped Romance") shouldBe false
    }
}
