package app.lawnchair.ui.preferences.destinations

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import app.lawnchair.icons.iconpack.CustomIconCropTransform
import app.lawnchair.icons.iconpack.CustomImageIconHelper
import app.lawnchair.icons.picker.IconPickerItem
import app.lawnchair.icons.shape.IconShape
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.layout.BottomSpacer
import app.lawnchair.ui.preferences.components.layout.ConnectedButtonGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceScaffold
import app.lawnchair.ui.util.resultSender
import com.android.launcher3.R
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.android.msdl.data.model.MSDLToken
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CropCustomIconPreference(
    initialUriString: String,
    modifier: Modifier = Modifier,
    targetLabel: String = "",
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val sendResult = resultSender<IconPickerItem>()
    val msdlPlayer = remember(context) { MSDLPlayerWrapper.INSTANCE.get(context) }

    val activeIconShape: IconShape = remember(context) {
        PreferenceManager2.getInstance(context).iconShape.firstCached()
    }

    var currentUri by remember(initialUriString) { mutableStateOf(initialUriString.toUri()) }
    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }

    // Keep transform in a State object read inside draw lambdas and narrow sub-composables
    // so pan/zoom gestures never recompose the entire editor screen.
    val transformState = remember { mutableStateOf(CustomIconCropTransform()) }
    var showGrid by remember { mutableStateOf(false) }
    val lastGridTouchMs = remember { mutableLongStateOf(0L) }

    val reselectLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { pickedUri: Uri? ->
        if (pickedUri != null) {
            msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
            currentUri = pickedUri
            transformState.value = CustomIconCropTransform(fitShape = transformState.value.fitShape)
        }
    }

    LaunchedEffect(currentUri) {
        isLoading = true
        loadError = false
        val previousSource = sourceBitmap
        val previousPreview = previewBitmap
        val (decoded, preview) = withContext(Dispatchers.IO) {
            val full = CustomImageIconHelper.decodeBitmapForEditor(context, currentUri)
            val scaled = full?.let { CustomImageIconHelper.createPreviewBitmap(it) }
            full to scaled
        }
        sourceBitmap = decoded
        previewBitmap = preview
        if (previousPreview != null && previousPreview !== previousSource && previousPreview !== preview && !previousPreview.isRecycled) {
            previousPreview.recycle()
        }
        if (previousSource != null && previousSource !== decoded && !previousSource.isRecycled) {
            previousSource.recycle()
        }
        isLoading = false
        loadError = decoded == null
    }

    DisposableEffect(Unit) {
        onDispose {
            val full = sourceBitmap
            val preview = previewBitmap
            sourceBitmap = null
            previewBitmap = null
            if (preview != null && preview !== full && !preview.isRecycled) {
                preview.recycle()
            }
            if (full != null && !full.isRecycled) {
                full.recycle()
            }
        }
    }

    // Single lightweight loop while grid is visible — avoids canceling/restarting coroutines
    // on every touch-move pixel.
    LaunchedEffect(showGrid) {
        if (!showGrid) return@LaunchedEffect
        while (true) {
            val elapsed = SystemClock.uptimeMillis() - lastGridTouchMs.longValue
            val remaining = 750L - elapsed
            if (remaining <= 0L) {
                showGrid = false
                break
            }
            delay(remaining)
        }
    }

    fun updateTransform(
        bitmap: Bitmap,
        candidate: CustomIconCropTransform,
        flashGrid: Boolean = true,
    ) {
        val clampedZoom = candidate.zoom.coerceIn(
            CustomImageIconHelper.MIN_ZOOM,
            CustomImageIconHelper.MAX_ZOOM,
        )
        val normalized = candidate.copy(zoom = clampedZoom)
        val (clampedPanX, clampedPanY) = CustomImageIconHelper.clampPan(
            bitmap.width,
            bitmap.height,
            normalized,
        )
        transformState.value = normalized.copy(panX = clampedPanX, panY = clampedPanY)
        if (flashGrid) {
            lastGridTouchMs.longValue = SystemClock.uptimeMillis()
            if (!showGrid) {
                showGrid = true
            }
        }
    }

    PreferenceScaffold(
        label = stringResource(id = R.string.crop_custom_icon_title),
        isExpandedScreen = LocalIsExpandedScreen.current,
        modifier = modifier,
        actions = {
            FilledTonalButton(
                onClick = { reselectLauncher.launch("image/*") },
                enabled = !isSaving,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.padding(end = 8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(id = R.string.crop_custom_icon_reselect))
            }
        },
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = { backDispatcher?.onBackPressed() },
                        enabled = !isSaving,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(text = stringResource(id = android.R.string.cancel))
                    }
                    Button(
                        onClick = {
                            val bmp = sourceBitmap ?: return@Button
                            if (isSaving || bmp.isRecycled) return@Button
                            isSaving = true
                            msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                            val exportTransform = transformState.value
                            scope.launch {
                                val saved = withContext(Dispatchers.IO) {
                                    CustomImageIconHelper.renderAndSaveCroppedIcon(
                                        context = context,
                                        source = bmp,
                                        transform = exportTransform,
                                    )
                                }
                                isSaving = false
                                if (saved != null) {
                                    sendResult(saved)
                                } else {
                                    Toast.makeText(
                                        context,
                                        R.string.crop_custom_icon_save_error,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                        },
                        enabled = sourceBitmap != null && !isLoading && !isSaving,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f),
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Text(text = stringResource(id = R.string.apply_label))
                        }
                    }
                }
                BottomSpacer()
            }
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ── Interactive Crop Stage ────────────────────────────────────────
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        isLoading -> {
                            CircularProgressIndicator()
                        }

                        loadError || previewBitmap == null -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(24.dp),
                            ) {
                                Text(
                                    text = stringResource(id = R.string.crop_custom_icon_load_error),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                FilledTonalButton(
                                    onClick = { reselectLauncher.launch("image/*") },
                                    shapes = ButtonDefaults.shapes(),
                                ) {
                                    Text(text = stringResource(id = R.string.crop_custom_icon_reselect))
                                }
                            }
                        }

                        else -> {
                            val bmp = previewBitmap!!
                            InteractiveIconCropViewport(
                                bitmap = bmp,
                                transformProvider = { transformState.value },
                                iconShape = activeIconShape,
                                showGrid = showGrid,
                                onTransformDelta = { zoomChange, panDeltaPx, cropSizePx ->
                                    if (cropSizePx <= 0f) return@InteractiveIconCropViewport
                                    val current = transformState.value
                                    val newZoom = (current.zoom * zoomChange).coerceIn(
                                        CustomImageIconHelper.MIN_ZOOM,
                                        CustomImageIconHelper.MAX_ZOOM,
                                    )
                                    val actualZoomRatio = newZoom / current.zoom
                                    val nextPanX = current.panX * actualZoomRatio +
                                        (panDeltaPx.x / cropSizePx)
                                    val nextPanY = current.panY * actualZoomRatio +
                                        (panDeltaPx.y / cropSizePx)
                                    updateTransform(
                                        bitmap = bmp,
                                        candidate = current.copy(
                                            zoom = newZoom,
                                            panX = nextPanX,
                                            panY = nextPanY,
                                        ),
                                        flashGrid = true,
                                    )
                                },
                                onDoubleTap = {
                                    msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                                    val current = transformState.value
                                    val targetZoom = if (current.zoom > 1.35f) 1f else 2f
                                    updateTransform(
                                        bitmap = bmp,
                                        candidate = if (targetZoom == 1f) {
                                            current.copy(zoom = 1f, panX = 0f, panY = 0f)
                                        } else {
                                            current.copy(zoom = targetZoom)
                                        },
                                        flashGrid = true,
                                    )
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }

            // ── Material 3 Expressive Controls Panel ──────────────────────────
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Live icon preview + quick transform actions (Rotate / Reset)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            LiveIconPreviewBadge(
                                bitmap = previewBitmap,
                                transformProvider = { transformState.value },
                                iconShape = activeIconShape,
                                modifier = Modifier.size(48.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = targetLabel.ifBlank {
                                        stringResource(id = R.string.preview_label)
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = stringResource(id = R.string.crop_custom_icon_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalIconButton(
                                onClick = {
                                    val bmp = previewBitmap ?: return@FilledTonalIconButton
                                    msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                                    val current = transformState.value
                                    updateTransform(
                                        bitmap = bmp,
                                        candidate = current.copy(
                                            rotationDegrees = (current.rotationDegrees + 90) % 360,
                                        ),
                                        flashGrid = true,
                                    )
                                },
                                enabled = previewBitmap != null && !isSaving,
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RotateRight,
                                    contentDescription = stringResource(
                                        id = R.string.crop_custom_icon_rotate,
                                    ),
                                )
                            }
                            CropResetButton(
                                transformProvider = { transformState.value },
                                hasBitmap = previewBitmap != null,
                                isSaving = isSaving,
                                onReset = {
                                    val bmp = previewBitmap ?: return@CropResetButton
                                    msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                                    updateTransform(
                                        bitmap = bmp,
                                        candidate = CustomIconCropTransform(
                                            fitShape = transformState.value.fitShape,
                                        ),
                                        flashGrid = false,
                                    )
                                },
                            )
                        }
                    }

                    // Precision Zoom Slider (isolated so zoom changes don't recompose siblings)
                    CropZoomSliderRow(
                        zoomProvider = { transformState.value.zoom },
                        enabled = previewBitmap != null && !isSaving,
                        onZoomChange = { newZoom ->
                            val bmp = previewBitmap ?: return@CropZoomSliderRow
                            val current = transformState.value
                            val ratio = newZoom / current.zoom
                            updateTransform(
                                bitmap = bmp,
                                candidate = current.copy(
                                    zoom = newZoom,
                                    panX = current.panX * ratio,
                                    panY = current.panY * ratio,
                                ),
                                flashGrid = true,
                            )
                        },
                    )

                    // Shape Fit Mode ConnectedButtonGroup (Fill shape vs Keep transparent)
                    CropFitModeSelector(
                        fitShapeProvider = { transformState.value.fitShape },
                        onFitShapeChange = { nextFitShape ->
                            val bmp = previewBitmap ?: return@CropFitModeSelector
                            val current = transformState.value
                            if (nextFitShape != current.fitShape) {
                                updateTransform(
                                    bitmap = bmp,
                                    candidate = current.copy(fitShape = nextFitShape),
                                    flashGrid = true,
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun CropResetButton(
    transformProvider: () -> CustomIconCropTransform,
    hasBitmap: Boolean,
    isSaving: Boolean,
    onReset: () -> Unit,
) {
    val canReset by remember(hasBitmap, isSaving) {
        derivedStateOf {
            val t = transformProvider()
            hasBitmap &&
                !isSaving &&
                (t.zoom != 1f || t.panX != 0f || t.panY != 0f || t.rotationDegrees != 0)
        }
    }
    FilledTonalIconButton(
        onClick = onReset,
        enabled = canReset,
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        ),
    ) {
        Icon(
            imageVector = Icons.Rounded.RestartAlt,
            contentDescription = stringResource(id = R.string.crop_custom_icon_reset),
        )
    }
}

@Composable
private fun CropZoomSliderRow(
    zoomProvider: () -> Float,
    enabled: Boolean,
    onZoomChange: (Float) -> Unit,
) {
    val zoom by remember { derivedStateOf { zoomProvider() } }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.ZoomOut,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        val zoomLabel = stringResource(id = R.string.a11y_zoom)
        val zoomState = stringResource(id = R.string.n_percent, (zoom * 100).toInt())
        Slider(
            value = zoom,
            onValueChange = onZoomChange,
            valueRange = CustomImageIconHelper.MIN_ZOOM..CustomImageIconHelper.MAX_ZOOM,
            enabled = enabled,
            modifier = Modifier
                .weight(1f)
                .semantics {
                    contentDescription = zoomLabel
                    stateDescription = zoomState
                },
        )
        Icon(
            imageVector = Icons.Rounded.ZoomIn,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CropFitModeSelector(
    fitShapeProvider: () -> Boolean,
    onFitShapeChange: (Boolean) -> Unit,
) {
    val fitShape by remember { derivedStateOf { fitShapeProvider() } }
    val modeOptions = listOf(
        stringResource(id = R.string.crop_custom_icon_mode_fill_shape),
        stringResource(id = R.string.crop_custom_icon_mode_keep_transparent),
    )
    ConnectedButtonGroup(
        options = modeOptions,
        selectedIndex = if (fitShape) 0 else 1,
        onSelect = { index -> onFitShapeChange(index == 0) },
        colors = ToggleButtonDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            checkedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            checkedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InteractiveIconCropViewport(
    bitmap: Bitmap,
    transformProvider: () -> CustomIconCropTransform,
    iconShape: IconShape,
    showGrid: Boolean,
    onTransformDelta: (zoomChange: Float, panDeltaPx: Offset, cropSizePx: Float) -> Unit,
    onDoubleTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var viewportCropSizePx by remember { mutableFloatStateOf(0f) }
    val gridAlphaState = animateFloatAsState(
        targetValue = if (showGrid) 0.55f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "crop_grid_alpha",
    )

    val outlineColor = MaterialTheme.colorScheme.primary
    val scrimColor = Color.Black.copy(alpha = 0.58f)
    val checkerLight = MaterialTheme.colorScheme.surfaceContainerHighest
    val checkerDark = MaterialTheme.colorScheme.surfaceContainer
    val tileSizePx = with(LocalDensity.current) { 12.dp.roundToPx().coerceAtLeast(4) }

    // Single repeating 2x2 BitmapShader paint replaces ~500 per-frame drawRect calls.
    val checkerPaint = remember(checkerLight, checkerDark, tileSizePx) {
        val tileBitmap = createBitmap(tileSizePx * 2, tileSizePx * 2, Bitmap.Config.ARGB_8888)
        val tileCanvas = android.graphics.Canvas(tileBitmap)
        val p = android.graphics.Paint()
        p.color = checkerLight.toArgb()
        tileCanvas.drawRect(0f, 0f, tileSizePx.toFloat(), tileSizePx.toFloat(), p)
        tileCanvas.drawRect(
            tileSizePx.toFloat(),
            tileSizePx.toFloat(),
            (tileSizePx * 2).toFloat(),
            (tileSizePx * 2).toFloat(),
            p,
        )
        p.color = checkerDark.toArgb()
        tileCanvas.drawRect(tileSizePx.toFloat(), 0f, (tileSizePx * 2).toFloat(), tileSizePx.toFloat(), p)
        tileCanvas.drawRect(0f, tileSizePx.toFloat(), tileSizePx.toFloat(), (tileSizePx * 2).toFloat(), p)
        android.graphics.Paint().apply {
            shader = BitmapShader(tileBitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }

    val imagePaint = remember {
        android.graphics.Paint(
            android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG,
        )
    }
    val drawMatrix = remember { Matrix() }
    val pathCache = remember { CachedCropPath() }

    Box(
        modifier = modifier
            .onSizeChanged { size ->
                val minSide = min(size.width, size.height).toFloat()
                viewportCropSizePx = minSide * 0.78f
            }
            .pointerInput(bitmap) {
                detectTransformGestures { _, pan, zoom, _ ->
                    onTransformDelta(zoom, pan, viewportCropSizePx)
                }
            }
            .pointerInput(bitmap) {
                detectTapGestures(
                    onDoubleTap = { onDoubleTap() },
                )
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (bitmap.isRecycled || size.width <= 0f || size.height <= 0f) return@Canvas
            val transform = transformProvider()
            val cropSize = min(size.width, size.height) * 0.78f
            val cropLeft = (size.width - cropSize) / 2f
            val cropTop = (size.height - cropSize) / 2f
            val cropRect = Rect(cropLeft, cropTop, cropLeft + cropSize, cropTop + cropSize)

            val clipShapePath = pathCache.getOrBuild(
                iconShape = iconShape,
                fitShape = transform.fitShape,
                cropLeft = cropLeft,
                cropTop = cropTop,
                cropSize = cropSize,
            )
            clipPath(clipShapePath) {
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRect(
                        cropLeft,
                        cropTop,
                        cropLeft + cropSize,
                        cropTop + cropSize,
                        checkerPaint,
                    )
                }
            }

            // Draw the preview bitmap with the exact same transform matrix used for PNG export
            CustomImageIconHelper.computeDrawMatrix(
                srcWidth = bitmap.width,
                srcHeight = bitmap.height,
                transform = transform,
                canvasWidth = size.width,
                canvasHeight = size.height,
                cropViewportSize = cropSize,
                outMatrix = drawMatrix,
            )
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawBitmap(bitmap, drawMatrix, imagePaint)
            }

            // Dim outside the active icon shape cutout
            clipPath(clipShapePath, clipOp = ClipOp.Difference) {
                drawRect(color = scrimColor)
            }

            // Animated 3x3 alignment grid inside the shape while adjusting
            val gridAlpha = gridAlphaState.value
            if (gridAlpha > 0.01f) {
                clipPath(clipShapePath) {
                    val gridColor = Color.White.copy(alpha = gridAlpha)
                    val strokePx = 1.dp.toPx()
                    for (i in 1..2) {
                        val x = cropRect.left + cropSize * (i / 3f)
                        drawLine(
                            color = gridColor,
                            start = Offset(x, cropRect.top),
                            end = Offset(x, cropRect.bottom),
                            strokeWidth = strokePx,
                        )
                        val y = cropRect.top + cropSize * (i / 3f)
                        drawLine(
                            color = gridColor,
                            start = Offset(cropRect.left, y),
                            end = Offset(cropRect.right, y),
                            strokeWidth = strokePx,
                        )
                    }
                }
            }

            // Crisp M3E primary border around the active icon shape
            drawPath(
                path = clipShapePath,
                color = outlineColor,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
private fun LiveIconPreviewBadge(
    bitmap: Bitmap?,
    transformProvider: () -> CustomIconCropTransform,
    iconShape: IconShape,
    modifier: Modifier = Modifier,
) {
    val checkerLight = MaterialTheme.colorScheme.surfaceContainerHighest
    val checkerDark = MaterialTheme.colorScheme.surfaceContainerHigh
    val imagePaint = remember {
        android.graphics.Paint(
            android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG,
        )
    }
    val drawMatrix = remember { Matrix() }
    val pathCache = remember { CachedCropPath() }

    Box(
        modifier = modifier.aspectRatio(1f),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (bitmap == null || bitmap.isRecycled) return@Canvas
            val transform = transformProvider()
            val side = min(size.width, size.height)
            val clipShapePath = pathCache.getOrBuild(
                iconShape = iconShape,
                fitShape = transform.fitShape,
                cropLeft = 0f,
                cropTop = 0f,
                cropSize = side,
            )
            CustomImageIconHelper.computeDrawMatrix(
                srcWidth = bitmap.width,
                srcHeight = bitmap.height,
                transform = transform,
                canvasWidth = side,
                canvasHeight = side,
                cropViewportSize = side,
                outMatrix = drawMatrix,
            )
            clipPath(clipShapePath) {
                drawRect(color = if (transform.fitShape) checkerLight else checkerDark)
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawBitmap(bitmap, drawMatrix, imagePaint)
                }
            }
        }
    }
}

private class CachedCropPath {
    private var lastIconShape: IconShape? = null
    private var lastFitShape: Boolean = true
    private var lastLeft: Float = Float.NaN
    private var lastTop: Float = Float.NaN
    private var lastSize: Float = Float.NaN
    private var cachedPath: Path? = null

    fun getOrBuild(
        iconShape: IconShape,
        fitShape: Boolean,
        cropLeft: Float,
        cropTop: Float,
        cropSize: Float,
    ): Path {
        val existing = cachedPath
        if (existing != null &&
            lastIconShape == iconShape &&
            lastFitShape == fitShape &&
            lastLeft == cropLeft &&
            lastTop == cropTop &&
            lastSize == cropSize
        ) {
            return existing
        }
        val built = buildCropShapePath(iconShape, fitShape, cropLeft, cropTop, cropSize)
        lastIconShape = iconShape
        lastFitShape = fitShape
        lastLeft = cropLeft
        lastTop = cropTop
        lastSize = cropSize
        cachedPath = built
        return built
    }
}

private fun buildCropShapePath(
    iconShape: IconShape,
    fitShape: Boolean,
    cropLeft: Float,
    cropTop: Float,
    cropSize: Float,
): Path {
    return if (fitShape) {
        val androidPath = iconShape.getMaskPath()
        val scaleMatrix = Matrix().apply {
            setScale(cropSize / 100f, cropSize / 100f)
            postTranslate(cropLeft, cropTop)
        }
        androidPath.transform(scaleMatrix)
        androidPath.asComposePath()
    } else {
        Path().apply {
            val radius = cropSize * 0.08f
            addRoundRect(
                androidx.compose.ui.geometry.RoundRect(
                    left = cropLeft,
                    top = cropTop,
                    right = cropLeft + cropSize,
                    bottom = cropTop + cropSize,
                    cornerRadius = CornerRadius(radius, radius),
                ),
            )
        }
    }
}
