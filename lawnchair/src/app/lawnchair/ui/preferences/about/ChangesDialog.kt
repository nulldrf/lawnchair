package app.lawnchair.ui.preferences.about

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.lawnchair.ui.ModalBottomSheetContent
import app.lawnchair.ui.preferences.components.layout.PreferenceGroupItem
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import app.lawnchair.ui.util.LawnchairModalBottomSheet
import app.lawnchair.ui.util.rememberSheetState
import com.android.launcher3.R
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangesDialog(
    changelogState: ChangelogState?,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberSheetState(
        enabledValues = setOf(
            SheetValue.Hidden,
            SheetValue.PartiallyExpanded,
            SheetValue.Expanded,
        ),
    )
    val coroutineScope = rememberCoroutineScope()
    var isDismissing by remember { mutableStateOf(false) }

    fun dismissWithAnimation(afterHide: () -> Unit = onDismiss) {
        if (isDismissing) return
        isDismissing = true
        coroutineScope.launch {
            try {
                sheetState.hide()
            } finally {
                afterHide()
            }
        }
    }

    LawnchairModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier,
    ) {
        ChangesDialogContent(
            changelogState = changelogState,
            onDismiss = { dismissWithAnimation() },
            onDownload = {
                dismissWithAnimation {
                    onDownload()
                    onDismiss()
                }
            },
        )
    }
}

@Composable
fun ChangesDialogContent(
    changelogState: ChangelogState?,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val commits = changelogState?.commits
    val currentBuild = changelogState?.currentBuildNumber ?: 0
    val latestBuild = changelogState?.latestBuildNumber ?: 0

    ModalBottomSheetContent(
        modifier = modifier,
        title = {
            Text(text = stringResource(R.string.changes_dialog_title))
        },
        text = {
            Text(
                text = stringResource(
                    R.string.changes_dialog_build_format,
                    currentBuild,
                    latestBuild,
                ),
            )
        },
        content = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
            ) {
                if (commits != null) {
                    itemsIndexed(commits) { index, commit ->
                        PreferenceGroupItem(
                            cutTop = index != 0,
                            cutBottom = index != commits.lastIndex,
                        ) {
                            CommitItem(commit = commit)
                        }
                        if (index < commits.lastIndex) {
                            Spacer(Modifier.height(ListItemDefaults.SegmentedGap))
                        }
                    }
                } else {
                    item {
                        Text(
                            text = stringResource(R.string.changes_dialog_error),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                    }
                }
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(text = stringResource(android.R.string.cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = onDownload,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(text = stringResource(R.string.download_update))
            }
        },
    )
}

@Composable
private fun CommitItem(
    commit: GitHubCommit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    val message = commit.commit.message
    val title = message.substringBefore("\n").take(100)
    val description = message.substringAfter("\n", "").take(200)

    PreferenceTemplate(
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        description = {
            if (description.isNotEmpty()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
            val timeAgo = getTimeAgo(context, commit.commit.author.date)
            Text(
                text = stringResource(
                    R.string.changes_dialog_commit_info,
                    commit.commit.author.name,
                    commit.sha.take(7),
                    timeAgo,
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
        },
        modifier = modifier,
        onClick = {
            openCommitInBrowser(context, commit.sha)
        },
    )
}

private fun openCommitInBrowser(context: Context, commitSha: String) {
    val commitUrl = "https://github.com/LawnchairLauncher/lawnchair/commit/$commitSha"
    val intent = Intent(Intent.ACTION_VIEW, commitUrl.toUri())
    context.startActivity(intent)
}

private fun getTimeAgo(context: Context, dateString: String): String {
    return try {
        val commitDate = Instant.parse(dateString)
        val currentTime = Instant.now()
        val diffMillis = currentTime.toEpochMilli() - commitDate.toEpochMilli()

        when {
            diffMillis < TimeUnit.MINUTES.toMillis(1) -> {
                context.getString(R.string.time_just_now)
            }

            diffMillis < TimeUnit.HOURS.toMillis(1) -> {
                val minutes = TimeUnit.MILLISECONDS.toMinutes(diffMillis)
                context.resources.getQuantityString(R.plurals.time_minutes_ago, minutes.toInt(), minutes)
            }

            diffMillis < TimeUnit.DAYS.toMillis(1) -> {
                val hours = TimeUnit.MILLISECONDS.toHours(diffMillis)
                context.resources.getQuantityString(R.plurals.time_hours_ago, hours.toInt(), hours)
            }

            diffMillis < TimeUnit.DAYS.toMillis(7) -> {
                val days = TimeUnit.MILLISECONDS.toDays(diffMillis)
                context.resources.getQuantityString(R.plurals.time_days_ago, days.toInt(), days)
            }

            diffMillis < TimeUnit.DAYS.toMillis(30) -> {
                val weeks = TimeUnit.MILLISECONDS.toDays(diffMillis) / 7
                context.resources.getQuantityString(R.plurals.time_weeks_ago, weeks.toInt(), weeks)
            }

            diffMillis < TimeUnit.DAYS.toMillis(365) -> {
                val months = TimeUnit.MILLISECONDS.toDays(diffMillis) / 30
                context.resources.getQuantityString(R.plurals.time_months_ago, months.toInt(), months)
            }

            else -> {
                val years = TimeUnit.MILLISECONDS.toDays(diffMillis) / 365
                context.resources.getQuantityString(R.plurals.time_years_ago, years.toInt(), years)
            }
        }
    } catch (e: Exception) {
        // If date parsing fails, fallback to date prefix
        dateString.substringBefore("T")
    }
}
