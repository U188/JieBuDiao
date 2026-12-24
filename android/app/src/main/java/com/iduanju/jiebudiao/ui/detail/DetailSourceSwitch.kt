package com.iduanju.jiebudiao.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal fun sourceKeyOfSid(sid: String): String = when {
    sid.startsWith("plugin:") -> {
        val pid = com.iduanju.jiebudiao.core.plugin.PluginVideo.pluginId(sid)
        if (pid != null) "plugin:$pid" else sid
    }
    sid.startsWith("cms:") -> "cms:" + sid.removePrefix("cms:").substringBefore(':')
    sid.startsWith("tvb:") -> "tvb:" + sid.removePrefix("tvb:").substringBefore(':')
    sid.startsWith("hg:") -> "huangguo"
    sid.all { it.isDigit() } && sid.isNotEmpty() -> "hongguo"
    else -> sid
}

internal fun mergeSwitchableSources(
    currentSid: String,
    pluginSources: List<Pair<String, String>>,
    cmsSources: List<Pair<String, String>>,
    tvboxSources: List<Pair<String, String>>,
): List<Pair<String, String>> {
    val curKey = sourceKeyOfSid(currentSid)
    val seen = HashSet<String>()
    val out = ArrayList<Pair<String, String>>(pluginSources.size + cmsSources.size + tvboxSources.size)
    for (group in listOf(pluginSources, cmsSources, tvboxSources)) {
        for (entry in group) {
            if (entry.first != curKey && seen.add(entry.first)) {
                out += entry
            }
        }
    }
    return out
}

internal fun collectSwitchableSources(ia: IdjApp, currentSid: String): List<Pair<String, String>> {
    val adult = ia.cms.adultUnlocked
    val st = ia.settings
    val pluginSources = ia.plugins.visible(adult)
        .filter { it.type == "video" || it.type == "shortdrama" || it.type == "study" }
        .map { p ->
            val k = "plugin:${p.id}"
            k to st.displayLabel(k, p.name)
        }
    val cmsSources = if (st.enableCMS) {
        ia.cms.visibleSites.map { s ->
            val k = "cms:${s.key}"
            k to st.displayLabel(k, s.name)
        }
    } else {
        emptyList()
    }
    val tvboxSources = ia.tvbox.activeRepo?.let { repo ->
        ia.tvbox.visibleSites(repo, adult)
            .filter {
                it.site.searchable &&
                    it.site.kind != com.iduanju.jiebudiao.core.tvbox.SiteKind.Unsupported &&
                    (!it.site.kind.isCode || repo.trusted)
            }
            .map { ref -> "tvb:${ref.uid}" to ref.site.name }
    }.orEmpty()
    return mergeSwitchableSources(currentSid, pluginSources, cmsSources, tvboxSources)
}

@Composable
internal fun SwitchSourceSheet(
    currentSid: String,
    currentSourceName: String,
    currentTitle: String,
    currentEpCount: Int,
    sources: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onSelect: (SwitchSourceCandidate) -> Unit,
) {
    val c = IdjThemeColors
    val ia = IdjApp.instance
    var loading by remember(currentSid, currentTitle) { mutableStateOf(true) }
    var searchedCount by remember(currentSid, currentTitle) { mutableIntStateOf(0) }
    var candidates by remember(currentSid, currentTitle) { mutableStateOf<List<SwitchSourceCandidate>>(emptyList()) }

    LaunchedEffect(currentSid, currentTitle, sources) {
        val q = currentTitle.trim()
        if (q.isEmpty() || sources.isEmpty()) {
            loading = false
            candidates = emptyList()
            return@LaunchedEffect
        }
        loading = true
        searchedCount = 0
        val collected = java.util.Collections.synchronizedList(ArrayList<SwitchSourceCandidate>())
        val seen = java.util.Collections.synchronizedSet(HashSet<String>())

        withContext(Dispatchers.IO) {
            val searchLimit = Semaphore(8)
            coroutineScope {
                sources.forEach { (srcKey, srcLabel) ->
                    launch {
                        val items: List<HGSeries> = searchLimit.withPermit {
                            try {
                                withTimeoutOrNull(12_000L) {
                                    when {
                                        srcKey.startsWith("plugin:") -> ia.plugins.video(srcKey.removePrefix("plugin:")).search(q, 1, null).items
                                        srcKey.startsWith("cms:") -> ia.cms.site(srcKey.removePrefix("cms:"))?.let {
                                            com.iduanju.jiebudiao.core.cms.MacCMS.search(it, q, 1).items
                                        }.orEmpty()
                                        srcKey.startsWith("tvb:") -> {
                                            val uid = srcKey.removePrefix("tvb:")
                                            ia.tvbox.engine.search(uid, q, 1).items
                                                .filter { !it.folder && it.action.isEmpty() }
                                                .map { v ->
                                                    HGSeries(
                                                        seriesId = v.sid,
                                                        title = v.title,
                                                        cover = v.cover,
                                                        subtitle = v.remark.ifEmpty { null },
                                                    )
                                                }
                                        }
                                        else -> emptyList()
                                    }
                                }.orEmpty()
                            } catch (e: CancellationException) {
                                currentCoroutineContext().ensureActive()
                                emptyList()
                            } catch (_: Throwable) {
                                emptyList()
                            }
                        }

                        for (it in items) {
                            if (it.seriesId != currentSid && seen.add(it.seriesId)) {
                                val tier = com.iduanju.jiebudiao.core.util.SearchResultGrouper.switchSourceMatchTier(it.title, q)
                                if (tier <= 2) {
                                    collected += SwitchSourceCandidate(
                                        sourceKey = srcKey,
                                        sourceLabel = srcLabel,
                                        series = it,
                                        tier = tier,
                                    )
                                }
                            }
                        }
                        val snap = synchronized(collected) { collected.toList() }
                            .sortedWith(compareBy<SwitchSourceCandidate> { it.tier }.thenByDescending { it.series.episodeCount })
                        withContext(Dispatchers.Main) {
                            searchedCount += 1
                            candidates = snap
                        }
                    }
                }
            }
        }
        loading = false
    }

    val subText = if (loading) {
        "正在搜索其他片源（$searchedCount/${maxOf(sources.size, 1)}）…"
    } else {
        buildString {
            if (currentSourceName.isNotBlank()) append("当前：$currentSourceName · ")
            append("找到 ${candidates.size} 个候选片源")
        }
    }

    GlassBottomSheet(
        onDismissRequest = onDismiss,
        title = "换源",
        doneText = "关闭",
        scroll = true,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(subText, color = c.secondary, fontSize = 12.5.sp)

            if (loading && candidates.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(vertical = 36.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassSpinner(size = 24.dp, stroke = 2.4.dp)
                        Text("正在并发搜索「$currentTitle」…", color = c.secondary, fontSize = 13.sp)
                    }
                }
            } else if (candidates.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                    Text("已搜索 ${sources.size} 个已启用片源，未找到「$currentTitle」的相关片源", color = c.secondary, fontSize = 13.sp)
                }
            } else {
                candidates.forEach { cand ->
                    val item = cand.series
                    val extraEps = if (currentEpCount > 0 && item.episodeCount > currentEpCount) item.episodeCount - currentEpCount else 0
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(c.card)
                            .border(0.7.dp, c.cardBorder, RoundedCornerShape(14.dp))
                            .pressClick(0.98f, label = "${cand.sourceLabel} ${item.title}") { onSelect(cand) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PosterArt(item.cover, Modifier.size(54.dp, 72.dp), corner = 10.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(
                                    Modifier.height(20.dp).clip(CircleShape).background(c.accentSoft).padding(horizontal = 7.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(cand.sourceLabel, color = c.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                                if (extraEps > 0) {
                                    Box(
                                        Modifier.height(20.dp).clip(CircleShape).background(c.accent).padding(horizontal = 7.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text("多 $extraEps 集", color = c.onAccent, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                } else if (cand.tier == 0) {
                                    Box(
                                        Modifier.height(20.dp).clip(CircleShape).background(c.glass).padding(horizontal = 6.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text("同名", color = c.secondary, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            Text(item.title, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val meta = listOfNotNull(
                                if (item.episodeCount > 0) "共 ${item.episodeCount} 集" else null,
                                item.subtitle?.takeIf { it.isNotBlank() },
                                item.author?.takeIf { it.isNotBlank() },
                            ).joinToString(" · ")
                            if (meta.isNotEmpty()) {
                                Text(meta, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp), tint = c.tertiary)
                    }
                }
            }
        }
    }
}
