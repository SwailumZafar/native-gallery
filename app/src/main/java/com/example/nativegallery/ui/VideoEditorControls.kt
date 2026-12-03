package com.example.nativegallery.ui

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import com.example.nativegallery.data.*
import kotlin.math.*

@Composable
internal fun VideoToolButton(title:String,icon:ImageVector,selected:Boolean,enabled:Boolean,onClick:()->Unit) {
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val tint by animateColorAsState(if(selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,tween(160),label="video-tool-tint")
    val scale by animateFloatAsState(if(pressed).92f else if(selected)1.06f else 1f,spring(stiffness=600f),label="video-tool-scale")
    Column(Modifier.width(60.dp).height(58.dp).clip(RoundedCornerShape(8.dp)).clickable(interactionSource=interaction,indication=LocalIndication.current,enabled=enabled,onClick=onClick)
        .semantics{this.selected=selected;role=Role.Tab},horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
        Icon(icon,null,Modifier.size(21.dp).graphicsLayer{scaleX=scale;scaleY=scale},tint=tint.copy(alpha=if(enabled)1f else .4f))
        Spacer(Modifier.height(5.dp))
        Text(title,fontSize=10.sp,lineHeight=12.sp,fontWeight=if(selected)FontWeight.SemiBold else FontWeight.Normal,color=tint)
        Spacer(Modifier.height(4.dp))
        Box(Modifier.width(14.dp).height(2.dp).background(if(selected)tint else Color.Transparent,RoundedCornerShape(1.dp)))
    }
}

@Composable
internal fun VideoChoice(selected:Boolean,onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,
    label:@Composable ()->Unit,leadingIcon:(@Composable ()->Unit)?=null) {
    val background by animateColorAsState(if(selected)MaterialTheme.colorScheme.onSurface.copy(alpha=.10f) else Color.Transparent,tween(170),label="video-choice")
    val tint=if(selected)MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier.heightIn(min=34.dp).clip(RoundedCornerShape(7.dp)).background(background).clickable(enabled=enabled,onClick=onClick)
        .padding(horizontal=10.dp,vertical=6.dp).semantics{this.selected=selected;role=Role.RadioButton},
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        CompositionLocalProvider(LocalContentColor provides tint){ProvideTextStyle(MaterialTheme.typography.labelSmall.copy(fontSize=11.sp)){leadingIcon?.invoke();label()}}
    }
}

@Composable
internal fun VideoAction(onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,content:@Composable RowScope.()->Unit) {
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed).95f else 1f,spring(stiffness=700f),label="video-action-press")
    TextButton(onClick=onClick,enabled=enabled,interactionSource=interaction,modifier=modifier.heightIn(min=34.dp).graphicsLayer{scaleX=scale;scaleY=scale},contentPadding=PaddingValues(horizontal=9.dp,vertical=4.dp),shape=RoundedCornerShape(7.dp)) {
        ProvideTextStyle(MaterialTheme.typography.labelSmall.copy(fontSize=11.sp)){content()}
    }
}

/** A single filmstrip: project scrubbing normally, precise source handles while trimming. */
@Composable
internal fun VideoEditorTimeline(project:VideoEditProject,index:Int,position:Long,images:Map<String,List<Bitmap>>,trimming:Boolean,
    enabled:Boolean,onSeek:(Long)->Unit,onSelect:(Int)->Unit,onTrim:(Long,Long)->Unit,onFinish:()->Unit) {
    val currentProject by rememberUpdatedState(project)
    val currentClip by rememberUpdatedState(project.clips[index])
    val seek by rememberUpdatedState(onSeek)
    val trim by rememberUpdatedState(onTrim)
    val select by rememberUpdatedState(onSelect)
    val finish by rememberUpdatedState(onFinish)
    val clip=project.clips[index]
    var dragging by remember{mutableStateOf(false)}
    val drawnPosition by animateFloatAsState(position.toFloat(),if(dragging)snap()else tween(60,easing=LinearEasing),label="video-playhead-motion")
    val drawnStart by animateFloatAsState(clip.startMs.toFloat(),if(dragging)snap()else tween(200,easing=FastOutSlowInEasing),label="video-trim-start")
    val drawnEnd by animateFloatAsState(clip.endMs.toFloat(),if(dragging)snap()else tween(200,easing=FastOutSlowInEasing),label="video-trim-end")
    val accent=MaterialTheme.colorScheme.primary
    val outline=MaterialTheme.colorScheme.outlineVariant
    val imageAlpha=project.clips.map{it.uri}.distinct().map{uri->key(uri){
        uri to animateFloatAsState(if(images[uri].isNullOrEmpty())0f else 1f,tween(220),label="video-filmstrip-load").value
    }}.toMap()
    Canvas(Modifier.fillMaxWidth().height(62.dp).semantics {
        contentDescription="Video playhead"
        progressBarRangeInfo=ProgressBarRangeInfo(position.toFloat(),0f..project.durationMs.toFloat())
        setProgress { if(enabled){onSeek(it.roundToLong());true}else false }
    }.pointerInput(trimming,if(trimming)index else -1,enabled) {
        if(!enabled)return@pointerInput
        awaitEachGesture {
            dragging=true
            val first=awaitFirstDown()
            val inset=10.dp.toPx();val span=(size.width-2*inset).coerceAtLeast(1f)
            fun fraction(x:Float)=((x-inset)/span).coerceIn(0f,1f)
            val left=inset+span*currentClip.startMs/currentClip.durationMs
            val right=inset+span*currentClip.endMs/currentClip.durationMs
            val handle=if(trimming && abs(first.position.x-left)<20.dp.toPx())-1 else if(trimming && abs(first.position.x-right)<20.dp.toPx())1 else 0
            fun update(x:Float) {
                if(trimming) {
                    val source=(fraction(x)*currentClip.durationMs).roundToLong()
                    when(handle){-1->trim(source.coerceAtMost(currentClip.endMs-100),currentClip.endMs)
                        1->trim(currentClip.startMs,source.coerceAtLeast(currentClip.startMs+100))
                        else->seek(currentProject.clipOffsetMs(index)+((source-currentClip.startMs)/currentProject.speed).roundToLong().coerceIn(0,(currentClip.lengthMs/currentProject.speed).toLong()-1))}
                }else {
                    val time=(fraction(x)*currentProject.durationMs).roundToLong()
                    select(currentProject.clipAt(time).first);seek(time)
                }
            }
            update(first.position.x);first.consume()
            do {
                val event=awaitPointerEvent()
                val change=event.changes.firstOrNull{it.id==first.id}?:break
                if(change.pressed){update(change.position.x);change.consume()}
            }while(event.changes.any{it.pressed})
            dragging=false;finish()
        }
    }) {
        val inset=10.dp.toPx();val span=(size.width-2*inset).coerceAtLeast(1f)
        val top=10.dp.toPx();val height=38.dp.toPx();val bottom=top+height
        fun filmstrip(item:VideoEditClip,left:Float,width:Float,sourceStart:Long,sourceEnd:Long) {
            val frames=images[item.uri].orEmpty().filterNot{it.isRecycled}
            if(frames.isEmpty()){drawRect(outline,Offset(left,top),androidx.compose.ui.geometry.Size(width,height));return}
            val tiles=ceil(width/(height*1.1f)).toInt().coerceAtLeast(1)
            val tileWidth=width/tiles
            clipRect(left,top,left+width,bottom) {
                repeat(tiles){tile->
                    val fraction=(sourceStart+(sourceEnd-sourceStart)*(tile+.5f)/tiles)/item.durationMs
                    val bitmap=frames[(fraction*frames.size).toInt().coerceIn(frames.indices)]
                    val aspect=tileWidth/height
                    val sourceWidth=min(bitmap.width,(bitmap.height*aspect).toInt()).coerceAtLeast(1)
                    val sourceHeight=min(bitmap.height,(bitmap.width/aspect).toInt()).coerceAtLeast(1)
                    drawImage(bitmap.asImageBitmap(),srcOffset=IntOffset((bitmap.width-sourceWidth)/2,(bitmap.height-sourceHeight)/2),srcSize=IntSize(sourceWidth,sourceHeight),
                        dstOffset=IntOffset((left+tile*tileWidth).toInt(),top.toInt()),dstSize=IntSize(ceil(tileWidth).toInt(),height.toInt()),alpha=imageAlpha[item.uri]?:1f)
                }
            }
        }
        if(trimming) {
            filmstrip(clip,inset,span,0,clip.durationMs)
            val left=inset+span*drawnStart/clip.durationMs;val right=inset+span*drawnEnd/clip.durationMs
            drawRect(Color.Black.copy(alpha=.65f),Offset(inset,top),androidx.compose.ui.geometry.Size(left-inset,height))
            drawRect(Color.Black.copy(alpha=.65f),Offset(right,top),androidx.compose.ui.geometry.Size(inset+span-right,height))
            drawRect(accent,Offset(left,top),androidx.compose.ui.geometry.Size(right-left,height),style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            for(x in listOf(left,right)){
                drawRoundRect(accent,Offset(x-5.dp.toPx(),top-2.dp.toPx()),androidx.compose.ui.geometry.Size(10.dp.toPx(),height+4.dp.toPx()),androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
                drawLine(Color.Black.copy(alpha=.7f),Offset(x,top+12.dp.toPx()),Offset(x,bottom-12.dp.toPx()),1.4.dp.toPx())
            }
        }else {
            project.clips.forEachIndexed{i,item->
                val left=inset+span*project.clipOffsetMs(i)/project.durationMs
                val width=span*(item.lengthMs/project.speed)/project.durationMs
                filmstrip(item,left,width.coerceAtLeast(1f),item.startMs,item.endMs)
                if(i==index)drawRect(accent.copy(alpha=.85f),Offset(left,top),androidx.compose.ui.geometry.Size(width,height),style=androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
                if(i>0)drawLine(Color.Black,Offset(left,top),Offset(left,bottom),2.dp.toPx())
            }
        }
        val x=if(trimming){val(_,source)=project.clipAt(drawnPosition.toLong());inset+span*source/clip.durationMs}else inset+span*drawnPosition/project.durationMs
        drawLine(Color.White,Offset(x,top-5.dp.toPx()),Offset(x,bottom+5.dp.toPx()),1.5.dp.toPx())
    }
}

@Composable
internal fun VideoAnimatedDialog(onDismissRequest:()->Unit,content:@Composable ()->Unit) {
    Dialog(onDismissRequest=onDismissRequest){
        val reveal=remember{Animatable(0f)}
        val window=(LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window){window?.setWindowAnimations(android.R.style.Animation_Dialog);window?.setDimAmount(.56f);onDispose{}}
        LaunchedEffect(Unit){reveal.animateTo(1f,tween(210,easing=FastOutSlowInEasing))}
        Box(Modifier.graphicsLayer{alpha=reveal.value;scaleX=.96f+.04f*reveal.value;scaleY=scaleX}){content()}
    }
}

@Composable
internal fun VideoAlertDialog(onDismissRequest:()->Unit,title:@Composable ()->Unit,text:@Composable ()->Unit,
    confirmButton:@Composable ()->Unit,dismissButton:(@Composable ()->Unit)?=null) {
    VideoAnimatedDialog(onDismissRequest){
        Surface(Modifier.widthIn(max=360.dp).fillMaxWidth(),shape=RoundedCornerShape(20.dp),tonalElevation=3.dp){
            Column(Modifier.padding(22.dp),verticalArrangement=Arrangement.spacedBy(18.dp)){
                ProvideTextStyle(MaterialTheme.typography.titleMedium.copy(fontSize=18.sp,fontWeight=FontWeight.SemiBold)){title()}
                ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(fontSize=13.sp,lineHeight=19.sp)){text()}
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically){dismissButton?.invoke();confirmButton()}
            }
        }
    }
}

@Composable
internal fun VideoProgressDialog(tracking:Boolean,percent:Int,onCancel:()->Unit) {
    val progress by animateFloatAsState(percent/100f,tween(180,easing=LinearEasing),label="video-task-progress")
    VideoAnimatedDialog(onDismissRequest={}){
        Surface(Modifier.widthIn(max=340.dp).fillMaxWidth(),shape=RoundedCornerShape(20.dp),tonalElevation=3.dp){
            Column(Modifier.padding(22.dp),verticalArrangement=Arrangement.spacedBy(20.dp)){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.primary.copy(alpha=.10f),RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center){
                        Icon(if(tracking)Icons.Default.CenterFocusStrong else Icons.Default.FileUpload,null,Modifier.size(21.dp),tint=MaterialTheme.colorScheme.primary)
                    }
                    Column(verticalArrangement=Arrangement.spacedBy(3.dp)){
                        Text(if(tracking)"Tracking motion" else "Exporting video",fontSize=16.sp,fontWeight=FontWeight.SemiBold)
                        Text(if(tracking)"Following your selected area" else "Saving an edited copy",fontSize=11.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                        Text(if(tracking)"Analyzing frames" else "Processing video",fontSize=11.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${(progress*100).roundToInt()}%",fontSize=11.sp,fontWeight=FontWeight.Medium)
                    }
                    LinearProgressIndicator(progress={progress},modifier=Modifier.fillMaxWidth().height(3.dp),gapSize=0.dp,drawStopIndicator={})
                }
                Text(if(tracking)"You can review the tracked area before saving." else "Keep Photo Lane open until saving finishes.",fontSize=12.sp,lineHeight=18.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){VideoAction(onClick=onCancel){Text("Cancel")}}
            }
        }
    }
}

@Composable
internal fun VideoRangeControl(label:String,start:Long,end:Long,duration:Long,onFinish:()->Unit,onChange:(Long,Long)->Unit) {
    val latestStart by rememberUpdatedState(start);val latestEnd by rememberUpdatedState(end)
    val latestChange by rememberUpdatedState(onChange)
    val accent=MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(36.dp).semantics{contentDescription=label}.pointerInput(duration){
        awaitEachGesture{
            val first=awaitFirstDown();val inset=10.dp.toPx();val span=(size.width-2*inset).coerceAtLeast(1f)
            val startX=inset+span*latestStart/duration;val endX=inset+span*latestEnd/duration
            val left=abs(first.position.x-startX)<abs(first.position.x-endX)
            fun change(x:Float){val time=(((x-inset)/span).coerceIn(0f,1f)*duration).roundToLong()
                if(left)latestChange(time.coerceAtMost(latestEnd-100).coerceAtLeast(0),latestEnd)
                else latestChange(latestStart,time.coerceAtLeast(latestStart+100).coerceAtMost(duration))}
            change(first.position.x);first.consume()
            do{val event=awaitPointerEvent();val pointer=event.changes.firstOrNull{it.id==first.id}?:break;if(pointer.pressed){change(pointer.position.x);pointer.consume()}}while(event.changes.any{it.pressed})
            onFinish()
        }
    }){
        val inset=10.dp.toPx();val span=size.width-2*inset;val y=size.height/2
        val left=inset+span*start/duration;val right=inset+span*end/duration
        drawLine(accent.copy(alpha=.18f),Offset(inset,y),Offset(size.width-inset,y),2.dp.toPx())
        drawLine(accent,Offset(left,y),Offset(right,y),2.dp.toPx())
        for(x in listOf(left,right))drawCircle(accent,6.dp.toPx(),Offset(x,y))
    }
}
