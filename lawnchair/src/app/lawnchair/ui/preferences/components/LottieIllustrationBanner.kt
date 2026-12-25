package app.lawnchair.ui.preferences.components

import android.widget.ImageView
import androidx.annotation.RawRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.airbnb.lottie.LottieAnimationView
import com.airbnb.lottie.LottieDrawable
import com.airbnb.lottie.LottieProperty
import com.airbnb.lottie.model.KeyPath
import com.airbnb.lottie.value.LottieValueCallback

/**
 * Full-width Material 3 illustration banner backed by a Lottie JSON animation.
 *
 * Named fills and strokes inside the JSON are dynamically tinted with the active
 * [MaterialTheme.colorScheme] so the animation adapts to Material You accents and
 * light/dark mode automatically.
 */
@Composable
fun LottieIllustrationBanner(
    @RawRes resId: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colorScheme = MaterialTheme.colorScheme

    val primaryColor = colorScheme.primary.toArgb()
    val softColor = colorScheme.primaryContainer.toArgb()
    val bodyColor = colorScheme.surfaceContainerLowest.toArgb()
    val frameColor = colorScheme.outlineVariant.toArgb()
    val screenColor = colorScheme.surface.toArgb()
    val pillColor = colorScheme.surfaceContainerHighest.toArgb()
    val iconGlyphColor = colorScheme.onPrimary.toArgb()

    val lottieView = remember(context, resId) {
        LottieAnimationView(context).apply {
            setAnimation(resId)
            repeatCount = LottieDrawable.INFINITE
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
    }

    LaunchedEffect(
        lottieView,
        primaryColor,
        softColor,
        bodyColor,
        frameColor,
        screenColor,
        pillColor,
        iconGlyphColor,
    ) {
        fun bindColor(name: String, color: Int) {
            val path = KeyPath("**", name)
            val callback = LottieValueCallback(color)
            lottieView.addValueCallback(path, LottieProperty.COLOR, callback)
            lottieView.addValueCallback(path, LottieProperty.STROKE_COLOR, callback)
        }
        bindColor("AccentPrimary", primaryColor)
        bindColor("AccentSoft", softColor)
        bindColor("AccentMid", primaryColor)
        bindColor("AccentScenery", primaryColor)
        bindColor("PhoneBody", bodyColor)
        bindColor("PhoneFrame", frameColor)
        bindColor("PhoneScreen", screenColor)
        bindColor("PillNeutral", pillColor)
        bindColor("IconGlyph", iconGlyphColor)
        lottieView.invalidate()
    }

    DisposableEffect(lifecycleOwner, lottieView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    if (!lottieView.isAnimating) {
                        lottieView.playAnimation()
                    } else {
                        lottieView.resumeAnimation()
                    }
                }

                Lifecycle.Event.ON_PAUSE -> lottieView.pauseAnimation()

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            lottieView.cancelAnimation()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(colorScheme.surfaceContainerLowest)
            .aspectRatio(412f / 210f),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { lottieView },
            modifier = Modifier.fillMaxSize(),
        )
    }
}
