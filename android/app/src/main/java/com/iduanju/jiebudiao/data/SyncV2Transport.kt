package com.iduanju.jiebudiao.data

import com.iduanju.jiebudiao.core.sync.SyncV2Manifest
import com.iduanju.jiebudiao.core.sync.SyncV2Segment
import java.io.Closeable
import okhttp3.HttpUrl

/**
 * 同步 v2 的远端读写（规格「路径与兼容」）：`sync2/manifest.json`、`sync2/manifest.previous.json`、
 * `sync2/blobs/<sha256>`；`sync.idjbackup` 只读兼容。
 */
internal interface SyncV2Transport {
    fun acquireWriteLock(): Closeable?

    /** 当前 manifest；404 返回 null。 */
    suspend fun getManifest(): RemoteSnapshot?

    /** 前一代 manifest；404 返回 null。 */
    suspend fun getPreviousManifest(): RemoteSnapshot?

    /** 段压缩 blob；404 返回 null。 */
    suspend fun getBlob(segment: SyncV2Segment): ByteArray?

    /** 写入段 blob；412 返回 false（整轮重来）。 */
    fun putBlob(sha256: String, bytes: ByteArray): Boolean

    /** 写入 `sync2/` 下的文件；412 返回 false。 */
    fun putFile(relative: String, bytes: ByteArray, precondition: UploadPrecondition): Boolean

    /** 删除不再被两代 manifest 引用的 blob；404 不算失败。 */
    fun deleteBlob(sha256: String, currentTag: String?)

    /** v1 单文件归档（只读回退）；404 返回 null。 */
    suspend fun getV1(): RemoteSnapshot?
}

/** WebDAV 实现：路径由「服务器 + 远程目录」拼出，鉴权与重定向沿用 [WebDAVSync] 的同一个请求器。 */
internal class WebDavSyncV2Transport(private val target: WebDAVSync.Target) : SyncV2Transport {
    private var foldersReady = false
    private val syncFolder = collectionUrl(listOf("sync2"))
    private var lockToken: String? = null

    override fun acquireWriteLock(): Closeable? {
        check(lockToken == null)
        val response = WebDAVSync.executeSameHost(
            syncFolder, "LOCK", target.authHeader, LOCK_BODY.toByteArray(),
            mapOf("Content-Type" to "application/xml; charset=utf-8", "Depth" to "infinity", "Timeout" to "Second-300"),
        )
        when (response.code) {
            400, 403, 405, 501 -> return null
            423 -> throw WebDAVSync.SyncException("其他设备正在同步，请稍后重试")
            200 -> Unit
            else -> throw WebDAVSync.SyncException("无法锁定云端同步目录（HTTP ${response.code}）")
        }
        val token = response.lockToken?.takeIf(LOCK_TOKEN::matches)
            ?: throw WebDAVSync.SyncException("服务器未返回有效的 WebDAV 写锁，请稍后重试")
        lockToken = token
        return Closeable {
            lockToken = null
            val released = runCatching {
                WebDAVSync.executeSameHost(syncFolder, "UNLOCK", target.authHeader, headers = mapOf("Lock-Token" to token)).code == 204
            }.getOrDefault(false)
            if (!released) android.util.Log.w("WebDAVSync", "云端同步目录解锁未确认")
        }
    }

    override suspend fun getManifest(): RemoteSnapshot? = readFile(SyncV2Manifest.MANIFEST_PATH)

    override suspend fun getPreviousManifest(): RemoteSnapshot? = readFile(SyncV2Manifest.PREVIOUS_PATH)

    override suspend fun getBlob(segment: SyncV2Segment): ByteArray? = readFile(
        "${SyncV2Manifest.BLOBS_DIR}/${segment.sha256}", segment.bytes + segment.bytes / 64 + 65536L,
    )?.bytes

    override fun putBlob(sha256: String, bytes: ByteArray): Boolean {
        if (lockToken == null) ensureFolders()
        return writeFile("${SyncV2Manifest.BLOBS_DIR}/$sha256", bytes, null)
    }

    override fun putFile(relative: String, bytes: ByteArray, precondition: UploadPrecondition): Boolean = writeFile(relative, bytes, precondition)

    override fun deleteBlob(sha256: String, currentTag: String?) {
        val token = checkNotNull(lockToken)
        val condition = if (currentTag == null) "<$syncFolder> ($token)"
            else "<${fileUrl(SyncV2Manifest.MANIFEST_PATH)}> ($token [$currentTag])"
        val response = WebDAVSync.executeSameHost(
            fileUrl("${SyncV2Manifest.BLOBS_DIR}/$sha256"), "DELETE", target.authHeader,
            headers = mapOf("If" to condition, "Cache-Control" to "no-cache"),
        )
        if (response.code != 200 && response.code != 204 && response.code != HTTP_NOT_FOUND) {
            throw WebDAVSync.SyncException("删除云端同步段失败（HTTP ${response.code}）")
        }
    }

    override suspend fun getV1(): RemoteSnapshot? = WebDAVSync.getFile(target)

    private suspend fun readFile(relative: String, maxBytes: Long = 256L shl 10): RemoteSnapshot? {
        val response = WebDAVSync.getSameHost(fileUrl(relative), target.authHeader, maxBytes)
        when {
            response.code == HTTP_NOT_FOUND -> return null
            response.code == HTTP_UNAUTHORIZED || response.code == HTTP_FORBIDDEN ->
                throw WebDAVSync.SyncException("WebDAV 鉴权失败（${response.code}），请检查账号与应用专用密码")
            response.code != 200 -> throw WebDAVSync.SyncException("读取云端同步文件失败（HTTP ${response.code}）")
        }
        return RemoteSnapshot(response.body, response.etag?.takeIf(STRONG_ETAG::matches))
    }

    private fun writeFile(relative: String, bytes: ByteArray, precondition: UploadPrecondition?): Boolean {
        val headers = linkedMapOf("Content-Type" to "application/octet-stream")
        lockToken?.let {
            headers["If"] = "<$syncFolder> ($it)"
            headers["Cache-Control"] = "no-cache"
        }
        when (precondition) {
            is UploadPrecondition.IfMatch -> headers["If-Match"] = precondition.etag
            UploadPrecondition.IfAbsent -> headers["If-None-Match"] = "*"
            UploadPrecondition.Locked -> checkNotNull(lockToken)
            null -> Unit
        }
        val response = WebDAVSync.executeSameHost(fileUrl(relative), "PUT", target.authHeader, bodyBytes = bytes, headers = headers)
        if (response.code == HTTP_PRECONDITION_FAILED) return false
        if (response.code == HTTP_UNAUTHORIZED || response.code == HTTP_FORBIDDEN) {
            throw WebDAVSync.SyncException("WebDAV 鉴权失败（${response.code}），请检查账号与应用专用密码")
        }
        if (response.code != 200 && response.code != 201 && response.code != 204) throw WebDAVSync.SyncException("写入云端同步文件失败（HTTP ${response.code}）")
        return true
    }

    /** 首次写入前建 `sync2/` 与 `sync2/blobs/`；已存在（405）忽略。 */
    private fun ensureFolders() {
        if (foldersReady) return
        createCollection(listOf("sync2"))
        createCollection(listOf("sync2", "blobs"))
        foldersReady = true
    }

    private fun createCollection(segments: List<String>) {
        val response = WebDAVSync.executeSameHost(collectionUrl(segments), "MKCOL", target.authHeader)
        if (response.code == HTTP_UNAUTHORIZED || response.code == HTTP_FORBIDDEN) {
            throw WebDAVSync.SyncException("WebDAV 鉴权失败（${response.code}），请检查账号与应用专用密码")
        }
        if (response.code !in listOf(200, 201, 204, 405)) {
            throw WebDAVSync.SyncException("创建云端同步目录失败（HTTP ${response.code}）")
        }
    }

    private fun collectionUrl(extra: List<String>): HttpUrl = buildUrl(extra, trailingSlash = true)

    private fun fileUrl(relative: String): HttpUrl = buildUrl(relative.split('/'), trailingSlash = false)

    private fun buildUrl(extra: List<String>, trailingSlash: Boolean): HttpUrl {
        val builder = target.baseUrl.newBuilder()
        target.folderSegments.forEach { builder.addPathSegment(it) }
        extra.filter { it.isNotEmpty() }.forEach { builder.addPathSegment(it) }
        if (trailingSlash) builder.addPathSegment("")
        return builder.build()
    }

    private companion object {
        const val LOCK_BODY = """<lockinfo xmlns="DAV:"><lockscope><exclusive/></lockscope><locktype><write/></locktype></lockinfo>"""
        val LOCK_TOKEN = Regex("<[a-zA-Z][a-zA-Z0-9+.-]*:[^<>\\s]+>")
        val STRONG_ETAG = Regex("\"[!#-~]*\"")
        const val HTTP_NOT_FOUND = 404
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_FORBIDDEN = 403
        const val HTTP_PRECONDITION_FAILED = 412
    }
}
