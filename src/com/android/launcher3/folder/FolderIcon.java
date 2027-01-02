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
 *
 * Modifications copyright 2025 Lawnchair
 */

package com.android.launcher3.folder;

import static com.android.launcher3.Flags.enableCursorHoverStates;
import static com.android.launcher3.folder.ClippedFolderIconLayoutRule.ICON_OVERLAP_FACTOR;
import static com.android.launcher3.folder.ClippedFolderIconLayoutRule.MAX_NUM_ITEMS_IN_PREVIEW;
import static com.android.launcher3.folder.FolderGridOrganizer.createFolderGridOrganizer;
import static com.android.launcher3.folder.PreviewItemManager.INITIAL_ITEM_ANIMATION_DURATION;
import static com.android.launcher3.logging.StatsLogManager.LauncherEvent.LAUNCHER_FOLDER_AUTO_LABELED;
import static com.android.launcher3.logging.StatsLogManager.LauncherEvent.LAUNCHER_FOLDER_AUTO_LABELING_SKIPPED_EMPTY_PRIMARY;
import static com.android.launcher3.logging.StatsLogManager.LauncherEvent.LAUNCHER_FOLDER_AUTO_LABELING_SKIPPED_EMPTY_SUGGESTIONS;
import static com.android.launcher3.model.data.FolderInfo.willAcceptItemType;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.Property;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewDebug;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.app.animation.Interpolators;
import com.android.launcher3.Alarm;
import com.android.launcher3.BubbleTextView;
import com.android.launcher3.CellLayout;
import com.android.launcher3.CheckLongPressHelper;
import com.android.launcher3.DeviceProfile;
import com.android.launcher3.DropTarget.DragObject;
import com.android.launcher3.Launcher;
import com.android.launcher3.LauncherSettings;
import com.android.launcher3.LauncherState;
import com.android.launcher3.OnAlarmListener;
import com.android.launcher3.R;
import com.android.launcher3.Reorderable;
import com.android.launcher3.Utilities;
import com.android.launcher3.Workspace;
import com.android.launcher3.allapps.ActivityAllAppsContainerView;
import com.android.launcher3.celllayout.CellLayoutLayoutParams;
import com.android.launcher3.dot.FolderDotInfo;
import com.android.launcher3.dragndrop.BaseItemDragListener;
import com.android.launcher3.dragndrop.DragLayer;
import com.android.launcher3.dragndrop.DragView;
import com.android.launcher3.dragndrop.DraggableView;
import com.android.launcher3.icons.DotRenderer;
import com.android.launcher3.icons.FastBitmapDrawable;
import com.android.launcher3.logger.LauncherAtom.FromState;
import com.android.launcher3.logger.LauncherAtom.ToState;
import com.android.launcher3.logging.InstanceId;
import com.android.launcher3.logging.StatsLogManager;
import com.android.launcher3.model.data.AppPairInfo;
import com.android.launcher3.model.data.FolderInfo;
import com.android.launcher3.model.data.FolderInfo.LabelState;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.model.data.ItemInfoWithIcon;
import com.android.launcher3.model.data.WorkspaceItemFactory;
import com.android.launcher3.model.data.WorkspaceItemInfo;
import com.android.launcher3.util.SafeCloseable;
import com.android.launcher3.util.MultiTranslateDelegate;
import com.android.launcher3.util.SafeCloseable;
import com.android.launcher3.util.Thunk;
import com.android.launcher3.views.ActivityContext;
import com.android.launcher3.views.FloatingIconViewCompanion;
import com.android.launcher3.widget.PendingAddShortcutInfo;

import app.lawnchair.data.iconoverride.IconOverrideRepository;
import app.lawnchair.folder.EnlargedFolderRenderer;
import app.lawnchair.gestures.FolderCoverGestureListener;
import app.lawnchair.icons.FolderCustomIconHelper;
import app.lawnchair.theme.ThemeProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * An icon that can appear on in the workspace representing an {@link Folder}.
 */
public class FolderIcon extends FrameLayout implements FloatingIconViewCompanion,
        DraggableView, Reorderable, app.lawnchair.theme.blur.GlassBackdropContent {

    private final MultiTranslateDelegate mTranslateDelegate = new MultiTranslateDelegate(this);
    @Thunk ActivityContext mActivity;
    @Thunk Folder mFolder;
    public FolderInfo mInfo;

    private CheckLongPressHelper mLongPressHelper;

    static final int DROP_IN_ANIMATION_DURATION = 400;

    // Flag whether the folder should open itself when an item is dragged over is enabled.
    public static final boolean SPRING_LOADING_ENABLED = true;

    // Delay when drag enters until the folder opens, in miliseconds.
    private static final int ON_OPEN_DELAY = 800;

    @Thunk BubbleTextView mFolderName;
    private boolean mIsTextVisible = true;
    @Nullable
    private FolderCoverGestureListener mCoverGestureListener;
    private boolean mShouldHandleCoverSwipeTouch;
    @Nullable
    private EnlargedFolderRenderer mEnlargedRenderer;
    private float mLastTouchDownX = -1f;
    private float mLastTouchDownY = -1f;

    PreviewBackground mBackground = new PreviewBackground(getContext());
    private boolean mBackgroundIsVisible = true;

    FolderGridOrganizer mPreviewVerifier;
    ClippedFolderIconLayoutRule mPreviewLayoutRule;
    private PreviewItemManager mPreviewItemManager;

    // Re-resolves the folder preview background color (ColorTokens / folder color
    // preference) whenever the app's theme changes. Color resolution is otherwise
    // only triggered by layout size/padding changes in PreviewItemManager, so
    // without this, accent/wallpaper/style changes never reach the closed-folder
    // preview after its first layout pass.
    private final ThemeProvider.ColorSchemeChangeListener mColorSchemeChangeListener =
            () -> {
                mPreviewItemManager.invalidateColors();
                if (mEnlargedRenderer != null) {
                    mEnlargedRenderer.invalidateColors();
                }
                if (usesSingleIconPresentation()) {
                    updateCoverMode();
                }
                invalidate();
            };

    private final Runnable mFolderOverrideListener = this::onCustomIconChanged;
    private PreviewItemDrawingParams mTmpParams = new PreviewItemDrawingParams(0, 0, 0);
    private List<ItemInfo> mCurrentPreviewItems = new ArrayList<>();

    boolean mAnimating = false;

    private Alarm mOpenAlarm = new Alarm(Looper.getMainLooper());

    private boolean mForceHideDot;
    @ViewDebug.ExportedProperty(category = "launcher", deepExport = true)
    private final FolderDotInfo mDotInfo = new FolderDotInfo();
    private DotRenderer mDotRenderer;
    @ViewDebug.ExportedProperty(category = "launcher", deepExport = true)
    private DotRenderer.DrawParams mDotParams;
    private float mDotScale;
    private Animator mDotScaleAnim;

    private Rect mTouchArea = new Rect();

    private float mScaleForReorderBounce = 1f;

    private static final Property<FolderIcon, Float> DOT_SCALE_PROPERTY
            = new Property<FolderIcon, Float>(Float.TYPE, "dotScale") {
        @Override
        public Float get(FolderIcon folderIcon) {
            return folderIcon.mDotScale;
        }

        @Override
        public void set(FolderIcon folderIcon, Float value) {
            folderIcon.mDotScale = value;
            folderIcon.invalidate();
        }
    };

    public FolderIcon(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public FolderIcon(Context context) {
        super(context);
        init();
    }

    private void init() {
        mLongPressHelper = new CheckLongPressHelper(this);
        mPreviewLayoutRule = new ClippedFolderIconLayoutRule();
        mPreviewItemManager = new PreviewItemManager(this);
        mEnlargedRenderer = new EnlargedFolderRenderer(getContext(), this);
        mDotParams = new DotRenderer.DrawParams();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ThemeProvider.INSTANCE.get(getContext()).addListener(mColorSchemeChangeListener);
        IconOverrideRepository.INSTANCE.get(getContext())
                .addFolderOverrideListener(mFolderOverrideListener);
        if (hasCustomIcon()) {
            updateCoverMode();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        ThemeProvider.INSTANCE.get(getContext()).removeListener(mColorSchemeChangeListener);
        IconOverrideRepository.INSTANCE.get(getContext())
                .removeFolderOverrideListener(mFolderOverrideListener);
    }

    public static <T extends Context & ActivityContext> FolderIcon inflateFolderAndIcon(int resId,
            T activityContext, ViewGroup group, FolderInfo folderInfo) {
        Folder folder = Folder.fromXml(activityContext);

        FolderIcon icon = inflateIcon(resId, activityContext, group, folderInfo);
        folder.setFolderIcon(icon);
        folder.bind(folderInfo);

        icon.setFolder(folder);
        return icon;
    }

    /**
     * Builds a FolderIcon to be added to the activity.
     * This method doesn't add any listeners to the FolderInfo, and hence any changes to the info
     * will not be reflected in the folder.
     */
    public static FolderIcon inflateIcon(int resId, ActivityContext activity,
            @Nullable ViewGroup group, FolderInfo folderInfo) {
        @SuppressWarnings("all") // suppress dead code warning
        final boolean error = INITIAL_ITEM_ANIMATION_DURATION >= DROP_IN_ANIMATION_DURATION;
        if (error) {
            throw new IllegalStateException("DROP_IN_ANIMATION_DURATION must be greater than " +
                    "INITIAL_ITEM_ANIMATION_DURATION, as sequencing of adding first two items " +
                    "is dependent on this");
        }

        DeviceProfile grid = activity.getDeviceProfile();
        LayoutInflater inflater = (group != null)
                ? LayoutInflater.from(group.getContext())
                : activity.getLayoutInflater();
        FolderIcon icon = (FolderIcon) inflater.inflate(resId, group, false);

        icon.setClipToPadding(false);
        icon.setClipChildren(false);
        icon.mFolderName = icon.findViewById(R.id.folder_icon_name);
        icon.mFolderName.setCenterVertically(false);
        icon.mFolderName.setText(folderInfo.title);
        // Lawnchair: apply workspace icon text colour preference to the folder name label.
        app.lawnchair.util.LawnchairUtilsKt.overrideWorkspaceTextColor(icon.mFolderName);
        icon.mFolderName.setCompoundDrawablePadding(0);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) icon.mFolderName.getLayoutParams();
        if (folderInfo.container == ItemInfo.NO_ID) {
            lp.topMargin = grid.getAllAppsProfile().getIconSizePx() + grid.getAllAppsProfile().getIconDrawablePaddingPx();
            icon.mBackground = new PreviewBackground(activity.getDragLayer().getContext());
            icon.mPreviewLayoutRule.setCenterSingleItem(true);
        } else {
            lp.topMargin = grid.iconSizePx + grid.iconDrawablePaddingPx;
        }

        icon.setTag(folderInfo);
        icon.setOnClickListener(activity.getItemOnClickListener());
        icon.mInfo = folderInfo;
        icon.mActivity = activity;
        icon.mDotRenderer = folderInfo.container == ItemInfo.NO_ID
                ? grid.mDotRendererAllApps
                : grid.mDotRendererWorkSpace;

        icon.setContentDescription(icon.getAccessiblityTitle(folderInfo.title));
        icon.updateDotInfo();

        icon.setAccessibilityDelegate(activity.getAccessibilityDelegate());

        icon.mPreviewVerifier = createFolderGridOrganizer(activity.getDeviceProfile());
        icon.mPreviewVerifier.setFolderInfo(folderInfo);
        icon.updatePreviewItems(false);
        icon.updateCoverMode();

        return icon;
    }

    public void animateBgShadowAndStroke() {
        mBackground.fadeInBackgroundShadow();
        mBackground.animateBackgroundStroke();
    }

    public BubbleTextView getFolderName() {
        return mFolderName;
    }

    public void getPreviewBounds(Rect outBounds) {
        if (isEnlargedActive() && mEnlargedRenderer != null) {
            mEnlargedRenderer.getCardBounds(outBounds);
            return;
        }
        mPreviewItemManager.recomputePreviewDrawingParams();
        mBackground.getBounds(outBounds);
        // The preview items go outside of the bounds of the background.
        Utilities.scaleRectAboutCenter(outBounds, ICON_OVERLAP_FACTOR);
    }

    public float getBackgroundStrokeWidth() {
        return mBackground.getStrokeWidth();
    }

    public Folder getFolder() {
        return mFolder;
    }

    private void setFolder(Folder folder) {
        mFolder = folder;
    }

    private boolean willAcceptItem(ItemInfo item) {
        return (willAcceptItemType(item.itemType) && item != mInfo && !mFolder.isOpen());
    }

    public boolean acceptDrop(ItemInfo dragInfo) {
        return !mFolder.isDestroyed() && willAcceptItem(dragInfo);
    }

    public void onDragEnter(ItemInfo dragInfo) {
        if (mFolder.isDestroyed() || !willAcceptItem(dragInfo)) return;
        CellLayoutLayoutParams lp = (CellLayoutLayoutParams) getLayoutParams();
        CellLayout cl = (CellLayout) getParent().getParent();

        mBackground.animateToAccept(cl, lp.getCellX(), lp.getCellY());
        mOpenAlarm.setOnAlarmListener(mOnOpenListener);
        if (SPRING_LOADING_ENABLED &&
                ((dragInfo instanceof WorkspaceItemFactory)
                        || (dragInfo instanceof PendingAddShortcutInfo)
                        || Folder.willAccept(dragInfo))) {
            mOpenAlarm.setAlarm(ON_OPEN_DELAY);
        }
    }

    OnAlarmListener mOnOpenListener = new OnAlarmListener() {
        public void onAlarm(Alarm alarm) {
            mFolder.beginExternalDrag();
        }
    };

    public Drawable prepareCreateAnimation(final View destView) {
        return mPreviewItemManager.prepareCreateAnimation(destView);
    }

    public void performCreateAnimation(final ItemInfo destInfo, final View destView,
            final ItemInfo srcInfo, final DragObject d, Rect dstRect,
            float scaleRelativeToDragLayer) {
        prepareCreateAnimation(destView);
        getFolder().addFolderContent(destInfo);
        // This will animate the first item from it's position as an icon into its
        // position as the first item in the preview
        startFirstItemAnimation(false /* reverse */, null);

        // This will animate the dragView (srcView) into the new folder
        onDrop(srcInfo, d, dstRect, scaleRelativeToDragLayer, 1,
                false /* itemReturnedOnFailedDrop */);
    }

    public void performDestroyAnimation(Runnable onCompleteRunnable) {
        // This will animate the final item in the preview to be full size.
        startFirstItemAnimation(true /* reverse */, onCompleteRunnable);
    }

    // LC-Note: the preview can come back empty (see the b/383526431 log in
    // FolderGridOrganizer), and createFirstItemAnimation reads its first item. Skip the
    // animation then instead of crashing, but still run the completion callback.
    private void startFirstItemAnimation(boolean reverse, Runnable onCompleteRunnable) {
        if (!mPreviewItemManager.hasPreviewItems()) {
            if (onCompleteRunnable != null) onCompleteRunnable.run();
            return;
        }
        mPreviewItemManager.createFirstItemAnimation(reverse, onCompleteRunnable).start();
    }

    public void onDragExit() {
        mBackground.animateToRest();
        mOpenAlarm.cancelAlarm();
    }

    private void onDrop(final ItemInfo item, DragObject d, Rect finalRect,
            float scaleRelativeToDragLayer, int index, boolean itemReturnedOnFailedDrop) {
        item.cellX = -1;
        item.cellY = -1;
        DragView animateView = d.dragView;
        // Typically, the animateView corresponds to the DragView; however, if this is being done
        // after a configuration activity (ie. for a Shortcut being dragged from AllApps) we
        // will not have a view to animate
        if (animateView != null && mActivity instanceof Launcher) {
            final Launcher launcher = (Launcher) mActivity;
            DragLayer dragLayer = launcher.getDragLayer();
            Rect to = finalRect;
            if (to == null && !isInAppDrawer()) {
                to = new Rect();
                Workspace<?> workspace = launcher.getWorkspace();
                // Set cellLayout and this to it's final state to compute final animation locations
                workspace.setFinalTransitionTransform();
                float scaleX = getScaleX();
                float scaleY = getScaleY();
                setScaleX(1.0f);
                setScaleY(1.0f);
                scaleRelativeToDragLayer = dragLayer.getDescendantRectRelativeToSelf(this, to);
                // Finished computing final animation locations, restore current state
                setScaleX(scaleX);
                setScaleY(scaleY);
                workspace.resetTransitionTransform();
            }

            int numItemsInPreview = Math.min(MAX_NUM_ITEMS_IN_PREVIEW, index + 1);
            boolean itemAdded = false;
            if (itemReturnedOnFailedDrop || index >= MAX_NUM_ITEMS_IN_PREVIEW) {
                List<ItemInfo> oldPreviewItems = new ArrayList<>(mCurrentPreviewItems);
                getFolder().addFolderContent(item, index, false);
                mCurrentPreviewItems.clear();
                mCurrentPreviewItems.addAll(getPreviewItemsOnPage(0));

                if (!oldPreviewItems.equals(mCurrentPreviewItems)) {
                    int newIndex = mCurrentPreviewItems.indexOf(item);
                    if (newIndex >= 0) {
                        // If the item dropped is going to be in the preview, we update the
                        // index here to reflect its position in the preview.
                        index = newIndex;
                    }

                    mPreviewItemManager.hidePreviewItem(index, true);
                    mPreviewItemManager.onDrop(oldPreviewItems, mCurrentPreviewItems, item);
                    itemAdded = true;
                } else {
                    getFolder().removeFolderContent(false, item);
                }
            }

            if (!itemAdded) {
                getFolder().addFolderContent(item, index, true);
            }

            int[] center = new int[2];
            float scale = getLocalCenterForIndex(index, numItemsInPreview, center);
            center[0] = Math.round(scaleRelativeToDragLayer * center[0]);
            center[1] = Math.round(scaleRelativeToDragLayer * center[1]);

            // Lawnchair-TODO: if to is null we skip immediately to place the item. destination can be null (or nowhere)
            if (to != null) {
                to.offset(center[0] - animateView.getMeasuredWidth() / 2,
                        center[1] - animateView.getMeasuredHeight() / 2);

                float finalAlpha = (index < MAX_NUM_ITEMS_IN_PREVIEW
                        && !usesSingleIconPresentation()
                        && !isEnlargedActive()) ? 1f : 0f;

                float finalScale = scale * scaleRelativeToDragLayer;

                // Account for potentially different icon sizes with non-default grid settings
                if (d.dragSource instanceof ActivityAllAppsContainerView) {
                    DeviceProfile grid = mActivity.getDeviceProfile();
                    float containerScale = (1f * grid.iconSizePx
                            / grid.getAllAppsProfile().getIconSizePx());
                    finalScale *= containerScale;
                }

                final int finalIndex = index;
                dragLayer.animateView(animateView, to, finalAlpha,
                        finalScale, finalScale, DROP_IN_ANIMATION_DURATION,
                        Interpolators.DECELERATE_2,
                        () -> {
                            mPreviewItemManager.hidePreviewItem(finalIndex, false);
                            mFolder.showItem(item);
                        },
                        DragLayer.ANIMATION_END_DISAPPEAR, null);

                mFolder.hideItem(item);

                if (!itemAdded) mPreviewItemManager.hidePreviewItem(index, true);
            }
            d.folderNameSuggestionLoader.getSuggestedFolderName(mInfo.getAppContents(),
                    folderNameInfos -> postDelayed(() -> {
                        setLabelSuggestion(folderNameInfos, d.logInstanceId);
                        invalidate();
                    }, DROP_IN_ANIMATION_DURATION));

        } else {
            getFolder().addFolderContent(item);
        }
    }
    
    public boolean isInAppDrawer() {
        return mInfo.container == ItemInfo.NO_ID;
    }

    /**
     * Set the suggested folder name.
     */
    public void setLabelSuggestion(FolderNameInfos nameInfos, InstanceId instanceId) {
        if (!mInfo.getLabelState().equals(LabelState.UNLABELED)) {
            return;
        }
        if (nameInfos == null || !nameInfos.hasSuggestions()) {
            StatsLogManager.newInstance(getContext()).logger()
                    .withInstanceId(instanceId)
                    .withItemInfo(mInfo)
                    .log(LAUNCHER_FOLDER_AUTO_LABELING_SKIPPED_EMPTY_SUGGESTIONS);
            return;
        }
        if (!nameInfos.hasPrimary()) {
            StatsLogManager.newInstance(getContext()).logger()
                    .withInstanceId(instanceId)
                    .withItemInfo(mInfo)
                    .log(LAUNCHER_FOLDER_AUTO_LABELING_SKIPPED_EMPTY_PRIMARY);
            return;
        }
        CharSequence newTitle = nameInfos.getLabels()[0];
        FromState fromState = mInfo.getFromLabelState();

        mInfo.setTitle(newTitle, mActivity.getModelWriter());
        onTitleChanged(mInfo.title);
        mFolder.getFolderName().setText(mInfo.title);

        // Logging for folder creation flow
        StatsLogManager.newInstance(getContext()).logger()
                .withInstanceId(instanceId)
                .withItemInfo(mInfo)
                .withFromState(fromState)
                .withToState(ToState.TO_SUGGESTION0)
                // When LAUNCHER_FOLDER_LABEL_UPDATED event.edit_text does not have delimiter,
                // event is assumed to be folder creation on the server side.
                .withEditText(newTitle.toString())
                .log(LAUNCHER_FOLDER_AUTO_LABELED);
    }


    public void onDrop(DragObject d, boolean itemReturnedOnFailedDrop) {
        ItemInfo item;
        if (d.dragInfo instanceof WorkspaceItemFactory) {
            // Came from all apps -- make a copy
            item = ((WorkspaceItemFactory) d.dragInfo).makeWorkspaceItem(getContext());
        } else if (d.dragSource instanceof BaseItemDragListener){
            // Came from a different window -- make a copy
            if (d.dragInfo instanceof AppPairInfo) {
                // dragged item is app pair
                item = new AppPairInfo((AppPairInfo) d.dragInfo);
            } else {
                // dragged item is WorkspaceItemInfo
                item = new WorkspaceItemInfo((WorkspaceItemInfo) d.dragInfo);
            }
        } else {
            item = d.dragInfo;
        }
        mFolder.notifyDrop();
        onDrop(item, d, null, 1.0f,
                itemReturnedOnFailedDrop ? item.rank : mInfo.getContents().size(),
                itemReturnedOnFailedDrop
        );
    }

    /** Keep the notification dot up to date with the sum of all the content's dots. */
    public void updateDotInfo() {
        boolean hadDot = mDotInfo.hasDot();
        mDotInfo.reset();
        for (ItemInfo si : mInfo.getContents()) {
            mDotInfo.addDotInfo(mActivity.getDotInfoForItem(si));
        }
        boolean isDotted = mDotInfo.hasDot();
        float newDotScale = isDotted ? 1f : 0f;
        // Animate when a dot is first added or when it is removed.
        if ((hadDot ^ isDotted) && isShown()) {
            animateDotScale(newDotScale);
        } else {
            cancelDotScaleAnim();
            mDotScale = newDotScale;
            invalidate();
        }
        if (usesSingleIconPresentation()) {
            if (hasCustomIcon()) {
                if (isCoverModeActive()) {
                    ItemInfoWithIcon coverInfo = getCoverInfo();
                    if (coverInfo != null) {
                        mFolderName.applyDotState(coverInfo, isShown());
                    } else {
                        mFolderName.applyDirectDotInfo(mDotInfo.hasDot() ? mDotInfo : null, isShown());
                    }
                } else {
                    mFolderName.applyDirectDotInfo(mDotInfo.hasDot() ? mDotInfo : null, isShown());
                }
            } else if (isCoverModeActive()) {
                ItemInfoWithIcon coverInfo = getCoverInfo();
                if (coverInfo != null) {
                    mFolderName.applyDotState(coverInfo, isShown());
                }
            }
        }
    }

    public ClippedFolderIconLayoutRule getLayoutRule() {
        return mPreviewLayoutRule;
    }

    @Override
    public void setForceHideDot(boolean forceHideDot) {
        if (mForceHideDot == forceHideDot) {
            return;
        }
        mForceHideDot = forceHideDot;
        if (mFolderName != null) {
            mFolderName.setForceHideDot(forceHideDot);
        }

        if (forceHideDot) {
            invalidate();
        } else if (hasDot()) {
            animateDotScale(0, 1);
        }
    }

    private void cancelDotScaleAnim() {
        if (mDotScaleAnim != null) {
            mDotScaleAnim.cancel();
        }
    }

    public void animateDotScale(float... dotScales) {
        if (usesSingleIconPresentation()) {
            mFolderName.animateDotScale(dotScales);
            return;
        }
        cancelDotScaleAnim();
        mDotScaleAnim = ObjectAnimator.ofFloat(this, DOT_SCALE_PROPERTY, dotScales);
        mDotScaleAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                mDotScaleAnim = null;
            }
        });
        mDotScaleAnim.start();
    }

    public boolean hasDot() {
        if (usesSingleIconPresentation()) {
            return mFolderName != null && mFolderName.hasDot();
        }
        return mDotInfo != null && mDotInfo.hasDot();
    }

    private float getLocalCenterForIndex(int index, int curNumItems, int[] center) {
        mTmpParams = mPreviewItemManager.computePreviewItemDrawingParams(
                Math.min(MAX_NUM_ITEMS_IN_PREVIEW, index), curNumItems, mTmpParams);

        mTmpParams.transX += mBackground.basePreviewOffsetX;
        mTmpParams.transY += mBackground.basePreviewOffsetY;

        float intrinsicIconSize = mPreviewItemManager.getIntrinsicIconSize();
        float offsetX = mTmpParams.transX + (mTmpParams.scale * intrinsicIconSize) / 2;
        float offsetY = mTmpParams.transY + (mTmpParams.scale * intrinsicIconSize) / 2;

        center[0] = Math.round(offsetX);
        center[1] = Math.round(offsetY);
        return mTmpParams.scale;
    }

    public void setFolderBackground(PreviewBackground bg) {
        mBackground = bg;
        mBackground.setInvalidateDelegate(this);
    }

    @Override
    public void setIconVisible(boolean visible) {
        mBackgroundIsVisible = visible;
        if (usesSingleIconPresentation()) {
            mFolderName.setIconVisible(visible);
        }
        invalidate();
    }

    public boolean getIconVisible() {
        return mBackgroundIsVisible;
    }

    public PreviewBackground getFolderBackground() {
        return mBackground;
    }

    public PreviewItemManager getPreviewItemManager() {
        return mPreviewItemManager;
    }

    /**
     * Lawnchair: Returns whether this folder is currently displayed as an enlarged 2x2 workspace
     * folder card.
     */
    public boolean isEnlargedActive() {
        return mInfo != null
                && mInfo.isEnlarged()
                && !isInAppDrawer()
                && !isInHotseat()
                && mInfo.spanX >= 2
                && mInfo.spanY >= 2;
    }

    private static final int[] ENLARGED_SLOT_ACTION_IDS = {
            R.id.a11y_enlarged_folder_slot_0,
            R.id.a11y_enlarged_folder_slot_1,
            R.id.a11y_enlarged_folder_slot_2,
            R.id.a11y_enlarged_folder_slot_3,
    };

    /**
     * Lawnchair: Hit-tests the last touch-down point against directly-tappable app slots inside
     * an enlarged 2x2 folder, returning the tapped item or {@code null} to open the full folder.
     */
    @Nullable
    public ItemInfo getEnlargedTouchedItem() {
        if (!isEnlargedActive() || mEnlargedRenderer == null) {
            return null;
        }
        kotlin.Pair<ItemInfo, Rect> hit = mEnlargedRenderer.findDirectLaunchItem(
                mLastTouchDownX, mLastTouchDownY);
        return hit != null ? hit.getFirst() : null;
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (isEnlargedActive() && !isEnlargedHeroMode() && mEnlargedRenderer != null) {
            java.util.List<ItemInfo> items = mEnlargedRenderer.getDirectLaunchItems();
            int count = Math.min(items.size(), ENLARGED_SLOT_ACTION_IDS.length);
            for (int i = 0; i < count; i++) {
                ItemInfo item = items.get(i);
                CharSequence label = item.title;
                if (label != null && label.length() > 0) {
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                            ENLARGED_SLOT_ACTION_IDS[i],
                            getResources().getString(R.string.a11y_open_app, label)));
                }
            }
            info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                    R.id.a11y_enlarged_folder_open,
                    getResources().getString(R.string.a11y_open_folder)));
        }
    }

    @Override
    public boolean performAccessibilityAction(int action, Bundle arguments) {
        if (isEnlargedActive() && !isEnlargedHeroMode() && mEnlargedRenderer != null) {
            if (action == R.id.a11y_enlarged_folder_open) {
                com.android.launcher3.touch.ItemClickHandler.openFolder(this);
                return true;
            }
            java.util.List<ItemInfo> items = mEnlargedRenderer.getDirectLaunchItems();
            int count = Math.min(items.size(), ENLARGED_SLOT_ACTION_IDS.length);
            for (int i = 0; i < count; i++) {
                if (action == ENLARGED_SLOT_ACTION_IDS[i]) {
                    return com.android.launcher3.touch.ItemClickHandler
                            .launchEnlargedFolderItem(this, items.get(i));
                }
            }
            if (action == AccessibilityNodeInfo.ACTION_CLICK) {
                // Clear any stale touch-down coordinates so TalkBack activation opens the folder
                // predictably instead of launching whichever slot was last physically touched.
                mLastTouchDownX = -1f;
                mLastTouchDownY = -1f;
            }
        }
        return super.performAccessibilityAction(action, arguments);
    }

    /**
     * Lawnchair: Returns whether this enlarged folder currently displays a single hero icon
     * (custom folder icon or Cover Mode first-app icon) rather than the default 2x2 grid.
     */
    public boolean isEnlargedHeroMode() {
        return isEnlargedActive() && mEnlargedRenderer != null && mEnlargedRenderer.isHeroModeActive();
    }

    public void drawEnlargedDragBackground(Canvas canvas) {
        if (isEnlargedActive() && mEnlargedRenderer != null) {
            mEnlargedRenderer.drawDragBackground(canvas);
        }
    }

    public void drawEnlargedDragForeground(Canvas canvas) {
        if (isEnlargedActive() && mEnlargedRenderer != null) {
            mEnlargedRenderer.drawDragForeground(
                    canvas, mActivity, getCurrentDotRenderer(), mForceHideDot);
        }
    }

    /**
     * Lawnchair: Returns the rendered card side length (px) of an enlarged 2x2 folder.
     */
    public float getEnlargedCardSidePx() {
        return (isEnlargedActive() && mEnlargedRenderer != null)
                ? mEnlargedRenderer.getCardSidePx()
                : 0f;
    }

    /**
     * Lawnchair: Returns the primary quadrant icon size (px) used as the baseline scale when
     * animating an enlarged 2x2 folder grid, or 0 in hero mode.
     */
    public float getEnlargedAnimationBaseSlotSizePx() {
        return (isEnlargedActive() && mEnlargedRenderer != null)
                ? mEnlargedRenderer.getAnimationBaseSlotSizePx()
                : 0f;
    }

    /**
     * Lawnchair: Returns how many page-0 items are visibly shown on the closed enlarged card.
     */
    public int getEnlargedVisiblePreviewCount(int totalCount) {
        return (isEnlargedActive() && mEnlargedRenderer != null)
                ? mEnlargedRenderer.getVisiblePreviewCount(totalCount)
                : 0;
    }

    /**
     * Lawnchair: Writes the closed-state slot rect (relative to the enlarged card's top-left)
     * for item {@code index} out of {@code totalCount} into {@code outRect}.
     */
    public boolean getEnlargedAnimationSlotRect(int index, int totalCount, @NonNull RectF outRect) {
        return isEnlargedActive()
                && mEnlargedRenderer != null
                && mEnlargedRenderer.getAnimationSlotRectRelativeToCard(index, totalCount, outRect);
    }

    /**
     * Lawnchair: Refreshes layout and presentation after toggling enlarged 2x2 mode.
     */
    public void onEnlargedChanged() {
        if (mEnlargedRenderer != null) {
            mEnlargedRenderer.invalidateDrawables();
        }
        mPreviewItemManager.invalidateColors();
        updateCoverMode();
        updateDotInfo();
        invalidate();
        requestLayout();
    }

    /**
     * Lawnchair: Returns whether this folder currently has a custom icon override applied.
     */
    public boolean hasCustomIcon() {
        return mInfo != null
                && !isInAppDrawer()
                && FolderCustomIconHelper.hasCustomIcon(getContext(), mInfo.id);
    }

    /**
     * Lawnchair: Returns whether this 1x1 folder should render as a single full-size icon via
     * {@link #mFolderName} (either because a custom folder icon is set or Cover Mode is active).
     * Enlarged 2x2 folders render their custom/cover icon directly via {@link EnlargedFolderRenderer}.
     */
    public boolean usesSingleIconPresentation() {
        return !isEnlargedActive() && (hasCustomIcon() || isCoverModeActive());
    }

    /**
     * Lawnchair: Computes the exact preview/icon bounds of this FolderIcon in DragLayer
     * coordinates for full-screen folder morph animations, returning the scale relative to
     * DragLayer.
     */
    public float getFullScreenPreviewBounds(
            @NonNull com.android.launcher3.views.BaseDragLayer dragLayer,
            @NonNull RectF outRect) {
        Rect iconRect = new Rect();
        float scale = dragLayer.getDescendantRectRelativeToSelf(this, iconRect);
        if (!Float.isFinite(scale) || scale <= 0f) {
            scale = 1f;
        }
        if (iconRect.isEmpty()) {
            outRect.setEmpty();
            return scale;
        }
        if (usesSingleIconPresentation() && !isEnlargedActive()) {
            Rect iconBounds = new Rect();
            mFolderName.getIconBounds(iconBounds);
            if (!iconBounds.isEmpty()) {
                float left = iconRect.left + (mFolderName.getLeft() + iconBounds.left) * scale;
                float top = iconRect.top + (mFolderName.getTop() + iconBounds.top) * scale;
                outRect.set(
                        left,
                        top,
                        left + iconBounds.width() * scale,
                        top + iconBounds.height() * scale);
                return scale;
            }
        }
        int scaledRadius = mBackground != null ? mBackground.getScaledRadius() : 0;
        if (scaledRadius > 0) {
            float size = (scaledRadius * 2f) * scale;
            float left = iconRect.left + mBackground.getOffsetX() * scale;
            float top = iconRect.top + mBackground.getOffsetY() * scale;
            outRect.set(left, top, left + size, top + size);
            return scale;
        }
        DeviceProfile dp = mActivity.getDeviceProfile();
        float diameter = (isEnlargedActive() && getEnlargedCardSidePx() > 0f)
                ? getEnlargedCardSidePx() * scale
                : Math.max(1, dp.folderIconSizePx) * scale;
        float cx = iconRect.exactCenterX();
        float cy = isEnlargedActive()
                ? iconRect.exactCenterY()
                : iconRect.top + getPaddingTop() * scale + diameter / 2f;
        float half = diameter / 2f;
        outRect.set(cx - half, cy - half, cx + half, cy + half);
        return scale;
    }

    /**
     * Lawnchair: Computes the closed preview slot rect for item {@code index} on {@code page}
     * in PreviewBackground-local coordinates (relative to the top-left of
     * {@link #getFullScreenPreviewBounds}). Returns {@code false} for cover/hero modes.
     */
    public boolean getFullScreenPreviewItemSlot(
            int index,
            int numItemsOnPage,
            int page,
            @NonNull RectF outSlotInPreview) {
        if (isEnlargedActive()) {
            if (isEnlargedHeroMode()) {
                return false;
            }
            return getEnlargedAnimationSlotRect(index, numItemsOnPage, outSlotInPreview);
        }
        if (usesSingleIconPresentation()) {
            return false;
        }
        if (mPreviewLayoutRule.getIconSize() <= 0f) {
            mPreviewItemManager.recomputePreviewDrawingParams();
        }
        float iconSize = mPreviewLayoutRule.getIconSize();
        if (iconSize <= 0f) {
            return false;
        }
        int pageLayoutCount = (numItemsOnPage < ClippedFolderIconLayoutRule.MAX_NUM_ITEMS_IN_PREVIEW
                && page > 0)
                ? ClippedFolderIconLayoutRule.MAX_NUM_ITEMS_IN_PREVIEW
                : numItemsOnPage;
        mPreviewLayoutRule.computeSpringAnimationItemParams(
                index, pageLayoutCount, page, mTmpParams);
        float radiusDiff = mBackground != null
                ? (mBackground.getScaledRadius() - mBackground.getRadius())
                : 0f;
        float itemSize = iconSize * mTmpParams.scale;
        float left = mTmpParams.transX + radiusDiff;
        float top = mTmpParams.transY + radiusDiff;
        outSlotInPreview.set(left, top, left + itemSize, top + itemSize);
        return true;
    }

    /**
     * Lawnchair: Returns whether Cover Mode is enabled on this folder and a cover item is
     * available to display.
     */
    public boolean isCoverModeActive() {
        return mInfo != null
                && mInfo.isCoverMode()
                && getCoverInfo() != null;
    }

    /**
     * Lawnchair: Returns the first icon-bearing item inside this folder used as the cover icon,
     * or {@code null} if unavailable.
     */
    @Nullable
    public ItemInfoWithIcon getCoverInfo() {
        if (mInfo == null) {
            return null;
        }
        ItemInfo first = mInfo.getCoverInfo();
        return first instanceof ItemInfoWithIcon ? (ItemInfoWithIcon) first : null;
    }

    /**
     * Lawnchair: Refreshes the cover icon presentation after toggling Cover Mode.
     */
    public void onCoverModeChanged() {
        if (mEnlargedRenderer != null) {
            mEnlargedRenderer.invalidateDrawables();
        }
        updateCoverMode();
        updateDotInfo();
        invalidate();
        requestLayout();
    }

    /**
     * Lawnchair: Refreshes the folder icon presentation after changing or resetting its custom icon.
     */
    public void onCustomIconChanged() {
        if (mEnlargedRenderer != null) {
            mEnlargedRenderer.invalidateDrawables();
        }
        updateCoverMode();
        updateDotInfo();
        invalidate();
        requestLayout();
    }

    private void applyResolvedCustomFolderIcon(@NonNull FastBitmapDrawable icon) {
        if (mFolderName == null || !hasCustomIcon() || isEnlargedActive()) {
            return;
        }
        mFolderName.applyCustomFolderIcon(
                icon,
                (!isCoverModeActive() && mDotInfo.hasDot()) ? mDotInfo : null);
        if (isCoverModeActive()) {
            ItemInfoWithIcon coverInfo = getCoverInfo();
            if (coverInfo != null) {
                mFolderName.applyDotState(coverInfo, false /* animate */);
            }
        }
        mFolderName.setIconVisible(mBackgroundIsVisible);
        mFolderName.setForceHideDot(mForceHideDot);
        invalidate();
    }

    /**
     * Lawnchair: Returns whether this 1x1 folder should use Samsung-style horizontal
     * icon-left / label-right layout in phone landscape (workspace or horizontal app drawer).
     */
    public boolean isHorizontalFolderLayout() {
        if (mActivity == null || isEnlargedActive() || isInHotseat()) {
            return false;
        }
        DeviceProfile grid = mActivity.getDeviceProfile();
        return isInAppDrawer()
                ? grid.isHorizontalAllAppsIconLayout()
                : grid.isHorizontalIconLayout();
    }

    /**
     * Lawnchair: Returns whether this enlarged 2x2 folder uses horizontal side-label layout
     * in phone landscape.
     */
    public boolean isEnlargedHorizontalLayout() {
        return isEnlargedActive()
                && mActivity != null
                && mActivity.getDeviceProfile().isHorizontalIconLayout();
    }

    /**
     * Lawnchair: Returns whether this folder (either 1x1 or enlarged 2x2) is laid out with its
     * icon/card on the start side and its label beside it in phone landscape.
     */
    public boolean isHorizontalOrEnlargedLandscape() {
        return isHorizontalFolderLayout() || isEnlargedHorizontalLayout();
    }

    /**
     * Lawnchair: Refreshes folder label orientation and preview offsets when the folder moves
     * between containers (e.g. workspace <-> hotseat) in phone landscape.
     */
    public void refreshHorizontalLayout() {
        mPreviewItemManager.invalidateColors();
        updateCoverMode();
        requestLayout();
        invalidate();
    }

    /**
     * Lawnchair: Updates both relative (start/end) and resolved (left/right) horizontal margins
     * immediately so {@link FrameLayout#onMeasure} always sees the new offsets on the same pass,
     * preventing stale margins after orientation changes or folder resizing.
     */
    private void applyLabelHorizontalMargins(
            FrameLayout.LayoutParams lp, int startMargin, int endMargin) {
        boolean isRtl = Utilities.isRtl(getResources());
        lp.setMarginStart(startMargin);
        lp.setMarginEnd(endMargin);
        lp.leftMargin = isRtl ? endMargin : startMargin;
        lp.rightMargin = isRtl ? startMargin : endMargin;
        lp.resolveLayoutDirection(getLayoutDirection());
    }

    /**
     * Lawnchair: Synchronizes {@link #mFolderName}'s layout, compound icon, dot state, and swipe
     * gesture listener with the current custom folder icon / Cover Mode state without modifying
     * the folder's title.
     */
    void updateCoverMode() {
        if (mFolderName == null || mActivity == null || mInfo == null) {
            return;
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) mFolderName.getLayoutParams();
        DeviceProfile grid = mActivity.getDeviceProfile();

        boolean customIcon = hasCustomIcon();
        boolean coverMode = isCoverModeActive();
        boolean horizontal = isHorizontalFolderLayout();

        if (isEnlargedActive()) {
            if (isEnlargedHorizontalLayout()) {
                lp.topMargin = 0;
                int startMargin = mEnlargedRenderer != null
                        ? mEnlargedRenderer.getLabelStartMarginPx()
                        : 0;
                int endMargin = mEnlargedRenderer != null
                        ? mEnlargedRenderer.getLabelEndMarginPx()
                        : 0;
                applyLabelHorizontalMargins(lp, startMargin, endMargin);
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                mFolderName.setLayoutHorizontal(false);
                mFolderName.setSingleLine(true);
                mFolderName.setMaxLines(1);
                mFolderName.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                mFolderName.setTextAlignment(TEXT_ALIGNMENT_VIEW_START);
            } else {
                applyLabelHorizontalMargins(lp, 0, 0);
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                if (mEnlargedRenderer != null && mEnlargedRenderer.getLabelTopMarginPx() > 0) {
                    lp.topMargin = mEnlargedRenderer.getLabelTopMarginPx();
                }
                mFolderName.setLayoutHorizontal(false);
                mFolderName.setSingleLine(true);
                mFolderName.setMaxLines(1);
                mFolderName.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
                mFolderName.setTextAlignment(TEXT_ALIGNMENT_GRAVITY);
            }
            mFolderName.setCompoundDrawablePadding(0);
            mFolderName.clearCoverIcon();
            mFolderName.setVisibility(mIsTextVisible ? VISIBLE : INVISIBLE);
            mFolderName.setTextVisibility(mIsTextVisible);
            if (coverMode && !isInAppDrawer()) {
                if (mCoverGestureListener == null) {
                    mCoverGestureListener = new FolderCoverGestureListener(this);
                }
            } else {
                mCoverGestureListener = null;
                mShouldHandleCoverSwipeTouch = false;
            }
            return;
        }

        if (customIcon || coverMode) {
            lp.topMargin = 0;
            applyLabelHorizontalMargins(lp, 0, 0);
            lp.height = horizontal
                    ? ViewGroup.LayoutParams.MATCH_PARENT
                    : ViewGroup.LayoutParams.WRAP_CONTENT;
            mFolderName.setSingleLine(true);
            mFolderName.setMaxLines(1);
            mFolderName.setLayoutHorizontal(horizontal);
            if (isInAppDrawer()) {
                mFolderName.setCompoundDrawablePadding(
                        grid.getAllAppsProfile().getIconDrawablePaddingPx());
            } else {
                mFolderName.setCompoundDrawablePadding(grid.iconDrawablePaddingPx);
            }
            if (customIcon) {
                FastBitmapDrawable cached = FolderCustomIconHelper
                        .getCachedFastBitmapDrawable(getContext(), mInfo.id);
                if (cached != null) {
                    applyResolvedCustomFolderIcon(cached);
                } else {
                    int expectedFolderId = mInfo.id;
                    FolderCustomIconHelper.loadFastBitmapDrawableAsync(
                            getContext(),
                            expectedFolderId,
                            drawable -> {
                                if (drawable != null && mInfo != null
                                        && mInfo.id == expectedFolderId
                                        && hasCustomIcon()
                                        && !isEnlargedActive()) {
                                    applyResolvedCustomFolderIcon(drawable);
                                }
                            });
                }
            } else {
                ItemInfoWithIcon coverInfo = getCoverInfo();
                if (coverInfo != null) {
                    mFolderName.applyCoverIcon(coverInfo);
                    mFolderName.setIconVisible(mBackgroundIsVisible);
                    mFolderName.setForceHideDot(mForceHideDot);
                }
            }
            // Keep mFolderName VISIBLE so the single icon stays visible in the dock even when
            // dock labels are hidden (mIsTextVisible == false).
            mFolderName.setVisibility(VISIBLE);
            mFolderName.setTextVisibility(mIsTextVisible);
            if (coverMode && !isInAppDrawer()) {
                if (mCoverGestureListener == null) {
                    mCoverGestureListener = new FolderCoverGestureListener(this);
                }
            } else {
                mCoverGestureListener = null;
                mShouldHandleCoverSwipeTouch = false;
            }
        } else {
            int iconSize = isInAppDrawer()
                    ? grid.getAllAppsProfile().getIconSizePx()
                    : grid.iconSizePx;
            int drawablePadding = isInAppDrawer()
                    ? grid.getAllAppsProfile().getIconDrawablePaddingPx()
                    : grid.iconDrawablePaddingPx;
            if (horizontal) {
                lp.topMargin = 0;
                applyLabelHorizontalMargins(lp, iconSize + drawablePadding, 0);
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                mFolderName.setLayoutHorizontal(false);
                mFolderName.setSingleLine(true);
                mFolderName.setMaxLines(1);
                mFolderName.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                mFolderName.setTextAlignment(TEXT_ALIGNMENT_VIEW_START);
            } else {
                lp.topMargin = iconSize + drawablePadding;
                applyLabelHorizontalMargins(lp, 0, 0);
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                mFolderName.setLayoutHorizontal(false);
                mFolderName.setSingleLine(true);
                mFolderName.setMaxLines(1);
                mFolderName.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
                mFolderName.setTextAlignment(TEXT_ALIGNMENT_GRAVITY);
            }
            mFolderName.setCompoundDrawablePadding(0);
            mFolderName.clearCoverIcon();
            mFolderName.setVisibility(mIsTextVisible ? VISIBLE : INVISIBLE);
            mFolderName.setTextVisibility(mIsTextVisible);
            mCoverGestureListener = null;
            mShouldHandleCoverSwipeTouch = false;
        }
    }

    /**
     * Lawnchair: Returns whether this FolderIcon currently handles vertical swipe gestures
     * (Cover Mode active and launcher not in edit mode).
     */
    public boolean hasConfiguredVerticalSwipeGesture() {
        if (!isCoverModeActive() || isInAppDrawer()) {
            return false;
        }
        return !(mActivity instanceof Launcher launcher
                && launcher.isInState(LauncherState.EDIT_MODE));
    }

    /**
     * Lawnchair: Writes the cover icon bounds relative to this FolderIcon into {@code outBounds}.
     */
    public void getCoverIconBounds(Rect outBounds) {
        if (isEnlargedActive() && mEnlargedRenderer != null) {
            mEnlargedRenderer.getCardBounds(outBounds);
            return;
        }
        mFolderName.getIconBounds(outBounds);
        outBounds.offset(mFolderName.getLeft(), mFolderName.getTop());
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);

        if (!mBackgroundIsVisible) return;

        if (isEnlargedActive()) {
            if (mEnlargedRenderer != null) {
                mEnlargedRenderer.draw(
                        canvas,
                        mActivity,
                        getCurrentDotRenderer(),
                        mDotInfo,
                        mForceHideDot,
                        mBackground.mIsAccepting);
            }
            return;
        }

        mPreviewItemManager.recomputePreviewDrawingParams();

        if (usesSingleIconPresentation()) {
            if (mBackground.mIsAccepting && !mBackground.drawingDelegated()) {
                mBackground.drawBackground(canvas);
                mBackground.drawBackgroundStroke(canvas);
            }
            return;
        }

        if (!mBackground.drawingDelegated()) {
            mBackground.drawBackground(canvas);
        }

        if (mCurrentPreviewItems.isEmpty() && !mAnimating) return;

        mPreviewItemManager.draw(canvas);

        if (!mBackground.drawingDelegated()) {
            mBackground.drawBackgroundStroke(canvas);
        }

        drawDot(canvas);
    }

    private DotRenderer getCurrentDotRenderer() {
        DeviceProfile dp = mActivity.getDeviceProfile();
        DotRenderer renderer = (mInfo != null && mInfo.container == ItemInfo.NO_ID)
                ? dp.mDotRendererAllApps
                : dp.mDotRendererWorkSpace;
        return renderer != null ? renderer : mDotRenderer;
    }

    public void drawDot(Canvas canvas) {
        if (!mForceHideDot && ((mDotInfo != null && mDotInfo.hasDot()) || mDotScale > 0)) {
            Rect iconBounds = mDotParams.iconBounds;
            if (isHorizontalFolderLayout()) {
                mBackground.getBounds(iconBounds);
            } else {
                // FolderIcon draws the icon to be top-aligned (with padding) & horizontally-centered
                DeviceProfile dp = mActivity.getDeviceProfile();
                int iconSize = mInfo.container == ItemInfo.NO_ID
                        ? dp.getAllAppsProfile().getIconSizePx()
                        : dp.iconSizePx;
                iconBounds.left = (getWidth() - iconSize) / 2;
                iconBounds.right = iconBounds.left + iconSize;
                iconBounds.top = getPaddingTop();
                iconBounds.bottom = iconBounds.top + iconSize;

                float iconScale = (float) mBackground.previewSize / iconSize;
                Utilities.scaleRectAboutCenter(iconBounds, iconScale);
            }

            // If we are animating to the accepting state, animate the dot out.
            mDotParams.scale = Math.max(0, mDotScale - mBackground.getAcceptScaleProgress());
            mDotParams.dotColor = mBackground.getDotColor();
            DotRenderer dotRenderer = getCurrentDotRenderer();
            if (dotRenderer != null) {
                dotRenderer.draw(canvas, mDotParams,
                        mDotInfo == null ? -1 : mDotInfo.getNotificationCount());
            }
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        DeviceProfile grid = mActivity.getDeviceProfile();
        if (isEnlargedActive() && mEnlargedRenderer != null) {
            int width = MeasureSpec.getSize(widthMeasureSpec);
            int height = MeasureSpec.getSize(heightMeasureSpec);
            Paint.FontMetrics fm = mFolderName.getPaint().getFontMetrics();
            int labelHeightPx = (int) Math.ceil(fm.bottom - fm.top);
            int labelTopMargin = mEnlargedRenderer.computeLayout(
                    width,
                    height,
                    getPaddingLeft(),
                    getPaddingTop(),
                    getPaddingRight(),
                    getPaddingBottom(),
                    grid,
                    mIsTextVisible,
                    labelHeightPx);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) mFolderName.getLayoutParams();
            if (lp != null) {
                if (isEnlargedHorizontalLayout()) {
                    lp.topMargin = 0;
                    applyLabelHorizontalMargins(
                            lp,
                            mEnlargedRenderer.getLabelStartMarginPx(),
                            mEnlargedRenderer.getLabelEndMarginPx());
                    lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                    mFolderName.setSingleLine(true);
                    mFolderName.setMaxLines(1);
                    mFolderName.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                    mFolderName.setTextAlignment(TEXT_ALIGNMENT_VIEW_START);
                } else {
                    lp.topMargin = labelTopMargin;
                    applyLabelHorizontalMargins(lp, 0, 0);
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                    mFolderName.setSingleLine(true);
                    mFolderName.setMaxLines(1);
                    mFolderName.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
                    mFolderName.setTextAlignment(TEXT_ALIGNMENT_GRAVITY);
                }
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            return;
        }
        if (usesSingleIconPresentation() && !isHorizontalFolderLayout()) {
            int padL = getPaddingLeft();
            int padR = getPaddingRight();
            if (padL != 0 || padR != 0) {
                mFolderName.setPadding(
                        padL,
                        mFolderName.getPaddingTop(),
                        padR,
                        mFolderName.getPaddingBottom());
                setPadding(0, getPaddingTop(), 0, getPaddingBottom());
            }
        } else if (mFolderName.getPaddingLeft() != 0 || mFolderName.getPaddingRight() != 0) {
            int padL = mFolderName.getPaddingLeft();
            int padR = mFolderName.getPaddingRight();
            mFolderName.setPadding(
                    0,
                    mFolderName.getPaddingTop(),
                    0,
                    mFolderName.getPaddingBottom());
            setPadding(padL, getPaddingTop(), padR, getPaddingBottom());
        }
        boolean shouldCenterIcon = grid.iconCenterVertically && !isHorizontalFolderLayout();
        if (shouldCenterIcon) {
            int iconSize = grid.iconSizePx;
            Paint.FontMetrics fm = mFolderName.getPaint().getFontMetrics();
            int cellHeightPx = iconSize + mFolderName.getCompoundDrawablePadding()
                    + (int) Math.ceil(fm.bottom - fm.top);
            setPadding(getPaddingLeft(), (MeasureSpec.getSize(heightMeasureSpec)
                    - cellHeightPx) / 2, getPaddingRight(), getPaddingBottom());
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    /** Sets the visibility of the icon's title text */
    public void setTextVisible(boolean visible) {
        mIsTextVisible = visible;
        if (usesSingleIconPresentation()) {
            mFolderName.setVisibility(VISIBLE);
            mFolderName.setTextVisibility(visible);
        } else {
            mFolderName.setVisibility(visible ? VISIBLE : INVISIBLE);
            mFolderName.setTextVisibility(visible);
        }
    }

    public boolean getTextVisible() {
        return mIsTextVisible;
    }

    /**
     * Returns the list of items which should be visible in the preview
     */
    public List<ItemInfo> getPreviewItemsOnPage(int page) {
        return mPreviewVerifier.setFolderInfo(mInfo).previewItemsForPage(page, mInfo.getContents());
    }

    @Override
    protected boolean verifyDrawable(@NonNull Drawable who) {
        return mPreviewItemManager.verifyDrawable(who) || super.verifyDrawable(who);
    }

    private void updatePreviewItems(boolean animate) {
        mPreviewItemManager.updatePreviewItems(animate);
        mCurrentPreviewItems.clear();
        mCurrentPreviewItems.addAll(getPreviewItemsOnPage(0));
    }

    /**
     * Updates the preview items which match the provided condition
     */
    public void updatePreviewItems(Predicate<ItemInfo> itemCheck) {
        mPreviewItemManager.updatePreviewItems(itemCheck);
        if (mEnlargedRenderer != null) {
            mEnlargedRenderer.invalidateDrawables();
            if (isEnlargedActive()) {
                invalidate();
            }
        }
        if (isCoverModeActive() && !hasCustomIcon()) {
            ItemInfoWithIcon coverInfo = getCoverInfo();
            if (coverInfo != null && itemCheck.test(coverInfo)) {
                updateCoverMode();
            }
        }
    }

    public void onItemsChanged(boolean animate) {
        if (mEnlargedRenderer != null) {
            mEnlargedRenderer.invalidateDrawables();
        }
        updatePreviewItems(false);
        updateCoverMode();
        updateDotInfo();
        setContentDescription(getAccessiblityTitle(mInfo.title));
        updatePreviewItems(animate);
        invalidate();
        requestLayout();
    }

    public void onTitleChanged(CharSequence title) {
        mFolderName.setText(title);
        // Lawnchair: re-apply workspace icon text colour after rename so the
        // folder name label stays in sync with the user preference.
        app.lawnchair.util.LawnchairUtilsKt.overrideWorkspaceTextColor(mFolderName);
        setContentDescription(getAccessiblityTitle(title));
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            if (shouldIgnoreTouchDown(event.getX(), event.getY())) {
                return false;
            }
            mLastTouchDownX = event.getX();
            mLastTouchDownY = event.getY();
        }

        if (handleCoverSwipeTouchEvent(event)) {
            return true;
        }

        // Call the superclass onTouchEvent first, because sometimes it changes the state to
        // isPressed() on an ACTION_UP
        super.onTouchEvent(event);
        mLongPressHelper.onTouchEvent(event);
        // Keep receiving the rest of the events
        return true;
    }

    /**
     * Lawnchair: Delegates vertical swipes on a Cover Mode folder icon to
     * {@link FolderCoverGestureListener} to open the folder without triggering a click or drag.
     */
    private boolean handleCoverSwipeTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            mShouldHandleCoverSwipeTouch = hasConfiguredVerticalSwipeGesture();
        }

        if (!mShouldHandleCoverSwipeTouch || mCoverGestureListener == null) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                mShouldHandleCoverSwipeTouch = false;
            }
            return false;
        }

        boolean handled = mCoverGestureListener.handleTouchEvent(event);
        if (handled) {
            cancelLongPress();
            MotionEvent cancelEvent = MotionEvent.obtain(event);
            cancelEvent.setAction(MotionEvent.ACTION_CANCEL);
            super.onTouchEvent(cancelEvent);
            mLongPressHelper.onTouchEvent(cancelEvent);
            cancelEvent.recycle();
            setPressed(false);
            refreshDrawableState();
            mShouldHandleCoverSwipeTouch = false;
            return true;
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            mShouldHandleCoverSwipeTouch = false;
        }
        return false;
    }

    /**
     * Returns true if the touch down at the provided position be ignored
     */
    protected boolean shouldIgnoreTouchDown(float x, float y) {
        mTouchArea.set(getPaddingLeft(), getPaddingTop(), getWidth() - getPaddingRight(),
                getHeight() - getPaddingBottom());
        return !mTouchArea.contains((int) x, (int) y);
    }

    @Override
    public void cancelLongPress() {
        super.cancelLongPress();
        mLongPressHelper.cancelLongPress();
    }

    private boolean isInHotseat() {
        return mInfo.container == LauncherSettings.Favorites.CONTAINER_HOTSEAT;
    }

    public void clearLeaveBehindIfExists() {
        if (isInAppDrawer()) return;
        if (getParent() instanceof FolderIconParent) {
            ((FolderIconParent) getParent()).clearFolderLeaveBehind(this);
        }
    }

    public void drawLeaveBehindIfExists() {
        if (isInAppDrawer()) return;
        if (getParent() instanceof FolderIconParent) {
            ((FolderIconParent) getParent()).drawFolderLeaveBehindForIcon(this);
        }
    }

    public void onFolderClose(int currentPage) {
        mPreviewItemManager.onFolderClose(currentPage);
    }

    @Override
    public MultiTranslateDelegate getTranslateDelegate() {
        return mTranslateDelegate;
    }

    @Override
    public void setReorderBounceScale(float scale) {
        mScaleForReorderBounce = scale;
        super.setScaleX(scale);
        super.setScaleY(scale);
    }

    @Override
    public float getReorderBounceScale() {
        return mScaleForReorderBounce;
    }

    @Override
    public int getViewType() {
        return DRAGGABLE_ICON;
    }

    @NonNull
    @Override
    public SafeCloseable prepareDrawDragView() {
        if (usesSingleIconPresentation() || isEnlargedActive()) {
            boolean prevTextVisible = getTextVisible();
            mFolderName.setTextVisibility(false);
            mFolderName.setForceHideDot(true);
            return () -> {
                mFolderName.setTextVisibility(prevTextVisible);
                mFolderName.setForceHideDot(mForceHideDot);
            };
        }
        // LC: The glass background is added live under the drag bitmap (see DragPreviewProvider).
        return mBackground.skipGlassBackground();
    }

    @Override
    public void getWorkspaceVisualDragBounds(Rect bounds) {
        if (usesSingleIconPresentation()) {
            getCoverIconBounds(bounds);
        } else {
            getPreviewBounds(bounds);
        }
    }

    /**
     * LC: Glass background for the drag view, or null when glass is off for folders. Cover-mode
     * and enlarged folders do not use the standard 1x1 plate, so they get none either.
     */
    @Nullable
    public app.lawnchair.theme.blur.GlassDrawable createGlassDragBackground() {
        if (usesSingleIconPresentation() || isEnlargedActive()) return null;
        return mBackground.createGlassDragBackground();
    }

    /**
     * LC: What {@link #dispatchDraw} draws on top of the children, with a flat plate instead of
     * the glass, for glass surfaces such as popups that blur this icon behind them.
     */
    @Override
    public void drawGlassBackdropContent(@NonNull Canvas canvas) {
        if (!mBackgroundIsVisible) return;
        if (isEnlargedActive()) {
            if (mEnlargedRenderer != null) {
                mEnlargedRenderer.draw(
                        canvas,
                        mActivity,
                        getCurrentDotRenderer(),
                        mDotInfo,
                        mForceHideDot,
                        mBackground.mIsAccepting);
            }
            return;
        }
        if (usesSingleIconPresentation()) return;
        if (!mBackground.drawingDelegated()) {
            mBackground.drawFlatBackground(canvas);
        }
        if (mCurrentPreviewItems.isEmpty() && !mAnimating) return;
        mPreviewItemManager.draw(canvas);
    }

    /**
     * Returns a formatted accessibility title for folder
     */
    public String getAccessiblityTitle(CharSequence title) {
        if (title == null) {
            // Avoids "Talkback -> Folder: null" announcement.
            title = getContext().getString(R.string.unnamed_folder);
        }
        int size = mInfo.getContents().size();
        if (size < MAX_NUM_ITEMS_IN_PREVIEW) {
            return getContext().getString(R.string.folder_name_format_exact, title, size);
        } else {
            return getContext().getString(R.string.folder_name_format_overflow, title,
                    MAX_NUM_ITEMS_IN_PREVIEW);
        }
    }

    @Override
    public void onHoverChanged(boolean hovered) {
        super.onHoverChanged(hovered);
        if (enableCursorHoverStates()) {
            mBackground.setHovered(hovered);
        }
    }

    /**
     * Interface that provides callbacks to a parent ViewGroup that hosts this FolderIcon.
     */
    public interface FolderIconParent {
        /**
         * Tells the FolderIconParent to draw a "leave-behind" when the Folder is open and leaving a
         * gap where the FolderIcon would be when the Folder is closed.
         */
        void drawFolderLeaveBehindForIcon(FolderIcon child);
        /**
         * Tells the FolderIconParent to stop drawing the "leave-behind" as the Folder is closed.
         */
        void clearFolderLeaveBehind(FolderIcon child);
    }
}
