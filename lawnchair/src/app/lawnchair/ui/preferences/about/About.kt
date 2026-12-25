/*
 * Copyright 2022, Lawnchair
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

package app.lawnchair.ui.preferences.about

import android.content.Intent
import android.os.SystemClock
import android.widget.ImageView
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.NavigationActionPreference
import app.lawnchair.ui.preferences.components.controls.ClickablePreference
import app.lawnchair.ui.preferences.components.layout.LazyScrollHighlight
import app.lawnchair.ui.preferences.components.layout.PreferenceGroupHeading
import app.lawnchair.ui.preferences.components.layout.PreferenceGroupItem
import app.lawnchair.ui.preferences.components.layout.PreferenceLayoutLazyColumn
import app.lawnchair.ui.preferences.components.layout.ScrollKeys
import app.lawnchair.ui.preferences.components.layout.preferenceGroupItems
import app.lawnchair.ui.preferences.components.layout.rememberPreferenceScrollState
import app.lawnchair.ui.preferences.navigation.AboutLicenses
import app.lawnchair.ui.util.bottomSheetHandler
import com.airbnb.lottie.LottieAnimationView
import com.airbnb.lottie.LottieDrawable
import com.android.launcher3.BuildConfig
import com.android.launcher3.R
import kotlinx.coroutines.delay

@Composable
fun About(
    modifier: Modifier = Modifier,
    viewModel: AboutViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val sheetHandler = bottomSheetHandler

    val prefs: PreferenceManager2 = PreferenceManager2.getInstance(context)
    val listState = rememberLazyListState()
    val scrollTarget = rememberPreferenceScrollState()

    LaunchedEffect(
        scrollTarget.scrollKey,
        uiState.coreTeam.size,
        uiState.supportAndPr.size,
        uiState.bottomLinks.size,
    ) {
        val key = scrollTarget.scrollKey ?: return@LaunchedEffect
        val communityStartIndex = 12 + uiState.coreTeam.size + uiState.supportAndPr.size
        val legalHeadingIndex = communityStartIndex + uiState.bottomLinks.size
        val targetIndex = when (key) {
            ScrollKeys.ABOUT_TOP_LINKS -> 8

            ScrollKeys.ABOUT_TELEGRAM -> {
                val offset = uiState.bottomLinks.indexOfFirst { it.labelResId == R.string.telegram }
                if (offset >= 0) communityStartIndex + offset else -1
            }

            ScrollKeys.ABOUT_DISCORD -> {
                val offset = uiState.bottomLinks.indexOfFirst { it.labelResId == R.string.discord }
                if (offset >= 0) communityStartIndex + offset else -1
            }

            ScrollKeys.ABOUT_X_TWITTER -> {
                val offset = uiState.bottomLinks.indexOfFirst { it.labelResId == R.string.x_twitter }
                if (offset >= 0) communityStartIndex + offset else -1
            }

            ScrollKeys.ABOUT_ACKNOWLEDGEMENTS -> legalHeadingIndex + 1

            ScrollKeys.ABOUT_PRIVACY_POLICY -> legalHeadingIndex + 3

            else -> -1
        }
        if (targetIndex >= 0) {
            delay(250)
            listState.animateScrollToItem(targetIndex)
        }
    }

    PreferenceLayoutLazyColumn(
        label = stringResource(id = R.string.about_label),
        modifier = modifier,
        backArrowVisible = !LocalIsExpandedScreen.current,
        state = listState,
    ) {
        item {
            Spacer(Modifier.padding(top = 8.dp))
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                LawnchairAnimatedLogo(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape),
                )
            }
        }
        item {
            Spacer(modifier = Modifier.height(12.dp))
        }
        item {
            Text(
                text = stringResource(id = R.string.derived_app_name),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = if (prefs.hideVersionInfo.firstCached()) {
                        prefs.pseudonymVersion.firstCached() + " (pseudonym)"
                    } else {
                        BuildConfig.VERSION_DISPLAY_NAME
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.combinedClickable(
                        onClick = {},
                        onLongClickLabel = stringResource(id = R.string.a11y_view_commit),
                        onLongClick = {
                            val commitUrl =
                                "https://github.com/nulldrf/lawnchair/commit/${BuildConfig.COMMIT_HASH}"
                            context.startActivity(Intent(Intent.ACTION_VIEW, commitUrl.toUri()))
                        },
                    ),
                )
            }
        }
        item {
            Spacer(modifier = Modifier.height(8.dp))
        }
        item {
            UpdateSection(
                updateState = uiState.updateState,
                onInstall = { viewModel.installUpdate(it) },
                onForceInstall = { viewModel.installUpdate(it, forceInstall = true) },
                onViewChanges = {
                    when (val updateState = uiState.updateState) {
                        is UpdateState.Available -> {
                            sheetHandler.show(allowPartialExpand = true) {
                                ChangesDialogContent(
                                    changelogState = updateState.changelogState,
                                    onDismiss = { sheetHandler.hide() },
                                    onDownload = {
                                        viewModel.downloadUpdate()
                                        sheetHandler.hide()
                                    },
                                )
                            }
                        }

                        is UpdateState.UpToDate -> {
                            if (updateState.releases.isNotEmpty()) {
                                sheetHandler.show(allowPartialExpand = true) {
                                    FullChangelogSheetContent(
                                        releases = updateState.releases,
                                        onDismiss = { sheetHandler.hide() },
                                    )
                                }
                            }
                        }

                        else -> Unit
                    }
                },
                onDismissMajorUpdate = { viewModel.resetToDownloaded(it) },
                onRetry = { viewModel.retryUpdateCheck() },
            )
        }
        item {
            Spacer(modifier = Modifier.requiredHeight(16.dp))
        }
        item {
            LazyScrollHighlight(ScrollKeys.ABOUT_TOP_LINKS, scrollTarget) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    uiState.topLinks.forEach { link ->
                        LawnchairLink(
                            iconResId = link.iconResId,
                            label = stringResource(id = link.labelResId),
                            modifier = Modifier.weight(weight = 1f),
                            url = link.url,
                        )
                    }
                }
            }
        }
        preferenceGroupItems(
            items = uiState.coreTeam,
            isFirstChild = false,
            heading = { stringResource(id = R.string.product) },
            key = { _, it -> it.name },
        ) { _, it ->
            ContributorRow(member = it)
        }
        preferenceGroupItems(
            items = uiState.supportAndPr,
            isFirstChild = false,
            heading = { stringResource(id = R.string.support_and_pr) },
            key = { _, it -> it.name },
        ) { _, it ->
            ContributorRow(member = it)
        }
        preferenceGroupItems(
            items = uiState.bottomLinks,
            isFirstChild = false,
            heading = { stringResource(id = R.string.community) },
            key = { _, it -> it.labelResId },
        ) { _, it ->
            val highlightKey = when (it.labelResId) {
                R.string.telegram -> ScrollKeys.ABOUT_TELEGRAM
                R.string.discord -> ScrollKeys.ABOUT_DISCORD
                R.string.x_twitter -> ScrollKeys.ABOUT_X_TWITTER
                else -> null
            }
            if (highlightKey != null) {
                LazyScrollHighlight(highlightKey, scrollTarget) {
                    HorizontalLawnchairLink(
                        iconResId = it.iconResId,
                        label = stringResource(id = it.labelResId),
                        url = it.url,
                    )
                }
            } else {
                HorizontalLawnchairLink(
                    iconResId = it.iconResId,
                    label = stringResource(id = it.labelResId),
                    url = it.url,
                )
            }
        }
        item {
            PreferenceGroupHeading(stringResource(R.string.legal))
        }
        item {
            PreferenceGroupItem(
                cutTop = false,
                cutBottom = true,
            ) {
                LazyScrollHighlight(ScrollKeys.ABOUT_ACKNOWLEDGEMENTS, scrollTarget) {
                    NavigationActionPreference(
                        label = stringResource(id = R.string.acknowledgements),
                        destination = AboutLicenses,
                    )
                }
            }
        }
        item {
            Spacer(Modifier.height(ListItemDefaults.SegmentedGap))
        }
        item {
            PreferenceGroupItem(
                cutTop = true,
                cutBottom = false,
            ) {
                LazyScrollHighlight(ScrollKeys.ABOUT_PRIVACY_POLICY, scrollTarget) {
                    ClickablePreference(
                        label = stringResource(id = R.string.privacy_policy),
                        onClick = {
                            val webpage = PRIVACY_POLICY.toUri()
                            val intent = Intent(Intent.ACTION_VIEW, webpage)
                            if (intent.resolveActivity(context.packageManager) != null) {
                                context.startActivity(intent)
                            }
                        },
                    )
                }
            }
        }
    }
}

private var logoAnimStartElapsedMs: Long = -1L

private fun LottieAnimationView.syncContinuousProgress() {
    val comp = composition ?: return
    val durationMs = comp.duration.toLong().coerceAtLeast(1L)
    val now = SystemClock.elapsedRealtime()
    if (logoAnimStartElapsedMs < 0L) {
        logoAnimStartElapsedMs = now
    }
    progress = ((now - logoAnimStartElapsedMs) % durationMs).toFloat() / durationMs.toFloat()
}

@Composable
private fun LawnchairAnimatedLogo(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val lottieView = remember(context) {
        LottieAnimationView(context).apply {
            setAnimation(R.raw.lawnchair_logo_anim)
            repeatCount = LottieDrawable.INFINITE
            scaleType = ImageView.ScaleType.CENTER_CROP
            addLottieOnCompositionLoadedListener {
                syncContinuousProgress()
                resumeAnimation()
            }
        }
    }

    DisposableEffect(lifecycleOwner, lottieView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    lottieView.syncContinuousProgress()
                    lottieView.resumeAnimation()
                }

                Lifecycle.Event.ON_PAUSE -> {
                    lottieView.pauseAnimation()
                }

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            lottieView.pauseAnimation()
        }
    }

    AndroidView(
        factory = { lottieView },
        modifier = modifier,
    )
}

private const val PRIVACY_POLICY = "https://lawnchair.app/privacy_policy"
