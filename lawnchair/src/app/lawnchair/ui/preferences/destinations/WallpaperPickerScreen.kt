package app.lawnchair.ui.preferences.destinations

import android.app.Activity
import android.app.WallpaperManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lawnchair.data.wallpaper.Wallpaper
import app.lawnchair.data.wallpaper.service.WallpaperService
import app.lawnchair.ui.preferences.components.WallpaperAccessPermissionDialog
import app.lawnchair.ui.preferences.components.layout.ClickableIcon
import app.lawnchair.ui.preferences.components.layout.PreferenceScaffold
import app.lawnchair.ui.util.bottomSheetHandler
import app.lawnchair.ui.util.isPlayStoreFlavor
import app.lawnchair.util.FileAccessManager
import app.lawnchair.util.FileAccessState
import app.lawnchair.util.OnPermissionRefreshEffect
import com.android.launcher3.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class SelectedMediaFolder(
    val folder: MediaFolder,
    val galleryApp: GalleryAppInfo,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WallpaperPickerScreen(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val sheetHandler = bottomSheetHandler

    val wallpaperService = remember { WallpaperService.INSTANCE.get(context) }
    val cachedWallpapers by wallpaperService.topWallpapers.collectAsStateWithLifecycle()

    val fileAccessManager = remember { FileAccessManager.getInstance(context) }
    val visualMediaAccessState by fileAccessManager.visualMediaAccessState.collectAsStateWithLifecycle()
    val allFilesAccessState by fileAccessManager.allFilesAccessState.collectAsStateWithLifecycle()

    val hasMediaAccess = visualMediaAccessState != FileAccessState.Denied ||
        allFilesAccessState != FileAccessState.Denied

    var showPermissionDialog by remember { mutableStateOf(false) }
    var hasPromptedPermission by remember { mutableStateOf(false) }
    var overflowExpanded by remember { mutableStateOf(false) }
    var selectedFolder by remember { mutableStateOf<SelectedMediaFolder?>(null) }
    var pendingPickPackage by remember { mutableStateOf<String?>(null) }

    var galleryApps by remember { mutableStateOf<List<GalleryAppInfo>>(emptyList()) }
    var mediaFolders by remember { mutableStateOf<List<MediaFolder>>(emptyList()) }
    var liveWallpapers by remember { mutableStateOf<List<LiveWallpaperItem>>(emptyList()) }
    var folderImages by remember { mutableStateOf<List<Uri>>(emptyList()) }

    val recentLabel = stringResource(R.string.wallpaper_picker_recent)
    val iconSizePx = remember(density) { with(density) { 28.dp.roundToPx() } }
    val liveThumbW = remember(density) { with(density) { 96.dp.roundToPx() } }
    val liveThumbH = remember(density) { with(density) { 152.dp.roundToPx() } }

    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data
            if (uri != null) {
                launchCropAndSetWallpaper(context, uri, pendingPickPackage)
            }
        }
        pendingPickPackage = null
    }

    BackHandler(enabled = selectedFolder != null) {
        selectedFolder = null
    }

    LaunchedEffect(Unit) {
        wallpaperService.ensureInitialized()
        val appsDeferred = async { loadGalleryApps(context, iconSizePx) }
        val liveDeferred = async { loadLiveWallpapers(context, liveThumbW, liveThumbH) }
        galleryApps = appsDeferred.await()
        liveWallpapers = liveDeferred.await()
        fileAccessManager.refresh()
        if (fileAccessManager.wallpaperAccessState.value != FileAccessState.Full &&
            !hasPromptedPermission &&
            !isPlayStoreFlavor()
        ) {
            hasPromptedPermission = true
            showPermissionDialog = true
        }
    }

    LaunchedEffect(hasMediaAccess, recentLabel) {
        mediaFolders = if (hasMediaAccess) {
            loadMediaFolders(context, recentLabel)
        } else {
            emptyList()
        }
    }

    LaunchedEffect(selectedFolder) {
        val current = selectedFolder
        folderImages = if (current != null) {
            loadFolderImages(context, current.folder.bucketId)
        } else {
            emptyList()
        }
    }

    OnPermissionRefreshEffect {
        fileAccessManager.refresh()
        wallpaperService.syncCurrentWallpaperInBackground()
    }

    if (showPermissionDialog) {
        WallpaperAccessPermissionDialog(
            onDismiss = { showPermissionDialog = false },
            onPermissionRequest = { fileAccessManager.refresh() },
        )
    }

    val topBarTitle = selectedFolder?.folder?.name ?: stringResource(R.string.wallpapers)

    PreferenceScaffold(
        backArrowVisible = true,
        label = topBarTitle,
        isExpandedScreen = false,
        modifier = modifier,
        actions = {
            if (selectedFolder == null) {
                Box {
                    ClickableIcon(
                        painter = painterResource(R.drawable.ic_symbol_more_vert),
                        onClick = { overflowExpanded = true },
                        contentDescription = stringResource(R.string.lawnchair_actions),
                    )
                    DropdownMenu(
                        expanded = overflowExpanded,
                        onDismissRequest = { overflowExpanded = false },
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.wallpaper_picker_clear_cache)) },
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_symbol_delete),
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                overflowExpanded = false
                                scope.launch {
                                    wallpaperService.clearAllWallpapers()
                                    clearThumbnailCache()
                                    Toast.makeText(
                                        context,
                                        R.string.wallpaper_picker_cache_cleared,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                        )
                    }
                }
            }
        },
    ) { contentPadding ->
        val activeFolder = selectedFolder
        if (activeFolder != null) {
            FolderImagesGrid(
                images = folderImages,
                contentPadding = contentPadding,
                onImageClick = { uri ->
                    launchCropAndSetWallpaper(context, uri, activeFolder.galleryApp.packageName)
                },
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = contentPadding.calculateTopPadding() + 8.dp,
                    bottom = contentPadding.calculateBottomPadding() + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 1. Featured (Lawnchair cached wallpapers)
                if (cachedWallpapers.isNotEmpty()) {
                    item(key = "featured", contentType = "featured") {
                        FeaturedSectionCard(
                            wallpapers = cachedWallpapers,
                            onWallpaperClick = { wallpaper ->
                                sheetHandler.show {
                                    ApplyWallpaperBottomSheet(
                                        onApply = { flags ->
                                            sheetHandler.hide()
                                            scope.launch {
                                                val ok = applyCachedWallpaper(
                                                    context = context,
                                                    wallpaper = wallpaper,
                                                    flags = flags,
                                                    wallpaperService = wallpaperService,
                                                )
                                                Toast.makeText(
                                                    context,
                                                    if (ok) {
                                                        R.string.wallpaper_picker_applied
                                                    } else {
                                                        R.string.wallpaper_picker_apply_failed
                                                    },
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                        },
                                    )
                                }
                            },
                        )
                    }
                }

                // 2. Gallery app(s) with 2x2 folder previews
                items(
                    items = galleryApps,
                    key = { app -> "gallery_${app.packageName ?: "default"}" },
                    contentType = { "gallery" },
                ) { galleryApp ->
                    GalleryAppSectionCard(
                        galleryApp = galleryApp,
                        folders = mediaFolders,
                        hasMediaAccess = hasMediaAccess,
                        onRequestPermission = {
                            fileAccessManager.refresh()
                            val stillMissingMedia = fileAccessManager.visualMediaAccessState.value == FileAccessState.Denied &&
                                fileAccessManager.allFilesAccessState.value == FileAccessState.Denied
                            if (stillMissingMedia) {
                                showPermissionDialog = true
                            }
                        },
                        onHeaderClick = {
                            pendingPickPackage = galleryApp.packageName
                            val pickIntent = createGalleryPickIntent(context, galleryApp.packageName)
                            runCatching { galleryPickerLauncher.launch(pickIntent) }
                        },
                        onFolderClick = { folder ->
                            selectedFolder = SelectedMediaFolder(folder, galleryApp)
                        },
                    )
                }

                // 3. Live wallpapers (built-in picker for every phone)
                if (liveWallpapers.isNotEmpty()) {
                    item(key = "live_wallpapers", contentType = "live") {
                        LiveWallpapersSectionCard(
                            items = liveWallpapers,
                            onHeaderClick = { launchLiveWallpaperChooser(context) },
                            onItemClick = { item ->
                                launchLiveWallpaperPreview(context, item.componentName)
                            },
                        )
                    }
                }

                // 4. Bottom pill button: "Get more wallpapers"
                item(key = "get_more_wallpapers", contentType = "more_btn") {
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = { launchMoreWallpapersChooser(context) },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_wallpaper),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.wallpaper_picker_get_more),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FeaturedSectionCard(
    wallpapers: List<Wallpaper>,
    onWallpaperClick: (Wallpaper) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(modifier = Modifier.padding(vertical = 16.dp)) {
            Text(
                text = stringResource(R.string.wallpaper_picker_featured),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 18.dp),
            )
            Spacer(modifier = Modifier.height(12.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(
                    items = wallpapers.take(4),
                    key = { _, item -> item.id },
                    contentType = { _, _ -> "featured_tile" },
                ) { index, wallpaper ->
                    FeaturedWallpaperTile(
                        wallpaper = wallpaper,
                        index = index,
                        isSelected = index == 0,
                        onClick = { onWallpaperClick(wallpaper) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FeaturedWallpaperTile(
    wallpaper: Wallpaper,
    index: Int,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val reqWidth = remember(density) { with(density) { 92.dp.roundToPx() } }
    val reqHeight = remember(density) { with(density) { 160.dp.roundToPx() } }
    val cacheKey = remember(wallpaper.imagePath, reqWidth, reqHeight) {
        fileThumbnailCacheKey(wallpaper.imagePath, reqWidth, reqHeight)
    }
    val initial = remember(cacheKey) { getCachedImageBitmap(cacheKey) }
    val bitmap by produceState<ImageBitmap?>(initialValue = initial, cacheKey) {
        if (value == null) {
            value = decodeFileThumbnailCached(wallpaper.imagePath, reqWidth, reqHeight)
        }
    }

    val shape = RoundedCornerShape(20.dp)
    val tileDescription = stringResource(id = R.string.a11y_wallpaper_item, index + 1)
    Box(
        modifier = modifier
            .width(92.dp)
            .height(160.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(
                if (isSelected) {
                    Modifier.border(
                        BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                        shape,
                    )
                } else {
                    Modifier
                },
            )
            .selectable(
                selected = isSelected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics {
                contentDescription = tileDescription
            },
        contentAlignment = Alignment.Center,
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shadowElevation = 2.dp,
                    modifier = Modifier.size(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_symbol_check),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GalleryAppSectionCard(
    galleryApp: GalleryAppInfo,
    folders: List<MediaFolder>,
    hasMediaAccess: Boolean,
    onRequestPermission: () -> Unit,
    onHeaderClick: () -> Unit,
    onFolderClick: (MediaFolder) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(modifier = Modifier.padding(vertical = 14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onHeaderClick)
                    .padding(horizontal = 18.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (galleryApp.icon != null) {
                    Image(
                        bitmap = galleryApp.icon,
                        contentDescription = null,
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_symbol_photo_library),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Text(
                    text = galleryApp.label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    painter = painterResource(R.drawable.ic_symbol_chevron_right),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (!hasMediaAccess) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.wallpaper_picker_permission_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(
                        onClick = onRequestPermission,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(stringResource(R.string.grant_requested_permissions))
                    }
                }
            } else if (folders.isEmpty()) {
                Text(
                    text = stringResource(R.string.wallpaper_picker_empty_folder),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 18.dp),
                )
            } else {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(
                        items = folders,
                        key = { it.bucketId },
                        contentType = { "folder_collage" },
                    ) { folder ->
                        FolderCollageItem(
                            folder = folder,
                            onClick = { onFolderClick(folder) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderCollageItem(
    folder: MediaFolder,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val thumbPx = remember(density) { with(density) { 48.dp.roundToPx() } }

    Column(
        modifier = modifier
            .width(96.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            modifier = Modifier.size(96.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CollageMiniTile(
                        uri = folder.previewUris.getOrNull(0),
                        thumbPx = thumbPx,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize(),
                    )
                    CollageMiniTile(
                        uri = folder.previewUris.getOrNull(1),
                        thumbPx = thumbPx,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize(),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CollageMiniTile(
                        uri = folder.previewUris.getOrNull(2),
                        thumbPx = thumbPx,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize(),
                    )
                    CollageMiniTile(
                        uri = folder.previewUris.getOrNull(3),
                        thumbPx = thumbPx,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize(),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = folder.name,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
        )
    }
}

@Composable
private fun CollageMiniTile(
    uri: Uri?,
    thumbPx: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val cacheKey = remember(uri, thumbPx) {
        uri?.let { mediaThumbnailCacheKey(it, thumbPx, thumbPx) }
    }
    val initial = remember(cacheKey) { cacheKey?.let { getCachedImageBitmap(it) } }
    val bitmap by produceState<ImageBitmap?>(initialValue = initial, cacheKey) {
        if (value == null && uri != null) {
            value = decodeMediaThumbnailCached(context, uri, thumbPx, thumbPx)
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun LiveWallpapersSectionCard(
    items: List<LiveWallpaperItem>,
    onHeaderClick: () -> Unit,
    onItemClick: (LiveWallpaperItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(modifier = Modifier.padding(vertical = 14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onHeaderClick)
                    .padding(horizontal = 18.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.wallpaper_picker_live),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    painter = painterResource(R.drawable.ic_symbol_chevron_right),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(
                    items = items,
                    key = { it.componentName.flattenToShortString() },
                    contentType = { "live_tile" },
                ) { item ->
                    Column(
                        modifier = Modifier
                            .width(96.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { onItemClick(item) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(96.dp)
                                .height(152.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        ) {
                            if (item.thumbnail != null) {
                                Image(
                                    bitmap = item.thumbnail,
                                    contentDescription = item.label,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.55f),
                                contentColor = Color.White,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.wallpaper_picker_live_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderImagesGrid(
    images: List<Uri>,
    contentPadding: PaddingValues,
    onImageClick: (Uri) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val thumbW = remember(density) { with(density) { 120.dp.roundToPx() } }
    val thumbH = remember(density) { with(density) { 210.dp.roundToPx() } }

    if (images.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(contentPadding),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.wallpaper_picker_empty_folder),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        gridItemsIndexed(
            items = images,
            key = { _, uri -> uri.toString() },
            contentType = { _, _ -> "folder_image" },
        ) { index, uri ->
            val cacheKey = remember(uri, thumbW, thumbH) {
                mediaThumbnailCacheKey(uri, thumbW, thumbH)
            }
            val initial = remember(cacheKey) { getCachedImageBitmap(cacheKey) }
            val bitmap by produceState<ImageBitmap?>(initialValue = initial, cacheKey) {
                if (value == null) {
                    value = decodeMediaThumbnailCached(context, uri, thumbW, thumbH)
                }
            }
            val itemDescription = stringResource(id = R.string.a11y_wallpaper_item, index + 1)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(9f / 16f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(role = Role.Button) { onImageClick(uri) }
                    .semantics { contentDescription = itemDescription },
            ) {
                val loaded = bitmap
                if (loaded != null) {
                    Image(
                        bitmap = loaded,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ApplyWallpaperBottomSheet(
    onApply: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = listOf(
        Triple(
            stringResource(R.string.wallpaper_picker_apply_home),
            R.drawable.ic_home_screen,
            WallpaperManager.FLAG_SYSTEM,
        ),
        Triple(
            stringResource(R.string.wallpaper_picker_apply_lock),
            R.drawable.ic_lock,
            WallpaperManager.FLAG_LOCK,
        ),
        Triple(
            stringResource(R.string.wallpaper_picker_apply_both),
            R.drawable.ic_symbol_smartphone,
            WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK,
        ),
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
    ) {
        Text(
            text = stringResource(R.string.wallpaper_picker_apply_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .padding(horizontal = 8.dp, vertical = 12.dp)
                .semantics { heading() },
        )
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            options.forEachIndexed { index, (label, iconRes, flags) ->
                ApplyTargetRow(
                    label = label,
                    iconRes = iconRes,
                    index = index,
                    count = options.size,
                    onClick = { onApply(flags) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ApplyTargetRow(
    label: String,
    @DrawableRes iconRes: Int,
    index: Int,
    count: Int,
    onClick: () -> Unit,
) {
    val shape = ListItemDefaults.segmentedShapes(index = index, count = count).shape
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick),
    ) {
        ListItem(
            headlineContent = { Text(label) },
            leadingContent = {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}

private suspend fun applyCachedWallpaper(
    context: android.content.Context,
    wallpaper: Wallpaper,
    flags: Int,
    wallpaperService: WallpaperService,
): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val bitmap = BitmapFactory.decodeFile(wallpaper.imagePath) ?: return@runCatching false
        WallpaperManager.getInstance(context).setBitmap(bitmap, null, true, flags)
        if ((flags and WallpaperManager.FLAG_SYSTEM) != 0) {
            wallpaperService.updateWallpaperRank(wallpaper)
        }
        true
    }.getOrDefault(false)
}
