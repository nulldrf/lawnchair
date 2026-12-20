package app.lawnchair.icons

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.Intent.ACTION_DATE_CHANGED
import android.content.Intent.ACTION_PACKAGE_ADDED
import android.content.Intent.ACTION_PACKAGE_CHANGED
import android.content.Intent.ACTION_PACKAGE_REMOVED
import android.content.Intent.ACTION_TIMEZONE_CHANGED
import android.content.Intent.ACTION_TIME_CHANGED
import android.content.Intent.ACTION_TIME_TICK
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.ComponentInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageItemInfo
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.os.Handler
import android.os.PowerManager
import android.os.UserHandle
import android.os.UserManager
import android.util.ArrayMap
import android.util.Log
import androidx.core.content.getSystemService
import app.lawnchair.LawnchairLauncher
import app.lawnchair.data.iconoverride.IconOverrideRepository
import app.lawnchair.icons.iconpack.IconPack
import app.lawnchair.icons.iconpack.IconPackProvider
import app.lawnchair.icons.iconpack.parseIconPackPackages
import app.lawnchair.icons.picker.IconEntry
import app.lawnchair.icons.picker.IconType
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.util.MultiSafeCloseable
import app.lawnchair.util.isPackageInstalled
import app.lawnchair.util.requireSystemService
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.LauncherAppState
import com.android.launcher3.R
import com.android.launcher3.Utilities
import com.android.launcher3.dagger.ApplicationContext
import com.android.launcher3.dagger.LauncherAppSingleton
import com.android.launcher3.graphics.ThemeManager
import com.android.launcher3.icons.ClockDrawableWrapper
import com.android.launcher3.icons.LauncherIconProvider
import com.android.launcher3.icons.LauncherIcons
import com.android.launcher3.util.ComponentKey
import com.android.launcher3.util.Executors
import com.android.launcher3.util.SafeCloseable
import com.android.quickstep.RecentsModel
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import org.xmlpull.v1.XmlPullParser

@LauncherAppSingleton
class LawnchairIconProvider @Inject constructor(
    @ApplicationContext private val context: Context,
    val themeManager: ThemeManager,
) : LauncherIconProvider(
    context,
    themeManager,
) {
    private val prefs = PreferenceManager2.getInstance(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val themedIconsEnabled get() = prefs.themedIcons.firstCached()

    private val iconPackPref = prefs.iconPackPackage
    private val themedIconSourcePref = prefs.themedIconPackPackage

    private val prioritizeThemedIconSource get() = prefs.prioritizeThemedIconSource.firstCached()

    private val iconPackProvider = IconPackProvider.INSTANCE.get(context)
    private val overrideRepo = IconOverrideRepository.INSTANCE.get(context)

    private val activeIconPacks: List<IconPack>
        get() = parseIconPackPackages(iconPackPref.firstCached())
            .mapNotNull { pkg -> iconPackProvider.getIconPack(pkg)?.apply { loadBlocking() } }
    private val themedIconSource
        get() = iconPackProvider.getIconPack(themedIconSourcePref.firstCached())?.apply { loadBlocking() }

    private val themeMapLock = Any()
    private var themeMapName: String = ""
    private var themeMapEnabled: Boolean? = null
    private var _themeMap: Map<String, ThemeData>? = null

    val themeMap: Map<String, ThemeData>
        get() = synchronized(themeMapLock) {
            val sourceName = themedIconSource?.packPackageName.orEmpty()
            val enabled = themedIconsEnabled
            if (
                _themeMap == null ||
                themeMapName != sourceName ||
                themeMapEnabled != enabled
            ) {
                themeMapName = sourceName
                themeMapEnabled = enabled
                _themeMap = if (enabled) getThemedIconMap() else DISABLED_MAP
            }
            _themeMap!!
        }

    val systemIconState = themeManager.iconState

    /**
     * Overrides mSystemState to include the current icon pack package name.
     *
     * The disk cache key per app is: mSystemState + sourceDir (app APK path).
     * Upstream updateSystemState() builds mSystemState from locale + SDK + theme state.
     * None of those change when the user switches icon packs, so the disk cache key is
     * identical before and after the switch — cached bitmaps are served unchanged.
     *
     * By appending the icon pack package name, the disk cache key changes whenever the
     * icon pack changes, making all existing entries stale and forcing regeneration.
     * This is the same approach used for colorize prefs (via LawnchairThemeManager's
     * colorizeSuffix in toUniqueId()) but applied specifically to icon pack changes.
     */
    override fun updateSystemState() {
        super.updateSystemState()
        val iconPack = iconPackPref.firstCached()
        if (iconPack.isNotEmpty()) {
            mSystemState += ",pack=$iconPack"
        }
        val themedPack = themedIconSourcePref.firstCached()
        if (themedPack.isNotEmpty()) {
            mSystemState += ",themedPack=$themedPack"
        }
        if (themedIconsEnabled) {
            mSystemState += ",themed=1"
        }
    }

    // -----------------------------------------------------------------------
    // Icon cache flush on adaptive icon pref changes.
    //
    // When "Smart icon backgrounds" or "Recolor white adaptive backgrounds"
    // change, LawnchairThemeManager.verifyIconState() detects the state change
    // (because the colorize suffix is baked into the iconMask key) and fires
    // onThemeChanged(). We hook into that event here to:
    //   1. Call updateSystemState() so mSystemState changes → disk cache stale.
    //   2. Clear the memory bitmap cache.
    //   3. Clear the LauncherIcons factory pool so the next factory obtained
    //      reads the new pref values instead of using cached factory state.
    //
    // The launcher's own onThemeChanged() downstream handler then refreshes all
    // visible icon views, which re-load from memory cache (now empty), fall
    // through to disk cache (now stale), and regenerate bitmaps with the new
    // background logic. This is the same fast path used by shape changes.
    //
    // We use model.reloadIfActive() for icon pack changes (see IconPackChangeReceiver)
    // because it refreshes all surfaces including the app drawer and icon pack picker,
    // even when the launcher activity is in the background. This works correctly now
    // because updateSystemState() includes the icon pack name, making the disk cache
    // stale so reloadIfActive() regenerates icons rather than serving old cached bitmaps.
    // -----------------------------------------------------------------------

    init {
        // Clear caches on any theme change (shape, themed icons, colorize prefs).
        // updateSystemState() makes disk cache stale; clearMemoryCache() + clearPool()
        // force new bitmaps to be generated with current settings.
        // Recreate is NOT triggered here — shape changes handle their own recreate via
        // LawnchairThemeManager, and colorize changes trigger recreate directly from
        // LawnchairThemeManager.colorizePrefsListener to avoid double-recreates.
        themeManager.addChangeListener {
            Executors.MODEL_EXECUTOR.execute {
                updateSystemState()
                FolderCustomIconHelper.invalidateCache()
                val appState = LauncherAppState.getInstance(context)
                appState.iconCache.clearMemoryCache()
                LauncherIcons.clearPool(context)
            }
        }

        // Flush caches when "Apply smart backgrounds to icon pack" changes.
        // Not routed through ThemeManager since it doesn't affect shape/theme state.
        prefs.colorizeIconPackBackground.get()
            .distinctUntilChanged()
            .drop(1)
            .onEach {
                Executors.MODEL_EXECUTOR.execute {
                    updateSystemState()
                    FolderCustomIconHelper.invalidateCache()
                    val appState = LauncherAppState.getInstance(context)
                    appState.iconCache.clearMemoryCache()
                    LauncherIcons.clearPool(context)
                    appState.model.reloadIfActive()
                }
            }
            .launchIn(scope)
    }

    private fun resolveIconPackDrawable(
        componentName: ComponentName,
        iconDpi: Int,
        user: UserHandle,
    ): Pair<IconEntry, Drawable>? {
        for (pack in activeIconPacks) {
            // Look for dynamic calendar first, then regular icon in priority order.
            val rawEntry = pack.getCalendar(componentName) ?: pack.getIcon(componentName) ?: continue
            val resolvedEntry = if (rawEntry.type == IconType.Calendar) {
                rawEntry.resolveDynamicCalendar(getDay())
            } else {
                rawEntry
            }
            val drawable = iconPackProvider.getDrawable(resolvedEntry, iconDpi, user)
            if (drawable != null) {
                return resolvedEntry to drawable
            }
        }
        return null
    }

    /**
     * Resolves launch component and icon entry.
     * This function tries to resolve the real component so that it works for non-default
     * users (like work / private profiles)
     */
    private fun resolveComponentName(
        info: PackageItemInfo,
        appInfo: ApplicationInfo,
        user: UserHandle,
    ): ComponentName? {
        if (info is ComponentInfo && !info.name.isNullOrEmpty()) {
            return ComponentName(info.packageName ?: appInfo.packageName, info.name)
        }
        return resolveLaunchComponent(appInfo.packageName, user)
    }

    private fun resolveLaunchComponent(packageName: String, user: UserHandle): ComponentName? {
        return try {
            val launcherApps: LauncherApps = context.requireSystemService()
            launcherApps.getActivityList(packageName, user).firstOrNull()?.componentName
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to resolve launch component for $packageName user=$user", t)
            null
        }
    }

    fun resolveOverrideDrawable(
        key: ComponentKey,
        iconDpi: Int,
    ): Drawable? {
        val overrideItem = overrideRepo.overridesMap[key] ?: return null
        var overrideEntry = overrideItem.toIconEntry()
        if (overrideEntry.type == IconType.Calendar) {
            overrideEntry = overrideEntry.resolveDynamicCalendar(getDay())
        }
        val overrideDrawable = iconPackProvider.getDrawable(overrideEntry, iconDpi, key.user)
            ?: return null
        val forceMono = themedIconsEnabled && prefs.forceIconMonochrome.firstCached()
        val isCustomImage = app.lawnchair.icons.iconpack.CustomImageIconHelper
            .isCustomImagePack(overrideEntry.packPackageName)
        return if (forceMono && !isCustomImage) {
            applyForcedMonochromeIfNeeded(
                drawable = overrideDrawable,
                isFromIconPack = overrideEntry.packPackageName.isNotEmpty(),
            )
        } else {
            overrideDrawable
        }
    }

    fun applyThemedOverlayToDrawable(
        drawable: Drawable,
        isCustomImage: Boolean = false,
    ): Drawable {
        if (!themedIconsEnabled || isCustomImage) return drawable
        return if (prefs.forceIconMonochrome.firstCached()) {
            applyForcedMonochromeIfNeeded(
                drawable = drawable,
                isFromIconPack = false,
            )
        } else {
            drawable
        }
    }

    override fun getIcon(
        info: PackageItemInfo,
        appInfo: ApplicationInfo,
        iconDpi: Int,
    ): Drawable {
        val packageName = appInfo.packageName
        val user = UserHandle.getUserHandleForUid(appInfo.uid)
        val componentName = resolveComponentName(info, appInfo, user)
        val forceMono = themedIconsEnabled && prefs.forceIconMonochrome.firstCached()

        // 1. Per-app manual icon overrides always win (never replaced by system/Lawnicons monochrome).
        if (componentName != null) {
            resolveOverrideDrawable(ComponentKey(componentName, user), iconDpi)?.let {
                return it
            }
        }

        // 2. Colored base icon: walk active custom icon packs in priority order, then system icon.
        //    This always stays intact for unthemed surfaces (e.g. App Drawer when Home-only)
        //    and serves as the fallback on themed surfaces when no monochrome icon exists.
        val resolvedPackResult = componentName?.let { resolveIconPackDrawable(it, iconDpi, user) }
        val resolvedPackEntry = resolvedPackResult?.first
        val iconPackIcon = resolvedPackResult?.second
        val baseIcon = iconPackIcon ?: super.getIcon(info, appInfo, iconDpi)

        if (!themedIconsEnabled) {
            return baseIcon
        }

        // 3. Themed layer (kept separate from the colored base icon so Home-only and Home+Drawer
        //    both work cleanly and predictably):
        //    - If baseIcon already has a monochrome layer, keep it.
        //    - If forceIconMonochrome is ON, handle transparent/single-color glyph packs via direct
        //      alpha masking and wrap standard AdaptiveIconDrawables for API 31–32 compatibility so
        //      BaseIconFactory + FORCED_MONO_THEME_CONTROLLER tint every icon pack cleanly.
        //    - Otherwise attach resolved monochrome (native <monochrome> or user-selected fallback
        //      themed icon pack such as Lawnicons) to the monochrome layer only.
        if (forceMono) {
            return applyForcedMonochromeIfNeeded(
                drawable = baseIcon,
                isFromIconPack = iconPackIcon != null,
            )
        }

        // Keep a monochrome layer the icon already ships with (incl. animated clock hands),
        // unless the user prioritized the themed icon pack over supported apps.
        val existingMono = (baseIcon as? AdaptiveIconDrawable)?.monochromeCompat
        if (existingMono != null && (baseIcon is ClockDrawableWrapper || !prioritizeThemedIconSource)) {
            return baseIcon
        }

        val mono = resolveMonochromeDrawable(packageName, componentName, resolvedPackEntry, iconDpi)
            ?: return baseIcon
        return attachMonochromeLayer(baseIcon, mono, isFromIconPack = iconPackIcon != null)
    }

    /**
     * LC-Note: Delegates to upstream's [ExtendedBitmapDrawable.withMonochrome] so clock icons keep
     * their animated hand layers and icon-pack adaptive icons stay tagged as icon-pack drawables.
     */
    private fun attachMonochromeLayer(
        baseIcon: Drawable,
        mono: Drawable,
        isFromIconPack: Boolean,
    ): Drawable = ExtendedBitmapDrawable.withMonochrome(baseIcon, mono, isFromIconPack)

    /**
     * Ensures [drawable] tints cleanly when forced themed icons (`forceIconMonochrome`) are ON:
     * - Preserves any native `<monochrome>` layer already on the icon.
     * - For transparent single-color / monochrome glyph icon packs (e.g. Whicons, Arcticons,
     *   LineX White), uses the glyph's alpha silhouette directly as the monochrome layer so
     *   white/light glyphs do not wash out against a white adaptive wrapper background.
     * - For standard [AdaptiveIconDrawable]s on Android 12 (API 31–32), wraps in
     *   [CustomAdaptiveIconDrawable] so `BaseIconFactory` runs `FORCED_MONO_THEME_CONTROLLER`.
     */
    private fun applyForcedMonochromeIfNeeded(
        drawable: Drawable,
        isFromIconPack: Boolean,
    ): Drawable {
        if (drawable is AdaptiveIconDrawable) {
            if (drawable.monochromeCompat != null) {
                return drawable
            }
            if (isFromIconPack) {
                val fg = drawable.foreground
                if (fg != null && isAdaptiveBackgroundTransparent(drawable.background) && isTransparentSingleColorGlyph(fg)) {
                    val mono = buildAlphaGlyphMonochrome(fg, isAdaptiveForeground = true)
                    return CustomAdaptiveIconDrawable(drawable.background, fg, mono)
                }
            }
            // On Android 12 (API 31–32), BaseIconFactory only invokes mThemeController for
            // CustomAdaptiveIconDrawable; wrap plain AdaptiveIconDrawables so they tint too.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && drawable !is CustomAdaptiveIconDrawable) {
                return CustomAdaptiveIconDrawable(drawable.background, drawable.foreground, null)
            }
            return drawable
        }

        if (isFromIconPack && isTransparentSingleColorGlyph(drawable)) {
            val mono = buildAlphaGlyphMonochrome(drawable, isAdaptiveForeground = false)
            return attachMonochromeLayer(drawable, mono, isFromIconPack = true)
        }

        return drawable
    }

    private fun buildAlphaGlyphMonochrome(
        source: Drawable,
        isAdaptiveForeground: Boolean,
    ): Drawable {
        val copy = source.constantState?.newDrawable()?.mutate() ?: source
        return if (isAdaptiveForeground) {
            copy
        } else {
            // Compensate for ClippedMonoDrawable's -getExtraInsetFraction() un-inset so full-bleed
            // glyph icon pack PNGs sit comfortably inside the adaptive monochrome safe zone.
            InsetDrawable(copy, GLYPH_MONO_ADAPTIVE_INSET)
        }
    }

    private fun isAdaptiveBackgroundTransparent(background: Drawable?): Boolean {
        if (background == null) return true
        if (background is ColorDrawable) return Color.alpha(background.color) < 16
        return false
    }

    private fun isTransparentSingleColorGlyph(drawable: Drawable): Boolean {
        val sampleSize = GLYPH_SAMPLE_SIZE
        val cs = drawable.constantState
        val target = cs?.newDrawable()?.mutate() ?: drawable
        val prevBounds = if (target === drawable) drawable.copyBounds() else null
        val bitmap = Bitmap.createBitmap(sampleSize, sampleSize, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = Canvas(bitmap)
            target.setBounds(0, 0, sampleSize, sampleSize)
            target.draw(canvas)

            val pixels = IntArray(sampleSize * sampleSize)
            bitmap.getPixels(pixels, 0, sampleSize, 0, 0, sampleSize, sampleSize)

            var borderTotal = 0
            var borderTransparent = 0
            var visibleCount = 0
            var opaqueCount = 0
            var sumR = 0L
            var sumG = 0L
            var sumB = 0L

            for (y in 0 until sampleSize) {
                for (x in 0 until sampleSize) {
                    val pixel = pixels[y * sampleSize + x]
                    val a = Color.alpha(pixel)
                    if (x == 0 || y == 0 || x == sampleSize - 1 || y == sampleSize - 1) {
                        borderTotal++
                        if (a < 32) borderTransparent++
                    }
                    if (a >= 128) visibleCount++
                    if (a >= 160) {
                        opaqueCount++
                        sumR += Color.red(pixel)
                        sumG += Color.green(pixel)
                        sumB += Color.blue(pixel)
                    }
                }
            }

            if (borderTotal == 0 || borderTransparent.toFloat() / borderTotal < 0.70f) {
                return false
            }
            val totalPixels = pixels.size
            val visibleRatio = visibleCount.toFloat() / totalPixels
            if (visibleRatio < 0.02f || visibleRatio > 0.85f || opaqueCount == 0) {
                return false
            }

            val avgR = (sumR / opaqueCount).toInt()
            val avgG = (sumG / opaqueCount).toInt()
            val avgB = (sumB / opaqueCount).toInt()
            var uniformCount = 0
            for (pixel in pixels) {
                if (Color.alpha(pixel) >= 160) {
                    val maxDiff = maxOf(
                        abs(Color.red(pixel) - avgR),
                        abs(Color.green(pixel) - avgG),
                        abs(Color.blue(pixel) - avgB),
                    )
                    if (maxDiff <= 42) uniformCount++
                }
            }
            uniformCount.toFloat() / opaqueCount >= 0.85f
        } catch (_: Throwable) {
            false
        } finally {
            if (prevBounds != null) {
                drawable.bounds = prevBounds
            }
            bitmap.recycle()
        }
    }

    private fun resolveMonochromeDrawable(
        packageName: String,
        componentName: ComponentName?,
        iconEntry: IconEntry?,
        iconDpi: Int,
    ): Drawable? {
        val clock = iconEntry?.let { iconPackProvider.getClockMetadata(it) }

        return when {
            clock != null && mClock != null -> {
                // the icon supports dynamic clock, use the system clock to keep its own hand layers
                ClockDrawableWrapper.forPackage(mContext, mClock.packageName, iconDpi)
                    ?.takeIf { it.monochrome != null }
                    ?: ThemeData(context.resources, R.drawable.themed_icon_static_clock).loadPaddedDrawable()
            }

            mClock != null && packageName == mClock.packageName -> {
                ThemeData(context.resources, R.drawable.themed_icon_static_clock).loadPaddedDrawable()
            }

            mCalendar != null && packageName == mCalendar.packageName -> {
                val themeData = getThemeDataForPackage(packageName) ?: return null
                // calendar app, apply the dynamic calendar icon's monochrome layer
                (loadCalendarDrawable(iconDpi, themeData) as? AdaptiveIconDrawable)?.monochromeCompat
                    ?: themeData.loadPaddedDrawable()
            }

            else -> {
                // regular icon
                val systemThemedIcon = componentName?.let { ThemedIconCompat.getThemedIcon(context, it) }
                val themedIconSourceThemedIcon = getThemeDataForPackage(packageName)?.loadPaddedDrawable()

                if (prioritizeThemedIconSource) {
                    themedIconSourceThemedIcon ?: systemThemedIcon
                } else {
                    systemThemedIcon ?: themedIconSourceThemedIcon
                }
            }
        }
    }

    override fun getStateForApp(info: ApplicationInfo?): String {
        val base = super.getStateForApp(info)
        val overrideState = if (info != null) {
            val user = UserHandle.getUserHandleForUid(info.uid)
            overrideRepo.getPackageOverrideState(info.packageName, user)
        } else {
            ""
        }
        return "$base|lc:" +
            "ip=${iconPackPref.firstCached()}," +
            "tip=${themedIconSourcePref.firstCached()}," +
            "ti=${prefs.themedIcons.firstCached()}," +
            "dti=${prefs.drawerThemedIcons.firstCached()}," +
            "fm=${prefs.forceIconMonochrome.firstCached()}," +
            "ptis=$prioritizeThemedIconSource," +
            "ov=$overrideState"
    }

    override fun getThemeDataForPackage(packageName: String?): ThemeData? {
        if (!themedIconsEnabled || prefs.forceIconMonochrome.firstCached()) {
            return null
        }
        return themeMap[packageName]
    }

    override fun getThemedIconMap(): MutableMap<String, ThemeData> {
        val themedIconMap = ArrayMap<String, ThemeData>()

        fun ArrayMap<String, ThemeData>.updateFromResources(
            resources: Resources,
            packageName: String,
        ) {
            try {
                @SuppressLint("DiscouragedApi")
                val xmlId = resources.getIdentifier("grayscale_icon_map", "xml", packageName)
                if (xmlId != 0) {
                    val parser = resources.getXml(xmlId)
                    val depth = parser.depth
                    var type: Int
                    while (
                        (
                            parser.next()
                                .also { type = it } != XmlPullParser.END_TAG || parser.depth > depth
                            ) &&
                        type != XmlPullParser.END_DOCUMENT
                    ) {
                        if (type != XmlPullParser.START_TAG) continue
                        if (TAG_ICON == parser.name) {
                            val pkg = parser.getAttributeValue(null, ATTR_PACKAGE)
                            val iconId = parser.getAttributeResourceValue(null, ATTR_DRAWABLE, 0)
                            if (iconId != 0 && pkg.isNotEmpty()) {
                                this[pkg] = ThemeData(resources, iconId)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Unable to parse icon map.", e)
            }
        }

        // first, get Lawnchair's internal grayscale icon map
        themedIconMap.updateFromResources(
            resources = context.resources,
            packageName = context.packageName,
        )

        if (context.packageManager.isPackageInstalled(packageName = themeMapName)) {
            // get the grayscale icon map of the supported icon pack
            themedIconMap.updateFromResources(
                resources = context.packageManager.getResourcesForApplication(themeMapName),
                packageName = themeMapName,
            )
        }

        return themedIconMap
    }

    private data class ListenerRegistration(
        val callback: IconChangeListener,
        val handler: Handler,
    )

    private val listenerLock = Any()
    private val iconChangeListeners = CopyOnWriteArrayList<ListenerRegistration>()
    private var sharedIconPackChangeReceiver: IconPackChangeReceiver? = null
    private var sharedLawniconsChangeReceiver: LawniconsChangeReceiver? = null

    private fun dispatchAppIconChanged(packageName: String, user: UserHandle) {
        iconChangeListeners.forEach { registration ->
            registration.handler.post {
                registration.callback.onAppIconChanged(packageName, user)
            }
        }
    }

    override fun registerIconChangeListener(
        callback: IconChangeListener,
        handler: Handler,
    ): SafeCloseable {
        val registration = ListenerRegistration(callback, handler)
        synchronized(listenerLock) {
            val wasEmpty = iconChangeListeners.isEmpty()
            iconChangeListeners.add(registration)
            if (wasEmpty) {
                val receiverHandler = Executors.MODEL_EXECUTOR.handler
                sharedIconPackChangeReceiver = IconPackChangeReceiver(context, receiverHandler)
                sharedLawniconsChangeReceiver = LawniconsChangeReceiver(context, receiverHandler)
            }
        }
        val superCloseable = super.registerIconChangeListener(callback, handler)
        return MultiSafeCloseable().apply {
            add(superCloseable)
            add(
                SafeCloseable {
                    synchronized(listenerLock) {
                        iconChangeListeners.remove(registration)
                        if (iconChangeListeners.isEmpty()) {
                            sharedIconPackChangeReceiver?.close()
                            sharedIconPackChangeReceiver = null
                            sharedLawniconsChangeReceiver?.close()
                            sharedLawniconsChangeReceiver = null
                        }
                    }
                },
            )
        }
    }

    private inner class IconPackChangeReceiver(
        private val context: Context,
        private val handler: Handler,
    ) : SafeCloseable {

        private var calendarAndClockChangeReceiver: CalendarAndClockChangeReceiver? = null
            set(value) {
                field?.close()
                field = value
            }
        private var iconState = themeManager.iconState
        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val prefs2 = PreferenceManager2.getInstance(context)
        private val iconPackPref = prefs2.iconPackPackage
        private val themedIconPackPref = prefs2.themedIconPackPackage

        private fun updateIconStateIfNeeded() {
            val newState = themeManager.iconState
            if (iconState != newState) iconState = newState

            // Mark switch pending + in-progress. If the launcher is currently visible, show the
            // loading overlay immediately; if paused in Settings, LawnchairLauncher.onResume()
            // will display it on return home and dismiss only once finishBindingItems() completes.
            LawnchairLauncher.iconPackSwitchPending = true
            LawnchairLauncher.iconPackReloadInProgress = true
            LawnchairLauncher.instance?.showIconPackSwitchOverlayIfVisible()
            RecentsModel.INSTANCE.get(context).onThemeChanged()

            Executors.MODEL_EXECUTOR.execute {
                updateSystemState()
                val appState = LauncherAppState.getInstance(context)
                val idp = InvariantDeviceProfile.INSTANCE.get(context)
                ThemedIconCompat.clearResourcesCache()
                LauncherIcons.clearPool(context)
                appState.iconCache.clearMemoryCache()
                appState.iconCache.updateIconParams(idp.fillResIconDpi, idp.iconBitmapSize)
                appState.model.forceReload()
            }
        }

        init {
            recreateCalendarAndClockChangeReceiver()
            iconPackPref.get()
                .distinctUntilChanged()
                .drop(1)
                .onEach {
                    recreateCalendarAndClockChangeReceiver()
                    updateIconStateIfNeeded()
                }
                .launchIn(receiverScope)
            themedIconPackPref.get()
                .distinctUntilChanged()
                .drop(1)
                .onEach {
                    updateIconStateIfNeeded()
                }
                .launchIn(receiverScope)
        }

        fun onActivePackPackageChanged(packageName: String) {
            iconPackProvider.invalidateIconPack(packageName)
            Executors.MAIN_EXECUTOR.execute {
                recreateCalendarAndClockChangeReceiver()
                updateIconStateIfNeeded()
            }
        }

        private fun recreateCalendarAndClockChangeReceiver() {
            val provider = IconPackProvider.INSTANCE.get(context)
            val packs = parseIconPackPackages(iconPackPref.firstCached())
                .mapNotNull { provider.getIconPack(it) }
            calendarAndClockChangeReceiver = if (packs.isNotEmpty()) {
                CalendarAndClockChangeReceiver(context, handler, packs, ::dispatchAppIconChanged)
            } else {
                null
            }
        }

        override fun close() {
            calendarAndClockChangeReceiver = null
            receiverScope.cancel()
        }
    }

    private class CalendarAndClockChangeReceiver(
        private val context: Context,
        handler: Handler,
        private val iconPacks: List<IconPack>,
        private val onAppIconChanged: (String, UserHandle) -> Unit,
    ) : BroadcastReceiver(),
        SafeCloseable {

        private val powerManager = context.getSystemService<PowerManager>()
        private val launcherApps = context.getSystemService<LauncherApps>()

        init {
            val filter = IntentFilter(ACTION_TIMEZONE_CHANGED)
            filter.addAction(ACTION_TIME_TICK)
            filter.addAction(ACTION_TIME_CHANGED)
            filter.addAction(ACTION_DATE_CHANGED)
            context.registerReceiver(this, filter, null, handler)
        }

        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_TIME_TICK -> {
                    // Never wake launcher model / recents to redraw dynamic clocks while screen is off.
                    if (powerManager?.isInteractive == false) return
                    notifyInstalledPackages(collectAllClocks())
                }

                ACTION_TIMEZONE_CHANGED, ACTION_TIME_CHANGED -> {
                    notifyInstalledPackages(collectAllClocks())
                }

                ACTION_DATE_CHANGED -> {
                    notifyInstalledPackages(collectAllCalendars())
                }
            }
        }

        private fun collectAllClocks(): Set<ComponentName> = iconPacks.flatMapTo(HashSet()) { it.getClocks() }

        private fun collectAllCalendars(): Set<ComponentName> = iconPacks.flatMapTo(HashSet()) { it.getCalendars() }

        private fun notifyInstalledPackages(components: Set<ComponentName>) {
            if (components.isEmpty()) return
            val uniquePackages = components.mapTo(HashSet(components.size)) { it.packageName }
            val profiles = context.getSystemService<UserManager>()?.userProfiles ?: return
            for (user in profiles) {
                for (packageName in uniquePackages) {
                    val isInstalled = launcherApps?.let { la ->
                        runCatching { la.isPackageEnabled(packageName, user) }.getOrDefault(false)
                    } ?: context.packageManager.isPackageInstalled(packageName)
                    if (isInstalled) {
                        onAppIconChanged(packageName, user)
                    }
                }
            }
        }

        override fun close() {
            context.unregisterReceiver(this)
        }
    }

    private inner class LawniconsChangeReceiver(
        private val context: Context,
        handler: Handler,
    ) : BroadcastReceiver(),
        SafeCloseable {

        init {
            val filter = IntentFilter(ACTION_PACKAGE_ADDED)
            filter.addAction(ACTION_PACKAGE_CHANGED)
            filter.addAction(ACTION_PACKAGE_REMOVED)
            filter.addDataScheme("package")
            context.registerReceiver(this, filter, null, handler)
        }

        override fun onReceive(context: Context, intent: Intent) {
            val changedPackage = intent.data?.schemeSpecificPart ?: return
            if (changedPackage == themedIconSourcePref.firstCached()) {
                synchronized(themeMapLock) {
                    _themeMap = null
                }
                updateSystemState()
            }
            if (changedPackage in parseIconPackPackages(iconPackPref.firstCached())) {
                sharedIconPackChangeReceiver?.onActivePackPackageChanged(changedPackage)
            }
        }

        override fun close() {
            context.unregisterReceiver(this)
        }
    }

    companion object {
        const val TAG = "LawnchairIconProvider"
        private const val GLYPH_SAMPLE_SIZE = 24
        private const val GLYPH_MONO_ADAPTIVE_INSET = 0.22f
    }
}

private val AdaptiveIconDrawable.monochromeCompat: Drawable?
    get() = (this as? CustomAdaptiveIconDrawable)?.monochrome
        ?: if (Utilities.ATLEAST_T) monochrome else null
