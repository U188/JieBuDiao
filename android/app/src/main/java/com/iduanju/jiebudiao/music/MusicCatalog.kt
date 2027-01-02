package com.iduanju.jiebudiao.music

import com.iduanju.jiebudiao.IdjApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.util.Calendar

internal data class MusicChartBatch(val items: List<MusicChart>, val remaining: String? = null)

internal data class MusicCatalogSource(
    val id: String,
    val name: String,
    val revision: String,
    val account: String? = null,
) {
    val isNas get() = id == NAS_ID
    val isMusicFree get() = id.startsWith("mf:")
    val native get() = if (isNas || isMusicFree) null else PluginMusic(id)
    private val musicFree get() = if (isMusicFree) {
        IdjApp.instance.musicFreeStore.plugin(id)?.takeIf { it.enabled }
    } else null

    val supportsSearch: Boolean get() = when {
        isNas -> IdjApp.instance.musicStore.nasTracks.isNotEmpty()
        isMusicFree -> musicFree?.supports("search") == true
        else -> IdjApp.instance.plugins.knownCapability(id, "search")
    }

    val supportsPlaylistSearch: Boolean get() = native != null && IdjApp.instance.plugins.knownCapability(id, "searchPlaylists")
    val searchable: Boolean get() = supportsSearch || supportsPlaylistSearch

    private fun openable(items: List<MusicPlaylist>): List<MusicPlaylist> {
        val detail = isMusicFree || IdjApp.instance.plugins.hasCapability(id, "playlistDetail")
        return items.filter { it.tracks.isNotEmpty() || (detail && !it.remoteId.isNullOrBlank()) }.distinctBy { it.id }
    }

    suspend fun search(query: String): List<MusicTrack> = searchPage(query, 1).items

    suspend fun searchPage(query: String, page: Int): MusicPage<MusicTrack> = withContext(Dispatchers.IO) {
        val term = query.trim()
        if (term.isEmpty()) return@withContext MusicPage()
        when {
            isNas -> MusicPage(searchNasTracks(IdjApp.instance.musicStore.nasTracks, term).distinctBy { it.id })
            isMusicFree -> MusicFreeRuntime.searchPage(checkNotNull(musicFree), term, page)
            else -> PluginMusic(id).searchPage(term, page)
        }
    }

    suspend fun searchPlaylists(query: String, page: Int): MusicPage<MusicPlaylist> = withContext(Dispatchers.IO) {
        val result = native?.searchPlaylists(query, page) ?: return@withContext MusicPage()
        result.copy(items = openable(result.items))
    }

    suspend fun chartBatch(remaining: String? = null): MusicChartBatch = if (isMusicFree) {
        MusicFreeRuntime.fetchChartBatch(checkNotNull(musicFree), remaining)
    } else runInterruptible(Dispatchers.IO) { MusicChartBatch(native?.charts().orEmpty()) }

    suspend fun playlists(page: Int): MusicPage<MusicPlaylist> = if (isMusicFree) {
        val result = MusicFreeRuntime.fetchRecommendedPlaylists(checkNotNull(musicFree), page)
        result.copy(items = openable(result.items))
    } else runInterruptible(Dispatchers.IO) {
        val result = native?.playlists(page) ?: return@runInterruptible MusicPage()
        result.copy(items = openable(result.items))
    }

    suspend fun playlistDetail(remoteId: String, page: Int): MusicPage<MusicTrack> = withContext(Dispatchers.IO) {
        native?.playlistDetail(remoteId, page) ?: MusicFreeRuntime.fetchPlaylistTracks(checkNotNull(musicFree), remoteId, page)
    }

    suspend fun daily(page: Int = 1): MusicProviderHub.DailyRecResult? = runInterruptible(Dispatchers.IO) {
        val batch = native?.daily(page) ?: return@runInterruptible null
        if (batch.items.isEmpty()) return@runInterruptible null
        val origin = if (batch.personalized) MusicProviderHub.DailyOrigin.PersonalDaily else MusicProviderHub.DailyOrigin.PublicDaily
        MusicProviderHub.DailyRecResult(batch.items, origin, "$name · ${batch.items.size} 首", batch.hasMore)
    }

    fun chartDaily(charts: List<MusicChart>): MusicProviderHub.DailyRecResult? {
        val tracks = chartSelection(charts, Calendar.getInstance().get(Calendar.DAY_OF_YEAR))
        if (tracks.isEmpty()) return null
        return MusicProviderHub.DailyRecResult(tracks, MusicProviderHub.DailyOrigin.ChartSelection, "$name · ${tracks.size} 首")
    }

    suspend fun fm(): MusicProviderHub.PersonalFMResult? = runInterruptible(Dispatchers.IO) {
        val (tracks, personal, label) = native?.fm(15) ?: return@runInterruptible null
        if (tracks.isEmpty()) null else MusicProviderHub.PersonalFMResult(tracks, personal, label)
    }

    suspend fun lyricPreview(track: MusicTrack): String? = withContext(Dispatchers.IO) {
        if (track.pluginId != id) return@withContext null
        val lines = native?.lyrics(track) ?: musicFree?.let { MusicFreeRuntime.resolveLyrics(it, track) }.orEmpty()
        MusicLyricsParser.pickYueqianHook(lines)
    }

    companion object {
        const val NAS_ID = "local:nas"
    }
}

internal fun musicCatalogs(app: IdjApp): List<MusicCatalogSource> = buildList {
    app.plugins.musicPlugins().forEach { plugin ->
        val profile = app.pluginAccounts.profile(plugin.id)
        add(MusicCatalogSource(plugin.id, plugin.name, "${plugin.version}:${plugin.entryHash}", profile?.let { "${it.id}:${it.nickname}" }))
    }
    app.musicFreeStore.enabledPlugins().filter { plugin ->
        plugin.supports("search") || plugin.supports("topLists") || plugin.supports("recommendSheets")
    }.forEach { plugin ->
        add(MusicCatalogSource(plugin.pluginID, plugin.name, "${plugin.version}:${plugin.addedAt}"))
    }
    val store = app.musicStore
    if (store.nasConfigs.isNotEmpty() || store.nasTracks.isNotEmpty()) {
        val revision = store.nasConfigs.joinToString(prefix = "${store.nasRevision}:") { it.id }
        add(MusicCatalogSource(MusicCatalogSource.NAS_ID, "个人 NAS", revision))
    }
}

internal fun List<MusicCatalogSource>.selectedCatalog(preferredId: String?): MusicCatalogSource? =
    firstOrNull { it.id == preferredId } ?: firstOrNull()

internal fun MusicTrack.samePlaylistRecording(other: MusicTrack?) = id == other?.id && catalogId == other.catalogId

internal val MusicTrack.catalogId: String
    get() = pluginId ?: if (source.isNAS) MusicCatalogSource.NAS_ID else "com.iduanju.music.${source.id}"

internal fun catalogForDetail(sourceId: String): MusicCatalogSource? {
    val sources = musicCatalogs(IdjApp.instance)
    val legacy = MusicSourceKind.entries.firstOrNull { it.id == sourceId }
    val id = when {
        legacy == null -> sourceId
        legacy.isNAS -> MusicCatalogSource.NAS_ID
        legacy == MusicSourceKind.PLUGIN -> IdjApp.instance.musicStore.catalogId
        else -> "com.iduanju.music.$sourceId"
    }
    return sources.firstOrNull { it.id == id }
}

internal fun searchNasTracks(tracks: List<MusicTrack>, term: String): List<MusicTrack> = tracks.filter {
    it.title.contains(term, ignoreCase = true) || it.artist.contains(term, ignoreCase = true) || it.album.contains(term, ignoreCase = true)
}

internal fun chartSelection(charts: List<MusicChart>, day: Int): List<MusicTrack> {
    val lists = charts.map { it.tracks }.filter { it.isNotEmpty() }
    val seen = HashSet<String>()
    return buildList {
        for (depth in 0 until (lists.maxOfOrNull { it.size } ?: 0)) {
            for (index in lists.indices) {
                val tracks = lists[(index + day) % lists.size]
                if (depth >= tracks.size) continue
                val track = tracks[(depth + day * 3 + index * 5) % tracks.size]
                if (seen.add(track.id)) add(track)
                if (size == 30) return@buildList
            }
        }
    }
}
