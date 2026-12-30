package com.multiclone.app.ui

import com.multiclone.app.R
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.multiclone.app.data.Artwork
import com.multiclone.app.domain.SourceApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun sizeText(bytes: Long): String = android.text.format.Formatter.formatShortFileSize(LocalContext.current, bytes)

@Composable
fun Modifier.panel(radius: Int = 20, fill: Color = Glass, border: Color = Edge,
                   relief: Relief = Relief.Extruded): Modifier = neumorphic(radius.dp,relief,fill,border)

@Composable
fun Tech(text: String, color: Color = Muted, size: Int = 11, modifier: Modifier = Modifier,
         lines: Int = 1) {
    Text(text, modifier, color, fontSize = size.sp, fontFamily = Mono, fontWeight = FontWeight.Medium,
        lineHeight = (size + 5).sp, overflow = TextOverflow.Ellipsis, maxLines = lines)
}

@Composable
fun Title(text: String, modifier: Modifier = Modifier, size: Int = 27, lines: Int = 2) {
    Text(text, modifier, color = Frost, fontWeight = FontWeight.Bold, fontFamily = Sans,
        letterSpacing = (-.6).sp, lineHeight = (size + 6).sp, fontSize = size.sp,
        maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@Composable
fun Note(text: String, modifier: Modifier = Modifier, color: Color = Muted) {
    Text(text, modifier, color = color, fontFamily = Sans, fontSize = 13.sp, lineHeight = 19.sp)
}

@Composable
fun Modifier.matte(radius: Int): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    return background(Slate, shape).border(1.dp, Edge, shape)
}

@Composable
fun Tool(glyph: Glyph, desc: String, tint: Color = Frost, active: Boolean = false,
         modifier: Modifier = Modifier, matte: Boolean = false, onClick: () -> Unit) {
    val contact = remember { Contact() }
    val surface = if (matte) Modifier.matte(15) else Modifier.panel(15,
        if (active) Cyan.copy(.11f) else Glass, if (active) Cyan.copy(.5f) else Edge,
        if (active) Relief.Inset else Relief.Extruded)
    Box(modifier.size(48.dp).press(desc, contact = contact, highlight = !matte, onClick = onClick)
        .then(surface), contentAlignment = Alignment.Center) {
        Mark(glyph, if (active) Cyan else tint, modifier = Modifier.parallax(contact))
    }
}

@Composable
fun Action(text: String, icon: Glyph, modifier: Modifier = Modifier,
           primary: Boolean = true, enabled: Boolean = true, tint: Color = Frost,
           onClick: () -> Unit) {
    val contact = remember { Contact() }
    val fg = if (!enabled) Muted else if (primary) MaterialTheme.colorScheme.onPrimary else tint
    Row(modifier.fillMaxWidth().heightIn(min = 54.dp)
        .press(enabled = enabled, contact = contact, onClick = onClick)
        .panel(17, if (primary && enabled) Cyan else Glass, if (primary && enabled) Cyan else Edge)
        .padding(12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Mark(icon, fg, 20.dp, Modifier.parallax(contact))
        Spacer(Modifier.width(10.dp))
        Text(text, color = fg, fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
fun Input(value: String, hint: String, modifier: Modifier = Modifier, search: Boolean = false,
          number: Boolean = false, change: (String) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    BasicTextField(value, onValueChange = change,
        modifier = modifier.semantics { contentDescription = hint }
            .panel(16, Slate.copy(.9f), if (focused) Cyan.copy(.64f) else Edge, Relief.Inset),
        singleLine = true, cursorBrush = SolidColor(Cyan), interactionSource = interaction,
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text),
        textStyle = TextStyle(fontSize = 15.sp, color = Frost, fontFamily = if (number) Mono else Sans,
            textAlign = if (number) androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.Start),
        decorationBox = { input ->
            Row(Modifier.heightIn(min = 50.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                if (search) {
                    Mark(Glyph.Search, Muted, 19.dp)
                    Spacer(Modifier.width(10.dp))
                }
                Box(Modifier.weight(1f), contentAlignment = if (number) Alignment.Center else Alignment.CenterStart) {
                    if (value.isEmpty()) Text(hint, fontSize = 14.sp, color = Muted, maxLines = 1)
                    input()
                }
                if (search && value.isNotEmpty()) {
                    Box(Modifier.size(48.dp).press(tr(R.string.clear)) { change("") }, contentAlignment = Alignment.Center) {
                        Mark(Glyph.Close, Muted, 17.dp)
                    }
                }
            }
        })
}

@Composable
fun Toggle(text: String, on: Boolean, subtitle: String? = null, change: (Boolean) -> Unit) {
    val position by animateFloatAsState(if (on) 1f else 0f, MotionPhysics.spring(), label = "toggle")
    val fill by animateColorAsState(if (on) Cyan else Muted.copy(.43f), MotionPhysics.spring(), label = "switch")
    var held by remember { mutableStateOf(false) }
    val squeeze by animateFloatAsState(if (held) .32f else 0f, MotionPhysics.spring(), label = "thumb")
    val stateLabel = tr(if (on) R.string.on_state else R.string.off_state)
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .semantics { stateDescription = stateLabel; toggleableState = androidx.compose.ui.state.ToggleableState(on) }
        .press(role = Role.Switch, pressing = { held = it }, card = true) { change(!on) },
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(text, fontFamily = Sans, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Frost)
            if (subtitle != null) Note(subtitle, Modifier.padding(top = 5.dp))
        }
        Spacer(Modifier.width(14.dp))
        Box(Modifier.size(44.dp, 26.dp).neumorphic(13.dp,Relief.Inset,fill).padding(4.dp)) {
            Box(Modifier.size(18.dp).graphicsLayer {
                translationX = (18f * position + (if (on) -7 else 7) * squeeze).dp.toPx()
                scaleX = 1f + squeeze
                scaleY = 1f - squeeze * .18f
            }.background(if (on) MaterialTheme.colorScheme.onPrimary else Frost, CircleShape))
        }
    }
}

@Composable
fun AppImage(app: SourceApp? = null, pkg: String, edge: Dp = 52.dp, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current.applicationContext
    var image by remember(pkg, app?.updated) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(pkg, app?.updated) {
        image = withContext(Dispatchers.IO) {
            runCatching { (if (app == null) Artwork.saved(ctx, pkg)
                else Artwork.source(ctx, pkg, 144, app.updated))?.asImageBitmap() }.getOrNull()
        }
    }
    Box(modifier.size(edge).clip(if (app == null) CircleShape else RoundedCornerShape(14.dp))
        .background(if (app == null && image != null) Color(0xff171b27) else if (app == null) Slate else Color.Transparent),
        contentAlignment = Alignment.Center) {
        image?.let {
            Image(it, null, Modifier.fillMaxSize().graphicsLayer {
                scaleX = if (app == null) 1.5f else 1f
                scaleY = scaleX
            })
        } ?: Mark(Glyph.Layers, Muted, edge * .53f)
    }
}

@Composable
fun EmptyPane(icon: Glyph, heading: String, body: String, button: String? = null, act: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(vertical = 30.dp, horizontal = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(84.dp).panel(30, Cyan.copy(.05f), Cyan.copy(.26f)), contentAlignment = Alignment.Center) {
            Mark(icon, Cyan, 36.dp)
        }
        Title(heading, size = 21)
        Text(body, fontSize = 14.sp, lineHeight = 21.sp, color = Muted, fontFamily = Sans,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (button != null) Action(button, Glyph.Arrow, onClick = act)
    }
}

/** Allow narrow lines to wrap long generated file names at their separators. */
fun String.wrappablePath() = replace("_", "_\u200B").replace("/", "/\u200B")
