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

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomSheet
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch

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
 * clear of landscape display cutouts and side navigation bars.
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
    dragHandle: @Composable (() -> Unit)? = { BottomSheetDefaults.DragHandle() },
    contentWindowInsets: @Composable () -> WindowInsets = { BottomSheetDefaults.modalWindowInsets },
    content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val configuration = LocalConfiguration.current
    val isCompactHeight = configuration.screenHeightDp < COMPACT_HEIGHT_THRESHOLD_DP
    var isDismissing by remember(sheetState) { mutableStateOf(false) }

    val animateToDismiss: () -> Unit = remember(sheetState, scope, onDismissRequest) {
        {
            if (!isDismissing) {
                isDismissing = true
                scope.launch {
                    try {
                        sheetState.hide()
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

    val sheetTopInsets = remember(sheetState) {
        SheetTopWindowInsets(sheetState)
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

    CompositionLocalProvider(
        LocalOnBackPressedDispatcherOwner provides effectiveBackOwner,
        app.lawnchair.ui.preferences.components.layout.LocalPreferenceContainerColor provides sheetItemContainerColor,
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .semantics { isTraversalGroup = true },
        ) {
            Canvas(
                modifier = Modifier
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
                    },
            ) {
                val alpha = scrimAlpha.coerceIn(0f, 1f)
                if (alpha > 0f && scrimColor.isSpecified) {
                    drawRect(color = scrimColor, alpha = alpha)
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            ) {
                BottomSheet(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .consumeWindowInsets(sheetTopInsets),
                    state = sheetState,
                    onDismissRequest = onDismissRequest,
                    maxWidth = sheetMaxWidth,
                    gesturesEnabled = sheetGesturesEnabled,
                    backHandlerEnabled = effectiveBackHandlerEnabled,
                    dragHandle = dragHandle,
                    contentWindowInsets = contentWindowInsets,
                    shape = shape,
                    containerColor = containerColor,
                    contentColor = contentColor,
                    tonalElevation = tonalElevation,
                    shadowElevation = 0.dp,
                    content = content,
                )
            }
        }
    }

    if (sheetState.hasExpandedState) {
        LaunchedEffect(sheetState) {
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

@OptIn(ExperimentalMaterial3Api::class)
private class SheetTopWindowInsets(
    private val state: SheetState,
) : WindowInsets {
    override fun getLeft(density: Density, layoutDirection: LayoutDirection): Int = 0

    override fun getTop(density: Density): Int {
        val offset = try {
            state.requireOffset()
        } catch (_: IllegalStateException) {
            Float.NaN
        }
        return if (offset.isNaN()) 0 else offset.toInt().coerceAtLeast(0)
    }

    override fun getRight(density: Density, layoutDirection: LayoutDirection): Int = 0

    override fun getBottom(density: Density): Int = 0

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SheetTopWindowInsets) return false
        return state == other.state
    }

    override fun hashCode(): Int = state.hashCode()
}

private const val COMPACT_HEIGHT_THRESHOLD_DP = 500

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
