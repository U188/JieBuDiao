package com.iduanju.jiebudiao.ui.sports

import com.iduanju.jiebudiao.ui.components.WallCaption
import com.iduanju.jiebudiao.ui.theme.WallRole

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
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
import com.iduanju.jiebudiao.ui.components.RoundIconButton
import com.iduanju.jiebudiao.ui.components.Tone
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.homeSkin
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
    val leagueName: String? = null,
) {
    fun append(page: SportsReplayPage, playable: Boolean, now: Long): ReplayFeed {
        require(page.page == nextPage)
        val merged = (matches + page.matches).distinctBy { it.id }
        return copy(matches = merged,
            nextPage = if (page.hasMore && merged.size > matches.size) page.page + 1 else null, loading = false, error = null,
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
                    val league = checkNotNull(api.ensureReady().find { it.id == leagueId }) { "联赛已变化，请刷新" }
                    if (!api.supports("replays") || !api.supports("match")) {
                        ReplayFeed(unsupported = true, nextPage = null)
                    } else {
                        base.append(api.replays(leagueId, page), api.supports("play"), System.currentTimeMillis())
                            .copy(leagueName = league.shortName)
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
        detail.availablePlaybackLines().filter { it.kind == "replay" }.map { SportsChoice(source.id, row.id, it, source.name, leagueId) }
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
internal fun ReplayPreview(models: List<ReplayViewModel>, more: () -> Unit,
    open: (String, String, String?) -> Unit, play: (String, String, String) -> Unit) {
    var target by remember(models) { mutableStateOf<ReplayRow?>(null) }
    val rows = replayRows(models).take(2)
    val feeds = models.map { it.feed }
    Column {
        if (rows.isNotEmpty()) {
            SectionTitle("精彩回放", "全部录像", more)
            Row(Modifier.fillMaxWidth().padding(horizontal = HomeGutter), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                rows.forEach { row ->
                    val match = row.match
                    Column(Modifier.weight(1f).pressClick { open(row.source.id, match.id, match.leagueId) }) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1.61f).shadow(4.dp, RoundedCornerShape(13.dp))) {
                            ReplayPoster(match, 32.dp)
                            if (row.model.feed.canPlay) Box(Modifier.align(Alignment.BottomStart)) {
                                RoundIconButton(Icons.Rounded.PlayArrow, "播放回放，${match.nbaTitle(false)}", Tone.Overlay, 28.dp) { target = row }
                            }
                        }
                        WallCaption(match.nbaTitle(false), Modifier.padding(top = 11.dp), style = IdjType.workTitle, fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Ivory, role = WallRole.Title)
                        val day = match.recordedDay()?.let { "${it.monthValue} 月 ${it.dayOfMonth} 日" }
                        val info = listOfNotNull(day, row.source.name.takeIf { models.size > 1 }).joinToString(" · ")
                        if (info.isNotEmpty()) WallCaption(info, Modifier.padding(top = 4.dp), style = TimeStyle, color = Muted)
                    }
                }
                if (rows.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (feeds.any { it.error != null }) {
            val updated = feeds.filter { it.error != null }.mapNotNull { it.updatedAt }.minOrNull()
            SportsNotice("录像加载失败" + updated?.let { " · 缓存更新于 ${sportsUpdateTime(it)}" }.orEmpty()) {
                models.filter { it.feed.error != null }.forEach { it.load(refresh = true) }
            }
        }
    }
    target?.let { row -> ReplayPlayback(row, { target = null }, play) }
}

@Composable
private fun BoxScope.ReplayPoster(match: SportsMatch, crest: Dp, lead: Boolean = false) {
    val cover = match.bannerCandidate()
    var showCover by remember(cover) { mutableStateOf(false) }
    Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(teamTint(match.home), teamTint(match.away)))),
        contentAlignment = if (lead) Alignment.TopCenter else Alignment.Center) {
        if (cover != null) AsyncImage(cover, null, Modifier.matchParentSize().alpha(if (showCover) 1f else 0f),
            contentScale = ContentScale.Crop, onSuccess = { result ->
                val image = result.result.drawable
                showCover = landscapeBanner(image.intrinsicWidth, image.intrinsicHeight)
            }, onError = { showCover = false })
        if (!showCover && match.home.isNotBlank() && match.away.isNotBlank()) {
            Row(Modifier.padding(top = if (lead) 22.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(if (lead) 16.dp else 6.dp)) {
                SportsCrest(match.homeSide, match.home, crest)
                SportsCrest(match.awaySide, match.away, crest)
            }
        }
        if (lead) Spacer(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color.Transparent, .32f to Color(0x20091828), .76f to Color(0xCB061528), 1f to Color(0xF5061528))))
    }
}

@Composable
private fun ReplayItem(row: ReplayRow, lead: Boolean, multi: Boolean, open: () -> Unit, play: () -> Unit) {
    val match = row.match
    val title = match.nbaTitle(false)
    val detail = listOfNotNull(match.round, row.source.name.takeIf { multi || lead }).joinToString(" · ")
    val playable = row.model.feed.canPlay
    val label = "播放回放，$title"
    @Composable fun Caption(modifier: Modifier) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = if (lead) Color.White else Ivory, style = if (lead) SpotlightStyle else TeamNameStyle)
            if (detail.isNotBlank()) Text(detail, color = if (lead) Color(0xFFE2EAF1) else Muted, style = TimeStyle)
        }
    }
    if (lead) {
        BoxWithConstraints(Modifier.padding(horizontal = Gutter).padding(bottom = 8.dp).fillMaxWidth().sportsPanel().pressClick(onClick = open)) {
            val height = (maxWidth * .61f).coerceIn(184.dp, 300.dp)
            ReplayPoster(match, 46.dp, lead = true)
            Box(Modifier.fillMaxWidth().heightIn(min = height).padding(start = 18.dp, end = if (playable) 76.dp else 18.dp,
                top = 92.dp, bottom = 18.dp), contentAlignment = Alignment.BottomStart) { Caption(Modifier) }
            if (playable) Box(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 18.dp)
                .size(48.dp).background(homeSkin.sportsAction, androidx.compose.foundation.shape.CircleShape)
                .pressClick(label = label, onClick = play), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(24.dp), tint = homeSkin.sportsActionInk)
            }
        }
    } else Row(Modifier.padding(horizontal = Gutter).padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.weight(1f).pressClick(onClick = open).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth(.31f).aspectRatio(1.61f).shadow(3.dp, RoundedCornerShape(10.dp))) {
                ReplayPoster(match, 24.dp)
            }
            Caption(Modifier.weight(1f))
        }
        if (playable) RoundIconButton(Icons.Rounded.PlayArrow, label, Tone.Accent, 38.dp, play)
    }
}

@Composable
fun SportsReplaysScreen(leagueIds: Map<String, String>, onBack: () -> Unit, onInstall: () -> Unit,
    onOpenMatch: (String, String, String?) -> Unit, onPlayLine: (String, String, String) -> Unit) {
    val models = replayModels(leagueIds)
    val title = listOfNotNull(models.firstNotNullOfOrNull { it.feed.leagueName }, "全部录像").joinToString(" · ")
    SportsPage(title, onBack, if (models.isEmpty()) null else ({ models.forEach { it.load(refresh = true) } }),
        refreshing = models.any { it.feed.loading && it.feed.matches.isNotEmpty() }) {
        ReplayList(models, onOpenMatch, onPlayLine, onInstall)
    }
}

@Composable
internal fun ReplayList(
    models: List<ReplayViewModel>, onOpenMatch: (String, String, String?) -> Unit,
    onPlayLine: (String, String, String) -> Unit, onInstall: () -> Unit,
    scope: TeamReplayScope? = null, onOpenAll: (() -> Unit)? = null, header: LazyListScope.() -> Unit = {},
    state: LazyListState = rememberLazyListState(),
) {
    var target by remember(models, scope) { mutableStateOf<ReplayRow?>(null) }
    val sorted = replayRows(models, scope)
    val groups = sorted.groupBy { it.match.recordedDay() }
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(bottom = 24.dp)) {
        header()
        if (scope != null && onOpenAll != null) item {
            SectionTitle(if (groups.isEmpty()) "联赛录像" else "球队相关录像", "全部录像", onOpenAll)
        }
        if (models.isEmpty()) item {
            SportsNotice("请安装或启用支持录像的赛事插件", action = "插件中心", onAction = onInstall)
        }
        groups.forEach { (day, rows) ->
            item(key = "day:$day") {
                Row(Modifier.padding(horizontal = Gutter).padding(top = 18.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val today = LocalDate.now()
                    val date = day?.let { (if (it.year == today.year) "" else "${it.year}年") + "${it.monthValue}月${it.dayOfMonth}日" }
                    Text(date ?: "日期未提供", style = IdjType.sectionTitle, color = Ivory)
                    if (day != null) Text(day.weekday(today), style = TimeStyle, color = Sand)
                }
            }
            itemsIndexed(rows, key = { _, row -> "reel:${row.source.id}:${row.match.id}" }) { index, row ->
                if (index > 0 && (scope != null || rows[index - 1] !== sorted.first())) {
                    HorizontalDivider(Modifier.padding(horizontal = Gutter), color = Rule, thickness = .5.dp)
                }
                ReplayItem(row, scope == null && row === sorted.first(), models.size > 1,
                    { onOpenMatch(row.source.id, row.match.id, row.match.leagueId) }, { target = row })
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
                }
            }
        }
        if (sorted.isNotEmpty() && models.all { it.feed.nextPage == null && !it.feed.loading && it.feed.error == null }) {
            item { SportsNotice("没有更多录像") }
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
            1 -> { dismiss(); result.single().open(play) }
            else -> choices = result
        }
    }
    SportsChoiceDialog(row.match, choices, dismiss, play, error) { attempt++ }
}
