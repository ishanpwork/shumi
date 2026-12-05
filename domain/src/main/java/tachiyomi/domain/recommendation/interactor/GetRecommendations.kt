package tachiyomi.domain.recommendation.interactor

import dev.zacsweers.metro.Inject
import tachiyomi.domain.recommendation.model.Recommendation
import tachiyomi.domain.recommendation.repository.RecommendationRepository

@Inject
class GetRecommendations(
    private val repository: RecommendationRepository,
) {
    suspend fun await(forceRefresh: Boolean = false): List<Recommendation> {
        return repository.getRecommendations(forceRefresh)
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
