package tachiyomi.domain.recommendation.repository

import tachiyomi.domain.recommendation.model.Recommendation
import tachiyomi.domain.recommendation.model.TasteProfile

interface RecommendationRepository {
    suspend fun getTasteProfile(): TasteProfile
    suspend fun getRecommendations(forceRefresh: Boolean = false): List<Recommendation>
    suspend fun getRecommendationFeed(forceRefresh: Boolean = false): Pair<TasteProfile, List<Recommendation>>
    suspend fun dismissRecommendation(title: String)
    suspend fun markAsAlreadyRead(recommendation: Recommendation)
    suspend fun markNotInterested(recommendation: Recommendation)
    suspend fun undoDismiss(recommendation: Recommendation)
    suspend fun clearDismissed()
    suspend fun getDismissedCount(): Int
    suspend fun likeRecommendation(title: String)
}
