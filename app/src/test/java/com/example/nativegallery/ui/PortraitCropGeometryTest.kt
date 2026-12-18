package com.example.nativegallery.ui

import com.example.nativegallery.data.NormalizedCropRect
import org.junit.Assert.*
import org.junit.Test

class PortraitCropGeometryTest {
    @Test fun everyCornerKeepsTheOppositeAnchorAndPassportProportions() {
        val crop=NormalizedCropRect(.2f,.1f,.8f,.9f)
        for(right in listOf(false,true)) for(bottom in listOf(false,true)) {
            val result=resizePortraitCrop(crop,right,bottom,if(right) -.12f else .12f,0f,.75f)
            assertEquals(.75f,(result.right-result.left)/(result.bottom-result.top),.0001f)
            assertEquals(if(right) crop.left else crop.right,if(right) result.left else result.right,.0001f)
            assertEquals(if(bottom) crop.top else crop.bottom,if(bottom) result.top else result.bottom,.0001f)
        }
    }
    @Test fun largeDragsStayInsideThePhotoWithoutChangingAspectOrCollapsing() {
        val crop=NormalizedCropRect(.2f,.1f,.8f,.9f)
        for(delta in listOf(-20f,20f)) {
            val result=resizePortraitCrop(crop,true,true,delta,delta,.75f)
            assertTrue(result.left>=0f && result.top>=0f && result.right<=1f && result.bottom<=1f)
            assertTrue(result.right-result.left>=.0799f && result.bottom-result.top>=.0799f)
            assertEquals(.75f,(result.right-result.left)/(result.bottom-result.top),.0001f)
        }
    }
}
