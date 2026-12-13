package app.lawnchair.override

import android.os.Process
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lawnchair.data.folder.FolderEntry
import app.lawnchair.data.folder.service.FolderService
import app.lawnchair.preferences2.asState
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.LawnchairAlertDialog
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import com.android.launcher3.R
import com.android.launcher3.util.ComponentKey
import kotlinx.coroutines.launch

@Composable
fun DrawerFolderMembershipSection(
    componentKey: ComponentKey,
    modifier: Modifier = Modifier,
) {
    if (componentKey.user != Process.myUserHandle()) return

    val prefs2 = preferenceManager2()
    val drawerList by prefs2.drawerList.asState()
    if (!drawerList) return

    val hideSingleAppFolders by prefs2.hideSingleAppFolders.asState()
    val context = LocalContext.current
    val resources = LocalResources.current
    val folderService = remember(context) { FolderService.INSTANCE.get(context) }
    val folders by remember(folderService) { folderService.getFoldersFlow() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val keyString = componentKey.toString()

    var showCreateDialog by remember { mutableStateOf(false) }

    val hasCheckedSingleAppFolder = hideSingleAppFolders && folders.any { folder ->
        folder.itemComponentKeys.size == 1 && keyString in folder.itemComponentKeys
    }

    PreferenceGroup(
        heading = stringResource(R.string.app_drawer_folder),
        description = stringResource(R.string.app_drawer_folder_single_app_hint),
        showDescription = hasCheckedSingleAppFolder,
        modifier = modifier,
    ) {
        if (folders.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                folders.forEach { folder ->
                    DrawerFolderCheckboxRow(
                        folder = folder,
                        checked = keyString in folder.itemComponentKeys,
                        countLabel = resources.getQuantityString(
                            R.plurals.apps_count,
                            folder.itemComponentKeys.size,
                            folder.itemComponentKeys.size,
                        ),
                        onCheckedChange = { shouldContain ->
                            scope.launch {
                                if (shouldContain) {
                                    folderService.addItemToFolder(folder.id, keyString)
                                } else {
                                    folderService.removeItemFromFolder(folder.id, keyString)
                                }
                            }
                        },
                    )
                }
            }
        }
        PreferenceTemplate(
            title = {
                Text(
                    text = stringResource(R.string.add_folder),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            startWidget = {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            onClick = { showCreateDialog = true },
        )
    }

    if (showCreateDialog) {
        CreateDrawerFolderDialog(
            onDismiss = { showCreateDialog = false },
            onConfirm = { title ->
                showCreateDialog = false
                scope.launch {
                    folderService.createFolderWithItem(title, keyString)
                }
            },
        )
    }
}

@Composable
private fun DrawerFolderCheckboxRow(
    folder: FolderEntry,
    checked: Boolean,
    countLabel: String,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    PreferenceTemplate(
        title = { Text(text = folder.title) },
        description = { Text(text = countLabel) },
        contentModifier = Modifier.semantics {
            role = Role.Checkbox
            toggleableState = ToggleableState(checked)
        },
        endWidget = {
            Checkbox(
                checked = checked,
                onCheckedChange = null,
            )
        },
        onClick = { onCheckedChange(!checked) },
        modifier = modifier,
    )
}

@Composable
private fun CreateDrawerFolderDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val defaultName = stringResource(R.string.my_folder_label)
    var title by remember { mutableStateOf(defaultName) }
    val trimmed = title.trim()

    LawnchairAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.add_folder)) },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                singleLine = true,
                label = { Text(text = stringResource(R.string.label)) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = { if (trimmed.isNotEmpty()) onConfirm(trimmed) },
                enabled = trimmed.isNotEmpty(),
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(text = stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(text = stringResource(android.R.string.cancel))
            }
        },
    )
}
