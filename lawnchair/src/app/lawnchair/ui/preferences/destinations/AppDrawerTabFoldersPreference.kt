package app.lawnchair.ui.preferences.destinations

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.lawnchair.data.tab.DrawerTabFolder
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.ModalBottomSheetContent
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.LocalNavController
import app.lawnchair.ui.preferences.components.controls.ClickablePreference
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import app.lawnchair.ui.preferences.components.reorderable.ReorderableDragHandle
import app.lawnchair.ui.preferences.components.reorderable.ReorderablePreferenceGroup
import app.lawnchair.ui.preferences.navigation.AppDrawerAppListToTab
import app.lawnchair.ui.theme.Symbols
import app.lawnchair.ui.util.bottomSheetHandler
import com.android.launcher3.R
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.android.msdl.data.model.MSDLToken

@Composable
fun AppDrawerTabFoldersPreference(
    tabId: String,
    modifier: Modifier = Modifier,
) {
    val prefs2 = preferenceManager2()
    val tabsAdapter = prefs2.customDrawerTabs.getAdapter()
    val tabs = tabsAdapter.state.value
    val tab = remember(tabs, tabId) { tabs.find { it.id == tabId } }
    val folders = tab?.folders ?: emptyList()
    val navController = LocalNavController.current
    val bottomSheetHandler = bottomSheetHandler
    val mMSDLPlayerWrapper = MSDLPlayerWrapper.INSTANCE.get(LocalContext.current)

    fun updateFolders(newFolders: List<DrawerTabFolder>) {
        if (tab == null) return
        tabsAdapter.onChange(
            tabs.map { if (it.id == tab.id) it.copy(folders = newFolders) else it },
        )
    }

    PreferenceLayout(
        label = tab?.name ?: stringResource(id = R.string.app_drawer_tabs_manage_folders),
        backArrowVisible = !LocalIsExpandedScreen.current,
        modifier = modifier,
    ) {
        PreferenceGroup(heading = stringResource(id = R.string.folders_label)) {
            PreferenceTemplate(
                title = {
                    Text(
                        text = stringResource(id = R.string.add_folder),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                },
                startWidget = {
                    Icon(
                        imageVector = Symbols.Add,
                        contentDescription = null,
                    )
                },
                onClick = {
                    mMSDLPlayerWrapper.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                    bottomSheetHandler.show {
                        TabFolderEditSheet(
                            initialName = stringResource(id = R.string.my_folder_label),
                            appCount = 0,
                            showManageApps = false,
                            onSave = { name ->
                                val trimmed = name.trim()
                                if (trimmed.isNotEmpty()) {
                                    updateFolders(folders + DrawerTabFolder(name = trimmed))
                                }
                            },
                            onManageApps = {},
                            onDismiss = { bottomSheetHandler.hide() },
                        )
                    }
                },
            )
        }

        if (folders.isEmpty()) {
            PreferenceGroup {
                PreferenceTemplate(
                    title = {
                        Text(
                            text = stringResource(id = R.string.app_drawer_tabs_folders_empty),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
            }
        } else {
            ReorderablePreferenceGroup(
                label = null,
                items = folders,
                defaultList = folders,
                onOrderChange = { updated -> updateFolders(updated) },
            ) { folder, _, _ ->
                val interactionSource = remember { MutableInteractionSource() }
                TabFolderItem(
                    folder = folder,
                    interactionSource = interactionSource,
                    dragIndicator = {
                        ReorderableDragHandle(
                            interactionSource = interactionSource,
                            scope = this,
                        )
                    },
                    onItemClick = { clicked ->
                        mMSDLPlayerWrapper.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                        bottomSheetHandler.show {
                            TabFolderEditSheet(
                                initialName = clicked.name,
                                appCount = clicked.apps.size,
                                showManageApps = true,
                                onSave = { name ->
                                    val trimmed = name.trim()
                                    if (trimmed.isNotEmpty()) {
                                        updateFolders(
                                            folders.map {
                                                if (it.id == clicked.id) it.copy(name = trimmed) else it
                                            },
                                        )
                                    }
                                },
                                onManageApps = {
                                    navController.navigate(AppDrawerAppListToTab(tabId, clicked.id))
                                    bottomSheetHandler.hide()
                                },
                                onDismiss = { bottomSheetHandler.hide() },
                            )
                        }
                    },
                    onItemDelete = { toDelete ->
                        mMSDLPlayerWrapper.playToken(MSDLToken.SUCCESS)
                        updateFolders(folders.filterNot { it.id == toDelete.id })
                    },
                )
            }
        }
    }
}

@Composable
private fun TabFolderItem(
    folder: DrawerTabFolder,
    onItemClick: (DrawerTabFolder) -> Unit,
    onItemDelete: (DrawerTabFolder) -> Unit,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    dragIndicator: @Composable () -> Unit,
) {
    val resources = LocalResources.current
    PreferenceTemplate(
        title = { Text(text = folder.name) },
        modifier = modifier,
        description = {
            Text(
                text = resources.getQuantityString(
                    R.plurals.apps_count,
                    folder.apps.size,
                    folder.apps.size,
                ),
            )
        },
        startWidget = { dragIndicator() },
        endWidget = {
            Row {
                IconButton(
                    onClick = { onItemDelete(folder) },
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        imageVector = Symbols.Delete,
                        contentDescription = stringResource(id = R.string.action_delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        onClick = { onItemClick(folder) },
        interactionSource = interactionSource,
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            draggedContainerColor = Color.Transparent,
            disabledContainerColor = Color.Transparent,
        ),
    )
}

@Composable
private fun TabFolderEditSheet(
    initialName: String,
    appCount: Int,
    showManageApps: Boolean,
    onSave: (name: String) -> Unit,
    onManageApps: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var textFieldValue by remember(initialName) { mutableStateOf(TextFieldValue(initialName)) }
    val resources = LocalResources.current

    ModalBottomSheetContent(
        modifier = modifier,
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(android.R.string.cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(textFieldValue.text)
                    onDismiss()
                },
                enabled = textFieldValue.text.isNotBlank(),
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(android.R.string.ok))
            }
        },
    ) {
        Column {
            OutlinedTextField(
                value = textFieldValue,
                onValueChange = { textFieldValue = it },
                label = { Text(text = stringResource(id = R.string.label)) },
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                singleLine = true,
                isError = textFieldValue.text.isBlank(),
            )
            if (showManageApps) {
                Spacer(modifier = Modifier.height(12.dp))
                PreferenceGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) {
                    ClickablePreference(
                        label = stringResource(id = R.string.folder_manage_apps),
                        subtitle = resources.getQuantityString(
                            R.plurals.apps_count,
                            appCount,
                            appCount,
                        ),
                        onClick = onManageApps,
                    )
                }
            }
        }
    }
}
