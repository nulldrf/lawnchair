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

import com.android.launcher3.PagedView;
import com.android.launcher3.views.ActivityContext;
import com.android.launcher3.workprofile.PersonalWorkPagedView;

import app.lawnchair.allapps.HorizontalPagedAppsLayoutManager;

/**
 * A {@link PagedView} for showing different views for the personal and work profile respectively
 * in the {@link BaseAllAppsContainerView}.
 */
public class AllAppsPagedView extends PersonalWorkPagedView {

    private float mNestedDownX;
    private float mNestedDownY;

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
        boolean resp = super.snapToPageWithVelocity(whichPage, velocity);
        if (resp && whichPage != mCurrentPage) {
            ActivityContext.lookupContext(getContext()).getStatsLogManager().logger()
                    .log(mCurrentPage < whichPage
                            ? LAUNCHER_ALLAPPS_SWIPE_TO_WORK_TAB
                            : LAUNCHER_ALLAPPS_SWIPE_TO_PERSONAL_TAB);
        }
        return resp;
    }
}
