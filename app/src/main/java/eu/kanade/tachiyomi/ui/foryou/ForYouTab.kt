package eu.kanade.tachiyomi.ui.foryou

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.foryou.ForYouScreen

@Composable
fun ForYouTab() {
    val navigator = mihon.core.navigation.LocalNavigator.current
    val viewModel = metroViewModel<ForYouViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()

    ForYouScreen(
        state = state,
        snackbarHostState = viewModel.snackbarHostState,
        onRefresh = viewModel::refresh,
        onSelectTagFilter = viewModel::selectTagFilter,
        onSelectFormatFilter = viewModel::selectFormatFilter,
        onSelectRecommendation = viewModel::selectRecommendation,
        onSearchInSources = { rec -> viewModel.searchInSources(rec, navigator) },
        onMarkAsAlreadyRead = viewModel::markAsAlreadyRead,
        onMarkNotInterested = viewModel::markNotInterested,
        onToggleProfileDialog = viewModel::setShowProfileDialog,
        onClearDismissed = viewModel::clearDismissed,
        onToggleGeminiSettingsDialog = viewModel::setShowGeminiSettingsDialog,
        onSaveGeminiSettings = viewModel::saveGeminiSettings,
        onClearGeminiKey = viewModel::clearGeminiApiKey,
    )
}
