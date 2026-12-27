/*
 * Copyright 2026, Lawnchair
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package app.lawnchair.ui.onboarding

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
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
import com.android.launcher3.R
import com.android.launcher3.Utilities
import com.android.systemui.monet.SpecVersion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class OnboardingActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )

        val playSplash = savedInstanceState == null
        val preferenceManager2 = PreferenceManager2.getInstance(this)

        setContent {
            OnboardingTheme {
                var showSplash by remember { mutableStateOf(playSplash) }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black),
                ) {
                    OnboardingScreen(
                        onFinish = { openSettings ->
                            preferenceManager2.hasCompletedOnboarding.setCached(true)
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

    companion object {
        fun createIntent(context: Context): Intent = Intent(context, OnboardingActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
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

        delay(180L)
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
        Image(
            painter = painterResource(id = R.drawable.ic_launcher_home),
            contentDescription = null,
            modifier = Modifier
                .size(iconSizeDp)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                },
        )
    }
}
