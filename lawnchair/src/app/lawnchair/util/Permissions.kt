package app.lawnchair.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

private const val PERMISSION_HISTORY_PREFS = "lawnchair_permission_history"
private const val SILENT_DENIAL_THRESHOLD_MS = 350L

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun Context.startSettingsActivitySafely(intent: Intent): Boolean {
    val activity = findActivity()
    if (activity == null) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (intent.resolveActivity(packageManager) != null) {
        return runCatching {
            (activity ?: this).startActivity(intent)
            true
        }.getOrElse {
            Log.e("Permissions", "Failed to launch settings intent: $intent", it)
            false
        }
    }
    return false
}

fun Context.openAppPermissionSettings() {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", packageName, null)
    }
    if (!startSettingsActivitySafely(intent)) {
        Log.e("Permissions", "No activity found to handle application details settings intent")
    }
}

@RequiresApi(Build.VERSION_CODES.R)
fun Context.requestManageAllFilesAccessPermission() {
    val appSpecificIntent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
        data = Uri.fromParts("package", packageName, null)
    }
    if (startSettingsActivitySafely(appSpecificIntent)) {
        return
    }
    val generalIntent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
    if (startSettingsActivitySafely(generalIntent)) {
        return
    }
    openAppPermissionSettings()
}

@Stable
class RuntimePermissionsState internal constructor(
    private val context: Context,
    private val permissions: List<String>,
    private val onLaunch: () -> Unit,
) {
    private val prefs = context.getSharedPreferences(PERMISSION_HISTORY_PREFS, Context.MODE_PRIVATE)

    var allPermissionsGranted by mutableStateOf(false)
        private set

    var shouldShowRationale by mutableStateOf(false)
        private set

    var isPermanentlyDenied by mutableStateOf(false)
        private set

    init {
        refresh()
    }

    fun refresh(): Boolean {
        val activity = context.findActivity()
        var allGranted = true
        var anyRationale = false
        var anyPermanentlyDenied = false

        val editor = prefs.edit()
        var prefsModified = false

        permissions.forEach { permission ->
            val granted = ContextCompat.checkSelfPermission(
                context,
                permission,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                if (prefs.contains(rationaleKey(permission)) || prefs.contains(permanentlyDeniedKey(permission))) {
                    editor.remove(rationaleKey(permission))
                    editor.remove(permanentlyDeniedKey(permission))
                    prefsModified = true
                }
            } else {
                allGranted = false
                val rationale = activity?.let {
                    ActivityCompat.shouldShowRequestPermissionRationale(it, permission)
                } ?: false
                if (rationale) {
                    anyRationale = true
                    if (!prefs.getBoolean(rationaleKey(permission), false) ||
                        prefs.getBoolean(permanentlyDeniedKey(permission), false)
                    ) {
                        editor.putBoolean(rationaleKey(permission), true)
                        editor.putBoolean(permanentlyDeniedKey(permission), false)
                        prefsModified = true
                    }
                } else {
                    val permanentlyDenied = prefs.getBoolean(permanentlyDeniedKey(permission), false) ||
                        prefs.getBoolean(rationaleKey(permission), false)
                    if (permanentlyDenied) {
                        anyPermanentlyDenied = true
                    }
                }
            }
        }

        if (prefsModified) {
            editor.apply()
        }

        allPermissionsGranted = allGranted
        shouldShowRationale = anyRationale
        isPermanentlyDenied = !allGranted && !anyRationale && anyPermanentlyDenied
        return allGranted
    }

    internal fun recordResult(elapsedMs: Long) {
        val activity = context.findActivity()
        val editor = prefs.edit()
        var prefsModified = false

        permissions.forEach { permission ->
            val granted = ContextCompat.checkSelfPermission(
                context,
                permission,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                if (prefs.contains(rationaleKey(permission)) || prefs.contains(permanentlyDeniedKey(permission))) {
                    editor.remove(rationaleKey(permission))
                    editor.remove(permanentlyDeniedKey(permission))
                    prefsModified = true
                }
            } else {
                val rationale = activity?.let {
                    ActivityCompat.shouldShowRequestPermissionRationale(it, permission)
                } ?: false
                if (rationale) {
                    editor.putBoolean(rationaleKey(permission), true)
                    editor.putBoolean(permanentlyDeniedKey(permission), false)
                    prefsModified = true
                } else if (
                    prefs.getBoolean(rationaleKey(permission), false) ||
                    elapsedMs < SILENT_DENIAL_THRESHOLD_MS
                ) {
                    editor.putBoolean(permanentlyDeniedKey(permission), true)
                    prefsModified = true
                }
            }
        }

        if (prefsModified) {
            editor.apply()
        }

        refresh()
    }

    fun launchPermissionRequest() {
        if (refresh()) {
            return
        }
        onLaunch()
    }

    private fun rationaleKey(permission: String) = "${permission}_rationale"

    private fun permanentlyDeniedKey(permission: String) = "${permission}_permanently_denied"
}

@Composable
fun rememberRuntimePermissionsState(
    permissions: List<String>,
    onPermissionsResult: (Map<String, Boolean>) -> Unit = {},
): RuntimePermissionsState {
    val context = LocalContext.current
    val latestOnResult by rememberUpdatedState(onPermissionsResult)
    var launchTimestampMs by remember { mutableLongStateOf(0L) }
    val stateRef = remember { arrayOfNulls<RuntimePermissionsState>(1) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { resultMap ->
        val elapsedMs = if (launchTimestampMs > 0L) {
            SystemClock.elapsedRealtime() - launchTimestampMs
        } else {
            Long.MAX_VALUE
        }
        launchTimestampMs = 0L

        val state = stateRef[0]
        state?.recordResult(elapsedMs)
        latestOnResult(resultMap)

        if (state != null &&
            !state.allPermissionsGranted &&
            !state.shouldShowRationale &&
            elapsedMs < SILENT_DENIAL_THRESHOLD_MS
        ) {
            context.openAppPermissionSettings()
        }
    }

    val permissionsKey = remember(permissions) { permissions.toList() }
    val state = remember(context, permissionsKey, launcher) {
        RuntimePermissionsState(
            context = context,
            permissions = permissionsKey,
            onLaunch = {
                launchTimestampMs = SystemClock.elapsedRealtime()
                launcher.launch(permissionsKey.toTypedArray())
            },
        )
    }
    stateRef[0] = state

    OnPermissionRefreshEffect {
        state.refresh()
    }

    return state
}

@Composable
fun rememberRuntimePermissionState(
    permission: String,
    onPermissionResult: (Boolean) -> Unit = {},
): RuntimePermissionsState {
    val latestOnResult by rememberUpdatedState(onPermissionResult)
    val permissions = remember(permission) { listOf(permission) }
    return rememberRuntimePermissionsState(permissions = permissions) { results ->
        latestOnResult(results[permission] == true)
    }
}
