package com.example.nativegallery.data

import com.example.nativegallery.model.MediaItem
import java.util.Locale

internal enum class MemoryTheme(val title: String) {
    Together("Time together"),
    Outdoors("Out and about"),
    Celebration("Celebrations"),
    Pets("With your pets"),
    Meals("Around the table")
}

internal data class MemoryEvidence(val theme: MemoryTheme?, val quality: Float, val fingerprint: Long)

private val NON_MEMORY_PATH_MARKERS = arrayOf(
    "download",
    "document",
    "receipt",
    "scan",
    "whatsapp",
    "telegram",
    "sticker",
    "meme",
    "wallpaper"
)

internal fun isMemoryCandidate(item: MediaItem, favorite: Boolean = false): Boolean {
    if (item.isVideo || isScreenshotMedia(item) || item.sortTimestampMillis <= 0) return false
    val path = item.relativePath.orEmpty()
    val title = item.title
    for (marker in NON_MEMORY_PATH_MARKERS) {
        if (path.contains(marker, ignoreCase = true) || title.contains(marker, ignoreCase = true)) {
            return false
        }
    }
    if ((item.width ?: 1000) < 480 || (item.height ?: 1000) < 480) return false
    return favorite || path.contains("dcim", ignoreCase = true) || path.contains("camera", ignoreCase = true)
}

/** Specific photographic subjects are required. Generic sky, objects or dates alone never qualify. */
internal fun memoryTheme(labels: Map<String, Float>, textCoverage: Float, textCharacters: Int): MemoryTheme? {
    if (textCoverage >= 0.16f || textCharacters >= 220) return null
    var maxExcluded = 0f
    var maxCelebration = 0f
    var maxTogether = 0f
    var maxPets = 0f
    var maxOutdoors = 0f
    var maxMeals = 0f

    for ((rawKey, score) in labels) {
        when (rawKey.lowercase(Locale.ROOT)) {
            "screenshot", "web page", "receipt", "menu", "paper", "poster", "comics",
            "whiteboard", "blackboard", "passport", "newspaper" ->
                if (score > maxExcluded) maxExcluded = score

            "marriage", "party", "graduation", "concert", "prom", "dance", "picnic", "christmas" ->
                if (score > maxCelebration) maxCelebration = score

            "person", "smile", "laugh", "interaction", "grandparent", "team", "crowd" ->
                if (score > maxTogether) maxTogether = score

            "pet", "cat", "dog" ->
                if (score > maxPets) maxPets = score

            "mountain", "beach", "lake", "forest", "sunset", "vacation", "camping", "backpacking",
            "waterfall", "river", "glacier", "desert", "park", "skyline", "monument", "museum",
            "palace", "mosque", "ruins", "surfing", "skiing", "swimming" ->
                if (score > maxOutdoors) maxOutdoors = score

            "eating", "cuisine", "food" ->
                if (score > maxMeals) maxMeals = score
        }
    }

    if (maxExcluded >= 0.65f) return null
    return when {
        maxCelebration >= 0.65f -> MemoryTheme.Celebration
        maxTogether >= 0.72f -> MemoryTheme.Together
        maxPets >= 0.75f -> MemoryTheme.Pets
        maxOutdoors >= 0.72f -> MemoryTheme.Outdoors
        maxMeals >= 0.82f -> MemoryTheme.Meals
        else -> null
    }
}

internal fun nearDuplicateMemory(a: Long, b: Long): Boolean = java.lang.Long.bitCount(a xor b) <= 6
