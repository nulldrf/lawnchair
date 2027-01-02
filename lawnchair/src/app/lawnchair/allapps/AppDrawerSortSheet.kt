package app.lawnchair.allapps

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.lawnchair.LawnchairLauncher
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.ModalBottomSheetContent
import app.lawnchair.ui.preferences.PreferenceActivity
import app.lawnchair.ui.preferences.navigation.AppDrawer
import app.lawnchair.views.ComposeBottomSheet
import com.android.launcher3.R

fun showAppDrawerSortSheet(launcher: LawnchairLauncher) {
    ComposeBottomSheet.show(launcher) {
        AppDrawerSortSheetContent(
            launcher = launcher,
            onDismiss = { close(true) },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AppDrawerSortSheetContent(
    launcher: LawnchairLauncher,
    onDismiss: () -> Unit,
) {
    val prefs2 = preferenceManager2()
    val sortModeAdapter = prefs2.drawerSortMode.getAdapter()
    val currentMode = sortModeAdapter.state.value
    val modes = AppDrawerSortMode.entries

    ModalBottomSheetContent(
        title = { Text(text = stringResource(id = R.string.app_drawer_sort_menu)) },
        content = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                modes.forEachIndexed { index, mode ->
                    val selected = currentMode == mode
                    SegmentedListItem(
                        selected = selected,
                        onClick = {
                            sortModeAdapter.onChange(mode)
                            onDismiss()
                        },
                        shapes = ListItemDefaults.segmentedShapes(
                            index = index,
                            count = modes.size,
                        ),
                        colors = ListItemDefaults.segmentedColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                        trailingContent = {
                            RadioButton(
                                selected = selected,
                                onClick = null,
                            )
                        },
                    ) {
                        Text(
                            text = stringResource(id = mode.labelResourceId),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                    if (index < modes.lastIndex) {
                        Spacer(modifier = Modifier.height(ListItemDefaults.SegmentedGap))
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onDismiss()
                            launcher.startActivity(PreferenceActivity.createIntent(launcher, AppDrawer))
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_home_settings),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(
                        text = stringResource(id = R.string.app_drawer_settings_action),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
    )
}
