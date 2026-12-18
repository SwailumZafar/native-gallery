package com.example.nativegallery.ui

import com.example.nativegallery.data.ScreenshotCategory
import com.example.nativegallery.data.ScreenshotEntry
import com.example.nativegallery.data.extractScreenshotActions
import com.example.nativegallery.data.matchingTextSnippet
import java.time.LocalDate

internal data class ScreenshotShelfSummary(val pinned: Int = 0, val actions: Int = 0, val followUps: Int = 0, val useful: Int = 0)

internal fun screenshotShelfSummary(entries: List<ScreenshotEntry>): ScreenshotShelfSummary {
    val active = entries.filterNot { it.done }
    return ScreenshotShelfSummary(active.count { it.pinned }, active.count { extractScreenshotActions(it.text).isNotEmpty() },
        screenshotShelfEntries(entries, "Upcoming", "").size, screenshotShelfEntries(entries, "All", "").size)
}

internal fun screenshotShelfSections(entries: List<ScreenshotEntry>, filter: String): Map<String, List<ScreenshotEntry>> =
    entries.groupBy { entry -> when {
        filter == "Done" -> "Completed"
        entry.pinned && filter != "Upcoming" -> "Pinned"
        filter == "Browse" -> "Recent screenshots"
        filter == "Upcoming" -> if (entry.followUp?.isBefore(LocalDate.now()) == true) "Overdue" else "Coming up"
        entry.followUp != null -> "Follow-ups"
        filter == "Actions" -> if (extractScreenshotActions(entry.text).any { it.kind == com.example.nativegallery.data.ScreenshotQuickActionKind.Code }) "Codes & OTPs" else "Links & contacts"
        entry.displayCategory != ScreenshotCategory.Other -> entry.displayCategory.label
        else -> "Useful captures"
    } }

internal fun screenshotShelfHeadline(entry: ScreenshotEntry, query: String): String {
    if (query.isNotBlank()) matchingTextSnippet(entry.text, query)?.let { return it }
    val chrome = setOf("all", "photos", "details", "following", "followers", "for you", "search", "home", "back", "like", "comment", "share")
    return entry.text.lineSequence().map { it.trim() }.firstOrNull { line ->
        line.length >= 8 && line.any { it.isLetter() } && line.lowercase() !in chrome &&
            !line.matches(Regex("^[\\d\\s:./%-]+$"))
    } ?: if (entry.displayCategory != ScreenshotCategory.Other) entry.displayCategory.label else "Saved screenshot"
}

internal fun screenshotShelfEntries(
    entries: List<ScreenshotEntry>, filter: String, query: String, today: LocalDate = LocalDate.now()
): List<ScreenshotEntry> = entries.asSequence().filter { entry ->
    (if (filter == "Done") entry.done else !entry.done) && when (filter) {
        "Browse", "Done" -> true
        "Pinned" -> entry.pinned
        "Actions" -> extractScreenshotActions(entry.text).isNotEmpty()
        "Upcoming" -> entry.followUp?.let { !it.isAfter(today.plusDays(30)) } == true
        "All" -> entry.pinned || entry.followUp != null ||
            extractScreenshotActions(entry.text).isNotEmpty() ||
            ((entry.indexed || entry.manualCategory != null) && entry.displayCategory != ScreenshotCategory.Other)
        else -> entry.displayCategory.label == filter
    } && (query.isBlank() || entry.text.contains(query, true) || entry.media.title.contains(query, true) ||
        entry.displayCategory.label.contains(query, true))
}.sortedWith(if (filter == "Upcoming") compareBy<ScreenshotEntry> { it.followUp }.thenByDescending { it.media.sortTimestampMillis }
    else compareByDescending<ScreenshotEntry> { it.pinned }.thenByDescending { it.media.sortTimestampMillis }).toList()
