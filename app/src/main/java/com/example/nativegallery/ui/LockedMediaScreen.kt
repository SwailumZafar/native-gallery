@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.example.nativegallery.ui

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.combinedClickable

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.example.nativegallery.ui.components.MotionSpecs

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.RecentlyDeletedMedia
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.example.nativegallery.ui.components.GalleryScreenHeader
import com.example.nativegallery.ui.components.MediaThumbnail
import com.example.nativegallery.ui.components.MediaSelectionTopBar
import com.example.nativegallery.ui.components.SelectionBarSpringEnter
import com.example.nativegallery.ui.components.SelectionBarSpringExit
import com.example.nativegallery.ui.components.SelectionTopBarSpringEnter
import com.example.nativegallery.ui.components.SelectionTopBarSpringExit
import com.example.nativegallery.ui.components.mediaSelectionAccentColor

private class LockedMediaBoundsRef(var value: Rect = Rect.Zero)

private enum class LockedMediaDragSelectMode {
    Add,
    Remove
}

@Composable
fun LockedMediaScreen(
    lockedMediaItems: List<MediaItem>,
    isUnlocked: Boolean,
    hasPin: Boolean,
    biometricAvailable: Boolean,
    authMessage: String?,
    authInProgress: Boolean,
    onBack: () -> Unit,
    onPinCreated: (String, String) -> Unit,
    onPinUnlock: (String) -> Unit,
    onBiometricUnlock: () -> Unit,
    onUnhideSelected: (List<MediaItem>) -> Unit,
    onDeleteSelected: (List<MediaItem>) -> Unit,
    onOpenMedia: (MediaItem, Rect, Int) -> Unit,
    contentPadding: PaddingValues,
    activeMediaId: String? = null,
    gridColumns: Int = 4,
    credentialKind: com.example.nativegallery.data.VaultCredentialKind = com.example.nativegallery.data.VaultCredentialKind.Pin,
    isDecoy: Boolean = false,
    requiresRecovery: Boolean = false,
    hasRecovery: Boolean = false,
    recoveryPrompt: String = "Enter your recovery phrase",
    lockoutRemainingMillis: Long = 0,
    hasDecoyPin: Boolean = false,
    deviceRecoveryVerified: Boolean = false,
    onRecovery: (String, String) -> Unit = { _, _ -> },
    onDeviceRecovery: () -> Unit = {},
    onOpenSecurity: () -> Unit = {},
    onAddDecoySelected: (List<MediaItem>) -> Unit = {},
    autoLaunchBiometric: Boolean = true,
    biometricEntryReady: Boolean = true,
    lockableAlbums: List<com.example.nativegallery.model.Album> = emptyList(),
    onLockAlbums: (List<com.example.nativegallery.model.Album>) -> Unit = {},
    onVaultCreated: ((String, String, String, String) -> Unit)? = null,
    deletedItems: List<RecentlyDeletedMedia> = emptyList(),
    onOpenTrashItem: (RecentlyDeletedMedia, Rect) -> Unit = { _, _ -> },
    onRestoreTrash: (List<RecentlyDeletedMedia>) -> Unit = {},
    onDeleteTrash: (List<RecentlyDeletedMedia>) -> Unit = {},
    privateViewerOpen: Boolean = false
) {
    val hapticFeedback = LocalHapticFeedback.current
    var selectedMediaIds by remember(isUnlocked, isDecoy) { mutableStateOf<Set<String>>(emptySet()) }
    val tileBounds = remember(isUnlocked, isDecoy) { mutableMapOf<String, Rect>() }
    val rootBounds = remember { LockedMediaBoundsRef() }
    val latestSelectedMediaIds by rememberUpdatedState(selectedMediaIds)
    val isSelectionMode = selectedMediaIds.isNotEmpty()
    var activeGridColumns by remember(gridColumns) {
        mutableIntStateOf(gridColumns.coerceIn(2, 6))
    }
    val coroutineScope = rememberCoroutineScope()
    val pinchScaleAnim = remember { Animatable(1f) }
    // Do not carry a scrolled, selected grid into the PIN page or another session.
    val listState = remember(isUnlocked, isDecoy) { androidx.compose.foundation.lazy.LazyListState() }
    val mediaById = remember(lockedMediaItems, isUnlocked) {
        if (isUnlocked) lockedMediaItems.associateBy { it.id } else emptyMap()
    }
    val mediaIds = mediaById.keys
    var showAlbumPicker by remember(isUnlocked, isDecoy) { mutableStateOf(false) }
    var showTrash by remember(isUnlocked, isDecoy) { mutableStateOf(false) }
    val gridRows = remember(lockedMediaItems, activeGridColumns, isUnlocked) {
        if (isUnlocked) lockedMediaItems.chunked(activeGridColumns) else emptyList()
    }

    BackHandler(enabled = isSelectionMode) {
        selectedMediaIds = emptySet()
    }

    var entryPromptShown by remember { mutableStateOf(false) }
    val requestBiometric by rememberUpdatedState(onBiometricUnlock)
    val launchBiometric = {
        entryPromptShown = true
        requestBiometric()
    }
    LaunchedEffect(autoLaunchBiometric, biometricEntryReady, isUnlocked, hasPin, biometricAvailable, requiresRecovery, lockoutRemainingMillis) {
        if (autoLaunchBiometric && biometricEntryReady && !entryPromptShown &&
            shouldPromptOnLockedMediaEntry(isUnlocked, hasPin, biometricAvailable, requiresRecovery, lockoutRemainingMillis)) {
            // Let the menu's final opening frame draw before Android places the prompt over it.
            androidx.compose.runtime.withFrameNanos { }
            if (!entryPromptShown) launchBiometric()
        }
    }
    LaunchedEffect(mediaIds) {
        selectedMediaIds = selectedMediaIds.intersect(mediaIds)
        tileBounds.keys.retainAll(mediaIds)
    }

    fun toggleSelection(mediaItem: MediaItem) {
        if (isDecoy) return
        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
        selectedMediaIds = if (mediaItem.id in selectedMediaIds) {
            selectedMediaIds - mediaItem.id
        } else {
            selectedMediaIds + mediaItem.id
        }
    }

    fun hitMedia(localPoint: Offset): MediaItem? {
        val point = Offset(
            rootBounds.value.left + localPoint.x,
            rootBounds.value.top + localPoint.y
        )
        val hit = tileBounds.entries.firstOrNull { it.value.contains(point) } ?: return null
        return mediaById[hit.key]
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .onGloballyPositioned { rootBounds.value = it.boundsInWindow() }
            .dragSelectWithAutoScroll(isSelectionMode, lockedMediaItems,
                selected = { latestSelectedMediaIds }, hit = ::hitMedia, toggle = ::toggleSelection,
                scroll = { listState.scrollBy(it) }, invalidateBounds = { tileBounds.clear() })
            .pointerInput(isUnlocked) {
                if (!isUnlocked) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var cumulativeZoom = 1f
                    var densityChanged = false
                    var pinching = false
                    try {
                        var gestureActive = true
                        while (gestureActive) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size >= 2) {
                                pinching = true
                                val zoomChange = event.calculateZoom()
                                cumulativeZoom *= zoomChange
                                val targetScale = (1f + (cumulativeZoom - 1f) * 0.12f)
                                    .coerceIn(0.95f, 1.05f)
                                coroutineScope.launch { pinchScaleAnim.snapTo(targetScale) }
                                if (!densityChanged && cumulativeZoom >= 1.20f) {
                                    if (activeGridColumns > 2) {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        activeGridColumns = (activeGridColumns - 1).coerceAtLeast(2)
                                        densityChanged = true
                                    }
                                } else if (!densityChanged && cumulativeZoom <= 0.82f) {
                                    if (activeGridColumns < 6) {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        activeGridColumns = (activeGridColumns + 1).coerceAtMost(6)
                                        densityChanged = true
                                    }
                                }
                                event.changes.forEach { it.consume() }
                            }
                            gestureActive = event.changes.any { it.pressed }
                        }
                    } finally {
                        if (pinching) coroutineScope.launch {
                            pinchScaleAnim.animateTo(
                                targetValue = 1f,
                                animationSpec = MotionSpecs.AppleSpringPinch
                            )
                        }
                    }
                }
            }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .then(if (showTrash) Modifier.clearAndSetSemantics { } else Modifier)
                .graphicsLayer {
                    val scale = pinchScaleAnim.value
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = if (listState.firstVisibleItemIndex == 0) {
                        TransformOrigin(0.5f, 0f)
                    } else {
                        TransformOrigin(0.5f, 0.5f)
                    }
                },
            state = listState,
            contentPadding = PaddingValues(
                start = 18.dp,
                top = galleryHeaderTop(),
                end = 18.dp,
                bottom = contentPadding.calculateBottomPadding() + if (isSelectionMode) 132.dp else 34.dp
            )
        ) {
            item(key = "locked-header", contentType = "locked-header") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            val scale = pinchScaleAnim.value
                            if (scale != 1f && scale > 0f) {
                                val inv = 1f / scale
                                scaleX = inv
                                scaleY = inv
                                transformOrigin = TransformOrigin(0.5f, 0f)
                            }
                        }
                ) {
                    LockedMediaHeader(
                        lockedItemCount = lockedMediaItems.size,
                        isUnlocked = isUnlocked,
                        showSettingsAction = isUnlocked && !isDecoy,
                        onOpenSecurity = onOpenSecurity,
                        onBack = onBack
                    )
                }
                Spacer(Modifier.height(16.dp))
            }

            if (!isUnlocked) {
                item(key = "locked-auth", contentType = "locked-auth") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                val scale = pinchScaleAnim.value
                                if (scale != 1f && scale > 0f) {
                                    val inv = 1f / scale
                                    scaleX = inv
                                    scaleY = inv
                                    transformOrigin = TransformOrigin(0.5f, 0f)
                                }
                            }
                    ) {
                        LockedMediaAuthCard(
                            hasPin = hasPin,
                            biometricAvailable = biometricAvailable,
                            authMessage = authMessage,
                            authInProgress = authInProgress,
                            onPinCreated = onPinCreated,
                            onPinUnlock = onPinUnlock,
                            onBiometricUnlock = launchBiometric,
                            credentialKind = credentialKind, requiresRecovery = requiresRecovery,
                            hasRecovery = hasRecovery, recoveryPrompt = recoveryPrompt,
                            remainingMillis = lockoutRemainingMillis, onRecovery = onRecovery, onDeviceRecovery = onDeviceRecovery,
                            deviceRecoveryVerified = deviceRecoveryVerified, hasDecoyPin = hasDecoyPin,
                            onVaultCreated = onVaultCreated
                        )
                    }
                }
            } else {
                item(key = "locked-summary", contentType = "locked-summary") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                val scale = pinchScaleAnim.value
                                if (scale != 1f && scale > 0f) {
                                    val inv = 1f / scale
                                    scaleX = inv
                                    scaleY = inv
                                    transformOrigin = TransformOrigin(0.5f, 0f)
                                }
                            }
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            LockedMediaSummary(
                                lockedItemCount = lockedMediaItems.size,
                                showLockAlbums = !isDecoy,
                                onLockAlbums = { showAlbumPicker = true }
                            )
                            if (!isDecoy && deletedItems.isNotEmpty()) {
                                FilledTonalButton(
                                    onClick = { selectedMediaIds = emptySet(); showTrash = true },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Filled.Delete, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Recently deleted (${deletedItems.size})")
                                }
                            }
                            Text(
                                text = "Private photos and videos",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                if (lockedMediaItems.isEmpty()) {
                    item(key = "locked-empty", contentType = "locked-empty") {
                        LockedMediaEmpty()
                    }
                } else {
                    items(
                        items = gridRows,
                        key = { rowItems -> "locked-grid-row-${rowItems.first().id}" },
                        contentType = { "locked-grid-row" }
                    ) { rowItems ->
                        androidx.compose.runtime.DisposableEffect(rowItems, tileBounds) {
                            onDispose { rowItems.forEach { tileBounds.remove(it.id) } }
                        }
                        LockedMediaGridRow(
                            mediaItems = rowItems,
                            activeMediaId = activeMediaId,
                            columns = activeGridColumns,
                            selectedMediaIds = selectedMediaIds,
                            onMediaBoundsChanged = { mediaItem, bounds -> tileBounds[mediaItem.id] = bounds },
                            onMediaLongClick = { mediaItem ->
                                if (mediaItem.id !in selectedMediaIds) toggleSelection(mediaItem)
                            },
                            onMediaClick = { mediaItem, bounds ->
                                if (isSelectionMode) {
                                    toggleSelection(mediaItem)
                                } else {
                                    onOpenMedia(mediaItem, bounds, activeGridColumns)
                                }
                            }
                        )
                        Spacer(Modifier.height(1.dp))
                    }
                }
            }
        }

        if (isUnlocked && !isDecoy) {
            if (isSelectionMode && hasDecoyPin) {
                TextButton(onClick = { onAddDecoySelected(lockedMediaItems.filter { it.id in selectedMediaIds }); selectedMediaIds = emptySet() },
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 64.dp)) { Text("Add selected to decoy") }
            }
            AnimatedVisibility(
                visible = isSelectionMode,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .zIndex(4f),
                enter = SelectionTopBarSpringEnter,
                exit = SelectionTopBarSpringExit
            ) {
                MediaSelectionTopBar(
                    selectedCount = selectedMediaIds.size,
                    canSelectAll = selectedMediaIds.size < lockedMediaItems.size,
                    onClear = { selectedMediaIds = emptySet() },
                    onSelectAll = { selectedMediaIds = mediaIds },
                    modifier = Modifier
                        .statusBarsPadding()
                        .padding(start = 12.dp, top = 8.dp, end = 12.dp)
                )
            }
            AnimatedVisibility(
                visible = isSelectionMode,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(4f),
                enter = SelectionBarSpringEnter,
                exit = SelectionBarSpringExit
            ) {
                LockedMediaSelectionToolbar(
                    onUnhide = {
                        val selectedItems = lockedMediaItems.filter { it.id in selectedMediaIds }
                        onUnhideSelected(selectedItems)
                    },
                    onDelete = {
                        val selectedItems = lockedMediaItems.filter { it.id in selectedMediaIds }
                        selectedMediaIds = emptySet()
                        onDeleteSelected(selectedItems)
                    },
                )
            }
            if (showAlbumPicker) {
                LockedAlbumPicker(lockableAlbums, onDismiss = { showAlbumPicker = false }, onLock = { albums ->
                    showAlbumPicker = false
                    onLockAlbums(albums)
                })
            }
            // The outer authorization check removes the whole layer immediately on relock.
            BackHandler(enabled = showTrash && !privateViewerOpen) { showTrash = false }
            AnimatedVisibility(
                visible = showTrash,
                modifier = Modifier.fillMaxSize().zIndex(5f),
                enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInHorizontally { it / 12 },
                exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.slideOutHorizontally { it / 12 }
            ) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    RecentlyDeletedScreen(
                        deletedItems = deletedItems,
                        onBack = { showTrash = false },
                        onOpenMedia = onOpenTrashItem,
                        onRestoreSelected = onRestoreTrash,
                        onDeleteForeverSelected = onDeleteTrash,
                        contentPadding = contentPadding,
                        gridColumns = gridColumns,
                        privateTrash = true
                    )
                }
            }
        }
    }
}

internal fun shouldAutoLaunchLockedMediaBiometric(
    isUnlocked: Boolean,
    hasPin: Boolean,
    biometricAvailable: Boolean
): Boolean = !isUnlocked && hasPin && biometricAvailable

@Composable
private fun LockedMediaHeader(
    lockedItemCount: Int,
    isUnlocked: Boolean,
    showSettingsAction: Boolean,
    onOpenSecurity: () -> Unit,
    onBack: () -> Unit
) {
    GalleryScreenHeader(
        title = "Locked media",
        onBack = onBack,
        trailingContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text(
                        text = lockedMediaBadgeLabel(lockedItemCount, isUnlocked),
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (showSettingsAction) {
                    IconButton(onClick = onOpenSecurity) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = "Vault settings",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }
        }
    )
}

private enum class VaultSetupStep { CreatePin, ConfirmPin, RecoveryPhrase, ConfirmRecoveryPhrase }

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun LockedMediaAuthCard(
    hasPin: Boolean, biometricAvailable: Boolean, authMessage: String?, authInProgress: Boolean,
    onPinCreated: (String, String) -> Unit, onPinUnlock: (String) -> Unit, onBiometricUnlock: () -> Unit,
    credentialKind: com.example.nativegallery.data.VaultCredentialKind,
    requiresRecovery: Boolean, hasRecovery: Boolean, recoveryPrompt: String, remainingMillis: Long,
    onRecovery: (String, String) -> Unit, onDeviceRecovery: () -> Unit, deviceRecoveryVerified: Boolean,
    hasDecoyPin: Boolean = false,
    onVaultCreated: ((String, String, String, String) -> Unit)? = null
) {
    var secret by remember(hasPin, credentialKind) { mutableStateOf("") }
    var setupStep by remember(hasPin) { mutableStateOf(VaultSetupStep.CreatePin) }
    var firstPin by remember(hasPin) { mutableStateOf("") }
    var confirmedPin by remember(hasPin) { mutableStateOf("") }
    var firstRecovery by remember(hasPin) { mutableStateOf("") }
    var recovery by remember(requiresRecovery) { mutableStateOf("") }
    var recoveryCredentialStep by remember(requiresRecovery) { mutableStateOf(false) }
    var entryKind by remember(credentialKind) { mutableStateOf(credentialKind) }
    val ready = !authInProgress && remainingMillis <= 0
    val pinKind = com.example.nativegallery.data.VaultCredentialKind.Pin
    val recoveryKind = com.example.nativegallery.data.VaultCredentialKind.Password
    val isRecoverySetupStep = !hasPin && (setupStep == VaultSetupStep.RecoveryPhrase || setupStep == VaultSetupStep.ConfirmRecoveryPhrase)
    val setupFieldKind = if (isRecoverySetupStep) recoveryKind else pinKind
    val validEntry = when {
        hasPin -> com.example.nativegallery.data.validVaultCredential(entryKind, secret)
        isRecoverySetupStep -> secret.length in 12..128 && secret.isNotBlank()
        else -> com.example.nativegallery.data.validVaultCredential(pinKind, secret)
    }
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Lock, "Vault lock", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp)
                    .combinedClickable(enabled = hasPin && hasDecoyPin && credentialKind != pinKind && ready,
                        onClick = {}, onLongClick = { entryKind = if (entryKind == pinKind) credentialKind else pinKind; secret = "" }))
                if (!hasPin && !requiresRecovery && onVaultCreated != null) {
                    val stepNumber = setupStep.ordinal + 1
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    ) {
                        Text(
                            text = "Step $stepNumber of 4",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
            Text(
                text = when {
                    requiresRecovery -> "Recover vault access"
                    hasPin -> "Unlock locked media"
                    setupStep == VaultSetupStep.ConfirmPin -> "Confirm your PIN"
                    setupStep == VaultSetupStep.RecoveryPhrase -> "Set recovery phrase"
                    setupStep == VaultSetupStep.ConfirmRecoveryPhrase -> "Confirm recovery phrase"
                    else -> "Protect your media"
                },
                style = MaterialTheme.typography.headlineSmall
            )
            if (requiresRecovery) {
                Text("Your private media is protected after repeated incorrect attempts.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (hasRecovery) {
                    if (!recoveryCredentialStep) {
                        Text("Enter your saved recovery phrase. You’ll also need your vault ${credentialKind.label()}.")
                        VaultCredentialField(recoveryKind, recovery,
                            { recovery = it }, "Recovery phrase", ready)
                        Button(onClick = { recoveryCredentialStep = true; secret = "" },
                            enabled = ready && recovery.isNotBlank()) { Text("Continue") }
                    } else {
                        Text("Enter your saved ${credentialKind.label()} to complete recovery.")
                        VaultCredentialField(credentialKind, secret, { secret = it }, credentialKind.label(), ready)
                        Button(onClick = { onRecovery(recovery, secret) }, enabled = ready && secret.isNotBlank()) { Text("Recover access") }
                        TextButton(onClick = { recoveryCredentialStep = false; secret = "" }, enabled = ready) { Text("Change recovery phrase") }
                    }
                } else {
                    Text("Recovery wasn’t configured. Verify your phone’s screen lock, then enter your saved vault ${credentialKind.label()}.")
                    if (deviceRecoveryVerified) {
                        VaultCredentialField(credentialKind, secret, { secret = it }, credentialKind.label(), ready)
                        Button(onClick = { onRecovery("", secret) }, enabled = ready && secret.isNotBlank()) { Text("Recover access") }
                    } else Button(onClick = onDeviceRecovery, enabled = ready) { Text("Verify phone owner") }
                }
            } else {
                Text(
                    text = when {
                        hasPin -> "Use your saved ${entryKind.label()} to continue."
                        setupStep == VaultSetupStep.ConfirmPin -> "Enter the same PIN again."
                        setupStep == VaultSetupStep.RecoveryPhrase -> "Create a recovery phrase of 12–128 characters now and save a copy offline. It protects your vault if you ever get locked out."
                        setupStep == VaultSetupStep.ConfirmRecoveryPhrase -> "Enter the same recovery phrase again to finish setting up your vault."
                        else -> "Create a PIN to protect your private photos and videos. Next, you'll set a recovery phrase."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                fun submit() {
                    if (!ready || secret.isBlank()) return
                    if (hasPin) {
                        if (!com.example.nativegallery.data.validVaultCredential(entryKind, secret)) return
                        onPinUnlock(secret)
                        return
                    }
                    when (setupStep) {
                        VaultSetupStep.CreatePin -> if (com.example.nativegallery.data.validVaultCredential(pinKind, secret)) {
                            firstPin = secret; secret = ""; setupStep = VaultSetupStep.ConfirmPin
                        }
                        VaultSetupStep.ConfirmPin -> if (secret == firstPin) {
                            if (onVaultCreated != null) {
                                confirmedPin = secret
                                secret = ""
                                setupStep = VaultSetupStep.RecoveryPhrase
                            } else {
                                onPinCreated(firstPin, secret)
                            }
                        }
                        VaultSetupStep.RecoveryPhrase -> if (secret.length in 12..128 && secret.isNotBlank()) {
                            firstRecovery = secret; secret = ""; setupStep = VaultSetupStep.ConfirmRecoveryPhrase
                        }
                        VaultSetupStep.ConfirmRecoveryPhrase -> if (secret == firstRecovery) {
                            onVaultCreated?.invoke(firstPin, confirmedPin, firstRecovery, secret)
                        }
                    }
                }
                VaultCredentialField(
                    kind = if (hasPin) entryKind else setupFieldKind,
                    value = secret,
                    onValueChange = { secret = it },
                    label = when {
                        hasPin -> entryKind.label()
                        setupStep == VaultSetupStep.ConfirmPin -> "Confirm PIN"
                        setupStep == VaultSetupStep.RecoveryPhrase -> "Recovery phrase"
                        setupStep == VaultSetupStep.ConfirmRecoveryPhrase -> "Confirm recovery phrase"
                        else -> "New PIN"
                    },
                    enabled = ready,
                    onSubmit = ::submit
                )
                if (!hasPin && setupStep == VaultSetupStep.CreatePin) Text(pinKind.requirements(), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!hasPin && setupStep == VaultSetupStep.RecoveryPhrase) Text("Use 12–128 characters.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!hasPin && setupStep == VaultSetupStep.ConfirmPin && secret.isNotEmpty() && firstPin != secret) {
                    Text("PINs don’t match yet.", color = MaterialTheme.colorScheme.error)
                }
                if (!hasPin && setupStep == VaultSetupStep.ConfirmRecoveryPhrase && secret.isNotEmpty() && firstRecovery != secret) {
                    Text("Recovery phrases don’t match yet.", color = MaterialTheme.colorScheme.error)
                }
                val confirmMatches = when (setupStep) {
                    VaultSetupStep.ConfirmPin -> firstPin == secret
                    VaultSetupStep.ConfirmRecoveryPhrase -> firstRecovery == secret
                    else -> true
                }
                Button(
                    onClick = ::submit,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = ready && validEntry && (hasPin || confirmMatches)
                ) {
                    if (authInProgress) {
                        androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(
                        when {
                            authInProgress -> "Verifying…"
                            hasPin -> "Unlock"
                            setupStep == VaultSetupStep.ConfirmPin && onVaultCreated == null -> "Create PIN"
                            setupStep == VaultSetupStep.ConfirmRecoveryPhrase -> "Create vault"
                            else -> "Continue"
                        }
                    )
                }
                if (!hasPin && setupStep != VaultSetupStep.CreatePin) {
                    TextButton(
                        onClick = {
                            when (setupStep) {
                                VaultSetupStep.ConfirmPin -> { setupStep = VaultSetupStep.CreatePin; firstPin = ""; secret = "" }
                                VaultSetupStep.RecoveryPhrase -> { setupStep = VaultSetupStep.ConfirmPin; secret = "" }
                                VaultSetupStep.ConfirmRecoveryPhrase -> { setupStep = VaultSetupStep.RecoveryPhrase; firstRecovery = ""; secret = "" }
                                VaultSetupStep.CreatePin -> Unit
                            }
                        },
                        enabled = ready
                    ) {
                        Text(if (setupStep == VaultSetupStep.ConfirmPin) "Choose a different PIN" else "Back")
                    }
                }
                if (hasPin && biometricAvailable) TextButton(onClick = onBiometricUnlock, enabled = ready) { Text("Use biometrics") }
            }
            if (remainingMillis > 0) Text("Try again in ${kotlin.math.ceil(remainingMillis / 1000.0).toInt()}s", color = MaterialTheme.colorScheme.error)
            authMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun LockedPinField(
    value: String,
    label: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        enabled = enabled,
        onValueChange = { next -> onValueChange(next.filter { it.isDigit() }.take(12)) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
    )
}

@Composable
private fun LockedMediaSummary(
    lockedItemCount: Int,
    showLockAlbums: Boolean = false,
    onLockAlbums: () -> Unit = {}
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(22.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(10.dp).size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = lockedMediaSummary(lockedItemCount),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Encrypted on this device",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (showLockAlbums) {
                FilledTonalButton(
                    onClick = onLockAlbums,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Lock albums", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun LockedMediaEmpty() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(24.dp),
        shadowElevation = 1.dp
    ) {
        Text(
            text = "No photos or videos are locked yet. Select media in Photos or an album, then use the lock action.",
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun LockedMediaGridRow(
    mediaItems: List<MediaItem>,
    selectedMediaIds: Set<String>,
    onMediaBoundsChanged: (MediaItem, Rect) -> Unit,
    onMediaLongClick: (MediaItem) -> Unit,
    onMediaClick: (MediaItem, Rect) -> Unit,
    activeMediaId: String? = null,
    columns: Int = 4,
    spacing: androidx.compose.ui.unit.Dp = 1.dp
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
    ) {
        val cellSize = (maxWidth - spacing * (columns - 1)) / columns
        Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
            mediaItems.forEach { mediaItem ->
                val itemBounds = remember(mediaItem.id) { LockedMediaBoundsRef() }
                MediaThumbnail(
                    mediaItem = mediaItem,
                    modifier = Modifier.size(cellSize),
                    cornerRadius = 0.dp,
                    selected = mediaItem.id in selectedMediaIds,
                    isSharedElementSourceHidden = mediaItem.id == activeMediaId,
                    onBoundsChanged = { bounds ->
                        itemBounds.value = bounds
                        onMediaBoundsChanged(mediaItem, bounds)
                    },
                    onLongClick = { onMediaLongClick(mediaItem) },
                    onClick = { onMediaClick(mediaItem, itemBounds.value) }
                )
            }
            repeat(columns - mediaItems.size) {
                Spacer(Modifier.size(cellSize))
            }
        }
    }
}

@Composable
private fun LockedMediaSelectionToolbar(
    onUnhide: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accentColor = mediaSelectionAccentColor()
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, bottom = 2.dp),
        color = Color(0xFF171717),
        shape = RoundedCornerShape(24.dp),
        shadowElevation = 10.dp,
        tonalElevation = 0.dp
    ) {
        Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
            TextButton(
                onClick = onUnhide,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColors(contentColor = accentColor)
            ) {
                Icon(Icons.Filled.LockOpen, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Restore")
            }
            TextButton(
                onClick = onDelete,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Delete")
            }
        }
    }
}

private fun lockedMediaSummary(lockedItemCount: Int): String {
    return if (lockedItemCount > 0) {
        "%1$,d photos and videos are locked.".format(lockedItemCount)
    } else {
        "Locked photos and videos will appear here after you protect them."
    }
}

private fun lockedMediaBadgeLabel(lockedItemCount: Int, isUnlocked: Boolean): String {
    return when {
        !isUnlocked -> "Locked"
        lockedItemCount > 0 -> "%1$,d items".format(lockedItemCount)
        else -> "Empty"
    }
}

internal fun lockedMediaRestoreTitle(_itemCount: Int): String = "Are you sure?"

internal fun lockedMediaRestoreMessage(itemCount: Int): String {
    return if (itemCount == 1) "Restore this item?" else "Restore %1$,d items?".format(itemCount)
}
