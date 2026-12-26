package com.android.launcher3;

import static com.android.launcher3.config.FeatureFlags.SEPARATE_RECENTS_ACTIVITY;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.ViewDebug;
import android.view.WindowInsets;

import com.android.launcher3.graphics.SysUiScrim;
import com.android.launcher3.statemanager.StatefulContainer;

import com.android.launcher3.util.window.WindowManagerProxy;
import com.android.launcher3.views.ActivityContext;
import com.android.systemui.shared.system.BlurUtils;
import com.hoko.blur.HokoBlur;

import java.util.Collections;
import java.util.List;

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

    public LauncherRootView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mStatefulContainer = ActivityContext.lookupContext(context);
        mSysUiScrim = new SysUiScrim(this);

        prefs2 = PreferenceManager2.getInstance(context);
        mEnableTaskbarOnPhone = PreferenceCacheExtensionsKt.firstCached(prefs2.getEnableTaskbarOnPhone());

        // Use HokoBlur wallpaper blur when Glass & blur's compositor wallpaper blur is not active
        // (either as legacy experimental wallpaper blur, or as automatic HokoBlur fallback when
        // Glass & blur wallpaper is enabled on Android < 12 or devices without window blur).
        boolean glassWallpaperNative = BlurTokens.isGlass(context, GlassSurface.WALLPAPER)
                && BlurUtils.supportsBlursOnWindows();
        boolean glassWallpaperHokoFallback = !glassWallpaperNative
                && PreferenceCacheExtensionsKt.firstCached(prefs2.getGlassBlurEnabled())
                && PreferenceCacheExtensionsKt.firstCached(prefs2.getGlassSurfaceWallpaper());
        boolean legacyWallpaperBlur = !glassWallpaperNative
                && PreferenceCacheExtensionsKt.firstCached(prefs2.getEnableWallpaperBlur());

        FileAccessManager fileAccessManager = FileAccessManager.getInstance(context);
        FileAccessState wallpaperAccessState = fileAccessManager.getWallpaperAccessState().getValue();
        if ((glassWallpaperHokoFallback || legacyWallpaperBlur)
                && wallpaperAccessState != FileAccessState.Denied.INSTANCE) {
            int radius = glassWallpaperHokoFallback
                    ? Math.max(1, Math.min(25, PreferenceCacheExtensionsKt.firstCached(prefs2.getGlassBlurRadius()) / 2))
                    : PreferenceCacheExtensionsKt.firstCached(prefs2.getWallpaperBlur());
            float sampleFactor = glassWallpaperHokoFallback
                    ? 4.0f
                    : PreferenceCacheExtensionsKt.firstCached(prefs2.getWallpaperBlurFactorThreshold());
            setUpBlur(context, radius, sampleFactor);
        }
    }

    private void setUpBlur(Context context, int radius, float sampleFactor) {
        var display = mStatefulContainer.getDeviceProfile();
        int width = display.getDeviceProperties().getWidthPx();
        int height = display.getDeviceProperties().getHeightPx();

        var wallpaper = getScaledWallpaperDrawable(width, height);
        if (wallpaper == null) {
            return;
        }

        Bitmap originalBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(originalBitmap);

        wallpaper.setBounds(0, 0, width, height);
        wallpaper.draw(canvas);

        Paint paint = new Paint();
        paint.setColor(Color.WHITE);
        paint.setAlpha((int) (0.2 * 255));
        canvas.drawRect(0, 0, width, height, paint);

        Bitmap blurredBitmap = HokoBlur.with(context)
                .forceCopy(true)
                .scheme(HokoBlur.SCHEME_OPENGL)
                .sampleFactor(sampleFactor)
                .radius(radius)
                .blur(originalBitmap);

        setBackground(new BitmapDrawable(getContext().getResources(), blurredBitmap));
    }

    private Drawable getScaledWallpaperDrawable(int width, int height) {
        WallpaperManager wallpaperManager = WallpaperManager.getInstance(getContext());
        if (wallpaperManager.getWallpaperInfo() != null) {
            return null;
        }
        Drawable wallpaperDrawable = wallpaperManager.getDrawable();

        if (wallpaperDrawable != null) {
            Bitmap originalBitmap = Bitmap.createBitmap(
                    width, height, Bitmap.Config.ARGB_8888
            );
            Canvas canvas = new Canvas(originalBitmap);

            wallpaperDrawable.setBounds(0, 0, width, height);
            wallpaperDrawable.draw(canvas);

            return new BitmapDrawable(getContext().getResources(), originalBitmap);
        }
        return null;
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
        return updateInsets(insets);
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
        SYSTEM_GESTURE_EXCLUSION_RECT.get(0).set(l, t, r, b);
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
            setSystemGestureExclusionRects((mForceHideBackArrow || mDisallowBackGesture)
                    ? SYSTEM_GESTURE_EXCLUSION_RECT
                    : Collections.emptyList());
        }
    }

    public SysUiScrim getSysUiScrim() {
        return mSysUiScrim;
    }

    public interface WindowStateListener {

        void onWindowFocusChanged(boolean hasFocus);

        void onWindowVisibilityChanged(int visibility);
    }
}
