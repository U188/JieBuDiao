package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.PluginSports
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsReplayPage
import com.iduanju.jiebudiao.plugin.PluginStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal data class ReplayFeed(
    val matches: List<SportsMatch> = emptyList(),
    val nextPage: Int? = 1,
    val loading: Boolean = false,
    val error: String? = null,
    val retryRefresh: Boolean = false,
    val unsupported: Boolean = false,
    val canPlay: Boolean = false,
    val updatedAt: Long? = null,
) {
    fun append(page: SportsReplayPage, playable: Boolean, now: Long): ReplayFeed {
        require(page.page == nextPage)
        return copy(matches = (matches + page.matches).distinctBy { it.id },
            nextPage = if (page.hasMore) page.page + 1 else null, loading = false, error = null,
            canPlay = playable, updatedAt = now, retryRefresh = false)
    }

    fun failed(message: String, refresh: Boolean = false) = copy(loading = false, error = message, retryRefresh = refresh)
}

internal fun SportsMatch.recordedDay(zone: ZoneId = ZoneId.systemDefault()): LocalDate? =
    replayDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        ?: kickoffMs.takeIf { it > 0 }?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }

internal data class TeamReplayScope(val pluginId: String, val leagueId: String, val teamId: String) {
    fun includes(sourceId: String, match: SportsMatch): Boolean = pluginId == sourceId && leagueId == match.leagueId &&
        teamId.isNotBlank() && (match.homeSide?.id == teamId || match.awaySide?.id == teamId)
}

internal class ReplayViewModel(val source: PluginStore.Installed, private val leagueId: String, private val store: PluginStore) : ViewModel() {
    var feed by mutableStateOf(ReplayFeed())
        private set

    init { load() }

    private fun provider(): PluginSports {
        check(source in store.plugins) { "赛事来源已变化，请刷新" }
        return store.sports(source.id)
    }

    fun load(refresh: Boolean = false) {
        val previous = feed
        if (previous.loading) return
        val base = if (refresh) ReplayFeed() else previous
        val page = base.nextPage ?: return
        feed = previous.copy(loading = true, error = null)
        viewModelScope.launch {
            feed = try {
                withContext(Dispatchers.IO) {
                    val api = provider()
                    check(api.ensureReady().any { it.id == leagueId }) { "联赛已变化，请刷新" }
                    if (!api.supports("replays") || !api.supports("match")) {
                        ReplayFeed(unsupported = true, nextPage = null)
                    } else {
                        base.append(api.replays(leagueId, page), api.supports("play"), System.currentTimeMillis())
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                previous.failed(failure.message ?: "加载录像失败", refresh)
            }
        }
    }

    suspend fun choices(row: SportsMatch): List<SportsChoice> = withContext(Dispatchers.IO) {
        val api = provider()
        api.ensureReady()
        check(api.supports("play")) { "当前来源不支持播放" }
        check(row.leagueId == leagueId) { "录像联赛不一致" }
        val detail = api.match(row.id, leagueId)
        detail.availablePlaybackLines().filter { it.kind == "replay" }.map { SportsChoice(source.id, row.id, it, source.name) }
    }
}

private data class ReplayRow(val model: ReplayViewModel, val match: SportsMatch) {
    val source get() = model.source
}

@Composable
internal fun replayModels(leagueIds: Map<String, String>, owner: ViewModelStoreOwner = checkNotNull(LocalViewModelStoreOwner.current)): List<ReplayViewModel> {
    val app = IdjApp.instance
    return app.plugins.plugins.filter { it.id in leagueIds && it.enabled && it.type == "sports" && (!it.adult || app.cms.adultUnlocked) }.map { source ->
        val leagueId = leagueIds.getValue(source.id)
        viewModel<ReplayViewModel>(owner, key = "replays:${source.id}:${source.version}:${source.entryHash}:$leagueId") {
            ReplayViewModel(source, leagueId, app.plugins)
        }
    }
}

@Composable
private fun replayRows(models: List<ReplayViewModel>, scope: TeamReplayScope? = null): List<ReplayRow> {
    val feeds = models.map { it.feed }
    return remember(models, feeds, scope, ZoneId.systemDefault()) {
        models.flatMap { model -> model.feed.matches.filter { scope == null || scope.includes(model.source.id, it) }.map { ReplayRow(model, it) } }
            .sortedByDescending { it.match.recordedDay() }
    }
}

@Composable
internal fun ReplayPreview(models: List<ReplayViewModel>, onInstall: () -> Unit,
    open: (String, String, String?) -> Unit, play: (String, String, String) -> Unit) {
    var target by remember(models) { mutableStateOf<ReplayRow?>(null) }
    val rows = replayRows(models).take(4)
    val feeds = models.map { it.feed }
    Column {
        rows.forEach { row ->
            val match = row.match
            SportsFixtureRow(match, { open(row.source.id, match.id, match.leagueId) }, leading = {
                Text(match.recordedDay()?.toString()?.takeLast(5)?.replace('-', '/') ?: "—",
                    Modifier.padding(end = 12.dp), color = Sand, fontSize = 14.sp)
            }, subtitle = row.source.name.takeIf { models.size > 1 }) {
                if (row.model.feed.canPlay) SportsAction("回放") { target = row }
            }
        }
        when {
            feeds.any { it.error != null } -> {
                val updated = feeds.filter { it.error != null }.mapNotNull { it.updatedAt }.minOrNull()
                SportsNotice("录像加载失败" + updated?.let { " · 缓存更新于 ${sportsUpdateTime(it)}" }.orEmpty()) {
                    models.filter { it.feed.error != null }.forEach { it.load(refresh = true) }
                }
            }
            rows.isNotEmpty() -> Unit
            feeds.any { it.loading } -> SportsNotice("正在加载录像…", loading = true)
            feeds.all { it.unsupported } -> SportsNotice("请安装或更新支持录像的赛事插件", action = "插件中心", onAction = onInstall)
            else -> SportsNotice("暂无往日录像")
        }
    }
    target?.let { row -> ReplayPlayback(row, { target = null }, play) }
}

@Composable
fun SportsReplaysScreen(leagueIds: Map<String, String>, onBack: () -> Unit, onInstall: () -> Unit,
    onOpenMatch: (String, String, String?) -> Unit, onPlayLine: (String, String, String) -> Unit) {
    val models = replayModels(leagueIds)
    SportsPage("往日录像", onBack, if (models.isEmpty()) null else ({ models.forEach { it.load(refresh = true) } })) {
        ReplayList(models, onOpenMatch, onPlayLine, onInstall)
    }
}

@Composable
internal fun ReplayList(
    models: List<ReplayViewModel>, onOpenMatch: (String, String, String?) -> Unit,
    onPlayLine: (String, String, String) -> Unit, onInstall: () -> Unit,
    scope: TeamReplayScope? = null, onOpenAll: (() -> Unit)? = null, header: LazyListScope.() -> Unit = {},
) {
    var target by remember(models, scope) { mutableStateOf<ReplayRow?>(null) }
    val groups = replayRows(models, scope).groupBy { it.match.recordedDay() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        header()
        if (scope != null && onOpenAll != null) item {
            SectionTitle(if (groups.isEmpty()) "联赛录像" else "球队相关录像", "全部录像", onOpenAll)
        }
        if (models.isEmpty()) item {
            SportsNotice("请安装或启用支持录像的赛事插件", action = "插件中心", onAction = onInstall)
        }
        groups.forEach { (day, rows) ->
            item { SectionTitle(day?.toString() ?: "日期未提供") }
            items(rows, key = { "${it.source.id}:${it.match.id}" }) { row ->
                val match = row.match
                SportsFixtureRow(match, { onOpenMatch(row.source.id, match.id, match.leagueId) }, leading = {
                    if (match.cover != null) AsyncImage(match.cover, null,
                        Modifier.padding(end = 10.dp).size(76.dp, 48.dp), contentScale = ContentScale.Crop)
                }, subtitle = listOfNotNull(match.round, row.source.name.takeIf { models.size > 1 }).joinToString(" · ")) {
                    if (row.model.feed.canPlay) SportsAction("回放") { target = row }
                }
            }
        }
        models.forEach { model ->
            val feed = model.feed
            val prefix = if (models.size > 1) "${model.source.name} · " else ""
            item(key = "footer:${model.source.id}") {
                when {
                    feed.loading -> SportsNotice("${prefix}加载录像中…", loading = true)
                    feed.unsupported -> SportsNotice("${prefix}当前插件不支持录像，请更新或更换插件", action = "插件中心", onAction = onInstall)
                    feed.error != null -> {
                        val cache = feed.updatedAt?.let { "\n上次更新 ${sportsUpdateTime(it)}" }.orEmpty()
                        SportsNotice("$prefix${feed.error}$cache") { model.load(refresh = feed.retryRefresh) }
                    }
                    scope != null && groups.isEmpty() && feed.nextPage != null ->
                        SportsNotice("已加载的录像未匹配到本队", action = "继续查找") { model.load() }
                    feed.nextPage != null -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        SportsAction("${prefix}加载更多") { model.load() }
                    }
                    scope != null && groups.isEmpty() -> SportsNotice("未找到可确认归属的录像")
                    feed.matches.isEmpty() -> SportsNotice("${prefix}暂无录像")
                    else -> SportsNotice("${prefix}没有更多录像")
                }
            }
        }
    }
    target?.let { row -> ReplayPlayback(row, { target = null }, onPlayLine) }
}

@Composable
private fun ReplayPlayback(row: ReplayRow, dismiss: () -> Unit, play: (String, String, String) -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var choices by remember { mutableStateOf(emptyList<SportsChoice>()) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(row, attempt) {
        error = null
        val result = try {
            row.model.choices(row.match)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "获取线路失败"
            return@LaunchedEffect
        }
        when (result.size) {
            0 -> error = "该来源暂无可直接播放的回放线路"
            1 -> result.single().let { dismiss(); play(it.plugin, it.match, it.line.id) }
            else -> choices = result
        }
    }
    SportsChoiceDialog(row.match, choices, dismiss, play, error) { attempt++ }
}
