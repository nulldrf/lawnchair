/*
 * Copyright 2021, Lawnchair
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

package app.lawnchair.ui.preferences.components.controls

import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.lawnchair.ui.ModalBottomSheetContent
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import app.lawnchair.ui.theme.LawnchairTheme
import app.lawnchair.ui.util.bottomSheetHandler
import app.lawnchair.ui.util.preview.PreferenceGroupPreviewContainer
import app.lawnchair.ui.util.preview.PreviewLawnchair
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.android.msdl.data.model.MSDLToken

@Composable
fun ClickablePreference(
    label: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    confirmationText: String? = null,
    enabled: Boolean = true,
    colors: ListItemColors = ListItemDefaults.segmentedColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
    ),
    hapticToken: MSDLToken? = MSDLToken.TAP_MEDIUM_EMPHASIS,
    onClick: () -> Unit,
) {
    val bottomSheetHandler = bottomSheetHandler
    val mMSDLPlayerWrapper = MSDLPlayerWrapper.INSTANCE.get(LocalContext.current)
    PreferenceTemplate(
        title = { Text(text = label) },
        modifier = modifier,
        enabled = enabled,
        description = subtitle?.let { { Text(text = it) } },
        onClick = if (enabled) {
            {
                if (confirmationText != null) {
                    mMSDLPlayerWrapper.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                    bottomSheetHandler.show {
                        PreferenceClickConfirmation(
                            title = label,
                            text = confirmationText,
                            onDismissRequest = { bottomSheetHandler.hide() },
                            onConfirm = onClick,
                        )
                    }
                } else {
                    hapticToken?.let { mMSDLPlayerWrapper.playToken(it) }
                    onClick()
                }
            }
        } else {
            null
        },
        colors = colors,
    )
}

@Composable
fun PreferenceClickConfirmation(
    title: String,
    text: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ModalBottomSheetContent(
        modifier = modifier,
        title = { Text(text = title) },
        text = { Text(text = text) },
        dismissButton = {
            OutlinedButton(
                onClick = onDismissRequest,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(text = stringResource(id = android.R.string.cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onDismissRequest()
                    onConfirm()
                },
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(text = stringResource(id = android.R.string.ok))
            }
        },
    )
}

@PreviewLawnchair
@Composable
private fun ClickablePreferencePreview() {
    LawnchairTheme {
        PreferenceGroupPreviewContainer {
            ClickablePreference(
                label = "Label",
                subtitle = "Subtitle",
                onClick = {},
            )
        }
    }
}
