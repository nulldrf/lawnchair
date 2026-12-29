package app.lawnchair.ui.preferences.components

import android.R as AndroidR
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.lawnchair.preferences.PreferenceAdapter
import app.lawnchair.ui.BottomSheetOptionItem
import app.lawnchair.ui.ModalBottomSheetContent
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import app.lawnchair.ui.util.LocalBottomSheetHandler
import app.lawnchair.views.overlay.AppOpenAnimationType
import app.lawnchair.views.overlay.FullScreenOverlayMode
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.android.msdl.data.model.MSDLToken
import kotlinx.coroutines.launch

val overlayOptions = listOf(
    FullScreenOverlayMode.NONE,
    FullScreenOverlayMode.LAUNCHER3,
    FullScreenOverlayMode.SUCK_IN,
    FullScreenOverlayMode.FADE_IN,
)

@Composable
fun OverlayHandlerPreference(
    adapter: PreferenceAdapter<FullScreenOverlayMode>,
    label: String,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val bottomSheetHandler = LocalBottomSheetHandler.current
    val mMSDLPlayerWrapper = MSDLPlayerWrapper.INSTANCE.get(LocalContext.current)

    val currentConfig = adapter.state.value

    fun onSelect(option: FullScreenOverlayMode) {
        scope.launch {
            adapter.onChange(option)
        }
    }

    PreferenceTemplate(
        title = { Text(text = label) },
        modifier = modifier,
        description = { Text(text = stringResource(currentConfig.labelRes)) },
        onClick = {
            mMSDLPlayerWrapper.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
            bottomSheetHandler.show {
                val activeConfig = adapter.state.value
                ModalBottomSheetContent(
                    title = { Text(label) },
                    dismissButton = {
                        OutlinedButton(
                            onClick = { bottomSheetHandler.hide() },
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Text(text = stringResource(id = AndroidR.string.cancel))
                        }
                    },
                ) {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                    ) {
                        itemsIndexed(overlayOptions) { index, option ->
                            BottomSheetOptionItem(
                                label = stringResource(option.labelRes),
                                selected = activeConfig == option,
                                index = index,
                                count = overlayOptions.size,
                                onClick = {
                                    mMSDLPlayerWrapper.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                                    onSelect(option)
                                    bottomSheetHandler.hide()
                                },
                            )
                        }
                    }
                }
            }
        },
    )
}

// ── App-open animation options ────────────────────────────────────────────────

val appOpenAnimationOptions = listOf(
    AppOpenAnimationType.DEFAULT,
    AppOpenAnimationType.PIE,
    AppOpenAnimationType.REVEAL,
    AppOpenAnimationType.SLIDE_UP,
    AppOpenAnimationType.SCALE_UP,
    AppOpenAnimationType.BLINK,
    AppOpenAnimationType.FADE,
)

@Composable
fun AppOpenAnimationPreference(
    adapter: PreferenceAdapter<AppOpenAnimationType>,
    label: String,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val bottomSheetHandler = LocalBottomSheetHandler.current
    val mMSDLPlayerWrapper = MSDLPlayerWrapper.INSTANCE.get(LocalContext.current)

    val currentConfig = adapter.state.value

    fun onSelect(option: AppOpenAnimationType) {
        scope.launch {
            adapter.onChange(option)
        }
    }

    PreferenceTemplate(
        title = { Text(text = label) },
        modifier = modifier,
        description = { Text(text = stringResource(currentConfig.labelRes)) },
        onClick = {
            mMSDLPlayerWrapper.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
            bottomSheetHandler.show(allowPartialExpand = appOpenAnimationOptions.size > 6) {
                val activeConfig = adapter.state.value
                ModalBottomSheetContent(
                    title = { Text(label) },
                    dismissButton = {
                        OutlinedButton(
                            onClick = { bottomSheetHandler.hide() },
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Text(text = stringResource(id = AndroidR.string.cancel))
                        }
                    },
                ) {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                    ) {
                        itemsIndexed(appOpenAnimationOptions) { index, option ->
                            BottomSheetOptionItem(
                                label = stringResource(option.labelRes),
                                selected = activeConfig == option,
                                index = index,
                                count = appOpenAnimationOptions.size,
                                onClick = {
                                    mMSDLPlayerWrapper.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                                    onSelect(option)
                                    bottomSheetHandler.hide()
                                },
                            )
                        }
                    }
                }
            }
        },
    )
}
