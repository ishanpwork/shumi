package eu.kanade.tachiyomi.data.source

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getAndSet

/**
 * Tracks consecutive chapter/fetch failures per source so persistently failing sources can be
 * surfaced in the Broken/Orphaned drawer and deprioritized during automated migration.
 */
@Inject
@SingleIn(AppScope::class)
class SourceHealthTracker(
    preferenceStore: PreferenceStore,
) {
    private val failuresPref = preferenceStore.getStringSet("source_health_failures", emptySet())

    val brokenSourceIdsFlow: Flow<Set<Long>> = failuresPref.changes()
        .map { entries -> decodeFailures(entries).filterValues { it >= FAILURE_THRESHOLD }.keys }

    fun recordSuccess(sourceId: Long) {
        val current = decodeFailures(failuresPref.get())
        if (sourceId !in current) return
        failuresPref.getAndSet { entries ->
            val updated = decodeFailures(entries).toMutableMap()
            updated.remove(sourceId)
            encodeFailures(updated)
        }
    }

    fun recordFailure(sourceId: Long) {
        failuresPref.getAndSet { entries ->
            val updated = decodeFailures(entries).toMutableMap()
            val next = (updated[sourceId] ?: 0) + 1
            updated[sourceId] = next.coerceAtMost(MAX_RECORDED_FAILURES)
            encodeFailures(updated)
        }
    }

    fun isSourceBroken(sourceId: Long): Boolean {
        return (decodeFailures(failuresPref.get())[sourceId] ?: 0) >= FAILURE_THRESHOLD
    }

    fun getBrokenSourceIds(): Set<Long> {
        return decodeFailures(failuresPref.get())
            .filterValues { it >= FAILURE_THRESHOLD }
            .keys
    }

    fun resetSource(sourceId: Long) {
        recordSuccess(sourceId)
    }

    private fun decodeFailures(entries: Set<String>): Map<Long, Int> {
        if (entries.isEmpty()) return emptyMap()
        val result = HashMap<Long, Int>(entries.size)
        for (entry in entries) {
            val parts = entry.split("|", limit = 2)
            if (parts.size != 2) continue
            val id = parts[0].toLongOrNull() ?: continue
            val count = parts[1].toIntOrNull() ?: continue
            if (count > 0) {
                result[id] = count
            }
        }
        return result
    }

    private fun encodeFailures(map: Map<Long, Int>): Set<String> {
        return map.entries.mapTo(HashSet(map.size)) { (id, count) -> "$id|$count" }
    }

    companion object {
        const val FAILURE_THRESHOLD = 3
        private const val MAX_RECORDED_FAILURES = 20
    }
}
