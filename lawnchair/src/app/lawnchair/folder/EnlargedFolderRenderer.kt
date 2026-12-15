package app.lawnchair.folder

import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.DisplayMetrics
import androidx.core.graphics.ColorUtils
import app.lawnchair.icons.ExtendedBitmapDrawable
import app.lawnchair.icons.FolderCustomIconHelper
import app.lawnchair.icons.iconpack.CustomImageIconHelper
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.theme.color.tokens.ColorTokens
import app.lawnchair.util.resolveFolderPreviewColor
import com.android.launcher3.BubbleTextView
import com.android.launcher3.DeviceProfile
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherSettings
import com.android.launcher3.Utilities
import com.android.launcher3.apppairs.AppPairIconDrawingParams
import com.android.launcher3.apppairs.AppPairIconGraphic
import com.android.launcher3.dot.DotInfo
import com.android.launcher3.dot.FolderDotInfo
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.graphics.ShapeDelegate
import com.android.launcher3.graphics.ThemeManager
import com.android.launcher3.icons.BitmapInfo
import com.android.launcher3.icons.CacheableShortcutInfo
import com.android.launcher3.icons.DotRenderer
import com.android.launcher3.icons.LauncherIcons
import com.android.launcher3.icons.PlaceHolderIconDrawable
import com.android.launcher3.icons.ThemedBitmap
import com.android.launcher3.icons.cache.CacheLookupFlag
import com.android.launcher3.model.data.AppPairInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.ItemInfoWithIcon
import com.android.launcher3.shortcuts.ShortcutKey
import com.android.launcher3.shortcuts.ShortcutRequest
import com.android.launcher3.util.Executors
import com.android.launcher3.views.ActivityContext
import java.util.IdentityHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renders and hit-tests an enlarged 2x2 workspace folder directly inside [FolderIcon]:
 * - Fills the full 2x2 widget-aligned footprint on the workspace grid.
 * - When a custom folder icon or Cover Mode is active, renders that enlarged icon (respecting
 *   custom image transparency / active icon shape / themed icons) at full 2x2 resolution instead
 *   of the default 2x2 mini-app grid.
 * - Otherwise renders the default 2x2 grid using the user's active folder shape
 *   ([ThemeManager.folderShape]) for both the outer folder background and the bottom-right mini
 *   overflow folder cluster, with no outline stroke:
 *   - Up to 4 items: 2x2 grid of full-sized, directly tappable app icons.
 *   - More than 4 items: 3 full-sized directly tappable app icons + a bottom-right mini 2x2 cluster
 *     for the remaining apps (tapping the mini cluster or folder background opens the full folder).
 */
class EnlargedFolderRenderer(
    private val context: Context,
    private val folderIcon: FolderIcon,
) {
    private data class HeroIconVisual(
        val drawable: Drawable,
        val isAdaptive: Boolean,
        val badge: Drawable? = null,
    )

    private val cardRect = RectF()
    private val overflowPillRect = RectF()
    private val quadrantRects = Array(QUADRANT_COUNT) { RectF() }
    private val miniSlotRects = Array(QUADRANT_COUNT) { RectF() }
    private val tmpBounds = Rect()
    private val heroClipPath = Path()
    private var heroClipShape: ShapeDelegate? = null
    private var heroClipSizePx: Float = -1f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val overflowPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val dotParams = DotRenderer.DrawParams()
    private val overflowDotInfo = FolderDotInfo()
    private val drawableCache = IdentityHashMap<ItemInfo, Drawable>()
    private val lowResUpgradePending = IdentityHashMap<ItemInfoWithIcon, Boolean>()
    private val quadrantHighResCache = IdentityHashMap<ItemInfo, Pair<String, HeroIconVisual>>()
    private val quadrantHighResLoading = IdentityHashMap<ItemInfo, String>()

    private var heroVisual: HeroIconVisual? = null
    private var heroCacheKey: String? = null
    private var heroLoadingKey: String? = null
    private var heroFallbackDrawable: Drawable? = null
    private var heroFallbackKey: String? = null

    private var cachedBgColor: Int = Color.TRANSPARENT
    private var cachedDotColor: Int = Color.TRANSPARENT
    private var colorsInitialized = false

    private var cachedShape: ShapeDelegate? = null
    private var cachedUsesTightCornerInset: Boolean = false
    private var labelTopMarginPx = 0
    private var labelStartMarginPx = 0
    private var labelEndMarginPx = 0

    fun invalidateDrawables() {
        drawableCache.clear()
        lowResUpgradePending.clear()
        quadrantHighResCache.clear()
        quadrantHighResLoading.clear()
        heroVisual = null
        heroCacheKey = null
        heroLoadingKey = null
        heroFallbackDrawable = null
        heroFallbackKey = null
    }

    fun invalidateColors() {
        colorsInitialized = false
        cachedShape = null
        heroClipShape = null
        heroClipSizePx = -1f
        invalidateDrawables()
    }

    /**
     * Returns whether the enlarged folder currently displays a single enlarged hero icon
     * (either a custom folder icon or a Cover Mode first-app icon) instead of the 2x2 app grid.
     */
    fun isHeroModeActive(): Boolean = folderIcon.hasCustomIcon() || folderIcon.isCoverModeActive()

    fun getCardSidePx(): Float = cardRect.width()

    /**
     * Returns the rendered size of a primary quadrant icon in normal 2x2 enlarged mode, or `0f`
     * when displaying a single hero icon (Cover Mode / custom folder icon).
     */
    fun getAnimationBaseSlotSizePx(): Float {
        if (isHeroModeActive() || cardRect.width() <= 0f) return 0f
        return quadrantRects[0].width()
    }

    /**
     * Returns how many items on page 0 are visibly represented on the closed enlarged folder card
     * (up to 7 in normal 2x2 grid mode: 3 large quadrants + 4 mini slots; 0 in hero mode).
     */
    fun getVisiblePreviewCount(totalCount: Int): Int {
        if (isHeroModeActive() || totalCount <= 0) return 0
        return min(totalCount, DIRECT_COUNT_WITH_OVERFLOW + QUADRANT_COUNT)
    }

    /**
     * Writes the exact closed-state slot rect of icon [index] (out of [totalCount] items on page 0)
     * in coordinates relative to [cardRect]'s top-left corner into [outRect].
     * Returns `false` when in hero mode or when layout has not been computed yet.
     */
    fun getAnimationSlotRectRelativeToCard(index: Int, totalCount: Int, outRect: RectF): Boolean {
        if (isHeroModeActive() || cardRect.width() <= 0f || index < 0) return false
        val hasOverflow = totalCount > QUADRANT_COUNT
        val source = when {
            !hasOverflow && index < QUADRANT_COUNT -> quadrantRects[index]

            hasOverflow && index < DIRECT_COUNT_WITH_OVERFLOW -> quadrantRects[index]

            hasOverflow && index < DIRECT_COUNT_WITH_OVERFLOW + QUADRANT_COUNT ->
                miniSlotRects[index - DIRECT_COUNT_WITH_OVERFLOW]

            else -> {
                val miniSize = miniSlotRects[0].width()
                val cx = overflowPillRect.centerX()
                val cy = overflowPillRect.centerY()
                outRect.set(
                    cx - miniSize / 2f - cardRect.left,
                    cy - miniSize / 2f - cardRect.top,
                    cx + miniSize / 2f - cardRect.left,
                    cy + miniSize / 2f - cardRect.top,
                )
                return true
            }
        }
        outRect.set(
            source.left - cardRect.left,
            source.top - cardRect.top,
            source.right - cardRect.left,
            source.bottom - cardRect.top,
        )
        return true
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

    private fun currentHeroClipPath(cardSide: Float): Path {
        val iconShape = ThemeManager.INSTANCE.get(context).iconShape
        if (iconShape !== heroClipShape || heroClipSizePx != cardSide) {
            heroClipShape = iconShape
            heroClipSizePx = cardSide
            heroClipPath.set(iconShape.getPath(cardSide))
        }
        return heroClipPath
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

        val horizontalLandscape = grid.isHorizontalIconLayout()
        val cardSide: Float
        val left: Float
        val top: Float
        if (horizontalLandscape) {
            val density = context.resources.displayMetrics.density
            val padV = (2f * density).roundToInt()
            val padH = max(grid.workspaceCellPaddingXPx, (4f * density).roundToInt())
            val insetLeft = paddingLeft + padH
            val insetTop = paddingTop + padV
            val insetRight = paddingRight + padH
            val insetBottom = paddingBottom + padV

            val availW = max(0, width - insetLeft - insetRight).toFloat()
            val availH = max(0, height - insetTop - insetBottom).toFloat()
            // Cap the square card to ~52% of the 2x2 width when the label is visible so the side
            // label gets generous breathing room instead of squeezing against the outer edge.
            val maxCardW = if (textVisible) availW * 0.52f else availW
            cardSide = min(availH, maxCardW)
            val isRtl = Utilities.isRtl(context.resources)
            left = if (isRtl) {
                width - insetRight - cardSide
            } else {
                insetLeft.toFloat()
            }
            top = insetTop + (availH - cardSide) / 2f

            val gapPx = max(grid.iconDrawablePaddingPx, (6f * density).roundToInt())
            labelTopMarginPx = 0
            labelStartMarginPx = (padH + cardSide + gapPx).roundToInt()
            labelEndMarginPx = padH
        } else {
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
            // while keeping the user's folder/icon shape undistorted.
            cardSide = min(availW, availH)
            left = insetLeft + (availW - cardSide) / 2f
            top = insetTop + (availH - cardSide) / 2f

            labelTopMarginPx = (top + cardSide + grid.iconDrawablePaddingPx).roundToInt()
            labelStartMarginPx = 0
            labelEndMarginPx = 0
        }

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

        return labelTopMarginPx
    }

    fun getLabelTopMarginPx(): Int = labelTopMarginPx

    fun getLabelStartMarginPx(): Int = labelStartMarginPx

    fun getLabelEndMarginPx(): Int = labelEndMarginPx

    fun getCardBounds(outRect: Rect) {
        val side = cardRect.width().roundToInt()
        val l = cardRect.left.roundToInt()
        val t = cardRect.top.roundToInt()
        outRect.set(l, t, l + side, t + side)
    }

    /**
     * Hit-tests `(x, y)` (in [FolderIcon] local coordinates) against the directly-tappable app
     * slots. Returns the matching [ItemInfo] and its icon bounds, or `null` when the folder is in
     * hero mode (Cover Mode / custom icon) or the user tapped the overflow mini cluster, an empty
     * slot, or the folder background/label.
     */
    fun getDirectLaunchItems(): List<ItemInfo> {
        if (isHeroModeActive()) return emptyList()
        val info = folderIcon.mInfo ?: return emptyList()
        val contents = info.getContents()
        if (contents.isEmpty()) return emptyList()
        val hasOverflow = contents.size > QUADRANT_COUNT
        val directCount = if (hasOverflow) DIRECT_COUNT_WITH_OVERFLOW else contents.size
        return contents.subList(0, directCount.coerceAtMost(contents.size))
    }

    fun findDirectLaunchItem(x: Float, y: Float): Pair<ItemInfo, Rect>? {
        if (isHeroModeActive()) return null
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
        folderDotInfo: FolderDotInfo?,
        forceHideDot: Boolean,
        isAcceptingDrop: Boolean,
    ) {
        if (cardRect.width() <= 0f || cardRect.height() <= 0f) return
        ensureColors()

        val saveCount = canvas.save()
        if (isAcceptingDrop) {
            val acceptScale = 1.04f
            canvas.scale(acceptScale, acceptScale, cardRect.centerX(), cardRect.centerY())
        }

        if (isHeroModeActive()) {
            drawHeroIconMode(canvas, activity, dotRenderer, folderDotInfo, forceHideDot)
            canvas.restoreToCount(saveCount)
            return
        }

        val folderShape = currentFolderShape()

        // 1. Folder background using the user's active folder shape (no outline stroke)
        bgPaint.color = cachedBgColor
        folderShape.drawShape(
            canvas,
            cardRect.left,
            cardRect.top,
            cardRect.width() / 2f,
            bgPaint,
        )

        drawGridContents(canvas, activity, dotRenderer, forceHideDot, folderShape)
        canvas.restoreToCount(saveCount)
    }

    /**
     * Draws only the enlarged folder's solid background layer for [FolderAdaptiveIcon] drag
     * previews. [DragView] clips this layer to the active folder shape mask.
     */
    fun drawDragBackground(canvas: Canvas) {
        if (cardRect.width() <= 0f || cardRect.height() <= 0f) return
        ensureColors()
        bgPaint.color = cachedBgColor
        canvas.drawRect(
            cardRect.left - 2f,
            cardRect.top - 2f,
            cardRect.right + 2f,
            cardRect.bottom + 2f,
            bgPaint,
        )
    }

    /**
     * Draws only the enlarged folder's foreground app icons (and overflow cluster + dots) for
     * [FolderAdaptiveIcon] drag previews so the apps animate with spring parallax inside the
     * folder shape while dragging.
     */
    fun drawDragForeground(
        canvas: Canvas,
        activity: ActivityContext,
        dotRenderer: DotRenderer?,
        forceHideDot: Boolean,
    ) {
        if (cardRect.width() <= 0f || cardRect.height() <= 0f) return
        ensureColors()
        drawGridContents(canvas, activity, dotRenderer, forceHideDot, currentFolderShape())
    }

    private fun drawGridContents(
        canvas: Canvas,
        activity: ActivityContext,
        dotRenderer: DotRenderer?,
        forceHideDot: Boolean,
        folderShape: ShapeDelegate,
    ) {
        val info = folderIcon.mInfo
        val contents = info?.getContents() ?: emptyList()
        if (contents.isEmpty()) return

        val hasOverflow = contents.size > QUADRANT_COUNT
        val directCount = if (hasOverflow) DIRECT_COUNT_WITH_OVERFLOW else contents.size

        // 2. Draw directly-tappable large app icons (3 when >4 items, otherwise up to 4)
        for (i in 0 until directCount) {
            val item = contents[i]
            val slot = quadrantRects[i]
            drawItemInRect(canvas, item, slot, allowHighResUpgrade = true)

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
                drawItemInRect(canvas, contents[idx], miniSlotRects[miniIndex], allowHighResUpgrade = false)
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
    }

    /**
     * Draws an enlarged 2x2 Custom Folder Icon or Cover Mode icon filling [cardRect] cleanly at
     * high resolution, matching the folder's shrunk single-icon appearance (custom image with or
     * without shape mask, custom icon pack, or first app icon with active icon shape / theme).
     */
    private fun drawHeroIconMode(
        canvas: Canvas,
        activity: ActivityContext,
        dotRenderer: DotRenderer?,
        folderDotInfo: FolderDotInfo?,
        forceHideDot: Boolean,
    ) {
        val customIcon = folderIcon.hasCustomIcon()
        val coverMode = folderIcon.isCoverModeActive()
        val coverInfo = if (coverMode) folderIcon.coverInfo else null
        val folderId = folderIcon.mInfo?.id ?: ItemInfo.NO_ID

        val desiredKey = buildHeroCacheKey(customIcon, folderId, coverInfo)
        if (heroCacheKey != desiredKey) {
            ensureHeroVisualLoading(desiredKey, customIcon, folderId, coverInfo)
        }

        val visual = if (heroCacheKey == desiredKey) heroVisual else null
        if (visual != null) {
            drawHeroVisual(canvas, visual, cardRect)
        } else {
            val fallback = getOrCreateHeroFallback(desiredKey, customIcon, folderId, coverInfo)
            if (fallback != null) {
                tmpBounds.set(
                    cardRect.left.roundToInt(),
                    cardRect.top.roundToInt(),
                    cardRect.right.roundToInt(),
                    cardRect.bottom.roundToInt(),
                )
                fallback.bounds = tmpBounds
                fallback.draw(canvas)
            }
        }

        if (!forceHideDot && dotRenderer != null) {
            val dotToDraw: DotInfo? = when {
                coverMode && coverInfo != null -> activity.getDotInfoForItem(coverInfo)
                folderDotInfo != null && folderDotInfo.hasDot() -> folderDotInfo
                else -> null
            }
            if (dotToDraw != null) {
                drawDotForSlot(canvas, dotRenderer, cardRect, dotToDraw)
            }
        }
    }

    private fun drawHeroVisual(canvas: Canvas, visual: HeroIconVisual, rect: RectF) {
        val side = rect.width()
        if (visual.isAdaptive && visual.drawable is AdaptiveIconDrawable) {
            val aid = visual.drawable
            val clipPath = currentHeroClipPath(side)
            val bleed = side * ADAPTIVE_BLEED_FACTOR
            tmpBounds.set(
                (rect.left - bleed).roundToInt(),
                (rect.top - bleed).roundToInt(),
                (rect.right + bleed).roundToInt(),
                (rect.bottom + bleed).roundToInt(),
            )
            val clipSave = canvas.save()
            canvas.translate(rect.left, rect.top)
            canvas.clipPath(clipPath)
            canvas.translate(-rect.left, -rect.top)
            aid.background?.let { bg ->
                bg.bounds = tmpBounds
                bg.draw(canvas)
            }
            aid.foreground?.let { fg ->
                fg.bounds = tmpBounds
                fg.draw(canvas)
            }
            canvas.restoreToCount(clipSave)
        } else {
            tmpBounds.set(
                rect.left.roundToInt(),
                rect.top.roundToInt(),
                rect.right.roundToInt(),
                rect.bottom.roundToInt(),
            )
            visual.drawable.bounds = tmpBounds
            visual.drawable.draw(canvas)
        }

        visual.badge?.let { badge ->
            val badgeSize = (side * HERO_BADGE_SIZE_RATIO).roundToInt()
            if (badgeSize > 0) {
                val bRight = rect.right.roundToInt()
                val bBottom = rect.bottom.roundToInt()
                tmpBounds.set(bRight - badgeSize, bBottom - badgeSize, bRight, bBottom)
                badge.bounds = tmpBounds
                badge.draw(canvas)
            }
        }
    }

    private fun buildHeroCacheKey(
        customIcon: Boolean,
        folderId: Int,
        coverInfo: ItemInfoWithIcon?,
    ): String {
        val prefs = PreferenceManager2.getInstance(context)
        val themed = prefs.themedIcons.firstCached()
        val forceMono = themed && prefs.forceIconMonochrome.firstCached()
        val wrapAdaptive = prefs.wrapAdaptiveIcons.firstCached()
        val iconState = ThemeManager.INSTANCE.get(context).iconState.toUniqueId()
        return if (customIcon) {
            val override = FolderCustomIconHelper.getOverrideItem(context, folderId)
            "custom:$folderId:${override?.packPackageName}/${override?.drawableName}/${override?.type}|$iconState|t=$themed|fm=$forceMono|w=$wrapAdaptive"
        } else {
            val bmpId = coverInfo?.bitmap?.hashCode() ?: 0
            "cover:${coverInfo?.id}:${coverInfo?.targetComponent}:$bmpId|$iconState|t=$themed|fm=$forceMono|w=$wrapAdaptive"
        }
    }

    private fun getOrCreateHeroFallback(
        key: String,
        customIcon: Boolean,
        folderId: Int,
        coverInfo: ItemInfoWithIcon?,
    ): Drawable? {
        if (heroFallbackKey == key) return heroFallbackDrawable
        val fallback = if (customIcon) {
            FolderCustomIconHelper.getCachedFastBitmapDrawable(context, folderId)
        } else if (coverInfo != null) {
            getOrCreateDrawable(coverInfo)
        } else {
            null
        }
        heroFallbackKey = key
        heroFallbackDrawable = fallback
        return fallback
    }

    private fun ensureHeroVisualLoading(
        key: String,
        customIcon: Boolean,
        folderId: Int,
        coverInfo: ItemInfoWithIcon?,
    ) {
        if (heroLoadingKey == key) return
        heroLoadingKey = key
        val appContext = context.applicationContext
        val cardSidePx = max(cardRect.width().roundToInt(), 1)
        val prefs = PreferenceManager2.getInstance(appContext)
        val useTheme = prefs.themedIcons.firstCached()
        val wrapAdaptive = prefs.wrapAdaptiveIcons.firstCached()

        Executors.UI_HELPER_EXECUTOR.execute {
            val resolved = if (customIcon) {
                resolveCustomHeroVisual(appContext, folderId, useTheme, wrapAdaptive)
            } else if (coverInfo != null) {
                resolveCoverHeroVisual(appContext, coverInfo, cardSidePx, useTheme, wrapAdaptive)
            } else {
                null
            }
            Executors.MAIN_EXECUTOR.execute {
                if (heroLoadingKey != key) return@execute
                heroLoadingKey = null
                if (resolved != null) {
                    heroCacheKey = key
                    heroVisual = resolved
                    folderIcon.invalidate()
                }
            }
        }
    }

    private fun resolveHighResIconDpi(appContext: Context): Int = max(
        LauncherAppState.getIDP(appContext).fillResIconDpi,
        DisplayMetrics.DENSITY_XXXHIGH,
    )

    private fun enableBitmapFiltering(drawable: Drawable?) {
        when (drawable) {
            is BitmapDrawable -> drawable.isFilterBitmap = true

            is AdaptiveIconDrawable -> {
                enableBitmapFiltering(drawable.background)
                enableBitmapFiltering(drawable.foreground)
            }
        }
    }

    private fun resolveCustomHeroVisual(
        appContext: Context,
        folderId: Int,
        useTheme: Boolean,
        wrapAdaptive: Boolean,
    ): HeroIconVisual? {
        val overrideItem = FolderCustomIconHelper.getOverrideItem(appContext, folderId) ?: return null
        val isCustomImage = CustomImageIconHelper.isCustomImagePack(overrideItem.packPackageName)
        val highResDpi = resolveHighResIconDpi(appContext)
        val raw = FolderCustomIconHelper.resolveFullDrawable(appContext, folderId, highResDpi)
            ?: return null

        if (raw is AdaptiveIconDrawable) {
            val themed = if (Utilities.ATLEAST_T && useTheme) {
                ThemeManager.INSTANCE.get(appContext).themeController
                    ?.createThemedAdaptiveIcon(appContext, raw, null)
            } else {
                null
            }
            val result = themed ?: raw
            enableBitmapFiltering(result)
            return HeroIconVisual(drawable = result, isAdaptive = true)
        }

        // Custom image with "Keep transparent" (fitShape == false) or icon-pack transparent PNG
        val isFromIconPack = raw is ExtendedBitmapDrawable && raw.isFromIconPack
        if (isCustomImage || isFromIconPack || !wrapAdaptive) {
            enableBitmapFiltering(raw)
            return HeroIconVisual(drawable = raw, isAdaptive = false)
        }

        val wrapped = try {
            LauncherIcons.obtain(appContext).use { li -> li.wrapToAdaptiveIcon(raw) }
        } catch (_: Throwable) {
            null
        }
        return if (wrapped != null) {
            val themed = if (Utilities.ATLEAST_T && useTheme) {
                ThemeManager.INSTANCE.get(appContext).themeController
                    ?.createThemedAdaptiveIcon(appContext, wrapped, null)
            } else {
                null
            }
            val result = themed ?: wrapped
            enableBitmapFiltering(result)
            HeroIconVisual(drawable = result, isAdaptive = true)
        } else {
            enableBitmapFiltering(raw)
            HeroIconVisual(drawable = raw, isAdaptive = false)
        }
    }

    private fun loadHighResItemDrawable(
        appContext: Context,
        item: ItemInfoWithIcon,
        targetSizePx: Int,
        highResDpi: Int,
    ): Drawable? {
        try {
            app.lawnchair.icons.ShortcutCustomizationHelper.resolveCustomIconDrawableForItem(
                appContext,
                item,
                highResDpi,
            )?.let { return it }
            if (item is app.lawnchair.data.webapp.WebAppInfo) {
                return app.lawnchair.icons.ShortcutCustomizationHelper.resolveFullDrawableForWebApp(
                    appContext,
                    item,
                    highResDpi,
                )
            }
            when (item.itemType) {
                LauncherSettings.Favorites.ITEM_TYPE_APPLICATION -> {
                    val intent = item.intent
                    if (intent != null) {
                        val activityInfo = appContext.getSystemService(LauncherApps::class.java)
                            ?.resolveActivity(intent, item.user)
                        if (activityInfo != null) {
                            val provider = LauncherAppState.getInstance(appContext).iconProvider
                            val loaded = if (Utilities.ATLEAST_S) {
                                provider.getIcon(activityInfo.activityInfo, highResDpi)
                            } else {
                                provider.getIcon(activityInfo.applicationInfo, highResDpi)
                            }
                            if (loaded != null) return loaded
                        }
                    }
                }

                LauncherSettings.Favorites.ITEM_TYPE_DEEP_SHORTCUT -> {
                    val shortcuts = ShortcutKey.fromItemInfo(item)
                        .buildRequest(appContext)
                        .query(ShortcutRequest.ALL)
                    if (shortcuts.isNotEmpty()) {
                        val loaded = CacheableShortcutInfo.getIcon(
                            appContext,
                            shortcuts[0],
                            highResDpi,
                        )
                        if (loaded != null) return loaded
                    }
                }
            }
        } catch (_: Throwable) {
            // Fall through to Utilities loader below
        }

        return try {
            val outObj = arrayOfNulls<Any>(1)
            Utilities.loadFullDrawableWithoutTheme(
                context,
                item,
                targetSizePx,
                targetSizePx,
                outObj,
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveCoverHeroVisual(
        appContext: Context,
        coverInfo: ItemInfoWithIcon,
        targetSizePx: Int,
        useTheme: Boolean,
        wrapAdaptive: Boolean,
    ): HeroIconVisual? {
        val badge = if (!coverInfo.matchingLookupFlag.useLowRes()) {
            coverInfo.bitmap.getBadgeDrawable(
                appContext,
                useTheme,
                Utilities.getIconShapeOrNull(appContext),
            )
        } else {
            null
        }

        val highResDpi = resolveHighResIconDpi(appContext)
        val raw = loadHighResItemDrawable(appContext, coverInfo, targetSizePx, highResDpi)

        if (raw is AdaptiveIconDrawable) {
            val themed = if (Utilities.ATLEAST_T && useTheme) {
                ThemeManager.INSTANCE.get(appContext).themeController
                    ?.createThemedAdaptiveIcon(appContext, raw, coverInfo.bitmap)
            } else {
                null
            }
            val result = themed ?: raw
            enableBitmapFiltering(result)
            return HeroIconVisual(drawable = result, isAdaptive = true, badge = badge)
        }

        if (raw != null) {
            val isFromIconPack = raw is ExtendedBitmapDrawable && raw.isFromIconPack
            if (isFromIconPack || !wrapAdaptive) {
                // If themed icons are enabled and the icon cache produced a themed monochrome
                // bitmap for this non-adaptive icon, prefer the themed bitmap so colors match.
                val hasThemedBitmap = coverInfo.bitmap.themedBitmap != null &&
                    coverInfo.bitmap.themedBitmap !== ThemedBitmap.NOT_SUPPORTED
                if (useTheme && hasThemedBitmap) {
                    return HeroIconVisual(
                        drawable = coverInfo.newIcon(appContext, BitmapInfo.FLAG_THEMED),
                        isAdaptive = false,
                        badge = null,
                    )
                }
                enableBitmapFiltering(raw)
                return HeroIconVisual(drawable = raw, isAdaptive = false, badge = badge)
            }

            val wrapped = try {
                LauncherIcons.obtain(appContext).use { li -> li.wrapToAdaptiveIcon(raw) }
            } catch (_: Throwable) {
                null
            }
            if (wrapped != null) {
                val themed = if (Utilities.ATLEAST_T && useTheme) {
                    ThemeManager.INSTANCE.get(appContext).themeController
                        ?.createThemedAdaptiveIcon(appContext, wrapped, coverInfo.bitmap)
                } else {
                    null
                }
                val result = themed ?: wrapped
                enableBitmapFiltering(result)
                return HeroIconVisual(drawable = result, isAdaptive = true, badge = badge)
            }
            enableBitmapFiltering(raw)
            return HeroIconVisual(drawable = raw, isAdaptive = false, badge = badge)
        }

        val flags = if (useTheme) BitmapInfo.FLAG_THEMED else 0
        return HeroIconVisual(drawable = coverInfo.newIcon(appContext, flags), isAdaptive = false)
    }

    private fun drawItemInRect(
        canvas: Canvas,
        item: ItemInfo,
        rect: RectF,
        allowHighResUpgrade: Boolean,
    ) {
        if (allowHighResUpgrade && item is ItemInfoWithIcon && shouldUseHighResForSlot(item, rect)) {
            val desiredKey = buildHeroCacheKey(customIcon = false, folderId = ItemInfo.NO_ID, coverInfo = item)
            val cached = quadrantHighResCache[item]
            if (cached != null && cached.first == desiredKey) {
                drawHeroVisual(canvas, cached.second, rect)
                return
            }
            ensureQuadrantHighResLoading(item, desiredKey, max(rect.width().roundToInt(), 1))
        }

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

    private fun shouldUseHighResForSlot(item: ItemInfoWithIcon, rect: RectF): Boolean {
        val isCustomizedLegacyShortcut =
            item.itemType == LauncherSettings.Favorites.ITEM_TYPE_SHORTCUT &&
                app.lawnchair.icons.ShortcutCustomizationHelper.hasCustomIconOverride(
                    context,
                    app.lawnchair.icons.ShortcutCustomizationHelper.resolveOverrideKey(context, item),
                )
        if (item.itemType != LauncherSettings.Favorites.ITEM_TYPE_APPLICATION &&
            item.itemType != LauncherSettings.Favorites.ITEM_TYPE_DEEP_SHORTCUT &&
            !isCustomizedLegacyShortcut
        ) {
            return false
        }
        val bitmapWidth = item.bitmap.icon.width
        return item.bitmap.isLowRes || bitmapWidth <= 0 || rect.width() > bitmapWidth * 1.05f
    }

    private fun ensureQuadrantHighResLoading(
        item: ItemInfoWithIcon,
        key: String,
        targetSizePx: Int,
    ) {
        if (quadrantHighResLoading[item] == key) return
        quadrantHighResLoading[item] = key
        val appContext = context.applicationContext
        val prefs = PreferenceManager2.getInstance(appContext)
        val useTheme = prefs.themedIcons.firstCached()
        val wrapAdaptive = prefs.wrapAdaptiveIcons.firstCached()

        Executors.UI_HELPER_EXECUTOR.execute {
            val resolved = resolveCoverHeroVisual(
                appContext = appContext,
                coverInfo = item,
                targetSizePx = targetSizePx,
                useTheme = useTheme,
                wrapAdaptive = wrapAdaptive,
            )
            Executors.MAIN_EXECUTOR.execute {
                if (quadrantHighResLoading[item] != key) return@execute
                quadrantHighResLoading.remove(item)
                if (resolved != null) {
                    quadrantHighResCache[item] = key to resolved
                    folderIcon.invalidate()
                }
            }
        }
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
        val cached = drawableCache[item]
        if (cached != null) {
            // Never stay stuck on a cached PlaceHolderIconDrawable once the real bitmap loads.
            if (cached !is PlaceHolderIconDrawable ||
                (item is ItemInfoWithIcon && item.bitmap.isLowRes)
            ) {
                if (item is ItemInfoWithIcon && item.bitmap.isLowRes) {
                    requestHighResUpgrade(item)
                }
                return cached
            }
            drawableCache.remove(item)
        }
        val prefs = PreferenceManager2.getInstance(context)
        val flags = if (prefs.themedIcons.firstCached()) BitmapInfo.FLAG_THEMED else 0
        val created = when (item) {
            is ItemInfoWithIcon -> {
                if (item.bitmap.isLowRes) {
                    requestHighResUpgrade(item)
                }
                item.newIcon(context, flags)
            }

            is AppPairInfo -> {
                val params = AppPairIconDrawingParams(context, BubbleTextView.DISPLAY_FOLDER)
                AppPairIconGraphic.composeDrawable(item, params)
            }

            else -> null
        }
        if (created != null && created !is PlaceHolderIconDrawable) {
            drawableCache[item] = created
        }
        return created
    }

    private fun requestHighResUpgrade(item: ItemInfoWithIcon) {
        if (lowResUpgradePending.put(item, true) != null) return
        val prefs = PreferenceManager2.getInstance(context)
        val lookupFlag = CacheLookupFlag.DEFAULT_LOOKUP_FLAG.withThemeIcon(prefs.themedIcons.firstCached())
        LauncherAppState.getInstance(context).iconCache.updateIconInBackground(
            { updated ->
                lowResUpgradePending.remove(item)
                drawableCache.remove(updated)
                quadrantHighResCache.remove(updated)
                folderIcon.invalidate()
            },
            item,
            lookupFlag,
        )
    }

    private fun computeOverflowPillColor(bgColor: Int): Int {
        val luminance = ColorUtils.calculateLuminance(bgColor)
        val overlay = if (luminance > 0.5) Color.BLACK else Color.WHITE
        return ColorUtils.setAlphaComponent(overlay, 28)
    }

    companion object {
        private const val QUADRANT_COUNT = 4
        private const val DIRECT_COUNT_WITH_OVERFLOW = 3

        // AdaptiveIconDrawable layers are 108dp with a 72dp visible viewport:
        // bleed on each side = (108 - 72) / 2 / 72 = 0.25 of the visible card side.
        private const val ADAPTIVE_BLEED_FACTOR = 0.25f
        private const val HERO_BADGE_SIZE_RATIO = 0.34f

        private const val INNER_PADDING_RATIO_SQUARE = 0.095f
        private const val INNER_PADDING_RATIO_CIRCULAR = 0.145f
        private const val INNER_GAP_RATIO = 0.075f
        private const val MINI_PADDING_RATIO_SQUARE = 0.12f
        private const val MINI_PADDING_RATIO_CIRCULAR = 0.17f
        private const val MINI_GAP_RATIO = 0.09f
    }
}
