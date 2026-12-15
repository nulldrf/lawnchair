package app.lawnchair.ui.preferences.components.search

import android.Manifest
import android.app.Application
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lawnchair.preferences.PreferenceAdapter
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.LawnchairAlertDialog
import app.lawnchair.ui.preferences.components.PermissionDialog
import app.lawnchair.ui.preferences.components.controls.MainSwitchPreference
import app.lawnchair.ui.preferences.components.controls.SliderPreference
import app.lawnchair.ui.preferences.components.controls.SwitchPreference
import app.lawnchair.ui.preferences.components.controls.TwoTargetSwitchPreference
import app.lawnchair.ui.preferences.components.layout.ExpandAndShrink
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.theme.LawnchairTheme
import app.lawnchair.ui.util.isPlayStoreFlavor
import app.lawnchair.util.FileAccessManager
import app.lawnchair.util.FileAccessState
import app.lawnchair.util.OnPermissionRefreshEffect
import app.lawnchair.util.openAppPermissionSettings
import app.lawnchair.util.rememberRuntimePermissionState
import app.lawnchair.util.rememberRuntimePermissionsState
import app.lawnchair.util.requestManageAllFilesAccessPermission
import com.android.launcher3.R

class FileSearchProviderViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private val fileAccessManager: FileAccessManager = FileAccessManager.getInstance(application)

    val hasAnyPermissions = fileAccessManager.hasAnyPermission
    val visualMediaAccessState = fileAccessManager.visualMediaAccessState
    val audioAccessState = fileAccessManager.audioAccessState
    val allFilesAccessState = fileAccessManager.allFilesAccessState

    fun refreshAccessStates() = fileAccessManager.refresh()
}

@Composable
fun FileSearchProvider(
    modifier: Modifier = Modifier,
    viewModel: FileSearchProviderViewModel = viewModel(),
) {
    val prefs2 = preferenceManager2()
    val appName = stringResource(id = R.string.derived_app_name)

    val mainAdapter = prefs2.searchResultFilesToggle.getAdapter()
    val hasAnyPermissions by viewModel.hasAnyPermissions.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refreshAccessStates()
    }

    OnPermissionRefreshEffect {
        viewModel.refreshAccessStates()
    }

    MainSwitchPreference(
        checked = mainAdapter.state.value,
        onCheckedChange = mainAdapter::onChange,
        label = stringResource(R.string.search_pref_result_files_title),
        enabled = hasAnyPermissions,
        modifier = modifier,
    )
    PreferenceGroup(
        heading = stringResource(R.string.search_pref_files_search_on),
    ) {
        val allFilesAccessState by viewModel.allFilesAccessState.collectAsStateWithLifecycle()
        val allFilesAccessAdapter = prefs2.searchResultAllFiles.getAdapter()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ManageExternalStorageSetting(
                accessState = allFilesAccessState,
                adapter = allFilesAccessAdapter,
                onPermissionRequest = viewModel::refreshAccessStates,
            )
        } else {
            GenericAccessSetting(
                adapter = allFilesAccessAdapter,
                requiredPermission = Manifest.permission.READ_EXTERNAL_STORAGE,
                switchEnabled = { allFilesAccessState != FileAccessState.Denied },
                label = stringResource(R.string.search_pref_result_all_files_title),
                permissionTitle = stringResource(R.string.permissions_external_storage),
                permissionDescription = stringResource(R.string.permissions_external_storage_description, appName),
                onPermissionResult = { viewModel.refreshAccessStates() },
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val visualMediaAccessState by viewModel.visualMediaAccessState.collectAsStateWithLifecycle()
            val audioAccessState by viewModel.audioAccessState.collectAsStateWithLifecycle()

            VisualMediaSetting(
                accessState = visualMediaAccessState,
                adapter = prefs2.searchResultVisualMedia.getAdapter(),
                onPermissionRequest = viewModel::refreshAccessStates,
                alwaysEnabled = allFilesAccessAdapter.state.value && allFilesAccessState == FileAccessState.Full,
            )
            GenericAccessSetting(
                adapter = prefs2.searchResultAudio.getAdapter(),
                requiredPermission = android.Manifest.permission.READ_MEDIA_AUDIO,
                switchEnabled = { audioAccessState != FileAccessState.Denied },
                label = stringResource(R.string.search_pref_result_audio_media_title),
                permissionTitle = stringResource(R.string.permissions_music_audio),
                permissionDescription = stringResource(R.string.permissions_music_audio_description, appName),
                onPermissionResult = { viewModel.refreshAccessStates() },
                alwaysEnabled = allFilesAccessAdapter.state.value && allFilesAccessState == FileAccessState.Full,
            )
        }
    }

    ExpandAndShrink(hasAnyPermissions) {
        PreferenceGroup {
            SliderPreference(
                label = stringResource(id = R.string.max_file_result_count_title),
                adapter = prefs2.maxFileResultCount.getAdapter(),
                step = 1,
                valueRange = 3..10,
            )
        }
    }
}

@RequiresApi(Build.VERSION_CODES.R)
@Composable
private fun ManageExternalStorageSetting(
    accessState: FileAccessState,
    adapter: PreferenceAdapter<Boolean>,
    onPermissionRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val fileAccessManager = remember(context) { FileAccessManager.getInstance(context) }
    var showPermissionDialog by remember { mutableStateOf(false) }

    LaunchedEffect(accessState) {
        if (accessState == FileAccessState.Full) {
            showPermissionDialog = false
        }
    }

    if (accessState == FileAccessState.Full) {
        SwitchPreference(
            adapter = adapter,
            label = stringResource(R.string.search_pref_result_all_files_title),
            modifier = modifier,
        )
    } else {
        TwoTargetSwitchPreference(
            label = stringResource(R.string.search_pref_result_all_files_title),
            description = stringResource(R.string.permissions_needed),
            checked = false,
            onCheckedChange = {
                if (accessState == FileAccessState.Denied) {
                    onPermissionRequest()
                    if (fileAccessManager.allFilesAccessState.value == FileAccessState.Denied) {
                        showPermissionDialog = true
                    }
                } else {
                    adapter.onChange(it)
                }
            },
            onClick = {
                if (accessState == FileAccessState.Denied) {
                    onPermissionRequest()
                    if (fileAccessManager.allFilesAccessState.value == FileAccessState.Denied) {
                        showPermissionDialog = true
                    }
                }
            },
            switchEnabled = !isPlayStoreFlavor() && (accessState != FileAccessState.Denied),
            modifier = modifier,
        )
    }

    if (showPermissionDialog) {
        FileAccessPermissionDialog(
            onDismiss = { showPermissionDialog = false },
            onPermissionRequest = onPermissionRequest,
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VisualMediaSetting(
    accessState: FileAccessState,
    adapter: PreferenceAdapter<Boolean>,
    onPermissionRequest: () -> Unit,
    alwaysEnabled: Boolean = false,
) {
    val context = LocalContext.current
    val fileAccessManager = remember(context) { FileAccessManager.getInstance(context) }
    val permissionState = rememberRuntimePermissionsState(
        listOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
        ),
    ) {
        onPermissionRequest()
    }

    var showPermissionDialog by remember { mutableStateOf(false) }
    var showPartialAccessDialog by remember { mutableStateOf(false) }

    LaunchedEffect(accessState) {
        if (accessState != FileAccessState.Denied) {
            showPermissionDialog = false
        }
    }

    if (alwaysEnabled || accessState == FileAccessState.Full) {
        SwitchPreference(
            checked = alwaysEnabled || adapter.state.value,
            onCheckedChange = adapter::onChange,
            label = stringResource(R.string.search_pref_result_visual_media_title),
            enabled = !alwaysEnabled,
        )
    } else {
        TwoTargetSwitchPreference(
            label = stringResource(R.string.search_pref_result_visual_media_title),
            description = stringResource(R.string.permissions_needed),
            checked = (adapter.state.value && accessState != FileAccessState.Denied),
            onCheckedChange = {
                if (accessState == FileAccessState.Denied) {
                    permissionState.refresh()
                    onPermissionRequest()
                    if (fileAccessManager.visualMediaAccessState.value == FileAccessState.Denied) {
                        showPermissionDialog = true
                    }
                } else {
                    adapter.onChange(it)
                }
            },
            onClick = {
                if (accessState == FileAccessState.Denied) {
                    permissionState.refresh()
                    onPermissionRequest()
                    if (fileAccessManager.visualMediaAccessState.value == FileAccessState.Denied) {
                        showPermissionDialog = true
                    }
                } else if (accessState == FileAccessState.Partial) {
                    showPartialAccessDialog = true
                }
            },
            switchEnabled = accessState != FileAccessState.Denied,
        )
    }

    if (showPermissionDialog) {
        PermissionDialog(
            title = stringResource(R.string.permissions_photos_videos),
            text = stringResource(R.string.permissions_photos_videos_description, stringResource(id = R.string.derived_app_name)),
            isPermanentlyDenied = permissionState.isPermanentlyDenied,
            dismissOnConfirm = permissionState.isPermanentlyDenied,
            onConfirm = { permissionState.launchPermissionRequest() },
            onDismiss = { showPermissionDialog = false },
            onGoToSettings = { context.openAppPermissionSettings() },
        )
    }

    if (showPartialAccessDialog) {
        LawnchairAlertDialog(
            onDismissRequest = { showPartialAccessDialog = false },
            title = { Text(stringResource(R.string.permissions_photos_videos_full)) },
            text = { Text(stringResource(R.string.permissions_photos_videos_full_description, stringResource(id = R.string.derived_app_name))) },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            context.openAppPermissionSettings()
                            showPartialAccessDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shapes = ButtonDefaults.shapes(),
                    ) { Text(stringResource(R.string.permissions_photos_videos_grant_full)) }

                    FilledTonalButton(
                        onClick = {
                            permissionState.launchPermissionRequest()
                            showPartialAccessDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shapes = ButtonDefaults.shapes(),
                    ) { Text(stringResource(R.string.permissions_photos_videos_manage_selected)) }

                    OutlinedButton(
                        onClick = { showPartialAccessDialog = false },
                        modifier = Modifier.fillMaxWidth(),
                        shapes = ButtonDefaults.shapes(),
                    ) { Text(stringResource(android.R.string.cancel)) }
                }
            },
        )
    }
}

@Composable
private fun GenericAccessSetting(
    adapter: PreferenceAdapter<Boolean>,
    requiredPermission: String,
    switchEnabled: () -> Boolean,
    label: String,
    permissionTitle: String,
    permissionDescription: String,
    onPermissionResult: () -> Unit,
    alwaysEnabled: Boolean = false,
) {
    var showPermissionDialog by remember { mutableStateOf(false) }
    val permission = rememberRuntimePermissionState(requiredPermission) {
        onPermissionResult()
    }

    val context = LocalContext.current

    LaunchedEffect(permission.allPermissionsGranted) {
        if (permission.allPermissionsGranted) {
            showPermissionDialog = false
        }
    }

    if (!alwaysEnabled && !switchEnabled()) {
        TwoTargetSwitchPreference(
            label = label,
            description = stringResource(R.string.permissions_needed),
            switchEnabled = false,
            checked = false,
            onCheckedChange = {},
            onClick = {
                permission.refresh()
                onPermissionResult()
                if (!switchEnabled()) {
                    showPermissionDialog = true
                }
            },
        )
    } else {
        SwitchPreference(
            label = label,
            checked = alwaysEnabled || adapter.state.value,
            onCheckedChange = adapter::onChange,
            enabled = !alwaysEnabled,
        )
    }

    if (showPermissionDialog) {
        PermissionDialog(
            title = permissionTitle,
            text = permissionDescription,
            isPermanentlyDenied = permission.isPermanentlyDenied,
            dismissOnConfirm = permission.isPermanentlyDenied,
            onConfirm = { permission.launchPermissionRequest() },
            onDismiss = { showPermissionDialog = false },
            onGoToSettings = { context.openAppPermissionSettings() },
        )
    }
}

/**
 * A dialog that requests file access permission.
 *
 * On Android R and above, this requests manage all files access. Otherwise, it requests read
 * external storage permission. For Play Store builds on Android R and above, it shows a dialog
 * explaining that the permission is not available.
 *
 * @param onDismiss Called when the dialog is dismissed.
 * @param modifier The modifier to be applied to the dialog.
 * @param rationale The rationale to show to the user.
 * @param onPermissionRequest Called when the permission is requested.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FileAccessPermissionDialog(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    rationale: String = stringResource(R.string.permissions_manage_storage_description, stringResource(id = R.string.derived_app_name)),
    onPermissionRequest: () -> Unit = {},
) {
    val context = LocalContext.current
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val latestOnPermissionRequest by rememberUpdatedState(onPermissionRequest)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        if (!isPlayStoreFlavor()) {
            PermissionDialog(
                title = stringResource(R.string.permissions_manage_storage),
                modifier = modifier,
                text = rationale,
                isPermanentlyDenied = true,
                onConfirm = { },
                onDismiss = onDismiss,
                onGoToSettings = {
                    onPermissionRequest()
                    context.requestManageAllFilesAccessPermission()
                },
            )
        } else {
            LawnchairAlertDialog(
                onDismissRequest = onDismiss,
                modifier = modifier,
                title = {
                    Text(stringResource(R.string.manage_storage_access_denied_title))
                },
                text = {
                    Text(stringResource(R.string.manage_storage_access_denied_description, stringResource(id = R.string.derived_app_name)))
                },
                confirmButton = {
                    FilledTonalButton(
                        onClick = onDismiss,
                        shapes = ButtonDefaults.shapes(),
                    ) { Text(stringResource(R.string.dismiss)) }
                },
            )
        }
    } else {
        val permission = rememberRuntimePermissionState(
            Manifest.permission.READ_EXTERNAL_STORAGE,
        ) { granted ->
            latestOnPermissionRequest()
            if (granted) {
                latestOnDismiss()
            }
        }

        LaunchedEffect(permission.allPermissionsGranted) {
            if (permission.allPermissionsGranted) {
                latestOnPermissionRequest()
                latestOnDismiss()
            }
        }

        PermissionDialog(
            title = stringResource(R.string.permissions_external_storage),
            modifier = modifier,
            text = rationale,
            isPermanentlyDenied = permission.isPermanentlyDenied,
            dismissOnConfirm = permission.isPermanentlyDenied,
            onConfirm = {
                onPermissionRequest()
                permission.launchPermissionRequest()
            },
            onDismiss = onDismiss,
            onGoToSettings = {
                onPermissionRequest()
                context.openAppPermissionSettings()
            },
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun TwoTargetSwitchPreferencePreview() {
    LawnchairTheme {
        Column {
            var checked1 by remember { mutableStateOf(false) }
            TwoTargetSwitchPreference(
                checked = checked1,
                onCheckedChange = { checked1 = it },
                label = "Search files",
                description = "Simple switch",
            )
            var checked2 by remember { mutableStateOf(true) }
            TwoTargetSwitchPreference(
                checked = checked2,
                onCheckedChange = { checked2 = it },
                label = "Search files with onClick",
                description = "Has a divider and separate click target",
                onClick = { /* Handle click */ },
            )
        }
    }
}
