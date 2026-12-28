package com.example.nativegallery.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class PrivateCopyBatchTest {
    @Test fun retryKeepsOrderAndSkipsSuccessfulCopies() = runBlocking {
        val slots = MutableList<String?>(4) { null }
        val progress = mutableListOf<Int>()
        val failed = prepareMissingCopies(slots, { progress += it }) { index ->
            if (index % 2 != 0) error("Unavailable")
            "image-$index"
        }
        assertEquals(listOf(1, 3), failed)
        val retried = mutableListOf<Int>()
        val after = prepareMissingCopies(slots, { progress += it }) { index ->
            retried += index
            "image-$index"
        }
        assertEquals(emptyList<Int>(), after)
        assertEquals(failed, retried)
        assertEquals(listOf(1, 2, 3, 4), progress)
        assertEquals((0..3).map { "image-$it" }, slots)
    }

    @Test(expected = CancellationException::class)
    fun cancellationNeverBecomesARetry(): Unit = runBlocking {
        prepareMissingCopies(MutableList<String?>(3) { null }, {}) { throw CancellationException() }
    }
}
