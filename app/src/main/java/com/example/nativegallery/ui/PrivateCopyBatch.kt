package com.example.nativegallery.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Retain successful slots in selection order. A cancelled batch must never reach the chooser. */
internal suspend fun <T : Any> prepareMissingCopies(
    copies: MutableList<T?>,
    onProgress: (Int) -> Unit,
    create: suspend (Int) -> T
): List<Int> {
    val failures = mutableListOf<Int>()
    var prepared = copies.count { it != null }
    for (index in copies.indices) {
        currentCoroutineContext().ensureActive()
        if (copies[index] != null) continue
        try {
            copies[index] = create(index)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failures += index
            continue
        }
        onProgress(++prepared)
    }
    currentCoroutineContext().ensureActive()
    return failures
}
