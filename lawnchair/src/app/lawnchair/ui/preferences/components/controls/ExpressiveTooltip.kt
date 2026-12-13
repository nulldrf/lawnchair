package app.lawnchair.ui.preferences.components.controls

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipScope
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupPositionProvider
import com.android.launcher3.R
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.android.msdl.data.model.MSDLToken

/**
 * Tooltip position provider that respects system window insets ([WindowInsets.safeDrawing])
 * and horizontal/vertical screen edge padding, automatically flipping between [TooltipAnchorPosition.Above]
 * and [TooltipAnchorPosition.Below] when near top/bottom edges (e.g., top app bar corners).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberInsetAwareTooltipPositionProvider(
    preferredPosition: TooltipAnchorPosition = TooltipAnchorPosition.Below,
    spacingBetweenTooltipAndAnchor: Dp = 8.dp,
    edgePadding: Dp = 16.dp,
): PopupPositionProvider {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val safeDrawing = WindowInsets.safeDrawing

    val topInset = safeDrawing.getTop(density)
    val bottomInset = safeDrawing.getBottom(density)
    val leftInset = safeDrawing.getLeft(density, layoutDirection)
    val rightInset = safeDrawing.getRight(density, layoutDirection)
    val spacingPx = with(density) { spacingBetweenTooltipAndAnchor.roundToPx() }
    val edgePaddingPx = with(density) { edgePadding.roundToPx() }

    return remember(
        preferredPosition,
        topInset,
        bottomInset,
        leftInset,
        rightInset,
        spacingPx,
        edgePaddingPx,
    ) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val minX = leftInset + edgePaddingPx
                val maxX = (windowSize.width - rightInset - edgePaddingPx - popupContentSize.width)
                    .coerceAtLeast(minX)
                val centeredX = anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2
                val x = centeredX.coerceIn(minX, maxX)

                val minY = topInset + edgePaddingPx
                val maxY = (windowSize.height - bottomInset - edgePaddingPx - popupContentSize.height)
                    .coerceAtLeast(minY)

                val aboveY = anchorBounds.top - popupContentSize.height - spacingPx
                val belowY = anchorBounds.bottom + spacingPx

                val y = when (preferredPosition) {
                    TooltipAnchorPosition.Above -> {
                        if (aboveY >= minY) aboveY else belowY
                    }

                    else -> {
                        if (belowY <= maxY) belowY else aboveY
                    }
                }.coerceIn(minY, maxY)

                return IntOffset(x, y)
            }
        }
    }
}

/**
 * Material 3 Expressive plain tooltip surface with consistent pill/rounded styling.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TooltipScope.ExpressivePlainTooltip(
    text: String,
    modifier: Modifier = Modifier,
) {
    PlainTooltip(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        containerColor = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Direct M3E top-app-bar Reset icon button using the Material Symbols Rounded restart icon
 * and an inset-aware long-press tooltip ("Reset").
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ResetActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = stringResource(id = R.string.action_reset),
) {
    val context = LocalContext.current
    val msdlPlayer = remember(context) { MSDLPlayerWrapper.INSTANCE.get(context) }
    val tooltipState = rememberTooltipState()

    TooltipBox(
        positionProvider = rememberInsetAwareTooltipPositionProvider(
            preferredPosition = TooltipAnchorPosition.Below,
        ),
        tooltip = {
            ExpressivePlainTooltip(text = contentDescription)
        },
        state = tooltipState,
        modifier = modifier.padding(end = 4.dp),
    ) {
        FilledTonalIconButton(
            onClick = {
                msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                onClick()
            },
            shapes = IconButtonDefaults.shapes(),
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_symbol_restart_alt),
                contentDescription = contentDescription,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
