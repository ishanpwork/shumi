package eu.kanade.presentation.foryou

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarTitle
import eu.kanade.presentation.foryou.components.RecommendationCard
import eu.kanade.presentation.foryou.components.RecommendationDetailDialog
import eu.kanade.tachiyomi.ui.foryou.ForYouState
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Delete
import mihon.icons.materialsymbols.rounded.Person
import mihon.icons.materialsymbols.rounded.Refresh
import mihon.icons.materialsymbols.rounded.Settings
import tachiyomi.domain.recommendation.model.Recommendation
import tachiyomi.domain.recommendation.model.TasteProfile
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.LoadingScreen

@Composable
fun ForYouScreen(
    state: ForYouState,
    snackbarHostState: SnackbarHostState,
    onRefresh: () -> Unit,
    onSelectTagFilter: (String?) -> Unit,
    onSelectFormatFilter: (String?) -> Unit,
    onSelectRecommendation: (Recommendation?) -> Unit,
    onSearchInSources: (Recommendation) -> Unit,
    onMarkAsAlreadyRead: (Recommendation) -> Unit,
    onMarkNotInterested: (Recommendation) -> Unit,
    onToggleProfileDialog: (Boolean) -> Unit,
    onClearDismissed: () -> Unit,
    onToggleGeminiSettingsDialog: (Boolean) -> Unit,
    onSaveGeminiSettings: (Boolean, String) -> Unit,
    onClearGeminiKey: () -> Unit,
) {
    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                titleContent = { AppBarTitle("For You") },
                scrollBehavior = scrollBehavior,
                actions = {
                    IconButton(onClick = { onToggleProfileDialog(true) }) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Person,
                            contentDescription = "Taste Profile",
                        )
                    }
                    IconButton(onClick = { onToggleGeminiSettingsDialog(true) }) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Settings,
                            contentDescription = "Gemini AI Settings",
                            tint = if (state.isGeminiActive) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Refresh,
                            contentDescription = "Refresh Recommendations",
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { contentPadding ->
        PullRefresh(
            refreshing = state.isRefreshing,
            enabled = !state.isLoading,
            onRefresh = onRefresh,
            indicatorPadding = contentPadding,
        ) {
            when {
                state.isLoading -> {
                    LoadingScreen(modifier = Modifier.padding(contentPadding))
                }
                state.recommendations.isEmpty() -> {
                    EmptyScreen(
                        message = if (state.errorMessage != null) {
                            "Unable to load recommendations: ${state.errorMessage}"
                        } else {
                            "No recommendations available yet. Read a few chapters in your library to train your " +
                                "taste profile!"
                        },
                        modifier = Modifier.padding(contentPadding),
                    )
                }
                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(contentPadding),
                    ) {
                        // Format, Seed & Tag filter chips row
                        val hasFilters = state.availableFormats.size > 1 ||
                            state.availableSeeds.isNotEmpty() ||
                            state.availableTags.isNotEmpty()
                        if (hasFilters) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilterChip(
                                    selected = state.selectedTagFilter == null && state.selectedFormatFilter == null,
                                    onClick = {
                                        onSelectTagFilter(null)
                                        onSelectFormatFilter(null)
                                    },
                                    label = { Text("All") },
                                    colors = FilterChipDefaults.filterChipColors(),
                                )

                                if (state.availableFormats.size > 1) {
                                    state.availableFormats.forEach { code ->
                                        val label = when (code) {
                                            "KR" -> "Manhwa"
                                            "JP" -> "Manga"
                                            "CN" -> "Manhua"
                                            else -> code
                                        }
                                        FilterChip(
                                            selected = state.selectedFormatFilter == code,
                                            onClick = { onSelectFormatFilter(code) },
                                            label = { Text(label) },
                                        )
                                    }
                                }

                                state.availableSeeds.forEach { seed ->
                                    FilterChip(
                                        selected = state.selectedTagFilter == seed,
                                        onClick = { onSelectTagFilter(seed) },
                                        label = { Text("✨ $seed") },
                                    )
                                }

                                state.availableTags.forEach { tag ->
                                    FilterChip(
                                        selected = state.selectedTagFilter == tag,
                                        onClick = { onSelectTagFilter(tag) },
                                        label = { Text(tag) },
                                    )
                                }
                            }
                        }

                        // Recommendations List
                        val filtered = state.filteredRecommendations
                        if (filtered.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(32.dp),
                            ) {
                                Text(
                                    text = "No titles match the active filters",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 8.dp,
                                    bottom = 80.dp,
                                ),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                items(
                                    items = filtered,
                                    key = { it.id },
                                ) { rec ->
                                    RecommendationCard(
                                        recommendation = rec,
                                        onClick = { onSelectRecommendation(rec) },
                                        onSearchInSources = { onSearchInSources(rec) },
                                        onDismiss = { onMarkNotInterested(rec) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Detail Dialog
        state.selectedRecommendation?.let { selectedRec ->
            RecommendationDetailDialog(
                recommendation = selectedRec,
                onDismissRequest = { onSelectRecommendation(null) },
                onSearchInSources = { onSearchInSources(selectedRec) },
                onMarkAsRead = {
                    onMarkAsAlreadyRead(selectedRec)
                    onSelectRecommendation(null)
                },
                onNotInterested = {
                    onMarkNotInterested(selectedRec)
                    onSelectRecommendation(null)
                },
            )
        }

        // Taste Profile Summary Dialog
        if (state.showProfileDialog) {
            TasteProfileDialog(
                tasteProfile = state.tasteProfile,
                dismissedCount = state.dismissedCount,
                onDismissRequest = { onToggleProfileDialog(false) },
                onClearDismissed = onClearDismissed,
            )
        }

        // Gemini AI Settings Dialog
        if (state.showGeminiSettingsDialog) {
            GeminiSettingsDialog(
                initialEnabled = state.isGeminiEnabled,
                initialApiKey = state.geminiApiKey,
                onDismissRequest = { onToggleGeminiSettingsDialog(false) },
                onSave = onSaveGeminiSettings,
                onClearKey = onClearGeminiKey,
            )
        }
    }
}

@Composable
private fun GeminiSettingsDialog(
    initialEnabled: Boolean,
    initialApiKey: String,
    onDismissRequest: () -> Unit,
    onSave: (Boolean, String) -> Unit,
    onClearKey: () -> Unit,
) {
    var enabled by remember(initialEnabled) { mutableStateOf(initialEnabled) }
    var apiKey by remember(initialApiKey) { mutableStateOf(initialApiKey) }
    var showKey by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text("Gemini AI Recommendations") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Paste a free Google AI Studio API key to blend Gemini Flash picks into your For You " +
                        "feed. Every suggestion is still verified against AniList and filtered against your library.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Enable Gemini AI Mode",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (enabled && apiKey.isNotBlank()) {
                                "Active (6h disk cache, falls back automatically)"
                            } else if (enabled) {
                                "Waiting for API key (using AniList engine)"
                            } else {
                                "Disabled (using AniList engine)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = { enabled = it },
                    )
                }

                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("Google AI Studio API Key") },
                    placeholder = { Text("AIza...") },
                    singleLine = true,
                    visualTransformation = if (showKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        TextButton(onClick = { showKey = !showKey }) {
                            Text(if (showKey) "Hide" else "Show")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(
                    text = "Stored privately on this device (excluded from backups).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        dismissButton = {
            Row {
                if (initialApiKey.isNotBlank() || apiKey.isNotBlank()) {
                    TextButton(
                        onClick = {
                            apiKey = ""
                            onClearKey()
                        },
                    ) {
                        Text("Clear Key")
                    }
                }
                TextButton(onClick = onDismissRequest) {
                    Text("Cancel")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(enabled, apiKey) }) {
                Text("Save & Refresh")
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TasteProfileDialog(
    tasteProfile: TasteProfile?,
    dismissedCount: Int,
    onDismissRequest: () -> Unit,
    onClearDismissed: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text("Your Reading Taste Profile") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (tasteProfile == null) {
                    Text(
                        text = "Loading taste profile...",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Text(
                        text = "Built from ${tasteProfile.totalLibraryCount} library entries; " +
                            "excluding ${tasteProfile.libraryMangaTitles.size} matched title variants " +
                            "(library, history, read chapters, and trackers).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (tasteProfile.formatWeights.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Format Affinity",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            val formatSummary = tasteProfile.formatWeights.entries
                                .sortedByDescending { it.value }
                                .joinToString("  •  ") { (code, weight) ->
                                    val name = when (code) {
                                        "KR" -> "Manhwa"
                                        "CN" -> "Manhua"
                                        "JP" -> "Manga"
                                        else -> code
                                    }
                                    "$name ${(weight * 100).toInt()}%"
                                }
                            Text(
                                text = formatSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (tasteProfile.topTags.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Top Learned Genres & Themes",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                tasteProfile.topTags.take(12).forEach { tag ->
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(MaterialTheme.colorScheme.primaryContainer)
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                    ) {
                                        Text(
                                            text = tag,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (tasteProfile.seedPool.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Seed Series Pool (Top ${tasteProfile.seedPool.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = tasteProfile.seedPool.take(8).joinToString(", "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    Text(
                        text = "Hidden / Dismissed Series: $dismissedCount",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        },
        dismissButton = {
            if (dismissedCount > 0) {
                TextButton(onClick = onClearDismissed) {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.Delete,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Reset Hidden")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text("Done")
            }
        },
    )
}
