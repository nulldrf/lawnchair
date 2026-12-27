package app.lawnchair.ui.onboarding

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.setCached
import app.lawnchair.theme.color.ColorOption
import app.lawnchair.theme.color.TonalSpot
import app.lawnchair.ui.preferences.PreferenceActivity
import app.lawnchair.ui.theme.Shapes
import app.lawnchair.ui.theme.Typography
import app.lawnchair.ui.theme.rememberLawnchairColorScheme
import app.lawnchair.util.FileAccessManager
import app.lawnchair.util.LocalPermissionRefreshTick
import com.android.launcher3.Utilities
import com.android.systemui.monet.SpecVersion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class OnboardingActivity : ComponentActivity() {
    private val permissionRefreshTick = mutableIntStateOf(0)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val permissionSettleRunnable = Runnable { dispatchPermissionRefresh() }
    private val permissionLateSettleRunnable = Runnable { dispatchPermissionRefresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isActive = true
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )

        val playSplash = savedInstanceState == null
        val preferenceManager2 = PreferenceManager2.getInstance(this)

        setContent {
            OnboardingTheme {
                CompositionLocalProvider(LocalPermissionRefreshTick provides permissionRefreshTick.intValue) {
                    var showSplash by remember { mutableStateOf(playSplash) }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black),
                    ) {
                        OnboardingScreen(
                            onFinish = { openSettings ->
                                preferenceManager2.hasCompletedOnboarding.setCached(true)
                                isActive = false
                                if (openSettings) {
                                    startActivity(Intent(this@OnboardingActivity, PreferenceActivity::class.java))
                                }
                                finish()
                            },
                        )

                        if (showSplash) {
                            AppErrorTrackerSplashOverlay(
                                onFinish = { showSplash = false },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        cancelPendingPermissionRefreshes()
        dispatchPermissionRefresh()
        mainHandler.postDelayed(permissionSettleRunnable, PERMISSION_SETTLE_DELAY_MS)
        mainHandler.postDelayed(permissionLateSettleRunnable, PERMISSION_LATE_SETTLE_DELAY_MS)
    }

    override fun onPause() {
        cancelPendingPermissionRefreshes()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            dispatchPermissionRefresh()
            mainHandler.removeCallbacks(permissionSettleRunnable)
            mainHandler.postDelayed(permissionSettleRunnable, PERMISSION_SETTLE_DELAY_MS)
        }
    }

    override fun onDestroy() {
        cancelPendingPermissionRefreshes()
        if (isFinishing) {
            isActive = false
        }
        super.onDestroy()
    }

    private fun dispatchPermissionRefresh() {
        FileAccessManager.getInstance(this).refresh()
        permissionRefreshTick.intValue++
    }

    private fun cancelPendingPermissionRefreshes() {
        mainHandler.removeCallbacks(permissionSettleRunnable)
        mainHandler.removeCallbacks(permissionLateSettleRunnable)
    }

    companion object {
        private const val PERMISSION_SETTLE_DELAY_MS = 250L
        private const val PERMISSION_LATE_SETTLE_DELAY_MS = 750L

        @Volatile
        var isActive: Boolean = false
            private set

        fun markLaunching() {
            isActive = true
        }

        fun createIntent(context: Context): Intent = Intent(context, OnboardingActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION,
            )
        }
    }
}

/**
 * Pitch-black Material 3 Expressive theme for onboarding:
 * - Android 12+ (API 31+): follows system dynamic color theme.
 * - Android 11 and below (API <= 30): derives palette from the first wallpaper color seed.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OnboardingTheme(content: @Composable () -> Unit) {
    val accent = if (Utilities.ATLEAST_S) {
        ColorOption.SystemAccent
    } else {
        ColorOption.WallpaperPrimary
    }
    val baseScheme = rememberLawnchairColorScheme(
        darkTheme = true,
        accentColor = accent,
        colorStyle = TonalSpot,
        colorSpec = SpecVersion.SPEC_2025,
        colorSpecFallback = SpecVersion.SPEC_2021,
        amoledDarkTheme = true,
    )
    val pitchBlackScheme = baseScheme.copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = Color(0xFF0E0F12),
        surfaceContainer = Color(0xFF1A1B1E),
        surfaceContainerHigh = Color(0xFF23252A),
    )

    MaterialExpressiveTheme(
        colorScheme = pitchBlackScheme,
        typography = Typography,
        shapes = Shapes,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}

/**
 * Splash exit animation inspired by AppErrorTracker's BaseActivity:
 * 1. Holds centered original full-color Lawnchair icon on pitch black.
 * 2. 200ms anticipation dip (1.0 -> 0.85, Decelerate).
 * 3. 200ms zoom burst to fill the screen while fading out (Accelerate).
 */
@Composable
private fun AppErrorTrackerSplashOverlay(
    onFinish: () -> Unit,
) {
    val currentOnFinish by rememberUpdatedState(onFinish)
    val scale = remember { Animatable(1f) }
    val alpha = remember { Animatable(1f) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val iconSizeDp = 96.dp
    val iconSizePx = with(LocalDensity.current) { iconSizeDp.toPx() }

    LaunchedEffect(containerSize) {
        if (containerSize == IntSize.Zero || iconSizePx <= 0f) return@LaunchedEffect
        val targetScale = maxOf(
            containerSize.width / iconSizePx,
            containerSize.height / iconSizePx,
        ) * 2f

        delay(60L)
        scale.animateTo(
            targetValue = 0.85f,
            animationSpec = tween(durationMillis = 200, easing = LinearOutSlowInEasing),
        )
        val zoomJob = launch {
            scale.animateTo(
                targetValue = targetScale,
                animationSpec = tween(durationMillis = 200, easing = FastOutLinearInEasing),
            )
        }
        val fadeJob = launch {
            alpha.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 200, easing = FastOutLinearInEasing),
            )
        }
        zoomJob.join()
        fadeJob.join()
        currentOnFinish()
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .graphicsLayer { this.alpha = alpha.value }
            .background(Color.Black),
    ) {
        LawnchairAppIcon(
            modifier = Modifier
                .size(iconSizeDp)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                }
                .clip(CircleShape),
        )
    }
}
