package app.lawnchair.ui.preferences.destinations

import android.app.Activity
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lawnchair.data.iconoverride.IconOverride
import app.lawnchair.data.iconoverride.IconOverrideRepository
import app.lawnchair.icons.FolderCustomIconHelper
import app.lawnchair.icons.iconpack.CustomIconPack
import app.lawnchair.icons.iconpack.CustomImageIconHelper
import app.lawnchair.icons.iconpack.IconPackProvider
import app.lawnchair.icons.picker.IconEntry
import app.lawnchair.icons.picker.IconPickerItem
import app.lawnchair.icons.picker.IconType
import app.lawnchair.preferences2.firstCached
import app.lawnchair.ui.preferences.LocalNavController
import app.lawnchair.ui.preferences.LocalPreferenceInteractor
import app.lawnchair.ui.preferences.components.AppItem
import app.lawnchair.ui.preferences.components.controls.ClickablePreference
import app.lawnchair.ui.preferences.components.layout.PreferenceLayoutLazyColumn
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import app.lawnchair.ui.preferences.components.layout.preferenceGroupItems
import app.lawnchair.ui.preferences.destinations.icons.IconPackInfo
import app.lawnchair.ui.preferences.navigation.CropCustomIcon
import app.lawnchair.ui.preferences.navigation.IconPicker
import app.lawnchair.ui.util.OnResult
import app.lawnchair.util.requireSystemService
import com.android.launcher3.LauncherAppState
import com.android.launcher3.R
import com.android.launcher3.util.ComponentKey
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.accompanist.drawablepainter.rememberDrawablePainter
import com.google.android.msdl.data.model.MSDLToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "SelectIconPreference"
private const val MAX_FOLDER_QUICK_PICK_PER_PACK = 3

@Composable
fun SelectIconPreference(
    componentKey: ComponentKey,
    modifier: Modifier = Modifier,
    displayLabel: String = "",
) {
    val context = LocalContext.current
    val mMSDLPlayerWrapper = MSDLPlayerWrapper.INSTANCE.get(context)
    val isFolder = remember(componentKey) {
        CustomImageIconHelper.isFolderOverrideKey(componentKey)
    }
    val isShortcutOrWebApp = remember(componentKey) {
        CustomImageIconHelper.isCustomNonAppKey(componentKey)
    }
    val folderFallbackLabel = stringResource(id = R.string.folder_hint_text)
    val shortcutFallbackLabel = stringResource(id = R.string.shortcut_fallback_label)
    val label = remember(
        componentKey,
        displayLabel,
        isFolder,
        isShortcutOrWebApp,
        folderFallbackLabel,
        shortcutFallbackLabel,
    ) {
        when {
            displayLabel.isNotBlank() -> displayLabel

            isFolder -> folderFallbackLabel

            isShortcutOrWebApp -> app.lawnchair.data.webapp.WebAppRepository.INSTANCE.get(context)
                .getWebApp(componentKey)
                ?.label
                ?.takeIf { it.isNotBlank() }
                ?: shortcutFallbackLabel

            else -> resolveAppLabel(context.requireSystemService(), componentKey)
        }
    }
    val iconPacks by LocalPreferenceInteractor.current.iconPacks.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val scope = rememberCoroutineScope()
    val launcherAppState = LauncherAppState.getInstance(context)
    val model = launcherAppState.model
    val iconPackProvider = remember { IconPackProvider.INSTANCE.get(context) }

    val repo = IconOverrideRepository.INSTANCE.get(context)
    val overrideItem by repo.observeTarget(componentKey).collectAsStateWithLifecycle<IconOverride?>(initialValue = null)
    val hasOverride = overrideItem != null

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        if (uri != null) {
            navController.navigate(
                CropCustomIcon(
                    uriString = uri.toString(),
                    targetLabel = label,
                ),
            )
        }
    }

    // Apply icon immediately on tap — no pending/apply button needed
    fun applyItem(item: IconPickerItem) {
        scope.launch {
            repo.setOverride(componentKey, item)
            if (isShortcutOrWebApp) {
                withContext(Dispatchers.IO) {
                    app.lawnchair.icons.ShortcutCustomizationHelper.refreshItem(context, componentKey)
                }
            } else if (!isFolder) {
                // Refresh package icons while the model is still loaded; forceReload alone can
                // skip PackageUpdatedTask and leave icon-cache entries that look "fresh".
                // onAppIconChanged is @WorkerThread (blocking ShortcutManager query).
                withContext(Dispatchers.IO) {
                    model.onAppIconChanged(componentKey.componentName.packageName, componentKey.user)
                }
            }
            (context as Activity).let {
                it.setResult(Activity.RESULT_OK)
                it.finish()
            }
        }
    }

    fun resetOverride() {
        scope.launch {
            repo.deleteOverride(componentKey)
            if (isShortcutOrWebApp) {
                withContext(Dispatchers.IO) {
                    app.lawnchair.icons.ShortcutCustomizationHelper.refreshItem(context, componentKey)
                }
            } else if (!isFolder) {
                // Refresh package icons while the model is still loaded; forceReload alone can
                // skip PackageUpdatedTask and leave icon-cache entries that look "fresh".
                // onAppIconChanged is @WorkerThread (blocking ShortcutManager query).
                withContext(Dispatchers.IO) {
                    model.onAppIconChanged(componentKey.componentName.packageName, componentKey.user)
                }
            }
            (context as Activity).let {
                it.setResult(Activity.RESULT_OK)
                it.finish()
            }
        }
    }

    OnResult<IconPickerItem> { item -> applyItem(item) }

    // For folder targets, pre-scan installed icon packs for up to 3 "folder" icons per pack
    // (mirroring Lawnchair 9's EditIconActivity folder quick-pick), prioritizing active packs.
    val folderQuickPickState by produceState<Pair<Boolean, List<Pair<IconPickerItem, Drawable>>>>(
        initialValue = isFolder to emptyList(),
        isFolder,
        iconPacks,
    ) {
        if (!isFolder) {
            value = false to emptyList()
            return@produceState
        }
        val customPacks = iconPacks.filter { it.packageName.isNotEmpty() }
        if (customPacks.isEmpty()) {
            value = false to emptyList()
            return@produceState
        }
        value = true to emptyList()
        withContext(Dispatchers.IO) {
            val prefs = app.lawnchair.preferences2.PreferenceManager2.getInstance(context)
            val activeOrder = app.lawnchair.icons.iconpack
                .parseIconPackPackages(prefs.iconPackPackage.firstCached())
                .withIndex()
                .associate { (idx, pkg) -> pkg to idx }
            val orderedPacks = customPacks.sortedBy { activeOrder[it.packageName] ?: Int.MAX_VALUE }

            val accumulated = mutableListOf<Pair<IconPickerItem, Drawable>>()
            for (packInfo in orderedPacks) {
                val pack = iconPackProvider.getIconPack(packInfo.packageName) as? CustomIconPack
                    ?: continue
                val matches = pack.findMatchingIcons("folder", MAX_FOLDER_QUICK_PICK_PER_PACK)
                var addedAny = false
                for (item in matches) {
                    val drawable = pack.getIcon(item.toIconEntry(), 0) ?: continue
                    accumulated.add(item to drawable)
                    addedAny = true
                }
                if (addedAny) {
                    value = true to ArrayList(accumulated)
                }
            }
            value = false to ArrayList(accumulated)
        }
    }
    val (folderQuickPickLoading, folderQuickPickItems) = folderQuickPickState
    val showFolderQuickPick = isFolder && (folderQuickPickLoading || folderQuickPickItems.isNotEmpty())
    val showAppQuickPick = !isFolder && !isShortcutOrWebApp
    val showQuickPick = showAppQuickPick || showFolderQuickPick

    PreferenceLayoutLazyColumn(
        label = label,
        modifier = modifier,
    ) {
        // ── Quick-pick strip (apps & folders) ────────────────────────────────
        if (showAppQuickPick) {
            item {
                // Resolve all packs up front, filter to only those with a real mapping
                // (system pack always included, 3rd-party only if they have the icon)
                // Triple: (IconPackInfo, Drawable?, IconEntry?) — entry is null for system
                val resolvedStrip by produceState<List<Triple<IconPackInfo, Drawable?, IconEntry?>>>(
                    initialValue = emptyList(),
                    iconPacks,
                    componentKey,
                ) {
                    launch(Dispatchers.IO) {
                        val component = android.content.ComponentName(
                            componentKey.componentName.packageName,
                            componentKey.componentName.className,
                        )
                        val systemDrawable = context.packageManager
                            .getApplicationIcon(componentKey.componentName.packageName)

                        val result = mutableListOf<Triple<IconPackInfo, Drawable?, IconEntry?>>()

                        iconPacks.forEach { iconPack ->
                            if (iconPack.packageName.isEmpty()) {
                                // System icons — always first, always shown, never duplicated
                                result.add(0, Triple(iconPack, systemDrawable, null))
                            } else {
                                val pack = iconPackProvider.getIconPack(iconPack.packageName)
                                pack?.loadBlocking()
                                val entry = pack?.getIcon(component)
                                if (entry != null) {
                                    // Pack has a real mapping — include with its actual IconEntry
                                    result.add(Triple(iconPack, pack.getIcon(entry, 0), entry))
                                }
                                // No mapping — skip entirely, no fallback
                            }
                        }
                        value = result
                    }
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(id = R.string.pick_icon_quick_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .padding(horizontal = 32.dp)
                            .wrapContentHeight(Alignment.CenterVertically),
                    )
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 12.dp),
                        ) {
                            // Current state — mirrors LawnchairIconProvider.resolveIconEntry():
                            // 1. Per-app override (IconOverrideRepository.overridesMap)
                            // 2. Active icon packs in priority order
                            // 3. System icon fallback
                            val prefs = remember {
                                app.lawnchair.preferences2.PreferenceManager2.getInstance(context)
                            }
                            val currentDrawable by produceState<Drawable?>(
                                initialValue = null,
                                componentKey,
                                overrideItem,
                            ) {
                                launch(Dispatchers.IO) {
                                    val component = android.content.ComponentName(
                                        componentKey.componentName.packageName,
                                        componentKey.componentName.className,
                                    )
                                    val systemDrawable = context.packageManager
                                        .getApplicationIcon(componentKey.componentName.packageName)

                                    value = try {
                                        // 1. Per-app override — same as overrideRepo.overridesMap lookup
                                        val override = overrideItem?.iconPickerItem
                                        if (override != null) {
                                            val entry = override.toIconEntry()
                                            if (
                                                entry.packPackageName.isNotEmpty() &&
                                                !CustomImageIconHelper.isCustomImagePack(entry.packPackageName)
                                            ) {
                                                iconPackProvider
                                                    .getIconPack(entry.packPackageName)
                                                    ?.loadBlocking()
                                            }
                                            iconPackProvider.getDrawable(entry, 0, componentKey.user)
                                        } else {
                                            // 2. Active icon packs in priority order — mirrors
                                            //    LawnchairIconProvider multi-pack fallback resolution.
                                            val activePackNames = app.lawnchair.icons.iconpack
                                                .parseIconPackPackages(prefs.iconPackPackage.firstCached())
                                            var packDrawable: Drawable? = null
                                            for (activePackName in activePackNames) {
                                                val activePack = iconPackProvider
                                                    .getIconPack(activePackName)
                                                    ?.also { it.loadBlocking() }
                                                    ?: continue
                                                val entry = activePack.getCalendar(component)
                                                    ?: activePack.getIcon(component)
                                                    ?: continue
                                                packDrawable = iconPackProvider.getDrawable(
                                                    entry,
                                                    0,
                                                    componentKey.user,
                                                )
                                                if (packDrawable != null) break
                                            }
                                            packDrawable
                                        }
                                    } catch (_: Exception) {
                                        null
                                    } ?: systemDrawable
                                }
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .padding(start = 12.dp, end = 8.dp)
                                    .size(64.dp),
                            ) {
                                Image(
                                    painter = rememberDrawablePainter(currentDrawable),
                                    contentDescription = label,
                                    modifier = Modifier
                                        .padding(4.dp)
                                        .aspectRatio(1f),
                                )
                            }

                            // Thin vertical divider
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(48.dp)
                                    .background(MaterialTheme.colorScheme.outlineVariant),
                            )

                            // Scrollable filtered pack variants
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(resolvedStrip) { (iconPack, drawable, entry) ->
                                    QuickPickStripItem(
                                        drawable = drawable,
                                        contentDescription = iconPack.name,
                                        onClick = {
                                            applyItem(
                                                IconPickerItem(
                                                    packPackageName = iconPack.packageName,
                                                    // Use the actual drawable name from the pack's
                                                    // appfilter mapping, not the class simple name
                                                    drawableName = entry?.name
                                                        ?: componentKey.componentName.className
                                                            .substringAfterLast('.'),
                                                    label = iconPack.name,
                                                    type = entry?.type ?: IconType.Normal,
                                                ),
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        } else if (showFolderQuickPick) {
            item {
                val folderId = remember(componentKey) {
                    CustomImageIconHelper.extractFolderId(componentKey)
                }
                val folderSnapshot = remember(folderId) {
                    folderId?.let { FolderCustomIconHelper.getCachedFolderPreview(it) }
                }
                val currentFolderDrawable by produceState<Drawable?>(
                    initialValue = null,
                    folderId,
                    overrideItem,
                ) {
                    value = if (folderId != null && overrideItem != null) {
                        withContext(Dispatchers.IO) {
                            FolderCustomIconHelper.resolvePreviewDrawableBlocking(context, folderId)
                        }
                    } else {
                        null
                    }
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(id = R.string.pick_icon_quick_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .padding(horizontal = 32.dp)
                            .wrapContentHeight(Alignment.CenterVertically),
                    )
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 12.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .padding(start = 12.dp, end = 8.dp)
                                    .size(64.dp),
                            ) {
                                when {
                                    currentFolderDrawable != null -> {
                                        Image(
                                            painter = rememberDrawablePainter(currentFolderDrawable),
                                            contentDescription = label,
                                            modifier = Modifier
                                                .padding(4.dp)
                                                .aspectRatio(1f),
                                        )
                                    }

                                    folderSnapshot?.isCoverMode == true && folderSnapshot.coverDrawable != null -> {
                                        Image(
                                            painter = rememberDrawablePainter(folderSnapshot.coverDrawable),
                                            contentDescription = label,
                                            modifier = Modifier
                                                .padding(4.dp)
                                                .aspectRatio(1f),
                                        )
                                    }

                                    else -> {
                                        app.lawnchair.override.FolderGridPreviewIcon(
                                            drawables = folderSnapshot?.previewDrawables.orEmpty(),
                                            size = 54.dp,
                                            bgColor = folderSnapshot?.bgColor,
                                        )
                                    }
                                }
                            }

                            // Thin vertical divider
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(48.dp)
                                    .background(MaterialTheme.colorScheme.outlineVariant),
                            )

                            // Scrollable folder icons from installed icon packs (up to 3 per pack)
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                items(
                                    items = folderQuickPickItems,
                                    key = { (item, _) -> "${item.packPackageName}/${item.drawableName}" },
                                ) { (item, drawable) ->
                                    QuickPickStripItem(
                                        drawable = drawable,
                                        contentDescription = item.label,
                                        onClick = { applyItem(item) },
                                    )
                                }
                                if (folderQuickPickLoading) {
                                    item(key = "folder_quick_pick_loading") {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.size(64.dp),
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(24.dp),
                                                strokeWidth = 2.dp,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }

        // ── Reset to default ─────────────────────────────────────────────────
        if (hasOverride) {
            preferenceGroupItems(1, isFirstChild = !showQuickPick) {
                ClickablePreference(
                    label = stringResource(id = R.string.icon_picker_reset_to_default),
                    onClick = { resetOverride() },
                )
            }
        }

        // ── Custom image from device ─────────────────────────────────────────
        preferenceGroupItems(
            count = 1,
            isFirstChild = !showQuickPick && !hasOverride,
        ) {
            PreferenceTemplate(
                title = { Text(text = stringResource(id = R.string.custom_image_icon_label)) },
                description = { Text(text = stringResource(id = R.string.custom_image_icon_description)) },
                startWidget = {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                },
                onClick = {
                    mMSDLPlayerWrapper.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                    imagePickerLauncher.launch("image/*")
                },
            )
        }

        // ── Full pack list ───────────────────────────────────────────────────
        preferenceGroupItems(
            items = iconPacks,
            isFirstChild = false,
            heading = { stringResource(id = R.string.pick_icon_from_label) },
        ) { _, iconPack ->
            AppItem(
                label = iconPack.name,
                icon = remember(iconPack) { iconPack.icon.toBitmap() },
                onClick = {
                    mMSDLPlayerWrapper.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                    if (iconPack.packageName.isEmpty()) {
                        navController.navigate(IconPicker())
                    } else {
                        navController.navigate(IconPicker(iconPack.packageName))
                    }
                },
            )
        }
    }
}

@Composable
private fun QuickPickStripItem(
    drawable: Drawable?,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = MaterialTheme.shapes.medium
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(64.dp)
            .clip(shape)
            .clickable(onClick = onClick),
    ) {
        Image(
            painter = rememberDrawablePainter(drawable),
            contentDescription = contentDescription,
            modifier = Modifier
                .padding(4.dp)
                .aspectRatio(1f),
        )
    }
}

/**
 * Resolves a display label for [componentKey], including work/private profiles.
 *
 * [LauncherApps.resolveActivity] can return null or throw for non-current users; fall back to
 * [LauncherApps.getActivityList] and finally the activity class name.
 */
private fun resolveAppLabel(launcherApps: LauncherApps, componentKey: ComponentKey): String {
    val componentName = componentKey.componentName
    val user = componentKey.user
    try {
        val intent = Intent().setComponent(componentName)
        launcherApps.resolveActivity(intent, user)?.label?.toString()?.let { return it }
    } catch (t: Throwable) {
        Log.w(TAG, "resolveActivity failed for $componentKey", t)
    }
    try {
        val activities = launcherApps.getActivityList(componentName.packageName, user)
        activities
            .firstOrNull { it.componentName == componentName }
            ?.label
            ?.toString()
            ?.let { return it }
        activities
            .firstOrNull()
            ?.label
            ?.toString()
            ?.let { return it }
    } catch (t: Throwable) {
        Log.w(TAG, "getActivityList failed for $componentKey", t)
    }
    return componentName.shortClassName?.trimStart('.') ?: componentName.packageName
}
