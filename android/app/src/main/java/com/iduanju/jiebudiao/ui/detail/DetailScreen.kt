package com.iduanju.jiebudiao.ui.detail

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.hongguo.HGEpisode
import com.iduanju.jiebudiao.data.WatchProgress
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.CancellationException

/** Same as iOS/spec: groups of 30 (≤300), 50 (≤600), 60; tablet portrait uses 50 per tab so 10-col grids fill naturally. */
object EpisodeGroups {
    fun size(total: Int, groupLimit: Int = 30) = when {
        total <= groupLimit -> maxOf(total, 1)
        total <= 300 -> groupLimit
        total <= 600 -> maxOf(groupLimit, 50)
        else -> 60
    }
    fun ranges(total: Int, groupLimit: Int = 30): List<IntRange> {
        if (total <= 0) return emptyList()
        val g = size(total, groupLimit)
        if (total <= g) return listOf(0 until total)
        return (0 until total step g).map { it..minOf(it + g - 1, total - 1) }
    }
    fun label(r: IntRange, eps: List<HGEpisode>): String {
        val a = eps.getOrNull(r.first)?.ep ?: (r.first + 1); val b = eps.getOrNull(r.last)?.ep ?: (r.last + 1)
        return if (a == b) "$a" else "$a-$b"
    }
}

@Composable
fun DetailScreen(seriesId: String, onBack: () -> Unit, onPlay: (String, Int) -> Unit, onPlayFromBeginning: (String, Int) -> Unit = onPlay, onOpenSeries: (String) -> Unit = {}) {
    val c = IdjThemeColors
    val ia = IdjApp.instance
    val lib = ia.library
    val vm: DetailViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "detail:$seriesId") { DetailViewModel(seriesId) }
    val activeSid = vm.activeSid
    val d = vm.detail
    val err = vm.error
    var switchSourceOpen by remember { mutableStateOf(false) }

    val availableSwitchSources = remember(activeSid, ia.plugins.plugins.toList(), ia.cms.sites.toList(), ia.cms.adultUnlocked, ia.tvbox.activeRepo) {
        collectSwitchableSources(ia, activeSid)
    }
    val canSwitchSource = availableSwitchSources.isNotEmpty() && d?.isLive != true

    val metrics = LocalLayoutMetrics.current
    val twoPane = metrics.tier == SizeTier.Expanded && metrics.isLandscape && d != null
    val resume = lib.progress(activeSid)
    var lineIndex by remember(activeSid) { mutableIntStateOf(0) }
    LaunchedEffect(d, activeSid) {
        d?.lines?.let { ls ->
            lineIndex = lib.preferredLine(activeSid)?.let { id -> ls.indexOfFirst { it.id == id && it.episodes.isNotEmpty() } }?.takeIf { it >= 0 } ?: 0
        }
    }
    val eps = remember(d, lineIndex) { d?.let { dd -> dd.lines.getOrNull(lineIndex)?.episodes?.takeIf { it.isNotEmpty() } ?: dd.episodes }.orEmpty() }
    val selectLine: (Int) -> Unit = { i ->
        lineIndex = i
        d?.lines?.getOrNull(i)?.let { lib.setPreferredLine(activeSid, it.id) }
    }
    LaunchedEffect(eps, resume?.episodeNumber, activeSid) {
        // Capability guard, not an id-shape gate: plugin series ids (plugin:<pid>:…) warm like
        // numeric ones; TVBox and live episodes cannot be head-warmed. Leaving the detail page
        // cancels this effect, which stops the byte prefetch but keeps the shared resolve task.
        val eligible = com.iduanju.jiebudiao.ui.player.WarmEligibility.eligible(
            prefetchEnabled = IdjApp.instance.settings.prefetchEnabled,
            episodeCount = eps.size,
            isTVBox = com.iduanju.jiebudiao.data.Catalog.isTVBox(activeSid),
            isLive = com.iduanju.jiebudiao.data.Catalog.isLive(activeSid),
        )
        if (!eligible) return@LaunchedEffect
        kotlinx.coroutines.delay(1_200)
        val ep = eps.firstOrNull { it.ep == resume?.episodeNumber } ?: eps.first()
        com.iduanju.jiebudiao.ui.player.EpisodeCache.warm(ep, lib.preferredQuality(activeSid))
    }
    val scroll = key(activeSid) { rememberLazyListState() }
    var reversed by rememberSaveable(activeSid) { mutableStateOf(false) }
    val textual = remember(eps, activeSid) { !activeSid.all { it.isDigit() } && EpisodeNames.textual(eps) }
    LaunchedEffect(d, activeSid) {
        if (d != null && com.iduanju.jiebudiao.BuildConfig.DEBUG && com.iduanju.jiebudiao.ui.UiEvidence.scroll) {
            kotlinx.coroutines.delay(1200)
            scroll.scrollToItem(scroll.layoutInfo.totalItemsCount * 3 / 4)
        }
    }
    val reduceMotion = LocalReduceMotion.current
    val barBottom = with(LocalDensity.current) { (detailBarHeight + 14.dp).roundToPx() }
    val pinned by remember(scroll, twoPane, barBottom) {
        derivedStateOf {
            !twoPane && (scroll.firstVisibleItemIndex > 0 || scroll.layoutInfo.visibleItemsInfo.firstOrNull()?.let {
                it.offset + it.size <= barBottom
            } == true)
        }
    }
    val predictiveBackProgress = remember { Animatable(0f) }
    PredictiveBackHandler(enabled = !switchSourceOpen) { progressFlow ->
        try {
            progressFlow.collect { event -> predictiveBackProgress.snapTo(event.progress.coerceIn(0f, 1f)) }
            onBack()
        } catch (_: CancellationException) {
            predictiveBackProgress.animateTo(0f, tween(Motion.SHORT, easing = Motion.ContinuityEase))
        }
    }

    val live = d?.isLive == true
    val resumeEp = resume?.let { r -> eps.firstOrNull { it.ep == r.episodeNumber } ?: eps.getOrNull(r.episodeIndex) }
    val startEp = (if (live && resume != null) eps.getOrNull(com.iduanju.jiebudiao.core.tvbox.LiveKey(resume.episodeNumber, resume.episodeGroup, resume.episodeTitle).find(eps))?.ep else resumeEp?.ep ?: resume?.episodeNumber)
        ?: eps.firstOrNull()?.ep ?: 1
    val play: (String, Int) -> Unit = { s, ep ->
        if (live) eps.firstOrNull { it.ep == ep }?.let { com.iduanju.jiebudiao.data.Catalog.rememberChannel(s, com.iduanju.jiebudiao.core.tvbox.LiveKey(ep, it.page.orEmpty(), it.title)) }
        onPlay(s, ep)
    }
    val playTitle = when {
        live -> "观看直播"
        resume == null -> "开始播放"
        eps.size <= 1 -> "继续播放 " + clockText(resume.seconds)
        else -> "继续第 ${resumeEp?.ep ?: resume.episodeNumber} 集"
    }
    val resumeFraction = if (resume != null && !live) resume.fraction else 0f
    val playButton: @Composable (Boolean) -> Unit = { compact ->
        if (eps.isNotEmpty() && d != null && d.blocks.isEmpty() && d.nestedItems.isEmpty()) {
            PrimaryPlayButton(playTitle, resumeFraction, compact,
                onLongClick = { onPlayFromBeginning(activeSid, startEp) },
                onClick = { play(activeSid, startEp) })
        }
    }
    val haze = remember { HazeState() }
    val contentWidth = if (twoPane) metrics.detailMaxWidth else 680.dp
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            val progress = predictiveBackProgress.value
            if (!reduceMotion && progress > .001f) {
                scaleX = 1f - .14f * progress
                scaleY = scaleX
                translationX = size.width * .06f * progress
                shape = RoundedCornerShape(24.dp * progress)
                clip = true
            }
        }.background(c.bg).statusBarsPadding().navigationBarsPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Row(
            Modifier.widthIn(max = contentWidth).fillMaxSize()
                .then(if (GlassRenderSafety.canUseHazeBlur) Modifier.hazeSource(haze) else Modifier)
                .padding(top = if (twoPane) detailBarHeight else 0.dp),
        ) {
            if (twoPane) {
                Column(Modifier.weight(.38f).verticalScroll(rememberScrollState())) {
                    DetailHero(d, activeSid, stacked = true) { playButton(false) }
                }
            }
            LazyColumn(
                state = scroll,
                modifier = Modifier.weight(if (twoPane) .62f else 1f).fillMaxHeight(),
                contentPadding = PaddingValues(bottom = 36.dp),
            ) {
                if (!twoPane) item(key = "hero") {
                    DetailHero(d, activeSid, stacked = false) { playButton(false) }
                }
                when {
                    d != null -> detailBody(
                        detail = d, sid = activeSid, resume = resume, episodes = eps,
                        currentNumber = resumeEp?.ep, lineIndex = lineIndex, onLine = selectLine,
                        reversed = reversed, onReverse = { reversed = !reversed }, textual = textual,
                        inset = metrics.pagePadding, onPlay = play, onOpenSeries = onOpenSeries,
                    )
                    err != null -> item { ErrorState(err, Modifier.padding(top = 12.dp)) { vm.retry() } }
                    else -> item {
                        Column(Modifier.padding(horizontal = metrics.pagePadding).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            repeat(3) { index -> SkeletonBlock(Modifier.fillMaxWidth(if (index == 2) .6f else 1f).height(15.dp), 4.dp) }
                        }
                    }
                }
            }
        }
        Box(Modifier.widthIn(max = contentWidth).fillMaxWidth().dsPinned(scroll.canScrollBackward, haze)) {
            DetailNavigation(d, activeSid, pinned, canSwitchSource && d != null,
                onSwitch = { switchSourceOpen = true }, onBack = onBack) { playButton(true) }
        }
    }

    if (switchSourceOpen) {
        val currentTitle = (d?.title?.takeIf { it.isNotBlank() } ?: com.iduanju.jiebudiao.data.Catalog.peekTitle(activeSid)).trim()
        val currentEpCount = d?.let { maxOf(it.totalEps, it.episodes.size) } ?: 0
        SwitchSourceSheet(
            currentSid = activeSid,
            currentSourceName = d?.source.orEmpty(),
            currentTitle = currentTitle,
            currentEpCount = currentEpCount,
            sources = availableSwitchSources,
            onDismiss = { switchSourceOpen = false },
            onSelect = { cand ->
                val curProg = lib.progress(activeSid)
                if (curProg != null && lib.progress(cand.series.seriesId) == null) {
                    lib.record(
                        WatchProgress(
                            seriesId = cand.series.seriesId,
                            title = cand.series.title,
                            cover = cand.series.cover,
                            episodeIndex = (curProg.episodeNumber - 1).coerceAtLeast(0),
                            episodeNumber = curProg.episodeNumber.coerceAtLeast(1),
                            seconds = curProg.seconds,
                            duration = curProg.duration,
                            updatedAt = System.currentTimeMillis(),
                        ),
                    )
                }
                com.iduanju.jiebudiao.data.Catalog.rememberPreview(cand.series.seriesId, cand.series.title, cand.series.cover)
                switchSourceOpen = false
                vm.switchSource(cand.series.seriesId)
            },
        )
    }
}
