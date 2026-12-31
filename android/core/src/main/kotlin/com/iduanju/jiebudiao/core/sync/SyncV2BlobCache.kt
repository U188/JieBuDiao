package com.iduanju.jiebudiao.core.sync

import com.iduanju.jiebudiao.core.util.isAtomicWritePart
import com.iduanju.jiebudiao.core.util.replaceAtomically
import java.io.File

/**
 * 本地 blob 缓存（规格「本地缓存」）：目录里一个段一个文件，文件名是段原始字节的 SHA-256，
 * 内容是**未压缩**段原始字节。读取时核对文件名哈希、内容哈希与 manifest 的 `bytes`，
 * 损坏按未命中处理并覆盖；写入原子化。
 */
class SyncV2BlobCache(private val root: File) {

    /** 命中返回原始字节；文件名/内容/长度任一不符都删除该文件并返回 null。 */
    fun read(sha256: String, bytes: Long): ByteArray? {
        if (!SyncV2Hash.isDigest(sha256) || bytes !in 0L..IdjsFileSet.MAX_SEGMENT_BYTES) return null
        val file = File(root, sha256)
        if (!file.isFile) return null
        val content = if (file.length() != bytes) null else runCatching { file.readBytes() }.getOrNull()
        if (content == null || content.size.toLong() != bytes || SyncV2Hash.of(content) != sha256) {
            file.delete()
            return null
        }
        return content
    }

    /** 写入段原始字节并返回其哈希；已存在时必须内容哈希一致才复用，同长度但内容不同会覆盖。 */
    fun store(content: ByteArray): String {
        val sha256 = SyncV2Hash.of(content)
        val target = File(root, sha256)
        if (target.isFile && target.length() == content.size.toLong() && runCatching { SyncV2Hash.of(target.readBytes()) }.getOrNull() == sha256) {
            return sha256
        }
        target.replaceAtomically { it.writeBytes(content) }
        return sha256
    }

    /** 目录里现有的段哈希（供规划时判断缓存是否可能命中；命中与否仍以 [read] 为准）。 */
    fun hashes(): Set<String> =
        root.list()?.filter { SyncV2Hash.isDigest(it) }?.toSet().orEmpty()

    private val localRefs = File(root, "local.refs")

    private fun expired(file: File, cutoff: Long): Boolean =
        (file.isAtomicWritePart() || file.name.endsWith(".tmp")) && file.isFile && file.lastModified() in 1L..cutoff

    fun rememberExport(hashes: Set<String>) {
        if (localRefs.isFile && localRefs.readLines().toSet() == hashes) return
        localRefs.replaceAtomically { it.writeText(hashes.joinToString("\n")) }
    }

    fun preserveLegacyExports() {
        if (!localRefs.exists()) rememberExport(hashes())
    }

    fun trimIfNeeded(remote: Set<String>, budget: Long = 128L shl 20) {
        val cutoff = System.currentTimeMillis() - 24 * 3600_000L
        val files = root.listFiles() ?: return
        val size = files.sumOf { file ->
            when {
                SyncV2Hash.isDigest(file.name) -> file.length()
                expired(file, cutoff) -> file.length().also { file.delete() }
                else -> 0L
            }
        }
        if (!localRefs.isFile || size <= budget) return
        val local = localRefs.readLines()
        if (local.all(SyncV2Hash::isDigest)) prune(remote + local)
    }

    /** 缓存剪枝：只保留 [keep] 里引用的段；其余在容量压力下清理，不影响正确性。 */
    fun prune(keep: Set<String>) {
        val cutoff = System.currentTimeMillis() - 24 * 3600_000L
        root.listFiles()?.forEach { file ->
            val name = file.name
            if (expired(file, cutoff) || (SyncV2Hash.isDigest(name) && name !in keep)) file.delete()
        }
    }
}
