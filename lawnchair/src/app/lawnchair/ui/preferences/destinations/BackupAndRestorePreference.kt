package app.lawnchair.ui.preferences.destinations

import android.app.WallpaperManager
import android.content.Intent
import android.text.format.DateUtils
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import app.lawnchair.backup.AutoBackupJobService
import app.lawnchair.backup.LawnchairBackup
import app.lawnchair.backup.ui.restoreBackupOpener
import app.lawnchair.backup.ui.restoreNovaBackupOpener
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.NavigationActionPreference
import app.lawnchair.ui.preferences.components.WallpaperPermissionToggleDialog
import app.lawnchair.ui.preferences.components.controls.ClickablePreference
import app.lawnchair.ui.preferences.components.controls.FlagSwitchPreference
import app.lawnchair.ui.preferences.components.controls.ListPreference
import app.lawnchair.ui.preferences.components.controls.ListPreferenceEntry
import app.lawnchair.ui.preferences.components.controls.SliderPreference
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.components.layout.ScrollAnchor
import app.lawnchair.ui.preferences.components.layout.ScrollKeys
import app.lawnchair.ui.preferences.components.layout.rememberPreferenceScrollState
import app.lawnchair.ui.preferences.components.rememberWallpaperPermissionToggleController
import app.lawnchair.ui.preferences.navigation.CreateBackup
import app.lawnchair.util.hasFlag
import app.lawnchair.util.removeFlag
import com.android.launcher3.R
import kotlinx.coroutines.launch

@Composable
fun BackupAndRestorePreference(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberPreferenceScrollState()
    val prefs2 = preferenceManager2()

    val folderUriAdapter = prefs2.autoBackupDirectoryUri.getAdapter()
    val intervalAdapter = prefs2.autoBackupIntervalHours.getAdapter()
    val maxFilesAdapter = prefs2.autoBackupMaxFiles.getAdapter()
    val contentsAdapter = prefs2.autoBackupContents.getAdapter()
    val lastBackupAdapter = prefs2.lastAutoBackupTimestamp.getAdapter()

    val folderUriString = folderUriAdapter.state.value
    val hasFolder = folderUriString.isNotBlank()
    val intervalHours = intervalAdapter.state.value
    val contents = contentsAdapter.state.value
    var runningNow by remember { mutableStateOf(false) }

    val hasLiveWallpaper = remember { WallpaperManager.getInstance(context).wallpaperInfo != null }
    val wallpaperPermissionController = rememberWallpaperPermissionToggleController {
        contentsAdapter.onChange(contentsAdapter.state.value or LawnchairBackup.INCLUDE_WALLPAPER)
    }
    val hasWallpaperPermission = wallpaperPermissionController.hasPermission

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val resolver = context.contentResolver
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            resolver.takePersistableUriPermission(uri, flags)
        }.onFailure {
            Toast.makeText(context, R.string.backup_create_error, Toast.LENGTH_SHORT).show()
            return@rememberLauncherForActivityResult
        }
        val oldUriString = folderUriAdapter.state.value
        val newUriString = uri.toString()
        if (oldUriString.isNotBlank() && oldUriString != newUriString) {
            runCatching { resolver.releasePersistableUriPermission(oldUriString.toUri(), flags) }
        }
        folderUriAdapter.onChange(newUriString)
        AutoBackupJobService.schedule(context, directoryUriString = newUriString)
    }

    val frequencyEntries = remember {
        listOf(
            ListPreferenceEntry(AutoBackupJobService.INTERVAL_OFF) { stringResource(R.string.auto_backup_frequency_off) },
            ListPreferenceEntry(6) { stringResource(R.string.auto_backup_frequency_6h) },
            ListPreferenceEntry(12) { stringResource(R.string.auto_backup_frequency_12h) },
            ListPreferenceEntry(24) { stringResource(R.string.auto_backup_frequency_24h) },
            ListPreferenceEntry(48) { stringResource(R.string.auto_backup_frequency_48h) },
            ListPreferenceEntry(168) { stringResource(R.string.auto_backup_frequency_168h) },
        )
    }

    val folderSubtitle = if (hasFolder) {
        remember(folderUriString) { AutoBackupJobService.formatDirectoryLabel(folderUriString.toUri()) }
    } else {
        stringResource(R.string.auto_backup_folder_not_set)
    }

    val lastBackupSubtitle = when {
        runningNow -> stringResource(R.string.auto_backup_running)

        lastBackupAdapter.state.value > 0L -> stringResource(
            R.string.auto_backup_last_time,
            DateUtils.getRelativeTimeSpanString(lastBackupAdapter.state.value),
        )

        else -> stringResource(R.string.auto_backup_last_never)
    }

    PreferenceLayout(
        label = stringResource(R.string.backup_and_restore_label),
        backArrowVisible = !LocalIsExpandedScreen.current,
        modifier = modifier,
    ) {
        DisposableEffect(contents, hasLiveWallpaper, hasWallpaperPermission) {
            val cannotBackupWallpaper = hasLiveWallpaper || !hasWallpaperPermission
            if (contents.hasFlag(LawnchairBackup.INCLUDE_WALLPAPER) && cannotBackupWallpaper) {
                contentsAdapter.onChange(contents.removeFlag(LawnchairBackup.INCLUDE_WALLPAPER))
            }
            onDispose { }
        }

        PreferenceGroup {
            ScrollAnchor(ScrollKeys.CREATE_BACKUP, scrollState) {
                NavigationActionPreference(
                    label = stringResource(R.string.create_backup),
                    subtitle = stringResource(R.string.create_backup_description),
                    destination = CreateBackup,
                )
            }
            ScrollAnchor(ScrollKeys.RESTORE_BACKUP, scrollState) {
                ClickablePreference(
                    label = stringResource(R.string.restore_backup),
                    subtitle = stringResource(R.string.restore_backup_description),
                    onClick = restoreBackupOpener(),
                )
            }
        }
        PreferenceGroup(heading = stringResource(R.string.auto_backup_heading)) {
            ScrollAnchor(ScrollKeys.AUTO_BACKUP_FOLDER, scrollState) {
                ClickablePreference(
                    label = stringResource(R.string.auto_backup_folder),
                    subtitle = folderSubtitle,
                    onClick = {
                        folderPicker.launch(folderUriString.takeIf { it.isNotBlank() }?.toUri())
                    },
                )
            }
            ScrollAnchor(ScrollKeys.AUTO_BACKUP_FREQUENCY, scrollState) {
                ListPreference(
                    entries = frequencyEntries,
                    value = intervalHours,
                    onValueChange = { hours ->
                        intervalAdapter.onChange(hours)
                        AutoBackupJobService.schedule(context, intervalHours = hours)
                    },
                    label = stringResource(R.string.auto_backup_frequency),
                    enabled = hasFolder,
                )
            }
            ScrollAnchor(ScrollKeys.AUTO_BACKUP_MAX_FILES, scrollState) {
                SliderPreference(
                    label = stringResource(R.string.auto_backup_max_files),
                    adapter = maxFilesAdapter,
                    valueRange = AutoBackupJobService.MIN_MAX_BACKUPS..AutoBackupJobService.MAX_MAX_BACKUPS,
                    step = 1,
                    enabled = hasFolder,
                )
            }
            ScrollAnchor(ScrollKeys.AUTO_BACKUP_NOW, scrollState) {
                ClickablePreference(
                    label = stringResource(R.string.auto_backup_now),
                    subtitle = lastBackupSubtitle,
                    enabled = hasFolder && contents != 0 && !runningNow,
                    onClick = {
                        if (runningNow || !hasFolder || contents == 0) return@ClickablePreference
                        scope.launch {
                            runningNow = true
                            val result = AutoBackupJobService.runBackupNow(
                                context = context,
                                directoryUri = folderUriString.toUri(),
                                maxBackups = maxFilesAdapter.state.value.coerceAtLeast(1),
                                contents = contents,
                            )
                            result.onSuccess {
                                Toast.makeText(context, R.string.backup_create_success, Toast.LENGTH_SHORT).show()
                            }.onFailure { t ->
                                Log.e("BackupAndRestorePref", "Automatic backup failed", t)
                                Toast.makeText(context, R.string.backup_create_error, Toast.LENGTH_SHORT).show()
                            }
                            runningNow = false
                        }
                    },
                )
            }
        }
        PreferenceGroup(heading = stringResource(R.string.what_to_backup)) {
            ScrollAnchor(ScrollKeys.AUTO_BACKUP_CONTENTS, scrollState) {
                FlagSwitchPreference(
                    flags = contents,
                    setFlags = contentsAdapter::onChange,
                    mask = LawnchairBackup.INCLUDE_LAYOUT_AND_SETTINGS,
                    label = stringResource(R.string.backup_content_layout_and_settings),
                    enabled = hasFolder,
                )
            }
            FlagSwitchPreference(
                flags = contents,
                setFlags = {
                    if (it.hasFlag(LawnchairBackup.INCLUDE_WALLPAPER) && !wallpaperPermissionController.hasPermission) {
                        wallpaperPermissionController.requestPermissionOrRun()
                    } else {
                        contentsAdapter.onChange(it)
                    }
                },
                mask = LawnchairBackup.INCLUDE_WALLPAPER,
                label = stringResource(R.string.backup_content_wallpaper),
                enabled = hasFolder && !hasLiveWallpaper,
            )
        }
        PreferenceGroup {
            ScrollAnchor(ScrollKeys.RESTORE_NOVA_BACKUP, scrollState) {
                ClickablePreference(
                    label = stringResource(R.string.restore_nova_backup),
                    subtitle = stringResource(R.string.restore_nova_backup_description),
                    onClick = restoreNovaBackupOpener(),
                )
            }
        }

        WallpaperPermissionToggleDialog(wallpaperPermissionController)
    }
}
