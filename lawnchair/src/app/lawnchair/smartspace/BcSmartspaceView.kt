package app.lawnchair.smartspace

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.View.MeasureSpec.EXACTLY
import android.view.View.MeasureSpec.makeMeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.viewpager.widget.ViewPager
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.smartspace.model.SmartspaceTarget
import app.lawnchair.smartspace.provider.SmartspaceProvider
import app.lawnchair.theme.color.ColorOption
import app.lawnchair.util.repeatOnAttachedAndStarted
import com.android.launcher3.R
import com.android.launcher3.util.Themes
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

class BcSmartspaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    var previewMode: Boolean = false,
) : FrameLayout(context, attrs) {

    private val provider = SmartspaceProvider.INSTANCE.get(context)
    private val prefs = PreferenceManager2.getInstance(context)

    private lateinit var viewPager: ViewPager
    private lateinit var indicator: PageIndicator
    private val adapter = CardPagerAdapter(context)
    private var scrollState = ViewPager.SCROLL_STATE_IDLE
    private var pendingTargets: List<SmartspaceTarget>? = null
    private var runningAnimation: Animator? = null

    override fun onFinishInflate() {
        super.onFinishInflate()
        viewPager = findViewById<ViewPager>(R.id.smartspace_card_pager)!!
        viewPager.isSaveEnabled = false
        viewPager.adapter = adapter
        indicator = findViewById<PageIndicator>(R.id.smartspace_page_indicator)!!

        viewPager.addOnPageChangeListener(object : ViewPager.OnPageChangeListener {
            override fun onPageScrolled(
                position: Int,
                positionOffset: Float,
                positionOffsetPixels: Int,
            ) {
                indicator.setPageOffset(position, positionOffset)
            }

            override fun onPageSelected(position: Int) {
            }

            override fun onPageScrollStateChanged(state: Int) {
                scrollState = state
                if (state == 0) {
                    pendingTargets?.let { targets ->
                        pendingTargets = null
                        onSmartspaceTargetsUpdate(targets)
                    }
                }
            }
        })

        val targets = if (previewMode) provider.previewTargets else provider.targets
        repeatOnAttachedAndStarted {
            // Follow the user's custom workspace icon text color preference, falling back
            // to the existing theme-derived workspaceTextColor when set to Default.
            // This mirrors the same logic BubbleTextView uses for home screen icon labels,
            // so smartspace text stays consistent with the rest of the workspace.
            prefs.workspaceIconTextColor.get()
                .onEach { colorOption ->
                    // Mirrors LawnchairUtils.resolveColorOrNull(): Default means
                    // "use the existing theme-derived colour"; otherwise resolve
                    // the explicit ARGB int via colorPreferenceEntry.lightColor.
                    val explicitColor = if (colorOption != ColorOption.Default) {
                        colorOption.colorPreferenceEntry.lightColor(context)
                            .takeIf { it != 0 }
                    } else {
                        null
                    }
                    val resolvedColor = explicitColor
                        ?: Themes.getAttrColor(context, R.attr.workspaceTextColor)
                            .takeIf { it != 0 }
                        ?: android.graphics.Color.WHITE
                    adapter.updateTextColor(resolvedColor)
                }
                .launchIn(this)

            targets
                .onEach(::onSmartspaceTargetsUpdate)
                .launchIn(this)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        alpha = 1f
        if (::viewPager.isInitialized) {
            viewPager.translationY = 0f
        }
    }

    override fun onDetachedFromWindow() {
        runningAnimation?.cancel()
        runningAnimation = null
        if (::viewPager.isInitialized) {
            viewPager.translationY = 0f
        }
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val smartspaceHeight =
            context.resources.getDimensionPixelSize(R.dimen.enhanced_smartspace_height)
        val minUnscaledHeight = computeMinUnscaledHeight(smartspaceHeight)

        if (height <= 0 || height >= smartspaceHeight) {
            setViewPagerHeight(smartspaceHeight)
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            scaleX = 1f
            scaleY = 1f
            return
        }

        if (height >= minUnscaledHeight) {
            setViewPagerHeight(height)
            super.onMeasure(widthMeasureSpec, makeMeasureSpec(height, EXACTLY))
            scaleX = 1f
            scaleY = 1f
            return
        }

        val scale = height.toFloat() / minUnscaledHeight.toFloat()
        val width = (MeasureSpec.getSize(widthMeasureSpec).toFloat() / scale).roundToInt()
        setViewPagerHeight(minUnscaledHeight)
        super.onMeasure(
            makeMeasureSpec(width, EXACTLY),
            makeMeasureSpec(minUnscaledHeight, EXACTLY),
        )
        scaleX = scale
        scaleY = scale
        pivotX = if (layoutDirection == LAYOUT_DIRECTION_RTL) width.toFloat() else 0f
        pivotY = minUnscaledHeight.toFloat() / 2f
    }

    private fun setViewPagerHeight(targetHeight: Int) {
        if (!::viewPager.isInitialized) return
        val lp = viewPager.layoutParams
        if (lp.height != targetHeight) {
            lp.height = targetHeight
        }
    }

    private fun computeMinUnscaledHeight(smartspaceHeight: Int): Int {
        val dm = resources.displayMetrics
        // Minimum vertical height required to show EnhancedSmartspaceTextTitle (24sp lineHeight),
        // subtitle margin, EnhancedSmartspaceTextSubtitle (20sp lineHeight / 20dp icon), and
        // bottom clearance for the page indicator dots without clipping or downscaling.
        val titleHeight = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 24f, dm)
        val subtitleHeight = maxOf(
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 20f, dm),
            resources.getDimension(R.dimen.enhanced_smartspace_icon_size),
        )
        val subtitleMargin = resources.getDimension(R.dimen.enhanced_smartspace_subtitle_margin_top)
        val indicatorClearance = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 18f, dm)
        return (titleHeight + subtitleMargin + subtitleHeight + indicatorClearance)
            .roundToInt()
            .coerceAtMost(smartspaceHeight)
    }

    override fun setOnLongClickListener(l: OnLongClickListener?) {
        viewPager.setOnLongClickListener(l)
    }

    private fun onSmartspaceTargetsUpdate(targets: List<SmartspaceTarget>) {
        if (adapter.count > 1 && scrollState != ViewPager.SCROLL_STATE_IDLE) {
            pendingTargets = targets
            return
        }

        val sortedTargets = targets.sortedByDescending { it.score }.toMutableList()
        val isRtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val currentItem = viewPager.currentItem
        val index = if (isRtl) adapter.count - currentItem else currentItem
        if (isRtl) {
            sortedTargets.reverse()
        }

        val oldCard = adapter.getCardAtPosition(currentItem)
        adapter.setTargets(sortedTargets)
        val count = adapter.count
        if (isRtl) {
            viewPager.setCurrentItem((count - index).coerceIn(0 until count), false)
        }
        indicator.setNumPages(targets.size)
        oldCard?.let { animateSmartspaceUpdate(it) }
        adapter.notifyDataSetChanged()
    }

    private fun animateSmartspaceUpdate(oldCard: BcSmartspaceCard) {
        if (runningAnimation != null || oldCard.parent != null) return

        val animParent = viewPager.parent as ViewGroup
        oldCard.measure(makeMeasureSpec(viewPager.width, EXACTLY), makeMeasureSpec(viewPager.height, EXACTLY))
        oldCard.layout(viewPager.left, viewPager.top, viewPager.right, viewPager.bottom)
        val shift = resources.getDimension(R.dimen.enhanced_smartspace_dismiss_margin)
        val animator = AnimatorSet()
        animator.play(
            ObjectAnimator.ofFloat(
                oldCard,
                View.TRANSLATION_Y,
                0f,
                (-height).toFloat() - shift,
            ),
        )
        animator.play(ObjectAnimator.ofFloat(oldCard, View.ALPHA, 1f, 0f))
        animator.play(
            ObjectAnimator.ofFloat(
                viewPager,
                View.TRANSLATION_Y,
                height.toFloat() + shift,
                0f,
            ),
        )
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationStart(animation: Animator) {
                animParent.overlay.add(oldCard)
            }

            override fun onAnimationEnd(animation: Animator) {
                animParent.overlay.remove(oldCard)
                runningAnimation = null
            }
        })
        runningAnimation = animator
        animator.start()
    }
}
