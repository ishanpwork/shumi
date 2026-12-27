package eu.kanade.tachiyomi.core.security

import dev.icerock.moko.resources.StringResource
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getAndSet
import tachiyomi.core.common.preference.getEnum
import tachiyomi.i18n.MR

@Inject
@SingleIn(AppScope::class)
class SecurityPreferences(
    preferenceStore: PreferenceStore,
) {

    val useAuthenticator: Preference<Boolean> = preferenceStore.getBoolean("use_biometric_lock", false)

    val lockAppAfter: Preference<Int> = preferenceStore.getInt("lock_app_after", 0)

    val secureScreen: Preference<SecureScreenMode> = preferenceStore.getEnum(
        "secure_screen_v2",
        SecureScreenMode.INCOGNITO,
    )

    val hideNotificationContent: Preference<Boolean> = preferenceStore.getBoolean("hide_notification_content", false)

    val hiddenMangaIds: Preference<Set<String>> = preferenceStore.getStringSet("hidden_manga_ids", emptySet())

    fun isMangaHidden(mangaId: Long): Boolean = mangaId.toString() in hiddenMangaIds.get()

    fun setMangaHidden(mangaIds: Collection<Long>, hidden: Boolean) {
        if (mangaIds.isEmpty()) return
        val keys = mangaIds.map { it.toString() }.toSet()
        hiddenMangaIds.getAndSet { current ->
            if (hidden) current + keys else current - keys
        }
    }

    /**
     * For app lock. Will be set when there is a pending timed lock.
     * Otherwise, this pref should be deleted.
     */
    val lastAppClosed: Preference<Long> = preferenceStore.getLong(
        Preference.appStateKey("last_app_closed"),
        0,
    )

    enum class SecureScreenMode(val titleRes: StringResource) {
        ALWAYS(MR.strings.lock_always),
        INCOGNITO(MR.strings.pref_incognito_mode),
        NEVER(MR.strings.lock_never),
    }

    companion object {
        /**
         * Masks a hidden comic title while preserving up to the first 3 characters for quick recognition.
         */
        fun maskHiddenTitle(title: String): String {
            val trimmed = title.trim()
            if (trimmed.isEmpty()) return "\u2022\u2022\u2022"
            val visible = trimmed.take(3)
            val maskCount = (trimmed.length - visible.length).coerceIn(3, 8)
            return visible + "\u2022".repeat(maskCount)
        }
    }
}
