package com.iduanju.jiebudiao.data

import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.cms.MacCMS
import com.iduanju.jiebudiao.core.hongguo.HGEpisode
import com.iduanju.jiebudiao.core.hongguo.HGPlayLine
import com.iduanju.jiebudiao.core.hongguo.HGResolvedVideo
import com.iduanju.jiebudiao.core.hongguo.HGSeriesDetail
import com.iduanju.jiebudiao.core.hongguo.HGStream
import com.iduanju.jiebudiao.core.hongguo.HGStreamKind
import com.iduanju.jiebudiao.core.plugin.PluginException
import com.iduanju.jiebudiao.core.plugin.PluginSports
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.PluginVideo
import com.iduanju.jiebudiao.core.plugin.PluginOut
import com.iduanju.jiebudiao.core.plugin.StreamFormat
import com.iduanju.jiebudiao.core.util.ProviderException
import com.iduanju.jiebudiao.core.tvbox.LiveKey
import com.iduanju.jiebudiao.core.tvbox.TVBoxId
import com.iduanju.jiebudiao.ui.player.StartupLog
import com.iduanju.jiebudiao.ui.sports.availablePlaybackLines
import com.iduanju.jiebudiao.ui.sports.sportsTodayDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/**
 * Routes a namespaced series id to its provider (红果 by default, "cms:<key>:<id>" → MacCMS, "plugin:<id>:…" → idj1 plugin,
 * "tvb:<uid>:<vod_id>" → TVBox site, "tvl:<uid>" → TVBox live list).
 */
object Catalog {
    private const val DETAIL_TTL_MS = 5 * 60_000L
    private val coverAlternatives = android.util.LruCache<String, List<String>>(512)
    private val previewHints = android.util.LruCache<String, Pair<String, String>>(512)
    private val channelHints = java.util.concurrent.ConcurrentHashMap<String, LiveKey>()
    private class DetailSlot(val sportsLeague: String? = null, val sportsDate: String? = null, val sportsLine: String? = null) {
        @Volatile var cached: Pair<HGSeriesDetail, Long>? = null

        fun fresh(): HGSeriesDetail? {
            val hit = cached ?: return null
            return hit.first.takeIf { android.os.SystemClock.elapsedRealtime() - hit.second < DETAIL_TTL_MS }
        }
    }

    private val details = object : LinkedHashMap<String, DetailSlot>(64, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DetailSlot>) = size > 64
    }

    private fun detailSlot(sid: String) = synchronized(details) { details.getOrPut(sid) { DetailSlot() } }

    fun rememberPreview(sid: String, title: String, cover: String) {
        if (sid.isNotEmpty() && (title.isNotEmpty() || cover.isNotEmpty())) {
            synchronized(previewHints) {
                if (cover.isNotBlank()) coverAlternatives.put(sid, (listOf(cover) + coverAlternatives.get(sid).orEmpty()).distinct().take(3))
                val old = previewHints.get(sid)
                previewHints.put(sid, title.ifBlank { old?.first.orEmpty() } to cover.ifBlank { old?.second.orEmpty() })
            }
        }
    }

    /** The live channel a tap means; the route only carries its number. */
    fun rememberChannel(sid: String, key: LiveKey) { channelHints[sid] = key }

    /** [number]'s channel: the one just tapped, else the one last watched under that number. */
    fun channel(sid: String, number: Int): LiveKey = channelHints.remove(sid)?.takeIf { it.number == number }
        ?: IdjApp.instance.library.progress(sid)?.takeIf { it.episodeNumber == number }?.let { LiveKey(number, it.episodeGroup, it.episodeTitle) } ?: LiveKey(number, "", "")

    fun knownCovers(sid: String): List<String> = coverAlternatives.get(sid).orEmpty()

    internal fun peekDetail(sid: String): HGSeriesDetail? = synchronized(details) { details[sid] }?.fresh()

    fun peekCover(sid: String): String {
        previewHints.get(sid)?.second?.takeIf { it.isNotEmpty() }?.let { return it }
        peekDetail(sid)?.cover?.takeIf { it.isNotEmpty() }?.let { return it }
        IdjApp.instance.library.peekCoverSafe(sid).takeIf { it.isNotEmpty() }?.let { return it }
        return ""
    }

    fun peekTitle(sid: String): String {
        previewHints.get(sid)?.first?.takeIf { it.isNotEmpty() }?.let { return it }
        peekDetail(sid)?.title?.takeIf { it.isNotEmpty() }?.let { return it }
        IdjApp.instance.library.peekTitleSafe(sid).takeIf { it.isNotEmpty() }?.let { return it }
        return ""
    }

    fun isDirectVideo(sid: String) = sid.startsWith("direct:")
    fun isCMS(sid: String) = sid.startsWith("cms:")
    fun isTVBox(sid: String) = TVBoxId.isVod(sid)
    /** A live channel list: no timeline, no progress, never cached. */
    fun isLive(sid: String) = TVBoxId.isLive(sid) || isPluginLive(sid)
    /** A `type: "live"` plugin room: same no-timeline / no-cache rules as TVBox live. */
    fun isPluginLive(sid: String): Boolean = pluginType(sid) == "live"
    /** Manifest `type` of the plugin owning [sid] (`shortdrama`/`video`/`live`/…), null for non-plugin or unknown plugin. */
    fun pluginType(sid: String): String? {
        val pid = PluginVideo.pluginId(sid) ?: return null
        return IdjApp.instance.plugins.plugins.firstOrNull { it.id == pid }?.type
    }
    fun sportsSeriesId(pluginId: String, matchId: String): String = PluginVideo.sid(pluginId, "sports|$matchId")

    internal fun rememberSportsFixture(pluginId: String, matchId: String, leagueId: String?, date: String?, lineId: String) {
        val sid = sportsSeriesId(pluginId, matchId)
        synchronized(details) { details[sid] = DetailSlot(leagueId, date, lineId) }
    }

    internal fun parseSportsSeries(sid: String): Pair<String, String>? {
        val (pluginId, rawId) = PluginVideo.parseSid(sid) ?: return null
        return rawId.removePrefix("sports|").takeIf { rawId.startsWith("sports|") }?.let { pluginId to it }
    }

    private fun parseSportsEpisode(vid: String): Triple<String, String, String>? {
        val (pluginId, rawId, lineId) = PluginVideo.parseEp(vid) ?: return null
        return rawId.removePrefix("sports|").takeIf { rawId.startsWith("sports|") }?.let { Triple(pluginId, it, lineId) }
    }
    fun isHuangguo(sid: String) = com.iduanju.jiebudiao.core.huangguo.HuangguoClient.isHuangguo(sid)
    private fun isLegacyChannel(sid: String) = sid.startsWith("tg:") || sid.startsWith("td:")
    fun isHongguo(sid: String) = !isDirectVideo(sid) && !TVBoxId.isTVBox(sid) && !isCMS(sid) && !PluginVideo.isPlugin(sid) &&
        !com.iduanju.jiebudiao.core.huangguo.HuangguoClient.isHuangguo(sid) && !isLegacyChannel(sid)

    /**
     * When the external Hongguo plugin (`com.iduanju.hongguo`) is installed and enabled, route legacy
     * bare-numeric Hongguo history/favorite SIDs through it so plugin updates immediately apply to existing
     * watch history records too.
     */
    private fun activeHongguoPlugin(): PluginVideo? {
        val store = IdjApp.instance.plugins
        val rec = store.plugins.firstOrNull { it.id == "com.iduanju.hongguo" && it.enabled } ?: return null
        return runCatching { store.video(rec.id) }.getOrNull()
    }

    internal fun accountPluginId(key: String): String? = PluginVideo.pluginId(key)
        ?: if (isHongguo(key)) "com.iduanju.hongguo" else null

    /** Clears cached details for a plugin (and legacy Hongguo keys when the Hongguo plugin changes). */
    fun invalidatePlugin(pluginId: String) = invalidateDetails { accountPluginId(it) == pluginId }
    fun invalidatePluginDetails() = invalidateDetails { accountPluginId(it) != null }
    fun invalidateCms(key: String) = invalidateDetails { MacCMS.parseSid(it)?.first == key }
    fun invalidateTVBox(sites: Set<String>) = invalidateDetails { TVBoxId.parseVod(it)?.uid in sites }

    internal fun reenableAction(id: String): (() -> Unit)? {
        val app = IdjApp.instance
        if (TVBoxId.isTVBox(id)) {
            val (repo, uid) = app.tvbox.disabledSite(id) ?: return null
            return { app.tvbox.setEnabled(repo, uid, true) }
        }
        MacCMS.parseSid(id)?.first?.let { key ->
            if (app.cms.site(key)?.enabled == false) return { app.cms.setEnabled(key, true) }
        }
        val pluginId = accountPluginId(id) ?: return null
        if (app.plugins.plugins.none { it.id == pluginId && !it.enabled }) return null
        return { app.plugins.setEnabled(pluginId, true) }
    }

    internal fun requireSource(id: String) {
        if (reenableAction(id) != null) throw java.io.IOException("该来源已停用，请重新启用或切换来源")
    }

    private fun invalidateDetails(matches: (String) -> Boolean) {
        synchronized(details) {
            details.keys.removeAll(matches)
            synchronized(previewHints) {
                previewHints.snapshot().keys.filter(matches).forEach { key ->
                    previewHints.remove(key)
                    coverAlternatives.remove(key)
                }
            }
        }
    }

    fun invalidateAll() {
        synchronized(details) {
            details.clear()
            synchronized(previewHints) {
                previewHints.evictAll()
                coverAlternatives.evictAll()
            }
        }
    }

    private val directVideos = java.util.concurrent.ConcurrentHashMap<String, Pair<HGSeriesDetail, HGStream>>()

    fun registerDirectVideo(title: String, cover: String, source: String, stream: HGStream): String {
        if (directVideos.size > 32) {
            directVideos.keys.take(16).forEach { directVideos.remove(it) }
        }
        val sid = "direct:" + java.util.UUID.randomUUID().toString()
        val detail = HGSeriesDetail(
            seriesId = sid,
            title = title,
            cover = cover,
            totalEps = 1,
            episodes = listOf(HGEpisode(1, sid, 0, title)),
            source = source,
        )
        directVideos[sid] = detail to stream
        rememberPreview(sid, title, cover)
        return sid
    }

    private fun cmsSite(sid: String) = MacCMS.parseSid(sid)?.first?.let { IdjApp.instance.cms.site(it) }
        ?: throw ProviderException.invalid("采集站已删除")

    private fun plugin(sid: String): PluginVideo = PluginVideo.pluginId(sid)?.let { IdjApp.instance.plugins.video(it) }
        ?: throw ProviderException.invalid("插件已删除")

    private inline fun <T> friendly(f: () -> T): T = try { f() } catch (e: PluginException) { throw ProviderException(e.friendly, e) }

    private fun publish(sid: String, slot: DetailSlot, detail: HGSeriesDetail) {
        val cacheable = detail.episodes.isNotEmpty() && !isLive(sid) && !detail.isLive
        synchronized(details) {
            if (details[sid] !== slot) return
            if (cacheable) slot.cached = detail to android.os.SystemClock.elapsedRealtime()
            rememberPreview(sid, detail.title, detail.cover)
        }
    }

    fun detail(sid: String, web: Boolean = true): HGSeriesDetail {
        requireSource(sid)
        if (isLegacyChannel(sid)) throw ProviderException.invalid("Android 已移除 Telegram 频道功能")
        val slot = detailSlot(sid)
        slot.fresh()?.let { cached ->
            if (!web || !isHongguo(sid) || cached.cast.isNotEmpty() || cached.tags.isNotEmpty()) return cached
        }
        return synchronized(slot) {
            slot.fresh()?.let { cached ->
                if (!web || !isHongguo(sid) || cached.cast.isNotEmpty() || cached.tags.isNotEmpty()) return@synchronized cached
                val enriched = enrich(sid, cached, slot) ?: cached
                return@synchronized enriched
            }
            val loaded = when {
                isDirectVideo(sid) -> directVideos[sid]?.first ?: throw ProviderException.invalid("视频块已过期，请返回重试")
                TVBoxId.isTVBox(sid) -> IdjApp.instance.tvbox.detail(sid).also { if (it.title.isEmpty()) it.title = peekTitle(sid); if (it.cover.isEmpty()) it.cover = peekCover(sid) }
                isCMS(sid) -> MacCMS.detail(cmsSite(sid), sid)
                parseSportsSeries(sid) != null -> friendly { sportsDetail(sid, requireNotNull(parseSportsSeries(sid)), slot) }
                PluginVideo.isPlugin(sid) -> friendly { plugin(sid).detail(sid) }
                com.iduanju.jiebudiao.core.huangguo.HuangguoClient.isHuangguo(sid) -> IdjApp.instance.huangguo.detail(sid)
                else -> {
                    val hgPlugin = activeHongguoPlugin()
                    if (hgPlugin != null) {
                        friendly { hgPlugin.detail(PluginVideo.sid("com.iduanju.hongguo", sid)) }
                    } else {
                        IdjApp.instance.hongguo.detail(sid, web)
                    }
                }
            }
            publish(sid, slot, loaded)
            loaded
        }
    }

    /**
     * [detail] off the main thread. A TVBox lookup ends together with its caller: the site may have only one thread, and what
     * the user opens next must not wait for what was left.
     */
    suspend fun load(sid: String): HGSeriesDetail =
        if (TVBoxId.isTVBox(sid)) runInterruptible(Dispatchers.IO) { detail(sid, web = false) } else withContext(Dispatchers.IO) { detail(sid, web = false) }

    /** Second-pass official web enrichment for Hongguo (cast / tags / rating), mirroring iOS Catalog.enriched. */
    fun enrich(sid: String, base: HGSeriesDetail): HGSeriesDetail? = enrich(sid, base, detailSlot(sid))

    private fun enrich(sid: String, base: HGSeriesDetail, slot: DetailSlot): HGSeriesDetail? {
        if (!isHongguo(sid) || activeHongguoPlugin() != null || (base.cast.isNotEmpty() && base.tags.isNotEmpty())) return null
        val w = try { com.iduanju.jiebudiao.core.hongguo.HGDetailExtras.webDetail(sid) } catch (_: Exception) { return null }
        val cur = slot.fresh() ?: base
        val out = com.iduanju.jiebudiao.core.hongguo.HGDetailExtras.enrich(cur, w)
        publish(sid, slot, out)
        return out
    }

    fun resolve(ep: HGEpisode, force: Boolean = false): HGResolvedVideo {
        requireSource(ep.vid)
        return resolveEnabled(ep, force)
    }

    private fun resolveEnabled(ep: HGEpisode, force: Boolean): HGResolvedVideo = when {
        isLegacyChannel(ep.vid) -> throw ProviderException.invalid("Android 已移除 Telegram 频道功能")
        isDirectVideo(ep.vid) -> {
            val st = directVideos[ep.vid]?.second ?: throw ProviderException.invalid("视频块已过期，请返回重试")
            HGResolvedVideo(vid = ep.vid, url = st.url, streams = listOf(st))
        }
        TVBoxId.isTVBox(ep.vid) -> IdjApp.instance.tvbox.resolve(ep)
        isCMS(ep.vid) -> MacCMS.resolve(cmsSite(ep.vid), ep)
        parseSportsEpisode(ep.vid) != null -> {
            val (pluginId, matchId, lineId) = requireNotNull(parseSportsEpisode(ep.vid))
            val provider = IdjApp.instance.plugins.sports(pluginId)
            friendly {
                val match = provider.playbackMatch(matchId, detailSlot(sportsSeriesId(pluginId, matchId)), lineId)
                val line = match.lines.firstOrNull { it.id == lineId }
                    ?: throw PluginException("E_NOT_FOUND", "当前比赛没有所选线路")
                val response = provider.play(match, line)
                val rows = response.optJSONArray("streams")
                    ?: throw PluginException("E_PARSE", "播放响应缺少 streams")
                val streams = (0 until rows.length()).mapNotNull { index ->
                    val row = rows.optJSONObject(index) ?: return@mapNotNull null
                    val url = PluginOut.url(row.opt("url"))
                    val uri = runCatching { java.net.URI(url) }.getOrNull()
                    if (uri?.host.isNullOrEmpty() || uri?.scheme !in setOf("http", "https")) return@mapNotNull null
                    val rawFormat = PluginOut.s(row.opt("format"), 32)
                    val kind = StreamFormat.deriveKind(rawFormat, url, false, false)
                    HGStream(
                        streamId = "sports-$index",
                        quality = PluginOut.s(row.opt("name"), 60).takeIf { it.isNotEmpty() },
                        url = url,
                        kind = kind,
                        format = StreamFormat.map(rawFormat, kind, url, false),
                        headers = PluginOut.headers(row.opt("headers")),
                    )
                }
                if (streams.isEmpty()) throw PluginException("E_NOT_FOUND", "当前线路没有可播放流")
                HGResolvedVideo(ep.vid, streams.first().url, streams = streams)
            }
        }
        PluginVideo.isPlugin(ep.vid) -> {
            val pluginStart = StartupLog.now()
            try { friendly { plugin(ep.vid).resolve(ep) } } finally { StartupLog.recordPlugin(ep.vid, StartupLog.now() - pluginStart) }
        }
        com.iduanju.jiebudiao.core.huangguo.HuangguoClient.isHuangguo(ep.vid) -> IdjApp.instance.huangguo.resolve(ep)
        else -> {
            val hgPlugin = activeHongguoPlugin()
            if (hgPlugin != null) {
                val pluginStart = StartupLog.now()
                try { friendly { hgPlugin.resolve(ep.copy(vid = PluginVideo.epVid("com.iduanju.hongguo", "", ep.vid))) } } finally { StartupLog.recordPlugin(ep.vid, StartupLog.now() - pluginStart) }
            } else {
                IdjApp.instance.hongguo.resolve(ep.vid, force)
            }
        }
    }

    private fun PluginSports.playbackMatch(matchId: String, slot: DetailSlot, lineId: String? = slot.sportsLine): SportsMatch {
        ensureReady()
        val league = slot.sportsLeague
        val match = if (supports("match")) match(matchId, league, lineId) else {
            val date = slot.sportsDate?.takeUnless { it == sportsTodayDate() }
            matches(league, date, date?.let { ZoneId.systemDefault().id })
                .firstOrNull { it.id == matchId && (league == null || it.leagueId == league) }
                ?: throw PluginException("E_NOT_FOUND", "比赛不存在或已结束")
        }
        return match.copy(leagueId = match.leagueId ?: league, lines = match.availablePlaybackLines())
    }

    private fun sportsDetail(sid: String, identity: Pair<String, String>, slot: DetailSlot): HGSeriesDetail {
        val (pluginId, matchId) = identity
        val provider = IdjApp.instance.plugins.sports(pluginId)
        val match = provider.playbackMatch(matchId, slot)
        val source = IdjApp.instance.plugins.plugins.firstOrNull { it.id == pluginId }?.name ?: pluginId
        val lines = if (provider.supports("play")) match.lines.map { line ->
            HGPlayLine(
                id = line.id,
                name = line.name,
                episodes = listOf(HGEpisode(1, PluginVideo.epVid(pluginId, "sports|$matchId", line.id), title = line.name)),
            )
        } else emptyList()
        val selected = IdjApp.instance.library.preferredLine(sid)?.let { id -> lines.firstOrNull { it.id == id } }
            ?: lines.firstOrNull()
        return HGSeriesDetail(
            seriesId = sid,
            title = match.title,
            totalEps = if (selected == null) 0 else 1,
            episodes = selected?.episodes.orEmpty(),
            lines = lines,
            isLive = match.isLive,
            source = source,
        )
    }
}
