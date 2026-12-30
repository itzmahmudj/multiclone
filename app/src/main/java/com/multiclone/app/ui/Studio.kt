package com.multiclone.app.ui

import com.multiclone.app.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.multiclone.app.data.Artwork
import com.multiclone.app.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.*

@Composable
private fun IconStage(draft: Draft) {
    val context = LocalContext.current.applicationContext
    var original by remember(draft.app,draft.photo) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(draft.app,draft.photo) {
        original = withContext(Dispatchers.IO) {
            runCatching { draft.photo?.let { android.graphics.BitmapFactory.decodeFile(it) } ?: Artwork.source(context, draft.app.pkg, 288, draft.app.updated) }.getOrNull()
        }
    }
    var preview by remember(draft.app,draft.photo) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(original, draft.look, draft.number) {
        val bitmap = original ?: return@LaunchedEffect
        preview = withContext(Dispatchers.Default) {
            Artwork.foreground(bitmap, draft.look, draft.number).asImageBitmap()
        }
    }
    val orbit = rememberInfiniteTransition(label = "orbit").animateFloat(0f, 360f,
        infiniteRepeatable(tween(19000, easing = LinearEasing)), label = "phase")
    Box(Modifier.fillMaxWidth().height(192.dp).panel(24, Slate, relief = Relief.Inset), contentAlignment = Alignment.Center) {
        val accent = Cyan
        val rings = Edge
        val tint = Lilac
        val haze = Violet
        Canvas(Modifier.matchParentSize()) {
            val r = size.minDimension * .388f
            drawCircle(Brush.radialGradient(listOf(haze.copy(.12f), Color.Transparent), center, r * 2f), r * 2f)
            drawCircle(rings, r, style = Stroke(1.dp.toPx()))
            for (i in 0 until 60) {
                val angle = (i * PI / 30).toFloat()
                val direction = Offset(cos(angle), sin(angle))
                drawLine(if (i % 5 == 0) tint else rings, center + direction * (r + 3.dp.toPx()),
                    center + direction * (r + (if (i % 5 == 0) 8.dp else 5.dp).toPx()), 1.dp.toPx())
            }
            val angle = orbit.value
            drawArc(accent, angle, 48f, false, center - Offset(r, r),
                androidx.compose.ui.geometry.Size(2*r, 2*r), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            val position = center + Offset(cos(angle * PI.toFloat() / 180), sin(angle * PI.toFloat() / 180)) * r
            drawCircle(accent, 3.dp.toPx(), position)
        }
        Tech(tr(R.string.degrees, draft.look.rotation.toInt()), Muted, 11, Modifier.align(Alignment.BottomEnd).padding(14.dp))
        Box(Modifier.size(116.dp).clip(CircleShape).background(if (preview == null) Slate else Color(0xff171b27)), contentAlignment = Alignment.Center) {
            preview?.let { Image(it, null, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.5f; scaleY = 1.5f }) }
                ?: Echo(Modifier.size(58.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Track(label: String, value: Float, range: ClosedFloatingPointRange<Float>, display: String,
                  colors: List<Color>, onValue: (Float) -> Unit) {
    val tactile = LocalHapticFeedback.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Tech(display, Cyan, 12)
    }
    Slider(value, onValueChange = onValue, valueRange = range, onValueChangeFinished = {
        tactile.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }, thumb = {
        Box(Modifier.size(22.dp).background(Frost, CircleShape).padding(3.dp)
            .background(Ink, CircleShape).padding(3.dp).background(Cyan, CircleShape))
    }, track = {
        Box(Modifier.height(6.dp).fillMaxWidth().background(Brush.horizontalGradient(colors), CircleShape))
    })
}

@Composable
fun Studio(s: Screen, vm: MultiViewModel, scroll: ScrollState) {
    val draft = s.draft
    if (draft == null) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Title(tr(R.string.studio))
            EmptyPane(Glyph.Studio, tr(R.string.select_first),
                tr(R.string.studio_help),
                tr(R.string.go_apps)) { vm.page(Page.Apps) }
        }
        return
    }
    val focus = LocalFocusManager.current
    val look = draft.look
    fun style(next: Look) = vm.edit(draft.copy(look = next))
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Column(Modifier.weight(1f).verticalScroll(scroll).pointerInput(Unit) {
            detectTapGestures(onTap = { focus.clearFocus() })
        }, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Title(tr(R.string.studio))
                    Tech(draft.app.pkg, modifier = Modifier.padding(top = 4.dp))
                }
                Tool(Glyph.Refresh, tr(R.string.reset_icon), matte = true) { vm.edit(draft.copy(photo = null, look = Look(badge = false))) }
            }
            IconStage(draft)
            Action(tr(R.string.from_photos),Glyph.Image,primary = false,tint = Cyan) { vm.chooseIcon() }
            if (draft.photo != null) Action(tr(R.string.restore_icon),Glyph.Refresh,primary = false) {
                vm.edit(draft.copy(photo = null, look = Look(badge = look.badge)))
            }
            Column(Modifier.fillMaxWidth().panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr(R.string.clone_name), fontWeight = FontWeight.SemiBold)
                Input(draft.name, tr(R.string.name), Modifier.fillMaxWidth()) { text ->
                    vm.edit(draft.copy(name = text.filterNot { it.isISOControl() }.take(72)))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr(R.string.count), Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    Tool(Glyph.Minus, tr(R.string.less)) {
                        vm.edit(draft.copy(count = (draft.total - 1).coerceAtLeast(1L).toString()))
                    }
                    Input(draft.count, tr(R.string.count_hint), Modifier.width(78.dp), number = true) { n ->
                        if (n.all { it in '0'..'9' } && (n.isEmpty() || n.toLongOrNull() != null))
                            vm.edit(draft.copy(count = n))
                    }
                    Tool(Glyph.Plus, tr(R.string.more)) {
                        if (draft.total < Long.MAX_VALUE - draft.number)
                            vm.edit(draft.copy(count = (draft.total + 1).toString()))
                    }
                }
                if (draft.valid && draft.total > 1) {
                    // Android accepts Int for plural selection. Render the original Long in full.
                    val quantity = draft.total.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    Tech(pluralStringResource(R.plurals.copy_count, quantity, draft.total), Lilac)
                }
                if (!draft.valid) Note(tr(R.string.invalid), color = Amber)
            }
            Column(Modifier.fillMaxWidth().panel().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Title(tr(R.string.icon), Modifier.weight(1f), 18)
                    Tool(Glyph.Rotate, tr(R.string.rotate)) {
                        style(look.copy(rotation = (look.rotation + 90f) % 360))
                    }
                    Tool(Glyph.Flip, tr(R.string.mirror), active = look.flip) { style(look.copy(flip = !look.flip)) }
                }
                Spacer(Modifier.height(14.dp))
                Track(tr(R.string.hue), look.hue, -180f..180f, tr(R.string.degrees, look.hue.roundToInt()),
                    listOf(Cyan, Color(0xff3f61f5), Violet, Color(0xffff317b), Color(0xffffc044),
                        Color(0xff67e98f), Cyan)) { style(look.copy(hue = it)) }
                Track(tr(R.string.saturation), look.saturation, 0f..2f, tr(R.string.percent, (look.saturation * 100).roundToInt()),
                    listOf(Color(0xff667083), Cyan)) { style(look.copy(saturation = it)) }
                Toggle(tr(R.string.badge), look.badge) { style(look.copy(badge = it)) }
            }
            Column(Modifier.fillMaxWidth().panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Tech(tr(R.string.keystore), Lilac)
                Toggle(tr(R.string.own_key), draft.separateKey, if (draft.separateKey)
                    tr(R.string.key_info)
                else tr(R.string.shared_key)) {
                    vm.edit(draft.copy(separateKey = it))
                }
                HorizontalDivider(color = Edge)
                Note(tr(R.string.private_data))
            }
            Note(tr(R.string.warning),
                color = Amber)
            Spacer(Modifier.height(2.dp))
        }
        Action(if (draft.total > 1) tr(R.string.build_many, draft.total) else tr(R.string.build_one),
            Glyph.Layers, Modifier.padding(vertical = 9.dp), enabled = draft.valid && s.busy == null) {
            focus.clearFocus()
            vm.request(Task.Create(draft))
        }
    }
}
