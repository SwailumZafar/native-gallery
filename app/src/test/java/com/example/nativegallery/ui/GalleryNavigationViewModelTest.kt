package com.example.nativegallery.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import androidx.lifecycle.SavedStateHandle
import com.example.nativegallery.data.GalleryLaunchDestination

class GalleryNavigationViewModelTest {
    @Test fun freshLaunchCanOpenEitherTabOrGoDirectlyToAnAlbum() {
        val destinations = listOf(
            GalleryLaunchDestination.Photos to GalleryLocation(GalleryDestination.Main, GalleryTab.Photos, null),
            GalleryLaunchDestination.Albums to GalleryLocation(GalleryDestination.Main, GalleryTab.Albums, null),
            GalleryLaunchDestination.Album("camera") to GalleryLocation(GalleryDestination.AlbumDetail, GalleryTab.Albums, "camera")
        )
        destinations.forEach { (preference, expected) ->
            val navigation = GalleryNavigationViewModel(fallbackLocation = preference.toGalleryLocation())
            assertEquals(expected, navigation.uiState.value.location())
        }
    }

    @Test fun backPersistsImmediatelyAndOnlyTheMatchingAlbumStaysMountedUntilLanding() {
        val vm = GalleryNavigationViewModel()
        vm.openAlbumDetail("camera")
        val page = vm.uiState.value
        vm.closeAlbumDetail()
        val grid = vm.uiState.value
        assertEquals(GalleryDestination.Main, grid.destination)
        assertEquals(page, grid.duringAlbumReturn("camera"))
        assertEquals(grid, grid.duringAlbumReturn("other"))
        assertEquals(grid, grid.duringAlbumReturn(null))
        val locked = grid.copy(destination = GalleryDestination.LockedMedia)
        assertEquals(locked, locked.duringAlbumReturn("camera"))
        vm.finishAlbumReturn("camera")
        val landed = vm.uiState.value
        assertEquals(landed, landed.duringAlbumReturn("camera"))
        assertNull(landed.selectedAlbumId)
    }

    @Test fun staleLandingDoesNotClearAnotherAlbumOrAReopenedPage() {
        val vm = GalleryNavigationViewModel()
        vm.openAlbumDetail("camera")
        vm.closeAlbumDetail()
        vm.selectAlbumForOpening("videos")
        vm.finishAlbumReturn("camera")
        assertEquals("videos", vm.uiState.value.selectedAlbumId)
        vm.openAlbumDetail("camera")
        vm.finishAlbumReturn("camera")
        assertEquals(GalleryDestination.AlbumDetail, vm.uiState.value.destination)
        assertEquals("camera", vm.uiState.value.selectedAlbumId)
    }

    @Test fun returningTwiceOnlyPersistsOneClear() {
        val writes = mutableListOf<GalleryLocation>()
        val vm = GalleryNavigationViewModel(persistLocation = { writes += it })
        vm.openAlbumDetail("camera")
        vm.closeAlbumDetail()
        writes.clear()
        repeat(2) { vm.finishAlbumReturn("camera") }
        assertEquals(listOf(GalleryLocation(GalleryDestination.Main, GalleryTab.Albums, null)), writes)
    }

    @Test fun timedOutCoverRestoresTappedAlbumAndDoesNotWriteTwice() {
        val writes = mutableListOf<GalleryLocation>()
        val navigation = GalleryNavigationViewModel(persistLocation = { writes += it })
        navigation.recoverAlbumTransition("camera", opening = true)
        navigation.recoverAlbumTransition("camera", opening = true)
        assertEquals(listOf(GalleryLocation(GalleryDestination.AlbumDetail, GalleryTab.Albums, "camera")), writes)
        navigation.recoverAlbumTransition("camera", opening = false)
        assertEquals(GalleryNavigationUiState(selectedTab = GalleryTab.Albums), navigation.uiState.value)
    }

    @Test fun staleAlbumTimeoutCannotReplacePrivateDestination() {
        val navigation = GalleryNavigationViewModel()
        navigation.openOverlay(GalleryDestination.LockedMedia)
        navigation.recoverAlbumTransition("camera", opening = true)
        navigation.recoverAlbumTransition("camera", opening = false)
        assertEquals(GalleryDestination.LockedMedia, navigation.uiState.value.destination)
    }

    @Test fun albumHandoffPersistsOnlyTheFinalLocation() {
        val writes = mutableListOf<GalleryLocation>()
        val navigation = GalleryNavigationViewModel(persistLocation = { writes += it })
        navigation.openAlbumDetail("camera")
        val expected = GalleryLocation(GalleryDestination.AlbumDetail, GalleryTab.Albums, "camera")
        assertEquals(listOf(expected), writes)
        assertEquals(expected, navigation.uiState.value.location())
    }
    @Test fun oldTaskBundleCannotOverwriteTheLatestBrowsingPage() {
        val oldState = SavedStateHandle()
        GalleryNavigationViewModel(oldState).openTab(GalleryTab.Photos)
        val latest = GalleryLocation(GalleryDestination.AlbumDetail, GalleryTab.Albums, "camera")
        val restored = GalleryNavigationViewModel(oldState, fallbackLocation = latest)
        assertEquals(latest, restored.uiState.value.location())
    }
    @Test fun absentActivityBundleRestoresTheLastAlbum() {
        var persisted: GalleryLocation? = null
        val original = GalleryNavigationViewModel(persistLocation = { persisted = it })
        original.openTab(GalleryTab.Albums)
        original.selectAlbumForOpening("camera")
        original.showAlbumDetail()
        val recreated = GalleryNavigationViewModel(fallbackLocation = persisted)
        assertEquals(GalleryDestination.AlbumDetail, recreated.uiState.value.destination)
        assertEquals(GalleryTab.Albums, recreated.uiState.value.selectedTab)
        assertEquals("camera", recreated.uiState.value.selectedAlbumId)
    }

    @Test fun closingAnAlbumRetainsAlbumsWhenTheTaskIsRelaunched() {
        var persisted: GalleryLocation? = null
        val original = GalleryNavigationViewModel(persistLocation = { persisted = it })
        original.selectAlbumForOpening("camera")
        original.showAlbumDetail()
        original.closeAlbumDetail()
        val recreated = GalleryNavigationViewModel(fallbackLocation = persisted)
        assertEquals(GalleryDestination.Main, recreated.uiState.value.destination)
        assertEquals(GalleryTab.Albums, recreated.uiState.value.selectedTab)
    }
    @Test
    fun processRecreationRestoresAlbumAndOverlayReturnLocation() {
        val savedState = SavedStateHandle()
        val original = GalleryNavigationViewModel(savedState)
        original.openTab(GalleryTab.Albums)
        original.selectAlbumForOpening("camera")
        original.showAlbumDetail()
        original.openOverlay(GalleryDestination.RecentlyDeleted)

        val recreated = GalleryNavigationViewModel(copySavedState(savedState))
        assertEquals(GalleryDestination.RecentlyDeleted, recreated.uiState.value.destination)
        assertEquals(GalleryTab.Albums, recreated.uiState.value.selectedTab)
        recreated.returnFromOverlay(GalleryTab.Albums)
        assertEquals(GalleryDestination.AlbumDetail, recreated.uiState.value.destination)
        assertEquals("camera", recreated.uiState.value.selectedAlbumId)
    }

    @Test
    fun processRecreationKeepsMenuInsteadOfResettingToPhotos() {
        val savedState = SavedStateHandle()
        GalleryNavigationViewModel(savedState).openTab(GalleryTab.Menu)
        val recreated = GalleryNavigationViewModel(copySavedState(savedState))
        assertEquals(GalleryTab.Menu, recreated.uiState.value.selectedTab)
    }

    @Test
    fun processRecreationOfEditorReturnsToSourceAlbum() {
        val savedState = SavedStateHandle()
        val original = GalleryNavigationViewModel(savedState)
        original.selectAlbumForOpening("camera")
        original.showAlbumDetail()
        original.openEditor()
        val recreated = GalleryNavigationViewModel(copySavedState(savedState))
        assertEquals(GalleryDestination.AlbumDetail, recreated.uiState.value.destination)
        assertEquals("camera", recreated.uiState.value.selectedAlbumId)
    }

    private fun copySavedState(handle: SavedStateHandle) = SavedStateHandle(
        handle.keys().associateWith { handle.get<Any?>(it) }
    )

    @Test
    fun albumNavigationKeepsAlbumIdentityThroughClose() {
        val viewModel = GalleryNavigationViewModel()

        viewModel.openTab(GalleryTab.Albums)
        viewModel.selectAlbumForOpening("camera")
        viewModel.showAlbumDetail()

        assertEquals(GalleryDestination.AlbumDetail, viewModel.uiState.value.destination)
        assertEquals("camera", viewModel.uiState.value.selectedAlbumId)

        viewModel.closeAlbumDetail()

        assertEquals(GalleryDestination.Main, viewModel.uiState.value.destination)
        assertEquals(GalleryTab.Albums, viewModel.uiState.value.selectedTab)
        assertEquals("camera", viewModel.uiState.value.selectedAlbumId)
    }

    @Test
    fun overlayReturnsToExactAlbumLocation() {
        val viewModel = GalleryNavigationViewModel()
        viewModel.openTab(GalleryTab.Albums)
        viewModel.selectAlbumForOpening("screenshots")
        viewModel.showAlbumDetail()

        viewModel.openOverlay(GalleryDestination.RecentlyDeleted)
        viewModel.returnFromOverlay(GalleryTab.Albums)

        assertEquals(GalleryDestination.AlbumDetail, viewModel.uiState.value.destination)
        assertEquals(GalleryTab.Albums, viewModel.uiState.value.selectedTab)
        assertEquals("screenshots", viewModel.uiState.value.selectedAlbumId)
    }

    @Test
    fun overlayDestinationTabDoesNotChangeReturnLocation() {
        val viewModel = GalleryNavigationViewModel()

        viewModel.openOverlay(
            destination = GalleryDestination.LockedMedia,
            destinationTab = GalleryTab.Albums
        )
        viewModel.returnFromOverlay(GalleryTab.Albums)

        assertEquals(GalleryDestination.Main, viewModel.uiState.value.destination)
        assertEquals(GalleryTab.Photos, viewModel.uiState.value.selectedTab)
        assertNull(viewModel.uiState.value.selectedAlbumId)
    }

    @Test
    fun settledPagerPageKeepsNavigationSelectionInSync() {
        val viewModel = GalleryNavigationViewModel()
        viewModel.openTab(GalleryTab.Albums)

        viewModel.syncPagerTab(GalleryTab.Photos)

        assertEquals(GalleryDestination.Main, viewModel.uiState.value.destination)
        assertEquals(GalleryTab.Photos, viewModel.uiState.value.selectedTab)
    }

    @Test
    fun editorReturnsToItsLaunchingLocation() {
        val viewModel = GalleryNavigationViewModel()
        viewModel.openTab(GalleryTab.Albums)
        viewModel.selectAlbumForOpening("camera")
        viewModel.showAlbumDetail()

        viewModel.openEditor()
        viewModel.closeEditor()

        assertEquals(GalleryDestination.AlbumDetail, viewModel.uiState.value.destination)
        assertEquals("camera", viewModel.uiState.value.selectedAlbumId)
    }
}
