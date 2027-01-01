package com.iduanju.jiebudiao.music

import android.content.Context
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.iduanju.jiebudiao.core.util.replaceAtomically
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

internal fun retainCloudPlaylistsForAccounts(items: List<MusicPlaylist>, accountIds: Set<String>): List<MusicPlaylist> =
    items.filter { !it.pluginId.isNullOrBlank() && it.pluginId in accountIds }

enum class MusicSourceKind(
    val id: String,
    val label: String,
    val fullName: String,
    val isNAS: Boolean = false,
) {
    NETEASE("netease", "网易云", "网易云音乐"),
    QQ("qq", "QQ音乐", "QQ 音乐"),
    KUGOU("kugou", "酷狗", "酷狗音乐"),
    QISHUI("qishui", "汽水音乐", "汽水音乐"),
    ITUNES("itunes", "iTunes", "iTunes 试听"),
    NAVIDROME("navidrome", "Navidrome", "Navidrome / OpenSubsonic", isNAS = true),
    EMBY("emby", "Emby", "Emby / Jellyfin", isNAS = true),
    FNOS("fnos", "飞牛音乐", "飞牛音乐 (fnOS)", isNAS = true),
    PLUGIN("plugin", "插件源", "自定义音乐插件");

    val hasNativeProvider: Boolean get() = this == NETEASE || this == QQ || this == KUGOU

    val legacyMusicPluginId: String?
        get() {
            if (hasNativeProvider || isNAS || this == PLUGIN || this == ITUNES) return null
            return "com.iduanju.music.$id"
        }

    companion object {
        fun fromId(raw: String?): MusicSourceKind = entries.firstOrNull { it.id == raw } ?: NETEASE

        fun fromPluginId(pluginId: String): MusicSourceKind? {
            val lower = pluginId.lowercase(Locale.ROOT)
            return when {
                lower == "com.iduanju.music.netease" || lower.contains("netease") || lower.contains("163") -> NETEASE
                lower == "com.iduanju.music.qq" || lower.endsWith(".qq") || lower.contains("qqmusic") -> QQ
                lower == "com.iduanju.music.kugou" || lower.contains("kugou") -> KUGOU
                else -> null
            }
        }
    }
}

enum class MusicEntitlement(val badge: String) {
    FULL("完整版"),
    PREVIEW("试听"),
    CACHED("已缓存"),
    UNKNOWN("");
}

enum class MusicAudioQuality(
    val id: String,
    val label: String,
    val shortBadge: String,
    val detail: String,
) {
    STANDARD("standard", "标准音质", "128k", "128kbps MP3/AAC · 省流秒播"),
    EXHIGH("exhigh", "极高音质", "HQ 320k", "320kbps HQ · 高品质均衡"),
    LOSSLESS("lossless", "无损 FLAC", "FLAC", "CD 级无损 FLAC · 会员推荐"),
    HIRES("hires", "Hi-Res 母带", "Hi-Res", "最高解析度母带 · 优先 Hi-Res / FLAC");

    fun platformLabel(source: MusicSourceKind): String = when (source) {
        MusicSourceKind.NETEASE -> when (this) {
            HIRES -> "Hi-Res 母带 (网易云)"
            LOSSLESS -> "FLAC 无损 (网易云)"
            EXHIGH -> "极高 320k (网易云)"
            STANDARD -> "标准 128k (网易云)"
        }
        MusicSourceKind.QQ -> when (this) {
            HIRES, LOSSLESS -> "SQ 无损 FLAC (F000)"
            EXHIGH -> "HQ 320k MP3 (M800)"
            STANDARD -> "标准 128k / AAC"
        }
        MusicSourceKind.KUGOU -> when (this) {
            HIRES, LOSSLESS -> "FLAC 无损 (酷狗)"
            EXHIGH -> "高品 320k MP3"
            STANDARD -> "标准 128k MP3"
        }
        MusicSourceKind.QISHUI -> label
        MusicSourceKind.NAVIDROME, MusicSourceKind.EMBY, MusicSourceKind.FNOS -> "原始文件直通（不转码）"
        MusicSourceKind.PLUGIN -> label
        MusicSourceKind.ITUNES -> "AAC 256k（30 秒预览）"
    }

    fun platformDetail(source: MusicSourceKind): String = when (source) {
        MusicSourceKind.NETEASE -> when (this) {
            HIRES -> "24-bit / 96–192 kHz FLAC · 需黑胶 SVIP，否则自动降级"
            LOSSLESS -> "16-bit / 44.1 kHz FLAC · 需黑胶 VIP"
            EXHIGH -> "MP3 320 kbps · 免费曲目与会员通用"
            STANDARD -> "MP3 128 kbps · 省流量快速起播"
        }
        MusicSourceKind.QQ -> when (this) {
            HIRES, LOSSLESS -> "16-bit / 44.1 kHz FLAC · 需登录绿钻账号"
            EXHIGH -> "MP3 320 kbps · 需登录 QQ 音乐"
            STANDARD -> "MP3 128k / M4A 96k · 自动向下兼容"
        }
        MusicSourceKind.KUGOU -> when (this) {
            HIRES, LOSSLESS -> "FLAC 16-bit 无损 · 需酷狗会员"
            EXHIGH -> "MP3 320 kbps · 平衡听感与流量"
            STANDARD -> "MP3 128 kbps · 省流量"
        }
        MusicSourceKind.QISHUI -> detail
        MusicSourceKind.NAVIDROME, MusicSourceKind.EMBY, MusicSourceKind.FNOS ->
            "按个人曲库原始格式（FLAC / ALAC / WAV / MP3）直接解码"
        MusicSourceKind.PLUGIN -> detail
        MusicSourceKind.ITUNES -> "Apple 公共预览流（30 秒试听）"
    }

    companion object {
        fun fromId(raw: String?): MusicAudioQuality =
            entries.firstOrNull { it.id == raw } ?: HIRES

        fun supportedQualities(source: MusicSourceKind): List<MusicAudioQuality> = when (source) {
            MusicSourceKind.NETEASE, MusicSourceKind.PLUGIN -> listOf(HIRES, LOSSLESS, EXHIGH, STANDARD)
            MusicSourceKind.QQ, MusicSourceKind.KUGOU -> listOf(LOSSLESS, EXHIGH, STANDARD)
            MusicSourceKind.QISHUI -> listOf(HIRES, LOSSLESS, EXHIGH, STANDARD)
            MusicSourceKind.NAVIDROME, MusicSourceKind.EMBY, MusicSourceKind.FNOS -> listOf(HIRES)
            MusicSourceKind.ITUNES -> listOf(EXHIGH)
        }
    }
}

data class MusicTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val coverURL: String = "",
    val duration: Double = 0.0,
    val sourceId: String = MusicSourceKind.NETEASE.id,
    val sourceTrackId: String = "",
    val streamURL: String? = null,
    val qualityLabel: String = "SQ",
    val entitlementName: String = MusicEntitlement.UNKNOWN.name,
    val extraMeta: Map<String, String>? = null,
    val artistId: String? = null,
    val albumId: String? = null,
) {
    val source: MusicSourceKind get() = MusicSourceKind.fromId(sourceId)
    internal val libraryLocal get() = id.startsWith("local:")
    internal val libraryDevice get() = id.removePrefix("$sourceId:").substringBefore(':')
    val entitlement: MusicEntitlement
        get() = runCatching { MusicEntitlement.valueOf(entitlementName) }.getOrDefault(MusicEntitlement.UNKNOWN)

    val primaryArtistName: String
        get() = artist.substringBefore("/").trim().ifEmpty { artist }

    val pluginId: String?
        get() = extraMeta?.get("pluginId")?.takeIf { it.isNotBlank() }

    fun routedToInstalledPlugin(): MusicTrack {
        if (pluginId != null) return this
        val pid = source.legacyMusicPluginId ?: return this
        return copy(extraMeta = extraMeta.orEmpty() + ("pluginId" to pid))
    }

    val lxPlatform: String?
        get() = extraMeta?.get("lxPlatform")?.takeIf { it.isNotBlank() }

    val sourceDisplayLabel: String
        get() = extraMeta?.get("sourceName")?.takeIf { it.isNotBlank() }
            ?: pluginId?.let { pid ->
                if (pid.startsWith("mf:")) com.iduanju.jiebudiao.IdjApp.instance.musicFreeStore.displayName(pid)
                else com.iduanju.jiebudiao.IdjApp.instance.plugins.manifest(pid)?.name
            }
            ?: source.label

    val formattedDuration: String
        get() {
            val sec = duration.toInt().coerceAtLeast(0)
            return String.format(Locale.US, "%d:%02d", sec / 60, sec % 60)
        }
}

data class MusicAlbumSummary(
    val id: String,
    val name: String,
    val artist: String,
    val artistId: String?,
    val sourceId: String,
    val coverURL: String,
    val yearText: String?,
    val trackCount: Int,
)

data class MusicArtistDetail(
    val id: String,
    val name: String,
    val sourceId: String,
    val coverURL: String,
    val bio: String,
    val hotSongs: List<MusicTrack>,
    val albums: List<MusicAlbumSummary>,
    val relatedOnly: Boolean = false,
)

data class MusicAlbumDetail(
    val id: String,
    val name: String,
    val artist: String,
    val artistId: String?,
    val sourceId: String,
    val coverURL: String,
    val releaseDate: String?,
    val company: String?,
    val description: String,
    val tracks: List<MusicTrack>,
    val relatedOnly: Boolean = false,
)

data class MusicChart(
    val id: String,
    val name: String,
    val subtitle: String,
    val sourceId: String,
    val updatedLabel: String,
    val coverURLs: List<String>,
    val tracks: List<MusicTrack>,
    val pluginId: String? = null,
) {
    val source: MusicSourceKind get() = MusicSourceKind.fromId(sourceId)
    val displaySourceLabel: String
        get() = pluginId?.let { pid ->
            if (pid.startsWith("mf:")) com.iduanju.jiebudiao.IdjApp.instance.musicFreeStore.displayName(pid)
            else com.iduanju.jiebudiao.IdjApp.instance.plugins.manifest(pid)?.name
        } ?: source.label
}

data class MusicPlaylist(
    val id: String,
    val name: String,
    val subtitle: String,
    val coverURL: String = "",
    val tracks: List<MusicTrack> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis(),
    val sourceId: String? = null,
    val remoteId: String? = null,
    val trackCountHint: Int = 0,
    val playCountText: String? = null,
    val isSubscribed: Boolean = false,
    val pluginId: String? = null,
) {
    val source: MusicSourceKind? get() = sourceId?.takeIf { it.isNotBlank() }?.let { MusicSourceKind.fromId(it) }
    val isCloud: Boolean get() = (source != null || !pluginId.isNullOrBlank()) && !remoteId.isNullOrBlank()
    val displayTrackCount: Int get() = maxOf(tracks.size, trackCountHint)
    val displayCoverURL: String get() = coverURL.ifBlank { tracks.firstOrNull { it.coverURL.isNotBlank() }?.coverURL.orEmpty() }
}

data class MusicLyricLine(
    val id: Int,
    val time: Double,
    val text: String,
    val translation: String? = null,
    val romaji: String? = null,
) {
    val timed get() = time >= 0.0
}

data class MusicSignalPath(
    val sourceStage: String,
    val streamStage: String,
    val decodeStage: String,
    val processingStage: String = "无处理 · 原始直通",
    val outputStage: String,
    val deviceCapabilityNote: String = "",
    val isLossless: Boolean,
    val isCached: Boolean,
)

data class MusicAlternative(
    val id: String,
    val source: MusicSourceKind,
    val track: MusicTrack,
    val qualityLabel: String,
    val entitlement: MusicEntitlement,
    val streamURL: String,
    val headers: Map<String, String> = emptyMap(),
    val providerLabel: String = "",
    val automaticMatch: Boolean = false,
    val sourceLabel: String = "",
    val lxSourceId: String? = null,
    internal val cacheStem: String? = musicCacheStem(track, lxSourceId = lxSourceId),
) {
    val displaySourceName: String
        get() = sourceLabel.ifBlank { track.sourceDisplayLabel.ifBlank { source.fullName } }
}

data class MusicNASConfig(
    val id: String,
    val kindId: String,
    val name: String,
    val serverURL: String,
    val username: String,
    val passwordOrToken: String,
    val enabled: Boolean = true,
) {
    val kind: MusicSourceKind get() = MusicSourceKind.fromId(kindId)
}

data class MusicSourcePref(
    val id: String,
    val kindId: String,
    val enabled: Boolean = true,
    val customCookie: String? = null,
    val accountNickname: String? = null,
    val accountAvatarURL: String? = null,
) {
    val kind: MusicSourceKind get() = MusicSourceKind.fromId(kindId)
}

data class MusicSettings(
    val lrclibEnabled: Boolean = true,
    val musicBrainzEnabled: Boolean = true,
    val wifiOnlyCache: Boolean = true,
    val maxCacheMB: Int = 2048,
    val autoFallback: Boolean = true,
    val preferredQualityId: String? = null,
) {
    val preferredQuality: MusicAudioQuality
        get() = MusicAudioQuality.fromId(preferredQualityId)
}

object MusicLyricsParser {
    private val timeRegex = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val krcLineRegex = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val krcWordTagRegex = Regex("""<[^>]+>""")
    private val creditWords = listOf("作词", "作曲", "编曲", "制作", "混音", "母带", "录音", "吉他", "和声", "出品", "监制", "词：", "曲：", "词:", "曲:")

    fun decodeHtmlEntities(input: String): String {
        if (!input.contains('&')) return input
        return input
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&quot;", "\"")
            .replace("&#34;", "\"")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
    }

    fun parse(main: String, translation: String? = null, romaji: String? = null): List<MusicLyricLine> {
        val base = parseSingle(main)
        if (base.isEmpty()) {
            val plain = decodeHtmlEntities(main).lineSequence().map(String::trim).filter { line ->
                line.isNotEmpty() && !line.equals("null", ignoreCase = true) && !line.startsWith('<') &&
                    !(line.startsWith('[') && line.endsWith(']') && ':' in line)
            }
            return plain.mapIndexed { index, text -> MusicLyricLine(index, -1.0, text) }.toList()
        }
        val trans = translation?.takeIf { it.isNotBlank() }?.let { parseSingle(it) }.orEmpty()
        val roma = romaji?.takeIf { it.isNotBlank() }?.let { parseSingle(it) }.orEmpty()

        return base.mapIndexed { idx, (time, text) ->
            val tMatch = trans.minByOrNull { kotlin.math.abs(it.first - time) }?.takeIf { kotlin.math.abs(it.first - time) < 0.85 }?.second
            val rMatch = roma.minByOrNull { kotlin.math.abs(it.first - time) }?.takeIf { kotlin.math.abs(it.first - time) < 0.85 }?.second
            MusicLyricLine(id = idx, time = time, text = text, translation = tMatch, romaji = rMatch)
        }
    }

    private fun parseSingle(raw: String): List<Pair<Double, String>> {
        val out = ArrayList<Pair<Double, String>>()
        for (line in decodeHtmlEntities(raw).lines()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val matches = timeRegex.findAll(trimmed).toList()
            if (matches.isNotEmpty()) {
                val content = timeRegex.replace(trimmed, "").trim()
                if (content.isEmpty()) continue
                for (m in matches) {
                    val min = m.groupValues[1].toDoubleOrNull() ?: continue
                    val sec = m.groupValues[2].toDoubleOrNull() ?: continue
                    val fracStr = m.groupValues[3]
                    val frac = when (fracStr.length) {
                        0 -> 0.0
                        1 -> (fracStr.toDoubleOrNull() ?: 0.0) / 10.0
                        2 -> (fracStr.toDoubleOrNull() ?: 0.0) / 100.0
                        else -> (fracStr.take(3).toDoubleOrNull() ?: 0.0) / 1000.0
                    }
                    out += (min * 60.0 + sec + frac) to content
                }
            } else {
                val km = krcLineRegex.matchEntire(trimmed) ?: continue
                val startMs = km.groupValues[1].toDoubleOrNull() ?: continue
                val text = krcWordTagRegex.replace(km.groupValues[3], "")
                    .replace("  ", " ")
                    .trim()
                if (text.isNotEmpty()) {
                    out += (startMs / 1000.0) to text
                }
            }
        }
        return out.sortedBy { it.first }
    }

    fun pickYueqianHook(lines: List<MusicLyricLine>): String? {
        val good = lines.map { it.text.trim() }.filter { t ->
            t.length in 6..26 && creditWords.none { t.contains(it) }
        }
        if (good.isEmpty()) return null
        return good[(good.size / 3).coerceAtMost(good.lastIndex)]
    }
}

data class MusicSyncMeta(
    val favAdded: Map<String, Long> = emptyMap(),
    val favDeleted: Map<String, Long> = emptyMap(),
    val recentsPlayedAt: Map<String, Long> = emptyMap(),
    val deletedPlaylists: Map<String, Long> = emptyMap(),
    val deletedNas: Map<String, Long> = emptyMap(),
    val sourceUpdatedAt: Map<String, Long> = emptyMap(),
    val sourceLoggedOutAt: Map<String, Long> = emptyMap(),
    val deletedRecents: Map<String, Long> = emptyMap(),
)

class MusicStore(private val ctx: Context) {
    companion object {
        const val FAVORITES_KEY = "stv.music.favorites"
        const val PLAYLISTS_KEY = "stv.music.playlists"
        const val CLOUD_PLAYLISTS_KEY = "stv.music.cloudPlaylists"
        const val RECENTS_KEY = "stv.music.recents"
        const val SOURCES_KEY = "stv.music.sources"
        private const val CATALOG_KEY = "stv.music.catalog"
        const val NAS_KEY = "stv.music.nas"
        const val SETTINGS_KEY = "stv.music.settings"
        const val SYNC_META_KEY = "stv.music.syncMeta"

        data class MergedMusicState(
            val favorites: List<MusicTrack>,
            val recents: List<MusicTrack>,
            val playlists: List<MusicPlaylist>,
            val nas: List<MusicNASConfig>,
            val sources: List<MusicSourcePref>,
            val meta: MusicSyncMeta,
        )

        fun mergeState(
            localFavs: List<MusicTrack>,
            localRecents: List<MusicTrack>,
            localPlaylists: List<MusicPlaylist>,
            localNas: List<MusicNASConfig>,
            localSources: List<MusicSourcePref>,
            localMeta: MusicSyncMeta,
            incomingFavs: List<MusicTrack>,
            incomingRecents: List<MusicTrack>,
            incomingPlaylists: List<MusicPlaylist>,
            incomingNas: List<MusicNASConfig>,
            incomingSources: List<MusicSourcePref>,
            incomingMeta: MusicSyncMeta,
        ): MergedMusicState {
            val favAdded = LinkedHashMap(localMeta.favAdded)
            for ((k, v) in incomingMeta.favAdded) if (v > (favAdded[k] ?: 0L)) favAdded[k] = v
            val favDeleted = LinkedHashMap(localMeta.favDeleted)
            for ((k, v) in incomingMeta.favDeleted) if (v > (favDeleted[k] ?: 0L)) favDeleted[k] = v
            val deletedRecents = LinkedHashMap(localMeta.deletedRecents)
            incomingMeta.deletedRecents.forEach { (id, time) -> deletedRecents[id] = maxOf(deletedRecents[id] ?: 0L, time) }
            val delPls = LinkedHashMap(localMeta.deletedPlaylists)
            for ((k, v) in incomingMeta.deletedPlaylists) if (v > (delPls[k] ?: 0L)) delPls[k] = v
            val delNas = LinkedHashMap(localMeta.deletedNas)
            for ((k, v) in incomingMeta.deletedNas) if (v > (delNas[k] ?: 0L)) delNas[k] = v
            val srcUpd = LinkedHashMap(localMeta.sourceUpdatedAt)
            val srcOut = LinkedHashMap(localMeta.sourceLoggedOutAt)

            // 1. Favorites with LWW tombstones
            val favById = LinkedHashMap<String, MusicTrack>()
            for (t in incomingFavs + localFavs) if (!favById.containsKey(t.id)) favById[t.id] = t
            val aliveFavIds = ArrayList<String>()
            for (id in favById.keys) {
                val a = favAdded[id] ?: 0L
                val d = favDeleted[id] ?: 0L
                if (d > 0L && a <= d) continue
                if (d > 0L && a > d) favDeleted.remove(id)
                aliveFavIds += id
            }
            aliveFavIds.sortByDescending { favAdded[it] ?: 0L }
            val mergedFavs = aliveFavIds.mapNotNull { favById[it] }
            val aliveFavSet = aliveFavIds.toHashSet()
            favAdded.keys.retainAll(aliveFavSet)

            // 2. Recents merged newest-first
            val recById = LinkedHashMap<String, MusicTrack>()
            val recentsAt = LinkedHashMap<String, Long>()
            fun collectRecents(tracks: List<MusicTrack>, meta: MusicSyncMeta) {
                for (track in tracks) {
                    val id = track.id
                    val deleted = deletedRecents[id]
                    val played = meta.recentsPlayedAt[id] ?: 0L
                    if (deleted != null && (meta.deletedRecents[id] != deleted || played <= deleted)) continue
                    if (id in recById && played <= (recentsAt[id] ?: 0L)) continue
                    recById[id] = track
                    if (played > 0L) recentsAt[id] = played
                }
            }
            collectRecents(localRecents, localMeta)
            collectRecents(incomingRecents, incomingMeta)
            val mergedRecents = recById.values.sortedByDescending { recentsAt[it.id] ?: 0L }

            // 3. Playlists merged by id, union tracks, honoring deletions
            val plById = LinkedHashMap<String, MusicPlaylist>()
            for (pl in localPlaylists) if (!plById.containsKey(pl.id)) plById[pl.id] = pl
            for (pl in incomingPlaylists) {
                val cur = plById[pl.id]
                if (cur != null) {
                    val seen = cur.tracks.mapTo(HashSet()) { it.id }
                    val mergedTracks = cur.tracks + pl.tracks.filter { seen.add(it.id) }
                    plById[pl.id] = cur.copy(tracks = mergedTracks, subtitle = "${mergedTracks.size} 首歌曲")
                } else {
                    plById[pl.id] = pl
                }
            }
            val mergedPlaylists = plById.values.filter { pl ->
                val d = delPls[pl.id] ?: 0L
                !(d > 0L && pl.createdAtMs <= d)
            }

            // 4. NAS configs unioned by id, honoring deletions
            val nasById = LinkedHashMap<String, MusicNASConfig>()
            for (n in incomingNas + localNas) if (!nasById.containsKey(n.id)) nasById[n.id] = n
            val mergedNas = nasById.values.filter { (delNas[it.id] ?: 0L) <= 0L }

            // 5. Music source prefs & account login cookies (LWW per platform — never wipe local login with empty remote!)
            val mergedSources = localSources.toMutableList()
            if (mergedSources.isEmpty()) mergedSources.addAll(incomingSources)
            for (inc in incomingSources) {
                val k = inc.kind.id
                val incCookie = inc.customCookie?.trim()?.takeIf { it.isNotEmpty() }
                val hasIncCookie = incCookie != null
                val incU = incomingMeta.sourceUpdatedAt[k] ?: if (hasIncCookie) 1L else 0L
                val incO = incomingMeta.sourceLoggedOutAt[k] ?: 0L

                val idx = mergedSources.indexOfFirst { it.kind == inc.kind }
                if (idx >= 0) {
                    val cur = mergedSources[idx]
                    val locCookie = cur.customCookie?.trim()?.takeIf { it.isNotEmpty() }
                    val hasLocCookie = locCookie != null
                    val locU = localMeta.sourceUpdatedAt[k] ?: if (hasLocCookie) 1L else 0L
                    val locO = localMeta.sourceLoggedOutAt[k] ?: 0L
                    val bestO = maxOf(locO, incO)
                    val bestU = maxOf(locU, incU)
                    if (bestO > 0L) srcOut[k] = bestO
                    if (bestU > 0L) srcUpd[k] = bestU

                    if (bestO > bestU) {
                        mergedSources[idx] = cur.copy(customCookie = null, accountNickname = null, accountAvatarURL = null)
                    } else if (hasIncCookie && (!hasLocCookie || incU >= locU)) {
                        mergedSources[idx] = cur.copy(
                            customCookie = incCookie,
                            accountNickname = inc.accountNickname?.takeIf { it.isNotBlank() } ?: cur.accountNickname,
                            accountAvatarURL = inc.accountAvatarURL?.takeIf { it.isNotBlank() } ?: cur.accountAvatarURL,
                        )
                    }
                } else {
                    val added = if (incO > incU) inc.copy(customCookie = null, accountNickname = null, accountAvatarURL = null) else inc
                    mergedSources.add(added)
                    if (incO > 0L) srcOut[k] = maxOf(srcOut[k] ?: 0L, incO)
                    if (incU > 0L) srcUpd[k] = maxOf(srcUpd[k] ?: 0L, incU)
                }
            }

            return MergedMusicState(
                favorites = mergedFavs,
                recents = mergedRecents,
                playlists = mergedPlaylists,
                nas = mergedNas,
                sources = mergedSources,
                meta = MusicSyncMeta(
                    favAdded = favAdded,
                    favDeleted = favDeleted,
                    recentsPlayedAt = recentsAt,
                    deletedRecents = deletedRecents,
                    deletedPlaylists = delPls,
                    deletedNas = delNas,
                    sourceUpdatedAt = srcUpd,
                    sourceLoggedOutAt = srcOut,
                ),
            )
        }
    }

    private val gson = Gson()
    private val sp get() = ctx.getSharedPreferences("idj", Context.MODE_PRIVATE)
    var catalogId by mutableStateOf(sp.getString(CATALOG_KEY, null))
        private set

    fun selectCatalog(id: String) {
        if (catalogId == id) return
        catalogId = id
        sp.edit().putString(CATALOG_KEY, id).apply()
    }

    val cacheDir: File = File(ctx.cacheDir, "MusicAudioCache").apply { mkdirs() }
    private val nasTracksCacheFile: File = File(ctx.cacheDir, "MusicNASTracks.json")
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cacheDisk = Dispatchers.IO.limitedParallelism(1)
    private val nasDisk = Dispatchers.IO.limitedParallelism(1)
    private var nasLoad: Job? = null
    private var writing by mutableStateOf<Channel<ByteArray>?>(null)
    internal val cacheWriting get() = writing != null
    private val pendingSaves = mutableMapOf<String, Job>()
    private var editRevision = 0L
    private val libraryDisk = Dispatchers.IO.limitedParallelism(1)
    internal var cacheCapture: MusicCacheCapture? = null
        set(value) {
            field?.cancel()
            field = value
        }
    internal val nasSyncs = androidx.compose.runtime.mutableStateMapOf<String, NasSync>()
    private val nasTracksByConfig = androidx.compose.runtime.mutableStateMapOf<String, List<MusicTrack>>()

    private inner class Lists {
        var favorites by mutableStateOf(loadList(FAVORITES_KEY, object : TypeToken<List<MusicTrack>>() {}).orEmpty())
        var playlists by mutableStateOf(loadList(PLAYLISTS_KEY, object : TypeToken<List<MusicPlaylist>>() {}).orEmpty())
        var cloudPlaylists by mutableStateOf(loadList(CLOUD_PLAYLISTS_KEY, object : TypeToken<List<MusicPlaylist>>() {}).orEmpty())
        var recents by mutableStateOf(loadList(RECENTS_KEY, object : TypeToken<List<MusicTrack>>() {}).orEmpty())
    }

    private var lists by mutableStateOf(lazy { Lists() })
    val favorites get() = lists.value.favorites
    val playlists get() = lists.value.playlists
    val cloudPlaylists get() = lists.value.cloudPlaylists
    val recents get() = lists.value.recents
    private var cloudPlaylistGeneration = 0L
    var syncingCloudPlaylists by mutableStateOf(false)
        private set
    internal var cloudSyncFailures by mutableStateOf(emptySet<String>())
        private set
    var sourcePrefs by mutableStateOf<List<MusicSourcePref>>(emptyList())
        private set
    var nasConfigs by mutableStateOf<List<MusicNASConfig>>(emptyList())
        private set
    var syncMeta by mutableStateOf(MusicSyncMeta())
        private set
    var settings by mutableStateOf(MusicSettings())
        private set
    var nasTracks by mutableStateOf<List<MusicTrack>>(emptyList())
        private set
    internal var nasRevision by mutableStateOf(0L)
        private set
    var cacheBytes by mutableLongStateOf(0L)
        private set
    var cachedCount by mutableStateOf(0)
        private set
    internal var cachedStems by mutableStateOf(emptySet<String>())
        private set

    init {
        loadPreferences()
        ioScope.launch(cacheDisk) {
            cacheDir.listFiles()?.filter { it.extension == "part" || it.extension.equals("audio", true) }?.forEach { it.delete() }
            updateCacheStats()
        }
    }

    suspend fun prepareLibrary() {
        val snapshot = lists
        if (!snapshot.isInitialized()) withContext(Dispatchers.IO) { snapshot.value }
    }

    suspend fun flushForBackup() {
        while (pendingSaves.values.any { it.isActive }) pendingSaves.values.toList().forEach { it.join() }
    }

    suspend fun reloadFromPrefs() {
        do {
            flushForBackup()
            val revision = editRevision
            val loaded = withContext(Dispatchers.IO) { Lists() }
            if (revision == editRevision) lists = lazyOf(loaded)
        } while (revision != editRevision)
        loadPreferences()
        AppAudioArbiter.reloadFromPrefs()
    }

    private fun loadPreferences() {
        restoreNasConfigs(loadList(NAS_KEY, object : TypeToken<List<MusicNASConfig>>() {}) ?: emptyList())
        syncMeta = runCatching {
            sp.getString(SYNC_META_KEY, null)?.let { gson.fromJson(it, MusicSyncMeta::class.java) }
        }.getOrNull() ?: MusicSyncMeta()
        settings = runCatching {
            sp.getString(SETTINGS_KEY, null)?.let { gson.fromJson(it, MusicSettings::class.java) }
        }.getOrNull() ?: MusicSettings()

        // Zero built-in online music platforms: only external `type: "music"` plugins + personal NAS + LX scripts.
        val loadedSources = loadList(SOURCES_KEY, object : TypeToken<List<MusicSourcePref>>() {})
        sourcePrefs = loadedSources.orEmpty().filter { it.kind == MusicSourceKind.PLUGIN }
    }

    val enabledOnlineSources: List<MusicSourceKind>
        get() = if (com.iduanju.jiebudiao.IdjApp.instance.plugins.musicPlugins().isEmpty() && com.iduanju.jiebudiao.IdjApp.instance.musicFreeStore.enabledPlugins().isEmpty()) {
            emptyList()
        } else {
            listOf(MusicSourceKind.PLUGIN)
        }

    fun cookieMap(): Map<MusicSourceKind, String> = buildMap {
        sourcePrefs.forEach { p ->
            p.customCookie?.trim()?.takeIf { it.isNotEmpty() }?.let { put(p.kind, it) }
        }
    }

    fun isSourceLoggedIn(kind: MusicSourceKind): Boolean =
        if (kind == MusicSourceKind.PLUGIN) hasAnyLoggedInSource
        else sourcePrefs.firstOrNull { it.kind == kind }?.customCookie?.trim()?.isNotEmpty() == true

    fun isTrackLoggedIn(track: MusicTrack): Boolean {
        val pid = track.routedToInstalledPlugin().pluginId?.trim().orEmpty()
        if (pid.isNotEmpty()) return com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.isLoggedIn(pid)
        return isSourceLoggedIn(track.source)
    }

    fun isFavorite(track: MusicTrack): Boolean = favorites.any { it.id == track.id }

    fun toggleFavorite(track: MusicTrack) {
        val edit = LibraryFavoriteEdit.create(favorites, listOf(track), remove = isFavorite(track))
        saveLibraryFavorites(edit.after, edit.metadata(syncMeta))
    }

    internal fun saveLibraryFavorites(next: List<MusicTrack>, meta: MusicSyncMeta) {
        lists.value.favorites = next
        syncMeta = meta
        save(FAVORITES_KEY, next, meta)
    }

    internal fun removeRecents(ids: Set<String>) {
        if (ids.isEmpty()) return
        val now = System.currentTimeMillis()
        val removed = syncMeta.deletedRecents.toMutableMap()
        for (id in ids) {
            removed[id] = maxOf(now, (syncMeta.recentsPlayedAt[id] ?: 0L) + 1L, (removed[id] ?: 0L) + 1L)
        }
        val next = recents.filterNot { it.id in ids }
        lists.value.recents = next
        syncMeta = syncMeta.copy(recentsPlayedAt = syncMeta.recentsPlayedAt - ids, deletedRecents = removed)
        save(RECENTS_KEY, next, syncMeta)
    }

    fun recordRecent(track: MusicTrack) {
        val now = System.currentTimeMillis()
        val next = buildList {
            add(track)
            recents.filterNotTo(this) { it.id == track.id }
        }
        val playedAt = LinkedHashMap(syncMeta.recentsPlayedAt)
        playedAt[track.id] = maxOf(now, (playedAt[track.id] ?: 0L) + 1L, (syncMeta.deletedRecents[track.id] ?: 0L) + 1L)
        lists.value.recents = next
        syncMeta = syncMeta.copy(recentsPlayedAt = playedAt)
        save(RECENTS_KEY, next, syncMeta)
    }

    fun createPlaylist(name: String, tracks: List<MusicTrack> = emptyList()): MusicPlaylist {
        val clean = name.trim().ifEmpty { "新建歌单" }
        val pl = MusicPlaylist(
            id = "pl-${System.currentTimeMillis()}-${(100..999).random()}",
            name = clean,
            subtitle = "${tracks.size} 首歌曲",
            coverURL = tracks.firstOrNull { it.coverURL.isNotBlank() }?.coverURL.orEmpty(),
            tracks = tracks,
        )
        val next = listOf(pl) + playlists
        lists.value.playlists = next
        save(PLAYLISTS_KEY, next, syncMeta)
        return pl
    }

    fun cloneChartAsPlaylist(name: String, tracks: List<MusicTrack>): Pair<Int, Int> {
        val unique = tracks.distinctBy { it.id }
        createPlaylist(name, unique)
        return unique.size to (tracks.size - unique.size)
    }

    fun addTrack(track: MusicTrack, playlistIds: Set<String>) {
        val next = playlists.map { pl ->
            if (pl.isCloud || pl.id !in playlistIds) pl
            else if (pl.tracks.any { it.id == track.id }) pl
            else {
                val updated = pl.tracks + track
                pl.copy(
                    tracks = updated,
                    subtitle = "${updated.size} 首歌曲",
                    coverURL = pl.coverURL.ifBlank { track.coverURL },
                )
            }
        }
        lists.value.playlists = next
        save(PLAYLISTS_KEY, next, syncMeta)
    }

    fun deletePlaylist(id: String) {
        val now = System.currentTimeMillis()
        val next = playlists.filterNot { it.id == id }
        val delPls = LinkedHashMap(syncMeta.deletedPlaylists)
        delPls[id] = maxOf(now, (delPls[id] ?: 0L) + 1L)
        lists.value.playlists = next
        syncMeta = syncMeta.copy(deletedPlaylists = delPls)
        save(PLAYLISTS_KEY, next, syncMeta)
    }

    fun setSourceEnabled(id: String, enabled: Boolean) {
        val next = sourcePrefs.map { if (it.id == id) it.copy(enabled = enabled) else it }
        sourcePrefs = next
        save(SOURCES_KEY, next)
    }

    fun moveSource(id: String, up: Boolean) {
        val idx = sourcePrefs.indexOfFirst { it.id == id }
        if (idx < 0) return
        val target = if (up) idx - 1 else idx + 1
        if (target !in sourcePrefs.indices) return
        val next = sourcePrefs.toMutableList()
        val item = next.removeAt(idx)
        next.add(target, item)
        sourcePrefs = next
        save(SOURCES_KEY, next)
    }

    fun setCookie(id: String, cookie: String?) {
        val clean = cookie?.trim()?.takeIf { it.isNotEmpty() }
        val kind = sourcePrefs.firstOrNull { it.id == id }?.kind
        val now = System.currentTimeMillis()
        val next = sourcePrefs.map {
            if (it.id == id) {
                if (clean == null) it.copy(customCookie = null, accountNickname = null, accountAvatarURL = null)
                else it.copy(customCookie = clean)
            } else it
        }
        sourcePrefs = next
        if (kind != null) {
            val upd = LinkedHashMap(syncMeta.sourceUpdatedAt)
            val out = LinkedHashMap(syncMeta.sourceLoggedOutAt)
            if (clean == null) {
                out[kind.id] = maxOf(now, (upd[kind.id] ?: 0L) + 1L)
            } else {
                upd[kind.id] = maxOf(now, (out[kind.id] ?: 0L) + 1L)
            }
            syncMeta = syncMeta.copy(sourceUpdatedAt = upd, sourceLoggedOutAt = out)
            save(SYNC_META_KEY, syncMeta)
        }
        save(SOURCES_KEY, next)
        if (clean == null && kind != null) {
            val filtered = cloudPlaylists.filterNot { it.source == kind }
            if (filtered.size != cloudPlaylists.size) {
                lists.value.cloudPlaylists = filtered
                save(CLOUD_PLAYLISTS_KEY, filtered)
            }
        }
    }

    fun setSourceAccount(id: String, cookie: String, nickname: String?, avatarURL: String?) {
        val kind = sourcePrefs.firstOrNull { it.id == id }?.kind
        val now = System.currentTimeMillis()
        val next = sourcePrefs.map {
            if (it.id == id) it.copy(customCookie = cookie.trim(), accountNickname = nickname, accountAvatarURL = avatarURL)
            else it
        }
        sourcePrefs = next
        if (kind != null) {
            val upd = LinkedHashMap(syncMeta.sourceUpdatedAt)
            val prevOut = syncMeta.sourceLoggedOutAt[kind.id] ?: 0L
            upd[kind.id] = maxOf(now, prevOut + 1L)
            syncMeta = syncMeta.copy(sourceUpdatedAt = upd)
            save(SYNC_META_KEY, syncMeta)
        }
        save(SOURCES_KEY, next)
    }

    fun logoutSource(id: String) = setCookie(id, null)

    val hasAnyLoggedInSource: Boolean
        get() {
            val ia = com.iduanju.jiebudiao.IdjApp.instance
            return ia.plugins.musicPlugins().any { ia.pluginAccounts.isLoggedIn(it.id) }
        }

    val loginFingerprint: String by derivedStateOf {
        val app = com.iduanju.jiebudiao.IdjApp.instance
        app.plugins.musicPlugins().mapNotNull { plugin ->
            val profile = app.pluginAccounts.profile(plugin.id) ?: return@mapNotNull null
            "${plugin.id}:${profile.id}:${app.pluginAccounts.generation(plugin.id)}"
        }.joinToString("|")
    }

    internal suspend fun <Result> forCurrentAccount(request: suspend () -> Result): Result? {
        val account = loginFingerprint
        val result = request()
        return result.takeIf { account == loginFingerprint }
    }

    fun findPlaylistById(id: String): MusicPlaylist? =
        playlists.firstOrNull { it.id == id }
            ?: cloudPlaylists.firstOrNull { it.id == id }
            ?: MusicProviderHub.findCachedRemotePlaylist(id)

    fun updateCloudPlaylistTracks(playlistId: String, tracks: List<MusicTrack>) {
        if (tracks.isEmpty()) return
        val idx = cloudPlaylists.indexOfFirst { it.id == playlistId }
        if (idx < 0) return
        val preview = tracks.take(300)
        val cur = cloudPlaylists[idx]
        if (cur.tracks == preview && cur.trackCountHint >= tracks.size) return
        val next = cloudPlaylists.toMutableList()
        next[idx] = cur.copy(tracks = preview, trackCountHint = maxOf(cur.trackCountHint, tracks.size))
        cacheCloudPlaylists(next)
    }

    private fun cacheCloudPlaylists(next: List<MusicPlaylist>) {
        if (cloudPlaylists == next) return
        lists.value.cloudPlaylists = next
        save(CLOUD_PLAYLISTS_KEY, next)
    }

    private suspend fun readCloudPlaylists(pluginId: String): List<MusicPlaylist>? = try {
        val plugin = PluginMusic(pluginId)
        val lists = linkedMapOf<String, MusicPlaylist>()
        var page = 1
        do {
            currentCoroutineContext().ensureActive()
            val batch = plugin.accountPlaylists(page++)
            val previous = lists.size
            batch.items.forEach { lists.putIfAbsent(it.id, it) }
        } while (batch.hasMore && lists.size > previous)
        lists.values.toList()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    suspend fun syncCloudPlaylists(): Int = withContext(Dispatchers.Main.immediate) {
        val ia = com.iduanju.jiebudiao.IdjApp.instance
        if (ia.pluginAccounts.restoring) return@withContext 0
        val loggedIn = ia.plugins.musicPlugins("accountPlaylists").filter { ia.pluginAccounts.isLoggedIn(it.id) }
        val activeIds = loggedIn.mapTo(HashSet()) { it.id }
        cloudSyncFailures = cloudSyncFailures.intersect(activeIds)
        run {
            val retained = retainCloudPlaylistsForAccounts(cloudPlaylists, activeIds)
            if (retained.size != cloudPlaylists.size) {
                lists.value.cloudPlaylists = retained
                save(CLOUD_PLAYLISTS_KEY, retained)
            }
        }
        if (loggedIn.isEmpty()) return@withContext 0
        if (syncingCloudPlaylists) return@withContext cloudPlaylists.size
        syncingCloudPlaylists = true
        val generation = cloudPlaylistGeneration
        val accountFingerprint = loginFingerprint
        try {
            val fetched = withContext(Dispatchers.IO) {
                loggedIn.associate { rec -> rec.id to readCloudPlaylists(rec.id) }
            }
            if (generation != cloudPlaylistGeneration || accountFingerprint != loginFingerprint) return@withContext cloudPlaylists.size
            cloudSyncFailures = fetched.filterValues { it == null }.keys
            val existing = cloudPlaylists.associate { it.id to it.tracks }
            val merged = fetched.flatMap { (id, lists) ->
                lists ?: cloudPlaylists.filter { it.pluginId == id }
            }.distinctBy { it.id }.map { pl ->
                if (pl.tracks.isEmpty()) {
                    val cached = existing[pl.id]
                    if (!cached.isNullOrEmpty()) pl.copy(tracks = cached) else pl
                } else pl
            }
            cacheCloudPlaylists(merged)
            merged.count { it.pluginId !in cloudSyncFailures }
        } finally {
            if (generation == cloudPlaylistGeneration) syncingCloudPlaylists = false
        }
    }

    internal fun setCloudPlaylistSnapshotForTest(items: List<MusicPlaylist>) {
        lists.value.cloudPlaylists = items
    }

    fun invalidateCloudPlaylists(pluginId: String) = invalidateCloudPlaylists(setOf(pluginId))

    internal fun invalidateCloudPlaylists(pluginIds: Set<String>) {
        cloudPlaylistGeneration++
        syncingCloudPlaylists = false
        cloudSyncFailures = cloudSyncFailures - pluginIds
        val next = cloudPlaylists.filter { !it.pluginId.isNullOrBlank() && it.pluginId !in pluginIds }
        if (next.size != cloudPlaylists.size) {
            lists.value.cloudPlaylists = next
            save(CLOUD_PLAYLISTS_KEY, next)
        }
    }

    internal suspend fun connectNAS(config: MusicNASConfig) {
        val tracks = MusicProviderHub.fetchNASTracks(config)
        awaitNasIndex()
        currentCoroutineContext().ensureActive()
        val next = nasConfigs.toMutableList()
        val idx = next.indexOfFirst { it.id == config.id }
        if (idx >= 0) next[idx] = config else next.add(0, config)
        val delNas = LinkedHashMap(syncMeta.deletedNas)
        delNas.remove(config.id)
        nasConfigs = next
        syncMeta = syncMeta.copy(deletedNas = delNas)
        save(NAS_KEY, next, syncMeta)
        updateNASTracks(tracks, config.id)
    }

    fun deleteNAS(id: String) {
        prepareNasIndex()
        val now = System.currentTimeMillis()
        val next = nasConfigs.filterNot { it.id == id }
        val delNas = LinkedHashMap(syncMeta.deletedNas)
        delNas[id] = maxOf(now, (delNas[id] ?: 0L) + 1L)
        nasConfigs = next
        rebuildNASTracks()
        syncMeta = syncMeta.copy(deletedNas = delNas)
        save(NAS_KEY, next, syncMeta)
    }

    suspend fun mergeFromBackup(incoming: MergedMusicState) {
        while (true) {
            flushForBackup()
            val revision = editRevision
            val local = MergedMusicState(favorites, recents, playlists, nasConfigs, sourcePrefs, syncMeta)
            val (merged, editor) = withContext(Dispatchers.Default) {
                val result = mergeState(local.favorites, local.recents, local.playlists, local.nas, local.sources, local.meta,
                    incoming.favorites, incoming.recents, incoming.playlists, incoming.nas, incoming.sources, incoming.meta)
                result to sp.edit()
                    .putString(FAVORITES_KEY, gson.toJson(result.favorites))
                    .putString(RECENTS_KEY, gson.toJson(result.recents))
                    .putString(PLAYLISTS_KEY, gson.toJson(result.playlists))
                    .putString(NAS_KEY, gson.toJson(result.nas))
                    .putString(SOURCES_KEY, gson.toJson(result.sources))
                    .putString(SYNC_META_KEY, gson.toJson(result.meta))
            }
            if (revision != editRevision) continue
            lists.value.favorites = merged.favorites
            lists.value.recents = merged.recents
            lists.value.playlists = merged.playlists
            restoreNasConfigs(merged.nas)
            sourcePrefs = merged.sources
            syncMeta = merged.meta
            editor.apply()
            return
        }
    }

    private fun restoreNasConfigs(configs: List<MusicNASConfig>) {
        if (configs == nasConfigs) return
        if (nasTracksByConfig.isEmpty()) prepareNasIndex()
        val previous = nasConfigs.associateBy { it.id }
        nasConfigs = configs
        if (nasTracksByConfig.isEmpty()) return
        for (config in configs) {
            val old = previous[config.id] ?: continue
            if (old.kind != config.kind || old.cacheOwner() != config.cacheOwner()) {
                nasTracksByConfig.remove(config.id)
                nasSyncs.remove(config.id)
            }
        }
        rebuildNASTracks()
    }

    fun nasIndex(configId: String): List<MusicTrack> = nasTracksByConfig[configId].orEmpty()

    fun nasTrackCount(configId: String): Int = nasIndex(configId).size

    internal fun hasNasIndex(configId: String) = configId in nasTracksByConfig

    internal fun updateNASTracks(tracks: List<MusicTrack>, configId: String) {
        nasSyncs[configId] = NasSync.Updated
        if (nasTracksByConfig[configId] == tracks) return
        nasTracksByConfig[configId] = tracks
        rebuildNASTracks()
    }

    private fun rebuildNASTracks() {
        val validIds = nasConfigs.mapTo(HashSet()) { it.id }
        nasSyncs.keys.retainAll(validIds)
        nasTracksByConfig.keys.retainAll(validIds)
        val previous = nasTracks
        nasTracks = nasConfigs.asSequence().flatMap { nasTracksByConfig[it.id].orEmpty() }.distinctBy { it.id }.toList()
        if (previous !== nasTracks) nasRevision++
        persistNASTracksAsync(nasTracksByConfig.toMap())
    }

    internal fun prepareNasIndex() {
        if (nasLoad != null || nasConfigs.isEmpty()) return
        val configs = nasConfigs
        nasLoad = ioScope.launch(nasDisk) {
            val loaded = runCatching {
                if (!nasTracksCacheFile.isFile) return@runCatching null
                val type = object : TypeToken<Map<String, List<MusicTrack>>>() {}.type
                nasTracksCacheFile.bufferedReader().use { gson.fromJson<Map<String, List<MusicTrack>>>(it, type) }
            }.getOrNull() ?: return@launch
            if (loaded.isEmpty()) return@launch
            val legacy = loaded["_default"].orEmpty().groupBy { it.libraryDevice }
            val index = configs.mapNotNull { config -> (loaded[config.id] ?: legacy[config.id])?.let { config.id to it } }.toMap()
            val tracks = index.values.asSequence().flatten().distinctBy { it.id }.toList()
            withContext(Dispatchers.Main) {
                if (nasTracksByConfig.isEmpty() && configs == nasConfigs) {
                    nasTracksByConfig.putAll(index)
                    nasTracks = tracks
                    nasRevision++
                    if (loaded.keys != index.keys) persistNASTracksAsync(index)
                } else {
                    for (config in nasConfigs) {
                        if (config.id in nasTracksByConfig || config !in configs) continue
                        nasTracksByConfig[config.id] = index[config.id] ?: continue
                    }
                    rebuildNASTracks()
                }
            }
        }
    }

    internal suspend fun awaitNasIndex() {
        prepareNasIndex()
        nasLoad?.join()
    }

    internal suspend fun nasTracksForPlayback(): List<MusicTrack> = withContext(Dispatchers.Main.immediate) {
        awaitNasIndex()
        nasTracks
    }

    private fun persistNASTracksAsync(snapshot: Map<String, List<MusicTrack>>) {
        ioScope.launch(nasDisk) {
            runCatching {
                if (snapshot.isEmpty()) {
                    if (nasTracksCacheFile.exists()) nasTracksCacheFile.delete()
                } else {
                    nasTracksCacheFile.replaceAtomically { file -> file.bufferedWriter().use { gson.toJson(snapshot, it) } }
                }
            }
        }
    }

    fun updateSettings(transform: (MusicSettings) -> MusicSettings) {
        settings = transform(settings)
        save(SETTINGS_KEY, settings)
    }

    // LRU Audio Cache

    private fun detectAudioExtension(bytes: ByteArray, sourceUrl: String? = null): String? {
        if (bytes.size < 12) return null
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        if (b0 == 0x3C || b0 == 0x7B) return null // reject HTML / JSON
        if (b0 == 0x66 && b1 == 0x4C && b2 == 0x61 && b3 == 0x43) return "flac"
        if (bytes[4].toInt() == 0x66 && bytes[5].toInt() == 0x74 && bytes[6].toInt() == 0x79 && bytes[7].toInt() == 0x70) return "m4a"
        if ((b0 == 0x49 && b1 == 0x44 && b2 == 0x33) || (b0 == 0xFF && (b1 and 0xE0) == 0xE0)) return "mp3"
        if (b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46) return "wav"
        val ext = sourceUrl?.substringBefore('?')?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
        return ext.takeIf { it in musicCacheFormats }
    }

    internal fun cachedAudio(track: MusicTrack, lxSourceId: String?, exact: MusicAudioQuality?): MusicProviderHub.ResolvedAudio? {
        val stem = musicCacheStem(track, lxSourceId = lxSourceId) ?: return null
        val tiers = if (exact != null) listOf(exact) else MusicAudioQuality.entries.asReversed() + null
        for (quality in tiers) {
            for (ext in musicCacheFormats) {
                val file = File(cacheDir, "$stem.${quality?.id ?: "original"}.$ext")
                if (!file.isFile || file.length() < MUSIC_CACHE_MIN_BYTES) continue
                file.setLastModified(System.currentTimeMillis())
                return MusicProviderHub.ResolvedAudio(
                    file.toURI().toString(), emptyMap(), track.source,
                    "${quality?.shortBadge ?: ext.uppercase(Locale.ROOT)} · 离线缓存", MusicEntitlement.FULL,
                    isCached = true, recordingId = track.id, lxSourceId = lxSourceId, recording = track, quality = quality,
                    cacheStem = stem,
                )
            }
        }
        return null
    }

    internal val musicCacheBudget: Long get() = settings.maxCacheMB.coerceAtLeast(128) * 1024L * 1024L

    internal fun writeMusicCache(capture: MusicCacheCapture, chunks: Channel<ByteArray>) {
        ioScope.launch(cacheDisk) {
            var partial: File? = null
            try {
                fun eligible() = capture.isCurrent(chunks) && (!settings.wifiOnlyCache || ctx.musicNetwork(wifi = true))
                if (!eligible()) return@launch
                writing = chunks
                val stem = capture.stem
                val file = File.createTempFile(stem, ".part", cacheDir)
                partial = file
                val first = chunks.receiveCatching().getOrNull() ?: return@launch
                if (capture.cancelled) return@launch
                val format = detectAudioExtension(first, capture.url) ?: return@launch
                file.outputStream().use { output ->
                    output.write(first)
                    var sinceCheck = 0
                    for (chunk in chunks) {
                        if (capture.cancelled) return@launch
                        sinceCheck += chunk.size
                        if (sinceCheck >= 1024 * 1024) {
                            if (!eligible()) return@launch
                            sinceCheck = 0
                        }
                        output.write(chunk)
                    }
                }
                if (!capture.ready.await() || !eligible() || file.length() > musicCacheBudget) return@launch
                if (stem != musicCacheStem(capture.track, lxSourceId = capture.lxSourceId)) return@launch
                val tier = capture.quality?.takeUnless { it >= MusicAudioQuality.LOSSLESS && format != "flac" && format != "wav" }
                val siblings = cacheDir.listFiles().orEmpty().filter { it.name.startsWith("$stem.") && it.extension in musicCacheFormats }
                fun rank(audio: File) = MusicAudioQuality.entries.indexOfFirst { it.id == audio.nameWithoutExtension.substringAfterLast('.') }
                val priority = tier?.ordinal ?: -1
                if (siblings.any { rank(it) > priority && it.length() >= MUSIC_CACHE_MIN_BYTES }) return@launch
                val target = File(cacheDir, "$stem.${tier?.id ?: "original"}.$format")
                if (!capture.publish(chunks, file, target)) return@launch
                siblings.filterNot { it == target }.forEach { it.delete() }
                updateCacheStats(trim = true)
            } catch (_: java.io.IOException) {
                return@launch
            } catch (_: SecurityException) {
                return@launch
            } finally {
                if (writing === chunks) writing = null
                chunks.cancel()
                partial?.delete()
            }
        }
    }

    internal suspend fun clearCache(): Int {
        cacheCapture = null
        return withContext(cacheDisk) {
            try {
                cacheDir.listFiles()?.forEach { if (it.isFile) it.delete() }
                updateCacheStats()
            } catch (_: SecurityException) {
                -1
            }
        }
    }

    fun refreshCacheStats() {
        ioScope.launch(cacheDisk) { updateCacheStats() }
    }

    private fun updateCacheStats(trim: Boolean = false): Int {
        val files = cacheDir.listFiles()?.filter { it.extension in musicCacheFormats && it.isFile } ?: return -1
        var count = files.size
        val stems = HashSet<String>(count)
        var bytes = files.sumOf { file ->
            val size = file.length()
            if (size >= MUSIC_CACHE_MIN_BYTES && file.name.startsWith("v2-")) stems.add(file.name.substringBefore('.'))
            size
        }
        val limit = musicCacheBudget
        if (trim && bytes > limit) {
            val oldest = files.map { it to it.lastModified() }.sortedBy { it.second }
            for ((file, _) in oldest) {
                if (bytes <= limit) break
                val length = file.length()
                if (file.delete()) {
                    stems.remove(file.name.substringBefore('.'))
                    count--
                    bytes -= length
                }
            }
        }
        ioScope.launch(Dispatchers.Main) {
            cachedCount = count
            cacheBytes = bytes
            cachedStems = stems
        }
        return count
    }

    val formattedCacheSize: String
        get() {
            val mb = cacheBytes.toDouble() / (1024.0 * 1024.0)
            return if (mb >= 1024.0) String.format(Locale.US, "%.2f GB", mb / 1024.0)
            else String.format(Locale.US, "%.1f MB", mb)
        }

    private fun <T> loadList(key: String, type: TypeToken<T>): T? = runCatching {
        sp.getString(key, null)?.let { gson.fromJson<T>(it, type.type) }
    }.getOrNull()

    private fun save(key: String, value: Any, meta: MusicSyncMeta? = null) {
        editRevision++
        if (key == SETTINGS_KEY) {
            sp.edit().putString(key, gson.toJson(value)).apply()
            return
        }
        pendingSaves[key]?.cancel()
        pendingSaves[key] = ioScope.launch(libraryDisk) {
            val encoded = gson.toJson(value)
            val timestamps = meta?.let { gson.toJson(it) }
            withContext(Dispatchers.Main) {
                if (key == SYNC_META_KEY && value !== syncMeta) return@withContext
                val editor = sp.edit().putString(key, encoded)
                if (meta === syncMeta) editor.putString(SYNC_META_KEY, timestamps)
                editor.apply()
            }
        }
    }
}
