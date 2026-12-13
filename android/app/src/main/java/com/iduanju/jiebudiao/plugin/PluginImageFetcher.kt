package com.iduanju.jiebudiao.plugin

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.data.readCoverBytes
import com.iduanju.jiebudiao.core.plugin.PluginImageHttp
import com.iduanju.jiebudiao.core.plugin.PluginMedia
import com.iduanju.jiebudiao.core.util.NetGuard
import okio.Buffer
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Coil fetcher for `idjimg://` plugin image refs (iOS PluginMedia.load): per-hop
 * domain-whitelist OR granted-exact-endpoint check (PluginStore.MediaPolicy,
 * re-fetched every hop so revocation applies to the next request/redirect),
 * allowed headers only, no cookies, ≤30 MB, transforms. A declared-but-ungranted
 * endpoint prompts only for a user-action ref (comic/novel chapter images the
 * user explicitly opened, PluginMedia.Ref.userAction); list/detail covers carry
 * no such mark, so opening a list can never pop the consent dialog — the cover
 * is refused until a user-action path grants the endpoint (SPEC §2.1).
 * Undeclared / private /异 IP/端口 targets never prompt and are refused.
 */
class PluginImageFetcher(private val ref: String, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val r = PluginMedia.parse(ref) ?: error("图片地址无效")
        val store = IdjApp.instance.plugins
        store.mediaPolicy(r.plugin) ?: error("插件未启用")
        suspend fun check(u: okhttp3.HttpUrl) {
            if ((u.scheme != "https" && u.scheme != "http") ||
                u.encodedUsername.isNotEmpty() || u.encodedPassword.isNotEmpty()) {
                error("图片域名未授权：${u.host}")
            }
            // Fresh policy per hop: grant/revoke/disable since the last hop counts now.
            var policy = store.mediaPolicy(r.plugin) ?: error("插件未启用")
            if (!policy.allows(u)) {
                val pName = store.manifest(r.plugin)?.name ?: r.plugin
                if (NetGuard.isIPLiteral(u.host)) {
                    // Endpoint channel: only an exact manifest declaration may prompt,
                    // and only on a user-action ref — a cover/list image (or a cover
                    // redirect landing on the endpoint) is refused without a dialog.
                    val endpoint = policy.declaredEndpoint(u)
                        ?: error("图片端点未授权：${u.scheme}://${u.host}:${u.port}")
                    if (!r.userAction) error("图片端点未授权：${endpoint.canonical}")
                    val approved = com.iduanju.jiebudiao.ui.components.DomainAuthHost.requestEndpointApprovalSuspend(
                        pluginId = r.plugin,
                        pluginName = pName,
                        canonical = endpoint.canonical,
                        isAlreadyAllowed = { store.isGrantedEndpoint(r.plugin, u) },
                    )
                    // Persist before loading; grantEndpoint re-checks the declaration.
                    if (!approved || !store.grantEndpoint(r.plugin, endpoint.canonical)) {
                        error("图片端点未授权：${endpoint.canonical}")
                    }
                } else {
                    com.iduanju.jiebudiao.ui.components.DomainAuthHost.requestApprovalSuspend(
                        pluginId = r.plugin,
                        pluginName = pName,
                        rawHost = u.host,
                        isAlreadyAllowed = { store.mediaPolicy(r.plugin)?.allows(u) == true },
                        onGrant = { ruleText -> store.addDomain(r.plugin, ruleText) },
                    )
                }
                policy = store.mediaPolicy(r.plugin) ?: error("插件未启用")
            }
            if (!policy.allows(u)) {
                error("图片域名未授权：${u.host}")
            }
            // Endpoint hosts are strict public IPv4 literals (no DNS to rebind);
            // domain hosts still get the resolution check on every hop.
            if (!NetGuard.isIPLiteral(u.host)) {
                NetGuard.resolvesBlockedDetail(u.host)?.let { detail ->
                    error("图片域名未授权：${u.host}（$detail）")
                }
            }
        }
        var url = r.url.toHttpUrlOrNull() ?: error("图片地址无效")
        var bytes: ByteArray? = null
        for (hop in 0..5) {
            check(url)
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
                    http.newCall(b.build()).execute().use { resp ->
                        if (resp.isRedirect) {
                            next = resp.header("Location")?.let { url.resolve(it)?.toString() } ?: error("跳转地址无效")
                            return@use
                        }
                        if (!resp.isSuccessful) error("图片 HTTP ${resp.code} · ${url.host}")
                        val body = resp.body ?: error("图片响应为空")
                        val data = body.readCoverBytes()
                        val type = resp.header("Content-Type").orEmpty().lowercase()
                        val head = data.take(64).toByteArray().toString(Charsets.UTF_8).lowercase()
                        challenge = type.contains("text/html") || head.contains("<!doctype") || head.contains("<html")
                        if (!challenge) bytes = data
                    }
                    if (next != null || bytes != null) break
                    if (challenge && attempt == 2) error("图片源返回验证页 · ${url.host}")
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    if (attempt == 2) throw e
                }
            }
            if (next != null) {
                url = next!!.toHttpUrlOrNull() ?: error("跳转地址无效")
                continue
            }
            if (bytes != null) break
            throw lastError ?: error("图片加载失败 · ${url.host}")
        }
        var data = bytes ?: error("跳转过多")
        val t = r.transform
        if (t != null) {
            when (t.optString("type")) {
                "aes" -> data = PluginMedia.aes(t, data)
                "xor" -> data = PluginMedia.xor(t, data)
                "stripes" -> {
                    val bmp = unscrambleBitmap(data, t.optInt("segments"))
                    if (bmp != null) {
                        return DrawableResult(BitmapDrawable(options.context.resources, bmp), false, DataSource.NETWORK)
                    }
                }
            }
        } else {
            val ck = com.iduanju.jiebudiao.core.huangguo.CoverCrypto.kind(r.url)
            if (ck != com.iduanju.jiebudiao.core.huangguo.CoverCrypto.Kind.plain) {
                data = com.iduanju.jiebudiao.core.huangguo.CoverCrypto.decrypt(data, ck)
            }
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
            if (data.scheme == "idjimg") PluginImageFetcher(data.toString(), options) else null
    }
}
