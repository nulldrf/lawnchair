package app.lawnchair.allapps.views

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import app.lawnchair.allapps.DrawerWallpaperBlurHelper
import app.lawnchair.font.FontManager
import app.lawnchair.launcher
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.search.adapter.SPACE
import app.lawnchair.search.adapter.SPACE_MINI
import app.lawnchair.search.adapter.SearchTargetCompat
import app.lawnchair.theme.color.tokens.ColorTokens
import com.android.launcher3.R

class SearchResultText(context: Context, attrs: AttributeSet?) :
    LinearLayout(context, attrs),
    SearchResultView {

    private val launcher = context.launcher
    private lateinit var title: TextView

    // LC-Note: System cross-window blur replaced by HokoBlur. The title text color
    // checks both the drawerBlurBackground preference and that a static (non-live)
    // wallpaper is active for HokoBlur.
    private val drawerBlurEnabled = DrawerWallpaperBlurHelper.isDrawerBlurActive(
        launcher,
        PreferenceManager2.getInstance(launcher).drawerBlurBackground.firstCached(),
    )

    override fun onFinishInflate() {
        super.onFinishInflate()
        onFocusChangeListener = launcher.focusHandler
        title = ViewCompat.requireViewById(this, R.id.title)
        if (drawerBlurEnabled) {
            title.setTextColor(ColorTokens.TextColorPrimary.resolveColor(context))
        } else {
            title.setTextColor(ColorTokens.ColorAccent.resolveColor(context))
        }
        FontManager.INSTANCE.get(context).setCustomFont(title, R.id.font_heading)
    }

    override val isQuickLaunch: Boolean get() = false
    override val titleText: CharSequence? get() = title.text
    override fun launch(): Boolean = false

    override fun bind(target: SearchTargetCompat, shortcuts: List<SearchTargetCompat>) {
        title.text = target.searchAction?.title
        val titleText = title.text
        val res = when (titleText) {
            SPACE -> resources.getDimensionPixelSize(R.dimen.space_layout_height)
            SPACE_MINI -> resources.getDimensionPixelSize(R.dimen.space_layout_mini_height)
            else -> resources.getDimensionPixelSize(R.dimen.search_result_text_height)
        }
        val params = this.layoutParams
        params.width = LayoutParams.MATCH_PARENT
        if (titleText == SPACE || titleText == SPACE_MINI) {
            params.height = res
            minimumHeight = 0
        } else {
            params.height = LayoutParams.WRAP_CONTENT
            minimumHeight = res
        }
        this.layoutParams = params
    }
}
