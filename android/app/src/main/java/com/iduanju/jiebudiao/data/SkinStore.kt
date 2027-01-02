package com.iduanju.jiebudiao.data

import android.content.SharedPreferences
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.iduanju.jiebudiao.ui.theme.SkinDefinition
import com.iduanju.jiebudiao.ui.theme.SkinRegistry
import com.iduanju.jiebudiao.ui.theme.bundledSkins
import com.iduanju.jiebudiao.ui.theme.skinIdPattern
import java.io.File
import java.io.InputStream
import java.io.OutputStream

internal class SkinStore(
    private val directory: File,
    private val prefs: SharedPreferences,
    private val bundled: SkinRegistry = bundledSkins,
) {
    private var installed by mutableStateOf(emptyMap<String, SkinDefinition>())
    val definitions by derivedStateOf { bundled.definitions + installed.values.sortedBy { it.id } }
    var current by mutableStateOf(readSelection())
        private set

    private fun file(id: String) = File(directory, "$id.idjskin")

    private fun readLocal(id: String): SkinDefinition? {
        val source = file(id)
        if (!id.matches(skinIdPattern) || !source.isFile) return null
        val skin = try { bundled.readPackage(source) } catch (_: Exception) { return null }
        return skin.takeIf { it.id == id }
    }

    private fun load(id: String): SkinDefinition? = installed[id] ?: readLocal(id)?.also {
        installed = installed + (id to it)
    }

    fun loadCatalog() {
        val known = installed.keys + bundled.definitions.map { it.id }
        val additions = directory.listFiles().orEmpty().asSequence()
            .filter { it.extension == "idjskin" && it.nameWithoutExtension !in known }
            .mapNotNull { readLocal(it.nameWithoutExtension) }
            .associateBy { it.id }
        if (additions.isEmpty()) return
        synchronized(this) {
            installed = installed + additions.filterKeys { it !in installed && file(it).isFile }
        }
    }

    private fun readSelection(): SkinDefinition {
        val id = try { prefs.getString(SettingsStore.KEY_SKIN_ID, null) } catch (_: ClassCastException) { "" }
        val fallback = bundled.resolve(id)
        if (id == null || fallback.id == id) return fallback
        load(id)?.let { return it }
        android.util.Log.w("SkinStore", "本机皮肤缺失或无效，已恢复原版")
        save(fallback)
        return fallback
    }

    @Synchronized
    fun reloadSelection() {
        current = readSelection()
    }

    private fun save(skin: SkinDefinition) {
        prefs.edit().putString(SettingsStore.KEY_SKIN_ID, skin.id).apply()
    }

    @Synchronized
    fun select(skin: SkinDefinition) {
        if (skin === current) return
        if (skin !== installed[skin.id] && skin !in bundled.definitions) return
        publish(installed, skin)
    }

    private fun publish(catalog: Map<String, SkinDefinition>, choice: SkinDefinition) {
        val next = catalog[choice.id] ?: bundled.resolve(choice.id)
        if (current.id != next.id) save(next)
        Snapshot.withMutableSnapshot {
            installed = catalog
            current = next
        }
    }

    private inline fun <Result> staged(bytes: ByteArray, use: (File) -> Result): Result {
        directory.mkdirs()
        val temp = File.createTempFile("skin-", ".tmp", directory)
        try {
            temp.writeBytes(bytes)
            return use(temp)
        } finally {
            temp.delete()
        }
    }

    internal class Import(val message: String, val undo: (() -> Unit)? = null)

    fun install(input: InputStream): Import {
        val bytes = input.readSkinBytes()
        return staged(bytes) { temp ->
            commit(bundled.readPackage(temp), temp, bytes)
        }
    }

    @Synchronized
    private fun commit(skin: SkinDefinition, temp: File, bytes: ByteArray): Import {
        val id = skin.id
        val old = load(id)
        val previous = current
        val target = file(id)
        val backup = old?.let { target.inputStream().readSkinBytes() }
        if (old != null && bytes.contentEquals(backup)) {
            if (previous === old) return Import("已在使用「${old.name}」")
            select(old)
            return Import("已使用「${old.name}」") {
                synchronized(this) { if (current === old) select(previous) }
            }
        }
        if (old != null) require(skin.version > old.version) {
            "已安装 ${old.name} v${old.version}，更新需要更高版本"
        }
        check(temp.renameTo(target)) { "无法保存皮肤包" }
        publish(installed + (id to skin), skin)
        val message = if (old == null) "已导入并使用「${skin.name}」" else "已更新并使用「${skin.name}」v${skin.version}"
        return Import(message) {
            synchronized(this) {
                if (installed[id] !== skin) return@synchronized
                if (old == null) {
                    remove(skin, previous)
                } else {
                    staged(checkNotNull(backup)) { check(it.renameTo(target)) { "无法恢复原皮肤包" } }
                    publish(installed + (id to old), if (current === skin) previous else current)
                }
            }
        }
    }

    fun export(id: String, output: OutputStream) {
        val bytes = synchronized(this) {
            check(load(id) != null) { "本机皮肤不存在" }
            file(id).inputStream().readSkinBytes()
        }
        output.write(bytes)
    }

    @Synchronized
    fun delete(skin: SkinDefinition) = remove(skin, bundled.resolve(null))

    private fun remove(skin: SkinDefinition, fallback: SkinDefinition) {
        check(installed[skin.id] === skin) { "只能删除已安装的本机皮肤" }
        check(file(skin.id).delete()) { "未能删除皮肤包" }
        publish(installed - skin.id, if (current === skin) fallback else current)
    }
}
