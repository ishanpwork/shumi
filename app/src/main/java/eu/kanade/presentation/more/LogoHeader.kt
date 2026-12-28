package eu.kanade.presentation.more

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import eu.kanade.domain.ui.model.AppIconMode
import eu.kanade.presentation.components.AdaptiveSheet
import eu.kanade.presentation.more.settings.widget.AppIconPreferenceWidget
import mihon.app.di.appGraph
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState

@Composable
fun LogoHeader(
    iconPadding: PaddingValues = PaddingValues(),
) {
    val context = LocalContext.current
    val uiPreferences = remember { context.appGraph.uiPreferences }
    val appIconMode by uiPreferences.appIconMode.collectAsState()
    var showIconPicker by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(appIconMode.brandMarkRes),
            contentDescription = stringResource(MR.strings.pref_app_icon),
            modifier = Modifier
                .padding(iconPadding)
                .size(84.dp)
                .clip(RoundedCornerShape(20.dp))
                .clickable { showIconPicker = true },
        )

        HorizontalDivider()
    }

    if (showIconPicker) {
        AdaptiveSheet(
            onDismissRequest = { showIconPicker = false },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = MaterialTheme.padding.medium),
            ) {
                Text(
                    text = stringResource(MR.strings.pref_app_icon),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
                )
                Spacer(modifier = Modifier.height(MaterialTheme.padding.small))
                AppIconPreferenceWidget(
                    value = appIconMode,
                    onItemClick = { selected ->
                        uiPreferences.appIconMode.set(selected)
                        AppIconMode.apply(context, selected)
                        showIconPicker = false
                    },
                )
            }
        }
    }
}
