/*
 * Copyright (C) 2017 The Android Open Source Project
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
package com.android.launcher3.workprofile;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.DeviceProfile;
import com.android.launcher3.R;
import com.android.launcher3.pageindicators.PageIndicator;
import com.android.launcher3.views.ActivityContext;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.lawnchair.font.FontManager;
import app.lawnchair.theme.color.tokens.ColorStateListTokens;
import app.lawnchair.theme.drawable.DrawableTokens;

/**
 * Supports Personal/Work tabs and scrollable custom tabs in the app drawer, as well as
 * Personal/Work tabs in the widget picker.
 */
public class PersonalWorkSlidingTabStrip extends LinearLayout implements PageIndicator {
    public static final String KEY_MAIN = "main";
    public static final String KEY_WORK = "work";

    private static final float M3E_TAB_SELECT_START_SCALE = 0.94f;
    private static final long M3E_TAB_SELECT_DURATION_MS = 200L;
    private static final float M3E_TAB_SELECT_TENSION = 0.9f;
    private static final float SCROLLABLE_TAB_WIDTH_FRACTION = 0.35f;

    /**
     * Describes a single tab with a stable identity key, display title, and Android view ID.
     */
    public static final class TabItem {
        @NonNull public final String key;
        @NonNull public final CharSequence title;
        public final int viewId;

        public TabItem(@NonNull String key, @NonNull CharSequence title, int viewId) {
            this.key = key;
            this.title = title;
            this.viewId = viewId;
        }
    }

    private final boolean mIsAlignOnIcon;
    private final OvershootInterpolator mTabSelectInterpolator =
            new OvershootInterpolator(M3E_TAB_SELECT_TENSION);
    private final Map<String, Button> mTabsByKey = new HashMap<>();

    private OnActivePageChangedListener mOnActivePageChangedListener;
    private int mLastActivePage = 0;
    private boolean mIsScrollableCustomTabs = false;
    private boolean mIsUserScrollingTabs = false;

    @Nullable private HorizontalScrollView mScrollView;
    @Nullable private LinearLayout mTabContainer;

    public PersonalWorkSlidingTabStrip(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        TypedArray typedArray = context.obtainStyledAttributes(attrs,
                R.styleable.PersonalWorkSlidingTabStrip);
        mIsAlignOnIcon = typedArray.getBoolean(
                R.styleable.PersonalWorkSlidingTabStrip_alignOnIcon, false);
        typedArray.recycle();
    }

    public boolean isScrollableCustomTabs() {
        return mIsScrollableCustomTabs;
    }

    // Lawnchair: This function themes the work mode tab and toggle
    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();

        int count = getChildCount();
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (child instanceof Button tab) {
                styleTab(tab);
            }
        }
    }

    private void styleTab(Button tab) {
        tab.setAllCaps(false);
        tab.setSingleLine(true);
        tab.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tab.setGravity(Gravity.CENTER);
        tab.setBackground(DrawableTokens.AllAppsTabsBackground.resolve(getContext()));
        tab.setTextColor(ColorStateListTokens.AllAppsTabText.resolve(getContext()));
        FontManager.INSTANCE.get(getContext()).setCustomFont(tab, R.id.font_body_medium);
    }

    private void ensureScrollableContainer() {
        if (mScrollView != null && mTabContainer != null) return;

        mScrollView = new HorizontalScrollView(getContext()) {
            @Override
            public boolean onInterceptTouchEvent(MotionEvent ev) {
                int action = ev.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    mIsUserScrollingTabs = false;
                }
                return super.onInterceptTouchEvent(ev);
            }

            @Override
            public boolean onTouchEvent(MotionEvent ev) {
                int action = ev.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                    mIsUserScrollingTabs = true;
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    mIsUserScrollingTabs = false;
                }
                return super.onTouchEvent(ev);
            }
        };
        mScrollView.setLayoutParams(new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        mScrollView.setHorizontalScrollBarEnabled(false);
        // Enable native Android stretch overscroll animation on the tab row.
        mScrollView.setOverScrollMode(OVER_SCROLL_ALWAYS);
        mScrollView.setFillViewport(false);
        mScrollView.setClipToPadding(false);

        mTabContainer = new LinearLayout(getContext());
        mTabContainer.setOrientation(HORIZONTAL);
        mTabContainer.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        mTabContainer.setLayoutParams(new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        mScrollView.addView(mTabContainer);
    }

    /**
     * Rebuilds the tab strip with scrollable tabs and stretch overscroll.
     */
    public void setCustomTabs(@NonNull List<TabItem> items) {
        mIsScrollableCustomTabs = true;
        ensureScrollableContainer();

        removeAllViews();
        addView(mScrollView);
        mTabContainer.removeAllViews();
        mTabsByKey.clear();

        LayoutInflater inflater = LayoutInflater.from(getContext());
        int horizontalGap = getResources().getDimensionPixelSize(
                R.dimen.all_apps_tabs_button_horizontal_padding);
        int count = items.size();

        for (int i = 0; i < count; i++) {
            TabItem item = items.get(i);
            Button tab = (Button) inflater.inflate(
                    R.layout.all_apps_tab_button, mTabContainer, false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT);
            lp.setMarginStart(i == 0 ? 0 : horizontalGap);
            lp.setMarginEnd(i == count - 1 ? 0 : horizontalGap);
            tab.setLayoutParams(lp);
            tab.setText(item.title);
            tab.setContentDescription(item.title);
            tab.setId(item.viewId);
            tab.setTag(item.key);
            styleTab(tab);
            mTabContainer.addView(tab);
            mTabsByKey.put(item.key, tab);
        }

        if (getMeasuredWidth() > 0) {
            updateScrollableTabWidths(getMeasuredWidth());
        }
        setAlpha(1f);
        setVisibility(VISIBLE);
        requestLayout();
        invalidate();
        post(() -> scrollToTab(mLastActivePage, false));
    }

    /**
     * Updates the displayed title and accessibility label for the tab matching {@code key}.
     */
    public void updateTabTitle(@NonNull String key, @NonNull CharSequence title) {
        Button tab = mTabsByKey.get(key);
        if (tab != null) {
            tab.setText(title);
            tab.setContentDescription(title);
        }
    }

    /**
     * Sizes tabs cleanly: 2 tabs fill the row evenly; 3+ tabs use a slightly more compact width
     * (~40% of the strip) so ~2.5 tabs are visible at once and the strip scrolls smoothly.
     */
    private void updateScrollableTabWidths(int stripWidth) {
        if (!mIsScrollableCustomTabs || mTabContainer == null || stripWidth <= 0) return;
        int count = mTabContainer.getChildCount();
        if (count <= 0) return;
        int horizontalGap = getResources().getDimensionPixelSize(
                R.dimen.all_apps_tabs_button_horizontal_padding);
        int tabWidth = count <= 2
                ? Math.max(1, (stripWidth - 2 * horizontalGap) / 2)
                : Math.max(1, Math.round((stripWidth - 2 * horizontalGap) * SCROLLABLE_TAB_WIDTH_FRACTION));
        for (int i = 0; i < count; i++) {
            View child = mTabContainer.getChildAt(i);
            ViewGroup.LayoutParams lp = child.getLayoutParams();
            if (lp != null && lp.width != tabWidth) {
                lp.width = tabWidth;
                child.setLayoutParams(lp);
            }
        }
    }

    /**
     * Returns the number of actual tab buttons in this strip.
     */
    public int getTabCount() {
        return getTabsRoot().getChildCount();
    }

    /**
     * Returns the tab button at {@code index}, or {@code null} if out of bounds.
     */
    @Nullable
    public View getTabAt(int index) {
        ViewGroup root = getTabsRoot();
        return (index >= 0 && index < root.getChildCount()) ? root.getChildAt(index) : null;
    }

    private ViewGroup getTabsRoot() {
        return (mIsScrollableCustomTabs && mTabContainer != null) ? mTabContainer : this;
    }

    /**
     * Highlights tab with index pos and applies a subtle M3E scale "bite" on selection change.
     */
    public void updateTabTextColor(int pos) {
        updateTabTextColor(pos, false);
    }

    private void updateTabTextColor(int pos, boolean animate) {
        ViewGroup root = getTabsRoot();
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            if (!(child instanceof Button tab)) continue;
            boolean selected = (i == pos);
            boolean changed = tab.isSelected() != selected;
            tab.setSelected(selected);
            if (animate && changed && selected) {
                tab.animate().cancel();
                tab.setScaleX(M3E_TAB_SELECT_START_SCALE);
                tab.setScaleY(M3E_TAB_SELECT_START_SCALE);
                tab.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(M3E_TAB_SELECT_DURATION_MS)
                        .setInterpolator(mTabSelectInterpolator)
                        .start();
            }
        }
    }

    private void scrollToTab(int index, boolean smooth) {
        if (!mIsScrollableCustomTabs || mScrollView == null || mTabContainer == null) return;
        View tab = getTabAt(index);
        if (tab == null) return;
        int scrollViewWidth = mScrollView.getWidth();
        if (scrollViewWidth <= 0) return;

        int targetScrollX = tab.getLeft() - (scrollViewWidth - tab.getWidth()) / 2;
        int maxScrollX = Math.max(0, mTabContainer.getWidth() - scrollViewWidth);
        int clamped = Math.max(0, Math.min(targetScrollX, maxScrollX));
        if (smooth) {
            mScrollView.smoothScrollTo(clamped, 0);
        } else {
            mScrollView.scrollTo(clamped, 0);
        }
    }

    @Override
    public void setScroll(int currentScroll, int totalScroll) {
        if (!mIsScrollableCustomTabs || mIsUserScrollingTabs
                || mScrollView == null || mTabContainer == null) {
            return;
        }
        if (totalScroll <= 0) return;
        int maxTabScroll = Math.max(0, mTabContainer.getWidth() - mScrollView.getWidth());
        if (maxTabScroll <= 0) return;

        float progress = Math.max(0f, Math.min(1f, (float) currentScroll / totalScroll));
        mScrollView.scrollTo(Math.round(progress * maxTabScroll), 0);
    }

    @Override
    public void setActiveMarker(int activePage) {
        boolean changed = mLastActivePage != activePage;
        updateTabTextColor(activePage, changed);
        if (mIsScrollableCustomTabs) {
            post(() -> scrollToTab(activePage, changed));
        }
        if (mOnActivePageChangedListener != null && changed) {
            mOnActivePageChangedListener.onActivePageChanged(activePage);
        }
        mLastActivePage = activePage;
    }

    public void setOnActivePageChangedListener(OnActivePageChangedListener listener) {
        mOnActivePageChangedListener = listener;
    }

    @Override
    public void setMarkersCount(int numMarkers) {
    }

    @Override
    public boolean hasOverlappingRendering() {
        return false;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (mIsScrollableCustomTabs && w != oldw) {
            post(() -> scrollToTab(mLastActivePage, false));
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int measuredWidth = MeasureSpec.getSize(widthMeasureSpec);
        if (mIsAlignOnIcon) {
            measuredWidth = getTabWidth(getContext(), measuredWidth);
            widthMeasureSpec = MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY);
        }
        if (mIsScrollableCustomTabs && measuredWidth > 0) {
            updateScrollableTabWidths(measuredWidth);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    /**
     * Returns distance between left and right app icons
     */
    public static int getTabWidth(Context context, int totalWidth) {
        DeviceProfile grid = ActivityContext.lookupContext(context).getDeviceProfile();
        int iconPadding = totalWidth / grid.numShownAllAppsColumns
                - grid.getAllAppsProfile().getIconSizePx();
        return totalWidth - iconPadding;
    }

    /**
     * Interface definition for a callback to be invoked when an active page has been changed.
     */
    public interface OnActivePageChangedListener {
        /** Called when the active page has been changed. */
        void onActivePageChanged(int currentActivePage);
    }
}
