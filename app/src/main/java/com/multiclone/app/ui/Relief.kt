package com.multiclone.app.ui

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.RectF
import android.util.LruCache
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import kotlin.math.*

enum class Relief { Extruded, Inset, Flat }

// Bake the two soft edges once at a density-independent resolution. MaskFilter on
// hardware canvases is inconsistent on API 26. The GPU only stretches cached tiles.
private data class Tile(val r: Int, val dark: Boolean, val inset: Boolean)
private const val margin = 14
private val tiles = object : LruCache<Tile, ImageBitmap>(48) {
    override fun create(key: Tile): ImageBitmap {
        val w = 2 * (key.r + margin * 2) + 2
        val b = Bitmap.createBitmap(w,w,Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(b)
        val pad = margin.toFloat()
        val r = key.r.toFloat()
        val high = if (key.dark) 0xca303744.toInt() else 0xedffffff.toInt()
        val low = if (key.dark) 0xdc0d1016.toInt() else 0xddb9c1d1.toInt()
        val paint = Paint().asFrameworkPaint().apply {
            isAntiAlias = true
            maskFilter = BlurMaskFilter(if (key.inset) 4f else 6f, BlurMaskFilter.Blur.NORMAL)
        }
        fun shade(offset: Float, color: Int) {
            paint.color = color
            val rect = RectF(pad+offset,pad+offset,w-pad+offset,w-pad+offset)
            if (key.inset) {
                val path = android.graphics.Path()
                path.addRect(-pad,-pad,w+pad,w+pad,android.graphics.Path.Direction.CW)
                path.addRoundRect(rect,r,r,android.graphics.Path.Direction.CCW)
                canvas.drawPath(path,paint)
            } else canvas.drawRoundRect(rect,r,r,paint)
        }
        shade(-3f,high)
        shade(3f,low)
        if (!key.inset) {
            paint.maskFilter = null
            paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
            canvas.drawRoundRect(pad,pad,w-pad,w-pad,r,r,paint)
        }
        return b.asImageBitmap()
    }
}

private fun Modifier.shading(radius: Dp, dark: Boolean, inset: Boolean) = drawWithCache {
    val r = min(radius.value, size.minDimension / (2*density)).roundToInt().coerceIn(1,56)
    val tile = tiles.get(Tile(r,dark,inset))
    val edge = tile.width / 2 - 1
    val src = intArrayOf(0,edge,edge+2,tile.width)
    val pad = (margin*density).roundToInt()
    fun cuts(n: Int): IntArray {
        val cap = min(n/2,((edge-margin)*density).roundToInt())
        return intArrayOf(-pad,cap,n-cap,n+pad)
    }
    val x = cuts(size.width.roundToInt())
    val y = cuts(size.height.roundToInt())
    onDrawBehind {
        for (i in 0..2) for (j in 0..2) {
            if (i == 1 && j == 1 || x[i] == x[i+1] || y[j] == y[j+1]) continue
            drawImage(tile,IntOffset(src[i],src[j]),IntSize(src[i+1]-src[i],src[j+1]-src[j]),
                IntOffset(x[i],y[j]),IntSize(x[i+1]-x[i],y[j+1]-y[j]))
        }
    }
}

@Composable
fun Modifier.neumorphic(radius: Dp, relief: Relief = Relief.Extruded, fill: Color = Glass, rim: Color = Edge): Modifier {
    val shape = RoundedCornerShape(radius)
    val dark = Ink.luminance() < .4f
    val gleam = Color.White.copy(if (dark) .13f else .78f)
    val shade = Color(0xff111727).copy(if (dark) .38f else .14f)
    val edges = if (relief == Relief.Inset) listOf(shade,rim,gleam) else listOf(gleam,rim,shade)
    val outer = if (relief == Relief.Extruded) shading(radius,dark,false) else this
    val face = outer.clip(shape).background(fill)
    return (if (relief == Relief.Inset) face.shading(radius,dark,true) else face)
        .border(.9.dp,Brush.linearGradient(edges),shape)
}
