/*
 * Copyright 2021, Lawnchair
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package app.lawnchair.ui.util

import android.content.Context
import android.provider.Settings
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheet
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.lawnchair.blur.GlassSurface
import app.lawnchair.blur.glassBlur
import app.lawnchair.blur.rememberGlassConfig
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
internal val LocalBottomSheetHandler = staticCompositionLocalOf { BottomSheetHandler() }

val bottomSheetHandler: BottomSheetHandler
    @Composable
    @ReadOnlyComposable
    get() = LocalBottomSheetHandler.current

@OptIn(ExperimentalMaterial3Api::class)
private data class BottomSheetSession(
    val id: Long,
    val enabledValues: Set<SheetValue>,
    val onDismiss: () -> Unit,
    val content: @Composable () -> Unit,
)

/**
 * Provides the handler for managing Material 3 Expressive modal bottom sheets in preferences.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProvideBottomSheetHandler(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    var nextSessionId by remember { mutableLongStateOf(0L) }
    var currentSession by remember { mutableStateOf<BottomSheetSession?>(null) }
    var activeSheetState by remember { mutableStateOf<SheetState?>(null) }
    var legacyOnDismiss by remember { mutableStateOf({}) }
    var isHiding by remember { mutableStateOf(false) }

    val finishDismiss: (BottomSheetSession) -> Unit = remember {
        { session ->
            if (currentSession?.id == session.id) {
                currentSession = null
                activeSheetState = null
                isHiding = false
                val dismissCallback = legacyOnDismiss
                legacyOnDismiss = {}
                session.onDismiss()
                dismissCallback()
            }
        }
    }

    val bottomSheetHandler = remember(coroutineScope) {
        BottomSheetHandler(
            onShow = { enabledValues, onDismiss, sheetContent ->
                legacyOnDismiss = {}
                isHiding = false
                currentSession = BottomSheetSession(
                    id = ++nextSessionId,
                    enabledValues = enabledValues,
                    onDismiss = onDismiss,
                    content = sheetContent,
                )
            },
            hide = {
                val session = currentSession
                if (session != null && !isHiding) {
                    val sheetState = activeSheetState
                    if (sheetState != null) {
                        isHiding = true
                        coroutineScope.launch {
                            try {
                                sheetState.hide()
                            } finally {
                                finishDismiss(session)
                            }
                        }
                    } else {
                        finishDismiss(session)
                    }
                }
            },
            onDismiss = { callback ->
                legacyOnDismiss = callback
            },
        )
    }

    CompositionLocalProvider(LocalBottomSheetHandler provides bottomSheetHandler) {
        Box(modifier = modifier.fillMaxSize()) {
            content()

            currentSession?.let { session ->
                key(session.id) {
                    val sheetState = rememberSheetState(
                        enabledValues = session.enabledValues,
                    )

                    DisposableEffect(session.id, sheetState) {
                        activeSheetState = sheetState
                        onDispose {
                            if (activeSheetState === sheetState) {
                                activeSheetState = null
                            }
                        }
                    }

                    LawnchairModalBottomSheet(
                        sheetState = sheetState,
                        onDismissRequest = {
                            finishDismiss(session)
                        },
                    ) {
                        session.content()
                    }
                }
            }
        }
    }
}

/**
 * In-tree Material 3 Expressive modal bottom sheet backed by Material 3's dialog-less
 * [BottomSheet] composable.
 *
 * Rendering inside the host's own edge-to-edge root rather than spawning a separate
 * `ComponentDialog` window avoids Android 10+ dialog measurement/anchor bugs in landscape and on
 * config-change activities (such as [app.lawnchair.LawnchairLauncher]) where the dim scrim appears
 * while the sheet card fails to show, while keeping the scrim full-bleed and the sheet centered
 * clear of status bars, landscape display cutouts, and side navigation bars.
 *
 * Constraining the sheet container below top [WindowInsets.safeDrawing] insets and using
 * [BottomSheetDefaults.standardWindowInsets] (bottom-only) avoids the Material 3 1.5.0
 * offset-to-top-inset feedback loop where a sheet tall enough to enter the status bar grows
 * pixel-by-pixel as it moves up, continuously shifting its `Expanded` anchor and preventing
 * `anchoredDraggable` from settling so taps are swallowed.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LawnchairModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberSheetState(),
    sheetMaxWidth: Dp = BottomSheetDefaults.SheetMaxWidth,
    sheetGesturesEnabled: Boolean = true,
    backHandlerEnabled: Boolean = true,
    shape: Shape = BottomSheetDefaults.ExpandedShape,
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    contentColor: Color = contentColorFor(containerColor),
    tonalElevation: Dp = 0.dp,
    scrimColor: Color = BottomSheetDefaults.ScrimColor,
    dragHandle: @Composable (() -> Unit)? = DefaultExpressiveDragHandle,
    contentWindowInsets: @Composable () -> WindowInsets = { BottomSheetDefaults.standardWindowInsets },
    content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isCompactHeight = configuration.screenHeightDp < COMPACT_HEIGHT_THRESHOLD_DP
    var isDismissing by remember(sheetState) { mutableStateOf(false) }
    var isDragging by remember(sheetState) { mutableStateOf(false) }
    var sheetContainerHeightPx by remember(sheetState) { mutableFloatStateOf(0f) }
    var lowestVisibleAnchorOffsetPx by remember(sheetState) { mutableFloatStateOf(Float.NaN) }

    LaunchedEffect(sheetState) {
        var lastOffset = Float.NaN
        snapshotFlow {
            val offset = try {
                sheetState.requireOffset()
            } catch (_: IllegalStateException) {
                Float.NaN
            }
            Triple(offset, sheetState.isAnimationRunning, sheetState.currentValue)
        }.collectLatest { (offset, isAnimating, currentValue) ->
            if (!offset.isNaN()) {
                if (!isAnimating && !isDragging && currentValue != SheetValue.Hidden) {
                    if (currentValue == SheetValue.PartiallyExpanded || !sheetState.hasPartiallyExpandedState) {
                        lowestVisibleAnchorOffsetPx = offset
                    }
                }
                val offsetChanged = !lastOffset.isNaN() && abs(offset - lastOffset) > 0.5f
                lastOffset = offset
                if (!isAnimating && offsetChanged) {
                    isDragging = true
                    delay(DRAG_SETTLE_IDLE_MS)
                    isDragging = false
                } else if (isAnimating) {
                    isDragging = false
                }
            } else {
                isDragging = false
            }
        }
    }

    val animateToDismiss: () -> Unit = remember(sheetState, scope, context, onDismissRequest) {
        {
            if (!isDismissing) {
                isDismissing = true
                scope.launch {
                    try {
                        withSafeMotionDurationScale(context) {
                            sheetState.hide()
                        }
                    } finally {
                        onDismissRequest()
                    }
                }
            }
        }
    }

    val isScrimVisible by remember(sheetState) {
        derivedStateOf { sheetState.targetValue != SheetValue.Hidden }
    }
    val scrimAlpha by animateFloatAsState(
        targetValue = if (isScrimVisible) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "BottomSheetScrimAlpha",
    )

    val defaultExpandedShape = BottomSheetDefaults.ExpandedShape
    val topCornerRadius by animateDpAsState(
        targetValue = if (isDragging) SHEET_DRAGGING_TOP_CORNER_RADIUS else SHEET_RESTING_TOP_CORNER_RADIUS,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "BottomSheetTopCornerRadius",
    )
    val effectiveShape = if (shape == defaultExpandedShape) {
        RoundedCornerShape(topStart = topCornerRadius, topEnd = topCornerRadius)
    } else {
        shape
    }

    val effectiveDragHandle: (@Composable () -> Unit)? = when {
        dragHandle == null -> null

        dragHandle === DefaultExpressiveDragHandle -> {
            { ExpressiveSheetDragHandle(isDragging = isDragging) }
        }

        else -> dragHandle
    }

    val existingBackOwner = LocalOnBackPressedDispatcherOwner.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val fallbackBackOwner = remember(lifecycleOwner) {
        object : OnBackPressedDispatcherOwner {
            override val lifecycle: Lifecycle = lifecycleOwner.lifecycle
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
        }
    }
    val effectiveBackOwner = existingBackOwner ?: fallbackBackOwner
    val effectiveBackHandlerEnabled = backHandlerEnabled && existingBackOwner != null

    val dismissDescription = stringResource(id = android.R.string.cancel)

    val sheetItemContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val glass = rememberGlassConfig(GlassSurface.SHEETS)

    val computeScrimProgress: () -> Float = {
        val currentOffset = try {
            sheetState.requireOffset()
        } catch (_: IllegalStateException) {
            Float.NaN
        }
        val dragScrimFactor = if (
            !currentOffset.isNaN() &&
            !lowestVisibleAnchorOffsetPx.isNaN() &&
            sheetContainerHeightPx > lowestVisibleAnchorOffsetPx
        ) {
            val dismissProgress = (
                (currentOffset - lowestVisibleAnchorOffsetPx) /
                    (sheetContainerHeightPx - lowestVisibleAnchorOffsetPx)
                ).coerceIn(0f, 1f)
            1f - dismissProgress
        } else {
            1f
        }
        (scrimAlpha * dragScrimFactor).coerceIn(0f, 1f)
    }

    CompositionLocalProvider(
        LocalOnBackPressedDispatcherOwner provides effectiveBackOwner,
        app.lawnchair.ui.preferences.components.layout.LocalPreferenceContainerColor provides sheetItemContainerColor,
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .semantics { isTraversalGroup = true },
        ) {
            val scrimDismissModifier = Modifier
                .fillMaxSize()
                .pointerInput(animateToDismiss) {
                    detectTapGestures { animateToDismiss() }
                }
                .semantics(mergeDescendants = true) {
                    contentDescription = dismissDescription
                    onClick {
                        animateToDismiss()
                        true
                    }
                }

            if (glass != null) {
                // blur-engine backdrop sits behind the in-tree sheet; it is a backdrop, not a panel,
                // so liquid glass edge refraction is disabled here.
                Box(
                    modifier = scrimDismissModifier.glassBlur(
                        config = glass.copy(liquidGlass = false),
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.32f),
                        progress = computeScrimProgress,
                    ),
                )
            } else {
                Canvas(modifier = scrimDismissModifier) {
                    val alpha = computeScrimProgress()
                    if (alpha > 0f && scrimColor.isSpecified) {
                        drawRect(color = scrimColor, alpha = alpha)
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
                    )
                    .onSizeChanged { size ->
                        val newHeight = size.height.toFloat()
                        if (sheetContainerHeightPx != newHeight) {
                            sheetContainerHeightPx = newHeight
                            lowestVisibleAnchorOffsetPx = Float.NaN
                        }
                    },
            ) {
                BottomSheet(
                    modifier = Modifier.align(Alignment.TopCenter),
                    state = sheetState,
                    onDismissRequest = onDismissRequest,
                    maxWidth = sheetMaxWidth,
                    gesturesEnabled = sheetGesturesEnabled,
                    backHandlerEnabled = effectiveBackHandlerEnabled,
                    dragHandle = effectiveDragHandle,
                    contentWindowInsets = contentWindowInsets,
                    shape = effectiveShape,
                    containerColor = containerColor,
                    contentColor = contentColor,
                    tonalElevation = tonalElevation,
                    shadowElevation = 0.dp,
                    content = content,
                )
            }
        }
    }

    LaunchedEffect(sheetState) {
        snapshotFlow { sheetState.hasExpandedState }.first { it }
        withSafeMotionDurationScale(context) {
            if (sheetState.targetValue == SheetValue.Hidden) {
                if (isCompactHeight) {
                    sheetState.expand()
                } else {
                    sheetState.show()
                }
            }
        }
    }
}

/**
 * Runs a Compose animation block safely when [MotionDurationScale.scaleFactor] throws
 * `IllegalStateException("MotionDurationScale scale factor requested before recomposer loop start")`
 * on a freshly recreated Activity window (compose-bom 2026.12+).
 */
internal suspend fun withSafeMotionDurationScale(
    context: Context,
    block: suspend () -> Unit,
) {
    val existingScale = coroutineContext[MotionDurationScale]
    val needsFallback = if (existingScale != null) {
        try {
            existingScale.scaleFactor
            false
        } catch (_: IllegalStateException) {
            true
        }
    } else {
        false
    }
    if (!needsFallback) {
        block()
        return
    }
    val systemScale = runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
    }.getOrDefault(1f)
    withContext(
        object : MotionDurationScale {
            override val scaleFactor: Float = systemScale
        },
    ) {
        block()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ExpressiveSheetDragHandle(
    isDragging: Boolean,
    modifier: Modifier = Modifier,
) {
    val handleWidth by animateDpAsState(
        targetValue = if (isDragging) DRAG_HANDLE_ACTIVE_WIDTH else DRAG_HANDLE_RESTING_WIDTH,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "SheetDragHandleWidth",
    )
    val handleColor by animateColorAsState(
        targetValue = MaterialTheme.colorScheme.onSurfaceVariant.copy(
            alpha = if (isDragging) DRAG_HANDLE_ACTIVE_ALPHA else DRAG_HANDLE_RESTING_ALPHA,
        ),
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "SheetDragHandleColor",
    )
    Surface(
        modifier = modifier.padding(vertical = 22.dp),
        color = handleColor,
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Box(Modifier.size(width = handleWidth, height = DRAG_HANDLE_HEIGHT))
    }
}

private val DefaultExpressiveDragHandle: @Composable () -> Unit = {}

private const val COMPACT_HEIGHT_THRESHOLD_DP = 500
private const val DRAG_SETTLE_IDLE_MS = 120L
private val SHEET_RESTING_TOP_CORNER_RADIUS = 28.dp
private val SHEET_DRAGGING_TOP_CORNER_RADIUS = 22.dp
private val DRAG_HANDLE_RESTING_WIDTH = 32.dp
private val DRAG_HANDLE_ACTIVE_WIDTH = 44.dp
private val DRAG_HANDLE_HEIGHT = 4.dp
private const val DRAG_HANDLE_RESTING_ALPHA = 0.4f
private const val DRAG_HANDLE_ACTIVE_ALPHA = 0.72f

@OptIn(ExperimentalMaterial3Api::class)
class BottomSheetHandler(
    private val onShow: (
        enabledValues: Set<SheetValue>,
        onDismiss: () -> Unit,
        content: @Composable () -> Unit,
    ) -> Unit = { _, _, _ -> },
    val hide: () -> Unit = {},
    val onDismiss: (() -> Unit) -> Unit = {},
) {
    fun show(
        allowPartialExpand: Boolean = false,
        onDismiss: () -> Unit = {},
        content: @Composable () -> Unit,
    ) {
        val enabledValues = if (allowPartialExpand) {
            setOf(SheetValue.Hidden, SheetValue.PartiallyExpanded, SheetValue.Expanded)
        } else {
            setOf(SheetValue.Hidden, SheetValue.Expanded)
        }
        onShow(enabledValues, onDismiss, content)
    }

    fun show(
        enabledValues: Set<SheetValue>,
        onDismiss: () -> Unit = {},
        content: @Composable () -> Unit,
    ) {
        onShow(enabledValues, onDismiss, content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberSheetState(
    initialValue: SheetValue = SheetValue.Hidden,
    enabledValues: Set<SheetValue> = setOf(SheetValue.Hidden, SheetValue.Expanded),
    confirmValueChange: (SheetValue) -> Boolean = { true },
): SheetState = rememberBottomSheetState(
    initialValue = initialValue,
    enabledValues = enabledValues,
    confirmValueChange = confirmValueChange,
)
