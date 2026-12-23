package app.lawnchair.bugreport

import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lawnchair.util.requireSystemService
import com.android.launcher3.R
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Dedicated crash report screen running in the `:bugReport` process so it survives
 * termination of the main launcher process and keeps reports until explicitly dismissed.
 *
 * Uses a self-contained Material 3 theme instead of `LawnchairTheme` to avoid reading
 * launcher preferences (`PreferenceManager2`) across processes or after a crash.
 */
class BugReportActivity : ComponentActivity() {

    private var reportList by mutableStateOf<List<BugReport>>(emptyList())
    private var selectedIndex by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        reloadReports(preferredId = intent.getIntExtra(EXTRA_REPORT_ID, NO_REPORT_ID))

        if (reportList.isEmpty()) {
            finish()
            return
        }

        setContent {
            val isDark = isSystemInDarkTheme()
            val colorScheme = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                    if (isDark) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
                }

                isDark -> darkColorScheme()

                else -> lightColorScheme()
            }

            MaterialTheme(colorScheme = colorScheme) {
                BugReportScreen(
                    reports = reportList,
                    selectedIndex = selectedIndex.coerceIn(0, (reportList.size - 1).coerceAtLeast(0)),
                    onSelectIndex = { selectedIndex = it },
                    onShare = ::shareReport,
                    onCopyText = { text -> copyToClipboard(text) },
                    onOpenLink = ::openLink,
                    onSaveReportLink = { id, link ->
                        BugReportStore.updateLink(this, id, link)
                        reloadReports(preferredId = id)
                        cancelNotification(id)
                    },
                    onDismissReport = { report ->
                        BugReportStore.delete(this, report.id)
                        cancelNotification(report.id)
                        reloadReports(preferredId = NO_REPORT_ID)
                        if (reportList.isEmpty()) {
                            finish()
                        }
                    },
                    onClearAll = {
                        reportList.forEach { cancelNotification(it.id) }
                        BugReportStore.deleteAll(this)
                        finish()
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        reloadReports(preferredId = intent.getIntExtra(EXTRA_REPORT_ID, NO_REPORT_ID))
        if (reportList.isEmpty()) {
            finish()
        }
    }

    private fun reloadReports(preferredId: Int) {
        val loaded = BugReportStore.list(this)
        reportList = loaded
        selectedIndex = if (preferredId != NO_REPORT_ID) {
            loaded.indexOfFirst { it.id == preferredId }.takeIf { it >= 0 } ?: 0
        } else {
            selectedIndex.coerceIn(0, (loaded.size - 1).coerceAtLeast(0))
        }
    }

    private fun shareReport(report: BugReport) {
        runCatching {
            startActivity(report.createShareIntent(this))
        }.onFailure {
            val fallback = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, report.link ?: report.contents)
            }
            startActivity(Intent.createChooser(fallback, getText(R.string.lawnchair_bug_report)))
        }
    }

    private fun copyToClipboard(text: String) {
        val clip = ClipData.newPlainText(getString(R.string.lawnchair_bug_report), text)
        requireSystemService<ClipboardManager>().setPrimaryClip(clip)
        Toast.makeText(this, R.string.copied_toast, Toast.LENGTH_SHORT).show()
    }

    private fun openLink(link: String) {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
        }
    }

    private fun cancelNotification(id: Int) {
        runCatching {
            requireSystemService<NotificationManager>().cancel(id)
        }
    }

    companion object {
        private const val EXTRA_REPORT_ID = "report_id"
        private const val NO_REPORT_ID = -1

        fun createIntent(context: Context, reportId: Int? = null): Intent = Intent(context, BugReportActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (reportId != null) {
                putExtra(EXTRA_REPORT_ID, reportId)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BugReportScreen(
    reports: List<BugReport>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    onShare: (BugReport) -> Unit,
    onCopyText: (String) -> Unit,
    onOpenLink: (String) -> Unit,
    onSaveReportLink: (id: Int, link: String) -> Unit,
    onDismissReport: (BugReport) -> Unit,
    onClearAll: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val report = reports.getOrNull(selectedIndex) ?: return

    var menuExpanded by remember { mutableStateOf(false) }
    var showDismissDialog by remember { mutableStateOf(false) }
    var isUploading by remember(report.id) { mutableStateOf(false) }

    fun triggerUpload() {
        if (isUploading || report.link != null || !UploaderUtils.IS_ALIVE_AVAILABLE) return
        isUploading = true
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { UploaderUtils.upload(report) }
            }
            isUploading = false
            result.onSuccess { link ->
                onSaveReportLink(report.id, link)
                snackbarHostState.showSnackbar(
                    context.getString(R.string.crash_report_uploaded, link),
                )
            }.onFailure {
                snackbarHostState.showSnackbar(
                    context.getString(R.string.crash_report_upload_failed),
                )
            }
        }
    }

    // Require explicit handling instead of silently closing on Back press.
    BackHandler {
        showDismissDialog = true
    }

    if (showDismissDialog) {
        AlertDialog(
            onDismissRequest = { showDismissDialog = false },
            title = { Text(stringResource(R.string.crash_report_dismiss_dialog_title)) },
            text = { Text(stringResource(R.string.crash_report_dismiss_dialog_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDismissDialog = false
                        onDismissReport(report)
                    },
                ) {
                    Text(stringResource(R.string.crash_report_dismiss))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDismissDialog = false }) {
                    Text(stringResource(R.string.crash_report_keep_reading))
                }
            },
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                navigationIcon = {
                    Box(
                        modifier = Modifier
                            .padding(start = 12.dp)
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.errorContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BugReport,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                },
                title = {
                    Column(modifier = Modifier.padding(start = 8.dp)) {
                        Text(
                            text = report.getTitle(context),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(R.string.crash_report_screen_subtitle),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    if (reports.size > 1) {
                        IconButton(
                            enabled = selectedIndex > 0,
                            onClick = { onSelectIndex(selectedIndex - 1) },
                        ) {
                            Icon(Icons.Rounded.ChevronLeft, contentDescription = null)
                        }
                        Text(
                            text = "${selectedIndex + 1}/${reports.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        IconButton(
                            enabled = selectedIndex < reports.lastIndex,
                            onClick = { onSelectIndex(selectedIndex + 1) },
                        ) {
                            Icon(Icons.Rounded.ChevronRight, contentDescription = null)
                        }
                    }

                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = null)
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_share)) },
                                leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onShare(report)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_copy)) },
                                leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onCopyText(report.contents)
                                },
                            )
                            if (report.link != null) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_copy_link)) },
                                    leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        onCopyText(report.link)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.crash_report_open_link)) },
                                    leadingIcon = { Icon(Icons.Rounded.OpenInBrowser, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        onOpenLink(report.link)
                                    },
                                )
                            } else if (UploaderUtils.IS_ALIVE_AVAILABLE) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_upload_crash_report)) },
                                    leadingIcon = { Icon(Icons.Rounded.CloudUpload, contentDescription = null) },
                                    enabled = !isUploading,
                                    onClick = {
                                        menuExpanded = false
                                        triggerUpload()
                                    },
                                )
                            }
                            if (reports.size > 1) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.crash_report_clear_all)) },
                                    leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        onClearAll()
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(
                tonalElevation = 3.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { onShare(report) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_share))
                        }

                        if (report.link != null) {
                            FilledTonalButton(
                                onClick = { onCopyText(report.link) },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.action_copy_link))
                            }
                        } else if (UploaderUtils.IS_ALIVE_AVAILABLE) {
                            FilledTonalButton(
                                onClick = { triggerUpload() },
                                enabled = !isUploading,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                if (isUploading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudUpload,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(
                                        if (isUploading) R.string.dogbin_uploading else R.string.action_upload_crash_report,
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onCopyText(report.contents) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_copy))
                        }

                        OutlinedButton(
                            onClick = { onDismissReport(report) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.crash_report_dismiss))
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = report.description,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM)
                            .format(Date(report.timestamp)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (report.link != null) {
                        Text(
                            text = report.link,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(bottom = 12.dp),
            ) {
                val verticalScroll = rememberScrollState()
                val horizontalScroll = rememberScrollState()
                SelectionContainer {
                    Text(
                        text = report.contents,
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(verticalScroll)
                            .horizontalScroll(horizontalScroll)
                            .padding(12.dp),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Spacer(Modifier.height(0.dp))
        }
    }
}
