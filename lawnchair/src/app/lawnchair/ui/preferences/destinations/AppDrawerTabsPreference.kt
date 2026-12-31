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
import app.lawnchair.data.tab.DrawerTab
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.ModalBottomSheetContent
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.LocalNavController
import app.lawnchair.ui.preferences.components.controls.ClickablePreference
import app.lawnchair.ui.preferences.components.controls.SwitchPreference
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import app.lawnchair.ui.preferences.components.reorderable.ReorderableDragHandle
import app.lawnchair.ui.preferences.components.reorderable.ReorderablePreferenceGroup
import app.lawnchair.ui.preferences.navigation.AppDrawerAppListToTab
import app.lawnchair.ui.preferences.navigation.AppDrawerTabFolders
import app.lawnchair.ui.theme.Symbols
import app.lawnchair.ui.util.bottomSheetHandler
import com.android.launcher3.R
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.android.msdl.data.model.MSDLToken

@Composable
fun AppDrawerTabsPreference(
    modifier: Modifier = Modifier,
) {
    val prefs2 = preferenceManager2()
    val tabsAdapter = prefs2.customDrawerTabs.getAdapter()
    val tabs = tabsAdapter.state.value
    val navController = LocalNavController.current
    val bottomSheetHandler = bottomSheetHandler
    val mMSDLPlayerWrapper = MSDLPlayerWrapper.INSTANCE.get(LocalContext.current)

    fun updateTabs(newTabs: List<DrawerTab>) {
        tabsAdapter.onChange(newTabs)
    }

    PreferenceLayout(
        label = stringResource(id = R.string.app_drawer_tabs_label),
        backArrowVisible = !LocalIsExpandedScreen.current,
        modifier = modifier,
    ) {
        PreferenceGroup(
            description = stringResource(id = R.string.app_drawer_tabs_description),
        ) {
            PreferenceTemplate(
                title = {
                    Text(
                        text = stringResource(id = R.string.app_drawer_tabs_add),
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
                        DrawerTabEditSheet(
                            titleRes = R.string.app_drawer_tabs_new_title,
                            initialName = "",
                            initialHideFromMain = true,
                            appCount = 0,
                            folderCount = 0,
                            showManageApps = false,
                            onSave = { name, hideFromMain ->
                                val trimmed = name.trim()
                                if (trimmed.isNotEmpty()) {
                                    val newTab = DrawerTab(
                                        name = trimmed,
                                        hideFromAllApps = hideFromMain,
                                    )
                                    updateTabs(tabs + newTab)
                                }
                            },
                            onManageApps = {},
                            onManageFolders = {},
                            onDismiss = { bottomSheetHandler.hide() },
                        )
                    }
                },
            )
        }

        if (tabs.isEmpty()) {
            PreferenceGroup {
                PreferenceTemplate(
                    title = {
                        Text(
                            text = stringResource(id = R.string.app_drawer_tabs_empty),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
            }
        } else {
            ReorderablePreferenceGroup(
                label = null,
                items = tabs,
                defaultList = tabs,
                onOrderChange = { updatedTabs ->
                    updateTabs(updatedTabs)
                },
            ) { tab, _, _ ->
                val interactionSource = remember { MutableInteractionSource() }
                DrawerTabItem(
                    tab = tab,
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
                            DrawerTabEditSheet(
                                titleRes = R.string.app_drawer_tabs_edit_title,
                                initialName = clicked.name,
                                initialHideFromMain = clicked.hideFromAllApps,
                                appCount = clicked.apps.size,
                                folderCount = clicked.folders.size,
                                showManageApps = true,
                                onSave = { name, hideFromMain ->
                                    val trimmed = name.trim()
                                    if (trimmed.isNotEmpty()) {
                                        updateTabs(
                                            tabs.map {
                                                if (it.id == clicked.id) {
                                                    it.copy(
                                                        name = trimmed,
                                                        hideFromAllApps = hideFromMain,
                                                    )
                                                } else {
                                                    it
                                                }
                                            },
                                        )
                                    }
                                },
                                onManageApps = {
                                    navController.navigate(AppDrawerAppListToTab(clicked.id))
                                    bottomSheetHandler.hide()
                                },
                                onManageFolders = {
                                    navController.navigate(AppDrawerTabFolders(clicked.id))
                                    bottomSheetHandler.hide()
                                },
                                onDismiss = { bottomSheetHandler.hide() },
                            )
                        }
                    },
                    onItemDelete = { toDelete ->
                        mMSDLPlayerWrapper.playToken(MSDLToken.SUCCESS)
                        updateTabs(tabs.filterNot { it.id == toDelete.id })
                    },
                )
            }
        }
    }
}

@Composable
private fun DrawerTabItem(
    tab: DrawerTab,
    onItemClick: (DrawerTab) -> Unit,
    onItemDelete: (DrawerTab) -> Unit,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    dragIndicator: @Composable () -> Unit,
) {
    val resources = LocalResources.current
    PreferenceTemplate(
        title = { Text(text = tab.name) },
        modifier = modifier,
        description = {
            Text(
                text = resources.getQuantityString(
                    R.plurals.apps_count,
                    tab.apps.size,
                    tab.apps.size,
                ),
            )
        },
        startWidget = {
            dragIndicator()
        },
        endWidget = {
            Row {
                IconButton(
                    onClick = { onItemDelete(tab) },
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
        onClick = { onItemClick(tab) },
        interactionSource = interactionSource,
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            draggedContainerColor = Color.Transparent,
            disabledContainerColor = Color.Transparent,
        ),
    )
}

@Composable
private fun DrawerTabEditSheet(
    titleRes: Int,
    initialName: String,
    initialHideFromMain: Boolean,
    appCount: Int,
    folderCount: Int,
    showManageApps: Boolean,
    onSave: (name: String, hideFromMain: Boolean) -> Unit,
    onManageApps: () -> Unit,
    onManageFolders: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var textFieldValue by remember(initialName) { mutableStateOf(TextFieldValue(initialName)) }
    var hideFromMain by remember(initialHideFromMain) { mutableStateOf(initialHideFromMain) }
    val resources = LocalResources.current

    ModalBottomSheetContent(
        modifier = modifier,
        title = { Text(stringResource(titleRes)) },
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
                    onSave(textFieldValue.text, hideFromMain)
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
            Spacer(modifier = Modifier.height(12.dp))
            PreferenceGroup(
                modifier = Modifier.padding(horizontal = 8.dp),
            ) {
                SwitchPreference(
                    checked = hideFromMain,
                    onCheckedChange = { hideFromMain = it },
                    label = stringResource(id = R.string.app_drawer_tabs_hide_from_main),
                )
                if (showManageApps) {
                    ClickablePreference(
                        label = stringResource(id = R.string.app_drawer_tabs_manage_apps),
                        subtitle = resources.getQuantityString(
                            R.plurals.apps_count,
                            appCount,
                            appCount,
                        ),
                        onClick = onManageApps,
                    )
                    ClickablePreference(
                        label = stringResource(id = R.string.app_drawer_tabs_manage_folders),
                        subtitle = resources.getQuantityString(
                            R.plurals.app_drawer_tab_folders_count,
                            folderCount,
                            folderCount,
                        ),
                        onClick = onManageFolders,
                    )
                }
            }
        }
    }
}
