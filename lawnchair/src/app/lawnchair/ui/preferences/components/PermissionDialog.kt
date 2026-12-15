package app.lawnchair.ui.preferences.components

import android.Manifest
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lawnchair.ui.LawnchairAlertDialog
import app.lawnchair.ui.util.isPlayStoreFlavor
import app.lawnchair.util.FileAccessManager
import app.lawnchair.util.FileAccessState
import app.lawnchair.util.LocalPermissionRefreshTick
import app.lawnchair.util.OnPermissionRefreshEffect
import app.lawnchair.util.lifecycleState
import app.lawnchair.util.openAppPermissionSettings
import app.lawnchair.util.rememberRuntimePermissionState
import app.lawnchair.util.rememberRuntimePermissionsState
import app.lawnchair.util.requestManageAllFilesAccessPermission
import com.android.launcher3.R
import kotlinx.coroutines.delay

/**
 * A dialog that requests a permission.
 *
 * @param title The title of the dialog.
 * @param text The text of the dialog.
 * @param isPermanentlyDenied Whether the permission is permanently denied.
 * @param onConfirm Called when the user confirms the dialog.
 * @param onDismiss Called when the dialog is dismissed.
 * @param onGoToSettings Called when the user clicks the "Go to settings" button.
 * @param modifier The modifier to be applied to the dialog.
 * @param dismissOnConfirm Whether tapping the confirm button should immediately invoke [onDismiss].
 */
@Composable
fun PermissionDialog(
    title: String,
    text: String,
    isPermanentlyDenied: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onGoToSettings: () -> Unit,
    modifier: Modifier = Modifier,
    dismissOnConfirm: Boolean = true,
) {
    LawnchairAlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            Button(
                onClick = {
                    if (dismissOnConfirm) {
                        onDismiss()
                    }
                    if (isPermanentlyDenied) {
                        onGoToSettings()
                    } else {
                        onConfirm()
                    }
                },
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(
                    stringResource(
                        if (isPermanentlyDenied) R.string.open_permission_settings else R.string.grant_requested_permissions,
                    ),
                )
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes(),
            ) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

/**
 * A dialog that requests wallpaper access permission.
 *
 * @param onDismiss Called when the dialog is dismissed.
 * @param modifier The modifier to be applied to the dialog.
 * @param onPermissionGrant Called when all required wallpaper access permissions are granted.
 * @param onPermissionRequest Called when a permission request is initiated.
 */
@Composable
fun WallpaperAccessPermissionDialog(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onPermissionGrant: () -> Unit = {},
    onPermissionRequest: () -> Unit = {},
) {
    val context = LocalContext.current
    val fileAccessManager = remember(context) { FileAccessManager.getInstance(context) }
    val allFilesAccessState by fileAccessManager.allFilesAccessState.collectAsStateWithLifecycle()
    val wallpaperAccessState by fileAccessManager.wallpaperAccessState.collectAsStateWithLifecycle()
    val managedFilesChecked = allFilesAccessState == FileAccessState.Full
    val hasFullWallpaperAccess = wallpaperAccessState == FileAccessState.Full
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val latestOnPermissionGrant by rememberUpdatedState(onPermissionGrant)

    OnPermissionRefreshEffect {
        fileAccessManager.refresh()
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        if (isPlayStoreFlavor()) {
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
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val mediaPermission = rememberRuntimePermissionsState(
                    listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO),
                ) {
                    fileAccessManager.refresh()
                }

                LawnchairAlertDialog(
                    onDismissRequest = onDismiss,
                    modifier = modifier,
                    title = {
                        Text(stringResource(R.string.permission_desc_wallpaper_multiple))
                    },
                    text = {
                        Column {
                            Text(stringResource(R.string.permission_desc_wallpaper_multiple_desc, stringResource(id = R.string.derived_app_name)))

                            Spacer(modifier = Modifier.height(8.dp))
                            PermissionRow(
                                isChecked = managedFilesChecked,
                                onClick = {
                                    onPermissionRequest()
                                    context.requestManageAllFilesAccessPermission()
                                },
                                permissionName = stringResource(R.string.permission_label_manage_all_files),
                            )
                            PermissionRow(
                                isChecked = mediaPermission.allPermissionsGranted,
                                onClick = {
                                    onPermissionRequest()
                                    if (mediaPermission.isPermanentlyDenied) {
                                        context.openAppPermissionSettings()
                                    } else {
                                        mediaPermission.launchPermissionRequest()
                                    }
                                },
                                permissionName = stringResource(id = R.string.permission_label_read_photos_videos),
                            )
                        }
                    },
                    confirmButton = {
                        OutlinedButton(
                            onClick = onDismiss,
                            shapes = ButtonDefaults.shapes(),
                        ) { Text(stringResource(android.R.string.cancel)) }
                    },
                )

                LaunchedEffect(hasFullWallpaperAccess, managedFilesChecked, mediaPermission.allPermissionsGranted) {
                    if (hasFullWallpaperAccess || (managedFilesChecked && mediaPermission.allPermissionsGranted)) {
                        fileAccessManager.refresh()
                        latestOnPermissionGrant()
                        latestOnDismiss()
                    }
                }
            } else {
                PermissionDialog(
                    title = stringResource(R.string.permissions_manage_storage),
                    modifier = modifier,
                    text = stringResource(
                        R.string.permission_desc_wallpaper_base,
                        stringResource(id = R.string.derived_app_name),
                        stringResource(R.string.permission_desc_ending_manage_all_files),
                    ),
                    isPermanentlyDenied = true,
                    dismissOnConfirm = false,
                    onConfirm = {},
                    onDismiss = onDismiss,
                    onGoToSettings = {
                        onPermissionRequest()
                        onDismiss()
                        context.requestManageAllFilesAccessPermission()
                    },
                )
                LaunchedEffect(managedFilesChecked) {
                    if (managedFilesChecked) {
                        latestOnPermissionGrant()
                        latestOnDismiss()
                    }
                }
            }
        }
    } else {
        val storagePermission = rememberRuntimePermissionState(
            Manifest.permission.READ_EXTERNAL_STORAGE,
        ) { granted ->
            fileAccessManager.refresh()
            if (granted) {
                latestOnPermissionGrant()
                latestOnDismiss()
            }
        }

        PermissionDialog(
            title = stringResource(R.string.permissions_external_storage),
            modifier = modifier,
            text = stringResource(
                R.string.permission_desc_wallpaper_base,
                stringResource(id = R.string.derived_app_name),
                stringResource(R.string.permission_desc_ending_read_all_files),
            ),
            isPermanentlyDenied = storagePermission.isPermanentlyDenied,
            dismissOnConfirm = false,
            onConfirm = {
                onPermissionRequest()
                storagePermission.launchPermissionRequest()
            },
            onDismiss = onDismiss,
            onGoToSettings = {
                onPermissionRequest()
                onDismiss()
                context.openAppPermissionSettings()
            },
        )
        LaunchedEffect(storagePermission.allPermissionsGranted) {
            if (storagePermission.allPermissionsGranted) {
                fileAccessManager.refresh()
                latestOnPermissionGrant()
                latestOnDismiss()
            }
        }
    }
}

@Stable
class WallpaperPermissionToggleController internal constructor(
    private val fileAccessManager: FileAccessManager,
    private val wallpaperAccessState: State<FileAccessState>,
    private val showDialogState: MutableState<Boolean>,
    private val pendingEnableState: MutableState<Boolean>,
    private val launchedExternalRequestState: MutableState<Boolean>,
    private val refreshTickState: State<Int>,
    private val requestRefreshTickState: MutableIntState,
    private val onGrantedState: State<() -> Unit>,
) {
    val hasPermission: Boolean
        get() = wallpaperAccessState.value == FileAccessState.Full

    val showDialog: Boolean
        get() = showDialogState.value

    fun requestPermissionOrRun() {
        fileAccessManager.refresh()
        if (fileAccessManager.wallpaperAccessState.value == FileAccessState.Full) {
            pendingEnableState.value = false
            launchedExternalRequestState.value = false
            showDialogState.value = false
            onGrantedState.value()
        } else {
            requestRefreshTickState.intValue = refreshTickState.value
            pendingEnableState.value = true
            launchedExternalRequestState.value = false
            showDialogState.value = true
        }
    }

    internal fun onPermissionRequest() {
        requestRefreshTickState.intValue = refreshTickState.value
        launchedExternalRequestState.value = true
        fileAccessManager.refresh()
    }

    internal fun onPermissionGranted() {
        pendingEnableState.value = false
        launchedExternalRequestState.value = false
        showDialogState.value = false
        onGrantedState.value()
    }

    internal fun onDismiss() {
        showDialogState.value = false
        if (!launchedExternalRequestState.value) {
            pendingEnableState.value = false
        }
    }
}

@Composable
fun rememberWallpaperPermissionToggleController(
    onPermissionGrant: () -> Unit,
): WallpaperPermissionToggleController {
    val context = LocalContext.current
    val fileAccessManager = remember(context) { FileAccessManager.getInstance(context) }
    val wallpaperAccessState = fileAccessManager.wallpaperAccessState.collectAsStateWithLifecycle()
    val hasPermission = wallpaperAccessState.value == FileAccessState.Full
    val onGrantedState = rememberUpdatedState(onPermissionGrant)
    val showDialogState = remember { mutableStateOf(false) }
    val pendingEnableState = rememberSaveable { mutableStateOf(false) }
    val launchedExternalRequestState = remember { mutableStateOf(false) }
    val refreshTick = LocalPermissionRefreshTick.current
    val refreshTickState = rememberUpdatedState(refreshTick)
    val requestRefreshTickState = remember { mutableIntStateOf(0) }
    val isResumed = lifecycleState().isAtLeast(Lifecycle.State.RESUMED)

    OnPermissionRefreshEffect {
        fileAccessManager.refresh()
    }

    LaunchedEffect(refreshTick, showDialogState.value) {
        if (showDialogState.value && launchedExternalRequestState.value) {
            launchedExternalRequestState.value = false
        }
    }

    LaunchedEffect(hasPermission, pendingEnableState.value) {
        if (hasPermission && pendingEnableState.value) {
            pendingEnableState.value = false
            launchedExternalRequestState.value = false
            showDialogState.value = false
            onGrantedState.value()
        }
    }

    LaunchedEffect(
        isResumed,
        refreshTick,
        pendingEnableState.value,
        showDialogState.value,
        hasPermission,
    ) {
        if (isResumed &&
            refreshTick > requestRefreshTickState.intValue &&
            pendingEnableState.value &&
            !showDialogState.value &&
            !hasPermission
        ) {
            delay(PENDING_PERMISSION_TIMEOUT_MS)
            fileAccessManager.refresh()
            if (fileAccessManager.wallpaperAccessState.value != FileAccessState.Full) {
                pendingEnableState.value = false
                launchedExternalRequestState.value = false
            }
        }
    }

    return remember(fileAccessManager) {
        WallpaperPermissionToggleController(
            fileAccessManager = fileAccessManager,
            wallpaperAccessState = wallpaperAccessState,
            showDialogState = showDialogState,
            pendingEnableState = pendingEnableState,
            launchedExternalRequestState = launchedExternalRequestState,
            refreshTickState = refreshTickState,
            requestRefreshTickState = requestRefreshTickState,
            onGrantedState = onGrantedState,
        )
    }
}

@Composable
fun WallpaperPermissionToggleDialog(
    controller: WallpaperPermissionToggleController,
    modifier: Modifier = Modifier,
) {
    if (controller.showDialog) {
        WallpaperAccessPermissionDialog(
            onDismiss = controller::onDismiss,
            modifier = modifier,
            onPermissionGrant = controller::onPermissionGranted,
            onPermissionRequest = controller::onPermissionRequest,
        )
    }
}

private const val PENDING_PERMISSION_TIMEOUT_MS = 1500L

@Composable
fun PermissionRow(
    isChecked: Boolean,
    onClick: () -> Unit,
    permissionName: String,
    modifier: Modifier = Modifier,
) {
    val grantedLabel = stringResource(id = R.string.a11y_permission_granted)
    Row(
        modifier = modifier
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick, enabled = !isChecked)
            .then(
                if (isChecked) {
                    Modifier.semantics { stateDescription = grantedLabel }
                } else {
                    Modifier
                },
            )
            .fillMaxWidth()
            .padding(vertical = 16.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = if (isChecked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer

        Box(
            modifier = Modifier
                .size(36.dp)
                .background(
                    color = color,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isChecked) Icons.Rounded.Check else Icons.Rounded.Close,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = contentColorFor(color),
            )
        }

        Spacer(modifier = Modifier.width(8.dp))
        Column {
            Text(
                permissionName,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (!isChecked) {
                Text(
                    stringResource(R.string.grant_requested_permissions_tap),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
