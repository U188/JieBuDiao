package com.iduanju.jiebudiao.data

import com.iduanju.jiebudiao.core.manga.MangaItem
import com.iduanju.jiebudiao.manga.MangaStore
import com.iduanju.jiebudiao.music.MusicNASConfig
import com.iduanju.jiebudiao.music.MusicPlaylist
import com.iduanju.jiebudiao.music.MusicSourceKind
import com.iduanju.jiebudiao.music.MusicSourcePref
import com.iduanju.jiebudiao.music.MusicStore
import com.iduanju.jiebudiao.music.MusicSyncMeta
import com.iduanju.jiebudiao.music.MusicTrack
import org.json.JSONArray
import org.json.JSONObject

internal fun AppBackup.parseHistoryJson(raw: String): List<WatchProgress> {
    val out = ArrayList<WatchProgress>()
    runCatching {
        val arr = JSONArray(raw)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val sid = LibraryStore.normalizePortableSid(o.optString("sid"))
            if (sid.isEmpty()) continue
            out += WatchProgress(
                seriesId = sid,
                title = o.optString("title"),
                cover = o.optString("cover"),
                episodeIndex = o.optInt("idx", 0),
                episodeNumber = o.optInt("ep", 1),
                seconds = o.optDouble("sec", 0.0),
                duration = o.optDouble("dur", 0.0),
                updatedAt = o.optLong("at", 0L),
                episodeTitle = o.optString("epTitle"),
                episodeGroup = o.optString("epGroup"),
            )
        }
    }
    return out
}

internal fun AppBackup.parseFavJson(raw: String): Map<String, Triple<String, String, Long>> {
    val out = LinkedHashMap<String, Triple<String, String, Long>>()
    runCatching {
        val obj = JSONObject(raw)
        obj.keys().forEach { rawK ->
            val v = obj.optJSONObject(rawK) ?: return@forEach
            val k = LibraryStore.normalizePortableSid(rawK)
            out[k] = Triple(v.optString("title"), v.optString("cover"), v.optLong("at", 0L))
        }
    }
    return out
}

internal fun AppBackup.parseMangaItemsJson(raw: String): List<MangaItem> {
    val out = ArrayList<MangaItem>()
    runCatching {
        val arr = JSONArray(raw)
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out += MangaItem.from(it) }
    }
    return out
}

internal fun AppBackup.parseMangaProgressJson(raw: String): List<MangaStore.Progress> {
    val out = ArrayList<MangaStore.Progress>()
    runCatching {
        val arr = JSONArray(raw)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val itemObj = o.optJSONObject("item") ?: continue
            val item = MangaItem.from(itemObj)
            out += MangaStore.Progress(item, o.optString("chapterId"), o.optString("chapterTitle"), o.optInt("page"), o.optInt("pages"), o.optLong("at", 0L))
        }
    }
    return out
}

internal fun AppBackup.parseStringArrayJson(raw: String): List<String> {
    val out = ArrayList<String>()
    runCatching {
        val arr = JSONArray(raw)
        for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { out += it }
    }
    return out
}

internal fun AppBackup.parsePortableMusic(mObj: JSONObject): MusicStore.Companion.MergedMusicState {
    val incFavs = ArrayList<MusicTrack>()
    mObj.optJSONArray("favorites")?.let { arr -> for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { incFavs += fromPortableTrackJson(it) } }
    val incRecs = ArrayList<MusicTrack>()
    mObj.optJSONArray("recents")?.let { arr -> for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { incRecs += fromPortableTrackJson(it) } }
    val incPls = ArrayList<MusicPlaylist>()
    mObj.optJSONArray("playlists")?.let { arr ->
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val tracks = ArrayList<MusicTrack>()
            o.optJSONArray("tracks")?.let { ta -> for (j in 0 until ta.length()) ta.optJSONObject(j)?.let { tracks += fromPortableTrackJson(it) } }
            incPls += MusicPlaylist(
                id = o.optString("id"),
                name = o.optString("name"),
                subtitle = o.optString("subtitle"),
                coverURL = o.optString("coverURL"),
                tracks = tracks,
                createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
            )
        }
    }
    val incNas = ArrayList<MusicNASConfig>()
    mObj.optJSONArray("nasConfigs")?.let { arr ->
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            incNas += MusicNASConfig(
                id = o.optString("id"),
                kindId = o.optString("kind", MusicSourceKind.NAVIDROME.id).lowercase(),
                name = o.optString("name"),
                serverURL = o.optString("serverURL"),
                username = o.optString("username"),
                passwordOrToken = o.optString("password"),
                enabled = o.optBoolean("enabled", true),
            )
        }
    }
    val incMetaBase = mObj.optJSONObject("syncMeta")?.let { runCatching { gson.fromJson(it.toString(), MusicSyncMeta::class.java) }.getOrNull() } ?: MusicSyncMeta()
    val incSrcUpd = LinkedHashMap(incMetaBase.sourceUpdatedAt)
    val incSrcOut = LinkedHashMap(incMetaBase.sourceLoggedOutAt)
    val incSources = ArrayList<MusicSourcePref>()
    mObj.optJSONArray("sources")?.let { arr ->
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val kId = o.optString("kind", MusicSourceKind.NETEASE.id).lowercase()
            val cookie = o.optString("customCookie").takeIf { it.isNotBlank() && it != "null" }
            val nick = o.optString("accountNickname").takeIf { it.isNotBlank() && it != "null" }
            val avatar = o.optString("accountAvatarURL").takeIf { it.isNotBlank() && it != "null" }
            o.optLong("updatedAtMs", 0L).takeIf { it > 0L }?.let { if (it > (incSrcUpd[kId] ?: 0L)) incSrcUpd[kId] = it }
            o.optLong("loggedOutAtMs", 0L).takeIf { it > 0L }?.let { if (it > (incSrcOut[kId] ?: 0L)) incSrcOut[kId] = it }
            incSources += MusicSourcePref(
                id = o.optString("id", kId).ifBlank { kId },
                kindId = kId,
                enabled = o.optBoolean("enabled", true),
                customCookie = cookie,
                accountNickname = nick,
                accountAvatarURL = avatar,
            )
        }
    }
    return MusicStore.Companion.MergedMusicState(incFavs, incRecs, incPls, incNas, incSources,
        incMetaBase.copy(sourceUpdatedAt = incSrcUpd, sourceLoggedOutAt = incSrcOut))
}
