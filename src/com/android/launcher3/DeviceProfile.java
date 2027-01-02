/*
 * Copyright (C) 2008 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.launcher3;

import static com.android.launcher3.InvariantDeviceProfile.INDEX_DEFAULT;
import static com.android.launcher3.InvariantDeviceProfile.INDEX_LANDSCAPE;
import static com.android.launcher3.InvariantDeviceProfile.INDEX_TWO_PANEL_LANDSCAPE;
import static com.android.launcher3.InvariantDeviceProfile.INDEX_TWO_PANEL_PORTRAIT;
import static com.android.launcher3.InvariantDeviceProfile.createDisplayOptionSpec;
import static com.android.launcher3.InvariantDeviceProfile.deviceType;
import static com.android.launcher3.Utilities.dpiFromPx;
import static com.android.launcher3.Utilities.pxFromSp;
import static com.android.launcher3.folder.ClippedFolderIconLayoutRule.ICON_OVERLAP_FACTOR;
import static com.android.launcher3.icons.IconNormalizer.ICON_VISIBLE_AREA_FACTOR;
import static com.android.launcher3.testing.shared.ResourceUtils.INVALID_RESOURCE_HANDLE;
import static com.android.launcher3.testing.shared.ResourceUtils.pxFromDp;
import static com.android.launcher3.testing.shared.ResourceUtils.roundPxValueFromFloat;
import static com.android.launcher3.util.OverviewReleaseFlags.enableGridOnlyOverview;
import static com.android.wm.shell.Flags.enableBubbleBar;
import static com.android.wm.shell.Flags.enableBubbleBarOnPhones;
import static com.android.wm.shell.Flags.enableTinyTaskbar;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Point;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.SparseArray;
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import androidx.core.content.res.ResourcesCompat;
import app.lawnchair.DeviceProfileOverrides.TextFactors;
import com.android.launcher3.CellLayout.ContainerType;
import com.android.launcher3.DevicePaddings.DevicePadding;
import com.android.launcher3.InvariantDeviceProfile.DisplayOptionSpec;
import com.android.launcher3.deviceprofile.AllAppsProfile;
import com.android.launcher3.deviceprofile.BottomSheetProfile;
import com.android.launcher3.deviceprofile.DeviceProperties;
import com.android.launcher3.deviceprofile.DropTargetProfile;
import com.android.launcher3.deviceprofile.HotseatProfile;
import com.android.launcher3.deviceprofile.OverviewProfile;
import com.android.launcher3.deviceprofile.TaskbarProfile;
import com.android.launcher3.graphics.ThemeManager;
import com.android.launcher3.icons.DotRenderer;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.responsive.CalculatedCellSpec;
import com.android.launcher3.responsive.CalculatedHotseatSpec;
import com.android.launcher3.responsive.CalculatedResponsiveSpec;
import com.android.launcher3.responsive.HotseatSpecsProvider;
import com.android.launcher3.responsive.ResponsiveCellSpecsProvider;
import com.android.launcher3.responsive.ResponsiveSpec.Companion.ResponsiveSpecType;
import com.android.launcher3.responsive.ResponsiveSpec.DimensionType;
import com.android.launcher3.responsive.ResponsiveSpecsProvider;
import com.android.launcher3.testing.shared.ResourceUtils;
import com.android.launcher3.util.CellContentDimensions;
import com.android.launcher3.util.DisplayController;
import com.android.launcher3.util.DisplayController.Info;
import com.android.launcher3.util.IconSizeSteps;
import com.android.launcher3.util.ResourceHelper;
import com.android.launcher3.util.WindowBounds;
import com.android.launcher3.util.window.WindowManagerProxy;

import java.io.PrintWriter;
import java.util.Locale;
import java.util.function.Consumer;

import app.lawnchair.preferences2.PreferenceCacheExtensionsKt;
import app.lawnchair.DeviceProfileOverrides;
import app.lawnchair.LawnchairApp;
import app.lawnchair.LawnchairAppKt;
import app.lawnchair.hotseat.HotseatMode;
import app.lawnchair.preferences2.PreferenceManager2;
import app.lawnchair.theme.color.ColorOption;
import app.lawnchair.theme.color.tokens.ColorTokens;

@SuppressLint("NewApi")
public class DeviceProfile {

    private static final int DEFAULT_DOT_SIZE = 100;
    private static final float MIN_FOLDER_TEXT_SIZE_SP = 16f;
    private static final float MIN_WIDGET_PADDING_DP = 6f;

    private static final float MAX_ASPECT_RATIO_FOR_ALTERNATE_EDIT_STATE = 1.5f;

    public static final PointF DEFAULT_SCALE = new PointF(1.0f, 1.0f);
    public static final ViewScaleProvider DEFAULT_PROVIDER = itemInfo -> DEFAULT_SCALE;
    public static final Consumer<DeviceProfile> DEFAULT_DIMENSION_PROVIDER = dp -> {
    };

    public final InvariantDeviceProfile inv;
    private final BottomSheetProfile mBottomSheetProfile;
    private final DisplayOptionSpec mDisplayOptionSpec;
    private final Info mInfo;
    private final DisplayMetrics mMetrics;
    private final IconSizeSteps mIconSizeSteps;

    // Device properties

    private final DeviceProperties mDeviceProperties;

    public boolean isPredictiveBackSwipe;
    public final boolean isQsbInline;

    // Device properties in current orientation

    public final boolean isLeftRightSplit;
    private final boolean mIsScalableGrid;
    private final int mTypeIndex;

    // Responsive grid
    private final boolean mIsResponsiveGrid;
    private CalculatedResponsiveSpec mResponsiveWorkspaceWidthSpec;
    private CalculatedResponsiveSpec mResponsiveWorkspaceHeightSpec;
    private CalculatedResponsiveSpec mResponsiveAllAppsWidthSpec;
    private CalculatedResponsiveSpec mResponsiveAllAppsHeightSpec;
    private CalculatedResponsiveSpec mResponsiveFolderWidthSpec;
    private CalculatedResponsiveSpec mResponsiveFolderHeightSpec;
    private CalculatedHotseatSpec mResponsiveHotseatSpec;
    private CalculatedCellSpec mResponsiveWorkspaceCellSpec;
    private CalculatedCellSpec mResponsiveAllAppsCellSpec;

    /**
     * The maximum amount of left/right workspace padding as a percentage of the screen width.
     * To be clear, this means that up to 7% of the screen width can be used as left padding, and
     * 7% of the screen width can be used as right padding.
     */
    private static final float MAX_HORIZONTAL_PADDING_PERCENT = 0.14f;

    private static final float TALL_DEVICE_ASPECT_RATIO_THRESHOLD = 2.0f;
    private static final float TALLER_DEVICE_ASPECT_RATIO_THRESHOLD = 2.15f;
    private static final float TALL_DEVICE_EXTRA_SPACE_THRESHOLD_DP = 252;
    private static final float TALL_DEVICE_MORE_EXTRA_SPACE_THRESHOLD_DP = 268;

    // Workspace
    public final int desiredWorkspaceHorizontalMarginOriginalPx;
    public int desiredWorkspaceHorizontalMarginPx;
    public int gridVisualizationPaddingX;
    public int gridVisualizationPaddingY;
    public Point cellLayoutBorderSpaceOriginalPx;
    public Point cellLayoutBorderSpacePx;
    public Rect cellLayoutPaddingPx = new Rect();

    public final int edgeMarginPx;
    public final float workspaceContentScale;
    public final int workspaceSpringLoadedMinNextPageVisiblePx;

    private final int extraSpace;
    private int maxEmptySpace;
    public int workspaceTopPadding;
    public int workspaceBottomPadding;

    // Workspace page indicator
    public int workspacePageIndicatorHeight;
    private final int mWorkspacePageIndicatorOverlapWorkspace;

    // Workspace icons
    public float iconScale;
    public int iconSizePx;
    public int iconTextSizePx;
    public int iconDrawablePaddingPx;
    private int mIconDrawablePaddingOriginalPx;
    public boolean iconCenterVertically;
    public int maxIconTextLineCount;

    public float cellScaleToFit;
    public int cellWidthPx;
    public int cellHeightPx;
    public int workspaceCellPaddingXPx;

    public int cellYPaddingPx = -1;

    // Folder
    public final int numFolderRows;
    public final int numFolderColumns;
    public final float folderLabelTextScale;
    public int folderLabelTextSizePx;
    public int folderFooterHeightPx;
    public int folderIconSizePx;
    public int folderIconOffsetYPx;

    // Folder content
    public Point folderCellLayoutBorderSpacePx;
    public int folderContentPaddingLeftRight;
    public int folderContentPaddingTop;

    // Folder cell
    public int folderCellWidthPx;
    public int folderCellHeightPx;

    // Folder child
    public int folderChildIconSizePx;
    public int folderChildTextSizePx;
    public int folderChildDrawablePaddingPx;
    public int maxFolderChildTextLineCount;

    // Hotseat
    private final HotseatProfile hotseatProfile;
    public int numShownHotseatIcons;
    public int numHotseatRows;
    /** Number of horizontally scrollable dock pages (1 = classic single dock). */
    public int numHotseatPages;
    public int hotseatCellHeightPx;
    // Lawnchair: dock counterpart to maxIconTextLineCount, set in updateHotseatSizes() —
    // see getHotseatIconTextLineCount() below and BubbleTextView.shouldUseTwoLine(). Fully
    // independent of maxIconTextLineCount/twoLineHomeScreen so dock and home screen labels can
    // each be toggled to two lines on their own.
    public int maxHotseatTextLineCount = 1;
    private int mHotseatColumnSpan;
    private int mHotseatWidthPx; // not used in vertical bar layout
    // In portrait: size = height, in landscape: size = width
    public int hotseatBarSizePx;
    public int hotseatBarBottomSpacePx;
    public int hotseatQsbSpace;
    public int hotseatQsbWidth; // only used when isQsbInline
    public int hotseatBorderSpace;
    // Space required for the bubble bar between the hotseat and the edge of the screen. If there's
    // not enough space, the hotseat will adjust itself for the bubble bar.
    private final int mBubbleBarSpaceThresholdPx;

    private AllAppsProfile mAllAppsProfile;
    public int allAppsShiftRange;
    public Rect allAppsPadding = new Rect();
    public int allAppsOpenDuration;
    public int allAppsCloseDuration;
    public int allAppsLeftRightMargin;
    public final int numShownAllAppsColumns;
    public final int numShownAllAppsRows;

    private final OverviewProfile overviewProfile;

    // Split staging
    public int splitPlaceholderInset;

    // Widgets
    private final ViewScaleProvider mViewScaleProvider;

    private final DropTargetProfile mDropTargetProfile;

    // Insets
    private final Rect mInsets = new Rect();
    public final Rect workspacePadding = new Rect();
    // Additional padding added to the widget inside its cellSpace. It is applied outside
    // the widgetView, such that the actual view size is same as the widget size.
    public final Rect widgetPadding = new Rect();

    // Notification dots
    public DotRenderer mDotRendererWorkSpace;
    public DotRenderer mDotRendererAllApps;
    private final ThemeManager mThemeManager;
    private boolean mDotShowCount;
    private int mDotColor;
    private int mDotCountColor;

    // Taskbar
    private final TaskbarProfile mTaskbarProfile;
    public boolean isTaskbarPresent;
    // Whether Taskbar will inset the bottom of apps by taskbarSize.
    public boolean isTaskbarPresentInApps;
    // DragController
    public int flingToDeleteThresholdVelocity;

    private int mHotseatQsbSpaceBase; // LC-Note: This is to keep QSB space as a reference to be used later.

    /** Used only as an alternative to mocking when null values cannot be used. */
    @VisibleForTesting
    public DeviceProfile() {
        mDeviceProperties = new DeviceProperties(
                0,0,
                0,
                0,0,
                0,0,
                0.0f,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false
        );
        mBottomSheetProfile = new BottomSheetProfile(0, 0, 0, 0f, 0f);
        overviewProfile = new OverviewProfile(
                0,
                0,
                0,
                0,
                0,
                0,
                0,
                0,
                0,
                0
        );
        hotseatProfile = new HotseatProfile(false, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        mTaskbarProfile = new TaskbarProfile(0, 0, 0, 0, 0, false, false);
        inv = null;
        mDisplayOptionSpec = null;
        mInfo = null;
        mMetrics = null;
        mIconSizeSteps = null;
        isPredictiveBackSwipe = false;
        isQsbInline = false;
        isLeftRightSplit = false;
        mIsScalableGrid = false;
        mTypeIndex = 0;
        mIsResponsiveGrid = false;
        desiredWorkspaceHorizontalMarginOriginalPx = 0;
        edgeMarginPx = 0;
        workspaceContentScale = 0;
        workspaceSpringLoadedMinNextPageVisiblePx = 0;
        extraSpace = 0;
        workspacePageIndicatorHeight = 0;
        mWorkspacePageIndicatorOverlapWorkspace = 0;
        numFolderRows = 0;
        numFolderColumns = 0;
        mDropTargetProfile = new DropTargetProfile(0, 0, 0, 0, 0, 0, 0, 0, 0);
        folderLabelTextScale = 0;
        hotseatQsbWidth = 0;
        hotseatBorderSpace = 0;
        numHotseatRows = 1;
        numHotseatPages = 1;
        mBubbleBarSpaceThresholdPx = 0;
        numShownAllAppsColumns = 0;
        numShownAllAppsRows = 0;
        mViewScaleProvider = null;
        mDotRendererWorkSpace = null;
        mDotRendererAllApps = null;
        mThemeManager = null;
        mAllAppsProfile = new AllAppsProfile(new Point(0, 0), 0, 0, 0f, 0, 0, 0);
        mTextFactors = new TextFactors(0,0,0);
        preferenceManager2 = null;
    }

    private final TextFactors mTextFactors;
    private float allAppsCellHeightMultiplier;

    public float getAllAppsCellHeightMultiplier() {
        return allAppsCellHeightMultiplier > 0f ? allAppsCellHeightMultiplier : 1f;
    }
    private float workspacePaddingHorizontalFactor;
    private float workspacePaddingVerticalFactor;
    private float widgetPaddingFactor;
    private float drawerPaddingTopFactor;
    private PreferenceManager2 preferenceManager2 = null;

    /** TODO: Once we fully migrate to staged split, remove "isMultiWindowMode" */
    DeviceProfile(Context context, InvariantDeviceProfile inv, Info info,
            WindowManagerProxy wmProxy, ThemeManager themeManager, WindowBounds windowBounds,
            SparseArray<DotRenderer> dotRendererCache, boolean isMultiWindowMode,
            boolean transposeLayoutWithOrientation, boolean isMultiDisplay, boolean isGestureMode,
            @NonNull final ViewScaleProvider viewScaleProvider,
            @NonNull final Consumer<DeviceProfile> dimensionOverrideProvider,
            boolean isTransientTaskbar, DisplayOptionSpec displayOptionSpec) {
        mTextFactors = DeviceProfileOverrides.INSTANCE.get(context).getTextFactors();

        preferenceManager2 = PreferenceManager2.INSTANCE.get(context);
        allAppsCellHeightMultiplier = PreferenceCacheExtensionsKt
                .firstCached(preferenceManager2.getDrawerCellHeightFactor());
        // Lawnchair: clamp the user padding factors to their slider ranges so a restored or
        // manually edited preference can't feed out-of-range values into the layout math.
        workspacePaddingHorizontalFactor = Utilities.boundToRange(PreferenceCacheExtensionsKt
                .firstCached(preferenceManager2.getWorkspacePaddingHorizontalFactor()), 0f, 2f);
        workspacePaddingVerticalFactor = Utilities.boundToRange(PreferenceCacheExtensionsKt
                .firstCached(preferenceManager2.getWorkspacePaddingVerticalFactor()), 0f, 2f);
        widgetPaddingFactor = Utilities.boundToRange(PreferenceCacheExtensionsKt
                .firstCached(preferenceManager2.getWidgetPaddingFactor()), 0f, 2f);
        drawerPaddingTopFactor = Utilities.boundToRange(PreferenceCacheExtensionsKt
                .firstCached(preferenceManager2.getDrawerPaddingTopFactor()), 1f, 2f);
        this.inv = inv;

        mDeviceProperties = DeviceProperties.Factory.createDeviceProperties(
                info,
                windowBounds,
                transposeLayoutWithOrientation,
                isMultiDisplay,
                isMultiWindowMode,
                isGestureMode
        );

        mInsets.set(windowBounds.insets);
        this.mDisplayOptionSpec = displayOptionSpec;

        // TODO(b/241386436): shouldn't change any launcher behaviour
        mIsResponsiveGrid = inv.workspaceSpecsId != INVALID_RESOURCE_HANDLE
                && inv.allAppsSpecsId != INVALID_RESOURCE_HANDLE
                && inv.folderSpecsId != INVALID_RESOURCE_HANDLE
                && inv.hotseatSpecsId != INVALID_RESOURCE_HANDLE
                && inv.workspaceCellSpecsId != INVALID_RESOURCE_HANDLE
                && inv.allAppsCellSpecsId != INVALID_RESOURCE_HANDLE;

        mIsScalableGrid = inv.isScalable && !isVerticalBarLayout() && !isMultiWindowMode;
        // Determine device posture.
        mInfo = info;
        boolean isTaskBarEnabled = PreferenceCacheExtensionsKt.firstCached(preferenceManager2.getEnableTaskbarOnPhone());
        boolean taskbarOrBubbleBarOnPhones = enableTinyTaskbar()
                || (enableBubbleBar() && enableBubbleBarOnPhones());
        // LC-TODO: Maybe we hook this up with taskbarOrBubbleBarOnPhones next time
        isTaskbarPresent = (mDeviceProperties.isTablet() || isTaskBarEnabled)
                && wmProxy.isTaskbarDrawnInProcess();

        // Some more constants.
        context = getContext(context, info, inv.isFixedLandscape
                        || isVerticalBarLayout()
                        || (mDeviceProperties.isTablet() && mDeviceProperties.isLandscape())
                        ? Configuration.ORIENTATION_LANDSCAPE
                        : Configuration.ORIENTATION_PORTRAIT,
                windowBounds);
        final Resources res = context.getResources();

        workspacePageIndicatorHeight = res.getDimensionPixelSize(
                R.dimen.workspace_page_indicator_height);
        workspacePageIndicatorHeight *= PreferenceCacheExtensionsKt
                .firstCached(preferenceManager2.getPageIndicatorHeightFactor());
        mWorkspacePageIndicatorOverlapWorkspace =
                res.getDimensionPixelSize(R.dimen.workspace_page_indicator_overlap_workspace);

        overviewProfile = OverviewProfile.Factory.createOverviewProfile(res);

        mMetrics = res.getDisplayMetrics();

        mIconSizeSteps = new IconSizeSteps(res);

        mTypeIndex = displayOptionSpec.typeIndex;

        mTaskbarProfile = TaskbarProfile.Factory.createTaskbarProfile(
                res,
                isTransientTaskbar,
                isTaskbarPresent,
                mMetrics,
                displayOptionSpec,
                mTypeIndex,
                inv
        );

        edgeMarginPx = res.getDimensionPixelSize(R.dimen.dynamic_grid_edge_margin);
        workspaceContentScale = res.getFloat(R.dimen.workspace_content_scale);

        gridVisualizationPaddingX = res.getDimensionPixelSize(
                R.dimen.grid_visualization_horizontal_cell_spacing);
        gridVisualizationPaddingY = res.getDimensionPixelSize(
                R.dimen.grid_visualization_vertical_cell_spacing);

        mBottomSheetProfile = BottomSheetProfile.Factory.createBottomSheetProfile(
                getDeviceProperties(),
                mInsets,
                res,
                edgeMarginPx,
                shouldShowAllAppsOnSheet(),
                workspaceContentScale
        );

        folderLabelTextScale = res.getFloat(R.dimen.folder_label_text_scale);
        numFolderRows = inv.numFolderRows[mTypeIndex];
        numFolderColumns = inv.numFolderColumns[mTypeIndex];

        if (mIsScalableGrid && inv.folderStyle != INVALID_RESOURCE_HANDLE) {
            TypedArray folderStyle = context.obtainStyledAttributes(inv.folderStyle,
                    R.styleable.FolderStyle);
            // These are re-set in #updateFolderCellSize if the grid is not scalable
            folderCellHeightPx = folderStyle.getDimensionPixelSize(
                    R.styleable.FolderStyle_folderCellHeight, 0);
            folderCellWidthPx = folderStyle.getDimensionPixelSize(
                    R.styleable.FolderStyle_folderCellWidth, 0);

            folderContentPaddingTop = folderStyle.getDimensionPixelSize(
                    R.styleable.FolderStyle_folderTopPadding, 0);

            int gutter = folderStyle.getDimensionPixelSize(
                    R.styleable.FolderStyle_folderBorderSpace, 0);
            folderCellLayoutBorderSpacePx = new Point(gutter, gutter);
            folderFooterHeightPx = folderStyle.getDimensionPixelSize(
                    R.styleable.FolderStyle_folderFooterHeight, 0);
            folderStyle.recycle();
        } else if (!mIsResponsiveGrid) {
            folderCellLayoutBorderSpacePx = new Point(0, 0);
            folderFooterHeightPx = res.getDimensionPixelSize(R.dimen.folder_footer_height_default);
            folderContentPaddingTop = res.getDimensionPixelSize(R.dimen.folder_top_padding_default);
        }

        setupAllAppsStyle(context);

        if (!mIsResponsiveGrid) {
            TypedArray cellStyle;
            if (inv.cellStyle != INVALID_RESOURCE_HANDLE) {
                cellStyle = context.obtainStyledAttributes(inv.cellStyle,
                        R.styleable.CellStyle);
            } else {
                cellStyle = context.obtainStyledAttributes(R.style.CellStyleDefault,
                        R.styleable.CellStyle);
            }
            mIconDrawablePaddingOriginalPx = cellStyle.getDimensionPixelSize(
                    R.styleable.CellStyle_iconDrawablePadding, 0);
            cellStyle.recycle();
        }

        // Some foldable portrait modes are too wide in terms of aspect ratio so we need to tweak
        // the dimensions for edit state.
        final boolean shouldApplyWidePortraitDimens = mDeviceProperties.isTablet()
                && !mDeviceProperties.isLandscape()
                && mDeviceProperties.getAspectRatio() < MAX_ASPECT_RATIO_FOR_ALTERNATE_EDIT_STATE;
        mDropTargetProfile = DropTargetProfile
                .Factory
                .createDropTargetProfile(res, shouldApplyWidePortraitDimens);

        workspaceSpringLoadedMinNextPageVisiblePx = res.getDimensionPixelSize(
                R.dimen.dynamic_grid_spring_loaded_min_next_space_visible);

        workspaceCellPaddingXPx = res.getDimensionPixelSize(R.dimen.dynamic_grid_cell_padding_x);

        HotseatMode hotseatMode = PreferenceCacheExtensionsKt.firstCached(preferenceManager2.getHotseatMode());
        boolean isQsbEnable = hotseatMode.getLayoutResourceId() != R.layout.empty_view;

        numShownHotseatIcons = displayOptionSpec.numShownHotseatIcons;
        numHotseatRows = Math.max(1, Math.min(2, PreferenceCacheExtensionsKt.firstCached(preferenceManager2.getHotseatRows())));
        numHotseatPages = Math.max(1, Math.min(5, PreferenceCacheExtensionsKt.firstCached(preferenceManager2.getDockPages())));
        mHotseatColumnSpan = inv.numColumns;

        numShownAllAppsColumns = displayOptionSpec.numAllAppsColumns;
        numShownAllAppsRows = Math.max(1, inv.numAllAppsRows > 0 ? inv.numAllAppsRows : inv.numRows);

        int hotseatBarBottomSpace = pxFromDp(inv.hotseatBarBottomSpace[mTypeIndex], mMetrics);
        int minQsbMargin = res.getDimensionPixelSize(R.dimen.min_qsb_margin);

        if (mIsResponsiveGrid) {
            float responsiveAspectRatio = (float) mDeviceProperties.getWidthPx() / mDeviceProperties.getHeightPx();
            HotseatSpecsProvider hotseatSpecsProvider =
                    HotseatSpecsProvider.create(new ResourceHelper(context,
                            displayOptionSpec.hotseatSpecsId));
            mResponsiveHotseatSpec =
                    isVerticalBarLayout() ? hotseatSpecsProvider.getCalculatedSpec(
                            responsiveAspectRatio, DimensionType.WIDTH, mDeviceProperties.getWidthPx())
                            : hotseatSpecsProvider.getCalculatedSpec(responsiveAspectRatio,
                                    DimensionType.HEIGHT, mDeviceProperties.getHeightPx());
            hotseatQsbSpace = mResponsiveHotseatSpec.getHotseatQsbSpace();
            hotseatBarBottomSpace =
                    isVerticalBarLayout() ? 0 : mResponsiveHotseatSpec.getEdgePadding();

            ResponsiveCellSpecsProvider workspaceCellSpecs = ResponsiveCellSpecsProvider.create(
                    new ResourceHelper(context, displayOptionSpec.workspaceCellSpecsId));
            mResponsiveWorkspaceCellSpec = workspaceCellSpecs.getCalculatedSpec(
                    responsiveAspectRatio, mDeviceProperties.getHeightPx());
        } else {
            hotseatQsbSpace = pxFromDp(inv.hotseatQsbSpace[mTypeIndex], mMetrics);
            hotseatBarBottomSpace = pxFromDp(inv.hotseatBarBottomSpace[mTypeIndex], mMetrics);
        }

        if (!isQsbEnable) {
            hotseatBarBottomSpace = 0;
            hotseatQsbSpace = 0;
        }

        hotseatProfile = HotseatProfile.Factory.createHotseatProfile(
                getDeviceProperties(),
                res,
                inv,
                isTaskbarPresent,
                shouldApplyWidePortraitDimens,
                isVerticalBarLayout(),
                mResponsiveHotseatSpec,
                workspacePageIndicatorHeight,
                hotseatMode
        );

        // Whether QSB might be inline in appropriate orientation (e.g. landscape).
        isQsbInline = isQsbInline(
                inv,
                hotseatProfile,
                mDeviceProperties,
                mIsScalableGrid
        );

        if (!isVerticalBarLayout()) {
            // Have a little space between the inset and the QSB
            if (!isQsbEnable && mInsets.bottom + minQsbMargin > hotseatBarBottomSpace) {
                int availableSpace = hotseatQsbSpace - (mInsets.bottom - hotseatBarBottomSpace);

                // Only change the spaces if there is space
                if (availableSpace > 0) {
                    // Make sure there is enough space between hotseat/QSB and QSB/navBar
                    if (availableSpace < minQsbMargin * 2) {
                        minQsbMargin = availableSpace / 2;
                        hotseatQsbSpace = minQsbMargin;
                    } else {
                        hotseatQsbSpace -= minQsbMargin;
                    }
                }
                hotseatBarBottomSpacePx = mInsets.bottom + minQsbMargin;

            } else {
                hotseatBarBottomSpacePx = hotseatBarBottomSpace;
            }
        }

        mHotseatQsbSpaceBase = hotseatQsbSpace;

        if (mIsResponsiveGrid) {
            updateHotseatSizes(getResponsiveIconSizePx());
        } else {
            updateHotseatSizes(pxFromDp(inv.iconSize[mTypeIndex], mMetrics));
        }

        mBubbleBarSpaceThresholdPx =
                res.getDimensionPixelSize(R.dimen.bubblebar_hotseat_adjustment_threshold);

        int allAppsTopPadding = mInsets.top;

        // Needs to be calculated after hotseatBarSizePx is correct,
        // for the available height to be correct
        if (mIsResponsiveGrid) {
            int availableResponsiveWidth =
                    mDeviceProperties.getAvailableWidthPx() - (isVerticalBarLayout() ? hotseatBarSizePx : 0);
            int numWorkspaceColumns = getPanelCount() * inv.numColumns;
            // don't use availableHeightPx because it subtracts mInsets.bottom
            int availableResponsiveHeight = mDeviceProperties.getHeightPx() - mInsets.top
                    - (isVerticalBarLayout() ? 0 : hotseatBarSizePx);
            float responsiveAspectRatio = (float) mDeviceProperties.getWidthPx() / mDeviceProperties.getHeightPx();

            ResponsiveSpecsProvider workspaceSpecs = ResponsiveSpecsProvider.create(
                    new ResourceHelper(context, displayOptionSpec.workspaceSpecsId),
                    ResponsiveSpecType.Workspace);
            mResponsiveWorkspaceWidthSpec = workspaceSpecs.getCalculatedSpec(responsiveAspectRatio,
                    DimensionType.WIDTH, numWorkspaceColumns, availableResponsiveWidth);
            mResponsiveWorkspaceHeightSpec = workspaceSpecs.getCalculatedSpec(responsiveAspectRatio,
                    DimensionType.HEIGHT, inv.numRows, availableResponsiveHeight);

            ResponsiveSpecsProvider allAppsSpecs = ResponsiveSpecsProvider.create(
                    new ResourceHelper(context, displayOptionSpec.allAppsSpecsId),
                    ResponsiveSpecType.AllApps);
            mResponsiveAllAppsWidthSpec = allAppsSpecs.getCalculatedSpec(responsiveAspectRatio,
                    DimensionType.WIDTH, numShownAllAppsColumns, mDeviceProperties.getAvailableWidthPx(),
                    mResponsiveWorkspaceWidthSpec);
            if (inv.appListAlignedWithWorkspaceRow >= 0) {
                allAppsTopPadding += mResponsiveWorkspaceHeightSpec.getStartPaddingPx()
                       + inv.appListAlignedWithWorkspaceRow
                               * (mResponsiveWorkspaceHeightSpec.getCellSizePx()
                                       + mResponsiveWorkspaceHeightSpec.getGutterPx());
            }
            mResponsiveAllAppsHeightSpec = allAppsSpecs.getCalculatedSpec(responsiveAspectRatio,
                    DimensionType.HEIGHT, inv.numAllAppsRowsForCellHeightCalculation,
                    mDeviceProperties.getHeightPx() - allAppsTopPadding, mResponsiveWorkspaceHeightSpec);

            ResponsiveSpecsProvider folderSpecs = ResponsiveSpecsProvider.create(
                    new ResourceHelper(context, displayOptionSpec.folderSpecsId),
                    ResponsiveSpecType.Folder);
            mResponsiveFolderWidthSpec = folderSpecs.getCalculatedSpec(responsiveAspectRatio,
                    DimensionType.WIDTH, numFolderColumns,
                    mResponsiveWorkspaceWidthSpec.getAvailableSpace(),
                    mResponsiveWorkspaceWidthSpec);
            mResponsiveFolderHeightSpec = folderSpecs.getCalculatedSpec(responsiveAspectRatio,
                    DimensionType.HEIGHT, numFolderRows,
                    mResponsiveWorkspaceHeightSpec.getAvailableSpace(),
                    mResponsiveWorkspaceHeightSpec);

            ResponsiveCellSpecsProvider allAppsCellSpecs = ResponsiveCellSpecsProvider.create(
                    new ResourceHelper(context, displayOptionSpec.allAppsCellSpecsId));
            mResponsiveAllAppsCellSpec = allAppsCellSpecs.getCalculatedSpec(
                    responsiveAspectRatio,
                    mResponsiveAllAppsHeightSpec.getAvailableSpace(),
                    mResponsiveWorkspaceCellSpec);
        }

        desiredWorkspaceHorizontalMarginPx = getHorizontalMarginPx(inv, res);
        // Lawnchair: scale the horizontal workspace margin at the source so the cell layout
        // width calculation uses the scaled value too. Otherwise cells keep their original
        // width and get centered, leaving a visible side gap even at factor 0.
        desiredWorkspaceHorizontalMarginPx =
                Math.round(desiredWorkspaceHorizontalMarginPx * workspacePaddingHorizontalFactor);
        desiredWorkspaceHorizontalMarginOriginalPx = desiredWorkspaceHorizontalMarginPx;

        splitPlaceholderInset = res.getDimensionPixelSize(R.dimen.split_placeholder_inset);
        // We need to use the full window bounds for split determination because on near-square
        // devices, the available bounds (bounds minus insets) may actually be in landscape while
        // actually portrait
        int leftRightSplitPortraitResId = Resources.getSystem().getIdentifier(
                "config_leftRightSplitInPortrait", "bool", "android");
        boolean allowLeftRightSplitInPortrait =
                    leftRightSplitPortraitResId > 0
                    && res.getBoolean(leftRightSplitPortraitResId);
        if (allowLeftRightSplitInPortrait && mDeviceProperties.isTablet()) {
            isLeftRightSplit = !mDeviceProperties.isLandscape();
        } else {
            isLeftRightSplit = mDeviceProperties.isLandscape();
        }

        // Calculate all of the remaining variables.
        extraSpace = updateAvailableDimensions(context);

        calculateAndSetWorkspaceVerticalPadding(context, inv, extraSpace);

        int cellLayoutPadding =
                mDeviceProperties.isTwoPanels() ? cellLayoutBorderSpacePx.x / 2 : res.getDimensionPixelSize(
                        R.dimen.cell_layout_padding);
        cellLayoutPaddingPx = new Rect(cellLayoutPadding, cellLayoutPadding, cellLayoutPadding,
                cellLayoutPadding);
        updateWorkspacePadding();

        // Folder scaling requires correct workspace paddings
        updateAvailableFolderCellDimensions(res);

        // Hotseat and QSB width depends on updated cellSize and workspace padding
        recalculateHotseatWidthAndBorderSpace();

        if (mIsResponsiveGrid && isVerticalBarLayout()) {
            hotseatBorderSpace = cellLayoutBorderSpacePx.y;
        }


        if (shouldShowAllAppsOnSheet()) {
            allAppsPadding.top = allAppsTopPadding;
            allAppsShiftRange = mDeviceProperties.getHeightPx() - allAppsTopPadding + mInsets.top;
        } else {
            allAppsPadding.top = 0;
            allAppsShiftRange =
                    res.getDimensionPixelSize(R.dimen.all_apps_starting_vertical_translate);
        }
        // Lawnchair: extra user-configurable app drawer top padding. The factor is additive
        // and slider-ranged 100%-200% (default 100%), so subtract 1f to keep 100% as no change.
        allAppsPadding.top += Math.round(iconSizePx * (drawerPaddingTopFactor - 1f));
        allAppsOpenDuration = res.getInteger(R.integer.config_allAppsOpenDuration);
        allAppsCloseDuration = res.getInteger(R.integer.config_allAppsCloseDuration);

        flingToDeleteThresholdVelocity = res.getDimensionPixelSize(
                R.dimen.drag_flingToDeleteMinVelocity);

        mViewScaleProvider = viewScaleProvider;

        dimensionOverrideProvider.accept(this);

        mThemeManager = themeManager;

        // Check if notification dots should show the notification count
        boolean showNotificationCount = PreferenceCacheExtensionsKt
                .firstCached(preferenceManager2.getShowNotificationCount());

        // Load the default font to use on notification dots
        Typeface typeface = null;
        if (showNotificationCount) {
            typeface = ResourcesCompat.getFont(context, R.font.googlesansflex_variable);
        }

        boolean isDark = Utilities.isDarkTheme(context);

        // Load dot color
        ColorOption dotColorOption = PreferenceCacheExtensionsKt.firstCached(preferenceManager2.getNotificationDotColor());
        int dotColor = dotColorOption.getColorPreferenceEntry().getLightColor().invoke(context);
        if (dotColor == 0) {
            dotColor = ColorTokens.DotColor.resolveColor(context, isDark);
        }

        // Load counter color
        ColorOption counterColorOption = PreferenceCacheExtensionsKt
                .firstCached(preferenceManager2.getNotificationDotTextColor());
        int countColor = counterColorOption.getColorPreferenceEntry().getLightColor().invoke(context);
        if (countColor == 0) {
            countColor = ColorTokens.DotTextColor.resolveColor(context, isDark);
        }

        mDotShowCount = showNotificationCount;
        mDotColor = dotColor;
        mDotCountColor = countColor;

        // This is done last, after iconSizePx is calculated above.
        mDotRendererWorkSpace = createDotRenderer(themeManager, iconSizePx, dotRendererCache, showNotificationCount, typeface, dotColor, countColor);
        mDotRendererAllApps = createDotRenderer(themeManager,
                getAllAppsProfile().getIconSizePx(), dotRendererCache, showNotificationCount, typeface, dotColor, countColor);
    }

    /**
     * Rebuilds notification dot renderers if the resolved dot/text colors or count visibility
     * changed (for example after switching color style, color spec, accent color, or theme).
     *
     * @return {@code true} if the renderers were recreated.
     */
    public boolean refreshDotRenderers(Context context) {
        if (preferenceManager2 == null || mThemeManager == null) {
            return false;
        }
        boolean showNotificationCount = PreferenceCacheExtensionsKt
                .firstCached(preferenceManager2.getShowNotificationCount());
        boolean isDark = Utilities.isDarkTheme(context);

        ColorOption dotColorOption = PreferenceCacheExtensionsKt
                .firstCached(preferenceManager2.getNotificationDotColor());
        int dotColor = dotColorOption.getColorPreferenceEntry().getLightColor().invoke(context);
        if (dotColor == 0) {
            dotColor = ColorTokens.DotColor.resolveColor(context, isDark);
        }

        ColorOption counterColorOption = PreferenceCacheExtensionsKt
                .firstCached(preferenceManager2.getNotificationDotTextColor());
        int countColor = counterColorOption.getColorPreferenceEntry().getLightColor().invoke(context);
        if (countColor == 0) {
            countColor = ColorTokens.DotTextColor.resolveColor(context, isDark);
        }

        if (mDotRendererWorkSpace != null
                && mDotRendererAllApps != null
                && mDotShowCount == showNotificationCount
                && mDotColor == dotColor
                && mDotCountColor == countColor) {
            return false;
        }

        Typeface typeface = showNotificationCount
                ? ResourcesCompat.getFont(context, R.font.googlesansflex_variable)
                : null;
        mDotShowCount = showNotificationCount;
        mDotColor = dotColor;
        mDotCountColor = countColor;

        SparseArray<DotRenderer> freshCache = new SparseArray<>();
        mDotRendererWorkSpace = createDotRenderer(
                mThemeManager, iconSizePx, freshCache, showNotificationCount, typeface, dotColor, countColor);
        mDotRendererAllApps = createDotRenderer(
                mThemeManager, getAllAppsProfile().getIconSizePx(), freshCache,
                showNotificationCount, typeface, dotColor, countColor);
        return true;
    }

    public DeviceProperties getDeviceProperties() {
        return mDeviceProperties;
    }

    public OverviewProfile getOverviewProfile() {
        return overviewProfile;
    }

    public HotseatProfile getHotseatProfile() {
        return hotseatProfile;
    }

    /**
     * Takes care of the logic that determines if we show a the QSB inline or not.
     */
    private boolean isQsbInline(
            InvariantDeviceProfile inv,
            HotseatProfile hotseatProfile,
            DeviceProperties deviceProperties,
            boolean isScalableGrid
    ) {
        // For foldable (two panel), we inline the qsb if we have the screen open and we are in
        // either Landscape or Portrait. This cal also be disabled in the device_profile.xml
        boolean twoPanelCanInline = inv.inlineQsb[INDEX_TWO_PANEL_PORTRAIT]
                || inv.inlineQsb[INDEX_TWO_PANEL_LANDSCAPE];

        // In tablets we inline in both orientations but only if we have enough space in the QSB
        boolean tabletInlineQsb = inv.inlineQsb[INDEX_DEFAULT] || inv.inlineQsb[INDEX_LANDSCAPE];
        boolean canQsbInline = deviceProperties.isTwoPanels() ? twoPanelCanInline : tabletInlineQsb;
        canQsbInline = canQsbInline && hotseatProfile.getQsbHeight() > 0;

        return (isScalableGrid && inv.inlineQsb[mTypeIndex] && canQsbInline)
                || inv.isFixedLandscape;
    }

    private static DotRenderer createDotRenderer(
            @NonNull ThemeManager themeManager, int size, @NonNull SparseArray<DotRenderer> cache) {
        DotRenderer renderer = cache.get(size);
        if (renderer == null) {
            renderer = new DotRenderer(
                    size,
                    themeManager.getIconShape().getPath(DEFAULT_DOT_SIZE),
                    DEFAULT_DOT_SIZE);
            cache.put(size, renderer);
        }
        return renderer;
    }

    // Lawnchair
    private static DotRenderer createDotRenderer(
        @NonNull ThemeManager themeManager, int size, @NonNull SparseArray<DotRenderer> cache, boolean showNotificationCount, Typeface typeface, int dotColor, int countColor) {
        DotRenderer renderer = cache.get(size);

        if (renderer == null) {
            renderer = new DotRenderer(
                size,
                themeManager.getIconShape().getPath(DEFAULT_DOT_SIZE),
                DEFAULT_DOT_SIZE,
                showNotificationCount,
                typeface,
                dotColor,
                countColor);
            cache.put(size, renderer);
        }
        return renderer;
    }

    /**
     * Return maximum of all apps row count displayed on screen. Note that 1) Partially displayed
     * row is counted as 1 row, and 2) we don't exclude the space of floating search bar. This
     * method is used for calculating number of {@link BubbleTextView} we need to pre-inflate. Thus
     * reasonable over estimation is fine.
     */
    public int getMaxAllAppsRowCount() {
        return (int) (Math.ceil((mDeviceProperties.getAvailableHeightPx() - allAppsPadding.top)
                / (float) getAllAppsProfile().getCellHeightPx()));
    }

    /**
     * QSB width is always calculated because when in 3 button nav the width doesn't follow the
     * width of the hotseat.
     */
    private int calculateQsbWidth(int hotseatBorderSpace) {
        int iconExtraSpacePx = iconSizePx - getIconVisibleSizePx(iconSizePx);
        if (isQsbInline) {
            int columns = getPanelCount() * inv.numColumns;
            return getIconToIconWidthForColumns(columns)
                    - iconSizePx * numShownHotseatIcons
                    - hotseatBorderSpace * numShownHotseatIcons
                    - iconExtraSpacePx;
        } else {
            return getIconToIconWidthForColumns(mHotseatColumnSpan) - iconExtraSpacePx;
        }
    }

    private int getIconToIconWidthForColumns(int columns) {
        return columns * getCellSize().x
                + (columns - 1) * cellLayoutBorderSpacePx.x
                - getCellHorizontalSpace();
    }

    private int getHorizontalMarginPx(InvariantDeviceProfile idp, Resources res) {
        if (mIsResponsiveGrid) {
            return Math.max(0, mResponsiveWorkspaceWidthSpec.getStartPaddingPx());
        }

        if (isVerticalBarLayout()) {
            return 0;
        }

        return mIsScalableGrid
                ? pxFromDp(idp.horizontalMargin[mTypeIndex], mMetrics)
                : res.getDimensionPixelSize(R.dimen.dynamic_grid_left_right_margin);
    }

    private void calculateAndSetWorkspaceVerticalPadding(Context context,
            InvariantDeviceProfile inv,
            int extraSpace) {
        if (mIsResponsiveGrid) {
            workspaceTopPadding = mResponsiveWorkspaceHeightSpec.getStartPaddingPx();
            workspaceBottomPadding = mResponsiveWorkspaceHeightSpec.getEndPaddingPx();
        } else if (mIsScalableGrid && inv.devicePaddingId != INVALID_RESOURCE_HANDLE) {
            // Paddings were created assuming no scaling, so we first unscale the extra space.
            int unscaledExtraSpace = (int) (extraSpace / cellScaleToFit);
            DevicePaddings devicePaddings = new DevicePaddings(context, inv.devicePaddingId);
            DevicePadding padding = devicePaddings.getDevicePadding(unscaledExtraSpace);
            maxEmptySpace = padding.getMaxEmptySpacePx();

            int paddingWorkspaceTop = padding.getWorkspaceTopPadding(unscaledExtraSpace);
            int paddingWorkspaceBottom = padding.getWorkspaceBottomPadding(unscaledExtraSpace);

            workspaceTopPadding = Math.round(paddingWorkspaceTop * cellScaleToFit);
            workspaceBottomPadding = Math.round(paddingWorkspaceBottom * cellScaleToFit);
        }
    }

    /** Updates hotseatCellHeightPx and hotseatBarSizePx */
    private void updateHotseatSizes(int hotseatIconSizePx) {
        boolean isLabelInDock = !isVerticalBarLayout()
                && PreferenceCacheExtensionsKt.firstCached(preferenceManager2.getEnableLabelInDock());
        // Lawnchair: maxHotseatTextLineCount mirrors maxIconTextLineCount but for the dock —
        // see getHotseatIconTextLineCount() above. Only set to 2 when labels are shown in the
        // dock at all, since that's the only case any extra height is budgeted for below;
        // otherwise this stays 1 so "room reserved" and "should we wrap" (read back by
        // BubbleTextView.shouldUseTwoLine()) remain in sync.
        maxHotseatTextLineCount = isLabelInDock ? getHotseatIconTextLineCount(1) : 1;
        // Lawnchair: was Utilities.calculateTextHeight(iconTextSizePx) — generalized to the
        // same line-count + margin aware helper the home-screen two-line feature uses, so the
        // dock can budget for 2 lines too when twoLineDock is enabled. For
        // maxHotseatTextLineCount == 1 (the default, and whenever twoLineDock is off) this is
        // mathematically identical to the original single-line formula (extraLines == 0, so
        // marginPx == 0 and the result reduces to perLineTextHeight * 1), so existing
        // single-line dock behaviour — including with isLabelInDock on its own — is completely
        // unaffected.
        int iconTextHeight = getHomeIconTextHeightPx(maxHotseatTextLineCount);
        HotseatMode hotseatMode = PreferenceCacheExtensionsKt.firstCached(preferenceManager2.getHotseatMode());
        boolean isQsbEnable = hotseatMode.getLayoutResourceId() != R.layout.empty_view;
        // Ensure there is enough space for folder icons and vertical centering in dock cells.
        hotseatCellHeightPx = app.lawnchair.util.DockCellSize.calculate(
                hotseatIconSizePx, iconTextHeight, isLabelInDock, pxFromDp(48, mMetrics));
        hotseatQsbSpace = mHotseatQsbSpaceBase;
        hotseatQsbSpace += isQsbEnable && isLabelInDock ? (iconTextHeight / 2) : 0;
        
        int space = Math.abs(hotseatCellHeightPx / 2) - 16;

        hotseatBarBottomSpacePx *= PreferenceCacheExtensionsKt
            .firstCached(preferenceManager2.getHotseatBottomFactor());

        // Extra height needed for additional dock rows
        int extraRowsHeight = (numHotseatRows - 1) * hotseatCellHeightPx;
        int hotseatCellBlock = hotseatCellHeightPx * numHotseatRows;
        int alignedBottomPadding = Math.max(0,
                hotseatBarBottomSpacePx - (Math.max(0, hotseatCellHeightPx - hotseatIconSizePx) / 2));

        if (isVerticalBarLayout()) {
            hotseatBarSizePx = hotseatIconSizePx + getHotseatProfile().getBarEdgePaddingPx()
                    + getHotseatProfile().getBarWorkspaceSpacePx()
                    + space;
        } else if (isQsbInline) {
            hotseatBarSizePx = Math.max(hotseatCellBlock, getHotseatProfile().getQsbVisualHeight())
                    + alignedBottomPadding;
        } else if (isQsbOnTop()) { // LC-Note: isQsbOnTop, this usually is a foldable device, not a tablet
            hotseatBarSizePx = hotseatCellBlock
                    + hotseatQsbSpace
                    + getHotseatProfile().getQsbVisualHeight()
                    + alignedBottomPadding;
        } else {
            hotseatBarSizePx = hotseatIconSizePx
                    + hotseatQsbSpace
                    + getHotseatProfile().getQsbVisualHeight()
                    + hotseatBarBottomSpacePx
                    + space
                    + extraRowsHeight;
        }
        var isHotseatEnabled = PreferenceCacheExtensionsKt.firstCached(preferenceManager2.isHotseatEnabled());
        if (!isHotseatEnabled) {
            hotseatBarSizePx = 0;
        }
    }

    /**
     * Calculates the width of the hotseat, changing spaces between the icons and removing icons if
     * necessary.
     */
    public void recalculateHotseatWidthAndBorderSpace() {
        if (!mIsScalableGrid) return;

        updateHotseatWidthAndBorderSpace(inv.numColumns);
        int numWorkspaceColumns = getPanelCount() * inv.numColumns;
        if (mDeviceProperties.isTwoPanels()) {
            updateHotseatWidthAndBorderSpace(numShownHotseatIcons);
            // If hotseat doesn't fit with current width, increase column span to fit by multiple
            // of 2.
            while (hotseatBorderSpace < getHotseatProfile().getMinIconSpacePx()
                    && mHotseatColumnSpan < numWorkspaceColumns) {
                updateHotseatWidthAndBorderSpace(mHotseatColumnSpan + 2);
            }
        }
        if (isQsbInline) {
            // If QSB is inline, reduce column span until it fits.
            int maxHotseatWidthAllowedPx = getIconToIconWidthForColumns(numWorkspaceColumns);
            int minHotseatWidthRequiredPx =
                    getHotseatProfile().getMinQsbWidthPx() + hotseatBorderSpace + mHotseatWidthPx;
            while (minHotseatWidthRequiredPx > maxHotseatWidthAllowedPx
                    && mHotseatColumnSpan > 1) {
                updateHotseatWidthAndBorderSpace(mHotseatColumnSpan - 1);
                minHotseatWidthRequiredPx = getHotseatProfile().getMinQsbWidthPx()
                        + hotseatBorderSpace + mHotseatWidthPx;
            }
        }
        hotseatQsbWidth = calculateQsbWidth(hotseatBorderSpace);

        // Spaces should be correct when the nav buttons are not inline
        if (!getHotseatProfile().getAreNavButtonsInline()) {
            return;
        }

        // The side space with inline buttons should be what is defined in InvariantDeviceProfile
        int sideSpacePx = getHotseatProfile().getInlineNavButtonsEndSpacingPx();
        int maxHotseatWidthPx = mDeviceProperties.getAvailableWidthPx() - sideSpacePx
                - getHotseatProfile().getBarEndOffset();
        int maxHotseatIconsWidthPx = maxHotseatWidthPx - (isQsbInline ? hotseatQsbWidth : 0);
        hotseatBorderSpace = calculateHotseatBorderSpace(maxHotseatIconsWidthPx,
                (isQsbInline ? 1 : 0) + /* border between nav buttons and first icon */ 1);

        if (hotseatBorderSpace >= getHotseatProfile().getMinIconSpacePx()) {
            return;
        }

        // Border space can't be less than the minimum
        hotseatBorderSpace = getHotseatProfile().getMinIconSpacePx();
        int requiredWidth = getHotseatRequiredWidth();

        // If there is an inline qsb, change its size
        if (isQsbInline) {
            hotseatQsbWidth -= requiredWidth - maxHotseatWidthPx;
            if (hotseatQsbWidth >= getHotseatProfile().getMinQsbWidthPx()) {
                return;
            }

            // QSB can't be less than the minimum
            hotseatQsbWidth = getHotseatProfile().getMinQsbWidthPx();
        }

        maxHotseatIconsWidthPx = maxHotseatWidthPx - (isQsbInline ? hotseatQsbWidth : 0);

        // If it still doesn't fit, start removing icons
        do {
            numShownHotseatIcons--;
            hotseatBorderSpace = calculateHotseatBorderSpace(maxHotseatIconsWidthPx,
                    (isQsbInline ? 1 : 0) + /* border between nav buttons and first icon */ 1);
        } while (
                hotseatBorderSpace < getHotseatProfile().getMinIconSpacePx()
                        && numShownHotseatIcons > 1);
    }

    private void updateHotseatWidthAndBorderSpace(int columns) {
        mHotseatColumnSpan = columns;
        mHotseatWidthPx = getIconToIconWidthForColumns(mHotseatColumnSpan);
        hotseatBorderSpace = calculateHotseatBorderSpace(mHotseatWidthPx, /* numExtraBorder= */ 0);
    }

    private Point getCellLayoutBorderSpace(InvariantDeviceProfile idp) {
        return getCellLayoutBorderSpace(idp, 1f);
    }

    private Point getCellLayoutBorderSpace(InvariantDeviceProfile idp, float scale) {
        int horizontalSpacePx = 0;
        int verticalSpacePx = 0;

        if (mIsResponsiveGrid) {
            horizontalSpacePx = mResponsiveWorkspaceWidthSpec.getGutterPx();
            verticalSpacePx = mResponsiveWorkspaceHeightSpec.getGutterPx();
        } else if (mIsScalableGrid) {
            horizontalSpacePx = pxFromDp(idp.borderSpaces[mTypeIndex].x, mMetrics, scale);
            verticalSpacePx = pxFromDp(idp.borderSpaces[mTypeIndex].y, mMetrics, scale);
        }

        return new Point(horizontalSpacePx, verticalSpacePx);
    }

    public Info getDisplayInfo() {
        return mInfo;
    }

    @VisibleForTesting
    public int getHotseatColumnSpan() {
        return mHotseatColumnSpan;
    }

    @VisibleForTesting
    public int getHotseatWidthPx() {
        return mHotseatWidthPx;
    }

    public Builder toBuilder(Context context) {
        WindowBounds bounds = new WindowBounds(
                mDeviceProperties.getWidthPx(),
                mDeviceProperties.getHeightPx(),
                mDeviceProperties.getAvailableWidthPx(),
                mDeviceProperties.getAvailableHeightPx(),
                mDeviceProperties.getRotationHint()
        );
        bounds.bounds.offsetTo(mDeviceProperties.getWindowX(), mDeviceProperties.getWindowY());
        bounds.insets.set(mInsets);

        refreshDotRenderers(context);
        SparseArray<DotRenderer> dotRendererCache = new SparseArray<>();
        dotRendererCache.put(iconSizePx, mDotRendererWorkSpace);
        dotRendererCache.put(getAllAppsProfile().getIconSizePx(), mDotRendererAllApps);

        return inv.newDPBuilder(context, mInfo)
                .setWindowBounds(bounds)
                .setIsMultiDisplay(mDeviceProperties.isMultiDisplay())
                .setMultiWindowMode(mDeviceProperties.isMultiWindowMode())
                .setDotRendererCache(dotRendererCache)
                .setGestureMode(mDeviceProperties.isGestureMode())
                .setDisplayOptionSpec(mDisplayOptionSpec);
    }

    public DeviceProfile copy(Context context) {
        return toBuilder(context).build();
    }

    /**
     * TODO: Move this to the builder as part of setMultiWindowMode
     */
    public DeviceProfile getMultiWindowProfile(Context context, WindowBounds windowBounds) {
        DeviceProfile profile = toBuilder(context)
                .setWindowBounds(windowBounds)
                .setMultiWindowMode(true)
                .build();

        // We use these scales to measure and layout the widgets using their full invariant profile
        // sizes and then draw them scaled and centered to fit in their multi-window mode cellspans.
        float appWidgetScaleX = (float) profile.getCellSize().x / getCellSize().x;
        float appWidgetScaleY = (float) profile.getCellSize().y / getCellSize().y;
        if (appWidgetScaleX != 1 || appWidgetScaleY != 1) {
            final PointF p = new PointF(appWidgetScaleX, appWidgetScaleY);
            profile = profile.toBuilder(context)
                    .setViewScaleProvider(i -> p)
                    .build();
        }

        profile.hideWorkspaceLabelsIfNotEnoughSpace();

        return profile;
    }

    /**
     * Checks if there is enough space for labels on the workspace.
     * If there is not, labels on the Workspace are hidden.
     * It is important to call this method after the All Apps variables have been set.
     */
    private void hideWorkspaceLabelsIfNotEnoughSpace() {
        float iconTextHeight = Utilities.calculateTextHeight(iconTextSizePx);
        float workspaceCellPaddingY = getCellSize().y - iconSizePx - iconDrawablePaddingPx
                - iconTextHeight;

        // We want enough space so that the text is closer to its corresponding icon.
        if (workspaceCellPaddingY < iconTextHeight) {
            iconTextSizePx = 0;
            iconDrawablePaddingPx = 0;
            cellHeightPx = getIconSizeWithOverlap(iconSizePx);
            maxIconTextLineCount = 0;
            // TODO(420933882) Group all modifications of AllAppsProfile in one place
            mAllAppsProfile = AllAppsProfile.Factory.autoResizeAllAppsCells(getAllAppsProfile());
        }
    }

    /**
     * Returns the amount of extra (or unused) vertical space.
     */
    private int updateAvailableDimensions(Context context) {
        // Lawnchair: In phone landscape (isVerticalBarLayout), workspace icons use Samsung-style
        // side-by-side horizontal layout centered via Gravity.CENTER_VERTICAL rather than vertical
        // stack top-padding.
        iconCenterVertically = false;

        if (mIsResponsiveGrid) {
            iconSizePx = getResponsiveIconSizePx();
            iconTextSizePx = (int) (mResponsiveWorkspaceCellSpec.getIconTextSize()
                    * mTextFactors.getIconTextSizeFactor());
            mIconDrawablePaddingOriginalPx = mResponsiveWorkspaceCellSpec.getIconDrawablePadding();
            maxIconTextLineCount = mResponsiveWorkspaceCellSpec.getIconTextMaxLineCount();
            updateIconSize(1f, context);
            updateWorkspacePadding();
            return 0;
        }

        if (isVerticalBarLayout()) {
            updateWorkspacePadding();
            updateIconSize(1f, context);
            updateWorkspacePadding();
            return 0;
        }

        float invIconSizeDp = inv.iconSize[mTypeIndex];
        float invIconTextSizeSp = inv.iconTextSize[mTypeIndex];
        iconSizePx = Math.max(1, pxFromDp(invIconSizeDp, mMetrics));
        iconTextSizePx = (int) (pxFromSp(invIconTextSizeSp, mMetrics)
                * mTextFactors.getIconTextSizeFactor());

        updateIconSize(1f, context);
        updateWorkspacePadding();

        // Check to see if the icons fit within the available height.
        float usedHeight = getCellLayoutHeightSpecification();
        final int maxHeight = getCellLayoutHeight();
        float extraHeight = Math.max(0, maxHeight - usedHeight);
        float scaleY = maxHeight / usedHeight;
        boolean shouldScale = scaleY < 1f;

        float scaleX = 1f;
        if (mIsScalableGrid) {
            // We scale to fit the cellWidth and cellHeight in the available space.
            // The benefit of scalable grids is that we can get consistent aspect ratios between
            // devices.
            float usedWidth =
                    getCellLayoutWidthSpecification() + (desiredWorkspaceHorizontalMarginPx * 2);
            // We do not subtract padding here, as we also scale the workspace padding if needed.
            scaleX = mDeviceProperties.getAvailableWidthPx() / usedWidth;
            shouldScale = true;
        } else {
            // Lawnchair: For legacy (non-scalable, non-responsive) grids, also scale down when
            // icons exceed the actual CellLayout cell width (e.g. dense 8x8 grids or high DPI),
            // preventing leftmost/rightmost icons from overflowing ShortcutAndWidgetContainer
            // and getting clipped on both sides by hardware/alpha layers during transitions.
            int actualCellWidth = getCellSize().x;
            if (actualCellWidth > 0 && iconSizePx > actualCellWidth) {
                scaleX = (float) actualCellWidth / iconSizePx;
                shouldScale = true;
            }
        }

        if (shouldScale) {
            float scale = Math.min(scaleX, scaleY);
            updateIconSize(scale, context);
            extraHeight = Math.max(0, maxHeight - getCellLayoutHeightSpecification());
        }

        return Math.round(extraHeight);
    }

    /**
     * LC-Note: the responsive cell specs' icon size, scaled by Home screen > Icon size like the
     * grids sized from the IDP (whose iconSize DeviceProfileOverrides scales). The specs never see
     * that setting otherwise.
     */
    private int getResponsiveIconSizePx() {
        return Math.max(1, Math.round(mResponsiveWorkspaceCellSpec.getIconSize()
                * PreferenceCacheExtensionsKt.firstCached(preferenceManager2.getHomeIconSizeFactor())));
    }

    private int getCellLayoutHeightSpecification() {
        return (cellHeightPx * inv.numRows) + (cellLayoutBorderSpacePx.y * (inv.numRows - 1))
                + cellLayoutPaddingPx.top + cellLayoutPaddingPx.bottom;
    }

    private int getCellLayoutWidthSpecification() {
        int numColumns = getPanelCount() * inv.numColumns;
        return (cellWidthPx * numColumns) + (cellLayoutBorderSpacePx.x * (numColumns - 1))
                + cellLayoutPaddingPx.left + cellLayoutPaddingPx.right;
    }

    private int getNormalizedIconDrawablePadding(int iconSizePx, int iconDrawablePadding) {
        return Math.max(0, iconDrawablePadding
                - ((iconSizePx - getIconVisibleSizePx(iconSizePx)) / 2));
    }

    private int getNormalizedIconDrawablePadding() {
        return getNormalizedIconDrawablePadding(iconSizePx, mIconDrawablePaddingOriginalPx);
    }

    private int getNormalizedFolderChildDrawablePaddingPx(int textHeight) {
        // TODO(b/235886078): workaround needed because of this bug
        // Icons are 10% larger on XML than their visual size,
        // so remove that extra space to get labels closer to the correct padding
        int drawablePadding = (folderCellHeightPx - folderChildIconSizePx - textHeight) / 3;

        int iconSizeDiff = folderChildIconSizePx - getIconVisibleSizePx(folderChildIconSizePx);
        return Math.max(0, drawablePadding - iconSizeDiff / 2);
    }

    private int getIconSizeWithOverlap(int iconSize) {
        return (int) Math.ceil(iconSize * ICON_OVERLAP_FACTOR);
    }

    /**
     * Lawnchair: returns how many lines a home screen (workspace) icon label is allowed to
     * wrap onto, given {@code baseLineCount} (whatever the grid mode would otherwise use:
     * {@code 1} for the scalable/legacy branches, or the responsive cell spec's own declared
     * max line count for {@code mIsResponsiveGrid}).
     * <p>
     * Returns {@code max(baseLineCount, 2)} when the user has enabled the "two-line home
     * screen labels" preference ({@link PreferenceManager2#getTwoLineHomeScreen()}),
     * {@code baseLineCount} unchanged otherwise — so this can only ever raise the line count,
     * never lower whatever the grid spec already wanted.
     * <p>
     * This is the workspace counterpart to {@code InvariantDeviceProfile.
     * enableTwoLinesInAllApps}, which drives the equivalent App Drawer toggle. It is consumed
     * by {@link #updateIconSize(float, Context)} below in all three grid branches:
     * <ul>
     *   <li>{@code mIsScalableGrid} / plain fallback: {@code cellHeightPx} is grown afterwards
     *       to make room for the extra line.
     *   <li>{@code mIsResponsiveGrid}: the bumped value is fed into {@code CellContentDimensions}
     *       as a starting point; {@code resizeToFitCellHeight()} only ever shrinks it back down
     *       (never grows beyond what's passed in), so two lines are used opportunistically when
     *       the existing (externally computed) responsive row height already has room for them
     *       at full icon/text size, and silently falls back to one line otherwise — the
     *       responsive height-spec math itself is never touched.
     * </ul>
     * {@link com.android.launcher3.BubbleTextView#shouldUseTwoLine()} then reads the resulting
     * {@link #maxIconTextLineCount} back to decide whether to wrap the text, keeping "is there
     * room reserved" and "should we wrap" in sync across all three branches.
     */
    private int getHomeIconTextLineCount(int baseLineCount) {
        boolean twoLine =
                PreferenceCacheExtensionsKt.firstCached(preferenceManager2.getTwoLineHomeScreen());
        return twoLine ? Math.max(baseLineCount, 2) : baseLineCount;
    }

    /**
     * Lawnchair: dock (hotseat) counterpart to {@link #getHomeIconTextLineCount(int)} above.
     * Same shape — returns {@code max(baseLineCount, 2)} when enabled, {@code baseLineCount}
     * unchanged otherwise — but reads the fully separate {@code PreferenceManager2.
     * twoLineDock} preference instead of {@code twoLineHomeScreen}. This is the entire reason
     * dock and home screen two-line labels are independent toggles: they each read their own
     * preference into their own {@link DeviceProfile} field ({@link #maxHotseatTextLineCount}
     * vs {@link #maxIconTextLineCount}), and {@link com.android.launcher3.BubbleTextView#
     * shouldUseTwoLine()} picks which field to read based on whether the bound item is a
     * hotseat item, so flipping one preference never affects the other.
     * <p>
     * Consumed only by {@link #updateHotseatSizes(int)}, which is itself a single method
     * shared by all three grid branches (responsive / scalable / legacy) — unlike the home
     * screen feature, there is no need to special-case multiple branches here.
     */
    private int getHotseatIconTextLineCount(int baseLineCount) {
        boolean twoLine =
                PreferenceCacheExtensionsKt.firstCached(preferenceManager2.getTwoLineDock());
        return twoLine ? Math.max(baseLineCount, 2) : baseLineCount;
    }

    /**
     * Lawnchair: returns the total label height to budget for {@code lineCount} lines of text
     * at the current {@code iconTextSizePx}, including a small safety margin for any line
     * beyond the first.
     * <p>
     * {@code Utilities.calculateTextHeight()} returns a single-line estimate that doesn't
     * always exactly match what a real multi-line {@code StaticLayout} (built by
     * {@link com.android.launcher3.BubbleTextView#modifyTitleToSupportMultiLine}) ends up
     * needing once actual font metrics/line spacing are accounted for. With zero margin, that
     * mismatch can be just large enough to fail the height check there right at a user's full
     * (100%) label-size setting — silently falling back to single-line "…" — while a smaller
     * label size happens to leave enough slack to mask it. This margin removes the dependence
     * on that coincidence. For {@code lineCount == 1} (the default, single-line case) this is
     * mathematically identical to the original {@code calculateTextHeight() * 1} with zero
     * margin, so single-line sizing is completely unaffected.
     */
    private int getHomeIconTextHeightPx(int lineCount) {
        return getHomeIconTextHeightPxForSize(iconTextSizePx, lineCount);
    }

    private int getHomeIconTextHeightPxForSize(int textSizePx, int lineCount) {
        if (textSizePx <= 0 || lineCount <= 0) {
            return 0;
        }
        int perLineTextHeight = Utilities.calculateTextHeight(textSizePx);
        int extraLines = Math.max(0, lineCount - 1);
        // A quarter of one line's height, per extra line, as slack.
        int marginPx = (extraLines * perLineTextHeight) / 4;
        return (perLineTextHeight * lineCount) + marginPx;
    }

    /**
     * Lawnchair: Computes Samsung-style horizontal icon-left / label-right dimensions for a single
     * phone-landscape workspace cell. Establishes a 100% baseline that fits cleanly inside
     * {@code (actualCellWidth x actualCellHeight)} and then applies the user's icon-size and
     * label-size scale factors relative to that baseline.
     */
    private void applyHorizontalLandscapeWorkspaceSizing(
            int actualCellWidth,
            int actualCellHeight,
            int unscaledIconPx,
            int unscaledTextPx,
            int unscaledPaddingPx) {
        int safeCellW = Math.max(1, actualCellWidth);
        int safeCellH = Math.max(1, actualCellHeight);

        float iconFactor = Math.max(0.1f,
                PreferenceCacheExtensionsKt.firstCached(preferenceManager2.getHomeIconSizeFactor()));
        float labelFactor = mTextFactors.getIconTextSizeFactor();
        boolean showLabels = labelFactor > 0f;

        int minGapPx = pxFromDp(4, mMetrics);
        int maxGapPx = pxFromDp(10, mMetrics);
        int gapPx = Math.max(minGapPx, Math.min(unscaledPaddingPx, maxGapPx));
        int cellPadX = pxFromDp(4, mMetrics);
        int usableCellW = Math.max(1, safeCellW - 2 * cellPadX);

        // 1. 100% baseline icon size that fits inside one horizontal landscape cell.
        int maxBaselineIconH = Math.max(1, Math.round(safeCellH * 0.84f));
        int maxBaselineIconW = showLabels
                ? Math.max(1, Math.round(usableCellW * 0.44f))
                : Math.max(1, Math.round(usableCellW * 0.84f));
        int baselineIconPx = Math.max(1,
                Math.min(Math.max(1, unscaledIconPx), Math.min(maxBaselineIconH, maxBaselineIconW)));

        // 2. 100% baseline label size that fits comfortably beside the icon.
        int baselineTextPx = 0;
        if (showLabels) {
            baselineTextPx = Math.max(1, unscaledTextPx);
            int maxBaselineTextH = Math.max(1, Math.round(safeCellH * 0.78f));
            int singleLineH = Utilities.calculateTextHeight(baselineTextPx);
            if (singleLineH > maxBaselineTextH && singleLineH > 0) {
                baselineTextPx = Math.max(1,
                        Math.round(baselineTextPx * ((float) maxBaselineTextH / singleLineH)));
            }
        }

        // 3. Apply user icon/label size factors relative to the fitted 100% baseline.
        int hardMaxIconH = Math.max(1, safeCellH - pxFromDp(2, mMetrics));
        int hardMaxIconW = showLabels
                ? Math.max(1, Math.round(usableCellW * 0.58f))
                : Math.max(1, usableCellW - pxFromDp(2, mMetrics));
        iconSizePx = Math.max(1,
                Math.min(Math.round(baselineIconPx * iconFactor),
                        Math.min(hardMaxIconH, hardMaxIconW)));

        if (!showLabels) {
            iconTextSizePx = 0;
            iconDrawablePaddingPx = 0;
            maxIconTextLineCount = 0;
        } else {
            int scaledTextPx = Math.max(1, Math.round(baselineTextPx * labelFactor));
            int maxLabelHeight = Math.max(1, safeCellH - pxFromDp(2, mMetrics));
            // Lawnchair: Phone landscape side labels have ample horizontal room, so keep them
            // single-line without modifying the user's portrait twoLineHomeScreen preference.
            int desiredLines = 1;
            int oneLineH = Utilities.calculateTextHeight(scaledTextPx);
            if (oneLineH > maxLabelHeight && oneLineH > 0) {
                scaledTextPx = Math.max(1,
                        Math.round(scaledTextPx * ((float) maxLabelHeight / oneLineH)));
            }
            iconTextSizePx = scaledTextPx;
            maxIconTextLineCount = desiredLines;
            iconDrawablePaddingPx = Math.max(minGapPx,
                    getNormalizedIconDrawablePadding(iconSizePx, gapPx));
        }

        cellWidthPx = safeCellW;
        cellHeightPx = safeCellH;
        cellYPaddingPx = showLabels ? 0 : Math.max(0, (safeCellH - iconSizePx) / 2);
        workspaceCellPaddingXPx = cellPadX;
    }

    /**
     * Lawnchair: Computes Samsung-style horizontal icon-left / label-right dimensions for the
     * Horizontal App Drawer in phone landscape using the same fitted 100% baseline + user factor
     * model as the workspace.
     */
    private void applyHorizontalLandscapeAllAppsSizing(Context context) {
        if (mAllAppsProfile == null) {
            return;
        }
        int availW = mDeviceProperties.getAvailableWidthPx()
                - allAppsPadding.left - allAppsPadding.right - allAppsLeftRightMargin * 2;
        if (availW <= 0) {
            availW = mDeviceProperties.getAvailableWidthPx();
        }
        boolean hideSearchBar = PreferenceCacheExtensionsKt.firstCached(
                preferenceManager2.getHideAppDrawerSearchBar());
        boolean searchBarAtBottom = PreferenceCacheExtensionsKt.firstCached(
                preferenceManager2.getAppDrawerSearchBarAtBottom());
        int handleReservePx = (shouldShowAllAppsOnSheet() && (hideSearchBar || searchBarAtBottom))
                ? context.getResources().getDimensionPixelSize(
                        R.dimen.bottom_sheet_handle_area_height)
                : 0;
        int reservedVerticalPx = mInsets.top + mInsets.bottom + handleReservePx
                + context.getResources().getDimensionPixelSize(
                        R.dimen.all_apps_horizontal_page_indicator_height)
                + context.getResources().getDimensionPixelSize(
                        R.dimen.all_apps_horizontal_page_indicator_bottom_margin)
                + (hideSearchBar ? pxFromDp(12, mMetrics) : pxFromDp(64, mMetrics));
        int availH = Math.max(1, mDeviceProperties.getHeightPx() - reservedVerticalPx);

        int cols = Math.max(1, numShownAllAppsColumns);
        int rows = Math.max(1, numShownAllAppsRows);
        int cellW = Math.max(1, availW / cols);
        int maxRowH = Math.max(1, availH / rows);
        float heightFactor = Math.max(0.3f, Math.min(1.5f, getAllAppsCellHeightMultiplier()));
        int cellH = heightFactor < 1f
                ? Math.max(1, Math.min(maxRowH, Math.round(maxRowH * heightFactor)))
                : maxRowH;

        float iconFactor = Math.max(0.1f,
                PreferenceCacheExtensionsKt.firstCached(preferenceManager2.getDrawerIconSizeFactor()));
        boolean showDrawerLabels = PreferenceCacheExtensionsKt.firstCached(
                preferenceManager2.getShowIconLabelsInDrawer());
        float labelFactor = showDrawerLabels
                ? Math.max(0f, PreferenceCacheExtensionsKt.firstCached(
                        preferenceManager2.getDrawerIconLabelSizeFactor()))
                : 0f;
        boolean showLabels = labelFactor > 0f;

        int unscaledIconPx;
        int unscaledTextPx;
        int unscaledPaddingPx;
        if (mIsResponsiveGrid && mResponsiveAllAppsCellSpec != null) {
            unscaledIconPx = mResponsiveAllAppsCellSpec.getIconSize();
            unscaledTextPx = mResponsiveAllAppsCellSpec.getIconTextSize();
            unscaledPaddingPx = mResponsiveAllAppsCellSpec.getIconDrawablePadding();
        } else {
            unscaledIconPx = Math.max(1, Math.round(
                    pxFromDp(inv.allAppsIconSize[InvariantDeviceProfile.INDEX_DEFAULT], mMetrics)
                            / iconFactor));
            float textDivisor = labelFactor > 0f ? labelFactor : 1f;
            unscaledTextPx = Math.max(1, Math.round(
                    pxFromSp(inv.allAppsIconTextSize[InvariantDeviceProfile.INDEX_DEFAULT], mMetrics)
                            / textDivisor));
            unscaledPaddingPx = mIconDrawablePaddingOriginalPx;
        }

        int minGapPx = pxFromDp(4, mMetrics);
        int maxGapPx = pxFromDp(10, mMetrics);
        int gapPx = Math.max(minGapPx, Math.min(unscaledPaddingPx, maxGapPx));
        int cellPadX = context.getResources().getDimensionPixelSize(
                R.dimen.dynamic_grid_cell_padding_x);
        int usableCellW = Math.max(1, cellW - 2 * cellPadX);

        int maxBaselineIconH = Math.max(1, Math.round(cellH * 0.84f));
        int maxBaselineIconW = showLabels
                ? Math.max(1, Math.round(usableCellW * 0.44f))
                : Math.max(1, Math.round(usableCellW * 0.84f));
        int baselineIconPx = Math.max(1,
                Math.min(unscaledIconPx, Math.min(maxBaselineIconH, maxBaselineIconW)));

        int baselineTextPx = 0;
        if (showLabels) {
            baselineTextPx = Math.max(1, unscaledTextPx);
            int maxBaselineTextH = Math.max(1, Math.round(cellH * 0.78f));
            int singleLineH = Utilities.calculateTextHeight(baselineTextPx);
            if (singleLineH > maxBaselineTextH && singleLineH > 0) {
                baselineTextPx = Math.max(1,
                        Math.round(baselineTextPx * ((float) maxBaselineTextH / singleLineH)));
            }
        }

        int hardMaxIconH = Math.max(1, cellH - pxFromDp(2, mMetrics));
        int hardMaxIconW = showLabels
                ? Math.max(1, Math.round(usableCellW * 0.58f))
                : Math.max(1, usableCellW - pxFromDp(2, mMetrics));
        int finalIconPx = Math.max(1,
                Math.min(Math.round(baselineIconPx * iconFactor),
                        Math.min(hardMaxIconH, hardMaxIconW)));

        float finalTextPx;
        int finalPaddingPx;
        int finalMaxLines;
        if (!showLabels) {
            finalTextPx = 0f;
            finalPaddingPx = 0;
            finalMaxLines = 0;
        } else {
            int scaledTextPx = Math.max(1, Math.round(baselineTextPx * labelFactor));
            int maxLabelHeight = Math.max(1, cellH - pxFromDp(2, mMetrics));
            // Lawnchair: Keep App Drawer labels single-line in phone landscape without mutating
            // the user's portrait twoLineAllApps preference.
            int desiredLines = 1;
            int oneLineH = Utilities.calculateTextHeight(scaledTextPx);
            if (oneLineH > maxLabelHeight && oneLineH > 0) {
                scaledTextPx = Math.max(1,
                        Math.round(scaledTextPx * ((float) maxLabelHeight / oneLineH)));
            }
            finalTextPx = scaledTextPx;
            finalMaxLines = desiredLines;
            finalPaddingPx = Math.max(minGapPx,
                    getNormalizedIconDrawablePadding(finalIconPx, gapPx));
        }

        mAllAppsProfile = mAllAppsProfile.copyForHorizontalLayout(
                finalIconPx,
                finalTextPx,
                finalPaddingPx,
                finalMaxLines,
                cellW,
                cellH);
    }

    /**
     * Lawnchair: computes {@link #cellHeightPx} and {@link #iconDrawablePaddingPx} for the
     * legacy (non-scalable, non-responsive) grid branch of {@link #updateIconSize(float,
     * Context)}, for the given label {@code lineCount}, including the two-line padding-floor
     * protection (see the call site). Extracted into its own method so it can be called once
     * for the preferred line count and, if that turns out not to actually fit
     * {@link #getCellSize()}, called again for a clean single-line fallback rather than
     * duplicating this logic inline twice.
     */
    private void applyLegacyCellHeightAndPadding(int lineCount, boolean isVerticalLayout) {
        iconDrawablePaddingPx = (int) (getNormalizedIconDrawablePadding() * iconScale);
        cellHeightPx = getIconSizeWithOverlap(iconSizePx)
                + iconDrawablePaddingPx
                + getHomeIconTextHeightPx(lineCount);
        int cellPaddingY = (getCellSize().y - cellHeightPx) / 2;
        if (iconDrawablePaddingPx > cellPaddingY && !isVerticalLayout
                && !mDeviceProperties.isMultiWindowMode()) {
            // Ensures that the label is closer to its corresponding icon. This is not an issue
            // with vertical bar layout or multi-window mode since the issue is handled
            // separately with their calls to {@link #adjustToHideWorkspaceLabels}.
            // Lawnchair: with two-line home screen labels, cellHeightPx above is already
            // taller by design, which shrinks (or can make negative) cellPaddingY here and
            // would otherwise squeeze iconDrawablePaddingPx towards/below zero — visually the
            // label ends up touching the icon. Keep at least half of the originally computed
            // padding in that case instead of fully honoring cellPaddingY; single-line
            // behaviour (lineCount == 1) is completely unaffected.
            int minIconDrawablePaddingPx = lineCount >= 2 ? iconDrawablePaddingPx / 2 : 0;
            int newIconDrawablePaddingPx = Math.max(minIconDrawablePaddingPx, cellPaddingY);
            cellHeightPx -= (iconDrawablePaddingPx - newIconDrawablePaddingPx);
            iconDrawablePaddingPx = newIconDrawablePaddingPx;
        }
    }

    /**
     * Lawnchair: computes {@link #cellHeightPx}, {@link #iconDrawablePaddingPx},
     * {@link #iconSizePx}, {@link #iconTextSizePx}, {@link #cellYPaddingPx}, and
     * {@code cellLayoutBorderSpacePx.y} for the {@code mIsScalableGrid} branch of
     * {@link #updateIconSize(float, Context)}, for the given label {@code lineCount}.
     * <p>
     * Always restarts from the given {@code baseline*} values (captured right after the
     * line-count-independent width fix in the caller) rather than continuing from whatever
     * the previous call left behind, so this can be called once for the preferred line count
     * and, if that turns out to require shrinking the icon or label below their configured
     * size, called again for a clean single-line fallback that isn't polluted by the failed
     * two-line attempt's mutations (most notably {@code cellLayoutBorderSpacePx.y}, which the
     * "insufficient border space" path below zeroes out).
     */
    private void applyScalableGridCellHeight(int lineCount, int baselineCellHeightPx,
            int baselineIconDrawablePaddingPx, int baselineIconSizePx,
            int baselineIconTextSizePx, int baselineBorderSpaceYPx) {
        cellHeightPx = baselineCellHeightPx;
        iconDrawablePaddingPx = baselineIconDrawablePaddingPx;
        iconSizePx = baselineIconSizePx;
        iconTextSizePx = baselineIconTextSizePx;
        cellLayoutBorderSpacePx.y = baselineBorderSpaceYPx;

        int cellTextAndPaddingHeight = iconDrawablePaddingPx + getHomeIconTextHeightPx(lineCount);
        int cellContentHeight = iconSizePx + cellTextAndPaddingHeight;
        if (cellHeightPx < cellContentHeight) {
            // If cellHeight no longer fit iconSize, reduce borderSpace to make cellHeight
            // bigger.
            int numBorders = inv.numRows - 1;
            int extraHeightRequired = (cellContentHeight - cellHeightPx) * inv.numRows;
            if (cellLayoutBorderSpacePx.y * numBorders >= extraHeightRequired) {
                cellHeightPx = cellContentHeight;
                cellLayoutBorderSpacePx.y -= extraHeightRequired / numBorders;
            } else {
                // If it still doesn't fit, set borderSpace to 0 to recover space.
                cellHeightPx = (cellHeightPx * inv.numRows
                        + cellLayoutBorderSpacePx.y * numBorders) / inv.numRows;
                cellLayoutBorderSpacePx.y = 0;
                // Reduce iconDrawablePaddingPx to make cellContentHeight smaller.
                int cellContentWithoutPadding = cellContentHeight - iconDrawablePaddingPx;
                // Lawnchair: remember the un-squeezed padding so two-line mode can floor the
                // squeeze below at half of it instead of letting it collapse to (or below)
                // zero — otherwise the label ends up visually touching the icon. Single-line
                // behaviour (lineCount == 1) is unaffected, since minIconDrawablePaddingPx is
                // 0 there, matching the original formula.
                int minIconDrawablePaddingPx = lineCount >= 2 ? iconDrawablePaddingPx / 2 : 0;
                if (cellContentWithoutPadding <= cellHeightPx - minIconDrawablePaddingPx) {
                    iconDrawablePaddingPx = Math.max(
                            minIconDrawablePaddingPx, cellContentHeight - cellHeightPx);
                } else {
                    // If it still doesn't fit even with padding floored, drop to the floor
                    // (0 for single-line) and proportionally reduce iconSizePx and
                    // iconTextSizePx to fit. The caller detects this (iconSizePx ends up
                    // smaller than baselineIconSizePx) and falls back to one line instead.
                    iconDrawablePaddingPx = minIconDrawablePaddingPx;
                    float ratio = (cellHeightPx - iconDrawablePaddingPx)
                            / (float) cellContentWithoutPadding;
                    iconSizePx = (int) (iconSizePx * ratio);
                    iconTextSizePx = (int) (iconTextSizePx * ratio);
                }
                cellTextAndPaddingHeight =
                        iconDrawablePaddingPx + getHomeIconTextHeightPx(lineCount);
            }
            cellContentHeight = iconSizePx + cellTextAndPaddingHeight;
        }
        cellYPaddingPx = Math.max(0, cellHeightPx - cellContentHeight) / 2;
    }

    /**
     * Updating the iconSize affects many aspects of the launcher layout, such as: iconSizePx,
     * iconTextSizePx, iconDrawablePaddingPx, cellWidth/Height, allApps* variants,
     * hotseat sizes, workspaceSpringLoadedShrinkFactor, folderIconSizePx, and folderIconOffsetYPx.
     */
    public void updateIconSize(float scale, Context context) {
        // Icon scale should never exceed 1, otherwise pixellation may occur.
        iconScale = Math.min(1f, scale);
        cellScaleToFit = scale;

        // Workspace
        final boolean isVerticalLayout = isVerticalBarLayout();
        cellLayoutBorderSpacePx = getCellLayoutBorderSpace(inv, scale);

        if (mIsResponsiveGrid) {
            cellWidthPx = mResponsiveWorkspaceWidthSpec.getCellSizePx();
            cellHeightPx = mResponsiveWorkspaceHeightSpec.getCellSizePx();
            int availableGridWidth = isVerticalLayout
                    ? mDeviceProperties.getAvailableWidthPx() - hotseatBarSizePx
                            - Math.max(0, mResponsiveWorkspaceWidthSpec.getStartPaddingPx())
                            - Math.max(0, mResponsiveWorkspaceWidthSpec.getEndPaddingPx())
                    : (mDeviceProperties.getAvailableWidthPx()
                            - 2 * Math.max(0, desiredWorkspaceHorizontalMarginPx))
                            / getPanelCount();
            int actualCellWidth = calculateCellWidth(
                    availableGridWidth, cellLayoutBorderSpacePx.x, inv.numColumns);
            if (actualCellWidth > 0 && actualCellWidth < cellWidthPx) {
                cellWidthPx = actualCellWidth;
            }
            if (isVerticalLayout) {
                applyHorizontalLandscapeWorkspaceSizing(
                        cellWidthPx,
                        cellHeightPx,
                        mResponsiveWorkspaceCellSpec.getIconSize(),
                        mResponsiveWorkspaceCellSpec.getIconTextSize(),
                        mResponsiveWorkspaceCellSpec.getIconDrawablePadding());
            } else {
                // Lawnchair: see getHomeIconTextLineCount() — passes the spec's own declared max
                // line count as a floor, bumping it to at least 2 when the user has enabled
                // two-line home screen labels. CellContentDimensions.resizeToFitCellHeight() below
                // can only shrink this back down (never grow it), so it safely self-corrects to 1
                // line if cellHeightPx (computed by the responsive height-spec system, untouched
                // here) doesn't actually have room for 2 at the current icon/text size.
                maxIconTextLineCount =
                        getHomeIconTextLineCount(
                                mResponsiveWorkspaceCellSpec.getIconTextMaxLineCount());

                if (cellWidthPx > 0 && cellWidthPx < iconSizePx) {
                    // get a smaller icon size; clamp to cellWidthPx when denser grids drop below
                    // the minimum icon_size_steps floor (52dp).
                    iconSizePx = Math.min(
                            cellWidthPx, mIconSizeSteps.getIconSmallerThan(cellWidthPx));
                }

                iconDrawablePaddingPx = getNormalizedIconDrawablePadding();

                CellContentDimensions cellContentDimensions = new CellContentDimensions(iconSizePx,
                        iconDrawablePaddingPx,
                        iconTextSizePx,
                        maxIconTextLineCount);
                int cellContentHeight = cellContentDimensions.resizeToFitCellHeight(cellHeightPx,
                        mIconSizeSteps);
                iconSizePx = cellContentDimensions.getIconSizePx();
                iconDrawablePaddingPx = cellContentDimensions.getIconDrawablePaddingPx();
                iconTextSizePx = cellContentDimensions.getIconTextSizePx();
                maxIconTextLineCount = cellContentDimensions.getMaxLineCount();

                cellYPaddingPx = Math.max(0, cellHeightPx - cellContentHeight) / 2;
            }
        } else if (isVerticalLayout) {
            Point actualCellSize = getCellSize();
            float iconFactor = Math.max(0.1f,
                    PreferenceCacheExtensionsKt.firstCached(
                            preferenceManager2.getHomeIconSizeFactor()));
            int unscaledIconPx = Math.max(1, Math.round(
                    pxFromDp(inv.iconSize[InvariantDeviceProfile.INDEX_DEFAULT], mMetrics)
                            / iconFactor));
            int unscaledTextPx = Math.max(1,
                    pxFromSp(inv.iconTextSize[InvariantDeviceProfile.INDEX_DEFAULT], mMetrics));
            applyHorizontalLandscapeWorkspaceSizing(
                    actualCellSize.x,
                    actualCellSize.y,
                    unscaledIconPx,
                    unscaledTextPx,
                    mIconDrawablePaddingOriginalPx);
            if (mIsScalableGrid) {
                desiredWorkspaceHorizontalMarginPx =
                        (int) (desiredWorkspaceHorizontalMarginOriginalPx * scale);
            }
        } else if (mIsScalableGrid) {
            iconDrawablePaddingPx = (int) (getNormalizedIconDrawablePadding() * iconScale);
            cellWidthPx = pxFromDp(inv.minCellSize[mTypeIndex].x, mMetrics, scale);
            int baselineCellHeightPx = pxFromDp(inv.minCellSize[mTypeIndex].y, mMetrics, scale);

            if (cellWidthPx < iconSizePx) {
                // If cellWidth no longer fit iconSize, reduce borderSpace to make cellWidth bigger.
                int numColumns = getPanelCount() * inv.numColumns;
                int numBorders = numColumns - 1;
                int extraWidthRequired = (iconSizePx - cellWidthPx) * numColumns;
                if (cellLayoutBorderSpacePx.x * numBorders >= extraWidthRequired) {
                    cellWidthPx = iconSizePx;
                    cellLayoutBorderSpacePx.x -= extraWidthRequired / numBorders;
                } else {
                    // If it still doesn't fit, set borderSpace to 0 and distribute the space for
                    // cellWidth, and reduce iconSize.
                    cellWidthPx = (cellWidthPx * numColumns
                            + cellLayoutBorderSpacePx.x * numBorders) / numColumns;
                    iconSizePx = Math.min(iconSizePx, cellWidthPx);
                    cellLayoutBorderSpacePx.x = 0;
                }
            }

            // Lawnchair: snapshot state right after the (line-count-independent) width fix
            // above, so the two-line attempt below can be cleanly retried at one line —
            // without being polluted by a failed two-line attempt's icon/text shrinking —
            // if two lines would otherwise require shrinking the icon or label below their
            // configured size.
            int baselineIconDrawablePaddingPx = iconDrawablePaddingPx;
            int baselineIconSizePx = iconSizePx;
            int baselineIconTextSizePx = iconTextSizePx;
            int baselineBorderSpaceYPx = cellLayoutBorderSpacePx.y;

            maxIconTextLineCount = getHomeIconTextLineCount(1);
            applyScalableGridCellHeight(maxIconTextLineCount, baselineCellHeightPx,
                    baselineIconDrawablePaddingPx, baselineIconSizePx, baselineIconTextSizePx,
                    baselineBorderSpaceYPx);
            if (maxIconTextLineCount >= 2 && iconSizePx < baselineIconSizePx) {
                // Two lines would require shrinking the icon (and/or label) below the
                // configured size to fit — fall back cleanly to one line at full size
                // instead, matching the legacy-branch fallback above.
                maxIconTextLineCount = 1;
                applyScalableGridCellHeight(maxIconTextLineCount, baselineCellHeightPx,
                        baselineIconDrawablePaddingPx, baselineIconSizePx,
                        baselineIconTextSizePx, baselineBorderSpaceYPx);
            }

            desiredWorkspaceHorizontalMarginPx =
                    (int) (desiredWorkspaceHorizontalMarginOriginalPx * scale);
        } else {
            // Lawnchair: Apply iconScale to iconSizePx when scaling down so icons fit inside the
            // actual cell width and height on dense grids (e.g. 8x8) and across DPIs.
            iconSizePx = Math.max(1, pxFromDp(inv.iconSize[mTypeIndex], mMetrics, iconScale));
            if (isVerticalLayout && iconScale < 1f) {
                iconTextSizePx = (int) (pxFromSp(inv.iconTextSize[mTypeIndex], mMetrics)
                        * mTextFactors.getIconTextSizeFactor() * iconScale);
            }
            if (scale < 1f) {
                int actualCellWidth = getCellSize().x;
                if (actualCellWidth > 0 && iconSizePx > actualCellWidth) {
                    iconSizePx = actualCellWidth;
                }
            }
            cellWidthPx = iconSizePx
                    + (int) (getNormalizedIconDrawablePadding() * iconScale);
            // Lawnchair: see getHomeIconTextLineCount() above. Try the preferred line count
            // first; applyLegacyCellHeightAndPadding() sets cellHeightPx/iconDrawablePaddingPx
            // for it (with the two-line padding floor). If that still doesn't actually fit the
            // row's real allocation (getCellSize().y) even with padding floored, fall back
            // cleanly to one line at full icon/text size below — the same outcome as if the
            // preference were off — rather than committing to an oversized two-line layout that
            // BubbleTextView's own height check would end up rejecting anyway (silently forcing
            // single-line "…" despite DeviceProfile believing two lines were budgeted for).
            maxIconTextLineCount = getHomeIconTextLineCount(1);
            applyLegacyCellHeightAndPadding(maxIconTextLineCount, isVerticalLayout);
            if (maxIconTextLineCount >= 2 && cellHeightPx > getCellSize().y) {
                maxIconTextLineCount = 1;
                applyLegacyCellHeightAndPadding(maxIconTextLineCount, isVerticalLayout);
            }
        }

        // All apps
        if (mIsResponsiveGrid) {
            mAllAppsProfile = AllAppsProfile.Factory.createAllAppsWithResponsive(
                    mResponsiveAllAppsCellSpec,
                    mResponsiveAllAppsWidthSpec,
                    mResponsiveAllAppsHeightSpec,
                    mIconSizeSteps,
                    isVerticalBarLayout()
            );
            updateAllAppsWithResponsiveMeasures();
        } else {
            // LC: All apps should use scale 1.0, not workspace scale.
            // This ensures drawer icons are independent of workspace layout scaling.
            mAllAppsProfile = AllAppsProfile.Factory.createAllAppsProfile(
                    context.getResources(),
                    inv,
                    mMetrics,
                    mIsScalableGrid,
                    mTypeIndex,
                    1f, // See comment above
                    iconSizePx,
                    mIconDrawablePaddingOriginalPx,
                    allAppsCellHeightMultiplier
            );
        }
        updateAllAppsContainerWidth();
        if (isVerticalLayout
                && PreferenceCacheExtensionsKt.firstCached(
                        preferenceManager2.getDrawerHorizontalScroll())) {
            applyHorizontalLandscapeAllAppsSizing(context);
        }

        if (inv.enableTwoLinesInAllApps
                && !isHorizontalAllAppsIconLayout()
                && !(mIsResponsiveGrid && getAllAppsProfile().getMaxAllAppsTextLineCount() == 2)) {
            // Add extra textHeight to the existing allAppsCellHeight.
            mAllAppsProfile = getAllAppsProfile().copyWithCellHeightPx(
                    getAllAppsProfile().getCellHeightPx() + Utilities.calculateTextHeight(
                            getAllAppsProfile().getIconTextSizePx())
            );
        }

        updateHotseatSizes(iconSizePx);

        // Folder icon
        folderIconSizePx = Math.round(iconSizePx * ICON_VISIBLE_AREA_FACTOR);
        folderIconOffsetYPx = (iconSizePx - folderIconSizePx) / 2;

        // Update widget padding:
        float minSpacing = pxFromDp(MIN_WIDGET_PADDING_DP, mMetrics);
        if (cellLayoutBorderSpacePx.x < minSpacing
                || cellLayoutBorderSpacePx.y < minSpacing) {
            widgetPadding.left = widgetPadding.right =
                    Math.round(Math.max(0, minSpacing - cellLayoutBorderSpacePx.x));
            widgetPadding.top = widgetPadding.bottom =
                    Math.round(Math.max(0, minSpacing - cellLayoutBorderSpacePx.y));
        } else {
            widgetPadding.setEmpty();
        }
        // Lawnchair: scale widget padding by user factor (0 = remove, 1 = default).
        widgetPadding.left = Math.round(widgetPadding.left * widgetPaddingFactor);
        widgetPadding.right = Math.round(widgetPadding.right * widgetPaddingFactor);
        widgetPadding.top = Math.round(widgetPadding.top * widgetPaddingFactor);
        widgetPadding.bottom = Math.round(widgetPadding.bottom * widgetPaddingFactor);
    }

    /**
     * This method calculates the space between the icons to achieve a certain width.
     */
    private int calculateHotseatBorderSpace(float hotseatWidthPx, int numExtraBorder) {
        int numBorders = (numShownHotseatIcons - 1 + numExtraBorder);
        if (numBorders <= 0) return 0;

        float hotseatIconsTotalPx = iconSizePx * numShownHotseatIcons;
        int hotseatBorderSpacePx = (int) (hotseatWidthPx - hotseatIconsTotalPx) / numBorders;
        return Math.min(hotseatBorderSpacePx, getHotseatProfile().getMaxIconSpacePx());
    }

    private void updateAllAppsWithResponsiveMeasures() {
        // This workaround is needed to align AllApps icons with Workspace icons
        // since AllApps doesn't have borders between cells
        int halfBorder = getAllAppsProfile().getBorderSpacePx().x / 2;
        allAppsPadding.left = mResponsiveAllAppsWidthSpec.getStartPaddingPx() - halfBorder;
        allAppsPadding.right = mResponsiveAllAppsWidthSpec.getEndPaddingPx() - halfBorder;
    }


    private void updateAllAppsContainerWidth() {
        int cellLayoutHorizontalPadding =
                (cellLayoutPaddingPx.left + cellLayoutPaddingPx.right) / 2;
        if (mDeviceProperties.isTablet()) {
            int usedWidth = (getAllAppsProfile().getCellWidthPx() * numShownAllAppsColumns)
                    + (getAllAppsProfile().getBorderSpacePx().x * (numShownAllAppsColumns - 1))
                    + allAppsPadding.left + allAppsPadding.right;
            allAppsLeftRightMargin = Math.max(1, (mDeviceProperties.getAvailableWidthPx() - usedWidth) / 2);
        } else if (!mIsResponsiveGrid) {
            allAppsPadding.left = allAppsPadding.right =
                    Math.max(0, desiredWorkspaceHorizontalMarginPx + cellLayoutHorizontalPadding
                            - (getAllAppsProfile().getBorderSpacePx().x / 2));
        }
        var allAppLeftRightMarginMultiplier = PreferenceCacheExtensionsKt
                .firstCached(preferenceManager2.getDrawerLeftRightMarginFactor());
        var marginMultiplier = allAppLeftRightMarginMultiplier * 10f;
        var zeroFallbackPx = allAppLeftRightMarginMultiplier
                * (!getDeviceProperties().isTablet() && !mIsResponsiveGrid ? 100f : 10f);
        allAppsLeftRightMargin = (int) (allAppsLeftRightMargin * marginMultiplier);

        int maxPadding = mDeviceProperties.getAvailableWidthPx() / 3;
        int leftPadding = Math.min(maxPadding, (int) (allAppsPadding.left != 0
                ? allAppsPadding.left * marginMultiplier : zeroFallbackPx));
        int rightPadding = Math.min(maxPadding, (int) (allAppsPadding.right != 0
                ? allAppsPadding.right * marginMultiplier : zeroFallbackPx));

        allAppsPadding.left = leftPadding;
        allAppsPadding.right = rightPadding;
    }

    /** Whether All Apps should be presented on a bottom sheet. */
    public boolean shouldShowAllAppsOnSheet() {
        return mDeviceProperties.isTablet() || Flags.allAppsSheetForHandheld();
    }

    private void setupAllAppsStyle(Context context) {
        TypedArray allAppsStyle = context.obtainStyledAttributes(
                inv.allAppsStyle != INVALID_RESOURCE_HANDLE ? inv.allAppsStyle
                        : R.style.AllAppsStyleDefault, R.styleable.AllAppsStyle);

        allAppsPadding.left = allAppsPadding.right = allAppsStyle.getDimensionPixelSize(
                R.styleable.AllAppsStyle_horizontalPadding, 0);
        allAppsStyle.recycle();
    }

    private void updateAvailableFolderCellDimensions(Resources res) {
        updateFolderCellSize(1f, res);

        // Responsive grid doesn't need to scale the folder
        if (mIsResponsiveGrid) return;

        // For usability we can't have the folder use the whole width of the screen
        Point totalWorkspacePadding = getTotalWorkspacePadding();

        // Check if the folder fit within the available height.
        float contentUsedHeight = folderCellHeightPx * numFolderRows
                + ((numFolderRows - 1) * folderCellLayoutBorderSpacePx.y)
                + folderFooterHeightPx
                + folderContentPaddingTop;
        int contentMaxHeight = mDeviceProperties.getAvailableHeightPx() - totalWorkspacePadding.y;
        float scaleY = contentMaxHeight / contentUsedHeight;

        // Check if the folder fit within the available width.
        float contentUsedWidth = folderCellWidthPx * numFolderColumns
                + ((numFolderColumns - 1) * folderCellLayoutBorderSpacePx.x)
                + folderContentPaddingLeftRight * 2;
        int contentMaxWidth = mDeviceProperties.getAvailableWidthPx() - totalWorkspacePadding.x;
        float scaleX = contentMaxWidth / contentUsedWidth;

        float scale = Math.min(scaleX, scaleY);
        if (scale < 1f) {
            updateFolderCellSize(scale, res);
        }
    }

    private void updateFolderCellSize(float scale, Resources res) {
        int minLabelTextSize = pxFromSp(MIN_FOLDER_TEXT_SIZE_SP, mMetrics, scale);
        if (mIsResponsiveGrid) {
            folderChildIconSizePx = getResponsiveIconSizePx();
            folderChildTextSizePx = mResponsiveWorkspaceCellSpec.getIconTextSize();
            folderLabelTextSizePx = Math.max(minLabelTextSize,
                    (int) (folderChildTextSizePx * folderLabelTextScale));
            int textHeight = Utilities.calculateTextHeight(folderChildTextSizePx);

            folderCellWidthPx = mResponsiveFolderWidthSpec.getCellSizePx();
            folderCellHeightPx = mResponsiveFolderHeightSpec.getCellSizePx();
            folderContentPaddingTop = mResponsiveFolderHeightSpec.getStartPaddingPx();
            folderFooterHeightPx = mResponsiveFolderHeightSpec.getEndPaddingPx();

            folderCellLayoutBorderSpacePx = new Point(mResponsiveFolderWidthSpec.getGutterPx(),
                    mResponsiveFolderHeightSpec.getGutterPx());

            folderContentPaddingLeftRight = mResponsiveFolderWidthSpec.getStartPaddingPx();

            // Reduce icon width if it's wider than the expected folder cell width
            if (folderCellWidthPx > 0 && folderCellWidthPx < folderChildIconSizePx) {
                folderChildIconSizePx = Math.min(
                        folderCellWidthPx, mIconSizeSteps.getIconSmallerThan(folderCellWidthPx));
            }

            // Recalculating padding and cell height
            folderChildDrawablePaddingPx = mResponsiveWorkspaceCellSpec.getIconDrawablePadding();

            CellContentDimensions cellContentDimensions = new CellContentDimensions(
                    folderChildIconSizePx,
                    folderChildDrawablePaddingPx,
                    folderChildTextSizePx,
                    mResponsiveWorkspaceCellSpec.getIconTextMaxLineCount());
            cellContentDimensions.resizeToFitCellHeight(folderCellHeightPx, mIconSizeSteps);
            folderChildIconSizePx = cellContentDimensions.getIconSizePx();
            folderChildDrawablePaddingPx = cellContentDimensions.getIconDrawablePaddingPx();
            folderChildTextSizePx = cellContentDimensions.getIconTextSizePx();
            folderLabelTextSizePx = Math.max(minLabelTextSize,
                    (int) (folderChildTextSizePx * folderLabelTextScale));
            maxFolderChildTextLineCount = cellContentDimensions.getMaxLineCount();
            return;
        }

        float invIconSizeDp = inv.iconSize[mTypeIndex];
        float invIconTextSizeDp = inv.iconTextSize[mTypeIndex];
        folderChildIconSizePx = Math.max(1, pxFromDp(invIconSizeDp, mMetrics, scale));
        folderChildTextSizePx = pxFromSp(invIconTextSizeDp, mMetrics, scale);
        folderLabelTextSizePx = Math.max(minLabelTextSize,
                (int) (folderChildTextSizePx * folderLabelTextScale));
        int textHeight = Utilities.calculateTextHeight(folderChildTextSizePx);
        maxFolderChildTextLineCount = 1;

        if (mIsScalableGrid) {
            if (inv.folderStyle == INVALID_RESOURCE_HANDLE) {
                folderCellWidthPx = roundPxValueFromFloat(getCellSize().x * scale);
                folderCellHeightPx = roundPxValueFromFloat(getCellSize().y * scale);
            } else {
                folderCellWidthPx = roundPxValueFromFloat(folderCellWidthPx * scale);
                folderCellHeightPx = roundPxValueFromFloat(folderCellHeightPx * scale);
            }
            // Recalculating padding and cell height
            folderChildDrawablePaddingPx = getNormalizedFolderChildDrawablePaddingPx(textHeight);

            CellContentDimensions cellContentDimensions = new CellContentDimensions(
                    folderChildIconSizePx,
                    folderChildDrawablePaddingPx,
                    folderChildTextSizePx,
                    maxFolderChildTextLineCount);
            cellContentDimensions.resizeToFitCellHeight(folderCellHeightPx, mIconSizeSteps);
            folderChildIconSizePx = cellContentDimensions.getIconSizePx();
            folderChildDrawablePaddingPx = cellContentDimensions.getIconDrawablePaddingPx();
            folderChildTextSizePx = cellContentDimensions.getIconTextSizePx();
            maxFolderChildTextLineCount = cellContentDimensions.getMaxLineCount();

            folderContentPaddingTop = roundPxValueFromFloat(folderContentPaddingTop * scale);
            folderCellLayoutBorderSpacePx = new Point(
                    roundPxValueFromFloat(folderCellLayoutBorderSpacePx.x * scale),
                    roundPxValueFromFloat(folderCellLayoutBorderSpacePx.y * scale)
            );
            folderFooterHeightPx = roundPxValueFromFloat(folderFooterHeightPx * scale);
            folderContentPaddingLeftRight = folderCellLayoutBorderSpacePx.x;
        } else {
            int cellPaddingX = (int) (res.getDimensionPixelSize(R.dimen.folder_cell_x_padding)
                    * scale);
            int cellPaddingY = (int) (res.getDimensionPixelSize(R.dimen.folder_cell_y_padding)
                    * scale);

            folderCellWidthPx = folderChildIconSizePx + 2 * cellPaddingX;
            folderCellHeightPx = folderChildIconSizePx + 2 * cellPaddingY + textHeight;
            folderContentPaddingTop = roundPxValueFromFloat(folderContentPaddingTop * scale);
            folderContentPaddingLeftRight =
                    res.getDimensionPixelSize(R.dimen.folder_content_padding_left_right);
            folderFooterHeightPx =
                    roundPxValueFromFloat(
                            res.getDimensionPixelSize(R.dimen.folder_footer_height_default)
                                    * scale);

            folderChildDrawablePaddingPx = getNormalizedFolderChildDrawablePaddingPx(textHeight);
        }

        folderLabelTextSizePx *= mTextFactors.getIconFolderTextSizeFactor();
        folderChildTextSizePx *= mTextFactors.getIconFolderTextSizeFactor();
    }

    public void updateInsets(Rect insets) {
        if (!mInsets.equals(insets)) {
            mInsets.set(insets);
            updateWorkspacePadding();
        }
    }

    /**
     * The current device insets. This is generally same as the insets being dispatched to
     * {@link Insettable} elements, but can differ if the element is using a different profile.
     */
    public Rect getInsets() {
        return mInsets;
    }

    /**
     * Returns the display density used to compute this profile's pixel dimensions, or 0 if unset.
     */
    public float getDisplayDensity() {
        return mMetrics != null ? mMetrics.density : 0f;
    }

    public Point getCellSize() {
        return getCellSize(null);
    }

    public Point getCellSize(Point result) {
        if (result == null) {
            result = new Point();
        }

        int shortcutAndWidgetContainerWidth =
                getCellLayoutWidth() - (cellLayoutPaddingPx.left + cellLayoutPaddingPx.right);
        result.x = calculateCellWidth(shortcutAndWidgetContainerWidth, cellLayoutBorderSpacePx.x,
                inv.numColumns);
        int shortcutAndWidgetContainerHeight =
                getCellLayoutHeight() - (cellLayoutPaddingPx.top + cellLayoutPaddingPx.bottom);
        result.y = calculateCellHeight(shortcutAndWidgetContainerHeight, cellLayoutBorderSpacePx.y,
                inv.numRows);
        return result;
    }

    /**
     * Returns the left and right space on the cell, which is the cell width - icon size
     */
    public int getCellHorizontalSpace() {
        return getCellSize().x - iconSizePx;
    }

    /**
     * Gets the number of panels within the workspace.
     */
    public int getPanelCount() {
        return mDeviceProperties.isTwoPanels() ? 2 : 1;
    }

    /**
     * Gets the space in px from the bottom of last item in the vertical-bar hotseat to the
     * bottom of the screen.
     */
    private int getVerticalHotseatLastItemBottomOffset(Context context) {
        Rect hotseatBarPadding = getHotseatLayoutPadding(context);
        int cellHeight = calculateCellHeight(
                mDeviceProperties.getHeightPx() - hotseatBarPadding.top - hotseatBarPadding.bottom, hotseatBorderSpace,
                numShownHotseatIcons);
        int extraIconEndSpacing = (cellHeight - iconSizePx) / 2;
        return extraIconEndSpacing + hotseatBarPadding.bottom;
    }

    /**
     * Gets the scaled top of the workspace in px for the spring-loaded edit state.
     */
    public float getCellLayoutSpringLoadShrunkTop() {
        return mInsets.top + getDropTargetProfile().getBarTopMarginPx()
                + getDropTargetProfile().getBarSizePx()
                + getDropTargetProfile().getBarBottomMarginPx();
    }

    /**
     * Gets the scaled bottom of the workspace in px for the spring-loaded edit state.
     */
    public float getCellLayoutSpringLoadShrunkBottom(Context context) {
        int topOfHotseat = hotseatBarSizePx + getHotseatProfile().getSpringLoadedBarTopMarginPx();
        return mDeviceProperties.getHeightPx() - (isVerticalBarLayout()
                ? getVerticalHotseatLastItemBottomOffset(context) : topOfHotseat);
    }

    /**
     * Gets the scale of the workspace for the spring-loaded edit state.
     */
    public float getWorkspaceSpringLoadScale(Context context) {
        float scale =
                (getCellLayoutSpringLoadShrunkBottom(context) - getCellLayoutSpringLoadShrunkTop())
                        / getCellLayoutHeight();
        scale = Math.min(scale, 1f);

        // Reduce scale if next pages would not be visible after scaling the workspace.
        int workspaceWidth = mDeviceProperties.getAvailableWidthPx();
        float scaledWorkspaceWidth = workspaceWidth * scale;
        float maxAvailableWidth = workspaceWidth - (2 * workspaceSpringLoadedMinNextPageVisiblePx);
        if (scaledWorkspaceWidth > maxAvailableWidth) {
            scale *= maxAvailableWidth / scaledWorkspaceWidth;
        }
        return scale;
    }

    /**
     * Gets the width of a single Cell Layout, aka a single panel within a Workspace.
     *
     * <p>This is the width of a Workspace, less its horizontal padding. Note that two-panel
     * layouts have two Cell Layouts per workspace.
     */
    public int getCellLayoutWidth() {
        return (mDeviceProperties.getAvailableWidthPx() - getTotalWorkspacePadding().x) / getPanelCount();
    }

    /**
     * Gets the height of a single Cell Layout, aka a single panel within a Workspace.
     *
     * <p>This is the height of a Workspace, less its vertical padding.
     */
    public int getCellLayoutHeight() {
        return mDeviceProperties.getAvailableHeightPx() - getTotalWorkspacePadding().y;
    }

    public Point getTotalWorkspacePadding() {
        return new Point(workspacePadding.left + workspacePadding.right,
                workspacePadding.top + workspacePadding.bottom);
    }

    /**
     * Updates {@link #workspacePadding} as a result of any internal value change to reflect the
     * new workspace padding
     */
    private void updateWorkspacePadding() {
        Rect padding = workspacePadding;
        if (isVerticalBarLayout()) {
            if (mIsResponsiveGrid) {
                padding.top = mResponsiveWorkspaceHeightSpec.getStartPaddingPx();
                padding.bottom = Math.max(0,
                        mResponsiveWorkspaceHeightSpec.getEndPaddingPx() - mInsets.bottom);
                if (isSeascape()) {
                    padding.left = hotseatBarSizePx
                            + Math.max(0, mResponsiveWorkspaceWidthSpec.getEndPaddingPx());
                    padding.right = Math.max(0, mResponsiveWorkspaceWidthSpec.getStartPaddingPx());
                } else {
                    padding.left = Math.max(0, mResponsiveWorkspaceWidthSpec.getStartPaddingPx());
                    padding.right = hotseatBarSizePx
                            + Math.max(0, mResponsiveWorkspaceWidthSpec.getEndPaddingPx());
                }
            } else {
                padding.top = 0;
                padding.bottom = edgeMarginPx;
                if (isSeascape()) {
                    padding.left = hotseatBarSizePx;
                    padding.right = getHotseatProfile().getBarEdgePaddingPx();
                } else {
                    padding.left = getHotseatProfile().getBarEdgePaddingPx();
                    padding.right = hotseatBarSizePx;
                }
            }
        } else {
            // Pad the bottom of the workspace with hotseat bar
            // and leave a bit of space in case a widget go all the way down
            int paddingBottom = hotseatBarSizePx + workspaceBottomPadding - mInsets.bottom;
            if (!mIsResponsiveGrid) {
                paddingBottom +=
                        workspacePageIndicatorHeight - mWorkspacePageIndicatorOverlapWorkspace;
            }
            int paddingTop = workspaceTopPadding + (mIsScalableGrid ? 0 : edgeMarginPx);
            int paddingLeft = desiredWorkspaceHorizontalMarginPx;
            int paddingRight = desiredWorkspaceHorizontalMarginPx;

            // In fixed Landscape we don't need padding on the side next to the cutout because
            // the cutout is already adding padding to all of Launcher, we only need on the other
            // side
            if (inv.isFixedLandscape) {
                paddingLeft = isSeascape() ? desiredWorkspaceHorizontalMarginPx : 0;
                paddingRight = isSeascape() ? 0 : desiredWorkspaceHorizontalMarginPx;
            }

            // Lawnchair: scale vertical workspace padding by user factor.
            // (Horizontal is applied at the source margin so the cells fill the freed space.)
            // The dock (hotseatBarSizePx) reservation in the bottom padding must be preserved,
            // otherwise reducing the factor pulls the last row into the dock and clips it.
            paddingTop = Math.round(paddingTop * workspacePaddingVerticalFactor);
            int bottomHotseatReserve = Math.min(hotseatBarSizePx, paddingBottom);
            paddingBottom = bottomHotseatReserve
                    + Math.round((paddingBottom - bottomHotseatReserve) * workspacePaddingVerticalFactor);

            padding.set(paddingLeft, paddingTop, paddingRight, paddingBottom);
        }
        insetPadding(workspacePadding, cellLayoutPaddingPx);
    }

    private void insetPadding(Rect paddings, Rect insets) {
        insets.left = Math.min(insets.left, paddings.left);
        paddings.left -= insets.left;

        insets.top = Math.min(insets.top, paddings.top);
        paddings.top -= insets.top;

        insets.right = Math.min(insets.right, paddings.right);
        paddings.right -= insets.right;

        insets.bottom = Math.min(insets.bottom, paddings.bottom);
        paddings.bottom -= insets.bottom;
    }


    /**
     * Returns the new border space that should be used between hotseat icons after adjusting it to
     * the bubble bar.
     *
     * <p>Does not check for visible bubbles persistence, so caller should call
     * {@link #shouldAdjustHotseatOrQsbForBubbleBar} first.
     *
     * <p>If there's no adjustment needed, this method returns {@code 0}.
     * @see #shouldAdjustHotseatOrQsbForBubbleBar(Context, boolean)
     */
    public float getHotseatAdjustedBorderSpaceForBubbleBar(Context context) {
        if (shouldAlignBubbleBarWithQSB() || !shouldAdjustHotseatOrQsbForBubbleBar(context)) {
            return 0;
        }
        // The adjustment is shrinking the hotseat's width by 1 icon on either side.
        int iconsWidth =
                iconSizePx * numShownHotseatIcons + hotseatBorderSpace * (numShownHotseatIcons - 1);
        int newWidth = iconsWidth - 2 * iconSizePx;
        // Evenly space the icons within the boundaries of the new width.
        return (float) (newWidth - iconSizePx * numShownHotseatIcons) / (numShownHotseatIcons - 1);
    }

    /**
     * Returns the hotseat icon translation X for the cellX index.
     *
     * <p>Does not check for visible bubbles persistence, so caller should call
     * {@link #shouldAdjustHotseatOrQsbForBubbleBar} first.
     *
     * <p>If there's no adjustment needed, this method returns {@code 0}.
     * @see #shouldAdjustHotseatOrQsbForBubbleBar(Context, boolean)
     */
    public float getHotseatAdjustedTranslation(Context context, int cellX) {
        float borderSpace = getHotseatAdjustedBorderSpaceForBubbleBar(context);
        if (borderSpace == 0) return borderSpace;
        float borderSpaceDelta = borderSpace - hotseatBorderSpace;
        return iconSizePx + cellX * borderSpaceDelta;
    }

    /** Returns whether hotseat or QSB should be adjusted for the bubble bar. */
    public boolean shouldAdjustHotseatOrQsbForBubbleBar(Context context, boolean hasBubbles) {
        return hasBubbles && shouldAdjustHotseatOrQsbForBubbleBar(context);
    }

    /** Returns whether hotseat should be adjusted for the bubble bar. */
    public boolean shouldAdjustHotseatForBubbleBar(Context context, boolean hasBubbles) {
        return shouldAlignBubbleBarWithHotseat()
                && shouldAdjustHotseatOrQsbForBubbleBar(context, hasBubbles);
    }

    /** Returns whether hotseat or QSB should be adjusted for the bubble bar. */
    public boolean shouldAdjustHotseatOrQsbForBubbleBar(Context context) {
        // only need to adjust if QSB is on top of the hotseat and there's not enough space for the
        // bubble bar to either side of the hotseat.
        if (isQsbInline) return false;
        Rect hotseatPadding = getHotseatLayoutPadding(context);
        int hotseatMinHorizontalPadding = Math.min(hotseatPadding.left, hotseatPadding.right);
        return hotseatMinHorizontalPadding <= mBubbleBarSpaceThresholdPx;
    }

    /**
     * Returns the padding for hotseat view
     */
    public Rect getHotseatLayoutPadding(Context context) {
        Rect hotseatBarPadding = new Rect();
        if (isVerticalBarLayout()) {
            // The hotseat icons will be placed in the middle of the hotseat cells.
            // Changing the hotseatCellHeightPx is not affecting hotseat icon positions
            // in vertical bar layout.
            int paddingTop = Math.max((int) (mInsets.top + cellLayoutPaddingPx.top), 0);
            int paddingBottom = Math.max((int) (mInsets.bottom + cellLayoutPaddingPx.bottom), 0);

            if (isSeascape()) {
                hotseatBarPadding.set(mInsets.left + getHotseatProfile().getBarEdgePaddingPx(),
                        paddingTop, getHotseatProfile().getBarWorkspaceSpacePx(), paddingBottom);
            } else {
                hotseatBarPadding.set(getHotseatProfile().getBarWorkspaceSpacePx(), paddingTop,
                        mInsets.right + getHotseatProfile().getBarEdgePaddingPx(), paddingBottom);
            }
        } else if (inv.isFixedLandscape) {
            // Center the QSB vertically with hotseat
            int hotseatBarBottomPadding = getHotseatBarBottomPadding();
            int hotseatPlusQSBWidth = getIconToIconWidthForColumns(inv.numColumns);

            // This is needed because of b/235886078 since QSB needs to span to the icon borders
            int iconExtraSpacePx = iconSizePx - getIconVisibleSizePx(iconSizePx);
            int qsbWidth = getAdditionalQsbSpace() + iconExtraSpacePx / 2;

            int availableWidthPxForHotseat = mDeviceProperties.getAvailableWidthPx() - Math.abs(workspacePadding.width())
                    - Math.abs(cellLayoutPaddingPx.width());
            int remainingSpaceOnSide = (availableWidthPxForHotseat - hotseatPlusQSBWidth) / 2;

            hotseatBarPadding.set(
                    remainingSpaceOnSide + mInsets.left + workspacePadding.left
                            + cellLayoutPaddingPx.left,
                    hotseatBarSizePx - hotseatBarBottomPadding - hotseatCellHeightPx * numHotseatRows,
                    remainingSpaceOnSide + mInsets.right + workspacePadding.right
                            + cellLayoutPaddingPx.right,
                    hotseatBarBottomPadding
            );
            if (Utilities.isRtl(context.getResources())) {
                hotseatBarPadding.right += qsbWidth;
            } else {
                hotseatBarPadding.left += qsbWidth;
            }
        } else if (isQsbOnTop() || isQsbInline) {
            // Keep the hotseat icons in the lower section so the QSB can sit above them.
            int hotseatBarBottomPadding = getHotseatBarBottomPadding();
            int hotseatBarTopPadding = Math.max(0,
                    hotseatBarSizePx - hotseatBarBottomPadding - hotseatCellHeightPx * numHotseatRows);

            int hotseatWidth = getHotseatRequiredWidth();
            int startSpacing;
            int endSpacing;
            // Hotseat aligns to the left with nav buttons
            if (getHotseatProfile().getBarEndOffset() > 0) {
                startSpacing = getHotseatProfile().getInlineNavButtonsEndSpacingPx();
                endSpacing = mDeviceProperties.getAvailableWidthPx() - hotseatWidth - startSpacing + hotseatBorderSpace;
            } else {
                startSpacing = (mDeviceProperties.getAvailableWidthPx() - hotseatWidth) / 2;
                endSpacing = startSpacing;
            }
            startSpacing += getAdditionalQsbSpace();

            hotseatBarPadding.top = hotseatBarTopPadding;
            hotseatBarPadding.bottom = hotseatBarBottomPadding;
            boolean isRtl = Utilities.isRtl(context.getResources());
            if (isRtl) {
                hotseatBarPadding.left = endSpacing;
                hotseatBarPadding.right = startSpacing;
            } else {
                hotseatBarPadding.left = startSpacing;
                hotseatBarPadding.right = endSpacing;
            }

        } else if (mIsScalableGrid) {
            int iconExtraSpacePx = iconSizePx - getIconVisibleSizePx(iconSizePx);
            int sideSpacing = (mDeviceProperties.getAvailableWidthPx() - (hotseatQsbWidth + iconExtraSpacePx)) / 2;
            hotseatBarPadding.set(sideSpacing,
                    0,
                    sideSpacing,
                    getHotseatBarBottomPadding());
        } else {
            // We want the edges of the hotseat to line up with the edges of the workspace, but the
            // icons in the hotseat are a different size, and so don't line up perfectly. To account
            // for this, we pad the left and right of the hotseat with half of the difference of a
            // workspace cell vs a hotseat cell.
            float workspaceCellWidth = (float) mDeviceProperties.getWidthPx() / inv.numColumns;
            float hotseatCellWidth = (float) mDeviceProperties.getWidthPx() / numShownHotseatIcons;
            int hotseatAdjustment = Math.round((workspaceCellWidth - hotseatCellWidth) / 2);
            hotseatBarPadding.set(
                    hotseatAdjustment + workspacePadding.left + cellLayoutPaddingPx.left
                            + mInsets.left,
                    0,
                    hotseatAdjustment + workspacePadding.right + cellLayoutPaddingPx.right
                            + mInsets.right,
                    getHotseatBarBottomPadding());
        }
        return hotseatBarPadding;
    }

    /** The margin between the edge of all apps and the edge of the first icon. */
    public int getAllAppsIconStartMargin(Context context) {
        int allAppsSpacing;
        if (isVerticalBarLayout()) {
            // On phones, the landscape layout uses a different setup.
            allAppsSpacing = workspacePadding.left + workspacePadding.right;
        } else {
            allAppsSpacing =
                    allAppsPadding.left + allAppsPadding.right + allAppsLeftRightMargin * 2;
        }

        int cellWidth = DeviceProfile.calculateCellWidth(
                mDeviceProperties.getAvailableWidthPx() - allAppsSpacing,
                0 /* borderSpace */,
                numShownAllAppsColumns);
        int iconAlignmentMargin = (cellWidth - getIconVisibleSizePx(
                getAllAppsProfile().getIconSizePx())) / 2;

        return (Utilities.isRtl(context.getResources()) ? allAppsPadding.right
                : allAppsPadding.left) + iconAlignmentMargin;
    }

    /**
     * TODO(b/235886078): workaround needed because of this bug
     * Icons are 10% larger on XML than their visual size, so remove that extra space to get
     * some dimensions correct.
     *
     * When this bug is resolved this method will no longer be needed and we would be able to
     * replace all instances where this method is called with iconSizePx.
     */
    private int getIconVisibleSizePx(int iconSizePx) {
        return Math.round(ICON_VISIBLE_AREA_FACTOR * iconSizePx);
    }

    private int getAdditionalQsbSpace() {
        return isQsbInline ? hotseatQsbWidth + hotseatBorderSpace : 0;
    }

    /**
     * Calculate how much space the hotseat needs to be shown completely
     */
    private int getHotseatRequiredWidth() {
        int additionalQsbSpace = getAdditionalQsbSpace();
        return iconSizePx * numShownHotseatIcons
                + hotseatBorderSpace * (numShownHotseatIcons
                    - (getHotseatProfile().getAreNavButtonsInline() ? 0 : 1))
                + additionalQsbSpace;
    }

    /** LC-Note: For ID'ing tablet/foldable mode */
    private boolean isQsbOnTop() {
        return isTaskbarPresent || mDeviceProperties.isTwoPanels();
    }

    /**
     * Returns the number of pixels the QSB is translated from the bottom of the screen.
     */
    public int getQsbOffsetY() {
        if (mDeviceProperties.isPhone() && isQsbInline) {
            return getHotseatBarBottomPadding()
                    - ((getHotseatProfile().getQsbHeight() - hotseatCellHeightPx) / 2);
        } else if (isQsbOnTop() || (mDeviceProperties.isLandscape() && isQsbInline)) { // LC-Note: isQsbOnTop
            return hotseatBarSizePx - getHotseatProfile().getQsbHeight()
                    + getHotseatProfile().getQsbShadowHeight();
        } else {
            return hotseatBarBottomSpacePx - getHotseatProfile().getQsbShadowHeight();
        }
    }

    /**
     * Returns the number of pixels the hotseat is translated from the bottom of the screen.
     */
    private int getHotseatBarBottomPadding() {
        if (isQsbOnTop() || isQsbInline) { // LC-Note: isQsbOnTop
            return Math.max(0,
                    hotseatBarBottomSpacePx - (Math.max(0, hotseatCellHeightPx - iconSizePx) / 2));
        } else {
            return hotseatBarSizePx - hotseatCellHeightPx * numHotseatRows;
        }
    }

    /**
     * Returns the number of pixels the hotseat icons or QSB vertical center is translated from the
     * bottom of the screen.
     */
    public int getBubbleBarVerticalCenterForHome() {
        if (shouldAlignBubbleBarWithHotseat()) {
            return hotseatBarSizePx
                    - (isQsbInline ? 0 : getHotseatProfile().getQsbVisualHeight())
                    - hotseatQsbSpace
                    - (hotseatCellHeightPx / 2)
                    + ((hotseatCellHeightPx - iconSizePx) / 2);
        } else {
            return hotseatBarSizePx - (getHotseatProfile().getQsbVisualHeight() / 2);
        }
    }

    /** Returns whether bubble bar should be aligned with the hotseat. */
    public boolean shouldAlignBubbleBarWithQSB() {
        return !shouldAlignBubbleBarWithHotseat();
    }

    /** Returns whether bubble bar should be aligned with the hotseat. */
    public boolean shouldAlignBubbleBarWithHotseat() {
        return isQsbInline || mDeviceProperties.isGestureMode();
    }

    /**
     * Returns the number of pixels the taskbar is translated from the bottom of the screen.
     */
    public int getTaskbarOffsetY() {
        int taskbarIconBottomSpace = (getTaskbarProfile().getHeight() - iconSizePx) / 2;
        int launcherIconBottomSpace =
                Math.min((hotseatCellHeightPx - iconSizePx) / 2, gridVisualizationPaddingY);
        return getHotseatBarBottomPadding() + launcherIconBottomSpace - taskbarIconBottomSpace;
    }

    /** Returns the number of pixels required below OverviewActions. */
    public int getOverviewActionsClaimedSpaceBelow() {
        return isTaskbarPresent
                ? getTaskbarProfile().getTransientTaskbarClaimedSpace()
                : mInsets.bottom;
    }

    /** Gets the space that the overview actions will take, including bottom margin. */
    public int getOverviewActionsClaimedSpace() {
        int overviewActionsSpace = mDeviceProperties.isTablet() && enableGridOnlyOverview()
                ? 0
                : (overviewProfile.getActionsTopMarginPx() + overviewProfile.getActionsHeight());
        return overviewActionsSpace + getOverviewActionsClaimedSpaceBelow();
    }

    /**
     * Takes the View and return the scales of width and height depending on the DeviceProfile
     * specifications
     *
     * @param itemInfo The tag of the widget view
     * @return A PointF instance with the x set to be the scale of width, and y being the scale of
     * height
     */
    @NonNull
    public PointF getAppWidgetScale(@Nullable final ItemInfo itemInfo) {
        return mViewScaleProvider.getScaleFromItemInfo(itemInfo);
    }

    /**
     * @return the bounds for which the open folders should be contained within
     */
    public Rect getAbsoluteOpenFolderBounds() {
        return getAbsoluteOpenFolderBounds(true);
    }

    /**
     * @param includeHotseat whether the launcher hotseat is visible behind the folder
     * @return the bounds for which the open folders should be contained within
     */
    public Rect getAbsoluteOpenFolderBounds(boolean includeHotseat) {
        if (isVerticalBarLayout()) {
            // Folders should stay between the drop target bar and the hotseat in both
            // landscape (hotseat on right) and seascape (hotseat on left).
            int leftInset = isSeascape()
                    ? hotseatBarSizePx
                    : getDropTargetProfile().getBarSizePx();
            int rightInset = isSeascape()
                    ? getDropTargetProfile().getBarSizePx()
                    : hotseatBarSizePx;
            return new Rect(
                    mInsets.left + leftInset + edgeMarginPx,
                    mInsets.top,
                    mInsets.left + mDeviceProperties.getAvailableWidthPx() - rightInset - edgeMarginPx,
                    mInsets.top + mDeviceProperties.getAvailableHeightPx()
                            - (isTaskbarPresent ? getTaskbarProfile().getHeight() : 0));
        } else {
            // Folders should only appear below the drop target bar and above the hotseat
            int hotseatTop = isTaskbarPresent
                    ? Math.max(getTaskbarProfile().getHeight(), includeHotseat ? hotseatBarSizePx : 0)
                    : hotseatBarSizePx;
            return new Rect(mInsets.left + edgeMarginPx,
                    mInsets.top + getDropTargetProfile().getBarSizePx() + edgeMarginPx,
                    mInsets.left + mDeviceProperties.getAvailableWidthPx() - edgeMarginPx,
                    mInsets.top + mDeviceProperties.getAvailableHeightPx() - hotseatTop
                            - workspacePageIndicatorHeight - edgeMarginPx);
        }
    }

    public static int calculateCellWidth(int width, int borderSpacing, int countX) {
        return (width - ((countX - 1) * borderSpacing)) / countX;
    }

    public static int calculateCellHeight(int height, int borderSpacing, int countY) {
        return (height - ((countY - 1) * borderSpacing)) / countY;
    }

    /**
     * When {@code true}, the device is in landscape mode and the hotseat is on the right column.
     * When {@code false}, either device is in portrait mode or the device is in landscape mode and
     * the hotseat is on the bottom row.
     */
    public boolean isVerticalBarLayout() {
        return mDeviceProperties.isLandscape() && mDeviceProperties.getTransposeLayoutWithOrientation();
    }

    /**
     * Lawnchair: Returns whether workspace icons should render in Samsung-style horizontal
     * side-by-side layout (icon on start, label beside it) in phone landscape (left or right).
     */
    public boolean isHorizontalIconLayout() {
        return isVerticalBarLayout() && iconTextSizePx > 0;
    }

    /**
     * Lawnchair: Returns whether Horizontal App Drawer icons should render in Samsung-style
     * horizontal side-by-side layout in phone landscape (left or right).
     */
    public boolean isHorizontalAllAppsIconLayout() {
        return isVerticalBarLayout()
                && PreferenceCacheExtensionsKt.firstCached(
                        preferenceManager2.getDrawerHorizontalScroll())
                && mAllAppsProfile != null
                && mAllAppsProfile.getIconTextSizePx() > 0f;
    }

    public boolean isSeascape() {
        return mDeviceProperties.getRotationHint() == Surface.ROTATION_270
                && (isVerticalBarLayout() || inv.isFixedLandscape);
    }

    public boolean shouldFadeAdjacentWorkspaceScreens() {
        return isVerticalBarLayout();
    }

    public int getCellContentHeight(@ContainerType int containerType) {
        switch (containerType) {
            case CellLayout.WORKSPACE:
                return cellHeightPx;
            case CellLayout.FOLDER:
                return folderCellHeightPx;
            case CellLayout.HOTSEAT:
                // The hotseat is the only container where the cell height is going to be
                // different from the content within that cell.
                return iconSizePx;
            default:
                // ??
                return 0;
        }
    }

    private String pxToDpStr(String name, float value) {
        return "\t" + name + ": " + value + "px (" + dpiFromPx(value, mMetrics.densityDpi) + "dp)";
    }

    private String dpPointFToString(String name, PointF value) {
        return String.format(Locale.ENGLISH, "\t%s: PointF(%.1f, %.1f)dp", name, value.x, value.y);
    }

    /** Dumps various DeviceProfile variables to the specified writer. */
    public void dump(Context context, String prefix, PrintWriter writer) {
        writer.println(prefix + "DeviceProfile:");
        writer.println(prefix + "\t1 dp = " + mMetrics.density + " px");

        writer.println(prefix + "\tisTablet:" + mDeviceProperties.isTablet());
        writer.println(prefix + "\tisPhone:" + mDeviceProperties.isPhone());
        writer.println(prefix + "\ttransposeLayoutWithOrientation:"
                + mDeviceProperties.getTransposeLayoutWithOrientation());
        writer.println(prefix + "\tisGestureMode:" + mDeviceProperties.isGestureMode());

        writer.println(prefix + "\tisLandscape:" + mDeviceProperties.isLandscape());
        writer.println(prefix + "\tisMultiWindowMode:" + mDeviceProperties.isMultiWindowMode());
        writer.println(prefix + "\tisTwoPanels:" + mDeviceProperties.isTwoPanels());
        writer.println(prefix + "\tisLeftRightSplit:" + isLeftRightSplit);

        writer.println(prefix + pxToDpStr("windowX", mDeviceProperties.getWindowX()));
        writer.println(prefix + pxToDpStr("windowY", mDeviceProperties.getWindowY()));
        writer.println(prefix + pxToDpStr("widthPx", mDeviceProperties.getWidthPx()));
        writer.println(prefix + pxToDpStr("heightPx", mDeviceProperties.getHeightPx()));
        writer.println(prefix + pxToDpStr("availableWidthPx", mDeviceProperties.getAvailableWidthPx()));
        writer.println(prefix + pxToDpStr("availableHeightPx", mDeviceProperties.getAvailableHeightPx()));
        writer.println(prefix + pxToDpStr("mInsets.left", mInsets.left));
        writer.println(prefix + pxToDpStr("mInsets.top", mInsets.top));
        writer.println(prefix + pxToDpStr("mInsets.right", mInsets.right));
        writer.println(prefix + pxToDpStr("mInsets.bottom", mInsets.bottom));

        writer.println(prefix + "\taspectRatio:" + mDeviceProperties.getAspectRatio());

        writer.println(prefix + "\tisResponsiveGrid:" + mIsResponsiveGrid);
        writer.println(prefix + "\tisScalableGrid:" + mIsScalableGrid);

        writer.println(prefix + "\tinv.numRows: " + inv.numRows);
        writer.println(prefix + "\tinv.numColumns: " + inv.numColumns);
        writer.println(prefix + "\tinv.numSearchContainerColumns: "
                + inv.numSearchContainerColumns);

        writer.println(prefix + dpPointFToString("minCellSize", inv.minCellSize[mTypeIndex]));

        writer.println(prefix + pxToDpStr("cellWidthPx", cellWidthPx));
        writer.println(prefix + pxToDpStr("cellHeightPx", cellHeightPx));

        writer.println(prefix + pxToDpStr("getCellSize().x", getCellSize().x));
        writer.println(prefix + pxToDpStr("getCellSize().y", getCellSize().y));

        writer.println(prefix + pxToDpStr("cellLayoutBorderSpacePx Horizontal",
                cellLayoutBorderSpacePx.x));
        writer.println(prefix + pxToDpStr("cellLayoutBorderSpacePx Vertical",
                cellLayoutBorderSpacePx.y));
        writer.println(
                prefix + pxToDpStr("cellLayoutPaddingPx.left", cellLayoutPaddingPx.left));
        writer.println(
                prefix + pxToDpStr("cellLayoutPaddingPx.top", cellLayoutPaddingPx.top));
        writer.println(
                prefix + pxToDpStr("cellLayoutPaddingPx.right", cellLayoutPaddingPx.right));
        writer.println(
                prefix + pxToDpStr("cellLayoutPaddingPx.bottom", cellLayoutPaddingPx.bottom));

        writer.println(prefix + pxToDpStr("iconSizePx", iconSizePx));
        writer.println(prefix + pxToDpStr("iconTextSizePx", iconTextSizePx));
        writer.println(prefix + pxToDpStr("iconDrawablePaddingPx", iconDrawablePaddingPx));

        writer.println(prefix + "\tnumFolderRows: " + numFolderRows);
        writer.println(prefix + "\tnumFolderColumns: " + numFolderColumns);
        writer.println(prefix + pxToDpStr("folderCellWidthPx", folderCellWidthPx));
        writer.println(prefix + pxToDpStr("folderCellHeightPx", folderCellHeightPx));
        writer.println(prefix + pxToDpStr("folderChildIconSizePx", folderChildIconSizePx));
        writer.println(prefix + pxToDpStr("folderChildTextSizePx", folderChildTextSizePx));
        writer.println(prefix + pxToDpStr("folderChildDrawablePaddingPx",
                folderChildDrawablePaddingPx));
        writer.println(prefix + pxToDpStr("folderCellLayoutBorderSpacePx.x",
                folderCellLayoutBorderSpacePx.x));
        writer.println(prefix + pxToDpStr("folderCellLayoutBorderSpacePx.y",
                folderCellLayoutBorderSpacePx.y));
        writer.println(prefix + pxToDpStr("folderContentPaddingLeftRight",
                folderContentPaddingLeftRight));
        writer.println(prefix + pxToDpStr("folderTopPadding", folderContentPaddingTop));
        writer.println(prefix + pxToDpStr("folderFooterHeight", folderFooterHeightPx));

        writer.println(prefix + pxToDpStr("bottomSheetTopPadding",
                getBottomSheetProfile().getBottomSheetTopPadding()));
        writer.println(prefix + "\tbottomSheetOpenDuration: "
                + getBottomSheetProfile().getBottomSheetOpenDuration());
        writer.println(prefix + "\tbottomSheetCloseDuration: "
                + getBottomSheetProfile().getBottomSheetCloseDuration());
        writer.println(prefix + "\tbottomSheetWorkspaceScale: "
                + getBottomSheetProfile().getBottomSheetWorkspaceScale());
        writer.println(prefix + "\tbottomSheetDepth: "
                + getBottomSheetProfile().getBottomSheetDepth());

        writer.println(prefix + pxToDpStr("allAppsShiftRange", allAppsShiftRange));
        writer.println(prefix + "\tallAppsOpenDuration: " + allAppsOpenDuration);
        writer.println(prefix + "\tallAppsCloseDuration: " + allAppsCloseDuration);
        writer.println(prefix + pxToDpStr("allAppsIconSizePx",
                getAllAppsProfile().getIconSizePx()));
        writer.println(prefix + pxToDpStr("allAppsIconTextSizePx",
                getAllAppsProfile().getIconTextSizePx()));
        writer.println(prefix + pxToDpStr("allAppsIconDrawablePaddingPx",
                getAllAppsProfile().getIconDrawablePaddingPx()));
        writer.println(prefix + pxToDpStr("allAppsCellHeightPx",
                getAllAppsProfile().getCellHeightPx()));
        writer.println(prefix + pxToDpStr("allAppsCellWidthPx",
                getAllAppsProfile().getCellWidthPx()));
        writer.println(prefix + pxToDpStr("allAppsBorderSpacePxX",
                getAllAppsProfile().getBorderSpacePx().x));
        writer.println(prefix + pxToDpStr("allAppsBorderSpacePxY",
                getAllAppsProfile().getBorderSpacePx().y));
        writer.println(prefix + "\tnumShownAllAppsColumns: " + numShownAllAppsColumns);
        writer.println(prefix + pxToDpStr("allAppsPadding.top", allAppsPadding.top));
        writer.println(prefix + pxToDpStr("allAppsPadding.left", allAppsPadding.left));
        writer.println(prefix + pxToDpStr("allAppsPadding.right", allAppsPadding.right));
        writer.println(prefix + pxToDpStr("allAppsLeftRightMargin", allAppsLeftRightMargin));

        writer.println(prefix + pxToDpStr("hotseatBarSizePx", hotseatBarSizePx));
        writer.println(prefix + "\tmHotseatColumnSpan: " + mHotseatColumnSpan);
        writer.println(prefix + pxToDpStr("mHotseatWidthPx", mHotseatWidthPx));
        writer.println(prefix + pxToDpStr("hotseatCellHeightPx", hotseatCellHeightPx));
        writer.println(prefix + pxToDpStr("hotseatBarBottomSpacePx", hotseatBarBottomSpacePx));
        writer.println(prefix + pxToDpStr("mHotseatBarEdgePaddingPx",
                getHotseatProfile().getBarEdgePaddingPx()));
        writer.println(prefix + pxToDpStr("mHotseatBarWorkspaceSpacePx",
                getHotseatProfile().getBarWorkspaceSpacePx()));
        writer.println(prefix + pxToDpStr("inlineNavButtonsEndSpacingPx",
                getHotseatProfile().getInlineNavButtonsEndSpacingPx()));
        writer.println(prefix + pxToDpStr("navButtonsLayoutWidthPx",
                getHotseatProfile().getNavButtonsLayoutWidthPx()));
        writer.println(prefix + pxToDpStr("hotseatBarEndOffset",
                getHotseatProfile().getBarEndOffset()));
        writer.println(prefix + pxToDpStr("hotseatQsbSpace", hotseatQsbSpace));
        writer.println(prefix + pxToDpStr("hotseatQsbHeight", getHotseatProfile().getQsbHeight()));
        writer.println(prefix + pxToDpStr("springLoadedHotseatBarTopMarginPx",
                getHotseatProfile().getSpringLoadedBarTopMarginPx()));
        Rect hotseatLayoutPadding = getHotseatLayoutPadding(context);
        writer.println(prefix + pxToDpStr("getHotseatLayoutPadding(context).top",
                hotseatLayoutPadding.top));
        writer.println(prefix + pxToDpStr("getHotseatLayoutPadding(context).bottom",
                hotseatLayoutPadding.bottom));
        writer.println(prefix + pxToDpStr("getHotseatLayoutPadding(context).left",
                hotseatLayoutPadding.left));
        writer.println(prefix + pxToDpStr("getHotseatLayoutPadding(context).right",
                hotseatLayoutPadding.right));
        writer.println(prefix + "\tnumShownHotseatIcons: " + numShownHotseatIcons);
        writer.println(prefix + pxToDpStr("hotseatBorderSpace", hotseatBorderSpace));
        writer.println(prefix + "\tisQsbInline: " + isQsbInline);
        writer.println(prefix + pxToDpStr("hotseatQsbWidth", hotseatQsbWidth));

        writer.println(prefix + "\tisTaskbarPresent:" + isTaskbarPresent);
        writer.println(prefix + "\tisTaskbarPresentInApps:" + isTaskbarPresentInApps);
        writer.println(prefix + pxToDpStr("taskbarHeight", getTaskbarProfile().getHeight()));
        writer.println(prefix + pxToDpStr("stashedTaskbarHeight",
                getTaskbarProfile().getStashedTaskbarHeight()));
        writer.println(prefix + pxToDpStr("taskbarBottomMargin",
                getTaskbarProfile().getBottomMargin()));
        writer.println(prefix + pxToDpStr("taskbarIconSize", getTaskbarProfile().getIconSize()));

        writer.println(prefix + pxToDpStr("desiredWorkspaceHorizontalMarginPx",
                desiredWorkspaceHorizontalMarginPx));
        writer.println(prefix + pxToDpStr("workspacePadding.left", workspacePadding.left));
        writer.println(prefix + pxToDpStr("workspacePadding.top", workspacePadding.top));
        writer.println(prefix + pxToDpStr("workspacePadding.right", workspacePadding.right));
        writer.println(prefix + pxToDpStr("workspacePadding.bottom", workspacePadding.bottom));

        writer.println(prefix + pxToDpStr("iconScale", iconScale));
        writer.println(prefix + pxToDpStr("cellScaleToFit ", cellScaleToFit));
        writer.println(prefix + pxToDpStr("extraSpace", extraSpace));
        writer.println(prefix + pxToDpStr("unscaled extraSpace", extraSpace / iconScale));

        writer.println(prefix + pxToDpStr("maxEmptySpace", maxEmptySpace));
        writer.println(prefix + pxToDpStr("workspaceTopPadding", workspaceTopPadding));
        writer.println(prefix + pxToDpStr("workspaceBottomPadding", workspaceBottomPadding));

        writer.println(prefix + pxToDpStr("overviewTaskMarginPx",
                getOverviewProfile().getTaskMarginPx()));
        writer.println(prefix + pxToDpStr("overviewTaskIconSizePx",
                getOverviewProfile().getTaskIconSizePx()));
        writer.println(prefix + pxToDpStr("overviewTaskIconDrawableSizePx",
                getOverviewProfile().getTaskIconDrawableSizePx()));
        writer.println(prefix + pxToDpStr("overviewTaskIconDrawableSizeGridPx",
                getOverviewProfile().getTaskIconDrawableSizeGridPx()));
        writer.println(prefix + pxToDpStr("overviewTaskThumbnailTopMarginPx",
                getOverviewProfile().getTaskThumbnailTopMarginPx()));
        writer.println(prefix + pxToDpStr("overviewActionsTopMarginPx",
                getOverviewProfile().getActionsTopMarginPx()));
        writer.println(prefix + pxToDpStr("overviewActionsHeight",
                getOverviewProfile().getActionsHeight()));
        writer.println(prefix + pxToDpStr("overviewActionsClaimedSpaceBelow",
                getOverviewActionsClaimedSpaceBelow()));
        writer.println(prefix + pxToDpStr("overviewPageSpacing",
                getOverviewProfile().getPageSpacing()));
        writer.println(prefix + pxToDpStr("overviewRowSpacing",
                getOverviewProfile().getRowSpacing()));
        writer.println(prefix + pxToDpStr("overviewGridSideMargin",
                getOverviewProfile().getGridSideMargin()));

        writer.println(prefix + pxToDpStr("dropTargetBarTopMarginPx",
                getDropTargetProfile().getBarTopMarginPx()));
        writer.println(prefix + pxToDpStr("dropTargetBarSizePx",
                getDropTargetProfile().getBarSizePx()));
        writer.println(
                prefix + pxToDpStr("dropTargetBarBottomMarginPx",
                        getDropTargetProfile().getBarBottomMarginPx()));

        writer.println(prefix + pxToDpStr("getCellLayoutSpringLoadShrunkTop()",
                getCellLayoutSpringLoadShrunkTop()));
        writer.println(prefix + pxToDpStr("getCellLayoutSpringLoadShrunkBottom()",
                getCellLayoutSpringLoadShrunkBottom(context)));
        writer.println(prefix + pxToDpStr("workspaceSpringLoadedMinNextPageVisiblePx",
                workspaceSpringLoadedMinNextPageVisiblePx));
        writer.println(prefix + pxToDpStr("getWorkspaceSpringLoadScale()",
                getWorkspaceSpringLoadScale(context)));
        writer.println(prefix + pxToDpStr("getCellLayoutHeight()", getCellLayoutHeight()));
        writer.println(prefix + pxToDpStr("getCellLayoutWidth()", getCellLayoutWidth()));
        if (mIsResponsiveGrid) {
            writer.println(prefix + "\tmResponsiveWorkspaceHeightSpec:"
                    + mResponsiveWorkspaceHeightSpec.toString());
            writer.println(prefix + "\tmResponsiveWorkspaceWidthSpec:"
                    + mResponsiveWorkspaceWidthSpec.toString());
            writer.println(prefix + "\tmResponsiveAllAppsHeightSpec:"
                    + mResponsiveAllAppsHeightSpec.toString());
            writer.println(prefix + "\tmResponsiveAllAppsWidthSpec:"
                    + mResponsiveAllAppsWidthSpec.toString());
            writer.println(prefix + "\tmResponsiveFolderHeightSpec:" + mResponsiveFolderHeightSpec);
            writer.println(prefix + "\tmResponsiveFolderWidthSpec:" + mResponsiveFolderWidthSpec);
            writer.println(prefix + "\tmResponsiveHotseatSpec:" + mResponsiveHotseatSpec);
            writer.println(prefix + "\tmResponsiveWorkspaceCellSpec:"
                    + mResponsiveWorkspaceCellSpec);
            writer.println(prefix + "\tmResponsiveAllAppsCellSpec:" + mResponsiveAllAppsCellSpec);
        }
    }

    /** Returns a reduced representation of this DeviceProfile. */
    public String toSmallString() {
        return "isTablet:" + mDeviceProperties.isTablet() + ", "
                + "mDeviceProperties.isMultiDisplay():" + mDeviceProperties.isMultiDisplay() + ", "
                + "widthPx:" + mDeviceProperties.getWidthPx() + ", "
                + "heightPx:" + mDeviceProperties.getHeightPx() + ", "
                + "insets:" + mInsets + ", "
                + "rotationHint:" + mDeviceProperties.getRotationHint();
    }

    private static Context getContext(Context c, Info info, int orientation, WindowBounds bounds) {
        Configuration config = new Configuration(c.getResources().getConfiguration());
        config.orientation = orientation;
        config.densityDpi = info.getDensityDpi();
        config.smallestScreenWidthDp = (int) info.smallestSizeDp(bounds);
        return c.createConfigurationContext(config);
    }

    /**
     * Returns whether Taskbar and Hotseat should adjust horizontally on bubble bar location update.
     */
    public boolean shouldAdjustHotseatOnNavBarLocationUpdate(Context context) {
        return enableBubbleBar()
                && !DisplayController.getNavigationMode(context).hasGestures;
    }

    /** Returns hotseat translation X for the bubble bar position. */
    public int getHotseatTranslationXForNavBar(Context context, boolean isBubblesOnLeft) {
        if (shouldAdjustHotseatOnNavBarLocationUpdate(context)) {
            boolean isRtl = Utilities.isRtl(context.getResources());
            if (isBubblesOnLeft) {
                return isRtl ? -getHotseatProfile().getNavButtonsLayoutWidthPx() : 0;
            } else {
                return isRtl ? 0 : getHotseatProfile().getNavButtonsLayoutWidthPx();
            }
        } else {
            return 0;
        }
    }

    public TaskbarProfile getTaskbarProfile() {
        return mTaskbarProfile;
    }

    public DropTargetProfile getDropTargetProfile() {
        return mDropTargetProfile;
    }

    public BottomSheetProfile getBottomSheetProfile() {
        return mBottomSheetProfile;
    }

    public AllAppsProfile getAllAppsProfile() {
        return mAllAppsProfile;
    }

    public void setAllAppsProfile(AllAppsProfile allAppsProfile) {
        mAllAppsProfile = allAppsProfile;
    }

    /**
     * Callback when a component changes the DeviceProfile associated with it, as a result of
     * configuration change
     */
    public interface OnDeviceProfileChangeListener {

        /**
         * Called when the device profile is reassigned. Note that for layout and measurements, it
         * is sufficient to listen for inset changes. Use this callback when you need to perform
         * a one time operation.
         */
        void onDeviceProfileChanged(DeviceProfile dp);
    }

    /**
     * Handler that deals with ItemInfo of the views for the DeviceProfile
     */
    @FunctionalInterface
    public interface ViewScaleProvider {
        /**
         * Get the scales from the view
         *
         * @param itemInfo The tag of the widget view
         * @return PointF instance containing the scale information, or null if using the default
         * app widget scale of this device profile.
         */
        @NonNull
        PointF getScaleFromItemInfo(@Nullable ItemInfo itemInfo);
    }

    public static class Builder {
        private final Context mContext;
        private final InvariantDeviceProfile mInv;
        private final Info mInfo;
        private final WindowManagerProxy mWMProxy;
        private final ThemeManager mThemeManager;

        private WindowBounds mWindowBounds;
        private boolean mIsMultiDisplay;

        private boolean mIsMultiWindowMode = false;
        private Boolean mTransposeLayoutWithOrientation;
        private Boolean mIsGestureMode;
        private ViewScaleProvider mViewScaleProvider = null;

        private SparseArray<DotRenderer> mDotRendererCache;

        private Consumer<DeviceProfile> mOverrideProvider;

        private boolean mIsTransientTaskbar;
        private DisplayOptionSpec mDisplayOptionSpec;

        public Builder(Context context, InvariantDeviceProfile inv, Info info,
                WindowManagerProxy wmProxy, ThemeManager themeManager) {
            mContext = context;
            mInv = inv;
            mInfo = info;
            mWMProxy = wmProxy;
            mThemeManager = themeManager;
            mIsTransientTaskbar = info.isTransientTaskbar();
        }

        public Builder setMultiWindowMode(boolean isMultiWindowMode) {
            mIsMultiWindowMode = isMultiWindowMode;
            return this;
        }

        public Builder setIsMultiDisplay(boolean isMultiDisplay) {
            mIsMultiDisplay = isMultiDisplay;
            return this;
        }

        public Builder setDotRendererCache(SparseArray<DotRenderer> dotRendererCache) {
            mDotRendererCache = dotRendererCache;
            return this;
        }

        public Builder setWindowBounds(WindowBounds bounds) {
            mWindowBounds = bounds;
            return this;
        }

        public Builder setTransposeLayoutWithOrientation(boolean transposeLayoutWithOrientation) {
            mTransposeLayoutWithOrientation = transposeLayoutWithOrientation;
            return this;
        }

        public Builder setGestureMode(boolean isGestureMode) {
            mIsGestureMode = isGestureMode;
            return this;
        }

        public Builder withDimensionsOverride(Consumer<DeviceProfile> overrideProvider) {
            mOverrideProvider = overrideProvider;
            return this;
        }

        /**
         * Set the viewScaleProvider for the builder
         *
         * @param viewScaleProvider The viewScaleProvider to be set for the
         *                          DeviceProfile
         * @return This builder
         */
        @NonNull
        public Builder setViewScaleProvider(@Nullable ViewScaleProvider viewScaleProvider) {
            mViewScaleProvider = viewScaleProvider;
            return this;
        }

        /**
         * Set the isTransientTaskbar for the builder
         * @return This Builder
         */
        public Builder setIsTransientTaskbar(boolean isTransientTaskbar) {
            mIsTransientTaskbar = isTransientTaskbar;
            return this;
        }

        /**
         * Set the displayOptionSpec for the builder for secondary displays
         * @return This Builder
         */
        public Builder setSecondaryDisplayOptionSpec() {
            mDisplayOptionSpec = createDisplayOptionSpec(mContext, mInfo,
                    mWindowBounds.isLandscape());
            return this;
        }

        private Builder setDisplayOptionSpec(DisplayOptionSpec displayOptionSpec) {
            mDisplayOptionSpec = displayOptionSpec;
            return this;
        }

        public DeviceProfile build() {
            if (mWindowBounds == null) {
                throw new IllegalArgumentException("Window bounds not set");
            }
            if (mTransposeLayoutWithOrientation == null) {
                mTransposeLayoutWithOrientation =
                        !(mInfo.isTablet(mWindowBounds) || mInv.isFixedLandscape);
            }
            if (mIsGestureMode == null) {
                mIsGestureMode = mInfo.getNavigationMode().hasGestures;
            }
            if (mDotRendererCache == null) {
                mDotRendererCache = new SparseArray<>();
            }
            if (mViewScaleProvider == null) {
                mViewScaleProvider = DEFAULT_PROVIDER;
            }
            if (mOverrideProvider == null) {
                mOverrideProvider = DEFAULT_DIMENSION_PROVIDER;
            }
            if (mDisplayOptionSpec == null) {
                mDisplayOptionSpec = createDefaultDisplayOptionSpec(mInfo, mWindowBounds,
                        mIsMultiDisplay, mInv);
            }
            return new DeviceProfile(mContext, mInv, mInfo, mWMProxy, mThemeManager,
                    mWindowBounds, mDotRendererCache,
                    mIsMultiWindowMode, mTransposeLayoutWithOrientation, mIsMultiDisplay,
                    mIsGestureMode, mViewScaleProvider, mOverrideProvider, mIsTransientTaskbar,
                    mDisplayOptionSpec);
        }

        @VisibleForTesting
        static DisplayOptionSpec createDefaultDisplayOptionSpec(DisplayController.Info info,
                WindowBounds windowBounds, boolean isMultiDisplay, InvariantDeviceProfile inv) {
            boolean isTwoPanels = info.isTablet(windowBounds) && isMultiDisplay;
            boolean isLandscape = windowBounds.isLandscape();
            return new DisplayOptionSpec(inv, isTwoPanels, isLandscape);
        }
    }
}
