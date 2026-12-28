@file:OptIn(coil.annotation.ExperimentalCoilApi::class)

package com.iduanju.jiebudiao.plugin

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.disk.DiskCache
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.huangguo.CoverCrypto
import com.iduanju.jiebudiao.data.readCoverBytes
import com.iduanju.jiebudiao.core.plugin.PluginImageHttp
import com.iduanju.jiebudiao.core.plugin.PluginMedia
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import okio.Buffer
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException

private suspend fun Call.readResponse(read: (Response) -> Unit) = suspendCancellableCoroutine<Unit> { result ->
    result.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, error: IOException) = result.resumeWith(Result.failure(error))

        override fun onResponse(call: Call, response: Response) {
            result.resumeWith(runCatching { response.use(read) })
        }
    })
}

private fun Response.coverExpiry(): Long {
    val policy = cacheControl
    if (code != 200 || policy.noStore || policy.noCache || policy.isPrivate || header("Vary") == "*" || header("Set-Cookie") != null) return 0
    val now = System.currentTimeMillis()
    val expires = when {
        policy.maxAgeSeconds >= 0 -> now + (policy.maxAgeSeconds - (header("Age")?.toLongOrNull() ?: 0L)) * 1000L
        header("Expires") != null -> headers.getDate("Expires")?.time ?: 0L
        else -> now + 6 * 60 * 60_000L
    }
    return minOf(expires, now + 24 * 60 * 60_000L)
}

private fun DiskCache.readCover(key: String): SourceResult? {
    val snapshot = openSnapshot(key) ?: return null
    val expires = try {
        fileSystem.read(snapshot.metadata) { readLong() }
    } catch (_: IOException) {
        0L
    }
    if (expires > System.currentTimeMillis()) {
        return SourceResult(ImageSource(snapshot.data, fileSystem, key, snapshot), null, DataSource.DISK)
    }
    snapshot.close()
    remove(key)
    return null
}

private fun DiskCache.writeCover(key: String, data: ByteArray, expires: Long) {
    val editor = try { openEditor(key) } catch (_: IOException) { null } ?: return
    try {
        fileSystem.write(editor.metadata) { writeLong(expires) }
        fileSystem.write(editor.data) { write(data) }
        editor.commit()
    } catch (_: IOException) {
        runCatching { editor.abort() }
    }
}

/**
 * Coil fetcher for `idjimg://` plugin image refs (iOS PluginMedia.load).
 * Address authorization is gone: covers/posters/comic pages load directly from
 * any http/https address — private/LAN hosts, userinfo, undeclared domains and
 * non-standard ports included, on every redirect hop — with no consent dialog
 * and no private-resolution refusal. The only remaining gate is that the
 * plugin itself is installed and enabled. Fetches run on PluginImageHttp's own
 * client (no TVBoxPictureGuard DNS/interceptor filtering; that guard stays on
 * Coil's global client for TVBox/bare covers). Allowed headers only, no
 * cookies, ≤30 MB, transforms.
 */
class PluginImageFetcher(private val ref: String, private val options: Options, private val loader: ImageLoader) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val r = PluginMedia.parse(ref) ?: error("图片地址无效")
        val plugin = IdjApp.instance.plugins.plugins.firstOrNull { it.id == r.plugin && it.enabled } ?: error("插件未启用")
        var url = r.url.toHttpUrlOrNull() ?: error("图片地址无效")
        val kind = CoverCrypto.kind(r.url)
        val disk = if ((plugin.type == "video" || plugin.type == "shortdrama") && !plugin.adult && !r.userAction &&
            r.transform == null && kind == CoverCrypto.Kind.plain && url.username.isEmpty() && url.password.isEmpty()
        ) loader.diskCache else null
        val cacheKey = if (disk == null) "" else "poster:${plugin.version}:${plugin.entryHash}:$ref"
        if (disk != null && options.diskCachePolicy.readEnabled) disk.readCover(cacheKey)?.let { return it }
        if (!options.networkCachePolicy.readEnabled) throw IOException("封面未缓存")
        var expires = 0L
        var bytes: ByteArray? = null
        for (hop in 0..5) {
            val http = PluginImageHttp.clientForAuthorizedUrl(url)
            var next: String? = null
            var lastError: Exception? = null
            for (attempt in 0..2) {
                bytes = null
                try {
                    val b = okhttp3.Request.Builder().url(url)
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
                        .header("Accept", com.iduanju.jiebudiao.data.CoverImageFormat.accept())
                    r.headers.forEach { (k, v) -> if (k.lowercase() in com.iduanju.jiebudiao.core.plugin.PluginOut.allowedHeaders) b.header(k, v) }
                    var challenge = false
                    http.newCall(b.build()).readResponse { resp ->
                        if (resp.isRedirect) {
                            next = resp.header("Location")?.let { url.resolve(it)?.toString() } ?: error("跳转地址无效")
                            return@readResponse
                        }
                        if (!resp.isSuccessful) error("图片 HTTP ${resp.code} · ${url.host}")
                        val body = resp.body ?: error("图片响应为空")
                        val data = body.readCoverBytes()
                        val type = resp.header("Content-Type").orEmpty().lowercase()
                        val head = String(data, 0, minOf(data.size, 64), Charsets.UTF_8).lowercase()
                        challenge = type.contains("text/html") || head.contains("<!doctype") || head.contains("<html")
                        if (!challenge) {
                            bytes = data
                            if (disk != null && hop == 0 && type.startsWith("image/") && data.isNotEmpty()) expires = resp.coverExpiry()
                        }
                    }
                    if (next != null || bytes != null) break
                    if (challenge && attempt == 2) error("图片源返回验证页 · ${url.host}")
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    lastError = e
                    if (attempt == 2) throw e
                }
            }
            if (next != null) {
                url = next.toHttpUrlOrNull() ?: error("跳转地址无效")
                continue
            }
            if (bytes != null) break
            throw lastError ?: error("图片加载失败 · ${url.host}")
        }
        var data = bytes ?: error("跳转过多")
        currentCoroutineContext().ensureActive()
        if (disk != null && options.diskCachePolicy.writeEnabled && expires > System.currentTimeMillis()) {
            disk.writeCover(cacheKey, data, expires)
        }
        val t = r.transform
        if (t != null) {
            when (t.optString("type")) {
                "aes" -> data = PluginMedia.aes(t, data)
                "xor" -> data = PluginMedia.xor(t, data)
                "hex" -> data = PluginMedia.hex(data)
                "stripes" -> {
                    val bmp = unscrambleBitmap(data, t.optInt("segments"))
                    if (bmp != null) {
                        return DrawableResult(BitmapDrawable(options.context.resources, bmp), false, DataSource.NETWORK)
                    }
                }
            }
        } else {
            if (kind != CoverCrypto.Kind.plain) data = CoverCrypto.decrypt(data, kind)
        }
        return SourceResult(ImageSource(Buffer().write(data), options.context), null, DataSource.NETWORK)
    }

    private fun unscrambleBitmap(data: ByteArray, n: Int): Bitmap? {
        if (n <= 1) return null
        val src = BitmapFactory.decodeByteArray(data, 0, data.size) ?: error("图片无法解码")
        val plan = PluginMedia.stripes(src.height, n)
        if (plan.isEmpty()) return src
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        for ((sy, dy, h) in plan) c.drawBitmap(src, Rect(0, sy, src.width, sy + h), Rect(0, dy, src.width, dy + h), null)
        src.recycle()
        return out
    }

    class Factory : Fetcher.Factory<android.net.Uri> {
        override fun create(data: android.net.Uri, options: Options, imageLoader: ImageLoader): Fetcher? =
            if (data.scheme == "idjimg") PluginImageFetcher(data.toString(), options, imageLoader) else null
    }
}
