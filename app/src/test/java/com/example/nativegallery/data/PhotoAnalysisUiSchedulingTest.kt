package com.example.nativegallery.data

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Test

class PhotoAnalysisUiSchedulingTest {
    @Test
    fun backgroundWorkYieldsWhenTheUserReturnsAndResumesAfterInteraction(): Unit = runBlocking {
        PhotoAnalysisWork.setUiVisible(false)
        PhotoAnalysisWork.setInteractionBusy(false)
        PhotoAnalysisWork.setTouching(true)
        try {
            // The same background pass runs freely while the UI is hidden.
            withTimeout(2_000) { PhotoAnalysisWork.awaitUiIdle() }
            PhotoAnalysisWork.setUiVisible(true)
            val resumedWork = async(start = CoroutineStart.UNDISPATCHED) { PhotoAnalysisWork.awaitUiIdle() }
            assertFalse(resumedWork.isCompleted)
            PhotoAnalysisWork.setTouching(false)
            withTimeout(2_000) { resumedWork.await() }
        } finally {
            PhotoAnalysisWork.setTouching(false)
            PhotoAnalysisWork.setUiVisible(false)
        }
    }
}
