package com.iduanju.jiebudiao.core.tvbox

import com.iduanju.jiebudiao.core.util.Bytes
import com.iduanju.jiebudiao.core.util.ProviderException
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files

/** A validated snapshot. No files are published until every script has been read within budget. */
class PythonImport private constructor(
    val fileName: String, val title: String, val json: String, private val copies: Map<String, ByteArray>,
) {
    class Entry(val name: String, val open: () -> InputStream)

    /** Called on the store's single disk writer. Publish complete copies, preserving old configs' bytes. */
    fun saveScripts(localDir: File) {
        val dir = localDir.canonicalFile
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("无法创建 Python 脚本目录")
        for ((name, bytes) in copies) {
            val target = File(dir, name)
            if (target.canonicalFile != target) throw IOException("Python 脚本路径无效：$name")
            if (target.exists()) {
                if (!target.isFile || target.length() != bytes.size.toLong() ||
                    !target.inputStream().use { TVBoxNet.capped(it, bytes.size) }.contentEquals(bytes)
                ) throw IOException("本地 Python 脚本内容不匹配：$name")
                continue
            }
            val tmp = File.createTempFile("copy-", ".tmp", dir)
            try {
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(target)) throw IOException("无法保存 Python 脚本：$name")
            } finally {
                tmp.delete()
            }
        }
    }

    companion object {
        private const val MAX_COUNT = 100
        private const val MAX_DIRECTORY_ENTRIES = 10_000
        private const val MAX_FILE = 4 * 1024 * 1024
        private const val MAX_TOTAL = 12 * 1024 * 1024
        private val generatedName = Regex("tvbpy-[0-9a-f]{64}\\.py", RegexOption.IGNORE_CASE)

        /** Flat names keep scripts in local-file backups. Normal attachments must never replace them. */
        fun isReservedName(name: String) = generatedName.matches(name)

        fun scan(path: String): PythonImport {
            val input = File(path.trim())
            if (!input.isAbsolute) throw ProviderException.invalid("请输入 Python 文件夹的绝对路径")
            val dir = input.canonicalFile
            if (!dir.isDirectory || !dir.canRead()) throw ProviderException.invalid("Python 文件夹不存在或不可读")
            val entries = mutableListOf<Entry>()
            var total = 0
            Files.newDirectoryStream(dir.toPath()).use { children ->
                for (path in children) {
                    total++
                    validateEnumerationCounts(total, entries.size)
                    val file = path.toFile()
                    if (isScript(file.name) && !file.isHidden && file.isFile && file.canonicalFile == file) {
                        entries += Entry(file.name) {
                            if (!file.canRead() || file.canonicalFile != file) throw IOException("脚本不可读：${file.name}")
                            file.inputStream()
                        }
                        validateEnumerationCounts(total, entries.size)
                    }
                }
            }
            return folder(dir.path, dir.name.ifEmpty { dir.path }, entries.asSequence())
        }

        /** Validate provider enumeration independently of Android so the safety caps are unit-testable. */
        fun validateEnumerationCounts(totalEntries: Int, eligibleEntries: Int, reportedTotalCount: Int? = null) {
            if (totalEntries > MAX_DIRECTORY_ENTRIES) throw ProviderException.invalid("Python 文件夹直接条目最多 $MAX_DIRECTORY_ENTRIES 个")
            if (eligibleEntries > MAX_COUNT) throw ProviderException.invalid("Python 脚本最多 $MAX_COUNT 个")
            // Android ContentResolver.EXTRA_TOTAL_COUNT documents only -1 as "unknown".
            if (reportedTotalCount != null && reportedTotalCount != -1 &&
                (reportedTotalCount < 0 || reportedTotalCount != totalEntries)
            ) {
                throw IOException("Python 文件夹内容已变化，请重新导入")
            }
        }

        fun folder(source: String, displayName: String, entries: Sequence<Entry>): PythonImport =
            prepare("folder:$source", displayName, entries.filter { isScript(it.name) })

        fun single(uri: String, entry: Entry): PythonImport {
            if (!isScript(entry.name)) throw ProviderException.invalid("请选择可见的 .py 脚本（不含 __init__.py）")
            return prepare("file:$uri", entry.name, sequenceOf(entry))
        }

        private fun isScript(name: String) = name.endsWith(".py", true) && !name.startsWith('.') &&
            !name.equals("__init__.py", true) && name.dropLast(3).isNotBlank() && '/' !in name

        private fun prepare(source: String, displayName: String, entries: Sequence<Entry>): PythonImport {
            val scripts = entries.take(MAX_COUNT + 1).toList()
            if (scripts.isEmpty()) throw ProviderException.invalid("文件夹中没有可导入的 .py 脚本")
            if (scripts.size > MAX_COUNT) throw ProviderException.invalid("Python 脚本最多 $MAX_COUNT 个")
            val sourceId = RepoRecord.id(source)
            val names = mutableSetOf<String>()
            val keys = mutableSetOf<String>()
            val sites = JSONArray()
            val copies = mutableMapOf<String, ByteArray>()
            var remaining = MAX_TOTAL
            for (entry in scripts.sortedBy { it.name.lowercase() }) {
                val nameId = if (entry.name != entry.name.trim()) {
                    Bytes.hex(Bytes.md5(entry.name)).take(12)
                } else RepoRecord.id(entry.name)
                val key = "$sourceId-$nameId"
                if (!names.add(entry.name.lowercase()) || !keys.add(key)) throw ProviderException.invalid("Python 脚本重名：${entry.name}")
                val bytes = read(entry, remaining)
                remaining -= bytes.size
                val name = "tvbpy-${Bytes.hex(Bytes.sha256(bytes))}.py"
                copies[name] = bytes
                sites.put(JSONObject().put("key", key).put("name", entry.name.dropLast(3)).put("type", 3)
                    .put("api", "clan://localhost/$name"))
            }
            val json = JSONObject().put("sites", sites).toString()
            return PythonImport("python-$sourceId.json", "Python · $displayName", json, copies)
        }

        // Provider sizes can be missing or stale. Probe at most one byte past the remaining limit.
        private fun read(entry: Entry, remaining: Int): ByteArray {
            val limit = minOf(MAX_FILE, remaining)
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            try {
                entry.open().use { input ->
                    while (true) {
                        val n = input.read(buffer, 0, minOf(buffer.size, limit - out.size() + 1))
                        if (n < 0) break
                        if (n == 0) throw IOException("读取中断")
                        if (out.size() + n > limit) {
                            if (limit == MAX_FILE) throw ProviderException.invalid("Python 脚本超过 4 MiB：${entry.name}")
                            throw ProviderException.invalid("Python 脚本总大小超过 12 MiB")
                        }
                        out.write(buffer, 0, n)
                    }
                }
            } catch (e: IOException) {
                throw IOException("无法读取 Python 脚本：${entry.name}", e)
            }
            if (out.size() == 0) throw ProviderException.invalid("Python 脚本为空：${entry.name}")
            return out.toByteArray()
        }
    }
}
