package com.multiclone.app.ui

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import androidx.core.graphics.PathParser
import com.multiclone.app.R
import kotlin.math.*

val Sans = FontFamily(Font(R.font.inter_400), Font(R.font.inter_600, FontWeight.SemiBold),
    Font(R.font.inter_700, FontWeight.Bold))
val Mono = FontFamily(Font(R.font.jetbrains_mono_500, FontWeight.Medium))

enum class Glyph(val data: String) {
    Settings("M9 2H15L16 5L19 6L22 11L20 13L20 16L16 20L13 19L10 22L5 19L5 16L2 14L3 8L6 7ZM16 12A4 4 0 1 1 8 12A4 4 0 1 1 16 12Z"),
    Archive("M3 4H21V9H3ZM5 9V20H19V9M10 13H14"),
    Palette("M12 2A10 10 0 1 0 12 22Q14 22 13 19C10 13 22 19 22 11Q21 3 12 2ZM7 9V10M12 6V7M17 9V10M7 14V15"),
    Language("M22 12A10 10 0 1 1 2 12A10 10 0 1 1 22 12ZM2 12H22M12 2Q3 12 12 22Q21 12 12 2Z"),
    Grid("M4 3H9V9H3V4Q3 3 4 3ZM15 3H20Q21 3 21 4V9H15ZM3 15H9V21H4Q3 21 3 20ZM15 15H21V20Q21 21 20 21H15Z"),
    Studio("M4 3V10M4 15V21M12 3V5M12 10V21M20 3V13M20 18V21M1.5 10H6.5V15H1.5ZM9.5 5H14.5V10H9.5ZM17.5 13H22.5V18H17.5Z"),
    Layers("M12 2L22 7.5L12 13L2 7.5ZM2 12L12 17.5L22 12M2 16.5L12 22L22 16.5"),
    Search("M17 10A7 7 0 1 1 3 10A7 7 0 1 1 17 10ZM15 15L21 21"),
    Right("M9 5L16 12L9 19"),
    Left("M15 5L8 12L15 19"),
    Arrow("M3 12H21M14 5L21 12L14 19"),
    Plus("M5 12H19M12 5V19"),
    Minus("M5 12H19"),
    Close("M5 5L19 19M19 5L5 19"),
    Refresh("M20 10A8 8 0 1 0 19 16M20 4V10H14"),
    Flip("M12 2V22M8 5L2 18H8ZM16 5L22 18H16Z"),
    Rotate("M5 8A8 8 0 1 1 4.5 15M5 2V8H11M9 11H15V17H9Z"),
    Check("M4 12L10 18L21 6"),
    Export("M12 16V3M7 8L12 3L17 8M4 14V20H20V14"),
    Download("M12 3V16M7 11L12 16L17 11M4 16V21H20V16"),
    Trash("M3 6H21M9 6V3H15V6M5 6L6.5 21H17.5L19 6M10 10V17M14 10V17"),
    Play("M6 3.5L20 12L6 20.5Z"),
    Key("M13 8A5 5 0 1 0 3 8A5 5 0 1 0 13 8ZM11.5 11.5L21 21M16 16L19 13M19 19L22 16"),
    Shield("M12 2L21 5V11Q21 18 12 22Q3 18 3 11V5ZM8 12L11 15L17 9"),
    Diamond("M12 2L22 12L12 22L2 12Z"),
    Info("M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12ZM12 11V16M12 7V7.5"),
    Code("M7 6L1 12L7 18M17 6L23 12L17 18M14 3L10 21"),
    Image("M3 4H21V20H3ZM3 17L9 11L13 15L16 12L21 17M15 8H16"),
    More("M5 12V12.2M12 12V12.2M19 12V12.2")
}

@Composable
fun Mark(symbol: Glyph, color: Color = Frost, size: Dp = 21.dp, modifier: Modifier = Modifier) {
    val path = remember(symbol) { PathParser.createPathFromPathData(symbol.data).asComposePath() }
    Canvas(modifier.size(size)) {
        scale(this.size.minDimension / 24f, pivot = Offset.Zero) {
            drawPath(path, color, style = Stroke(if (symbol == Glyph.More) 3.6f else 1.8f,
                cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun Echo(modifier: Modifier, spread: Float = 1f) {
    val path = remember {
        PathParser.createPathFromPathData(
            "M-4 -14 Q0 -16 4 -14 L25 -3 Q29 0 25 3 L4 14 Q0 16 -4 14 L-25 3 Q-29 0 -25 -3Z"
        ).asComposePath()
    }
    val shades = listOf(Violet, Color(0xff518aff), Cyan)
    val dot = Frost
    Canvas(modifier) {
        translate(center.x, center.y) {
            scale(size.minDimension / 64f, pivot = Offset.Zero) {
                shades.forEachIndexed { index, color ->
                    translate(0f, (1 - index) * 9f * spread) {
                        drawPath(path, color.copy(.11f))
                        drawPath(path, color.copy(.085f), style = Stroke(10f))
                        drawPath(path, color.copy(.14f), style = Stroke(6f))
                        drawPath(path, color, style = Stroke(3f))
                    }
                }
                translate(0f, -9f * spread) {
                    scale(.21f, pivot = Offset.Zero) { drawPath(path, dot) }
                }
            }
        }
    }
}

private const val MESH = """
uniform float2 bounds;
uniform float time;
uniform float3 baseTone;
uniform float3 cyanTone;
uniform float3 violetTone;
uniform float2 touch;
half4 main(float2 p) {
    float2 uv = p / bounds;
    float2 aspect = float2(1., bounds.y / bounds.x);
    float2 a = (uv - float2(0.87 + 0.18*cos(time), 0.08 + 0.07*sin(time))) * aspect;
    float2 b = (uv - float2(0.08 + 0.14*sin(time), 0.61 + 0.12*cos(time))) * aspect;
    float2 c = (p - touch)/bounds.x;
    float3 col = mix(baseTone,violetTone,0.028*exp(-3.2*dot(a,a)));
    col = mix(col,cyanTone,0.016*exp(-4.2*dot(b,b)) + 0.025*exp(-12.*dot(c,c)));
    return half4(col,1.);
}"""

@RequiresApi(33)
@Composable
private fun ShaderLayer(time: State<Float>, touch: State<Offset>) {
    val shader = remember { runCatching { RuntimeShader(MESH) }.getOrNull() }
    if (shader == null) {
        SoftLayer(time, touch)
        return
    }
    val brush = remember(shader) { ShaderBrush(shader) }
    val bg = Ink
    val a = Cyan
    val b = Violet
    Canvas(Modifier.fillMaxSize()) {
        if (!drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
            softMesh(time.value, touch.value, a, b)
            return@Canvas
        }
        shader.setFloatUniform("baseTone", bg.red, bg.green, bg.blue)
        shader.setFloatUniform("cyanTone", a.red, a.green, a.blue)
        shader.setFloatUniform("violetTone", b.red, b.green, b.blue)
        shader.setFloatUniform("bounds", size.width, size.height)
        shader.setFloatUniform("time", time.value)
        shader.setFloatUniform("touch", touch.value.x, touch.value.y)
        drawRect(brush)
    }
}

@Composable
private fun SoftLayer(time: State<Float>, touch: State<Offset>) {
    val accent = Cyan
    val secondary = Violet
    Canvas(Modifier.fillMaxSize()) { softMesh(time.value, touch.value, accent, secondary) }
}

private fun DrawScope.softMesh(t: Float, touch: Offset, accent: Color, secondary: Color) {
    val w = size.width
    val h = size.height
    fun glow(at: Offset, r: Float, color: Color) {
        drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), at, r), r, at)
    }
    glow(Offset(w * (.87f + .18f * cos(t)), h * (.08f + .07f * sin(t))), w * .89f, secondary.copy(.028f))
    glow(Offset(w * (.08f + .14f * sin(t)), h * (.61f + .12f * cos(t))), w * .81f, accent.copy(.016f))
    glow(touch, w * .42f, accent.copy(.025f))
}

@Composable
fun Viewport(content: @Composable BoxScope.() -> Unit) {
    val touch = remember { mutableStateOf(Offset(-2000f, -2000f)) }
    val time = rememberInfiniteTransition(label = "mesh").animateFloat(0f, (2 * PI).toFloat(),
        infiniteRepeatable(tween(19000, easing = LinearEasing)), label = "ambient")
    Box(Modifier.fillMaxSize().background(Ink).pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                event.changes.firstOrNull()?.let { touch.value = it.position }
            }
        }
    }) {
        if (Build.VERSION.SDK_INT >= 33) ShaderLayer(time, touch) else SoftLayer(time, touch)
        val grid = Frost.copy(.012f)
        Canvas(Modifier.fillMaxSize()) {
            val pitch = 31.dp.toPx()
            var x = center.x % pitch
            while (x <= size.width) {
                drawLine(grid, Offset(x, 0f), Offset(x, size.height))
                x += pitch
            }
            var y = 0f
            while (y <= size.height) {
                drawLine(grid, Offset(0f, y), Offset(size.width, y))
                y += pitch
            }
        }
        content()
    }
}
