package app.lawnchair.views

import android.content.Context
import android.util.Log
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import app.lawnchair.ui.theme.LawnchairTheme
import app.lawnchair.ui.theme.isSelectedThemeDark
import app.lawnchair.ui.util.LawnchairModalBottomSheet
import app.lawnchair.ui.util.rememberSheetState
import app.lawnchair.util.ProvideLifecycleState
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.Launcher
import com.android.launcher3.util.SystemUiController
import com.android.launcher3.views.ActivityContext
import com.android.launcher3.views.BaseDragLayer
import kotlinx.coroutines.launch

/**
 * Lightweight [AbstractFloatingView] host that presents a canonical Material 3 Expressive
 * in-tree [LawnchairModalBottomSheet] directly inside Launcher3's drag layer without spawning a
 * separate `ComponentDialog` window.
 */
class ComposeBottomSheet<T>(
    context: Context,
) : AbstractFloatingView(context, null, 0) where T : Context, T : ActivityContext {

    private val activityContext: T = ActivityContext.lookupContext(context)
    private val container = ComposeView(context)
    private var dismissHandler: (() -> Unit)? = null
    private var isClosing = false

    init {
        layoutParams = BaseDragLayer.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            .apply { ignoreInsets = true }
        addView(container, LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    fun show() {
        val parent = parent
        if (parent is ViewGroup) {
            parent.removeView(this)
        }
        isClosing = false
        val dragLayer = activityContext.dragLayer
        dragLayer.addView(this)
        val treeLifecycle = dragLayer.findViewTreeLifecycleOwner()
        val treeSavedState = dragLayer.findViewTreeSavedStateRegistryOwner()
        Log.d(
            "LC_SHEET_DEBUG",
            "ComposeBottomSheet.show sheet=${System.identityHashCode(this)} ctx=${System.identityHashCode(activityContext)} dragLayer=${System.identityHashCode(dragLayer)} dragAttached=${dragLayer.isAttachedToWindow} sheetAttached=$isAttachedToWindow childCount=${dragLayer.childCount} treeLifecycle=${treeLifecycle?.lifecycle?.currentState} treeSavedState=${treeSavedState != null} containerAttached=${container.isAttachedToWindow}",
        )
        requestApplyInsets()
        mIsOpen = true
        announceAccessibilityChanges()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    fun setContent(
        allowPartialExpand: Boolean = false,
        content: @Composable ComposeBottomSheet<T>.() -> Unit,
    ) {
        val enabledValues = if (allowPartialExpand) {
            setOf(SheetValue.Hidden, SheetValue.PartiallyExpanded, SheetValue.Expanded)
        } else {
            setOf(SheetValue.Hidden, SheetValue.Expanded)
        }
        setContent(enabledValues = enabledValues, content = content)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    fun setContent(
        enabledValues: Set<SheetValue>,
        content: @Composable ComposeBottomSheet<T>.() -> Unit,
    ) {
        container.setContent {
            Providers(enabledValues = enabledValues) {
                content(this)
            }
        }
    }

    override fun handleClose(animate: Boolean) {
        Log.d("LC_SHEET_DEBUG", "ComposeBottomSheet.handleClose sheet=${System.identityHashCode(this)} animate=$animate isClosing=$isClosing hasHandler=${dismissHandler != null}")
        if (activityContext is Launcher) {
            activityContext.hideKeyboard()
        }
        if (!animate) {
            detachFromContainer()
            return
        }
        if (isClosing) return
        val handler = dismissHandler
        if (handler != null) {
            isClosing = true
            handler()
        } else {
            detachFromContainer()
        }
    }

    private fun detachFromContainer() {
        Log.d("LC_SHEET_DEBUG", "ComposeBottomSheet.detachFromContainer sheet=${System.identityHashCode(this)} parent=${parent != null}")
        if (activityContext is Launcher) {
            activityContext.hideKeyboard()
        }
        setSystemUiFlags(0)
        isClosing = false
        dismissHandler = null
        mIsOpen = false
        (parent as? ViewGroup)?.removeView(this)
        announceAccessibilityChanges()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        Log.d("LC_SHEET_DEBUG", "ComposeBottomSheet.onDetachedFromWindow sheet=${System.identityHashCode(this)}")
        setSystemUiFlags(0)
        isClosing = false
        dismissHandler = null
        mIsOpen = false
    }

    private fun setSystemUiFlags(flags: Int) {
        if (activityContext is Launcher) {
            activityContext.systemUiController?.updateUiState(
                SystemUiController.UI_STATE_WIDGET_BOTTOM_SHEET,
                flags,
            )
        }
    }

    override fun onControllerInterceptTouchEvent(ev: MotionEvent): Boolean = false

    override fun isOfType(type: Int): Boolean {
        return type and TYPE_COMPOSE_VIEW != 0
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Providers(
        enabledValues: Set<SheetValue>,
        content: @Composable () -> Unit,
    ) {
        val owner = LocalLifecycleOwner.current
        Log.d(
            "LC_SHEET_DEBUG",
            "ComposeBottomSheet.Providers compose sheet=${System.identityHashCode(this)} owner=${System.identityHashCode(owner)} state=${owner.lifecycle.currentState} enabledValues=$enabledValues",
        )
        LawnchairTheme {
            val useLightNavBar = !isSelectedThemeDark
            SideEffect {
                setSystemUiFlags(
                    if (useLightNavBar) {
                        SystemUiController.FLAG_LIGHT_NAV
                    } else {
                        SystemUiController.FLAG_DARK_NAV
                    },
                )
            }

            ProvideLifecycleState {
                val sheetState = rememberSheetState(enabledValues = enabledValues)
                val coroutineScope = rememberCoroutineScope()

                LaunchedEffect(sheetState, sheetState.currentValue, sheetState.targetValue) {
                    Log.d(
                        "LC_SHEET_DEBUG",
                        "ComposeBottomSheet.sheetState sheet=${System.identityHashCode(this@ComposeBottomSheet)} current=${sheetState.currentValue} target=${sheetState.targetValue} hasExpanded=${sheetState.hasExpandedState} hasPartial=${sheetState.hasPartiallyExpandedState}",
                    )
                }

                DisposableEffect(sheetState) {
                    dismissHandler = {
                        coroutineScope.launch {
                            try {
                                sheetState.hide()
                            } finally {
                                detachFromContainer()
                            }
                        }
                    }
                    onDispose {
                        dismissHandler = null
                    }
                }

                CompositionLocalProvider(
                    LocalContentColor provides MaterialTheme.colorScheme.onSurface,
                ) {
                    LawnchairModalBottomSheet(
                        onDismissRequest = { detachFromContainer() },
                        sheetState = sheetState,
                        backHandlerEnabled = false,
                    ) {
                        content()
                    }
                }
            }
        }
    }

    companion object {
        fun <T> show(
            context: T,
            allowPartialExpand: Boolean = false,
            content: @Composable ComposeBottomSheet<T>.() -> Unit,
        ) where T : Context, T : ActivityContext {
            Log.d("LC_SHEET_DEBUG", "ComposeBottomSheet.Companion.show ctx=${System.identityHashCode(context)} allowPartial=$allowPartialExpand")
            closeOpenViews(context, false, TYPE_COMPOSE_VIEW)
            closeAllOpenViews(context)
            val view = ComposeBottomSheet<T>(context)
            view.setContent(allowPartialExpand = allowPartialExpand, content = content)
            view.show()
        }

        @OptIn(ExperimentalMaterial3Api::class)
        fun <T> show(
            context: T,
            enabledValues: Set<SheetValue>,
            content: @Composable ComposeBottomSheet<T>.() -> Unit,
        ) where T : Context, T : ActivityContext {
            Log.d("LC_SHEET_DEBUG", "ComposeBottomSheet.Companion.show ctx=${System.identityHashCode(context)} enabledValues=$enabledValues")
            closeOpenViews(context, false, TYPE_COMPOSE_VIEW)
            closeAllOpenViews(context)
            val view = ComposeBottomSheet<T>(context)
            view.setContent(enabledValues = enabledValues, content = content)
            view.show()
        }
    }
}
