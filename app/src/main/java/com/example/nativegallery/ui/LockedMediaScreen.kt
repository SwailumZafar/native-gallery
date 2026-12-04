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
    onLockAlbums: (List<com.example.nativegallery.model.Album>) -> Unit = {}
) {
    val hapticFeedback = LocalHapticFeedback.current
    var selectedMediaIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val tileBounds = remember { mutableMapOf<String, Rect>() }
    val rootBounds = remember { LockedMediaBoundsRef() }
    val latestSelectedMediaIds by rememberUpdatedState(selectedMediaIds)
    val isSelectionMode = selectedMediaIds.isNotEmpty()
    var activeGridColumns by remember(gridColumns) {
        mutableIntStateOf(gridColumns.coerceIn(2, 6))
    }
    val coroutineScope = rememberCoroutineScope()
    val pinchScaleAnim = remember { Animatable(1f) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val mediaIds = remember(lockedMediaItems) { lockedMediaItems.map { it.id }.toSet() }
    var showAlbumPicker by remember { mutableStateOf(false) }
    LaunchedEffect(isUnlocked) { if (!isUnlocked) showAlbumPicker = false }
    val gridRows = remember(lockedMediaItems, activeGridColumns) {
        lockedMediaItems.chunked(activeGridColumns)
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
        return lockedMediaItems.firstOrNull { mediaItem ->
            tileBounds[mediaItem.id]?.contains(point) == true
        }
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
                    try {
                        var gestureActive = true
                        while (gestureActive) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size >= 2) {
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
                        coroutineScope.launch {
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
                        onBack = onBack
                    )
                }
                Spacer(Modifier.height(30.dp))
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
                            deviceRecoveryVerified = deviceRecoveryVerified, hasDecoyPin = hasDecoyPin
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
                        Column {
                            if (!isDecoy) {
                                Surface(onClick = onOpenSecurity, modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                                    Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Filled.Security, contentDescription = null)
                                        Spacer(Modifier.width(14.dp))
                                        Column {
                                            Text("Vault settings", style = MaterialTheme.typography.titleMedium)
                                            Text("Unlock method, recovery and decoy access", style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(16.dp))
                                FilledTonalButton(onClick = { showAlbumPicker = true }, modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.Filled.Add, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Lock albums")
                                }
                                Spacer(Modifier.height(16.dp))
                            }
                            LockedMediaSummary(lockedItemCount = lockedMediaItems.size)
                            Spacer(Modifier.height(24.dp))
                            Text(
                                text = "Private photos and videos",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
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

        if (isSelectionMode && !isDecoy && hasDecoyPin) {
            TextButton(onClick = { onAddDecoySelected(lockedMediaItems.filter { it.id in selectedMediaIds }); selectedMediaIds = emptySet() },
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 64.dp)) { Text("Add selected to decoy") }
        }
        AnimatedVisibility(
            visible = isSelectionMode && !isDecoy,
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
            visible = isSelectionMode && !isDecoy,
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
        if (isUnlocked && !isDecoy && showAlbumPicker) {
            LockedAlbumPicker(lockableAlbums, onDismiss = { showAlbumPicker = false }, onLock = { albums ->
                showAlbumPicker = false
                onLockAlbums(albums)
            })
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
    onBack: () -> Unit
) {
    GalleryScreenHeader(
        title = "Locked media",
        onBack = onBack,
        trailingContent = {
            Surface(
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                shape = RoundedCornerShape(20.dp)
            ) {
                Text(
                    text = lockedMediaBadgeLabel(lockedItemCount, isUnlocked),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    )
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun LockedMediaAuthCard(
    hasPin: Boolean, biometricAvailable: Boolean, authMessage: String?, authInProgress: Boolean,
    onPinCreated: (String, String) -> Unit, onPinUnlock: (String) -> Unit, onBiometricUnlock: () -> Unit,
    credentialKind: com.example.nativegallery.data.VaultCredentialKind,
    requiresRecovery: Boolean, hasRecovery: Boolean, recoveryPrompt: String, remainingMillis: Long,
    onRecovery: (String, String) -> Unit, onDeviceRecovery: () -> Unit, deviceRecoveryVerified: Boolean,
    hasDecoyPin: Boolean = false
) {
    var secret by remember(hasPin, credentialKind) { mutableStateOf("") }
    var firstPin by remember(hasPin) { mutableStateOf("") }
    var confirmingPin by remember(hasPin) { mutableStateOf(false) }
    var recovery by remember(requiresRecovery) { mutableStateOf("") }
    var recoveryCredentialStep by remember(requiresRecovery) { mutableStateOf(false) }
    var entryKind by remember(credentialKind) { mutableStateOf(credentialKind) }
    val ready = !authInProgress && remainingMillis <= 0
    val pinKind = com.example.nativegallery.data.VaultCredentialKind.Pin
    val validEntry = com.example.nativegallery.data.validVaultCredential(if (hasPin) entryKind else pinKind, secret)
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Icon(Icons.Filled.Lock, "Vault lock", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp)
                .combinedClickable(enabled = hasPin && hasDecoyPin && credentialKind != pinKind && ready,
                    onClick = {}, onLongClick = { entryKind = if (entryKind == pinKind) credentialKind else pinKind; secret = "" }))
            Text(if (requiresRecovery) "Recover vault access" else if (hasPin) "Unlock locked media"
                else if (confirmingPin) "Confirm your PIN" else "Protect your media", style = MaterialTheme.typography.headlineSmall)
            if (requiresRecovery) {
                Text("Your private media is protected after repeated incorrect attempts.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (hasRecovery) {
                    if (!recoveryCredentialStep) {
                        Text("Enter your saved recovery phrase. You’ll also need your vault ${credentialKind.label()}.")
                        VaultCredentialField(com.example.nativegallery.data.VaultCredentialKind.Password, recovery,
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
                Text(if (hasPin) "Use your saved ${entryKind.label()} to continue."
                    else if (confirmingPin) "Enter the same PIN again."
                    else "Create a PIN to protect your private photos and videos. You can change the unlock method in Vault settings.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                fun submit() {
                    if (!ready || secret.isBlank()) return
                    if (hasPin && !com.example.nativegallery.data.validVaultCredential(entryKind, secret)) return
                    if (hasPin) onPinUnlock(secret)
                    else if (confirmingPin && secret == firstPin) onPinCreated(firstPin, secret)
                    else if (!confirmingPin && com.example.nativegallery.data.validVaultCredential(pinKind, secret)) {
                        firstPin = secret; secret = ""; confirmingPin = true
                    }
                }
                VaultCredentialField(if (hasPin) entryKind else pinKind, secret, { secret = it },
                    if (hasPin) entryKind.label() else if (confirmingPin) "Confirm PIN" else "New PIN", ready, ::submit)
                if (!hasPin && !confirmingPin) Text(pinKind.requirements(), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (confirmingPin && secret.isNotEmpty() && firstPin != secret) Text("PINs don’t match yet.", color = MaterialTheme.colorScheme.error)
                Button(onClick = ::submit, modifier = Modifier.fillMaxWidth(),
                    enabled = ready && validEntry && (!confirmingPin || firstPin == secret)) {
                    if (authInProgress) {
                        androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(if (authInProgress) "Verifying…" else if (hasPin) "Unlock" else if (confirmingPin) "Create PIN" else "Continue")
                }
                if (confirmingPin) TextButton(onClick = { confirmingPin = false; firstPin = ""; secret = "" }, enabled = ready) { Text("Choose a different PIN") }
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
    lockedItemCount: Int
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
        shape = RoundedCornerShape(26.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(26.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = lockedMediaSummary(lockedItemCount),
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Locked media stays hidden until this screen is unlocked.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
