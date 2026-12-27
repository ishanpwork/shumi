package eu.kanade.domain.ui.model

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.R
import tachiyomi.i18n.MR

/**
 * Selectable Shumi launcher and in-app brand presets for Hamsa and Mayura across Dark, Light, and Duochrome moods.
 */
enum class AppIconMode(
    val aliasClassName: String,
    val titleRes: StringResource,
    @param:DrawableRes val brandMarkRes: Int,
) {
    HAMSA_DARK(
        aliasClassName = "eu.kanade.tachiyomi.LauncherHamsaDark",
        titleRes = MR.strings.app_icon_hamsa_dark,
        brandMarkRes = R.drawable.shumi_brand_mark,
    ),
    HAMSA_LIGHT(
        aliasClassName = "eu.kanade.tachiyomi.LauncherHamsaLight",
        titleRes = MR.strings.app_icon_hamsa_light,
        brandMarkRes = R.drawable.shumi_brand_hamsa_light,
    ),
    HAMSA_DUOCHROME(
        aliasClassName = "eu.kanade.tachiyomi.LauncherHamsaDuochrome",
        titleRes = MR.strings.app_icon_hamsa_duochrome,
        brandMarkRes = R.drawable.shumi_brand_hamsa_duochrome,
    ),
    MAYURA_DARK(
        aliasClassName = "eu.kanade.tachiyomi.LauncherMayuraDark",
        titleRes = MR.strings.app_icon_mayura_dark,
        brandMarkRes = R.drawable.shumi_brand_mayura_dark,
    ),
    MAYURA_LIGHT(
        aliasClassName = "eu.kanade.tachiyomi.LauncherMayuraLight",
        titleRes = MR.strings.app_icon_mayura_light,
        brandMarkRes = R.drawable.shumi_brand_mayura_light,
    ),
    MAYURA_DUOCHROME(
        aliasClassName = "eu.kanade.tachiyomi.LauncherMayuraDuochrome",
        titleRes = MR.strings.app_icon_mayura_duochrome,
        brandMarkRes = R.drawable.shumi_brand_mayura_duochrome,
    ),
    ;

    companion object {
        /**
         * Switches the active launcher `<activity-alias>` in place, enabling [mode] before disabling all other presets.
         */
        fun apply(context: Context, mode: AppIconMode) {
            val pm = context.packageManager
            val packageName = context.packageName
            pm.setComponentEnabledSetting(
                ComponentName(packageName, mode.aliasClassName),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
            entries.forEach { other ->
                if (other != mode) {
                    pm.setComponentEnabledSetting(
                        ComponentName(packageName, other.aliasClassName),
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP,
                    )
                }
            }
        }
    }
}
