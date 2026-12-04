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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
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

                    ModalBottomSheet(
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
