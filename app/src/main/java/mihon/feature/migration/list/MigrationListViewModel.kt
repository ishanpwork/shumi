package mihon.feature.migration.list

import androidx.annotation.FloatRange
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactoryKey
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.source.SourceHealthTracker
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.getNameForMangaInfo
import eu.kanade.tachiyomi.source.isLocalOrStub
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.domain.migration.usecases.MigrateMangaUseCase
import mihon.domain.source.interactor.UpdateMangaFromRemote
import mihon.feature.migration.list.models.MigratingManga
import mihon.feature.migration.list.models.MigratingManga.SearchResult
import mihon.feature.migration.list.search.MigrationCandidateScorer
import mihon.feature.migration.list.search.MigrationCandidateScorer.ChapterMetrics
import mihon.feature.migration.list.search.MigrationCandidateScorer.PickOutcome
import mihon.feature.migration.list.search.MigrationCandidateScorer.ScoredCandidate
import mihon.feature.migration.list.search.SmartSourceSearchEngine
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.model.legacyLang
import tachiyomi.domain.source.service.SourceManager

@AssistedInject
class MigrationListViewModel(
    @Assisted mangaIds: Collection<Long>,
    @Assisted extraSearchQuery: String?,
    private val preferences: SourcePreferences,
    private val sourceManager: SourceManager,
    private val sourceHealthTracker: SourceHealthTracker,
    private val extensionManager: ExtensionManager,
    private val getManga: GetManga,
    private val networkToLocalManga: NetworkToLocalManga,
    private val getChaptersByMangaId: GetChaptersByMangaId,
    private val migrateManga: MigrateMangaUseCase,
    private val updateMangaFromRemote: UpdateMangaFromRemote,
) : ViewModel() {

    val state: StateFlow<MigrationListViewModel.State>
        field = MutableStateFlow<MigrationListViewModel.State>(State())

    @AssistedFactory
    @ManualViewModelAssistedFactoryKey
    @ContributesIntoMap(AppScope::class)
    interface Factory : ManualViewModelAssistedFactory {
        fun create(mangaIds: Collection<Long>, extraSearchQuery: String?): MigrationListViewModel
    }

    private val smartSearchEngine = SmartSourceSearchEngine(extraSearchQuery)

    val items
        inline get() = state.value.items

    private val hideUnmatched = preferences.migrationHideUnmatched.get()
    private val hideWithoutUpdates = preferences.migrationHideWithoutUpdates.get()

    private val navigateBackChannel = Channel<Unit>()
    val navigateBackEvent = navigateBackChannel.receiveAsFlow()

    private val failedMigrationChannel = Channel<Int>(Channel.BUFFERED)
    val failedMigrationEvent = failedMigrationChannel.receiveAsFlow()

    private var migrateJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val manga = mangaIds
                .map {
                    async {
                        val manga = getManga.await(it) ?: return@async null
                        val metrics = getChapterMetrics(it)
                        MigratingManga(
                            manga = manga,
                            chapterCount = metrics.chapterCount,
                            latestChapter = metrics.latestChapter,
                            missingChapterCount = metrics.missingChapterCount,
                            source = sourceManager.getOrStub(manga.source).getNameForMangaInfo(preferences),
                            parentContext = viewModelScope.coroutineContext,
                        )
                    }
                }
                .awaitAll()
                .filterNotNull()
            state.update { it.copy(items = manga) }
            runMigrations(manga)
        }
    }

    private suspend fun getChapterMetrics(id: Long): ChapterMetrics {
        return MigrationCandidateScorer.extractChapterMetrics(getChaptersByMangaId.await(id))
    }

    private suspend fun Manga.toSuccessSearchResult(metrics: ChapterMetrics? = null): SearchResult.Success {
        val resolved = metrics ?: getChapterMetrics(id)
        val sourceName = sourceManager.getOrStub(source).getNameForMangaInfo(preferences)
        return SearchResult.Success(
            manga = this,
            chapterCount = resolved.chapterCount,
            latestChapter = resolved.latestChapter,
            missingChapterCount = resolved.missingChapterCount,
            source = sourceName,
        )
    }

    private suspend fun resolveTargetSources(
        brokenSourceIds: Set<Long>,
        obsoleteSourceIds: Set<Long>,
    ): List<Source> {
        val configured = preferences.migrationSources.get()
            .mapNotNull { sourceManager.get(it) }
            .filterNot { it.isLocalOrStub() }
        if (configured.isNotEmpty()) {
            val healthyConfigured = configured.filterNot { it.id in brokenSourceIds || it.id in obsoleteSourceIds }
            return healthyConfigured.ifEmpty { configured }
        }
        val enabledLanguages = preferences.enabledLanguages.get()
        val disabledIds = preferences.disabledSources.get().mapNotNullTo(HashSet()) { it.toLongOrNull() }
        return sourceManager.getOnlineSources()
            .filter {
                it.legacyLang in enabledLanguages &&
                    it.id !in disabledIds &&
                    it.id !in brokenSourceIds &&
                    it.id !in obsoleteSourceIds
            }
    }

    private suspend fun runMigrations(mangas: List<MigratingManga>) {
        val prioritizeByChapters = preferences.migrationPrioritizeByChapters.get()
        val keepCurrentIfNoBetter = preferences.migrationKeepCurrentIfNoBetter.get()
        val deepSearchMode = preferences.migrationDeepSearchMode.get()

        val brokenSourceIds = sourceHealthTracker.getBrokenSourceIds()
        val obsoleteSourceIds = extensionManager.getLoadedExtensions()
            .asSequence()
            .filter { it.isObsolete }
            .flatMap { ext -> ext.sources.asSequence().map { it.id } }
            .toSet()

        val sources = resolveTargetSources(brokenSourceIds, obsoleteSourceIds)

        for (manga in mangas) {
            if (!currentCoroutineContext().isActive) break
            if (manga.manga.id !in state.value.mangaIds) continue
            if (manga.searchResult.value != SearchResult.Searching) continue
            if (!manga.migrationScope.isActive) continue

            val currentMetrics = ChapterMetrics(
                chapterCount = manga.chapterCount,
                missingChapterCount = manga.missingChapterCount,
                latestChapter = manga.latestChapter,
                latestUploadMs = 0L,
            )
            val isCurrentHealthy = sourceManager.get(manga.manga.source) != null &&
                manga.manga.source !in brokenSourceIds &&
                manga.manga.source !in obsoleteSourceIds

            val outcome: PickOutcome<Pair<Manga, ChapterMetrics>> = try {
                manga.migrationScope.async {
                    if (prioritizeByChapters) {
                        val sourceSemaphore = Semaphore(5)
                        val candidates = sources
                            .filterNot { it.id == manga.manga.source }
                            .map { source ->
                                async innerAsync@{
                                    sourceSemaphore.withPermit {
                                        val found = searchSource(manga.manga, source, deepSearchMode)
                                            ?: return@innerAsync null
                                        if (found.second.chapterCount == 0) return@innerAsync null
                                        val similarity = MigrationCandidateScorer.computeTitleSimilarity(
                                            targetTitle = manga.manga.title,
                                            candidateTitle = found.first.title,
                                        )
                                        ScoredCandidate(
                                            value = found,
                                            metrics = found.second,
                                            titleSimilarity = similarity,
                                        )
                                    }
                                }
                            }
                            .awaitAll()
                            .filterNotNull()

                        MigrationCandidateScorer.pickBestCandidate(
                            current = currentMetrics,
                            isCurrentHealthy = isCurrentHealthy,
                            keepCurrentIfNoBetter = keepCurrentIfNoBetter,
                            candidates = candidates,
                        )
                    } else {
                        var firstMatch: Pair<Manga, ChapterMetrics>? = null
                        for (source in sources) {
                            if (source.id == manga.manga.source) continue
                            val result = searchSource(manga.manga, source, deepSearchMode)
                            if (result != null && result.second.chapterCount > 0) {
                                firstMatch = result
                                break
                            }
                        }
                        if (firstMatch != null) {
                            PickOutcome.UseCandidate(firstMatch)
                        } else if (keepCurrentIfNoBetter && isCurrentHealthy && currentMetrics.chapterCount > 0) {
                            PickOutcome.KeepCurrent
                        } else {
                            PickOutcome.NotFound
                        }
                    }
                }
                    .await()
            } catch (_: CancellationException) {
                continue
            }

            when (outcome) {
                is PickOutcome.UseCandidate -> {
                    val chosen = outcome.candidate
                    if (chosen.first.thumbnailUrl == null) {
                        try {
                            val _ = updateMangaFromRemote(
                                chosen.first,
                                updateDetails = true,
                                manualFetch = true,
                            ).getOrThrow()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                        }
                    }
                    manga.searchResult.value = chosen.first.toSuccessSearchResult(chosen.second)
                    if (hideWithoutUpdates &&
                        isCurrentHealthy &&
                        (chosen.second.latestChapter ?: 0.0) <= (manga.latestChapter ?: 0.0)
                    ) {
                        removeManga(manga)
                    }
                }
                PickOutcome.KeepCurrent -> {
                    manga.searchResult.value = SearchResult.KeptCurrent
                }
                PickOutcome.NotFound -> {
                    manga.searchResult.value = SearchResult.NotFound
                    if (hideUnmatched) {
                        removeManga(manga)
                    }
                }
            }

            updateMigrationProgress()
        }
    }

    private suspend fun searchSource(
        manga: Manga,
        source: Source,
        deepSearchMode: Boolean,
    ): Pair<Manga, ChapterMetrics>? {
        return try {
            val searchResult = if (deepSearchMode) {
                smartSearchEngine.deepSearch(source, manga.title)
            } else {
                smartSearchEngine.regularSearch(source, manga.title)
            }

            if (searchResult == null || (searchResult.url == manga.url && source.id == manga.source)) return null

            val localManga = networkToLocalManga(searchResult)
            try {
                val _ = updateMangaFromRemote(localManga, updateChapters = true).getOrThrow()
                sourceHealthTracker.recordSuccess(source.id)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                sourceHealthTracker.recordFailure(source.id)
                logcat(LogPriority.ERROR, e)
            }
            localManga to getChapterMetrics(localManga.id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun updateMigrationProgress() {
        val currentItems = items
        state.update { state ->
            state.copy(
                finishedCount = currentItems.count { it.searchResult.value != SearchResult.Searching },
                readyCount = currentItems.count { it.searchResult.value is SearchResult.Success },
                migrationComplete = migrationComplete(currentItems),
            )
        }
        if (currentItems.isEmpty()) {
            navigateBack()
        }
    }

    private fun migrationComplete(currentItems: List<MigratingManga> = items) =
        currentItems.all { it.searchResult.value != SearchResult.Searching } &&
            currentItems.any { it.searchResult.value is SearchResult.Success }

    fun useMangaForMigration(current: Long, target: Long, onMissingChapters: () -> Unit) {
        val migratingManga = items.find { it.manga.id == current } ?: return
        migratingManga.searchResult.value = SearchResult.Searching
        viewModelScope.launch(Dispatchers.IO) {
            val result = migratingManga.migrationScope.async {
                val manga = getManga.await(target) ?: return@async null
                try {
                    val source = sourceManager.get(manga.source) ?: return@async null
                    updateMangaFromRemote(source = source, manga = manga, updateChapters = true).getOrThrow().manga
                } catch (_: Exception) {
                    null
                }
            }
                .await()

            if (result == null) {
                migratingManga.searchResult.value = SearchResult.NotFound
                updateMigrationProgress()
                withContext(Dispatchers.Main) { onMissingChapters() }
                return@launch
            }

            migratingManga.searchResult.value = result.toSuccessSearchResult()
            updateMigrationProgress()
        }
    }

    fun migrateMangas() {
        migrateMangas(replace = true)
    }

    fun copyMangas() {
        migrateMangas(replace = false)
    }

    private fun migrateMangas(replace: Boolean) {
        migrateJob = viewModelScope.launch(Dispatchers.IO) {
            state.update { it.copy(dialog = Dialog.Progress(0f)) }
            val snapshot = items.toList()
            val migratedIds = HashSet<Long>()
            var failedCount = 0
            try {
                snapshot.forEachIndexed { index, manga ->
                    try {
                        ensureActive()
                        val target = (manga.searchResult.value as? SearchResult.Success)?.manga
                        if (target != null) {
                            val result = migrateManga(
                                current = manga.manga,
                                target = target,
                                replace = replace,
                                fetchTargetChapters = false,
                            )
                            if (result.isSuccess) {
                                migratedIds.add(manga.manga.id)
                            } else {
                                failedCount++
                            }
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        failedCount++
                        logcat(LogPriority.WARN, throwable = e)
                    }
                    state.update {
                        it.copy(
                            dialog = Dialog.Progress(
                                ((index + 1).toFloat() / snapshot.size.coerceAtLeast(1)).coerceIn(0f, 1f),
                            ),
                        )
                    }
                }

                if (migratedIds.isNotEmpty()) {
                    state.update { current ->
                        current.copy(items = current.items.filterNot { it.manga.id in migratedIds })
                    }
                }

                if (failedCount > 0) {
                    updateMigrationProgress()
                    failedMigrationChannel.send(failedCount)
                } else {
                    navigateBack()
                }
            } finally {
                state.update { it.copy(dialog = null) }
                migrateJob = null
            }
        }
    }

    fun cancelMigrate() {
        migrateJob?.cancel()
        migrateJob = null
    }

    private suspend fun navigateBack() {
        navigateBackChannel.send(Unit)
    }

    fun migrateNow(mangaId: Long, replace: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val manga = items.find { it.manga.id == mangaId } ?: return@launch
            val target = (manga.searchResult.value as? SearchResult.Success)?.manga ?: return@launch
            val result = migrateManga(
                current = manga.manga,
                target = target,
                replace = replace,
                fetchTargetChapters = false,
            )
            if (result.isSuccess) {
                removeManga(mangaId)
            } else {
                failedMigrationChannel.send(1)
            }
        }
    }

    fun removeManga(mangaId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val item = items.find { it.manga.id == mangaId } ?: return@launch
            removeManga(item)
            item.migrationScope.cancel()
            updateMigrationProgress()
        }
    }

    private fun removeManga(item: MigratingManga) {
        state.update { it.copy(items = items.toMutableList().apply { remove(item) }) }
    }

    override fun onCleared() {
        items.forEach {
            it.migrationScope.cancel()
        }
    }

    fun showMigrateDialog(copy: Boolean) {
        val currentItems = items
        val readyCount = currentItems.count { it.searchResult.value is SearchResult.Success }
        state.update { state ->
            state.copy(
                dialog = Dialog.Migrate(
                    copy = copy,
                    totalCount = readyCount,
                    skippedCount = currentItems.size - readyCount,
                ),
            )
        }
    }

    fun showExitDialog() {
        state.update {
            it.copy(dialog = Dialog.Exit)
        }
    }

    fun dismissDialog() {
        state.update { it.copy(dialog = null) }
    }

    data class ChapterInfo(
        val latestChapter: Double?,
        val chapterCount: Int,
    )

    sealed interface Dialog {
        data class Migrate(val copy: Boolean, val totalCount: Int, val skippedCount: Int) : Dialog
        data class Progress(@FloatRange(0.0, 1.0) val progress: Float) : Dialog
        data object Exit : Dialog
    }

    data class State(
        val items: List<MigratingManga> = listOf(),
        val finishedCount: Int = 0,
        val readyCount: Int = 0,
        val migrationComplete: Boolean = false,
        val dialog: Dialog? = null,
    ) {
        val mangaIds: List<Long> = items.map { it.manga.id }
    }
}
