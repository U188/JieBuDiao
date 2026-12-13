package com.iduanju.jiebudiao.tvbox

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import com.iduanju.jiebudiao.core.tvbox.PythonImport
import com.iduanju.jiebudiao.core.util.ProviderException
import java.io.IOException

/** Consume the picker grant now. Only the copied scripts and generated local config are needed later. */
internal fun ContentResolver.readPython(path: String, tree: Uri?, file: Uri?): PythonImport {
    if (listOf(path.isNotBlank(), tree != null, file != null).count { it } != 1) {
        throw ProviderException.invalid("请选择一个 Python 文件夹或 .py 文件")
    }
    try {
        return when {
            tree != null -> readTree(tree)
            file != null -> {
                if (!isPythonImportFileMime(getType(file))) throw ProviderException.invalid("请选择普通的 .py 文件")
                PythonImport.single(file.toString(), script(file, displayName(file)))
            }
            else -> PythonImport.scan(path)
        }
    } catch (e: SecurityException) {
        throw IOException("没有读取权限，请重新选择 Python 文件夹或文件", e)
    }
}

private fun Cursor.checkProviderStatus() {
    val status = extras
    if (status.getBoolean(DocumentsContract.EXTRA_LOADING) || !status.getString(DocumentsContract.EXTRA_ERROR).isNullOrBlank()) {
        throw IOException("未能完整读取 Python 文件或文件夹，请稍后重试")
    }
}

private fun ContentResolver.displayName(uri: Uri): String =
    query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        cursor.checkProviderStatus()
        val name = if (cursor.moveToFirst()) cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null
        cursor.checkProviderStatus()
        name
    }?.takeIf { it.isNotBlank() } ?: throw IOException("无法读取 Python 文件或文件夹名称")

private fun ContentResolver.script(uri: Uri, name: String) = PythonImport.Entry(name) {
    openInputStream(uri) ?: throw IOException("无法打开脚本：$name")
}

// SAF exposes the provider's document type, not a filesystem path or lstat metadata.
internal fun isPythonImportFileMime(mime: String?): Boolean {
    if (mime == null) return true // SAF may omit MIME; document URI grant and display name are available evidence.
    val normalized = mime.substringBefore(';').trim().lowercase()
    if (normalized.isEmpty() || normalized == Document.MIME_TYPE_DIR) return false
    if (normalized in setOf("application/x-symlink", "application/x-fifo", "application/x-socket",
            "application/x-device", "application/x-block-device", "application/x-character-device",
            "inode/directory", "inode/symlink", "inode/fifo", "inode/socket", "inode/blockdevice", "inode/chardevice",
            "vnd.android.document/directory", "application/vnd.android.document/directory")) return false
    return !normalized.startsWith("inode/") || normalized == "inode/regular"
}

private fun isVisibleScriptName(name: String) = name.endsWith(".py", true) && !name.startsWith('.') &&
    !name.equals("__init__.py", true) && name.dropLast(3).isNotBlank() && '/' !in name

private fun Cursor.reportedTotalCount(): Int? {
    val status = extras
    if (!status.containsKey(ContentResolver.EXTRA_TOTAL_COUNT)) return null
    val value = status.get(ContentResolver.EXTRA_TOTAL_COUNT) as? Int
        ?: throw IOException("Python 文件夹总数无效，请重新导入")
    if (value < 0 && value != -1) throw IOException("Python 文件夹总数无效，请重新导入")
    // Per Android ContentResolver documentation, -1 means that the total is unknown.
    return value
}

private fun ContentResolver.readTree(tree: Uri): PythonImport {
    val root = DocumentsContract.getTreeDocumentId(tree)
    val title = displayName(DocumentsContract.buildDocumentUriUsingTree(tree, root))
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, root)
    val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
    val cursor = query(children, columns, null, null, null) ?: throw IOException("无法列出 Python 文件夹内容")
    return cursor.use {
        cursor.checkProviderStatus()
        val expected = cursor.count
        PythonImport.validateEnumerationCounts(expected, 0, cursor.reportedTotalCount())
        val id = it.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)
        val name = it.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)
        val mime = it.getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)
        val entries = mutableListOf<PythonImport.Entry>()
        for (row in 0 until expected) {
            if (!cursor.moveToPosition(row)) throw IOException("未能完整读取 Python 文件夹，请稍后重试")
            if (!isPythonImportFileMime(cursor.getString(mime))) continue
            val label = cursor.getString(name) ?: throw IOException("无法读取文件名称")
            if (!isVisibleScriptName(label)) continue
            PythonImport.validateEnumerationCounts(expected, entries.size + 1)
            val child = cursor.getString(id) ?: throw IOException("无法读取文件编号")
            entries += script(DocumentsContract.buildDocumentUriUsingTree(tree, child), label)
        }
        if (cursor.count != expected) throw IOException("Python 文件夹内容已变化，请重新导入")
        cursor.checkProviderStatus()
        PythonImport.validateEnumerationCounts(expected, entries.size, cursor.reportedTotalCount())
        PythonImport.folder(tree.toString(), title, entries.asSequence())
    }
}
