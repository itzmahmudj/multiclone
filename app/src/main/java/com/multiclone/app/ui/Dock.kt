package com.multiclone.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.*
import com.multiclone.app.R
import kotlinx.coroutines.*

@Composable
fun Dock(current: Page, updates: Int = 0, onPage: (Page) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val change by rememberUpdatedState(onPage)
    var finger by remember { mutableStateOf<Float?>(null) }
    var speed by remember { mutableFloatStateOf(0f) }
    var pull by remember { mutableFloatStateOf(0f) }
    val held = finger != null
    val pos = finger ?: current.ordinal.toFloat()
    val highlight = pos.roundToInt().coerceIn(0, 2)
    val lens by animateFloatAsState(pos, if (held) spring(.88f, 2600f) else MotionPhysics.snap(), label = "lens")
    val stretch by animateFloatAsState(speed, MotionPhysics.spring(), label = "velocity")
    val drag by animateFloatAsState(pull, if (held) spring(.93f, 2200f) else MotionPhysics.snap(), label = "edge")
    val raised by animateFloatAsState(if (held) 1f else 0f, MotionPhysics.spring(), label = "lift")
    val color = Cyan
    val base = Glass
    val rim = Edge
    val font = LocalDensity.current.fontScale
    val tabHeight = (58f + 14f * (font - 1f).coerceAtLeast(0f)).dp
    val size = with(LocalDensity.current) { (11.5f / font.coerceAtLeast(1f).pow(.62f)).sp }

    BoxWithConstraints(Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 10.dp, top = 7.dp)
        .widthIn(max = 440.dp).fillMaxWidth().testTag("island")
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val pad = 6.dp.toPx()
                val width = (this.size.width - 2 * pad).coerceAtLeast(1f)
                var last = down.position.x
                var time = down.uptimeMillis
                var target = MotionPhysics.tab(last - pad, width)
                fun move(x: Float, t: Long) {
                    val raw = (x - pad) / width * 3f - .5f
                    val next = MotionPhysics.tab(x - pad, width)
                    if (target != next) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    target = next
                    val dx = x - last
                    speed = (dx * 120f / (t - time).coerceAtLeast(1) / width).coerceIn(-1f, 1f)
                    last = x
                    time = t
                    finger = raw.coerceIn(0f, 2f)
                    pull = MotionPhysics.rubber(x - x.coerceIn(0f, this.size.width.toFloat()), 36.dp.toPx())
                }
                move(last, time)
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                try {
                    while (true) {
                        val ev = awaitPointerEvent()
                        val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (p.isConsumed || ev.changes.size > 1 ||
                            p.position.y !in -36.dp.toPx()..this.size.height + 36.dp.toPx()) break
                        move(p.position.x, p.uptimeMillis)
                        p.consume()
                        if (!p.pressed) {
                            change(Page.entries[target])
                            break
                        }
                    }
                } finally {
                    speed = 0f
                    finger = null
                    pull = 0f
                }
            }
        }.graphicsLayer {
            translationX = drag
            scaleX = 1f + abs(drag) / 1700f
            rotationZ = drag * .013f
        }.neumorphic(52.dp,Relief.Extruded,base,rim)
        .padding(6.dp)) {
        val width = maxWidth / 3
        Box(Modifier.width(width).height(tabHeight).graphicsLayer {
            translationX = width.toPx() * lens + stretch * 3.dp.toPx()
            scaleX = 1f + .026f * raised + .115f * abs(stretch)
            scaleY = 1f + .034f * raised - .036f * abs(stretch)
        }.neumorphic(48.dp,Relief.Inset,color.copy(.085f).compositeOver(Slate),color.copy(.36f))
            .drawWithContent {
                drawContent()
                drawCircle(Brush.radialGradient(listOf(Color.White.copy(.13f), Color.Transparent),
                    Offset(center.x + stretch * 12.dp.toPx(), 0f), this.size.width * .42f),
                    this.size.width * .5f, Offset(center.x, 0f))
            })
        Row {
            Page.entries.forEachIndexed { index, tab ->
                val hot = highlight == index
                val tint by animateColorAsState(if (hot) color else Muted, MotionPhysics.colors(), label = "tab")
                val active by animateFloatAsState(if (hot) 1f else 0f, MotionPhysics.spring(), label = "focus")
                val scale by animateFloatAsState(if (held && hot) .94f else 1f,MotionPhysics.spring(),label = "down")
                val count = if (tab == Page.Clones) updates else 0
                val badge = if (count > 0) tr(R.string.update_dot,count) else null
                Column(Modifier.width(width).height(tabHeight)
                    .semantics(mergeDescendants = true) {
                        role = Role.Tab
                        selected = current == tab
                        if (badge != null) stateDescription = badge
                        onClick { change(tab); true }
                    }.onKeyEvent {
                        if (it.type == KeyEventType.KeyUp && (it.key == Key.Enter || it.key == Key.DirectionCenter)) {
                            change(tab)
                            true
                        } else false
                    }.focusable().graphicsLayer {
                        translationY = -active * (1f + raised * 1.5f).dp.toPx()
                        scaleX = scale
                        scaleY = scaleX
                    }, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.width(width).height(23.dp),contentAlignment = Alignment.Center) {
                        MotionGlyph(tab,hot,tint)
                        if (count > 0) CounterDot(count)
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(tr(tab.label), fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = size,
                        color = tint, textAlign = androidx.compose.ui.text.style.TextAlign.Center, lineHeight = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun CounterDot(count: Int) {
    val pulse by rememberInfiniteTransition(label = "updates").animateFloat(.92f,1.08f,
        infiniteRepeatable(tween(1100,easing = FastOutSlowInEasing),RepeatMode.Reverse),label = "badge")
    val tone = Cyan
    Box(Modifier.offset(x = 24.dp,y = (-2).dp).graphicsLayer {
        scaleX = pulse
        scaleY = pulse
    }.clearAndSetSemantics { }.heightIn(min = 17.dp).widthIn(min = 17.dp)
        .neumorphic(12.dp,Relief.Extruded,tone,tone).padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center) {
        Tech(if (count > 99) tr(R.string.counter_max) else count.toString(),
            androidx.compose.material3.MaterialTheme.colorScheme.onPrimary,10)
    }
}

@Composable
private fun MotionGlyph(tab: Page,hot: Boolean,tint: Color) {
    val parts = remember(tab) { List(when (tab) { Page.Apps -> 4; Page.Studio -> 1; Page.Clones -> 3 }) { Animatable(0f) } }
    LaunchedEffect(hot) {
        parts.forEachIndexed { index, value ->
            launch {
                if (hot) delay(index * 32L)
                if (hot && tab == Page.Clones) {
                    value.animateTo(1f,spring(.68f,650f))
                    value.animateTo(.14f,MotionPhysics.snap())
                } else value.animateTo(if (hot) 1f else 0f,MotionPhysics.spring())
            }
        }
    }
    Canvas(Modifier.size(23.dp)) {
        val unit = size.width / 24f
        scale(unit,unit,Offset.Zero) {
            val edge = Stroke(1.85f,cap = StrokeCap.Round,join = StrokeJoin.Round)
            when (tab) {
                Page.Apps -> parts.forEachIndexed { i, part ->
                    val n = part.value
                    val xy = Offset(12f + (if (i%2 == 0) -1 else 1)*(5f+.45f*n),
                        12f + (if (i < 2) -1 else 1)*(5f+.45f*n))
                    rotate((if (i%2 == 0) -1 else 1)*n*90f,xy) {
                        val corner = CornerRadius(1.7f)
                        val at = xy - Offset(3.2f,3.2f)
                        drawRoundRect(tint.copy(alpha = (.34f*n).coerceIn(0f,1f)),at,Size(6.4f,6.4f),corner)
                        drawRoundRect(tint,at,Size(6.4f,6.4f),corner,style = edge)
                    }
                }
                Page.Studio -> {
                    val n = parts[0].value
                    val delta = 2.8f+n*2.6f
                    val front = Offset(3f,6.8f)
                    val back = front+Offset(delta,-delta)
                    val shape = CornerRadius(3.6f)
                    drawRoundRect(tint.copy(alpha = .14f+.2f*n.coerceIn(0f,1f)),back,Size(14f,14f),shape)
                    val layer = Path().apply {
                        moveTo(back.x,back.y+3.4f)
                        quadraticTo(back.x,back.y,back.x+3.4f,back.y)
                        lineTo(back.x+10.5f,back.y)
                        quadraticTo(back.x+14f,back.y,back.x+14f,back.y+3.4f)
                        lineTo(back.x+14f,back.y+10.6f)
                        quadraticTo(back.x+14f,back.y+14f,back.x+10.6f,back.y+14f)
                    }
                    drawPath(layer,tint,style = edge)
                    drawRoundRect(tint,front,Size(14f,14f),shape,style = edge)
                    drawLine(tint,Offset(7f,13.8f),Offset(13f,13.8f),1.85f,StrokeCap.Round)
                    drawLine(tint,Offset(10f,10.8f),Offset(10f,16.8f),1.85f,StrokeCap.Round)
                }
                Page.Clones -> parts.forEachIndexed { i, part ->
                    val y = 8f+i*4.25f-part.value*(2.5f-i*.45f)
                    val layer = Path().apply {
                        moveTo(2.5f,y)
                        lineTo(12f,y+4.4f)
                        lineTo(21.5f,y)
                        if (i == 0) { lineTo(12f,y-4.4f); close() }
                    }
                    if (i == 0 && hot) drawPath(layer,tint.copy(.28f))
                    drawPath(layer,tint,style = edge)
                }
            }
        }
    }
}
