package com.iduanju.jiebudiao.plugin

import android.content.SharedPreferences
import com.iduanju.jiebudiao.data.AppBackup.BackupException
import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

internal class PluginRestoreBatch(files: File) {
    private val batch = File(files, "$DIRECTORY/${UUID.randomUUID()}")
    val incoming = File(batch, "incoming")
    private val root = File(files, "plugins")
    var published = false
        private set

    fun validate() {
        for (source in incoming.files()) {
            val target = File(root, source.relativeTo(incoming).path)
            val directory = requireNotNull(target.parentFile)
            if ((directory.exists() && !directory.isDirectory) || (target.exists() && !target.isFile)) {
                throw BackupException("无法写入插件目录")
            }
            try {
                when (source.name) {
                    "storage.json" -> JSONObject(source.readText())
                    "cookies.json" -> JSONArray(source.readText())
                }
            } catch (_: Exception) {
                throw BackupException("插件数据损坏：${source.name}")
            }
        }
    }

    fun publish(prefs: SharedPreferences, editor: SharedPreferences.Editor, settingsKey: String? = null) {
        val previous = listOfNotNull(PluginStore.KEY, COMMITTED, settingsKey).associateWith { prefs.getString(it, null) }
        try {
            for (source in incoming.files()) {
                val path = source.relativeTo(incoming).path
                val target = File(root, path)
                if (target.exists()) {
                    val backup = File(batch, "old/$path")
                    backup.parentFile?.mkdirs()
                    if (!target.isFile || !target.renameTo(backup)) throw BackupException("无法保留原插件文件")
                } else {
                    val marker = File(batch, "added/$path")
                    marker.parentFile?.mkdirs()
                    if (!marker.createNewFile()) throw BackupException("无法记录新增插件文件")
                    target.parentFile?.mkdirs()
                }
                if (!source.renameTo(target)) throw BackupException("无法还原插件文件")
            }
            try {
                published = editor.putString(COMMITTED, batch.name).commit()
                if (!published) throw BackupException("无法保存插件列表")
            } catch (failure: Exception) {
                val revert = prefs.edit()
                previous.forEach { (key, value) -> revert.putString(key, value) }
                if (!revert.commit()) throw BackupException("插件索引回退未确认，请检查存储空间")
                throw failure
            }
        } finally {
            if (!published) rollback(batch, root)
            batch.deleteRecursively()
        }
    }

    fun discardStaging() {
        incoming.deleteRecursively()
        batch.delete()
    }

    companion object {
        const val COMMITTED = "stv.plugins.restoreBatch"
        private const val DIRECTORY = "plugin-restore"

        fun recover(files: File, prefs: SharedPreferences, discardStaging: Boolean = true) {
            val batches = File(files, DIRECTORY).listFiles() ?: return
            val committed = prefs.getString(COMMITTED, null)
            for (batch in batches) {
                if (!discardStaging && !File(batch, "old").exists() && !File(batch, "added").exists()) continue
                if (batch.name != committed) rollback(batch, File(files, "plugins"))
                if (!batch.deleteRecursively()) throw BackupException("无法清理上次插件恢复记录")
            }
        }

        private fun rollback(batch: File, root: File) {
            val added = File(batch, "added")
            for (marker in added.files()) {
                val target = File(root, marker.relativeTo(added).path)
                if (target.exists() && !target.delete()) throw BackupException("无法撤销新增插件文件")
                target.parentFile?.takeIf { it != root && it.isDirectory }?.delete()
                if (!marker.delete()) throw BackupException("无法清理插件恢复记录")
            }
            val backups = File(batch, "old")
            for (backup in backups.files()) {
                val target = File(root, backup.relativeTo(backups).path)
                target.parentFile?.mkdirs()
                if (!backup.renameTo(target)) throw BackupException("无法恢复原插件文件")
            }
        }

        private fun File.files() = walkTopDown().onFail { _, failure -> throw failure }.filter { it.isFile }
    }
}
