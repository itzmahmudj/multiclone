package com.multiclone.app.data

import com.multiclone.app.R
import com.multiclone.app.domain.Issue
import android.content.Context
import android.graphics.*
import android.util.LruCache
import com.multiclone.app.domain.Look
import com.multiclone.app.engine.binary
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

object Artwork {
    private val cache = LruCache<String, Bitmap>(72)

    fun source(context: Context, pkg: String, edge: Int, updated: Long): Bitmap {
        val key = "$pkg/$edge/$updated"
        cache[key]?.let { return it }
        val icon = context.packageManager.getApplicationIcon(pkg).mutate()
        val bitmap = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, edge, edge)
        icon.draw(Canvas(bitmap))
        cache.put(key, bitmap)
        return bitmap
    }

    fun invalidate(pkg: String) { cache.remove(pkg) }

    fun saved(context: Context, pkg: String): Bitmap? {
        cache[pkg]?.let { return it }
        val bitmap = BitmapFactory.decodeFile(File(context.filesDir, "clones/$pkg/preview.png").path,
            BitmapFactory.Options().apply { inSampleSize = 2 }) ?: return null
        cache.put(pkg, bitmap)
        return bitmap
    }

    // Hue rotation around the luminance axis followed by independent saturation.
    private fun color(look: Look): ColorMatrixColorFilter {
        val radians = Math.toRadians(look.hue.toDouble())
        val c = cos(radians).toFloat()
        val s = sin(radians).toFloat()
        val m = ColorMatrix(floatArrayOf(
            .213f + .787f*c - .213f*s, .715f - .715f*c - .715f*s, .072f - .072f*c + .928f*s, 0f, 0f,
            .213f - .213f*c + .143f*s, .715f + .285f*c + .140f*s, .072f - .072f*c - .283f*s, 0f, 0f,
            .213f - .213f*c - .787f*s, .715f - .715f*c + .715f*s, .072f + .928f*c + .072f*s, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        ))
        m.postConcat(ColorMatrix().apply { setSaturation(look.saturation) })
        return ColorMatrixColorFilter(m)
    }

    fun foreground(original: Bitmap, look: Look, number: Long): Bitmap {
        val image = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image).apply { scale(512f / 432f, 512f / 432f) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.save()
        canvas.rotate(look.rotation, 216f, 216f)
        if (look.flip) canvas.scale(-1f, 1f, 216f, 216f)
        paint.colorFilter = color(look)
        canvas.drawBitmap(original, null, RectF(87f, 87f, 345f, 345f), paint)
        canvas.restore()
        if (look.badge) {
            paint.colorFilter = null
            paint.color = 0xff12141c.toInt()
            canvas.drawCircle(273f, 273f, 51f, paint)
            paint.color = 0xff00f0ff.toInt()
            canvas.drawCircle(273f, 273f, 44f, paint)
            paint.color = 0xff0b0c10.toInt()
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 52f
            val label = "#$number"
            paint.textSize *= minOf(1f, 70f / paint.measureText(label))
            canvas.drawText(label, 273f, 273f - (paint.ascent() + paint.descent()) / 2f, paint)
        }
        return image
    }

    fun png(bitmap: Bitmap) = binary {
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, this)) throw Issue(R.string.io_error)
    }
}
