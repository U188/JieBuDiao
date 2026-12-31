package com.iduanju.jiebudiao.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64

internal fun decodeQrBitmap(encoded: String): Bitmap? {
    if (encoded.isBlank() || encoded.length > 4 * 1024 * 1024) return null
    val bytes = try {
        Base64.decode(encoded, Base64.DEFAULT)
    } catch (_: IllegalArgumentException) {
        return null
    }
    return decodeBoundedBitmap(bytes, maxEdge = 1024)
}

internal fun decodeBoundedBitmap(bytes: ByteArray, maxEdge: Int = 8192): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    val width = options.outWidth.toLong()
    val height = options.outHeight.toLong()
    if (width <= 0 || height <= 0) return null
    var sample = 1
    while (maxOf(width, height) > maxEdge.toLong() * sample ||
        ((width + sample - 1) / sample) * ((height + sample - 1) / sample) > 4L * 1024 * 1024) {
        sample *= 2
    }
    options.inSampleSize = sample
    options.inJustDecodeBounds = false
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}
