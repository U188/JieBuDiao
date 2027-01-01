package com.iduanju.jiebudiao.music

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.math.BigInteger
import java.net.Proxy
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

import com.iduanju.jiebudiao.music.MusicProviderHub.ResolvedAudio

// ── Lyrics (Installed Music Plugin -> LX JS -> LRCLIB -> Cross-Plugin Match) ────────────────────

suspend fun MusicProviderHub.fetchLyrics(
    track: MusicTrack,
    lrclibEnabled: Boolean,
    cookies: Map<MusicSourceKind, String>,
): List<MusicLyricLine> = withContext(Dispatchers.IO) {
    val track = track.routedToInstalledPlugin()
    track.pluginId?.let { pid ->
        val own = if (pid.startsWith("mf:")) {
            com.iduanju.jiebudiao.IdjApp.instance.musicFreeStore.plugin(pid)?.let { mf ->
                runCatching { MusicFreeRuntime.resolveLyrics(mf, track) }.getOrDefault(emptyList())
            }.orEmpty()
        } else {
            runCatching { PluginMusic(pid).lyrics(track) }.getOrDefault(emptyList())
        }
        if (own.isNotEmpty()) return@withContext own
    }
    for (mf in com.iduanju.jiebudiao.IdjApp.instance.musicFreeStore.enabledPlugins("lyric")) {
        if (mf.pluginID == track.pluginId) continue
        val res = if (mf.supports("search")) {
            val hits = runCatching { MusicFreeRuntime.search(mf, "${track.title} ${track.primaryArtistName}", 1, 5) }.getOrDefault(emptyList())
            val match = bestMatch(track, hits) ?: continue
            runCatching { MusicFreeRuntime.resolveLyrics(mf, match) }.getOrDefault(emptyList())
        } else {
            runCatching { MusicFreeRuntime.resolveLyrics(mf, track) }.getOrDefault(emptyList())
        }
        if (res.isNotEmpty()) return@withContext res
    }
    val lxSources = runCatching { com.iduanju.jiebudiao.IdjApp.instance.lxMusicStore.snapshotForResolver().first }.getOrDefault(emptyList())
    if (lxSources.isNotEmpty()) {
        val lxLyrics = LXMusicRuntime.resolveLyrics(track, lxSources)
        if (lxLyrics.isNotEmpty()) return@withContext lxLyrics
    }
    if (lrclibEnabled) {
        val lrc = fetchLRCLib(track.title, track.artist)
        if (lrc.isNotEmpty()) return@withContext lrc
    }
    for (rec in com.iduanju.jiebudiao.IdjApp.instance.plugins.musicPlugins("lyrics")) {
        if (rec.id == track.pluginId) continue
        val prov = PluginMusic(rec.id)
        val hits = runCatching { prov.search("${track.title} ${track.primaryArtistName}", 5) }.getOrDefault(emptyList())
        val match = bestMatch(track, hits) ?: continue
        val res = runCatching { prov.lyrics(match) }.getOrDefault(emptyList())
        if (res.isNotEmpty()) return@withContext res
    }
    emptyList()
}

internal fun MusicProviderHub.fetchQQLyrics(songMid: String): List<MusicLyricLine> {
    val mid = songMid.trim()
    if (mid.isEmpty()) return emptyList()
    val url = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=${enc(mid)}&nobase64=1&format=json&g_tk=5381"
    val json = getJson(url, mapOf("Referer" to "https://y.qq.com/", "User-Agent" to UA)) ?: return emptyList()
    val main = json.optString("lyric")
    if (main.isBlank()) return emptyList()
    val trans = json.optString("trans").takeIf { it.isNotBlank() }
    return MusicLyricsParser.parse(main, trans)
}

internal fun MusicProviderHub.fetchKugouLyrics(hash: String, title: String, artist: String, durationSec: Double): List<MusicLyricLine> {
    val cleanHash = hash.trim()
    val durMs = (durationSec * 1000.0).toLong().coerceAtLeast(1000L)
    val kw = enc("$artist-$title")
    val searchUrl = if (cleanHash.isNotEmpty()) {
        "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&hash=${enc(cleanHash)}&duration=$durMs&keyword=$kw"
    } else {
        "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&duration=$durMs&keyword=$kw"
    }
    val sJson = getJson(searchUrl, mapOf("User-Agent" to UA)) ?: return emptyList()
    val cand = sJson.optJSONArray("candidates")?.optJSONObject(0) ?: return emptyList()
    val cid = cand.optString("id").trim()
    val key = cand.optString("accesskey").trim()
    if (cid.isEmpty() || key.isEmpty()) return emptyList()
    val dlUrl = "https://lyrics.kugou.com/download?ver=1&client=pc&id=${enc(cid)}&accesskey=${enc(key)}&fmt=lrc&charset=utf8"
    val dJson = getJson(dlUrl, mapOf("User-Agent" to UA)) ?: return emptyList()
    val b64 = dJson.optString("content").trim()
    if (b64.isEmpty()) return emptyList()
    val lrc = runCatching {
        String(android.util.Base64.decode(b64, android.util.Base64.DEFAULT), Charsets.UTF_8)
    }.getOrNull().orEmpty()
    if (lrc.isBlank()) return emptyList()
    return MusicLyricsParser.parse(lrc)
}

internal fun MusicProviderHub.fetchNetEaseLyrics(songId: String, cookie: String?): List<MusicLyricLine> {
    val url = "https://music.163.com/api/song/lyric?id=$songId&lv=1&tv=1&rv=1"
    val hdrs = buildMap {
        put("Referer", "https://music.163.com/")
        put("User-Agent", UA)
        if (!cookie.isNullOrBlank()) put("Cookie", cookie)
    }
    val json = getJson(url, hdrs) ?: return emptyList()
    val main = json.optJSONObject("lrc")?.optString("lyric").orEmpty()
    if (main.isBlank()) return emptyList()
    val trans = json.optJSONObject("tlyric")?.optString("lyric")
    val roma = json.optJSONObject("romalrc")?.optString("lyric")
    return MusicLyricsParser.parse(main, trans, roma)
}

internal fun MusicProviderHub.fetchLRCLib(title: String, artist: String): List<MusicLyricLine> {
    val url = "https://lrclib.net/api/get?track_name=${enc(title)}&artist_name=${enc(artist)}"
    val json = getJson(url, mapOf("User-Agent" to "iDuanJu/1.6 (Android)")) ?: return emptyList()
    val synced = json.optString("syncedLyrics").takeUnless { json.isNull("syncedLyrics") }
    val plain = json.optString("plainLyrics").takeUnless { json.isNull("plainLyrics") }
    return MusicLyricsParser.parse(synced?.takeIf(String::isNotBlank) ?: plain.orEmpty())
}

// ── Personal NAS Direct Clients (Navidrome / Emby / fnOS) ───────────────────────────────────────

internal class NasFailure(val hint: String = "音乐服务响应异常，请核对服务器类型和地址。") : Exception(hint)

private const val NAS_AUTH_ERROR = "认证失败，请核对登录信息和曲库访问权限。"

private fun nasPageComplete(received: Int, added: Int, collected: Int, total: Int): Boolean {
    if (received > 0 && collected == 0) throw NasFailure()
    if ((received == 0 && collected < total) || (received > 0 && added == 0)) {
        throw NasFailure("曲库分页不完整，请稍后重试。")
    }
    return if (total > 0) collected >= total else received < MusicProviderHub.NAS_PAGE_SIZE
}

private suspend fun MusicProviderHub.nasJson(
    url: String, headers: Map<String, String> = emptyMap(), body: String? = null,
): JSONObject? = suspendCancellableCoroutine { continuation ->
    val request = Request.Builder().url(url)
    headers.forEach { (name, value) -> request.header(name, value) }
    if (body != null) request.post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
    val call = client.newCall(request.build())
    continuation.invokeOnCancellation { call.cancel() }
    continuation.resumeWith(runCatching {
        call.execute().use { response ->
            when (response.code) {
                401, 403 -> throw NasFailure(NAS_AUTH_ERROR)
                404, 405, 501 -> null
                in 200..299 -> JSONObject(response.body?.string().orEmpty())
                else -> throw NasFailure("音乐服务请求失败（HTTP ${response.code}），请稍后重试。")
            }
        }
    })
}

internal suspend fun MusicProviderHub.fetchNASTracks(config: MusicNASConfig): List<MusicTrack> = withContext(Dispatchers.IO) {
    val base = config.serverURL.trim().trimEnd('/')
    try {
        when (config.kind) {
            MusicSourceKind.NAVIDROME -> fetchNavidrome(base, config)
            MusicSourceKind.EMBY -> fetchEmby(base, config)
            MusicSourceKind.FNOS -> fetchFnos(base, config)
            else -> throw NasFailure()
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: NasFailure) {
        throw failure
    } catch (_: IOException) {
        throw NasFailure("无法连接服务器，请检查网络和服务器地址。")
    } catch (_: Exception) {
        throw NasFailure()
    }
}


internal suspend fun MusicProviderHub.fetchNavidrome(base: String, cfg: MusicNASConfig): List<MusicTrack> {
    val salt = "idj${(100000..999999).random()}"
    val token = md5Hex(cfg.passwordOrToken + salt)
    val auth = "u=${enc(cfg.username)}&t=$token&s=$salt&v=1.16.1&c=iDuanJu&f=json"

    suspend fun songsAt(path: String, key: String): JSONArray? {
        val json = nasJson("$base/rest/$path") ?: return null
        val response = json.optJSONObject("subsonic-response") ?: throw NasFailure()
        if (response.optString("status") == "failed" || !response.isNull("error")) {
            when (response.optJSONObject("error")?.optInt("code")) {
                in 40..44, 50 -> throw NasFailure(NAS_AUTH_ERROR)
                20, 30 -> return null
                else -> throw NasFailure()
            }
        }
        val result = response.optJSONObject(key) ?: return null
        return if (result.has("song")) result.getJSONArray("song") else JSONArray()
    }

    fun parseSongs(songs: JSONArray): List<MusicTrack> {
        return buildList {
            for (i in 0 until songs.length()) {
                val s = songs.optJSONObject(i) ?: continue
                val id = s.optString("id").takeIf { it.isNotBlank() } ?: continue
                val coverId = s.optString("coverArt")
                val cover = if (coverId.isNotBlank()) "$base/rest/getCoverArt?$auth&id=${enc(coverId)}&size=500" else ""
                val stream = "$base/rest/stream?$auth&id=${enc(id)}&format=raw"
                val suffix = s.optString("suffix").uppercase(Locale.ROOT).ifBlank { "LOSSLESS" }
                val br = s.optInt("bitRate", 0)
                add(
                    MusicTrack(
                        id = "navidrome:${cfg.id}:$id",
                        title = s.optString("title").ifBlank { "未知曲目" },
                        artist = s.optString("artist").ifBlank { "未知艺人" },
                        album = s.optString("album"),
                        coverURL = cover,
                        duration = s.optDouble("duration", 0.0),
                        sourceId = MusicSourceKind.NAVIDROME.id,
                        sourceTrackId = id,
                        streamURL = stream,
                        qualityLabel = if (br > 0) "$suffix ${br}k" else suffix,
                        entitlementName = MusicEntitlement.FULL.name,
                        extraMeta = mapOf("sourceName" to cfg.name),
                    ),
                )
            }
            if (songs.length() > 0 && isEmpty()) throw NasFailure()
        }
    }

    // OpenSubsonic full-library pagination via search3; fallback to getRandomSongs for legacy Subsonic servers.
    val collected = ArrayList<MusicTrack>()
    val seen = HashSet<String>()
    var offset = 0
    while (true) {
        currentCoroutineContext().ensureActive()
        val songs = songsAt("search3?$auth&query=&songCount=$NAS_PAGE_SIZE&songOffset=$offset&albumCount=0&artistCount=0", "searchResult3")
        if (songs == null) {
            if (offset != 0) throw NasFailure()
            val fallback = songsAt("getRandomSongs?$auth&size=200", "randomSongs") ?: throw NasFailure()
            return parseSongs(fallback)
        }
        if (songs.length() == 0) break
        var added = 0
        for (t in parseSongs(songs)) {
            if (seen.add(t.id)) {
                collected += t
                added++
            }
        }
        offset += songs.length()
        if (nasPageComplete(songs.length(), added, collected.size, 0)) break
    }
    return collected
}

internal suspend fun MusicProviderHub.fetchEmby(base: String, cfg: MusicNASConfig): List<MusicTrack> {
    val authHdr = "MediaBrowser Client=\"iDuanJu\", Device=\"Android\", DeviceId=\"idj-android\", Version=\"1.6\""
    val body = JSONObject().put("Username", cfg.username).put("Pw", cfg.passwordOrToken).toString()
    val login = if (cfg.username.isNotBlank()) {
        nasJson("$base/Users/AuthenticateByName", mapOf("X-Emby-Authorization" to authHdr), body) ?: throw NasFailure()
    } else null
    val accessToken = if (login == null) cfg.passwordOrToken.trim() else login.opt("AccessToken") as? String
    if (accessToken.isNullOrBlank()) throw NasFailure(NAS_AUTH_ERROR)
    val userId = login?.optJSONObject("User")?.optString("Id").orEmpty()
    val pathPrefix = if (userId.isNotBlank()) "$base/Users/$userId/Items" else "$base/Items"
    val encToken = enc(accessToken)
    val headers = mapOf("X-Emby-Token" to accessToken)

    val collected = ArrayList<MusicTrack>()
    val seen = HashSet<String>()
    var startIndex = 0
    var totalExpected = 0
    while (true) {
        currentCoroutineContext().ensureActive()
        val url = "$pathPrefix?IncludeItemTypes=Audio&Recursive=true&SortBy=Album,ParentIndexNumber,IndexNumber,SortName&SortOrder=Ascending&StartIndex=$startIndex&Limit=$NAS_PAGE_SIZE&Fields=MediaSources&api_key=$encToken"
        val json = nasJson(url, headers) ?: throw NasFailure()
        val items = json.getJSONArray("Items")
        totalExpected = maxOf(totalExpected, json.optInt("TotalRecordCount"))
        var added = 0
        for (i in 0 until items.length()) {
            val it = items.optJSONObject(i) ?: continue
            val id = it.optString("Id").takeIf { s -> s.isNotBlank() } ?: continue
            val trackId = "emby:${cfg.id}:$id"
            if (!seen.add(trackId)) continue
            val artistsArr = it.optJSONArray("Artists")
            val artistNames = buildList {
                if (artistsArr != null) {
                    for (j in 0 until artistsArr.length()) {
                        artistsArr.optString(j).trim().takeIf { s -> s.isNotEmpty() }?.let { add(it) }
                    }
                }
            }
            val artist = artistNames.joinToString(" / ").ifBlank {
                it.optString("AlbumArtist").trim().ifBlank { "未知艺人" }
            }
            var qLabel = "NAS 原流"
            val firstSrc = it.optJSONArray("MediaSources")?.optJSONObject(0)
            if (firstSrc != null) {
                val container = firstSrc.optString("Container").uppercase(Locale.ROOT)
                val br = firstSrc.optInt("Bitrate", 0) / 1000
                qLabel = when {
                    container.isNotBlank() && br > 0 -> "$container ${br}k"
                    container.isNotBlank() -> "$container 原流"
                    else -> "NAS 原流"
                }
            }
            val cover = "$base/Items/$id/Images/Primary?maxWidth=500&api_key=$encToken"
            val stream = "$base/Audio/$id/stream?static=true&api_key=$encToken"
            val dur = it.optLong("RunTimeTicks", 0L).toDouble() / 10_000_000.0
            collected += MusicTrack(
                id = trackId,
                title = it.optString("Name").ifBlank { "未知曲目" },
                artist = artist,
                album = it.optString("Album"),
                coverURL = cover,
                duration = dur,
                sourceId = MusicSourceKind.EMBY.id,
                sourceTrackId = id,
                streamURL = stream,
                qualityLabel = qLabel,
                entitlementName = MusicEntitlement.FULL.name,
                extraMeta = mapOf("sourceName" to cfg.name, "header:X-Emby-Token" to accessToken),
            )
            added++
        }
        if (nasPageComplete(items.length(), added, collected.size, totalExpected)) break
        startIndex += items.length()
    }
    return collected
}

internal suspend fun MusicProviderHub.fetchFnos(base: String, cfg: MusicNASConfig): List<MusicTrack> {
    suspend fun request(path: String, headers: Map<String, String>, body: String? = null): JSONObject {
        val json = nasJson("$base/$path", headers, body) ?: throw NasFailure()
        val code = json.optInt("code", 0)
        if (code == 401 || code == 403) throw NasFailure(NAS_AUTH_ERROR)
        if ((code != 0 && code != 200) || !json.optBoolean("success", true)) {
            if (body != null) throw NasFailure(NAS_AUTH_ERROR)
            throw NasFailure()
        }
        return json
    }

    // 1) Official fnOS Music v1 password-login + paginated track/list (parity with iOS)
    if (cfg.username.isNotBlank()) {
        val pwHash = MessageDigest.getInstance("SHA-256")
            .digest(cfg.passwordOrToken.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val loginBody = JSONObject()
            .put("username", cfg.username)
            .put("password", pwHash)
            .put("deviceId", "iduanju0000000000000000000000001")
            .toString()
        val login = request("music/api/v1/user/password-login", mapOf("X-Music-API" to "v1"), loginBody)
        val token = login.optJSONObject("data")?.opt("userToken") as? String
        if (token.isNullOrBlank()) throw NasFailure(NAS_AUTH_ERROR)
        val hdrs = mapOf("Cookie" to "music-token=$token", "X-Music-API" to "v1")
        val collected = ArrayList<MusicTrack>()
        val seen = HashSet<String>()
        var page = 1
        var totalExpected = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val data = request("music/api/v1/track/list?page=$page&pageSize=$NAS_PAGE_SIZE", hdrs).getJSONObject("data")
            val list = data.optJSONArray("list") ?: data.getJSONArray("tracks")
            totalExpected = maxOf(totalExpected, data.optInt("total", data.optInt("totalCount")))
            var added = 0
            for (i in 0 until list.length()) {
                val it = list.optJSONObject(i) ?: continue
                val guid = it.optString("guid").takeIf { s -> s.isNotBlank() } ?: continue
                val tid = "fnos:${cfg.id}:$guid"
                if (!seen.add(tid)) continue
                val artist = parseJoinedNames(it.optJSONArray("artists"), "name")
                    .ifBlank { it.optString("artist").ifBlank { "未知歌手" } }
                val coverId = it.optString("coverId")
                val cover = if (coverId.isNotBlank()) "$base/music/api/v1/static/cover?coverId=${enc(coverId)}&size=500" else ""
                collected += MusicTrack(
                    id = tid,
                    title = it.optString("title").ifBlank { "未知曲目" },
                    artist = artist,
                    album = it.optString("albumTitle"),
                    coverURL = cover,
                    duration = it.optDouble("duration", 210.0),
                    sourceId = MusicSourceKind.FNOS.id,
                    sourceTrackId = guid,
                    streamURL = "$base/music/api/v1/track/stream?guid=${enc(guid)}",
                    qualityLabel = "飞牛无损",
                    entitlementName = MusicEntitlement.FULL.name,
                    extraMeta = mapOf(
                        "sourceName" to cfg.name,
                        "header:Cookie" to "music-token=$token",
                        "header:X-Music-API" to "v1",
                    ),
                )
                added++
            }
            if (nasPageComplete(list.length(), added, collected.size, totalExpected)) break
            page++
        }
        return collected
    }

    // 2) Fallback bearer-token endpoint
    val hdrs = buildMap {
        put("User-Agent", UA)
        if (cfg.passwordOrToken.isNotBlank()) put("Authorization", "Bearer ${cfg.passwordOrToken}")
    }
    val collected = ArrayList<MusicTrack>()
    val seen = HashSet<String>()
    var page = 1
    var totalExpected = 0
    while (true) {
        currentCoroutineContext().ensureActive()
        val json = request("api/music/tracks?page=$page&limit=$NAS_PAGE_SIZE", hdrs)
        val arr = json.optJSONArray("data") ?: json.getJSONArray("items")
        totalExpected = maxOf(totalExpected, json.optInt("total", json.optInt("totalCount")))
        var added = 0
        for (i in 0 until arr.length()) {
            val it = arr.optJSONObject(i) ?: continue
            val id = it.optString("id").takeIf { s -> s.isNotBlank() } ?: continue
            val tid = "fnos:${cfg.id}:$id"
            if (!seen.add(tid)) continue
            val stream = it.optString("url").ifBlank { "$base/api/music/stream/$id" }
            collected += MusicTrack(
                id = tid,
                title = it.optString("title").ifBlank { "未知曲目" },
                artist = it.optString("artist").ifBlank { "未知艺人" },
                album = it.optString("album"),
                coverURL = it.optString("cover"),
                duration = it.optDouble("duration", 0.0),
                sourceId = MusicSourceKind.FNOS.id,
                sourceTrackId = id,
                streamURL = stream,
                qualityLabel = it.optString("format").ifBlank { "FLAC" },
                entitlementName = MusicEntitlement.FULL.name,
                extraMeta = mapOf("sourceName" to cfg.name),
            )
            added++
        }
        if (nasPageComplete(arr.length(), added, collected.size, totalExpected)) break
        page++
    }
    return collected
}

// ── Matching & HTTP Utilities ───────────────────────────────────────────────────────────────────

fun MusicProviderHub.bestMatch(target: MusicTrack, candidates: List<MusicTrack>): MusicTrack? {
    val tNorm = normalize(target.title)
    val aNorm = normalize(target.artist)
    var best: MusicTrack? = null
    var bestScore = 0
    for (c in candidates) {
        if (c.source.isNAS && !c.onlineEnabled()) continue
        val ct = normalize(c.title)
        val ca = normalize(c.artist)
        var score = 0
        if (ct == tNorm) score += 60 else if (ct.contains(tNorm) || tNorm.contains(ct)) score += 30
        if (ca == aNorm) score += 40 else if (ca.contains(aNorm) || aNorm.contains(ca)) score += 20
        if (ct.contains("live") && !tNorm.contains("live")) score -= 12
        if (ct.contains("翻唱") && !tNorm.contains("翻唱")) score -= 25
        if (score > bestScore) {
            bestScore = score
            best = c
        }
    }
    return if (bestScore >= 45) best else null
}

internal fun MusicProviderHub.normalize(s: String): String =
    s.lowercase(Locale.ROOT)
        .replace(Regex("""[（(].*?[）)]"""), "")
        .replace(Regex("""[\s\-_·.,，。'"`]+"""), "")

internal fun MusicProviderHub.getJson(url: String, headers: Map<String, String>): JSONObject? {
    val b = Request.Builder().url(url)
    headers.forEach { (k, v) -> b.header(k, v) }
    return runCatching {
        client.newCall(b.build()).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) null else JSONObject(body)
        }
    }.getOrNull()
}

internal fun MusicProviderHub.postJson(url: String, jsonBody: String, headers: Map<String, String>): JSONObject? {
    val b = Request.Builder().url(url)
        .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
    headers.forEach { (k, v) -> b.header(k, v) }
    return runCatching {
        client.newCall(b.build()).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) null else JSONObject(body)
        }
    }.getOrNull()
}

internal fun MusicProviderHub.parseJoinedNames(arr: JSONArray?, key: String): String {
    if (arr == null) return ""
    val names = ArrayList<String>(arr.length())
    for (i in 0 until arr.length()) {
        arr.optJSONObject(i)?.optString(key)?.takeIf { it.isNotBlank() }?.let { names += it }
    }
    return names.joinToString(" / ")
}

internal fun MusicProviderHub.secureHttps(url: String): String =
    if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url

internal fun MusicProviderHub.enc(s: String): String = URLEncoder.encode(s, "UTF-8")

internal fun MusicProviderHub.md5Hex(s: String): String =
    MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
