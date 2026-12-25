package app.lawnchair.ui.preferences.destinations

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Process
import android.provider.Settings
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.TipsAndUpdates
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.lawnchair.predictions.LawnchairPredictionManager
import app.lawnchair.predictions.LawnchairPredictor
import app.lawnchair.predictions.NoPredictor
import app.lawnchair.predictions.PredictionMode
import app.lawnchair.predictions.SystemPredictor
import app.lawnchair.preferences.PreferenceAdapter
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.LottieIllustrationBanner
import app.lawnchair.ui.preferences.components.NavigationActionPreference
import app.lawnchair.ui.preferences.components.PermissionDialog
import app.lawnchair.ui.preferences.components.controls.ClickablePreference
import app.lawnchair.ui.preferences.components.controls.ListPreference
import app.lawnchair.ui.preferences.components.controls.ListPreferenceEntry
import app.lawnchair.ui.preferences.components.controls.MainSwitchPreference
import app.lawnchair.ui.preferences.components.controls.SwitchPreference
import app.lawnchair.ui.preferences.components.invariantDeviceProfile
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.components.layout.PreferenceScrollState
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import app.lawnchair.ui.preferences.components.layout.ScrollAnchor
import app.lawnchair.ui.preferences.components.layout.ScrollKeys
import app.lawnchair.ui.preferences.components.layout.rememberPreferenceScrollState
import app.lawnchair.ui.preferences.navigation.DismissedPredictionApps
import app.lawnchair.util.OnPermissionRefreshEffect
import com.android.launcher3.R
import com.android.launcher3.Utilities

@Composable
fun PredictionsPreferences(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val idp = invariantDeviceProfile()
    val isPhoneLandscape = remember(idp, configuration) {
        configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
            idp.getDeviceProfile(context).isVerticalBarLayout()
    }
    val scrollState = rememberPreferenceScrollState()
    PreferenceLayout(
        label = stringResource(id = R.string.suggestion_pref_screen_title),
        backArrowVisible = !LocalIsExpandedScreen.current,
        modifier = modifier,
    ) {
        if (isPhoneLandscape) {
            PreferenceTemplate(
                modifier = Modifier.padding(horizontal = 16.dp),
                title = {},
                description = {
                    Text(
                        text = stringResource(id = R.string.suggestions_unavailable_landscape),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                startWidget = {
                    Icon(
                        imageVector = Icons.Rounded.TipsAndUpdates,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        contentDescription = null,
                    )
                },
            )
            return@PreferenceLayout
        }
        LottieIllustrationBanner(resId = R.raw.anim_suggestions)

        val prefs2 = preferenceManager2()
        val enableGlobalPredictionAdapter = prefs2.enableGlobalPrediction.getAdapter()

        MainSwitchPreference(
            adapter = enableGlobalPredictionAdapter,
            label = stringResource(R.string.global_predictions_label),
        ) {
            AppPredictionsFeature(context, prefs2, scrollState)
        }
    }
}

@Composable
private fun AppPredictionsFeature(
    context: Context,
    prefs2: PreferenceManager2,
    scrollState: PreferenceScrollState,
) {
    val resources = LocalResources.current
    val appOps = remember { context.getSystemService(AppOpsManager::class.java) }
    fun checkPermission() = appOps.checkOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS,
        Process.myUid(),
        context.packageName,
    ) == AppOpsManager.MODE_ALLOWED

    val hasUsageStatsPermission = remember { mutableStateOf(checkPermission()) }

    OnPermissionRefreshEffect {
        hasUsageStatsPermission.value = checkPermission()
    }

    val predictionModeAdapter = prefs2.predictionMode.getAdapter()
    val weightedUsageStatsAdapter = prefs2.lawnchairPredictorUseWeightedUsageStats.getAdapter()
    val predictionModeEntries = rememberPredictionModeEntries(context)
    val dismissedPredictionAppsCount = rememberDismissedPredictionAppsCount(context)
    val dismissedPredictionAppsSubtitle = resources.getQuantityString(
        R.plurals.apps_count,
        dismissedPredictionAppsCount,
        dismissedPredictionAppsCount,
    )

    val canUseAppPrediction = Utilities.ATLEAST_Q

    PreferenceGroup(
        heading = stringResource(R.string.app_predictions_label),
    ) {
        ScrollAnchor(ScrollKeys.PREDICTION_MODE, scrollState) {
            ListPreference(
                adapter = predictionModeAdapter,
                entries = predictionModeEntries,
                label = stringResource(R.string.prediction_mode_label),
                description = if (canUseAppPrediction) null else stringResource(R.string.app_predictions_disable_reason_pre_q_description),
                enabled = canUseAppPrediction,
            )
        }
        when (predictionModeAdapter.state.value) {
            SystemPredictor -> SystemSuggestionsPreference()

            LawnchairPredictor -> LawnchairPredictionSettings(
                weightedUsageStatsAdapter = weightedUsageStatsAdapter,
                hasUsageStatsPermission = hasUsageStatsPermission.value,
                onRefreshUsagePermission = {
                    checkPermission().also { hasUsageStatsPermission.value = it }
                },
                dismissedPredictionAppsSubtitle = dismissedPredictionAppsSubtitle,
                scrollState = scrollState,
            )

            NoPredictor -> Unit
        }
    }
}

@Composable
private fun LawnchairPredictionSettings(
    weightedUsageStatsAdapter: PreferenceAdapter<Boolean>,
    hasUsageStatsPermission: Boolean,
    onRefreshUsagePermission: () -> Boolean,
    dismissedPredictionAppsSubtitle: String,
    scrollState: PreferenceScrollState,
) {
    var showPermissionDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current

    LaunchedEffect(hasUsageStatsPermission) {
        if (hasUsageStatsPermission) {
            showPermissionDialog = false
        }
    }

    ScrollAnchor(ScrollKeys.PREDICTION_WEIGHTED_USAGE, scrollState) {
        SwitchPreference(
            checked = weightedUsageStatsAdapter.state.value && hasUsageStatsPermission,
            onCheckedChange = { newValue ->
                val granted = hasUsageStatsPermission || onRefreshUsagePermission()
                if (granted) {
                    weightedUsageStatsAdapter.onChange(newValue)
                } else {
                    showPermissionDialog = true
                }
            },
            label = stringResource(R.string.prediction_weighted_usage_stats_label),
            description = stringResource(R.string.prediction_weighted_usage_stats_description),
        )
    }
    if (showPermissionDialog) {
        PermissionDialog(
            title = stringResource(id = R.string.missing_usage_access_label),
            text = stringResource(id = R.string.missing_usage_access_desc, stringResource(id = R.string.derived_app_name)),
            isPermanentlyDenied = true,
            onConfirm = {},
            onDismiss = { showPermissionDialog = false },
            onGoToSettings = {
                val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                }
                try {
                    context.startActivity(intent)
                } catch (_: Exception) {
                    try {
                        context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    } catch (_: Exception) {}
                }
            },
        )
    }
    ScrollAnchor(ScrollKeys.PREDICTION_DISMISSED_APPS, scrollState) {
        NavigationActionPreference(
            label = stringResource(R.string.dismissed_prediction_apps_label),
            destination = DismissedPredictionApps,
            subtitle = dismissedPredictionAppsSubtitle,
        )
    }
}

@Composable
private fun rememberPredictionModeEntries(context: Context): List<ListPreferenceEntry<PredictionMode>> {
    return remember(context) {
        PredictionMode.values()
            .filter { it.isAvailable(context) }
            .map { mode ->
                ListPreferenceEntry(
                    value = mode,
                    label = { stringResource(mode.nameResourceId) },
                )
            }
    }
}

@Composable
private fun rememberDismissedPredictionAppsCount(context: Context): Int {
    val dismissedAppsStore = remember {
        LawnchairPredictionManager.getInstance(context).dismissedAppsStore
    }
    var dismissedPredictionAppsCount by remember {
        mutableIntStateOf(dismissedAppsStore.getEntries().size)
    }

    LaunchedEffect(dismissedAppsStore) {
        dismissedAppsStore.preference.get().collect {
            dismissedPredictionAppsCount = dismissedAppsStore.getEntries().size
        }
    }

    return dismissedPredictionAppsCount
}

@SuppressLint("WrongConstant")
@Composable
fun SystemSuggestionsPreference() {
    val context = LocalContext.current
    val intent = Intent("android.settings.ACTION_CONTENT_SUGGESTIONS_SETTINGS")
    val hasPkgUsagePermission = context.checkCallingOrSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
    val canResolveToSuggestionPreference = context.packageManager.resolveActivity(intent, 0) != null
    val suggestionSettingsAvailable = hasPkgUsagePermission && canResolveToSuggestionPreference

    if (suggestionSettingsAvailable) {
        ClickablePreference(
            label = stringResource(id = R.string.suggestion_pref_screen_title),
            onClick = {
                context.startActivity(intent)
            },
        )
    }
}
