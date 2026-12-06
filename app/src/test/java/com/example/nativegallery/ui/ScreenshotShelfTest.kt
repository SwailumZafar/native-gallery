package com.example.nativegallery.ui

import com.example.nativegallery.data.ScreenshotCategory
import com.example.nativegallery.data.ScreenshotEntry
import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ScreenshotShelfTest {
    private fun entry(id: String) = ScreenshotEntry(MediaItem(id, "screenshots", MediaType.Photo, id, "Today"))

    @Test fun browseIncludesUnscannedAndUnclassifiedCaptures() {
        val entries = listOf(entry("new"), entry("other").copy(indexed = true), entry("done").copy(done = true))
        assertEquals(listOf("new", "other"), screenshotShelfEntries(entries, "Browse", "").map { it.media.id })
        assertTrue(screenshotShelfEntries(entries, "All", "").isEmpty())
    }

    @Test fun usefulIncludesPinnedManualAndDatedItems() {
        val entries = listOf(entry("pinned").copy(pinned = true), entry("dated").copy(followUp = LocalDate.now()),
            entry("manual").copy(manualCategory = ScreenshotCategory.Orders), entry("plain"))
        assertEquals(setOf("pinned", "dated", "manual"), screenshotShelfEntries(entries, "All", "").map { it.media.id }.toSet())
    }

    @Test fun upcomingIncludesOverdueItemsInDateOrderAndExcludesDoneAndDistantDates() {
        val today = LocalDate.of(2026, 11, 23)
        val entries = listOf(entry("tomorrow").copy(followUp = today.plusDays(1)), entry("overdue").copy(followUp = today.minusDays(2)),
            entry("later").copy(followUp = today.plusDays(31)), entry("finished").copy(followUp = today, done = true))
        assertEquals(listOf("overdue", "tomorrow"), screenshotShelfEntries(entries, "Upcoming", "", today).map { it.media.id })
    }

    @Test fun searchFindsScannedTextWithoutHidingUnclassifiedCaptures() {
        val entries = listOf(entry("receipt").copy(text = "Coffee receipt"), entry("other"))
        assertEquals("receipt", screenshotShelfEntries(entries, "Browse", "COFFEE").single().media.id)
    }

    @Test fun actionsAndUsefulIncludeScreenshotsWithCodesAndLinks() {
        val entries = listOf(
            entry("otp").copy(text = "Your OTP code is 482910", indexed = true),
            entry("plain").copy(text = "Random landscape screenshot", indexed = true)
        )
        assertEquals(listOf("otp"), screenshotShelfEntries(entries, "Actions", "").map { it.media.id })
        assertEquals(listOf("otp"), screenshotShelfEntries(entries, "All", "").map { it.media.id })
    }
}
