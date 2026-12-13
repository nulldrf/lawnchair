package app.lawnchair.ui.preferences.about

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.lawnchair.ui.LawnchairAlertDialog
import app.lawnchair.util.getApkVersionComparison
import com.android.launcher3.R
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.android.msdl.data.model.MSDLToken
import java.io.File

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UpdateSection(
    updateState: UpdateState,
    onViewChanges: () -> Unit,
    onInstall: (File) -> Unit,
    onForceInstall: (File) -> Unit,
    onDismissMajorUpdate: (File) -> Unit,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit = {},
) {
    val context = LocalContext.current
    val msdlPlayer = remember(context) { MSDLPlayerWrapper.INSTANCE.get(context) }
    var showMajorDialog by remember(updateState) { mutableStateOf(updateState is UpdateState.MajorUpdate) }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (updateState) {
            UpdateState.Hidden -> { /* Render nothing */ }

            UpdateState.Checking -> {
                val checkingLabel = stringResource(R.string.a11y_checking_for_updates)
                ContainedLoadingIndicator(
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .semantics {
                            contentDescription = checkingLabel
                            liveRegion = LiveRegionMode.Polite
                        },
                )
            }

            is UpdateState.UpToDate -> {
                Text(
                    text = stringResource(R.string.pro_updated),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                if (updateState.releases.isNotEmpty()) {
                    FilledTonalButton(
                        onClick = onViewChanges,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        Text(text = stringResource(R.string.whats_new))
                    }
                }
            }

            is UpdateState.Available -> {
                Button(
                    onClick = onViewChanges,
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(text = stringResource(R.string.download_update))
                }
            }

            is UpdateState.Downloading -> {
                val downloadLabel = stringResource(R.string.download_update)
                val progressText = "${(updateState.progress * 100).toInt()}%"
                LinearProgressIndicator(
                    progress = { updateState.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .semantics {
                            contentDescription = downloadLabel
                            stateDescription = progressText
                        },
                )
                Text(
                    text = progressText,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            is UpdateState.Downloaded -> {
                Button(
                    onClick = {
                        onInstall(updateState.file)
                    },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(text = stringResource(R.string.install_update))
                }
            }

            is UpdateState.Failed -> {
                val retryLabel = stringResource(R.string.a11y_retry_update_check)
                Row(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .clip(CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = retryLabel,
                        ) {
                            msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                            onRetry()
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.update_check_failed),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            is UpdateState.MajorUpdate -> if (showMajorDialog) {
                val comparison = context.getApkVersionComparison(updateState.file)
                val currentMajor = comparison?.first?.getOrNull(0) ?: 0
                val apkMajor = comparison?.second?.getOrNull(0) ?: 0
                LawnchairAlertDialog(
                    onDismissRequest = { showMajorDialog = false },
                    title = { Text(stringResource(R.string.major_update_label)) },
                    text = { Text(stringResource(R.string.major_update_description, "$currentMajor", "$apkMajor")) },
                    icon = { Icon(Icons.Rounded.Warning, null) },
                    confirmButton = {
                        Button(
                            onClick = {
                                showMajorDialog = false
                                onForceInstall(updateState.file)
                            },
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Text(stringResource(R.string.install_update))
                        }
                    },
                    dismissButton = {
                        OutlinedButton(
                            onClick = {
                                showMajorDialog = false
                                onDismissMajorUpdate(updateState.file)
                            },
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Text(stringResource(android.R.string.cancel))
                        }
                    },
                )
            }

            is UpdateState.Disabled -> {
                var reason = stringResource(R.string.pro_disabled_by_unknown)
                if (updateState.reason == UpdateDisabledReason.MAJOR_IS_NEWER) {
                    reason = stringResource(R.string.pro_disabled_by_major_is_newer)
                }
                Text(
                    text = reason,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .padding(horizontal = 12.dp),
                )
            }
        }
    }
}
