package app.lawnchair.folder

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.theme.color.tokens.ColorTokens
import app.lawnchair.util.resolveFolderPreviewColor
import com.android.launcher3.BubbleTextView
import com.android.launcher3.DeviceProfile
import com.android.launcher3.Utilities
import com.android.launcher3.apppairs.AppPairIconDrawingParams
import com.android.launcher3.apppairs.AppPairIconGraphic
import com.android.launcher3.dot.DotInfo
import com.android.launcher3.dot.FolderDotInfo
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.graphics.ShapeDelegate
import com.android.launcher3.graphics.ThemeManager
import com.android.launcher3.icons.BitmapInfo
import com.android.launcher3.icons.DotRenderer
import com.android.launcher3.model.data.AppPairInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.ItemInfoWithIcon
import com.android.launcher3.views.ActivityContext
import java.util.IdentityHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renders and hit-tests an enlarged 2x2 workspace folder directly inside [FolderIcon]:
 * - Fills the full 2x2 widget-aligned footprint on the workspace grid.
 * - Uses the user's active folder shape ([ThemeManager.folderShape]) for both the outer enlarged
 *   folder background and the bottom-right mini overflow folder cluster, with no outline stroke.
 * - Up to 4 items: 2x2 grid of full-sized, directly tappable app icons.
 * - More than 4 items: 3 full-sized directly tappable app icons + a bottom-right mini 2x2 cluster
 *   for the remaining apps (tapping the mini cluster or folder background opens the full folder).
 */
class EnlargedFolderRenderer(
    private val context: Context,
    private val folderIcon: FolderIcon,
) {
    private val cardRect = RectF()
    private val overflowPillRect = RectF()
    private val quadrantRects = Array(QUADRANT_COUNT) { RectF() }
    private val miniSlotRects = Array(QUADRANT_COUNT) { RectF() }
    private val tmpBounds = Rect()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val overflowPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val dotParams = DotRenderer.DrawParams()
    private val overflowDotInfo = FolderDotInfo()
    private val drawableCache = IdentityHashMap<ItemInfo, Drawable>()

    private var cachedBgColor: Int = Color.TRANSPARENT
    private var cachedDotColor: Int = Color.TRANSPARENT
    private var colorsInitialized = false

    private var cachedShape: ShapeDelegate? = null
    private var cachedUsesTightCornerInset: Boolean = false
    private var labelTopMarginPx = 0

    fun invalidateDrawables() {
        drawableCache.clear()
    }

    fun invalidateColors() {
        colorsInitialized = false
        cachedShape = null
        drawableCache.clear()
    }

    private fun ensureColors() {
        if (colorsInitialized) return
        cachedBgColor = resolveFolderPreviewColor(context)
        val prefs = PreferenceManager2.getInstance(context)
        val customDotColor = prefs.notificationDotColor.firstCached()
            .colorPreferenceEntry.lightColor(context)
        cachedDotColor = if (customDotColor != 0) {
            customDotColor
        } else {
            ColorTokens.DotColor.resolveColor(context)
        }
        colorsInitialized = true
    }

    private fun currentFolderShape(): ShapeDelegate {
        val shape = ThemeManager.INSTANCE.get(context).folderShape
        if (shape !== cachedShape) {
            cachedShape = shape
            cachedUsesTightCornerInset = hasClippedCorners(shape)
        }
        return shape
    }

    /**
     * Checks whether [shape] clips its outer corners (e.g. Circle, Diamond, Teardrop) so we can
     * inset the inner 2x2 icons slightly further to stay cleanly inside the shape boundary.
     */
    private fun hasClippedCorners(shape: ShapeDelegate): Boolean {
        if (shape is ShapeDelegate.Circle) return true
        return try {
            val path = shape.getPath(100f)
            val region = Region()
            region.setPath(path, Region(0, 0, 100, 100))
            !region.contains(16, 16) ||
                !region.contains(84, 16) ||
                !region.contains(16, 84) ||
                !region.contains(84, 84)
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Recomputes the enlarged 2x2 folder bounds to match a 2x2 widget's visual footprint on the
     * workspace grid, and synchronizes [FolderIcon.getFolderBackground] preview metrics so
     * open/close reveal animations originate directly from the enlarged folder.
     */
    fun computeLayout(
        width: Int,
        height: Int,
        paddingLeft: Int,
        paddingTop: Int,
        paddingRight: Int,
        paddingBottom: Int,
        grid: DeviceProfile,
        textVisible: Boolean,
        labelHeightPx: Int,
    ): Int {
        currentFolderShape()

        val wp = grid.widgetPadding
        val insetLeft = paddingLeft + wp.left
        val insetTop = paddingTop + wp.top
        val insetRight = paddingRight + wp.right
        val insetBottom = paddingBottom + wp.bottom

        val availW = max(0, width - insetLeft - insetRight).toFloat()
        val labelSpace = if (textVisible) {
            (labelHeightPx + grid.iconDrawablePaddingPx).toFloat()
        } else {
            0f
        }
        val availH = max(0f, height - insetTop - insetBottom - labelSpace)

        // Fill the full 2x2 widget-aligned square footprint so proportions match 2x2 widgets
        // while keeping the user's folder shape (Circle, Squircle, Teardrop, etc.) undistorted.
        val cardSide = min(availW, availH)
        val left = insetLeft + (availW - cardSide) / 2f
        val top = insetTop + (availH - cardSide) / 2f

        cardRect.set(left, top, left + cardSide, top + cardSide)

        // Sync PreviewBackground & layoutRule metrics so FolderAnimationSpringBuilderManager,
        // FolderAnimationManager, and getPreviewBounds match the enlarged 2x2 card cleanly
        // even immediately after an activity recreate (e.g. changing folder shape).
        val cardSidePx = cardSide.roundToInt()
        folderIcon.folderBackground.setEnlargedPreviewBounds(
            cardSidePx,
            left.roundToInt(),
            top.roundToInt(),
        )
        if (cardSidePx > 0 && grid.folderChildIconSizePx > 0) {
            folderIcon.layoutRule.init(
                cardSidePx,
                grid.folderChildIconSizePx.toFloat(),
                Utilities.isRtl(context.resources),
                grid.numFolderColumns,
            )
        }

        // Inner 2x2 quadrant geometry — slightly deeper inset for circular/clipped-corner shapes
        // so the 4 icons stay comfortably inside the folder shape.
        val innerPadRatio = if (cachedUsesTightCornerInset) {
            INNER_PADDING_RATIO_CIRCULAR
        } else {
            INNER_PADDING_RATIO_SQUARE
        }
        val innerPad = cardSide * innerPadRatio
        val gap = cardSide * INNER_GAP_RATIO
        val slotSize = max(0f, (cardSide - 2f * innerPad - gap) / 2f)

        for (i in 0 until QUADRANT_COUNT) {
            val col = i % 2
            val row = i / 2
            val qLeft = left + innerPad + col * (slotSize + gap)
            val qTop = top + innerPad + row * (slotSize + gap)
            quadrantRects[i].set(qLeft, qTop, qLeft + slotSize, qTop + slotSize)
        }

        // Bottom-right mini 2x2 cluster geometry (inside quadrant 3)
        overflowPillRect.set(quadrantRects[3])
        val miniPadRatio = if (cachedUsesTightCornerInset) {
            MINI_PADDING_RATIO_CIRCULAR
        } else {
            MINI_PADDING_RATIO_SQUARE
        }
        val miniPad = slotSize * miniPadRatio
        val miniGap = slotSize * MINI_GAP_RATIO
        val miniSize = max(0f, (slotSize - 2f * miniPad - miniGap) / 2f)
        for (i in 0 until QUADRANT_COUNT) {
            val col = i % 2
            val row = i / 2
            val mLeft = overflowPillRect.left + miniPad + col * (miniSize + miniGap)
            val mTop = overflowPillRect.top + miniPad + row * (miniSize + miniGap)
            miniSlotRects[i].set(mLeft, mTop, mLeft + miniSize, mTop + miniSize)
        }

        labelTopMarginPx = (cardRect.bottom + grid.iconDrawablePaddingPx).roundToInt()
        return labelTopMarginPx
    }

    fun getLabelTopMarginPx(): Int = labelTopMarginPx

    fun getCardBounds(outRect: Rect) {
        outRect.set(
            cardRect.left.roundToInt(),
            cardRect.top.roundToInt(),
            cardRect.right.roundToInt(),
            cardRect.bottom.roundToInt(),
        )
    }

    /**
     * Hit-tests `(x, y)` (in [FolderIcon] local coordinates) against the directly-tappable app
     * slots. Returns the matching [ItemInfo] and its icon bounds, or `null` when the user tapped
     * the overflow mini cluster, an empty slot, or the folder background/label.
     */
    fun findDirectLaunchItem(x: Float, y: Float): Pair<ItemInfo, Rect>? {
        val info = folderIcon.mInfo ?: return null
        val contents = info.getContents()
        if (contents.isEmpty()) return null

        val hasOverflow = contents.size > QUADRANT_COUNT
        val directCount = if (hasOverflow) DIRECT_COUNT_WITH_OVERFLOW else contents.size
        val hitSlop = cardRect.width() * 0.025f

        for (i in 0 until directCount) {
            val q = quadrantRects[i]
            if (x >= q.left - hitSlop &&
                x <= q.right + hitSlop &&
                y >= q.top - hitSlop &&
                y <= q.bottom + hitSlop
            ) {
                val bounds = Rect(
                    q.left.roundToInt(),
                    q.top.roundToInt(),
                    q.right.roundToInt(),
                    q.bottom.roundToInt(),
                )
                return contents[i] to bounds
            }
        }
        return null
    }

    fun draw(
        canvas: Canvas,
        activity: ActivityContext,
        dotRenderer: DotRenderer?,
        forceHideDot: Boolean,
        isAcceptingDrop: Boolean,
    ) {
        if (cardRect.width() <= 0f || cardRect.height() <= 0f) return
        ensureColors()
        val folderShape = currentFolderShape()

        val saveCount = canvas.save()
        if (isAcceptingDrop) {
            val acceptScale = 1.04f
            canvas.scale(acceptScale, acceptScale, cardRect.centerX(), cardRect.centerY())
        }

        // 1. Folder background using the user's active folder shape (no outline stroke)
        bgPaint.color = cachedBgColor
        folderShape.drawShape(
            canvas,
            cardRect.left,
            cardRect.top,
            cardRect.width() / 2f,
            bgPaint,
        )

        val info = folderIcon.mInfo
        val contents = info?.getContents() ?: emptyList()
        if (contents.isEmpty()) {
            canvas.restoreToCount(saveCount)
            return
        }

        val hasOverflow = contents.size > QUADRANT_COUNT
        val directCount = if (hasOverflow) DIRECT_COUNT_WITH_OVERFLOW else contents.size

        // 2. Draw directly-tappable large app icons (3 when >4 items, otherwise up to 4)
        for (i in 0 until directCount) {
            val item = contents[i]
            val slot = quadrantRects[i]
            drawItemInRect(canvas, item, slot)

            if (!forceHideDot && dotRenderer != null) {
                val itemDot = activity.getDotInfoForItem(item)
                if (itemDot != null) {
                    drawDotForSlot(canvas, dotRenderer, slot, itemDot)
                }
            }
        }

        // 3. Draw bottom-right mini 2x2 overflow folder using the same active folder shape
        if (hasOverflow) {
            overflowPillPaint.color = computeOverflowPillColor(cachedBgColor)
            folderShape.drawShape(
                canvas,
                overflowPillRect.left,
                overflowPillRect.top,
                overflowPillRect.width() / 2f,
                overflowPillPaint,
            )

            val overflowEnd = min(contents.size, DIRECT_COUNT_WITH_OVERFLOW + QUADRANT_COUNT)
            for (idx in DIRECT_COUNT_WITH_OVERFLOW until overflowEnd) {
                val miniIndex = idx - DIRECT_COUNT_WITH_OVERFLOW
                drawItemInRect(canvas, contents[idx], miniSlotRects[miniIndex])
            }

            if (!forceHideDot && dotRenderer != null) {
                overflowDotInfo.reset()
                for (idx in DIRECT_COUNT_WITH_OVERFLOW until contents.size) {
                    overflowDotInfo.addDotInfo(activity.getDotInfoForItem(contents[idx]))
                }
                if (overflowDotInfo.hasDot()) {
                    drawDotForSlot(canvas, dotRenderer, overflowPillRect, overflowDotInfo)
                }
            }
        }

        canvas.restoreToCount(saveCount)
    }

    private fun drawItemInRect(canvas: Canvas, item: ItemInfo, rect: RectF) {
        val drawable = getOrCreateDrawable(item) ?: return
        tmpBounds.set(
            rect.left.roundToInt(),
            rect.top.roundToInt(),
            rect.right.roundToInt(),
            rect.bottom.roundToInt(),
        )
        drawable.bounds = tmpBounds
        drawable.draw(canvas)
    }

    private fun drawDotForSlot(
        canvas: Canvas,
        dotRenderer: DotRenderer,
        slot: RectF,
        dotInfo: DotInfo,
    ) {
        dotParams.iconBounds.set(
            slot.left.roundToInt(),
            slot.top.roundToInt(),
            slot.right.roundToInt(),
            slot.bottom.roundToInt(),
        )
        Utilities.scaleRectAboutCenter(dotParams.iconBounds, 0.92f)
        dotParams.scale = 1f
        dotParams.dotColor = cachedDotColor
        dotRenderer.draw(canvas, dotParams, dotInfo.notificationCount)
    }

    private fun getOrCreateDrawable(item: ItemInfo): Drawable? {
        drawableCache[item]?.let { return it }
        val prefs = PreferenceManager2.getInstance(context)
        val flags = if (prefs.themedIcons.firstCached()) BitmapInfo.FLAG_THEMED else 0
        val created = when (item) {
            is ItemInfoWithIcon -> item.newIcon(context, flags)

            is AppPairInfo -> {
                val params = AppPairIconDrawingParams(context, BubbleTextView.DISPLAY_FOLDER)
                AppPairIconGraphic.composeDrawable(item, params)
            }

            else -> null
        }
        if (created != null) {
            drawableCache[item] = created
        }
        return created
    }

    private fun computeOverflowPillColor(bgColor: Int): Int {
        val luminance = ColorUtils.calculateLuminance(bgColor)
        val overlay = if (luminance > 0.5) Color.BLACK else Color.WHITE
        return ColorUtils.setAlphaComponent(overlay, 28)
    }

    companion object {
        private const val QUADRANT_COUNT = 4
        private const val DIRECT_COUNT_WITH_OVERFLOW = 3

        private const val INNER_PADDING_RATIO_SQUARE = 0.095f
        private const val INNER_PADDING_RATIO_CIRCULAR = 0.145f
        private const val INNER_GAP_RATIO = 0.075f
        private const val MINI_PADDING_RATIO_SQUARE = 0.12f
        private const val MINI_PADDING_RATIO_CIRCULAR = 0.17f
        private const val MINI_GAP_RATIO = 0.09f
    }
}
