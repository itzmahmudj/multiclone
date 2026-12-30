package com.multiclone.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import com.multiclone.app.R
import kotlin.math.*

@Composable
fun GalleryCrop(image: Bitmap,vm: MultiViewModel) {
    var zoom by rememberSaveable(image) { mutableFloatStateOf(1f) }
    var x by rememberSaveable(image) { mutableFloatStateOf(0f) }
    var y by rememberSaveable(image) { mutableFloatStateOf(0f) }
    val photo = remember(image) { image.asImageBitmap() }
    val short = min(image.width,image.height).toFloat()
    val width = image.width/short
    val height = image.height/short
    val haptic = LocalHapticFeedback.current
    fun move(dx: Float,dy: Float,factor: Float = 1f,focus: Offset = Offset.Zero) {
        val scale = (zoom * factor).coerceIn(1f,6f)
        val halfX = max(0f,(width * scale - 1f)/2)
        val halfY = max(0f,(height * scale - 1f)/2)
        x = ((x-focus.x)*scale/zoom+focus.x+dx).coerceIn(-halfX,halfX)
        y = ((y-focus.y)*scale/zoom+focus.y+dy).coerceIn(-halfY,halfY)
        zoom = scale
    }
    val line = Cyan
    val help = tr(R.string.crop_help)
    BoxWithConstraints(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(),contentAlignment = Alignment.TopCenter) {
        val edge = minOf(360.dp,maxWidth - 44.dp,maxOf(176.dp,maxHeight * .48f))
        Column(Modifier.widthIn(max = 520.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Title(tr(R.string.crop_title),Modifier.weight(1f),23,4)
                Tool(Glyph.Close,tr(R.string.cancel)) { vm.discardCrop() }
            }
            Note(help)
            Canvas(Modifier.size(edge).panel(24,Slate,relief = Relief.Inset)
                .testTag("crop").semantics { contentDescription = help }.pointerInput(image) {
                    detectTransformGestures { centroid,pan,change,_ ->
                        val side = size.width.coerceAtLeast(1).toFloat()
                        move(pan.x/side,pan.y/side,change,centroid/side-Offset(.5f,.5f))
                    }
                }) {
                val w = width * zoom * size.width
                val h = height * zoom * size.height
                val ox = center.x - w/2 + x*size.width
                val oy = center.y - h/2 + y*size.height
                drawImage(photo,dstOffset = IntOffset(ox.roundToInt(),oy.roundToInt()),
                    dstSize = IntSize(w.roundToInt(),h.roundToInt()),filterQuality = FilterQuality.Medium)
                val r = size.minDimension * .47f
                val mask = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(Offset.Zero,size))
                    addOval(Rect(center,r))
                }
                drawPath(mask,Color(0xa0111318))
                drawCircle(Color.Black.copy(.42f),r,style = Stroke(3.dp.toPx()))
                drawCircle(line,r,style = Stroke(1.5.dp.toPx(),pathEffect =
                    PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(),5.dp.toPx()))))
            }
            Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val label = tr(R.string.zoom)
                Note(label)
                Slider(zoom,{ move(0f,0f,it/zoom) },Modifier.weight(1f).semantics { contentDescription = label },
                    valueRange = 1f..6f,onValueChangeFinished = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) })
                Tech(tr(R.string.percent,(zoom*100).roundToInt()),Cyan,12)
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceEvenly) {
                Tool(Glyph.Left,tr(R.string.crop_left)) { move(-.05f,0f) }
                Tool(Glyph.Right,tr(R.string.crop_up),modifier = Modifier.graphicsLayer { rotationZ = -90f }) { move(0f,-.05f) }
                Tool(Glyph.Right,tr(R.string.crop_down),modifier = Modifier.graphicsLayer { rotationZ = 90f }) { move(0f,.05f) }
                Tool(Glyph.Right,tr(R.string.crop_right)) { move(.05f,0f) }
            }
            Action(tr(R.string.center),Glyph.Refresh,primary = false) { x = 0f; y = 0f; zoom = 1f }
            Action(tr(R.string.save_icon),Glyph.Check) { vm.saveCrop(zoom,x,y) }
        }
    }
}
