package com.iduanju.jiebudiao.music

import android.content.ContentUris
import android.provider.MediaStore.Audio.Media
import com.iduanju.jiebudiao.IdjApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.net.Proxy
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 100% client-side serverless music provider hub for Android (direct upstream only, Proxy.NO_PROXY).
 * Direct upstream HTTP clients for NetEase, QQ Music, Kugou (HTTP), LRCLIB, iTunes,
 * plus personal NAS direct clients (Navidrome/OpenSubsonic, Emby/Jellyfin, fnOS).
 */
object MusicProviderHub {
    internal const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    internal const val DESKTOP_UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    internal val stableDeviceId: String by lazy { md5Hex("iduanju-android-${UUID.randomUUID()}") }

    internal val directClient = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    internal val client = directClient

    internal val noRedirectClient = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    internal val longPollClient = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(38, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    data class ResolvedAudio(
        val url: String,
        val headers: Map<String, String>,
        val actualSource: MusicSourceKind,
        val qualityLabel: String,
        val entitlement: MusicEntitlement,
        val isCached: Boolean,
        val sourceLabel: String = "",
        val recordingId: String? = null,
        val lxSourceId: String? = null,
    )

    private class DetailCache<Item> {
        private val entries = LinkedHashMap<String, Pair<MusicCatalogSource?, Item>>(16, .75f, true)

        fun put(id: String, pluginId: String?, item: Item) {
            val source = pluginId?.takeIf { it.isNotBlank() }?.let { catalogForDetail(it) ?: return }
            synchronized(entries) {
                entries[id] = source to item
                if (entries.size > 16) entries.remove(entries.keys.first())
            }
        }

        fun get(id: String): Item? {
            val (source, item) = synchronized(entries) { entries[id] } ?: return null
            return if (source == null || source == catalogForDetail(source.id)) item else null
        }
    }

    private val chartsById = DetailCache<MusicChart>()
    private val remotePlaylistsById = DetailCache<MusicPlaylist>()

    enum class DailyOrigin(val title: String) {
        PersonalDaily("猜你喜欢"), PublicDaily("每日推荐"), ChartSelection("榜单精选"),
    }

    data class DailyRecResult(
        val tracks: List<MusicTrack>,
        val origin: DailyOrigin,
        val subtitle: String,
    )

    internal fun rememberChart(chart: MusicChart) {
        chartsById.put(chart.id, chart.pluginId, chart)
    }

    internal fun rememberPlaylist(playlist: MusicPlaylist) {
        if (playlist.source != null || !playlist.pluginId.isNullOrBlank()) {
            remotePlaylistsById.put(playlist.id, playlist.pluginId, playlist)
        }
    }

    fun findCachedChart(id: String): MusicChart? = chartsById.get(id)

    data class PersonalFMResult(
        val tracks: List<MusicTrack>,
        val isPersonalized: Boolean,
        val sourceLabel: String,
    )

    data class RecommendPlaylistsResult(
        val playlists: List<MusicPlaylist>,
        val isPersonalized: Boolean,
    )

    fun findCachedRemotePlaylist(id: String): MusicPlaylist? = remotePlaylistsById.get(id)

    internal fun parseNetEaseSongObj(t: JSONObject, loggedIn: Boolean = false): MusicTrack? {
        val tid = t.optLong("id", 0L).takeIf { it > 0L }?.toString() ?: return null
        val title = t.optString("name").trim().takeIf { it.isNotEmpty() } ?: return null
        val arArr = t.optJSONArray("ar") ?: t.optJSONArray("artists")
        val artists = parseJoinedNames(arArr, "name").ifBlank { "未知歌手" }
        val arId = arArr?.optJSONObject(0)?.optLong("id", 0L)?.takeIf { it > 0L }?.toString()
        val al = t.optJSONObject("al") ?: t.optJSONObject("album")
        val album = al?.optString("name").orEmpty()
        val alId = al?.optLong("id", 0L)?.takeIf { it > 0L }?.toString()
        val cover = secureHttps(al?.optString("picUrl").orEmpty().ifBlank { al?.optString("blurPicUrl").orEmpty() })
        val rawDt = t.optLong("dt", 0L).takeIf { it > 0L } ?: t.optLong("duration", 210_000L)
        val fee = t.optInt("fee", 0)
        val ent = if (!loggedIn && (fee == 1 || fee == 4)) MusicEntitlement.PREVIEW else MusicEntitlement.FULL
        return MusicTrack(
            id = "netease:$tid",
            title = title,
            artist = artists,
            album = album,
            coverURL = cover,
            duration = (rawDt / 1000.0).coerceAtLeast(30.0),
            sourceId = MusicSourceKind.NETEASE.id,
            sourceTrackId = tid,
            qualityLabel = if (ent == MusicEntitlement.FULL) "HQ 320k" else "320k / 自动换源",
            entitlementName = ent.name,
            artistId = arId,
            albumId = alId,
        )
    }

    suspend fun fetchRemotePlaylistTracks(
        source: MusicSourceKind,
        remoteId: String,
        cookie: String?,
        pluginId: String? = null,
    ): List<MusicTrack> = withContext(Dispatchers.IO) {
        val rid = remoteId.trim()
        if (rid.isEmpty()) return@withContext emptyList()
        val owner = pluginId?.takeIf { it.isNotBlank() } ?: source.legacyMusicPluginId
        if (owner != null) {
            if (owner.startsWith("mf:")) {
                val mf = com.iduanju.jiebudiao.IdjApp.instance.musicFreeStore.plugin(owner) ?: return@withContext emptyList()
                return@withContext MusicFreeRuntime.fetchPlaylistTracks(mf, rid)
            }
            return@withContext PluginMusic(owner).playlistDetail(rid)
        }
        emptyList()
    }

    internal fun fetchNetEasePlaylistTracks(id: String, cookie: String?): List<MusicTrack> {
        val loggedIn = !cookie.isNullOrBlank()
        val hdrs = buildMap {
            put("Referer", "https://music.163.com/")
            put("User-Agent", UA)
            if (!cookie.isNullOrBlank()) put("Cookie", cookie)
        }
        val json = getJson("https://music.163.com/api/v6/playlist/detail?id=${enc(id)}&n=100&s=0", hdrs) ?: return emptyList()
        val pl = json.optJSONObject("playlist") ?: return emptyList()
        val direct = ArrayList<MusicTrack>()
        pl.optJSONArray("tracks")?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { parseNetEaseSongObj(it, loggedIn) }?.let { direct += it }
        }
        val allIds = ArrayList<String>()
        pl.optJSONArray("trackIds")?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.optLong("id", 0L)?.takeIf { it > 0L }?.let { allIds += it.toString() }
        }
        if (allIds.size <= direct.size || allIds.isEmpty()) return direct
        val targetIds = allIds.take(150)
        val byId = HashMap<String, MusicTrack>()
        direct.forEach { byId[it.sourceTrackId] = it }
        val missing = targetIds.filter { it !in byId }
        missing.chunked(50).forEach { chunk ->
            val cPayload = "[" + chunk.joinToString(",") { """{"id":$it}""" } + "]"
            val dJson = getJson("https://music.163.com/api/v3/song/detail?c=${enc(cPayload)}", hdrs) ?: return@forEach
            val songs = dJson.optJSONArray("songs") ?: return@forEach
            for (i in 0 until songs.length()) {
                songs.optJSONObject(i)?.let { parseNetEaseSongObj(it, loggedIn) }?.let { byId[it.sourceTrackId] = it }
            }
        }
        return targetIds.mapNotNull { byId[it] }.ifEmpty { direct }
    }

    internal fun fetchQQPlaylistTracks(dissid: String, cookie: String?): List<MusicTrack> {
        val didNum = dissid.toLongOrNull() ?: return emptyList()
        val body = JSONObject().apply {
            put("comm", JSONObject().put("ct", 24).put("cv", 0).put("format", "json"))
            put("req", JSONObject().apply {
                put("module", "music.srfDissInfo.aiDissInfo")
                put("method", "uniform_get_Dissinfo")
                put("param", JSONObject().put("disstid", didNum).put("song_begin", 0).put("song_num", 100).put("onlysonglist", 0))
            })
        }.toString()
        val hdrs = buildMap {
            put("Referer", "https://y.qq.com/")
            put("User-Agent", UA)
            if (!cookie.isNullOrBlank()) put("Cookie", cookie)
        }
        val json = postJson("https://u.y.qq.com/cgi-bin/musicu.fcg", body, hdrs) ?: return emptyList()
        val arr = json.optJSONObject("req")?.optJSONObject("data")?.optJSONArray("songlist") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                val mid = s.optString("mid").trim().takeIf { it.isNotEmpty() } ?: continue
                val name = MusicLyricsParser.decodeHtmlEntities(s.optString("name").ifBlank { s.optString("title") }.trim()).takeIf { it.isNotEmpty() } ?: continue
                val singers = s.optJSONArray("singer")
                val artistStr = parseJoinedNames(singers, "name").ifBlank { "未知歌手" }
                val singerMid = singers?.optJSONObject(0)?.optString("mid")?.takeIf { it.isNotBlank() }
                val al = s.optJSONObject("album")
                val alName = MusicLyricsParser.decodeHtmlEntities(al?.optString("name").orEmpty())
                val alMid = al?.optString("mid").orEmpty()
                val cover = if (alMid.isNotBlank()) "https://y.gtimg.cn/music/photo_new/T002R300x300M000$alMid.jpg" else ""
                val dur = s.optDouble("interval", 210.0).coerceAtLeast(30.0)
                add(MusicTrack("qq:$mid", name, artistStr, alName, cover, dur, MusicSourceKind.QQ.id, mid, qualityLabel = "SQ / 换源", entitlementName = MusicEntitlement.FULL.name, artistId = singerMid, albumId = alMid.takeIf { it.isNotBlank() }))
            }
        }
    }

    internal fun fetchKugouPlaylistTracks(globalCollectionId: String, cookie: String?): List<MusicTrack> {
        val (token, userid, _, dfid) = parseKugouCookie(cookie.orEmpty())
        val ts = (System.currentTimeMillis() / 1000L).toString()
        val bodyStr = """{"global_collection_id":"$globalCollectionId","page":1,"pagesize":100,"type":1}"""
        val qp = linkedMapOf("dfid" to dfid, "mid" to stableDeviceId, "uuid" to "-", "appid" to "1005", "clientver" to "11430", "clienttime" to ts)
        if (token.isNotBlank()) { qp["token"] = token; qp["userid"] = userid }
        qp["signature"] = kugouAndroidSign(qp, bodyStr)
        val json = postJson(
            "https://gateway.kugou.com/v4/get_list_info?${kugouQuery(qp)}",
            bodyStr,
            mapOf("User-Agent" to "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi", "x-router" to "cloudlist.service.kugou.com", "dfid" to dfid, "mid" to stableDeviceId, "clienttime" to ts),
        ) ?: return emptyList()
        val songs = json.optJSONObject("data")?.optJSONArray("songs") ?: return emptyList()
        return buildList {
            for (i in 0 until songs.length()) {
                val s = songs.optJSONObject(i) ?: continue
                val hash = s.optString("hash").trim().takeIf { it.isNotEmpty() } ?: continue
                val raw = s.optString("name").trim().takeIf { it.isNotEmpty() } ?: continue
                val parts = raw.split(" - ")
                val artist = if (parts.size >= 2) parts[0].trim() else parseJoinedNames(s.optJSONArray("singerinfo"), "name").ifBlank { "未知歌手" }
                val title = if (parts.size >= 2) parts.drop(1).joinToString(" - ").trim() else raw
                val cover = secureHttps(s.optString("cover").replace("{size}", "400"))
                val dur = (s.optDouble("timelen", 210_000.0) / 1000.0).coerceAtLeast(30.0)
                add(MusicTrack("kugou:$hash", title, artist, s.optJSONObject("albuminfo")?.optString("name").orEmpty(), cover, dur, MusicSourceKind.KUGOU.id, hash, qualityLabel = "HQ 320k", entitlementName = MusicEntitlement.FULL.name))
            }
        }
    }

    // ── Stream Resolution & Auto-Fallback ───────────────────────────────────────────────────────────

    private fun resolveLibraryFile(track: MusicTrack): ResolvedAudio? {
        val mediaId = track.sourceTrackId.toLongOrNull() ?: return null
        val uri = ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, mediaId)
        val resolver = IdjApp.instance.contentResolver
        val columns = arrayOf(Media.DATE_ADDED, Media.SIZE)
        val matches = try {
            resolver.query(uri, columns, null, null, null)?.use { cursor ->
                cursor.moveToFirst() && track.id == "local:$mediaId:${cursor.getLong(0)}:${cursor.getLong(1)}"
            }
        } catch (_: SecurityException) {
            return null
        }
        if (matches != true) return null
        return ResolvedAudio(uri.toString(), emptyMap(), track.source, track.qualityLabel, MusicEntitlement.FULL, isCached = false)
    }

    suspend fun resolveStream(
        track: MusicTrack,
        cachedFilePath: String?,
        enabledSources: List<MusicSourceKind>,
        nasTracks: suspend () -> List<MusicTrack>,
        cookies: Map<MusicSourceKind, String>,
        autoFallback: Boolean,
        preferredQuality: MusicAudioQuality = MusicAudioQuality.HIRES,
    ): ResolvedAudio? = withContext(Dispatchers.IO) {
        if (track.libraryLocal) return@withContext resolveLibraryFile(track)
        val track = track.routedToInstalledPlugin()
        var offline: ResolvedAudio? = null
        if (!cachedFilePath.isNullOrBlank()) {
            val cachedFile = java.io.File(cachedFilePath)
            val ext = cachedFile.extension.lowercase(Locale.ROOT)
            val isCachedLossless = ext == "flac" || ext == "wav"
            val wantsLossless = preferredQuality == MusicAudioQuality.HIRES || preferredQuality == MusicAudioQuality.LOSSLESS
            val isLoggedInOnline = track.pluginId?.let { com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.isLoggedIn(it) } == true
            val shouldUpgradeLossyCache = isLoggedInOnline && wantsLossless && !isCachedLossless
            val fileBytes = cachedFile.length()
            if (fileBytes >= MUSIC_CACHE_MIN_BYTES) {
                val estKbps = if (track.duration > 10.0 && fileBytes > 0L) ((fileBytes * 8.0) / (track.duration * 1000.0)).toInt() else 0
                val qLabel = when {
                    isCachedLossless && estKbps >= 1200 -> "Hi-Res 母带 · 离线缓存"
                    isCachedLossless -> "FLAC 无损 · 离线缓存"
                    ext == "mp3" && estKbps >= 260 -> "HQ 320k · 离线缓存"
                    ext == "mp3" -> "MP3 · 离线缓存"
                    ext == "m4a" || ext == "aac" -> "AAC · 离线缓存"
                    else -> "${track.qualityLabel} · 离线缓存"
                }
                offline = ResolvedAudio(
                    url = "file://$cachedFilePath",
                    headers = emptyMap(),
                    actualSource = track.source,
                    qualityLabel = qLabel,
                    entitlement = MusicEntitlement.FULL,
                    isCached = true,
                )
                if (!shouldUpgradeLossyCache || !IdjApp.instance.musicNetwork(wifi = false)) return@withContext offline
            }
        }

        // Direct NAS / pre-populated stream
        if (!track.streamURL.isNullOrBlank()) {
            val hdrs = HashMap<String, String>()
            track.extraMeta?.filterKeys { it.startsWith("header:") }
                ?.forEach { (k, v) -> hdrs[k.removePrefix("header:")] = v }
            track.extraMeta?.get("headersJson")?.let { raw ->
                runCatching {
                    val o = JSONObject(raw)
                    for (k in o.keys()) hdrs[k] = o.optString(k)
                }
            }
            return@withContext ResolvedAudio(
                url = track.streamURL,
                headers = hdrs,
                actualSource = track.source,
                recordingId = track.id,
                qualityLabel = track.qualityLabel,
                entitlement = if (track.source.isNAS) MusicEntitlement.FULL else track.entitlement,
                isCached = false,
            )
        }

        // LX Music custom JS sources (priority mode)
        val (lxSources, preferLX) = runCatching { com.iduanju.jiebudiao.IdjApp.instance.lxMusicStore.snapshotForResolver() }
            .getOrDefault(emptyList<LXMusicSourceConfig>() to false)
        if (preferLX && lxSources.isNotEmpty()) {
            LXMusicRuntime.resolveAudio(track, preferredQuality, lxSources)?.let { return@withContext it }
        }

        // Primary music plugin resolver (idj1 or MusicFree)
        val primary: ResolvedAudio? = track.pluginId?.let { pid ->
            if (pid.startsWith("mf:")) {
                com.iduanju.jiebudiao.IdjApp.instance.musicFreeStore.plugin(pid)?.let { mf ->
                    runCatching { MusicFreeRuntime.resolveAudio(mf, track, preferredQuality) }.getOrNull()
                }
            } else {
                runCatching { PluginMusic(pid).play(track, preferredQuality) }.getOrNull()
            }
        }
        if (primary != null && primary.entitlement == MusicEntitlement.FULL) {
            return@withContext primary
        }
        ensureActive()
        if (offline != null) return@withContext offline
        if (!autoFallback && track.pluginId != null) return@withContext primary

        // Upgrade preview-only or unavailable results via enabled LX Music custom sources
        if (!preferLX && lxSources.isNotEmpty()) {
            LXMusicRuntime.resolveAudio(track, preferredQuality, lxSources)?.let { return@withContext it }
        }

        if (!autoFallback) return@withContext primary

        // 1. Personal NAS match (always full lossless if user owns it)
        bestMatch(track, nasTracks())?.let { match ->
            if (!match.streamURL.isNullOrBlank()) {
                return@withContext ResolvedAudio(
                    url = match.streamURL,
                    headers = emptyMap(),
                    actualSource = match.source,
                    recordingId = match.id,
                    sourceLabel = match.sourceDisplayLabel,
                    qualityLabel = "NAS 原声 · ${match.qualityLabel}",
                    entitlement = MusicEntitlement.FULL,
                    isCached = false,
                )
            }
        }

        // 2. Cross-plugin automatic fallback (logged-in idj1 music plugins first, then MusicFree plugins)
        val ia = com.iduanju.jiebudiao.IdjApp.instance
        val orderedPlugins = ia.plugins.musicPlugins("search")
            .filter { it.id != track.pluginId }
            .sortedBy { if (ia.pluginAccounts.isLoggedIn(it.id)) 0 else 1 }
        for (rec in orderedPlugins) {
            ensureActive()
            val prov = PluginMusic(rec.id)
            val hits = runCatching { prov.search("${track.title} ${track.primaryArtistName}", 6) }.getOrDefault(emptyList())
            val match = bestMatch(track, hits) ?: continue
            if (preferLX && lxSources.isNotEmpty()) {
                LXMusicRuntime.resolveAudio(match, preferredQuality, lxSources)?.let { return@withContext it }
            }
            val res = runCatching { prov.play(match, preferredQuality) }.getOrNull()
            if (res != null && res.entitlement == MusicEntitlement.FULL) {
                return@withContext res
            }
            if (!preferLX && lxSources.isNotEmpty()) {
                LXMusicRuntime.resolveAudio(match, preferredQuality, lxSources)?.let { return@withContext it }
            }
            if (res != null && primary == null) {
                return@withContext res
            }
        }

        // 3. Cross-MusicFree automatic fallback
        val mfPlugins = ia.musicFreeStore.enabledPlugins("search")
            .filter { it.pluginID != track.pluginId }
        for (mf in mfPlugins) {
            ensureActive()
            val hits = runCatching { MusicFreeRuntime.search(mf, "${track.title} ${track.primaryArtistName}", 1, 6) }
                .getOrDefault(emptyList())
            val match = bestMatch(track, hits) ?: continue
            val res = runCatching { MusicFreeRuntime.resolveAudio(mf, match, preferredQuality) }.getOrNull()
            if (res != null && (res.entitlement == MusicEntitlement.FULL || primary == null)) {
                return@withContext res
            }
        }

        primary
    }

    suspend fun resolveFallbackStream(
        track: MusicTrack,
        excludingUrl: String,
        cookies: Map<MusicSourceKind, String>,
        requireFull: Boolean = false,
    ): ResolvedAudio? = withContext(Dispatchers.IO) {
        val track = track.routedToInstalledPlugin()
        val ia = com.iduanju.jiebudiao.IdjApp.instance
        val prefQ = ia.musicStore.settings.preferredQuality
        val (lxSources, _) = runCatching { ia.lxMusicStore.snapshotForResolver() }
            .getOrDefault(emptyList<LXMusicSourceConfig>() to false)

        // 1. Personal NAS match
        bestMatch(track, ia.musicStore.nasTracks)?.let { m ->
            val u = m.streamURL
            if (!u.isNullOrBlank() && u != excludingUrl) {
                return@withContext ResolvedAudio(
                    url = u,
                    headers = emptyMap(),
                    actualSource = m.source,
                    recordingId = m.id,
                    sourceLabel = m.sourceDisplayLabel,
                    qualityLabel = "NAS 原声 · ${m.qualityLabel}",
                    entitlement = MusicEntitlement.FULL,
                    isCached = false,
                )
            }
        }

        // 2. Remaining enabled LX Music custom sources (skipping the failed/preview URL)
        if (lxSources.isNotEmpty()) {
            LXMusicRuntime.resolveAudio(track, prefQ, lxSources, excludingUrl = excludingUrl)?.let { res ->
                if (!requireFull || res.entitlement == MusicEntitlement.FULL) return@withContext res
            }
        }

        // 3. Enabled idj1 music plugins (logged-in first)
        val orderedPlugins = ia.plugins.musicPlugins("search")
            .sortedBy { if (ia.pluginAccounts.isLoggedIn(it.id)) 0 else 1 }
        for (rec in orderedPlugins) {
            val prov = PluginMusic(rec.id)
            val cand = if (track.pluginId == rec.id) track else {
                bestMatch(track, runCatching { prov.search("${track.title} ${track.primaryArtistName}", 5) }.getOrDefault(emptyList()))
            } ?: continue
            val res = runCatching { prov.play(cand, prefQ) }.getOrNull()
            if (res != null && res.url != excludingUrl && (!requireFull || res.entitlement == MusicEntitlement.FULL)) {
                return@withContext res
            }
            if (cand.id != track.id && lxSources.isNotEmpty()) {
                LXMusicRuntime.resolveAudio(cand, prefQ, lxSources, excludingUrl = excludingUrl)?.let { lxRes ->
                    if (!requireFull || lxRes.entitlement == MusicEntitlement.FULL) return@withContext lxRes
                }
            }
        }

        // 4. Enabled MusicFree plugins
        for (mf in ia.musicFreeStore.enabledPlugins("search")) {
            val cand = if (track.pluginId == mf.pluginID) track else {
                bestMatch(track, runCatching { MusicFreeRuntime.search(mf, "${track.title} ${track.primaryArtistName}", 1, 5) }.getOrDefault(emptyList()))
            } ?: continue
            val res = runCatching { MusicFreeRuntime.resolveAudio(mf, cand, prefQ) }.getOrNull()
            if (res != null && res.url != excludingUrl && (!requireFull || res.entitlement == MusicEntitlement.FULL)) {
                return@withContext res
            }
        }
        null
    }


    @Volatile internal var cachedNetEaseAnonCookie: Pair<String, Long>? = null


    sealed class NetEaseSMSResult {
        data object Sent : NetEaseSMSResult()
        data class Failed(val message: String) : NetEaseSMSResult()
    }

    sealed class NetEasePhoneLoginResult {
        data class Authorized(val cookie: String, val nickname: String?, val avatarURL: String?) : NetEasePhoneLoginResult()
        data class RequiresWebOrQR(val message: String) : NetEasePhoneLoginResult()
        data class Failed(val message: String) : NetEasePhoneLoginResult()
    }

    data class NetEaseQRSession(
        val key: String,
        val url: String,
        val deviceId: String,
    )

    sealed class NetEaseQRPoll {
        data object Waiting : NetEaseQRPoll()
        data class Scanned(val nickname: String?) : NetEaseQRPoll()
        data object Expired : NetEaseQRPoll()
        data class Refused(val message: String) : NetEaseQRPoll()
        data class Authorized(val cookie: String) : NetEaseQRPoll()
        data class Failed(val message: String) : NetEaseQRPoll()
    }

    data class KugouQRSession(
        val key: String,
        val imageBase64: String?,
        val qrText: String,
    )

    sealed class KugouQRPoll {
        data object Waiting : KugouQRPoll()
        data class Scanned(val nickname: String?) : KugouQRPoll()
        data object Expired : KugouQRPoll()
        data class Authorized(val cookie: String, val nickname: String?, val avatarURL: String?) : KugouQRPoll()
        data class Failed(val message: String) : KugouQRPoll()
    }

    internal const val NETEASE_PC_APPVER = "3.1.17.204416"
    internal const val NETEASE_PC_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/91.0.4472.164 NeteaseMusicDesktop/3.1.17.204416 Safari/537.36"
    internal val secureRandom = java.security.SecureRandom()


    enum class KugouQRKind(val label: String) {
        KUGOU("酷狗扫码"),
        WECHAT("微信扫码"),
    }

    data class KugouWeChatQRSession(
        val uuid: String,
        val imageBase64: String?,
        val qrText: String,
    )

    internal const val KUGOU_PUB_KEY_B64 =
        "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDIAG7QOELSYoIJvTFJhMpe1s/gbjDJX51HBNnEl5HXqTW6lQ7LC8jr9fWZTwusknp+sVGzwd40MwP6U5yDE27M/X1+UR4tvOGOqp94TJtQ1EPnWGWXngpeIW5GxoQGao1rmYWAu6oi1z9XkChrsUdC6DJE5E221wf/4WLFxwAtRQIDAQAB"
    internal const val KUGOU_ANDROID_SALT = "OIlwieks28dk2k092lksi2UIkp"
    internal const val KUGOU_WX_APPID = "wx79f2c4418704b4f8"
    internal const val KUGOU_WX_SECRET = "4efcab88b700769e376e3f6087b8abc9"


    sealed class QQSMSResult {
        data object Sent : QQSMSResult()
        data class CaptchaRequired(val securityURL: String?) : QQSMSResult()
        data class Failed(val message: String) : QQSMSResult()
    }

    sealed class QQPhoneLoginResult {
        data class Authorized(val cookie: String, val nickname: String?, val avatarURL: String?) : QQPhoneLoginResult()
        data class Failed(val message: String) : QQPhoneLoginResult()
    }

    enum class QQQRKind(val label: String) {
        QQ("QQ 扫码"),
        WECHAT("微信扫码"),
    }

    data class QQQRSession(
        val kind: QQQRKind,
        val identifier: String,
        val imageBytes: ByteArray,
    )

    sealed class QQQRPoll {
        data object Waiting : QQQRPoll()
        data object Scanned : QQQRPoll()
        data object Expired : QQQRPoll()
        data object Refused : QQQRPoll()
        data class Authorized(val cookie: String, val nickname: String?, val avatarURL: String?) : QQQRPoll()
        data class Failed(val message: String) : QQQRPoll()
    }

    internal const val QQ_QIMEI_PUB_B64 =
        "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDEIxgwoutfwoJxcGQeedgP7FG9qaIuS0qzfR8gWkrkTZKM2iWHn2ajQpBRZjMSoSf6+KJGvar2ORhBfpDXyVtZCKpqLQ+FLkpncClKVIrBwv6PHyUvuCb0rIarmgDnzkfQAqVufEtR64iazGDKatvJ9y6B9NMbHddGSAUmRTCrHQIDAQAB"
    @Volatile internal var cachedQimei36: Pair<String, Long>? = null


    internal const val NAS_PAGE_SIZE = 200
    internal const val NAS_MAX_TRACKS = 10_000

}
