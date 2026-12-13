package app.lawnchair.override

import android.app.Activity
import android.content.Context
import android.graphics.Matrix
import android.graphics.drawable.Drawable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lawnchair.BlankActivity
import app.lawnchair.LawnchairLauncher
import app.lawnchair.icons.FolderCustomIconHelper
import app.lawnchair.icons.iconpack.CustomImageIconHelper
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.ui.ModalBottomSheetContent
import app.lawnchair.ui.preferences.PreferenceActivity
import app.lawnchair.ui.preferences.components.controls.SwitchPreference
import app.lawnchair.ui.preferences.components.layout.ClickableIcon
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.navigation.SelectIcon
import app.lawnchair.util.resolveFolderPreviewColor
import app.lawnchair.views.ComposeBottomSheet
import com.android.launcher3.BubbleTextView
import com.android.launcher3.R
import com.android.launcher3.apppairs.AppPairIconDrawingParams
import com.android.launcher3.apppairs.AppPairIconGraphic
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.icons.BitmapInfo
import com.android.launcher3.model.data.AppPairInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.ItemInfoWithIcon
import com.google.accompanist.drawablepainter.rememberDrawablePainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Displays a Material 3 Expressive bottom sheet to customize a home-screen or dock folder
 * (renaming the folder, changing its custom icon, and toggling Cover Mode).
 */
fun showCustomizeFolderSheet(
    launcher: LawnchairLauncher,
    folderInfo: FolderInfo,
    folderIcon: FolderIcon,
) {
    ComposeBottomSheet.show(launcher) {
        val initialTitle = remember(folderInfo) {
            folderInfo.title?.toString().orEmpty()
        }
        var title by remember(folderInfo) {
            mutableStateOf(initialTitle)
        }
        var coverMode by remember(folderInfo) {
            mutableStateOf(folderInfo.isCoverMode())
        }
        var iconRefreshNonce by remember(folderInfo) {
            mutableIntStateOf(0)
        }
        val basePreviewData = remember(folderInfo) {
            resolveFolderPreviewData(launcher, folderInfo)
        }
        val customIconDrawable by produceState<Drawable?>(
            initialValue = null,
            folderInfo.id,
            iconRefreshNonce,
        ) {
            value = withContext(Dispatchers.IO) {
                FolderCustomIconHelper.resolvePreviewDrawableBlocking(launcher, folderInfo.id)
            }
        }
        val liveFolderBgColor = remember(folderIcon) {
            folderIcon.folderBackground.bgColor
        }
        val previewData = remember(basePreviewData, customIconDrawable, liveFolderBgColor) {
            basePreviewData.copy(
                customIconDrawable = customIconDrawable,
                folderBgColor = liveFolderBgColor,
            )
        }

        val scope = rememberCoroutineScope()
        val folderKey = remember(folderInfo.id) {
            CustomImageIconHelper.folderOverrideKey(folderInfo.id)
        }
        val openIconPicker = {
            FolderCustomIconHelper.cacheFolderPreview(
                folderId = folderInfo.id,
                previewDrawables = basePreviewData.previewDrawables,
                coverDrawable = basePreviewData.coverDrawable,
                isCoverMode = coverMode,
                bgColor = liveFolderBgColor,
            )
            val label = title.trim().ifEmpty { launcher.getString(R.string.folder_hint_text) }
            val route = SelectIcon(
                componentKey = folderKey.toString(),
                displayLabel = label,
            )
            val intent = PreferenceActivity.createIntent(launcher, route)
            scope.launch {
                val result = BlankActivity.startBlankActivityForResult(launcher, intent)
                if (result.resultCode == Activity.RESULT_OK) {
                    folderIcon.onCustomIconChanged()
                    iconRefreshNonce++
                }
            }
            Unit
        }

        CustomizeFolderContent(
            title = title,
            initialTitle = initialTitle,
            coverMode = coverMode,
            previewData = previewData,
            onTitleChange = { title = it },
            onCoverModeChange = { coverMode = it },
            onChangeIcon = openIconPicker,
            onCancel = { close(true) },
            onSave = {
                val trimmedTitle = title.trim()
                if (trimmedTitle != initialTitle) {
                    folderInfo.setTitle(trimmedTitle, launcher.modelWriter)
                    folderIcon.onTitleChanged(folderInfo.title)
                    folderIcon.folder?.reapplyItemInfo()
                }
                if (folderInfo.isCoverMode() != coverMode) {
                    folderInfo.setCoverMode(coverMode, launcher.modelWriter)
                    folderIcon.onCoverModeChanged()
                }
                close(true)
            },
        )
    }
}

data class FolderPreviewData(
    val previewDrawables: List<Drawable>,
    val coverDrawable: Drawable?,
    val coverAppLabel: String?,
    val customIconDrawable: Drawable? = null,
    val folderBgColor: Int? = null,
)

private fun resolveFolderPreviewData(
    context: Context,
    folderInfo: FolderInfo,
): FolderPreviewData {
    val prefs = PreferenceManager2.getInstance(context)
    val shouldTheme = prefs.themedIcons.firstCached()
    val flags = if (shouldTheme) BitmapInfo.FLAG_THEMED else 0

    val contents = folderInfo.getContents()
    val previewDrawables = contents.take(4).mapNotNull { item ->
        createItemPreviewDrawable(context, item, flags)
    }

    val coverItem = folderInfo.coverInfo as? ItemInfoWithIcon
    val coverDrawable = coverItem?.let { createItemPreviewDrawable(context, it, flags) }
    val coverAppLabel = coverItem?.title?.toString()?.takeIf { it.isNotBlank() }

    return FolderPreviewData(
        previewDrawables = previewDrawables,
        coverDrawable = coverDrawable,
        coverAppLabel = coverAppLabel,
    )
}

private fun createItemPreviewDrawable(
    context: Context,
    item: ItemInfo,
    creationFlags: Int,
): Drawable? = when (item) {
    is ItemInfoWithIcon -> item.newIcon(context, creationFlags)

    is AppPairInfo -> {
        val params = AppPairIconDrawingParams(context, BubbleTextView.DISPLAY_FOLDER)
        AppPairIconGraphic.composeDrawable(item, params)
    }

    else -> null
}

@Composable
fun CustomizeFolderContent(
    title: String,
    initialTitle: String,
    coverMode: Boolean,
    previewData: FolderPreviewData,
    onTitleChange: (String) -> Unit,
    onCoverModeChange: (Boolean) -> Unit,
    onChangeIcon: () -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val canEnableCoverMode = previewData.coverDrawable != null
    val isCoverPreview = coverMode && canEnableCoverMode
    val hasCustomIcon = previewData.customIconDrawable != null

    ModalBottomSheetContent(
        modifier = modifier,
        title = {
            Text(text = stringResource(R.string.customize_folder_title))
        },
        content = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                FolderPreviewCard(
                    title = title,
                    isCoverPreview = isCoverPreview,
                    previewData = previewData,
                    onChangeIcon = onChangeIcon,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                )

                Spacer(modifier = Modifier.height(16.dp))

                OutlinedTextField(
                    value = title,
                    onValueChange = onTitleChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    trailingIcon = {
                        if (title != initialTitle) {
                            ClickableIcon(
                                painter = painterResource(id = R.drawable.ic_undo),
                                onClick = { onTitleChange(initialTitle) },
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
                    placeholder = { Text(text = stringResource(id = R.string.folder_hint_text)) },
                )

                Spacer(modifier = Modifier.height(8.dp))

                PreferenceGroup(
                    description = stringResource(R.string.folder_cover_mode_reorder_hint),
                    showDescription = isCoverPreview && !hasCustomIcon,
                ) {
                    SwitchPreference(
                        checked = coverMode,
                        onCheckedChange = onCoverModeChange,
                        label = stringResource(R.string.folder_cover_mode_label),
                        description = stringResource(R.string.folder_cover_mode_description),
                        enabled = canEnableCoverMode,
                    )
                }
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onCancel,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(text = stringResource(android.R.string.cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = onSave,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(text = stringResource(R.string.apply_label))
            }
        },
    )
}

private enum class FolderPreviewMode {
    CUSTOM_ICON,
    COVER_MODE,
    NORMAL_GRID,
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FolderPreviewCard(
    title: String,
    isCoverPreview: Boolean,
    previewData: FolderPreviewData,
    onChangeIcon: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val hasCustomIcon = previewData.customIconDrawable != null
    val previewMode = when {
        hasCustomIcon -> FolderPreviewMode.CUSTOM_ICON
        isCoverPreview -> FolderPreviewMode.COVER_MODE
        else -> FolderPreviewMode.NORMAL_GRID
    }

    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val changeIconCd = stringResource(R.string.folder_icon_change_cd)
            Box(
                modifier = Modifier
                    .clip(MaterialTheme.shapes.large)
                    .clickable(
                        onClickLabel = changeIconCd,
                        role = Role.Button,
                        onClick = onChangeIcon,
                    )
                    .semantics {
                        contentDescription = changeIconCd
                    }
                    .padding(6.dp),
            ) {
                AnimatedContent(
                    targetState = Pair(previewMode, previewData.customIconDrawable),
                    transitionSpec = {
                        (fadeIn(animationSpec = effectsSpec) + scaleIn(initialScale = 0.86f, animationSpec = spatialSpec))
                            .togetherWith(
                                fadeOut(animationSpec = effectsSpec) + scaleOut(targetScale = 0.86f, animationSpec = effectsSpec),
                            )
                    },
                    label = "folder_icon_preview",
                ) { (mode, customDrawable) ->
                    when {
                        mode == FolderPreviewMode.CUSTOM_ICON && customDrawable != null -> {
                            Image(
                                painter = rememberDrawablePainter(drawable = customDrawable),
                                contentDescription = null,
                                modifier = Modifier.size(60.dp),
                            )
                        }

                        mode == FolderPreviewMode.COVER_MODE && previewData.coverDrawable != null -> {
                            Image(
                                painter = rememberDrawablePainter(drawable = previewData.coverDrawable),
                                contentDescription = null,
                                modifier = Modifier.size(60.dp),
                            )
                        }

                        else -> {
                            FolderGridPreviewIcon(
                                drawables = previewData.previewDrawables,
                                bgColor = previewData.folderBgColor,
                            )
                        }
                    }
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .padding(4.dp)
                            .size(12.dp),
                    )
                }
            }

            val displayTitle = title.trim().ifEmpty {
                stringResource(R.string.folder_hint_text)
            }
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.titleSmall,
                color = if (title.isBlank()) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            val highlightPill = hasCustomIcon || isCoverPreview
            Surface(
                shape = CircleShape,
                color = if (highlightPill) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
            ) {
                val hintText = when {
                    hasCustomIcon && isCoverPreview -> {
                        val appLabel = previewData.coverAppLabel
                        if (appLabel != null) {
                            stringResource(R.string.folder_custom_icon_cover_preview_hint, appLabel)
                        } else {
                            stringResource(R.string.folder_custom_icon_cover_preview_hint_generic)
                        }
                    }

                    hasCustomIcon -> stringResource(R.string.folder_custom_icon_preview_hint)

                    isCoverPreview -> {
                        val appLabel = previewData.coverAppLabel
                        if (appLabel != null) {
                            stringResource(R.string.folder_cover_mode_preview_hint, appLabel)
                        } else {
                            stringResource(R.string.folder_cover_mode_preview_hint_generic)
                        }
                    }

                    else -> stringResource(R.string.folder_normal_preview_hint)
                }
                Text(
                    text = hintText,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (highlightPill) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
fun FolderGridPreviewIcon(
    drawables: List<Drawable>,
    modifier: Modifier = Modifier,
    size: Dp = 60.dp,
    bgColor: Int? = null,
) {
    val context = LocalContext.current
    val isDark = app.lawnchair.ui.theme.isSelectedThemeDark
    val folderShape = remember(context) {
        val iconShape = PreferenceManager2.getInstance(context).folderShape.firstCached()
        GenericShape { shapeSize, _ ->
            val androidPath = iconShape.getMaskPath()
            val matrix = Matrix().apply {
                setScale(shapeSize.width / 100f, shapeSize.height / 100f)
            }
            androidPath.transform(matrix)
            addPath(androidPath.asComposePath())
        }
    }
    val resolvedBgColor = remember(context, isDark, bgColor) {
        val colorInt = bgColor ?: resolveFolderPreviewColor(context, isDark)
        Color(colorInt)
    }
    val innerPadding = size * (8f / 60f)
    val iconGap = size * (4f / 60f)
    val miniIconSize = size * (20f / 60f)

    Box(
        modifier = modifier
            .size(size)
            .clip(folderShape)
            .background(resolvedBgColor)
            .padding(innerPadding),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(iconGap),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(iconGap)) {
                MiniPreviewIcon(drawable = drawables.getOrNull(0), size = miniIconSize)
                MiniPreviewIcon(drawable = drawables.getOrNull(1), size = miniIconSize)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(iconGap)) {
                MiniPreviewIcon(drawable = drawables.getOrNull(2), size = miniIconSize)
                MiniPreviewIcon(drawable = drawables.getOrNull(3), size = miniIconSize)
            }
        }
    }
}

@Composable
private fun MiniPreviewIcon(
    drawable: Drawable?,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    if (drawable != null) {
        Image(
            painter = rememberDrawablePainter(drawable = drawable),
            contentDescription = null,
            modifier = modifier.size(size),
        )
    } else {
        Spacer(modifier = modifier.size(size))
    }
}
