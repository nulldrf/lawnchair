/*
 * Copyright (C) 2022 The Android Open Source Project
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
package com.android.launcher3.allapps;

import static com.android.launcher3.Flags.enableExpandingPauseWorkButton;
import static com.android.launcher3.allapps.ActivityAllAppsContainerView.AdapterHolder.MAIN;
import static com.android.launcher3.allapps.ActivityAllAppsContainerView.AdapterHolder.SEARCH;
import static com.android.launcher3.allapps.ActivityAllAppsContainerView.AdapterHolder.WORK;
import static com.android.launcher3.allapps.BaseAllAppsAdapter.VIEW_TYPE_PRIVATE_SPACE_HEADER;
import static com.android.launcher3.allapps.BaseAllAppsAdapter.VIEW_TYPE_WORK_DISABLED_CARD;
import static com.android.launcher3.allapps.BaseAllAppsAdapter.VIEW_TYPE_WORK_EDU_CARD;
import static com.android.launcher3.logging.StatsLogManager.LauncherEvent.LAUNCHER_ALLAPPS_COUNT;
import static com.android.launcher3.logging.StatsLogManager.LauncherEvent.LAUNCHER_ALLAPPS_TAP_ON_PERSONAL_TAB;
import static com.android.launcher3.logging.StatsLogManager.LauncherEvent.LAUNCHER_ALLAPPS_TAP_ON_WORK_TAB;
import static com.android.launcher3.util.Executors.MAIN_EXECUTOR;
import static com.android.launcher3.util.Executors.UI_HELPER_EXECUTOR;
import static com.android.launcher3.util.ScrollableLayoutManager.PREDICTIVE_BACK_MIN_SCALE;
import static com.android.launcher3.views.RecyclerViewFastScroller.FastScrollerLocation.ALL_APPS_SCROLLER;
import static com.android.window.flags2.Flags.predictiveBackThreeButtonNav;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Path.Direction;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.Process;
import android.os.UserManager;
import android.util.AttributeSet;
import android.util.Log;
import android.util.SparseArray;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.RelativeLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.Px;
import androidx.annotation.VisibleForTesting;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.graphics.ColorUtils;
import androidx.core.math.MathUtils;
import androidx.core.util.Consumer;
import androidx.recyclerview.widget.RecyclerView;

import com.android.launcher3.DeviceProfile;
import com.android.launcher3.DeviceProfile.OnDeviceProfileChangeListener;
import com.android.launcher3.DragSource;
import com.android.launcher3.DropTarget.DragObject;
import com.android.launcher3.ExtendedEditText;
import com.android.launcher3.Flags;
import com.android.launcher3.Insettable;
import com.android.launcher3.InsettableFrameLayout;
import com.android.launcher3.Launcher;
import com.android.launcher3.R;
import com.android.launcher3.Utilities;
import com.android.launcher3.Workspace;
import com.android.launcher3.allapps.BaseAllAppsAdapter.AdapterItem;
import com.android.launcher3.allapps.search.AllAppsSearchUiDelegate;
import com.android.launcher3.allapps.search.DefaultSearchAdapterProvider;
import com.android.launcher3.allapps.search.SearchAdapterProvider;
import com.android.launcher3.config.FeatureFlags;
import com.android.launcher3.keyboard.FocusedItemDecorator;
import com.android.launcher3.keyboard.ViewGroupFocusHelper;
import com.android.launcher3.model.StringCache;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.pm.UserCache;
import com.android.launcher3.util.UserIconInfo;
import com.android.launcher3.pageindicators.PageIndicatorDots;
import com.android.launcher3.recyclerview.AllAppsRecyclerViewPool;
import com.android.launcher3.util.ItemInfoMatcher;
import com.android.launcher3.util.Preconditions;
import com.android.launcher3.util.Themes;
import com.android.launcher3.views.ActivityContext;
import com.android.launcher3.views.BaseDragLayer;
import com.android.launcher3.views.RecyclerViewFastScroller;
import com.android.launcher3.views.ScrimView;
import com.android.launcher3.workprofile.PersonalWorkSlidingTabStrip;
import com.android.systemui.plugins.AllAppsRow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

import app.lawnchair.data.tab.DrawerTab;
import app.lawnchair.preferences2.PreferenceCacheExtensionsKt;
import static com.topjohnwu.superuser.internal.Utils.context;
import app.lawnchair.allapps.DrawerWallpaperBlurHelper;
import app.lawnchair.allapps.HorizontalAppsPageCalculator;
import app.lawnchair.allapps.HorizontalPageSnapper;
import app.lawnchair.allapps.HorizontalPagedAppsLayoutManager;
import app.lawnchair.allapps.LawnchairAlphabeticalAppsList;
import app.lawnchair.font.FontManager;
import app.lawnchair.preferences2.PreferenceManager2;
import app.lawnchair.theme.color.tokens.ColorTokens;
import app.lawnchair.util.LawnchairUtilsKt;
import app.lawnchair.ui.StretchRecyclerViewContainer;
import com.android.launcher3.util.ComponentKey;

public class ActivityAllAppsContainerView<T extends Context & ActivityContext>
        extends StretchRecyclerViewContainer implements DragSource, Insettable,
        OnDeviceProfileChangeListener, PersonalWorkSlidingTabStrip.OnActivePageChangedListener,
        ScrimView.ScrimDrawingController {

    private static final String TAG = "ActivityAllAppsContainerView";
    public static final float PULL_MULTIPLIER = .02f;
    public static final float FLING_VELOCITY_MULTIPLIER = 1200f;
    protected static final String BUNDLE_KEY_CURRENT_PAGE = "launcher.allapps.current_page";
    private static final long DEFAULT_SEARCH_TRANSITION_DURATION_MS = 300;
    private static final boolean DEBUG_HEADER_PROTECTION = false;

    protected final T mActivityContext;
    protected final List<AdapterHolder> mAH;
    protected final Predicate<ItemInfo> mPersonalMatcher = info -> {
        if (info == null) {
            return false;
        }
        if (Process.myUserHandle().equals(info.user)) {
            return true;
        }
        UserIconInfo userIconInfo = UserCache.getInstance(getContext()).getUserInfo(info.user);
        return userIconInfo.isCloned();
    }; // Lawnchair: Show app from clone profile
    protected WorkProfileManager mWorkManager;
    protected final PrivateProfileManager mPrivateProfileManager;
    protected final Point mFastScrollerOffset = new Point();
    protected int mScrimColor;
    protected final float mHeaderThreshold;
    protected final AllAppsSearchUiDelegate mSearchUiDelegate;

    private final SearchTransitionController mSearchTransitionController;
    private final Paint mHeaderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mBlurPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect mBlurSrcRect = new Rect();
    private final Rect mBlurDstRect = new Rect();
    private final Rect mInsets = new Rect();
    private final AllAppsStore<T> mAllAppsStore;
    private final RecyclerView.OnScrollListener mScrollListener =
            new RecyclerView.OnScrollListener() {
                @Override
                public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                    updateHeaderScroll(recyclerView.computeVerticalScrollOffset());
                }
            };
    private final Paint mNavBarScrimPaint;
    private final int mHeaderProtectionColor;
    private final int mPrivateSpaceBottomExtraSpace;
    private final Path mTmpPath = new Path();
    private final RectF mTmpRectF = new RectF();
    protected AllAppsPagedView mViewPager;
    protected FloatingHeaderView mHeader;
    protected final List<AllAppsRow> mAdditionalHeaderRows = new ArrayList<>();
    protected View mBottomSheetBackground;
    protected RecyclerViewFastScroller mFastScroller;
    private ConstraintLayout mFastScrollLetterLayout;

    protected View mSearchContainer;
    protected SearchUiManager mSearchUiManager;
    protected boolean mUsingTabs;
    protected RecyclerViewFastScroller mTouchHandler;

    private boolean mIsSearching;
    private boolean mSearchExitInProgress;
    boolean showFastScroller;
    private boolean mIsHorizontalDrawer;
    @Nullable private PageIndicatorDots mHorizontalPageIndicator;
    private int mHorizontalPageIndicatorHeight;
    private int mHorizontalPageIndicatorBottomMargin;
    private boolean mRebindAdaptersAfterSearchAnimation;
    private int mNavBarScrimHeight = 0;
    private boolean mSearchContainerAnimating = false;
    private boolean mSearchContainerAnimatingToTop = false;
    private int mLastSearchContainerHeight = 0;
    private int mHeaderRVClipTop = 0;
    public SearchRecyclerView mSearchRecyclerView;
    protected SearchAdapterProvider<?> mMainAdapterProvider;
    private View mBottomSheetHandleArea;
    private View mBottomSheetHandle;
    private boolean mHasWorkApps;
    private boolean mHasPrivateApps;
    private final List<DrawerTab> mCustomDrawerTabs = new ArrayList<>();
    private final List<AdapterHolder> mCustomTabHolders = new ArrayList<>();
    private boolean mLastHasWorkApps;
    private List<DrawerTab> mLastBoundCustomTabs = new ArrayList<>();
    private float[] mBottomSheetCornerRadii;
    private ScrimView mScrimView;
    private int mHeaderColor;
    private int mBottomSheetBackgroundColorLegacy;
    private int mTabsProtectionAlpha;
    @Nullable private AllAppsTransitionController mAllAppsTransitionController;

    private final PreferenceManager2 pref2;

    private int mCachedBottomSheetBgColor;

    // -----------------------------------------------------------------------
    // HokoBlur drawer background
    //
    // Computed once per wallpaper/rotation/page-offset/intensity change event
    // on a background thread via DrawerWallpaperBlurHelper, then drawn every
    // frame from drawOnScrimWithScaleAndBottomOffset(). No per-frame GPU
    // readback, no PixelCopy, no Choreographer loop — zero overhead while
    // scrolling.
    // -----------------------------------------------------------------------
    @Nullable private Bitmap mBlurBitmap;
    private int mBlurRequestId = 0;
    private int mBlurTargetWidth = -1;
    private int mBlurTargetHeight = -1;
    private int mBlurDisplayRotation = -1;

    public ActivityAllAppsContainerView(Context context) {
        this(context, null);
    }

    public ActivityAllAppsContainerView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ActivityAllAppsContainerView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        mActivityContext = ActivityContext.lookupContext(context);
        mAllAppsStore = new AllAppsStore<>(mActivityContext);

        pref2 = PreferenceManager2.getInstance(mActivityContext);

        mScrimColor = ColorTokens.AllAppsScrimColor.resolveColor(context);
        mHeaderThreshold = getResources().getDimensionPixelSize(
                R.dimen.dynamic_grid_cell_border_spacing);
        mHeaderProtectionColor = ColorTokens.AllAppsHeaderProtectionColor.resolveColor(context);

        mWorkManager = new WorkProfileManager(
                mActivityContext.getSystemService(UserManager.class),
                this,
                mActivityContext.getStatsLogManager(),
                UserCache.INSTANCE.get(mActivityContext));
        mPrivateProfileManager = new PrivateProfileManager(
                mActivityContext.getSystemService(UserManager.class),
                this,
                mActivityContext.getStatsLogManager(),
                UserCache.INSTANCE.get(mActivityContext));
        mPrivateSpaceBottomExtraSpace = context.getResources().getDimensionPixelSize(
                R.dimen.ps_extra_bottom_padding);
        mAH = Arrays.asList(null, null, null);
        mNavBarScrimPaint = new Paint();
        mNavBarScrimPaint.setColor(Themes.getNavBarScrimColor(mActivityContext));

        AllAppsStore.OnUpdateListener onAppsUpdated = this::onAppsUpdated;
        mAllAppsStore.addUpdateListener(onAppsUpdated);

        setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus && getActiveRecyclerView() != null) {
                getActiveRecyclerView().requestFocus();
            }
        });
        mSearchUiDelegate = createSearchUiDelegate();
        initContent();

        mSearchTransitionController = new SearchTransitionController(this);
    }

    protected AllAppsSearchUiDelegate createSearchUiDelegate() {
        return new AllAppsSearchUiDelegate(this);
    }

    public AllAppsSearchUiDelegate getSearchUiDelegate() {
        return mSearchUiDelegate;
    }

    protected void initContent() {
        mIsHorizontalDrawer = PreferenceCacheExtensionsKt.firstCached(
                pref2.getDrawerHorizontalScroll());
        showFastScroller = PreferenceCacheExtensionsKt.firstCached(pref2.getShowScrollbar())
                && !mIsHorizontalDrawer;
        mHorizontalPageIndicatorHeight = getResources().getDimensionPixelSize(
                R.dimen.all_apps_horizontal_page_indicator_height);
        mHorizontalPageIndicatorBottomMargin = getResources().getDimensionPixelSize(
                R.dimen.all_apps_horizontal_page_indicator_bottom_margin);

        mMainAdapterProvider = mSearchUiDelegate.createMainAdapterProvider();
        refreshCustomDrawerTabs();

        mAH.set(AdapterHolder.MAIN, new AdapterHolder(AdapterHolder.MAIN,
                new LawnchairAlphabeticalAppsList<>(mActivityContext,
                        mAllAppsStore, null, mPrivateProfileManager)));
        mAH.set(AdapterHolder.WORK, new AdapterHolder(AdapterHolder.WORK,
                new LawnchairAlphabeticalAppsList<>(mActivityContext, mAllAppsStore, mWorkManager, null)));
        mAH.set(SEARCH, new AdapterHolder(SEARCH,
                new LawnchairAlphabeticalAppsList<>(mActivityContext, mAllAppsStore, null, null)));

        getLayoutInflater().inflate(R.layout.all_apps_content, this);
        mHeader = findViewById(R.id.all_apps_header);
        mAdditionalHeaderRows.clear();
        mAdditionalHeaderRows.addAll(getAdditionalHeaderRows());
        mBottomSheetBackground = findViewById(R.id.bottom_sheet_background);
        mBottomSheetHandleArea = findViewById(R.id.bottom_sheet_handle_area);
        mBottomSheetHandle = findViewById(R.id.bottom_sheet_handle);
        if (mBottomSheetHandle != null) {
            mBottomSheetHandle.setBackground(
                    app.lawnchair.theme.drawable.DrawableTokens.BottomSheetDragHandle
                            .resolve(getContext()));
        }
        mSearchRecyclerView = findViewById(R.id.search_results_list_view);
        mHorizontalPageIndicator = findViewById(R.id.all_apps_horizontal_page_indicator);
        if (mHorizontalPageIndicator != null) {
            mHorizontalPageIndicator.setShouldAutoHide(false);
            mHorizontalPageIndicator.setPaintColor(Themes.getColorAccent(getContext()));
        }
        mFastScroller = findViewById(R.id.fast_scroller);
        mFastScroller.setPopupView(findViewById(R.id.fast_scroller_popup));
        mFastScroller.setVisibility(showFastScroller ? VISIBLE : INVISIBLE);
        mFastScrollLetterLayout = findViewById(R.id.scroll_letter_layout);
        setClipChildren(false);

        mSearchContainer = inflateSearchBar();
        if (!isSearchBarFloating()) {
            addView(mSearchContainer);
            mSearchContainer.setFocusedByDefault(true);
        }
        mSearchUiManager = (SearchUiManager) mSearchContainer;
    }

    public List<AllAppsRow> getAdditionalHeaderRows() {
        return List.of();
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();

        mAH.get(SEARCH).setup(mSearchRecyclerView, itemInfo -> false);
        rebindAdapters(true /* force */);
        float cornerRadius = Themes.getDialogCornerRadius(getContext());
        mBottomSheetCornerRadii = new float[]{
                cornerRadius, cornerRadius,
                cornerRadius, cornerRadius,
                0, 0,
                0, 0
        };

        mBottomSheetBackgroundColorLegacy = ColorTokens.SurfaceDimColor.resolveColor(getContext());
        updateBottomSheetBackgroundColor();
        updateBackgroundVisibility(mActivityContext.getDeviceProfile());
        mSearchUiManager.initializeSearch(this);

        View searchEditText = mSearchUiManager.getEditText();
        if (searchEditText != null) {
            searchEditText.getViewTreeObserver().addOnGlobalFocusChangeListener(
                    (oldFocus, newFocus) -> {
                        if (newFocus == searchEditText) {
                            animateSearchContainerForSearchState(
                                    true, DEFAULT_SEARCH_TRANSITION_DURATION_MS);
                        } else if (oldFocus == searchEditText
                                && (!isSearching() || mSearchExitInProgress)) {
                            animateSearchContainerForSearchState(
                                    false, DEFAULT_SEARCH_TRANSITION_DURATION_MS);
                        }
                    });
        }

        // Kick off the initial blur computation on a background thread.
        applyDrawerHokoBlur();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (isSearchBarFloating()) {
            mActivityContext.getDragLayer().addView(mSearchContainer);
            mSearchUiDelegate.onInitializeSearchBar();
        }
        mActivityContext.addOnDeviceProfileChangeListener(this);
        // LC-Note: retry blur here — WallpaperManager.getWallpaperFile() can
        // return null before the window token is live on some devices. A second
        // attempt once attached succeeds. Cheap no-op if already cached.
        applyDrawerHokoBlur();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        mActivityContext.removeOnDeviceProfileChangeListener(this);
    }

    public SearchUiManager getSearchUiManager() { return mSearchUiManager; }

    public View getSearchView() { return mSearchContainer; }

    /** Clears displayed search results. */
    public void onClearSearchResult() {
        getMainAdapterProvider().clearHighlightedItem();
        ExtendedEditText editText = mSearchUiManager.getEditText();
        // An empty, focused query is still an active search session.
        boolean keepSearchFocus = editText != null && editText.isFocused()
                && Utilities.trim(editText.getText()).isEmpty();
        animateToSearchState(false, DEFAULT_SEARCH_TRANSITION_DURATION_MS, keepSearchFocus);
        rebindAdapters();
    }

    public void setSearchResults(ArrayList<AdapterItem> results) {
        getMainAdapterProvider().clearHighlightedItem();
        if (getSearchResultList().setSearchResults(results)) {
            getSearchRecyclerView().onSearchResultsChanged();
        }
        if (results != null) {
            animateToSearchState(true);
        }
    }

    public void setSearchResults(ArrayList<AdapterItem> results, int searchResultCode) {
        setSearchResults(results);
        mSearchUiDelegate.onSearchResultsChanged(results, searchResultCode);
    }

    private void animateToSearchState(boolean goingToSearch) {
        animateToSearchState(goingToSearch, DEFAULT_SEARCH_TRANSITION_DURATION_MS);
    }

    public void setAllAppsTransitionController(
            AllAppsTransitionController allAppsTransitionController) {
        mAllAppsTransitionController = allAppsTransitionController;
    }

    void animateToSearchState(boolean goingToSearch, long durationMs) {
        animateToSearchState(goingToSearch, durationMs, false);
    }

    private void animateToSearchState(boolean goingToSearch, long durationMs,
            boolean keepSearchFocus) {
        if (!mSearchTransitionController.isRunning() && goingToSearch == isSearching()) {
            return;
        }
        mSearchExitInProgress = !goingToSearch;
        mFastScroller.setVisibility(goingToSearch || !showFastScroller ? INVISIBLE : VISIBLE);
        if (goingToSearch && mHorizontalPageIndicator != null) {
            mHorizontalPageIndicator.setVisibility(GONE);
        }
        if (goingToSearch) {
            mWorkManager.onActivePageChanged(SEARCH);
        } else if (mAllAppsTransitionController != null) {
            mAllAppsTransitionController.animateAllAppsToNoScale();
            mFastScroller.setVisibility(showFastScroller ? VISIBLE : INVISIBLE);
        }
        // Keep the search bar pinned at the top (and content laid out below it) when
        // clearing the query while the search input remains focused.
        animateSearchContainerForSearchState(goingToSearch || keepSearchFocus, durationMs);
        mSearchTransitionController.animateToState(goingToSearch, durationMs, () -> {
            mIsSearching = goingToSearch;
            updateSearchResultsVisibility();
            int previousPage = getCurrentPage();
            if (mRebindAdaptersAfterSearchAnimation) {
                rebindAdapters(false);
                mRebindAdaptersAfterSearchAnimation = false;
            }
            if (goingToSearch) {
                mSearchUiDelegate.onAnimateToSearchStateCompleted();
                mSearchExitInProgress = false;
            } else {
                setSearchResults(null);
                if (mViewPager != null) {
                    mViewPager.setCurrentPage(previousPage);
                }
                onActivePageChanged(previousPage, keepSearchFocus);
                mSearchExitInProgress = false;
            }
        });
    }

    private void animateSearchContainerForSearchState(boolean searchBarAtTop, long durationMs) {
        boolean searchBarAtBottom = PreferenceCacheExtensionsKt.firstCached(
                pref2.getAppDrawerSearchBarAtBottom());
        if (!searchBarAtBottom || isSearchBarFloating() || isAppDrawerSearchBarHidden()) return;
        if (mSearchContainer.getHeight() == 0) return;
        updateContentTopMarginForSearchState(searchBarAtTop);
        float targetTranslationY = getSearchContainerRestingTranslationY(searchBarAtTop);
        if (mSearchContainerAnimating && mSearchContainerAnimatingToTop == searchBarAtTop) {
            return;
        }
        if (!mSearchContainerAnimating
                && Math.abs(mSearchContainer.getTranslationY() - targetTranslationY) < 0.5f) {
            mSearchContainer.setTranslationY(targetTranslationY);
            updateRecyclerViewClipBounds();
            return;
        }
        mSearchContainer.animate().setListener(null).cancel();
        mSearchContainerAnimating = true;
        mSearchContainerAnimatingToTop = searchBarAtTop;
        updateRecyclerViewClipBounds();
        mSearchContainer.animate()
                .translationY(targetTranslationY)
                .setDuration(durationMs)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        mSearchContainerAnimating = false;
                        mSearchContainer.animate().setListener(null);
                        updateRecyclerViewClipBounds();
                    }

                    @Override
                    public void onAnimationCancel(Animator animation) {
                        mSearchContainerAnimating = false;
                        mSearchContainer.animate().setListener(null);
                        updateRecyclerViewClipBounds();
                    }
                })
                .start();
    }

    private void updateContentTopMarginForSearchState(boolean searching) {
        if (isAppDrawerSearchBarHidden()) return;
        boolean showTabs = mUsingTabs;
        if (isSearchBarFloating()) {
            alignParentTop(getAppsRecyclerViewContainer(), showTabs);
            alignParentTop(getSearchRecyclerView(), false);
            alignParentTop(mHeader, false);
            requestLayout();
        } else {
            boolean changed = layoutBelowSearchContainer(
                    getAppsRecyclerViewContainer(), showTabs, searching);
            changed |= layoutBelowSearchContainer(getSearchRecyclerView(), false, searching);
            changed |= layoutBelowSearchContainer(mHeader, false, searching);
            if (changed) {
                requestLayout();
            }
        }
    }

    private float getSearchContainerRestingTranslationY(boolean searching) {
        if (searching) {
            // Return to the search container's exact natural top position (translationY = 0),
            // matching the standard top-search-bar layout identically.
            return 0f;
        } else {
            int bottomInset = Math.max(mInsets.bottom, mNavBarScrimHeight);
            int desiredBottom = getHeight() - bottomInset;
            return Math.max(0f, desiredBottom - mSearchContainer.getBottom());
        }
    }

    public boolean shouldContainerScroll(MotionEvent ev) {
        BaseDragLayer dragLayer = mActivityContext.getDragLayer();
        if (dragLayer.isEventOverView(mSearchContainer, ev)) {
            View editText = mSearchUiManager.getEditText();
            if (editText != null && dragLayer.isEventOverView(editText, ev)) {
                return !editText.canScrollVertically(-1);
            }
            return true;
        }
        if (dragLayer.isEventOverView(mBottomSheetHandleArea, ev)) return true;
        AllAppsRecyclerView rv = getActiveRecyclerView();
        if (rv == null) return true;
        if (rv.getScrollbar() != null
                && rv.getScrollbar().getThumbOffsetY() >= 0
                && dragLayer.isEventOverView(rv.getScrollbar(), ev)) {
            return false;
        }
        if (!dragLayer.isEventOverView(getVisibleContainerView(), ev)) return true;
        return rv.shouldContainerScroll(ev, dragLayer);
    }

    public void reset(boolean animate) { reset(animate, true); }

    public void reset(boolean animate, boolean exitSearch) {
        // Scroll Main and Work RV to top. Search RV is done in `resetSearch`.
        if (!PreferenceCacheExtensionsKt.firstCached(pref2.getRememberPosition())) {
            for (int i = 0; i < mAH.size(); i++) {
                if (i != SEARCH && mAH.get(i).mRecyclerView != null) {
                    mAH.get(i).mRecyclerView.scrollToTop();
                }
            }
            for (AdapterHolder holder : mCustomTabHolders) {
                if (holder.mRecyclerView != null) {
                    holder.mRecyclerView.scrollToTop();
                }
            }
        }
        if (mTouchHandler != null) mTouchHandler.endFastScrolling();
        if (mHeader != null && mHeader.getVisibility() == VISIBLE) mHeader.reset(animate);
        updateBackgroundVisibility(mActivityContext.getDeviceProfile());
        // Reset the base recycler view after transitioning home.
        int headerScrollOffset = mHeader != null
                && PreferenceCacheExtensionsKt.firstCached(pref2.getRememberPosition())
                ? mHeader.getCurrentRVScrollOffset() : 0;
        if (mSearchUiManager.getEditText() != null && !isSearching()
                && headerScrollOffset > 0 && headerScrollOffset <= mHeaderThreshold) {
            float prog = Utilities.boundToRange(
                    (float) headerScrollOffset / mHeaderThreshold, 0f, 1f);
            mSearchUiManager.setBackgroundVisibility(true, 1 - prog);
        }
        updateHeaderScroll(headerScrollOffset);
        if (exitSearch) {
            MAIN_EXECUTOR.getHandler().post(mSearchUiManager::resetSearch);
        }
        if (isSearching()) mWorkManager.reset();
    }

    public void resetAndScrollToPrivateSpaceHeader() {
        animateToSearchState(false, 0);
        MAIN_EXECUTOR.getHandler().post(() -> {
            mSearchUiManager.resetSearch();
            switchToTab(ActivityAllAppsContainerView.AdapterHolder.MAIN);
            if (mPrivateProfileManager != null) {
                mPrivateProfileManager.scrollForHeaderToBeVisibleInContainer(
                        getActiveAppsRecyclerView(),
                        getPersonalAppList().getAdapterItems(),
                        mPrivateProfileManager.getPsHeaderHeight(),
                        mActivityContext.getDeviceProfile().getAllAppsProfile().getCellHeightPx());
            }
        });
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        mSearchUiManager.preDispatchKeyEvent(event);
        return super.dispatchKeyEvent(event);
    }

    public String getDescription() {
        if (!mUsingTabs && isSearching()) {
            return getContext().getString(R.string.all_apps_search_results);
        } else {
            StringCache cache = mActivityContext.getStringCache();
            if (mUsingTabs) {
                int currentPage = getCurrentPage();
                int customIndex = getCustomTabIndexForPage(currentPage);
                if (customIndex >= 0 && customIndex < mCustomDrawerTabs.size()) {
                    return mCustomDrawerTabs.get(customIndex).getName();
                }
                if (mHasWorkApps && !isPersonalTab()) {
                    if (cache != null) {
                        return cache.allAppsWorkTabAccessibility;
                    } else {
                        return getContext().getString(R.string.all_apps_button_work_label);
                    }
                }
            }
            return getContext().getString(R.string.all_apps_button_label);
        }
    }

    public boolean isSearching() { return mIsSearching; }

    public boolean shouldBackExitSearch() { return isSearching(); }

    @Override
    public void onActivePageChanged(int currentActivePage) {
        onActivePageChanged(currentActivePage, false);
    }

    private void onActivePageChanged(int currentActivePage, boolean keepSearchFocus) {
        if (mSearchTransitionController.isRunning()) {
            // Will be called at the end of the animation.
            return;
        }
        boolean searching = isSearching();
        if (!searching && !keepSearchFocus) {
            mActivityContext.hideKeyboard();
        }
        AdapterHolder activeHolder = searching
                ? mAH.get(SEARCH)
                : getHolderForTabPage(currentActivePage);
        if (activeHolder != null && activeHolder.mRecyclerView != null) {
            activeHolder.mRecyclerView.bindFastScrollbar(mFastScroller, ALL_APPS_SCROLLER);
        }
        updateHeaderActiveRV(searching, currentActivePage);
        reset(true /* animate */, !searching && !keepSearchFocus /* exitSearch */);
        if (searching) {
            mWorkManager.onActivePageChanged(SEARCH);
        } else if (mHasWorkApps && currentActivePage == AdapterHolder.WORK) {
            mWorkManager.onActivePageChanged(AdapterHolder.WORK);
        } else {
            mWorkManager.onActivePageChanged(AdapterHolder.MAIN);
        }
        updateHorizontalPageIndicatorBottomMargin();
        updateHorizontalPageIndicatorForActiveTab();
    }

    private void updateHeaderActiveRV(boolean searching, int activePage) {
        if (searching) {
            mHeader.setActiveRV(SEARCH);
            return;
        }
        if (activePage == AdapterHolder.MAIN) {
            mHeader.setActiveRV(AdapterHolder.MAIN);
        } else if (mHasWorkApps && activePage == AdapterHolder.WORK) {
            mHeader.setActiveRV(AdapterHolder.WORK);
        } else {
            AdapterHolder activeHolder = getHolderForTabPage(activePage);
            mHeader.setActiveCustomRV(activeHolder != null ? activeHolder.mRecyclerView : null);
        }
    }

    protected void rebindAdapters() { rebindAdapters(false); }

    protected void rebindAdapters(boolean force) {
        Log.d(TAG, "rebindAdapters: force: " + force);
        if (mSearchTransitionController.isRunning()) {
            mRebindAdaptersAfterSearchAnimation = true;
            return;
        }
        updateSearchResultsVisibility();
        refreshCustomDrawerTabs();

        boolean showTabs = shouldShowTabs();
        boolean tabsConfigChanged = (showTabs != mUsingTabs)
                || (mHasWorkApps != mLastHasWorkApps)
                || !mCustomDrawerTabs.equals(mLastBoundCustomTabs);
        if (!tabsConfigChanged && !force) {
            Log.d(TAG, "rebindAdapters: Not needed.");
            return;
        }
        mLastHasWorkApps = mHasWorkApps;
        mLastBoundCustomTabs = new ArrayList<>(mCustomDrawerTabs);

        replaceAppsRVContainer(showTabs);
        mUsingTabs = showTabs;

        mAllAppsStore.unregisterIconContainer(mAH.get(AdapterHolder.MAIN).mRecyclerView);
        mAllAppsStore.unregisterIconContainer(mAH.get(AdapterHolder.WORK).mRecyclerView);
        mAllAppsStore.unregisterIconContainer(mAH.get(AdapterHolder.SEARCH).mRecyclerView);
        for (AdapterHolder holder : mCustomTabHolders) {
            mAllAppsStore.unregisterIconContainer(holder.mRecyclerView);
        }

        final AllAppsRecyclerView mainRecyclerView;
        final AllAppsRecyclerView workRecyclerView;
        final Set<ComponentKey> hiddenFromMain = DrawerTab.hiddenFromMainKeys(mCustomDrawerTabs);
        final Predicate<ItemInfo> mainMatcher = withHiddenExcluded(
                mHasWorkApps ? mPersonalMatcher : (info -> true), hiddenFromMain);

        if (mUsingTabs) {
            boolean hasCustomTabs = !mCustomDrawerTabs.isEmpty();
            int baseTabs = mHasWorkApps ? 2 : 1;
            int totalTabs = baseTabs + mCustomDrawerTabs.size();

            // Match AllAppsPagedView children count to totalTabs.
            while (mViewPager.getChildCount() < totalTabs) {
                View rv = getLayoutInflater().inflate(R.layout.all_apps_rv_layout, mViewPager, false);
                mViewPager.addView(rv);
            }
            while (mViewPager.getChildCount() > totalTabs) {
                mViewPager.removeViewAt(mViewPager.getChildCount() - 1);
            }

            mainRecyclerView = (AllAppsRecyclerView) mViewPager.getChildAt(0);
            mAH.get(AdapterHolder.MAIN).setup(mainRecyclerView, mainMatcher);

            if (mHasWorkApps) {
                workRecyclerView = (AllAppsRecyclerView) mViewPager.getChildAt(1);
                Predicate<ItemInfo> workMatcher = withHiddenExcluded(
                        mWorkManager.getItemInfoMatcher(), hiddenFromMain);
                mAH.get(AdapterHolder.WORK).setup(workRecyclerView, workMatcher);
                workRecyclerView.setId(R.id.apps_list_view_work);
                if (enableExpandingPauseWorkButton()
                        || FeatureFlags.ENABLE_EXPANDING_PAUSE_WORK_BUTTON.get()) {
                    mAH.get(AdapterHolder.WORK).mRecyclerView.addOnScrollListener(
                            mWorkManager.newScrollListener());
                }
            } else {
                workRecyclerView = null;
                mAH.get(AdapterHolder.WORK).mRecyclerView = null;
            }

            // Prepare custom tab holders.
            while (mCustomTabHolders.size() < mCustomDrawerTabs.size()) {
                int idx = mCustomTabHolders.size();
                mCustomTabHolders.add(new AdapterHolder(
                        AdapterHolder.CUSTOM_BASE + idx,
                        new LawnchairAlphabeticalAppsList<>(
                                mActivityContext, mAllAppsStore, null, null, true)));
            }
            while (mCustomTabHolders.size() > mCustomDrawerTabs.size()) {
                AdapterHolder removed = mCustomTabHolders.remove(mCustomTabHolders.size() - 1);
                removed.mRecyclerView = null;
            }

            for (int i = 0; i < mCustomDrawerTabs.size(); i++) {
                DrawerTab tab = mCustomDrawerTabs.get(i);
                AllAppsRecyclerView customRv = (AllAppsRecyclerView) mViewPager.getChildAt(baseTabs + i);
                AdapterHolder holder = mCustomTabHolders.get(i);
                if (holder.mAppsList instanceof LawnchairAlphabeticalAppsList<T> lcList) {
                    lcList.setCustomTabFolders(tab.getFolders());
                }
                holder.setup(customRv, tab.createItemInfoMatcher());
                customRv.setRecycledViewPool(mAllAppsStore.getRecyclerViewPool());
            }

            PersonalWorkSlidingTabStrip tabStrip = mHeader.getTabLayout();
            if (hasCustomTabs) {
                List<PersonalWorkSlidingTabStrip.TabItem> tabItems = new ArrayList<>(totalTabs);
                tabItems.add(new PersonalWorkSlidingTabStrip.TabItem(
                        PersonalWorkSlidingTabStrip.KEY_MAIN,
                        getContext().getString(R.string.all_apps_label),
                        R.id.tab_personal));
                if (mHasWorkApps) {
                    tabItems.add(new PersonalWorkSlidingTabStrip.TabItem(
                            PersonalWorkSlidingTabStrip.KEY_WORK,
                            getContext().getString(R.string.all_apps_work_tab),
                            R.id.tab_work));
                }
                for (DrawerTab tab : mCustomDrawerTabs) {
                    tabItems.add(new PersonalWorkSlidingTabStrip.TabItem(
                            tab.getId(),
                            tab.getName(),
                            View.generateViewId()));
                }
                tabStrip.setCustomTabs(tabItems);
            }

            mViewPager.getPageIndicator().setActiveMarker(AdapterHolder.MAIN);
            int tabCount = tabStrip.getTabCount();
            for (int i = 0; i < tabCount; i++) {
                final int pageIndex = i;
                View tabButton = tabStrip.getTabAt(i);
                if (tabButton == null) continue;
                tabButton.setOnClickListener((View view) -> {
                    if (mViewPager.snapToPage(pageIndex)) {
                        if (pageIndex == AdapterHolder.MAIN) {
                            mActivityContext.getStatsLogManager().logger()
                                    .log(LAUNCHER_ALLAPPS_TAP_ON_PERSONAL_TAB);
                        } else if (mHasWorkApps && pageIndex == AdapterHolder.WORK) {
                            mActivityContext.getStatsLogManager().logger()
                                    .log(LAUNCHER_ALLAPPS_TAP_ON_WORK_TAB);
                        }
                    }
                });
            }
            if (mHasWorkApps) {
                setDeviceManagementResources();
            }
            if (mHeader.isSetUp()) onActivePageChanged(mViewPager.getNextPage());
        } else {
            mainRecyclerView = findViewById(R.id.apps_list_view);
            workRecyclerView = null;
            mAH.get(AdapterHolder.MAIN).setup(mainRecyclerView, mainMatcher);
            mAH.get(AdapterHolder.WORK).mRecyclerView = null;
            for (AdapterHolder holder : mCustomTabHolders) {
                holder.mRecyclerView = null;
            }
        }
        setUpCustomRecyclerViewPool(mainRecyclerView, workRecyclerView,
                mAllAppsStore.getRecyclerViewPool());
        setupHeader();

        if (isSearchBarFloating()) {
            RelativeLayout.LayoutParams lp = (LayoutParams) mFastScroller.getLayoutParams();
            lp.bottomMargin = mSearchContainer.getHeight()
                    + getResources().getDimensionPixelSize(
                            R.dimen.fastscroll_bottom_margin_floating_search);
        }

        mAllAppsStore.registerIconContainer(mAH.get(AdapterHolder.MAIN).mRecyclerView);
        mAllAppsStore.registerIconContainer(mAH.get(AdapterHolder.WORK).mRecyclerView);
        mAllAppsStore.registerIconContainer(mAH.get(AdapterHolder.SEARCH).mRecyclerView);
        for (AdapterHolder holder : mCustomTabHolders) {
            mAllAppsStore.registerIconContainer(holder.mRecyclerView);
        }
    }

    private static Predicate<ItemInfo> withHiddenExcluded(
            Predicate<ItemInfo> base, Set<ComponentKey> hiddenKeys) {
        if (hiddenKeys.isEmpty()) return base;
        return info -> {
            if (!base.test(info)) return false;
            if (info.getTargetComponent() == null) return true;
            return !hiddenKeys.contains(new ComponentKey(info.getTargetComponent(), info.user));
        };
    }

    private void refreshCustomDrawerTabs() {
        mCustomDrawerTabs.clear();
        mCustomDrawerTabs.addAll(
                PreferenceCacheExtensionsKt.firstCached(pref2.getCustomDrawerTabs()));
    }

    private int getCustomTabIndexForPage(int pageIndex) {
        int baseTabs = mHasWorkApps ? 2 : 1;
        return pageIndex >= baseTabs ? pageIndex - baseTabs : -1;
    }

    @Nullable
    public DrawerTab getActiveCustomDrawerTab() {
        if (!mUsingTabs || isSearching() || mViewPager == null) return null;
        int customIndex = getCustomTabIndexForPage(mViewPager.getNextPage());
        if (customIndex >= 0 && customIndex < mCustomDrawerTabs.size()) {
            return mCustomDrawerTabs.get(customIndex);
        }
        return null;
    }

    /**
     * Applies changes to custom drawer tabs live without recreating the launcher activity.
     * When only a tab's apps or folders changed, updates the existing adapters in place so
     * the currently active custom tab and any open bottom sheet remain undisturbed.
     */
    public void updateCustomDrawerTabs(@NonNull List<DrawerTab> updatedTabs) {
        if (updatedTabs.equals(mLastBoundCustomTabs)) {
            return;
        }
        if (mUsingTabs
                && !updatedTabs.isEmpty()
                && mCustomTabHolders.size() == updatedTabs.size()
                && sameCustomTabStructure(mLastBoundCustomTabs, updatedTabs)) {
            List<DrawerTab> oldTabs = new ArrayList<>(mLastBoundCustomTabs);
            Set<ComponentKey> oldHiddenFromMain = DrawerTab.hiddenFromMainKeys(oldTabs);
            Set<ComponentKey> newHiddenFromMain = DrawerTab.hiddenFromMainKeys(updatedTabs);

            mCustomDrawerTabs.clear();
            mCustomDrawerTabs.addAll(updatedTabs);
            mLastBoundCustomTabs = new ArrayList<>(updatedTabs);

            if (!newHiddenFromMain.equals(oldHiddenFromMain)) {
                Predicate<ItemInfo> mainMatcher = withHiddenExcluded(
                        mHasWorkApps ? mPersonalMatcher : (info -> true), newHiddenFromMain);
                mAH.get(AdapterHolder.MAIN).mAppsList.updateItemFilter(mainMatcher);
                if (mHasWorkApps) {
                    Predicate<ItemInfo> workMatcher = withHiddenExcluded(
                            mWorkManager.getItemInfoMatcher(), newHiddenFromMain);
                    mAH.get(AdapterHolder.WORK).mAppsList.updateItemFilter(workMatcher);
                }
            }
            for (int i = 0; i < mCustomDrawerTabs.size(); i++) {
                DrawerTab oldTab = oldTabs.get(i);
                DrawerTab newTab = mCustomDrawerTabs.get(i);
                if (oldTab.equals(newTab)) continue;

                AdapterHolder holder = mCustomTabHolders.get(i);
                if (holder.mAppsList instanceof LawnchairAlphabeticalAppsList<T> lcList
                        && !oldTab.getFolders().equals(newTab.getFolders())) {
                    lcList.setCustomTabFolders(newTab.getFolders());
                }
                if (!oldTab.componentKeys().equals(newTab.componentKeys())) {
                    holder.mAppsList.updateItemFilter(newTab.createItemInfoMatcher());
                }
            }
            return;
        }

        DrawerTab previousActiveTab = getActiveCustomDrawerTab();
        int previousPage = mViewPager != null ? mViewPager.getNextPage() : AdapterHolder.MAIN;
        rebindAdapters(true);
        if (mUsingTabs && mViewPager != null) {
            int targetPage = AdapterHolder.MAIN;
            if (previousActiveTab != null) {
                int baseTabs = mHasWorkApps ? 2 : 1;
                for (int i = 0; i < mCustomDrawerTabs.size(); i++) {
                    if (mCustomDrawerTabs.get(i).getId().equals(previousActiveTab.getId())) {
                        targetPage = baseTabs + i;
                        break;
                    }
                }
            } else if (previousPage >= 0 && previousPage < mViewPager.getChildCount()) {
                targetPage = previousPage;
            }
            if (targetPage != AdapterHolder.MAIN) {
                mViewPager.setCurrentPage(targetPage);
                mViewPager.getPageIndicator().setActiveMarker(targetPage);
            }
        }
    }

    private static boolean sameCustomTabStructure(
            List<DrawerTab> previous, List<DrawerTab> current) {
        if (previous.size() != current.size()) return false;
        for (int i = 0; i < previous.size(); i++) {
            DrawerTab oldTab = previous.get(i);
            DrawerTab newTab = current.get(i);
            if (!oldTab.getId().equals(newTab.getId())
                    || !oldTab.getName().equals(newTab.getName())) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    private AdapterHolder getHolderForTabPage(int pageIndex) {
        if (pageIndex == AdapterHolder.MAIN) return mAH.get(AdapterHolder.MAIN);
        if (mHasWorkApps && pageIndex == AdapterHolder.WORK) return mAH.get(AdapterHolder.WORK);
        int customIndex = getCustomTabIndexForPage(pageIndex);
        if (customIndex >= 0 && customIndex < mCustomTabHolders.size()) {
            return mCustomTabHolders.get(customIndex);
        }
        return mAH.get(AdapterHolder.MAIN);
    }

    private static void setUpCustomRecyclerViewPool(
            @NonNull AllAppsRecyclerView mainRV,
            @Nullable AllAppsRecyclerView workRV,
            @NonNull AllAppsRecyclerViewPool pool) {
        final boolean hasWork = workRV != null;
        pool.setHasWorkProfile(hasWork);
        mainRV.setRecycledViewPool(pool);
        if (workRV != null) workRV.setRecycledViewPool(pool);
        mainRV.updatePoolSize(hasWork);
    }

    private void replaceAppsRVContainer(boolean showTabs) {
        Log.d(TAG, "replaceAppsRVContainer: showTabs: " + showTabs);
        for (int i = AdapterHolder.MAIN; i <= AdapterHolder.WORK; i++) {
            AdapterHolder h = mAH.get(i);
            if (h.mHorizontalPageSnapper != null) {
                h.mHorizontalPageSnapper.detach();
            }
            if (h.mRecyclerView != null) {
                h.mRecyclerView.setLayoutManager(null);
                h.mRecyclerView.setAdapter(null);
            }
        }
        for (AdapterHolder h : mCustomTabHolders) {
            if (h.mHorizontalPageSnapper != null) {
                h.mHorizontalPageSnapper.detach();
            }
            if (h.mRecyclerView != null) {
                h.mRecyclerView.setLayoutManager(null);
                h.mRecyclerView.setAdapter(null);
            }
        }
        View oldView = getAppsRecyclerViewContainer();
        int index = indexOfChild(oldView);
        removeView(oldView);
        int layout = showTabs ? R.layout.all_apps_tabs : R.layout.all_apps_rv_layout;
        final View rvContainer = getLayoutInflater().inflate(layout, this, false);
        addView(rvContainer, index);
        if (showTabs) {
            mViewPager = (AllAppsPagedView) rvContainer;
            mViewPager.initParentViews(this);
            mViewPager.getPageIndicator().setOnActivePageChangedListener(this);
            mViewPager.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    @Px final int bottomOffsetPx =
                            (int) (ActivityAllAppsContainerView.this.getMeasuredHeight()
                                    * PREDICTIVE_BACK_MIN_SCALE);
                    outline.setRect(0, 0, view.getMeasuredWidth(),
                            view.getMeasuredHeight() + bottomOffsetPx);
                }
            });
            if (mHasWorkApps) {
                mWorkManager.reset();
                post(() -> mAH.get(AdapterHolder.WORK).applyPadding());
            } else {
                mWorkManager.detachWorkUtilityViews();
            }
        } else {
            mWorkManager.detachWorkUtilityViews();
            mViewPager = null;
        }

        removeCustomRules(rvContainer);
        removeCustomRules(getSearchRecyclerView());
        if (isAppDrawerSearchBarHidden()) {
            layoutWithoutSearchContainer(rvContainer, showTabs);
            layoutWithoutSearchContainer(getSearchRecyclerView(), /* tabs= */ false);
        } else if (isSearchBarFloating()) {
            alignParentTop(rvContainer, showTabs);
            alignParentTop(getSearchRecyclerView(), false);
        } else {
            layoutBelowSearchContainer(rvContainer, showTabs);
            layoutBelowSearchContainer(getSearchRecyclerView(), false);
        }
        updateSearchResultsVisibility();
    }

    void setupHeader() {
        mAdditionalHeaderRows.forEach(row -> mHeader.onPluginDisconnected(row));

        boolean hideSearchBar = isAppDrawerSearchBarHidden();
        boolean tabsHidden = !mUsingTabs;
        mHeader.setup(
                mAH.get(AdapterHolder.MAIN).mRecyclerView,
                mAH.get(AdapterHolder.WORK).mRecyclerView,
                (SearchRecyclerView) mAH.get(SEARCH).mRecyclerView,
                isSearching() ? SEARCH : AdapterHolder.MAIN, tabsHidden);
        updateHeaderActiveRV(isSearching(), getCurrentPage());

        // Keep personal/work tabs or visible rows active; hide the empty header shell.
        boolean hasHeaderContent = mUsingTabs || (!hideSearchBar && mHeader.hasVisibleContent());
        mHeader.setVisibility(hasHeaderContent ? View.VISIBLE : View.GONE);

        int padding = hasHeaderContent ? mHeader.getMaxTranslation() : 0;
        allHolders().forEach(adapterHolder -> {
            adapterHolder.mPadding.top = padding;
            adapterHolder.applyPadding();
            if (adapterHolder.mRecyclerView != null) {
                adapterHolder.mRecyclerView.scrollToTop();
            }
        });
        mHeader.applyVerticalMove();
        mAdditionalHeaderRows.forEach(row -> mHeader.onPluginConnected(row, mActivityContext));

        removeCustomRules(mHeader);
        if (hideSearchBar) {
            layoutWithoutSearchContainer(mHeader, false /* includeTabsMargin */);
        } else if (isSearchBarFloating()) {
            alignParentTop(mHeader, false /* includeTabsMargin */);
        } else {
            layoutBelowSearchContainer(mHeader, false);
        }
        settleSearchContainerPosition();
    }

    public void forceUpdateHeaderHeight(int offset) {
        mHeader.updateSearchBarOffset(offset);
    }

    @Override
    public void addChildrenForAccessibility(ArrayList<View> arrayList) {
        super.addChildrenForAccessibility(arrayList);
        if (!Flags.floatingSearchBar()) {
            arrayList.stream().filter(v -> v.getId() == R.id.search_container_all_apps)
                    .findFirst().ifPresent(v -> {
                        arrayList.remove(v);
                        arrayList.add(0, v);
                    });
        }
    }

    protected void updateHeaderScroll(int scrolledOffset) {
        if (isAppDrawerSearchBarHidden() && !mUsingTabs)
            return;
        
        // Check if tab container background should be shown
        boolean showTabContainerBackground = PreferenceCacheExtensionsKt.firstCached(
                pref2.getWorkProfileTabContainerBackground(), pref2);
        
        float prog = Utilities.boundToRange((float) scrolledOffset / mHeaderThreshold, 0f, 1f);
        int headerColor = getHeaderColor(prog);
        int tabsAlpha = (!showTabContainerBackground
                || mHeader.getPeripheralProtectionHeight(false) == 0) ? 0
                : (int) (Utilities.boundToRange(
                        (scrolledOffset + mHeader.mSnappedScrolledY) / mHeaderThreshold, 0f, 1f)
                        * 255);
        if (headerColor != mHeaderColor || mTabsProtectionAlpha != tabsAlpha) {
            mHeaderColor = headerColor;
            mTabsProtectionAlpha = tabsAlpha;
            invalidateHeader();
        }
        if (mSearchUiManager.getEditText() == null) {
            return;
        }

        if (scrolledOffset == 0) {
            // LC-Note: Match Pixel Launcher behavior by focusing
            // and showing the keyboard on scroll to top
            if (PreferenceCacheExtensionsKt.firstCached(pref2.getAutoShowKeyboardInDrawer())) {
                boolean isControllerAnimating = mAllAppsTransitionController != null
                        && (mAllAppsTransitionController.getProgress() > 0f
                        || mAllAppsTransitionController.getAllAppScale().isAnimating());
                boolean isSearchTransitioning = mSearchTransitionController.isRunning()
                        || mSearchExitInProgress;
                if (!isControllerAnimating && !isSearchTransitioning) {
                    ExtendedEditText editText = mSearchUiManager.getEditText();
                    if (editText != null && !editText.isFocused()) {
                        editText.showKeyboard();
                    }
                }
            }
        }
        // Keep the search bar background fixed while scrolling the app drawer.
        mSearchUiManager.setBackgroundVisibility(true, 1f);
    }

    protected int getHeaderColor(float blendRatio) {
        // appDrawerSearchBarBackground is the single on/off control for the
        // header-protection scrim across ALL layout modes (sheet / phone) and
        // ALL blur states.
        //
        // false → Color.TRANSPARENT (== 0). The draw path's early-return guard
        //         "mHeaderPaint.getColor() == 0" then fires before any canvas
        //         drawing, so neither the sheet rounded-rect nor the phone
        //         full-width drawRect is ever executed.
        //
        // true  → fall through to per-mode colour calculation below.
        boolean showHeaderBackground = PreferenceCacheExtensionsKt.firstCached(
                pref2.getAppDrawerSearchBarBackground(), pref2);
        if (!showHeaderBackground) {
            return Color.TRANSPARENT;
        }
        boolean searchBarAtBottom = PreferenceCacheExtensionsKt.firstCached(
                pref2.getAppDrawerSearchBarAtBottom());
        boolean noTopSearchBar = isAppDrawerSearchBarHidden()
                || (searchBarAtBottom && !isSearchBarActiveForPositioning());
        if (noTopSearchBar && !mUsingTabs) {
            return Color.TRANSPARENT;
        }

        if (!mActivityContext.getDeviceProfile().shouldShowAllAppsOnSheet()) {
            // Phone / non-sheet mode: use drawer opacity as the scrim alpha so
            // the protection blends proportionally with the background.
            float opacity = PreferenceCacheExtensionsKt.firstCached(pref2.getDrawerOpacity());
            opacity = MathUtils.clamp(opacity, 0f, 1f);
            return ColorUtils.setAlphaComponent(
                    ColorUtils.blendARGB(getBackgroundColor(), mHeaderProtectionColor, blendRatio),
                    Math.round(opacity * 255));
        }
        // Sheet mode: when HokoBlur is active show a semi-transparent tint so
        // the blurred wallpaper is still partially visible through the header.
        // Without blur, blend the background with the header-protection colour.
        return (mBlurBitmap != null)
                ? ColorUtils.setAlphaComponent(mHeaderProtectionColor, (int) (blendRatio * 255))
                : ColorUtils.blendARGB(getBackgroundColor(), mHeaderProtectionColor, blendRatio);
    }

    private int getBackgroundColor() {
        return mActivityContext.getDeviceProfile().shouldShowAllAppsOnSheet()
                ? getBottomSheetBackgroundColor() : mScrimColor;
    }

    int getBottomSheetBackgroundColor() { return mCachedBottomSheetBgColor; }

    private boolean updateBottomSheetBackgroundColor() {
        int newColor = LawnchairUtilsKt.getAllAppsBackgroundColor(
                mActivityContext, mBottomSheetBackgroundColorLegacy);
        if (mCachedBottomSheetBgColor != newColor) {
            mCachedBottomSheetBgColor = newColor;
            return true;
        }
        return false;
    }

    boolean isBackgroundBlurEnabled() { return false; }

    protected boolean isSearchBarFloating() { return mSearchUiDelegate.isSearchBarFloating(); }

    public boolean shouldFloatingSearchBarBePillWhenUnfocused() { return false; }

    public int getFloatingSearchBarRestingMarginBottom() { return 0; }

    public int getFloatingSearchBarRestingMarginStart() {
        DeviceProfile dp = mActivityContext.getDeviceProfile();
        return dp.allAppsLeftRightMargin + dp.getAllAppsIconStartMargin(mActivityContext);
    }

    public int getFloatingSearchBarRestingMarginEnd() {
        DeviceProfile dp = mActivityContext.getDeviceProfile();
        return dp.allAppsLeftRightMargin + dp.getAllAppsIconStartMargin(mActivityContext);
    }

    private boolean isAppDrawerSearchBarHidden() {
        return PreferenceCacheExtensionsKt.firstCached(pref2.getHideAppDrawerSearchBar());
    }

    private boolean isSearchBarActiveForPositioning() {
        ExtendedEditText editText = mSearchUiManager.getEditText();
        boolean hasFocus = editText != null && editText.hasFocus();
        return (isSearching() && !mSearchExitInProgress) || hasFocus;
    }

    private void layoutBelowSearchContainer(View v, boolean includeTabsMargin) {
        layoutBelowSearchContainer(v, includeTabsMargin, isSearchBarActiveForPositioning());
    }

    private boolean layoutBelowSearchContainer(View v, boolean includeTabsMargin,
            boolean searching) {
        if (v == null || !(v.getLayoutParams() instanceof RelativeLayout.LayoutParams)) {
            return false;
        }
        RelativeLayout.LayoutParams lp = (LayoutParams) v.getLayoutParams();
        int[] rules = lp.getRules();

        boolean searchBarAtBottom = PreferenceCacheExtensionsKt.firstCached(
                pref2.getAppDrawerSearchBarAtBottom());
        if (searchBarAtBottom && !searching) {
            int topMargin = 0;
            if (mActivityContext.getDeviceProfile().shouldShowAllAppsOnSheet()) {
                // Reserve space for the bottom-sheet drag handle so icons never overlap it.
                topMargin = getContext().getResources().getDimensionPixelSize(
                        R.dimen.bottom_sheet_handle_area_height);
            }
            if (includeTabsMargin) {
                topMargin += getContext().getResources().getDimensionPixelSize(
                        R.dimen.all_apps_header_pill_height);
            }
            if (rules[RelativeLayout.ALIGN_PARENT_TOP] == RelativeLayout.TRUE
                    && rules[RelativeLayout.ALIGN_TOP] == 0
                    && rules[RelativeLayout.ABOVE] == 0
                    && lp.topMargin == topMargin) {
                return false;
            }
            removeCustomRules(v);
            lp.addRule(RelativeLayout.ALIGN_PARENT_TOP);
            lp.topMargin = topMargin;
            return true;
        }

        boolean hideSearchBar =
                PreferenceCacheExtensionsKt.firstCached(pref2.getHideAppDrawerSearchBar());
        int topMargin = 0;
        if (!hideSearchBar) {
            topMargin = getContext().getResources().getDimensionPixelSize(
                    R.dimen.all_apps_header_top_margin);
            if (includeTabsMargin) {
                topMargin += getContext().getResources().getDimensionPixelSize(
                        R.dimen.all_apps_header_pill_height);
            }
        }
        if (rules[RelativeLayout.ALIGN_TOP] == R.id.search_container_all_apps
                && rules[RelativeLayout.ALIGN_PARENT_TOP] == 0
                && rules[RelativeLayout.ABOVE] == 0
                && lp.topMargin == topMargin) {
            return false;
        }
        removeCustomRules(v);
        lp.addRule(RelativeLayout.ALIGN_TOP, R.id.search_container_all_apps);
        lp.topMargin = topMargin;
        return true;
    }

    private void alignParentTop(View v, boolean includeTabsMargin) {
        if (!(v.getLayoutParams() instanceof RelativeLayout.LayoutParams)) {
            return;
        }
        RelativeLayout.LayoutParams lp = (LayoutParams) v.getLayoutParams();
        lp.addRule(RelativeLayout.ALIGN_PARENT_TOP);
        lp.topMargin = includeTabsMargin
                ? getContext().getResources().getDimensionPixelSize(
                        R.dimen.all_apps_header_pill_height)
                : 0;
    }

    private void settleSearchContainerPosition() {
        if (mSearchContainer == null || mSearchContainer.getHeight() == 0 || getHeight() == 0) {
            return;
        }
        boolean searchBarAtBottom = PreferenceCacheExtensionsKt.firstCached(
                pref2.getAppDrawerSearchBarAtBottom());
        if (!searchBarAtBottom || isSearchBarFloating() || isAppDrawerSearchBarHidden()) {
            mSearchContainer.setTranslationY(0f);
            updateRecyclerViewClipBounds();
            return;
        }
        boolean searching = isSearchBarActiveForPositioning();
        mSearchContainer.setTranslationY(getSearchContainerRestingTranslationY(searching));
        updateContentTopMarginForSearchState(searching);
        updateRecyclerViewClipBounds();
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        // Recompute bottom-pinned search bar translationY synchronously after every layout
        // pass so orientation, inset, and size changes never leave stale offsets.
        if (!mSearchContainerAnimating) {
            settleSearchContainerPosition();
        }
        int searchHeight = mSearchContainer != null ? mSearchContainer.getHeight() : 0;
        if (searchHeight != mLastSearchContainerHeight) {
            mLastSearchContainerHeight = searchHeight;
            applyAdapterSideAndBottomPaddings(mActivityContext.getDeviceProfile());
        }
        if (changed && mIsHorizontalDrawer) {
            post(() -> {
                applyAdapterSideAndBottomPaddings(mActivityContext.getDeviceProfile());
                updateHorizontalPageIndicatorForActiveTab();
            });
        }
        updateRecyclerViewClipBounds();
    }

    private void removeCustomRules(View v) {
        if (!(v.getLayoutParams() instanceof RelativeLayout.LayoutParams)) {
            return;
        }

        RelativeLayout.LayoutParams layoutParams = (LayoutParams) v.getLayoutParams();
        layoutParams.removeRule(RelativeLayout.ABOVE);
        layoutParams.removeRule(RelativeLayout.BELOW);
        layoutParams.removeRule(RelativeLayout.ALIGN_TOP);
        layoutParams.removeRule(RelativeLayout.ALIGN_PARENT_TOP);
    }

    private void layoutWithoutSearchContainer(View v, boolean includeTabsMargin) {
        if (!(v.getLayoutParams() instanceof RelativeLayout.LayoutParams)) {
            return;
        }

        RelativeLayout.LayoutParams layoutParams = (LayoutParams) v.getLayoutParams();
        layoutParams.addRule(RelativeLayout.ALIGN_PARENT_TOP);
        int topMargin = 0;
        if (mActivityContext.getDeviceProfile().shouldShowAllAppsOnSheet()) {
            // Clear the bottom-sheet drag handle when search is not reserving that space.
            topMargin = getContext().getResources().getDimensionPixelSize(
                    R.dimen.bottom_sheet_handle_area_height);
        }
        if (includeTabsMargin) {
            topMargin += getContext().getResources().getDimensionPixelSize(
                    R.dimen.all_apps_header_pill_height);
        }
        layoutParams.topMargin = topMargin;
    }

    protected BaseAllAppsAdapter<T> createAdapter(AlphabeticalAppsList<T> appsList) {
        return new AllAppsGridAdapter<>(mActivityContext, getLayoutInflater(), appsList,
                mMainAdapterProvider);
    }

    public boolean isInAllApps() { return true; }

    protected SearchAdapterProvider<?> createMainAdapterProvider() {
        return new DefaultSearchAdapterProvider(mActivityContext);
    }

    protected View inflateSearchBar() { return mSearchUiDelegate.inflateSearchBar(); }

    public final SearchAdapterProvider<?> getMainAdapterProvider() { return mMainAdapterProvider; }

    @Override
    protected void dispatchRestoreInstanceState(SparseArray<Parcelable> sparseArray) {
        try {
            super.dispatchRestoreInstanceState(sparseArray);
        } catch (Exception e) {
            Log.e("AllAppsContainerView", "restoreInstanceState viewId = 0", e);
        }
        Bundle state = (Bundle) sparseArray.get(R.id.work_tab_state_id, null);
        if (state != null) {
            int currentPage = state.getInt(BUNDLE_KEY_CURRENT_PAGE, 0);
            if (currentPage == AdapterHolder.WORK && mViewPager != null) {
                mViewPager.setCurrentPage(currentPage);
                rebindAdapters();
            } else {
                reset(true);
            }
        }
    }

    @Override
    protected void dispatchSaveInstanceState(SparseArray<Parcelable> container) {
        super.dispatchSaveInstanceState(container);
        Bundle state = new Bundle();
        state.putInt(BUNDLE_KEY_CURRENT_PAGE, getCurrentPage());
        container.put(R.id.work_tab_state_id, state);
    }

    public AllAppsStore<T> getAppsStore() { return mAllAppsStore; }

    public WorkProfileManager getWorkManager() { return mWorkManager; }

    public boolean hasPrivateProfile() { return mHasPrivateApps; }

    @Override
    public void onDeviceProfileChanged(DeviceProfile dp) {
        for (AdapterHolder holder : allHolders()) {
            holder.mAdapter.setAppsPerRow(dp.numShownAllAppsColumns);
            holder.mAppsList.setNumAppsPerRowAllApps(dp.numShownAllAppsColumns);
            if (holder.mLayoutManager instanceof HorizontalPagedAppsLayoutManager horizontalLm) {
                horizontalLm.updateGrid(
                        dp.numShownAllAppsColumns,
                        dp.numShownAllAppsRows,
                        dp.getAllAppsCellHeightMultiplier());
            }
            if (holder.mRecyclerView != null) {
                holder.mRecyclerView.swapAdapter(holder.mRecyclerView.getAdapter(), true);
                holder.mRecyclerView.getRecycledViewPool().clear();
                holder.mRecyclerView.updatePoolSize(mUsingTabs);
            }
        }
        updateBackgroundVisibility(dp);
        updateContainerPadding(dp);
        applyAdapterSideAndBottomPaddings(dp);
        if (mHorizontalPageIndicator != null) {
            mHorizontalPageIndicator.setPaintColor(Themes.getColorAccent(getContext()));
            mHorizontalPageIndicator.invalidate();
        }
        updateHorizontalPageIndicatorForActiveTab();

        boolean needsInvalidate = false;
        int navBarScrimColor = Themes.getNavBarScrimColor(mActivityContext);
        if (mNavBarScrimPaint.getColor() != navBarScrimColor) {
            mNavBarScrimPaint.setColor(navBarScrimColor);
            needsInvalidate = true;
        }
        if (updateBottomSheetBackgroundColor()) needsInvalidate = true;
        if (needsInvalidate) invalidate();

        // LC-Note (rotation fix): null the stale bitmap immediately and force a fresh
        // wallpaper crop for the new orientation so portrait crops never leak into landscape.
        Rect dpBounds = resolveBlurTargetBounds(dp, getResources().getConfiguration().orientation);
        onBlurViewportChanged(dpBounds.width(), dpBounds.height(), getCurrentDisplayRotation(dp));

        // Cancel any in-flight search-bar animation so stale translationY from the
        // previous orientation cannot survive rotation. onLayout() will settle
        // mSearchContainer cleanly once the new orientation layout pass completes.
        if (mSearchContainer != null) {
            mSearchContainer.animate().setListener(null).cancel();
            mSearchContainerAnimating = false;
            mSearchContainer.setTranslationY(0f);
            mSearchContainer.requestLayout();
        }
        requestLayout();
    }

    @Override
    protected void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Rect bounds = DrawerWallpaperBlurHelper.screenBoundsForOrientation(
                getContext(), newConfig.orientation);
        onBlurViewportChanged(
                bounds.width(),
                bounds.height(),
                DrawerWallpaperBlurHelper.displayRotation(getContext()));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0 || (w == oldw && h == oldh)) {
            return;
        }
        boolean viewLandscape = w > h;
        boolean targetMismatch = mBlurTargetWidth > 0 && mBlurTargetHeight > 0
                && (mBlurTargetWidth > mBlurTargetHeight) != viewLandscape;
        boolean bitmapMismatch = mBlurBitmap != null
                && (mBlurBitmap.getWidth() > mBlurBitmap.getHeight()) != viewLandscape;
        if (targetMismatch || bitmapMismatch) {
            int orientation = viewLandscape
                    ? Configuration.ORIENTATION_LANDSCAPE
                    : Configuration.ORIENTATION_PORTRAIT;
            Rect bounds = DrawerWallpaperBlurHelper.screenBoundsForOrientation(
                    getContext(), orientation);
            onBlurViewportChanged(
                    bounds.width(),
                    bounds.height(),
                    DrawerWallpaperBlurHelper.displayRotation(getContext()));
        }
    }

    protected void updateBackgroundVisibility(DeviceProfile deviceProfile) {
        mBottomSheetBackground.setVisibility(
                deviceProfile.shouldShowAllAppsOnSheet() ? View.VISIBLE : View.GONE);
    }

    @VisibleForTesting
    public void onAppsUpdated() {
        Log.d(TAG, "onAppsUpdated; number of apps: " + mAllAppsStore.getApps().length);
        mHasWorkApps = Stream.of(mAllAppsStore.getApps()).anyMatch(mWorkManager.getItemInfoMatcher());
        mHasPrivateApps = Stream.of(mAllAppsStore.getApps())
                .anyMatch(mPrivateProfileManager.getItemInfoMatcher());
        if (!isSearching()) rebindAdapters();
        if (mHasWorkApps) mWorkManager.reset();
        if (mHasPrivateApps) mPrivateProfileManager.reset();
        mActivityContext.getStatsLogManager().logger()
                .withCardinality(mAllAppsStore.getApps().length)
                .log(LAUNCHER_ALLAPPS_COUNT);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (!isInAllApps()) { mTouchHandler = null; return false; }
        if (ev.getAction() == MotionEvent.ACTION_DOWN) {
            AllAppsRecyclerView rv = getActiveRecyclerView();
            if (rv != null && rv.supportsFastScrolling() && rv.getScrollbar() != null
                    && rv.getScrollbar().isHitInParent(ev.getX(), ev.getY(), mFastScrollerOffset)) {
                mTouchHandler = rv.getScrollbar();
            } else {
                mTouchHandler = null;
            }
        }
        if (mTouchHandler != null) return mTouchHandler.handleTouchEvent(ev, mFastScrollerOffset);
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!isInAllApps()) return false;
        if (ev.getAction() == MotionEvent.ACTION_DOWN) {
            AllAppsRecyclerView rv = getActiveRecyclerView();
            if (rv != null && rv.supportsFastScrolling() && rv.getScrollbar() != null
                    && rv.getScrollbar().isHitInParent(ev.getX(), ev.getY(), mFastScrollerOffset)) {
                mTouchHandler = rv.getScrollbar();
            } else {
                mTouchHandler = null;
            }
        }
        if (mTouchHandler != null) { mTouchHandler.handleTouchEvent(ev, mFastScrollerOffset); return true; }
        if (isSearching() && mActivityContext.getDragLayer().isEventOverView(getVisibleContainerView(), ev)) return true;
        return false;
    }

    public AllAppsRecyclerView getActiveRecyclerView() {
        return isSearching() ? getSearchRecyclerView() : getActiveAppsRecyclerView();
    }

    private List<AdapterHolder> allHolders() {
        if (mCustomTabHolders.isEmpty()) return mAH;
        List<AdapterHolder> all = new ArrayList<>(mAH.size() + mCustomTabHolders.size());
        all.addAll(mAH);
        all.addAll(mCustomTabHolders);
        return all;
    }

    protected void forAllRecyclerViews(Consumer<AllAppsRecyclerView> consumer) {
        for (AdapterHolder holder : allHolders()) {
            if (holder.mRecyclerView != null) consumer.accept(holder.mRecyclerView);
        }
    }

    public OnFocusChangeListener getSearchFocusChangeListener() {
        return mAH.get(AdapterHolder.SEARCH).mOnFocusChangeListener;
    }

    private AllAppsRecyclerView getActiveAppsRecyclerView() {
        if (!mUsingTabs || mViewPager == null) return mAH.get(AdapterHolder.MAIN).mRecyclerView;
        AdapterHolder activeHolder = getHolderForTabPage(mViewPager.getNextPage());
        return activeHolder != null && activeHolder.mRecyclerView != null
                ? activeHolder.mRecyclerView
                : mAH.get(AdapterHolder.MAIN).mRecyclerView;
    }

    public ViewGroup getAppsRecyclerViewContainer() {
        return mViewPager != null ? mViewPager : findViewById(R.id.apps_list_view);
    }

    public SearchRecyclerView getSearchRecyclerView() { return mSearchRecyclerView; }

    protected boolean isPersonalTab() {
        return mViewPager == null || mViewPager.getNextPage() == 0;
    }

    public void switchToTab(int tab) {
        if (mUsingTabs) mViewPager.setCurrentPage(tab);
    }

    public LayoutInflater getLayoutInflater() { return mSearchUiDelegate.getLayoutInflater(); }

    @Override
    public void onDropCompleted(View target, DragObject d, boolean success) {}

    private void updateContainerPadding(DeviceProfile grid) {
        if (!grid.isVerticalBarLayout() || FeatureFlags.enableResponsiveWorkspace()) {
            int topPadding = grid.allAppsPadding.top;
            if (isSearchBarFloating() && !grid.shouldShowAllAppsOnSheet()) {
                topPadding += getResources().getDimensionPixelSize(
                        R.dimen.all_apps_additional_top_padding_floating_search);
            }
            setPadding(grid.allAppsLeftRightMargin, topPadding, grid.allAppsLeftRightMargin, 0);
        }
    }

    @Override
    public void setInsets(Rect insets) {
        mInsets.set(insets);
        DeviceProfile grid = mActivityContext.getDeviceProfile();
        applyAdapterSideAndBottomPaddings(grid);
        MarginLayoutParams mlp = (MarginLayoutParams) getLayoutParams();
        if (grid.getDeviceProperties().isTablet()) {
            mlp.leftMargin = mlp.rightMargin = 0;
        } else {
            mlp.leftMargin = insets.left;
            mlp.rightMargin = insets.right;
        }
        setLayoutParams(mlp);
        updateContainerPadding(grid);
        InsettableFrameLayout.dispatchInsets(this, insets);
        if (!mSearchContainerAnimating) {
            settleSearchContainerPosition();
        }
    }

    protected int computeNavBarScrimHeight(WindowInsets insets) { return 0; }

    public int getNavBarScrimHeight() { return mNavBarScrimHeight; }

    @Override
    public WindowInsets dispatchApplyWindowInsets(WindowInsets insets) {
        mNavBarScrimHeight = computeNavBarScrimHeight(insets);
        applyAdapterSideAndBottomPaddings(mActivityContext.getDeviceProfile());
        if (!mSearchContainerAnimating) {
            settleSearchContainerPosition();
        }
        return super.dispatchApplyWindowInsets(insets);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (mNavBarScrimHeight > 0) {
            float left = (getWidth() - getWidth() / getScaleX()) / 2;
            float top = getHeight() / 2f + (getHeight() / 2f - mNavBarScrimHeight) / getScaleY();
            canvas.drawRect(left, top, getWidth() / getScaleX(),
                    top + mNavBarScrimHeight / getScaleY(), mNavBarScrimPaint);
        }
    }

    protected void updateSearchResultsVisibility() {
        if (isSearching()) {
            getSearchRecyclerView().setVisibility(VISIBLE);
            getAppsRecyclerViewContainer().setVisibility(GONE);
            mHeader.setVisibility(GONE);
        } else {
            getSearchRecyclerView().setVisibility(GONE);
            getAppsRecyclerViewContainer().setVisibility(VISIBLE);
            // Keep personal/work tabs or visible rows active; hide the empty header shell.
            boolean hasHeaderContent = mUsingTabs
                    || (!isAppDrawerSearchBarHidden() && mHeader.hasVisibleContent());
            mHeader.setVisibility(hasHeaderContent ? View.VISIBLE : View.GONE);
        }
        if (mHeader.isSetUp()) {
            updateHeaderActiveRV(isSearching(), getCurrentPage());
            mHeader.applyVerticalMove();
        } else {
            updateRecyclerViewClipBounds();
        }
        updateHorizontalPageIndicatorForActiveTab();
    }

    /**
     * Updates the header-driven top clip offset and re-applies finite clip bounds on all
     * app drawer RecyclerViews.
     */
    void updateRecyclerViewClipBounds(int headerRVClipTop) {
        mHeaderRVClipTop = Math.max(0, headerRVClipTop);
        updateRecyclerViewClipBounds();
    }

    /**
     * Clips each app drawer RecyclerView to its own horizontal bounds `[0, width]` and to the
     * vertical bounds clear of the search bar and header, preventing scrolled icons/labels from
     * bleeding behind the top/bottom search bar or outside the drawer sheet during horizontal
     * page transitions (since this container disables `clipChildren` for predictive back).
     */
    void updateRecyclerViewClipBounds() {
        int bottomOffsetPx = (int) (getMeasuredHeight() * PREDICTIVE_BACK_MIN_SCALE);
        boolean searchBarAtBottom = PreferenceCacheExtensionsKt.firstCached(
                pref2.getAppDrawerSearchBarAtBottom());
        boolean clipAboveBottomSearch = searchBarAtBottom
                && !isSearchBarFloating()
                && !isAppDrawerSearchBarHidden()
                && !isSearchBarActiveForPositioning()
                && !(mSearchContainerAnimating && mSearchContainerAnimatingToTop)
                && mSearchContainer != null
                && mSearchContainer.getVisibility() == VISIBLE
                && mSearchContainer.getHeight() > 0;
        int bottomSearchReserve = clipAboveBottomSearch
                ? Math.max(mInsets.bottom, mNavBarScrimHeight) + mSearchContainer.getHeight()
                : 0;
        boolean topSearchVisible = !clipAboveBottomSearch
                && !isSearchBarFloating()
                && !isAppDrawerSearchBarHidden()
                && mSearchContainer != null
                && mSearchContainer.getVisibility() == VISIBLE
                && mSearchContainer.getTranslationY() < 0.5f;

        for (AdapterHolder holder : allHolders()) {
            if (holder == null || holder.mRecyclerView == null) continue;
            AllAppsRecyclerView rv = holder.mRecyclerView;
            int rvWidth = rv.getWidth();
            int rvHeight = rv.getHeight();
            if (rvWidth <= 0 || rvHeight <= 0) continue;

            int clipTop = holder.isSearch()
                    ? Math.min(mHeaderRVClipTop, rv.getPaddingTop())
                    : mHeaderRVClipTop;
            clipTop = Math.max(0, clipTop);

            if (topSearchVisible) {
                int searchOverlap = mSearchContainer.getBottom() - getViewTopInContainer(rv);
                if (searchOverlap > clipTop) {
                    clipTop = searchOverlap;
                }
            }

            int clipBottom = (!holder.isSearch() && clipAboveBottomSearch)
                    ? Math.max(clipTop, rvHeight - bottomSearchReserve)
                    : rvHeight + bottomOffsetPx;

            holder.applyClipBounds(0, clipTop, rvWidth, clipBottom);
        }
    }

    private int getViewTopInContainer(View view) {
        int top = view.getTop();
        ViewParent parent = view.getParent();
        while (parent instanceof View parentView && parentView != this) {
            top += parentView.getTop();
            parent = parentView.getParent();
        }
        return top;
    }

    private void applyAdapterSideAndBottomPaddings(DeviceProfile grid) {
        int bottomInset = Math.max(mInsets.bottom, mNavBarScrimHeight);

        boolean searchBarAtBottom = PreferenceCacheExtensionsKt.firstCached(
                pref2.getAppDrawerSearchBarAtBottom());
        boolean reserveBottomSearch = searchBarAtBottom && !isSearchBarFloating()
                && !isAppDrawerSearchBarHidden() && mSearchContainer != null;
        int bottomSearchHeight = reserveBottomSearch ? mSearchContainer.getHeight() : 0;
        int pageIndicatorReserved = mIsHorizontalDrawer
                ? (mHorizontalPageIndicatorHeight + mHorizontalPageIndicatorBottomMargin) : 0;

        final int appsBottomPadding = HorizontalAppsPageCalculator.INSTANCE
                .computeReservedBottomPadding(
                        bottomInset,
                        reserveBottomSearch,
                        bottomSearchHeight,
                        pageIndicatorReserved,
                        0);
        final int searchBottomPadding = bottomInset + bottomSearchHeight;

        mAH.forEach(adapterHolder -> {
            adapterHolder.mPadding.bottom = adapterHolder.isSearch()
                    ? searchBottomPadding : appsBottomPadding;
            adapterHolder.mPadding.left = grid.allAppsPadding.left;
            adapterHolder.mPadding.right = grid.allAppsPadding.right;
            adapterHolder.applyPadding();
        });
        for (AdapterHolder adapterHolder : mCustomTabHolders) {
            adapterHolder.mPadding.bottom = appsBottomPadding;
            adapterHolder.mPadding.left = grid.allAppsPadding.left;
            adapterHolder.mPadding.right = grid.allAppsPadding.right;
            adapterHolder.applyPadding();
        }
        updateHorizontalPageIndicatorBottomMargin();
        updateRecyclerViewClipBounds();
    }

    private boolean isActiveAppsTab(int holderType) {
        if (isSearching()) return false;
        if (!mUsingTabs) return holderType == AdapterHolder.MAIN;
        int currentPage = mViewPager != null ? mViewPager.getNextPage() : AdapterHolder.MAIN;
        AdapterHolder activeHolder = getHolderForTabPage(currentPage);
        return activeHolder != null && activeHolder.mType == holderType;
    }

    private void updateHorizontalPageIndicatorBottomMargin() {
        if (mHorizontalPageIndicator == null) return;
        ViewGroup.LayoutParams rawLp = mHorizontalPageIndicator.getLayoutParams();
        if (!(rawLp instanceof RelativeLayout.LayoutParams lp)) return;

        int bottomInset = Math.max(mInsets.bottom, mNavBarScrimHeight);
        boolean searchBarAtBottom = PreferenceCacheExtensionsKt.firstCached(
                pref2.getAppDrawerSearchBarAtBottom());
        int bottomSearchHeight = (searchBarAtBottom && !isSearchBarFloating()
                && !isAppDrawerSearchBarHidden() && mSearchContainer != null)
                ? mSearchContainer.getHeight() : 0;
        int workFabOffset = 0;
        if (mUsingTabs && !isPersonalTab() && mWorkManager.getWorkUtilityView() != null) {
            workFabOffset = mWorkManager.getWorkUtilityView().getHeight();
        }
        int desiredMargin = bottomInset + bottomSearchHeight + workFabOffset
                + mHorizontalPageIndicatorBottomMargin;
        if (lp.bottomMargin != desiredMargin) {
            lp.bottomMargin = desiredMargin;
            mHorizontalPageIndicator.setLayoutParams(lp);
            if (isInLayout()) {
                mHorizontalPageIndicator.post(mHorizontalPageIndicator::requestLayout);
            }
        }
    }

    private void updateHorizontalPageIndicatorForActiveTab() {
        if (mHorizontalPageIndicator == null) return;
        if (!mIsHorizontalDrawer || isSearching()) {
            mHorizontalPageIndicator.setVisibility(GONE);
            return;
        }
        int activePage = (!mUsingTabs || mViewPager == null)
                ? AdapterHolder.MAIN : mViewPager.getNextPage();
        AdapterHolder holder = getHolderForTabPage(activePage);
        if (holder != null
                && holder.mLayoutManager instanceof HorizontalPagedAppsLayoutManager horizontalLm) {
            // Right after updateGrid() on rotation, slotMap is invalidated (pageCount == 0)
            // until the next onLayoutChildren() pass. Keep current visibility until layout
            // recomputes slots so the indicator doesn't get stuck GONE/0x0 mid-layout.
            if (horizontalLm.getPageCount() == 0
                    && holder.mAdapter.getItemCount() > 0) {
                return;
            }
            syncHorizontalPageIndicator(
                    horizontalLm.getScrollOffsetX(),
                    horizontalLm.getMaxScrollX(),
                    horizontalLm.getPageCount(),
                    horizontalLm.getCurrentPage(),
                    horizontalLm.isRtlLayout());
        } else {
            mHorizontalPageIndicator.setVisibility(GONE);
        }
    }

    private void syncHorizontalPageIndicator(
            int scrollOffsetX,
            int maxScrollX,
            int pageCount,
            int currentPage,
            boolean isRtl) {
        if (mHorizontalPageIndicator == null) return;
        if (!mIsHorizontalDrawer || isSearching() || pageCount <= 1) {
            mHorizontalPageIndicator.setVisibility(GONE);
            return;
        }
        boolean wasVisible = mHorizontalPageIndicator.getVisibility() == VISIBLE;
        mHorizontalPageIndicator.setVisibility(VISIBLE);
        mHorizontalPageIndicator.setMarkersCount(pageCount);
        mHorizontalPageIndicator.setActiveMarker(currentPage);
        int scrollForIndicator = isRtl ? Math.max(0, maxScrollX - scrollOffsetX) : scrollOffsetX;
        mHorizontalPageIndicator.setScroll(scrollForIndicator, maxScrollX);
        if (!wasVisible && isInLayout()) {
            mHorizontalPageIndicator.post(mHorizontalPageIndicator::requestLayout);
        }
    }

    private void setDeviceManagementResources() {
        if (mActivityContext.getStringCache() != null) {
            Button personalTab = findViewById(R.id.tab_personal);
            if (personalTab != null) {
                personalTab.setText(R.string.all_apps_label);
                personalTab.setContentDescription(getContext().getString(R.string.all_apps_label));
                personalTab.setAllCaps(false);
                FontManager.INSTANCE.get(getContext()).setCustomFont(personalTab, R.id.font_button);
            }
            if (mHasWorkApps) {
                Button workTab = findViewById(R.id.tab_work);
                if (workTab != null) {
                    workTab.setText(R.string.all_apps_work_tab);
                    workTab.setContentDescription(
                            getContext().getString(R.string.all_apps_work_tab));
                    workTab.setAllCaps(false);
                    FontManager.INSTANCE.get(getContext()).setCustomFont(workTab, R.id.font_button);
                }
            }
            if (mHeader != null && mHeader.getTabLayout().isScrollableCustomTabs()) {
                PersonalWorkSlidingTabStrip tabStrip = mHeader.getTabLayout();
                for (DrawerTab tab : mCustomDrawerTabs) {
                    tabStrip.updateTabTitle(tab.getId(), tab.getName());
                }
            }
        }
    }

    public boolean shouldShowTabs() { return mHasWorkApps || !mCustomDrawerTabs.isEmpty(); }

    private boolean isDescendantViewVisible(int viewId) {
        final View view = findViewById(viewId);
        if (view == null || !view.isShown()) return false;
        return view.getGlobalVisibleRect(new Rect());
    }

    public void updateWorkUI() {
        setDeviceManagementResources();
        if (mWorkManager.getWorkUtilityView() != null) {
            mWorkManager.getWorkUtilityView().updateStringFromCache();
        }
        inflateWorkCardsIfNeeded();
    }

    private void inflateWorkCardsIfNeeded() {
        AllAppsRecyclerView workRV = mAH.get(AdapterHolder.WORK).mRecyclerView;
        if (workRV != null) {
            for (int i = 0; i < workRV.getChildCount(); i++) {
                View cv = workRV.getChildAt(i);
                int vt = workRV.getChildViewHolder(cv).getItemViewType();
                if (vt == VIEW_TYPE_WORK_EDU_CARD) ((WorkEduCard) cv).updateStringFromCache();
                else if (vt == VIEW_TYPE_WORK_DISABLED_CARD) ((WorkPausedCard) cv).updateStringFromCache();
            }
        }
    }

    @VisibleForTesting public void setWorkManager(WorkProfileManager wm) { mWorkManager = wm; }
    @VisibleForTesting public boolean isPersonalTabVisible() { return isDescendantViewVisible(R.id.tab_personal); }
    @VisibleForTesting public boolean isWorkTabVisible() { return isDescendantViewVisible(R.id.tab_work); }

    public AlphabeticalAppsList<T> getSearchResultList() { return mAH.get(SEARCH).mAppsList; }
    public AlphabeticalAppsList<T> getPersonalAppList() { return mAH.get(MAIN).mAppsList; }
    public AlphabeticalAppsList<T> getWorkAppList() { return mAH.get(WORK).mAppsList; }
    public FloatingHeaderView getFloatingHeaderView() { return mHeader; }

    @VisibleForTesting
    public View getContentView() {
        return isSearching() ? getSearchRecyclerView() : getAppsRecyclerViewContainer();
    }

    public int getCurrentPage() {
        return isSearching() ? SEARCH
                : mViewPager == null ? AdapterHolder.MAIN : mViewPager.getNextPage();
    }

    public PrivateProfileManager getPrivateProfileManager() { return mPrivateProfileManager; }

    public void addSpringFromFlingUpdateListener(ValueAnimator animator,
            float velocity, float progress) {
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationStart(Animator animator) {
                float distance = (1 - progress) * getHeight();
                float settleVelocity = Math.min(0, distance
                        / (AllAppsTransitionController.INTERP_COEFF * animator.getDuration())
                        + velocity);
                absorbSwipeUpVelocity(Math.max(1000, Math.abs(
                        Math.round(settleVelocity * FLING_VELOCITY_MULTIPLIER))));
            }
        });
    }

    public void onPull(float deltaDistance, float displacement) {
        absorbPullDeltaDistance(PULL_MULTIPLIER * deltaDistance, PULL_MULTIPLIER * displacement);
    }

    @Override
    public void getDrawingRect(Rect outRect) {
        super.getDrawingRect(outRect);
        outRect.offset(0, (int) getTranslationY());
    }

    @Override
    public void setTranslationY(float translationY) {
        super.setTranslationY(translationY);
        invalidateHeader();
    }

    @Override
    public void setScaleY(float scaleY) {
        super.setScaleY(scaleY);
        try {
            if (predictiveBackThreeButtonNav() && mNavBarScrimHeight > 0) {
                invalidate(20, getHeight() - mNavBarScrimHeight, getWidth(), getHeight());
            }
        } catch (Throwable t) { /* LC-Ignored */ }
    }

    public void setAllAppsSearchBackAnimatorListener(Animator.AnimatorListener listener) {
        Preconditions.assertNotNull(mAllAppsTransitionController);
        if (mAllAppsTransitionController == null) return;
        mAllAppsTransitionController.setAllAppsSearchBackAnimationListener(listener);
    }

    public void setScrimView(ScrimView scrimView) { mScrimView = scrimView; }

    @Override
    public void drawOnScrimWithScaleAndBottomOffset(Canvas canvas, float scale,
            @Px int bottomOffsetPx) {
        final View panel = mBottomSheetBackground;
        final boolean hasBottomSheet = panel.getVisibility() == VISIBLE;

        // ── HokoBlur wallpaper background ────────────────────────────────────
        final Bitmap hokoBlur = mBlurBitmap;
        boolean homeBackdropDrawsDrawer = Utilities.ATLEAST_S
                && app.lawnchair.theme.blur.HomeBackdrop.drawsDepthBlur();
        if (hokoBlur != null && !hokoBlur.isRecycled() && !hasBottomSheet
                && !homeBackdropDrawsDrawer) {
            drawBlurBitmap(canvas, hokoBlur);
        }
        // ─────────────────────────────────────────────────────────────────────

        final float translationY = ((View) panel.getParent()).getTranslationY();
        final float horizontalScaleOffset = (1 - scale) * panel.getWidth() / 2;
        final float verticalScaleOffset = (1 - scale) * (panel.getHeight() - getHeight() / 2);
        float left = getLeft() + panel.getLeft();
        float right = left + panel.getWidth();

        final float topNoScale = panel.getTop() + translationY;
        final float topWithScale = topNoScale + verticalScaleOffset;
        final float leftWithScale = left + horizontalScaleOffset;
        final float rightWithScale = right - horizontalScaleOffset;
        final float bottomWithOffset = panel.getBottom() + bottomOffsetPx;

        int bottomSheetBgColor = getBottomSheetBackgroundColor();
        float bottomSheetBgAlpha = Color.alpha(bottomSheetBgColor) / 255.0f;
        if (hasBottomSheet) {
            mHeaderPaint.setColor(bottomSheetBgColor);
            mHeaderPaint.setAlpha((int) (bottomSheetBgAlpha * 255));
            mTmpRectF.set(leftWithScale, topWithScale, rightWithScale, bottomWithOffset);
            mTmpPath.reset();
            mTmpPath.addRoundRect(mTmpRectF, mBottomSheetCornerRadii, Direction.CW);
            if (hokoBlur != null && !hokoBlur.isRecycled()) {
                canvas.save();
                canvas.clipPath(mTmpPath);
                drawBlurBitmap(canvas, hokoBlur);
                canvas.restore();
                canvas.drawPath(mTmpPath, mHeaderPaint);
            } else {
                canvas.drawPath(mTmpPath, mHeaderPaint);
            }
        }

        if (DEBUG_HEADER_PROTECTION) {
            mHeaderPaint.setColor(Color.MAGENTA);
            mHeaderPaint.setAlpha(255);
        } else {
            mHeaderPaint.setColor(mHeaderColor);
            mHeaderPaint.setAlpha((int) (getAlpha() * Color.alpha(mHeaderColor)));
        }

        int headerNoAlpha = ColorUtils.setAlphaComponent(mHeaderPaint.getColor(), 0);
        int bgNoAlpha = ColorUtils.setAlphaComponent(getBackgroundColor(), 0);
        if (headerNoAlpha == bgNoAlpha || mHeaderPaint.getColor() == 0) return;

        if (hasBottomSheet) {
            mHeaderPaint.setAlpha((int) (mHeaderPaint.getAlpha() * bottomSheetBgAlpha));
        }

        final float headerBottomNoScale =
                getHeaderBottom() + getVisibleContainerView().getPaddingTop();
        final float headerHeightNoScale = headerBottomNoScale - topNoScale;
        final float headerBottomTablet = topWithScale + headerHeightNoScale * scale;
        final float headerBottomOffset = (getVisibleContainerView().getHeight() * (1 - scale) / 2);
        final float headerBottomPhone = headerBottomNoScale * scale + headerBottomOffset;
        final FloatingHeaderView headerView = getFloatingHeaderView();

        if (hasBottomSheet) {
            // Never draw an inverted rect (headerBottomTablet <= topWithScale), which Skia
            // normalizes above the sheet top and renders as a ghost bar behind the status bar.
            if ((!isSearchBarFloating() || mUsingTabs) && headerBottomTablet > topWithScale) {
                mTmpRectF.set(leftWithScale, topWithScale, rightWithScale, headerBottomTablet);
                mTmpPath.reset();
                mTmpPath.addRoundRect(mTmpRectF, mBottomSheetCornerRadii, Direction.CW);
                canvas.drawPath(mTmpPath, mHeaderPaint);
            }
        } else if (headerBottomPhone > 0) {
            canvas.drawRect(0, 0, canvas.getWidth(), headerBottomPhone, mHeaderPaint);
        }

        final int tabsHeight = headerView.getPeripheralProtectionHeight(false);
        if (mTabsProtectionAlpha > 0 && tabsHeight != 0) {
            if (DEBUG_HEADER_PROTECTION) {
                mHeaderPaint.setColor(Color.BLUE);
                mHeaderPaint.setAlpha(255);
            } else {
                float tabAlpha = getAlpha() * mTabsProtectionAlpha;
                if (hasBottomSheet) tabAlpha *= bottomSheetBgAlpha;
                mHeaderPaint.setAlpha((int) tabAlpha);
            }
            left = hasBottomSheet ? leftWithScale : 0f;
            right = hasBottomSheet ? rightWithScale : canvas.getWidth();
            final float tabTop = hasBottomSheet ? headerBottomTablet : headerBottomPhone;
            canvas.drawRect(left, tabTop, right, tabTop + tabsHeight * scale, mHeaderPaint);
        }
    }

    /**
     * Draws the blurred screen-wallpaper bitmap aligned to the scrim canvas without stretching
     * even if canvas bounds transiently differ from the bitmap dimensions (e.g. split-screen).
     * Never draws a bitmap from a different orientation; instead triggers a fresh crop.
     */
    private void drawBlurBitmap(@NonNull Canvas canvas, @NonNull Bitmap blur) {
        final int canvasW = canvas.getWidth();
        final int canvasH = canvas.getHeight();
        final int bmpW = blur.getWidth();
        final int bmpH = blur.getHeight();
        if (canvasW <= 0 || canvasH <= 0 || bmpW <= 0 || bmpH <= 0) {
            return;
        }
        if ((bmpW > bmpH) != (canvasW > canvasH)) {
            if (mBlurTargetWidth != canvasW || mBlurTargetHeight != canvasH) {
                final int rotation = DrawerWallpaperBlurHelper.displayRotation(getContext());
                post(() -> onBlurViewportChanged(canvasW, canvasH, rotation));
            }
            return;
        }
        if (bmpW == canvasW && bmpH == canvasH) {
            canvas.drawBitmap(blur, 0f, 0f, null);
            return;
        }
        float scale = Math.max((float) canvasW / bmpW, (float) canvasH / bmpH);
        int cropW = Math.max(1, Math.min(bmpW, Math.round(canvasW / scale)));
        int cropH = Math.max(1, Math.min(bmpH, Math.round(canvasH / scale)));
        int cropLeft = Math.max(0, (bmpW - cropW) / 2);
        int cropTop = Math.max(0, (bmpH - cropH) / 2);
        mBlurSrcRect.set(cropLeft, cropTop, cropLeft + cropW, cropTop + cropH);
        mBlurDstRect.set(0, 0, canvasW, canvasH);
        canvas.drawBitmap(blur, mBlurSrcRect, mBlurDstRect, mBlurPaint);
    }

    float getHeaderProtectionHeight() {
        float headerBottom = getHeaderBottom() - getTranslationY();
        return mUsingTabs
                ? headerBottom + mHeader.getPeripheralProtectionHeight(true)
                : headerBottom;
    }

    ConstraintLayout getFastScrollerLetterList() { return mFastScrollLetterLayout; }

    public void invalidateHeader() {
        if (mScrimView != null) mScrimView.invalidate();
    }

    public int getHeaderBottom() {
        int bottom = (int) getTranslationY() + mHeader.getClipTop();
        if (isSearchBarFloating()) {
            if (mActivityContext.getDeviceProfile().shouldShowAllAppsOnSheet()) {
                return bottom + mBottomSheetBackground.getTop();
            }
            return bottom;
        }
        if (mHeader.getVisibility() == View.GONE) {
            boolean searchBarAtBottom = PreferenceCacheExtensionsKt.firstCached(
                    pref2.getAppDrawerSearchBarAtBottom());
            boolean noTopSearchBar = isAppDrawerSearchBarHidden()
                    || (searchBarAtBottom && !isSearchBarActiveForPositioning());
            if (noTopSearchBar) {
                return mActivityContext.getDeviceProfile().shouldShowAllAppsOnSheet()
                        ? (int) getTranslationY() + mBottomSheetBackground.getTop()
                        : 0;
            }
            if (mSearchContainer != null && mSearchContainer.getVisibility() == View.VISIBLE) {
                return (int) getTranslationY() + mSearchContainer.getBottom();
            }
            return mActivityContext.getDeviceProfile().shouldShowAllAppsOnSheet()
                    ? (int) getTranslationY() + mBottomSheetBackground.getTop()
                    : 0;
        }
        return bottom + mHeader.getTop();
    }

    boolean isUsingTabs() { return mUsingTabs; }

    public View getVisibleContainerView() {
        return mBottomSheetBackground.getVisibility() == VISIBLE ? mBottomSheetBackground : this;
    }

    protected void onInitializeRecyclerView(RecyclerView rv) {
        rv.addOnScrollListener(mScrollListener);
        mSearchUiDelegate.onInitializeRecyclerView(rv);
    }

    public SearchTransitionController getSearchTransitionController() {
        return mSearchTransitionController;
    }

    // -----------------------------------------------------------------------
    // HokoBlur drawer background — event-driven, no PixelCopy, no loop
    // -----------------------------------------------------------------------

    /**
     * Refreshes the drawer wallpaper blur when opening All Apps so changes in
     * workspace scroll offset (parallax wallpaper) or system wallpaper are
     * picked up automatically. Cheap cache hit when nothing changed.
     */
    public void refreshDrawerBlurIfNeeded() {
        applyDrawerHokoBlur(mActivityContext.getDeviceProfile());
    }

    private void applyDrawerHokoBlur() {
        applyDrawerHokoBlur(mActivityContext.getDeviceProfile());
    }

    private void onBlurViewportChanged(int targetW, int targetH, int rotation) {
        if (targetW <= 0 || targetH <= 0) return;
        boolean sameTarget = targetW == mBlurTargetWidth
                && targetH == mBlurTargetHeight
                && rotation == mBlurDisplayRotation;
        if (sameTarget) {
            return;
        }
        invalidateAndRecomputeDrawerBlur(targetW, targetH, rotation);
    }

    private void invalidateAndRecomputeDrawerBlur(int targetW, int targetH, int rotation) {
        if (mBlurBitmap != null) {
            mBlurBitmap = null;
            invalidateHeader();
        }
        DrawerWallpaperBlurHelper.clearCache();
        applyDrawerHokoBlur(targetW, targetH, rotation, /* forceReload= */ true);
    }

    /**
     * Dispatches a wallpaper-blur recompute to a background thread for the
     * visible viewport defined by {@code dp} and the current workspace
     * wallpaper horizontal offset.
     */
    private void applyDrawerHokoBlur(@NonNull DeviceProfile dp) {
        Rect bounds = resolveBlurTargetBounds(dp, getResources().getConfiguration().orientation);
        int rotation = getCurrentDisplayRotation(dp);
        boolean orientationChanged = mBlurTargetWidth > 0 && mBlurTargetHeight > 0
                && (bounds.width() != mBlurTargetWidth
                        || bounds.height() != mBlurTargetHeight
                        || rotation != mBlurDisplayRotation);
        if (orientationChanged) {
            invalidateAndRecomputeDrawerBlur(bounds.width(), bounds.height(), rotation);
        } else {
            applyDrawerHokoBlur(bounds.width(), bounds.height(), rotation, /* forceReload= */ false);
        }
    }

    private void applyDrawerHokoBlur(int targetW, int targetH, int rotation, boolean forceReload) {
        final Context ctx = getContext();
        boolean blurEnabled = DrawerWallpaperBlurHelper.shouldUseHokoDrawerBlur(ctx);

        if (!blurEnabled) {
            mBlurRequestId++;
            mBlurTargetWidth = -1;
            mBlurTargetHeight = -1;
            mBlurDisplayRotation = -1;
            if (mBlurBitmap != null) {
                mBlurBitmap = null;
                invalidateHeader();
            }
            return;
        }

        final int intensity = DrawerWallpaperBlurHelper.resolveHokoDrawerBlurIntensity(ctx);
        final float xOffset = getCurrentWallpaperOffsetX();
        mBlurTargetWidth = targetW;
        mBlurTargetHeight = targetH;
        mBlurDisplayRotation = rotation;
        final int requestId = ++mBlurRequestId;

        UI_HELPER_EXECUTOR.execute(() -> {
            Bitmap blurred = DrawerWallpaperBlurHelper.getBlurredBitmap(
                    ctx, intensity, targetW, targetH, xOffset, rotation, forceReload);
            MAIN_EXECUTOR.getHandler().post(() -> {
                if (requestId != mBlurRequestId) {
                    return;
                }
                if (mBlurBitmap != blurred) {
                    mBlurBitmap = blurred;
                    invalidateHeader();
                }
            });
        });
    }

    private Rect resolveBlurTargetBounds(@NonNull DeviceProfile dp, int orientation) {
        int dpW = dp.getDeviceProperties().getWidthPx();
        int dpH = dp.getDeviceProperties().getHeightPx();
        boolean dpMatchesOrientation = dpW > 0 && dpH > 0
                && !((orientation == Configuration.ORIENTATION_LANDSCAPE && dpW < dpH)
                        || (orientation == Configuration.ORIENTATION_PORTRAIT && dpW > dpH));
        if (dpMatchesOrientation) {
            return new Rect(0, 0, dpW, dpH);
        }
        return DrawerWallpaperBlurHelper.screenBoundsForOrientation(getContext(), orientation);
    }

    private int getCurrentDisplayRotation(@NonNull DeviceProfile dp) {
        int displayRotation = DrawerWallpaperBlurHelper.displayRotation(getContext());
        if (displayRotation >= 0) {
            return displayRotation;
        }
        return dp.getDeviceProperties().getRotationHint();
    }

    private float getCurrentWallpaperOffsetX() {
        if (Utilities.ATLEAST_S) {
            float liveOffset = app.lawnchair.theme.blur.HomeBackdrop.lastWallpaperOffset();
            if (!Float.isNaN(liveOffset)) {
                return liveOffset;
            }
        }
        if (mActivityContext instanceof Launcher launcher) {
            Workspace<?> workspace = launcher.getWorkspace();
            if (workspace != null && workspace.getChildCount() > 0) {
                return workspace.getWallpaperOffsetForCenterPage();
            }
        }
        return 0.5f;
    }

    // -----------------------------------------------------------------------

    public class AdapterHolder {
        public static final int MAIN = 0;
        public static final int WORK = 1;
        public static final int SEARCH = 2;
        public static final int CUSTOM_BASE = 3;

        private final int mType;
        public final BaseAllAppsAdapter<T> mAdapter;
        final RecyclerView.LayoutManager mLayoutManager;
        @Nullable final HorizontalPageSnapper mHorizontalPageSnapper;
        final AlphabeticalAppsList<T> mAppsList;
        final Rect mPadding = new Rect();
        final Rect mClipBounds = new Rect();
        boolean mHasClipBounds = false;
        AllAppsRecyclerView mRecyclerView;
        private OnFocusChangeListener mOnFocusChangeListener;

        AdapterHolder(int type, AlphabeticalAppsList<T> appsList) {
            mType = type;
            mAppsList = appsList;
            mAdapter = createAdapter(mAppsList);
            mAppsList.setAdapter(mAdapter);
            if (mIsHorizontalDrawer && type != SEARCH) {
                DeviceProfile dp = mActivityContext.getDeviceProfile();
                HorizontalPagedAppsLayoutManager horizontalLm =
                        new HorizontalPagedAppsLayoutManager(
                                dp.numShownAllAppsColumns,
                                dp.numShownAllAppsRows,
                                dp.getAllAppsCellHeightMultiplier());
                horizontalLm.setOnPageScrollListener(
                        (scrollX, maxScrollX, pageCount, currentPage, isRtl) -> {
                            if (isActiveAppsTab(type)) {
                                syncHorizontalPageIndicator(
                                        scrollX, maxScrollX, pageCount, currentPage, isRtl);
                            }
                        });
                mLayoutManager = horizontalLm;
                mHorizontalPageSnapper = new HorizontalPageSnapper();
            } else {
                mLayoutManager = mAdapter.getLayoutManager();
                mHorizontalPageSnapper = null;
            }
        }

        void setup(@NonNull View rv, @Nullable Predicate<ItemInfo> matcher) {
            mAppsList.updateItemFilter(matcher);
            mRecyclerView = (AllAppsRecyclerView) rv;
            mHasClipBounds = false;
            mRecyclerView.bindFastScrollbar(mFastScroller, ALL_APPS_SCROLLER);
            mRecyclerView.setEdgeEffectFactory(createEdgeEffectFactory());
            mRecyclerView.setApps(mAppsList);
            mRecyclerView.setLayoutManager(mLayoutManager);
            mRecyclerView.setAdapter(mAdapter);
            if (mHorizontalPageSnapper != null) {
                mHorizontalPageSnapper.attachToRecyclerView(mRecyclerView);
            }
            mRecyclerView.setHasFixedSize(true);
            mRecyclerView.setItemAnimator(null);
            onInitializeRecyclerView(mRecyclerView);
            FocusedItemDecorator focusedItemDecorator = isSearch()
                    ? new FocusedItemDecorator(new ViewGroupFocusHelper(mRecyclerView))
                    : new FocusedItemDecorator(mRecyclerView);
            mRecyclerView.addItemDecoration(focusedItemDecorator);
            if (isSearch()) {
                RecyclerView.ItemDecoration searchDecorator =
                        getMainAdapterProvider().getDecorator();
                if (searchDecorator != null) mRecyclerView.addItemDecoration(searchDecorator);
            }
            mOnFocusChangeListener = focusedItemDecorator.getFocusListener();
            mAdapter.setIconFocusListener(mOnFocusChangeListener);
            applyPadding();
        }

        void applyClipBounds(int left, int top, int right, int bottom) {
            if (mRecyclerView == null) return;
            if (mHasClipBounds
                    && mClipBounds.left == left
                    && mClipBounds.top == top
                    && mClipBounds.right == right
                    && mClipBounds.bottom == bottom) {
                return;
            }
            mClipBounds.set(left, top, right, bottom);
            mHasClipBounds = true;
            mRecyclerView.setClipBounds(mClipBounds);
        }

        void applyPadding() {
            if (mRecyclerView != null) {
                int bottomOffset = 0;
                if (isWork() && mWorkManager.getWorkUtilityView() != null) {
                    // mPadding.bottom already includes bottomInset (max of mInsets.bottom and nav bar scrim).
                    bottomOffset = mWorkManager.getWorkUtilityView().getHeight();
                } else if (isMain() && mPrivateProfileManager != null) {
                    Optional<AdapterItem> psHeader = mAppsList.getAdapterItems().stream()
                            .filter(item -> item.viewType == VIEW_TYPE_PRIVATE_SPACE_HEADER)
                            .findFirst();
                    if (psHeader.isPresent()) bottomOffset = mPrivateSpaceBottomExtraSpace;
                }
                if (isSearchBarFloating()) bottomOffset += mSearchContainer.getHeight();
                mRecyclerView.setPadding(mPadding.left, mPadding.top, mPadding.right,
                        mPadding.bottom + bottomOffset);
                if (mIsHorizontalDrawer && isActiveAppsTab(mType)) {
                    updateHorizontalPageIndicatorBottomMargin();
                }
            }
        }

        private boolean isWork()   { return mType == WORK; }
        private boolean isSearch() { return mType == SEARCH; }
        private boolean isMain()   { return mType == MAIN; }
    }
}
