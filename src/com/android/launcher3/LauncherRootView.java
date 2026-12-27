package com.android.launcher3;

import static com.android.launcher3.config.FeatureFlags.SEPARATE_RECENTS_ACTIVITY;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.ViewDebug;
import android.view.WindowInsets;

import com.android.launcher3.graphics.SysUiScrim;
import com.android.launcher3.statemanager.StatefulContainer;
import com.android.launcher3.util.Executors;
import com.android.launcher3.util.window.WindowManagerProxy;
import com.android.launcher3.views.ActivityContext;

import java.util.Collections;
import java.util.List;

import app.lawnchair.allapps.DrawerWallpaperBlurHelper;
import app.lawnchair.blur.GlassBlurKt;
import app.lawnchair.blur.GlassSurface;
import app.lawnchair.preferences2.PreferenceCacheExtensionsKt;
import app.lawnchair.preferences2.PreferenceManager2;
import app.lawnchair.theme.blur.BlurTokens;
import app.lawnchair.util.FileAccessManager;
import app.lawnchair.util.FileAccessState;

public class LauncherRootView extends InsettableFrameLayout {

    private final Rect mTempRect = new Rect();

    private final StatefulContainer mStatefulContainer;

    @ViewDebug.ExportedProperty(category = "launcher")
    private static final List<Rect> SYSTEM_GESTURE_EXCLUSION_RECT =
            Collections.singletonList(new Rect());

    private WindowStateListener mWindowStateListener;
    @ViewDebug.ExportedProperty(category = "launcher")
    private boolean mDisallowBackGesture;
    @ViewDebug.ExportedProperty(category = "launcher")
    private boolean mForceHideBackArrow;

    private final SysUiScrim mSysUiScrim;
    private final boolean mEnableTaskbarOnPhone;

    private final PreferenceManager2 prefs2;
    private final boolean mUseHokoWallpaperBlur;
    private final int mHokoWallpaperBlurIntensity;
    private int mLastHokoBlurWidth = -1;
    private int mLastHokoBlurHeight = -1;
    private int mHokoBlurRequestId = 0;

    public LauncherRootView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mStatefulContainer = ActivityContext.lookupContext(context);
        mSysUiScrim = new SysUiScrim(this);

        prefs2 = PreferenceManager2.getInstance(context);
        mEnableTaskbarOnPhone = PreferenceCacheExtensionsKt.firstCached(prefs2.getEnableTaskbarOnPhone());

        // Use HokoBlur for home screen wallpaper only when HokoBlur style is selected, or as an
        // automatic fallback on Android < 12 where API 31+ Glass / HomeBackdrop is unavailable.
        boolean glassWallpaperEnabled = PreferenceCacheExtensionsKt.firstCached(prefs2.getGlassBlurEnabled())
                && PreferenceCacheExtensionsKt.firstCached(prefs2.getGlassSurfaceWallpaper());
        boolean wantsHokoWallpaperBlur = glassWallpaperEnabled
                && (GlassBlurKt.isHokoBlurStyle(prefs2)
                        || !BlurTokens.isGlass(context, GlassSurface.WALLPAPER));

        FileAccessManager fileAccessManager = FileAccessManager.getInstance(context);
        FileAccessState wallpaperAccessState = fileAccessManager.getWallpaperAccessState().getValue();
        mUseHokoWallpaperBlur = wantsHokoWallpaperBlur
                && wallpaperAccessState != FileAccessState.Denied.INSTANCE;
        mHokoWallpaperBlurIntensity = PreferenceCacheExtensionsKt.firstCached(prefs2.getGlassBlurRadius());
        if (mUseHokoWallpaperBlur) {
            var display = mStatefulContainer.getDeviceProfile();
            setUpBlur(context, mHokoWallpaperBlurIntensity,
                    display.getDeviceProperties().getWidthPx(),
                    display.getDeviceProperties().getHeightPx());
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (mUseHokoWallpaperBlur && w > 0 && h > 0
                && (w != mLastHokoBlurWidth || h != mLastHokoBlurHeight)) {
            setUpBlur(getContext(), mHokoWallpaperBlurIntensity, w, h);
        }
    }

    private void setUpBlur(Context context, int intensity, int width, int height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        mLastHokoBlurWidth = width;
        mLastHokoBlurHeight = height;
        final int requestId = ++mHokoBlurRequestId;
        Context appContext = context.getApplicationContext();
        Executors.UI_HELPER_EXECUTOR.execute(() -> {
            Bitmap blurredBitmap = DrawerWallpaperBlurHelper.blurHomeWallpaper(
                    appContext, intensity, width, height);
            if (blurredBitmap == null) {
                return;
            }
            Executors.MAIN_EXECUTOR.execute(() -> {
                if (requestId != mHokoBlurRequestId) {
                    return;
                }
                setBackground(new BitmapDrawable(getContext().getResources(), blurredBitmap));
            });
        });
    }

    private void handleSystemWindowInsets(Rect insets) {
        // Update device profile before notifying the children.
        mStatefulContainer.getDeviceProfile().updateInsets(insets);
        boolean resetState = !insets.equals(mInsets);
        setInsets(insets);

        if (resetState) {
            mStatefulContainer.getStateManager().reapplyState(true /* cancelCurrentAnimation */);
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        return mStatefulContainer.onRootViewDispatchKeyEvent(event)
                || super.dispatchKeyEvent(event);
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        mStatefulContainer.handleConfigurationChanged(
                mStatefulContainer.asContext().getResources().getConfiguration());
        WindowInsets result = updateInsets(insets);
        setDisallowBackGesture(mDisallowBackGesture);
        return result;
    }

    private WindowInsets updateInsets(WindowInsets insets) {
        insets = WindowManagerProxy.INSTANCE.get(getContext())
                .normalizeWindowInsets(getContext(), insets, mTempRect);
        handleSystemWindowInsets(mTempRect);
        return insets;
    }

    @Override
    public void setInsets(Rect insets) {
        // If the insets haven't changed, this is a no-op. Avoid unnecessary layout caused by
        // modifying child layout params.
        if (!insets.equals(mInsets)) {
            super.setInsets(insets);
            mSysUiScrim.onInsetsChanged(insets);
        }
    }

    public void dispatchInsets() {
        if (isAttachedToWindow()) {
            updateInsets(getRootWindowInsets());
        } else {
            mStatefulContainer.getDeviceProfile().updateInsets(mInsets);
        }
        super.setInsets(mInsets);
    }

    public void setWindowStateListener(WindowStateListener listener) {
        mWindowStateListener = listener;
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (mWindowStateListener != null) {
            mWindowStateListener.onWindowFocusChanged(hasWindowFocus);
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (mWindowStateListener != null) {
            mWindowStateListener.onWindowVisibilityChanged(visibility);
        }
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        mSysUiScrim.draw(canvas);
        super.dispatchDraw(canvas);
    }

    private boolean mPendingRotationSync;

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        setDisallowBackGesture(mDisallowBackGesture);
        mSysUiScrim.setSize(r - l, b - t);

        // Self-heal if an orientation or 90<->270 rotation callback raced ahead of WindowMetrics
        // and left DeviceProfile out of sync with the actual laid-out window bounds.
        int viewW = r - l;
        int viewH = b - t;
        if (viewW > 0 && viewH > 0) {
            DeviceProfile dp = mStatefulContainer.getDeviceProfile();
            if (dp != null && (dp.inv == null || !dp.inv.isFixedLandscape)
                    && !dp.getDeviceProperties().isMultiWindowMode()) {
                boolean viewLandscape = viewW > viewH;
                boolean profileLandscape = dp.getDeviceProperties().isLandscape();
                int rotation = WindowManagerProxy.INSTANCE.get(getContext())
                        .getRotation(getContext());
                boolean seascapeMismatch = viewLandscape && profileLandscape
                        && dp.getDeviceProperties().getRotationHint() != rotation;
                if ((viewLandscape != profileLandscape || seascapeMismatch)
                        && !mPendingRotationSync) {
                    mPendingRotationSync = true;
                    post(() -> {
                        mPendingRotationSync = false;
                        if (isAttachedToWindow()) {
                            mStatefulContainer.handleConfigurationChanged(
                                    mStatefulContainer.asContext().getResources()
                                            .getConfiguration());
                        }
                    });
                }
            }
        }
    }

    public void setForceHideBackArrow(boolean forceHideBackArrow) {
        this.mForceHideBackArrow = forceHideBackArrow;
        setDisallowBackGesture(mDisallowBackGesture);
    }

    public void setDisallowBackGesture(boolean disallowBackGesture) {
        if (SEPARATE_RECENTS_ACTIVITY.get()) {
            return;
        }
        mDisallowBackGesture = disallowBackGesture;
        if (Utilities.ATLEAST_Q) {
            // LC-Note: Don't exclude the bottom gesture area. Another recents provider cancels
            // quick switch for swipes inside an excluded area, and back is never detected there.
            SYSTEM_GESTURE_EXCLUSION_RECT.get(0).set(0, 0, getWidth(),
                    Math.max(0, getHeight() - getBottomSystemGestureInset()));
            setSystemGestureExclusionRects((mForceHideBackArrow || mDisallowBackGesture)
                    ? SYSTEM_GESTURE_EXCLUSION_RECT
                    : Collections.emptyList());
        }
    }

    private int getBottomSystemGestureInset() {
        WindowInsets insets = getRootWindowInsets();
        if (insets == null) {
            return 0;
        }
        if (Utilities.ATLEAST_R) {
            return insets.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom;
        }
        return insets.getMandatorySystemGestureInsets().bottom;
    }

    public SysUiScrim getSysUiScrim() {
        return mSysUiScrim;
    }

    public interface WindowStateListener {

        void onWindowFocusChanged(boolean hasFocus);

        void onWindowVisibilityChanged(int visibility);
    }
}
