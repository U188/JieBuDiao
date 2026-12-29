package com.iduanju.jiebudiao.audiobook

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.Audiobook
import com.iduanju.jiebudiao.music.AudioFavoriteButton
import com.iduanju.jiebudiao.music.M3ListenButton
import com.iduanju.jiebudiao.music.chartsSwipe
import com.iduanju.jiebudiao.ui.components.GlassToast
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

@Composable
internal fun AudiobookSpotlight(
    picks: List<Audiobook>, selectedKey: String, onPick: (Audiobook) -> Unit, onOpen: (Audiobook) -> Unit,
) {
    val index = picks.indexOfFirst { it.key == selectedKey }.coerceAtLeast(0)
    val book = picks[index]
    val colors = IdjThemeColors
    val short = LocalLayoutMetrics.current.heightDp <= 450
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth <= 350.dp
        val compact = maxWidth <= 336.dp * LocalDensity.current.fontScale
        val cover = when {
            short -> 88.dp
            compact -> maxWidth * .27f
            else -> (maxWidth * .295f).coerceIn(92.dp, 135.dp)
        }
        val gap = if (narrow || compact) 12.dp else (maxWidth * .052f).coerceAtMost(25.dp)
        DiscoveryLandscape(index, Modifier.matchParentSize())
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = if (short) 3.dp else 12.dp)) {
            Row(Modifier.fillMaxWidth().chartsSwipe(index, picks.size) { onPick(picks[it]) }
                .padding(start = if (narrow || compact) 0.dp else 5.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
                val open = Modifier.clickable(role = Role.Button, onClickLabel = "查看《${book.title}》详情") { onOpen(book) }
                DiscoveryJacket(book, cover, Modifier.graphicsLayer {
                    rotationY = -9f
                    rotationZ = -3f
                    cameraDistance = 12f * density
                }.then(open).semantics { contentDescription = book.title }, elevation = 10.dp)
                Column(Modifier.weight(1f)) {
                    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(open)) {
                        Text(book.title, style = if (narrow || compact) IdjType.navigationTitle else IdjType.heroTitle,
                            color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val caption = buildList {
                            if (book.author.isNotBlank()) add("${book.author} 著")
                            if (book.chapterCount > 0) add("全 ${book.chapterCount} 章")
                        }
                        if (caption.isNotEmpty()) Text(caption.joinToString(" · "), Modifier.padding(top = 5.dp),
                            style = IdjType.meta, fontSize = 13.sp, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (book.description.isNotBlank()) Text(book.description, Modifier.padding(top = 8.dp),
                            style = IdjType.body, fontSize = 14.sp, color = colors.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    SpotlightControls(book, narrow || compact)
                }
            }
            NarratorStrip(picks, index, compact, onPick)
        }
    }
}

@Composable
private fun SpotlightControls(book: Audiobook, compact: Boolean) {
    val app = IdjApp.instance
    val player = app.audiobookPlayer
    val store = app.audiobookStore
    val current = player.visible && player.book?.key == book.key
    val active = current && (player.playing || player.loading)
    val action = when {
        current && player.loading -> "取消加载"
        active -> "暂停"
        current && player.error != null -> "重试"
        current || store.progress(book) != null -> "继续听"
        else -> "开始听"
    }
    val favorite = store.isFavorite(book)
    val version = "《${book.title}》${book.narrator}"
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 9.dp)) {
        M3ListenButton(action, Modifier.weight(1f, fill = false).widthIn(min = 105.dp)
            .semantics { contentDescription = action + version }, pause = active, capsule = true) {
            player.toggleDiscoveryBook(book)
        }
        AudioFavoriteButton(favorite, (if (favorite) "取消收藏" else "收藏") + version, inactiveColor = IdjThemeColors.accent) {
            store.toggleFavorite(book)
            GlassToast.show(if (favorite) "已取消收藏" else "已加入收藏")
        }
    }
}

private val waves = listOf(listOf(5, 12, 19, 9, 15, 6), listOf(6, 16, 9, 20, 11, 5), listOf(8, 13, 7, 18, 14, 7))

@Composable
private fun NarratorStrip(picks: List<Audiobook>, current: Int, compact: Boolean, onPick: (Audiobook) -> Unit) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().shadow(3.dp, RoundedCornerShape(17.dp)).background(colors.surface)
        .selectableGroup().padding(horizontal = 5.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        picks.forEachIndexed { index, book ->
            if (index > 0) Spacer(Modifier.size(1.dp, 16.dp).background(colors.hairline))
            val active = current == index
            val wave = if (active) colors.accent else colors.tertiary.copy(alpha = .52f)
            Row(Modifier.weight(if (active) 1.35f else 1f).selectable(active, role = Role.Tab) { onPick(book) }
                .semantics { contentDescription = "${book.narrator}演播的《${book.title}》" }
                .heightIn(min = 48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp, Alignment.CenterHorizontally)) {
                Canvas(Modifier.size(if (compact) 14.dp else 22.dp, 22.dp)) {
                    repeat(if (compact) 4 else 6) { bar ->
                        val centerX = (bar * 4 + 1).dp.toPx()
                        val half = waves[index][bar].dp.toPx() / 2
                        drawLine(wave, Offset(centerX, center.y - half), Offset(centerX, center.y + half), 2.dp.toPx(), StrokeCap.Round)
                    }
                }
                Text(if (active) "${book.narrator} 演播" else book.narrator, Modifier.weight(1f, fill = false),
                    style = if (compact) IdjType.meta else IdjType.action, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    color = if (active) colors.accent else colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun DiscoveryLandscape(index: Int, modifier: Modifier) {
    val colors = IdjThemeColors
    val (hill, light) = when (index) {
        1 -> Color(0xFF648CB4) to Color(0xFFC4DAED)
        2 -> Color(0xFF9B8272) to Color(0xFFDBBBA0)
        else -> Color(0xFF5998A1) to Color(0xFFBAD6D1)
    }
    Spacer(modifier.graphicsLayer { alpha = if (colors.dark) .43f else 1f }.drawWithCache {
        fun path(data: String) = PathParser().parsePathString(data).toPath()
        val hills = listOf(
            path("M0 10 18 19 40 16 110 65 136 50 165 67 192 52 201 55 265 97 316 86 350 69 363 74 400 40V180H0Z") to .13f,
            path("M0 30 34 46 70 74 127 57 160 80 232 91 277 125 320 123 351 97 400 82V180H0Z") to .16f,
            path("M0 69 41 76 93 100 134 86 180 104 256 139 297 134 332 120 369 118 400 98V180H0Z") to .19f,
            path("M0 90 52 117 97 115 154 125 219 145 300 143 357 134 400 116V180H0Z") to .23f,
        )
        val river = path("M0 139Q30 137 139 149T400 138V180H0Z")
        val ripples = path("M145 149h46m12 5h58m-37-9h54m24 5h53m-235 6h50")
        val birds = path("M344 64q4-2 8 2 1-6 8-7m-30 17q4-1 6 2 1-4 5-5m18 3q4-1 6 3 1-5 6-5")
        val glow = Brush.radialGradient(listOf(light.copy(alpha = .62f), light.copy(alpha = 0f)),
            Offset(size.width * .15f, size.height * .65f), size.width * .58f)
        onDrawBehind {
            drawRect(glow)
            withTransform({
                translate(top = size.height * .25f)
                scale(size.width / 400f, size.height / 240f, Offset.Zero)
            }) {
                hills.forEach { (path, alpha) -> drawPath(path, hill, alpha) }
                drawPath(river, colors.bg, .55f)
                drawPath(ripples, colors.surface, .65f, style = Stroke(1f, cap = StrokeCap.Round))
                drawPath(birds, colors.accent, .72f, style = Stroke(1.3f, cap = StrokeCap.Round))
            }
        }
    })
}
