package com.iduanju.jiebudiao.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.HashSet

suspend fun MusicProviderHub.fetchArtistDetail(name: String, artistId: String?, sourceId: String, coverHint: String = ""): MusicArtistDetail = withContext(Dispatchers.IO) {
    val source = catalogForDetail(sourceId)
    source?.native?.artist(artistId, name)?.let { return@withContext it }
    val fallback = source?.search(name).orEmpty()
    MusicArtistDetail(artistId ?: name, name, sourceId, coverHint.ifBlank { fallback.firstOrNull()?.coverURL.orEmpty() },
        "", fallback, emptyList(), relatedOnly = true)
}

suspend fun MusicProviderHub.fetchAlbumDetail(name: String, albumId: String?, artist: String, artistId: String?, sourceId: String, coverHint: String = ""): MusicAlbumDetail = withContext(Dispatchers.IO) {
    val source = catalogForDetail(sourceId)
    source?.native?.album(albumId, name, artist)?.let { return@withContext it }
    val fallback = if (source?.isNas == true) {
        source.search(name).filter { track ->
            track.album.trim().equals(name.trim(), ignoreCase = true) &&
                (artist.isBlank() || track.primaryArtistName.trim().equals(artist.substringBefore('/').trim(), ignoreCase = true))
        }
    } else source?.search("$name $artist").orEmpty()
    MusicAlbumDetail(albumId ?: name, name, artist, artistId, sourceId, coverHint.ifBlank { fallback.firstOrNull()?.coverURL.orEmpty() },
        null, null, "", fallback, relatedOnly = true)
}

suspend fun MusicProviderHub.findAlternatives(
    track: MusicTrack,
    nasTracks: List<MusicTrack>,
    cookies: Map<MusicSourceKind, String>,
): List<MusicAlternative> = withContext(Dispatchers.IO) {
    val track = track.routedToInstalledPlugin()
    val ia = com.iduanju.jiebudiao.IdjApp.instance
    val account = ia.musicStore.loginFingerprint
    val nasRevision = ia.musicStore.nasRevision
    val prefQ = ia.musicStore.settings.preferredQuality
    val lxEnabled = runCatching { ia.lxMusicStore.snapshotForResolver().first }.getOrDefault(emptyList())
    val idjPlugins = ia.plugins.musicPlugins("search")
    val mfPlugins = ia.musicFreeStore.enabledPlugins("search")

    val found = coroutineScope {
        val jobs = ArrayList<kotlinx.coroutines.Deferred<MusicAlternative?>>()

        // 1. Personal NAS match
        bestMatch(track, nasTracks)?.let { match ->
            directAudio(match)?.let { audio ->
                jobs += async {
                    MusicAlternative(
                        id = "alt-nas-${match.id}",
                        source = audio.actualSource,
                        track = match,
                        qualityLabel = audio.qualityLabel,
                        entitlement = audio.entitlement,
                        streamURL = audio.url,
                        headers = audio.headers,
                        sourceLabel = audio.sourceLabel.ifBlank { "个人 NAS" },
                        cacheStem = audio.cacheStem,
                    )
                }
            }
        }

        // 2. Each enabled LX Music custom source probed individually in parallel
        for (cfg in lxEnabled) {
            jobs += async {
                val res = runCatching { LXMusicRuntime.resolveFromSource(cfg, track, prefQ, requireEnabled = true) }.getOrNull()
                    ?: return@async null
                MusicAlternative(
                    id = "alt-lx-${cfg.id}-${track.id}",
                    source = track.source,
                    track = track,
                    qualityLabel = res.qualityLabel,
                    entitlement = res.entitlement,
                    streamURL = res.url,
                    headers = res.headers,
                    sourceLabel = "洛雪 · ${cfg.name}",
                    lxSourceId = cfg.id,
                )
            }
        }

        // 3. Enabled idj1 music plugins in parallel
        for (rec in idjPlugins) {
            jobs += async {
                val prov = PluginMusic(rec.id)
                val cand = if (track.pluginId == rec.id) track else {
                    bestMatch(track, runCatching { prov.search("${track.title} ${track.primaryArtistName}", 6) }.getOrDefault(emptyList()))
                } ?: return@async null
                val res = runCatching { prov.play(cand, prefQ) }.getOrNull() ?: return@async null
                MusicAlternative(
                    id = "alt-plg-${rec.id}-${cand.id}",
                    source = MusicSourceKind.fromPluginId(rec.id) ?: MusicSourceKind.PLUGIN,
                    track = cand,
                    qualityLabel = res.qualityLabel,
                    entitlement = res.entitlement,
                    streamURL = res.url,
                    headers = res.headers,
                    sourceLabel = rec.name,
                )
            }
        }

        // 4. Enabled MusicFree plugins in parallel
        for (mf in mfPlugins) {
            jobs += async {
                val cand = if (track.pluginId == mf.pluginID) track else {
                    bestMatch(track, runCatching { MusicFreeRuntime.search(mf, "${track.title} ${track.primaryArtistName}", 1, 6) }.getOrDefault(emptyList()))
                } ?: return@async null
                val res = runCatching { MusicFreeRuntime.resolveAudio(mf, cand, prefQ) }.getOrNull() ?: return@async null
                MusicAlternative(
                    id = "alt-mf-${mf.id}-${cand.id}",
                    source = MusicSourceKind.PLUGIN,
                    track = cand,
                    qualityLabel = res.qualityLabel,
                    entitlement = res.entitlement,
                    streamURL = res.url,
                    headers = res.headers,
                    sourceLabel = "MusicFree · ${mf.name}",
                )
            }
        }

        jobs.mapNotNull { runCatching { it.await() }.getOrNull() }
    }

    if (account != ia.musicStore.loginFingerprint || nasRevision != ia.musicStore.nasRevision) return@withContext emptyList()
    val seen = HashSet<String>()
    found
        .filter { it.streamURL.isNotBlank() && seen.add(it.streamURL) }
        .sortedWith(
            compareBy<MusicAlternative>(
                { if (it.entitlement == MusicEntitlement.FULL) 0 else 1 },
                { if (it.source.isNAS) 0 else if (it.lxSourceId != null) 1 else 2 },
            ),
        )
}
