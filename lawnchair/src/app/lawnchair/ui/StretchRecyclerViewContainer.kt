package app.lawnchair.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import android.widget.EdgeEffect
import androidx.recyclerview.widget.RecyclerView
import com.android.launcher3.Utilities
import com.android.launcher3.workprofile.PersonalWorkPagedView

open class StretchRecyclerViewContainer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : StretchRelativeLayout(context, attrs, defStyleAttr) {

    private val childEffect = StretchEdgeEffect(context, { invalidate() }, { postInvalidateOnAnimation() })
    private val childEffectLeft = StretchEdgeEffect(context, { invalidate() }, { postInvalidateOnAnimation() })
    private val childEffectRight = StretchEdgeEffect(context, { invalidate() }, { postInvalidateOnAnimation() })
    private val tmpClipBounds = Rect()

    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
        if (Utilities.ATLEAST_S || (child !is RecyclerView && child !is PersonalWorkPagedView)) {
            return super.drawChild(canvas, child, drawingTime)
        }

        val hasBottom = !childEffect.isFinished
        val hasLeft = !childEffectLeft.isFinished
        val hasRight = !childEffectRight.isFinished
        return if (hasBottom || hasLeft || hasRight) {
            val save = canvas.save()
            clipChild(canvas, child)
            val childW = child.width.coerceAtLeast(1)
            val childH = child.height.coerceAtLeast(1)
            val tx = -child.left
            val ty = -child.top
            if (hasBottom) {
                childEffect.setSize(childW, childH)
                childEffect.applyStretch(canvas, StretchEdgeEffect.POSITION_BOTTOM, tx, ty)
            }
            if (hasLeft) {
                childEffectLeft.setSize(childW, childH)
                childEffectLeft.applyStretch(canvas, StretchEdgeEffect.POSITION_LEFT, tx, ty)
            }
            if (hasRight) {
                childEffectRight.setSize(childW, childH)
                childEffectRight.applyStretch(canvas, StretchEdgeEffect.POSITION_RIGHT, tx, ty)
            }
            val result = super.drawChild(canvas, child, drawingTime)
            canvas.restoreToCount(save)
            result
        } else {
            super.drawChild(canvas, child, drawingTime)
        }
    }

    override fun createEdgeEffectFactory(): RecyclerView.EdgeEffectFactory {
        if (Utilities.ATLEAST_S) return super.createEdgeEffectFactory()
        return object : RecyclerView.EdgeEffectFactory() {
            override fun createEdgeEffect(view: RecyclerView, direction: Int): EdgeEffect {
                return when (direction) {
                    DIRECTION_TOP -> edgeEffectTop
                    DIRECTION_BOTTOM -> childEffect
                    DIRECTION_LEFT -> childEffectLeft
                    DIRECTION_RIGHT -> childEffectRight
                    else -> super.createEdgeEffect(view, direction)
                }
            }
        }
    }

    open fun clipChild(canvas: Canvas, child: View) {
        if (child.getClipBounds(tmpClipBounds)) {
            canvas.clipRect(
                child.left + tmpClipBounds.left,
                child.top + tmpClipBounds.top,
                child.left + tmpClipBounds.right,
                child.top + tmpClipBounds.bottom,
            )
        } else {
            canvas.clipRect(child.left, child.top, child.right, child.bottom)
        }
    }
}
