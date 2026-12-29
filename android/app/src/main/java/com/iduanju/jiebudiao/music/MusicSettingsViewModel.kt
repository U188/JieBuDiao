package com.iduanju.jiebudiao.music

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.GlassToast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns [MusicSettingsScreen] side effects (account sync, plugin/subscription refresh, NAS fetch)
 * so they survive configuration changes instead of dying with the composition.
 */
class MusicSettingsViewModel : ViewModel() {
    val adding = mutableStateOf(false)
    var importing by mutableStateOf(false)
        private set
    var importError by mutableStateOf<String?>(null)
    var importResult by mutableStateOf<String?>(null)
        private set
    val busy get() = importing || updating != null
    var updating by mutableStateOf<String?>(null)
        private set
    val updateNotes = mutableStateMapOf<String, String>()
    val nasSyncs = mutableStateMapOf<String, NasSync>()
    val signingOut = mutableStateSetOf<String>()
    var clearing by mutableStateOf(false)
        private set
    var clearResult by mutableStateOf<Int?>(null)
        private set

    enum class NasSync { Reading, Updated, Unavailable }

    fun logout(id: String) {
        if (!signingOut.add(id)) return
        launch {
            try {
                IdjApp.instance.pluginAccounts.logout(id)
                GlassToast.show("已退出登录")
            } finally {
                signingOut.remove(id)
            }
        }
    }

    fun syncNas(config: MusicNASConfig) {
        if (nasSyncs[config.id] == NasSync.Reading) return
        val store = IdjApp.instance.musicStore
        nasSyncs[config.id] = NasSync.Reading
        launch {
            val tracks = MusicProviderHub.fetchNASTracks(config)
            if (config !in store.nasConfigs) {
                nasSyncs.remove(config.id)
                return@launch
            }
            if (tracks.isNotEmpty()) store.updateNASTracks(tracks, config.id)
            nasSyncs[config.id] = if (tracks.isEmpty()) NasSync.Unavailable else NasSync.Updated
        }
    }

    fun clearAudioCache() {
        if (clearing) return
        val store = IdjApp.instance.musicStore
        clearing = true
        clearResult = null
        launch {
            try {
                clearResult = store.clearCache()
            } finally {
                clearing = false
            }
        }
    }

    fun importSource(free: Boolean, url: String? = null, script: String = "", file: Uri? = null) {
        if (busy) return
        val app = IdjApp.instance
        importing = true
        importError = null
        importResult = null
        launch {
            try {
                val text = if (file == null) script else withContext(Dispatchers.IO) {
                    app.contentResolver.openInputStream(file)?.bufferedReader()?.use { it.readText() } ?: error("无法读取文件")
                }
                val message = if (free) {
                    val store = app.musicFreeStore
                    val result = url?.let { store.importFromURL(it) }
                    if (result?.subscription != null) {
                        "已导入 MusicFree 订阅：成功 ${result.plugins.size} 个" + if (result.failedCount > 0) "（跳过 ${result.failedCount} 个）" else ""
                    } else {
                        val plugin = if (result == null) store.importScript(text) else result.plugins.firstOrNull() ?: error("没有可导入的插件")
                        "已导入 MusicFree「${plugin.name}」 · ${plugin.capabilityBadges.joinToString("/")}"
                    }
                } else {
                    val store = app.lxMusicStore
                    val source = if (url == null) store.importScript(text) else store.importFromUrl(url)
                    "已导入洛雪音源「${source.name}」 · ${source.platformBadges.joinToString("/")}"
                }
                adding.value = false
                importResult = message
                GlassToast.show(message)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val message = error.message ?: "导入失败"
                if (adding.value) importError = message else GlassToast.show(message)
            } finally {
                importing = false
            }
        }
    }

    fun refresh(id: String = "", update: suspend () -> String) {
        if (busy) return
        updating = id
        updateNotes.remove(id)
        launch {
            try {
                val message = "已更新 ${update()}"
                updateNotes[id] = message
                GlassToast.show(message)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                updateNotes[id] = "更新失败，仍保留原版本。"
                GlassToast.show("更新失败，请检查来源后重试")
            } finally {
                updating = null
            }
        }
    }

    fun launch(block: suspend CoroutineScope.() -> Unit): Job = viewModelScope.launch(block = block)
}
