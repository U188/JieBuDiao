package com.iduanju.jiebudiao.ui.home

import com.iduanju.jiebudiao.ui.components.WallCaption
import com.iduanju.jiebudiao.ui.theme.WallRole
import com.iduanju.jiebudiao.ui.theme.wallInk

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.data.Catalog
import com.iduanju.jiebudiao.ui.components.CoverMotion
import com.iduanju.jiebudiao.ui.components.CoverWindow
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.SkeletonBlock
import com.iduanju.jiebudiao.ui.components.onLongPressHold
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.homeSkin
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val HERO_PICKS = 5
private val FoldFilters = Array(28) { level ->
    ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(.72f + level * .01f) })
}
private val FoldShade = Brush.verticalGradient(
    0f to Color(0x19E2EDF5), .19f to Color(0x10172A39), .55f to Color(0x61112535), 1f to Color(0xB50B1E30),
)

internal fun HGSeries.openPreview(onOpen: (String) -> Unit) {
    Catalog.rememberPreview(seriesId, title, cover)
    onOpen(seriesId)
}

internal fun HGSeries.rankLabel(position: Int) = (rank.takeIf { it > 0 } ?: position).toString().padStart(2, '0')

@Composable
private fun foldHeight(): Dp {
    val metrics = LocalLayoutMetrics.current
    val width = metrics.widthDp.dp - metrics.railStartInset
    return when {
        width >= 700.dp -> (width * .36f).coerceIn(260.dp, 364.dp)
        width <= 375.dp && metrics.heightDp <= 600 -> (width * .58f).coerceIn(182.dp, 208.dp)
        else -> (width * .61f).coerceIn(196.dp, 318.dp)
    }
}

internal enum class VideoHeaderArt { FOLD, LIVE, LIVE_GRID, POSTERS, COMPACT }

internal class VideoHeaderRow {
    var height by mutableIntStateOf(0)
    var art by mutableStateOf(VideoHeaderArt.FOLD)
    val modifier = Modifier.fillMaxWidth().onSizeChanged { height = it.height }
}

internal val LocalVideoCategoryRow = staticCompositionLocalOf<VideoHeaderRow?> { null }

@Composable
internal fun videoCategoryBar(art: VideoHeaderArt): Modifier {
    val row = LocalVideoCategoryRow.current ?: return Modifier
    SideEffect { row.art = art }
    return row.modifier
}

internal class VideoMasthead(private val brush: Brush) {
    private var titleHeight by mutableIntStateOf(0)
    val titleModifier = Modifier.fillMaxWidth().onSizeChanged { titleHeight = it.height }
    private val categories = mutableStateMapOf<String, VideoHeaderRow>()

    @Composable
    fun category(key: String): VideoHeaderRow {
        val row = remember(key) { VideoHeaderRow() }
        DisposableEffect(this, key) {
            categories[key] = row
            onDispose { categories.remove(key) }
        }
        return row
    }

    @Composable
    fun backdrop(pages: List<HomePageRef>, pager: PagerState, feeds: Map<String, ScrollableState>): Modifier {
        val fold = foldHeight()
        val metrics = LocalLayoutMetrics.current
        return Modifier.drawWithCache {
            val contentWidth = size.width - 2 * metrics.pagePadding.toPx()
            val wide = contentWidth >= 640.dp.toPx()
            val shallow = 8.dp.toPx()
            val fullDepth = fold.toPx() * .55f
            val posterDepth = contentWidth / metrics.posterCols * .66f
            val liveGridDepth = contentWidth / metrics.wideCardCols * .30f
            val fadeDistance = 48.dp.toPx()
            val arc = Path()
            fun depth(page: HomePageRef): Float {
                if (!page.kind.isImported && page.target != "empty-plugins" && page.target != HomeSource.hongguo) return 0f
                return when (categories[page.key]?.art ?: VideoHeaderArt.FOLD) {
                    VideoHeaderArt.FOLD -> if (wide) shallow else fullDepth
                    VideoHeaderArt.LIVE -> fullDepth
                    VideoHeaderArt.LIVE_GRID -> liveGridDepth
                    VideoHeaderArt.POSTERS -> posterDepth
                    VideoHeaderArt.COMPACT -> shallow
                }
            }
            fun visibleHeight(page: HomePageRef): Float {
                val row = categories[page.key]
                val height = titleHeight + (row?.height ?: 0)
                val feed = feeds[page.key]
                if (row?.art == VideoHeaderArt.LIVE_GRID && feed is LazyGridState) {
                    val layout = feed.layoutInfo
                    val heading = layout.visibleItemsInfo.firstOrNull { it.key == LIVE_HEADING }
                    if (heading != null) return (heading.offset.y + heading.size.height + layout.mainAxisItemSpacing).coerceAtLeast(0).toFloat()
                }
                val offset = when (feed) {
                    is LazyListState -> if (feed.firstVisibleItemIndex == 0) feed.firstVisibleItemScrollOffset else return 0f
                    is LazyGridState -> if (feed.firstVisibleItemIndex == 0) feed.firstVisibleItemScrollOffset else return 0f
                    else -> 0
                }
                return (height - offset).coerceAtLeast(0).toFloat()
            }
            onDrawBehind {
                val index = pager.currentPage.coerceIn(pages.indices)
                val current = pages[index]
                var top = visibleHeight(current)
                var extension = depth(current) * (top / fadeDistance).coerceAtMost(1f)
                val shift = pager.currentPageOffsetFraction
                if (shift != 0f) {
                    val next = pages[(index + if (shift < 0f) -1 else 1).coerceIn(pages.indices)]
                    val nextHeight = visibleHeight(next)
                    top = lerp(top, nextHeight, abs(shift))
                    extension = lerp(extension, depth(next) * (nextHeight / fadeDistance).coerceAtMost(1f), abs(shift))
                }
                if (top <= 0f) return@onDrawBehind
                arc.rewind()
                arc.moveTo(0f, 0f)
                arc.lineTo(size.width, 0f)
                arc.lineTo(size.width, top + extension * .55f)
                arc.quadraticTo(size.width * .40f, top + extension * 1.23f, 0f, top + extension * .88f)
                arc.close()
                drawPath(arc, brush)
            }
        }
    }
}

@Composable
internal fun FoldSkeleton(modifier: Modifier = Modifier) {
    SkeletonBlock(modifier.fillMaxWidth().height(foldHeight()), 18.dp)
}

@Composable
internal fun PosterHero(
    picks: List<HGSeries>, focus: MutableState<String?>, onOpen: ((String) -> Unit)?,
    modifier: Modifier = Modifier, rankTitle: String? = null, source: String = "",
) {
    val index = picks.indexOfFirst { it.seriesId == focus.value }.coerceAtLeast(0)
    val motion = remember(picks.map { it.seriesId }) { CoverMotion(index, picks.size) }
    val film = picks[index]
    val open = onOpen?.let { action -> { film.openPreview(action) } }
    val number = if (rankTitle != null) "$rankTitle ${film.rankLabel(index + 1)}"
        else "${(index + 1).toString().padStart(2, '0')} / ${picks.size.toString().padStart(2, '0')}"
    val meta = listOf(source, HomeFmt.meta(film)).filter { it.isNotBlank() }.joinToString(" · ")
    val height = foldHeight()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val solo = picks.size == 1
        val wide = maxWidth >= 640.dp
        val framesWidth = when {
            solo -> minOf(maxWidth * .44f, 240.dp)
            picks.size == 2 -> minOf(maxWidth, height * 1.55f)
            wide -> minOf(maxWidth * .65f, height * 2)
            else -> maxWidth
        }
        val frames: @Composable () -> Unit = {
            FoldFrames(picks, index, focus, motion, open, framesWidth, if (solo) framesWidth * 4 / 3 else height)
        }
        if (solo || wide) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(
                if (wide) (maxWidth * .04f).coerceIn(23.dp, 54.dp) else 18.dp,
            )) {
                frames()
                FoldCaption(film, index, number, meta, open, motion, stacked = true, wide = wide)
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                frames()
                Spacer(Modifier.height(if (LocalLayoutMetrics.current.heightDp <= 600) 4.dp else 10.dp))
                FoldCaption(film, index, number, meta, open, motion, stacked = false, wide = false)
            }
        }
    }
}

private fun CoverMotion.heightFraction(slot: Int): Float {
    val current = weights
    var distance = 0f
    for (other in current.indices) distance += abs(slot - other) * current[other]
    return .93f - .06f * distance + .07f * current[slot]
}

@Composable
private fun FoldFrames(
    picks: List<HGSeries>, index: Int, focus: MutableState<String?>, motion: CoverMotion,
    open: (() -> Unit)?, width: Dp, height: Dp,
) {
    val gap = (width * .015f).coerceIn(4.dp, 9.dp)
    val available = width - gap * (picks.size - 1)
    val expanded = when (picks.size) {
        1 -> width
        2 -> available * .52f
        else -> minOf(width * (if (width < 324.dp) .47f else .51f), height * .75f)
    }
    val folded = if (picks.size == 1) width else (available - expanded) / (picks.size - 1)
    val scope = rememberCoroutineScope()
    val reduced = LocalReduceMotion.current
    var held by remember(picks[index].seriesId) { mutableStateOf(false) }
    val filmRoll = remember(motion) { Animatable(0f) }
    var lastSwitch by remember(motion) { mutableLongStateOf(0L) }
    fun select(target: Int) {
        motion.settle(target, reduced, scope)
        if (target == index) return
        val now = SystemClock.uptimeMillis()
        if (!reduced && lastSwitch != 0L && now - lastSwitch < 650L) scope.launch {
            filmRoll.snapTo(1f)
            filmRoll.animateTo(0f, tween(850))
        }
        lastSwitch = now
        focus.value = picks[target].seriesId
    }
    val step = with(LocalDensity.current) { maxOf(66.dp, width * .28f).toPx() }
    val drag = rememberDraggableState { delta -> motion.dragBy(delta / step) }
    val dark = IdjThemeColors.dark
    val shadow = homeSkin.posterShadow
    Box(Modifier.size(width, height + 12.dp).testTag("home.hero.pager")
        .drawWithCache {
            val shade = Brush.radialGradient(listOf(shadow.copy(if (dark) .46f else .21f), Color.Transparent),
                center = Offset.Zero, radius = 1f)
            val extra = (expanded - folded).toPx()
            onDrawBehind {
                val weights = motion.weights
                var left = 0f
                for (slot in weights.indices) {
                    val exposure = weights[slot]
                    val panel = folded.toPx() + extra * exposure
                    val base = center.y + height.toPx() * motion.heightFraction(slot) * .5f + (6.dp - 3.dp * exposure).toPx()
                    translate(left + panel * .5f, base) {
                        scale(panel * .61f, (7.dp + 7.dp * exposure).toPx(), Offset.Zero) {
                            drawCircle(shade, radius = 1f, center = Offset.Zero, alpha = .45f + .55f * exposure)
                        }
                    }
                    left += panel + gap.toPx()
                }
            }
        }
        .draggable(drag, Orientation.Horizontal, enabled = picks.size > 1,
            onDragStarted = { motion.beginDrag() },
            onDragStopped = { velocity -> select(motion.destination(velocity / step)) }),
        contentAlignment = Alignment.CenterStart) {
        picks.forEachIndexed { slot, film ->
            val active = index == slot
            val action = when { !active -> "展开"; open != null -> "查看详情"; else -> "已展开" }
            val hold = if (active) Modifier.onLongPressHold(film.seriesId) { held = it } else Modifier
            Box(Modifier.size(maxOf(expanded, folded), height).graphicsLayer {
                val weights = motion.weights
                val exposure = weights[slot]
                val extra = (expanded - folded).toPx()
                var left = slot * (folded + gap).toPx()
                for (before in 0 until slot) left += extra * weights[before]
                val inset = (size.width - folded.toPx() - extra * exposure) * .5f
                val vertical = size.height * (1f - motion.heightFraction(slot)) * .5f
                translationX = left - inset
                translationY = (2.dp - 7.dp * exposure).toPx()
                shape = CoverWindow(inset.coerceAtLeast(0f), vertical, (12.dp + 7.dp * exposure).toPx())
                clip = true
                shadowElevation = (5.dp + 14.dp * exposure).toPx()
                ambientShadowColor = shadow.copy(alpha = .42f)
                spotShadowColor = shadow.copy(alpha = if (dark) .8f else .55f)
            }.then(hold).testTag("home.hero.page.$slot")
                .semantics { contentDescription = "$action：${film.title}，第 ${slot + 1} 部" }
                .selectable(active, remember { MutableInteractionSource() }, null, enabled = !active || open != null, role = Role.Button) {
                    if (active) open?.invoke() else select(slot)
                }, contentAlignment = Alignment.Center) {
                FoldCover(film, slot, motion, height, held, active)
            }
        }
        if (!reduced && picks.size > 1) Spacer(Modifier.matchParentSize().drawWithContent {
            val alpha = filmRoll.value
            if (alpha <= 0f) return@drawWithContent
            val edge = 14.dp.toPx()
            val step = 15.dp.toPx()
            val hole = Size(6.dp.toPx(), 6.dp.toPx())
            repeat(2) { side ->
                val top = side * (size.height - edge)
                drawRect(Color(0xF512171B), Offset(0f, top), Size(size.width, edge), alpha)
                var left = 3.dp.toPx() - step * alpha
                while (left + hole.width <= size.width) {
                    if (left >= 0f) drawRect(Color(0xFFEAE5D7), Offset(left, top + (edge - hole.height) / 2f), hole, alpha)
                    left += step
                }
            }
        })
    }
}

@Composable
private fun FoldCover(film: HGSeries, slot: Int, motion: CoverMotion, height: Dp, held: Boolean, active: Boolean) {
    val skin = homeSkin
    val colors = skin.base
    var loaded by remember(film.cover) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(skin.posterPlaceholder), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Movie, null, Modifier.size(22.dp).drawWithContent { if (!loaded) drawContent() }, tint = colors.secondary)
        if (film.cover.isNotBlank()) AsyncImage(film.cover, null, Modifier.matchParentSize().graphicsLayer {
            colorFilter = FoldFilters.getOrNull((motion.weights[slot] * FoldFilters.size).roundToInt())
        }, contentScale = ContentScale.Crop, onSuccess = { loaded = true }, onError = { loaded = false })
        val metrics = LocalLayoutMetrics.current
        val line = (metrics.widthDp * .0345f).coerceIn(12.5f, 16f) + 2f
        val bottom = if (metrics.widthDp >= 550) 26.dp else 15.dp
        val lines = with(LocalDensity.current) { ((height * .69f - bottom - 6.dp) / line.sp.toDp()).toInt().coerceAtLeast(1) }
        val vertical = remember(film.title, lines) {
            val title = film.title
            val count = title.codePointCount(0, title.length)
            (0 until minOf(lines, count)).joinToString("\n") { position ->
                if (position == lines - 1 && count > lines) "…"
                else String(Character.toChars(title.codePointAt(title.offsetByCodePoints(0, position))))
            }
        }
        Box(Modifier.matchParentSize().graphicsLayer { alpha = 1f - motion.weights[slot] }.background(FoldShade),
            contentAlignment = Alignment.BottomCenter) {
            Text(vertical, Modifier.graphicsLayer {
                translationY = -height.toPx() * (1f - motion.heightFraction(slot)) * .5f
            }.padding(bottom = bottom).clearAndSetSemantics {}, color = Color.White, fontWeight = FontWeight.Medium,
                fontSize = (line - 2f).sp, lineHeight = line.sp, textAlign = TextAlign.Center, softWrap = false,
                style = androidx.compose.ui.text.TextStyle(shadow = Shadow(Color.Black.copy(.6f), blurRadius = 5f)))
        }
        if (held && !active) Spacer(Modifier.matchParentSize().background(Color.Black.copy(alpha = .5f)))
        if (held && active) Spacer(Modifier.matchParentSize().drawWithCache {
            val spotlight = Brush.radialGradient(0f to Color(0x2BFFF8D6), .46f to Color.Transparent, 1f to Color(0x4F0A1118),
                center = Offset(size.width * .51f, size.height * .38f), radius = size.maxDimension * .65f)
            onDrawBehind { drawRect(spotlight) }
        })
    }
}
@Composable
internal fun Modifier.videoTag(): Modifier {
    val fill = homeSkin.tagFill ?: return this
    return background(fill, RoundedCornerShape(7.dp)).padding(horizontal = 6.dp, vertical = 2.dp)
}

@Composable
private fun FoldCaption(
    film: HGSeries, index: Int, number: String, meta: String, open: (() -> Unit)?, motion: CoverMotion, stacked: Boolean, wide: Boolean,
) {
    val skin = homeSkin
    val colors = skin.base
    val metrics = LocalLayoutMetrics.current
    val size = when {
        wide -> (metrics.widthDp * .036f).coerceIn(28f, 36f)
        metrics.widthDp < 356 -> 23f
        else -> 26f
    }
    val action = if (open == null) Modifier else Modifier.pressClick(.99f, label = "${film.title}详情", onClick = open)
    val info: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier.graphicsLayer {
            val exposure = motion.weights[index]
            alpha = .7f + exposure * .3f
            translationY = (1f - exposure) * 3.dp.toPx()
        }) {
            Text(film.title, Modifier.testTag("home.hero.title.$index").wallInk(), color = colors.text, fontSize = size.sp,
                lineHeight = (size * 1.22f).sp, letterSpacing = (-.35).sp, fontWeight = FontWeight.ExtraBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(if (wide) 12.dp else 6.dp))
            val label: @Composable (Modifier) -> Unit = { limit ->
                Text(number, limit.videoTag(), color = skin.tagInk, fontSize = if (wide) 12.5.sp else 11.5.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (stacked || meta.isEmpty()) {
                label(Modifier)
                if (meta.isNotEmpty()) WallCaption(meta, Modifier.padding(top = 4.dp), color = colors.secondary,
                    fontSize = if (wide) 13.sp else 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    label(Modifier.widthIn(max = (metrics.widthDp * .36f).dp))
                    Spacer(Modifier.size(1.dp, 10.dp).background(colors.secondary.copy(.34f)))
                    WallCaption(meta, color = colors.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    if (stacked) {
        Column(Modifier.fillMaxWidth().then(action), verticalArrangement = Arrangement.spacedBy(if (wide) 12.dp else 4.dp)) {
            info(Modifier)
            if (open != null) HomeMore("详情", Modifier.testTag("home.hero.cta.$index"))
        }
    } else {
        Row(Modifier.fillMaxWidth().then(action), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            info(Modifier.weight(1f))
            if (open != null) HomeMore("详情", Modifier.testTag("home.hero.cta.$index"))
        }
    }
}

@Composable
internal fun HomeMore(text: String, modifier: Modifier = Modifier) {
    val ink = IdjThemeColors.secondary
    Row(modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.End)) {
        WallCaption(text, color = ink, role = WallRole.Action, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(14.dp), tint = ink.wallInk(WallRole.Action))
    }
}
