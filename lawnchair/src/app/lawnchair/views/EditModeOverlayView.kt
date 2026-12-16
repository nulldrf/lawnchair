package app.lawnchair.views

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.theme.color.tokens.ColorTokens
import com.android.app.animation.Interpolators
import com.android.launcher3.CellLayout
import com.android.launcher3.Insettable
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherState
import com.android.launcher3.R
import com.android.launcher3.Workspace
import com.android.launcher3.states.EditModeState
import com.android.launcher3.util.Themes
import com.android.launcher3.views.OptionsPopupView
import com.patrykmichalik.opto.core.firstBlocking
import kotlin.math.hypot

/**
 * Full-screen overlay shown in [LauncherState.EDIT_MODE].
 *
 * Provides:
 * - Fixed-position top default-home icon button (primary accent when default, grey otherwise).
 * - Bottom quick actions bar (Wallpapers, Widgets, Home settings) with adaptive contrast.
 * - Subtle trailing add-page (`+`) preview to append a blank workspace page.
 * - Direct page preview gestures:
 *   - Smooth horizontal scrolling with guaranteed center snap.
 *   - Tap anywhere outside buttons to exit edit mode (or tap `+` to add a blank page).
 *   - Long-press a page preview to focus & lift it, drag to smoothly reorder pages live, or
 *     release in place to open a Lawnchair Material 3 Expressive bottom sheet to remove the page.
 */
class EditModeOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr),
    Insettable {

    private lateinit var topBar: FrameLayout
    private lateinit var defaultHomeButton: ImageButton
    private lateinit var bottomBar: LinearLayout
    private lateinit var wallpaperButton: View
    private lateinit var widgetsButton: View
    private lateinit var settingsButton: View
    private lateinit var wallpaperIcon: ImageView
    private lateinit var widgetsIcon: ImageView
    private lateinit var settingsIcon: ImageView
    private lateinit var wallpaperLabel: TextView
    private lateinit var widgetsLabel: TextView
    private lateinit var settingsLabel: TextView

    private var workspace: Workspace<*>? = null
    private var topInsetPx = 0
    private val touchSlop: Int = ViewConfiguration.get(context).scaledTouchSlop
    private val longPressTimeout: Long = ViewConfiguration.getLongPressTimeout().toLong()
    private val dragElevationPx: Float = 16f * resources.displayMetrics.density
    private val edgeScrollZonePx: Float = 56f * resources.displayMetrics.density
    private val homeIconPreviewGapPx: Float = 4f * resources.displayMetrics.density

    private val tmpRectF = RectF()
    private val tmpLoc = IntArray(2)

    // Gesture tracking
    private var trackingTouch = false
    private var forwardingToWorkspace = false
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var hasMovedPastSlop = false
    private var touchedPageIndex = -1

    // Page drag-to-reorder / remove state
    private var isDraggingPage = false
    private var hasDraggedDuringPageDrag = false
    private var draggedGroupIndex = -1
    private var draggedView: CellLayout? = null
    private var dragAnchorRawX = 0f
    private var dragAnchorRawY = 0f

    private val longPressRunnable = Runnable { startPageDragIfEligible() }
    private val edgeScrollRunnable = object : Runnable {
        override fun run() {
            if (!isDraggingPage) return
            val ws = workspace ?: return
            val direction = when {
                lastRawX < edgeScrollZonePx -> -1
                lastRawX > width - edgeScrollZonePx -> 1
                else -> 0
            }
            if (direction != 0) {
                val targetGroup = draggedGroupIndex + direction
                val groupCount = ws.reorderablePageGroupStarts.size()
                if (targetGroup in 0 until groupCount) {
                    performLiveReorder(targetGroup)
                    postDelayed(this, EDGE_SCROLL_INTERVAL_MS)
                }
            }
        }
    }

    private val pageChangeListener = Runnable { updateDefaultHomeIcon() }

    override fun onFinishInflate() {
        super.onFinishInflate()
        topBar = findViewById(R.id.edit_mode_top_bar)
        defaultHomeButton = findViewById(R.id.edit_mode_default_home_button)
        bottomBar = findViewById(R.id.edit_mode_bottom_bar)
        wallpaperButton = findViewById(R.id.edit_mode_wallpaper_button)
        widgetsButton = findViewById(R.id.edit_mode_widgets_button)
        settingsButton = findViewById(R.id.edit_mode_settings_button)
        wallpaperIcon = findViewById(R.id.edit_mode_wallpaper_icon)
        widgetsIcon = findViewById(R.id.edit_mode_widgets_icon)
        settingsIcon = findViewById(R.id.edit_mode_settings_icon)
        wallpaperLabel = findViewById(R.id.edit_mode_wallpaper_label)
        widgetsLabel = findViewById(R.id.edit_mode_widgets_label)
        settingsLabel = findViewById(R.id.edit_mode_settings_label)

        defaultHomeButton.setOnClickListener { onDefaultHomeClicked() }
        wallpaperButton.setOnClickListener { v ->
            OptionsPopupView.startWallpaperPicker(v)
        }
        widgetsButton.setOnClickListener { v ->
            val launcher = context as? Launcher
            launcher?.stateManager?.goToState(LauncherState.NORMAL, false)
            OptionsPopupView.onWidgetsClicked(v)
        }
        settingsButton.setOnClickListener { v ->
            OptionsPopupView.startSettings(v)
        }

        applyAdaptiveChromeColors()
    }

    override fun setInsets(insets: Rect) {
        topInsetPx = insets.top
        (topBar.layoutParams as? LayoutParams)?.let { lp ->
            lp.topMargin = insets.top
            topBar.layoutParams = lp
        }
        (bottomBar.layoutParams as? LayoutParams)?.let { lp ->
            lp.bottomMargin = insets.bottom
            bottomBar.layoutParams = lp
        }
        positionTopBarDeterministically()
    }

    fun showForEditMode(workspace: Workspace<*>, duration: Long) {
        cancelDragState(animate = false)
        this.workspace = workspace
        workspace.setEditModePageChangeListener(pageChangeListener)

        // Refresh live Lawnchair theme accent tint on all page preview cards.
        for (i in 0 until workspace.childCount) {
            (workspace.getPageAt(i) as? CellLayout)?.refreshBackgroundTint()
        }

        val isLocked = isHomeScreenLocked()
        widgetsButton.visibility = if (isLocked) GONE else VISIBLE
        if (!isLocked) {
            workspace.ensureEditModeAddPagePlaceholder()
        } else {
            workspace.removeEditModeAddPagePlaceholder()
        }

        applyAdaptiveChromeColors()
        positionTopBarDeterministically()
        updateDefaultHomeIcon()
        topBar.animate().cancel()
        bottomBar.animate().cancel()
        animate().cancel()

        visibility = VISIBLE

        if (duration <= 0) {
            alpha = 1f
            topBar.alpha = 1f
            bottomBar.alpha = 1f
            bottomBar.translationY = 0f
            return
        }

        alpha = 1f
        val slideOffset = resources.getDimension(R.dimen.edit_mode_bottom_bar_height) * 0.2f
        topBar.alpha = 0f
        bottomBar.alpha = 0f
        bottomBar.translationY = slideOffset

        topBar.animate()
            .alpha(1f)
            .setDuration(duration)
            .setInterpolator(Interpolators.DECELERATE_2)
            .start()
        bottomBar.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(duration)
            .setInterpolator(Interpolators.DECELERATE_2)
            .start()
    }

    fun hideForEditMode(duration: Long) {
        cancelDragState(animate = false)
        workspace?.let { ws ->
            ws.setEditModePageChangeListener(null)
            ws.removeEditModeAddPagePlaceholder()
            resetAllWorkspacePageTransforms(ws)
            val nearest = ws.pageNearestToCenterOfScreen
            if (nearest in 0 until ws.childCount) {
                ws.snapToPageImmediately(nearest)
            }
        }

        topBar.animate().cancel()
        bottomBar.animate().cancel()
        animate().cancel()

        if (duration <= 0) {
            applyHiddenState()
            return
        }

        val slideOffset = resources.getDimension(R.dimen.edit_mode_bottom_bar_height) * 0.2f
        topBar.animate()
            .alpha(0f)
            .setDuration(duration)
            .setInterpolator(Interpolators.ACCELERATE)
            .start()
        bottomBar.animate()
            .alpha(0f)
            .translationY(slideOffset)
            .setDuration(duration)
            .setInterpolator(Interpolators.ACCELERATE)
            .withEndAction { applyHiddenState() }
            .start()
    }

    private fun applyHiddenState() {
        visibility = GONE
        alpha = 1f
        topBar.alpha = 1f
        bottomBar.alpha = 1f
        bottomBar.translationY = 0f
    }

    private fun resolveChromeContentColor(): Int {
        val isDarkText = Themes.getAttrBoolean(context, R.attr.isWorkspaceDarkText)
        return if (isDarkText) DARK_CONTENT_COLOR else Color.WHITE
    }

    private fun applyAdaptiveChromeColors() {
        val isDarkText = Themes.getAttrBoolean(context, R.attr.isWorkspaceDarkText)
        val contentColor = resolveChromeContentColor()
        val tintList = ColorStateList.valueOf(contentColor)

        wallpaperIcon.imageTintList = tintList
        widgetsIcon.imageTintList = tintList
        settingsIcon.imageTintList = tintList

        val shadowRadius = if (isDarkText) 0f else 2f
        val shadowDy = if (isDarkText) 0f else 1f
        val shadowColor = if (isDarkText) Color.TRANSPARENT else 0x80000000.toInt()
        listOf(wallpaperLabel, widgetsLabel, settingsLabel).forEach { label ->
            label.setTextColor(contentColor)
            label.setShadowLayer(shadowRadius, 0f, shadowDy, shadowColor)
        }
    }

    /**
     * Positions [topBar] deterministically right above the final scaled preview top edge so the
     * default home icon never shifts vertically while entering or exiting edit mode.
     */
    private fun positionTopBarDeterministically() {
        val launcher = context as? Launcher ?: return
        val topBarHeight = resources.getDimensionPixelSize(R.dimen.edit_mode_top_bar_height)
        val previewTop = EditModeState.getEditModePreviewTopPx(launcher)
        val naturalBottom = (topInsetPx + topBarHeight).toFloat()
        val desiredBottom = (previewTop - homeIconPreviewGapPx).coerceAtLeast(naturalBottom)
        topBar.translationY = (desiredBottom - naturalBottom).coerceAtLeast(0f)
    }

    fun updateDefaultHomeIcon() {
        val ws = workspace ?: return
        val centerPage = ws.pageNearestToCenterOfScreen
        val isAddPage = ws.isEditModeAddPageIndex(centerPage)

        if (isAddPage) {
            defaultHomeButton.isEnabled = false
            defaultHomeButton.animate().alpha(0f).setDuration(120).start()
            return
        }

        defaultHomeButton.isEnabled = true
        val currentGroup = ws.currentReorderablePageGroupIndex
        val defaultGroup = ws.defaultPageGroupIndex
        val isDefault = currentGroup >= 0 && currentGroup == defaultGroup

        defaultHomeButton.isSelected = isDefault
        val tintColor = if (isDefault) {
            ColorTokens.ColorAccent.resolveColor(context)
        } else {
            NON_DEFAULT_HOME_GREY
        }
        defaultHomeButton.imageTintList = ColorStateList.valueOf(tintColor)
        defaultHomeButton.animate().alpha(1f).setDuration(120).start()
        defaultHomeButton.contentDescription = resources.getString(
            if (isDefault) {
                R.string.edit_mode_page_strip_home_selected
            } else {
                R.string.edit_mode_page_strip_set_home
            },
        )
    }

    private fun onDefaultHomeClicked() {
        val ws = workspace ?: return
        val currentGroup = ws.currentReorderablePageGroupIndex
        if (currentGroup < 0) return
        if (currentGroup == ws.defaultPageGroupIndex) {
            defaultHomeButton.animate()
                .scaleX(1.12f)
                .scaleY(1.12f)
                .setDuration(90)
                .withEndAction {
                    defaultHomeButton.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                }
                .start()
            return
        }
        if (ws.setDefaultPageForReorderableGroup(currentGroup)) {
            updateDefaultHomeIcon()
            defaultHomeButton.animate()
                .scaleX(1.22f)
                .scaleY(1.22f)
                .setDuration(110)
                .withEndAction {
                    defaultHomeButton.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                }
                .start()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val ws = workspace ?: return false
        val launcher = context as? Launcher ?: return false
        if (!launcher.isInState(LauncherState.EDIT_MODE)) {
            return false
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                removeCallbacks(longPressRunnable)
                removeCallbacks(edgeScrollRunnable)
                trackingTouch = true
                forwardingToWorkspace = true
                isDraggingPage = false
                hasDraggedDuringPageDrag = false
                hasMovedPastSlop = false
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                touchedPageIndex = findPageIndexAt(event.rawX, event.rawY)

                ws.onTouchEvent(event)
                if (touchedPageIndex >= 0 && !ws.isEditModeAddPageIndex(touchedPageIndex) && !isHomeScreenLocked()) {
                    postDelayed(longPressRunnable, longPressTimeout)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!trackingTouch) return false
                lastRawX = event.rawX
                lastRawY = event.rawY

                if (!isDraggingPage) {
                    val dist = hypot(
                        (event.rawX - downRawX).toDouble(),
                        (event.rawY - downRawY).toDouble(),
                    ).toFloat()
                    if (dist > touchSlop) {
                        hasMovedPastSlop = true
                        removeCallbacks(longPressRunnable)
                    }
                    if (forwardingToWorkspace) {
                        ws.onTouchEvent(event)
                    }
                } else {
                    handlePageDragMove(event.rawX, event.rawY)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!trackingTouch) return false
                removeCallbacks(longPressRunnable)
                removeCallbacks(edgeScrollRunnable)
                val isUp = event.actionMasked == MotionEvent.ACTION_UP

                if (isDraggingPage) {
                    finishPageDrag(isUp)
                } else if (isUp && !hasMovedPastSlop) {
                    if (forwardingToWorkspace) {
                        val cancelEv = MotionEvent.obtain(event)
                        cancelEv.action = MotionEvent.ACTION_CANCEL
                        ws.onTouchEvent(cancelEv)
                        cancelEv.recycle()
                    }
                    if (touchedPageIndex >= 0 && ws.isEditModeAddPageIndex(touchedPageIndex)) {
                        performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                        ws.commitEditModeAddPage()
                    } else {
                        if (touchedPageIndex >= 0 && touchedPageIndex != ws.currentPage) {
                            ws.snapToPage(touchedPageIndex)
                        } else {
                            val nearest = ws.pageNearestToCenterOfScreen
                            if (nearest >= 0 && !ws.isEditModeAddPageIndex(nearest)) {
                                ws.snapToPage(nearest)
                            }
                        }
                        launcher.stateManager.goToState(LauncherState.NORMAL)
                    }
                } else if (forwardingToWorkspace) {
                    ws.onTouchEvent(event)
                    post {
                        if (!isDraggingPage && !ws.isPageInTransition) {
                            val nearest = ws.pageNearestToCenterOfScreen
                            if (nearest in 0 until ws.childCount) {
                                ws.snapToPage(nearest)
                            }
                        }
                    }
                }

                trackingTouch = false
                forwardingToWorkspace = false
                touchedPageIndex = -1
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun startPageDragIfEligible() {
        val ws = workspace ?: return
        if (!trackingTouch || hasMovedPastSlop || touchedPageIndex < 0) return
        if (ws.isEditModeAddPageIndex(touchedPageIndex)) return

        val starts = ws.reorderablePageGroupStarts
        val leftmost = ws.getLeftmostVisiblePageForIndex(touchedPageIndex)
        val groupIndex = starts.indexOf(leftmost)
        if (groupIndex < 0) return

        val cell = ws.getPageAt(leftmost) as? CellLayout ?: return

        if (forwardingToWorkspace) {
            val now = SystemClock.uptimeMillis()
            val cancelEv = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            ws.onTouchEvent(cancelEv)
            cancelEv.recycle()
            forwardingToWorkspace = false
        }

        if (ws.currentPage != leftmost) {
            ws.snapToPage(leftmost)
        }

        isDraggingPage = true
        hasDraggedDuringPageDrag = false
        draggedGroupIndex = groupIndex
        draggedView = cell
        dragAnchorRawX = lastRawX
        dragAnchorRawY = lastRawY

        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)

        cell.animate().cancel()
        cell.animate()
            .scaleX(DRAG_FOCUS_SCALE)
            .scaleY(DRAG_FOCUS_SCALE)
            .translationZ(dragElevationPx)
            .setDuration(160)
            .setInterpolator(Interpolators.DECELERATE_2)
            .start()

        for (i in 0 until ws.childCount) {
            val sibling = ws.getPageAt(i)
            if (sibling != null && sibling != cell) {
                sibling.animate().cancel()
                val targetAlpha = if (ws.isEditModeAddPageIndex(i)) 0.35f else UNFOCUSED_PAGE_ALPHA
                sibling.animate()
                    .alpha(targetAlpha)
                    .setDuration(160)
                    .start()
            }
        }
    }

    private fun handlePageDragMove(rawX: Float, rawY: Float) {
        val ws = workspace ?: return
        val cell = draggedView ?: return
        val scaleX = ws.scaleX.takeIf { it > 0.01f } ?: 1f
        val scaleY = ws.scaleY.takeIf { it > 0.01f } ?: 1f

        val dx = rawX - dragAnchorRawX
        val dy = rawY - dragAnchorRawY
        if (!hasDraggedDuringPageDrag && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
            hasDraggedDuringPageDrag = true
        }

        cell.translationX = dx / scaleX
        cell.translationY = dy / scaleY

        // Live horizontal page reorder when dragged past 42% of a scaled page slot.
        val pageStepScreenPx = (ws.width * scaleX).coerceAtLeast(1f)
        val swapThresholdPx = pageStepScreenPx * 0.42f
        val groupCount = ws.reorderablePageGroupStarts.size()

        if (dx > swapThresholdPx && draggedGroupIndex + 1 < groupCount) {
            performLiveReorder(draggedGroupIndex + 1)
        } else if (dx < -swapThresholdPx && draggedGroupIndex - 1 >= 0) {
            performLiveReorder(draggedGroupIndex - 1)
        }

        removeCallbacks(edgeScrollRunnable)
        val nearLeftEdge = rawX < edgeScrollZonePx && draggedGroupIndex > 0
        val nearRightEdge = rawX > width - edgeScrollZonePx && draggedGroupIndex + 1 < groupCount
        if (nearLeftEdge || nearRightEdge) {
            postDelayed(edgeScrollRunnable, EDGE_SCROLL_INTERVAL_MS)
        }
    }

    private fun performLiveReorder(targetGroupIndex: Int) {
        val ws = workspace ?: return
        val cell = draggedView ?: return
        val fromGroup = draggedGroupIndex
        if (fromGroup == targetGroupIndex) return

        val starts = ws.reorderablePageGroupStarts
        val displacedPage = if (targetGroupIndex in 0 until starts.size()) {
            ws.getPageAt(starts[targetGroupIndex])
        } else {
            null
        }
        val pageStepWorkspacePx = ws.width.toFloat().coerceAtLeast(1f)
        val direction = if (targetGroupIndex > fromGroup) 1f else -1f

        val prevTx = cell.translationX
        val prevTy = cell.translationY
        cell.translationX = 0f

        if (!ws.moveReorderablePageGroup(fromGroup, targetGroupIndex)) {
            cell.translationX = prevTx
            return
        }

        // Smoothly glide the displaced sibling page from its old slot into its new slot.
        if (displacedPage != null && displacedPage != cell) {
            displacedPage.animate().cancel()
            displacedPage.translationX = direction * pageStepWorkspacePx
            displacedPage.animate()
                .translationX(0f)
                .setDuration(REORDER_SLIDE_DURATION_MS)
                .setInterpolator(Interpolators.DECELERATE_2)
                .start()
        }

        draggedGroupIndex = targetGroupIndex
        hasDraggedDuringPageDrag = true
        dragAnchorRawX = lastRawX
        cell.translationX = 0f
        cell.translationY = prevTy
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        updateDefaultHomeIcon()
    }

    private fun finishPageDrag(isUp: Boolean) {
        val ws = workspace
        val groupToActOn = draggedGroupIndex
        val shouldShowRemoveDialog = isUp && !hasDraggedDuringPageDrag

        cancelDragState(animate = true)

        if (ws == null || groupToActOn < 0) return

        val starts = ws.reorderablePageGroupStarts
        val targetPage = if (groupToActOn in 0 until starts.size()) {
            starts[groupToActOn]
        } else {
            ws.pageNearestToCenterOfScreen
        }
        if (targetPage in 0 until ws.childCount) {
            ws.snapToPage(targetPage)
        }

        if (shouldShowRemoveDialog) {
            if (ws.canRemovePageGroup(groupToActOn)) {
                showRemovePageDialog(groupToActOn)
            } else {
                Toast.makeText(
                    context,
                    R.string.edit_mode_cannot_remove_page,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    private fun cancelDragState(animate: Boolean) {
        removeCallbacks(longPressRunnable)
        removeCallbacks(edgeScrollRunnable)

        val ws = workspace
        val cell = draggedView
        if (cell != null) {
            cell.animate().cancel()
            if (animate) {
                cell.animate()
                    .translationX(0f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .translationZ(0f)
                    .setDuration(200)
                    .setInterpolator(Interpolators.DECELERATE_2)
                    .withEndAction {
                        cell.translationX = 0f
                        cell.translationY = 0f
                        cell.scaleX = 1f
                        cell.scaleY = 1f
                        cell.translationZ = 0f
                    }
                    .start()
            } else {
                cell.translationX = 0f
                cell.translationY = 0f
                cell.scaleX = 1f
                cell.scaleY = 1f
                cell.translationZ = 0f
            }
        }

        if (ws != null) {
            for (i in 0 until ws.childCount) {
                val sibling = ws.getPageAt(i) ?: continue
                if (sibling != cell) {
                    val targetAlpha = if (ws.isEditModeAddPageIndex(i)) 0.65f else 1f
                    sibling.animate().cancel()
                    sibling.translationX = 0f
                    sibling.translationY = 0f
                    sibling.scaleX = 1f
                    sibling.scaleY = 1f
                    sibling.translationZ = 0f
                    if (animate) {
                        sibling.animate().alpha(targetAlpha).setDuration(180).start()
                    } else {
                        sibling.alpha = targetAlpha
                    }
                }
            }
        }

        isDraggingPage = false
        hasDraggedDuringPageDrag = false
        draggedGroupIndex = -1
        draggedView = null
    }

    private fun showRemovePageDialog(groupIndex: Int) {
        val ws = workspace ?: return
        val launcher = context as? Launcher ?: return
        if (!ws.canRemovePageGroup(groupIndex)) return

        val itemCount = ws.getPageGroupItemCount(groupIndex)
        val message = if (itemCount > 0) {
            resources.getQuantityString(
                R.plurals.edit_mode_remove_page_confirm_items,
                itemCount,
                itemCount,
            )
        } else {
            resources.getString(R.string.edit_mode_remove_page_confirm_empty)
        }

        // Uses the exact same ComposeBottomSheet(allowPartialExpand = true) and M3 Expressive
        // layout structure as CustomizeAppDialog when editing an individual icon.
        ComposeBottomSheet.show(
            context = launcher,
            allowPartialExpand = true,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(top = 8.dp, bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.errorContainer),
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_symbol_delete),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = stringResource(id = R.string.edit_mode_remove_page),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(24.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = { close(true) },
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(text = stringResource(id = android.R.string.cancel))
                    }
                    Button(
                        onClick = {
                            close(true)
                            ws.removePageGroup(groupIndex)
                            updateDefaultHomeIcon()
                        },
                        shape = MaterialTheme.shapes.large,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(text = stringResource(id = R.string.action_delete))
                    }
                }
            }
        }
    }

    private fun findPageIndexAt(rawX: Float, rawY: Float): Int {
        val ws = workspace ?: return -1
        val scaleX = ws.scaleX.takeIf { it > 0.01f } ?: 1f
        val scaleY = ws.scaleY.takeIf { it > 0.01f } ?: 1f
        for (i in 0 until ws.childCount) {
            val child = ws.getPageAt(i) ?: continue
            child.getLocationOnScreen(tmpLoc)
            val left = tmpLoc[0].toFloat()
            val top = tmpLoc[1].toFloat()
            val right = left + child.width * scaleX * child.scaleX
            val bottom = top + child.height * scaleY * child.scaleY
            tmpRectF.set(left, top, right, bottom)
            if (tmpRectF.contains(rawX, rawY)) {
                return i
            }
        }
        return -1
    }

    private fun isHomeScreenLocked(): Boolean = PreferenceManager2.getInstance(context).lockHomeScreen.firstBlocking()

    companion object {
        private const val DRAG_FOCUS_SCALE = 1.05f
        private const val UNFOCUSED_PAGE_ALPHA = 0.65f
        private const val EDGE_SCROLL_INTERVAL_MS = 450L
        private const val REORDER_SLIDE_DURATION_MS = 240L
        private const val DARK_CONTENT_COLOR = 0xFF2B2B2B.toInt()
        private const val NON_DEFAULT_HOME_GREY = 0xFF9E9E9E.toInt()

        fun resetAllWorkspacePageTransforms(workspace: Workspace<*>) {
            for (i in 0 until workspace.childCount) {
                val page = workspace.getPageAt(i) ?: continue
                page.animate().cancel()
                page.translationX = 0f
                page.translationY = 0f
                page.scaleX = 1f
                page.scaleY = 1f
                page.translationZ = 0f
                page.alpha = 1f
            }
        }
    }
}
