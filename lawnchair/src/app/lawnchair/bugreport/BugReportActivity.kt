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
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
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
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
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
 * Uses a self-contained Material 3 Expressive theme instead of `LawnchairTheme` to avoid
 * reading launcher preferences (`PreferenceManager2`) across processes or after a crash.
 */
class BugReportActivity : ComponentActivity() {

    private var reportList by mutableStateOf<List<BugReport>>(emptyList())
    private var selectedIndex by mutableIntStateOf(0)

    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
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

                else -> expressiveLightColorScheme()
            }

            MaterialExpressiveTheme(
                colorScheme = colorScheme,
                motionScheme = MotionScheme.expressive(),
            ) {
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

private data class ParsedBugReport(
    val deviceInfo: List<Pair<String, String>>,
    val errorType: String,
    val errorMessage: String?,
    val throwingLocation: String?,
    val stacktrace: String,
)

private fun parseBugReport(report: BugReport): ParsedBugReport {
    val lines = report.contents.lines()
    val deviceInfo = mutableListOf<Pair<String, String>>()
    var errorLineIndex = -1

    for (i in lines.indices) {
        val line = lines[i]
        if (line.startsWith("error:")) {
            errorLineIndex = i
            break
        }
        val colonIndex = line.indexOf(':')
        if (colonIndex > 0 && !line.startsWith(" ")) {
            val key = line.substring(0, colonIndex).trim()
            val value = line.substring(colonIndex + 1).trim()
            if (key.isNotEmpty() && value.isNotEmpty()) {
                deviceInfo.add(key to value)
            }
        }
    }

    val stacktrace = if (errorLineIndex >= 0 && errorLineIndex + 1 < lines.size) {
        lines.subList(errorLineIndex + 1, lines.size)
            .dropWhile { it.isBlank() }
            .joinToString("\n")
            .trimEnd()
    } else {
        report.contents.trim()
    }

    val traceLines = stacktrace.lines()
    var lastCauseIndex = -1
    for (i in traceLines.indices) {
        val trimmed = traceLines[i].trimStart()
        if (trimmed.startsWith("Caused by:")) {
            lastCauseIndex = i
        }
    }

    val rootHeaderLine = when {
        lastCauseIndex >= 0 -> traceLines[lastCauseIndex].trimStart().removePrefix("Caused by:").trim()
        traceLines.isNotEmpty() -> traceLines.first().trim()
        else -> report.description
    }

    val colonIdx = rootHeaderLine.indexOf(':')
    val errorType = if (colonIdx > 0) {
        rootHeaderLine.substring(0, colonIdx).trim()
    } else {
        rootHeaderLine.ifBlank { report.type }
    }
    val errorMessage = if (colonIdx > 0) {
        rootHeaderLine.substring(colonIdx + 1).trim().takeIf { it.isNotEmpty() }
    } else {
        null
    }

    val searchStart = if (lastCauseIndex >= 0) lastCauseIndex + 1 else 1
    val throwingLocation = traceLines
        .drop(searchStart)
        .firstOrNull { it.trimStart().startsWith("at ") }
        ?.trimStart()
        ?.removePrefix("at ")
        ?.trim()

    return ParsedBugReport(
        deviceInfo = deviceInfo,
        errorType = errorType,
        errorMessage = errorMessage,
        throwingLocation = throwingLocation,
        stacktrace = stacktrace,
    )
}

@Composable
private fun highlightStacktrace(stacktrace: String): AnnotatedString {
    val errorColor = MaterialTheme.colorScheme.error
    val textColor = MaterialTheme.colorScheme.onSurface
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    return remember(stacktrace, errorColor, textColor, mutedColor) {
        buildAnnotatedString {
            val lines = stacktrace.lines()
            lines.forEachIndexed { index, line ->
                val trimmed = line.trimStart()
                val style = when {
                    index == 0 || trimmed.startsWith("Caused by:") -> SpanStyle(
                        color = errorColor,
                        fontWeight = FontWeight.Medium,
                    )

                    trimmed.startsWith("at ") || trimmed.startsWith("...") -> SpanStyle(
                        color = mutedColor,
                    )

                    else -> SpanStyle(color = textColor)
                }
                withStyle(style) {
                    append(line)
                }
                if (index < lines.lastIndex) {
                    append("\n")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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
    val parsed = remember(report.id, report.contents) { parseBugReport(report) }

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

    // Keep the screen active until the user explicitly taps Dismiss or Clear all.
    BackHandler {
        scope.launch {
            snackbarHostState.showSnackbar(
                context.getString(R.string.crash_report_screen_subtitle),
            )
        }
    }

    Scaffold(
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = 84.dp),
            )
        },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                title = {
                    Text(
                        text = report.getTitle(context),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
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
                        TextButton(onClick = onClearAll) {
                            Text(stringResource(R.string.crash_report_clear_all))
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Full device & app info card
                if (parsed.deviceInfo.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            parsed.deviceInfo.forEach { (key, value) ->
                                InfoRow(label = key, value = value)
                            }
                        }
                    }
                }

                // Crash details card (root cause first)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        InfoRow(
                            label = "Error Type",
                            value = parsed.errorType,
                            valueColor = MaterialTheme.colorScheme.error,
                        )
                        if (parsed.errorMessage != null) {
                            InfoRow(
                                label = "Error Info",
                                value = parsed.errorMessage,
                            )
                        }
                        if (parsed.throwingLocation != null) {
                            InfoRow(
                                label = "Location",
                                value = parsed.throwingLocation,
                            )
                        }
                        InfoRow(
                            label = "Time",
                            value = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM)
                                .format(Date(report.timestamp)),
                        )
                        if (report.link != null) {
                            InfoRow(
                                label = "Link",
                                value = report.link,
                                valueColor = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                // Stacktrace card (horizontal + vertical scroll as before)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val horizontalScroll = rememberScrollState()
                    val highlighted = highlightStacktrace(parsed.stacktrace)
                    SelectionContainer {
                        Text(
                            text = highlighted,
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(horizontalScroll)
                                .padding(14.dp),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                        )
                    }
                }
            }

            // Detached M3 Expressive Floating Toolbar + Share FAB
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HorizontalFloatingToolbar(
                    expanded = true,
                    colors = FloatingToolbarDefaults.standardFloatingToolbarColors(),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    if (report.link != null) {
                        IconButton(onClick = { onOpenLink(report.link) }) {
                            Icon(
                                imageVector = Icons.Rounded.OpenInBrowser,
                                contentDescription = stringResource(R.string.crash_report_open_link),
                            )
                        }
                    } else if (UploaderUtils.IS_ALIVE_AVAILABLE) {
                        IconButton(
                            enabled = !isUploading,
                            onClick = { triggerUpload() },
                        ) {
                            if (isUploading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.CloudUpload,
                                    contentDescription = stringResource(R.string.action_upload_crash_report),
                                )
                            }
                        }
                    }

                    IconButton(onClick = { onCopyText(report.link ?: report.contents) }) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = stringResource(
                                if (report.link != null) R.string.action_copy_link else R.string.action_copy,
                            ),
                        )
                    }

                    IconButton(onClick = { onDismissReport(report) }) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.crash_report_dismiss),
                        )
                    }
                }

                FloatingToolbarDefaults.VibrantFloatingActionButton(
                    onClick = { onShare(report) },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = stringResource(R.string.action_share),
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoRow(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.width(124.dp),
        )
        Spacer(Modifier.width(8.dp))
        SelectionContainer {
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = valueColor,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
