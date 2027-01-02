package com.iduanju.jiebudiao.music

import com.iduanju.jiebudiao.ui.theme.homeBackground
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

@Composable
internal fun MusicM1Overview(
    model: MusicHomeViewModel, sourceId: String, section: CatalogSection,
    onBack: () -> Unit, onSearch: (() -> Unit)?, onOpenPlugins: () -> Unit,
    placeholder: @Composable (Dp) -> Unit,
    content: @Composable (MusicCatalogSource, MusicCatalogSession, Dp, () -> Unit) -> Unit,
) {
    val app = IdjApp.instance
    app.rememberMusicFreePlugins() ?: return GlassLoadingBar()
    val charts = section == CatalogSection.Charts
    val title = if (charts) "排行榜" else "全部推荐歌单"
    var selectedId by rememberSaveable(sourceId) { mutableStateOf(sourceId.ifBlank { app.musicStore.catalogId.orEmpty() }) }
    val sources = musicCatalogs(app).filter { source ->
        when {
            source.isNas -> false
            source.isMusicFree -> app.musicFreeStore.plugin(source.id)?.supports(if (charts) "topLists" else "recommendSheets") == true
            else -> app.plugins.knownCapability(source.id, if (charts) "charts" else "playlists")
        }
    }
    val source = sources.firstOrNull { it.id == selectedId }
    val session = remember(model, source) { model.sessionFor(source) }
    var picker by remember { mutableStateOf(false) }
    val select: (String) -> Unit = { id ->
        picker = false
        selectedId = id
        app.musicStore.selectCatalog(id)
    }
    var started by remember(session) { mutableStateOf(false) }
    LaunchedEffect(session) {
        session.refreshIfNeeded(only = section)
        started = true
    }
    val refresh = { session.refreshIfNeeded(force = true, only = section) }
    val search = onSearch?.let { open ->
        {
            if (source != null) app.musicStore.selectCatalog(source.id)
            open()
        }
    }
    val populated = if (charts) session.charts.isNotEmpty() else session.recommendations.items.isNotEmpty()
    BoxWithConstraints(Modifier.fillMaxSize().homeBackground(IdjThemeColors.bg).statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
        val width = maxWidth.coerceAtMost(540.dp)
        Column(Modifier.width(width).fillMaxHeight()) {
            MusicM1OverviewBar(title, sources, source, onBack, search, picker, { picker = true }, select,
                refresh = refresh.takeIf { charts && source != null && !session.loading(section) })
            key(session) {
                when {
                    source == null -> OverviewUnavailable(section.label, true, false, sources.isNotEmpty(), { picker = true }, refresh, onOpenPlugins)
                    populated -> content(source, session, width, refresh)
                    !started || session.loading(section) -> {
                        MusicM1Notice("正在加载${section.label}")
                        placeholder(width)
                    }
                    else -> GlassPullToRefresh(false, refresh, Modifier.fillMaxSize()) {
                        OverviewUnavailable(section.label, false, section in session.failures, sources.size > 1,
                            { picker = true }, refresh, onOpenPlugins)
                    }
                }
            }
        }
    }
    if (picker) MusicM1OverviewSources(sources, source, select, onOpenPlugins) { picker = false }
}

@Composable
private fun OverviewUnavailable(
    label: String, missing: Boolean, failed: Boolean, canSwitch: Boolean,
    switch: () -> Unit, refresh: () -> Unit, manage: () -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 42.dp, bottom = rootBottomInset() + 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            missing -> EmptyState("音源已停用或移除", icon = Icons.Filled.Extension,
                actionText = "管理插件", onAction = manage)
            failed -> ErrorState("${label}加载失败", retryText = "重新加载", onRetry = refresh)
            else -> EmptyState("当前音源暂无$label", icon = Icons.Filled.Album,
                actionText = if (canSwitch) "切换音源" else "重新加载", onAction = if (canSwitch) switch else refresh)
        }
        if (canSwitch) {
            if (missing || failed) TextButton(switch) { Text("切换音源") }
            else TextButton(refresh) { Text("重新加载") }
        }
    }
}

@Composable
internal fun MusicM1Notice(message: String, retry: (() -> Unit)? = null) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().background(colors.selectionFill).padding(horizontal = 14.dp).heightIn(min = 32.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Text(message, Modifier.weight(1f, fill = false).padding(vertical = 6.dp), style = IdjType.meta.copy(fontSize = 13.sp),
            color = colors.accent, textAlign = TextAlign.Center)
        if (retry != null) TextButton(retry) { Text("重试", color = colors.accent) }
    }
}
