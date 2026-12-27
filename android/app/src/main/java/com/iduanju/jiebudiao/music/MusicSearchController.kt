package com.iduanju.jiebudiao.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal class MusicSearchController(
    private val scope: CoroutineScope,
    private val search: suspend (String) -> List<MusicTrack>,
    private val searchPlaylists: suspend (String) -> List<MusicPlaylist> = { emptyList() },
) {
    var results by mutableStateOf<List<MusicTrack>>(emptyList())
        private set
    var playlists by mutableStateOf<List<MusicPlaylist>>(emptyList())
        private set
    var searching by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var generation = 0
    private var job: Job? = null

    fun submit(query: String) {
        val term = query.trim()
        if (term.isEmpty()) return
        clear()
        val token = generation
        searching = true
        job = scope.launch {
            try {
                coroutineScope {
                    launch { deliver(token, "歌曲", { search(term) }) { results = it } }
                    launch { deliver(token, "歌单", { searchPlaylists(term) }) { playlists = it } }
                }
                ensureActive()
                if (token == generation && results.isEmpty() && playlists.isEmpty() && error == null) {
                    error = "当前音源未找到相关歌曲或歌单"
                }
            } finally {
                if (token == generation) searching = false
            }
        }
    }

    private suspend fun <Result> deliver(token: Int, group: String, request: suspend () -> Result, commit: (Result) -> Unit) {
        try {
            val value = request()
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (token == generation) commit(value)
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) {
            if (token == generation) error = if (error == null) "${group}搜索失败，请重试" else "搜索失败，请重试"
        }
    }

    fun clear() {
        generation++
        job?.cancel()
        job = null
        results = emptyList()
        playlists = emptyList()
        searching = false
        error = null
    }
}
