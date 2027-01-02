package com.iduanju.jiebudiao.ui.profile

import com.iduanju.jiebudiao.ui.theme.homeBackground
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.hongguo.HGActorProfile
import com.iduanju.jiebudiao.core.hongguo.HGActorWorks
import com.iduanju.jiebudiao.core.hongguo.HGCelebrity
import com.iduanju.jiebudiao.data.Catalog
import com.iduanju.jiebudiao.ui.LocalBottomInset
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ActorProfileState : ViewModel() {
    var result by mutableStateOf<Pair<HGActorProfile, HGActorWorks>?>(null)
}

@Composable
fun ActorProfileScreen(actor: HGCelebrity, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val app = IdjApp.instance
    val navigate = LocalNavigate.current
    val colors = IdjThemeColors
    val metrics = LocalLayoutMetrics.current
    val inset = metrics.pagePadding
    val plugins = app.plugins.videoPlugins(app.cms.adultUnlocked)
    val source = if (actor.pluginId.isNullOrBlank()) plugins.firstOrNull { app.plugins.hasCapability(it.id, "person") }
        else plugins.find { it.id == actor.pluginId }
    val pluginId = source?.id
    val supported = pluginId != null && actor.id.isNotBlank() && app.plugins.hasCapability(pluginId, "person")
    val state: ActorProfileState = viewModel(key = "actor:$pluginId:${actor.id}")
    var failed by remember(pluginId) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(actor.id, pluginId, supported, attempt) {
        if (!supported || state.result != null) return@LaunchedEffect
        failed = false
        try {
            state.result = withContext(Dispatchers.IO) { app.plugins.video(pluginId).person(actor.id) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }

    val result = state.result.takeIf { supported }
    val profile = result?.first
    val works = result?.second
    val name = profile?.actor?.name.orEmpty().ifBlank { actor.name }
    val intro = profile?.actor?.intro.orEmpty().ifBlank { actor.intro }
    val avatar = profile?.actor?.avatar.orEmpty().ifBlank { actor.avatar }
    val role = actor.role.ifBlank { profile?.actor?.role.orEmpty() }
    val related = remember(profile) { profile?.related.orEmpty().filterNot { it.id == actor.id }.distinctBy { it.id } }
    val grid = rememberLazyGridState()
    var rows by rememberSaveable { mutableStateOf(false) }
    val columns = if (rows) (if (metrics.widthDp >= 600) 2 else 1) else metrics.posterCols
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    val bottom = LocalBottomInset.current
    val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val pinned by remember {
        derivedStateOf {
            val heroHeight = grid.layoutInfo.visibleItemsInfo.firstOrNull()?.size?.height ?: 0
            grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > heroHeight * .65f
        }
    }
    Box(Modifier.fillMaxSize().homeBackground(colors.bg), contentAlignment = Alignment.TopCenter) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns), modifier = Modifier.widthIn(max = 1000.dp).fillMaxSize(), state = grid,
            contentPadding = PaddingValues(start = inset, end = inset, bottom = bottom + 18.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item("actor", span = full) {
                ActorPortrait(name, avatar, role, source?.name.orEmpty(), inset, status) {
                    val scope = source?.let { "?source=${Uri.encode("plugin:${it.id}")}" }.orEmpty()
                    navigate("actorSearch/${Uri.encode(name)}$scope")
                }
            }
            if (intro.isNotBlank()) item("intro", span = full) { ActorIntroduction(intro) }
            if (related.isNotEmpty()) item("cast", span = full) {
                ActorPartners(related) { navigate(actorRoute(it)) }
            }
            item("works", span = full) {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp)
                    .heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("参演作品", Modifier.semantics { heading() }, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.text)
                    works?.total?.takeIf { it > 0 }?.let { total ->
                        Text("$total", Modifier.padding(start = 7.dp), fontSize = 14.sp, color = colors.secondary)
                    }
                    Spacer(Modifier.weight(1f))
                    if (!works?.items.isNullOrEmpty()) PlainIconButton(
                        if (rows) Icons.Rounded.GridView else Icons.AutoMirrored.Rounded.List,
                        if (rows) "切换为海报" else "切换为列表", tint = colors.accent,
                    ) { rows = !rows }
                }
            }
            when {
                !supported -> item("unavailable", span = full) {
                    val reason = if (source == null && !actor.pluginId.isNullOrBlank()) "原片源已停用或移除" else "当前片源不支持演员详情"
                    ErrorState(reason, note = "可按演员姓名搜索其他片源。", retryText = null)
                }
                failed -> item("failed", span = full) { ErrorState("作品加载失败", retryText = "重新加载") { attempt++ } }
                works == null -> items(columns * 2, contentType = { "loading" }) { PosterSkeleton(Modifier.padding(vertical = 8.dp)) }
                works.items.isEmpty() -> item("empty", span = full) {
                    Text("暂未收录作品", Modifier.padding(vertical = 32.dp), color = colors.secondary, fontSize = 15.sp)
                }
                else -> items(works.items, key = { "work:${it.seriesId}" }, contentType = { rows }) { film ->
                    ActorWork(film, rows, Modifier.padding(bottom = 16.dp)) {
                        Catalog.rememberPreview(film.seriesId, film.title, film.cover)
                        onOpen(film.seriesId)
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().background(if (pinned) colors.bg.copy(alpha = .96f) else androidx.compose.ui.graphics.Color.Transparent)
            .padding(top = status).height(60.dp).padding(horizontal = inset - 6.dp), contentAlignment = Alignment.CenterStart) {
            if (pinned) Text(name, Modifier.align(Alignment.Center).padding(horizontal = 48.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            PlainIconButton(Icons.AutoMirrored.Rounded.ArrowBackIos, "返回", Modifier.background(colors.glass, CircleShape), onClick = onBack)
        }
    }
}
