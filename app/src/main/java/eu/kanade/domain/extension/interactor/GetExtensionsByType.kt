package eu.kanade.domain.extension.interactor

import dev.zacsweers.metro.Inject
import eu.kanade.domain.extension.model.ExtensionAttentionItem
import eu.kanade.domain.extension.model.Extensions
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.source.SourceHealthTracker
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import tachiyomi.domain.manga.interactor.GetLibraryManga

@Inject
class GetExtensionsByType(
    private val preferences: SourcePreferences,
    private val extensionManager: ExtensionManager,
    private val sourceHealthTracker: SourceHealthTracker,
    private val getLibraryManga: GetLibraryManga,
) {

    fun subscribe(): Flow<Extensions> {
        val enabledContentWarnings = preferences.enabledContentWarnings.get()

        return combine(
            preferences.enabledLanguages.changes(),
            extensionManager.loadedExtensionsFlow,
            extensionManager.notLoadedExtensionsFlow,
            extensionManager.availableExtensionsFlow,
            combine(
                sourceHealthTracker.brokenSourceIdsFlow,
                getLibraryManga.subscribe(),
                ::Pair,
            ),
        ) { enabledLanguages, _loaded, _notLoaded, _available, (brokenSourceIds, libraryManga) ->
            val byName = compareBy<Extension, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
            val mangaBySource = libraryManga.groupBy({ it.manga.source }, { it.manga.id })

            val (loadedUpdates, loadedNonUpdating) = _loaded.partition { it.hasUpdate }
            val (notLoadedUpdates, notLoadedNonUpdating) = _notLoaded.partition { it.hasUpdate }

            val updates = (loadedUpdates + notLoadedUpdates).sortedWith(byName)

            val (stashedLoaded, healthyLoaded) = loadedNonUpdating.partition { ext ->
                ext.isObsolete || (ext.sources.isNotEmpty() && ext.sources.all { it.id in brokenSourceIds })
            }
            val (stashedNotLoaded, promptNotLoaded) = notLoadedNonUpdating.partition { ext ->
                ext.reason !is Extension.NotLoaded.Reason.Untrusted
            }

            val attentionNeeded = (
                stashedLoaded.map { ext ->
                    val sourceIds = ext.sources.map { it.id }
                    val dependentIds = sourceIds.flatMap { mangaBySource[it].orEmpty() }.distinct()
                    ExtensionAttentionItem(
                        extension = ext,
                        isOrphaned = ext.isObsolete,
                        isBroken = ext.sources.isNotEmpty() && ext.sources.all { it.id in brokenSourceIds },
                        isNotLoaded = false,
                        dependentMangaIds = dependentIds,
                    )
                } + stashedNotLoaded.map { ext ->
                    ExtensionAttentionItem(
                        extension = ext,
                        isOrphaned = false,
                        isBroken = false,
                        isNotLoaded = true,
                        dependentMangaIds = emptyList(),
                    )
                }
                ).sortedWith(
                    compareBy<ExtensionAttentionItem> { !it.isLockedByMigration }
                        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.extension.name },
                )

            val installedSignatures = (_loaded + _notLoaded).groupBy({ it.pkgName }, { it.signatures })
            val available = _available
                .filter { extension ->
                    installedSignatures[extension.pkgName].orEmpty().none { extension.store.signingKey in it } &&
                        extension.contentWarning in enabledContentWarnings
                }
                .flatMap { ext ->
                    ext.sources.filter { it.lang in enabledLanguages }
                        .map {
                            ext.copy(
                                name = it.name,
                                lang = it.lang,
                                pkgName = "${ext.pkgName}-${it.id}",
                                sources = listOf(it),
                            )
                        }
                }
                .sortedWith(
                    compareBy<Extension.Available, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
                        .thenBy { it.store.signingKey },
                )

            Extensions(
                updates = updates,
                loaded = healthyLoaded.sortedWith(byName),
                available = available,
                notLoaded = promptNotLoaded.sortedWith(byName),
                attentionNeeded = attentionNeeded,
            )
        }
    }
}
