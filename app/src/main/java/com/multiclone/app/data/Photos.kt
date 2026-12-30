package com.multiclone.app.data

import android.content.Context
import android.graphics.*
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.multiclone.app.R
import com.multiclone.app.domain.Issue
import com.multiclone.app.domain.Look
import com.multiclone.app.updates.durable
import java.io.File
import java.util.UUID
import kotlin.math.*

object Photos {
    fun sample(w: Int, h: Int): Int {
        require(w > 0 && h > 0)
        var sample = 1
        while (max(w,h) / sample > 2048) sample *= 2
        return sample
    }

    fun decode(context: Context, uri: Uri): Bitmap {
        fun input() = context.contentResolver.openInputStream(uri) ?: throw Issue(R.string.photo_error)
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        input().use { BitmapFactory.decodeStream(it, null, options) }
        options.inSampleSize = sample(options.outWidth, options.outHeight)
        options.inJustDecodeBounds = false
        val image = input().use { BitmapFactory.decodeStream(it, null, options) } ?: throw Issue(R.string.photo_error)
        val matrix = Matrix()
        runCatching {
            val exif = input().use { ExifInterface(it) }
            if (exif.isFlipped) matrix.postScale(-1f, 1f)
            matrix.postRotate(exif.rotationDegrees.toFloat())
        }
        return if (matrix.isIdentity) image else Bitmap.createBitmap(image, 0, 0, image.width, image.height, matrix, true)
    }

    // Offsets are measured in units of the crop window, independent of display density.
    fun crop(ctx: Context, bitmap: Bitmap, zoom: Float, x: Float, y: Float): String {
        val scale = 512f * zoom.coerceIn(1f, 6f) / min(bitmap.width, bitmap.height)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        val left = (256f - w/2 + x*512f).coerceIn(min(0f,512f-w), 0f)
        val top = (256f - h/2 + y*512f).coerceIn(min(0f,512f-h), 0f)
        val result = Bitmap.createBitmap(512,512,Bitmap.Config.ARGB_8888)
        Canvas(result).drawBitmap(bitmap, null, RectF(left,top,left+w,top+h), Paint(Paint.FILTER_BITMAP_FLAG))
        val temp = File(ctx.filesDir, "icon_drafts/${UUID.randomUUID()}.png")
        temp.durable(Artwork.png(result))
        return temp.path
    }

    fun render(file: File, look: Look, number: Long): Bitmap {
        val image = BitmapFactory.decodeFile(file.path) ?: throw Issue(R.string.photo_error)
        return Artwork.foreground(image, look, number)
    }
}
