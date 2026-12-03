package com.example.nativegallery.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Shared fine-control slider: a thin track, circular handle and restrained value ticks. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryValueSlider(value:Float,onValueChange:(Float)->Unit,modifier:Modifier=Modifier,
    valueRange:ClosedFloatingPointRange<Float> = 0f..1f,onValueChangeFinished:()->Unit={},enabled:Boolean=true,
    hapticValue:((Float)->Int)?=null,interactionSource:MutableInteractionSource?=null) {
    val defaultInteraction=remember {MutableInteractionSource()}
    val interaction=interactionSource ?: defaultInteraction
    val dragged by interaction.collectIsDraggedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if(dragged || pressed) 1.12f else 1f,spring(dampingRatio=.9f,stiffness=600f),label="slider-handle")
    val haptics=LocalHapticFeedback.current
    val quantize:(Float)->Int = hapticValue ?: {((it-valueRange.start)/(valueRange.endInclusive-valueRange.start)*100f).roundToInt()}
    var lastBucket by remember(valueRange) {mutableIntStateOf(quantize(value))}
    var lastTick by remember {mutableLongStateOf(-100L)}
    LaunchedEffect(value,dragged,pressed,valueRange) {if(!dragged && !pressed) lastBucket=quantize(value)}
    val active=MaterialTheme.colorScheme.primary.copy(alpha=if(enabled) 1f else .38f)
    val inactive=MaterialTheme.colorScheme.onSurface.copy(alpha=if(enabled) .16f else .08f)
    val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
    Slider(value,onValueChange={next ->
        val bucket=quantize(next)
        val now=SystemClock.uptimeMillis()
        if(bucket!=lastBucket && now-lastTick>=40L) {haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove);lastTick=now}
        lastBucket=bucket
        onValueChange(next)
    },modifier=modifier.heightIn(min=40.dp),enabled=enabled,valueRange=valueRange,
        onValueChangeFinished=onValueChangeFinished,interactionSource=interaction,
        thumb={
            Box(Modifier.size(22.dp),contentAlignment=androidx.compose.ui.Alignment.Center) {
                Surface(Modifier.size(18.dp).graphicsLayer {scaleX=scale;scaleY=scale},shape=CircleShape,
                    color=MaterialTheme.colorScheme.surfaceContainerLowest,border=BorderStroke(1.5.dp,active),shadowElevation=2.dp) {}
            }
        },track={
            Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                val span=(valueRange.endInclusive-valueRange.start).coerceAtLeast(.0001f)
                fun x(v:Float):Float {val fraction=((v-valueRange.start)/span).coerceIn(0f,1f);return size.width*if(rtl) 1f-fraction else fraction}
                val y=size.height/2f
                drawLine(inactive,Offset(0f,y),Offset(size.width,y),3.dp.toPx(),StrokeCap.Round)
                val origin=if(valueRange.start<0f && valueRange.endInclusive>0f) 0f else valueRange.start
                drawLine(active,Offset(x(origin),y),Offset(x(value),y),3.dp.toPx(),StrokeCap.Round)
                if(origin==0f && valueRange.start<0f) drawLine(inactive,Offset(x(0f),y-4.dp.toPx()),Offset(x(0f),y+4.dp.toPx()),1.dp.toPx())
            }
        })
}
