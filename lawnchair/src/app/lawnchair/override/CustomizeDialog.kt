package app.lawnchair.override

import android.app.Activity
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.lawnchair.BlankActivity
import app.lawnchair.data.webapp.WebAppRepository
import app.lawnchair.gestures.type.GestureType
import app.lawnchair.icons.ShortcutCustomizationHelper
import app.lawnchair.icons.iconpack.CustomImageIconHelper
import app.lawnchair.launcher
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.asState
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.preferences.PreferenceActivity
import app.lawnchair.ui.preferences.components.AppGesturePreference
import app.lawnchair.ui.preferences.components.controls.SwitchPreference
import app.lawnchair.ui.preferences.components.layout.ClickableIcon
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.navigation.SelectIcon
import app.lawnchair.ui.util.addIfNotNull
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherState
import com.android.launcher3.R
import com.android.launcher3.util.ComponentKey
import com.android.launcher3.util.Executors
import com.google.accompanist.drawablepainter.rememberDrawablePainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun CustomizeDialog(
    icon: Drawable,
    title: String,
    onTitleChange: (String) -> Unit,
    defaultTitle: String,
    launchSelectIcon: (() -> Unit)?,
    modifier: Modifier = Modifier,
    content: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 16.dp),
    ) {
        val iconPainter = rememberDrawablePainter(drawable = icon)
        val changeIconDescription = stringResource(id = R.string.a11y_change_icon)
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(top = 8.dp, bottom = 16.dp)
                .clip(MaterialTheme.shapes.small)
                .addIfNotNull(launchSelectIcon) {
                    clickable(
                        role = Role.Button,
                        onClick = it,
                    ).semantics {
                        contentDescription = changeIconDescription
                    }
                }
                .padding(all = 8.dp),
        ) {
            Image(
                painter = iconPainter,
                contentDescription = null,
                modifier = Modifier.size(54.dp),
            )
            if (launchSelectIcon != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(4.dp)
                            .size(12.dp),
                    )
                }
            }
        }
        OutlinedTextField(
            value = title,
            onValueChange = onTitleChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            trailingIcon = {
                if (title != defaultTitle) {
                    ClickableIcon(
                        painter = painterResource(id = R.drawable.ic_undo),
                        onClick = { onTitleChange(defaultTitle) },
                        contentDescription = stringResource(id = R.string.action_reset),
                    )
                }
            },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                focusedTextColor = MaterialTheme.colorScheme.onSurface,
            ),
            shape = MaterialTheme.shapes.large,
            label = { Text(text = stringResource(id = R.string.label)) },
            isError = title.isEmpty(),
        )
        content?.invoke()
    }
}

@Composable
fun CustomizeAppDialog(
    icon: Drawable,
    defaultTitle: String,
    componentKey: ComponentKey,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    componentDescription: String? = null,
) {
    val preferenceManager2 = preferenceManager2()
    val showComponentNames by preferenceManager2.showComponentNames.asState()
    val hiddenApps by preferenceManager2.hiddenApps.asState()
    val adapter = preferenceManager2.hiddenApps.getAdapter()
    val context = LocalContext.current
    var title by remember {
        mutableStateOf(preferenceManager2.getCustomAppName(componentKey) ?: defaultTitle)
    }
    val launcherAppState = LauncherAppState.getInstance(context)

    val scope = rememberCoroutineScope()
    val openIconPicker = {
        val route = SelectIcon(
            componentKey = componentKey.toString(),
            displayLabel = title.ifBlank { defaultTitle },
        )
        Log.d("CustomizeDialog", route.toString())
        val intent = PreferenceActivity.createIntent(context, route)
        scope.launch {
            val result = BlankActivity.startBlankActivityForResult(context.launcher, intent)
            if (result.resultCode == Activity.RESULT_OK) {
                onClose()
            }
        }
        Unit
    }

    DisposableEffect(Unit) {
        onDispose {
            val previousTitle = preferenceManager2.getCustomAppName(componentKey)
            val newTitle = if (title != defaultTitle) title else null
            if (newTitle != previousTitle) {
                preferenceManager2.setCustomAppName(componentKey, newTitle)
                val model = launcherAppState.model
                Executors.MODEL_EXECUTOR.execute {
                    if (CustomImageIconHelper.isCustomNonAppKey(componentKey)) {
                        ShortcutCustomizationHelper.refreshItem(context, componentKey)
                    } else {
                        model.onAppIconChanged(componentKey.componentName.packageName, componentKey.user)
                    }
                }
            }
        }
    }
    CustomizeDialog(
        icon = icon,
        title = title,
        onTitleChange = { title = it },
        defaultTitle = defaultTitle,
        launchSelectIcon = openIconPicker,
        modifier = modifier,
    ) {
        PreferenceGroup(
            description = componentDescription ?: componentKey.componentName.flattenToString(),
            showDescription = showComponentNames,
        ) {
            val stringKey = componentKey.toString()
            SwitchPreference(
                checked = hiddenApps.contains(stringKey),
                label = stringResource(id = R.string.hide_from_drawer),
                onCheckedChange = { newValue ->
                    val newSet = hiddenApps.toMutableSet()
                    if (newValue) newSet.add(stringKey) else newSet.remove(stringKey)
                    adapter.onChange(newSet)
                },
            )
        }
        DrawerFolderMembershipSection(componentKey = componentKey)
        if (context.launcher.stateManager.state != LauncherState.ALL_APPS) {
            PreferenceGroup(heading = stringResource(R.string.gestures_label)) {
                listOf(
                    GestureType.SWIPE_UP,
                    GestureType.SWIPE_DOWN,
                    GestureType.SWIPE_LEFT,
                    GestureType.SWIPE_RIGHT,
                ).map { gestureType ->
                    AppGesturePreference(
                        componentKey,
                        gestureType,
                        stringResource(id = gestureType.labelResId),
                    )
                }
            }
        }
    }
}

@Composable
fun CustomizeShortcutDialog(
    icon: Drawable,
    defaultTitle: String,
    componentKey: ComponentKey,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    shortcutInfo: ShortcutInfo? = null,
    canPromoteToWebApp: Boolean = false,
) {
    val preferenceManager2 = preferenceManager2()
    val showComponentNames by preferenceManager2.showComponentNames.asState()
    val context = LocalContext.current
    var title by remember {
        mutableStateOf(preferenceManager2.getCustomAppName(componentKey) ?: defaultTitle)
    }
    var promotedToWebApp by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val openIconPicker = {
        val route = SelectIcon(
            componentKey = componentKey.toString(),
            displayLabel = title.ifBlank { defaultTitle },
        )
        val intent = PreferenceActivity.createIntent(context, route)
        scope.launch {
            val result = BlankActivity.startBlankActivityForResult(context.launcher, intent)
            if (result.resultCode == Activity.RESULT_OK) {
                onClose()
            }
        }
        Unit
    }

    DisposableEffect(Unit) {
        onDispose {
            if (!promotedToWebApp) {
                val previousTitle = preferenceManager2.getCustomAppName(componentKey)
                val newTitle = if (title != defaultTitle) title else null
                if (newTitle != previousTitle) {
                    preferenceManager2.setCustomAppName(componentKey, newTitle)
                    Executors.MODEL_EXECUTOR.execute {
                        ShortcutCustomizationHelper.refreshItem(context, componentKey)
                    }
                }
            }
        }
    }

    CustomizeDialog(
        icon = icon,
        title = title,
        onTitleChange = { title = it },
        defaultTitle = defaultTitle,
        launchSelectIcon = openIconPicker,
        modifier = modifier,
    ) {
        val shortcutDescription = remember(shortcutInfo, componentKey) {
            if (shortcutInfo != null) {
                "${shortcutInfo.`package`} (${shortcutInfo.id})"
            } else {
                componentKey.componentName.flattenToString()
            }
        }
        val showPromoteGroup = canPromoteToWebApp && shortcutInfo != null
        if (showPromoteGroup) {
            PreferenceGroup(
                description = shortcutDescription,
                showDescription = showComponentNames,
            ) {
                SwitchPreference(
                    checked = false,
                    onCheckedChange = { checked ->
                        if (checked && !promotedToWebApp) {
                            promotedToWebApp = true
                            val previousTitle = preferenceManager2.getCustomAppName(componentKey)
                            val newTitle = if (title != defaultTitle) title else null
                            if (newTitle != previousTitle) {
                                preferenceManager2.setCustomAppName(componentKey, newTitle)
                            }
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    WebAppRepository.INSTANCE.get(context)
                                        .promoteShortcutToWebApp(shortcutInfo!!)
                                }
                                onClose()
                            }
                        }
                    },
                    label = stringResource(id = R.string.webapp_show_in_app_drawer),
                    description = stringResource(id = R.string.webapp_show_in_app_drawer_description),
                )
            }
        }
        if (context.launcher.stateManager.state != LauncherState.ALL_APPS) {
            PreferenceGroup(
                heading = stringResource(R.string.gestures_label),
                description = if (!showPromoteGroup) shortcutDescription else null,
                showDescription = !showPromoteGroup && showComponentNames,
            ) {
                listOf(
                    GestureType.SWIPE_UP,
                    GestureType.SWIPE_DOWN,
                    GestureType.SWIPE_LEFT,
                    GestureType.SWIPE_RIGHT,
                ).map { gestureType ->
                    AppGesturePreference(
                        componentKey,
                        gestureType,
                        stringResource(id = gestureType.labelResId),
                    )
                }
            }
        }
    }
}
