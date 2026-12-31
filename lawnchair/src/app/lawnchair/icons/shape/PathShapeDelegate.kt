package app.lawnchair.icons.shape

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.util.FloatProperty
import android.view.View
import android.view.ViewOutlineProvider
import androidx.dynamicanimation.animation.DynamicAnimation.MIN_VISIBLE_CHANGE_SCALE
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.SvgPathParser
import androidx.graphics.shapes.toPath
import androidx.graphics.shapes.transformed
import com.android.launcher3.Flags
import com.android.launcher3.anim.SpringAnimationBuilder
import com.android.launcher3.graphics.PathWrapper
import com.android.launcher3.graphics.ShapeDelegate
import com.android.launcher3.graphics.ShapeDelegate.Companion.DEFAULT_PATH_SIZE
import com.android.launcher3.graphics.ShapeDelegate.Companion.createRoundedRect
import com.android.launcher3.views.ClipPathView

/**
 * A ShapeDelegate that is initialized with an IconShape object,
 * providing proper animation support through RoundedPolygon morphing
 * when the IconShape provides an SVG path string. The shape is assumed
 * to be defined within a [0, 0, 100, 100] viewport.
 */
data class PathShapeDelegate(val iconShape: IconShape) : ShapeDelegate {

    private val basePath: Path = normalizeToViewport(iconShape.getMaskPath())
    private val tmpPath = Path()
    private val tmpMatrix = Matrix()

    override fun drawShape(
        canvas: Canvas,
        offsetX: Float,
        offsetY: Float,
        radius: Float,
        paint: Paint,
    ) {
        tmpPath.reset()
        addToPath(tmpPath, offsetX, offsetY, radius, tmpMatrix)
        canvas.drawPath(tmpPath, paint)
    }

    override fun addToPath(path: Path, offsetX: Float, offsetY: Float, radius: Float) {
        addToPath(path, offsetX, offsetY, radius, Matrix())
    }

    override fun addToPath(path: PathWrapper, offsetX: Float, offsetY: Float, radius: Float) {
        addToPath(path.path, offsetX, offsetY, radius, Matrix())
        path.setBounds(offsetX, offsetY, offsetX + radius * 2, offsetY + radius * 2)
        path.setCornerRadius(radius)
    }

    private fun addToPath(
        path: Path,
        offsetX: Float,
        offsetY: Float,
        radius: Float,
        matrix: Matrix,
    ) {
        // The base path is 100x100. We need to scale it to fit the desired 2 * radius.
        // The radius in ShapeDelegate is half the size of the icon.
        val scale = radius / 50f
        matrix.setScale(scale, scale)
        matrix.postTranslate(offsetX, offsetY)
        // Apply the transformation to our base path and add it to the destination path.
        if (path.isEmpty) {
            basePath.transform(matrix, path)
        } else {
            val transformed = Path()
            basePath.transform(matrix, transformed)
            path.addPath(transformed)
        }
    }

    /** LC-Note: See [ShapeDelegate.createRevealAnimator] */
    override fun <T> createRevealAnimator(
        target: T,
        startRect: Rect,
        endRect: Rect,
        endRadius: Float,
        isReversed: Boolean,
    ): ValueAnimator where T : View, T : ClipPathView {
        val shape = if (iconShape is IconShape.SystemBased) iconShape.findNearestShape() else iconShape

        val pathProvider: (Float, PathWrapper) -> Unit = when (shape) {
            is IconShape.PathBased ->
                getPathBasedProvider(shape, startRect, endRect, endRadius)

            is IconShape.PolygonBased ->
                getPolygonBasedProvider(shape.roundedPolygon, startRect, endRect, endRadius)

            is IconShape.CornerBased ->
                // Fallback: Use IconShape's addToPath with progress interpolation for corner-based shapes
                getCornerBasedProvider(shape, startRect, endRect, endRadius)

            else -> throw RuntimeException("Could not find proper shape provider for $shape")
        }

        val shouldUseSpringAnimation =
            Flags.enableLauncherIconShapes() && Flags.enableExpressiveFolderExpansion()
        return if (shouldUseSpringAnimation) {
            ClipSpringAnimBuilder(target, pathProvider).toAnim(isReversed)
        } else {
            ClipAnimBuilder(target, pathProvider).toAnim(isReversed)
        }
    }

    private fun getCornerBasedProvider(
        iconShape: IconShape.CornerBased,
        startRect: Rect,
        endRect: Rect,
        endRadius: Float,
    ): (Float, PathWrapper) -> Unit = { progress: Float, path: PathWrapper ->
        // Interpolate the bounds from start to end
        val left = (1 - progress) * startRect.left + progress * endRect.left
        val top = (1 - progress) * startRect.top + progress * endRect.top
        val right = (1 - progress) * startRect.right + progress * endRect.right
        val bottom = (1 - progress) * startRect.bottom + progress * endRect.bottom

        // Calculate the size (half of the average dimension) for the icon shape
        val startSize = (startRect.width() + startRect.height()) / 4f

        // Use IconShape's addToPath with progress for smooth interpolation
        CornerShapeCompat.addToPath(
            shape = iconShape,
            path = path,
            left = left,
            top = top,
            right = right,
            bottom = bottom,
            size = startSize,
            endSize = endRadius,
            progress = progress,
        )
    }

    private fun getPathBasedProvider(
        iconShape: IconShape.PathBased,
        startRect: Rect,
        endRect: Rect,
        endRadius: Float,
    ): (Float, PathWrapper) -> Unit {
        val rawPath = iconShape.getMaskPath()
        val rawBounds = RectF()
        rawPath.computeBounds(rawBounds, true)
        val centerX = if (rawBounds.isEmpty) DEFAULT_PATH_SIZE / 2f else rawBounds.centerX()
        val centerY = if (rawBounds.isEmpty) DEFAULT_PATH_SIZE / 2f else rawBounds.centerY()
        val parsedPolygon = RoundedPolygon(
            features = SvgPathParser.parseFeatures(iconShape.svgPathString),
            centerX = centerX,
            centerY = centerY,
        )
        val normMatrix = computeViewportNormalizationMatrix(rawPath)
        val polygon = if (normMatrix != null) {
            parsedPolygon.transformed(normMatrix)
        } else {
            parsedPolygon
        }
        return getPolygonBasedProvider(polygon, startRect, endRect, endRadius)
    }

    private fun getPolygonBasedProvider(
        polygon: RoundedPolygon,
        startRect: Rect,
        endRect: Rect,
        endRadius: Float,
    ): (Float, PathWrapper) -> Unit {
        // Use proper Morph animation with RoundedPolygon for smooth folder animations
        val morph = Morph(
            start = polygon.transformed(
                Matrix().apply {
                    setRectToRect(
                        RectF(0f, 0f, DEFAULT_PATH_SIZE, DEFAULT_PATH_SIZE),
                        RectF(startRect),
                        Matrix.ScaleToFit.FILL,
                    )
                },
            ),
            end = createRoundedRect(
                left = endRect.left.toFloat(),
                top = endRect.top.toFloat(),
                right = endRect.right.toFloat(),
                bottom = endRect.bottom.toFloat(),
                cornerR = endRadius,
            ),
        )
        return { progress: Float, path: PathWrapper ->
            path.path.set(morph.toPath(progress, path.path))
            path.estimateBoundsFromPath()
        }
    }

    private class ClipAnimBuilder<T>(val target: T, val pathProvider: (Float, PathWrapper) -> Unit) :
        AnimatorListenerAdapter(),
        ValueAnimator.AnimatorUpdateListener where T : View, T : ClipPathView {

        private var oldOutlineProvider: ViewOutlineProvider? = null
        val path = PathWrapper()

        override fun onAnimationStart(animation: Animator) {
            target.apply {
                oldOutlineProvider = outlineProvider
                outlineProvider = null
                translationZ = -target.elevation
            }
        }

        override fun onAnimationEnd(animation: Animator) {
            target.apply {
                translationZ = 0f
                setClipPath(null)
                outlineProvider = oldOutlineProvider
            }
        }

        override fun onAnimationUpdate(anim: ValueAnimator) {
            path.reset()
            pathProvider.invoke(anim.animatedValue as Float, path)
            target.setClipPath(path)
        }

        fun toAnim(isReversed: Boolean) = (if (isReversed) ValueAnimator.ofFloat(1f, 0f) else ValueAnimator.ofFloat(0f, 1f))
            .also {
                it.addListener(this)
                it.addUpdateListener(this)
            }
    }

    private class ClipSpringAnimBuilder<T>(val target: T, val pathProvider: (Float, PathWrapper) -> Unit) : AnimatorListenerAdapter() where T : View, T : ClipPathView {

        private var oldOutlineProvider: ViewOutlineProvider? = null
        val path = PathWrapper()
        private val animatorBuilder = SpringAnimationBuilder(target.context)
        private val progressProperty =
            object : FloatProperty<ClipSpringAnimBuilder<T>>("progress") {
                override fun setValue(obj: ClipSpringAnimBuilder<T>, value: Float) {
                    // Don't want to go below 0 or above 1 for progress.
                    val clampedValue = minOf(maxOf(value, 0f), 1f)
                    path.reset()
                    pathProvider.invoke(clampedValue, path)
                    target.setClipPath(path)
                }

                override fun get(obj: ClipSpringAnimBuilder<T>): Float {
                    return 0f
                }
            }

        override fun onAnimationStart(animation: Animator) {
            target.apply {
                oldOutlineProvider = outlineProvider
                outlineProvider = null
                translationZ = -target.elevation
            }
        }

        override fun onAnimationEnd(animation: Animator) {
            target.apply {
                translationZ = 0f
                outlineProvider = oldOutlineProvider
            }
        }

        fun toAnim(isReversed: Boolean): ValueAnimator {
            val mStartValue = if (isReversed) 1f else 0f
            val mEndValue = if (isReversed) 0f else 1f
            pathProvider.invoke(mStartValue, path)
            target.setClipPath(path)
            val dampingRatio = if (isReversed) {
                SPRING_DAMPING_SHAPE_POSITION_CLOSE
            } else {
                SPRING_DAMPING_SHAPE_POSITION
            }
            val animator =
                animatorBuilder
                    .setStiffness(SPRING_STIFFNESS_SHAPE_POSITION)
                    .setDampingRatio(dampingRatio)
                    .setStartValue(mStartValue)
                    .setEndValue(mEndValue)
                    .setMinimumVisibleChange(MIN_VISIBLE_CHANGE_SCALE)
                    .build(this, progressProperty)
            animator.addListener(this)
            return animator
        }
    }

    companion object {
        private const val SPRING_STIFFNESS_SHAPE_POSITION = 380f
        private const val SPRING_DAMPING_SHAPE_POSITION = 0.8f
        private const val SPRING_DAMPING_SHAPE_POSITION_CLOSE = 0.99f
        private const val VIEWPORT_TOLERANCE = 0.01f

        /**
         * Returns the uniform scale-and-center matrix needed to fit [path] within the
         * [0, 0, DEFAULT_PATH_SIZE, DEFAULT_PATH_SIZE] viewport, or `null` if it already fits.
         */
        private fun computeViewportNormalizationMatrix(path: Path): Matrix? {
            val bounds = RectF()
            path.computeBounds(bounds, true)
            if (bounds.isEmpty) return null

            val isWithinBounds =
                bounds.left >= -VIEWPORT_TOLERANCE &&
                    bounds.top >= -VIEWPORT_TOLERANCE &&
                    bounds.right <= DEFAULT_PATH_SIZE + VIEWPORT_TOLERANCE &&
                    bounds.bottom <= DEFAULT_PATH_SIZE + VIEWPORT_TOLERANCE
            if (isWithinBounds) return null

            val maxDim = maxOf(bounds.width(), bounds.height())
            if (maxDim <= 0f) return null

            val scale = minOf(1f, DEFAULT_PATH_SIZE / maxDim)
            return Matrix().apply {
                postTranslate(-bounds.centerX(), -bounds.centerY())
                postScale(scale, scale)
                postTranslate(DEFAULT_PATH_SIZE / 2f, DEFAULT_PATH_SIZE / 2f)
            }
        }

        /**
         * Ensures [path] stays within the [0, 0, DEFAULT_PATH_SIZE, DEFAULT_PATH_SIZE] viewport
         * assumed by [addToPath] and `BaseIconFactory`'s shader bitmap. Paths already within
         * bounds are returned untouched; out-of-bounds paths (e.g. VerySunny, SevenSidedCookie,
         * or non-standard OEM system masks) are uniformly scaled and centered to fit.
         */
        private fun normalizeToViewport(path: Path): Path {
            val matrix = computeViewportNormalizationMatrix(path) ?: return path
            return Path(path).apply { transform(matrix) }
        }
    }
}
