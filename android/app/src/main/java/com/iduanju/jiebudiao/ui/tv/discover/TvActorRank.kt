package com.iduanju.jiebudiao.ui.tv.discover

import androidx.lifecycle.viewModelScope

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.core.hongguo.ActorGender
import com.iduanju.jiebudiao.core.hongguo.HGRankedActor
import com.iduanju.jiebudiao.data.Catalog
import com.iduanju.jiebudiao.ui.profile.actorRankingRevision
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.tv.TvRoutes
import com.iduanju.jiebudiao.ui.tv.components.*
import com.iduanju.jiebudiao.ui.tv.focus.LocalTvNavigate
import com.iduanju.jiebudiao.ui.tv.focus.tvFocus
import com.iduanju.jiebudiao.ui.tv.source.TvSource
import com.iduanju.jiebudiao.ui.tv.theme.TvDimens
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun TvActorRankPanel(source: TvSource?, prefix: String) {
    val navigate = LocalTvNavigate.current
    if (source == null) {
        TvEmptyState("暂无可用的剧星榜", message = "请在片源管理中启用支持演员榜（peopleRank）的插件",
            action = Triple("片源管理", "$prefix:sources", { navigate(TvRoutes.SOURCES) }))
        return
    }
    key(source, actorRankingRevision) { ActorRankContent(source, prefix) }
}

@Composable
private fun ActorRankContent(source: TvSource, prefix: String) {
    val navigate = LocalTvNavigate.current
    val vm: TvActorRankViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "tv-actor-rank-$prefix")
    remember(vm, source) { vm.bind(source) }
    LaunchedEffect(vm, source) { vm.loadOnce() }
    androidx.compose.runtime.DisposableEffect(vm) { onDispose { vm.cancelWorks() } }
    vm.navRequest?.let { r -> LaunchedEffect(r) { vm.navRequest = null; navigate(TvRoutes.collection(r.first, r.second)) } }
    val actors = vm.actors
    val date = vm.date
    val hasMore = vm.hasMore
    val loading = vm.loading
    val error = vm.error
    val retryable = vm.retryable
    var selected by rememberSaveable { mutableStateOf(ActorGender.All) }
    val opened = vm.opened
    val worksLoading = vm.worksLoading
    val worksMessage = vm.worksMessage
    fun open(actor: HGRankedActor) = vm.open(actor)

    val shown = actors.filter { selected == ActorGender.All || it.gender == selected }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TvDimens.spaceMd)) {
        if (date.isNotBlank()) Text("统计截至 $date", color = IdjThemeColors.secondary, fontSize = TvDimens.textMeta)
        if (actors.isNotEmpty()) DiscoverChipLine("演员", "$prefix:gender", "$prefix:gender:${selected.name}",
            ActorGender.entries.map { gender -> Triple("$prefix:gender:${gender.name}", gender.label) { selected = gender } })
        if (shown.isNotEmpty()) {
            val top = if (selected == ActorGender.All) shown.take(3) else emptyList()
            if (top.isNotEmpty()) {
                val podium = if (top.size == 3) listOf(top[1], top[0], top[2]) else top
                ActorRow(podium, prefix, true, ::open)
            }
            shown.drop(top.size).chunked(2).forEach { ActorRow(it, prefix, false, ::open) }
        }
        opened?.let { actor ->
            if (worksLoading || worksMessage != null) {
                val message = if (worksLoading) "正在加载作品…" else worksMessage.orEmpty()
                Text("${actor.name}：$message", color = IdjThemeColors.secondary, fontSize = TvDimens.textMeta)
            }
        }
        when {
            loading -> if (actors.isEmpty()) {
                ActorPodiumSkeleton()
            } else {
                Text("正在加载剧星榜…", color = IdjThemeColors.secondary, fontSize = TvDimens.textMeta)
            }
            error != null -> TvEmptyState(if (retryable) "无法加载剧星榜" else "此片源不支持剧星榜", message = error,
                action = if (retryable) Triple("重试", "$prefix:retry", { vm.loadAsync(); Unit })
                    else Triple("片源管理", "$prefix:sources", { navigate(TvRoutes.SOURCES) }))
            shown.isEmpty() -> TvEmptyState(if (actors.isEmpty()) "剧星榜暂时没有内容" else "已加载的榜单中没有符合条件的演员",
                message = if (hasMore) "加载更多演员后再查看" else null)
        }
        if (hasMore && error == null && actors.isNotEmpty()) {
            TvButton(key = "$prefix:more", text = if (loading) "加载中…" else "加载更多演员", onClick = {
                if (!loading) vm.loadAsync()
            })
        }
    }
}

private const val ACTOR_PODIUM_SIZE = 3
private val ActorPodiumAvatarSize = 62.dp
private const val ACTOR_SCORE_WIDTH = 0.6f

@Composable
private fun ActorPodiumSkeleton() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TvDimens.spaceLg)) {
        repeat(ACTOR_PODIUM_SIZE) { ActorPodiumSkeletonCard(Modifier.weight(1f)) }
    }
}

@Composable
private fun ActorPodiumSkeletonCard(modifier: Modifier) {
    Row(
        modifier.background(IdjThemeColors.surface, RoundedCornerShape(TvDimens.cardRadius)).padding(TvDimens.spaceMd),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TvDimens.spaceMd),
    ) {
        TvSkeletonBlock(Modifier.size(TvDimens.spaceMd, TvDimens.spaceLg))
        TvSkeletonBlock(Modifier.size(ActorPodiumAvatarSize), ActorPodiumAvatarSize / 2)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TvDimens.spaceXs)) {
            TvSkeletonBlock(Modifier.fillMaxWidth().height(TvDimens.spaceLg))
            TvSkeletonBlock(Modifier.fillMaxWidth(ACTOR_SCORE_WIDTH).height(TvDimens.spaceMd))
        }
    }
}

@Composable
private fun ActorRow(actors: List<HGRankedActor>, prefix: String, podium: Boolean, open: (HGRankedActor) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TvDimens.spaceLg)) {
        actors.forEach { actor ->
            val c = IdjThemeColors
            val shape = RoundedCornerShape(TvDimens.cardRadius)
            val focus = tvFocus(key = "$prefix:person:${actor.id}", onClick = { open(actor) }, shape = shape)
            val secondary = if (focus.focused) c.elevated else c.secondary
            Row(focus.modifier.weight(1f).background(if (focus.focused) c.text else c.elevated, shape).padding(TvDimens.spaceMd),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TvDimens.spaceMd)) {
                Text(actor.rank.toString(), color = if (focus.focused) c.bg else c.rankColor(actor.rank),
                    fontSize = TvDimens.textTitle, fontWeight = FontWeight.ExtraBold)
                Box(Modifier.size(if (podium) ActorPodiumAvatarSize else 40.dp).clip(CircleShape).background(if (focus.focused) c.elevated else c.bg),
                    contentAlignment = Alignment.Center) {
                    Text(actor.name.take(1), color = c.secondary)
                    AsyncImage(actor.avatar, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    TvEllipsis(actor.name, if (focus.focused) c.bg else c.text, TvDimens.textTitle, FontWeight.Bold)
                    if (actor.score.isNotBlank()) TvEllipsis(actor.score, secondary, TvDimens.textMeta)
                    if (actor.works.isNotEmpty()) TvEllipsis(actor.works.joinToString(" / "), secondary, TvDimens.textSmall)
                }
            }
        }
        repeat((if (podium) 3 else 2) - actors.size) { Spacer(Modifier.weight(1f)) }
    }
}


/** Actor-rank paging + works lookup for [ActorRankContent]; navigation is signalled via [navRequest]. */
internal class TvActorRankViewModel : androidx.lifecycle.ViewModel() {
    var actors by mutableStateOf(emptyList<HGRankedActor>()); private set
    var date by mutableStateOf(""); private set
    var hasMore by mutableStateOf(true); private set
    var loading by mutableStateOf(true); private set
    var error by mutableStateOf<String?>(null); private set
    var retryable by mutableStateOf(true); private set
    var opened by mutableStateOf<HGRankedActor?>(null); private set
    var worksLoading by mutableStateOf(false); private set
    var worksMessage by mutableStateOf<String?>(null); private set
    var navRequest by mutableStateOf<Pair<String, List<String>>?>(null)
    private var offset = 0
    private var session = ""
    private var src: TvSource? = null
    private var started = false
    private var loadJob: kotlinx.coroutines.Job? = null
    private var worksJob: kotlinx.coroutines.Job? = null

    fun bind(s: TvSource) {
        if (src === s) return
        src = s
        loadJob?.cancel(); worksJob?.cancel()
        actors = emptyList(); date = ""; hasMore = true; loading = true; error = null; retryable = true
        opened = null; worksLoading = false; worksMessage = null; navRequest = null
        offset = 0; session = ""; started = false
    }

    /** Leaving the page drops a pending works lookup so returning never navigates unexpectedly. */
    fun cancelWorks() { worksJob?.cancel(); worksJob = null; worksLoading = false; navRequest = null }

    fun loadOnce() { if (!started) { started = true; loadAsync() } }

    fun loadAsync() {
        if (loadJob?.isActive == true) return
        val source = src ?: return
        loadJob = viewModelScope.launch {
            loading = true
            error = null
            try {
                val page = source.actorRank(offset, session, actors.size)
                val seen = actors.mapTo(hashSetOf()) { it.id }
                val fresh = page.actors.filter { seen.add(it.id) }
                actors = actors + fresh
                if (page.date.isNotBlank()) date = page.date
                hasMore = page.hasMore && fresh.isNotEmpty() &&
                    (page.nextOffset > offset || page.sessionId != session)
                offset = page.nextOffset
                session = page.sessionId
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnsupportedOperationException) {
                retryable = false
                error = e.message ?: "此片源不支持剧星榜"
            } catch (e: Exception) {
                error = "检查网络后重试，或更换片源"
            } finally {
                loading = false
            }
        }
    }

    fun open(actor: HGRankedActor) {
        val source = src ?: return
        worksJob?.cancel()
        opened = actor
        worksLoading = true
        worksMessage = null
        worksJob = viewModelScope.launch {
            try {
                val works = source.actorWorks(actor.id)
                when {
                    works == null -> worksMessage = "此片源不支持查看演员作品"
                    works.isEmpty() -> worksMessage = "此片源暂未收录演员作品"
                    else -> {
                        works.forEach { Catalog.rememberPreview(it.seriesId, it.title, it.cover) }
                        navRequest = "${actor.name}的作品" to works.map { it.seriesId }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                worksMessage = "无法加载演员作品，请重试"
            } finally {
                if (opened === actor) worksLoading = false
            }
        }
    }
}
