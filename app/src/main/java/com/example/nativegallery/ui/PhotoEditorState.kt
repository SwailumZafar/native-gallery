package com.example.nativegallery.ui

import android.graphics.Bitmap
import androidx.compose.runtime.*
import com.example.nativegallery.data.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.*

internal enum class PhotoAdjustment(val label: String, val range: ClosedFloatingPointRange<Float>) {
    Exposure("Exposure",-2f..2f), Brightness("Brightness",-1f..1f), Contrast("Contrast",-1f..1f),
    Highlights("Highlights",-1f..1f), Shadows("Shadows",-1f..1f), Saturation("Saturation",-1f..1f),
    Warmth("Warmth",-1f..1f), Sharpness("Sharpness",0f..1f);
    fun value(a: PhotoAdjustments): Float = when(this) {
        Exposure->a.exposure; Brightness->a.brightness; Contrast->a.contrast; Highlights->a.highlights
        Shadows->a.shadows; Saturation->a.saturation; Warmth->a.warmth; Sharpness->a.sharpness
    }
    fun apply(a: PhotoAdjustments, value: Float): PhotoAdjustments {
        val v=value.coerceIn(range)
        return when(this) {
            Exposure->a.copy(exposure=v); Brightness->a.copy(brightness=v); Contrast->a.copy(contrast=v)
            Highlights->a.copy(highlights=v); Shadows->a.copy(shadows=v); Saturation->a.copy(saturation=v)
            Warmth->a.copy(warmth=v); Sharpness->a.copy(sharpness=v)
        }
    }
}

internal class PhotoEditorState {
    var recipe by mutableStateOf(PhotoEditRecipe()); private set
    private var past by mutableStateOf<List<PhotoEditRecipe>>(emptyList())
    private var future by mutableStateOf<List<PhotoEditRecipe>>(emptyList())
    private var interactionStart: PhotoEditRecipe? = null
    val canUndo get() = past.isNotEmpty() || interactionStart?.let { it != recipe } == true
    val canRedo get() = future.isNotEmpty()
    fun commit(next: PhotoEditRecipe) {
        finishInteraction()
        if(next==recipe) return
        past=(past+recipe).takeLast(80); future=emptyList(); recipe=next
    }
    fun updateInteraction(next: PhotoEditRecipe) {
        if(interactionStart==null) interactionStart=recipe
        recipe=next
    }
    fun finishInteraction() {
        interactionStart?.let { if(it!=recipe) {past=(past+it).takeLast(80);future=emptyList()} }
        interactionStart=null
    }
    fun cancelInteraction() { interactionStart?.let {recipe=it};interactionStart=null }
    fun undo() {
        finishInteraction(); val previous=past.lastOrNull() ?: return
        future=future+recipe;past=past.dropLast(1);recipe=previous
    }
    fun redo() {
        finishInteraction();val next=future.lastOrNull() ?: return
        past=past+recipe;future=future.dropLast(1);recipe=next
    }
}

internal data class EditorPreviewFrame(val bitmap: Bitmap, val recipe: PhotoEditRecipe, val geometry: PhotoEditGeometry, val sequence: Long)

internal class PhotoEditorPreviewSession(val source: Bitmap, model: java.io.File? = null) {
    private val renderer=PhotoEditRenderer(source, model)
    private val mutex=Mutex()
    private val pool=mutableListOf<Bitmap>()
    private var front: Bitmap?=null
    private var previous: Bitmap?=null
    private val displayed=mutableMapOf<Bitmap,Int>()
    private var sequence=0L
    suspend fun setPortraitMask(mask: Bitmap) = mutex.withLock { renderer.portraitMask = mask }
    suspend fun render(recipe: PhotoEditRecipe, checkpoint: ()->Unit): EditorPreviewFrame = mutex.withLock {
        val geometry=PhotoEditGeometry.create(source.width,source.height,recipe)
        val target=synchronized(pool) {
            pool.firstOrNull { it!==front && it!==previous && it !in displayed && it.width==geometry.width && it.height==geometry.height }
                ?: Bitmap.createBitmap(geometry.width,geometry.height,Bitmap.Config.ARGB_8888).also { created ->
                    if(pool.size>=5) pool.firstOrNull { it!==front && it!==previous && it !in displayed }?.let {pool.remove(it);it.recycle()}
                    pool.add(created)
                }
        }
        renderer.render(recipe,target,checkpoint)
        EditorPreviewFrame(target,recipe,geometry,++sequence)
    }
    fun publish(frame: EditorPreviewFrame) = synchronized(pool) {previous=front;front=frame.bitmap}
    fun retain(bitmap:Bitmap) = synchronized(pool) {displayed[bitmap]=(displayed[bitmap] ?: 0)+1}
    fun release(bitmap:Bitmap) = synchronized(pool) {val count=(displayed[bitmap] ?: 1)-1;if(count<=0) displayed.remove(bitmap) else displayed[bitmap]=count}
}

internal fun erasePhotoMarks(strokes: List<PhotoEditStroke>, point: NormalizedEditPoint): List<PhotoEditStroke> = strokes.filterNot { stroke ->
    if(stroke.kind==PhotoMarkupKind.Pen || stroke.kind==PhotoMarkupKind.Arrow) {
        (stroke.points.size==1 && hypot(point.x-stroke.points[0].x,point.y-stroke.points[0].y)<max(.025f,stroke.widthFraction*2f)) || stroke.points.zipWithNext().any { (a,b) ->
            val dx=b.x-a.x;val dy=b.y-a.y
            val t=if(dx*dx+dy*dy<.000001f) 0f else (((point.x-a.x)*dx+(point.y-a.y)*dy)/(dx*dx+dy*dy)).coerceIn(0f,1f)
            hypot(point.x-a.x-t*dx,point.y-a.y-t*dy)<max(.025f,stroke.widthFraction*2f)
        }
    } else {
        val first=stroke.points.firstOrNull(); val last=stroke.points.lastOrNull()
        if(first==null || last==null) false else {
            val textWidth=if(stroke.kind==PhotoMarkupKind.Text) stroke.text.length*stroke.widthFraction*.7f else 0f
            val textHeight=if(stroke.kind==PhotoMarkupKind.Text) stroke.widthFraction*1.5f else 0f
            point.x in min(first.x,last.x)-.02f..max(first.x,last.x)+textWidth+.02f &&
                point.y in min(first.y,last.y)-.02f..max(first.y,last.y)+textHeight+.02f
        }
    }
}
