package eu.kanade.tachiyomi.ui.foryou

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.domain.foryou.ForYouPreferences
import eu.kanade.tachiyomi.data.recommendation.TitleNormalizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.core.navigation.GlobalSearchRoute
import mihon.core.navigation.Navigator
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.recommendation.interactor.GetRecommendations
import tachiyomi.domain.recommendation.model.Recommendation

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class ForYouViewModel(
    private val getRecommendations: GetRecommendations,
    private val getLibraryManga: GetLibraryManga,
    private val forYouPreferences: ForYouPreferences,
) : ViewModel() {

    private val _state = MutableStateFlow(
        ForYouState(
            isGeminiEnabled = forYouPreferences.geminiEnabled.get(),
            geminiApiKey = forYouPreferences.geminiApiKey.get(),
        ),
    )
    val state: StateFlow<ForYouState> = _state.asStateFlow()

    val snackbarHostState = SnackbarHostState()

    init {
        observeLibraryChanges()
        loadRecommendations(forceRefresh = false)
    }

    private fun observeLibraryChanges() {
        viewModelScope.launch {
            getLibraryManga.subscribe().collectLatest { libraryItems ->
                if (libraryItems.isEmpty() || _state.value.recommendations.isEmpty()) return@collectLatest
                val liveLibraryVariants = mutableSetOf<String>()
                for (item in libraryItems) {
                    liveLibraryVariants.addAll(TitleNormalizer.extractVariants(item.manga.title))
                }
                _state.update { current ->
                    val filtered = current.recommendations.filterNot { rec ->
                        val candVariants = mutableSetOf<String>().apply {
                            addAll(TitleNormalizer.extractVariants(rec.title))
                            rec.alternativeTitles.forEach { addAll(TitleNormalizer.extractVariants(it)) }
                        }
                        TitleNormalizer.isMatch(candVariants, liveLibraryVariants)
                    }
                    if (filtered.size == current.recommendations.size) {
                        current
                    } else {
                        current.copy(recommendations = filtered)
                    }
                }
            }
        }
    }

    fun refresh() {
        loadRecommendations(forceRefresh = true)
    }

    private fun loadRecommendations(forceRefresh: Boolean) {
        viewModelScope.launch {
            _state.update {
                if (forceRefresh) {
                    it.copy(isRefreshing = true, errorMessage = null)
                } else {
                    it.copy(isLoading = true, errorMessage = null)
                }
            }

            try {
                val (taste, recs) = getRecommendations.awaitFeed(forceRefresh)
                val dismissedCount = getRecommendations.getDismissedCount()

                _state.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        recommendations = recs,
                        tasteProfile = taste,
                        dismissedCount = dismissedCount,
                        errorMessage = null,
                    )
                }
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to load for you recommendations" }
                _state.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = e.message ?: "Failed to load recommendations",
                    )
                }
            }
        }
    }

    fun selectTagFilter(tag: String?) {
        _state.update {
            val newFilter = if (it.selectedTagFilter == tag) null else tag
            it.copy(selectedTagFilter = newFilter)
        }
    }

    fun selectFormatFilter(format: String?) {
        _state.update {
            val newFilter = if (it.selectedFormatFilter == format) null else format
            it.copy(selectedFormatFilter = newFilter)
        }
    }

    fun setShowProfileDialog(show: Boolean) {
        _state.update { it.copy(showProfileDialog = show) }
    }

    fun selectRecommendation(recommendation: Recommendation?) {
        _state.update { it.copy(selectedRecommendation = recommendation) }
    }

    fun markAsAlreadyRead(recommendation: Recommendation) {
        dismissWithUndo(
            recommendation = recommendation,
            message = "Marked \"${recommendation.title}\" as already read",
        ) {
            getRecommendations.markAsAlreadyRead(recommendation)
        }
    }

    fun markNotInterested(recommendation: Recommendation) {
        dismissWithUndo(
            recommendation = recommendation,
            message = "Hid \"${recommendation.title}\"",
        ) {
            getRecommendations.markNotInterested(recommendation)
        }
    }

    private fun dismissWithUndo(
        recommendation: Recommendation,
        message: String,
        persistAction: suspend () -> Unit,
    ) {
        viewModelScope.launch {
            val previousIndex = _state.value.recommendations.indexOfFirst { it.id == recommendation.id }
            persistAction()
            val updatedCount = getRecommendations.getDismissedCount()

            _state.update { current ->
                val updated = current.recommendations.filterNot { it.id == recommendation.id }
                current.copy(
                    recommendations = updated,
                    dismissedCount = updatedCount,
                    selectedRecommendation = if (current.selectedRecommendation?.id == recommendation.id) {
                        null
                    } else {
                        current.selectedRecommendation
                    },
                )
            }

            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = "Undo",
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) {
                getRecommendations.undoDismiss(recommendation)
                val restoredCount = getRecommendations.getDismissedCount()
                _state.update { current ->
                    val list = current.recommendations.toMutableList()
                    val insertAt = if (previousIndex in 0..list.size) previousIndex else list.size
                    if (list.none { it.id == recommendation.id }) {
                        list.add(insertAt, recommendation)
                    }
                    current.copy(
                        recommendations = list,
                        dismissedCount = restoredCount,
                    )
                }
            }
        }
    }

    fun setShowProfileDialog(show: Boolean) {
        _state.update { it.copy(showProfileDialog = show) }
    }

    fun setShowGeminiSettingsDialog(show: Boolean) {
        _state.update { it.copy(showGeminiSettingsDialog = show) }
    }

    fun saveGeminiSettings(enabled: Boolean, apiKey: String) {
        val trimmedKey = apiKey.trim()
        forYouPreferences.geminiEnabled.set(enabled)
        forYouPreferences.geminiApiKey.set(trimmedKey)
        _state.update {
            it.copy(
                isGeminiEnabled = enabled,
                geminiApiKey = trimmedKey,
                showGeminiSettingsDialog = false,
            )
        }
        loadRecommendations(forceRefresh = true)
    }

    fun clearGeminiApiKey() {
        forYouPreferences.geminiApiKey.set("")
        _state.update {
            it.copy(
                geminiApiKey = "",
                showGeminiSettingsDialog = false,
            )
        }
        loadRecommendations(forceRefresh = true)
    }

    fun clearDismissed() {
        viewModelScope.launch {
            getRecommendations.clearDismissed()
            _state.update {
                it.copy(
                    dismissedCount = 0,
                    showProfileDialog = false,
                )
            }
            loadRecommendations(forceRefresh = true)
        }
    }

    fun searchInSources(recommendation: Recommendation, navigator: Navigator) {
        _state.update { it.copy(selectedRecommendation = null) }
        navigator.push(GlobalSearchRoute(searchQuery = recommendation.title))
    }
}
