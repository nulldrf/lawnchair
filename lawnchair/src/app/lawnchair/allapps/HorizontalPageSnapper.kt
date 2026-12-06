package app.lawnchair.allapps

import android.view.ViewConfiguration
import android.view.animation.Interpolator
import androidx.recyclerview.widget.RecyclerView
import com.android.launcher3.anim.SpringAnimationBuilder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Page-snapping controller for an [androidx.recyclerview.widget.RecyclerView] backed by
 * [HorizontalPagedAppsLayoutManager]. Handles both flings and slow drags with Material 3
 * Expressive spring-physics page-by-page snapping.
 */
class HorizontalPageSnapper : RecyclerView.OnFlingListener() {

    private var recyclerView: RecyclerView? = null
    private var dragStartPage: Int = 0
    private var dragging: Boolean = false
    private var minFlingVelocityPx: Int = 0

    private val scrollListener = object : RecyclerView.OnScrollListener() {
        override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
            val lm = rv.layoutManager as? HorizontalPagedAppsLayoutManager ?: return
            when (newState) {
                RecyclerView.SCROLL_STATE_DRAGGING -> {
                    if (!dragging) {
                        dragStartPage = lm.currentPage
                        dragging = true
                    }
                }

                RecyclerView.SCROLL_STATE_IDLE -> {
                    val wasDragging = dragging
                    dragging = false
                    snapToTargetPage(rv, lm, wasDragging)
                }

                RecyclerView.SCROLL_STATE_SETTLING -> Unit
            }
        }
    }

    fun attachToRecyclerView(rv: RecyclerView?) {
        if (recyclerView === rv) return
        detach()
        recyclerView = rv
        if (rv != null) {
            minFlingVelocityPx = ViewConfiguration.get(rv.context).scaledMinimumFlingVelocity * 2
            rv.onFlingListener = this
            rv.addOnScrollListener(scrollListener)
        }
    }

    fun detach() {
        recyclerView?.let { rv ->
            if (rv.onFlingListener === this) {
                rv.onFlingListener = null
            }
            rv.removeOnScrollListener(scrollListener)
        }
        recyclerView = null
        dragging = false
    }

    override fun onFling(velocityX: Int, velocityY: Int): Boolean {
        val rv = recyclerView ?: return false
        val lm = rv.layoutManager as? HorizontalPagedAppsLayoutManager ?: return false
        val stride = lm.pageStride
        val count = lm.pageCount
        if (stride <= 0 || count <= 1) return false

        val logicalVelocity = if (lm.isRtlLayout) -velocityX else velocityX
        val targetPage = if (abs(logicalVelocity) >= minFlingVelocityPx) {
            val deltaPage = if (logicalVelocity > 0) 1 else -1
            val anchor = if (dragging) dragStartPage else lm.currentPage
            (anchor + deltaPage).coerceIn(0, count - 1)
        } else {
            resolveDragReleasePage(lm)
        }
        dragging = false

        val targetOffset = targetPage * stride
        val logicalDelta = targetOffset - lm.scrollOffsetX
        if (logicalDelta != 0) {
            smoothScrollWithExpressiveSpring(rv, lm, logicalDelta, logicalVelocity.toFloat())
        }
        return true
    }

    private fun snapToTargetPage(
        rv: RecyclerView,
        lm: HorizontalPagedAppsLayoutManager,
        wasDragging: Boolean,
    ) {
        val stride = lm.pageStride
        val count = lm.pageCount
        if (stride <= 0 || count <= 1) return

        val remainder = lm.scrollOffsetX % stride
        if (remainder == 0) return

        val targetPage = if (wasDragging) {
            resolveDragReleasePage(lm)
        } else {
            lm.currentPage
        }
        val targetOffset = targetPage * stride
        val logicalDelta = targetOffset - lm.scrollOffsetX
        if (logicalDelta != 0) {
            smoothScrollWithExpressiveSpring(rv, lm, logicalDelta, 0f)
        }
    }

    private fun smoothScrollWithExpressiveSpring(
        rv: RecyclerView,
        lm: HorizontalPagedAppsLayoutManager,
        logicalDelta: Int,
        logicalVelocityPxPerSec: Float,
    ) {
        val normalizedVelocity = (logicalVelocityPxPerSec / logicalDelta.toFloat())
            .coerceIn(-MAX_NORMALIZED_START_VELOCITY, MAX_NORMALIZED_START_VELOCITY)
        val minVisibleChange = 1f / max(1, abs(logicalDelta))
        val spring = SpringAnimationBuilder(rv.context)
            .setStartValue(0f)
            .setEndValue(1f)
            .setStartVelocity(normalizedVelocity)
            .setDampingRatio(M3E_SNAP_DAMPING_RATIO)
            .setStiffness(M3E_SNAP_STIFFNESS)
            .setMinimumVisibleChange(minVisibleChange)
            .computeParams()

        val durationMs = spring.duration.toInt().coerceIn(MIN_SNAP_DURATION_MS, MAX_SNAP_DURATION_MS)
        val springInterpolator = Interpolator { t ->
            if (t >= 1f) 1f else spring.getInterpolatedValue(t)
        }
        rv.smoothScrollBy(
            lm.logicalDeltaToViewDx(logicalDelta),
            0,
            springInterpolator,
            durationMs,
        )
    }

    private fun resolveDragReleasePage(lm: HorizontalPagedAppsLayoutManager): Int {
        val stride = lm.pageStride
        val count = lm.pageCount
        if (stride <= 0 || count <= 1) return 0
        val startOffset = dragStartPage.coerceIn(0, count - 1) * stride
        val movedFraction = (lm.scrollOffsetX - startOffset).toFloat() / stride
        return when {
            movedFraction >= DRAG_ADVANCE_THRESHOLD -> (dragStartPage + 1).coerceIn(0, count - 1)
            movedFraction <= -DRAG_ADVANCE_THRESHOLD -> (dragStartPage - 1).coerceIn(0, count - 1)
            else -> (lm.scrollOffsetX.toFloat() / stride).roundToInt().coerceIn(0, count - 1)
        }
    }

    companion object {
        private const val DRAG_ADVANCE_THRESHOLD = 0.35f
        private const val M3E_SNAP_DAMPING_RATIO = 0.80f
        private const val M3E_SNAP_STIFFNESS = 380f
        private const val MAX_NORMALIZED_START_VELOCITY = 6f
        private const val MIN_SNAP_DURATION_MS = 220
        private const val MAX_SNAP_DURATION_MS = 480
    }
}
