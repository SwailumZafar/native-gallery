@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
@file:Suppress("SuspiciousIndentation")

package com.example.nativegallery.ui

import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.MotionDurationScale

import android.app.Activity
import kotlinx.coroutines.flow.distinctUntilChanged
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.nativegallery.ui.components.DisplayedBitmapCache
import com.example.nativegallery.data.VideoPresentationGeometry
import android.app.KeyguardManager
import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.database.ContentObserver
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import com.example.nativegallery.data.ViewerTransitionStyle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MotionPhotosOn
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Security
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Swipe
import androidx.compose.material.icons.filled.Palette
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import com.example.nativegallery.data.GalleryPalette
import com.example.nativegallery.ui.theme.galleryColorScheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.example.nativegallery.data.BackgroundScanReadinessHelper
import com.example.nativegallery.data.DocumentPhotoRepository
import com.example.nativegallery.data.FavoritesRepository
import com.example.nativegallery.R
import com.example.nativegallery.data.FolderTransitionStyle
import com.example.nativegallery.data.GalleryPrivacyFilter
import com.example.nativegallery.data.GalleryGridDensity
import com.example.nativegallery.data.GallerySettings
import com.example.nativegallery.data.GalleryLaunchDestination
import com.example.nativegallery.data.GalleryTileShape
import com.example.nativegallery.ui.components.GalleryTileShapes
import com.example.nativegallery.ui.components.clipGalleryTile
import com.example.nativegallery.ui.components.galleryTilePreview
import com.example.nativegallery.ui.components.galleryTransitionTileShape
import com.example.nativegallery.ui.components.LocalShowVideoDurations
import com.example.nativegallery.data.GalleryThemeMode
import com.example.nativegallery.data.GallerySnapshot
import com.example.nativegallery.data.HiddenAlbumsRepository
import com.example.nativegallery.data.HiddenMediaRepository
import com.example.nativegallery.data.HiddenSecurityRepository
import com.example.nativegallery.data.LockedMediaOperations
import com.example.nativegallery.data.LockedMediaOriginalRemovalResult
import com.example.nativegallery.data.LockedMediaVaultPolicy
import com.example.nativegallery.data.LockedMediaVaultProvider
import com.example.nativegallery.data.LockedMediaVaultRepository
import com.example.nativegallery.data.LockedMediaVaultSnapshot
import com.example.nativegallery.data.MediaKind
import com.example.nativegallery.data.MediaManagementAccessRepository
import com.example.nativegallery.data.MediaManagementAccessState
import com.example.nativegallery.data.MediaManagementAccessStatus
import com.example.nativegallery.data.MediaPermissions
import com.example.nativegallery.data.PhotoEditorRepository
import com.example.nativegallery.data.RecentlyDeletedRepository
import com.example.nativegallery.data.MediaStoreGalleryRepository
import com.example.nativegallery.data.MediaStoreWriteRepository
import com.example.nativegallery.data.UnifiedMediaIndexCoordinator
import com.example.nativegallery.data.UnifiedScanProgress
import com.example.nativegallery.model.Album
import com.example.nativegallery.model.AlbumLayoutMode
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.RecentlyDeletedMedia
import com.example.nativegallery.ui.components.GalleryImage
import com.example.nativegallery.ui.components.GalleryMotion
import com.example.nativegallery.ui.components.GalleryScreenHeader
import com.example.nativegallery.ui.components.ImageLoadQuality
import com.example.nativegallery.ui.components.MediaAccessNotice
import com.example.nativegallery.ui.components.MediaThumbnail
import com.example.nativegallery.ui.components.ThumbnailMemoryCache
import com.example.nativegallery.ui.components.prefetchMediaThumbnails
import com.example.nativegallery.ui.components.loadVideoDurationMillis
import com.example.nativegallery.ui.components.MotionSpecs
import com.example.nativegallery.ui.components.solarTactile
import com.example.nativegallery.ui.components.bouncyClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt


private data class ViewerSessionSnapshot(
    val mediaItem: MediaItem,
    val mediaItems: List<MediaItem>,
    val sharedElementKey: Any?,
    val sharedElementKeyPrefix: String?,
    val actionMode: ViewerActionMode,
    val returnFallbackBounds: Rect,
    val sourceMediaId: String?,
    val sourceMediaIds: List<String>,
    val sourceBounds: Rect,
    val sourceGridColumns: Int
)

internal enum class AlbumTransitionMode {
    Opening,
    Closing
}

internal data class AlbumTransitionSpec(
    val key: Int,
    val album: Album,
    val tileBounds: Rect,
    val sourceCornerRadiusDp: Float,
    val mode: AlbumTransitionMode,
    val sortMode: AlbumDetailSortMode = AlbumDetailSortMode.Newest,
    val firstVisibleRow: Int = 0,
    val firstVisibleRowOffset: Int = 0,
    val source: AlbumTransitionSource<GraphicsLayer>? = null,
    val previewBitmap: Bitmap? = null,
    val classicAnimation: Boolean = false,
    val centerCover: Boolean = false,
    val motion: AlbumTransitionMotion = AlbumTransitionMotion(opening = mode == AlbumTransitionMode.Opening,
        classic = classicAnimation)
)

private const val FavoritesAlbumId = "favorites"
private const val AlbumOpeningWarmRowCount = 6
internal fun albumOpeningWarmItemCount(columns: Int, width: Float, height: Float): Int {
    val safeColumns = columns.coerceIn(1, 10)
    val rows = if (width > 0f && height > 0f) {
        kotlin.math.ceil(height / (width / safeColumns)).toInt().coerceAtLeast(AlbumOpeningWarmRowCount)
    } else AlbumOpeningWarmRowCount
    return (safeColumns * rows).coerceAtMost(48)
}
private const val InitialPresentationThumbnailCount = 6
private const val InitialPresentationPrefetchCount = 12

private data class MediaOpenTransitionSpec(
    val key: Int,
    val mediaItem: MediaItem,
    val transitionMediaItem: MediaItem,
    val mediaItems: List<MediaItem>,
    val tileBounds: Rect,
    val sharedElementKey: Any?,
    val sharedElementKeyPrefix: String?,
    val actionMode: ViewerActionMode,
    val previewBitmap: Bitmap? = null
)

internal enum class MediaStoreWriteMode {
    Trash,
    RestoreFromTrash,
    DeleteForever,
    DeleteLockedOriginals,
    MoveToAlbum
}

internal fun shouldApplyOptimisticMediaRemoval(hasMediaManagementAccess: Boolean, mode: MediaStoreWriteMode): Boolean {
    return hasMediaManagementAccess && (mode == MediaStoreWriteMode.Trash || mode == MediaStoreWriteMode.DeleteForever)
}

internal data class PendingMediaStoreWriteAction(
    val mode: MediaStoreWriteMode,
    val mediaItems: List<MediaItem>,
    val viewerDirection: Int = 1,
    val fromViewer: Boolean = false,
    val fromReview: Boolean = false,
    val uiRemovalApplied: Boolean = false,
    val viewerIndexBeforeRemoval: Int = -1,
    val selectedMediaIdsBeforeRemoval: Set<String> = emptySet(),
    val targetAlbumName: String? = null,
    val targetAlbumRelativePath: String? = null,
    val returnToAlbumsAfterMove: Boolean = false
)

private sealed interface PendingDeleteConfirmation {
    val mediaItems: List<MediaItem>

    data class MediaStore(val action: PendingMediaStoreWriteAction) : PendingDeleteConfirmation {
        override val mediaItems: List<MediaItem> = action.mediaItems
    }

    data class Locked(
        override val mediaItems: List<MediaItem>,
        val viewerDirection: Int? = null
    ) : PendingDeleteConfirmation

    data class VaultForever(
        override val mediaItems: List<MediaItem>,
        val viewerDirection: Int? = null
    ) : PendingDeleteConfirmation
}

private data class PendingLockConfirmation(
    val mediaItems: List<MediaItem>,
    val viewerMediaId: String? = null,
    val viewerDirection: Int = 1
)
private data class PendingLockedRestoreConfirmation(
    val mediaItems: List<MediaItem>,
    val viewerDirection: Int? = null
)

private data class MediaCloseTransitionSpec(
    val key: Int,
    val mediaItem: MediaItem,
    val tileBounds: Rect,
    val startOffset: Offset,
    val startScale: Float,
    val startBackdropAlpha: Float,
    val startRotationZ: Float = 0f,
    val startRotationX: Float = 0f,
    val previewBitmap: Bitmap? = null,
    val targetBitmap: Bitmap? = null
)

@OptIn(ExperimentalSharedTransitionApi::class)
private val GalleryMediaBoundsTransform = BoundsTransform { _, _ ->
    tween(durationMillis = GalleryMotion.SharedBoundsMillis, easing = FastOutSlowInEasing)
}

// Keep transition state initialization out of the large composable. Inlining many
// adjacent remember blocks here can make D8 reuse the composer's live register.
private class ViewerPresentationState(retained: RetainedViewerSession?) {
    val mediaItem = mutableStateOf(retained?.mediaItem)
    val mediaItems = mutableStateOf(retained?.mediaItems.orEmpty())
    val visible = mutableStateOf(retained != null)
    val sharedElementKey = mutableStateOf<Any?>(null)
    val sharedElementKeyPrefix = mutableStateOf<String?>(null)
    val actionMode = mutableStateOf(retained?.actionMode ?: ViewerActionMode.Normal)
    val returnFallbackBounds = mutableStateOf(Rect.Zero)
    val sourceMediaId = mutableStateOf<String?>(null)
    val sourceMediaIds = mutableStateOf(retained?.mediaItems?.map { it.id }.orEmpty())
    val sourceBounds = mutableStateOf(Rect.Zero)
    val sourceGridColumns = mutableIntStateOf(4)
    val openTransition = mutableStateOf<MediaOpenTransitionSpec?>(null)
    val pendingOpenKey = mutableStateOf<Int?>(null)
    val openingPreview = mutableStateOf<Bitmap?>(null)
    val openingPreviewId = mutableStateOf<String?>(null)
    val openTransitionKey = mutableIntStateOf(0)
    val closeTransition = mutableStateOf<MediaCloseTransitionSpec?>(null)
    val closeTransitionKey = mutableIntStateOf(0)
    val closeInProgress = mutableStateOf(false)
    val revealMediaId = mutableStateOf<String?>(null)
}

@Composable
fun GalleryApp(
    settings: GallerySettings,
    useLaunchDestination: Boolean = false,
    launchIntroVisible: Boolean = false,
    onInitialPresentationReady: (Boolean) -> Unit = {},
    onSettingsChange: (GallerySettings) -> Unit
) {
    val context = LocalContext.current
    val initialMediaAccess = remember(context) { MediaPermissions.currentAccess(context) }
    val permissionPrompt = rememberSaveable {
        mutableStateOf(!MediaPermissions.shouldRequestOnLaunch(context))
    }
    // Keep startup factories and saveable state in a small scope. In the large
    // content method D8 reused a live register across the saveable-state lookup.
    val mediaViewModel = viewModel(GalleryMediaViewModel::class,
        factory = remember(context, initialMediaAccess) {
            GalleryMediaViewModelFactory(MediaStoreGalleryRepository(context), initialMediaAccess, launchIntroVisible)
        }
    )
    DisposableEffect(mediaViewModel, launchIntroVisible) {
        if (!launchIntroVisible) mediaViewModel.finishLaunchIntro()
        // Release a retained view model even if rotation interrupts the intro.
        onDispose { mediaViewModel.finishLaunchIntro() }
    }
    val navigationViewModel = viewModel(GalleryNavigationViewModel::class,
        factory = remember(context, useLaunchDestination, settings.launchDestination) {
            GalleryNavigationViewModelFactory(
                GalleryNavigationRepository(context),
                settings.launchDestination.toGalleryLocation().takeIf { useLaunchDestination }
            )
        }
    )
    GalleryTileShapes(settings.albumTileShape, settings.mediaTileShape) {
        CompositionLocalProvider(LocalShowVideoDurations provides settings.showVideoDurations) {
            GalleryContent(settings, launchIntroVisible, onInitialPresentationReady, onSettingsChange,
                initialMediaAccess.hasAccess, permissionPrompt, mediaViewModel, navigationViewModel)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalSharedTransitionApi::class)
@Composable
private fun GalleryContent(
    settings: GallerySettings,
    launchIntroVisible: Boolean,
    onInitialPresentationReady: (Boolean) -> Unit,
    onSettingsChange: (GallerySettings) -> Unit,
    hadInitialMediaAccess: Boolean,
    permissionPrompt: androidx.compose.runtime.MutableState<Boolean>,
    mediaViewModel: GalleryMediaViewModel,
    navigationViewModel: GalleryNavigationViewModel
) {
    val context = LocalContext.current
    var initialPermissionPromptHandled by permissionPrompt
    val hapticFeedback = LocalHapticFeedback.current
    val separatingFoldBounds = rememberSeparatingFoldBounds(context)
    val viewerConfiguration = LocalConfiguration.current
    val viewerDensity = LocalDensity.current
    val viewerPhotoDecodeSize = remember(
        viewerConfiguration.screenWidthDp,
        viewerConfiguration.screenHeightDp,
        viewerDensity.density
    ) {
        (max(viewerConfiguration.screenWidthDp, viewerConfiguration.screenHeightDp) * viewerDensity.density)
            .roundToInt()
            .coerceIn(1440, 3072)
    }
    val mediaStoreWriteRepository = remember(context) { MediaStoreWriteRepository(context) }
    val prefetchScope = rememberCoroutineScope()
    var albumPrefetch by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val mediaUiState by mediaViewModel.uiState.collectAsStateWithLifecycle()
    var albumTransition by remember { mutableStateOf<AlbumTransitionSpec?>(null) }
    val liveNavigation = navigationViewModel.uiState.collectAsStateWithLifecycle()
    val navigationUiState by remember(liveNavigation) {
        derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) {
            val location = liveNavigation.value
            if (location.selectedAlbumId == null || location.destination != GalleryDestination.Main) location
            else location.duringAlbumReturn(albumTransition?.takeIf { it.mode == AlbumTransitionMode.Closing }?.album?.id)
        }
    }
    val viewerSessionViewModel = viewModel(GalleryViewerSessionViewModel::class)
    val retainedViewerSession = remember(viewerSessionViewModel) { viewerSessionViewModel.session }
    val selectedTab = navigationUiState.selectedTab
    val destination = navigationUiState.destination
    // Album visits already drive the bar from the cover. Only secondary pages
    // need a second delayed show after the slide completes.
    val inLibrary = destination == GalleryDestination.Main || destination == GalleryDestination.AlbumDetail
    var mainNavigationChromeReady by remember { mutableStateOf(inLibrary) }
    LaunchedEffect(inLibrary) {
        if (inLibrary) {
            delay(GalleryMotion.SecondaryCloseMillis.toLong())
            mainNavigationChromeReady = true
        } else {
            mainNavigationChromeReady = false
        }
    }
    val selectedAlbumId = navigationUiState.selectedAlbumId
    val hiddenRepository = remember(context) { HiddenAlbumsRepository(context) }
    val hiddenMediaRepository = remember(context) { HiddenMediaRepository(context) }
    val favoritesRepository = remember(context) { FavoritesRepository(context) }
    val recentlyDeletedRepository = remember(context) { RecentlyDeletedRepository(context) }
    val hiddenSecurityRepository = remember(context) { HiddenSecurityRepository(context) }
    val lockedSecurityViewModel = viewModel(LockedMediaSecurityViewModel::class,
        factory = remember(hiddenSecurityRepository) {
            LockedMediaSecurityViewModelFactory(hiddenSecurityRepository)
        }
    )
    val lockedSecurityUiState by lockedSecurityViewModel.uiState.collectAsStateWithLifecycle()
    val hiddenVaultUnlocked = lockedSecurityUiState.isUnlocked
    val hasHiddenPin = lockedSecurityUiState.hasPin
    val hiddenAuthMessage = lockedSecurityUiState.authMessage
    var vaultSecurityVisible by remember { mutableStateOf(false) }
    var decoyMediaIds by remember { mutableStateOf(hiddenSecurityRepository.decoyMediaIds()) }
    LaunchedEffect(lockedSecurityUiState.hasDecoyPin) { decoyMediaIds = hiddenSecurityRepository.decoyMediaIds() }
    val smartAlbumRepository = remember(context) { com.example.nativegallery.data.SmartAlbumRepository(context) }
    var smartAlbumRules by remember { mutableStateOf(smartAlbumRepository.load()) }
    var createSmartAlbumVisible by remember { mutableStateOf(false) }
    val deviceRecoveryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) lockedSecurityViewModel.recoverWithDeviceCredential()
    }
    val lockedVaultRepository = remember(context) { LockedMediaVaultRepository(context) }
    val lockedMediaOperations = remember(lockedVaultRepository, hiddenMediaRepository) {
        LockedMediaOperations(lockedVaultRepository, hiddenMediaRepository)
    }
    val mediaManagementAccessRepository = remember(context) {
        MediaManagementAccessRepository(context)
    }
    var mediaManagementAccessStatus by remember {
        mutableStateOf(mediaManagementAccessRepository.status())
    }
    val documentPhotoRepository = remember(context) { DocumentPhotoRepository(context) }
    val documentPhotosViewModel = viewModel(DocumentPhotosViewModel::class,
        factory = remember(documentPhotoRepository) {
            DocumentPhotosViewModelFactory(documentPhotoRepository)
        }
    )
    val documentPhotosUiState by documentPhotosViewModel.uiState.collectAsStateWithLifecycle()
    val photoEditorRepository = remember(context) { PhotoEditorRepository(context) }
    val hiddenStates = remember(hiddenRepository) {
        mutableStateMapOf<String, Boolean>().apply {
            hiddenRepository.initialHiddenAlbumIds().forEach { put(it, true) }
        }
    }
    var hiddenMediaIds by remember { mutableStateOf(hiddenMediaRepository.initialHiddenMediaIds()) }
    var pendingLockedMediaIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    var hiddenBiometricCancellation by remember { mutableStateOf<CancellationSignal?>(null) }

    val latestDestination by rememberUpdatedState(destination)


    var biometricAvailable by remember(context) { mutableStateOf(context.supportsBiometricPrompt()) }
    var favoriteMediaIds by remember { mutableStateOf(favoritesRepository.initialFavoriteIds()) }
    var recentlyDeletedMedia by remember { mutableStateOf(recentlyDeletedRepository.initialDeletedMedia()) }
    var optimisticRemovedMediaIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var permanentlyDeletedMediaIds by remember { mutableStateOf(recentlyDeletedRepository.initialPermanentlyDeletedMediaIds()) }
    val albumTileBounds = remember { mutableMapOf<String, Rect>() }
    val mediaTileBounds = remember { mutableMapOf<String, Rect>() }
    val mediaGridViewports = remember { mutableMapOf<GalleryDestination, Rect>() }
    val albumDetailGridModes = remember { mutableStateMapOf<String, AlbumDetailGridMode>() }
    val albumDetailSortModes = remember { mutableStateMapOf<String, AlbumDetailSortMode>() }
    val defaultAlbumGridMode = remember(settings.gridDensity) { settings.gridDensity.defaultAlbumGridMode() }
    val launchAdaptivePolicy = remember(
        viewerConfiguration.screenWidthDp,
        viewerConfiguration.screenHeightDp
    ) {
        galleryAdaptivePolicy(
            widthDp = viewerConfiguration.screenWidthDp.toFloat(),
            heightDp = viewerConfiguration.screenHeightDp.toFloat()
        )
    }

    var editorViewerSession by remember { mutableStateOf<ViewerSessionSnapshot?>(null) }
    val albumLayoutMode = settings.albumLayoutMode
    var gallerySearchQuery by rememberSaveable { mutableStateOf("") }
    var vaultRefreshKey by remember { mutableIntStateOf(0) }
    var pendingMediaStoreWriteAction by viewerSessionViewModel.pendingMediaStoreWriteActionState
    var pendingLockConfirmation by remember { mutableStateOf<PendingLockConfirmation?>(null) }
    var pendingDeleteConfirmation by remember { mutableStateOf<PendingDeleteConfirmation?>(null) }
    var pendingLockedRestoreConfirmation by remember { mutableStateOf<PendingLockedRestoreConfirmation?>(null) }
    var pendingTrashViewerRestore by remember { mutableStateOf<Pair<MediaItem, Int>?>(null) }
    var showSettingsDialog by rememberSaveable { mutableStateOf(false) }
    var settingsStart by rememberSaveable { mutableStateOf(SettingsPage.Home) }
    var privateSharingVisible by rememberSaveable { mutableStateOf(false) }
    var privateSharingIds by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var privateSharingSession by rememberSaveable { mutableStateOf("") }
    var comparisonPair by remember { mutableStateOf<Pair<MediaItem, MediaItem>?>(null) }
    var collageVisible by rememberSaveable { mutableStateOf(false) }
    var collageInitialIds by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var pendingShareItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var showMediaManagementExplanation by rememberSaveable { mutableStateOf(false) }
    var selectedMediaIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingMoveMediaItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var pendingAlbumName by rememberSaveable { mutableStateOf<String?>(null) }
    var albumCreationSelectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var editingMediaItem by remember { mutableStateOf<MediaItem?>(null) }
    var editorEntryBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val mediaAccess = mediaUiState.mediaAccess
    val mediaStoreSnapshot = mediaUiState.snapshot
    val mediaStoreDeletedItems = mediaUiState.trashedMedia
    var reviewTrashReceipt by remember { mutableStateOf(emptySet<String>()) }
    var reviewTrashInFlight by remember { mutableStateOf(false) }
    val viewerPresentation = remember { ViewerPresentationState(retainedViewerSession) }
    var viewerMediaItem by viewerPresentation.mediaItem
    var viewerMediaItems by viewerPresentation.mediaItems
    var viewerVisible by viewerPresentation.visible
    var viewerSharedElementKey by viewerPresentation.sharedElementKey
    var viewerSharedElementKeyPrefix by viewerPresentation.sharedElementKeyPrefix
    var viewerActionMode by viewerPresentation.actionMode
    var viewerReturnFallbackBounds by viewerPresentation.returnFallbackBounds
    var viewerSourceMediaId by viewerPresentation.sourceMediaId
    var viewerSourceMediaIds by viewerPresentation.sourceMediaIds
    var viewerSourceBounds by viewerPresentation.sourceBounds
    var viewerSourceGridColumns by viewerPresentation.sourceGridColumns
    val albumTransitionSources = remember { AlbumTransitionSources<GraphicsLayer>() }
    var albumClosePreparing by remember { mutableStateOf(false) }
    var albumTransitionKey by remember { mutableIntStateOf(0) }
    var albumTransitionCommittedKey by remember { mutableIntStateOf(-1) }
    var albumTransitionAwaitingDestinationKey by remember { mutableIntStateOf(-1) }
    val activeTransitionAlbumIdState = remember {
        derivedStateOf {
            albumTransition
                ?.takeIf {
                    it.mode == AlbumTransitionMode.Closing ||
                        (
                            it.mode == AlbumTransitionMode.Opening &&
                                albumTransitionCommittedKey == it.key
                        )
                }
                ?.album?.id
        }
    }
    var mediaOpenTransition by viewerPresentation.openTransition
    val videoPlayers = viewModel(com.example.nativegallery.player.GalleryVideoPlayerStore::class)
    var pendingMediaOpenKey by viewerPresentation.pendingOpenKey
    var viewerOpeningPreview by viewerPresentation.openingPreview
    var viewerOpeningPreviewId by viewerPresentation.openingPreviewId
    var mediaOpenTransitionKey by viewerPresentation.openTransitionKey
    var mediaCloseTransition by viewerPresentation.closeTransition
    var mediaCloseTransitionKey by viewerPresentation.closeTransitionKey
    var viewerCloseInProgress by viewerPresentation.closeInProgress
    var viewerRevealMediaId by viewerPresentation.revealMediaId
    var transitionRootBoundsInWindow by remember { mutableStateOf(Rect.Zero) }
    var lockedTransitionHeld by remember { mutableStateOf(destination == GalleryDestination.LockedMedia) }
    var overlayTransitionRunning by remember { mutableStateOf(false) }

    SideEffect {
        viewerSessionViewModel.retain(
            visible = viewerVisible && destination != GalleryDestination.LockedMedia && viewerActionMode != ViewerActionMode.Locked,
            mediaItem = viewerMediaItem,
            mediaItems = viewerMediaItems,
            actionMode = viewerActionMode
        )
    }
    val mainPagerState = rememberPagerState(
        initialPage = selectedTab.pageIndex(),
        pageCount = { 3 }
    )
    val photosListState = rememberLazyListState()
    val albumsListState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val albumDetailListState = rememberLazyListState()
    val gridScrolling = remember {
        derivedStateOf {
            photosListState.isScrollInProgress || albumsListState.isScrollInProgress ||
                albumDetailListState.isScrollInProgress || mainPagerState.isScrollInProgress ||
                // Read snapshot state here. Capturing the computed Boolean from the
                // first composition kept detail uploads enabled during later motion.
                albumTransition != null || albumClosePreparing || pendingMediaOpenKey != null ||
                mediaOpenTransition != null || mediaCloseTransition != null || viewerVisible
        }
    }
    val analysisLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val analysisLifecycleState by analysisLifecycle.currentStateFlow.collectAsStateWithLifecycle()
    LaunchedEffect(analysisLifecycleState) {
        if (analysisLifecycleState.isAtLeast(Lifecycle.State.RESUMED)) biometricAvailable = context.supportsBiometricPrompt()
    }
    LaunchedEffect(viewerVisible, destination, selectedTab, analysisLifecycleState, mainPagerState, launchIntroVisible) {
        snapshotFlow {
            val moving = albumTransition != null || albumClosePreparing ||
                pendingMediaOpenKey != null || mediaOpenTransition != null ||
                mediaCloseTransition != null || mainPagerState.isScrollInProgress
            val blockVideoDecoder = launchIntroVisible || viewerVisible || moving
            val listScrolling = photosListState.isScrollInProgress ||
                albumsListState.isScrollInProgress ||
                albumDetailListState.isScrollInProgress ||
                gridScrolling.value
            listOf(moving, blockVideoDecoder, listScrolling)
        }.collectLatest { (moving, blockVideoDecoder, listScrolling) ->
            val analysisBusy = blockVideoDecoder || listScrolling ||
                (analysisLifecycleState.isAtLeast(Lifecycle.State.RESUMED) &&
                    (destination == GalleryDestination.PhotoReview || destination == GalleryDestination.PhotoEditor))
            val peopleAllowed = !analysisBusy &&
                analysisLifecycleState.isAtLeast(Lifecycle.State.RESUMED) &&
                destination == GalleryDestination.Main &&
                selectedTab == GalleryTab.Albums &&
                !listScrolling
            // Only pause grid thumbnail decodes for page/album/viewer transitions, never while
            // dragging inside a photo/album grid (otherwise thumbnails stay blank until lift-off).
            com.example.nativegallery.ui.components.GalleryImageWorkScheduler.setNavigationMoving(moving)
            // Visible fallback posters can start as soon as the cover lands.
            // Only background analysis needs the extra quiet period.
            com.example.nativegallery.ui.components.VideoThumbnailDecoder.setInteractionBlocked(blockVideoDecoder)
            if (analysisBusy) {
                com.example.nativegallery.data.PhotoAnalysisWork.setInteractionBusy(true)
            }
            if (!peopleAllowed) {
                com.example.nativegallery.data.PhotoAnalysisWork.setPeopleAllowed(false)
            }
            if (!analysisBusy) {
                delay(220L)
                com.example.nativegallery.data.PhotoAnalysisWork.setInteractionBusy(false)
                if (peopleAllowed) {
                    com.example.nativegallery.data.PhotoAnalysisWork.setPeopleAllowed(true)
                }
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            com.example.nativegallery.data.PhotoAnalysisWork.setPeopleAllowed(false)
            com.example.nativegallery.ui.components.GalleryImageWorkScheduler.setNavigationMoving(false)
            com.example.nativegallery.ui.components.VideoThumbnailDecoder.setInteractionBlocked(true)
        }
    }
    var bottomNavigationVisible by rememberSaveable { mutableStateOf(true) }

    LaunchedEffect(settings.gridDensity) {
        albumDetailGridModes.clear()
    }

    val scrollDensity = LocalDensity.current
    val navigationScroll = remember(scrollDensity.density) {
        NavigationScrollVisibility(with(scrollDensity) { 40.dp.toPx() }, with(scrollDensity) { 24.dp.toPx() })
    }
    val canScrollNavigation by rememberUpdatedState(destination == GalleryDestination.Main &&
        selectedTab != GalleryTab.Menu && !viewerVisible)
    val currentNavigationList by rememberUpdatedState<androidx.compose.foundation.gestures.ScrollableState>(
        if (selectedTab == GalleryTab.Photos) photosListState else albumsListState)
    val navigationScrollConnection = remember(navigationScroll) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (canScrollNavigation && albumTransition == null && !albumClosePreparing) {
                    if (!currentNavigationList.canScrollBackward) {
                        navigationScroll.reset(); bottomNavigationVisible = true
                    }
                    else navigationScroll.consume(-consumed.y)?.let { bottomNavigationVisible = it }
                }
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(destination, selectedTab, viewerVisible) {
        navigationScroll.reset()
        // Keep the scroll-hidden state across a folder visit. Reappearing behind
        // an expanding tile otherwise starts a second, competing bar animation.
        if (destination != GalleryDestination.AlbumDetail && albumTransition == null) {
            bottomNavigationVisible = true
        }
    }

    var showPermissionSettings by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val access = MediaPermissions.currentAccess(context)
        mediaViewModel.updateAccess(access)
        showPermissionSettings = !access.hasAccess && context.findActivity()?.let { activity ->
            MediaPermissions.requestPermissions().none { activity.shouldShowRequestPermissionRationale(it) }
        } == true
    }

    val mediaManagementAccessLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        mediaManagementAccessStatus = mediaManagementAccessRepository.status()
    }

    LaunchedEffect(initialPermissionPromptHandled, mediaAccess.hasAccess) {
        if (!initialPermissionPromptHandled) {
            if (!mediaAccess.hasAccess) {
                delay(180L)
                permissionLauncher.launch(MediaPermissions.requestPermissions())
            }
            MediaPermissions.markInitialPromptHandled(context)
            initialPermissionPromptHandled = true
        }
    }


    DisposableEffect(mediaAccess.hasAccess, context) {
        if (!mediaAccess.hasAccess) {
            onDispose { }
        } else {
            val resolver = context.applicationContext.contentResolver
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Files.getContentUri("external")
            }
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    mediaViewModel.onMediaStoreChanged()
                }

                override fun onChange(selfChange: Boolean, uri: Uri?) {
                    mediaViewModel.onMediaStoreChanged()
                }
            }
            resolver.registerContentObserver(collection, true, observer)
            onDispose {
                resolver.unregisterContentObserver(observer)
            }
        }
    }

    val currentPrivateViewerMode = rememberUpdatedState(viewerActionMode)
    DisposableEffect(context) {
        val activity = context.findActivity() as? ComponentActivity
        if (activity == null) {
            onDispose { }
        } else {
            var initialResumeDelivered = false
            val lifecycleObserver = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) {
                    lockedSecurityViewModel.lock()
                    vaultSecurityVisible = false
                    pendingLockedRestoreConfirmation = null
                    if (pendingDeleteConfirmation is PendingDeleteConfirmation.Locked ||
                        pendingDeleteConfirmation is PendingDeleteConfirmation.VaultForever) {
                        pendingDeleteConfirmation = null
                    }
                    hiddenBiometricCancellation?.cancel()
                    hiddenBiometricCancellation = null
                    if (currentPrivateViewerMode.value == ViewerActionMode.Locked ||
                        latestDestination == GalleryDestination.LockedMedia) {
                        pendingTrashViewerRestore = null
                        viewerVisible = false
                        viewerMediaItem = null
                        viewerMediaItems = emptyList()
                        mediaOpenTransition = null
                        pendingMediaOpenKey = null
                        mediaCloseTransition = null
                        viewerOpeningPreview = null
                        viewerOpeningPreviewId = null
                        viewerSharedElementKey = null
                        viewerCloseInProgress = false
                    }
                    ThumbnailMemoryCache.removeMatching { it.startsWith("content://${context.packageName}.vault/") }
                    prefetchScope.launch(Dispatchers.IO) { LockedMediaVaultProvider.clearSessionCache(context.applicationContext) }
                }
                if (event == Lifecycle.Event.ON_RESUME) {
                    if (!initialResumeDelivered) {
                        initialResumeDelivered = true
                    } else {
                        mediaManagementAccessStatus = mediaManagementAccessRepository.status()
                        val currentAccess = MediaPermissions.currentAccess(context)
                        mediaViewModel.updateAccess(currentAccess)
                        if (currentAccess.hasAccess) {
                            mediaViewModel.onAppResumed()
                        }
                    }
                }
            }
            activity.lifecycle.addObserver(lifecycleObserver)
            onDispose { activity.lifecycle.removeObserver(lifecycleObserver) }
        }
    }

    LaunchedEffect(viewerVisible, mediaCloseTransition) {
        if (!viewerVisible && viewerMediaItem != null && mediaCloseTransition == null) {
            delay(GalleryMotion.SharedBoundsMillis + GalleryMotion.ViewerChromeCloseDelayMillis + 90L)
            if (!viewerVisible && mediaCloseTransition == null) {
                viewerMediaItem = null
                viewerMediaItems = emptyList()
                viewerSharedElementKey = null
                viewerSharedElementKeyPrefix = null
            }
        }
    }

    LaunchedEffect(destination) {
        if (destination == GalleryDestination.RecentlyDeleted || destination == GalleryDestination.PhotoReview) {
            mediaViewModel.onRecentlyDeletedOpened()
        }
        if (destination != GalleryDestination.PhotoReview) reviewTrashReceipt = emptySet()
    }
    // Keep protection through the last exit frame. Scanning both bitmap caches
    // and clearing vault files belongs to a relock, never to an ordinary album visit.
    val vaultOnScreen = destination == GalleryDestination.LockedMedia || lockedTransitionHeld
    LaunchedEffect(vaultOnScreen) {
        if (!vaultOnScreen) {
            lockedSecurityViewModel.lock()
            pendingLockedRestoreConfirmation = null
            val cancellation = hiddenBiometricCancellation
            hiddenBiometricCancellation = null
            cancellation?.cancel()
            if (!hasHiddenPin) {
                pendingLockedMediaIds = emptySet()
            }
            ThumbnailMemoryCache.removeMatching { it.startsWith("content://${context.packageName}.vault/") }
            withContext(Dispatchers.IO) {
                LockedMediaVaultProvider.clearSessionCache(context.applicationContext)
            }
        }
    }

    LaunchedEffect(vaultOnScreen, settings.hideAppPreviewInRecents, context) {
        val activity = context.findActivity()
        val secureWindow = vaultOnScreen || settings.hideAppPreviewInRecents
        if (secureWindow) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    val emptySnapshot = remember { GallerySnapshot(emptyList(), emptyList()) }
    val isLoadingMedia = mediaAccess.hasAccess && mediaStoreSnapshot == null
    val areAlbumsLoading = isLoadingMedia || (mediaAccess.hasAccess && !mediaUiState.initialSyncComplete)
    var initialPresentationReady by remember { mutableStateOf(!hadInitialMediaAccess) }
    var navigationPagesWarmed by remember { mutableStateOf(false) }
    SideEffect { onInitialPresentationReady(initialPresentationReady) }
    val activeSnapshot = when {
        isLoadingMedia -> emptySnapshot
        mediaAccess.hasAccess -> mediaStoreSnapshot ?: emptySnapshot
        else -> emptySnapshot
    }
    val activeSnapshotMediaIds = remember(activeSnapshot.mediaItems) {
        activeSnapshot.mediaItems.mapTo(hashSetOf()) { it.id }
    }
    LaunchedEffect(activeSnapshotMediaIds) {
        optimisticRemovedMediaIds = optimisticRemovedMediaIds.intersect(activeSnapshotMediaIds)
    }
    val removedMediaIds = remember(recentlyDeletedMedia, permanentlyDeletedMediaIds, optimisticRemovedMediaIds) {
        recentlyDeletedMedia.keys + permanentlyDeletedMediaIds + optimisticRemovedMediaIds
    }
    val availableMedia = remember(activeSnapshot.mediaItems, removedMediaIds) {
        GalleryPrivacyFilter.availableMedia(
            mediaItems = activeSnapshot.mediaItems,
            removedMediaIds = removedMediaIds
        )
    }
    val hideableAlbums = remember(activeSnapshot.albums, availableMedia) {
        if (availableMedia === activeSnapshot.mediaItems) {
            activeSnapshot.albums.filterNot { it.isAllPhotos }
        } else GalleryPrivacyFilter.hiddenManageableAlbums(
            albums = activeSnapshot.albums,
            mediaItems = availableMedia
        )
    }
    val hideableAlbumIds = remember(hideableAlbums) { hideableAlbums.map { it.id } }

    LaunchedEffect(hideableAlbumIds) {
        val savedHiddenAlbumIds = hiddenRepository.initialHiddenAlbumIds()
        hideableAlbums.forEach { album ->
            if (!hiddenStates.containsKey(album.id)) {
                hiddenStates[album.id] = savedHiddenAlbumIds.contains(album.id)
            }
        }
    }

    val hiddenAlbumIds by remember {
        derivedStateOf { hiddenStates.filterValues { it }.keys.toSet() }
    }
    val mediaById = remember(activeSnapshot.mediaItems) { activeSnapshot.mediaItems.associateBy { it.id } }
    var lockedVaultSnapshot by remember { mutableStateOf(LockedMediaVaultSnapshot()) }
    var vaultSnapshotReady by remember { mutableStateOf(false) }
    LaunchedEffect(vaultRefreshKey) {
        lockedVaultSnapshot = withContext(Dispatchers.IO) {
            lockedVaultRepository.loadSnapshot()
        }
        vaultSnapshotReady = true
    }
    val storedLockedMediaById = lockedVaultSnapshot.mediaById
    val deletedLists = remember(
        recentlyDeletedMedia, mediaStoreDeletedItems, mediaById,
        storedLockedMediaById, hiddenMediaIds, vaultSnapshotReady
    ) {
        deletedMediaLists(recentlyDeletedMedia, mediaStoreDeletedItems, mediaById,
            storedLockedMediaById, hiddenMediaIds, vaultSnapshotReady)
    }
    val recentlyDeletedItems = deletedLists.publicItems
    val privateTrashAvailable = hiddenVaultUnlocked && !lockedSecurityUiState.isDecoy &&
        destination == GalleryDestination.LockedMedia
    val hiddenAlbumMedia = remember(availableMedia, hiddenAlbumIds) {
        availableMedia.filter { hiddenAlbumIds.contains(it.albumId) }
    }
    val privateHiddenMedia = remember(availableMedia, hiddenMediaIds, storedLockedMediaById, recentlyDeletedMedia) {
        val liveHiddenMedia = availableMedia
            .filter { hiddenMediaIds.contains(it.id) }
            .map { mediaItem -> storedLockedMediaById[mediaItem.id] ?: mediaItem }
        (liveHiddenMedia + storedLockedMediaById.values.filter { it.id in hiddenMediaIds && it.id !in recentlyDeletedMedia })
            .distinctBy { it.id }
    }
    val rawVisibleMedia = remember(availableMedia, hiddenAlbumIds, hiddenMediaIds) {
        GalleryPrivacyFilter.visibleMedia(availableMedia, hiddenAlbumIds, hiddenMediaIds)
    }
    val animatedVisibleMedia = rememberAnimatedMediaRemoval(rawVisibleMedia)
    val visibleMedia = animatedVisibleMedia.items
    // Give the first viewport, foreground gestures and video playback priority.
    // Avoid scanning large libraries on the composition thread.
    val recoveryComplete = remember(rawVisibleMedia) { mutableSetOf<String>() }
    val pendingPosters = remember(rawVisibleMedia) {
        lazy { com.example.nativegallery.ui.components.recoveryCandidates(rawVisibleMedia) }
    }
    LaunchedEffect(rawVisibleMedia, areAlbumsLoading, navigationPagesWarmed, analysisLifecycleState, destination) {
        if (!navigationPagesWarmed || areAlbumsLoading || destination != GalleryDestination.Main ||
            !analysisLifecycleState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        snapshotFlow { gridScrolling.value }.collectLatest { busy ->
            if (busy || (pendingPosters.isInitialized() && recoveryComplete.size >= pendingPosters.value.size))
                return@collectLatest
            // Navigating back to the same library shouldn't re-scan it on the landing frame.
            delay(600)
            val candidates = withContext(Dispatchers.Default) { pendingPosters.value }
            com.example.nativegallery.ui.components.prepareRecoveryPosters(
                context.applicationContext, candidates, recoveryComplete
            )
        }
    }
    val galleryFrontWarmupKey = remember(visibleMedia) {
        visibleMedia.take(InitialPresentationThumbnailCount).joinToString(separator = "|") { it.id }
    }
    LaunchedEffect(mediaAccess.hasAccess, isLoadingMedia) {
        when {
            !mediaAccess.hasAccess -> initialPresentationReady = true
            isLoadingMedia -> initialPresentationReady = false
            else -> initialPresentationReady = true
        }
    }
    LaunchedEffect(initialPresentationReady, launchIntroVisible) {
        if (!launchIntroVisible && initialPresentationReady && !navigationPagesWarmed) {
            // Keep cold-start and iris-aperture frames clear, then precompose the other tabs so a
            // direct Photos-to-Menu tap does not pay the full Menu composition cost.
            delay(500L)
            navigationPagesWarmed = true
        }
    }
    LaunchedEffect(galleryFrontWarmupKey, initialPresentationReady, launchIntroVisible) {
        if (!launchIntroVisible && initialPresentationReady && visibleMedia.isNotEmpty()) {
            // Let the first composed frame and navigation precomposition win scheduling priority.
            delay(180L)
            prefetchMediaThumbnails(
                context = context.applicationContext,
                mediaItems = visibleMedia.take(InitialPresentationPrefetchCount),
                thumbnailSizes = listOf(384),
                maxItems = InitialPresentationPrefetchCount,
                pinInMemory = true
            )
        }
    }
    val peopleRepository = remember(context) { com.example.nativegallery.data.PeopleRepository(context) }
    val peopleState = rememberPeopleState(peopleRepository, rawVisibleMedia, !areAlbumsLoading && !launchIntroVisible)
    var showAllPeople by rememberSaveable { mutableStateOf(false) }
    val peopleGridOpen = showAllPeople && peopleState.enabled && selectedTab == GalleryTab.Albums
    val focusManager = LocalFocusManager.current
    val albumCoverDensity = LocalDensity.current
    val currentSettings by rememberUpdatedState(settings)
    val currentVisibleForIndex by rememberUpdatedState(rawVisibleMedia)
    val currentFavoritesForIndex by rememberUpdatedState(favoriteMediaIds)
    val currentHasImagesAccess by rememberUpdatedState(mediaAccess.hasAccess && MediaKind.Images in mediaAccess.mediaKinds)

    LaunchedEffect(context) {
        withContext(Dispatchers.IO) {
            UnifiedMediaIndexCoordinator.loadPersistedSummary(context)
        }
    }
    LaunchedEffect(initialPresentationReady, areAlbumsLoading, currentHasImagesAccess, rawVisibleMedia, favoriteMediaIds, settings.backgroundUnifiedScan) {
        if (!initialPresentationReady || areAlbumsLoading || !currentHasImagesAccess || rawVisibleMedia.isEmpty()) {
            return@LaunchedEffect
        }
        delay(1_500L)
        com.example.nativegallery.data.PhotoAnalysisWork.awaitUiIdle()
        if (currentSettings.backgroundUnifiedScan) {
            UnifiedMediaIndexCoordinator.startForegroundIfNeeded(
                context = context,
                mediaItems = rawVisibleMedia,
                favorites = favoriteMediaIds
            )
        }
    }
    DisposableEffect(analysisLifecycle, context) {
        var wasStopped = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    UnifiedMediaIndexCoordinator.onUiForegroundChanged(context, visible = true)
                    if (wasStopped && currentSettings.backgroundUnifiedScan && currentHasImagesAccess && currentVisibleForIndex.isNotEmpty()) {
                        wasStopped = false
                        UnifiedMediaIndexCoordinator.startForegroundIfNeeded(
                            context = context,
                            mediaItems = currentVisibleForIndex,
                            favorites = currentFavoritesForIndex
                        )
                    } else {
                        wasStopped = false
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    val changingConfig = context.findActivity()?.isChangingConfigurations == true
                    if (!changingConfig && currentHasImagesAccess) {
                        wasStopped = true
                        UnifiedMediaIndexCoordinator.onUiForegroundChanged(context, visible = false)
                    }
                }
                else -> Unit
            }
        }
        analysisLifecycle.addObserver(observer)
        onDispose { analysisLifecycle.removeObserver(observer) }
    }
    val allowedPeopleIds = remember(rawVisibleMedia) { rawVisibleMedia.mapTo(hashSetOf()) { it.id } }
    val peopleGroups = remember(peopleState.groups, peopleState.minimumPhotos, allowedPeopleIds) {
        peopleState.groups.filter { group -> group.photos.size >= peopleState.minimumPhotos && group.photos.all { it.id in allowedPeopleIds } }
    }
    val peopleAlbums = remember(peopleGroups, peopleState.names) { peopleGroups.mapIndexed { index, group -> group.album(index, peopleState.names[group.id]) } }
    val peopleMedia = remember(peopleGroups) { peopleGroups.associate { it.id to it.photos } }
    var smartAlbumMedia by remember { mutableStateOf<Map<String, List<MediaItem>>>(emptyMap()) }
    LaunchedEffect(visibleMedia, smartAlbumRules, favoriteMediaIds) {
        while (true) {
            smartAlbumMedia = withContext(Dispatchers.Default) {
                val now = System.currentTimeMillis()
                smartAlbumRules.associate { rule -> rule.id to visibleMedia.filter {
                    com.example.nativegallery.data.matchesSmartAlbum(rule, it, favoriteMediaIds, now)
                } }
            }
            delay(60_000)
        }
    }
    val folderMedia = remember(visibleMedia) { visibleMedia.groupBy { it.albumId } }
    val visibleMediaByAlbum = remember(folderMedia, smartAlbumMedia, peopleMedia) { folderMedia + smartAlbumMedia + peopleMedia }
    val favoriteMedia = remember(visibleMedia, favoriteMediaIds) {
        visibleMedia.filter { favoriteMediaIds.contains(it.id) }
    }
    val allSmartAlbums = remember(smartAlbumRules, smartAlbumMedia) {
        smartAlbumRules.map { rule ->
            val items = smartAlbumMedia[rule.id].orEmpty()
            val cover = items.firstOrNull()
            Album(rule.id, rule.name, items.size, items.take(4).map { it.id }, cover?.imageRes,
                cover?.contentUri, hasVideoBadge = cover?.isVideo == true, coverMediaItem = cover, isSmart = true)
        }
    }
    LaunchedEffect(smartAlbumRules.map { it.id }) {
        val savedHidden = hiddenRepository.initialHiddenAlbumIds()
        smartAlbumRules.forEach { if (!hiddenStates.containsKey(it.id)) hiddenStates[it.id] = it.id in savedHidden }
    }
    val hiddenSmartItemCount = remember(allSmartAlbums, hiddenAlbumIds) {
        allSmartAlbums.filter { it.id in hiddenAlbumIds }.sumOf { it.itemCount }
    }
    val hiddenAlbumCount = hideableAlbums.count { hiddenAlbumIds.contains(it.id) } +
        allSmartAlbums.count { hiddenAlbumIds.contains(it.id) }
    val lockableAlbums = remember(hideableAlbums, availableMedia, hiddenMediaIds) {
        buildLockableAlbums(hideableAlbums, availableMedia, hiddenMediaIds)
    }
    val hiddenAlbumItemCount = hiddenAlbumMedia.size + hiddenSmartItemCount
    val lockedItemCount = if (lockedSecurityUiState.isDecoy) privateHiddenMedia.count { it.id in decoyMediaIds } else privateHiddenMedia.size
    // Album covers and counts must use the same catalogue revision as their source rows.
    // The photo grid may briefly retain the previous rows for removal animations.
    val baseVisibleAlbums = remember(activeSnapshot.albums, availableMedia, rawVisibleMedia, hiddenAlbumIds) {
        if (availableMedia === activeSnapshot.mediaItems && rawVisibleMedia === availableMedia && hiddenAlbumIds.isEmpty()) {
            activeSnapshot.albums
        } else GalleryPrivacyFilter.visibleAlbums(
            albums = activeSnapshot.albums,
            allMedia = availableMedia,
            visibleMedia = rawVisibleMedia,
            hiddenAlbumIds = hiddenAlbumIds
        )
    }
    val visibleAlbums = remember(baseVisibleAlbums, favoriteMedia, allSmartAlbums, hiddenAlbumIds, settings.showFavoritesAlbum) {
        albumsWithFavorites(
            albums = baseVisibleAlbums,
            favoriteAlbum = if (settings.showFavoritesAlbum) favoriteAlbum(favoriteMedia) else null
        ) + allSmartAlbums.filterNot { it.id in hiddenAlbumIds }
    }
    val moveTargetAlbums = remember(visibleAlbums, visibleMediaByAlbum) {
        visibleAlbums
            .asSequence()
            .filterNot { it.isAllPhotos || it.isSmart || it.id == FavoritesAlbumId }
            .mapNotNull { album ->
                visibleMediaByAlbum[album.id]
                    ?.mapNotNull { it.relativePath?.takeIf(String::isNotBlank) }
                    ?.map { com.example.nativegallery.data.canonicalAlbumMovePath(it) }
                    ?.minByOrNull { it.length }
                    ?.let { relativePath -> album to relativePath }
            }
            .toList()
    }
    val visibleAlbumIds = remember(visibleAlbums) { visibleAlbums.map { it.id } }
    val albumNameById = remember(visibleAlbums) { visibleAlbums.associate { it.id to it.name } }
    val manualSearchRevision by com.example.nativegallery.data.ManualPlacesRepository.revision.collectAsStateWithLifecycle()
    val searchScanRunning by remember {
        UnifiedMediaIndexCoordinator.progress.map { it.scanning }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = UnifiedMediaIndexCoordinator.isActivelyScanning())
    val searchableMedia = remember(visibleMedia, rawVisibleMedia) {
        val allowed = rawVisibleMedia.associateBy { it.id }
        visibleMedia.mapNotNull { allowed[it.id] }
    }
    var gallerySearchIndex by remember(searchableMedia, visibleAlbums, peopleAlbums, manualSearchRevision, searchScanRunning) {
        mutableStateOf<GallerySearchIndex?>(null)
    }
    val normalizedSearchQuery = remember(gallerySearchQuery) {
        normalizeGallerySearchQuery(gallerySearchQuery)
    }

    LaunchedEffect(searchableMedia, visibleAlbums, peopleAlbums, manualSearchRevision, searchScanRunning, normalizedSearchQuery.isNotBlank()) {
        if (normalizedSearchQuery.isBlank()) {
            // A quick clear and retype can reuse the same index. The remember keys above
            // still invalidate it immediately when the visible library changes.
            if (gallerySearchIndex != null) {
                delay(15_000L)
                gallerySearchIndex = null
            }
            return@LaunchedEffect
        }
        if (gallerySearchIndex != null) return@LaunchedEffect
        delay(120L)
        val extraText = com.example.nativegallery.data.UnifiedGallerySearchRepository(context).loadTerms(searchableMedia, peopleAlbums, peopleGroups)
        val nextIndex = withContext(Dispatchers.Default) {
            GallerySearchIndex.build(
                mediaItems = searchableMedia,
                albums = visibleAlbums,
                extraTextByMediaId = extraText.textByMediaId
            )
        }
        gallerySearchIndex = nextIndex
        if (extraText.partial) android.widget.Toast.makeText(context,
            "Some saved search results could not be loaded. Other results are still shown.", android.widget.Toast.LENGTH_LONG).show()
    }

    val currentSearchResult = rememberGallerySearchResult(gallerySearchIndex, normalizedSearchQuery)
    val searchedVisibleMedia = currentSearchResult?.mediaItems ?: visibleMedia
    val searchedVisibleAlbums = currentSearchResult?.albums ?: visibleAlbums
    val searchLoading = normalizedSearchQuery.isNotBlank() && currentSearchResult?.normalizedQuery != normalizedSearchQuery
    val searchedPeopleGroups = remember(peopleGroups, peopleAlbums, currentSearchResult) {
        if (currentSearchResult == null) peopleGroups else {
            val matchedIds = currentSearchResult.mediaItems.mapTo(hashSetOf()) { it.id }
            val names = peopleAlbums.associate { it.id to normalizeGallerySearchQuery(it.name) }
            val words = currentSearchResult.normalizedQuery.split(Regex("\\s+"))
            peopleGroups.filter { group -> group.photos.any { it.id in matchedIds } || words.all { names[group.id].orEmpty().contains(it) } }
        }
    }
    val selectedAlbum = remember(visibleAlbums, peopleAlbums, selectedAlbumId) {
        selectedAlbumId?.let { id -> visibleAlbums.firstOrNull { it.id == id } ?: peopleAlbums.firstOrNull { it.id == id } }
    }
    val rawSelectedAlbumMedia = remember(selectedAlbum?.id, visibleMedia, visibleMediaByAlbum, favoriteMedia) {
        selectedAlbum?.let { album ->
            when {
                album.id == FavoritesAlbumId -> favoriteMedia
                album.isAllPhotos -> visibleMedia
                else -> visibleMediaByAlbum[album.id].orEmpty()
            }
        }.orEmpty()
    }
    val animatedAlbumMedia = rememberAnimatedMediaRemoval(rawSelectedAlbumMedia, selectedAlbumId)
    val selectedAlbumMedia = animatedAlbumMedia.items
    val selectedMediaItems = remember(visibleMedia, selectedMediaIds) {
        if (selectedMediaIds.isEmpty()) {
            emptyList()
        } else {
            visibleMedia.filter { mediaItem -> selectedMediaIds.contains(mediaItem.id) }
        }
    }

    val visibleMediaIds = remember(visibleMedia) { visibleMedia.map { it.id } }
    val visibleMediaIdSet = remember(visibleMediaIds) { visibleMediaIds.toSet() }

    LaunchedEffect(destination, visibleMediaIds, viewerVisible, analysisLifecycleState) {
        if (destination == GalleryDestination.Documents && !viewerVisible && analysisLifecycleState.isAtLeast(Lifecycle.State.RESUMED)) {
            documentPhotosViewModel.updateLibrary(visibleMedia)
        } else {
            documentPhotosViewModel.stopScanning()
        }
    }

    val visibleMediaMembershipAuthoritative = mediaUiState.initialSyncComplete && mediaStoreSnapshot != null

    LaunchedEffect(visibleMediaIds, destination, viewerMediaItem?.id, viewerActionMode, visibleMediaMembershipAuthoritative) {
        if (!visibleMediaMembershipAuthoritative) return@LaunchedEffect
        if (selectedMediaIds.any { it !in visibleMediaIdSet }) {
            selectedMediaIds = selectedMediaIds.intersect(visibleMediaIdSet)
        }
        val viewerReadsHiddenMedia = destination == GalleryDestination.RecentlyDeleted ||
            destination == GalleryDestination.LockedMedia ||
            viewerActionMode != ViewerActionMode.Normal
        if (!viewerReadsHiddenMedia) {
            if (viewerVisible && viewerMediaItem?.id !in visibleMediaIdSet) {
                viewerVisible = false
            }
            if (viewerMediaItems.any { it.id !in visibleMediaIdSet }) {
                viewerMediaItems = viewerMediaItems.filter { it.id in visibleMediaIdSet }
            }
        }
    }

    fun returnFromOverlay(fallbackTab: GalleryTab) {
        selectedMediaIds = emptySet()
        navigationViewModel.returnFromOverlay(fallbackTab)
    }

    fun openPhotos() {
        selectedMediaIds = emptySet()
        navigationViewModel.openTab(GalleryTab.Photos)
    }

    fun openAlbums() {
        selectedMediaIds = emptySet()
        navigationViewModel.openTab(GalleryTab.Albums)
    }

    // Use the live state for input guards. Capturing the current destination
    // in these handlers changes callbacks across all three retained tabs at
    // both ends of an album visit, including every offscreen photo row.
    fun navigateToOverlay(target: GalleryDestination) {
        if (navigationUiState.destination != GalleryDestination.Main || overlayTransitionRunning) return
        overlayTransitionRunning = true
        selectedMediaIds = emptySet()
        navigationViewModel.openOverlay(target)
    }

    fun openRecentlyDeleted() = navigateToOverlay(GalleryDestination.RecentlyDeleted)

    fun openCleanup() = navigateToOverlay(GalleryDestination.Cleanup)

    fun openDocuments() = navigateToOverlay(GalleryDestination.Documents)

    fun openPlaces() = navigateToOverlay(GalleryDestination.Places)


    fun startAlbumCreator(albumName: String) {
        val trimmedName = albumName.trim()
        if (trimmedName.isBlank()) return
        pendingAlbumName = trimmedName
        albumCreationSelectedIds = emptySet()
        navigationViewModel.openOverlay(GalleryDestination.AlbumCreator)
    }

    fun cancelAlbumCreator() {
        pendingAlbumName = null
        albumCreationSelectedIds = emptySet()
        returnFromOverlay(GalleryTab.Albums)
    }

    fun toggleAlbumCreationMedia(mediaItem: MediaItem) {
        albumCreationSelectedIds = if (mediaItem.id in albumCreationSelectedIds) {
            albumCreationSelectedIds - mediaItem.id
        } else {
            albumCreationSelectedIds + mediaItem.id
        }
    }

    fun closePhotoEditor() {
        // Retain the outgoing editor and its poster until navigation finishes fading.
        val viewerSession = editorViewerSession
        editorViewerSession = null
        navigationViewModel.closeEditor()
        if (viewerSession != null) {
            mediaOpenTransition = null
            mediaCloseTransition = null
            viewerMediaItem = viewerSession.mediaItem
            viewerMediaItems = viewerSession.mediaItems
            viewerSharedElementKey = viewerSession.sharedElementKey
            viewerSharedElementKeyPrefix = viewerSession.sharedElementKeyPrefix
            viewerActionMode = viewerSession.actionMode
            viewerReturnFallbackBounds = viewerSession.returnFallbackBounds
            viewerSourceMediaId = viewerSession.sourceMediaId
            viewerSourceMediaIds = viewerSession.sourceMediaIds
            viewerSourceBounds = viewerSession.sourceBounds
            viewerSourceGridColumns = viewerSession.sourceGridColumns
            viewerVisible = true
        }
    }

    fun openHiddenItems() = navigateToOverlay(GalleryDestination.HiddenItems)

    fun closeLockedMedia() {
        val cancellation = hiddenBiometricCancellation
        hiddenBiometricCancellation = null
        cancellation?.cancel()
        returnFromOverlay(GalleryTab.Albums)
    }

    val lockedDisplayMedia = remember(privateHiddenMedia, storedLockedMediaById, lockedSecurityUiState.isDecoy, decoyMediaIds) {
        privateHiddenMedia.filter { !lockedSecurityUiState.isDecoy || it.id in decoyMediaIds }
            .map { mediaItem -> storedLockedMediaById[mediaItem.id] ?: mediaItem }
    }
    val lockedGridMedia = remember(lockedDisplayMedia) {
        lockedDisplayMedia.map { mediaItem ->
            mediaItem.previewUri?.let { previewUri ->
                mediaItem.copy(contentUri = previewUri)
            } ?: mediaItem
        }
    }
    LaunchedEffect(destination, hiddenVaultUnlocked, lockedGridMedia) {
        if (destination != GalleryDestination.LockedMedia || !hiddenVaultUnlocked) return@LaunchedEffect
        // Warm the same versioned thumbnail identity that the visible grid requests.
        // The shared coordinator bounds concurrent decryptions and coalesces a tile
        // request with a warm-up already in progress. No second prefetch pass.
        warmLockedPreviews(lockedGridMedia, lockedVaultRepository::decryptPreviewBitmap)
    }
    val missingLockedPreviewIds = remember(lockedVaultSnapshot, lockedDisplayMedia) {
        val displayedIds = lockedDisplayMedia.mapTo(mutableSetOf()) { it.id }
        lockedVaultSnapshot.missingPreviewIds.intersect(displayedIds)
    }
    val lockedPreviewMigrationKey = remember(missingLockedPreviewIds) {
        missingLockedPreviewIds.sorted().joinToString(separator = "|")
    }
    LaunchedEffect(destination, hiddenVaultUnlocked, lockedPreviewMigrationKey) {
        if (
            destination != GalleryDestination.LockedMedia ||
            !hiddenVaultUnlocked ||
            missingLockedPreviewIds.isEmpty()
        ) return@LaunchedEffect
        // Publish each recovered preview as soon as it is ready. Older installs may need to
        // create these previews from the encrypted original; waiting for the entire vault made
        // the grid look empty for many seconds after an update.
        missingLockedPreviewIds.mapNotNull(storedLockedMediaById::get).forEach { mediaItem ->
            val migrated = withContext(Dispatchers.IO) {
                lockedVaultRepository.ensureEncryptedPreviewFromVault(mediaItem)
            }
            if (migrated) {
                lockedVaultSnapshot = withContext(Dispatchers.IO) {
                    lockedVaultRepository.loadSnapshot()
                }
            }
        }
    }
    lateinit var launchSystemMediaStoreWrite: (PendingMediaStoreWriteAction) -> Unit
    lateinit var launchMediaStoreWrite: (PendingMediaStoreWriteAction) -> Unit
    fun lockMediaItems(mediaItems: List<MediaItem>, onLocked: () -> Unit = {}) {
        if (mediaItems.isEmpty()) return
        val expandedItems = expandMediaBundles(mediaItems)
        lockedSecurityViewModel.clearMessage()
        prefetchScope.launch {
            mediaViewModel.withAppMediaStoreWrite {
                val importExecution = withContext(Dispatchers.IO) {
                    lockedMediaOperations.importIntoVault(expandedItems)
                }
                val importedMediaIds = importExecution.outcome.importedIds
                if (importedMediaIds.isEmpty()) return@launch
                importExecution.updatedHiddenMediaIds?.let { hiddenMediaIds = it }
                vaultRefreshKey += 1

                val importedItems = expandedItems.filter { importedMediaIds.contains(it.id) }
                if (importExecution.outcome.failedIds.isNotEmpty()) {
                    lockedSecurityViewModel.showMessage(
                        "%1$,d item(s) could not be copied into Locked Media."
                            .format(importExecution.outcome.failedIds.size)
                    )
                }
                onLocked()
                launchMediaStoreWrite(
                    PendingMediaStoreWriteAction(
                        mode = MediaStoreWriteMode.DeleteLockedOriginals,
                        mediaItems = importedItems
                    )
                )
            }
        }
    }
    LaunchedEffect(lockedSecurityUiState.pinCreationEventId) {
        if (lockedSecurityUiState.pinCreationEventId <= 0 || pendingLockedMediaIds.isEmpty()) {
            return@LaunchedEffect
        }
        val pendingItems = availableMedia.filter { pendingLockedMediaIds.contains(it.id) }
        pendingLockedMediaIds = emptySet()
        lockMediaItems(pendingItems)
    }

    fun requestHiddenBiometricUnlock() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            lockedSecurityViewModel.showMessage("Biometric unlock is not available on this Android version.")
            return
        }
        val activity = context.findActivity()
        if (activity == null) {
            lockedSecurityViewModel.showMessage("Biometric unlock needs an active screen.")
            return
        }
        val keyguardManager = context.getSystemService(KeyguardManager::class.java)
        if (keyguardManager?.isDeviceSecure == false) {
            lockedSecurityViewModel.showMessage("Set up screen lock or biometrics in Android settings first.")
            return
        }

        val cancellationSignal = CancellationSignal()
        hiddenBiometricCancellation?.cancel()
        hiddenBiometricCancellation = cancellationSignal
        val prompt = BiometricPrompt.Builder(activity)
            .setTitle("Unlock locked media")
            .setSubtitle("Use face, fingerprint, or another available biometric")
            .setNegativeButton("Use ${lockedSecurityUiState.credentialKind.label()}", activity.mainExecutor) { _, _ ->
                if (hiddenBiometricCancellation === cancellationSignal) {
                    hiddenBiometricCancellation = null
                    lockedSecurityViewModel.clearMessage()
                }
            }
            .build()
        prompt.authenticate(
            cancellationSignal,
            activity.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                    if (
                        hiddenBiometricCancellation !== cancellationSignal ||
                        latestDestination != GalleryDestination.LockedMedia
                    ) {
                        return
                    }
                    hiddenBiometricCancellation = null
                    lockedSecurityViewModel.unlockWithBiometric()
                }

                override fun onAuthenticationFailed() {
                    if (
                        hiddenBiometricCancellation === cancellationSignal &&
                        latestDestination == GalleryDestination.LockedMedia
                    ) {
                        lockedSecurityViewModel.showMessage("Biometric was not recognized.")
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    if (hiddenBiometricCancellation !== cancellationSignal) return
                    hiddenBiometricCancellation = null
                    if (latestDestination == GalleryDestination.LockedMedia) {
                        lockedSecurityViewModel.showMessage(
                            errString?.toString()?.takeIf { it.isNotBlank() }
                        )
                    }
                }
            }
        )
    }

    fun openLockedMedia() {
        if (navigationUiState.destination != GalleryDestination.Main || overlayTransitionRunning) return
        overlayTransitionRunning = true
        selectedMediaIds = emptySet()
        lockedSecurityViewModel.clearMessage()
        navigationViewModel.openOverlay(GalleryDestination.LockedMedia)
    }

    fun hideSelectedMedia() {
        val mediaToLock = selectedMediaItems
        if (mediaToLock.isEmpty()) return
        pendingLockConfirmation = PendingLockConfirmation(mediaItems = mediaToLock)
    }
    fun unhideMediaItems(
        mediaItems: List<MediaItem>,
        onCompleted: (Set<String>) -> Unit = {}
    ) {
        if (mediaItems.isEmpty()) return
        prefetchScope.launch {
            mediaViewModel.withAppMediaStoreWrite {
                val restoredIds = withContext(Dispatchers.IO) {
                    mediaItems.mapNotNull { mediaItem ->
                        val restored = lockedVaultRepository.originalMediaExists(mediaItem.id) ||
                            lockedVaultRepository.restoreMedia(mediaItem) != null
                        mediaItem.id.takeIf { restored }?.also {
                            lockedVaultRepository.delete(mediaItem.id)
                        }
                    }.toSet()
                }
                if (restoredIds.isEmpty()) {
                    lockedSecurityViewModel.showMessage("Could not restore the selected media.")
                    return@launch
                }
                hiddenMediaIds = hiddenMediaRepository.setMediaHidden(restoredIds, false)
                vaultRefreshKey += 1
                mediaViewModel.requestQuickRefresh()
                onCompleted(restoredIds)
            }
        }
    }
    fun requestLockedMediaRestore(mediaItems: List<MediaItem>, viewerDirection: Int? = null) {
        if (mediaItems.isEmpty()) return
        pendingLockedRestoreConfirmation = PendingLockedRestoreConfirmation(
            mediaItems = mediaItems,
            viewerDirection = viewerDirection
        )
    }


    fun updateAlbumHidden(album: Album, hidden: Boolean) {
        if (album.isAllPhotos) return
        hiddenStates[album.id] = hidden
        hiddenRepository.setAlbumHidden(album.id, hidden)

        if (hidden) {
            val hiddenMediaIds = availableMedia
                .filter { it.albumId == album.id }
                .map { it.id }
                .toSet()
            selectedMediaIds = selectedMediaIds - hiddenMediaIds
            viewerMediaItems = viewerMediaItems.filterNot { it.albumId == album.id }
            if (navigationUiState.destination != GalleryDestination.RecentlyDeleted && viewerMediaItem?.albumId == album.id) {
                viewerVisible = false
            }
            if (navigationUiState.selectedAlbumId == album.id) {
                navigationViewModel.clearSelectedAlbum()
            }
        }
    }

    fun hideAlbumAndReturn(album: Album) {
        updateAlbumHidden(album, true)
        openAlbums()
    }

    fun albumSourceCornerRadius(album: Album, bounds: Rect): Float {
        val source = albumTransitionSources.get(album.id)
        source?.cornerRadiusDp?.let { return it * bounds.width / source.size.width.coerceAtLeast(1) }
        return when {
        album.id.startsWith("person:") -> with(albumCoverDensity) { minOf(bounds.width, bounds.height).toDp().value / 2f }
        albumLayoutMode == AlbumLayoutMode.Basic -> 18f
        albumLayoutMode == AlbumLayoutMode.Compact -> 14f
        albumLayoutMode == AlbumLayoutMode.List -> 12f
        bounds.width > bounds.height * 1.35f -> 24f
        else -> 22f
        }
    }

    fun startAlbumOpen(album: Album, bounds: Rect) {
        // Retain the query, not the cursor blinking behind the album and on return.
        if (gallerySearchQuery.isNotEmpty()) focusManager.clearFocus()
        val currentTransition = albumTransition
        if (currentTransition != null) {
            if (currentTransition.mode == AlbumTransitionMode.Closing) {
                if (currentTransition.album.id == album.id) {
                    // Seamless reversal from in-flight closing back to opening for the same album
                    albumTransitionKey += 1
                    albumTransitionCommittedKey = albumTransitionKey
                    albumTransition = currentTransition.copy(
                        key = albumTransitionKey,
                        mode = AlbumTransitionMode.Opening
                    )
                    navigationViewModel.selectAlbumForOpening(album.id)
                    return
                } else {
                    albumTransition = null
                    albumTransitionCommittedKey = -1
                    albumTransitionAwaitingDestinationKey = -1
                }
            } else {
                return
            }
        }
        val capturedSource = albumTransitionSources.get(album.id)
        val tileBounds = capturedSource?.boundsInWindow?.takeIf { it.isUsableTransitionBounds() }
            ?: bounds.takeIf { it != Rect.Zero } ?: albumTileBounds[album.id]
        albumDetailListState.requestScrollToItem(0)
        val openingMedia = mediaForAlbumFast(album, visibleMedia, visibleMediaByAlbum, favoriteMedia)
        val openingColumns = (
            (albumDetailGridModes[album.id] ?: defaultAlbumGridMode).columns + launchAdaptivePolicy.albumDetailColumnBoost
        ).coerceIn(1, 10)
        val openingWarmItemCount = albumOpeningWarmItemCount(openingColumns,
            transitionRootBoundsInWindow.width, transitionRootBoundsInWindow.height)
        val openingSort = albumDetailSortModes[album.id] ?: AlbumDetailSortMode.Newest
        val hasTileTransition = tileBounds?.isUsableTransitionBounds() == true
        selectedMediaIds = emptySet()

        // Warm the exact preview keys while the tile expands. Video cache reads are cheap;
        // starting native codecs here would compete with the opening animation.
        albumPrefetch?.cancel()
        albumPrefetch = prefetchScope.launch {
            // Let the tapped cover submit its first frame before queuing warm-up work.
            withFrameNanos { }
            val firstViewportMedia = withContext(Dispatchers.Default) {
                sortAlbumMedia(openingMedia, openingSort).take(openingWarmItemCount)
            }
            prefetchMediaThumbnails(
                context = context.applicationContext,
                mediaItems = firstViewportMedia,
                thumbnailSizes = listOf(384),
                maxItems = firstViewportMedia.size,
                pinInMemory = true,
                videoCacheOnly = hasTileTransition
            )
        }

        if (hasTileTransition) {
            albumTileBounds[album.id] = tileBounds
            albumTransitionKey += 1
            val openingKey = albumTransitionKey
            albumTransitionCommittedKey = -1
            albumTransitionAwaitingDestinationKey = -1
            albumTransition = AlbumTransitionSpec(
                key = openingKey,
                album = album,
                tileBounds = tileBounds,
                sourceCornerRadiusDp = albumSourceCornerRadius(album, tileBounds),
                mode = AlbumTransitionMode.Opening,
                classicAnimation = settings.useClassicAlbumAnimation,
                centerCover = albumLayoutMode == AlbumLayoutMode.Basic && !album.id.startsWith("person:"),
                source = capturedSource,
                previewBitmap = DisplayedBitmapCache.get(album.coverUri),
                sortMode = openingSort
            )
            return
        }
        navigationViewModel.openAlbumDetail(album.id)
    }

    fun finishCloseAlbumDetail() {
        albumPrefetch?.cancel()
        albumPrefetch = null
        val currentTransition = albumTransition
        if (currentTransition != null && currentTransition.mode == AlbumTransitionMode.Closing) {
            return
        }
        if (currentTransition != null && currentTransition.mode == AlbumTransitionMode.Opening) {
            // Seamless reversal from in-flight opening back to closing
            albumTransitionKey += 1
            albumTransitionCommittedKey = albumTransitionKey
            albumTransition = currentTransition.copy(
                key = albumTransitionKey,
                mode = AlbumTransitionMode.Closing
            )
            navigationViewModel.closeAlbumDetail()
            return
        }
        selectedMediaIds = emptySet()
        val closingAlbum = selectedAlbum ?: currentTransition?.album
        val rawBounds = closingAlbum?.let { albumTransitionSources.get(it.id)?.boundsInWindow?.takeIf { it.isUsableTransitionBounds() } }
            ?: (selectedAlbumId ?: closingAlbum?.id)?.let(albumTileBounds::get)
        val closingBounds = if (rawBounds != null && rawBounds.isUsableTransitionBounds()) {
            rawBounds
        } else {
            val rootW = transitionRootBoundsInWindow.width.takeIf { it > 0f } ?: 1080f
            val rootH = transitionRootBoundsInWindow.height.takeIf { it > 0f } ?: 1920f
            val cardW = rootW * 0.60f
            val cardH = cardW * 0.72f
            val left = (rootW - cardW) / 2f
            val top = (rootH - cardH) / 2f
            Rect(left, top, left + cardW, top + cardH)
        }

        if (closingAlbum != null && closingBounds.isUsableTransitionBounds()) {
            albumTransitionKey += 1
            albumTransitionCommittedKey = -1
            albumTransitionAwaitingDestinationKey = -1
            albumTransition = AlbumTransitionSpec(
                key = albumTransitionKey,
                album = closingAlbum,
                tileBounds = closingBounds,
                sourceCornerRadiusDp = albumSourceCornerRadius(closingAlbum, closingBounds),
                mode = AlbumTransitionMode.Closing,
                classicAnimation = settings.useClassicAlbumAnimation,
                centerCover = albumLayoutMode == AlbumLayoutMode.Basic && !closingAlbum.id.startsWith("person:"),
                source = albumTransitionSources.get(closingAlbum.id),
                previewBitmap = DisplayedBitmapCache.get(closingAlbum.coverUri),
                sortMode = albumDetailSortModes[closingAlbum.id] ?: AlbumDetailSortMode.Newest,
                firstVisibleRow = albumDetailListState.firstVisibleItemIndex,
                firstVisibleRowOffset = albumDetailListState.firstVisibleItemScrollOffset
            ).also { spec ->
                if (spec.source?.available == true) {
                    spec.motion.startWithInput(prefetchScope, settings.folderTransitionStyle == FolderTransitionStyle.Fast)
                }
            }
        } else {
            albumTransition = null
            albumTransitionCommittedKey = -1
            albumTransitionAwaitingDestinationKey = -1
        }
        navigationViewModel.closeAlbumDetail()
    }

    fun closeAlbumDetail() {
        if (albumTransition != null) {
            finishCloseAlbumDetail()
            return
        }
        if (albumClosePreparing) return
        // An attached card with a recorded layer already knows the return
        // geometry. Avoid invalidating and drawing the unchanged detail page
        // twice on Back. A missing/stale cover still gets the layout pass.
        val source = selectedAlbumId?.let(albumTransitionSources::get)
        if (source != null && source.boundsInWindow.isUsableTransitionBounds()) {
            finishCloseAlbumDetail()
            return
        }
        albumClosePreparing = true
        prefetchScope.launch {
            try {
                // Let new layout coordinates settle after Recents. Only a missing
                // source needs a redraw of the grid behind the opaque detail page.
                repeat(2) { withFrameNanos { } }
                finishCloseAlbumDetail()
            } finally {
                albumClosePreparing = false
            }
        }
    }

    LaunchedEffect(destination, selectedAlbumId, visibleAlbumIds, selectedAlbum?.id, areAlbumsLoading, peopleState.loaded, peopleState.enabled) {
        val awaitingPeople = selectedAlbumId?.startsWith("person:") == true && peopleState.enabled && !peopleState.loaded
        if (destination == GalleryDestination.AlbumDetail && selectedAlbumId != null && selectedAlbum == null &&
            !areAlbumsLoading && !awaitingPeople) {
            navigationViewModel.clearSelectedAlbum()
            openAlbums()
        }
    }
    // Observe the handoff and timeout outside composition. Changing a motion key
    // should not recompose the library, viewer and dialogs on the tapping frame.
    LaunchedEffect(destination) {
        if (destination != GalleryDestination.AlbumDetail) return@LaunchedEffect
        snapshotFlow { albumTransitionAwaitingDestinationKey }.collectLatest { awaitingKey ->
            if (awaitingKey < 0) return@collectLatest
            withFrameNanos { }
            if (albumTransition?.key == awaitingKey) {
                albumTransition = null
                albumTransitionCommittedKey = -1
            }
            if (albumTransitionAwaitingDestinationKey == awaitingKey) albumTransitionAwaitingDestinationKey = -1
        }
    }
    LaunchedEffect(navigationViewModel) {
        snapshotFlow { albumTransition }.collectLatest { watched ->
            if (watched == null) return@collectLatest
            val durationScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
            delay((900L * durationScale.coerceAtLeast(1f)).toLong())
            if (albumTransition?.key != watched.key) return@collectLatest
            // Interrupted openings have not necessarily stored their album id yet.
            navigationViewModel.recoverAlbumTransition(watched.album.id, watched.mode == AlbumTransitionMode.Opening)
            albumTransition = null
            albumTransitionCommittedKey = -1
            albumTransitionAwaitingDestinationKey = -1
        }
    }

    LaunchedEffect(selectedTab, destination) {
        if (destination == GalleryDestination.Main) {
            val targetPage = selectedTab.pageIndex()
            if (mainPagerState.currentPage != targetPage && mainPagerState.targetPage != targetPage) {
                mainPagerState.scrollToPage(targetPage)
            }
        }
    }

    LaunchedEffect(mainPagerState) {
        // Saved navigation is authoritative on recreation; a pager's initial emission must
        // not overwrite it with its default/restored page while an overlay is active.
        mainPagerState.scrollToPage(navigationViewModel.uiState.value.selectedTab.pageIndex())
        snapshotFlow { mainPagerState.settledPage }.collect { page ->
            if (navigationViewModel.uiState.value.destination == GalleryDestination.Main) {
                navigationViewModel.syncPagerTab(pageToGalleryTab(page))
            }
        }
    }

    fun selectMainTab(tab: GalleryTab) {
        selectedMediaIds = emptySet()
        bottomNavigationVisible = true
        val targetPage = tab.pageIndex()
        if (mainPagerState.isScrollInProgress && mainPagerState.targetPage == targetPage) return
        if (mainPagerState.currentPage != targetPage || mainPagerState.targetPage != targetPage) {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            prefetchScope.launch {
                mainPagerState.animateScrollToPage(
                    page = targetPage,
                    animationSpec = MotionSpecs.AppleSpringPager
                )
            }
        } else {
            prefetchScope.launch {
                if (tab == GalleryTab.Photos) {
                    photosListState.animateScrollToItem(0)
                } else if (tab == GalleryTab.Albums) {
                    albumsListState.animateScrollToItem(0)
                }
            }
        }
        navigationViewModel.openTab(tab)
    }

    fun finishViewerOpen(
        mediaItem: MediaItem,
        mediaItems: List<MediaItem>,
        sharedElementKey: Any? = null,
        sharedElementKeyPrefix: String? = null,
        actionMode: ViewerActionMode = ViewerActionMode.Normal,
        previewBitmap: Bitmap? = null
    ) {
        viewerOpeningPreview = previewBitmap
        viewerOpeningPreviewId = mediaItem.id
        viewerMediaItems = mediaItems
        viewerMediaItem = mediaItem
        viewerSharedElementKey = sharedElementKey
        viewerSharedElementKeyPrefix = sharedElementKeyPrefix
        viewerActionMode = actionMode
        viewerVisible = true
    }

    fun startViewerOpen(
        mediaItem: MediaItem,
        mediaItems: List<MediaItem>,
        bounds: Rect,
        sharedElementKey: Any? = null,
        sharedElementKeyPrefix: String? = null,
        actionMode: ViewerActionMode = ViewerActionMode.Normal,
        transitionMediaItem: MediaItem = mediaItem,
        sourceGridColumns: Int = 4
    ) {
        // The first request owns metadata loading, the opening spring and the viewer handoff.
        if (albumClosePreparing || overlayTransitionRunning || pendingMediaOpenKey != null || mediaOpenTransition != null ||
            viewerVisible || viewerCloseInProgress || mediaCloseTransition != null
        ) return
        mediaOpenTransitionKey += 1
        val openKey = mediaOpenTransitionKey
        // A previous close must not cover or clear a newer opening request.
        mediaCloseTransition = null
        viewerCloseInProgress = false
        viewerVisible = false
        viewerRevealMediaId = null
        mediaOpenTransition = null
        val previewBitmap = DisplayedBitmapCache.getForSource(transitionMediaItem.contentUri, sharedElementKey) ?: (if (transitionMediaItem.isVideo) {
            DisplayedBitmapCache.getSmallest(transitionMediaItem.contentUri)
        } else DisplayedBitmapCache.get(transitionMediaItem.contentUri))
            ?: DisplayedBitmapCache.get(transitionMediaItem.previewUri)
            ?: com.example.nativegallery.ui.components.mediaThumbnailCacheUri(transitionMediaItem)?.let {
                ThumbnailMemoryCache.getNearest(it, 384)
            }
        mediaTileBounds.clear()
        if (bounds.isUsableTransitionBounds()) {
            viewerReturnFallbackBounds = bounds
            viewerSourceBounds = bounds
        }
        viewerSourceMediaId = mediaItem.id
        viewerSourceMediaIds = mediaItems.map { it.id }
        viewerSourceGridColumns = sourceGridColumns.coerceAtLeast(1)

        val hasTileTransition = bounds.isUsableTransitionBounds()
        if (hasTileTransition && mediaItem.isVideo && actionMode == ViewerActionMode.Normal) {
            // A cropped preview can require a separate orientation read. Let playback
            // preparation overlap it, without taking the player away from a live viewer.
            prefetchScope.launch {
                withFrameNanos { }
                if (pendingMediaOpenKey == openKey || mediaOpenTransition?.key == openKey) {
                    videoPlayers.prime(context, mediaItem)
                }
            }
        }
        fun commitOpening(resolvedItem: MediaItem) {
            val presentationItem = mediaPresentationGeometry(resolvedItem, previewBitmap?.width, previewBitmap?.height)
            if (hasTileTransition) {
                mediaTileBounds[mediaItem.id] = bounds
                mediaOpenTransition = MediaOpenTransitionSpec(
                    key = openKey,
                    mediaItem = presentationItem,
                    transitionMediaItem = transitionMediaItem,
                    mediaItems = mediaItems,
                    tileBounds = bounds,
                    sharedElementKey = sharedElementKey,
                    sharedElementKeyPrefix = sharedElementKeyPrefix,
                    actionMode = actionMode,
                    previewBitmap = previewBitmap
                )
            } else {
                // The viewer can paint its preview immediately and promote to full quality in the
                // background. Do not hold its controls behind thumbnail or vault IO.
                finishViewerOpen(
                    mediaItem = presentationItem,
                    mediaItems = mediaItems,
                    sharedElementKey = sharedElementKey,
                    sharedElementKeyPrefix = sharedElementKeyPrefix,
                    actionMode = actionMode,
                    previewBitmap = previewBitmap
                )
            }
        }
        val immediateVideo = if (mediaItem.isVideo && actionMode == ViewerActionMode.Normal) {
            VideoPresentationGeometry.forOpening(mediaItem, previewBitmap,
                com.example.nativegallery.ui.components.preferMedia3Poster(mediaItem))
        } else null
        if (immediateVideo != null) {
            commitOpening(immediateVideo)
        } else if (mediaItem.isVideo || (mediaItem.contentUri != null && actionMode != ViewerActionMode.Locked)) {
            val openingDestination = navigationUiState.destination
            val openingTab = navigationUiState.selectedTab
            val openingLifecycle = (context.findActivity() as? ComponentActivity)?.lifecycle
            pendingMediaOpenKey = openKey
            prefetchScope.launch {
                try {
                    val resolved = if (mediaItem.isVideo) VideoPresentationGeometry.resolve(context.applicationContext, mediaItem)
                        else com.example.nativegallery.data.PhotoPresentationGeometry.resolve(context.applicationContext, mediaItem)
                    val currentNavigation = navigationViewModel.uiState.value
                    if (mediaOpenTransitionKey == openKey && currentNavigation.destination == openingDestination &&
                        currentNavigation.selectedTab == openingTab &&
                        openingLifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) != false
                    ) {
                        commitOpening(resolved)
                    }
                } finally {
                    if (pendingMediaOpenKey == openKey) pendingMediaOpenKey = null
                }
            }
        } else {
            commitOpening(mediaItem)
        }

        if (actionMode == ViewerActionMode.Locked && mediaItem.contentUri != null) {
            val fullQualitySize = LockedMediaVaultPolicy.fullQualityWarmupSize(viewerPhotoDecodeSize)
            prefetchScope.launch {
                withContext(Dispatchers.IO) {
                    lockedVaultRepository.prepareFullQualityRead(mediaItem)
                }
                if (!mediaItem.isVideo) {
                    prefetchMediaThumbnails(
                        context = context.applicationContext,
                        mediaItems = listOf(mediaItem),
                        thumbnailSizes = listOf(fullQualitySize),
                        maxItems = 1,
                        pinInMemory = true
                    )
                }
            }
        }
        val warmupItem = (if (actionMode == ViewerActionMode.Locked) {
            transitionMediaItem.copy(isVideo = false)
        } else {
            mediaItem
        }).takeIf { it.contentUri != null }
        if (warmupItem != null && (!warmupItem.isVideo || previewBitmap == null)) {
            prefetchScope.launch {
                prefetchMediaThumbnails(
                    context = context.applicationContext,
                    mediaItems = listOf(warmupItem),
                    thumbnailSizes = listOf(
                        if (warmupItem.isVideo) 512
                        else viewerPhotoDecodeSize
                    ),
                    maxItems = 1,
                    pinInMemory = warmupItem.isVideo,
                    videoCacheOnly = warmupItem.isVideo
                )
            }
        }
    }
    fun clearViewerAfterClose() {
        mediaOpenTransitionKey += 1
        pendingMediaOpenKey = null
        mediaOpenTransition = null
        viewerOpeningPreview = null
        viewerOpeningPreviewId = null
        mediaCloseTransition = null
        viewerMediaItem = null
        viewerMediaItems = emptyList()
        viewerSharedElementKey = null
        viewerSharedElementKeyPrefix = null
        viewerActionMode = ViewerActionMode.Normal
        viewerReturnFallbackBounds = Rect.Zero
        viewerSourceMediaId = null
        viewerSourceMediaIds = emptyList()
        viewerSourceBounds = Rect.Zero
        viewerSourceGridColumns = 4
        viewerRevealMediaId = null
        viewerCloseInProgress = false
        viewerVisible = false
    }

    fun returnBoundsForMedia(mediaItem: MediaItem): Rect {
        mediaTileBounds[mediaItem.id]?.takeIf { it != Rect.Zero }?.let { return it }

        val sourceId = viewerSourceMediaId ?: return viewerReturnFallbackBounds
        val sourceIndex = viewerSourceMediaIds.indexOf(sourceId)
        val targetIndex = viewerSourceMediaIds.indexOf(mediaItem.id)
        val sourceBounds = viewerSourceBounds.takeIf { it != Rect.Zero } ?: viewerReturnFallbackBounds
        if (sourceIndex < 0 || targetIndex < 0 || sourceBounds == Rect.Zero) {
            return viewerReturnFallbackBounds
        }

        val columns = viewerSourceGridColumns.coerceAtLeast(1)
        val sourceColumn = sourceIndex % columns
        val sourceRow = sourceIndex / columns
        val targetColumn = targetIndex % columns
        val targetRow = targetIndex / columns
        val stepX = sourceBounds.width + 1f
        val stepY = sourceBounds.height + 1f
        val left = sourceBounds.left + (targetColumn - sourceColumn) * stepX
        val top = sourceBounds.top + (targetRow - sourceRow) * stepY
        return Rect(
            left = left,
            top = top,
            right = left + sourceBounds.width,
            bottom = top + sourceBounds.height
        )
    }

    fun closeViewer(
        startOffset: Offset = Offset.Zero,
        startScale: Float = 1f,
        startBackdropAlpha: Float = 1f,
        startRotationZ: Float = 0f,
        startRotationX: Float = 0f,
        previewBitmap: Bitmap? = null
    ) {
        if (mediaCloseTransition != null || viewerCloseInProgress) return
        val openSpec = mediaOpenTransition
        if (openSpec != null) {
            mediaOpenTransition = null
            mediaCloseTransitionKey += 1
            val closeBounds = if (openSpec.tileBounds.isUsableTransitionBounds()) {
                openSpec.tileBounds
            } else {
                viewerReturnFallbackBounds.takeIf { it.isUsableTransitionBounds() } ?: returnBoundsForMedia(openSpec.mediaItem)
            }
            if (closeBounds.isUsableTransitionBounds()) {
                mediaCloseTransition = MediaCloseTransitionSpec(
                    key = mediaCloseTransitionKey,
                    mediaItem = openSpec.mediaItem,
                    tileBounds = closeBounds,
                    startOffset = startOffset,
                    startScale = startScale.coerceIn(0.68f, 1f),
                    startBackdropAlpha = startBackdropAlpha.coerceIn(0f, 1f),
                    startRotationZ = startRotationZ,
                    startRotationX = startRotationX,
                    previewBitmap = previewBitmap ?: openSpec.previewBitmap,
                    targetBitmap = DisplayedBitmapCache.getForSource(openSpec.mediaItem.contentUri, openSpec.sharedElementKey)
                        ?: DisplayedBitmapCache.getSmallest(openSpec.mediaItem.contentUri)
                )
                viewerCloseInProgress = false
            } else {
                clearViewerAfterClose()
            }
            return
        }
        val currentItem = viewerMediaItem
        if (currentItem == null) {
            clearViewerAfterClose()
            return
        }

        val supportsGridReveal =
            (destination == GalleryDestination.Main && selectedTab == GalleryTab.Photos) ||
                destination == GalleryDestination.AlbumDetail
        val knownBounds = mediaTileBounds[currentItem.id] ?: Rect.Zero
        val isDragDismiss = startOffset != Offset.Zero
        val gridViewport = mediaGridViewports[destination] ?: transitionRootBoundsInWindow
        val isKnownVisible = knownBounds.isVisibleGridReturnTarget(gridViewport)
        val needsGridReveal = supportsGridReveal && !isKnownVisible

        val performClose = {
            viewerSharedElementKeyPrefix?.let { keyPrefix ->
                viewerSharedElementKey = "$keyPrefix-media-${currentItem.id}"
            }
            viewerVisible = false

            val calculatedReturnBounds = returnBoundsForMedia(currentItem)
            val targetBounds = when {
                supportsGridReveal -> {
                    mediaTileBounds[currentItem.id]
                        ?.takeIf { it.isVisibleGridReturnTarget(gridViewport) }
                        ?: Rect.Zero
                }
                isKnownVisible -> knownBounds
                calculatedReturnBounds.isUsableTransitionBounds() -> calculatedReturnBounds
                isDragDismiss -> {
                    val originX = if (transitionRootBoundsInWindow.isUsableTransitionBounds()) transitionRootBoundsInWindow.left else 0f
                    val originY = if (transitionRootBoundsInWindow.isUsableTransitionBounds()) transitionRootBoundsInWindow.top else 0f
                    val rootWidth = transitionRootBoundsInWindow.width.takeIf { it > 0f } ?: 1080f
                    val rootHeight = transitionRootBoundsInWindow.height.takeIf { it > 0f } ?: 1920f
                    Rect(
                        left = originX + rootWidth * 0.15f,
                        top = originY + rootHeight + 120f,
                        right = originX + rootWidth * 0.85f,
                        bottom = originY + rootHeight + 120f + (rootHeight * 0.4f)
                    )
                }
                else -> viewerReturnFallbackBounds
            }
            if (targetBounds.isUsableTransitionBounds()) {
                mediaCloseTransitionKey += 1
                mediaCloseTransition = MediaCloseTransitionSpec(
                    key = mediaCloseTransitionKey,
                    mediaItem = currentItem,
                    tileBounds = targetBounds,
                    startOffset = startOffset,
                    startScale = startScale.coerceIn(0.68f, 1f),
                    startBackdropAlpha = startBackdropAlpha.coerceIn(0f, 1f),
                    startRotationZ = startRotationZ,
                    startRotationX = startRotationX,
                    previewBitmap = previewBitmap,
                    targetBitmap = DisplayedBitmapCache.getForSource(currentItem.contentUri,
                        viewerSharedElementKeyPrefix?.let { "$it-media-${currentItem.id}" })
                        ?: DisplayedBitmapCache.getSmallest(currentItem.contentUri)
                )
                viewerCloseInProgress = false
            } else {
                clearViewerAfterClose()
            }
        }

        if (needsGridReveal) {
            viewerCloseInProgress = true
            val closeRequestKey = mediaOpenTransitionKey
            val closeDestination = destination
            val closeTab = selectedTab
            prefetchScope.launch {
                if (viewerRevealMediaId == currentItem.id) {
                    viewerRevealMediaId = null
                    withFrameNanos { }
                }
                if (mediaTileBounds[currentItem.id]?.isVisibleGridReturnTarget(gridViewport) != true) {
                    mediaTileBounds.remove(currentItem.id)
                }
                viewerRevealMediaId = currentItem.id
                val revealListState = when {
                    destination == GalleryDestination.Main && selectedTab == GalleryTab.Photos -> photosListState
                    destination == GalleryDestination.AlbumDetail -> albumDetailListState
                    else -> null
                }
                var previousBounds = Rect.Zero
                var stableFrames = 0
                withTimeoutOrNull(500L) {
                    while (stableFrames < 2) {
                        withFrameNanos { }
                        val revealedBounds = mediaTileBounds[currentItem.id] ?: Rect.Zero
                        val settled = revealListState?.isScrollInProgress != true
                        if (settled && revealedBounds.isVisibleGridReturnTarget(gridViewport) && revealedBounds == previousBounds) {
                            stableFrames += 1
                        } else {
                            stableFrames = 0
                        }
                        previousBounds = revealedBounds
                    }
                }
                if (mediaOpenTransitionKey != closeRequestKey) return@launch
                viewerRevealMediaId = null
                // Allow the reveal-only tracking state to leave composition before freezing the
                // immutable close target. This prevents a one-frame correction under the hero.
                withFrameNanos { }
                if (mediaOpenTransitionKey != closeRequestKey) return@launch
                val currentNavigation = navigationViewModel.uiState.value
                if (currentNavigation.destination != closeDestination || currentNavigation.selectedTab != closeTab ||
                    viewerMediaItem?.id != currentItem.id
                ) {
                    viewerCloseInProgress = false
                    return@launch
                }
                performClose()
            }
        } else {
            performClose()
        }
    }

    val activeMediaCloseTransitionKey = mediaCloseTransition?.key
    LaunchedEffect(activeMediaCloseTransitionKey, destination, selectedTab, photosListState) {
        if (
            activeMediaCloseTransitionKey != null &&
            destination == GalleryDestination.Main &&
            selectedTab == GalleryTab.Photos
        ) {
            snapshotFlow { photosListState.isScrollInProgress }.first { it }
            if (mediaCloseTransition?.key == activeMediaCloseTransitionKey) {
                // A fling invalidates the immutable target bounds used by the closing hero.
                // Remove it immediately instead of drawing a stale tile above the moving grid.
                clearViewerAfterClose()
            }
        }
    }

    fun advanceViewerAfterRemoval(mediaItem: MediaItem, direction: Int) {
        val currentItems = if (viewerMediaItems.isNotEmpty()) viewerMediaItems else visibleMedia
        val currentIndex = currentItems.indexOfFirst { it.id == mediaItem.id }
        val remainingItems = currentItems.filterNot { it.id == mediaItem.id }
        viewerMediaItems = remainingItems
        viewerMediaItem = nextMediaAfterDelete(
            remainingItems = remainingItems,
            deletedIndex = currentIndex,
            direction = direction
        )
        if (remainingItems.isEmpty()) {
            viewerVisible = false
        }
    }

    fun confirmLockedMediaRestore(pending: PendingLockedRestoreConfirmation) {
        pendingLockedRestoreConfirmation = null
        val viewerItem = pending.viewerDirection?.let { pending.mediaItems.firstOrNull() }
        unhideMediaItems(pending.mediaItems) { restoredIds ->
            val restoredViewerItem = viewerItem?.takeIf { it.id in restoredIds }
            if (restoredViewerItem != null) {
                advanceViewerAfterRemoval(restoredViewerItem, requireNotNull(pending.viewerDirection))
            }
        }
    }

    fun confirmLockMedia(pending: PendingLockConfirmation) {
        pendingLockConfirmation = null
        val mediaIds = pending.mediaItems.map { it.id }.toSet()
        if (mediaIds.isEmpty()) return
        selectedMediaIds = selectedMediaIds - mediaIds

        if (!hasHiddenPin) {
            pendingLockedMediaIds = pendingLockedMediaIds + mediaIds
            lockedSecurityViewModel.lock(if (mediaIds.size == 1) {
                "Set a PIN to lock this item."
            } else {
                String.format(Locale.getDefault(), "Set a PIN to lock %1$,d selected items.", mediaIds.size)
            })
            if (pending.viewerMediaId != null) viewerVisible = false
            navigationViewModel.openOverlay(
                destination = GalleryDestination.LockedMedia,
                destinationTab = GalleryTab.Albums
            )
            return
        }

        lockMediaItems(pending.mediaItems) {
            pending.viewerMediaId?.let { viewerMediaId ->
                pending.mediaItems.firstOrNull { it.id == viewerMediaId }?.let { mediaItem ->
                    advanceViewerAfterRemoval(mediaItem, pending.viewerDirection)
                }
            }
        }
    }

    fun completeMediaStoreWrite(action: PendingMediaStoreWriteAction) {
        if (action.fromReview) reviewTrashInFlight = false
        val mediaIds = action.mediaItems.map { it.id }.toSet()
        if (mediaIds.isEmpty()) return
        if (action.mode == MediaStoreWriteMode.MoveToAlbum) {
            val albumName = action.targetAlbumName.orEmpty()
            prefetchScope.launch {
                val moved = withContext(Dispatchers.IO) {
                    mediaStoreWriteRepository.moveToAlbum(
                        mediaItems = action.mediaItems,
                        albumName = albumName,
                        targetRelativePath = action.targetAlbumRelativePath
                    )
                }
                mediaViewModel.finishAppMediaStoreWrite()
                mediaViewModel.applyMovedItems(moved,
                    moveTargetAlbums.firstOrNull { it.second.trimEnd('/') == action.targetAlbumRelativePath?.trimEnd('/') }?.first?.id,
                    action.targetAlbumRelativePath)
                if (moved.isNotEmpty()) {
                    pendingAlbumName = null
                    albumCreationSelectedIds = emptySet()
                    selectedMediaIds = emptySet()
                    if (action.returnToAlbumsAfterMove) {
                        navigationViewModel.openTab(GalleryTab.Albums)
                    }
                }
                if (moved.size < action.mediaItems.size) android.widget.Toast.makeText(context,
                    "${action.mediaItems.size - moved.size} item(s) could not be moved. They remain in their original folder.", android.widget.Toast.LENGTH_LONG).show()
                mediaViewModel.requestFullRefresh()
            }
            return
        }

        when (action.mode) {
            MediaStoreWriteMode.Trash -> {
                optimisticRemovedMediaIds = optimisticRemovedMediaIds + mediaIds
                if (action.fromReview) reviewTrashReceipt = mediaIds
                selectedMediaIds = selectedMediaIds - mediaIds
                if (action.fromViewer && !action.uiRemovalApplied) {
                    action.mediaItems.firstOrNull()?.let { mediaItem ->
                        advanceViewerAfterRemoval(mediaItem, action.viewerDirection)
                    }
                }
            }
            MediaStoreWriteMode.RestoreFromTrash -> {
                optimisticRemovedMediaIds = optimisticRemovedMediaIds - mediaIds
                reviewTrashReceipt = reviewTrashReceipt - mediaIds
                recentlyDeletedMedia = recentlyDeletedRepository.restore(mediaIds)
                if (action.fromViewer) {
                    action.mediaItems.firstOrNull()?.let { mediaItem ->
                        advanceViewerAfterRemoval(mediaItem, action.viewerDirection)
                    }
                }
            }
            MediaStoreWriteMode.DeleteForever -> {
                val deleteState = recentlyDeletedRepository.deleteForever(mediaIds)
                recentlyDeletedMedia = deleteState.deletedMedia
                permanentlyDeletedMediaIds = deleteState.permanentlyDeletedMediaIds
                favoriteMediaIds = favoritesRepository.removeFavorites(mediaIds)
                selectedMediaIds = selectedMediaIds - mediaIds
                if (action.fromViewer && !action.uiRemovalApplied) {
                    action.mediaItems.firstOrNull()?.let { mediaItem ->
                        advanceViewerAfterRemoval(mediaItem, action.viewerDirection)
                    }
                }
            }
            MediaStoreWriteMode.DeleteLockedOriginals -> Unit
            MediaStoreWriteMode.MoveToAlbum -> Unit

        }
        if (action.mode == MediaStoreWriteMode.DeleteLockedOriginals) {
            mediaViewModel.requestQuickRefresh()
        } else {
            mediaViewModel.requestFullRefresh()
        }
    }

    fun rollbackOptimisticMediaRemoval(action: PendingMediaStoreWriteAction) {
        if (action.fromReview) reviewTrashInFlight = false
        if (!action.uiRemovalApplied) return
        val mediaIds = action.mediaItems.mapTo(linkedSetOf()) { it.id }
        optimisticRemovedMediaIds = optimisticRemovedMediaIds - mediaIds
        selectedMediaIds = selectedMediaIds + action.selectedMediaIdsBeforeRemoval

        if (action.fromViewer) {
            val restoredItem = action.mediaItems.firstOrNull() ?: return
            if (viewerMediaItems.none { it.id == restoredItem.id }) {
                val restoredItems = viewerMediaItems.toMutableList()
                restoredItems.add(
                    index = action.viewerIndexBeforeRemoval.coerceIn(0, restoredItems.size),
                    element = restoredItem
                )
                viewerMediaItems = restoredItems
            }
            viewerMediaItem = restoredItem
            viewerVisible = true
        }
        mediaViewModel.requestQuickRefresh()
    }

    fun rollbackCancelledLockedMedia(action: PendingMediaStoreWriteAction) {
        if (action.mode != MediaStoreWriteMode.DeleteLockedOriginals) return
        prefetchScope.launch {
            val execution = withContext(Dispatchers.IO) {
                lockedMediaOperations.resolveOriginalRemoval(
                    importedIds = action.mediaItems.mapTo(linkedSetOf()) { it.id },
                    result = LockedMediaOriginalRemovalResult.CancelledOrFailed
                )
            }
            execution.updatedHiddenMediaIds?.let { hiddenMediaIds = it }
            if (execution.resolution.rollbackIds.isNotEmpty()) {
                vaultRefreshKey += 1
            }
            val rollbackCount = execution.resolution.rollbackIds.size
            val committedCount = execution.resolution.committedIds.size
            lockedSecurityViewModel.showMessage(
                when {
                    rollbackCount > 0 && committedCount > 0 ->
                        "%1$,d item(s) were not moved; %2$,d remain safely locked."
                            .format(rollbackCount, committedCount)
                    rollbackCount > 0 ->
                        "Original removal was cancelled, so those items were not moved to Locked Media."
                    else ->
                        "The public original was already gone, so the encrypted copy remains in Locked Media."
                }
            )
            mediaViewModel.requestQuickRefresh()
        }
    }
    fun completeMediaStoreFallback(action: PendingMediaStoreWriteAction) {
        prefetchScope.launch {
            when (action.mode) {
                MediaStoreWriteMode.Trash -> {
                    recentlyDeletedMedia = recentlyDeletedRepository.markDeleted(action.mediaItems.map { it.id })
                    mediaViewModel.finishAppMediaStoreWrite()
                    completeMediaStoreWrite(action)
                }
                MediaStoreWriteMode.RestoreFromTrash -> {
                    mediaViewModel.finishAppMediaStoreWrite()
                    completeMediaStoreWrite(action)
                }
                MediaStoreWriteMode.DeleteForever -> {
                    val deleted = withContext(Dispatchers.IO) {
                        mediaStoreWriteRepository.deleteDirectly(action.mediaItems)
                    }
                    mediaViewModel.finishAppMediaStoreWrite()
                    if (deleted) {
                        completeMediaStoreWrite(action)
                    } else {
                        rollbackOptimisticMediaRemoval(action)
                        lockedSecurityViewModel.showMessage(
                            "Android did not allow those items to be deleted. Nothing was removed."
                        )
                        mediaViewModel.requestFullRefresh()
                    }
                }
                MediaStoreWriteMode.DeleteLockedOriginals -> {
                    val originalsRemoved = withContext(Dispatchers.IO) {
                        mediaStoreWriteRepository.deleteDirectly(action.mediaItems)
                    }
                    mediaViewModel.finishAppMediaStoreWrite()
                    if (originalsRemoved) {
                        completeMediaStoreWrite(action)
                    } else {
                        rollbackCancelledLockedMedia(action)
                    }
                }
                MediaStoreWriteMode.MoveToAlbum -> {
                    completeMediaStoreWrite(action)
                }
            }
        }
    }

    fun completeOneTapMediaStoreWrite(action: PendingMediaStoreWriteAction) {
        if (action.mode == MediaStoreWriteMode.MoveToAlbum) {
            completeMediaStoreWrite(action)
            return
        }
        prefetchScope.launch {
            val succeeded = withContext(Dispatchers.IO) {
                when (action.mode) {
                    MediaStoreWriteMode.Trash -> mediaStoreWriteRepository.setTrashedDirectly(action.mediaItems, true)
                    MediaStoreWriteMode.RestoreFromTrash -> mediaStoreWriteRepository.setTrashedDirectly(action.mediaItems, false)
                    MediaStoreWriteMode.DeleteForever,
                    MediaStoreWriteMode.DeleteLockedOriginals -> mediaStoreWriteRepository.deleteDirectly(action.mediaItems)
                    MediaStoreWriteMode.MoveToAlbum -> true
                }
            }
            if (succeeded) {
                mediaViewModel.finishAppMediaStoreWrite()
                completeMediaStoreWrite(action)
            } else {
                launchSystemMediaStoreWrite(action)
            }
        }
    }

    val mediaStoreWriteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val action = pendingMediaStoreWriteAction
        pendingMediaStoreWriteAction = null
        // A successful write grant is only the beginning of an album move's actual IO.
        if (result.resultCode != Activity.RESULT_OK || action?.mode != MediaStoreWriteMode.MoveToAlbum) {
            mediaViewModel.finishAppMediaStoreWrite()
        }
        if (result.resultCode == Activity.RESULT_OK && action != null) {
            completeMediaStoreWrite(action)
        } else if (action != null) {
            rollbackOptimisticMediaRemoval(action)
            rollbackCancelledLockedMedia(action)
        }
    }

    launchSystemMediaStoreWrite = { action ->
        val request = when (action.mode) {
            MediaStoreWriteMode.Trash -> mediaStoreWriteRepository.createTrashRequest(action.mediaItems, trashed = true)
            MediaStoreWriteMode.RestoreFromTrash -> mediaStoreWriteRepository.createTrashRequest(action.mediaItems, trashed = false)
            MediaStoreWriteMode.DeleteForever,
            MediaStoreWriteMode.DeleteLockedOriginals -> mediaStoreWriteRepository.createDeleteRequest(action.mediaItems)
            MediaStoreWriteMode.MoveToAlbum -> mediaStoreWriteRepository.createWriteRequest(action.mediaItems)
        }
        if (request != null) {
            pendingMediaStoreWriteAction = action
            mediaStoreWriteLauncher.launch(request)
        } else {
            completeMediaStoreFallback(action)
        }
    }

    launchMediaStoreWrite = { requestedAction ->
        val action = requestedAction.copy(mediaItems = expandMediaBundles(requestedAction.mediaItems))
        mediaViewModel.beginAppMediaStoreWrite()
        if (mediaManagementAccessStatus.isGranted) {
            completeOneTapMediaStoreWrite(action)
        } else {
            launchSystemMediaStoreWrite(action)
        }
    }
    fun hideMedia(mediaItem: MediaItem, direction: Int) {
        pendingLockConfirmation = PendingLockConfirmation(
            mediaItems = listOf(mediaItem),
            viewerMediaId = mediaItem.id,
            viewerDirection = direction
        )
    }
    fun completeMediaDelete(mediaItem: MediaItem, direction: Int) {
        recentlyDeletedMedia = recentlyDeletedRepository.markDeleted(mediaItem.id)
        selectedMediaIds = selectedMediaIds - mediaItem.id
        advanceViewerAfterRemoval(mediaItem, direction)
    }

    fun isVaultMedia(mediaItem: MediaItem): Boolean {
        return mediaItem.id in hiddenMediaIds || storedLockedMediaById.containsKey(mediaItem.id) ||
            mediaItem.contentUri?.authority == LockedMediaVaultRepository.vaultAuthority(context)
    }

    fun softDeleteLockedMediaItems(
        mediaItems: List<MediaItem>,
        viewerDirection: Int? = null
    ) {
        if (mediaItems.isEmpty()) return
        val mediaIds = mediaItems.map { it.id }
        recentlyDeletedMedia = recentlyDeletedRepository.markDeleted(mediaIds)
        // Older hidden rows without an encrypted record still need their private marker.
        hiddenMediaIds = hiddenMediaRepository.setMediaHidden(mediaIds.filterTo(mutableSetOf()) { it in storedLockedMediaById }, false)
        selectedMediaIds = selectedMediaIds - mediaIds.toSet()
        viewerDirection?.let { direction ->
            mediaItems.firstOrNull()?.let { advanceViewerAfterRemoval(it, direction) }
        }
    }

    fun restoreVaultDeletedMediaItems(
        mediaItems: List<MediaItem>,
        viewerDirection: Int? = null
    ) {
        if (mediaItems.isEmpty() || !privateTrashAvailable) return
        val mediaIds = mediaItems.map { it.id }.toSet()
        recentlyDeletedMedia = recentlyDeletedRepository.restore(mediaIds)
        hiddenMediaIds = hiddenMediaRepository.setMediaHidden(mediaIds, true)
        selectedMediaIds = selectedMediaIds - mediaIds
        viewerDirection?.let { direction ->
            mediaItems.firstOrNull()?.let { advanceViewerAfterRemoval(it, direction) }
        }
    }

    fun permanentlyDeleteVaultMediaItems(
        mediaItems: List<MediaItem>,
        viewerDirection: Int? = null
    ) {
        if (mediaItems.isEmpty() || !privateTrashAvailable) return
        prefetchScope.launch {
            val mediaIds = mediaItems.map { it.id }.toSet()
            withContext(Dispatchers.IO) {
                mediaIds.forEach(lockedVaultRepository::delete)
            }
            val deleteState = recentlyDeletedRepository.deleteForever(mediaIds)
            recentlyDeletedMedia = deleteState.deletedMedia
            permanentlyDeletedMediaIds = deleteState.permanentlyDeletedMediaIds
            favoriteMediaIds = favoritesRepository.removeFavorites(mediaIds)
            hiddenMediaIds = hiddenMediaRepository.setMediaHidden(mediaIds, false)
            selectedMediaIds = selectedMediaIds - mediaIds
            vaultRefreshKey += 1
            viewerDirection?.let { direction ->
                mediaItems.firstOrNull()?.let { advanceViewerAfterRemoval(it, direction) }
            }
        }
    }

    fun confirmPendingDelete(pending: PendingDeleteConfirmation) {
        pendingDeleteConfirmation = null
        when (pending) {
            is PendingDeleteConfirmation.MediaStore -> {
                var action = pending.action
                if (action.fromReview) reviewTrashInFlight = true
                // Review choices are pruned when items leave the library. Preserve them
                // until the write succeeds, including when Android asks for consent.
                val canApplyImmediately = !action.fromReview &&
                    shouldApplyOptimisticMediaRemoval(mediaManagementAccessStatus.isGranted, action.mode)
                if (canApplyImmediately) {
                    val mediaIds = action.mediaItems.mapTo(linkedSetOf()) { it.id }
                    val selectedIdsBeforeRemoval = selectedMediaIds.intersect(mediaIds)
                    val viewerIndex = if (action.fromViewer) {
                        viewerMediaItems.indexOfFirst { it.id in mediaIds }
                    } else {
                        -1
                    }
                    if (action.mode == MediaStoreWriteMode.Trash) {
                        optimisticRemovedMediaIds = optimisticRemovedMediaIds + mediaIds
                    }
                    selectedMediaIds = selectedMediaIds - mediaIds
                    if (action.fromViewer) {
                        action.mediaItems.firstOrNull()?.let { mediaItem ->
                            advanceViewerAfterRemoval(mediaItem, action.viewerDirection)
                        }
                    }
                    action = action.copy(
                        uiRemovalApplied = true,
                        viewerIndexBeforeRemoval = viewerIndex,
                        selectedMediaIdsBeforeRemoval = selectedIdsBeforeRemoval
                    )
                }
                launchMediaStoreWrite(action)
            }
            is PendingDeleteConfirmation.Locked -> {
                softDeleteLockedMediaItems(pending.mediaItems, pending.viewerDirection)
            }
            is PendingDeleteConfirmation.VaultForever -> {
                permanentlyDeleteVaultMediaItems(pending.mediaItems, pending.viewerDirection)
            }
        }
    }

    fun requestMediaStoreDeleteConfirmation(action: PendingMediaStoreWriteAction, alwaysConfirm: Boolean = false) {
        if (action.mediaItems.isEmpty()) return
        val expanded = action.copy(mediaItems = expandMediaBundles(action.mediaItems))
        val pending = PendingDeleteConfirmation.MediaStore(expanded)
        if (!alwaysConfirm && !settings.confirmBeforeTrash &&
            mediaManagementAccessStatus.isGranted &&
            expanded.mode == MediaStoreWriteMode.Trash
        ) {
            confirmPendingDelete(pending)
        } else {
            pendingDeleteConfirmation = pending
        }
    }

    fun requestMediaDelete(mediaItem: MediaItem, direction: Int) {
        if (viewerActionMode == ViewerActionMode.Locked && lockedSecurityUiState.isDecoy) return
        when {
            viewerActionMode == ViewerActionMode.RecentlyDeleted ||
                (destination == GalleryDestination.RecentlyDeleted && recentlyDeletedMedia.containsKey(mediaItem.id)) -> {
                pendingDeleteConfirmation = if (isVaultMedia(mediaItem)) {
                    PendingDeleteConfirmation.VaultForever(
                        mediaItems = listOf(mediaItem),
                        viewerDirection = direction
                    )
                } else {
                    PendingDeleteConfirmation.MediaStore(
                        PendingMediaStoreWriteAction(
                            mode = MediaStoreWriteMode.DeleteForever,
                            mediaItems = listOf(mediaItem),
                            viewerDirection = direction,
                            fromViewer = true
                        )
                    )
                }
            }
            viewerActionMode == ViewerActionMode.Locked -> {
                pendingDeleteConfirmation = PendingDeleteConfirmation.Locked(
                    mediaItems = listOf(mediaItem),
                    viewerDirection = direction
                )
            }
            else -> requestMediaStoreDeleteConfirmation(
                PendingMediaStoreWriteAction(
                    mode = MediaStoreWriteMode.Trash,
                    mediaItems = listOf(mediaItem),
                    viewerDirection = direction,
                    fromViewer = true
                )
            )
        }
    }

    fun setMediaFavorite(mediaItem: MediaItem, favorite: Boolean) {
        favoriteMediaIds = favoritesRepository.setFavorite(mediaItem.id, favorite)
    }
    fun toggleMediaSelection(mediaItem: MediaItem) {
        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
        selectedMediaIds = if (selectedMediaIds.contains(mediaItem.id)) {
            selectedMediaIds - mediaItem.id
        } else {
            selectedMediaIds + mediaItem.id
        }
    }

    fun selectMedia(mediaItems: List<MediaItem>) {
        selectedMediaIds = selectedMediaIds + mediaItems.map { it.id }
    }

    fun clearMediaSelection() {
        selectedMediaIds = emptySet()
    }

    fun chooseAlbumForSelectedMedia() {
        if (selectedMediaItems.isNotEmpty()) {
            pendingMoveMediaItems = selectedMediaItems
        }
    }

    fun deleteSelectedMedia() {
        if (selectedMediaItems.isEmpty()) return
        requestMediaStoreDeleteConfirmation(
            PendingMediaStoreWriteAction(MediaStoreWriteMode.Trash, selectedMediaItems)
        )
    }

    fun requestShare(items: List<MediaItem>) { pendingShareItems = items.filter { it.contentUri != null }.distinctBy { it.id } }
    fun shareSelectedMedia() { requestShare(selectedMediaItems) }

    fun compareSelectedMedia() {
        if (selectedMediaItems.size == 2) {
            comparisonPair = selectedMediaItems[0] to selectedMediaItems[1]
        }
    }

    fun collageSelectedMedia() {
        val photos = selectedMediaItems.filter { !it.isVideo }.take(6)
        if (photos.size >= 2) {
            collageInitialIds = photos.map { it.id }
            collageVisible = true
        }
    }

    fun editPhoto(mediaItem: MediaItem) {
        if (mediaItem.contentUri == null) return
        editorEntryBitmap = DisplayedBitmapCache.getForSource(mediaItem.contentUri, viewerSharedElementKey)
            ?: DisplayedBitmapCache.get(mediaItem.contentUri)
            ?: DisplayedBitmapCache.get(mediaItem.previewUri)
        navigationViewModel.openEditor()
        editorViewerSession = viewerMediaItem?.let { currentViewerItem ->
            ViewerSessionSnapshot(
                mediaItem = currentViewerItem,
                mediaItems = viewerMediaItems,
                sharedElementKey = viewerSharedElementKey,
                sharedElementKeyPrefix = viewerSharedElementKeyPrefix,
                actionMode = viewerActionMode,
                returnFallbackBounds = viewerReturnFallbackBounds,
                sourceMediaId = viewerSourceMediaId,
                sourceMediaIds = viewerSourceMediaIds,
                sourceBounds = viewerSourceBounds,
                sourceGridColumns = viewerSourceGridColumns
            )
        }
        clearViewerAfterClose()
        editingMediaItem = mediaItem
    }



    fun performViewerRestore(mediaItem: MediaItem, direction: Int) {
        if (viewerActionMode == ViewerActionMode.Locked && lockedSecurityUiState.isDecoy) return
        when (viewerActionMode) {
            ViewerActionMode.RecentlyDeleted -> {
                if (isVaultMedia(mediaItem)) {
                    restoreVaultDeletedMediaItems(listOf(mediaItem), direction)
                } else {
                    launchMediaStoreWrite(
                        PendingMediaStoreWriteAction(
                            mode = MediaStoreWriteMode.RestoreFromTrash,
                            mediaItems = listOf(mediaItem),
                            viewerDirection = direction,
                            fromViewer = true
                        )
                    )
                }
            }
            ViewerActionMode.Locked -> {
                requestLockedMediaRestore(listOf(mediaItem), viewerDirection = direction)
            }
            ViewerActionMode.Normal -> Unit
        }
    }

    fun restoreViewerMedia(mediaItem: MediaItem, direction: Int) {
        if (viewerActionMode == ViewerActionMode.RecentlyDeleted) pendingTrashViewerRestore = mediaItem to direction
        else performViewerRestore(mediaItem, direction)
    }

    fun restoreDeletedMediaItems(entries: List<RecentlyDeletedMedia>) {
        if (entries.isEmpty()) return
        val mediaItems = entries.map { it.mediaItem }
        val (vaultItems, mediaStoreItems) = mediaItems.partition(::isVaultMedia)
        restoreVaultDeletedMediaItems(vaultItems)
        if (mediaStoreItems.isNotEmpty()) {
            launchMediaStoreWrite(
                PendingMediaStoreWriteAction(MediaStoreWriteMode.RestoreFromTrash, mediaStoreItems)
            )
        }
    }

    fun deleteDeletedMediaItems(entries: List<RecentlyDeletedMedia>) {
        if (entries.isEmpty()) return
        val mediaItems = entries.map { it.mediaItem }
        val (vaultItems, mediaStoreItems) = mediaItems.partition(::isVaultMedia)
        permanentlyDeleteVaultMediaItems(vaultItems)
        if (mediaStoreItems.isNotEmpty()) {
            launchMediaStoreWrite(
                PendingMediaStoreWriteAction(MediaStoreWriteMode.DeleteForever, mediaStoreItems)
            )
        }
    }

    val mediaTransitionIdle by remember {
        derivedStateOf { pendingMediaOpenKey == null && mediaOpenTransition == null && mediaCloseTransition == null }
    }
    val navigationTransitionIdle by remember {
        derivedStateOf { albumTransition == null && mediaTransitionIdle }
    }
    fun backAction() = resolveGalleryBackAction(
        destination = destination,
        selectedTab = selectedTab,
        viewerVisible = viewerVisible && viewerMediaItem != null,
        viewerClosing = viewerCloseInProgress,
        albumTransitionActive = albumTransition != null,
        albumTransitionCanCancel = albumTransition?.mode == AlbumTransitionMode.Opening,
        mediaTransitionActive = pendingMediaOpenKey != null || mediaOpenTransition != null || mediaCloseTransition != null,
        mediaTransitionCanCancel = pendingMediaOpenKey != null || mediaOpenTransition != null,
        hasSelection = selectedMediaIds.isNotEmpty()
    )

    fun performGalleryBack(action: GalleryBackAction) {
        when (action) {
            GalleryBackAction.System,
            GalleryBackAction.BlockTransition -> Unit
            GalleryBackAction.CloseViewer -> {
                closeViewer(
                    startOffset = Offset.Zero,
                    startScale = 1f,
                    startBackdropAlpha = 1f
                )
            }
            GalleryBackAction.CancelAlbumOpen -> {
                closeAlbumDetail()
            }
            GalleryBackAction.CancelMediaOpen -> {
                val openSpec = mediaOpenTransition
                if (openSpec != null && openSpec.tileBounds.isUsableTransitionBounds()) {
                    mediaOpenTransition = null
                    mediaCloseTransitionKey += 1
                    mediaCloseTransition = MediaCloseTransitionSpec(
                        key = mediaCloseTransitionKey,
                        mediaItem = openSpec.mediaItem,
                        tileBounds = openSpec.tileBounds,
                        startOffset = Offset.Zero,
                        startScale = 1f,
                        startBackdropAlpha = 1f
                    )
                    viewerCloseInProgress = false
                } else {
                    mediaOpenTransition = null
                    clearViewerAfterClose()
                }
            }
            GalleryBackAction.ClearSelection -> clearMediaSelection()
            GalleryBackAction.OpenPhotos -> openPhotos()
            GalleryBackAction.CloseAlbumDetail -> closeAlbumDetail()
            GalleryBackAction.ReturnToAlbums -> {
                if (destination == GalleryDestination.LockedMedia) {
                    closeLockedMedia()
                } else {
                    returnFromOverlay(GalleryTab.Albums)
                }
            }
            GalleryBackAction.ReturnToMenu -> returnFromOverlay(GalleryTab.Menu)
            GalleryBackAction.CancelAlbumCreator -> cancelAlbumCreator()
            GalleryBackAction.ClosePhotoEditor -> closePhotoEditor()
        }
    }

    // A canceled edge gesture must not mutate the scene or rebuild the large grids.
    // Android owns its edge indicator; the app starts its return motion on commit.
    val photoReviewHandlesBack = destination == GalleryDestination.PhotoReview && !viewerVisible && navigationTransitionIdle
    GalleryBackHandler(::backAction, photoReviewHandlesBack, peopleGridOpen && destination == GalleryDestination.Main) { action ->
        if (action == GalleryBackAction.System && peopleGridOpen) {
            showAllPeople = false
        } else {
            performGalleryBack(action)
        }
    }
    val mediaAccessNotice: (@Composable () -> Unit)? = when {
        !mediaAccess.hasAccess -> {
            {
                MediaAccessNotice(
                    message = if (showPermissionSettings) "Allow photos and videos in app permissions."
                        else "Allow access to show your photos and videos.",
                    actionLabel = if (showPermissionSettings) "Open settings" else "Allow",
                    onRequestAccess = {
                        if (showPermissionSettings) {
                            context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)))
                        } else permissionLauncher.launch(MediaPermissions.requestPermissions())
                    }
                )
            }
        }
        mediaAccess.isLimited -> {
            {
                MediaAccessNotice(
                    message = "Showing selected photos only. Allow all photos to include your full gallery.",
                    actionLabel = "Allow all",
                    onRequestAccess = {
                        permissionLauncher.launch(MediaPermissions.requestPermissions())
                    }
                )
            }
        }
        else -> null
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                try {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                            com.example.nativegallery.data.PhotoAnalysisWork.setTouching(event.changes.any { it.pressed })
                        }
                    }
                } finally { com.example.nativegallery.data.PhotoAnalysisWork.setTouching(false) }
            }
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        val density = LocalDensity.current
        val rootWidthPx = with(density) { maxWidth.toPx() }
        val rootHeightPx = with(density) { maxHeight.toPx() }
        val foldSafeInsetsPx = remember(rootWidthPx, rootHeightPx, separatingFoldBounds) {
            separatingFoldBounds?.let { foldBounds ->
                gallerySafePaneInsets(
                    rootWidthPx = rootWidthPx,
                    rootHeightPx = rootHeightPx,
                    foldLeftPx = foldBounds.left.toFloat(),
                    foldTopPx = foldBounds.top.toFloat(),
                    foldRightPx = foldBounds.right.toFloat(),
                    foldBottomPx = foldBounds.bottom.toFloat()
                )
            } ?: GallerySafePaneInsetsPx()
        }
        val foldStartPadding = with(density) { foldSafeInsetsPx.start.toDp() }
        val foldTopPadding = with(density) { foldSafeInsetsPx.top.toDp() }
        val foldEndPadding = with(density) { foldSafeInsetsPx.end.toDp() }
        val foldBottomPadding = with(density) { foldSafeInsetsPx.bottom.toDp() }
        val safeContentWidth = (maxWidth - foldStartPadding - foldEndPadding).coerceAtLeast(1.dp)
        val safeContentHeight = (maxHeight - foldTopPadding - foldBottomPadding).coerceAtLeast(1.dp)
        val adaptivePolicy = remember(safeContentWidth, safeContentHeight) {
            galleryAdaptivePolicy(safeContentWidth.value, safeContentHeight.value)
        }
        val adaptivePhotoColumns = (
            settings.gridDensity.photoColumns + adaptivePolicy.photoColumnBoost
        ).coerceIn(1, 10)
        val adaptiveHeroHeight = when (adaptivePolicy.widthClass) {
            GalleryWindowWidthClass.Compact -> 176.dp
            GalleryWindowWidthClass.Medium -> 196.dp
            GalleryWindowWidthClass.Expanded -> 220.dp
        }

        androidx.compose.runtime.CompositionLocalProvider(
            LocalDepartingMediaIds provides remember(animatedVisibleMedia.departing, animatedAlbumMedia.departing) {
                animatedVisibleMedia.departing + animatedAlbumMedia.departing
            },
            LocalArrivingMediaIds provides remember(animatedVisibleMedia.arriving, animatedAlbumMedia.arriving) {
                animatedVisibleMedia.arriving + animatedAlbumMedia.arriving
            },
            LocalMediaRefreshMotion provides remember { MediaRefreshMotion() },
            LocalAlbumTransitionSources provides albumTransitionSources,
            com.example.nativegallery.ui.components.LocalGridScrolling provides gridScrolling
        ) {
        SharedTransitionLayout(
            modifier = Modifier
                .padding(
                    start = foldStartPadding,
                    top = foldTopPadding,
                    end = foldEndPadding,
                    bottom = foldBottomPadding
                )
                .fillMaxSize()
                .onGloballyPositioned { transitionRootBoundsInWindow = it.boundsInWindow() }
        ) {
            val sharedTransitionScope = this

            AnimatedVisibility(
                visible = true,
                enter = EnterTransition.None,
                exit = ExitTransition.None,
                label = "gallery content visibility"
            ) {
                val galleryVisibilityScope = this

                Scaffold(
                    modifier = Modifier.fillMaxSize().nestedScroll(navigationScrollConnection),
                    containerColor = MaterialTheme.colorScheme.background,
                    bottomBar = {
                        if (!adaptivePolicy.useNavigationRail) {
                            val closingAlbum = albumTransition?.takeIf { it.mode == AlbumTransitionMode.Closing }
                            val shouldShowBottomBar = (destination == GalleryDestination.Main ||
                                (destination == GalleryDestination.AlbumDetail && closingAlbum != null)) && !peopleGridOpen &&
                                (mainNavigationChromeReady || closingAlbum != null) &&
                                selectedMediaIds.isEmpty() &&
                                !viewerVisible &&
                                !privateSharingVisible &&
                                !collageVisible &&
                                comparisonPair == null &&
                                (navigationTransitionIdle || closingAlbum != null || mediaCloseTransition?.mediaItem?.isVideo == true)
                            val barRevealStart = rootHeightPx - with(density) { 110.dp.toPx() }
                            val barRevealEnd = rootHeightPx - with(density) { 24.dp.toPx() }
                            val crossing = albumTransition?.takeIf {
                                bottomNavigationVisible && !peopleGridOpen &&
                                    it.tileBounds.bottom - transitionRootBoundsInWindow.top >= barRevealStart
                            }
                            GalleryBottomBar(
                                selectedTab = selectedTab,
                                pager = mainPagerState,
                                crossingScope = sharedTransitionScope.takeIf { crossing != null },
                                crossingVisibility = crossing?.let { spec ->
                                    { albumBarVisibility(spec.motion.progress.value, spec.classicAnimation) }
                                },
                                visible = shouldShowBottomBar && bottomNavigationVisible,
                                albumMotionVisibility = if (!bottomNavigationVisible || peopleGridOpen || crossing != null) null
                                else closingAlbum?.let { closing -> {
                                    val source = closing.tileBounds.relativeToRoot(transitionRootBoundsInWindow, rootWidthPx, rootHeightPx)
                                    val bottom = albumContainerFrame(source, rootWidthPx, rootHeightPx, closing.motion.progress.value,
                                        smoothPacing = !closing.classicAnimation, centerCover = closing.centerCover).bounds.bottom
                                    1f - GalleryMotion.smoothstep(barRevealStart, barRevealEnd, bottom)
                                } },
                                onAlbumsLongPress = ::openLockedMedia,
                                onTabSelected = { tab -> if (albumTransition == null) selectMainTab(tab) }
                            )
                        }
                    }
                ) { innerPadding ->
                    Row(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            // Retain the real tab pages across folder/overlay visits. Recreating all
                            // three grids on every return competes with the closing hero animation.
                            // AlbumDetail has its own full-screen layer. Animating two empty
                            // scaffold destinations also ran a second transition and disposal
                            // after the cover landed, even with the same AnimatedContent key.
                            val overlayDestination = if (destination == GalleryDestination.AlbumDetail) {
                                GalleryDestination.Main
                            } else destination
                            val destinationTransition = updateTransition(overlayDestination, label = "gallery navigation")
                            val transitionActiveNow = destinationTransition.isRunning ||
                                destinationTransition.currentState != destinationTransition.targetState
                            SideEffect {
                                overlayTransitionRunning = transitionActiveNow
                            }
                            LaunchedEffect(destination, destinationTransition.currentState, destinationTransition.targetState, destinationTransition.isRunning) {
                                overlayTransitionRunning = destinationTransition.isRunning ||
                                    destinationTransition.currentState != destinationTransition.targetState
                                if (destination == GalleryDestination.LockedMedia ||
                                    destinationTransition.currentState == GalleryDestination.LockedMedia ||
                                    destinationTransition.targetState == GalleryDestination.LockedMedia
                                ) {
                                    lockedTransitionHeld = true
                                } else if (!destinationTransition.isRunning) {
                                    lockedTransitionHeld = false
                                }
                                if (!destinationTransition.isRunning && destinationTransition.currentState != GalleryDestination.PhotoEditor &&
                                    destinationTransition.targetState != GalleryDestination.PhotoEditor) {
                                    editingMediaItem = null
                                    editorEntryBitmap = null
                                }
                            }
                            val blockMainPointerInput by rememberUpdatedState(
                                destination != GalleryDestination.Main ||
                                    peopleGridOpen ||
                                    transitionActiveNow
                            )
                            val reviewTransition = destinationTransition.currentState == GalleryDestination.PhotoReview ||
                                destinationTransition.targetState == GalleryDestination.PhotoReview
                            val mainAlpha = destinationTransition.animateFloat(
                                transitionSpec = {
                                    when {
                                        targetState == GalleryDestination.Main -> MotionSpecs.AppleSpringSnappy
                                        else -> tween(120)
                                    }
                                },
                                label = "retained main alpha"
                            ) { if (it == GalleryDestination.Main) 1f else 0f }
                            val mainOffset = rememberRetainedMainPageOffset(
                                transition = destinationTransition,
                                albumNavigation = false,
                                useAlbumHero = false,
                                rootWidthPx = rootWidthPx
                            )
                            Box(
                                modifier = Modifier.fillMaxSize()
                                    .graphicsLayer {
                                        // The moving opaque page reveals the retained screen beneath it.
                                        // Fading both sides together exposes the empty scaffold mid-slide.
                                        alpha = when {
                                            reviewTransition -> 1f
                                            destination == GalleryDestination.AlbumDetail -> {
                                                val motion = albumTransition
                                                when {
                                                    motion == null -> {
                                                        val needsCover = albumClosePreparing &&
                                                            selectedAlbumId?.let(albumTransitionSources::get) == null
                                                        if (needsCover) 1f else 0f
                                                    }
                                                    motion.mode == AlbumTransitionMode.Closing &&
                                                        motion.source != null && motion.motion.fullyExpanded -> 0f
                                                    else -> 1f
                                                }
                                            }
                                            else -> mainAlpha.value
                                        }
                                        translationX = mainOffset.value * size.width / 10f
                                    }
                                    .then(
                                        if (destination != GalleryDestination.Main || peopleGridOpen) {
                                            Modifier.clearAndSetSemantics { }
                                        } else Modifier
                                    )
                                    .then(
                                        if (blockMainPointerInput) {
                                            Modifier.pointerInput(Unit) {
                                                awaitPointerEventScope {
                                                    while (true) {
                                                        awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                                            .changes.forEach { it.consume() }
                                                    }
                                                }
                                            }
                                        } else Modifier
                                    )
                            ) {
                                GalleryMainPane(
                                    useNavigationRail = adaptivePolicy.useNavigationRail,
                                    rail = { GalleryNavigationRail(selectedTab, ::selectMainTab) }
                                ) {
                                val tabFlingBehavior = PagerDefaults.flingBehavior(
                                    state = mainPagerState,
                                    snapAnimationSpec = spring(
                                        dampingRatio = 0.78f,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                                HorizontalPager(
                                    state = mainPagerState,
                                    modifier = Modifier.fillMaxSize(),
                                    beyondViewportPageCount = if (navigationPagesWarmed) 2 else 0,
                                    // The full-screen cover and the retained pane's input
                                    // shield already block gestures. Keep the pager stable at
                                    // the album handoff, including when Back reverses it.
                                    userScrollEnabled = inLibrary && mediaTransitionIdle && !peopleGridOpen,
                                    flingBehavior = tabFlingBehavior,
                                    key = { page -> pageToGalleryTab(page).name }
                                ) { page ->
                                    val tab = pageToGalleryTab(page)
                                    Box(
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        CompositionLocalProvider(LocalGridPrefetchEnabled provides
                                            (!launchIntroVisible && selectedTab == tab && !viewerVisible &&
                                                !peopleGridOpen && navigationUiState.destination == GalleryDestination.Main)) {
                                        when (tab) {
                                            GalleryTab.Photos -> PhotosScreen(
                                                mediaItems = searchedVisibleMedia,
                                                isActive = selectedTab == GalleryTab.Photos && navigationUiState.destination == GalleryDestination.Main &&
                                                    !viewerVisible && navigationTransitionIdle,
                                                favoriteMediaIds = favoriteMediaIds,
                                                contentPadding = innerPadding,
                                                mediaAccessNotice = mediaAccessNotice,
                                                isLoading = isLoadingMedia,
                                                searchQuery = gallerySearchQuery,
                                                searchLoading = searchLoading,
                                                onSearchQueryChange = { gallerySearchQuery = it },
                                                gridColumns = adaptivePhotoColumns,
                                                onGridColumnsChange = { requestedColumns ->
                                                    val requestedBaseColumns = (
                                                        requestedColumns - adaptivePolicy.photoColumnBoost
                                                        ).coerceIn(1, 6)
                                                    val nextDensity = GalleryGridDensity.entries.minBy { density ->
                                                        kotlin.math.abs(density.photoColumns - requestedBaseColumns)
                                                    }
                                                    if (nextDensity != settings.gridDensity) {
                                                        onSettingsChange(settings.copy(gridDensity = nextDensity))
                                                    }
                                                },
                                                listState = photosListState,
                                                revealMediaId = viewerRevealMediaId.takeIf {
                                                    selectedTab == GalleryTab.Photos && navigationUiState.destination == GalleryDestination.Main
                                                },
                                                onGridViewportChanged = { mediaGridViewports[GalleryDestination.Main] = it },
                                                selectedMediaIds = selectedMediaIds,
                                                onMediaLongClick = ::toggleMediaSelection,
                                                onMediaSelectionToggle = ::toggleMediaSelection,
                                                onSelectionClear = ::clearMediaSelection,
                                                onSelectAllVisible = { selectMedia(searchedVisibleMedia) },
                                                onSelectItems = ::selectMedia,
                                                onDeleteSelected = ::deleteSelectedMedia,
                                                onShareSelected = ::shareSelectedMedia,
                                                onHideSelected = ::hideSelectedMedia,
                                                onMoveSelected = ::chooseAlbumForSelectedMedia,
                                                onCompareSelected = ::compareSelectedMedia,
                                                onCollageSelected = ::collageSelectedMedia,
                                                onRefresh = mediaViewModel::requestQuickRefresh,
                                                refreshStyle = settings.refreshStyle,
                                                refreshAction = mediaViewModel::refreshFromPull,
                                                onOpenSettings = { showSettingsDialog = true },
                                                onMediaBoundsChanged = { mediaItem, bounds ->
                                                    if (selectedTab == GalleryTab.Photos && navigationUiState.destination == GalleryDestination.Main &&
                                                        bounds.isUsableTransitionBounds()
                                                    ) {
                                                        mediaTileBounds[mediaItem.id] = bounds
                                                    }
                                                },
                                                sharedTransitionScope = sharedTransitionScope,
                                                animatedVisibilityScope = galleryVisibilityScope,
                                                sharedBoundsTransform = GalleryMediaBoundsTransform,
                                                activeSharedElementKey = viewerSharedElementKey ?: mediaOpenTransition?.sharedElementKey,
                                                onMediaClickWithItems = { mediaItem, items, bounds, sharedElementKey, sharedElementKeyPrefix ->
                                                    startViewerOpen(
                                                        mediaItem = mediaItem,
                                                        mediaItems = items,
                                                        bounds = bounds,
                                                        sharedElementKey = sharedElementKey,
                                                        sharedElementKeyPrefix = sharedElementKeyPrefix,
                                                        sourceGridColumns = adaptivePhotoColumns
                                                    )
                                                },
                                                onMediaClick = { mediaItem, bounds, sharedElementKey, sharedElementKeyPrefix ->
                                                    startViewerOpen(
                                                        mediaItem = mediaItem,
                                                        mediaItems = searchedVisibleMedia,
                                                        bounds = bounds,
                                                        sharedElementKey = sharedElementKey,
                                                        sharedElementKeyPrefix = sharedElementKeyPrefix,
                                                        sourceGridColumns = adaptivePhotoColumns
                                                    )
                                                }
                                            )
                                            GalleryTab.Albums -> AlbumsScreen(
                                                layoutTransitionScope = sharedTransitionScope,
                                                albums = searchedVisibleAlbums,
                                                mediaByAlbum = visibleMediaByAlbum,
                                                onPreloadAlbums = { albums ->
                                                    val previews = withContext(Dispatchers.Default) {
                                                        albumEntryPreviews(albums.map { album ->
                                                            val columns = ((albumDetailGridModes[album.id] ?: defaultAlbumGridMode).columns +
                                                                adaptivePolicy.albumDetailColumnBoost).coerceIn(1, 10)
                                                            sortAlbumMedia(
                                                                mediaForAlbumFast(album, visibleMedia, visibleMediaByAlbum, favoriteMedia),
                                                                albumDetailSortModes[album.id] ?: AlbumDetailSortMode.Newest
                                                            ).take(albumOpeningWarmItemCount(columns, rootWidthPx, rootHeightPx))
                                                        })
                                                    }
                                                    coroutineScope {
                                                        launch {
                                                            prefetchMediaThumbnails(context.applicationContext, previews,
                                                                thumbnailSizes = listOf(384), maxItems = previews.size, pinInMemory = true)
                                                        }
                                                        launch {
                                                            previews.filter { it.isVideo }.forEach {
                                                                loadVideoDurationMillis(context.applicationContext, it)
                                                            }
                                                        }
                                                    }
                                                },
                                                layoutMode = albumLayoutMode,
                                                onLayoutModeChange = { mode ->
                                                    onSettingsChange(settings.copy(albumLayoutMode = mode))
                                                },
                                                onOpenHiddenItems = ::openHiddenItems,
                                                onOpenLockedMedia = ::openLockedMedia,
                                                onOpenRecentlyDeleted = ::openRecentlyDeleted,
                                                onCreateAlbum = ::startAlbumCreator,
                                                onCreateSmartAlbum = { createSmartAlbumVisible = true },
                                                smartAlbums = allSmartAlbums,
                                                peopleContent = if (peopleState.enabled && (normalizedSearchQuery.isBlank() || searchedPeopleGroups.isNotEmpty())) {
                                                    {
                                                        PeopleSection(peopleState, searchedPeopleGroups, ::startAlbumOpen,
                                                            activeTransitionAlbumId = activeTransitionAlbumIdState,
                                                            onOpenAll = {
                                                                focusManager.clearFocus()
                                                                showAllPeople = true
                                                            },
                                                            captureTransitions = !peopleGridOpen,
                                                            onBoundsChanged = { album, bounds ->
                                                                if (bounds.isUsableTransitionBounds()) albumTileBounds[album.id] = bounds
                                                            })
                                                    }
                                                } else null,
                                                onDeleteAlbum = { album ->
                                                    if (album.isSmart) {
                                                        smartAlbumRules = smartAlbumRules.filterNot { it.id == album.id }
                                                        smartAlbumRepository.save(smartAlbumRules)
                                                        return@AlbumsScreen
                                                    }
                                                    val albumMedia = mediaForAlbumFast(
                                                        album,
                                                        visibleMedia,
                                                        visibleMediaByAlbum,
                                                        favoriteMedia
                                                    )
                                                    if (albumMedia.isNotEmpty()) {
                                                        launchMediaStoreWrite(
                                                            PendingMediaStoreWriteAction(
                                                                mode = MediaStoreWriteMode.Trash,
                                                                mediaItems = albumMedia
                                                            )
                                                        )
                                                    }
                                                },
                                                canDeleteAlbum = { album ->
                                                    !album.isAllPhotos && album.id != FavoritesAlbumId
                                                },
                                                onOpenSettings = { settingsStart = SettingsPage.Albums; showSettingsDialog = true },
                                                onRefresh = mediaViewModel::requestQuickRefresh,
                                                refreshStyle = settings.refreshStyle,
                                                refreshAction = mediaViewModel::refreshFromPull,
                                                hiddenAlbumCount = hiddenAlbumCount,
                                                hiddenItemCount = hiddenAlbumItemCount,
                                                lockedItemCount = lockedItemCount,
                                                onAlbumClick = { album, bounds -> startAlbumOpen(album, bounds) },
                                                onAlbumBoundsChanged = { album, bounds ->
                                                    if (bounds.isUsableTransitionBounds()) {
                                                        albumTileBounds[album.id] = bounds
                                                    }
                                                },
                                                contentPadding = innerPadding,
                                                listState = albumsListState,
                                                activeTransitionAlbumId = activeTransitionAlbumIdState,
                                                mediaAccessNotice = mediaAccessNotice,
                                                isLoading = areAlbumsLoading,
                                                searchQuery = gallerySearchQuery,
                                                searchLoading = searchLoading,
                                                onSearchQueryChange = { gallerySearchQuery = it },
                                                bigTileColumns = adaptivePolicy.bigAlbumColumns,
                                                basicTileColumns = adaptivePolicy.basicAlbumColumns,
                                                heroHeight = adaptiveHeroHeight
                                            )
                                            GalleryTab.Menu -> GalleryMenuScreen(
                                                contentPadding = innerPadding,
                                                maxContentWidth = if (adaptivePolicy.useNavigationRail) 720.dp else androidx.compose.ui.unit.Dp.Unspecified,
                                                backgroundUnifiedScanEnabled = settings.backgroundUnifiedScan,
                                                peopleEnabled = peopleState.enabled,
                                                onStartUnifiedScan = {
                                                    UnifiedMediaIndexCoordinator.startForegroundIfNeeded(
                                                        context = context,
                                                        mediaItems = rawVisibleMedia,
                                                        favorites = favoriteMediaIds,
                                                        force = true
                                                    )
                                                },
                                                onPauseUnifiedScan = {
                                                    UnifiedMediaIndexCoordinator.pauseScan(context)
                                                },
                                                onTogglePeopleIncluded = { enabled ->
                                                    peopleState.changeEnabled(enabled)
                                                    UnifiedMediaIndexCoordinator.onPeoplePreferenceChanged(
                                                        context = context,
                                                        mediaItems = rawVisibleMedia,
                                                        favorites = favoriteMediaIds,
                                                        enabled = enabled
                                                    )
                                                },
                                                onOpenHiddenItems = ::openHiddenItems,
                                                onOpenLockedMedia = ::openLockedMedia,
                                                onOpenRecentlyDeleted = ::openRecentlyDeleted,
                                                onOpenDocuments = ::openDocuments,
                                                onOpenMoments = { navigateToOverlay(GalleryDestination.Moments) },
                                                onOpenPlaces = ::openPlaces,
                                                onOpenCollage = {
                                                    if (navigationUiState.destination == GalleryDestination.Main && !overlayTransitionRunning) {
                                                        collageInitialIds = emptyList(); collageVisible = true
                                                    }
                                                },
                                                onOpenUsefulScreenshots = { navigateToOverlay(GalleryDestination.UsefulScreenshots) },
                                                onOpenPhotoReview = { navigateToOverlay(GalleryDestination.PhotoReview) },
                                                onOpenSettings = { showSettingsDialog = true },
                                                onOpenAppearance = { settingsStart = SettingsPage.Appearance; showSettingsDialog = true },
                                                onOpenCleanup = ::openCleanup
                                            )
                                        }
                                        }
                                    }
                                }
                            }

                            }
                            // The viewer closes as editing opens. Retain its actual photo
                            // beneath the incoming editor until navigation is opaque.
                            if (destinationTransition.targetState == GalleryDestination.PhotoEditor &&
                                (destinationTransition.currentState != GalleryDestination.PhotoEditor || destinationTransition.isRunning)) {
                                editorEntryBitmap?.takeUnless { it.isRecycled }?.let { bitmap ->
                                    androidx.compose.foundation.Image(
                                        bitmap.asImageBitmap(), null,
                                        Modifier.fillMaxSize().background(Color.Black), contentScale = ContentScale.Fit
                                    )
                                }
                            }
                            destinationTransition.AnimatedContent(
                                modifier = Modifier.fillMaxSize(),
                                transitionSpec = {
                                    when {
                                        targetState == GalleryDestination.PhotoEditor && editorEntryBitmap != null -> {
                                            fadeIn(tween(180)) togetherWith fadeOut(tween(100))
                                        }
                                        targetState == GalleryDestination.LockedMedia || initialState == GalleryDestination.LockedMedia -> {
                                            if (targetState == GalleryDestination.LockedMedia) {
                                                (
                                                    fadeIn(animationSpec = tween(220, delayMillis = 30)) +
                                                        slideInHorizontally(
                                                            animationSpec = MotionSpecs.AppleSpringSheetOffset,
                                                            initialOffsetX = { it / 12 }
                                                        )
                                                ) togetherWith (
                                                    fadeOut(animationSpec = tween(160))
                                                )
                                            } else {
                                                (
                                                    fadeIn(animationSpec = tween(200)) +
                                                        slideInHorizontally(
                                                            animationSpec = MotionSpecs.AppleSpringSheetOffset,
                                                            initialOffsetX = { -it / 16 }
                                                        )
                                                ) togetherWith (
                                                    fadeOut(animationSpec = tween(180)) +
                                                        slideOutHorizontally(
                                                            animationSpec = MotionSpecs.AppleSpringSheetOffset,
                                                            targetOffsetX = { it / 8 }
                                                        )
                                                )
                                            }
                                        }
                                        targetState == GalleryDestination.Main -> {
                                            (
                                                fadeIn(animationSpec = MotionSpecs.AppleSpringSnappy) +
                                                    slideInHorizontally(
                                                        animationSpec = MotionSpecs.AppleSpringSheetOffset,
                                                        initialOffsetX = { -it / 10 }
                                                    )
                                            ) togetherWith (
                                                fadeOut(animationSpec = tween(120)) +
                                                    slideOutHorizontally(
                                                        animationSpec = MotionSpecs.AppleSpringSheetOffset,
                                                        targetOffsetX = { it / 8 }
                                                    )
                                            )
                                        }
                                        else -> {
                                            (
                                                fadeIn(animationSpec = MotionSpecs.AppleSpringSnappy) +
                                                    slideInHorizontally(
                                                        animationSpec = MotionSpecs.AppleSpringSheetOffset,
                                                        initialOffsetX = { it / 8 }
                                                    )
                                            ) togetherWith (
                                                fadeOut(animationSpec = tween(120)) +
                                                    slideOutHorizontally(
                                                        animationSpec = MotionSpecs.AppleSpringSheetOffset,
                                                        targetOffsetX = { -it / 10 }
                                                    )
                                            )
                                        }
                                    }
                                }
                            ) { animatedDestination ->
                                val openingEditorPhoto = editorEntryBitmap?.takeUnless { it.isRecycled }
                                if (destinationTransition.targetState == GalleryDestination.PhotoEditor &&
                                    animatedDestination != GalleryDestination.PhotoEditor && openingEditorPhoto != null) {
                                    // Keep the viewer photo above outgoing private albums
                                    // and tool pages throughout the editor crossfade.
                                    androidx.compose.foundation.Image(
                                        openingEditorPhoto.asImageBitmap(), null,
                                        Modifier.fillMaxSize().background(Color.Black), contentScale = ContentScale.Fit
                                    )
                                } else {
                                    val blockOverlayPointerInput by rememberUpdatedState(
                                        animatedDestination != GalleryDestination.Main &&
                                            animatedDestination != GalleryDestination.AlbumDetail &&
                                            (destinationTransition.isRunning ||
                                                destinationTransition.currentState != destinationTransition.targetState ||
                                                animatedDestination != destination)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .then(
                                                if (animatedDestination != GalleryDestination.Main &&
                                                    animatedDestination != GalleryDestination.AlbumDetail
                                                ) {
                                                    Modifier.pointerInput(animatedDestination) {
                                                        awaitPointerEventScope {
                                                            var consumingGesture = false
                                                            while (true) {
                                                                val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                                                val anyPressed = event.changes.any { it.pressed }
                                                                if (!consumingGesture && blockOverlayPointerInput && anyPressed) {
                                                                    consumingGesture = true
                                                                }
                                                                if (consumingGesture || blockOverlayPointerInput) {
                                                                    event.changes.forEach { it.consume() }
                                                                }
                                                                if (!anyPressed) {
                                                                    consumingGesture = false
                                                                }
                                                            }
                                                        }
                                                    }
                                                } else Modifier
                                            )
                                    ) { when (animatedDestination) {
                            GalleryDestination.Main -> Spacer(Modifier.fillMaxSize())
                            GalleryDestination.AlbumDetail -> Spacer(Modifier.fillMaxSize())
                            GalleryDestination.HiddenItems -> HiddenItemsScreen(
                                albums = hideableAlbums + allSmartAlbums,
                                hiddenStates = hiddenStates,
                                hiddenAlbumCount = hiddenAlbumCount,
                                hiddenItemCount = hiddenAlbumItemCount,
                                onBack = { returnFromOverlay(GalleryTab.Albums) },
                                onHiddenChange = { album, hidden ->
                                    updateAlbumHidden(album, hidden)
                                },
                                contentPadding = PaddingValues()
                            )
                            GalleryDestination.LockedMedia -> LockedMediaScreen(
                                lockedMediaItems = lockedGridMedia,
                                deletedItems = if (privateTrashAvailable) deletedLists.lockedItems else emptyList(),
                                privateViewerOpen = viewerVisible || mediaOpenTransition != null || mediaCloseTransition != null,
                                onRestoreTrash = { entries -> restoreVaultDeletedMediaItems(entries.map { it.mediaItem }) },
                                onDeleteTrash = { entries -> permanentlyDeleteVaultMediaItems(entries.map { it.mediaItem }) },
                                onOpenTrashItem = { entry, bounds ->
                                    if (privateTrashAvailable) startViewerOpen(
                                        mediaItem = entry.mediaItem,
                                        mediaItems = deletedLists.lockedItems.map { it.mediaItem },
                                        bounds = bounds, actionMode = ViewerActionMode.RecentlyDeleted,
                                        sourceGridColumns = adaptivePolicy.utilityGridColumns
                                    )
                                },
                                activeMediaId = mediaOpenTransition?.takeIf { it.actionMode == ViewerActionMode.Locked }?.mediaItem?.id
                                    ?: mediaCloseTransition?.mediaItem?.id?.takeIf { viewerActionMode == ViewerActionMode.Locked }
                                    ?: viewerMediaItem?.id?.takeIf { viewerVisible && viewerActionMode == ViewerActionMode.Locked },
                                isUnlocked = hiddenVaultUnlocked,
                                hasPin = hasHiddenPin,
                                biometricAvailable = biometricAvailable,
                                authMessage = hiddenAuthMessage,
                                authInProgress = lockedSecurityUiState.operationInProgress,
                                onBack = ::closeLockedMedia,
                                onPinCreated = lockedSecurityViewModel::createPin,
                                onVaultCreated = lockedSecurityViewModel::createVaultWithRecovery,
                                onPinUnlock = lockedSecurityViewModel::unlockWithPin,
                                onBiometricUnlock = ::requestHiddenBiometricUnlock,
                                biometricEntryReady = transition.currentState == EnterExitState.Visible &&
                                    transition.targetState == EnterExitState.Visible && !transition.isRunning,
                                lockableAlbums = lockableAlbums,
                                onLockAlbums = { albums ->
                                    if (hiddenVaultUnlocked && !lockedSecurityUiState.isDecoy) {
                                        val ids = albums.mapTo(hashSetOf()) { it.id }
                                        val items = availableMedia.filter { it.albumId in ids && it.id !in hiddenMediaIds }
                                        if (items.isNotEmpty()) pendingLockConfirmation = PendingLockConfirmation(mediaItems = items)
                                    }
                                },
                                onUnhideSelected = { selectedItems ->
                                    val fullItemsById = lockedDisplayMedia.associateBy { it.id }
                                    requestLockedMediaRestore(selectedItems.map { fullItemsById[it.id] ?: it })
                                },
                                onDeleteSelected = { selectedItems ->
                                    val fullItemsById = lockedDisplayMedia.associateBy { it.id }
                                    pendingDeleteConfirmation = PendingDeleteConfirmation.Locked(
                                        selectedItems.map { fullItemsById[it.id] ?: it }
                                    )
                                },
                                onOpenMedia = { mediaItem, bounds, lockedGridColumns ->
                                    val lockedViewerItems = lockedDisplayMedia
                                    val lockedViewerItem = lockedViewerItems.firstOrNull { it.id == mediaItem.id }
                                        ?: mediaItem
                                    startViewerOpen(
                                        mediaItem = lockedViewerItem,
                                        mediaItems = lockedViewerItems,
                                        bounds = bounds,
                                        actionMode = ViewerActionMode.Locked,
                                        transitionMediaItem = mediaItem,
                                        sourceGridColumns = lockedGridColumns
                                    )
                                },
                                contentPadding = PaddingValues(),
                                gridColumns = adaptivePolicy.utilityGridColumns,
                                credentialKind = lockedSecurityUiState.credentialKind,
                                isDecoy = lockedSecurityUiState.isDecoy,
                                requiresRecovery = lockedSecurityUiState.requiresRecovery,
                                hasRecovery = lockedSecurityUiState.hasRecovery,
                                recoveryPrompt = lockedSecurityUiState.recoveryPrompt,
                                lockoutRemainingMillis = lockedSecurityUiState.lockoutRemainingMillis,
                                hasDecoyPin = lockedSecurityUiState.hasDecoyPin,
                                deviceRecoveryVerified = lockedSecurityUiState.deviceRecoveryVerified,
                                onRecovery = lockedSecurityViewModel::recover,
                                onDeviceRecovery = {
                                    val keyguard = context.getSystemService(KeyguardManager::class.java)
                                    @Suppress("DEPRECATION")
                                    val intent = keyguard?.createConfirmDeviceCredentialIntent("Recover vault access", "Confirm your phone's screen lock")
                                    if (intent != null) deviceRecoveryLauncher.launch(intent)
                                    else lockedSecurityViewModel.showMessage("Set up a phone screen lock to use device recovery.")
                                },
                                onOpenSecurity = { vaultSecurityVisible = true; lockedSecurityViewModel.clearMessage() },
                                onAddDecoySelected = { items ->
                                    if (hiddenVaultUnlocked && !lockedSecurityUiState.isDecoy) {
                                        hiddenSecurityRepository.addDecoyMedia(items.mapTo(hashSetOf()) { it.id })
                                        decoyMediaIds = hiddenSecurityRepository.decoyMediaIds()
                                    }
                                }
                            )
                            GalleryDestination.Moments -> MomentsScreen(
                                media = visibleMedia,
                                favorites = favoriteMediaIds,
                                viewerOpen = viewerVisible || pendingMediaOpenKey != null || mediaOpenTransition != null || mediaCloseTransition != null,
                                onBack = { returnFromOverlay(GalleryTab.Menu) },
                                onOpenMedia = { item, items, bounds -> startViewerOpen(item, items, bounds,
                                    sourceGridColumns = adaptivePolicy.utilityGridColumns) },
                                onCreateCollage = { items ->
                                    val ids = items.filterNot { it.isVideo }.map { it.id }.distinct().take(9)
                                    if (ids.size >= 2) {
                                        collageInitialIds = ids
                                        collageVisible = true
                                    }
                                }
                            )
                            GalleryDestination.PhotoReview -> PhotoReviewScreen(
                                media = visibleMedia,
                                libraryReady = !isLoadingMedia,
                                albums = visibleAlbums,
                                albumMedia = visibleMediaByAlbum + (FavoritesAlbumId to favoriteMedia),
                                onBack = { returnFromOverlay(GalleryTab.Menu) },
                                onTrash = { items -> requestMediaStoreDeleteConfirmation(
                                    PendingMediaStoreWriteAction(MediaStoreWriteMode.Trash, items, fromReview = true), alwaysConfirm = true) },
                                deletedItems = recentlyDeletedItems,
                                trashLoading = mediaUiState.trashLoading,
                                trashLoadFailed = mediaUiState.trashLoadFailed,
                                onRefreshTrash = mediaViewModel::requestTrashedRefresh,
                                movedIds = reviewTrashReceipt,
                                trashInFlight = reviewTrashInFlight,
                                onOpenDeleted = { entry, bounds -> startViewerOpen(
                                    mediaItem = entry.mediaItem,
                                    mediaItems = recentlyDeletedItems.map { it.mediaItem },
                                    bounds = bounds,
                                    actionMode = ViewerActionMode.RecentlyDeleted,
                                    sourceGridColumns = adaptivePolicy.utilityGridColumns) },
                                onRestoreDeleted = ::restoreDeletedMediaItems,
                                onDeleteForever = ::deleteDeletedMediaItems,
                                backEnabled = photoReviewHandlesBack,
                                videoOptions = ReviewVideoOptions(settings.autoplayVideos, settings.startVideosMuted, settings.loopVideos),
                                viewerStyle = settings.viewerTransitionStyle
                            )
                            GalleryDestination.UsefulScreenshots -> UsefulScreenshotsScreen(
                                media = visibleMedia,
                                viewerOpen = viewerVisible || pendingMediaOpenKey != null || mediaOpenTransition != null || mediaCloseTransition != null,
                                onBack = { returnFromOverlay(GalleryTab.Menu) },
                                onOpenMedia = { item, items, bounds -> startViewerOpen(item, items, bounds,
                                    sourceGridColumns = adaptivePolicy.utilityGridColumns) }
                            )
                            GalleryDestination.Documents -> DocumentPhotosScreen(
                                matches = documentPhotosUiState.matches,
                                scanning = documentPhotosUiState.scanning,
                                scannedCount = documentPhotosUiState.scannedCount,
                                baselineCount = documentPhotosUiState.baselineCount,
                                totalCount = documentPhotosUiState.totalCount,
                                errorMessage = documentPhotosUiState.errorMessage,
                                onBack = { returnFromOverlay(GalleryTab.Menu) },
                                onRescan = documentPhotosViewModel::rescan,
                                onOpenMedia = { mediaItem, mediaItems, bounds ->
                                    startViewerOpen(
                                        mediaItem = mediaItem,
                                        mediaItems = mediaItems,
                                        bounds = bounds,
                                        sourceGridColumns = adaptivePolicy.utilityGridColumns
                                    )
                                },
                                gridColumns = adaptivePolicy.utilityGridColumns,
                                maxContentWidth = if (adaptivePolicy.useNavigationRail) 760.dp else androidx.compose.ui.unit.Dp.Unspecified,
                                contentPadding = PaddingValues()
                            )
                            GalleryDestination.RecentlyDeleted -> RecentlyDeletedScreen(
                                deletedItems = recentlyDeletedItems,
                                loading = mediaUiState.trashLoading && !mediaUiState.hasTrashSnapshot,
                                loadFailed = mediaUiState.trashLoadFailed,
                                onRetry = mediaViewModel::requestTrashedRefresh,
                                onBack = { returnFromOverlay(GalleryTab.Albums) },
                                onOpenMedia = { entry, bounds ->
                                    startViewerOpen(
                                        mediaItem = entry.mediaItem,
                                        mediaItems = recentlyDeletedItems.map { it.mediaItem },
                                        bounds = bounds,
                                        actionMode = ViewerActionMode.RecentlyDeleted,
                                        sourceGridColumns = adaptivePolicy.utilityGridColumns
                                    )
                                },
                                onRestoreSelected = ::restoreDeletedMediaItems,
                                onDeleteForeverSelected = ::deleteDeletedMediaItems,
                                contentPadding = PaddingValues(),
                                gridColumns = adaptivePolicy.utilityGridColumns
                            )
                            GalleryDestination.AlbumCreator -> {
                                val albumName = pendingAlbumName
                                if (albumName != null) {
                                    AlbumMediaPickerScreen(
                                        albumName = albumName,
                                        mediaItems = visibleMedia,
                                        selectedMediaIds = albumCreationSelectedIds,
                                        onToggleMedia = ::toggleAlbumCreationMedia,
                                        onSelectAll = {
                                            albumCreationSelectedIds = visibleMedia.map { it.id }.toSet()
                                        },
                                        onCancel = ::cancelAlbumCreator,
                                        onMoveSelected = {
                                            val selectedItems = visibleMedia.filter {
                                                it.id in albumCreationSelectedIds
                                            }
                                            if (selectedItems.isNotEmpty()) {
                                                launchMediaStoreWrite(
                                                    PendingMediaStoreWriteAction(
                                                        mode = MediaStoreWriteMode.MoveToAlbum,
                                                        mediaItems = selectedItems,
                                                        targetAlbumName = albumName,
                                                        returnToAlbumsAfterMove = true
                                                    )
                                                )
                                            }
                                        },
                                        gridColumns = adaptivePolicy.utilityGridColumns
                                    )
                                }
                            }
                            GalleryDestination.PhotoEditor -> {
                                editingMediaItem?.let { mediaItem ->
                                    if (mediaItem.isVideo) VideoEditorScreen(
                                        mediaItem = mediaItem,
                                        initialPreview = editorEntryBitmap,
                                        onBack = ::closePhotoEditor,
                                        onSaved = {
                                            mediaViewModel.requestFullRefresh()
                                            closePhotoEditor()
                                        }
                                    ) else
                                    PhotoEditorScreen(
                                        mediaItem = mediaItem,
                                        repository = photoEditorRepository,
                                        useCompactLayout = adaptivePolicy.useCompactEditorLayout,
                                        initialPreview = editorEntryBitmap,
                                        onBack = ::closePhotoEditor,
                                        onSaved = {
                                            mediaViewModel.requestFullRefresh()
                                            closePhotoEditor()
                                        }
                                    )
                                }
                            }
                            GalleryDestination.Cleanup -> GalleryCleanupScreen(
                                mediaItems = visibleMedia,
                                maxContentWidth = if (adaptivePolicy.useNavigationRail) 920.dp else androidx.compose.ui.unit.Dp.Unspecified,
                                onBack = { returnFromOverlay(GalleryTab.Menu) },
                                onOpenMedia = { mediaItem, mediaItems, bounds ->
                                    startViewerOpen(
                                        mediaItem = mediaItem,
                                        mediaItems = mediaItems,
                                        bounds = bounds,
                                        sourceGridColumns = 4
                                    )
                                },
                                onTrashMedia = { mediaItems ->
                                    requestMediaStoreDeleteConfirmation(
                                        PendingMediaStoreWriteAction(MediaStoreWriteMode.Trash, mediaItems)
                                    )
                                }
                            )
                            GalleryDestination.Places -> PlacesScreen(
                                mediaItems = searchableMedia,
                                albums = visibleAlbums,
                                activeMediaId = mediaOpenTransition?.takeIf { it.sharedElementKeyPrefix == "place" }?.mediaItem?.id
                                    ?: mediaCloseTransition?.mediaItem?.id
                                    ?: viewerMediaItem?.id?.takeIf { viewerVisible && viewerSharedElementKeyPrefix == "place" },
                                onMediaBoundsChanged = { item, bounds ->
                                    if (destination == GalleryDestination.Places && bounds.isUsableTransitionBounds()) {
                                        mediaTileBounds[item.id] = bounds
                                    }
                                },
                                viewerOpen = viewerVisible || pendingMediaOpenKey != null || mediaOpenTransition != null || mediaCloseTransition != null,
                                onBack = { returnFromOverlay(GalleryTab.Menu) },
                                onOpenMedia = { mediaItem, mediaItems, bounds, columns ->
                                    startViewerOpen(
                                        mediaItem = mediaItem,
                                        mediaItems = mediaItems,
                                        bounds = bounds,
                                        sharedElementKey = "place-media-${mediaItem.id}",
                                        sharedElementKeyPrefix = "place",
                                        sourceGridColumns = columns
                                    )
                                }
                            )
                        }
                        }
                    }
                    }
                    }
                }
                }

                // Retain the grid behind an open face album so its scroll and cover survive Back.
                PeopleGridOverlay(
                    visible = peopleGridOpen,
                    foreground = destination == GalleryDestination.Main,
                    state = peopleState,
                    groups = peopleGroups,
                    onBack = { if (navigationTransitionIdle) showAllPeople = false },
                    onOpen = ::startAlbumOpen,
                    activeTransitionAlbumId = activeTransitionAlbumIdState,
                    onBoundsChanged = { album, bounds ->
                        if (peopleGridOpen && bounds.isUsableTransitionBounds()) albumTileBounds[album.id] = bounds
                    }
                )

                if (settings.performanceMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    AlbumFrameRateRequest { albumClosePreparing || albumTransition != null }
                }
                AlbumTransitionHost(
                    current = { albumTransition },
                    committedKey = { albumTransitionCommittedKey },
                    settledAlbum = selectedAlbum.takeIf { destination == GalleryDestination.AlbumDetail },
                    rootWidthPx = rootWidthPx,
                    rootHeightPx = rootHeightPx,
                    rootBoundsInWindow = transitionRootBoundsInWindow,
                    transitionStyle = settings.folderTransitionStyle,
                    useClassicAnimation = settings.useClassicAlbumAnimation,
                    onCommitted = { committedTransition ->
                        if (albumTransition?.key == committedTransition.key) {
                            albumTransitionCommittedKey = committedTransition.key
                        }
                    },
                    onFinished = { finishedTransition ->
                        if (albumTransition?.key == finishedTransition.key) {
                            if (finishedTransition.mode == AlbumTransitionMode.Opening) {
                                albumTransitionAwaitingDestinationKey = finishedTransition.key
                                navigationViewModel.openAlbumDetail(finishedTransition.album.id)
                                // The opening pass already pinned the viewport. PrefetchMediaGrid
                                // follows it as the user scrolls, including MKVs of either kind.
                            } else {
                                // The overlay has already released the grid. Publish the pager
                                // and selection together, without an intermediate selected tab pass.
                                navigationViewModel.finishAlbumReturn(finishedTransition.album.id)
                                albumTransition = null
                                albumTransitionCommittedKey = -1
                            }
                        }
                    }
                ) { pageAlbum, deferRows ->
                    androidx.compose.runtime.key(pageAlbum.id) {
                        AlbumDetailScreen(
                            album = pageAlbum,
                            mediaItems = if (pageAlbum.id == selectedAlbumId) selectedAlbumMedia else mediaForAlbumFast(pageAlbum, visibleMedia, visibleMediaByAlbum, favoriteMedia),
                            contentPadding = ScaffoldDefaults.contentWindowInsets.asPaddingValues(),
                            listState = albumDetailListState,
                            revealMediaId = viewerRevealMediaId.takeIf { destination == GalleryDestination.AlbumDetail },
                            onGridViewportChanged = { mediaGridViewports[GalleryDestination.AlbumDetail] = it },
                            columnBoost = adaptivePolicy.albumDetailColumnBoost,
                            onBack = ::closeAlbumDetail,
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = galleryVisibilityScope,
                            sharedBoundsTransform = GalleryMediaBoundsTransform,
                            activeSharedElementKey = viewerSharedElementKey ?: mediaOpenTransition?.sharedElementKey,
                            albumEnterProgress = 1f,
                            deferInteractiveRows = deferRows,
                            openingRowLimit = rememberAlbumOpeningRowLimit({ albumTransition }, rootWidthPx),
                            gridMode = albumDetailGridModes[pageAlbum.id] ?: defaultAlbumGridMode,
                            onGridModeChange = { gridMode -> albumDetailGridModes[pageAlbum.id] = gridMode },
                            sortMode = albumDetailSortModes[pageAlbum.id] ?: AlbumDetailSortMode.Newest,
                            onSortModeChange = { sortMode -> albumDetailSortModes[pageAlbum.id] = sortMode },
                            selectedMediaIds = selectedMediaIds,
                            onMediaLongClick = ::toggleMediaSelection,
                            onMediaSelectionToggle = ::toggleMediaSelection,
                            onSelectionClear = ::clearMediaSelection,
                            onSelectAllVisible = { selectMedia(selectedAlbumMedia) },
                            onDeleteSelected = ::deleteSelectedMedia,
                            onShareSelected = ::shareSelectedMedia,
                            onHideSelected = ::hideSelectedMedia,
                            onMoveSelected = ::chooseAlbumForSelectedMedia,
                            onCompareSelected = ::compareSelectedMedia,
                            onCollageSelected = ::collageSelectedMedia,
                            onHideAlbum = { hideAlbumAndReturn(pageAlbum) },
                            onMediaBoundsChanged = { mediaItem, bounds ->
                                if (navigationUiState.destination == GalleryDestination.AlbumDetail && bounds.isUsableTransitionBounds()) {
                                    mediaTileBounds[mediaItem.id] = bounds
                                }
                            },
                            onMediaClick = { mediaItem, bounds, sharedElementKey, sharedElementKeyPrefix ->
                                val selectedGridColumns = (
                                    (albumDetailGridModes[pageAlbum.id] ?: defaultAlbumGridMode).columns + adaptivePolicy.albumDetailColumnBoost
                                ).coerceIn(1, 10)
                                startViewerOpen(
                                    mediaItem = mediaItem,
                                    mediaItems = sortAlbumMedia(selectedAlbumMedia, albumDetailSortModes[pageAlbum.id] ?: AlbumDetailSortMode.Newest),
                                    bounds = bounds,
                                    sharedElementKey = sharedElementKey,
                                    sharedElementKeyPrefix = sharedElementKeyPrefix,
                                    sourceGridColumns = selectedGridColumns
                                )
                            }
                        )
                    }
                }
                ReferenceMediaOpenOverlay(
                    transition = mediaOpenTransition,
                    viewerTransitionStyle = settings.viewerTransitionStyle,
                    photoDecodeSize = viewerPhotoDecodeSize,
                    rootWidthPx = rootWidthPx,
                    rootHeightPx = rootHeightPx,
                    rootBoundsInWindow = transitionRootBoundsInWindow,
                    onFinished = { finishedTransition ->
                        if (mediaOpenTransition?.key == finishedTransition.key) {
                            finishViewerOpen(
                                mediaItem = finishedTransition.mediaItem,
                                mediaItems = finishedTransition.mediaItems,
                                sharedElementKey = finishedTransition.sharedElementKey,
                                sharedElementKeyPrefix = finishedTransition.sharedElementKeyPrefix,
                                actionMode = finishedTransition.actionMode,
                                previewBitmap = finishedTransition.previewBitmap
                            )
                            mediaOpenTransition = null
                        }
                    }
                )
            }

            AnimatedVisibility(
                visible = viewerVisible && viewerMediaItem != null,
                enter = EnterTransition.None,
                exit = ExitTransition.None,
                label = "viewer visibility"
            ) {
                PhotoViewerOverlay(
                    initialPreview = viewerOpeningPreview.takeIf { viewerOpeningPreviewId == viewerMediaItem?.id },
                    mediaItems = viewerMediaItems,
                    mediaItem = viewerMediaItem,
                    visible = true,
                    onClose = { off, sc, alp -> closeViewer(off, sc, alp) },
                    onCloseWithMotion = { off, sc, alp, rotZ, rotX, bmp -> closeViewer(off, sc, alp, rotZ, rotX, bmp) },
                    onDelete = ::requestMediaDelete,
                    onHide = ::hideMedia,
                    onRestore = ::restoreViewerMedia,
                    actionMode = viewerActionMode,
                    readOnly = viewerActionMode == ViewerActionMode.Locked && lockedSecurityUiState.isDecoy,
                    favoriteMediaIds = favoriteMediaIds,
                    onFavoriteChange = ::setMediaFavorite,
                    onEdit = ::editPhoto,
                    onShareRequested = { item -> requestShare(listOf(item)) },
                    onMove = { mediaItem -> pendingMoveMediaItems = listOf(mediaItem) },
                    onCurrentMediaChanged = { currentItem ->
                        if (viewerMediaItem?.id != currentItem.id) {
                            mediaTileBounds.clear()
                            if ((destination == GalleryDestination.Main && selectedTab == GalleryTab.Photos) ||
                                destination == GalleryDestination.AlbumDetail
                            ) viewerRevealMediaId = currentItem.id
                        }
                        viewerMediaItem = currentItem
                        viewerSharedElementKey = viewerSharedElementKeyPrefix?.let { "$it-media-${currentItem.id}" }
                        mediaTileBounds[currentItem.id]?.takeIf { it != Rect.Zero }?.let { bounds ->
                            viewerReturnFallbackBounds = bounds
                        }
                    },
                    albumNameForMedia = { item -> albumNameById[item.albumId] },
                    autoplayVideos = settings.autoplayVideos,
                    startVideosMuted = settings.startVideosMuted,
                    loopVideos = settings.loopVideos,
                    keepScreenOn = settings.keepScreenOnInViewer,
                    viewerMaxBrightness = settings.viewerMaxBrightness,
                    filmstripEnabled = settings.showViewerFilmstrip,
                    preferredPhotoDecodeSize = viewerPhotoDecodeSize,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = this,
                    sharedBoundsTransform = GalleryMediaBoundsTransform,
                    sharedElementKeyPrefix = viewerSharedElementKeyPrefix
                )
            }

            ReferenceMediaCloseOverlay(
                transition = mediaCloseTransition,
                viewerTransitionStyle = settings.viewerTransitionStyle,
                rootWidthPx = rootWidthPx,
                rootHeightPx = rootHeightPx,
                rootBoundsInWindow = transitionRootBoundsInWindow,
                onFinished = { finishedTransition ->
                    if (mediaCloseTransition?.key == finishedTransition.key) {
                        clearViewerAfterClose()
                    }
                }
            )

            if (pendingMediaOpenKey != null || mediaOpenTransition != null) {
                MediaOpeningInputBarrier()
            }

            if (pendingShareItems.isNotEmpty()) ShareOptionsSheet(
                items = pendingShareItems,
                onDismiss = { pendingShareItems = emptyList() },
                onOriginals = {
                    val items = pendingShareItems
                    pendingShareItems = emptyList()
                    runCatching { context.startActivity(Intent.createChooser(originalMediaShareIntent(items), "Share")) }
                },
                onPrivate = {
                    privateSharingIds = pendingShareItems.map { it.id }
                    privateSharingSession = java.util.UUID.randomUUID().toString()
                    pendingShareItems = emptyList()
                    privateSharingVisible = true
                }
            )
            if (privateSharingVisible) PrivateSharingDialog(
                sessionId = privateSharingSession,
                selectedIds = privateSharingIds,
                media = visibleMedia,
                onDismiss = { privateSharingVisible = false }
            )

            comparisonPair?.let { (photoA, photoB) ->
                PhotoComparisonDialog(
                    photoA = photoA,
                    photoB = photoB,
                    onDismiss = { comparisonPair = null },
                    onKeepBest = { _, trashItem ->
                        comparisonPair = null
                        selectedMediaIds = emptySet()
                        requestMediaStoreDeleteConfirmation(
                            PendingMediaStoreWriteAction(MediaStoreWriteMode.Trash, listOf(trashItem))
                        )
                    }
                )
            }

            if (collageVisible) {
                val initialSelection = remember(visibleMedia, collageInitialIds) {
                    val byId = visibleMedia.associateBy { it.id }
                    collageInitialIds.mapNotNull(byId::get)
                }
                CollageMakerScreen(
                    availableMedia = visibleMedia,
                    initialSelection = initialSelection,
                    albums = visibleAlbums,
                    onDismiss = { collageVisible = false },
                    onSaved = {
                        collageVisible = false
                        selectedMediaIds = emptySet()
                        mediaViewModel.requestQuickRefresh()
                    }
                )
            }

            pendingDeleteConfirmation?.let { pending ->
                val itemCount = pending.mediaItems.size
                val permanent = pending is PendingDeleteConfirmation.VaultForever ||
                    (pending is PendingDeleteConfirmation.MediaStore &&
                        pending.action.mode == MediaStoreWriteMode.DeleteForever)
                AlertDialog(
                    onDismissRequest = { pendingDeleteConfirmation = null },
                    modifier = Modifier
                        .widthIn(max = 360.dp)
                        .fillMaxWidth(0.92f),
                    properties = DialogProperties(usePlatformDefaultWidth = false),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(if (permanent) "Delete forever?" else "Move to trash?")
                        }
                    },
                    text = {
                        Text(
                            when {
                                permanent && itemCount == 1 -> "This item will be deleted forever. This cannot be undone."
                                permanent -> "%1\$,d items will be deleted forever. This cannot be undone.".format(itemCount)
                                pending is PendingDeleteConfirmation.Locked ->
                                    "You can restore these items from Recently deleted inside Locked media for 30 days."
                                pending is PendingDeleteConfirmation.MediaStore && pending.action.fromReview -> {
                                    val size = reviewStorageLabel(pending.mediaItems)
                                    val what = if (itemCount == 1) "This item" else "%1\$,d items".format(itemCount)
                                    "$what ($size) will move to Recently deleted. Space is freed after permanent deletion."
                                }
                                itemCount == 1 -> "This item will move to Recently deleted, where it can be restored."
                                else -> "%1\$,d items will move to Recently deleted, where they can be restored.".format(itemCount)
                            }
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { confirmPendingDelete(pending) }) {
                            Text(
                                text = if (permanent) "Delete forever" else "Move to trash",
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingDeleteConfirmation = null }) {
                            Text("Cancel")
                        }
                    },
                    shape = RoundedCornerShape(20.dp)
                )
            }

            pendingTrashViewerRestore?.let { (item, direction) ->
                AlertDialog(onDismissRequest = { pendingTrashViewerRestore = null },
                    title = { Text(if (item.isBurst) "Restore this burst?" else "Restore this item?") },
                    text = { Text(if (isVaultMedia(item)) "This item will return to Locked media."
                        else "The selected media will return to its original album.") },
                    confirmButton = { TextButton(onClick = {
                        pendingTrashViewerRestore = null
                        performViewerRestore(item, direction)
                    }) { Text("Restore") } },
                    dismissButton = { TextButton(onClick = { pendingTrashViewerRestore = null }) { Text("Cancel") } })
            }
            pendingLockedRestoreConfirmation?.let { pending ->
                val itemCount = pending.mediaItems.size
                AlertDialog(
                    onDismissRequest = { pendingLockedRestoreConfirmation = null },
                    modifier = Modifier
                        .widthIn(min = 340.dp, max = 460.dp)
                        .fillMaxWidth(0.92f),
                    properties = DialogProperties(usePlatformDefaultWidth = false),
                    title = {
                        Text(lockedMediaRestoreTitle(itemCount))
                    },
                    text = {
                        Text(lockedMediaRestoreMessage(itemCount))
                    },
                    confirmButton = {
                        TextButton(
                            onClick = { confirmLockedMediaRestore(pending) }
                        ) {
                            Text("Yes")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingLockedRestoreConfirmation = null }) {
                            Text("No")
                        }
                    },
                    shape = RoundedCornerShape(24.dp)
                )
            }

            pendingLockConfirmation?.let { pending ->
                val itemCount = pending.mediaItems.size
                AlertDialog(
                    onDismissRequest = { pendingLockConfirmation = null },
                    modifier = Modifier
                        .widthIn(min = 340.dp, max = 460.dp)
                        .fillMaxWidth(0.92f),
                    properties = DialogProperties(usePlatformDefaultWidth = false),
                    icon = {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = null
                        )
                    },
                    title = {
                        Text(if (itemCount == 1) "Lock this item?" else "Lock %1$,d items?".format(itemCount))
                    },
                    text = {
                        Text(
                            if (itemCount == 1) {
                                "This item will move to Locked Media and will no longer appear in your gallery. Android may ask you to confirm removing the original."
                            } else {
                                "These items will move to Locked Media and will no longer appear in your gallery. Android may ask you to confirm removing the originals."
                            }
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { confirmLockMedia(pending) }) {
                            Text("Lock")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingLockConfirmation = null }) {
                            Text("Cancel")
                        }
                    },
                    shape = RoundedCornerShape(24.dp)
                )
            }

            if (showSettingsDialog) {
                GallerySettingsSheet(
                    settings = settings,
                    launchAlbums = visibleAlbums,
                    preloadMedia = rawVisibleMedia,
                    mediaManagementAccessStatus = mediaManagementAccessStatus,
                    onRequestMediaManagementAccess = { showMediaManagementExplanation = true },
                    onSettingsChange = { next ->
                        val backgroundChanged = next.backgroundUnifiedScan != settings.backgroundUnifiedScan
                        onSettingsChange(next)
                        if (backgroundChanged) {
                            UnifiedMediaIndexCoordinator.onUnifiedBackgroundSettingChanged(
                                context = context,
                                enabled = next.backgroundUnifiedScan,
                                mediaItems = rawVisibleMedia,
                                favorites = favoriteMediaIds
                            )
                        }
                    },
                    initialPage = settingsStart,
                    onDismiss = { showSettingsDialog = false; settingsStart = SettingsPage.Home },
                    peopleEnabled = peopleState.enabled,
                    onPeopleEnabledChange = { enabled ->
                        peopleState.changeEnabled(enabled)
                        UnifiedMediaIndexCoordinator.onPeoplePreferenceChanged(
                            context = context,
                            mediaItems = rawVisibleMedia,
                            favorites = favoriteMediaIds,
                            enabled = enabled
                        )
                    },
                    onStartUnifiedScan = {
                        UnifiedMediaIndexCoordinator.startForegroundIfNeeded(
                            context = context,
                            mediaItems = rawVisibleMedia,
                            favorites = favoriteMediaIds,
                            force = true
                        )
                    },
                    onPauseUnifiedScan = {
                        UnifiedMediaIndexCoordinator.pauseScan(context)
                    }
                )
            }

            if (showMediaManagementExplanation) {
                AlertDialog(
                    onDismissRequest = { showMediaManagementExplanation = false },
                    modifier = Modifier
                        .widthIn(min = 340.dp, max = 460.dp)
                        .fillMaxWidth(0.92f),
                    properties = DialogProperties(usePlatformDefaultWidth = false),
                    title = { Text("Allow direct media changes?") },
                    text = {
                        Text(
                            "Android requires one one-time switch. On the next screen, turn on 'Allow app to manage media', then return. ${stringResource(R.string.app_name)} can then move, trash, restore, and delete media without the large confirmation block. This is optional and can be revoked in Android Settings."
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                showMediaManagementExplanation = false
                                mediaManagementAccessRepository.requestAccessIntent()?.let {
                                     mediaManagementAccessLauncher.launch(it)
                                }
                            }
                        ) {
                            Text("Continue to Android Settings", fontWeight = FontWeight.SemiBold)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showMediaManagementExplanation = false }) {
                            Text("Not now")
                        }
                    },
                    shape = RoundedCornerShape(24.dp)
                )
            }

            if (createSmartAlbumVisible) SmartAlbumDialog(onDismiss = { createSmartAlbumVisible = false }) { rule ->
                smartAlbumRules = smartAlbumRules + rule
                smartAlbumRepository.save(smartAlbumRules)
                createSmartAlbumVisible = false
            }
            if (vaultSecurityVisible && hiddenVaultUnlocked && !lockedSecurityUiState.isDecoy && destination == GalleryDestination.LockedMedia) {
                VaultSecurityDialog(lockedSecurityUiState, lockedSecurityViewModel) { vaultSecurityVisible = false; lockedSecurityViewModel.clearMessage() }
            }

            if (pendingMoveMediaItems.isNotEmpty()) {
                MoveToAlbumDialog(
                    itemCount = pendingMoveMediaItems.size,
                    targetAlbums = moveTargetAlbums,
                    onDismiss = { pendingMoveMediaItems = emptyList() },
                    onTargetSelected = { album, targetRelativePath ->
                        val normalizedTarget = targetRelativePath.trimEnd('/', '\\')
                        val movingItems = pendingMoveMediaItems.filterNot { mediaItem ->
                            mediaItem.relativePath
                                ?.trimEnd('/', '\\')
                                ?.equals(normalizedTarget, ignoreCase = true) == true
                        }
                        pendingMoveMediaItems = emptyList()
                        if (movingItems.isEmpty()) {
                            selectedMediaIds = emptySet()
                        } else {
                            launchMediaStoreWrite(
                                PendingMediaStoreWriteAction(
                                    mode = MediaStoreWriteMode.MoveToAlbum,
                                    mediaItems = movingItems,
                                    targetAlbumName = album.name,
                                    targetAlbumRelativePath = targetRelativePath
                                )
                            )
                        }
                    }
                )
            }

        }
    }
}
}

@Composable
private fun MoveToAlbumDialog(
    itemCount: Int,
    targetAlbums: List<Pair<Album, String>>,
    onDismiss: () -> Unit,
    onTargetSelected: (Album, String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier
            .widthIn(min = 340.dp, max = 460.dp)
            .fillMaxWidth(0.92f),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.size(44.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(23.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Move to album",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "%1$,d selected".format(itemCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            if (targetAlbums.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = "Create another album before moving these items.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.45f).dp)) {
                    items(targetAlbums, key = { (album, _) -> album.id }) { (album, relativePath) ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 4.dp)
                                .bouncyClickable { onTargetSelected(album, relativePath) },
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                GalleryImage(
                                    imageRes = album.coverRes,
                                    imageUri = album.coverUri,
                                    contentDescription = "",
                                    modifier = Modifier.size(52.dp),
                                    cornerRadius = 13.dp,
                                    thumbnailSize = 160
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = album.name,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "%1$,d items".format(album.itemCount),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Surface(
                                    modifier = Modifier.size(32.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Filled.ChevronRight,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", fontWeight = FontWeight.SemiBold) }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(24.dp)
    )
}

internal enum class SettingsPage(val title: String) {
    Home("Settings"), Albums("Album settings"), Startup("Open on launch"), Appearance("Appearance & grid"),
    Motion("Motion"), Video("Video & viewer"), Privacy("Privacy & access"), Library("People & indexing"),
    Storage("Storage & about");

    val parent: SettingsPage
        get() = when (this) {
            Startup, Privacy, Library -> Albums
            else -> Home
        }
}

@Composable
private fun SettingsOverview(settings: GallerySettings, open: (SettingsPage) -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column {
            fun state(enabled: Boolean) = if (enabled) "on" else "off"
            @Composable fun entry(page: SettingsPage, icon: ImageVector, summary: String) {
                GalleryMenuRow(icon, page.title, summary, { open(page) }, page != SettingsPage.Storage)
            }
            entry(SettingsPage.Albums, Icons.Filled.Collections, "Startup, privacy and indexing")
            entry(SettingsPage.Appearance, Icons.Filled.Palette,
                "${settings.themeMode.label()} · ${settings.palette.label} · ${settings.gridDensity.photoColumns} columns")
            entry(SettingsPage.Motion, Icons.Filled.MotionPhotosOn,
                "Albums ${settings.folderTransitionStyle.label.lowercase()} · Viewer ${settings.viewerTransitionStyle.label.lowercase()}")
            entry(SettingsPage.Video, Icons.Filled.Movie,
                "Autoplay ${state(settings.autoplayVideos)} · ${if (settings.startVideosMuted) "Muted" else "Sound on"}")
            entry(SettingsPage.Storage, Icons.Filled.Storage, "Thumbnail cache and app version")
        }
    }
}

@Composable
private fun AlbumSettingsOverview(
    settings: GallerySettings,
    launchAlbums: List<Album>,
    peopleEnabled: Boolean,
    open: (SettingsPage) -> Unit
) {
    val launchLabel = when (val destination = settings.launchDestination) {
        GalleryLaunchDestination.Photos -> "Photos"
        GalleryLaunchDestination.Albums -> "Albums"
        is GalleryLaunchDestination.Album -> launchAlbums.firstOrNull { it.id == destination.id }?.name
            ?: "Selected album unavailable"
    }
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column {
            GalleryMenuRow(Icons.Filled.Collections, SettingsPage.Startup.title, launchLabel,
                { open(SettingsPage.Startup) }, true)
            GalleryMenuRow(Icons.Filled.Security, SettingsPage.Privacy.title,
                "Trash confirmation, app preview and media access", { open(SettingsPage.Privacy) }, true)
            GalleryMenuRow(Icons.Filled.People, SettingsPage.Library.title,
                "People ${if (peopleEnabled) "on" else "off"} · Background scan ${if (settings.backgroundUnifiedScan) "on" else "off"}",
                { open(SettingsPage.Library) }, false)
        }
    }
}

@Composable
internal fun GallerySettingsSheet(
    settings: GallerySettings,
    mediaManagementAccessStatus: MediaManagementAccessStatus,
    onRequestMediaManagementAccess: () -> Unit,
    onSettingsChange: (GallerySettings) -> Unit,
    onDismiss: () -> Unit,
    peopleEnabled: Boolean = false,
    onPeopleEnabledChange: (Boolean) -> Unit = {},
    unifiedScanProgress: UnifiedScanProgress? = null,
    onStartUnifiedScan: () -> Unit = {},
    onPauseUnifiedScan: () -> Unit = {},
    initialPage: SettingsPage = SettingsPage.Home,
    launchAlbums: List<Album> = emptyList(),
    preloadMedia: List<MediaItem> = emptyList()
) {
    var page by rememberSaveable { mutableStateOf(initialPage) }
    val overviewScroll = rememberScrollState()
    val resolvedProgress = unifiedScanProgress
        ?: UnifiedMediaIndexCoordinator.progress.collectAsStateWithLifecycle().value
    val visibility = remember { MutableTransitionState(false).apply { targetState = true } }
    val latestDismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(visibility.isIdle, visibility.currentState, visibility.targetState) {
        if (visibility.isIdle && !visibility.currentState && !visibility.targetState) latestDismiss()
    }
    fun closeSettings() {
        visibility.targetState = false
    }
    SettingsPanel(visibility, onBack = {
        if (page == SettingsPage.Home) closeSettings() else page = page.parent
    }) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 22.dp, end = 14.dp, top = 16.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (page == SettingsPage.Home) {
                    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                        Icon(Icons.Filled.Settings, contentDescription = null,
                            modifier = Modifier.padding(13.dp).size(25.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                } else {
                    androidx.compose.material3.IconButton(onClick = { page = page.parent }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack,
                            if (page.parent == SettingsPage.Home) "Back to settings" else "Back to album settings")
                    }
                }
                Column(Modifier.weight(1f)) {
                    AnimatedContent(page, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(130)) },
                        label = "Settings title") { active ->
                        Text(active.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    }
                }
                TextButton(onClick = ::closeSettings, enabled = visibility.targetState) {
                    Text("Done", fontWeight = FontWeight.SemiBold)
                }
            }
            AnimatedContent(
                targetState = page,
                modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(),
                transitionSpec = {
                    val direction = if (targetState == initialState.parent) -1 else 1
                    (fadeIn(tween(230, 25)) + slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { direction * it / 8 }) togetherWith
                        (fadeOut(tween(150)) + slideOutHorizontally(tween(230, easing = FastOutSlowInEasing)) { -direction * it / 12 })
                },
                label = "Settings page"
            ) { active ->
                if (active == SettingsPage.Startup) {
                    LaunchDestinationSettings(settings.launchDestination, launchAlbums) { destination ->
                        onSettingsChange(settings.copy(launchDestination = destination))
                    }
                    return@AnimatedContent
                }
                val scroll = if (active == SettingsPage.Home) overviewScroll else rememberScrollState()
                Column(Modifier.fillMaxSize()) {
                    if (active == SettingsPage.Motion) SettingsMotionPreview(settings)
                    Column(
                        Modifier.weight(1f).verticalScroll(scroll).padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        when (active) {
                            SettingsPage.Home -> SettingsOverview(settings) { page = it }
                            SettingsPage.Albums -> {
                                AlbumSettingsOverview(settings, launchAlbums, peopleEnabled) { page = it }
                                GallerySettingsGroup("Album list") {
                                    SettingsSwitchRow("Favorites album", "Show Favorites in the album list",
                                        settings.showFavoritesAlbum, { onSettingsChange(settings.copy(showFavoritesAlbum = it)) })
                                }
                            }
                            SettingsPage.Startup -> Unit
                            SettingsPage.Appearance -> {
                                GallerySettingsGroup("Appearance") {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        GalleryThemeMode.entries.forEach { mode ->
                                            SettingsChoiceChip(mode.label(), settings.themeMode == mode,
                                                { onSettingsChange(settings.copy(themeMode = mode)) }, Modifier.weight(1f))
                                        }
                                    }
                                    SettingsSwitchRow(
                                        "Match app icon to theme",
                                        "Swap the launcher icon on Light/Dark changes. Some launchers remove the old home-screen shortcut.",
                                        settings.matchLauncherIconToTheme,
                                        { onSettingsChange(settings.copy(matchLauncherIconToTheme = it)) }
                                    )
                                    Text("Color palette", style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.padding(top = 6.dp))
                                    GalleryPalette.entries.forEach { palette ->
                                        GalleryPaletteChoice(palette, settings.palette == palette,
                                            onClick = { onSettingsChange(settings.copy(palette = palette)) })
                                    }
                                }
                                GallerySettingsGroup("Grid layout") {
                                    Text("Columns in Photos and albums", style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    GalleryGridDensity.entries.chunked(2).forEach { choices ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            choices.forEach { density ->
                                                SettingsChoiceChip("${density.photoColumns} · ${density.label()}", settings.gridDensity == density,
                                                    { onSettingsChange(settings.copy(gridDensity = density)) }, Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                                GallerySettingsGroup("Album cover shape") {
                                    TileShapePicker(settings.albumTileShape, album = true) {
                                        onSettingsChange(settings.copy(albumTileShape = it))
                                    }
                                }
                                GallerySettingsGroup("Photo and video shape") {
                                    TileShapePicker(settings.mediaTileShape, album = false) {
                                        onSettingsChange(settings.copy(mediaTileShape = it))
                                    }
                                }
                            }
                            SettingsPage.Motion -> {
                                GallerySettingsGroup("Motion controls") {
                                    com.example.nativegallery.ui.components.RefreshStyleSetting(settings.refreshStyle) {
                                        onSettingsChange(settings.copy(refreshStyle = it))
                                    }
                                    SettingsSwitchRow("Launch aperture animation", "Show the viewfinder shutter intro when opening Photo Lane",
                                        settings.showLaunchIntro,
                                        { onSettingsChange(settings.copy(showLaunchIntro = it)) })
                                    SettingsSectionTitle("Folders")
                                    SettingsSwitchRow("Spring animation", "Use spring motion when opening and closing albums",
                                        settings.useClassicAlbumAnimation,
                                        { onSettingsChange(settings.copy(useClassicAlbumAnimation = it)) })
                                    FolderTransitionStyle.entries.forEach { style ->
                                        SettingsChoiceRow(style.label(), style.description(), settings.folderTransitionStyle == style,
                                            onClick = { onSettingsChange(settings.copy(folderTransitionStyle = style)) })
                                    }
                                    SettingsSectionTitle("Photos and videos")
                                    ViewerTransitionStyle.entries.forEach { style ->
                                        SettingsChoiceRow(style.label, style.description, settings.viewerTransitionStyle == style,
                                            onClick = { onSettingsChange(settings.copy(viewerTransitionStyle = style)) })
                                    }
                                }
                            }
                            SettingsPage.Video -> {
                                GallerySettingsGroup("Video & viewer") {
                                    SettingsSwitchRow("Autoplay videos", "Start the active video when it opens", settings.autoplayVideos,
                                        { onSettingsChange(settings.copy(autoplayVideos = it)) })
                                    SettingsSwitchRow("Start muted", "Open videos with volume at zero", settings.startVideosMuted,
                                        { onSettingsChange(settings.copy(startVideosMuted = it)) })
                                    SettingsSwitchRow("Loop videos", "Automatically replay videos when they finish", settings.loopVideos,
                                        { onSettingsChange(settings.copy(loopVideos = it)) })
                                    SettingsSwitchRow("Video durations in grids", "Show the length on video thumbnails",
                                        settings.showVideoDurations, { onSettingsChange(settings.copy(showVideoDurations = it)) })
                                    SettingsSwitchRow("Photo filmstrip", "Show nearby photos below the open photo",
                                        settings.showViewerFilmstrip, { onSettingsChange(settings.copy(showViewerFilmstrip = it)) })
                                    SettingsSwitchRow("Keep screen awake", "Prevent screen timeout while viewing photos and videos",
                                        settings.keepScreenOnInViewer,
                                        { onSettingsChange(settings.copy(keepScreenOnInViewer = it)) })
                                    SettingsSwitchRow("Maximum viewer brightness", "Boost screen brightness while viewing full-screen media",
                                        settings.viewerMaxBrightness,
                                        { onSettingsChange(settings.copy(viewerMaxBrightness = it)) })
                                }
                                GallerySettingsGroup("Display") {
                                    SettingsSwitchRow("Smooth mode", "Use the highest available refresh rate", settings.performanceMode,
                                        { onSettingsChange(settings.copy(performanceMode = it)) })
                                }
                            }
                            SettingsPage.Privacy -> {
                                GallerySettingsGroup("Privacy & safety") {
                                    SettingsSwitchRow("Confirm before trashing",
                                        "Always ask for app confirmation before sending visible photos or videos to Trash",
                                        settings.confirmBeforeTrash,
                                        { onSettingsChange(settings.copy(confirmBeforeTrash = it)) })
                                    SettingsSwitchRow("Hide preview in Recents",
                                        "Mask app snapshots inside Android's recent apps switcher",
                                        settings.hideAppPreviewInRecents,
                                        { onSettingsChange(settings.copy(hideAppPreviewInRecents = it)) })
                                }
                                if (mediaManagementAccessStatus.state == MediaManagementAccessState.Granted ||
                                    mediaManagementAccessStatus.state == MediaManagementAccessState.Requestable) {
                                    GallerySettingsGroup("Library access") {
                                        MediaManagementSettingsRow(mediaManagementAccessStatus, onRequestMediaManagementAccess)
                                    }
                                }
                            }
                            SettingsPage.Library -> {
                                GallerySettingsGroup("People") {
                                    SettingsSwitchRow("Group photos by face",
                                        "Show People above Recently deleted in Albums. Faces are processed on this device. Turning this off clears face data.",
                                        peopleEnabled, onPeopleEnabledChange)
                                }
                                GallerySettingsGroup("Smart library indexing") {
                                    SettingsSwitchRow(
                                        "Unified background scan",
                                        "Scan each photo once for Moments, Documents, Screenshots, Places, People, and Private copies, continuing silently when the app closes.",
                                        settings.backgroundUnifiedScan,
                                        { onSettingsChange(settings.copy(backgroundUnifiedScan = it)) }
                                    )
                                    if (resolvedProgress.totalCount > 0 || resolvedProgress.scanning || resolvedProgress.paused) {
                                        val unifiedComplete = !resolvedProgress.scanning &&
                                            !resolvedProgress.paused &&
                                            resolvedProgress.totalCount > 0 &&
                                            resolvedProgress.indexedCount + resolvedProgress.failedCount >= resolvedProgress.totalCount
                                        ScanProgressCard(
                                            title = when {
                                                resolvedProgress.scanning -> "Indexing library"
                                                resolvedProgress.paused -> "Unified scan paused"
                                                unifiedComplete -> "Library fully indexed"
                                                else -> "Unified scan"
                                            },
                                            active = resolvedProgress.scanning,
                                            count = resolvedProgress.indexedCount,
                                            total = resolvedProgress.totalCount,
                                            baseline = resolvedProgress.baselineCount,
                                            actionLabel = when {
                                                resolvedProgress.scanning -> "Pause"
                                                resolvedProgress.paused -> "Resume"
                                                else -> "Scan now"
                                            },
                                            onAction = if (resolvedProgress.scanning) onPauseUnifiedScan else onStartUnifiedScan,
                                            paused = resolvedProgress.paused,
                                            subtitle = when {
                                                resolvedProgress.scanning && resolvedProgress.totalCount <= 0 -> "Loading media library…"
                                                resolvedProgress.scanning -> "Moments · Docs · Screenshots · Places · Private"
                                                resolvedProgress.paused -> "Paused · Resume when ready"
                                                unifiedComplete && resolvedProgress.failedCount > 0 ->
                                                    "All available items indexed · ${resolvedProgress.failedCount} skipped"
                                                unifiedComplete -> "All features indexed on device"
                                                else -> "Ready to index remaining items"
                                            },
                                            failedCount = resolvedProgress.failedCount
                                        )
                                    } else {
                                        androidx.compose.material3.FilledTonalButton(
                                            onClick = onStartUnifiedScan,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("Scan library once now")
                                        }
                                    }
                                    BackgroundScanReadinessNotice(
                                        backgroundEnabled = settings.backgroundUnifiedScan,
                                        complete = resolvedProgress.totalCount > 0 &&
                                            resolvedProgress.indexedCount + resolvedProgress.failedCount >= resolvedProgress.totalCount &&
                                            !resolvedProgress.scanning
                                    )
                                }
                            }
                            SettingsPage.Storage -> {
                                GallerySettingsGroup("Storage & cache") {
                                    ThumbnailCacheSettings(preloadMedia)
                                }
                                GallerySettingsGroup("About") {
                                    val aboutContext = LocalContext.current
                                    val versionName = remember(aboutContext) {
                                        runCatching {
                                            @Suppress("DEPRECATION")
                                            aboutContext.packageManager.getPackageInfo(aboutContext.packageName, 0).versionName
                                        }.getOrNull() ?: "1.0"
                                    }
                                    Text(
                                        text = "${stringResource(R.string.app_name)} · Version $versionName",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Private on-device gallery with adaptive dark/light icons, optical transitions, encrypted vault & smart discovery.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsPanel(
    visibility: MutableTransitionState<Boolean>,
    onBack: () -> Unit,
    content: @Composable () -> Unit
) {
    Dialog(
        onDismissRequest = onBack,
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            AnimatedVisibility(
                visibleState = visibility,
                modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().fillMaxHeight(.86f),
                enter = slideInVertically(tween(350, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(180)),
                exit = slideOutVertically(tween(260, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(220))
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize().testTag("gallery-settings-sheet"),
                    shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
                    color = MaterialTheme.colorScheme.surface,
                    content = content
                )
            }
        }
    }
}

@Composable
private fun GalleryPaletteChoice(palette: GalleryPalette, selected: Boolean, onClick: () -> Unit) {
    val preview = galleryColorScheme(palette, dark = false)
    Surface(
        modifier = Modifier.fillMaxWidth().solarTactile(onClick = onClick)
            .semantics { role = Role.RadioButton; this.selected = selected },
        shape = RoundedCornerShape(20.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                listOf(preview.primary, preview.primaryContainer, preview.tertiary).forEach { color ->
                    Box(Modifier.size(17.dp, 34.dp).background(color, RoundedCornerShape(9.dp)))
                }
            }
            Column(Modifier.weight(1f)) {
                Text(palette.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(palette.description, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            RadioButton(selected = selected, onClick = null)
        }
    }
}

@Composable
private fun GallerySettingsGroup(
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun MediaManagementSettingsRow(
    status: MediaManagementAccessStatus,
    onRequestAccess: () -> Unit
) {
    val granted = status.isGranted
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = if (granted) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.68f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            1.dp,
            if (granted) MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 11.dp, end = 8.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Direct media changes",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (granted) {
                        "Enabled. Locking, moving, and deleting can skip repeated Android confirmations."
                    } else {
                        "Turn on Android's media-management switch once to remove repeated confirmation blocks."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (granted) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "Direct media changes enabled",
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(24.dp)
                )
            } else {
                TextButton(onClick = onRequestAccess) {
                    Text("Set up", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
@Composable
private fun SettingsSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun SettingsChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .semantics { this.selected = selected }
            .bouncyClickable(onClick = onClick),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun TileShapePicker(shape: GalleryTileShape, album: Boolean, onSelect: (GalleryTileShape) -> Unit) {
    val radius = if (album) 14.dp else 0.dp
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(68.dp).clipGalleryTile(radius, album)
            .background(MaterialTheme.colorScheme.primary))
    }
    GalleryTileShape.entries.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            row.forEach { option ->
                val selected = option == shape
                val chipColor by animateColorAsState(
                    if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    tween(180), label = "shape option background"
                )
                Surface(
                    modifier = Modifier.weight(1f).semantics { this.selected = selected },
                    onClick = { onSelect(option) },
                    shape = RoundedCornerShape(12.dp),
                    color = chipColor
                ) {
                    Column(Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.size(24.dp).clip(galleryTilePreview(option, if (album) 5.dp else 0.dp, album))
                            .background(MaterialTheme.colorScheme.primary))
                        Text(option.label, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun LaunchDestinationSettings(
    destination: GalleryLaunchDestination,
    albums: List<Album>,
    onSelect: (GalleryLaunchDestination) -> Unit
) {
    val orderedAlbums = remember(albums) {
        albums.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }
    val savedAlbumId = (destination as? GalleryLaunchDestination.Album)?.id
    val selectedAlbum = remember(orderedAlbums, savedAlbumId) { orderedAlbums.firstOrNull { it.id == savedAlbumId } }
    var expanded by rememberSaveable { mutableStateOf(savedAlbumId != null) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            SettingsChoiceRow("Photos", "Open the photo timeline", destination == GalleryLaunchDestination.Photos) {
                onSelect(GalleryLaunchDestination.Photos)
            }
        }
        item {
            SettingsChoiceRow("Albums", "Open the album list", destination == GalleryLaunchDestination.Albums) {
                onSelect(GalleryLaunchDestination.Albums)
            }
        }
        item(key = "specific-album") {
            val rotation by animateFloatAsState(if (expanded) 180f else 0f, tween(220), label = "Album selector")
            Surface(
                onClick = { expanded = !expanded },
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().semantics {
                    stateDescription = if (expanded) "Expanded" else "Collapsed"
                }
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (selectedAlbum != null) SettingsAlbumThumbnail(selectedAlbum)
                    else Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(36.dp))
                    Column(Modifier.weight(1f)) {
                        Text("A specific album", style = MaterialTheme.typography.titleSmall)
                        Text(
                            selectedAlbum?.name ?: when {
                                savedAlbumId != null -> "Selected album unavailable"
                                orderedAlbums.isEmpty() -> "No albums available"
                                else -> "${orderedAlbums.size} albums"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(Icons.Filled.ExpandMore, contentDescription = null,
                        modifier = Modifier.graphicsLayer { rotationZ = rotation })
                }
            }
        }
        if (expanded) {
            if (savedAlbumId != null && selectedAlbum == null) item(key = "unavailable-album") {
                Text("Gallery will open the album list until the selected album is available.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(8.dp))
            }
            items(orderedAlbums, key = { "launch-album:${it.id}" }, contentType = { "launch-album" }) { album ->
                val count = album.itemCount
                SettingsChoiceRow(album.name, if (count == 1) "1 item" else "$count items", album.id == savedAlbumId,
                    modifier = Modifier.animateItem(fadeInSpec = tween(220), fadeOutSpec = tween(150)),
                    album = album) {
                    onSelect(GalleryLaunchDestination.Album(album.id))
                }
            }
        }
    }
}

@Composable
private fun SettingsAlbumThumbnail(album: Album) {
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(9.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        if (album.coverUri == null && album.coverRes == null) {
            Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(20.dp))
        } else {
            GalleryImage(imageRes = album.coverRes, imageUri = album.coverUri, contentDescription = "",
                modifier = Modifier.fillMaxSize(), cornerRadius = 0.dp, thumbnailSize = 128,
                animatedPlaceholder = false, isVideo = album.hasVideoBadge)
        }
    }
}

@Composable
private fun SettingsChoiceRow(
    label: String,
    description: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    album: Album? = null,
    onClick: () -> Unit
) {
    val background by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
        else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.35f),
        tween(170),
        label = "settings choice background"
    )
    val checkAlpha by animateFloatAsState(if (selected) 1f else 0f, tween(170), label = "settings choice check")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { this.selected = selected }
            .bouncyClickable(onClick = onClick)
            .background(background, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (album != null) SettingsAlbumThumbnail(album)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(24.dp).graphicsLayer { alpha = checkAlpha })
    }
}

@Composable
private fun SettingsSwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val view = LocalView.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { }
            .toggleable(value = checked, role = Role.Switch,
                interactionSource = remember { MutableInteractionSource() }, indication = null,
                onValueChange = { next ->
                    if (next != checked) {
                        // Some ColorOS drivers discard TOGGLE_OFF's texture effect.
                        // Use the standard click for reliable feedback in both directions.
                        view.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
                        onCheckedChange(next)
                    }
                })
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

private fun GalleryThemeMode.label(): String {
    return when (this) {
        GalleryThemeMode.System -> "System"
        GalleryThemeMode.Light -> "Light"
        GalleryThemeMode.Dark -> "Dark"
    }
}

private fun GalleryGridDensity.label(): String {
    return when (this) {
        GalleryGridDensity.Single -> "Single"
        GalleryGridDensity.Spacious -> "Spacious"
        GalleryGridDensity.Comfortable -> "Comfort"
        GalleryGridDensity.Compact -> "Compact"
        GalleryGridDensity.Dense -> "Dense"
        GalleryGridDensity.Micro -> "Micro"
    }
}

private fun GalleryGridDensity.defaultAlbumGridMode(): AlbumDetailGridMode {
    return when (this) {
        GalleryGridDensity.Single -> AlbumDetailGridMode.Single
        GalleryGridDensity.Spacious -> AlbumDetailGridMode.Spacious
        GalleryGridDensity.Comfortable -> AlbumDetailGridMode.Comfortable
        GalleryGridDensity.Compact -> AlbumDetailGridMode.Compact
        GalleryGridDensity.Dense -> AlbumDetailGridMode.Dense
        GalleryGridDensity.Micro -> AlbumDetailGridMode.Micro
    }
}

private fun FolderTransitionStyle.label(): String = this.label

private fun FolderTransitionStyle.description(): String = this.description
@Composable
private fun GalleryMenuScreen(
    contentPadding: PaddingValues,
    maxContentWidth: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp.Unspecified,
    unifiedScanProgress: UnifiedScanProgress? = null,
    backgroundUnifiedScanEnabled: Boolean = true,
    peopleEnabled: Boolean = false,
    onStartUnifiedScan: () -> Unit = {},
    onPauseUnifiedScan: () -> Unit = {},
    onTogglePeopleIncluded: (Boolean) -> Unit = {},
    onOpenHiddenItems: () -> Unit,
    onOpenLockedMedia: () -> Unit,
    onOpenRecentlyDeleted: () -> Unit,
    onOpenDocuments: () -> Unit,
    onOpenMoments: () -> Unit,
    onOpenPlaces: () -> Unit,
    onOpenCollage: () -> Unit,
    onOpenUsefulScreenshots: () -> Unit,
    onOpenPhotoReview: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenCleanup: () -> Unit
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val context = LocalContext.current
    val versionName = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull().orEmpty()
    }
        val sidePadding = if (
            maxContentWidth != androidx.compose.ui.unit.Dp.Unspecified && maxWidth > maxContentWidth
        ) {
            (maxWidth - maxContentWidth) / 2 + 26.dp
        } else {
            26.dp
        }
        val topPadding = if (maxWidth > maxHeight) 36.dp else 104.dp
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = sidePadding,
                    top = topPadding,
                    end = sidePadding,
                    bottom = contentPadding.calculateBottomPadding() + 28.dp
                )
        ) {
        Text(
            text = "Menu",
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Gallery settings and tools",
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Normal
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(18.dp))
        val resolvedProgress = unifiedScanProgress
            ?: UnifiedMediaIndexCoordinator.progress.collectAsStateWithLifecycle().value
        UnifiedMenuIndexCard(
            progress = resolvedProgress,
            backgroundEnabled = backgroundUnifiedScanEnabled,
            peopleEnabled = peopleEnabled,
            onStartScan = onStartUnifiedScan,
            onPauseScan = onPauseUnifiedScan,
            onTogglePeople = onTogglePeopleIncluded
        )
        Spacer(Modifier.height(20.dp))
        Text(
            text = "Tools & Organization",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            shadowElevation = 1.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                GalleryMenuRow(
                    icon = Icons.Filled.Collections,
                    label = "Moments",
                    description = "Your trips, past days and saved moments",
                    onClick = onOpenMoments,
                    showDivider = true
                )
                GalleryMenuRow(
                    icon = Icons.Filled.Public,
                    label = "Places",
                    description = "See where your photos were taken",
                    onClick = onOpenPlaces,
                    showDivider = true
                )
                GalleryMenuRow(
                    icon = Icons.Filled.GridView,
                    label = "Collage studio",
                    description = "Arrange photos in a collage",
                    onClick = onOpenCollage,
                    showDivider = true
                )
                GalleryMenuRow(
                    icon = Icons.Filled.Swipe,
                    label = "Keep or Trash",
                    description = "Mark photos and videos to keep or trash, then confirm",
                    onClick = onOpenPhotoReview,
                    showDivider = true
                )
                GalleryMenuRow(
                    icon = Icons.Filled.Image,
                    label = "Useful screenshots",
                    description = "Copy codes, open links, pin and search screenshots",
                    onClick = onOpenUsefulScreenshots,
                    showDivider = true
                )
                GalleryMenuRow(
                    icon = Icons.Filled.Description,
                    label = "Document photos",
                    description = "Browse bills, menus, letters and forms",
                    onClick = onOpenDocuments,
                    showDivider = false
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = "Privacy & Storage",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            shadowElevation = 1.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                GalleryMenuRow(
                    icon = Icons.Filled.Lock,
                    label = "Locked media",
                    description = "PIN, face, or fingerprint protected items",
                    onClick = onOpenLockedMedia,
                    showDivider = true
                )
                GalleryMenuRow(
                    icon = Icons.Filled.Security,
                    label = "Hidden albums",
                    description = "Hidden albums still appear in other apps",
                    onClick = onOpenHiddenItems,
                    showDivider = true
                )
                GalleryMenuRow(
                    icon = Icons.Filled.Delete,
                    label = "Recently deleted",
                    description = "Photos and videos removed in the last 30 days",
                    onClick = onOpenRecentlyDeleted,
                    showDivider = true
                )
                GalleryMenuRow(
                    icon = Icons.Filled.CleaningServices,
                    label = "Cleanup",
                    description = "Review duplicate candidates and large files",
                    onClick = onOpenCleanup,
                    showDivider = false
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = "Preferences",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            shadowElevation = 1.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                GalleryMenuRow(
                    icon = Icons.Filled.Palette,
                    label = "Appearance",
                    description = "Color palettes and light or dark mode",
                    onClick = onOpenAppearance,
                    showDivider = true
                )
                GalleryMenuRow(
                    icon = Icons.Filled.Settings,
                    label = "Settings",
                    description = "Theme, layout, playback and performance",
                    onClick = onOpenSettings,
                    showDivider = false
                )
            }
        }
        Spacer(Modifier.height(26.dp))
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = "v$versionName",
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Normal
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        }
    }
}

@Composable
internal fun UnifiedMenuIndexCard(
    progress: UnifiedScanProgress,
    backgroundEnabled: Boolean,
    peopleEnabled: Boolean,
    onStartScan: () -> Unit,
    onPauseScan: () -> Unit,
    onTogglePeople: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val hasTotal = progress.totalCount > 0
    val complete = !progress.scanning && !progress.paused && hasTotal &&
        progress.indexedCount + progress.failedCount >= progress.totalCount
    var expanded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(progress.scanning) { if (progress.scanning) expanded = false }
    val showDetails = !complete || expanded
    val statusTitle = when {
        progress.scanning && !hasTotal -> "Preparing library scan"
        progress.scanning -> "Scanning library"
        progress.paused -> "Library scan paused"
        complete && progress.failedCount > 0 -> "Scan finished · ${progress.failedCount} skipped"
        complete -> "Library scanned"
        else -> "Library scan"
    }
    val phaseSubtitle = when {
        progress.scanning && !hasTotal -> "Finding photos and videos…"
        progress.scanning -> "Processing photos on this device"
        progress.paused -> "Paused · Tap Resume anytime"
        complete && progress.failedCount > 0 ->
            "${progress.failedCount} items could not be scanned"
        complete -> "All available photos have been scanned"
        else -> "Tap Scan now to finish remaining photos"
    }
    val coverageLine = buildString {
        append("Moments")
        if (progress.momentsTotalCount > 0) {
            append(" (${progress.momentsIndexedCount}/${progress.momentsTotalCount})")
        }
        append(" · Docs · Screenshots · Places · Private sharing")
        if (peopleEnabled) append(" · People")
    }
    val borderColor = if (progress.scanning && !progress.paused) {
        colors.primary.copy(alpha = 0.28f)
    } else {
        colors.outlineVariant.copy(alpha = 0.35f)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("unified-menu-index-card"),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ScanStatusIndicator(
                    active = progress.scanning,
                    paused = progress.paused,
                    complete = complete
                )
                Text(
                    text = statusTitle,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                AnimatedVisibility(
                    visible = showDetails && (hasTotal || progress.scanning || progress.paused),
                    enter = fadeIn(tween(180)) + expandHorizontally(tween(280, easing = FastOutSlowInEasing)),
                    exit = fadeOut(tween(100)) + shrinkHorizontally(tween(240, easing = FastOutSlowInEasing)),
                    label = "library percentage"
                ) {
                    ScanPercentagePill(
                        count = progress.indexedCount,
                        total = progress.totalCount,
                        active = progress.scanning,
                        paused = progress.paused,
                        failedCount = progress.failedCount
                    )
                }
                if (complete) TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.widthIn(min = 80.dp)
                ) {
                    AnimatedContent(
                        targetState = expanded,
                        transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(100)) },
                        label = "library details label"
                    ) { isExpanded -> Text(if (isExpanded) "Hide" else "Details") }
                }
            }

            AnimatedVisibility(
                visible = showDetails,
                enter = expandVertically(tween(300, easing = FastOutSlowInEasing), expandFrom = Alignment.Top) +
                    fadeIn(tween(180, delayMillis = 40)),
                exit = shrinkVertically(tween(240, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Top) +
                    fadeOut(tween(120)),
                label = "library details"
            ) {
            // Keep the gap inside the animated content so the rows below never jump.
            Column(
                modifier = Modifier.padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
            if (hasTotal || progress.scanning || progress.paused) {
                ScanProgressTrack(
                    active = progress.scanning,
                    paused = progress.paused,
                    count = progress.indexedCount,
                    total = progress.totalCount,
                    failedCount = progress.failedCount
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = phaseSubtitle,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                    if (hasTotal) {
                        LiveScanCounter(
                            count = progress.indexedCount,
                            total = progress.totalCount,
                            baseline = progress.baselineCount
                        )
                    }
                }
            }

            Text(
                text = coverageLine,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                androidx.compose.material3.FilterChip(
                    selected = peopleEnabled,
                    onClick = { onTogglePeople(!peopleEnabled) },
                    label = {
                        Text(if (peopleEnabled) "People included" else "Include People")
                    }
                )
                Spacer(Modifier.weight(1f))
                androidx.compose.material3.FilledTonalButton(
                    onClick = if (progress.scanning) onPauseScan else onStartScan,
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Text(
                        when {
                            progress.scanning -> "Pause"
                            complete -> "Recheck"
                            progress.paused -> "Resume"
                            else -> "Scan now"
                        }
                    )
                }
            }

            Text(
                text = if (backgroundEnabled) {
                    "Each photo is decoded once. Continues silently in background when you close the app."
                } else {
                    "Background scanning is turned off in Settings."
                },
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant.copy(alpha = 0.85f)
            )

            BackgroundScanReadinessNotice(
                backgroundEnabled = backgroundEnabled,
                complete = complete
            )
            }
            }
        }
    }
}

@Composable
private fun BackgroundScanReadinessNotice(
    backgroundEnabled: Boolean,
    complete: Boolean,
    modifier: Modifier = Modifier
) {
    if (!backgroundEnabled || complete) return
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var readiness by remember(context) { mutableStateOf(BackgroundScanReadinessHelper.readStatus(context)) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        readiness = BackgroundScanReadinessHelper.readStatus(context)
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                readiness = BackgroundScanReadinessHelper.readStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val needsBattery = readiness.requiresBackgroundPermissionAction
    val needsNotification = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !readiness.notificationsEnabled
    val oemAutoLaunchPath = remember { BackgroundScanReadinessHelper.oemAutoLaunchSettingPath() }
    if (!needsBattery && !needsNotification && oemAutoLaunchPath == null) return

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (needsBattery) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Battery optimization can pause closed-app scans. Allow unrestricted background activity to finish without interruption.",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    androidx.compose.material3.TextButton(
                        onClick = { BackgroundScanReadinessHelper.openBackgroundBatterySettings(context) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("Allow")
                    }
                }
            }
            if (needsNotification) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Optional: allow silent progress status so the system keeps background scanning prioritized.",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    androidx.compose.material3.TextButton(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("Enable")
                    }
                }
            }
            if (oemAutoLaunchPath != null) {
                Text(
                    text = "If closing the app pauses indexing, allow Auto launch in $oemAutoLaunchPath.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                )
            }
        }
    }
}

@Composable
private fun GalleryMenuRow(
    icon: ImageVector,
    label: String,
    description: String,
    onClick: () -> Unit,
    showDivider: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .bouncyClickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 82.dp)
                .padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(46.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(11.dp)
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 15.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Normal
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.56f),
                modifier = Modifier.size(20.dp)
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 78.dp, end = 18.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.46f)
            )
        }
    }
}
@Composable
private fun rememberSeparatingFoldBounds(context: Context): android.graphics.Rect? {
    val activity = remember(context) { context.findActivity() } ?: return null
    val foldBoundsFlow = remember(context, activity) {
        WindowInfoTracker.getOrCreate(context)
            .windowLayoutInfo(activity)
            .map { layoutInfo ->
                layoutInfo.displayFeatures
                    .filterIsInstance<FoldingFeature>()
                    .firstOrNull { feature ->
                        feature.isSeparating ||
                            feature.occlusionType == FoldingFeature.OcclusionType.FULL
                    }
                    ?.bounds
                    ?.let { bounds -> android.graphics.Rect(bounds) }
            }
    }
    val foldBounds by foldBoundsFlow.collectAsStateWithLifecycle(initialValue = null)
    return foldBounds
}

private tailrec fun Context.findActivity(): Activity? {
    return when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}

@Suppress("DEPRECATION") // API 28/29 compatibility; newer devices use the authenticator-specific check.
private fun Context.supportsBiometricPrompt(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
    return runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val manager = getSystemService(android.hardware.biometrics.BiometricManager::class.java)
            val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) manager?.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK)
                else manager?.canAuthenticate()
            result == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS
        } else {
            val manager = getSystemService(android.hardware.fingerprint.FingerprintManager::class.java)
            manager?.isHardwareDetected == true && manager.hasEnrolledFingerprints()
        }
    }.getOrDefault(false)
}
private fun visibleMedia(
    mediaItems: List<MediaItem>,
    hiddenAlbumIds: Set<String>,
    hiddenMediaIds: Set<String>
): List<MediaItem> {
    return mediaItems.filterNot { hiddenAlbumIds.contains(it.albumId) || hiddenMediaIds.contains(it.id) }
}

private fun hiddenManageableAlbums(
    albums: List<Album>,
    mediaItems: List<MediaItem>
): List<Album> {
    val mediaByAlbum = mediaItems.groupBy { it.albumId }
    return albums
        .filterNot { it.isAllPhotos }
        .map { album ->
            val albumMedia = mediaByAlbum[album.id].orEmpty()
            if (albumMedia.isEmpty()) {
                album
            } else {
                val cover = albumMedia.first()
                album.copy(
                    itemCount = albumMedia.size,
                    coverMediaIds = albumMedia.take(4).map { it.id },
                    coverRes = cover.imageRes ?: album.coverRes,
                    coverUri = cover.contentUri ?: album.coverUri
                )
            }
        }
}

private fun visibleAlbums(
    albums: List<Album>,
    allMedia: List<MediaItem>,
    visibleMedia: List<MediaItem>,
    hiddenAlbumIds: Set<String>
): List<Album> {
    val allAlbumIds = allMedia.map { it.albumId }.toSet()
    val mediaByAlbum = visibleMedia.groupBy { it.albumId }
    return albums.mapNotNull { album ->
        when {
            album.isAllPhotos -> {
                val cover = visibleMedia.firstOrNull()
                album.copy(
                    itemCount = visibleMedia.size,
                    coverMediaIds = visibleMedia.take(4).map { it.id },
                    coverRes = cover?.imageRes ?: album.coverRes,
                    coverUri = cover?.contentUri ?: album.coverUri
                )
            }
            hiddenAlbumIds.contains(album.id) -> null
            allAlbumIds.contains(album.id) -> {
                val albumMedia = mediaByAlbum[album.id].orEmpty()
                if (albumMedia.isEmpty()) {
                    null
                } else {
                    val cover = albumMedia.first()
                    album.copy(
                        itemCount = albumMedia.size,
                        coverMediaIds = albumMedia.take(4).map { it.id },
                        coverRes = cover.imageRes ?: album.coverRes,
                        coverUri = cover.contentUri ?: album.coverUri
                    )
                }
            }
            else -> album
        }
    }
}

private fun favoriteAlbum(favoriteMedia: List<MediaItem>): Album? {
    if (favoriteMedia.isEmpty()) return null
    val cover = favoriteMedia.first()
    return Album(
        id = FavoritesAlbumId,
        name = "Favorites",
        itemCount = favoriteMedia.size,
        coverMediaIds = favoriteMedia.take(4).map { it.id },
        coverRes = cover.imageRes,
        coverUri = cover.contentUri,
        hasVideoBadge = cover.isVideo,
        coverMediaItem = cover
    )
}

private fun albumsWithFavorites(
    albums: List<Album>,
    favoriteAlbum: Album?
): List<Album> {
    val albumsWithoutFavorites = albums.filterNot { it.id == FavoritesAlbumId }
    if (favoriteAlbum == null) return albumsWithoutFavorites

    val allPhotosIndex = albumsWithoutFavorites.indexOfFirst { it.isAllPhotos }
    if (allPhotosIndex < 0) {
        return listOf(favoriteAlbum) + albumsWithoutFavorites
    }

    return buildList {
        addAll(albumsWithoutFavorites.take(allPhotosIndex + 1))
        add(favoriteAlbum)
        addAll(albumsWithoutFavorites.drop(allPhotosIndex + 1))
    }
}

private fun appMediaForAlbum(
    album: Album,
    mediaItems: List<MediaItem>,
    favoriteMediaIds: Set<String>
): List<MediaItem> {
    return if (album.id == FavoritesAlbumId) {
        mediaItems.filter { favoriteMediaIds.contains(it.id) }
    } else {
        GalleryPrivacyFilter.mediaForAlbum(album, mediaItems)
    }
}

// Subscribe just this handler to transient Back actions. Resolve again on
// delivery so an immediate Back reverses the live motion, even between frames.
@Composable
private fun GalleryBackHandler(
    resolve: () -> GalleryBackAction,
    reviewHandlesBack: Boolean,
    peopleGridOpen: Boolean,
    dispatch: (GalleryBackAction) -> Unit
) {
    val enabled = !reviewHandlesBack && (resolve() != GalleryBackAction.System || peopleGridOpen)
    BackHandler(enabled = enabled) { dispatch(resolve()) }
}

private fun mediaForAlbumFast(
    album: Album,
    visibleMedia: List<MediaItem>,
    visibleMediaByAlbum: Map<String, List<MediaItem>>,
    favoriteMedia: List<MediaItem>
): List<MediaItem> {
    return when {
        album.id == FavoritesAlbumId -> favoriteMedia
        album.isAllPhotos -> visibleMedia
        else -> visibleMediaByAlbum[album.id].orEmpty()
    }
}
private fun mediaForAlbum(
    album: Album,
    mediaItems: List<MediaItem>
): List<MediaItem> {
    return if (album.isAllPhotos) {
        mediaItems
    } else {
        mediaItems.filter { it.albumId == album.id }
    }
}

/** Observe the moving cover here, below the retained pager and its scaffold. */
@Composable
internal fun AlbumTransitionHost(
    current: () -> AlbumTransitionSpec?,
    committedKey: () -> Int,
    settledAlbum: Album?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    rootBoundsInWindow: Rect,
    transitionStyle: FolderTransitionStyle,
    useClassicAnimation: Boolean,
    onCommitted: (AlbumTransitionSpec) -> Unit,
    onFinished: (AlbumTransitionSpec) -> Unit,
    content: @Composable (Album, Boolean) -> Unit
) {
    val motion = current()
    PositionAwareAlbumTransitionOverlay(
        motion, settledAlbum, committedKey, rootWidthPx, rootHeightPx, rootBoundsInWindow,
        transitionStyle, useClassicAnimation, onCommitted, onFinished
    ) { album ->
        // A normal return reuses the settled page, including its scroll effects.
        // Reversing before settlement must keep the lightweight opening rows.
        val settled = remember(album.id) { mutableStateOf(false) }
        if (motion == null) SideEffect { settled.value = true }
        content(album, motion != null && !settled.value)
    }
}

// Request the high rate on Back as soon as preparation begins. Observe the
// flags here so the entire pager doesn't recompose for a frame-rate change.
@androidx.annotation.RequiresApi(35)
@Composable
private fun AlbumFrameRateRequest(active: () -> Boolean) {
    if (!active()) return
    val view = LocalView.current
    DisposableEffect(view) {
        val previous = view.requestedFrameRate
        val high = android.view.View.REQUESTED_FRAME_RATE_CATEGORY_HIGH
        // Preserve the concrete panel rate already requested by the activity.
        // Switching it to a category at tap time forces another traversal.
        val request = previous == 0f || previous == android.view.View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT
        if (request) view.requestedFrameRate = high
        onDispose {
            if (request && view.requestedFrameRate == high) view.requestedFrameRate = previous
        }
    }
}

@Composable
internal fun PositionAwareAlbumTransitionOverlay(
    transition: AlbumTransitionSpec?,
    settledAlbum: Album?,
    committedKey: () -> Int,
    rootWidthPx: Float,
    rootHeightPx: Float,
    rootBoundsInWindow: Rect,
    transitionStyle: FolderTransitionStyle = FolderTransitionStyle.Normal,
    useClassicAnimation: Boolean = false,
    onCommitted: (AlbumTransitionSpec) -> Unit,
    onFinished: (AlbumTransitionSpec) -> Unit,
    content: @Composable (Album) -> Unit
) {
    val pageAlbum = transition?.album ?: settledAlbum ?: return
    if (rootWidthPx <= 0f || rootHeightPx <= 0f) return

    // Keep the chosen path and spring together if a transition reverses direction.
    val classic = transition?.classicAnimation ?: useClassicAnimation
    val smoothPacing = !classic
    val tileShape = galleryTransitionTileShape(album = true).takeUnless { pageAlbum.id.startsWith("person:") }

    val sourceBounds = transition?.tileBounds?.relativeToRoot(
        rootBoundsInWindow = rootBoundsInWindow,
        fallbackRootWidth = rootWidthPx,
        fallbackRootHeight = rootHeightPx,
        // The source may extend under the floating bar and off the screen.
        // Keep its actual origin, letting the window clip the moving cover.
        clampToViewport = false
    ) ?: Rect(0f, 0f, rootWidthPx, rootHeightPx)
    val moving = transition != null && sourceBounds.isUsableTransitionBounds()
    if (transition != null && !moving) {
        LaunchedEffect(transition.key) {
            if (transition.mode == AlbumTransitionMode.Opening && committedKey() != transition.key) onCommitted(transition)
            onFinished(transition)
        }
    }
    val pageReady by rememberAlbumPageReady(
        pageAlbum.id,
        deferNewPage = moving && transition?.mode == AlbumTransitionMode.Opening &&
            (transition.source?.available == true || transition.previewBitmap != null),
        stageBehindCover = smoothPacing && transitionStyle == FolderTransitionStyle.Normal
    )
    // If composing the first grid takes a frame longer, blend from the actual
    // captured cover rather than snapping to the current spatial fraction.
    val pageReveal = animateFloatAsState(if (pageReady) 1f else 0f, tween(110), label = "album cover handoff")
    LaunchedEffect(transition?.key, pageReady) {
        // Acknowledging the handoff hides the source tile. It should not
        // recompose the entire overlay on the first measured grid frame.
        if (moving && pageReady && transition?.mode == AlbumTransitionMode.Opening &&
            committedKey() != transition.key) onCommitted(transition)
    }

    // Direction changes share the in-flight value instead of jumping to an endpoint.
    val progress = transition?.takeIf { moving }?.motion?.progress
    val sourceAtRest = remember(transition?.source, progress) {
        val source = transition?.source
        derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) { progress != null && progress.value <= 0f && source?.available == true }
    }
    DisposableEffect(transition?.source, sourceAtRest) {
        val source = transition?.source
        source?.atTile = sourceAtRest
        onDispose { if (source != null && source.atTile === sourceAtRest) source.atTile = null }
    }

    var landed by remember(transition?.key) { mutableStateOf(false) }
    LaunchedEffect(transition?.key) {
        if (transition == null || !moving) return@LaunchedEffect
        transition.motion.play(
            opening = transition.mode == AlbumTransitionMode.Opening,
            fast = transitionStyle == FolderTransitionStyle.Fast,
            bottomCover = sourceBounds.center.y >= rootHeightPx * .75f
        )
        if (transition.mode == AlbumTransitionMode.Closing && sourceAtRest.value) {
            landed = true
        } else {
            onFinished(transition)
        }
    }
    if (landed && transition != null) {
        // The source is already drawing the cover at progress zero. Forget the
        // detail rows here while keeping the source binding and the pager visible.
        // Launch only after this composition applied, so navigation is on a
        // separate frame. Reversing or replacing the motion cancels the handoff.
        LaunchedEffect(transition.key) {
            withFrameNanos { }
            onFinished(transition)
        }
        return
    }

    val density = LocalDensity.current
    val rootWidthDp = with(density) { rootWidthPx.toDp() }
    val rootHeightDp = with(density) { rootHeightPx.toDp() }
    val containerFrame = {
        albumContainerFrame(sourceBounds, rootWidthPx, rootHeightPx, progress?.value ?: 1f, smoothPacing, transition?.centerCover == true)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(transition?.key) {
                if (moving) awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            }
            .then(if (moving) Modifier.testTag("AlbumTransitionOverlay") else Modifier)
    ) {
        // Change just the opacity of a recorded rectangle. Reading progress in
        // the parent's draw pass invalidates the whole overlay every frame.
        if (progress != null) Spacer(Modifier.fillMaxSize().graphicsLayer {
            val expansion = progress.value.coerceIn(0f, 1f)
            alpha = GalleryMotion.smoothstep(.04f, .35f, expansion) *
                (1f - GalleryMotion.smoothstep(.65f, .95f, expansion)) * (if (classic) .22f else .08f)
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }.background(Color.Black))
        Box(
            modifier = Modifier
                .requiredWidth(rootWidthDp)
                .requiredHeight(rootHeightDp)
                .then(if (classic) Modifier.classicAlbumPageLayer(
                    source = sourceBounds,
                    width = rootWidthPx,
                    height = rootHeightPx,
                    sourceRadius = with(density) { (transition?.sourceCornerRadiusDp ?: 0f).dp.toPx() },
                    progress = { progress?.value ?: 1f },
                    tileShape = tileShape
                ) else Modifier.albumPageLayer(
                    source = sourceBounds,
                    width = rootWidthPx,
                    height = rootHeightPx,
                    sourceRadius = with(density) { (transition?.sourceCornerRadiusDp ?: 0f).dp.toPx() },
                    progress = { progress?.value ?: 1f },
                    reveal = { if (pageReady && !sourceAtRest.value) 1f else 0f },
                    smoothPacing = smoothPacing,
                    centerCover = transition?.centerCover == true,
                    tileShape = tileShape
                ))
                .background(MaterialTheme.colorScheme.background)
        ) {
            if (pageReady) content(pageAlbum)
        }
        // The live miniature page owns the journey; its cover only blends at the
        // source-sized end, matching the slow-motion native reference.
        if (transition != null && moving && classic) ClassicAlbumTransitionCover(
            album = transition.album,
            sourceBounds = sourceBounds,
            rootWidth = rootWidthPx,
            rootHeight = rootHeightPx,
            sourceRadius = transition.sourceCornerRadiusDp,
            progress = { progress?.value ?: 1f },
            source = transition.source,
            preview = transition.previewBitmap,
            tileShape = tileShape
        )
        if (transition != null && moving && !classic) {
            val source = transition.source
            val capturedCover = source?.available == true
            val customCover = tileShape?.invoke(sourceBounds, transition.sourceCornerRadiusDp.dp, 1f) != null
            val coverOpacity = {
                val expansion = (progress?.value ?: 1f).coerceIn(0f, 1f)
                val cover = albumCoverAlpha(sourceBounds, expansion, rootWidthPx, smoothPacing, transition.centerCover)
                if (sourceAtRest.value) 0f else lerp(1f, cover, pageReveal.value)
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val expansion = (progress?.value ?: 1f).coerceIn(0f, 1f)
                        // Keep the rounded crop in window space. Fade the card in
                        // its own smaller layer to avoid a screen-sized saveLayer.
                        val opacity = coverOpacity()
                        // The custom cover has a backing image under the captured tile.
                        // Fade them together so the backing cannot outlast the handoff.
                        alpha = if (capturedCover && !customCover && opacity > 0f) 1f else opacity
                        if (alpha > 0f) {
                            clip = true
                            val maskBounds = containerFrame().bounds
                            val radius = lerp(transition.sourceCornerRadiusDp, 0f, expansion).dp
                            shape = tileShape?.invoke(maskBounds, radius, 1f - expansion)
                                ?: MediaHeroShape(maskBounds, radius.toPx())
                        }
                    }
            ) {
                if (!capturedCover || customCover) GalleryImage(
                    imageRes = transition.album.coverRes,
                    imageUri = transition.album.coverUri.takeUnless { transition.previewBitmap != null },
                    contentDescription = transition.album.name,
                    modifier = Modifier
                        .then(if (transition.previewBitmap != null) Modifier.fillMaxSize() else Modifier
                            .requiredWidth(with(density) { sourceBounds.width.toDp() })
                            .requiredHeight(with(density) { sourceBounds.height.toDp() }))
                        .graphicsLayer {
                            if (transition.previewBitmap == null) {
                                val crop = albumCoverTransform(sourceBounds.width, sourceBounds.height, containerFrame().bounds)
                                transformOrigin = TransformOrigin(0f, 0f)
                                translationX = crop.translation.x
                                translationY = crop.translation.y
                                scaleX = crop.scale
                                scaleY = crop.scale
                            }
                        },
                    cornerRadius = 0.dp,
                    contentScale = ContentScale.Crop,
                    thumbnailSize = 512,
                    loadQuality = ImageLoadQuality.Thumbnail,
                    backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                    cachedOnly = true,
                    animatedPlaceholder = false,
                    drawBounds = if (transition.previewBitmap != null) { { containerFrame().bounds } } else null,
                    initialBitmap = transition.previewBitmap,
                    isVideo = transition.album.hasVideoBadge,
                    cacheRevision = transition.album.coverMediaItem?.let { com.example.nativegallery.ui.components.mediaThumbnailCacheRevision(it) }
                )
                if (source != null && source.available) {
                    Box(Modifier
                        .requiredWidth(with(density) { source.size.width.toDp() })
                        .requiredHeight(with(density) { source.size.height.toDp() })
                        .graphicsLayer {
                            val crop = albumCoverTransform(source.size.width.toFloat(), source.size.height.toFloat(), containerFrame().bounds)
                            alpha = if (customCover) 1f else coverOpacity()
                            transformOrigin = TransformOrigin(0f, 0f)
                            translationX = crop.translation.x
                            translationY = crop.translation.y
                            scaleX = crop.scale
                            scaleY = crop.scale
                        }
                        .drawBehind {
                            if (source.available && source.size.width > 0 && source.size.height > 0) {
                                drawLayer(source.layer)
                            }
                        })
                }
            }
        }
    }
}

@Composable
private fun ReferenceMediaOpenOverlay(
    transition: MediaOpenTransitionSpec?,
    viewerTransitionStyle: ViewerTransitionStyle = ViewerTransitionStyle.Normal,
    photoDecodeSize: Int,
    rootWidthPx: Float,
    rootHeightPx: Float,
    rootBoundsInWindow: Rect,
    onFinished: (MediaOpenTransitionSpec) -> Unit
) {
    if (transition == null || rootWidthPx <= 0f || rootHeightPx <= 0f) return

    val tileBounds = transition.tileBounds.relativeToRoot(
        rootBoundsInWindow = rootBoundsInWindow,
        fallbackRootWidth = rootWidthPx,
        fallbackRootHeight = rootHeightPx
    )
    if (!tileBounds.isUsableTransitionBounds()) {
        LaunchedEffect(transition.key) {
            onFinished(transition)
        }
        return
    }
    val progress = remember(transition.key) { Animatable(0f) }
    LaunchedEffect(transition.key) {
        val damping = if (viewerTransitionStyle == ViewerTransitionStyle.Fast) {
            GalleryMotion.MediaOpenDampingFast
        } else {
            GalleryMotion.MediaOpenDamping
        }
        val stiffness = when {
            viewerTransitionStyle == ViewerTransitionStyle.Fast -> GalleryMotion.MediaOpenStiffnessFast
            // Video playback takes over the surface as soon as this spring ends.
            transition.mediaItem.isVideo -> 720f
            else -> GalleryMotion.MediaOpenStiffness
        }
        progress.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = damping,
                stiffness = stiffness
            )
        )
        onFinished(transition)
    }

    val heroThumbnailSize = if (
        transition.actionMode == ViewerActionMode.Locked || transition.mediaItem.isVideo
    ) 512 else photoDecodeSize
    val decodedHeroBitmap = com.example.nativegallery.ui.components.mediaThumbnailCacheUri(transition.transitionMediaItem)?.let { uri ->
        ThumbnailMemoryCache.get(ThumbnailMemoryCache.key(uri, heroThumbnailSize))
            ?: ThumbnailMemoryCache.getNearest(uri, 512, ImageLoadQuality.Thumbnail)
            ?: ThumbnailMemoryCache.getNearest(uri, 384, ImageLoadQuality.Thumbnail)
            ?: ThumbnailMemoryCache.getNearest(uri, 256, ImageLoadQuality.Thumbnail)
    }
    val geometryMediaItem = mediaPresentationGeometry(
        transition.mediaItem, decodedHeroBitmap?.width, decodedHeroBitmap?.height
    )
    ReferenceMediaHeroFrame(
        modifier = Modifier.testTag("media-open-transition-${transition.key}"),
        mediaItem = transition.transitionMediaItem,
        initialBitmap = transition.previewBitmap,
        startBounds = tileBounds,
        endBounds = fittedMediaRect(rootWidthPx, rootHeightPx, geometryMediaItem),
        progress = { progress.value },
        tileShapeAmount = { 1f - progress.value },
        backdropAlpha = { GalleryMotion.smoothstep(0.22f, 1f, progress.value.coerceIn(0f, 1f)) },
        shadowElevation = {
            val expansion = progress.value.coerceIn(0f, 1f)
            (6f * GalleryMotion.smoothstep(0.04f, 0.35f, expansion) *
                (1f - GalleryMotion.smoothstep(0.70f, 1f, expansion))).dp
        },
        thumbnailSize = heroThumbnailSize,
        loadQuality = if (
            transition.actionMode == ViewerActionMode.Locked || transition.mediaItem.isVideo
        ) ImageLoadQuality.Thumbnail else ImageLoadQuality.HighQuality,
        cachedOnly = transition.mediaItem.isVideo && transition.previewBitmap != null
    )
}

@Composable
private fun ReferenceMediaCloseOverlay(
    transition: MediaCloseTransitionSpec?,
    viewerTransitionStyle: ViewerTransitionStyle = ViewerTransitionStyle.Normal,
    rootWidthPx: Float,
    rootHeightPx: Float,
    rootBoundsInWindow: Rect,
    onFinished: (MediaCloseTransitionSpec) -> Unit
) {
    if (transition == null || rootWidthPx <= 0f || rootHeightPx <= 0f) return

    val tileBounds = transition.tileBounds.relativeToRoot(
        rootBoundsInWindow = rootBoundsInWindow,
        fallbackRootWidth = rootWidthPx,
        fallbackRootHeight = rootHeightPx,
        clampToViewport = false
    )
    if (!tileBounds.isUsableTransitionBounds()) {
        LaunchedEffect(transition.key) {
            onFinished(transition)
        }
        return
    }
    val progress = remember(transition.key) { Animatable(0f) }

    LaunchedEffect(transition.key) {
        val springSpec = if (viewerTransitionStyle == ViewerTransitionStyle.Fast) {
            GalleryMotion.ViewerHeroCloseSpringFast
        } else {
            GalleryMotion.ViewerHeroCloseSpring
        }
        // Detach the Android video surface and let the return chrome settle beneath the
        // captured frame before revealing it. Photo timing remains unchanged.
        if (transition.mediaItem.isVideo) repeat(2) { withFrameNanos { } }
        progress.animateTo(
            targetValue = 1f,
            animationSpec = springSpec
        )
        onFinished(transition)
    }

    val decodedHeroBitmap = (com.example.nativegallery.ui.components.mediaThumbnailCacheUri(transition.mediaItem)?.let { uri ->
        ThumbnailMemoryCache.getNearest(uri, 2048, ImageLoadQuality.HighQuality)
            ?: ThumbnailMemoryCache.getNearest(uri, 1024, ImageLoadQuality.HighQuality)
            ?: ThumbnailMemoryCache.getNearest(uri, 512, ImageLoadQuality.HighQuality)
            ?: ThumbnailMemoryCache.getNearest(uri, 512, ImageLoadQuality.Thumbnail)
            ?: ThumbnailMemoryCache.getNearest(uri, 384, ImageLoadQuality.Thumbnail)
            ?: ThumbnailMemoryCache.getNearest(uri, 256, ImageLoadQuality.Thumbnail)
    }) ?: (transition.mediaItem.contentUri?.let { uri ->
        ThumbnailMemoryCache.getNearest(uri, 2048, ImageLoadQuality.HighQuality)
            ?: ThumbnailMemoryCache.getNearest(uri, 1024, ImageLoadQuality.HighQuality)
            ?: ThumbnailMemoryCache.getNearest(uri, 512, ImageLoadQuality.HighQuality)
            ?: ThumbnailMemoryCache.getNearest(uri, 512, ImageLoadQuality.Thumbnail)
            ?: ThumbnailMemoryCache.getNearest(uri, 384, ImageLoadQuality.Thumbnail)
            ?: ThumbnailMemoryCache.getNearest(uri, 256, ImageLoadQuality.Thumbnail)
    })
    val effectiveWidth = transition.previewBitmap?.width.takeIf { transition.mediaItem.isVideo }
        ?: transition.mediaItem.width?.takeIf { it > 0 }
        ?: transition.previewBitmap?.width
        ?: decodedHeroBitmap?.width
    val effectiveHeight = transition.previewBitmap?.height.takeIf { transition.mediaItem.isVideo }
        ?: transition.mediaItem.height?.takeIf { it > 0 }
        ?: transition.previewBitmap?.height
        ?: decodedHeroBitmap?.height
    val geometryMediaItem = if (effectiveWidth != null && effectiveHeight != null) {
        transition.mediaItem.copy(width = effectiveWidth, height = effectiveHeight)
    } else if (transition.mediaItem.isVideo) {
        transition.mediaItem.copy(width = 16, height = 9)
    } else {
        transition.mediaItem
    }
    val closingPreview = remember(transition.key) {
        transition.previewBitmap
            ?: DisplayedBitmapCache.get(transition.mediaItem.contentUri)
            ?: decodedHeroBitmap
    }
    val returnPoster = remember(transition.key) {
        transition.targetBitmap ?: DisplayedBitmapCache.getSmallest(transition.mediaItem.contentUri)
    }

    val dismissFraction = ((1f - transition.startScale) / (1f - 0.72f)).coerceIn(0f, 1f)
    val startRadius = if (transition.mediaItem.isVideo) {
        videoDismissStartRadius(transition.startScale)
    } else if (transition.startScale < 0.99f) {
        lerp(18f, 28f, dismissFraction)
    } else {
        0f
    }

    val startBounds = scaledRectAroundCenter(
        rect = fittedMediaRect(rootWidthPx, rootHeightPx, geometryMediaItem),
        scale = transition.startScale.coerceIn(0.68f, 1f),
        offset = transition.startOffset
    )
    ReferenceMediaHeroFrame(
        mediaItem = geometryMediaItem,
        initialBitmap = closingPreview,
        targetBitmap = returnPoster.takeIf { transition.mediaItem.isVideo },
        startBounds = startBounds,
        endBounds = tileBounds,
        progress = { progress.value },
        tileShapeAmount = { progress.value },
        backdropAlpha = {
            transition.startBackdropAlpha *
                (1f - GalleryMotion.smoothstep(0f, 0.62f, progress.value.coerceIn(0f, 1f)))
        },
        cornerRadius = {
            lerp(startRadius, 0f, GalleryMotion.smoothstep(0.20f, 1f, progress.value.coerceIn(0f, 1f))).dp
        },
        shadowElevation = {
            ((if (transition.mediaItem.isVideo) 22f * dismissFraction * transition.startScale
                else lerp(6f, 18f, dismissFraction)) *
                (1f - GalleryMotion.smoothstep(0.80f, 1f, progress.value.coerceIn(0f, 1f)))).dp
        },
        rotationZ = {
            lerp(transition.startRotationZ, 0f, GalleryMotion.smoothstep(0f, 0.85f, progress.value.coerceIn(0f, 1f)))
        },
        rotationX = {
            lerp(transition.startRotationX, 0f, GalleryMotion.smoothstep(0f, 0.85f, progress.value.coerceIn(0f, 1f)))
        },
        thumbnailSize = 512,
        loadQuality = if (transition.mediaItem.isVideo) ImageLoadQuality.Thumbnail else ImageLoadQuality.HighQuality,
        cachedOnly = false
    )
}

@Composable
internal fun ReferenceMediaHeroFrame(
    mediaItem: MediaItem,
    startBounds: Rect,
    endBounds: Rect,
    progress: () -> Float,
    backdropAlpha: () -> Float,
    cornerRadius: () -> Dp = { 0.dp },
    shadowElevation: () -> Dp = { 0.dp },
    rotationZ: () -> Float = { 0f },
    rotationX: () -> Float = { 0f },
    thumbnailSize: Int = 512,
    loadQuality: ImageLoadQuality = ImageLoadQuality.Thumbnail,
    cachedOnly: Boolean = true,
    initialBitmap: Bitmap? = null,
    targetBitmap: Bitmap? = null,
    modifier: Modifier = Modifier,
    tileShapeAmount: (() -> Float)? = null
) {
    val density = LocalDensity.current
    val tileShape = galleryTransitionTileShape(album = false)
    val bounds = { lerpRect(startBounds, endBounds, progress().coerceIn(0f, 1f)) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind { drawRect(Color.Black.copy(alpha = backdropAlpha().coerceIn(0f, 1f))) }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val heroBounds = bounds()
                    transformOrigin = TransformOrigin(
                        heroBounds.center.x / size.width.coerceAtLeast(1f),
                        heroBounds.center.y / size.height.coerceAtLeast(1f)
                    )
                    this.rotationZ = rotationZ()
                    this.rotationX = rotationX()
                    this.cameraDistance = 16f * density.density
                    this.shadowElevation = shadowElevation().toPx()
                    clip = true
                    val radius = cornerRadius()
                    shape = tileShapeAmount?.let { tileShape(heroBounds, radius, it()) }
                        ?: MediaHeroShape(heroBounds, radius.toPx())
                }
                .drawBehind { drawRect(Color.Black, topLeft = bounds().topLeft, size = bounds().size) }
        ) {
                GalleryImage(
                    imageRes = mediaItem.imageRes,
                    imageUri = mediaItem.contentUri.takeUnless { mediaItem.isVideo && initialBitmap != null },
                    contentDescription = mediaItem.title,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 0.dp,
                    contentScale = ContentScale.Crop,
                    thumbnailSize = thumbnailSize,
                    loadQuality = loadQuality,
                    backgroundColor = Color.Transparent,
                    cachedOnly = cachedOnly,
                    fallbackImageUri = (mediaItem.previewUri ?: mediaItem.contentUri)
                        .takeUnless { mediaItem.isVideo && initialBitmap != null },
                    isVideo = mediaItem.isVideo,
                    cacheRevision = com.example.nativegallery.ui.components.mediaThumbnailCacheRevision(mediaItem),
                    animatedPlaceholder = false,
                    drawBounds = bounds,
                    initialBitmap = initialBitmap
                )
                if (targetBitmap != null && targetBitmap !== initialBitmap) {
                    GalleryImage(imageRes = null, imageUri = null, contentDescription = mediaItem.title,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            alpha = GalleryMotion.smoothstep(0.72f, 0.98f, progress().coerceIn(0f, 1f))
                        }, cornerRadius = 0.dp, backgroundColor = Color.Transparent,
                        animatedPlaceholder = false, drawBounds = bounds, initialBitmap = targetBitmap,
                        sharpenThumbnail = true)
                }
        }
    }
}

private data class MediaHeroShape(val bounds: Rect, val radius: Float) : Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline = Outline.Rounded(RoundRect(bounds, CornerRadius(radius, radius)))
}

private fun Rect.isUsableTransitionBounds(): Boolean {
    return left.isFinite() &&
        top.isFinite() &&
        right.isFinite() &&
        bottom.isFinite() &&
        width >= 4f &&
        height >= 4f
}

private fun Rect.relativeToRoot(
    rootBoundsInWindow: Rect,
    fallbackRootWidth: Float,
    fallbackRootHeight: Float,
    clampToViewport: Boolean = true
): Rect {
    if (!isUsableTransitionBounds()) return Rect.Zero

    val rootWidth = fallbackRootWidth.coerceAtLeast(1f)
    val rootHeight = fallbackRootHeight.coerceAtLeast(1f)
    val rootBoundsAreUsable = rootBoundsInWindow.isUsableTransitionBounds()
    val originX = if (rootBoundsAreUsable) rootBoundsInWindow.left else 0f
    val originY = if (rootBoundsAreUsable) rootBoundsInWindow.top else 0f
    val width = width.coerceIn(1f, rootWidth)
    val height = height.coerceIn(1f, rootHeight)
    val rawLeft = this.left - originX
    val rawTop = this.top - originY
    val left = if (clampToViewport) rawLeft.coerceIn(0f, (rootWidth - width).coerceAtLeast(0f)) else rawLeft
    val top = if (clampToViewport) rawTop.coerceIn(0f, (rootHeight - height).coerceAtLeast(0f)) else rawTop
    return Rect(
        left = left,
        top = top,
        right = left + width,
        bottom = top + height
    )
}

private fun lerpRect(start: Rect, stop: Rect, fraction: Float): Rect {
    return Rect(
        left = lerp(start.left, stop.left, fraction),
        top = lerp(start.top, stop.top, fraction),
        right = lerp(start.right, stop.right, fraction),
        bottom = lerp(start.bottom, stop.bottom, fraction)
    )
}

internal fun fittedMediaRect(rootWidthPx: Float, rootHeightPx: Float, mediaItem: MediaItem): Rect {
    val mediaWidth = mediaItem.width?.takeIf { it > 0 }?.toFloat()
    val mediaHeight = mediaItem.height?.takeIf { it > 0 }?.toFloat()
    if (mediaWidth == null || mediaHeight == null || rootWidthPx <= 0f || rootHeightPx <= 0f) {
        return Rect(0f, 0f, rootWidthPx, rootHeightPx)
    }

    val mediaAspect = mediaWidth / mediaHeight
    val rootAspect = rootWidthPx / rootHeightPx
    return if (rootAspect > mediaAspect) {
        val height = rootHeightPx
        val width = height * mediaAspect
        val left = (rootWidthPx - width) / 2f
        Rect(left, 0f, left + width, height)
    } else {
        val width = rootWidthPx
        val height = width / mediaAspect
        val top = (rootHeightPx - height) / 2f
        Rect(0f, top, width, top + height)
    }
}

private fun scaledRectAroundCenter(rect: Rect, scale: Float, offset: Offset): Rect {
    val width = rect.width * scale
    val height = rect.height * scale
    val centerX = rect.left + rect.width / 2f + offset.x
    val centerY = rect.top + rect.height / 2f + offset.y
    return Rect(
        left = centerX - width / 2f,
        top = centerY - height / 2f,
        right = centerX + width / 2f,
        bottom = centerY + height / 2f
    )
}

@Composable
internal fun GalleryBottomBar(
    selectedTab: GalleryTab,
    visible: Boolean,
    pager: androidx.compose.foundation.pager.PagerState? = null,
    albumMotionVisibility: (() -> Float)? = null,
    crossingScope: SharedTransitionScope? = null,
    crossingVisibility: (() -> Float)? = null,
    onAlbumsLongPress: () -> Unit = {},
    onTabSelected: (GalleryTab) -> Unit
) {
    val containerShape = RoundedCornerShape(50.dp)
    val tabShape = RoundedCornerShape(40.dp)
    val tabWidth = 78.dp
    val tabHeight = 48.dp
    val tabGap = 2.dp
    val tabs = remember {
        listOf(
            Triple(GalleryTab.Photos, Icons.Filled.Image, "Photos"),
            Triple(GalleryTab.Albums, Icons.Filled.Collections, "Albums"),
            Triple(GalleryTab.Menu, Icons.Filled.Menu, "Menu")
        )
    }
    val contentWidth = tabWidth * tabs.size + tabGap * (tabs.size - 1)
    val density = LocalDensity.current
    val hideDistancePx = with(density) { 88.dp.toPx() }
    val tabStepPx = with(density) { (tabWidth + tabGap).toPx() }
    val halfTabWidthPx = with(density) { (tabWidth / 2f).toPx() }
    val threshold01Px = with(density) { (tabWidth + tabGap / 2f).toPx() }
    val threshold12Px = with(density) { (tabWidth * 2f + tabGap * 1.5f).toPx() }
    val hapticFeedback = LocalHapticFeedback.current

    val currentOnTabSelected by rememberUpdatedState(onTabSelected)
    val currentOnAlbumsLongPress by rememberUpdatedState(onAlbumsLongPress)

    val visibilityProgress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = if (albumMotionVisibility != null || crossingVisibility != null) snap() else spring(
            dampingRatio = 1f,
            stiffness = 320f
        ),
        label = "bottom nav visibility"
    )

    val targetPage = selectedTab.pageIndex().toFloat()
    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    // A bounded displacement, local to the tab being dragged. Never move the hit targets.
    var pull by remember { mutableStateOf(Offset.Zero) }
    var dragPage by remember { mutableStateOf<Float?>(null) }
    var previewTab by remember { mutableStateOf<GalleryTab?>(null) }
    val fingerOnPage = pager?.interactionSource?.collectIsDraggedAsState()?.value == true
    var followingPage by remember { mutableStateOf(false) }
    LaunchedEffect(fingerOnPage, pager?.isScrollInProgress) {
        if (fingerOnPage) followingPage = true
        else if (pager?.isScrollInProgress != true) followingPage = false
    }
    val pageGesture = (fingerOnPage || followingPage) && pager != null
    val effectiveTarget = dragPage ?: if (pageGesture)
        (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, 2f) else targetPage
    val highlighted = when {
        isDragging -> previewTab ?: selectedTab
        pageGesture -> pageToGalleryTab(effectiveTarget.roundToInt())
        else -> selectedTab
    }
    val pulse = remember { tabs.map { Animatable(0f) } }
    val scope = rememberCoroutineScope()
    fun bounce(tab: GalleryTab) {
        scope.launch {
            val springValue = pulse[tab.pageIndex()]
            springValue.animateTo(0f, spring(.48f, 590f), initialVelocity = 7.8f)
        }
    }
    LaunchedEffect(highlighted) { if (pageGesture) bounce(highlighted) }

    val headState = animateFloatAsState(
        targetValue = effectiveTarget,
        animationSpec = if (isDragging || pageGesture) {
            spring(dampingRatio = 0.80f, stiffness = 1900f)
        } else {
            spring(dampingRatio = 0.64f, stiffness = 680f)
        },
        label = "bottomNavHead"
    )
    val tailState = animateFloatAsState(
        targetValue = effectiveTarget,
        animationSpec = if (isDragging || pageGesture) {
            spring(dampingRatio = 0.85f, stiffness = 980f)
        } else {
            spring(dampingRatio = 0.74f, stiffness = 410f)
        },
        label = "bottomNavTail"
    )

    @Composable
    fun elasticOffset(target: Offset) = androidx.compose.animation.core.animateOffsetAsState(
        target, if (isDragging) spring(.86f, 1900f) else spring(.52f, 520f),
        label = "tab rubber band"
    )
    val thumbPull = elasticOffset(pull)
    val pressScale by animateFloatAsState(
        targetValue = if (isDragging || pageGesture) 1.015f else if (isPressed && previewTab == selectedTab) .93f else 1f,
        animationSpec = spring(dampingRatio = 0.59f, stiffness = 680f),
        label = "bottomNavPressScale"
    )

    // At rest the pill is above the tile. Keep that draw order when the tile
    // becomes a moving cover, otherwise its edge slices through the fading pill.
    // The same layer and hit targets stay in the scaffold throughout a reversal.
    val barLayer = if (crossingScope == null) Modifier else with(crossingScope) {
        Modifier.renderInSharedTransitionScopeOverlay(renderInOverlay = { true }, zIndexInOverlay = 1f)
    }
    Box(
        modifier = barLayer
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 4.dp)
            .graphicsLayer {
                // The bar belongs to the retained Albums page. Reveal it as that
                // area is uncovered, without a second entrance after the hero lands.
                val reveal = (crossingVisibility?.invoke() ?: albumMotionVisibility?.invoke()
                    ?: visibilityProgress).coerceIn(0f, 1f)
                val travel = 1f - reveal
                if (crossingVisibility != null) {
                    // Slide the whole opaque pill clear of the cover before fading
                    // it out. Fading in place exposes the tile edge through the text.
                    translationY = 64.dp.toPx() * travel
                    scaleX = 1f - .04f * travel
                    alpha = 1f - GalleryMotion.smoothstep(.18f, 1f, travel)
                } else {
                    translationY = if (albumMotionVisibility != null) 0f else hideDistancePx * travel
                    scaleX = if (albumMotionVisibility != null) 1f else 0.88f + 0.12f * reveal
                    alpha = reveal
                }
                scaleY = scaleX
            },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .widthIn(min = 220.dp)
                .clip(containerShape),
            color = MaterialTheme.colorScheme.surface,
            shape = containerShape,
            tonalElevation = 0.dp,
            shadowElevation = 14.dp
        ) {
            Box(
                modifier = Modifier
                    .padding(horizontal = 6.dp, vertical = 4.dp)
                    .width(contentWidth)
                    .height(tabHeight)
                    .testTag("gallery-bottom-bar")
                    .pointerInput(tabStepPx) {
                        fun tabForX(x: Float): GalleryTab =
                            galleryBottomBarTabForX(x, threshold01Px, threshold12Px)
                        fun pageForX(x: Float): Float =
                            galleryBottomBarPageForX(x, halfTabWidthPx, tabStepPx, (tabs.size - 1).toFloat())

                        coroutineScope { awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val startX = down.position.x
                            val pointerId = down.id
                            var hasDragged = false
                            var lastX = startX
                            var lastHoverTab = tabForX(startX)
                            previewTab = lastHoverTab
                            isPressed = true
                            var longPressFired = false
                            val hold = if (lastHoverTab == GalleryTab.Albums) launch {
                                delay(viewConfiguration.longPressTimeoutMillis)
                                if (!hasDragged && isPressed) {
                                    longPressFired = true
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                    currentOnAlbumsLongPress()
                                }
                            } else null
                            try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.find { it.id == pointerId } ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) {
                                    break
                                }
                                val currentX = change.position.x
                                lastX = currentX
                                val dragDist = (change.position - down.position).getDistance()
                                if (!hasDragged && dragDist > viewConfiguration.touchSlop) {
                                    hold?.cancel()
                                    hasDragged = true
                                    isDragging = true
                                }
                                if (hasDragged && !longPressFired) {
                                    val hoverTab = tabForX(currentX)
                                    val delta = change.position - down.position
                                    // Keep vertical pulls centred even when the press began off-centre.
                                    val lateral = if (hoverTab == tabForX(startX)) delta.x
                                        else currentX - (halfTabWidthPx + hoverTab.pageIndex() * tabStepPx)
                                    fun rubber(px: Float, resistance: Float) = px / (kotlin.math.abs(px) + resistance)
                                    pull = Offset(rubber(lateral, tabStepPx * .38f), rubber(delta.y, size.height * .72f))
                                    val follow = GalleryMotion.smoothstep(0f, halfTabWidthPx, kotlin.math.abs(delta.x))
                                    dragPage = lerp(tabForX(startX).pageIndex().toFloat(), pageForX(currentX), follow)
                                    previewTab = hoverTab
                                    if (hoverTab != lastHoverTab) {
                                        lastHoverTab = hoverTab
                                        bounce(hoverTab)
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                                change.consume()
                            }

                            val chosenTab = if (hasDragged) tabForX(lastX) else tabForX(startX)
                            if (!longPressFired) {
                                bounce(chosenTab)
                                currentOnTabSelected(chosenTab)
                            }
                            } finally {
                            hold?.cancel()
                            isDragging = false
                            pull = Offset.Zero
                            dragPage = null
                            previewTab = null
                            isPressed = false
                            }
                        } }
                    }
            ) {
                val baseTabWidthPx = with(density) { tabWidth.toPx() }
                Box(
                    modifier = Modifier
                        .width(tabWidth)
                        .height(tabHeight)
                        .graphicsLayer {
                            val h = headState.value
                            val t = tailState.value
                            val stretch = (kotlin.math.abs(h - t) * tabStepPx / baseTabWidthPx).coerceAtMost(.58f)
                            translationX = ((h + t) / 2f).coerceIn(-.045f, 2.045f) * tabStepPx
                            val push = thumbPull.value
                            val x = kotlin.math.abs(push.x)
                            val y = kotlin.math.abs(push.y)
                            translationX += push.x * 3.dp.toPx()
                            translationY = push.y * 3.5.dp.toPx()
                            scaleX = (1f + stretch * .46f + x * .18f - y * .09f) * pressScale
                            scaleY = (1f - stretch * .15f + y * .19f - x * .09f) * pressScale
                        }
                        .clip(tabShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(tabGap),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    tabs.forEachIndexed { index, (tab, icon, label) ->
                        val pressed = isPressed && previewTab == tab
                        val tabPull = elasticOffset(if (pressed) pull else Offset.Zero)
                        val emphasis = animateFloatAsState(
                            when {
                                pressed && !isDragging -> .88f
                                pressed -> 1.035f
                                highlighted == tab -> 1.06f
                                else -> 1f
                            }, spring(if (pressed) .78f else .56f, 760f), label = "tab emphasis")
                        GalleryNavigationItem(
                            modifier = Modifier
                                .width(tabWidth)
                                .height(tabHeight)
                                .semantics {
                                    this.selected = selectedTab == tab
                                    this.role = Role.Tab
                                    if (tab == GalleryTab.Albums) {
                                        this.onLongClick("Open locked media") {
                                            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                            currentOnAlbumsLongPress()
                                            true
                                        }
                                    }
                                    this.onClick {
                                        bounce(tab)
                                        currentOnTabSelected(tab)
                                        true
                                    }
                                }
                                .graphicsLayer {
                                    val lift = pulse[index].value
                                    val push = tabPull.value
                                    val strain = kotlin.math.abs(push.x) - kotlin.math.abs(push.y)
                                    scaleX = emphasis.value + lift * .36f + strain * .105f
                                    scaleY = emphasis.value + lift * .70f - strain * .12f
                                    translationX = push.x * 6.dp.toPx()
                                    translationY = push.y * 5.dp.toPx() - lift * 13.dp.toPx()
                                },
                            selected = highlighted == tab,
                            icon = icon,
                            label = label
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GalleryNavigationRail(
    selectedTab: GalleryTab,
    onTabSelected: (GalleryTab) -> Unit
) {
    // Keep this lane measured behind the viewer, so its return grid never changes width.
    Box(Modifier.fillMaxHeight()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
        .padding(start = 12.dp, end = 12.dp), contentAlignment = Alignment.Center) {
        Surface(shape = RoundedCornerShape(38.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 10.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))) {
        Column(Modifier.width(76.dp).padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        GalleryRailItem(
            selected = selectedTab == GalleryTab.Photos,
            icon = Icons.Filled.Image,
            label = "Photos",
            onClick = { onTabSelected(GalleryTab.Photos) }
        )
        GalleryRailItem(
            selected = selectedTab == GalleryTab.Albums,
            icon = Icons.Filled.Collections,
            label = "Albums",
            onClick = { onTabSelected(GalleryTab.Albums) }
        )
        GalleryRailItem(
            selected = selectedTab == GalleryTab.Menu,
            icon = Icons.Filled.Menu,
            label = "Menu",
            onClick = { onTabSelected(GalleryTab.Menu) }
        )
        }
        }
    }
}

@Composable
private fun GalleryRailItem(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(modifier = Modifier.size(64.dp).solarTactile(scaleDown = 0.90f, onClick = onClick)
        .semantics { role = Role.Tab; this.selected = selected },
        shape = RoundedCornerShape(28.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent) {
        GalleryNavigationItem(selected = selected, icon = icon, label = label)
    }
}

@Composable
private fun GalleryNavigationItem(
    modifier: Modifier = Modifier,
    selected: Boolean,
    icon: ImageVector,
    label: String
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.62f)
    val color by animateColorAsState(
        targetValue = if (selected) activeColor else inactiveColor,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "bottom nav item color"
    )

    Column(
        modifier = modifier
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = color,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.height(1.dp))
        Text(
            text = label,
            color = color,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 10.5.sp,
                lineHeight = 13.sp
            ),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}
private fun lerp(start: Float, stop: Float, fraction: Float): Float {
    return start + (stop - start) * fraction
}
