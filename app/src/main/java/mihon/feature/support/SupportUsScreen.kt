package mihon.feature.support

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.more.LogoHeader
import eu.kanade.presentation.more.settings.widget.TextPreferenceWidget
import mihon.core.navigation.LocalNavigator
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.OpenInNew
import mihon.icons.materialsymbols.rounded.BugReport
import mihon.icons.materialsymbols.rounded.Download
import mihon.icons.simpleicons.Github
import mihon.icons.simpleicons.SimpleIcons
import tachiyomi.core.common.Constants
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun SupportUsScreen() {
    val navigator = LocalNavigator.current
    val uriHandler = LocalUriHandler.current

    Scaffold(
        topBar = {
            AppBar(
                title = stringResource(MR.strings.label_support_us),
                navigateUp = navigator::pop,
            )
        },
    ) { paddingValues ->
        Column(
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(
                    remember(paddingValues) {
                        object : PaddingValues {
                            override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp {
                                return paddingValues.calculateLeftPadding(layoutDirection) +
                                    MaterialTheme.padding.medium
                            }

                            override fun calculateTopPadding(): Dp = 0.dp

                            override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp {
                                return paddingValues.calculateRightPadding(layoutDirection) +
                                    MaterialTheme.padding.medium
                            }

                            override fun calculateBottomPadding(): Dp = 0.dp
                        }
                    },
                ),
        ) {
            Spacer(modifier = Modifier.height(paddingValues.calculateTopPadding()))

            LogoHeader(
                iconPadding = PaddingValues(vertical = 20.dp),
            )

            Text(
                text = stringResource(MR.strings.supportUsScreen_intro),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = MaterialTheme.padding.small),
            )

            SupportItem(
                icon = SimpleIcons.Github,
                title = stringResource(MR.strings.supportUsScreen_starGithubTitle),
                subtitle = stringResource(MR.strings.supportUsScreen_starGithubSubtitle),
                onClick = { uriHandler.openUri(Constants.URL_GITHUB_REPO) },
            )

            SupportItem(
                icon = MaterialSymbols.Rounded.BugReport,
                title = stringResource(MR.strings.supportUsScreen_feedbackTitle),
                subtitle = stringResource(MR.strings.supportUsScreen_feedbackSubtitle),
                onClick = { uriHandler.openUri(Constants.URL_GITHUB_ISSUES) },
            )

            SupportItem(
                icon = MaterialSymbols.Rounded.Download,
                title = stringResource(MR.strings.supportUsScreen_releasesTitle),
                subtitle = stringResource(MR.strings.supportUsScreen_releasesSubtitle),
                onClick = { uriHandler.openUri(Constants.URL_GITHUB_RELEASES) },
            )

            Text(
                text = stringResource(MR.strings.supportUsScreen_thanksFooter),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(
                    horizontal = MaterialTheme.padding.small,
                    vertical = MaterialTheme.padding.extraSmall,
                ),
            )

            Spacer(modifier = Modifier.height(paddingValues.calculateBottomPadding()))
        }
    }
}

@Composable
private fun SupportItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Card {
        TextPreferenceWidget(
            title = title,
            subtitle = subtitle,
            icon = icon,
            widget = {
                Icon(
                    imageVector = MaterialSymbols.AutoMirroredRounded.OpenInNew,
                    contentDescription = null,
                )
            },
            onPreferenceClick = onClick,
        )
    }
}
