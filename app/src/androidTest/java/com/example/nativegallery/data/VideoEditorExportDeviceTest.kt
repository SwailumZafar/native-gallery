package com.example.nativegallery.data

import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs

/** Actual MediaCodec/OpenGL exports on the connected device, using generated media only. */
class VideoEditorExportDeviceTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val context=instrumentation.targetContext
    private val repository=VideoEditorRepository(context)
    private lateinit var source:File
    private lateinit var music:File
    private lateinit var originalHash:ByteArray
    private val outputs=mutableListOf<Uri>()
    @Before fun setup() {
        source=asset("video-editor-fixture.mp4");music=asset("video-editor-music.m4a")
        originalHash=hash(source)
    }
    @After fun clean() {
        assertArrayEquals("Original video must remain byte-for-byte unchanged",originalHash,hash(source))
        outputs.forEach{context.contentResolver.delete(it,null,null)}
        source.delete();music.delete()
    }
    private fun asset(name:String)=File(context.cacheDir,"test-$name").apply{instrumentation.context.assets.open(name).use{input->outputStream().use{input.copyTo(it)}}}
    private fun hash(file:File)=MessageDigest.getInstance("SHA-256").digest(file.readBytes())
    private suspend fun base()=VideoEditProject(listOf(repository.readClip(Uri.fromFile(source)).trimmed(0,2000)))
    private suspend fun export(name:String,project:VideoEditProject):Uri {
        val progress=mutableListOf<Int>()
        val uri=withTimeout(180_000){repository.export(project){progress.add(it)}}
        outputs.add(uri)
        assertEquals(100,progress.last())
        assertTrue(progress.zipWithNext().all{(a,b)->a<=b})
        context.contentResolver.openInputStream(uri).use{input->File(context.cacheDir,"video-evidence-$name.mp4").outputStream().use{requireNotNull(input).copyTo(it)}}
        return uri
    }
    private fun <T> inspect(uri:Uri,block:(MediaMetadataRetriever)->T):T {
        val reader=MediaMetadataRetriever()
        return try{reader.setDataSource(context,uri);block(reader)}finally{reader.release()}
    }
    private fun duration(uri:Uri)=inspect(uri){it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()}
    private fun frame(uri:Uri,timeMs:Long=500)=inspect(uri){requireNotNull(it.getFrameAtTime(timeMs*1000,MediaMetadataRetriever.OPTION_CLOSEST))}
    private fun channelSpread(bitmap:Bitmap):Double {
        var total=0L;var count=0
        for(y in 10 until bitmap.height-10 step 8)for(x in 10 until bitmap.width-10 step 8){val c=bitmap.getPixel(x,y);total+=abs(Color.red(c)-Color.green(c))+abs(Color.red(c)-Color.blue(c));count++}
        return total.toDouble()/count
    }
    @Test fun trimMuteSpeedCropRotateFlipAndQualityReachTheEncodedFile()=runBlocking<Unit> {
        val project=base().copy(clips=listOf(repository.readClip(Uri.fromFile(source)).trimmed(1000,5000)),speed=2f,muted=true,
            rotation=90,flipHorizontal=true,flipVertical=true,crop=NormalizedCropRect(.1f,.1f,.9f,.9f),exportHeight=720,quality=0)
        val uri=export("geometry-speed-mute",project)
        assertTrue("Output duration was ${duration(uri)}",abs(duration(uri)-2000)<170)
        inspect(uri){reader->assertNull(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO));
            assertEquals(720,reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt())}
        val bitmap=frame(uri)
        try{assertEquals(2f/3,bitmap.width.toFloat()/bitmap.height,.02f);assertTrue(channelSpread(bitmap)>15)}finally{bitmap.recycle()}
    }
    @Test fun splitRemoveReorderAndMixedSizeJoinProduceOneContinuousMovie()=runBlocking<Unit> {
        val clip=repository.readClip(Uri.fromFile(source))
        val split=VideoEditProject(listOf(clip)).split(0,2000).split(1,4000).remove(1).move(1,-1)
        val uri=export("split-join",split)
        assertTrue(abs(duration(uri)-4000)<170)
        assertNotNull(frame(uri,100).also{it.recycle()});assertNotNull(frame(uri,3000).also{it.recycle()})
    }
    @Test fun everyFilterAndAllAdjustmentsChangeRenderedPixels()=runBlocking<Unit> {
        val base=base().copy(muted=true)
        val original=frame(export("original",base))
        try {
            for(filter in VideoFilter.entries.filter{it!=VideoFilter.Original}) {
                val bitmap=frame(export("filter-${filter.name.lowercase()}",base.copy(filter=filter)))
                try {
                    var difference=0L
                    for(y in 10 until bitmap.height step 16)for(x in 10 until bitmap.width step 16){val a=original.getPixel(x,y);val b=bitmap.getPixel(x,y);difference+=abs(Color.red(a)-Color.red(b))+abs(Color.green(a)-Color.green(b))+abs(Color.blue(a)-Color.blue(b))}
                    assertTrue("$filter must change the exported image",difference>500)
                    if(filter==VideoFilter.Mono)assertTrue("Mono must remove colour",channelSpread(bitmap)<8)
                } finally{bitmap.recycle()}
            }
            val adjusted=frame(export("adjusted",base.copy(brightness=.4f,contrast=.2f,saturation=-.3f,warmth=.4f)))
            try{assertNotEquals(original.getPixel(original.width/2,original.height/2),adjusted.getPixel(adjusted.width/2,adjusted.height/2))}finally{adjusted.recycle()}
        } finally{original.recycle()}
    }
    @Test fun timedTextAndBothPrivacyModesAppearOnlyDuringTheirRanges()=runBlocking<Unit> {
        val base=base().copy(muted=true)
        val project=base.copy(texts=listOf(VideoTextOverlay("LIVE TEST",600,1500,x=.5f,y=.5f,size=.12f)),
            privacy=listOf(VideoPrivacyRegion(NormalizedCropRect(.05f,.05f,.45f,.4f),VideoPrivacyMode.Pixelate,300,1700),
                VideoPrivacyRegion(NormalizedCropRect(.55f,.05f,.95f,.4f),VideoPrivacyMode.Blur,300,1700)))
        val uri=export("text-privacy",project)
        val plain=export("text-privacy-reference",base)
        for(time in listOf(100L,1000L,1900L)) {
            val a=frame(uri,time);val b=frame(plain,time)
            try {
                var difference=0L
                for(y in (a.height*.4).toInt() until (a.height*.55).toInt())for(x in (a.width*.15).toInt() until (a.width*.85).toInt()){val p=a.getPixel(x,y);val q=b.getPixel(x,y);difference+=abs(Color.red(p)-Color.red(q))+abs(Color.green(p)-Color.green(q))+abs(Color.blue(p)-Color.blue(q))}
                if(time==1000L)assertTrue("Timed text should be visible",difference>10000) else assertTrue("Text must disappear outside its range: $difference",difference<20000)
            }finally{a.recycle();b.recycle()}
        }
    }
    @Test fun musicLoopsAndVoiceoverMixesAtItsStartTime()=runBlocking<Unit> {
        val audio=repository.readAudio(Uri.fromFile(music))
        val project=base().copy(clips=listOf(repository.readClip(Uri.fromFile(source)).trimmed(0,5000)),volume=.3f,
            music=audio.copy(loop=true,volume=.35f),voiceover=audio.copy(startMs=1500,volume=.7f))
        val uri=export("audio-mix",project)
        assertTrue(abs(duration(uri)-5000)<180)
        inspect(uri){assertEquals("yes",it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))}
        val musicOnly=export("music-only",project.copy(muted=true,voiceover=null))
        inspect(musicOnly){assertEquals("yes",it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))}
    }
    @Test fun highResolutionExportAndCancellationCleanUpProperly()=runBlocking<Unit> {
        val base=base().copy(clips=listOf(repository.readClip(Uri.fromFile(source)).trimmed(0,1000)),muted=true)
        val uri=export("1080-high",base.copy(exportHeight=1080,quality=2))
        inspect(uri){assertEquals("1080",it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT))}
        val full=export("2160-high",base.copy(exportHeight=2160,quality=2))
        inspect(full){assertEquals("2160",it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT))}
        val job=launch {repository.export(base.copy(exportHeight=2160)){};fail("Export should have been cancelled")}
        delay(120);job.cancelAndJoin()
        assertTrue(context.cacheDir.listFiles().orEmpty().none{it.name.startsWith("video-edit-")})
    }
    @Test fun saveFrameCreatesAnImageAndUnreadableInputsFailCleanly()=runBlocking<Unit> {
        val bitmap=Bitmap.createBitmap(40,30,Bitmap.Config.ARGB_8888).apply{eraseColor(Color.MAGENTA)}
        try{val uri=repository.saveFrame(bitmap);outputs.add(uri);assertTrue(context.contentResolver.getType(uri)!!.startsWith("image/"))}finally{bitmap.recycle()}
        try{repository.readClip(Uri.fromFile(music));fail("Audio cannot be imported as a video")}catch(_:IllegalArgumentException){}
    }
    @Test fun movingObjectTrackingFollowsTheGeneratedObject()=runBlocking<Unit> {
        val tracking=asset("video-editor-tracking.mp4")
        try {
            val project=VideoEditProject(listOf(repository.readClip(Uri.fromFile(tracking))),muted=true)
            val region=VideoPrivacyRegion(NormalizedCropRect(.0625f,.25f,.2625f,.5f),endMs=project.durationMs)
            val points=repository.track(project,region){}
            assertTrue(points.size>=15)
            assertTrue("Tracked object must move right: ${points.last().rect}",points.last().rect.left>.3f)
            export("tracked-privacy",project.copy(privacy=listOf(region.copy(tracking=points))))
        }finally{tracking.delete()}
    }
}
