package app.lawnchair.views

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Toast
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.theme.color.tokens.ColorTokens
import com.android.app.animation.Interpolators
import com.android.launcher3.CellLayout
import com.android.launcher3.Insettable
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherState
import com.android.launcher3.R
import com.android.launcher3.Workspace
import com.android.launcher3.views.OptionsPopupView
import com.patrykmichalik.opto.core.firstBlocking
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Full-screen overlay shown in [LauncherState.EDIT_MODE].
 *
 * Provides:
 * - Top default-home icon button (primary accent when default, white otherwise; icon only).
 * - Bottom quick actions bar (Wallpaper, Widgets, Home settings).
 * - Direct page preview gestures:
 *   - Smooth horizontal scrolling without losing adjacent previews.
 *   - Tap anywhere outside buttons to exit edit mode (switching to tapped peeking page).
 *   - Long-press a page preview to focus & lift it, freely drag in any direction to reorder
 *     pages live, or drag to the top Remove pill / release in place to open the remove-page dialog.
 */
class EditModeOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr), Insettable {

    private lateinit var topBar: FrameLayout
    private lateinit var defaultHomeButton: ImageButton
    private lateinit var removeTarget: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var wallpaperButton: View
    private lateinit var widgetsButton: View
    private lateinit var settingsButton: View

    private var workspace: Workspace<*>? = null
    private val touchSlop: Int = ViewConfiguration.get(context).scaledTouchSlop
    private val longPressTimeout: Long = ViewConfiguration.getLongPressTimeout().toLong()
    private val dragElevationPx: Float = 16f * resources.displayMetrics.density
    private val edgeScrollZonePx: Float = 56f * resources.displayMetrics.density
    private val removeHitSlopPx: Float = 28f * resources.displayMetrics.density

    private val tmpRect = Rect()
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

    // Page drag-to-reorder / drag-to-remove state
    private var isDraggingPage = false
    private var hasDraggedDuringPageDrag = false
    private var draggedGroupIndex = -1
    private var draggedView: CellLayout? = null
    private var dragAnchorRawX = 0f
    private var dragAnchorRawY = 0f
    private var isHoveringRemoveTarget = false
    private var removeDialog: AlertDialog? = null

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
            if (direction != 0 && !isHoveringRemoveTarget) {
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
        removeTarget = findViewById(R.id.edit_mode_remove_target)
        bottomBar = findViewById(R.id.edit_mode_bottom_bar)
        wallpaperButton = findViewById(R.id.edit_mode_wallpaper_button)
        widgetsButton = findViewById(R.id.edit_mode_widgets_button)
        settingsButton = findViewById(R.id.edit_mode_settings_button)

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
    }

    override fun setInsets(insets: Rect) {
        (topBar.layoutParams as? LayoutParams)?.let { lp ->
            lp.topMargin = insets.top
            topBar.layoutParams = lp
        }
        (bottomBar.layoutParams as? LayoutParams)?.let { lp ->
            lp.bottomMargin = insets.bottom
            bottomBar.layoutParams = lp
        }
    }

    fun showForEditMode(workspace: Workspace<*>, duration: Long) {
        cancelDragState(animate = false)
        dismissRemoveDialog()
        this.workspace = workspace
        workspace.setEditModePageChangeListener(pageChangeListener)

        val isLocked = isHomeScreenLocked()
        widgetsButton.visibility = if (isLocked) GONE else VISIBLE

        updateDefaultHomeIcon()
        topBar.animate().cancel()
        bottomBar.animate().cancel()
        animate().cancel()

        visibility = VISIBLE
        if (duration <= 0) {
            alpha = 1f
            topBar.alpha = 1f
            topBar.translationY = 0f
            bottomBar.alpha = 1f
            bottomBar.translationY = 0f
            return
        }

        alpha = 1f
        val slideOffset = resources.getDimension(R.dimen.edit_mode_bottom_bar_height) * 0.35f
        topBar.alpha = 0f
        topBar.translationY = -slideOffset * 0.5f
        bottomBar.alpha = 0f
        bottomBar.translationY = slideOffset

        topBar.animate()
            .alpha(1f)
            .translationY(0f)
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
        dismissRemoveDialog()
        workspace?.setEditModePageChangeListener(null)

        topBar.animate().cancel()
        bottomBar.animate().cancel()
        animate().cancel()

        if (duration <= 0) {
            applyHiddenState()
            return
        }

        val slideOffset = resources.getDimension(R.dimen.edit_mode_bottom_bar_height) * 0.35f
        topBar.animate()
            .alpha(0f)
            .translationY(-slideOffset * 0.5f)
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
        topBar.translationY = 0f
        bottomBar.alpha = 1f
        bottomBar.translationY = 0f
    }

    fun updateDefaultHomeIcon() {
        val ws = workspace ?: return
        val currentGroup = ws.currentReorderablePageGroupIndex
        val defaultGroup = ws.defaultPageGroupIndex
        val isDefault = currentGroup >= 0 && currentGroup == defaultGroup

        defaultHomeButton.isSelected = isDefault
        val tintColor = if (isDefault) {
            ColorTokens.ColorAccent.resolveColor(context)
        } else {
            Color.WHITE
        }
        defaultHomeButton.imageTintList = ColorStateList.valueOf(tintColor)
        defaultHomeButton.alpha = if (isDefault) 1f else 0.85f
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
            // Subtle feedback even if already default.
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
                if (touchedPageIndex >= 0 && !isHomeScreenLocked()) {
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
                    // Cancel pending workspace gesture cleanly before exiting edit mode.
                    if (forwardingToWorkspace) {
                        val cancelEv = MotionEvent.obtain(event)
                        cancelEv.action = MotionEvent.ACTION_CANCEL
                        ws.onTouchEvent(cancelEv)
                        cancelEv.recycle()
                    }
                    if (touchedPageIndex >= 0 && touchedPageIndex != ws.currentPage) {
                        ws.snapToPage(touchedPageIndex)
                    }
                    launcher.stateManager.goToState(LauncherState.NORMAL)
                } else if (forwardingToWorkspace) {
                    ws.onTouchEvent(event)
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

        val starts = ws.reorderablePageGroupStarts
        val leftmost = ws.getLeftmostVisiblePageForIndex(touchedPageIndex)
        val groupIndex = starts.indexOf(leftmost)
        if (groupIndex < 0) return

        val cell = ws.getPageAt(leftmost) as? CellLayout ?: return

        // Cancel workspace scroll tracking so we own the drag cleanly.
        if (forwardingToWorkspace) {
            val now = android.os.SystemClock.uptimeMillis()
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
        isHoveringRemoveTarget = false

        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)

        // Focus & lift the dragged page preview, dim sibling previews.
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
                sibling.animate()
                    .alpha(UNFOCUSED_PAGE_ALPHA)
                    .setDuration(160)
                    .start()
            }
        }

        showRemoveTargetIfEligible(groupIndex)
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

        // Check hover over top remove pill.
        val canRemove = ws.canRemovePageGroup(draggedGroupIndex)
        val hoveringRemove = canRemove && isPointOverRemoveTarget(rawX, rawY)
        if (hoveringRemove != isHoveringRemoveTarget) {
            isHoveringRemoveTarget = hoveringRemove
            removeTarget.isSelected = hoveringRemove
            removeTarget.animate()
                .scaleX(if (hoveringRemove) 1.08f else 1f)
                .scaleY(if (hoveringRemove) 1.08f else 1f)
                .setDuration(120)
                .start()
            if (hoveringRemove) {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        }

        if (hoveringRemove) {
            removeCallbacks(edgeScrollRunnable)
            return
        }

        // Live horizontal page reorder when dragged past half a scaled page slot.
        val pageStepScreenPx = (ws.width * scaleX).coerceAtLeast(1f)
        val swapThresholdPx = pageStepScreenPx * 0.45f
        val groupCount = ws.reorderablePageGroupStarts.size()

        if (dx > swapThresholdPx && draggedGroupIndex + 1 < groupCount) {
            performLiveReorder(draggedGroupIndex + 1)
        } else if (dx < -swapThresholdPx && draggedGroupIndex - 1 >= 0) {
            performLiveReorder(draggedGroupIndex - 1)
        }

        // Edge auto-scroll for multi-page drags.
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

        // Reset temporary translation before Workspace moves the view, then restore finger offset.
        val prevTx = cell.translationX
        val prevTy = cell.translationY
        cell.translationX = 0f

        if (!ws.moveReorderablePageGroup(fromGroup, targetGroupIndex)) {
            cell.translationX = prevTx
            return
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
        val shouldRemoveFromDrop = isUp && isHoveringRemoveTarget
        val shouldShowRemoveDialogOnHold = isUp && !hasDraggedDuringPageDrag

        cancelDragState(animate = true)

        if (ws == null || groupToActOn < 0) return

        if (shouldRemoveFromDrop || shouldShowRemoveDialogOnHold) {
            if (ws.canRemovePageGroup(groupToActOn)) {
                showRemovePageDialog(groupToActOn)
            } else if (shouldRemoveFromDrop) {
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
                    .setDuration(180)
                    .setInterpolator(Interpolators.DECELERATE_2)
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
                sibling.animate().cancel()
                if (animate) {
                    sibling.animate().alpha(1f).setDuration(160).start()
                } else {
                    sibling.alpha = 1f
                }
            }
        }

        hideRemoveTarget(animate)
        isDraggingPage = false
        hasDraggedDuringPageDrag = false
        draggedGroupIndex = -1
        draggedView = null
        isHoveringRemoveTarget = false
    }

    private fun showRemoveTargetIfEligible(groupIndex: Int) {
        val ws = workspace ?: return
        if (!ws.canRemovePageGroup(groupIndex)) {
            return
        }
        defaultHomeButton.animate().cancel()
        defaultHomeButton.animate()
            .alpha(0f)
            .setDuration(120)
            .withEndAction { defaultHomeButton.visibility = INVISIBLE }
            .start()

        removeTarget.animate().cancel()
        removeTarget.isSelected = false
        removeTarget.visibility = VISIBLE
        removeTarget.alpha = 0f
        removeTarget.scaleX = 0.85f
        removeTarget.scaleY = 0.85f
        removeTarget.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(150)
            .setInterpolator(Interpolators.DECELERATE_2)
            .start()
    }

    private fun hideRemoveTarget(animate: Boolean) {
        removeTarget.animate().cancel()
        removeTarget.isSelected = false
        defaultHomeButton.animate().cancel()

        if (!animate) {
            removeTarget.visibility = GONE
            removeTarget.alpha = 1f
            removeTarget.scaleX = 1f
            removeTarget.scaleY = 1f
            defaultHomeButton.visibility = VISIBLE
            updateDefaultHomeIcon()
            return
        }

        if (removeTarget.visibility == VISIBLE) {
            removeTarget.animate()
                .alpha(0f)
                .scaleX(0.85f)
                .scaleY(0.85f)
                .setDuration(130)
                .withEndAction {
                    removeTarget.visibility = GONE
                    removeTarget.scaleX = 1f
                    removeTarget.scaleY = 1f
                }
                .start()
        }
        defaultHomeButton.visibility = VISIBLE
        val targetAlpha = if (defaultHomeButton.isSelected) 1f else 0.85f
        defaultHomeButton.animate()
            .alpha(targetAlpha)
            .setDuration(150)
            .start()
    }

    private fun showRemovePageDialog(groupIndex: Int) {
        val ws = workspace ?: return
        if (!ws.canRemovePageGroup(groupIndex)) return

        dismissRemoveDialog()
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

        removeDialog = AlertDialog.Builder(context)
            .setTitle(R.string.edit_mode_remove_page)
            .setMessage(message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                ws.removePageGroup(groupIndex)
                updateDefaultHomeIcon()
            }
            .setOnDismissListener { removeDialog = null }
            .show()
    }

    private fun dismissRemoveDialog() {
        removeDialog?.dismiss()
        removeDialog = null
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

    private fun isPointOverRemoveTarget(rawX: Float, rawY: Float): Boolean {
        if (removeTarget.visibility != VISIBLE) return false
        removeTarget.getGlobalVisibleRect(tmpRect)
        tmpRect.inset(-removeHitSlopPx.toInt(), -removeHitSlopPx.toInt())
        return tmpRect.contains(rawX.toInt(), rawY.toInt())
    }

    private fun isHomeScreenLocked(): Boolean =
        PreferenceManager2.getInstance(context).lockHomeScreen.firstBlocking()

    companion object {
        private const val DRAG_FOCUS_SCALE = 1.05f
        private const val UNFOCUSED_PAGE_ALPHA = 0.65f
        private const val EDGE_SCROLL_INTERVAL_MS = 450L
    }
}
