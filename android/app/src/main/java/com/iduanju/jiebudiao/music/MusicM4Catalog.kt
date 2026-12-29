package com.iduanju.jiebudiao.music

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

internal enum class LibraryTabKind(val label: String, val all: String, val filterTitle: String) {
    Recent("最近播放", "全部来源", "歌曲来源"),
    Liked("喜欢", "全部来源", "歌曲来源"),
    Lists("歌单", "全部歌单", "歌单类型"),
    Local("本地", "全部目录", "本地目录"),
    Nas("NAS", "全部设备", "NAS 设备"),
}

internal enum class LibraryDay(val label: String) {
    Today("今天"), Yesterday("昨天"), Before("前天"), Earlier("更早")
}

internal class LibraryPage {
    var query by mutableStateOf("")
    var filter by mutableStateOf("")
    var day by mutableStateOf<LibraryDay?>(null)
    var index = 0
    var offset = 0
}

internal class MusicM4LibraryState(initialTab: LibraryTabKind = LibraryTabKind.Recent) {
    var tab by mutableStateOf(initialTab)
        private set
    private val pages = LibraryTabKind.entries.associateWith { LibraryPage() }
    val page get() = pages.getValue(tab)
    var failedNas by mutableStateOf(emptySet<String>())

    fun select(next: LibraryTabKind, list: LazyListState) {
        page.index = if (next == tab) 0 else list.firstVisibleItemIndex
        page.offset = if (next == tab) 0 else list.firstVisibleItemScrollOffset
        tab = next
        list.requestScrollToItem(page.index, page.offset)
    }

    fun refine(list: LazyListState, query: String = page.query, filter: String = page.filter, day: LibraryDay? = null) {
        page.query = query
        page.filter = filter
        page.day = day
        if (tab == LibraryTabKind.Local || tab == LibraryTabKind.Nas) {
            val other = pages.getValue(if (tab == LibraryTabKind.Local) LibraryTabKind.Nas else LibraryTabKind.Local)
            if (other.query != query) {
                other.query = query
                other.index = 0
                other.offset = 0
            }
        }
        list.requestScrollToItem(0)
    }
}

internal data class LibrarySong(
    val track: MusicTrack,
    val source: String,
    val label: String,
    val day: LibraryDay? = null,
    val stamp: String = "",
    val cached: Boolean = false,
    val blocked: String? = null,
)

internal data class LibrarySlice(val day: LibraryDay, val first: LibrarySong, val count: Int)

internal data class LibraryResults(
    val songs: List<LibrarySong>,
    val filters: Map<String, String>,
    val slices: List<LibrarySlice>,
) {
    val queue = songs.mapNotNull { if (it.blocked == null) it.track else null }
}

internal fun String.libraryTerms() = trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }

internal fun MusicTrack.matchesLibrary(terms: List<String>, label: String): Boolean = terms.all { word ->
    title.contains(word, true) || artist.contains(word, true) || album.contains(word, true) ||
        label.contains(word, true) || extraMeta?.get("fileName")?.contains(word, true) == true ||
        extraMeta?.get("folder")?.contains(word, true) == true
}

internal fun libraryPlaylists(items: List<MusicPlaylist>, terms: List<String>): List<MusicPlaylist> {
    if (terms.isEmpty()) return items
    return items.filter { item ->
        terms.all { item.name.contains(it, ignoreCase = true) } || item.tracks.any {
            it.matchesLibrary(terms, it.extraMeta?.get("sourceName").orEmpty())
        }
    }
}

private val libraryTime = DateTimeFormatter.ofPattern("HH:mm")

internal fun libraryHistory(
    tracks: List<MusicTrack>, playedAt: Map<String, Long>, today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
): Map<String, Pair<LibraryDay, String>> = tracks.associate { track ->
    val played = playedAt[track.id]?.takeIf { it > 0 }?.let { Instant.ofEpochMilli(it).atZone(zone) }
    val age = played?.let { ChronoUnit.DAYS.between(it.toLocalDate(), today) }
    val day = when (age) {
        0L -> LibraryDay.Today
        1L -> LibraryDay.Yesterday
        2L -> LibraryDay.Before
        else -> LibraryDay.Earlier
    }
    val stamp = when {
        played == null -> ""
        day == LibraryDay.Earlier -> "${played.monthValue}/${played.dayOfMonth}"
        else -> played.format(libraryTime)
    }
    track.id to (day to stamp)
}

internal fun libraryResults(
    songs: List<LibrarySong>, query: String, filter: String, day: LibraryDay?,
    devices: Map<String, String> = emptyMap(),
): LibraryResults {
    val labels = LinkedHashMap(devices)
    val terms = query.libraryTerms()
    val matches = songs.filter { song ->
        labels.putIfAbsent(song.source, song.label)
        (filter.isEmpty() || filter == song.source) && song.track.matchesLibrary(terms, song.label)
    }
    if (matches.firstOrNull()?.day == null) return LibraryResults(matches, labels, emptyList())
    val groups = matches.groupBy { it.day }
    val slices = LibraryDay.entries.mapNotNull { key ->
        groups[key]?.let { LibrarySlice(key, it.first(), it.size) }
    }
    val visible = if (day == null) slices.flatMap { groups.getValue(it.day) } else groups[day].orEmpty()
    return LibraryResults(visible, labels, slices)
}

internal class LibraryFavoriteEdit private constructor(
    val before: List<MusicTrack>, val after: List<MusicTrack>, val ids: Set<String>, val removing: Boolean,
) {
    companion object {
        fun create(current: List<MusicTrack>, targets: List<MusicTrack>, remove: Boolean): LibraryFavoriteEdit {
            val existing = current.mapTo(HashSet()) { it.id }
            val changed = targets.distinctBy { it.id }.filter { (it.id in existing) == remove }
            val ids = changed.mapTo(HashSet()) { it.id }
            val next = if (remove) current.filterNot { it.id in ids } else changed + current
            return LibraryFavoriteEdit(current, next, ids, remove)
        }
    }

    fun metadata(meta: MusicSyncMeta, undo: Boolean = false, now: Long = System.currentTimeMillis()): MusicSyncMeta {
        val added = meta.favAdded.toMutableMap()
        val deleted = meta.favDeleted.toMutableMap()
        for (id in ids) {
            val time = maxOf(now, (added[id] ?: 0L) + 1, (deleted[id] ?: 0L) + 1)
            if (removing != undo) {
                added.remove(id)
                deleted[id] = time
            } else {
                deleted.remove(id)
                added[id] = time
            }
        }
        return meta.copy(favAdded = added, favDeleted = deleted)
    }
}
