package com.iduanju.jiebudiao.ui.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.hongguo.HGEpisode
import com.iduanju.jiebudiao.data.WatchProgress
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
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

/**
 * Cinema Editorial Detail Screen (1:1 parity with redesigned iOS DramaDetailView):
 * - Adaptive 3:4 portrait hero vs 16:9 widescreen hero (proper statusBarsPadding, never flashes wrong source).
 * - Inline high-density stats row (no broken 1/3-width card; zero height when empty).
 * - Gold-gradient primary Play capsule (embedded resume line) + gold circular Heart + Share button.
 * - Compact 2-row episode preview + full modal episode drawer Sheet (reveals 系列 & 演员 on first screen).
 * - Real Haze backdrop blur on pinned header.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    val isExpanded = metrics.tier == SizeTier.Expanded
    val isTabletLandscape = isExpanded && metrics.isLandscape
    val isTabletPortrait = !metrics.isLandscape && metrics.tier != SizeTier.Compact
    val epGroupSize = if (isTabletPortrait) 50 else 30

    val resume = lib.progress(activeSid)
    var lineIndex by remember(activeSid) { mutableIntStateOf(0) }
    LaunchedEffect(d, activeSid) {
        d?.lines?.let { ls ->
            lineIndex = lib.preferredLine(activeSid)?.let { id -> ls.indexOfFirst { it.id == id && it.episodes.isNotEmpty() } }?.takeIf { it >= 0 } ?: 0
        }
    }
    val eps = remember(d, lineIndex) { d?.let { dd -> dd.lines.getOrNull(lineIndex)?.episodes?.takeIf { it.isNotEmpty() } ?: dd.episodes }.orEmpty() }
    val picker = remember(activeSid) { EpisodePickerState() }
    LaunchedEffect(eps, epGroupSize) {
        picker.group = EpisodeGroups.ranges(eps.size, epGroupSize).indexOfFirst { resume != null && resume.episodeIndex in it }.coerceAtLeast(0)
    }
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
    val scroll = rememberScrollState()
    LaunchedEffect(d) {
        if (d != null && com.iduanju.jiebudiao.BuildConfig.DEBUG && com.iduanju.jiebudiao.ui.UiEvidence.scroll) {
            kotlinx.coroutines.delay(1200)
            scroll.scrollTo((scroll.maxValue * 0.75).toInt())
        }
    }
    val density = LocalDensity.current
    val reduceMotion = LocalReduceMotion.current
    val pinThresholdPx = with(density) { 210.dp.toPx() }.coerceAtLeast(1f)
    val collapseProgress by remember(pinThresholdPx) {
        derivedStateOf { (scroll.value / pinThresholdPx).coerceIn(0f, 1f) }
    }
    val pinned by remember(pinThresholdPx) { derivedStateOf { scroll.value > pinThresholdPx } }
    var episodeDrawerOpen by remember { mutableStateOf(false) }
    val predictiveBackProgress = remember { Animatable(0f) }
    PredictiveBackHandler(enabled = !episodeDrawerOpen && !switchSourceOpen) { progressFlow ->
        try {
            progressFlow.collect { event ->
                predictiveBackProgress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            // Keep final gesture progress through pop exit so the card does not snap back before leaving.
            onBack()
        } catch (_: kotlinx.coroutines.CancellationException) {
            predictiveBackProgress.animateTo(0f, tween(Motion.SHORT, easing = Motion.ContinuityEase))
        }
    }
    var actionsBottom by remember { mutableFloatStateOf(Float.MAX_VALUE) }
    val actionsThresholdPx = with(density) { 96.dp.toPx() }
    val actionsOut by remember(actionsThresholdPx) { derivedStateOf { actionsBottom < actionsThresholdPx } }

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

    val useTwoPane = isTabletLandscape && d != null
    val usePortraitEditorial = !useTwoPane && isTabletPortrait && d != null
    val isTabletLayout = useTwoPane || usePortraitEditorial
    val haze = remember { HazeState() }
    val detailBackdrop = rememberGlassBackdrop(c.bg)

    val backCorner = if (reduceMotion) 0.dp else (24.dp * predictiveBackProgress.value)
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val backP = predictiveBackProgress.value
                if (!reduceMotion && backP > 0.001f) {
                    val s = 1f - 0.14f * backP
                    scaleX = s
                    scaleY = s
                    translationX = size.width * 0.06f * backP
                    shape = RoundedCornerShape(backCorner)
                    clip = true
                }
            }
            .background(c.bg),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            Modifier.fillMaxSize()
                .glassBackdropSource(detailBackdrop, c.bg)
                .then(if (com.iduanju.jiebudiao.ui.components.GlassRenderSafety.canUseHazeBlur) Modifier.hazeSource(haze) else Modifier),
            contentAlignment = Alignment.TopCenter,
        ) {
            when {
                useTwoPane -> {
                    val dd = d!!
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        // Ambient Glass Stage: soft optical poster halo washing into the page ground.
                        Box(Modifier.fillMaxSize().clipToBounds()) {
                            BlurredCover(dd.cover, Modifier.fillMaxSize().scale(1.18f), alpha = if (c.dark) 0.28f else 0.12f)
                            Box(
                                Modifier.fillMaxSize().background(
                                    Brush.verticalGradient(
                                        0f to c.bg.copy(alpha = 0.28f),
                                        0.52f to c.bg.copy(alpha = 0.84f),
                                        1f to c.bg,
                                    ),
                                ),
                            )
                        }
                        Row(
                            Modifier
                                .widthIn(max = metrics.detailMaxWidth)
                                .fillMaxSize()
                                .statusBarsPadding()
                                .navigationBarsPadding()
                                .padding(top = 56.dp, start = metrics.pagePadding, end = metrics.pagePadding, bottom = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(32.dp),
                        ) {
                            Column(
                                Modifier
                                    .weight(0.38f)
                                    .widthIn(min = 320.dp, max = 420.dp)
                                    .fillMaxHeight()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                val total = episodeCountText(dd)
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(3f / 4f)
                                        .heightIn(max = 430.dp)
                                        .continuitySharedElement("poster-$activeSid")
                                        .shadow(
                                            if (c.dark) 20.dp else c.cardElevation, RoundedCornerShape(c.radiusThumb),
                                            ambientColor = if (c.dark) Color.Black.copy(0.45f) else c.shadowThumb,
                                            spotColor = if (c.dark) Color.Black.copy(0.45f) else c.shadowThumb,
                                        ),
                                ) {
                                    PosterArt(dd.cover, Modifier.fillMaxSize(), corner = c.radiusThumb)
                                }
                                MagazineEyebrow(dd, activeSid, canSwitchSource) { switchSourceOpen = true }
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    Text(
                                        dd.title,
                                        color = c.text,
                                        fontFamily = FontFamily.Serif,
                                        fontSize = 29.sp,
                                        fontWeight = FontWeight.Normal,
                                        lineHeight = 36.sp,
                                        letterSpacing = (-0.01).em,
                                        modifier = Modifier.weight(1f).continuitySharedElement("title-$activeSid"),
                                    )
                                    MagazineRating(dd)
                                }
                                MagazineMetaRow(magazineMetaItems(dd).ifEmpty { listOfNotNull(total.takeIf { it.isNotEmpty() }) })
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (dd.blocks.isEmpty() && dd.nestedItems.isEmpty()) {
                                        PrimaryPlayButton(playTitle, resumeFraction, eps.isNotEmpty(), Modifier.weight(1f), height = 54.dp,
                                            onLongClick = { onPlayFromBeginning(activeSid, startEp) }) { play(activeSid, startEp) }
                                    }
                                    Heart(activeSid, dd, 54.dp)
                                    if (canSwitchSource) SwitchSourceButton(54.dp) { switchSourceOpen = true }
                                    ShareButton(dd.title, 54.dp)
                                }
                            }
                            Column(
                                Modifier
                                    .weight(0.62f)
                                    .fillMaxHeight()
                                    .verticalScroll(scroll)
                                    .padding(bottom = 48.dp),
                            ) {
                                DetailBody(
                                    d = dd,
                                    sid = activeSid,
                                    resume = resume,
                                    eps = eps,
                                    lineIndex = lineIndex,
                                    onLine = selectLine,
                                    picker = picker,
                                    onPlay = play,
                                    onPlayFromBeginning = onPlayFromBeginning,
                                    onOpenSeries = onOpenSeries,
                                    onOpenAllEpisodes = { episodeDrawerOpen = true },
                                    playTitle = playTitle,
                                    resumeFraction = resumeFraction,
                                    startEp = startEp,
                                    canSwitchSource = canSwitchSource,
                                    onSwitchSource = { switchSourceOpen = true },
                                    showActions = false,
                                    onActions = { actionsBottom = it },
                                )
                            }
                        }
                    }
                }
                usePortraitEditorial -> {
                    val dd = d!!
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(scroll)
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(top = 56.dp, bottom = 48.dp),
                    ) {
                        TabletPortraitHero(
                            d = dd,
                            sid = activeSid,
                            playTitle = playTitle,
                            resumeFraction = resumeFraction,
                            startEp = startEp,
                            canSwitchSource = canSwitchSource,
                            onSwitchSource = { switchSourceOpen = true },
                            onPlayFromBeginning = onPlayFromBeginning,
                            onPlay = play,
                        )
                        if (dd.nestedItems.isNotEmpty()) {
                            RichNestedListSection(
                                items = dd.nestedItems,
                                horizontalPadding = 24.dp,
                                onOpenSeries = onOpenSeries,
                            )
                        } else if (dd.blocks.isNotEmpty()) {
                            RichDetailBlocksSection(
                                blocks = dd.blocks,
                                fallbackTitle = dd.title,
                                fallbackPoster = dd.cover,
                                sourceName = dd.source,
                                horizontalPadding = 24.dp,
                                onPlay = play,
                            )
                        } else {
                            if (dd.desc.isNotEmpty()) {
                                Intro(dd.desc, horizontalPadding = 24.dp, topPadding = 20.dp, collapsedLines = 4)
                            }
                            EpisodeSection(
                                d = dd,
                                sid = activeSid,
                                resume = resume,
                                eps = eps,
                                lineIndex = lineIndex,
                                onLine = selectLine,
                                picker = picker,
                                onPlay = play,
                                onOpenAllEpisodes = { episodeDrawerOpen = true },
                                inset = 24.dp,
                                epCols = 10,
                                groupSize = epGroupSize,
                            )
                        }
                        if (dd.relatedSeries.size > 1) {
                            RelatedShelf(dd.relatedSeries, dd.seriesId, onOpenSeries, inset = 24.dp, cardWidth = 128.dp)
                        }
                        if (dd.cast.isNotEmpty()) {
                            CastShelf(dd.cast, seriesId = activeSid, inset = 24.dp)
                        }
                    }
                }
                else -> {
                    Column(
                        Modifier
                            .then(if (metrics.detailMaxWidth != Dp.Unspecified) Modifier.widthIn(max = metrics.detailMaxWidth) else Modifier)
                            .fillMaxSize()
                            .verticalScroll(scroll)
                            .navigationBarsPadding()
                            .padding(bottom = 110.dp),
                    ) {
                        DetailHero(
                            d = d,
                            sid = activeSid,
                            coverHint = remember(activeSid) { com.iduanju.jiebudiao.data.Catalog.peekCover(activeSid) },
                            titleHint = remember(activeSid) { com.iduanju.jiebudiao.data.Catalog.peekTitle(activeSid) },
                            collapseProgress = if (reduceMotion) 0f else collapseProgress,
                            canSwitchSource = canSwitchSource,
                            onSwitchSource = { switchSourceOpen = true },
                        )
                        val dd = d
                        when {
                            dd != null -> DetailBody(
                                d = dd,
                                sid = activeSid,
                                resume = resume,
                                eps = eps,
                                lineIndex = lineIndex,
                                onLine = selectLine,
                                picker = picker,
                                onPlay = play,
                                onOpenSeries = onOpenSeries,
                                onOpenAllEpisodes = { episodeDrawerOpen = true },
                                playTitle = playTitle,
                                resumeFraction = resumeFraction,
                                startEp = startEp,
                                canSwitchSource = canSwitchSource,
                                onSwitchSource = { switchSourceOpen = true },
                                onPlayFromBeginning = { s, ep -> onPlayFromBeginning(s, ep) },
                            ) { actionsBottom = it }
                            err != null -> ErrorState(err, Modifier.padding(top = 12.dp)) { vm.retry() }
                            else -> Column(Modifier.padding(horizontal = 20.dp).padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                SkeletonBlock(Modifier.fillMaxWidth().height(50.dp), 25.dp)
                                repeat(3) { i -> SkeletonBlock(Modifier.fillMaxWidth(if (i == 2) 0.6f else 1f).height(15.dp), 4.dp) }
                            }
                        }
                    }
                }
            }
        }

        // Pinned glass nav header with smooth scroll-driven title collapse (transform/alpha only, zero relayout)
        val topBarTitleAlpha = when {
            useTwoPane -> 1f
            reduceMotion -> if (pinned) 1f else 0f
            else -> ((collapseProgress - 0.48f) / 0.42f).coerceIn(0f, 1f)
        }
        Box(Modifier.fillMaxWidth().dsPinned(pinned || useTwoPane, haze)) {
            DSNavBar(
                d?.title ?: "",
                Modifier.statusBarsPadding().padding(bottom = 6.dp),
                titleAlpha = topBarTitleAlpha,
                leading = {
                    val onHero = !(pinned || isTabletLayout)
                    GlassIconButton(
                        Icons.AutoMirrored.Rounded.ArrowBackIos, "返回",
                        backdrop = null, size = 36.dp, iconSize = 18.dp,
                        dark = if (onHero) true else c.dark, fallbackAlpha = if (onHero) 0.34f else 0.72f,
                        onClick = onBack,
                    )
                },
            )
        }

        // Smooth floating bottom play bar once primary CTA scrolls out of view (phone only)
        AnimatedVisibility(
            !isTabletLayout && d?.blocks.isNullOrEmpty() && d?.nestedItems.isNullOrEmpty() && eps.isNotEmpty() && actionsOut,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 6.dp),
            enter = Motion.riseEnter(reduceMotion),
            exit = Motion.riseExit(reduceMotion),
        ) {
            Row(
                Modifier.fillMaxWidth().ymDockSurface(RoundedCornerShape(32.dp), shadowElevation = 18.dp, backdrop = detailBackdrop).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PrimaryPlayButton(playTitle, resumeFraction, true, Modifier.weight(1f), height = 50.dp,
                    onLongClick = { onPlayFromBeginning(activeSid, startEp) }) { play(activeSid, startEp) }
                d?.let { Heart(activeSid, it, 50.dp, floating = true) }
                if (canSwitchSource) SwitchSourceButton(50.dp, floating = true) { switchSourceOpen = true }
            }
        }
    }

    // Full episode drawer sheet (when >12 episodes)
    val dd = d
    if (episodeDrawerOpen && dd != null && eps.isNotEmpty()) {
        val drawerCols = when (metrics.tier) { SizeTier.Compact -> 5; SizeTier.Medium -> 8; SizeTier.Expanded -> 10 }
        val textual = remember(eps, activeSid) { !activeSid.all { it.isDigit() } && EpisodeNames.textual(eps) }
        val ranges = remember(eps.size, epGroupSize) { EpisodeGroups.ranges(eps.size, epGroupSize) }
        val g = picker.group.coerceIn(0, (ranges.size - 1).coerceAtLeast(0))
        val cells = remember(ranges, g, picker.reversed) { ranges.getOrNull(g)?.toList().orEmpty().let { if (picker.reversed) it.reversed() else it } }
        GlassBottomSheet(
            onDismissRequest = { episodeDrawerOpen = false },
            title = "全部选集（${eps.size}）",
            doneText = "完成",
            scroll = true,
        ) {
            Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (dd.lines.size > 1) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(dd.lines, key = { i, l -> "$i:${l.id}" }) { i, l ->
                            ToneChip(l.name.ifBlank { "线路 ${i + 1}" }, i == lineIndex, count = l.episodes.size, enabled = l.episodes.isNotEmpty()) { selectLine(i) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (ranges.size > 1) {
                        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(ranges.size, key = { it }) { k ->
                                val i = if (picker.reversed) ranges.size - 1 - k else k
                                ToneChip(EpisodeGroups.label(ranges[i], eps), i == g, neutral = true, small = true) { picker.group = i }
                            }
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    Spacer(Modifier.width(8.dp))
                    MoreLink(if (picker.reversed) "倒序" else "正序", Icons.Rounded.SwapVert) { picker.reversed = !picker.reversed }
                }
                MagazineEpisodeRows(
                    episodes = eps,
                    range = cells.filter { it in eps.indices },
                    columns = if (textual) textColumns(drawerCols) else drawerCols,
                    current = resume?.episodeIndex,
                    textual = textual,
                ) { idx ->
                    episodeDrawerOpen = false
                    play(activeSid, eps[idx].ep)
                }
            }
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
