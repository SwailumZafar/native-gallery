package com.example.nativegallery.ui

import com.example.nativegallery.data.ScreenshotCategory
import com.example.nativegallery.data.ScreenshotEntry
import java.time.LocalDate

internal fun screenshotShelfEntries(
    entries: List<ScreenshotEntry>, filter: String, query: String, today: LocalDate = LocalDate.now()
): List<ScreenshotEntry> = entries.asSequence().filter { entry ->
    (if (filter == "Done") entry.done else !entry.done) && when (filter) {
        "Browse", "Done" -> true
        "Pinned" -> entry.pinned
        "Upcoming" -> entry.followUp?.let { !it.isAfter(today.plusDays(30)) } == true
        "All" -> entry.pinned || entry.followUp != null ||
            ((entry.indexed || entry.manualCategory != null) && entry.displayCategory != ScreenshotCategory.Other)
        else -> entry.displayCategory.label == filter
    } && (query.isBlank() || entry.text.contains(query, true) || entry.media.title.contains(query, true) ||
        entry.displayCategory.label.contains(query, true))
}.sortedWith(if (filter == "Upcoming") compareBy<ScreenshotEntry> { it.followUp }.thenByDescending { it.media.sortTimestampMillis }
    else compareByDescending<ScreenshotEntry> { it.pinned }.thenByDescending { it.media.sortTimestampMillis }).toList()
