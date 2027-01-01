package com.example.nativegallery.data

import android.content.Context
import com.example.nativegallery.model.AlbumLayoutMode

data class GallerySettings(
    val themeMode: GalleryThemeMode = GalleryThemeMode.System,
    val palette: GalleryPalette = GalleryPalette.Iris,
    val gridDensity: GalleryGridDensity = GalleryGridDensity.Compact,
    val folderTransitionStyle: FolderTransitionStyle = FolderTransitionStyle.Normal,
    val viewerTransitionStyle: ViewerTransitionStyle = ViewerTransitionStyle.Normal,
    val refreshStyle: GalleryRefreshStyle = GalleryRefreshStyle.SyncSpin,
    val autoplayVideos: Boolean = true,
    val startVideosMuted: Boolean = false,
    val performanceMode: Boolean = true,
    val useClassicAlbumAnimation: Boolean = false,
    val backgroundUnifiedScan: Boolean = true,
    val albumLayoutMode: AlbumLayoutMode = AlbumLayoutMode.BigTiles,
    val showLaunchIntro: Boolean = true,
    val loopVideos: Boolean = true,
    val keepScreenOnInViewer: Boolean = false,
    val viewerMaxBrightness: Boolean = false,
    val confirmBeforeTrash: Boolean = true,
    val hideAppPreviewInRecents: Boolean = false,
    val matchLauncherIconToTheme: Boolean = false,
    val launchDestination: GalleryLaunchDestination = GalleryLaunchDestination.Albums,
    val albumTileShape: GalleryTileShape = GalleryTileShape.Original,
    val mediaTileShape: GalleryTileShape = GalleryTileShape.Original,
    val showViewerFilmstrip: Boolean = true,
    val showVideoDurations: Boolean = true,
    val showFavoritesAlbum: Boolean = true
)

enum class GalleryTileShape(val label: String) {
    Original("Original"), Rounded("Rounded"), Circle("Circle"), Square("Square"), Octagon("Octagon")
}

sealed interface GalleryLaunchDestination {
    data object Photos : GalleryLaunchDestination
    data object Albums : GalleryLaunchDestination
    data class Album(val id: String) : GalleryLaunchDestination
}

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
            refreshStyle = enumPreference(REFRESH_STYLE_KEY, GalleryRefreshStyle.SyncSpin),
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
            albumLayoutMode = enumPreference(ALBUM_LAYOUT_MODE_KEY, AlbumLayoutMode.BigTiles),
            showLaunchIntro = preferences.getBoolean(SHOW_LAUNCH_INTRO_KEY, true),
            loopVideos = preferences.getBoolean(LOOP_VIDEOS_KEY, true),
            keepScreenOnInViewer = preferences.getBoolean(KEEP_SCREEN_ON_IN_VIEWER_KEY, false),
            viewerMaxBrightness = preferences.getBoolean(VIEWER_MAX_BRIGHTNESS_KEY, false),
            confirmBeforeTrash = preferences.getBoolean(CONFIRM_BEFORE_TRASH_KEY, true),
            hideAppPreviewInRecents = preferences.getBoolean(HIDE_APP_PREVIEW_IN_RECENTS_KEY, false),
            matchLauncherIconToTheme = preferences.getBoolean(MATCH_LAUNCHER_ICON_TO_THEME_KEY, false),
            albumTileShape = enumPreference(ALBUM_TILE_SHAPE_KEY, GalleryTileShape.Original),
            mediaTileShape = enumPreference(MEDIA_TILE_SHAPE_KEY, GalleryTileShape.Original),
            showViewerFilmstrip = preferences.getBoolean(VIEWER_FILMSTRIP_KEY, true),
            showVideoDurations = preferences.getBoolean(VIDEO_DURATIONS_KEY, true),
            showFavoritesAlbum = preferences.getBoolean(FAVORITES_ALBUM_KEY, true),
            launchDestination = when (preferences.getString(LAUNCH_DESTINATION_KEY, null)) {
                "photos" -> GalleryLaunchDestination.Photos
                "album" -> preferences.getString(LAUNCH_ALBUM_KEY, null)
                    ?.takeIf(String::isNotBlank)?.let { GalleryLaunchDestination.Album(it) }
                    ?: GalleryLaunchDestination.Albums
                else -> GalleryLaunchDestination.Albums
            }
        )
    }

    fun save(settings: GallerySettings): GallerySettings {
        val destination = settings.launchDestination
        preferences.edit()
            .putString(THEME_MODE_KEY, settings.themeMode.name)
            .putString(PALETTE_KEY, settings.palette.name)
            .putString(REFRESH_STYLE_KEY, settings.refreshStyle.name)
            .putString(GRID_DENSITY_KEY, settings.gridDensity.name)
            .putString(FOLDER_TRANSITION_STYLE_KEY, settings.folderTransitionStyle.name)
            .putString(VIEWER_TRANSITION_STYLE_KEY, settings.viewerTransitionStyle.name)
            .putBoolean(AUTOPLAY_VIDEOS_KEY, settings.autoplayVideos)
            .putBoolean(START_VIDEOS_MUTED_KEY, settings.startVideosMuted)
            .putBoolean(PERFORMANCE_MODE_KEY, settings.performanceMode)
            .putBoolean(CLASSIC_ALBUM_ANIMATION_KEY, settings.useClassicAlbumAnimation)
            .putBoolean(BACKGROUND_UNIFIED_SCAN_KEY, settings.backgroundUnifiedScan)
            .putString(ALBUM_LAYOUT_MODE_KEY, settings.albumLayoutMode.name)
            .putBoolean(SHOW_LAUNCH_INTRO_KEY, settings.showLaunchIntro)
            .putBoolean(LOOP_VIDEOS_KEY, settings.loopVideos)
            .putBoolean(KEEP_SCREEN_ON_IN_VIEWER_KEY, settings.keepScreenOnInViewer)
            .putBoolean(VIEWER_MAX_BRIGHTNESS_KEY, settings.viewerMaxBrightness)
            .putBoolean(CONFIRM_BEFORE_TRASH_KEY, settings.confirmBeforeTrash)
            .putBoolean(HIDE_APP_PREVIEW_IN_RECENTS_KEY, settings.hideAppPreviewInRecents)
            .putBoolean(MATCH_LAUNCHER_ICON_TO_THEME_KEY, settings.matchLauncherIconToTheme)
            .putString(LAUNCH_DESTINATION_KEY, when (destination) {
                GalleryLaunchDestination.Photos -> "photos"
                GalleryLaunchDestination.Albums -> "albums"
                is GalleryLaunchDestination.Album -> "album"
            })
            .putString(LAUNCH_ALBUM_KEY, (destination as? GalleryLaunchDestination.Album)?.id)
            .putString(ALBUM_TILE_SHAPE_KEY, settings.albumTileShape.name)
            .putString(MEDIA_TILE_SHAPE_KEY, settings.mediaTileShape.name)
            .putBoolean(VIEWER_FILMSTRIP_KEY, settings.showViewerFilmstrip)
            .putBoolean(VIDEO_DURATIONS_KEY, settings.showVideoDurations)
            .putBoolean(FAVORITES_ALBUM_KEY, settings.showFavoritesAlbum)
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
        const val REFRESH_STYLE_KEY = "refresh_style"
        const val GRID_DENSITY_KEY = "grid_density"
        const val FOLDER_TRANSITION_STYLE_KEY = "folder_transition_style"
        const val VIEWER_TRANSITION_STYLE_KEY = "viewer_transition_style"
        const val AUTOPLAY_VIDEOS_KEY = "autoplay_videos"
        const val START_VIDEOS_MUTED_KEY = "start_videos_muted"
        const val PERFORMANCE_MODE_KEY = "performance_mode"
        const val CLASSIC_ALBUM_ANIMATION_KEY = "classic_album_animation"
        const val BACKGROUND_UNIFIED_SCAN_KEY = "background_unified_scan"
        const val ALBUM_LAYOUT_MODE_KEY = "album_layout_mode"
        const val SHOW_LAUNCH_INTRO_KEY = "show_launch_intro"
        const val LOOP_VIDEOS_KEY = "loop_videos"
        const val KEEP_SCREEN_ON_IN_VIEWER_KEY = "keep_screen_on_in_viewer"
        const val VIEWER_MAX_BRIGHTNESS_KEY = "viewer_max_brightness"
        const val CONFIRM_BEFORE_TRASH_KEY = "confirm_before_trash"
        const val HIDE_APP_PREVIEW_IN_RECENTS_KEY = "hide_app_preview_in_recents"
        const val MATCH_LAUNCHER_ICON_TO_THEME_KEY = "match_launcher_icon_to_theme"
        const val LAUNCH_DESTINATION_KEY = "launch_destination"
        const val LAUNCH_ALBUM_KEY = "launch_album"
        const val ALBUM_TILE_SHAPE_KEY = "album_tile_shape"
        const val MEDIA_TILE_SHAPE_KEY = "media_tile_shape"
        const val VIEWER_FILMSTRIP_KEY = "show_viewer_filmstrip"
        const val VIDEO_DURATIONS_KEY = "show_video_durations"
        const val FAVORITES_ALBUM_KEY = "show_favorites_album"
    }
}
