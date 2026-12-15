package app.lawnchair.allapps.views

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.UserHandle
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import app.lawnchair.launcher
import app.lawnchair.qsb.SweepGradientDrawable
import app.lawnchair.search.adapter.SearchTargetCompat
import app.lawnchair.theme.color.tokens.ColorTokens
import app.lawnchair.util.runOnMainThread
import com.android.launcher3.BubbleTextView
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherSettings
import com.android.launcher3.R
import com.android.launcher3.icons.BaseIconFactory
import com.android.launcher3.icons.BitmapInfo
import com.android.launcher3.icons.IconProvider
import com.android.launcher3.icons.LauncherIcons
import com.android.launcher3.icons.cache.CacheLookupFlag.Companion.DEFAULT_LOOKUP_FLAG
import com.android.launcher3.model.data.ItemInfoWithIcon
import com.android.launcher3.model.data.PackageItemInfo
import com.android.launcher3.model.data.SearchActionItemInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.touch.ItemClickHandler
import com.android.launcher3.touch.ItemLongClickListener
import com.android.launcher3.util.ComponentKey
import com.android.launcher3.util.Executors
import com.android.systemui.util.dpToPx

class SearchResultIcon(context: Context, attrs: AttributeSet?) :
    BubbleTextView(context, attrs),
    SearchResultView,
    View.OnClickListener,
    View.OnLongClickListener {

    private val launcher = context.launcher
    private var boundId = ""
    private var flags = 0
    private var allowLongClick = false
    private var callback: ((info: ItemInfoWithIcon) -> Unit)? = null

    private val searchResultMargin = resources.getDimensionPixelSize(R.dimen.search_result_margin)
    private var defaultPaddingLeft = -1
    private var defaultPaddingRight = -1

    /**
     * When true, the icon for this result will be rendered as a circle, bypassing the
     * icon pack shape. This should be set to true for non-app targets such as web
     * suggestions and web search actions before [bind] is called.
     */
    @Volatile
    var forceCircleIcon = false

    /**
     * When true (phone landscape grid search results), renders the icon on the start side with
     * the label beside it and full-cell highlight framing.
     */
    var isHorizontalSearchResult = false
        private set

    fun enableHorizontalSearchResultLayout() {
        isHorizontalSearchResult = true
        val dp = launcher.deviceProfile
        val allAppsProfile = dp.allAppsProfile
        setCenterVertically(false)
        minLines = 1
        setLayoutHorizontal(true)
        if (allAppsProfile.iconTextSizePx <= 0f) {
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
        }
        val minGapPx = 6.dpToPx(resources).toInt()
        compoundDrawablePadding = maxOf(allAppsProfile.iconDrawablePaddingPx, minGapPx)
        val padH = 10.dpToPx(resources).toInt()
        val padV = 6.dpToPx(resources).toInt()
        setPadding(padH, padV, padH, padV)
        defaultPaddingLeft = padH
        defaultPaddingRight = padH
        val targetHeight = maxOf(
            allAppsProfile.cellHeightPx,
            iconSize + 16.dpToPx(resources).toInt(),
        )
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            targetHeight,
        )
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        setLongPressTimeoutFactor(1f)
        onFocusChangeListener = launcher.focusHandler
        setOnClickListener(this)
        setOnLongClickListener(this)
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            launcher.deviceProfile.allAppsProfile.cellHeightPx,
        )
        defaultPaddingLeft = paddingLeft
        defaultPaddingRight = paddingRight
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        if (defaultPaddingLeft == -1) {
            defaultPaddingLeft = paddingLeft
            defaultPaddingRight = paddingRight
        }
        val isLayoutHorizontal = isHorizontalSearchResult ||
            compoundDrawablesRelative[0] != null ||
            compoundDrawablesRelative[2] != null
        if (isLayoutHorizontal) {
            if (paddingLeft != defaultPaddingLeft || paddingRight != defaultPaddingRight) {
                setPadding(defaultPaddingLeft, paddingTop, defaultPaddingRight, paddingBottom)
            }
        } else if (width > 0) {
            val desiredWidth = iconSize + 48.dpToPx(resources)
            if (desiredWidth < width) {
                val inset = ((width - desiredWidth) / 2).toInt()
                if (paddingLeft != inset || paddingRight != inset) {
                    setPadding(inset, paddingTop, inset, paddingBottom)
                }
            } else {
                if (paddingLeft != defaultPaddingLeft || paddingRight != defaultPaddingRight) {
                    setPadding(defaultPaddingLeft, paddingTop, defaultPaddingRight, paddingBottom)
                }
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override val isQuickLaunch get() = hasFlag(flags, SearchResultView.FLAG_QUICK_LAUNCH)
    override val titleText: CharSequence? get() = text

    override fun launch(): Boolean {
        ItemClickHandler.INSTANCE.onClick(this)
        return true
    }

    override fun bind(target: SearchTargetCompat, shortcuts: List<SearchTargetCompat>) {
        boundId = target.id
        flags = getFlags(target.extras)
        reset()
        if (isHorizontalSearchResult) {
            setLayoutHorizontal(true)
            setTextVisibility(true)
        }

        val extras = target.extras
        val iconComponentKey = extras.getString(SearchResultView.EXTRA_ICON_COMPONENT_KEY)
            ?.let { ComponentKey.fromString(it) }
        when {
            target.searchAction != null -> {
                setForceHideDot(true)
                allowLongClick = false
                bindFromAction(target, iconComponentKey == null)
            }

            target.shortcutInfo != null -> {
                setForceHideDot(true)
                allowLongClick = true
                bindFromShortcutInfo(target.id, target.shortcutInfo)
            }

            else -> {
                allowLongClick = true
                val className = extras.getString("class").orEmpty()
                val componentName = ComponentName(target.packageName, className)
                bindFromApp(componentName, target.userHandle)
            }
        }
        if (iconComponentKey != null) {
            bindIconComponentKey(iconComponentKey)
        }
    }

    fun bind(target: SearchTargetCompat, callback: (info: ItemInfoWithIcon) -> Unit) {
        this.callback = callback
        bind(target, emptyList())
        if (!hasFlag(flags, SearchResultView.FLAG_HIDE_ICON)) {
            isVisible = true
            val lp = layoutParams as ViewGroup.MarginLayoutParams
            val size = iconSize + compoundDrawablePadding
            lp.width = size
            lp.height = size
            lp.marginStart = searchResultMargin
        } else {
            isInvisible = true
            val lp = layoutParams as ViewGroup.MarginLayoutParams
            lp.width = 0
            lp.marginStart = 0
        }
    }

    private fun bindFromAction(target: SearchTargetCompat, bindIcon: Boolean) {
        val action = target.searchAction ?: return
        val info = SearchActionItemInfo(
            action.icon,
            target.packageName,
            target.userHandle,
            action.title,
            true,
        )
        if (action.intent != null) {
            info.intent = action.intent
        }
        if (action.pendingIntent != null) {
            info.pendingIntent = action.pendingIntent
        }
        val extras = action.extras
        if (extras != null) {
            if (extras.getBoolean("should_start_for_result") || target.resultType == 16) {
                info.setFlags(SearchActionItemInfo.FLAG_SHOULD_START_FOR_RESULT)
            } else if (extras.getBoolean("should_start")) {
                info.setFlags(SearchActionItemInfo.FLAG_SHOULD_START)
            }
            if (extras.getBoolean("badge_with_package")) {
                info.setFlags(SearchActionItemInfo.FLAG_BADGE_WITH_PACKAGE)
            }
            if (extras.getBoolean("badge_with_component_name")) {
                info.setFlags(SearchActionItemInfo.FLAG_BADGE_WITH_COMPONENT_NAME)
            }
            if (extras.getBoolean("primary_icon_from_title")) {
                info.setFlags(SearchActionItemInfo.FLAG_PRIMARY_ICON_FROM_TITLE)
            }
        }
        notifyApplied(info)
        if (bindIcon) {
            val targetId = boundId
            Executors.MODEL_EXECUTOR.handler.postAtFrontOfQueue {
                populateSearchActionItemInfo(target, info)
                runOnMainThread {
                    if (boundId == targetId) {
                        applyFromItemInfoWithIcon(info)
                    }
                }
            }
        }
    }

    private fun bindIconComponentKey(iconComponentKey: ComponentKey) {
        val appInfo = launcher.appsView.appsStore.getApp(iconComponentKey)
        if (appInfo == null) {
            isVisible = false
            return
        }
        icon = appInfo.newIcon(context, 0)
    }

    private fun bindFromApp(componentName: ComponentName, user: UserHandle) {
        val appInfo = launcher.appsView.appsStore.getApp(ComponentKey(componentName, user))
        if (appInfo == null) {
            isVisible = false
            return
        }
        applyFromApplicationInfo(appInfo)
        notifyApplied(appInfo)
    }

    private fun bindFromShortcutInfo(targetId: String, shortcutInfo: ShortcutInfo) {
        val si = WorkspaceItemInfo(shortcutInfo, launcher)
        si.container = LauncherSettings.Favorites.CONTAINER_ALL_APPS
        applyFromWorkspaceItem(si)
        notifyApplied(si)
        val cache = LauncherAppState.getInstance(launcher).iconCache
        Executors.MODEL_EXECUTOR.handler.postAtFrontOfQueue {
            cache.getShortcutIcon(si, shortcutInfo)
            runOnMainThread {
                if (boundId == targetId) {
                    applyFromWorkspaceItem(si)
                }
            }
        }
    }

    private fun notifyApplied(info: ItemInfoWithIcon) {
        callback?.invoke(info)
        callback = null
    }

    override fun onClick(v: View) {
        ItemClickHandler.INSTANCE.onClick(v)
    }

    private fun populateSearchActionItemInfo(
        target: SearchTargetCompat,
        info: SearchActionItemInfo,
    ) {
        val action = target.searchAction!!
        LauncherIcons.obtain(context).use { li ->
            val icon = action.icon

            val packageIcon = getPackageIcon(target.packageName, target.userHandle)

            info.bitmap = when {
                info.hasFlags(SearchActionItemInfo.FLAG_PRIMARY_ICON_FROM_TITLE) ->
                    li.createIconBitmap("${info.title}", packageIcon.color)

                icon == null -> packageIcon

                else -> icon.loadDrawable(context)?.let { drawable ->
                    if (forceCircleIcon) {
                        // Render the icon as a circle, independent of the icon pack shape.
                        // iconSize is a BubbleTextView property and is safe to read here.
                        val size = iconSize
                        BitmapInfo.of(createCircleBitmap(drawable, size), 0)
                    } else {
                        li.createBadgedIconBitmap(
                            drawable,
                            BaseIconFactory.IconOptions().setUser(info.user),
                        )
                    }
                } ?: packageIcon
            }
            if (info.hasFlags(SearchActionItemInfo.FLAG_BADGE_WITH_COMPONENT_NAME) && target.extras.containsKey("class")) {
                try {
                    val iconProvider = IconProvider(context)
                    val componentName =
                        ComponentName(target.packageName, target.extras.getString("class")!!)
                    val activityInfo = context.packageManager.getActivityInfo(componentName, 0)
                    val activityIcon = iconProvider.getIcon(activityInfo)
                    val bitmap = li.createIconBitmap(activityIcon, 1f)
                    val bitmapInfo = BitmapInfo.of(bitmap, packageIcon.color)
                    // Lawnchair-TODO-Postmerge: AOSP removed it -- 393bc59246f0f88f62b9879000d57fde36cdb214
//                    info.bitmap = li.badgeBitmap(info.bitmap.icon, bitmapInfo)
                } catch (_: PackageManager.NameNotFoundException) {
                }
            } else if (info.hasFlags(SearchActionItemInfo.FLAG_BADGE_WITH_PACKAGE) && info.bitmap != packageIcon) {
//                info.bitmap = li.badgeBitmap(info.bitmap.icon, packageIcon)
            }
        }
    }

    /**
     * Creates a circle-shaped [Bitmap] by drawing [drawable] centered inside a circle.
     *
     * If [drawable] is a [LayerDrawable] (i.e. a multi-color provider icon such as the
     * Google G), it is wrapped in a [SweepGradientDrawable] using Google's brand colors
     * before being drawn — matching the exact same treatment applied to the QSB icon in
     * [app.lawnchair.qsb.setThemedIconResource]. The [SweepGradientDrawable] uses
     * [android.graphics.PorterDuff.Mode.SRC_IN] inside its own [android.graphics.Canvas.saveLayer],
     * so it composites cleanly on top of the circle without leaking into the background.
     *
     * Simple vector icons (search glass, history, settings, calculator) are drawn as-is.
     *
     * This is called on a background thread, so it must not access the view hierarchy.
     */
    private fun createCircleBitmap(drawable: Drawable, size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Use ColorPrimary so the circle is Neutral1_50 in light theme and Neutral1_900
        // in dark theme, giving a strong but theme-appropriate background for the icon.
        paint.color = ColorTokens.ColorPrimary.resolveColor(context)
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)

        // For multi-layer provider icons (e.g. Google G), apply the same sweep gradient
        // used in the QSB so the icon looks identical in both surfaces.
        // For simple vector icons (file, APK, document…), apply TextColorSecondary tint
        // so they adapt to light/dark theme instead of staying baked-in gray.
        val finalDrawable: Drawable = if (drawable is LayerDrawable) {
            buildGoogleSweepDrawable(drawable)
        } else {
            drawable.mutate().also {
                it.setTint(ColorTokens.TextColorSecondary.resolveColor(context))
            }
        }

        // Draw the icon centered with 20% padding on each side.
        val padding = (size * 0.20f).toInt()
        finalDrawable.setBounds(padding, padding, size - padding, size - padding)
        finalDrawable.draw(canvas)

        return bitmap
    }

    /**
     * Wraps [layerDrawable] in a [SweepGradientDrawable] using Google's original brand
     * colors and the same junction angles and bar-exclusion rectangle defined in
     * [app.lawnchair.qsb.setThemedIconResource] (unthemed path).
     */
    private fun buildGoogleSweepDrawable(layerDrawable: LayerDrawable): SweepGradientDrawable {
        val blue = 0xFF4285F4.toInt()
        val green = 0xFF34A853.toInt()
        val yellow = 0xFFFBBC05.toInt()
        val red = 0xFFEA4335.toInt()
        val d = 0.05f
        return SweepGradientDrawable(
            layerDrawable,
            intArrayOf(blue, blue, green, green, yellow, yellow, red, red, blue, blue),
            floatArrayOf(
                0.000f,
                0.1358f - d, 0.1358f + d,
                0.4259f - d, 0.4259f + d,
                0.5741f - d, 0.5741f + d,
                0.9000f - d, 0.9000f + d,
                1.000f,
            ),
            barExcludeLeft = 0.500f,
            barExcludeTop = 0.417f,
            barExcludeRight = 1.000f,
            barExcludeBottom = 0.605f,
        )
    }

    private fun getPackageIcon(packageName: String, user: UserHandle): BitmapInfo {
        val las = LauncherAppState.getInstance(context)
        val info = PackageItemInfo(packageName, user)
        info.user = user
        las.iconCache.getTitleAndIcon(info, DEFAULT_LOOKUP_FLAG)
        return info.bitmap
    }

    override fun onLongClick(v: View): Boolean {
        if (!allowLongClick) {
            return false
        }
        return ItemLongClickListener.INSTANCE_ALL_APPS.onLongClick(v)
    }

    fun hasFlag(flag: Int) = hasFlag(flags, flag)
}
