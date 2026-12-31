package com.iduanju.jiebudiao.core.tvbox

import com.iduanju.jiebudiao.core.util.Bytes
import com.iduanju.jiebudiao.core.util.replaceAtomically
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** Stale-while-revalidate store for home / category / live texts: one folder per owner, plain files, bounded. */
class TVBoxCache(private val dir: File, private val maxBytes: Long = 48L shl 20) {
    class Hit(val text: String, val at: Long) { val age: Long get() = System.currentTimeMillis() - at }

    private val memory = object : LinkedHashMap<String, Hit>(32, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Hit>) = size > 24 }
    private val locks = Array(64) { Any() }
    private fun lock(owner: String) = locks[owner.hashCode() and locks.lastIndex]

    fun trimMemory() = synchronized(memory) { memory.clear() }
    private val written = AtomicLong()
    private val trimInterval = (maxBytes / 12).coerceIn(1L, 4L shl 20)

    private fun file(owner: String, key: String) = File(File(dir, owner.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(40)), Bytes.hex(Bytes.md5(key)))

    fun get(owner: String, key: String): Hit? {
        val id = "$owner|$key"
        return synchronized(lock(owner)) {
            synchronized(memory) { memory[id] }?.let { return@synchronized it }
            val f = file(owner, key)
            val hit = if (f.isFile) runCatching { Hit(f.readText(), f.lastModified()) }.getOrNull() else null
            if (hit != null && small(hit.text)) synchronized(memory) { memory[id] = hit }
            hit
        }
    }

    /** Larger texts (big live lists) are read from disk each time. */
    private fun small(text: String) = text.length < 1 shl 20

    fun put(owner: String, key: String, text: String) {
        val hit = Hit(text, System.currentTimeMillis())
        val f = file(owner, key)
        val bytes = synchronized(lock(owner)) {
            synchronized(memory) { if (small(text)) memory["$owner|$key"] = hit else memory.remove("$owner|$key") }
            runCatching { f.replaceAtomically { it.writeText(text) }; f.length() }.getOrDefault(0L)
        }
        if (written.addAndGet(bytes) >= trimInterval && written.getAndSet(0L) >= trimInterval) trim()
    }

    fun clear(owner: String) {
        synchronized(lock(owner)) {
            synchronized(memory) { memory.keys.removeAll { it.startsWith("$owner|") } }
            file(owner, "").parentFile?.deleteRecursively()
        }
    }

    private data class CachedFile(val file: File, val size: Long, val modified: Long)

    @Synchronized
    fun trim() {
        val files = dir.walkTopDown().filter { it.isFile && it.extension != "part" }
            .map { CachedFile(it, it.length(), it.lastModified()) }.toList()
        var total = files.sumOf { it.size }
        if (total <= maxBytes) return
        for ((file, size, modified) in files.sortedBy { it.modified }) {
            if (file.lastModified() == modified && file.delete()) total -= size
            if (total <= maxBytes) break
        }
    }
}
