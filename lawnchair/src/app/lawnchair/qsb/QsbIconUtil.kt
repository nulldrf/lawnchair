package app.lawnchair.qsb

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.LayerDrawable
import androidx.annotation.DrawableRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import app.lawnchair.theme.color.tokens.ColorTokens
import com.android.launcher3.R
import com.google.accompanist.drawablepainter.rememberDrawablePainter

/**
 * Loads a drawable resource and applies theming based on the specified [ThemingMethod].
 *
 * If [themed] is true, the function will apply colors based on the chosen method:
 * - [ThemingMethod.THEME_BY_LAYER_ID]: If the drawable is a [LayerDrawable], it searches for specific
 *   layer IDs (e.g., `R.id.qsbIconTintPrimary`) and applies corresponding QSB color tokens.
 * - [ThemingMethod.TINT]: Applies accent color tinting to the entire drawable.
 */
fun setThemedIconResource(
    context: Context,
    @DrawableRes resId: Int,
    themed: Boolean,
    method: ThemingMethod = ThemingMethod.THEME_BY_LAYER_ID,
): Drawable {
    val drawable = requireNotNull(ResourcesCompat.getDrawable(context.resources, resId, context.theme)) {
        "Unable to resolve icon drawable for resId=$resId"
    }.mutate()

    if (!themed) {
        // LC-Note: unthemed G icon uses Google's 2025 gradient G palette and sweep stops.
        if (resId == R.drawable.ic_super_g_color && drawable is LayerDrawable) {
            return createSuperGBrandSweepDrawable(drawable)
        }
        return drawable
    }

    if (method == ThemingMethod.THEME_BY_LAYER_ID) {
        if (drawable is LayerDrawable) {
            val primary = ColorTokens.QsbIconTintPrimary.resolveColor(context)
            val secondary = ColorTokens.QsbIconTintSecondary.resolveColor(context)
            val tertiary = ColorTokens.QsbIconTintTertiary.resolveColor(context)
            val quaternary = ColorTokens.QsbIconTintQuaternary.resolveColor(context)

            if (resId == R.drawable.ic_mic_color || resId == R.drawable.ic_lens_color) {
                // Mic and lens always use a single uniform color across all layers,
                // matching Google's latest update where these icons are monochrome.
                val accent = ColorTokens.QsbIconTintMonochrome.resolveColor(context)
                for (i in 0 until drawable.numberOfLayers) {
                    drawable.getDrawable(i).setTint(accent)
                }
                return drawable
            } else if (resId == R.drawable.ic_super_g_color) {
                for (i in 0 until drawable.numberOfLayers) {
                    val layerId = drawable.getId(i)
                    val color = when (layerId) {
                        R.id.qsbIconTintPrimary -> primary
                        R.id.qsbIconTintSecondary -> secondary
                        R.id.qsbIconTintTertiary -> tertiary
                        R.id.qsbIconTintQuaternary -> quaternary
                        else -> continue
                    }
                    drawable.getDrawable(i).setTint(color)
                }

                return createSuperGThemedSweepDrawable(
                    drawable = drawable,
                    primary = primary,
                    secondary = secondary,
                    tertiary = tertiary,
                    quaternary = quaternary,
                )
            } else {
                for (i in (0 until drawable.numberOfLayers)) {
                    val color = when (drawable.getId(i)) {
                        R.id.qsbIconTintPrimary -> primary
                        R.id.qsbIconTintSecondary -> secondary
                        R.id.qsbIconTintTertiary -> tertiary
                        R.id.qsbIconTintQuaternary -> quaternary
                        else -> 0
                    }
                    if (color == 0) continue
                    drawable.getDrawable(i).setTint(color)
                }
            }
        }
    } else {
        drawable.setTint(ColorTokens.ColorAccent.resolveColor(context))
    }

    return drawable
}

// 2025 Google gradient G angular stops (SweepGradient: 0.0 = 3 o'clock, CW, center=12,12 in 24x24):
//   - Yellow extends into the upper-left red arc (blending across ~196°..247°, i.e. 0.545..0.685)
//     rather than ending at the old 2015 hard seam (~203°).
//   - Each transition is sampled with cubic smoothstep easing (3u² - 2u³) so colors ease in and
//     out smoothly without Mach-band kinks at transition boundaries.
//   - Unthemed brand colors (#3086FF, #0CBA65, #FFCD0A, #FF4541) include vivid chartreuse
//     intermediates (#28BF3C, #8EC603) across green→yellow so the blend stays vibrant.
//   - The red→blue wrap is placed strictly inside the open gap (0.900..0.945) so blue never leaks
//     into the red tip. The horizontal bar (x=12..23.3, y=10..14.51) is excluded with anti-aliasing
//     padding (left=0.44, top=0.35, right=1.0, bottom=0.64) so adjacent colors cannot bleed onto it.
private const val SMOOTH_TRANSITION_STEPS = 6

private fun buildSmoothSweep(
    segments: List<Pair<Float, Int>>,
): Pair<IntArray, FloatArray> {
    val colors = ArrayList<Int>()
    val positions = ArrayList<Float>()
    for (i in 0 until segments.lastIndex) {
        val (p0, c0) = segments[i]
        val (p1, c1) = segments[i + 1]
        if (i == 0) {
            positions.add(p0)
            colors.add(c0)
        }
        if (c0 == c1 || p1 <= p0) {
            positions.add(p1)
            colors.add(c1)
        } else {
            for (step in 1..SMOOTH_TRANSITION_STEPS) {
                val u = step.toFloat() / SMOOTH_TRANSITION_STEPS
                val eased = u * u * (3f - 2f * u)
                positions.add(p0 + (p1 - p0) * u)
                colors.add(ColorUtils.blendARGB(c0, c1, eased))
            }
        }
    }
    return colors.toIntArray() to positions.toFloatArray()
}

private fun createSuperGBrandSweepDrawable(drawable: Drawable): SweepGradientDrawable {
    val blue = 0xFF3086FF.toInt()
    val green = 0xFF0CBA65.toInt()
    val greenLime = 0xFF28BF3C.toInt()
    val limeYellow = 0xFF8EC603.toInt()
    val yellow = 0xFFFFCD0A.toInt()
    val red = 0xFFFF4541.toInt()

    val (sweepColors, sweepPositions) = buildSmoothSweep(
        listOf(
            0.000f to blue,
            0.055f to blue,
            0.245f to green,
            0.285f to green,
            0.335f to greenLime,
            0.388f to limeYellow,
            0.475f to yellow,
            0.545f to yellow,
            0.685f to red,
            0.900f to red,
            0.945f to blue,
            1.000f to blue,
        ),
    )
    return SweepGradientDrawable(
        inner = drawable,
        colors = sweepColors,
        positions = sweepPositions,
        barExcludeLeft = 0.440f,
        barExcludeTop = 0.350f,
        barExcludeRight = 1.000f,
        barExcludeBottom = 0.640f,
    )
}

private fun createSuperGThemedSweepDrawable(
    drawable: Drawable,
    primary: Int,
    secondary: Int,
    tertiary: Int,
    quaternary: Int,
): SweepGradientDrawable {
    val (sweepColors, sweepPositions) = buildSmoothSweep(
        listOf(
            0.000f to primary,
            0.135f to primary,
            0.250f to secondary,
            0.348f to secondary,
            0.468f to tertiary,
            0.560f to tertiary,
            0.675f to quaternary,
            0.900f to quaternary,
            0.945f to primary,
            1.000f to primary,
        ),
    )
    return SweepGradientDrawable(
        inner = drawable,
        colors = sweepColors,
        positions = sweepPositions,
        barExcludeLeft = 0.440f,
        barExcludeTop = 0.350f,
        barExcludeRight = 1.000f,
        barExcludeBottom = 0.640f,
    )
}

/**
 * Remembers a [Painter] for a themed icon resource.
 *
 * @param resId The drawable resource ID to load.
 * @param themed Whether the icon should have theming applied.
 * @param method The strategy to use for applying theme colors.
 * @return A [Painter] that draws the (potentially themed) drawable resource.
 */
@Composable
fun rememberThemedIconPainter(
    @DrawableRes resId: Int,
    themed: Boolean,
    method: ThemingMethod = ThemingMethod.THEME_BY_LAYER_ID,
): Painter {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val drawable = remember(context, resId, themed, method, colorScheme) {
        setThemedIconResource(context, resId, themed, method)
    }
    return rememberDrawablePainter(drawable)
}

class SweepGradientDrawable(
    private val inner: android.graphics.drawable.Drawable,
    private val colors: IntArray,
    private val positions: FloatArray,
    // Fraction (0..1) of drawable bounds to exclude from gradient (the horizontal bar)
    private val barExcludeLeft: Float = -1f,
    private val barExcludeTop: Float = -1f,
    private val barExcludeRight: Float = -1f,
    private val barExcludeBottom: Float = -1f,
) : DrawableWrapper(inner) {

    private val gradientPaint = Paint().apply {
        isAntiAlias = true
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
    }

    // Clip path that covers everything EXCEPT the bar rectangle
    private val clipPath = Path()

    private fun buildShader(b: Rect) {
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        gradientPaint.shader = SweepGradient(cx, cy, colors, positions)

        // Build clip path: full bounds minus the bar rectangle
        clipPath.reset()
        clipPath.addRect(
            b.left.toFloat(),
            b.top.toFloat(),
            b.right.toFloat(),
            b.bottom.toFloat(),
            Path.Direction.CW,
        )
        if (barExcludeLeft >= 0f) {
            val w = b.width().toFloat()
            val h = b.height().toFloat()
            val barRect = RectF(
                b.left + barExcludeLeft * w,
                b.top + barExcludeTop * h,
                b.left + barExcludeRight * w,
                b.top + barExcludeBottom * h,
            )
            // Cut out the bar by adding it with opposite winding (even-odd fill)
            clipPath.addRect(barRect, Path.Direction.CCW)
        }
        clipPath.fillType = Path.FillType.EVEN_ODD
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        buildShader(bounds)
    }

    override fun draw(canvas: Canvas) {
        if (gradientPaint.shader == null) buildShader(bounds)

        val count = canvas.saveLayer(
            bounds.left.toFloat(),
            bounds.top.toFloat(),
            bounds.right.toFloat(),
            bounds.bottom.toFloat(),
            null,
        )

        // Draw all layers with their solid tints (bar stays solid blue here)
        inner.draw(canvas)

        // Apply sweep gradient only to the arc region (bar is clipped out)
        canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawRect(
            bounds.left.toFloat(),
            bounds.top.toFloat(),
            bounds.right.toFloat(),
            bounds.bottom.toFloat(),
            gradientPaint,
        )
        canvas.restore()

        canvas.restoreToCount(count)
    }
}

enum class ThemingMethod {
    TINT,
    THEME_BY_LAYER_ID,
}
