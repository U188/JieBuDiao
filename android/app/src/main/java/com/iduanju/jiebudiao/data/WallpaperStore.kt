package com.iduanju.jiebudiao.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Scale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

internal data class WallpaperPhoto(val bitmap: Bitmap, val visibility: Float = .86f, val focus: Float = .5f)

internal class WallpaperStore(private val context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "home-wallpaper"))
    private val prefs = context.getSharedPreferences("home-wallpaper", Context.MODE_PRIVATE)
    var enabled by mutableStateOf(prefs.getBoolean("enabled", false))
        private set
    var photo by mutableStateOf<WallpaperPhoto?>(null)
        private set
    private val access = Mutex()

    suspend fun load() = access.withLock {
        if (photo != null || !prefs.contains("enabled")) return@withLock
        val bitmap = withContext(Dispatchers.IO) {
            try { file.openRead().use { BitmapFactory.decodeStream(it) } } catch (_: IOException) { null }
        }
        photo = bitmap?.let { WallpaperPhoto(it, prefs.getFloat("visibility", .86f), prefs.getFloat("focus", .5f)) }
    }

    suspend fun decode(uri: Uri): WallpaperPhoto {
        val request = ImageRequest.Builder(context).data(uri).size(1920, 1920).scale(Scale.FIT)
            .allowHardware(false).memoryCachePolicy(CachePolicy.DISABLED).diskCachePolicy(CachePolicy.DISABLED)
            .networkCachePolicy(CachePolicy.DISABLED).build()
        val result = context.imageLoader.execute(request) as? SuccessResult
        val drawable = result?.drawable as? BitmapDrawable ?: error("无法读取这张图片")
        return WallpaperPhoto(drawable.bitmap)
    }

    fun updateEnabled(value: Boolean) {
        enabled = value
        prefs.edit().putBoolean("enabled", value).apply()
    }

    fun releaseIfDisabled() {
        if (!enabled) photo = null
    }

    suspend fun save(next: WallpaperPhoto?) = access.withLock {
        withContext(NonCancellable) {
            if (next == null || next.bitmap !== photo?.bitmap) withContext(Dispatchers.IO) {
                if (next == null) file.delete() else writeBitmap(next.bitmap)
            }
            val edit = prefs.edit().clear()
            if (next != null) edit.putFloat("visibility", next.visibility).putFloat("focus", next.focus).putBoolean("enabled", true)
            edit.apply()
            photo = next
            enabled = next != null
        }
    }

    private fun writeBitmap(bitmap: Bitmap) {
        val output = file.startWrite()
        try {
            val format = if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            check(bitmap.compress(format, 94, output)) { "图片保存失败" }
            file.finishWrite(output)
        } catch (failure: Exception) {
            file.failWrite(output)
            throw failure
        }
    }
}
