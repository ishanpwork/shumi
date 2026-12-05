package tachiyomi.domain.recommendation.interactor

import dev.zacsweers.metro.Inject
import tachiyomi.domain.recommendation.model.Recommendation
import tachiyomi.domain.recommendation.model.TasteProfile
import tachiyomi.domain.recommendation.repository.RecommendationRepository

@Inject
class GetRecommendations(
    private val repository: RecommendationRepository,
) {
    suspend fun await(forceRefresh: Boolean = false): List<Recommendation> {
        return repository.getRecommendations(forceRefresh)
    }

    suspend fun awaitFeed(forceRefresh: Boolean = false): Pair<TasteProfile, List<Recommendation>> {
        return repository.getRecommendationFeed(forceRefresh)
    }

    suspend fun getTasteProfile(): TasteProfile {
        return repository.getTasteProfile()
    }

    suspend fun dismiss(title: String) {
        repository.dismissRecommendation(title)
    }

    suspend fun markAsAlreadyRead(recommendation: Recommendation) {
        repository.markAsAlreadyRead(recommendation)
    }

    suspend fun markNotInterested(recommendation: Recommendation) {
        repository.markNotInterested(recommendation)
    }

    suspend fun undoDismiss(recommendation: Recommendation) {
        repository.undoDismiss(recommendation)
    }

    suspend fun clearDismissed() {
        repository.clearDismissed()
    }

    suspend fun getDismissedCount(): Int {
        return repository.getDismissedCount()
    }

    suspend fun like(title: String) {
        repository.likeRecommendation(title)
    }
}
