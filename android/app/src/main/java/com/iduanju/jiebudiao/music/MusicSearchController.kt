package com.iduanju.jiebudiao.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal enum class MusicSearchGroup(val label: String) { Songs("歌曲"), Playlists("歌单") }

internal enum class MusicSearchStatus { Idle, Loading, Ready, Failed }

private class SearchBranch<Item>(
    private val scope: CoroutineScope,
    private val id: (Item) -> String,
    private val request: suspend (String, Int) -> MusicPage<Item>,
) {
    var pager by mutableStateOf(MusicPager(id))
        private set
    var status by mutableStateOf(MusicSearchStatus.Idle)
        private set
    private var job: Job? = null

    fun start(term: String, enabled: Boolean, waitMs: Long) {
        clear()
        if (!enabled || term.isEmpty()) return
        val current = pager
        status = MusicSearchStatus.Loading
        job = scope.launch {
            delay(waitMs)
            current.load { request(term, it) }
            ensureActive()
            status = if (current.failed) MusicSearchStatus.Failed else MusicSearchStatus.Ready
        }
    }

    fun more(term: String) {
        if (status != MusicSearchStatus.Ready || job?.isActive == true) return
        val current = pager
        job = scope.launch { current.load { request(term, it) } }
    }

    fun cancel() {
        job?.cancel()
        if (status == MusicSearchStatus.Loading) status = MusicSearchStatus.Idle
    }

    fun clear() {
        cancel()
        pager = MusicPager(id)
        status = MusicSearchStatus.Idle
    }
}

internal class MusicSearchController(
    scope: CoroutineScope,
    search: suspend (String, Int) -> MusicPage<MusicTrack>,
    searchPlaylists: suspend (String, Int) -> MusicPage<MusicPlaylist>,
) {
    constructor(
        scope: CoroutineScope, search: suspend (String) -> List<MusicTrack>,
        searchPlaylists: suspend (String) -> List<MusicPlaylist> = { emptyList() },
    ) : this(scope, { term, _ -> MusicPage(search(term)) }, { term, _ -> MusicPage(searchPlaylists(term)) })

    private val songs = SearchBranch(scope, MusicTrack::id, search)
    private val lists = SearchBranch(scope, MusicPlaylist::id, searchPlaylists)
    var term by mutableStateOf("")
        private set
    val results get() = songs.pager.items
    val playlists get() = lists.pager.items
    val searching get() = songs.status == MusicSearchStatus.Loading || lists.status == MusicSearchStatus.Loading
    val error: String? get() = when {
        songs.status == MusicSearchStatus.Failed && lists.status == MusicSearchStatus.Failed -> "搜索失败，请重试"
        songs.status == MusicSearchStatus.Failed -> "歌曲搜索失败，请重试"
        lists.status == MusicSearchStatus.Failed -> "歌单搜索失败，请重试"
        term.isNotEmpty() && !searching && results.isEmpty() && playlists.isEmpty() -> "当前音源未找到相关歌曲或歌单"
        else -> null
    }

    fun status(group: MusicSearchGroup) = if (group == MusicSearchGroup.Songs) songs.status else lists.status

    fun pager(group: MusicSearchGroup): MusicPager<*> = if (group == MusicSearchGroup.Songs) songs.pager else lists.pager

    fun more(group: MusicSearchGroup) = if (group == MusicSearchGroup.Songs) songs.more(term) else lists.more(term)

    fun cancel() {
        songs.cancel()
        lists.cancel()
    }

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
