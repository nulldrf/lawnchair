/*
 * Copyright (C) 2009 The Android Open Source Project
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

package com.android.launcher3.widget;

import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import app.lawnchair.LawnchairAppWidgetHostView;

/**
 * Specific {@link AppWidgetHost} that creates our {@link LauncherAppWidgetHostView}
 * which correctly captures all long-press events. This ensures that users can
 * always pick up and move widgets.
 */
class LauncherAppWidgetHost extends ListenableAppWidgetHost {

    @Nullable
    private ListenableHostView mViewToRecycle;

    LauncherAppWidgetHost(@NonNull Context context, int appWidgetId) {
        super(context, appWidgetId);
    }

    /**
     * Sets the view to be recycled for the next widget creation.
     */
    public void recycleViewForNextCreation(ListenableHostView viewToRecycle) {
        mViewToRecycle = viewToRecycle;
    }

    @VisibleForTesting
    @Nullable ListenableHostView getViewToRecycle() {
        return mViewToRecycle;
    }

    @Override
    @NonNull
    public LauncherAppWidgetHostView onCreateView(Context context, int appWidgetId,
            AppWidgetProviderInfo appWidget) {
        Context hostContext = context;
        if (mViewToRecycle == null && com.android.launcher3.Utilities.ATLEAST_U) {
            hostContext = new WidgetClickContext(context);
        }
        ListenableHostView result =
                mViewToRecycle != null ? mViewToRecycle : new ListenableHostView(hostContext);
        mViewToRecycle = null;
        // LC-Note: This is needed for LawnchairWidgetHolder... I don't have apt description for this one
        getHolders().forEach(holder -> holder.mViews.put(appWidgetId, result));
        return result;
    }

    /**
     * Ensures widget clicks routed through {@link android.content.Context#startIntentSender}
     * (including collection item fill-in intents and non-Quickstep fallback paths) carry the
     * host's background activity launch opt-in on Android 14-17.
     */
    private static final class WidgetClickContext extends android.content.ContextWrapper {
        WidgetClickContext(Context base) {
            super(base);
        }

        @Override
        public void startIntentSender(
                android.content.IntentSender intent,
                @Nullable android.content.Intent fillInIntent,
                int flagsMask,
                int flagsValues,
                int extraFlags) throws android.content.IntentSender.SendIntentException {
            startIntentSender(intent, fillInIntent, flagsMask, flagsValues, extraFlags, null);
        }

        @Override
        public void startIntentSender(
                android.content.IntentSender intent,
                @Nullable android.content.Intent fillInIntent,
                int flagsMask,
                int flagsValues,
                int extraFlags,
                @Nullable android.os.Bundle options)
                throws android.content.IntentSender.SendIntentException {
            super.startIntentSender(
                    intent,
                    fillInIntent,
                    flagsMask,
                    flagsValues,
                    extraFlags,
                    com.android.launcher3.Utilities.addBGLaunchOptions(options));
        }
    }

    /**
     * The same as super.clearViews(), except with the scope exposed
     */
    @Override
    public void clearViews() {
        super.clearViews();
    }
}
