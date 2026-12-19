package com.loingr.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.loingr.studio.engine.ApkException
import java.io.ByteArrayOutputStream
import kotlin.math.min

/** Turns any picked image into the five launcher PNGs the template expects. */
object IconProcessor {
    private val sizes = linkedMapOf("mdpi" to 48, "hdpi" to 72, "xhdpi" to 96, "xxhdpi" to 144, "xxxhdpi" to 192)

    fun build(ctx: Context, uri: Uri): Map<String, ByteArray> {
        val src = decode(ctx, uri) ?: throw ApkException("ICON", "Cannot read the selected icon image")
        val side = min(src.width, src.height)
        val square = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        return sizes.mapValues { (_, px) ->
            var cur = square
            while (cur.width / 2 >= px) cur = Bitmap.createScaledBitmap(cur, cur.width / 2, cur.height / 2, true)  // halve = better quality
            val out = if (cur.width == px) cur else Bitmap.createScaledBitmap(cur, px, px, true)
            ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        }
    }

    private fun decode(ctx: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > 2048 || bounds.outHeight / sample > 2048) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }
}
