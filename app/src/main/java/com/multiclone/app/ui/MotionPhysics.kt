package com.multiclone.app.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sign

object MotionPhysics {
    fun <T> spring() = androidx.compose.animation.core.spring<T>(.64f, 495f)
    fun <T> colors() = androidx.compose.animation.core.spring<T>(.97f, 380f)
    fun <T> snap() = androidx.compose.animation.core.spring<T>(.66f, 445f)
    fun <T> enter() = androidx.compose.animation.core.spring<T>(.84f, 420f)
    fun rubber(delta: Float, limit: Float): Float = if (limit <= 0f) 0f
        else sign(delta) * limit * (1f - 1f / (1f + abs(delta) * .46f / limit))
    fun tab(x: Float, width: Float) = (x / width.coerceAtLeast(1f) * 3f).toInt().coerceIn(0, 2)
}

class Contact {
    var pressed by mutableStateOf(false)
    var point by mutableStateOf(Offset(.5f, .5f))
}

fun Modifier.parallax(contact: Contact): Modifier = composed {
    val offset by animateOffsetAsState(if (contact.pressed) contact.point - Offset(.5f, .5f) else Offset.Zero,
        MotionPhysics.snap(), label = "depth")
    val z by animateFloatAsState(if (contact.pressed) 1.052f else 1f, MotionPhysics.spring(), label = "zoom")
    graphicsLayer {
        translationX = -offset.x * 6.dp.toPx()
        translationY = -offset.y * 6.dp.toPx()
        scaleX = z
        scaleY = z
    }
}

/** Consume down/up only. Scroll parents can still take motion at touch slop. */
fun Modifier.press(description: String? = null, enabled: Boolean = true, card: Boolean = false,
                   role: Role = Role.Button, pressing: (Boolean) -> Unit = {},
                   contact: Contact? = null, highlight: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val touch = contact ?: remember { Contact() }
    val tactile = LocalHapticFeedback.current
    val change by rememberUpdatedState(pressing)
    val click by rememberUpdatedState(onClick)
    fun activate() {
        tactile.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        click()
    }
    fun hold(value: Boolean) {
        touch.pressed = value
        change(value)
    }
    val amount by animateFloatAsState(if (touch.pressed) 1f else 0f,
        if (touch.pressed) spring(.85f, 1150f) else MotionPhysics.spring(), label = "indent")
    val light by animateFloatAsState(if (highlight && touch.pressed) 1f else 0f, MotionPhysics.colors(), label = "specular")
    val sweep = remember { Animatable(1f) }
    var interacted by remember { mutableStateOf(false) }
    LaunchedEffect(touch.pressed, highlight) {
        if (!highlight) return@LaunchedEffect
        if (touch.pressed) interacted = true
        if (interacted) {
            sweep.snapTo(0f)
            sweep.animateTo(1f, tween(405, easing = FastOutSlowInEasing))
        }
    }
    this.then(Modifier.semantics(mergeDescendants = true) {
        if (description != null) contentDescription = description
        this.role = role
        if (!enabled) disabled()
        onClick { if (enabled) activate(); enabled }
    }).onKeyEvent {
        if (!enabled || it.key !in listOf(Key.Enter, Key.Spacebar, Key.DirectionCenter)) false
        else {
            if (it.type == KeyEventType.KeyDown) hold(true)
            if (it.type == KeyEventType.KeyUp && touch.pressed) { hold(false); activate() }
            true
        }
    }.focusable(enabled)
        .pointerInput(enabled, touch) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                fun point(p: Offset) {
                    touch.point = Offset(p.x / size.width.coerceAtLeast(1), p.y / size.height.coerceAtLeast(1))
                }
                point(down.position)
                hold(true)
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val p = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (p.isConsumed || event.changes.size > 1 || p.position.x !in 0f..size.width.toFloat() ||
                            p.position.y !in 0f..size.height.toFloat()) break
                        point(p.position)
                        if (!p.pressed) {
                            p.consume()
                            hold(false)
                            activate()
                            break
                        }
                        val final = awaitPointerEvent(PointerEventPass.Final)
                        if (final.changes.any { it.isConsumed }) break
                    }
                } finally {
                    if (touch.pressed) hold(false)
                }
            }
        }.graphicsLayer {
            val compression = 1f - amount * if (card) .03f else .05f
            scaleX = compression
            scaleY = compression
            cameraDistance = 16f * density
            rotationX = (touch.point.y - .5f) * 6f * amount
            rotationY = (.5f - touch.point.x) * 6f * amount
        }.drawWithContent {
            drawContent()
            if (!highlight) return@drawWithContent
            val strength = light.coerceIn(0f, 1f)
            val travel = sweep.value
            if ((strength > .001f || travel < 1f) && size.minDimension > 0) {
                val r = minOf(18.dp.toPx(), size.minDimension / 2)
                val corners = CornerRadius(r)
                val p = Offset(touch.point.x * size.width, touch.point.y * size.height)
                val white = Color.White
                if (strength > .001f) {
                    val rim = Brush.linearGradient(listOf(Color.Black.copy(strength * .22f),
                        Color.Transparent,white.copy(strength * .21f)))
                    drawRoundRect(rim,cornerRadius = corners,style = Stroke(3.dp.toPx()))
                    val bloom = Brush.radialGradient(listOf(white.copy(strength * .22f),
                        white.copy(strength * .072f), Color.Transparent), p, size.maxDimension * .52f)
                    drawRoundRect(bloom, cornerRadius = corners)
                    val shift = (touch.point.x - .5f) * 12.dp.toPx() * amount
                    val shiftY = (touch.point.y - .5f) * 8.dp.toPx() * amount
                    val gloss = Brush.linearGradient(listOf(white.copy(.09f * strength), Color.Transparent),
                        Offset(shift, shiftY), Offset(size.width * .26f + shift, size.height + shiftY))
                    drawRoundRect(gloss, cornerRadius = corners)
                }
                if (travel < 1f) {
                    val span = size.width * .32f + 20.dp.toPx()
                    val x = (size.width + 2.4f * span) * travel - 1.2f * span
                    fun sheen(alpha: Float) = Brush.linearGradient(
                        listOf(Color.Transparent, white.copy(alpha), Color.Transparent),
                        Offset(x - span, 0f), Offset(x + span, size.height * .45f))
                    drawRoundRect(sheen(.085f), cornerRadius = corners)
                    drawRoundRect(sheen(.52f), cornerRadius = corners, style = Stroke(1.45.dp.toPx()))
                }
            }
        }
}
