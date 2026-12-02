package com.example.nativegallery.ui

import android.content.ContentValues
import android.content.ContentUris
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.filters.SdkSuppress
import com.example.nativegallery.data.MediaPermissions
import com.example.nativegallery.data.MediaStoreGalleryRepository
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Uses one app-owned generated photo; existing media and their dates are never changed. */
@SdkSuppress(minSdkVersion=29)
class GalleryArrivalDeviceTest {
    @Test fun aRealNewPhotoUpdatesItsAlbumQuicklyEvenWithAnOldCaptureDate():Unit=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val access=MediaPermissions.currentAccess(context)
        assumeTrue(access.hasAccess && !access.isLimited)
        val model=withContext(Dispatchers.Main) {GalleryMediaViewModel(MediaStoreGalleryRepository(context),access)}
        var uri:Uri?=null
        try {
            withTimeout(20_000) {while(!model.uiState.value.initialSyncComplete) delay(10)}
            val values=ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME,"Gallery_arrival_test_${System.nanoTime()}.png")
                put(MediaStore.Images.Media.MIME_TYPE,"image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/Photo Lane Test Fixtures")
                put(MediaStore.Images.Media.DATE_TAKEN,946684800000L)
                put(MediaStore.Images.Media.IS_PENDING,1)
            }
            uri=context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values)
            assertNotNull(uri)
            val photo=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888).apply {eraseColor(Color.BLUE)}
            try {context.contentResolver.openOutputStream(uri!!).use {checkNotNull(it);assertTrue(photo.compress(Bitmap.CompressFormat.PNG,100,it))}}finally{photo.recycle()}
            context.contentResolver.update(uri!!,ContentValues().apply {put(MediaStore.Images.Media.IS_PENDING,0)},null,null)
            val id="photo-${ContentUris.parseId(uri!!)}"
            val start=SystemClock.elapsedRealtime()
            withContext(Dispatchers.Main) {model.onMediaStoreChanged()}
            withTimeout(2_000) {while(model.uiState.value.snapshot?.mediaItems?.none {it.id==id}!=false) delay(5)}
            val elapsed=SystemClock.elapsedRealtime()-start
            val inserted=model.uiState.value.snapshot!!.mediaItems.first {it.id==id}
            assertTrue(model.uiState.value.snapshot!!.albums.any {it.id==inserted.albumId && it.itemCount>0})
            Log.i("GalleryArrivalCheck","Real old-capture-date addition reached the album in ${elapsed}ms")
        } finally {
            uri?.let {context.contentResolver.delete(it,null,null)}
            withContext(Dispatchers.Main) {model.onMediaStoreChanged()}
            if(uri!=null) {
                val id="photo-${ContentUris.parseId(uri!!)}"
                withTimeoutOrNull(10_000) {while(model.uiState.value.snapshot?.mediaItems?.any {it.id==id}==true) delay(10)}
            }
            withContext(Dispatchers.Main) {model.viewModelScope.cancel()}
        }
    }
}
