package com.iduanju.jiebudiao.music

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
                else com.iduanju.jiebudiao.IdjApp.instance.plugins.plugins.firstOrNull { it.id == pid }?.name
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
            else com.iduanju.jiebudiao.IdjApp.instance.plugins.plugins.firstOrNull { it.id == pid }?.name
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
