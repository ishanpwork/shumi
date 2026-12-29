package eu.kanade.domain.ui.model

import android.app.Activity
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.annotation.DrawableRes
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.R
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR

/**
 * Selectable Shumi launcher and in-app brand presets for Hamsa and Surya across Dark, Light, and Duochrome moods.
 */
enum class AppIconMode(
    val aliasClassName: String,
    val titleRes: StringResource,
    @param:DrawableRes val brandMarkRes: Int,
    @param:DrawableRes val smallIconRes: Int,
    val splashBackgroundColorHex: Long,
) {
    HAMSA_DARK(
        aliasClassName = "eu.kanade.tachiyomi.LauncherHamsaDark",
        titleRes = MR.strings.app_icon_hamsa_dark,
        brandMarkRes = R.drawable.shumi_brand_mark,
        smallIconRes = R.drawable.ic_shumi,
        splashBackgroundColorHex = 0xFF0E1117,
    ),
    HAMSA_LIGHT(
        aliasClassName = "eu.kanade.tachiyomi.LauncherHamsaLight",
        titleRes = MR.strings.app_icon_hamsa_light,
        brandMarkRes = R.drawable.shumi_brand_hamsa_light,
        smallIconRes = R.drawable.ic_shumi,
        splashBackgroundColorHex = 0xFFF4EFE6,
    ),
    HAMSA_DUOCHROME(
        aliasClassName = "eu.kanade.tachiyomi.LauncherHamsaDuochrome",
        titleRes = MR.strings.app_icon_hamsa_duochrome,
        brandMarkRes = R.drawable.shumi_brand_hamsa_duochrome,
        smallIconRes = R.drawable.ic_shumi,
        splashBackgroundColorHex = 0xFF0E1320,
    ),
    SURYA_DARK(
        aliasClassName = "eu.kanade.tachiyomi.LauncherSuryaDark",
        titleRes = MR.strings.app_icon_surya_dark,
        brandMarkRes = R.drawable.shumi_brand_surya_dark,
        smallIconRes = R.drawable.ic_shumi_surya,
        splashBackgroundColorHex = 0xFF111217,
    ),
    SURYA_LIGHT(
        aliasClassName = "eu.kanade.tachiyomi.LauncherSuryaLight",
        titleRes = MR.strings.app_icon_surya_light,
        brandMarkRes = R.drawable.shumi_brand_surya_light,
        smallIconRes = R.drawable.ic_shumi_surya,
        splashBackgroundColorHex = 0xFFF5F1E7,
    ),
    SURYA_DUOCHROME(
        aliasClassName = "eu.kanade.tachiyomi.LauncherSuryaDuochrome",
        titleRes = MR.strings.app_icon_surya_duochrome,
        brandMarkRes = R.drawable.shumi_brand_surya_duochrome,
        smallIconRes = R.drawable.ic_shumi_surya,
        splashBackgroundColorHex = 0xFF111319,
    ),
    ;

    fun decodeBrandBitmap(context: Context): Bitmap? {
        return BitmapFactory.decodeResource(context.resources, brandMarkRes)
    }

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
            if (context is Activity) {
                applyTaskDescription(context, mode)
            }
        }

        fun applyTaskDescription(activity: Activity, mode: AppIconMode) {
            val label = activity.stringResource(MR.strings.app_name)
            val description = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ActivityManager.TaskDescription.Builder()
                    .setLabel(label)
                    .setIcon(mode.brandMarkRes)
                    .build()
            } else {
                createLegacyTaskDescription(activity, label, mode)
            }
            activity.setTaskDescription(description)
        }

        @Suppress("DEPRECATION")
        private fun createLegacyTaskDescription(
            activity: Activity,
            label: String,
            mode: AppIconMode,
        ): ActivityManager.TaskDescription {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ActivityManager.TaskDescription(label, mode.brandMarkRes)
            } else {
                ActivityManager.TaskDescription(label, mode.decodeBrandBitmap(activity))
            }
        }
    }
}
