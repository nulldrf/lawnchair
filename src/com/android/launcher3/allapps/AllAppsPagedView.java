/*
 * Copyright (C) 2018 The Android Open Source Project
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

import static com.android.launcher3.logging.StatsLogManager.LauncherEvent.LAUNCHER_ALLAPPS_SWIPE_TO_PERSONAL_TAB;
import static com.android.launcher3.logging.StatsLogManager.LauncherEvent.LAUNCHER_ALLAPPS_SWIPE_TO_WORK_TAB;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.Interpolator;
import android.widget.OverScroller;

import com.android.launcher3.PagedView;
import com.android.launcher3.anim.SpringAnimationBuilder;
import com.android.launcher3.views.ActivityContext;
import com.android.launcher3.workprofile.PersonalWorkPagedView;

import app.lawnchair.allapps.HorizontalPagedAppsLayoutManager;

/**
 * A {@link PagedView} for showing different views for the personal, work profile, and custom
 * drawer tabs in the {@link ActivityAllAppsContainerView}.
 */
public class AllAppsPagedView extends PersonalWorkPagedView {

    // Matches HorizontalPageSnapper's M3E expressive spring physics.
    private static final float M3E_SNAP_DAMPING_RATIO = 0.78f;
    private static final float M3E_SNAP_STIFFNESS = 400f;
    private static final float MAX_NORMALIZED_START_VELOCITY = 6f;
    private static final int MIN_SNAP_DURATION_MS = 200;
    private static final int MAX_SNAP_DURATION_MS = 440;

    private float mNestedDownX;
    private float mNestedDownY;
    private float mPendingSnapVelocityPxPerSec = 0f;

    public AllAppsPagedView(Context context) {
        this(context, null);
    }

    public AllAppsPagedView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public AllAppsPagedView(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            mNestedDownX = ev.getX();
            mNestedDownY = ev.getY();
        } else if (action == MotionEvent.ACTION_MOVE) {
            View currentChild = getChildAt(getCurrentPage());
            if (currentChild instanceof AllAppsRecyclerView rv
                    && rv.getLayoutManager() instanceof HorizontalPagedAppsLayoutManager) {
                float dx = ev.getX() - mNestedDownX;
                float dy = ev.getY() - mNestedDownY;
                if (Math.abs(dx) > Math.abs(dy) && Math.abs(dx) > 0f) {
                    // Positive direction = finger dragging left (scroll content toward right).
                    int direction = dx < 0f ? 1 : -1;
                    if (rv.canScrollHorizontally(direction)) {
                        return false;
                    }
                }
            }
        }
        return super.onInterceptTouchEvent(ev);
    }

    @Override
    public boolean requestChildRectangleOnScreen(
            View child, android.graphics.Rect rectangle, boolean immediate) {
        if (indexOfChild(child) != getNextPage()) {
            return false;
        }
        return super.requestChildRectangleOnScreen(child, rectangle, immediate);
    }

    @Override
    protected void onScrollChanged(int l, int t, int oldl, int oldt) {
        super.onScrollChanged(l, t, oldl, oldt);
        int pageCount = getChildCount();
        if (pageCount <= 1) return;

        for (int i = 0; i < pageCount; i++) {
            View page = getChildAt(i);
            if (page == null) continue;
            int pageWidth = page.getWidth();
            if (pageWidth <= 0) continue;
            float scrollProgress = (float) (l - page.getLeft()) / pageWidth;
            float absProgress = Math.min(1f, Math.abs(scrollProgress));
            // Subtle M3E spatial transition: gentle scale/alpha fade without bounce.
            float eased = absProgress * absProgress * (3f - 2f * absProgress);
            float alpha = 1f - 0.32f * eased;
            float scale = 1f - 0.04f * eased;
            page.setAlpha(alpha);
            page.setPivotX(pageWidth * 0.5f);
            page.setPivotY(page.getHeight() * 0.5f);
            page.setScaleX(scale);
            page.setScaleY(scale);
        }
    }

    @Override
    protected boolean snapToPageWithVelocity(int whichPage, int velocity) {
        int previousPage = mCurrentPage;
        mPendingSnapVelocityPxPerSec = -velocity;
        boolean resp = super.snapToPageWithVelocity(whichPage, velocity);
        mPendingSnapVelocityPxPerSec = 0f;
        if (resp && whichPage != previousPage) {
            ActivityContext.lookupContext(getContext()).getStatsLogManager().logger()
                    .log(previousPage < whichPage
                            ? LAUNCHER_ALLAPPS_SWIPE_TO_WORK_TAB
                            : LAUNCHER_ALLAPPS_SWIPE_TO_PERSONAL_TAB);
        }
        return resp;
    }

    @Override
    protected boolean snapToPage(int whichPage, int delta, int duration, boolean immediate) {
        if (!immediate && delta != 0) {
            float normalizedVelocity = Math.max(
                    -MAX_NORMALIZED_START_VELOCITY,
                    Math.min(MAX_NORMALIZED_START_VELOCITY,
                            mPendingSnapVelocityPxPerSec / (float) delta));
            float minVisibleChange = 1f / Math.max(1, Math.abs(delta));
            SpringAnimationBuilder spring = new SpringAnimationBuilder(getContext())
                    .setStartValue(0f)
                    .setEndValue(1f)
                    .setStartVelocity(normalizedVelocity)
                    .setDampingRatio(M3E_SNAP_DAMPING_RATIO)
                    .setStiffness(M3E_SNAP_STIFFNESS)
                    .setMinimumVisibleChange(minVisibleChange)
                    .computeParams();

            int springDurationMs = Math.max(
                    MIN_SNAP_DURATION_MS,
                    Math.min(MAX_SNAP_DURATION_MS, (int) spring.getDuration()));
            Interpolator springInterpolator = t -> t >= 1f ? 1f : spring.getInterpolatedValue(t);
            mScroller = new OverScroller(getContext(), springInterpolator);
            return super.snapToPage(whichPage, delta, springDurationMs, false);
        }
        return super.snapToPage(whichPage, delta, duration, immediate);
    }
}
