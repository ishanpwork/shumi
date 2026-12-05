package eu.kanade.domain.foryou

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

@Inject
@SingleIn(AppScope::class)
class ForYouPreferences(
    preferenceStore: PreferenceStore,
) {
    val geminiEnabled: Preference<Boolean> = preferenceStore.getBoolean("foryou_gemini_enabled", true)

    val geminiApiKey: Preference<String> = preferenceStore.getString(
        Preference.privateKey("foryou_gemini_api_key"),
        "",
    )
}
