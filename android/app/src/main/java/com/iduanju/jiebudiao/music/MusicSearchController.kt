package com.iduanju.jiebudiao.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal enum class MusicSearchGroup(val label: String) { Songs("歌曲"), Playlists("歌单") }

internal enum class MusicSearchStatus { Idle, Loading, Ready, Failed }

private class SearchBranch<Item>(
    private val scope: CoroutineScope,
    private val request: suspend (String) -> List<Item>,
) {
    var rows by mutableStateOf<List<Item>>(emptyList())
        private set
    var status by mutableStateOf(MusicSearchStatus.Idle)
        private set
    private var generation = 0
    private var job: Job? = null

    fun start(term: String, enabled: Boolean, waitMs: Long) {
        clear()
        if (!enabled || term.isEmpty()) return
        val token = generation
        status = MusicSearchStatus.Loading
        job = scope.launch {
            try {
                delay(waitMs)
                val items = request(term)
                ensureActive()
                if (generation == token) {
                    rows = items
                    status = MusicSearchStatus.Ready
                }
            } catch (cancelled: CancellationException) {
                if (generation == token) status = MusicSearchStatus.Idle
                throw cancelled
            } catch (_: Exception) {
                if (generation == token) status = MusicSearchStatus.Failed
            }
        }
    }

    fun clear() {
        generation++
        job?.cancel()
        job = null
        rows = emptyList()
        status = MusicSearchStatus.Idle
    }
}

internal class MusicSearchController(
    private val scope: CoroutineScope,
    search: suspend (String) -> List<MusicTrack>,
    searchPlaylists: suspend (String) -> List<MusicPlaylist> = { emptyList() },
) {
    private val songs = SearchBranch(scope, search)
    private val lists = SearchBranch(scope, searchPlaylists)
    var term by mutableStateOf("")
        private set
    val results get() = songs.rows
    val playlists get() = lists.rows
    val searching get() = songs.status == MusicSearchStatus.Loading || lists.status == MusicSearchStatus.Loading
    val error: String? get() = when {
        songs.status == MusicSearchStatus.Failed && lists.status == MusicSearchStatus.Failed -> "搜索失败，请重试"
        songs.status == MusicSearchStatus.Failed -> "歌曲搜索失败，请重试"
        lists.status == MusicSearchStatus.Failed -> "歌单搜索失败，请重试"
        term.isNotEmpty() && !searching && results.isEmpty() && playlists.isEmpty() -> "当前音源未找到相关歌曲或歌单"
        else -> null
    }

    fun status(group: MusicSearchGroup) = if (group == MusicSearchGroup.Songs) songs.status else lists.status

    fun submit(query: String) {
        if (query.isNotBlank()) request(query, true, true)
    }

    fun request(query: String, withSongs: Boolean, withPlaylists: Boolean, waitMs: Long = 0) {
        term = query.trim()
        songs.start(term, withSongs, waitMs)
        lists.start(term, withPlaylists, waitMs)
    }

    fun retry(group: MusicSearchGroup) {
        if (status(group) != MusicSearchStatus.Failed) return
        when (group) {
            MusicSearchGroup.Songs -> songs.start(term, true, 0)
            MusicSearchGroup.Playlists -> lists.start(term, true, 0)
        }
    }

    fun clear() {
        term = ""
        songs.clear()
        lists.clear()
    }
}
