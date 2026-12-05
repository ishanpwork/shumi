package eu.kanade.tachiyomi.ui.foryou

import androidx.compose.runtime.Immutable
import tachiyomi.domain.recommendation.model.Recommendation
import tachiyomi.domain.recommendation.model.TasteProfile

@Immutable
data class ForYouState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val recommendations: List<Recommendation> = emptyList(),
    val tasteProfile: TasteProfile? = null,
    val selectedTagFilter: String? = null,
    val selectedFormatFilter: String? = null,
    val selectedRecommendation: Recommendation? = null,
    val dismissedCount: Int = 0,
    val showProfileDialog: Boolean = false,
    val showGeminiSettingsDialog: Boolean = false,
    val isGeminiEnabled: Boolean = true,
    val geminiApiKey: String = "",
    val errorMessage: String? = null,
) {
    val isGeminiActive: Boolean
        get() = isGeminiEnabled && geminiApiKey.isNotBlank()
    val filteredRecommendations: List<Recommendation>
        get() = recommendations.filter { rec ->
            val formatOk = selectedFormatFilter.isNullOrBlank() ||
                rec.countryOfOrigin.equals(selectedFormatFilter, ignoreCase = true)
            val tagOk = selectedTagFilter.isNullOrBlank() ||
                rec.seedMangaTitle?.equals(selectedTagFilter, ignoreCase = true) == true ||
                rec.primaryMatchingTags.any { it.equals(selectedTagFilter, ignoreCase = true) } ||
                rec.allTags.any { it.equals(selectedTagFilter, ignoreCase = true) }
            formatOk && tagOk
        }

    val availableFormats: List<String>
        get() = listOf("KR", "JP", "CN").filter { code ->
            recommendations.any { it.countryOfOrigin == code }
        }

    val availableSeeds: List<String>
        get() = recommendations.mapNotNull { it.seedMangaTitle }.distinct().take(6)

    val availableTags: List<String>
        get() = recommendations.flatMap { it.primaryMatchingTags }.distinct().take(8)
}
