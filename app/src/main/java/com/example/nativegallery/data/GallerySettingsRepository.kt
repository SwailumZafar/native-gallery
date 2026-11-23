package com.example.nativegallery.data

import android.content.Context
import com.example.nativegallery.model.AlbumLayoutMode

data class GallerySettings(
    val themeMode: GalleryThemeMode = GalleryThemeMode.System,
    val palette: GalleryPalette = GalleryPalette.Iris,
    val gridDensity: GalleryGridDensity = GalleryGridDensity.Compact,
    val folderTransitionStyle: FolderTransitionStyle = FolderTransitionStyle.Normal,
    val viewerTransitionStyle: ViewerTransitionStyle = ViewerTransitionStyle.Normal,
    val autoplayVideos: Boolean = true,
    val startVideosMuted: Boolean = false,
    val performanceMode: Boolean = true,
    val useClassicAlbumAnimation: Boolean = false,
    val backgroundUnifiedScan: Boolean = true,
    val albumLayoutMode: AlbumLayoutMode = AlbumLayoutMode.BigTiles
)

enum class GalleryThemeMode {
    System,
    Light,
    Dark
}

enum class GalleryGridDensity(
    val photoColumns: Int,
    val albumDetailColumns: Int
) {
    Single(photoColumns = 1, albumDetailColumns = 1),
    Spacious(photoColumns = 2, albumDetailColumns = 2),
    Comfortable(photoColumns = 3, albumDetailColumns = 3),
    Compact(photoColumns = 4, albumDetailColumns = 4),
    Dense(photoColumns = 5, albumDetailColumns = 5),
    Micro(photoColumns = 6, albumDetailColumns = 6)
}

enum class GalleryPalette(val label: String, val description: String) {
    Iris("Iris", "Violet & lilac"),
    Lagoon("Lagoon", "Teal & sea glass"),
    Sunset("Sunset", "Coral & apricot"),
    Crimson("Crimson", "Obsidian, ice grey & racing red")
}

enum class FolderTransitionStyle(val label: String, val description: String) {
    Normal("Normal", "Original smooth fluid LivingFlow transition"),
    Fast("Fast Enhanced", "Snappy high-speed LivingFlow transition with accelerated response")
}

enum class ViewerTransitionStyle(val label: String, val description: String) {
    Normal("Normal", "Original smooth fluid LivingFlow transition"),
    Fast("Fast Enhanced", "Snappy high-speed LivingFlow transition with accelerated response")
}

class GallerySettingsRepository(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        "native_gallery_settings",
        Context.MODE_PRIVATE
    )

    fun initialSettings(): GallerySettings {
        return GallerySettings(
            themeMode = enumPreference(THEME_MODE_KEY, GalleryThemeMode.System),
            palette = enumPreference(PALETTE_KEY, GalleryPalette.Iris),
            gridDensity = enumPreference(GRID_DENSITY_KEY, GalleryGridDensity.Compact),
            folderTransitionStyle = when (preferences.getString(FOLDER_TRANSITION_STYLE_KEY, null)) {
                "Fast" -> FolderTransitionStyle.Fast
                else -> FolderTransitionStyle.Normal
            },
            viewerTransitionStyle = when (preferences.getString(VIEWER_TRANSITION_STYLE_KEY, null)) {
                "Fast" -> ViewerTransitionStyle.Fast
                else -> ViewerTransitionStyle.Normal
            },
            autoplayVideos = preferences.getBoolean(AUTOPLAY_VIDEOS_KEY, true),
            startVideosMuted = preferences.getBoolean(START_VIDEOS_MUTED_KEY, false),
            performanceMode = preferences.getBoolean(PERFORMANCE_MODE_KEY, true),
            useClassicAlbumAnimation = preferences.getBoolean(CLASSIC_ALBUM_ANIMATION_KEY, false),
            backgroundUnifiedScan = preferences.getBoolean(BACKGROUND_UNIFIED_SCAN_KEY, true),
            albumLayoutMode = enumPreference(ALBUM_LAYOUT_MODE_KEY, AlbumLayoutMode.BigTiles)
        )
    }

    fun save(settings: GallerySettings): GallerySettings {
        preferences.edit()
            .putString(THEME_MODE_KEY, settings.themeMode.name)
            .putString(PALETTE_KEY, settings.palette.name)
            .putString(GRID_DENSITY_KEY, settings.gridDensity.name)
            .putString(FOLDER_TRANSITION_STYLE_KEY, settings.folderTransitionStyle.name)
            .putString(VIEWER_TRANSITION_STYLE_KEY, settings.viewerTransitionStyle.name)
            .putBoolean(AUTOPLAY_VIDEOS_KEY, settings.autoplayVideos)
            .putBoolean(START_VIDEOS_MUTED_KEY, settings.startVideosMuted)
            .putBoolean(PERFORMANCE_MODE_KEY, settings.performanceMode)
            .putBoolean(CLASSIC_ALBUM_ANIMATION_KEY, settings.useClassicAlbumAnimation)
            .putBoolean(BACKGROUND_UNIFIED_SCAN_KEY, settings.backgroundUnifiedScan)
            .putString(ALBUM_LAYOUT_MODE_KEY, settings.albumLayoutMode.name)
            .apply()
        return settings
    }

    private inline fun <reified T : Enum<T>> enumPreference(key: String, defaultValue: T): T {
        val savedName = preferences.getString(key, null) ?: return defaultValue
        return enumValues<T>().firstOrNull { it.name == savedName } ?: defaultValue
    }

    private companion object {
        const val THEME_MODE_KEY = "theme_mode"
        const val PALETTE_KEY = "palette"
        const val GRID_DENSITY_KEY = "grid_density"
        const val FOLDER_TRANSITION_STYLE_KEY = "folder_transition_style"
        const val VIEWER_TRANSITION_STYLE_KEY = "viewer_transition_style"
        const val AUTOPLAY_VIDEOS_KEY = "autoplay_videos"
        const val START_VIDEOS_MUTED_KEY = "start_videos_muted"
        const val PERFORMANCE_MODE_KEY = "performance_mode"
        const val CLASSIC_ALBUM_ANIMATION_KEY = "classic_album_animation"
        const val BACKGROUND_UNIFIED_SCAN_KEY = "background_unified_scan"
        const val ALBUM_LAYOUT_MODE_KEY = "album_layout_mode"
    }
}
