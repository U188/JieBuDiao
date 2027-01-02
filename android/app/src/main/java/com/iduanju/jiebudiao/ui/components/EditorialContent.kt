package com.iduanju.jiebudiao.ui.components

import com.iduanju.jiebudiao.ui.theme.WallRole

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.ui.components.DesignTokens.Editorial
import com.iduanju.jiebudiao.ui.theme.IdjColors
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VideoSectionHeader(
    title: String,
    note: String? = null,
    inset: Dp = LocalLayoutMetrics.current.pagePadding,
    modifier: Modifier = Modifier,
    marker: Color? = null,
    colors: IdjColors = IdjThemeColors,
    trailing: @Composable () -> Unit = {},
) {
    Row(modifier.fillMaxWidth().padding(horizontal = inset), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DoodleSparkle(if (marker == null) colors.accent else colors.text)
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column {
                WallCaption(title, Modifier.semantics { heading() }, role = WallRole.Section, style = IdjType.sectionTitle,
                    color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Canvas(Modifier.size(24.dp, 4.dp)) {
                    val underline = Path().apply {
                        moveTo(1f, size.height * 0.7f)
                        quadraticTo(size.width * 0.5f, size.height * 0.1f, size.width - 1f, size.height * 0.5f)
                    }
                    drawPath(underline, marker ?: colors.accent.copy(alpha = 0.65f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                }
            }
            if (!note.isNullOrBlank()) {
                WallCaption(note, Modifier.align(Alignment.CenterVertically), style = IdjType.meta, color = colors.secondary)
            }
        }
        trailing()
    }
}

fun Modifier.editorialContent(): Modifier = fillMaxWidth().wrapContentWidth()
    .padding(horizontal = Editorial.homePadding)
    .widthIn(max = Editorial.maxContent).fillMaxWidth()

@Composable
fun Modifier.editorialHero(): Modifier {
    val colors = IdjThemeColors
    val shape = RoundedCornerShape(20.dp)
    return dropShadow(shape, Shadow(radius = Editorial.heroShadow, color = colors.heroShadow,
        offset = DpOffset(0.dp, Editorial.shadowOffset))).clip(shape).background(colors.surface)
}

@Composable
fun EditorialCover(
    model: Any?, modifier: Modifier = Modifier, aspect: Float = 16f / 9f,
    placeholder: ImageVector = Icons.Outlined.Image, focus: Alignment = Alignment.Center,
    radius: Dp = DesignTokens.Radii.cover,
) {
    val colors = IdjThemeColors
    var loaded by remember(model) { mutableStateOf(false) }
    Box(modifier.aspectRatio(aspect).clip(RoundedCornerShape(radius)).background(colors.placeholder),
        contentAlignment = Alignment.Center) {
        Icon(placeholder, null, Modifier.size(24.dp).drawWithContent { if (!loaded) drawContent() }, tint = colors.secondary)
        if (model != null && model != "") AsyncImage(model, null, Modifier.matchParentSize(),
            alignment = focus, contentScale = ContentScale.Crop, onSuccess = { loaded = true }, onError = { loaded = false })
    }
}

internal fun ribbonPath(width: Float, height: Float) = Path().apply {
    moveTo(0f, 0f)
    lineTo(width, 0f)
    lineTo(width, height)
    lineTo(width / 2f, height * .82f)
    lineTo(0f, height)
    close()
}

@Composable
internal fun editorialMinTextWidth(): Dp {
    val density = LocalDensity.current
    return if (density.fontScale >= 1.6f) {
        val sample = rememberTextMeasurer().measure("鬓赢影鹤粤…", IdjType.workTitle, softWrap = false)
        with(density) { sample.size.width.toDp() }
    } else 0.dp
}

@Composable
fun <Item> EditorialCoverGrid(
    items: List<Item>, modifier: Modifier = Modifier, portrait: Boolean = false, fixedColumns: Int? = null,
    cell: @Composable (Item) -> Unit,
) {
    if (items.isEmpty()) return
    val metrics = LocalLayoutMetrics.current
    val minimum = if (fixedColumns == null) editorialMinTextWidth() else 0.dp
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = fixedColumns ?: metrics.editorialColumns(maxWidth, portrait, minimum)
        Column(verticalArrangement = Arrangement.spacedBy(Editorial.rowGap)) {
            items.chunked(columns).forEach { group ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Editorial.columnGap)) {
                    repeat(columns) { index ->
                        Box(Modifier.weight(1f)) { if (index < group.size) cell(group[index]) }
                    }
                }
            }
        }
    }
}

@Composable
fun EditorialCoverCell(
    title: String, model: Any?, modifier: Modifier = Modifier, meta: String? = null, score: Double? = null,
    aspect: Float = 16f / 9f, onClick: () -> Unit,
) {
    val colors = IdjThemeColors
    Column(modifier.clickable(role = Role.Button, onClick = onClick)) {
        EditorialCover(model, Modifier.fillMaxWidth(), aspect, radius = 14.dp)
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
            val rating = score?.takeIf { it.isFinite() }?.let { String.format(Locale.ROOT, "%.1f", it) }
            val ratingWidth = if (rating == null) 0.dp else {
                val measured = rememberTextMeasurer().measure(rating, IdjType.score, softWrap = false)
                with(LocalDensity.current) { measured.size.width.toDp() }
            }
            val remaining = maxWidth - ratingWidth - 6.dp
            val showStar = remaining >= 101.dp
            val below = maxWidth < 144.dp || remaining < 101.dp
            val badge: @Composable () -> Unit = {
                if (rating != null) Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    WallCaption(rating, Modifier.semantics { contentDescription = "评分 $rating" }, role = WallRole.Action,
                        style = IdjType.score, color = colors.accent, maxLines = 1)
                    if (showStar) Icon(Icons.Filled.Star, null, Modifier.size(10.dp), tint = colors.ornamentGold)
                }
            }
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WallCaption(title, Modifier.weight(1f), start = true, role = WallRole.Title, style = IdjType.workTitle, color = colors.text,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!below) badge()
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End)) {
                    if (!meta.isNullOrBlank()) WallCaption(meta, Modifier.weight(1f), start = true, style = IdjType.meta, color = colors.secondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (below) badge()
                }
            }
        }
    }
}
