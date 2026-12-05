package app.lawnchair.folder

import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.Toast
import app.lawnchair.LawnchairLauncher
import com.android.launcher3.CellLayout
import com.android.launcher3.LauncherSettings
import com.android.launcher3.R
import com.android.launcher3.celllayout.CellLayoutLayoutParams
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.android.msdl.data.model.MSDLToken

/**
 * Handles Nothing-style 1-tap enlarging (1x1 -> 2x2) and shrinking (2x2 -> 1x1)
 * for home-screen folders, automatically reflowing neighboring workspace items when needed.
 */
object EnlargedFolderController {
    private const val ENLARGED_SPAN = 2
    private const val SETTLE_ANIM_DURATION_MS = 220L

    @JvmStatic
    fun canEnlarge(folderIcon: FolderIcon): Boolean {
        val info = folderIcon.mInfo ?: return false
        if (folderIcon.isInAppDrawer) return false
        if (info.container != LauncherSettings.Favorites.CONTAINER_DESKTOP) return false
        val cellLayout = findParentCellLayout(folderIcon) ?: return false
        return cellLayout.countX >= ENLARGED_SPAN && cellLayout.countY >= ENLARGED_SPAN
    }

    @JvmStatic
    fun toggleEnlarge(launcher: LawnchairLauncher, folderIcon: FolderIcon) {
        val info = folderIcon.mInfo ?: return
        MSDLPlayerWrapper.INSTANCE.get(launcher).playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
        if (info.isEnlarged) {
            shrinkFolder(launcher, folderIcon)
        } else {
            enlargeFolder(launcher, folderIcon)
        }
    }

    private fun enlargeFolder(launcher: LawnchairLauncher, folderIcon: FolderIcon) {
        val info = folderIcon.mInfo ?: return
        val cellLayout = findParentCellLayout(folderIcon) ?: return
        val lp = folderIcon.layoutParams as? CellLayoutLayoutParams ?: return
        val countX = cellLayout.countX
        val countY = cellLayout.countY
        if (countX < ENLARGED_SPAN || countY < ENLARGED_SPAN) {
            Toast.makeText(launcher, R.string.folder_enlarge_no_space, Toast.LENGTH_SHORT).show()
            return
        }

        val curX = lp.cellX
        val curY = lp.cellY

        // Anchored 2x2 candidates in natural expansion priority order:
        // right-down, left-down, right-up, left-up.
        val candidates = listOf(
            Triple(curX, curY, intArrayOf(1, 1)),
            Triple(curX - 1, curY, intArrayOf(-1, 1)),
            Triple(curX, curY - 1, intArrayOf(1, -1)),
            Triple(curX - 1, curY - 1, intArrayOf(-1, -1)),
        ).filter { (x, y, _) ->
            x in 0..(countX - ENLARGED_SPAN) && y in 0..(countY - ENLARGED_SPAN)
        }

        var targetPos: IntArray? = null

        // Pass 1: Zero-disruption fast path — check if any anchored 2x2 area is already empty.
        cellLayout.markCellsAsUnoccupiedForView(folderIcon)
        for ((tx, ty, _) in candidates) {
            if (cellLayout.isRegionVacant(tx, ty, ENLARGED_SPAN, ENLARGED_SPAN)) {
                targetPos = intArrayOf(tx, ty)
                break
            }
        }
        cellLayout.markCellsAsOccupiedForView(folderIcon)

        // Pass 2: Automatically push/reflow neighboring items aside using CellLayout's solver.
        if (targetPos == null) {
            for ((tx, ty, dir) in candidates) {
                val solved = cellLayout.createAreaForFolderEnlarge(
                    tx,
                    ty,
                    ENLARGED_SPAN,
                    ENLARGED_SPAN,
                    folderIcon,
                    dir,
                )
                if (solved != null) {
                    targetPos = solved
                    break
                }
            }
        }

        // Pass 3: Fallback to any vacant 2x2 region on the same page.
        if (targetPos == null) {
            val vacant = IntArray(2)
            cellLayout.markCellsAsUnoccupiedForView(folderIcon)
            val found = cellLayout.findCellForSpan(vacant, ENLARGED_SPAN, ENLARGED_SPAN)
            cellLayout.markCellsAsOccupiedForView(folderIcon)
            if (found) {
                targetPos = vacant
            }
        }

        if (targetPos == null) {
            Toast.makeText(launcher, R.string.folder_enlarge_no_space, Toast.LENGTH_SHORT).show()
            return
        }

        val finalX = targetPos[0]
        val finalY = targetPos[1]

        cellLayout.markCellsAsUnoccupiedForView(folderIcon)

        info.setEnlargedOrigin(curX, curY)
        info.cellX = finalX
        info.cellY = finalY
        info.spanX = ENLARGED_SPAN
        info.spanY = ENLARGED_SPAN
        info.minSpanX = ENLARGED_SPAN
        info.minSpanY = ENLARGED_SPAN
        info.setEnlarged(true, null)

        lp.cellX = finalX
        lp.cellY = finalY
        lp.tmpCellX = finalX
        lp.tmpCellY = finalY
        lp.cellHSpan = ENLARGED_SPAN
        lp.cellVSpan = ENLARGED_SPAN
        lp.useTmpCoords = false

        cellLayout.markCellsAsOccupiedForView(folderIcon)

        launcher.modelWriter.modifyItemInDatabase(
            info,
            info.container,
            info.screenId,
            finalX,
            finalY,
            ENLARGED_SPAN,
            ENLARGED_SPAN,
        )
        launcher.modelWriter.updateItemInDatabase(info)

        folderIcon.onEnlargedChanged()
        cellLayout.shortcutsAndWidgets.requestLayout()
        cellLayout.requestLayout()
        animateSettle(folderIcon, startScale = 0.92f)
    }

    private fun shrinkFolder(launcher: LawnchairLauncher, folderIcon: FolderIcon) {
        val info = folderIcon.mInfo ?: return
        val cellLayout = findParentCellLayout(folderIcon) ?: return
        val lp = folderIcon.layoutParams as? CellLayoutLayoutParams ?: return

        cellLayout.markCellsAsUnoccupiedForView(folderIcon)

        var targetX = lp.cellX
        var targetY = lp.cellY
        if (info.hasEnlargedOrigin()) {
            val originX = info.enlargedOriginX
            val originY = info.enlargedOriginY
            if (originX in 0 until cellLayout.countX &&
                originY in 0 until cellLayout.countY &&
                cellLayout.isRegionVacant(originX, originY, 1, 1)
            ) {
                targetX = originX
                targetY = originY
            }
        }

        info.clearEnlargedOrigin()
        info.cellX = targetX
        info.cellY = targetY
        info.spanX = 1
        info.spanY = 1
        info.minSpanX = 1
        info.minSpanY = 1
        info.setEnlarged(false, null)

        lp.cellX = targetX
        lp.cellY = targetY
        lp.tmpCellX = targetX
        lp.tmpCellY = targetY
        lp.cellHSpan = 1
        lp.cellVSpan = 1
        lp.useTmpCoords = false

        cellLayout.markCellsAsOccupiedForView(folderIcon)

        launcher.modelWriter.modifyItemInDatabase(
            info,
            info.container,
            info.screenId,
            targetX,
            targetY,
            1,
            1,
        )
        launcher.modelWriter.updateItemInDatabase(info)

        folderIcon.onEnlargedChanged()
        cellLayout.shortcutsAndWidgets.requestLayout()
        cellLayout.requestLayout()
        animateSettle(folderIcon, startScale = 1.06f)
    }

    private fun findParentCellLayout(view: View): CellLayout? {
        var current = view.parent
        while (current != null) {
            if (current is CellLayout) return current
            current = current.parent
        }
        return null
    }

    private fun animateSettle(view: View, startScale: Float) {
        view.animate().cancel()
        view.scaleX = startScale
        view.scaleY = startScale
        view.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(SETTLE_ANIM_DURATION_MS)
            .setInterpolator(OvershootInterpolator(1.2f))
            .start()
    }
}
