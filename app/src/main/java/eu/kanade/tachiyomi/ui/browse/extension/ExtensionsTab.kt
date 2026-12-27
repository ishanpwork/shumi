package eu.kanade.tachiyomi.ui.browse.extension

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.browse.ExtensionScreen
import eu.kanade.presentation.browse.PrivateExtensionUninstallDialog
import eu.kanade.presentation.browse.UnsupportedExtensionDialog
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.components.SearchToolbar
import eu.kanade.presentation.components.TabContent
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.util.ExtensionLoader
import eu.kanade.tachiyomi.util.system.isPackageInstalled
import mihon.core.navigation.ExtensionDetailsRoute
import mihon.core.navigation.ExtensionFilterRoute
import mihon.core.navigation.ExtensionStoresRoute
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.MigrationListRoute
import mihon.core.navigation.WebViewRoute
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun ExtensionsScreenRoute() {
    val navigator = LocalNavigator.current
    val extensionsViewModel = metroViewModel<ExtensionsViewModel>()
    val searchQuery by extensionsViewModel.searchQuery.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { scrollBehavior ->
            SearchToolbar(
                titleContent = {
                    eu.kanade.presentation.components.AppBarTitle(
                        stringResource(MR.strings.label_extensions),
                    )
                },
                navigateUp = navigator::pop,
                searchQuery = searchQuery,
                onChangeSearchQuery = extensionsViewModel::search,
                actions = {
                    AppBarActions(
                        listOf(
                            AppBar.OverflowAction(
                                title = stringResource(MR.strings.action_filter),
                                onClick = { navigator.push(ExtensionFilterRoute) },
                            ),
                            AppBar.OverflowAction(
                                title = stringResource(MR.strings.extensionStores),
                                onClick = { navigator.push(ExtensionStoresRoute) },
                            ),
                        ),
                    )
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { contentPadding ->
        ExtensionsBody(
            extensionsViewModel = extensionsViewModel,
            contentPadding = contentPadding,
        )
    }
}

@Composable
fun extensionsTab(
    extensionsViewModel: ExtensionsViewModel,
): TabContent {
    val navigator = LocalNavigator.current
    val updatesCount by extensionsViewModel.updatesCount.collectAsStateWithLifecycle()

    return TabContent(
        titleRes = MR.strings.label_extensions,
        badgeNumber = updatesCount.takeIf { it > 0 },
        searchEnabled = true,
        actions = listOf(
            AppBar.OverflowAction(
                title = stringResource(MR.strings.action_filter),
                onClick = { navigator.push(ExtensionFilterRoute) },
            ),
            AppBar.OverflowAction(
                title = stringResource(MR.strings.extensionStores),
                onClick = { navigator.push(ExtensionStoresRoute) },
            ),
        ),
        content = { contentPadding, _ ->
            ExtensionsBody(
                extensionsViewModel = extensionsViewModel,
                contentPadding = contentPadding,
            )
        },
    )
}

@Composable
private fun ExtensionsBody(
    extensionsViewModel: ExtensionsViewModel,
    contentPadding: PaddingValues,
) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current

    var privateExtensionToUninstall by remember { mutableStateOf<Extension.Installed?>(null) }
    var showUnsupportedDialog by remember { mutableStateOf(false) }
    val installExtension = { extension: Extension.Available ->
        if (extension.libVersion in ExtensionLoader.SUPPORTED_LIB_VERSIONS) {
            extensionsViewModel.installExtension(extension)
        } else {
            showUnsupportedDialog = true
        }
    }

    val state by extensionsViewModel.state.collectAsStateWithLifecycle()

    BackHandler(enabled = state.searchQuery != null) {
        extensionsViewModel.search(null)
    }

    ExtensionScreen(
        state = state,
        contentPadding = contentPadding,
        searchQuery = state.searchQuery,
        onLongClickItem = { extension ->
            when (extension) {
                is Extension.Available -> installExtension(extension)
                is Extension.Installed -> {
                    if (context.isPackageInstalled(extension.pkgName)) {
                        extensionsViewModel.uninstallExtension(extension)
                    } else {
                        privateExtensionToUninstall = extension
                    }
                }
            }
        },
        onClickItemCancel = extensionsViewModel::cancelInstallUpdateExtension,
        onClickUpdateAll = extensionsViewModel::updateAllExtensions,
        onOpenWebView = { extension ->
            extension.sources.getOrNull(0)?.let {
                navigator.push(
                    WebViewRoute(
                        url = it.baseUrl,
                        initialTitle = it.name,
                        sourceId = it.id,
                    ),
                )
            }
        },
        onInstallExtension = installExtension,
        onOpenExtension = { navigator.push(ExtensionDetailsRoute(it.pkgName)) },
        onTrustExtension = { extensionsViewModel.trustExtension(it) },
        onUninstallExtension = { extensionsViewModel.uninstallExtension(it) },
        onUpdateExtension = extensionsViewModel::updateExtension,
        onAutoMigrateManga = { mangaIds ->
            if (mangaIds.isNotEmpty()) {
                navigator.push(MigrationListRoute(mangaIds, null))
            }
        },
        onCleanUpUnused = extensionsViewModel::cleanUpUnusedExtensions,
        onRefresh = extensionsViewModel::findAvailableExtensions,
    )

    privateExtensionToUninstall?.let { extension ->
        PrivateExtensionUninstallDialog(
            extension = extension,
            onConfirm = {
                extensionsViewModel.uninstallExtension(extension)
            },
            onDismissRequest = {
                privateExtensionToUninstall = null
            },
        )
    }

    if (showUnsupportedDialog) {
        UnsupportedExtensionDialog(
            onDismissRequest = { showUnsupportedDialog = false },
        )
    }
}
