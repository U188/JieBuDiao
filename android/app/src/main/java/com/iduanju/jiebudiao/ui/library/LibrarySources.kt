package com.iduanju.jiebudiao.ui.library

import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.tvbox.TVBoxId
import com.iduanju.jiebudiao.data.Catalog
import com.iduanju.jiebudiao.ui.detail.sourceKeyOfSid

internal data class HistorySource(
    val key: String, val name: String, val live: Boolean = false, val unavailable: Boolean = false,
)

internal class LibrarySources(private val app: IdjApp) {
    private val sources = mutableMapOf<String, HistorySource>()

    operator fun get(sid: String): HistorySource {
        val key = when {
            Catalog.isDirectVideo(sid) -> "direct"
            Catalog.isHuangguo(sid) -> "huangguo"
            Catalog.isHongguo(sid) -> "hongguo"
            TVBoxId.isLive(sid) -> "tvl:${TVBoxId.liveUid(sid)}"
            else -> sourceKeyOfSid(sid)
        }
        return sources.getOrPut(key) { resolve(key) }
    }

    private fun resolve(key: String): HistorySource = with(app) {
        val code = key.substringAfter(':')
        fun source(name: String, live: Boolean = false, unavailable: Boolean = false) =
            HistorySource(key, settings.displayLabel(key, name), live, unavailable)

        when (key.substringBefore(':')) {
            "plugin" -> {
                val plugin = plugins.plugins.firstOrNull { it.id == code }
                source(plugin?.name ?: code, plugin?.type == "live", plugin?.enabled != true)
            }
            "cms" -> {
                val site = cms.site(code)
                source(site?.name ?: "CMS", unavailable = site?.enabled != true)
            }
            "tvb", "tvl" -> {
                val live = key.startsWith("tvl:")
                val uid = tvbox.state.aliases[code] ?: code
                tvbox.repos.firstNotNullOfOrNull { repo ->
                    val name = if (live) repo.lives.find { it.uid == uid }?.live?.name
                        else repo.sites.find { it.uid == uid }?.site?.name
                    name?.let { source(it, live, !repo.enabled(uid)) }
                } ?: source(if (live) "TVBox 直播" else "TVBox", live, tvbox.loaded)
            }
            "direct" -> source("直链视频")
            "huangguo" -> source("黄果")
            "hongguo" -> source("红果短剧")
            else -> source("其他片源")
        }
    }
}
