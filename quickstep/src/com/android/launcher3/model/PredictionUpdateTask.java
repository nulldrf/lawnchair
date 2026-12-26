/*
 * Copyright (C) 2020 The Android Open Source Project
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
package com.android.launcher3.model;

import static com.android.launcher3.EncryptionType.ENCRYPTED;
import static com.android.launcher3.LauncherPrefs.nonRestorableItem;
import static com.android.launcher3.LauncherSettings.Favorites.ITEM_TYPE_DEEP_SHORTCUT;
import static com.android.quickstep.InstantAppResolverImpl.COMPONENT_CLASS_MARKER;

import android.app.prediction.AppTarget;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.ShortcutInfo;
import android.os.UserHandle;

import androidx.annotation.NonNull;

import com.android.launcher3.ConstantItem;
import com.android.launcher3.LauncherModel.ModelUpdateTask;
import com.android.launcher3.LauncherPrefs;
import com.android.launcher3.icons.IconCache;
import com.android.launcher3.model.data.AppInfo;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.model.data.PredictedContainerInfo;
import com.android.launcher3.model.data.WorkspaceItemInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Task to update model as a result of predicted apps update
 */
public class PredictionUpdateTask implements ModelUpdateTask {

    public static final ConstantItem<Boolean> LAST_PREDICTION_ENABLED =
            nonRestorableItem("last_prediction_enabled_state", true, ENCRYPTED);

    private final List<AppTarget> mTargets;
    private final PredictorState mPredictorState;

    public PredictionUpdateTask(PredictorState predictorState, List<AppTarget> targets) {
        mPredictorState = predictorState;
        mTargets = targets;
    }

    @Override
    public void execute(@NonNull ModelTaskController taskController, @NonNull BgDataModel dataModel,
            @NonNull AllAppsList apps) {
        IconCache iconCache = taskController.getIconCache();
        Context context = taskController.getContext();

        // TODO: remove this
        LauncherPrefs.get(context).put(LAST_PREDICTION_ENABLED, !mTargets.isEmpty());

        Set<UserHandle> usersForChangedShortcuts =
                dataModel.itemsIdMap.getPredictedContents(mPredictorState.containerId).stream()
                        .filter(info -> info != null &&
                                info.itemType == ITEM_TYPE_DEEP_SHORTCUT)
                        .map(info -> info.user)
                        .collect(Collectors.toSet());

        final Set<String> hiddenApps = app.lawnchair.preferences2.PreferenceCacheExtensionsKt
                .firstCached(app.lawnchair.preferences2.PreferenceManager2.getInstance(context)
                        .getHiddenApps());
        final android.os.UserManager userManager = context.getSystemService(
                android.os.UserManager.class);
        final LauncherApps launcherApps = context.getSystemService(LauncherApps.class);
        final com.android.launcher3.pm.UserCache userCache =
                com.android.launcher3.pm.UserCache.INSTANCE.get(context);
        final Set<String> seenKeys = new java.util.HashSet<>(mTargets.size());

        List<ItemInfo> items = new ArrayList<>(mTargets.size());
        for (AppTarget target : mTargets) {
            WorkspaceItemInfo itemInfo;
            ShortcutInfo si = target.getShortcutInfo();
            if (si != null) {
                UserHandle shortcutUser = si.getUserHandle();
                if (userCache.getUserInfo(shortcutUser).isPrivate()
                        || (userManager != null && userManager.isQuietModeEnabled(shortcutUser))) {
                    continue;
                }
                String dedupKey = "sc:"
                        + com.android.launcher3.shortcuts.ShortcutKey.fromInfo(si).toString();
                if (!seenKeys.add(dedupKey)) {
                    continue;
                }
                usersForChangedShortcuts.add(shortcutUser);
                itemInfo = new WorkspaceItemInfo(si, context);
                iconCache.getShortcutIcon(itemInfo, si);
            } else {
                String className = target.getClassName();
                if (COMPONENT_CLASS_MARKER.equals(className)) {
                    // TODO: Implement this
                    continue;
                }
                ComponentName cn = new ComponentName(target.getPackageName(), className);
                UserHandle user = target.getUser();
                if (userCache.getUserInfo(user).isPrivate()
                        || (userManager != null && userManager.isQuietModeEnabled(user))) {
                    continue;
                }
                com.android.launcher3.util.ComponentKey componentKey =
                        new com.android.launcher3.util.ComponentKey(cn, user);
                if (hiddenApps.contains(componentKey.toString())
                        || !seenKeys.add("app:" + componentKey.toString())) {
                    continue;
                }
                if (launcherApps != null) {
                    try {
                        if (!launcherApps.isPackageEnabled(cn.getPackageName(), user)) {
                            continue;
                        }
                        LauncherActivityInfo checkLai = launcherApps.resolveActivity(
                                AppInfo.makeLaunchIntent(cn), user);
                        if (checkLai == null) {
                            continue;
                        }
                        android.content.pm.ApplicationInfo checkAppInfo =
                                checkLai.getApplicationInfo();
                        if (!checkAppInfo.enabled
                                || (checkAppInfo.flags
                                        & android.content.pm.ApplicationInfo.FLAG_SUSPENDED) != 0) {
                            continue;
                        }
                    } catch (Exception e) {
                        continue;
                    }
                }
                itemInfo = apps.data.stream()
                        .filter(info -> user.equals(info.user) && cn.equals(info.componentName))
                        .map(ai -> {
                            iconCache.getTitleAndIcon(ai, mPredictorState.lookupFlag);
                            return ai.makeWorkspaceItem(context);
                        })
                        .findAny()
                        .orElseGet(() -> {
                            if (launcherApps == null) {
                                return null;
                            }
                            LauncherActivityInfo lai = launcherApps
                                    .resolveActivity(AppInfo.makeLaunchIntent(cn), user);
                            if (lai == null) {
                                return null;
                            }
                            AppInfo ai = new AppInfo(context, lai, user);
                            iconCache.getTitleAndIcon(ai, lai, mPredictorState.lookupFlag);
                            return ai.makeWorkspaceItem(context);
                        });

                if (itemInfo == null) {
                    continue;
                }
            }

            itemInfo.container = mPredictorState.containerId;
            items.add(itemInfo);
        }

        PredictedContainerInfo pci = new PredictedContainerInfo(mPredictorState.containerId, items);
        dataModel.updateAndDispatchItem(pci /* item */, null /* owner */);
        taskController.bindUpdatedWorkspaceItems(Collections.singleton(pci));
        usersForChangedShortcuts.forEach(u -> dataModel.updateShortcutPinnedState(context, u));

        // Save to disk
        mPredictorState.storage.write(context, pci.getContents());
    }
}
