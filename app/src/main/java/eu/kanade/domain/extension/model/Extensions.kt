package eu.kanade.domain.extension.model

import eu.kanade.tachiyomi.extension.model.Extension

data class ExtensionAttentionItem(
    val extension: Extension.Installed,
    val isOrphaned: Boolean,
    val isBroken: Boolean,
    val isNotLoaded: Boolean,
    val dependentMangaIds: List<Long>,
) {
    val isLockedByMigration: Boolean
        get() = dependentMangaIds.isNotEmpty()
}

data class Extensions(
    val updates: List<Extension.Installed>,
    val loaded: List<Extension.Loaded>,
    val available: List<Extension.Available>,
    val notLoaded: List<Extension.NotLoaded>,
    val attentionNeeded: List<ExtensionAttentionItem> = emptyList(),
)
