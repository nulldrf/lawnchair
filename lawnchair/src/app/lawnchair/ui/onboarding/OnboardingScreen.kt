package app.lawnchair.ui.onboarding

import android.Manifest
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.app.Activity
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RawRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lawnchair.preferences2.asState
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.preferences2.setCached
import app.lawnchair.ui.preferences.PreferenceActivity
import app.lawnchair.ui.preferences.navigation.RestoreBackup
import app.lawnchair.ui.theme.Symbols
import app.lawnchair.ui.util.isPlayStoreFlavor
import app.lawnchair.util.FileAccessManager
import app.lawnchair.util.FileAccessState
import app.lawnchair.util.OnPermissionRefreshEffect
import app.lawnchair.util.isDefaultLauncher
import app.lawnchair.util.openAppPermissionSettings
import app.lawnchair.util.rememberRuntimePermissionState
import app.lawnchair.util.rememberRuntimePermissionsState
import app.lawnchair.util.requestManageAllFilesAccessPermission
import com.airbnb.lottie.LottieAnimationView
import com.airbnb.lottie.LottieDrawable
import com.airbnb.lottie.LottieProperty
import com.airbnb.lottie.model.KeyPath
import com.airbnb.lottie.value.LottieValueCallback
import com.android.launcher3.R
import com.android.launcher3.notification.NotificationListener
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.android.msdl.data.model.MSDLToken
import java.util.Base64
import kotlinx.coroutines.delay

private enum class OnboardingStep {
    Hello,
    DefaultHome,
    SetupLayout,
    Features,
    Loading,
    AllSet,
}

private val HelloGreetings = listOf("Hello", "Halo", "Welcome", "Hola", "Bonjour", "こんにちは")

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OnboardingScreen(
    onFinish: (openSettings: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val preferenceManager2 = preferenceManager2()
    val fileAccessManager = remember(context) { FileAccessManager.getInstance(context) }

    var currentStep by rememberSaveable { mutableStateOf(OnboardingStep.Hello) }
    var isDefault by remember { mutableStateOf(context.isDefaultLauncher()) }
    var notifEnabled by remember { mutableStateOf(isNotificationListenerEnabled(context)) }
    var a11yEnabled by remember { mutableStateOf(isAccessibilityServiceEnabled(context)) }
    val allFilesAccessState by fileAccessManager.allFilesAccessState.collectAsStateWithLifecycle()
    val enableSmartspace by preferenceManager2.enableSmartspace.asState()
    var restoreSelected by rememberSaveable { mutableStateOf(false) }

    val showAllFilesRow = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !isPlayStoreFlavor()
    val isModernMedia = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    val mediaPermission = rememberRuntimePermissionsState(
        permissions = if (isModernMedia) {
            listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            emptyList()
        },
    ) {
        fileAccessManager.refresh()
    }
    val storagePermission = rememberRuntimePermissionState(
        permission = Manifest.permission.READ_EXTERNAL_STORAGE,
    ) {
        fileAccessManager.refresh()
    }

    // Refresh live permission/role states on resume, window focus, and settle ticks
    OnPermissionRefreshEffect {
        isDefault = context.isDefaultLauncher()
        notifEnabled = isNotificationListenerEnabled(context)
        a11yEnabled = isAccessibilityServiceEnabled(context)
        fileAccessManager.refresh()
        if (isModernMedia) {
            mediaPermission.refresh()
        } else {
            storagePermission.refresh()
        }
    }

    val roleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        isDefault = context.isDefaultLauncher()
    }

    val backupPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val encoded = Base64.getEncoder().encodeToString(uri.toString().toByteArray())
            val intent = PreferenceActivity.createIntent(
                context = context,
                destination = RestoreBackup(base64Uri = encoded),
            )
            context.startActivity(intent)
        }
    }

    AnimatedContent(
        targetState = currentStep,
        transitionSpec = {
            if (targetState.ordinal >= initialState.ordinal) {
                (slideInHorizontally { it / 5 } + fadeIn()) togetherWith
                    (slideOutHorizontally { -it / 6 } + fadeOut())
            } else {
                (slideInHorizontally { -it / 5 } + fadeIn()) togetherWith
                    (slideOutHorizontally { it / 6 } + fadeOut())
            }
        },
        label = "onboarding_step",
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
    ) { step ->
        when (step) {
            OnboardingStep.Hello -> HelloStep(
                onStart = { currentStep = OnboardingStep.DefaultHome },
            )

            OnboardingStep.DefaultHome -> DefaultHomeStep(
                isDefault = isDefault,
                onBack = { currentStep = OnboardingStep.Hello },
                onSkip = { currentStep = OnboardingStep.SetupLayout },
                onSetDefault = {
                    if (isDefault) {
                        currentStep = OnboardingStep.SetupLayout
                    } else {
                        launchDefaultHomePicker(context) { intent ->
                            roleLauncher.launch(intent)
                        }
                    }
                },
            )

            OnboardingStep.SetupLayout -> SetupLayoutStep(
                restoreSelected = restoreSelected,
                onSelectFresh = { restoreSelected = false },
                onSelectRestore = { restoreSelected = true },
                onBack = { currentStep = OnboardingStep.DefaultHome },
                onContinue = {
                    if (restoreSelected) {
                        backupPickerLauncher.launch(arrayOf("*/*"))
                    } else {
                        currentStep = OnboardingStep.Features
                    }
                },
            )

            OnboardingStep.Features -> FeaturesStep(
                smartspaceEnabled = enableSmartspace,
                onToggleSmartspace = { preferenceManager2.enableSmartspace.setCached(it) },
                showAllFilesRow = showAllFilesRow,
                allFilesGranted = allFilesAccessState == FileAccessState.Full,
                onRequestAllFiles = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        context.requestManageAllFilesAccessPermission()
                    }
                },
                mediaGranted = if (isModernMedia) {
                    mediaPermission.allPermissionsGranted
                } else {
                    storagePermission.allPermissionsGranted
                },
                onRequestMedia = {
                    if (isModernMedia) {
                        if (mediaPermission.allPermissionsGranted || mediaPermission.isPermanentlyDenied) {
                            context.openAppPermissionSettings()
                        } else {
                            mediaPermission.launchPermissionRequest()
                        }
                    } else {
                        if (storagePermission.allPermissionsGranted || storagePermission.isPermanentlyDenied) {
                            context.openAppPermissionSettings()
                        } else {
                            storagePermission.launchPermissionRequest()
                        }
                    }
                },
                notifEnabled = notifEnabled,
                onOpenNotifSettings = {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                },
                a11yEnabled = a11yEnabled,
                onOpenA11ySettings = {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                },
                onBack = { currentStep = OnboardingStep.SetupLayout },
                onContinue = {
                    if (isDefault) {
                        currentStep = OnboardingStep.Loading
                    } else {
                        onFinish(false)
                    }
                },
            )

            OnboardingStep.Loading -> LoadingStep(
                onBack = { currentStep = OnboardingStep.Features },
                onFinish = {
                    preferenceManager2.hasCompletedOnboarding.setCached(true)
                    currentStep = OnboardingStep.AllSet
                },
            )

            OnboardingStep.AllSet -> {
                LaunchedEffect(Unit) {
                    preferenceManager2.hasCompletedOnboarding.setCached(true)
                }
                BackHandler { onFinish(false) }
                AllSetStep(
                    isGestureNav = isGestureNavigationEnabled(context),
                    onOpenSettings = { onFinish(true) },
                    onGoHome = { onFinish(false) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HelloStep(
    onStart: () -> Unit,
) {
    var greetingIndex by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(2400L)
            greetingIndex = (greetingIndex + 1) % HelloGreetings.size
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Seamless 2-part Setup Wizard background: pre_welcome_bg once -> bc_welcome_bg infinite loop
        WelcomeBackgroundLottieSequence(
            modifier = Modifier.fillMaxSize(),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.weight(1f))

            LawnchairAppIcon(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape),
            )
            Spacer(modifier = Modifier.height(20.dp))

            AnimatedContent(
                targetState = HelloGreetings[greetingIndex],
                transitionSpec = { fadeIn(tween(380)) togetherWith fadeOut(tween(320)) },
                label = "hello_greeting",
            ) { word ->
                Text(
                    text = word,
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = 52.sp,
                        fontWeight = FontWeight.Normal,
                        letterSpacing = (-1.5).sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(id = R.string.derived_app_name),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.weight(1f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 20.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                Button(
                    onClick = onStart,
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 26.dp, vertical = 16.dp),
                    modifier = Modifier.height(54.dp),
                ) {
                    Text(
                        text = stringResource(id = R.string.onboarding_get_started),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Symbols.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DefaultHomeStep(
    isDefault: Boolean,
    onBack: () -> Unit,
    onSkip: () -> Unit,
    onSetDefault: () -> Unit,
) {
    GlifScaffold(
        icon = Symbols.Home,
        title = stringResource(id = R.string.onboarding_default_title),
        subtitle = stringResource(id = R.string.onboarding_default_subtitle),
        onBack = onBack,
        leftActionLabel = stringResource(id = R.string.onboarding_skip),
        onLeftAction = onSkip,
        primaryLabel = stringResource(
            id = if (isDefault) R.string.onboarding_next else R.string.onboarding_default_set,
        ),
        onPrimaryAction = onSetDefault,
    ) {
        val containerColor = if (isDefault) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        }

        SegmentedListItem(
            onClick = onSetDefault,
            verticalAlignment = Alignment.CenterVertically,
            shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
            colors = ListItemDefaults.segmentedColors(
                containerColor = containerColor,
                supportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            leadingContent = {
                LawnchairAppIcon(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape),
                )
            },
            supportingContent = {
                Text(
                    text = stringResource(
                        id = if (isDefault) {
                            R.string.onboarding_default_ready
                        } else {
                            R.string.onboarding_default_tap_hint
                        },
                    ),
                )
            },
            trailingContent = {
                Icon(
                    imageVector = if (isDefault) Symbols.Check else Symbols.ChevronRight,
                    contentDescription = null,
                    tint = if (isDefault) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            },
            content = {
                Text(
                    text = stringResource(id = R.string.derived_app_name),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
        )

        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(id = R.string.onboarding_default_footnote),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SetupLayoutStep(
    restoreSelected: Boolean,
    onSelectFresh: () -> Unit,
    onSelectRestore: () -> Unit,
    onBack: () -> Unit,
    onContinue: () -> Unit,
) {
    GlifScaffold(
        icon = Symbols.CloudUpload,
        title = stringResource(id = R.string.onboarding_setup_title),
        subtitle = stringResource(id = R.string.onboarding_setup_subtitle),
        onBack = onBack,
        leftActionLabel = stringResource(id = R.string.onboarding_back),
        onLeftAction = onBack,
        primaryLabel = stringResource(
            id = if (restoreSelected) R.string.onboarding_choose_backup else R.string.onboarding_next,
        ),
        onPrimaryAction = onContinue,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SegmentedListItem(
                onClick = onSelectFresh,
                verticalAlignment = Alignment.CenterVertically,
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 2),
                colors = ListItemDefaults.segmentedColors(
                    containerColor = if (!restoreSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    supportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                leadingContent = {
                    IconBox(Symbols.Add)
                },
                supportingContent = {
                    Text(stringResource(id = R.string.onboarding_start_fresh_desc))
                },
                trailingContent = {
                    RadioButton(selected = !restoreSelected, onClick = onSelectFresh)
                },
                content = {
                    Text(
                        text = stringResource(id = R.string.onboarding_start_fresh),
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
            )

            SegmentedListItem(
                onClick = onSelectRestore,
                verticalAlignment = Alignment.CenterVertically,
                shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2),
                colors = ListItemDefaults.segmentedColors(
                    containerColor = if (restoreSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    supportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                leadingContent = {
                    IconBox(Symbols.CloudUpload)
                },
                supportingContent = {
                    Text(stringResource(id = R.string.onboarding_restore_backup_desc))
                },
                trailingContent = {
                    RadioButton(selected = restoreSelected, onClick = onSelectRestore)
                },
                content = {
                    Text(
                        text = stringResource(id = R.string.onboarding_restore_backup),
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
            )
        }

        if (restoreSelected) {
            Spacer(modifier = Modifier.height(14.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(16.dp),
            ) {
                Text(
                    text = stringResource(id = R.string.onboarding_restore_details_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(id = R.string.onboarding_restore_details_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FeaturesStep(
    smartspaceEnabled: Boolean,
    onToggleSmartspace: (Boolean) -> Unit,
    showAllFilesRow: Boolean,
    allFilesGranted: Boolean,
    onRequestAllFiles: () -> Unit,
    mediaGranted: Boolean,
    onRequestMedia: () -> Unit,
    notifEnabled: Boolean,
    onOpenNotifSettings: () -> Unit,
    a11yEnabled: Boolean,
    onOpenA11ySettings: () -> Unit,
    onBack: () -> Unit,
    onContinue: () -> Unit,
) {
    val isModernMedia = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val mediaTitle = stringResource(
        id = if (isModernMedia) R.string.onboarding_media_title else R.string.onboarding_storage_title,
    )
    val mediaDesc = stringResource(
        id = if (isModernMedia) R.string.onboarding_media_desc else R.string.onboarding_storage_desc,
    )
    val totalCount = if (showAllFilesRow) 5 else 4
    var rowIndex = 0

    GlifScaffold(
        icon = Symbols.PrivacyTip,
        title = stringResource(id = R.string.onboarding_features_title),
        subtitle = stringResource(id = R.string.onboarding_features_subtitle),
        onBack = onBack,
        leftActionLabel = stringResource(id = R.string.onboarding_not_now),
        onLeftAction = onContinue,
        primaryLabel = stringResource(id = R.string.onboarding_continue),
        onPrimaryAction = onContinue,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SegmentedToggleRow(
                index = rowIndex++,
                count = totalCount,
                title = stringResource(id = R.string.onboarding_smartspace_title),
                subtitle = stringResource(id = R.string.onboarding_smartspace_desc),
                checked = smartspaceEnabled,
                onCheckedChange = onToggleSmartspace,
            )
            if (showAllFilesRow) {
                SegmentedToggleRow(
                    index = rowIndex++,
                    count = totalCount,
                    title = stringResource(id = R.string.onboarding_all_files_title),
                    subtitle = stringResource(id = R.string.onboarding_all_files_desc),
                    checked = allFilesGranted,
                    onCheckedChange = { onRequestAllFiles() },
                )
            }
            SegmentedToggleRow(
                index = rowIndex++,
                count = totalCount,
                title = mediaTitle,
                subtitle = mediaDesc,
                checked = mediaGranted,
                onCheckedChange = { onRequestMedia() },
            )
            SegmentedToggleRow(
                index = rowIndex++,
                count = totalCount,
                title = stringResource(id = R.string.onboarding_notifications_title),
                subtitle = stringResource(id = R.string.onboarding_notifications_desc),
                checked = notifEnabled,
                onCheckedChange = { onOpenNotifSettings() },
            )
            SegmentedToggleRow(
                index = rowIndex,
                count = totalCount,
                title = stringResource(id = R.string.onboarding_accessibility_title),
                subtitle = stringResource(id = R.string.onboarding_accessibility_desc),
                checked = a11yEnabled,
                onCheckedChange = { onOpenA11ySettings() },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoadingStep(
    onBack: () -> Unit,
    onFinish: () -> Unit,
) {
    val currentOnFinish by rememberUpdatedState(onFinish)
    LaunchedEffect(Unit) {
        delay(2800L)
        currentOnFinish()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp),
    ) {
        Spacer(modifier = Modifier.height(36.dp))
        Icon(
            imageVector = Symbols.Tune,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(32.dp),
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = stringResource(id = R.string.onboarding_loading_title),
            style = MaterialTheme.typography.headlineLarge.copy(
                fontWeight = FontWeight.Normal,
                letterSpacing = (-0.5).sp,
            ),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(id = R.string.onboarding_loading_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            ThemedLottieView(
                resId = R.raw.onboarding_loading,
                loop = true,
                scaleType = ImageView.ScaleType.FIT_CENTER,
                modifier = Modifier.fillMaxSize(0.88f),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) {
                Text(stringResource(id = R.string.onboarding_back))
            }
            Button(
                onClick = onFinish,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.height(54.dp),
                contentPadding = PaddingValues(horizontal = 26.dp),
            ) {
                Text(stringResource(id = R.string.onboarding_continue))
            }
        }
    }
}

@Composable
private fun AllSetStep(
    isGestureNav: Boolean,
    onOpenSettings: () -> Unit,
    onGoHome: () -> Unit,
) {
    val transition = rememberInfiniteTransition(label = "all_set_ring")
    val bounceOffset by transition.animateFloat(
        initialValue = -14f,
        targetValue = 14f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "ring_bounce",
    )
    val ringColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.46f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        // Single tilted thin-stroke circle gently bouncing up & down
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            rotate(degrees = -18f, pivot = Offset(w * 0.5f, h * 0.62f)) {
                drawOval(
                    color = ringColor,
                    topLeft = Offset(
                        x = w * 0.5f - w * 0.68f,
                        y = h * 0.62f - w * 0.36f + bounceOffset.dp.toPx(),
                    ),
                    size = Size(w * 1.36f, w * 0.72f),
                    style = Stroke(width = 1.2.dp.toPx()),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp),
        ) {
            Spacer(modifier = Modifier.height(36.dp))
            Icon(
                imageVector = Symbols.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(32.dp),
            )
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = stringResource(id = R.string.onboarding_all_set_title),
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.Normal,
                    letterSpacing = (-0.5).sp,
                ),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(id = R.string.onboarding_all_set_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.weight(1f))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(id = R.string.onboarding_settings_link),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(onClick = onOpenSettings)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
                Text(
                    text = stringResource(
                        id = if (isGestureNav) {
                            R.string.onboarding_swipe_up_home
                        } else {
                            R.string.onboarding_tap_home_button
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(onClick = onGoHome)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GlifScaffold(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    leftActionLabel: String,
    onLeftAction: () -> Unit,
    primaryLabel: String,
    onPrimaryAction: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.padding(top = 4.dp),
            ) {
                Icon(
                    imageVector = Symbols.ArrowBack,
                    contentDescription = stringResource(id = R.string.onboarding_back),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp),
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.Normal,
                    letterSpacing = (-0.5).sp,
                ),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(24.dp))
            content()
            Spacer(modifier = Modifier.height(16.dp))
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onLeftAction) {
                Text(
                    text = leftActionLabel,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp),
                )
            }
            Button(
                onClick = onPrimaryAction,
                shapes = ButtonDefaults.shapes(),
                contentPadding = PaddingValues(horizontal = 26.dp),
                modifier = Modifier.height(54.dp),
            ) {
                Text(
                    text = primaryLabel,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SegmentedToggleRow(
    index: Int,
    count: Int,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val msdlPlayer = remember(context) { MSDLPlayerWrapper.INSTANCE.get(context) }
    val wrappedOnCheckedChange: (Boolean) -> Unit = { newValue ->
        msdlPlayer.playToken(if (newValue) MSDLToken.SWITCH_ON else MSDLToken.SWITCH_OFF)
        onCheckedChange(newValue)
    }

    SegmentedListItem(
        onClick = { wrappedOnCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            supportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        supportingContent = { Text(subtitle) },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = wrappedOnCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedIconColor = MaterialTheme.colorScheme.primary,
                ),
                thumbContent = {
                    Icon(
                        imageVector = if (checked) Symbols.Check else Symbols.Close,
                        contentDescription = null,
                        modifier = Modifier.size(SwitchDefaults.IconSize),
                    )
                },
            )
        },
        content = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
            )
        },
    )
}

@Composable
private fun IconBox(icon: ImageVector) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * Seamless Setup Wizard Welcome background:
 * plays merged `onboarding_welcome_merged.json` (`0..300` intro once,
 * then loops `300..840` infinitely) inside a single [LottieAnimationView]
 * with zero decode delay or blink.
 */
@Composable
private fun WelcomeBackgroundLottieSequence(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme

    val primaryContainerColor = colorScheme.primaryContainer.toArgb()
    val secondaryContainerColor = colorScheme.secondaryContainer.toArgb()

    val applyColors: (LottieAnimationView) -> Unit = remember(primaryContainerColor, secondaryContainerColor) {
        { view ->
            bindM3LottieColor(view, ".primaryContainer", primaryContainerColor)
            bindM3LottieColor(view, ".secondaryContainer", secondaryContainerColor)
            view.invalidate()
        }
    }

    val lottieView = remember(context) {
        LottieAnimationView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setAnimation(R.raw.onboarding_welcome_merged)
            repeatCount = 0
            addAnimatorListener(
                object : AnimatorListenerAdapter() {
                    private var looping = false
                    override fun onAnimationEnd(animation: Animator) {
                        if (!looping) {
                            looping = true
                            setMinAndMaxFrame(WELCOME_LOOP_START_FRAME, WELCOME_LOOP_END_FRAME)
                            repeatCount = LottieDrawable.INFINITE
                            playAnimation()
                        }
                    }
                },
            )
        }
    }

    DisposableEffect(lottieView, applyColors) {
        val listener = com.airbnb.lottie.LottieOnCompositionLoadedListener {
            applyColors(lottieView)
        }
        lottieView.addLottieOnCompositionLoadedListener(listener)
        if (lottieView.composition != null) {
            applyColors(lottieView)
        }
        onDispose {
            lottieView.removeLottieOnCompositionLoadedListener(listener)
        }
    }

    BindLottieLifecycle(lottieView)

    AndroidView(
        factory = { lottieView },
        modifier = modifier.alpha(0.65f),
    )
}

private const val WELCOME_LOOP_START_FRAME = 300
private const val WELCOME_LOOP_END_FRAME = 840

@Composable
private fun ThemedLottieView(
    @RawRes resId: Int,
    loop: Boolean,
    scaleType: ImageView.ScaleType,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme

    val applyColors: (LottieAnimationView) -> Unit = remember(colorScheme) {
        { view ->
            bindM3LottieColor(view, ".primary", colorScheme.primary.toArgb())
            bindM3LottieColor(view, ".primaryFixedDim", colorScheme.primary.toArgb())
            bindM3LottieColor(view, ".primaryContainer", colorScheme.primaryContainer.toArgb())
            bindM3LottieColor(view, ".secondary", colorScheme.secondary.toArgb())
            bindM3LottieColor(view, ".secondaryContainer", colorScheme.secondaryContainer.toArgb())
            bindM3LottieColor(view, ".onSecondaryContainer", colorScheme.onSecondaryContainer.toArgb())
            bindM3LottieColor(view, ".tertiary", colorScheme.tertiary.toArgb())
            bindM3LottieColor(view, ".tertiaryFixed", colorScheme.tertiaryContainer.toArgb())
            bindM3LottieColor(view, ".outlineVariant", colorScheme.outlineVariant.toArgb())
            view.invalidate()
        }
    }

    val lottieView = remember(context, resId, loop) {
        LottieAnimationView(context).apply {
            this.scaleType = scaleType
            setAnimation(resId)
            repeatCount = if (loop) LottieDrawable.INFINITE else 0
        }
    }

    DisposableEffect(lottieView, applyColors) {
        val listener = com.airbnb.lottie.LottieOnCompositionLoadedListener {
            applyColors(lottieView)
        }
        lottieView.addLottieOnCompositionLoadedListener(listener)
        if (lottieView.composition != null) {
            applyColors(lottieView)
        }
        onDispose {
            lottieView.removeLottieOnCompositionLoadedListener(listener)
        }
    }

    BindLottieLifecycle(lottieView)

    AndroidView(
        factory = { lottieView },
        modifier = modifier,
    )
}

@Composable
private fun BindLottieLifecycle(lottieView: LottieAnimationView) {
    val lifecycleOwner = LocalLifecycleOwner.current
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
}

private fun bindM3LottieColor(view: LottieAnimationView, layerName: String, color: Int) {
    val path = KeyPath(layerName, "**")
    val callback = LottieValueCallback(color)
    view.addValueCallback(path, LottieProperty.COLOR, callback)
    view.addValueCallback(path, LottieProperty.STROKE_COLOR, callback)
}

private fun launchDefaultHomePicker(
    context: Context,
    launch: (Intent) -> Unit,
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val roleManager = context.getSystemService(RoleManager::class.java)
        if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_HOME) && !roleManager.isRoleHeld(RoleManager.ROLE_HOME)) {
            launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME))
            return
        }
    }
    val intent = Intent(Settings.ACTION_HOME_SETTINGS)
    if (context !is Activity) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
}

private fun isNotificationListenerEnabled(context: Context): Boolean {
    val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        ?: return false
    val cn = ComponentName(context, NotificationListener::class.java)
    return flat.contains(cn.flattenToString()) || flat.contains(cn.flattenToShortString())
}

private fun isAccessibilityServiceEnabled(context: Context): Boolean {
    val flat = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        ?: return false
    return flat.contains(context.packageName)
}

private fun isGestureNavigationEnabled(context: Context): Boolean = try {
    Settings.Secure.getInt(context.contentResolver, "navigation_mode", 0) == 2
} catch (_: Exception) {
    true
}

/**
 * Renders the full-color Lawnchair icon from the full-bleed raster asset
 * to avoid `AdaptiveIconDrawable` Compose crashes and OEM mask clipping.
 */
@Composable
internal fun LawnchairAppIcon(
    modifier: Modifier = Modifier,
) {
    Image(
        painter = painterResource(id = R.drawable.ic_launcher_home_comp),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier,
    )
}
