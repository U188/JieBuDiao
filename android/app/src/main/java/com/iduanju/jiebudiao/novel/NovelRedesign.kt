package com.iduanju.jiebudiao.novel

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.iduanju.jiebudiao.core.novel.*
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlin.math.roundToInt

internal data class ShelfEntry(
    val sourceId: String,
    val book: NovelHit,
    val totalChapters: Int = 0,
    val currentChapter: Int = -1,
    val currentChapterTitle: String = "",
    val isLocal: Boolean = false,
    val addedAt: Long = 0,
    val pinned: Boolean = false,
    val sortOrder: Int? = null,
) {
    val key: String get() = "$sourceId|${book.url}"
    val fraction: Float?
        get() = if (currentChapter >= 0 && totalChapters > 0) ((currentChapter + 1).toFloat() / totalChapters).coerceIn(0.01f, 1f) else null
}

/** Shared blurred cover backdrop (HomeScreen's BlurBackdrop): a 48×64 decode, so the blur itself can stay ≤ 12 dp; older APIs upscale a tiny one. */
@Composable
internal fun NovelBlurredBackdrop(url: String?, modifier: Modifier = Modifier, radius: Dp = 28.dp, alpha: Float = 1f) {
    if (url.isNullOrBlank()) return
    val ctx = LocalContext.current
    if (android.os.Build.VERSION.SDK_INT >= 31) {
        val req = remember(url) { ImageRequest.Builder(ctx).data(url).size(48, 64).memoryCacheKey("novel-blur:$url").build() }
        AsyncImage(req, null, modifier.scale(1.25f).blur((radius / 2).coerceAtMost(12.dp)), contentScale = ContentScale.Crop, alpha = alpha)
    } else {
        val req = remember(url) { ImageRequest.Builder(ctx).data(url).size(16, 22).memoryCacheKey("novel-blur16:$url").build() }
        AsyncImage(req, null, modifier, contentScale = ContentScale.Crop, alpha = alpha, filterQuality = FilterQuality.High)
    }
}

/**
 * Book cover with physical spine crease, subtle top-edge sheen, optional corner badge / bottom progress bar / rank numeral.
 * [thumb] = the fixed width of small covers: they decode at exactly that size and use the compact generated cover.
 */
@Composable
internal fun NovelPoster(
    book: NovelHit,
    modifier: Modifier,
    corner: Dp = DesignTokens.Radii.tag,
    badge: String? = null,
    progress: Float? = null,
    rank: Int? = null,
    thumb: Dp? = null,
) {
    val c = IdjThemeColors
    val shape = RoundedCornerShape(corner)
    Box(
        modifier
            .clip(shape)
            .background(c.placeholder),
        contentAlignment = Alignment.Center,
    ) {
        if (book.cover.isNotBlank()) {
            val ctx = LocalContext.current
            val px = if (thumb == null) 0 else with(LocalDensity.current) { thumb.roundToPx() }
            val req = remember(book.cover, px) {
                ImageRequest.Builder(ctx).data(book.cover).apply { if (px > 0) size(px, (px / 0.71f).roundToInt()) }.build()
            }
            AsyncImage(req, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        } else {
            GeneratedBookCover(book, small = thumb != null && thumb < 74.dp)
        }
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to Color.White.copy(0.24f),
                        0.03f to Color.White.copy(0.06f),
                        0.055f to Color.Black.copy(0.24f),
                        0.075f to Color.White.copy(0.10f),
                        0.12f to Color.Transparent,
                    )
                ),
        )
        if (rank != null) {
            val medal = when (rank) { 1 -> Color(0xFFFFC740); 2 -> Color(0xFFAEBBD6); 3 -> Color(0xFFDB8C52); else -> Color.Black }
            val off = with(LocalDensity.current) { 2.dp.toPx() }
            Text(
                "$rank",
                Modifier.align(Alignment.TopStart).padding(start = 7.dp, top = 1.dp),
                color = Color.White,
                fontSize = 32.sp,
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                style = TextStyle(
                    lineHeight = 32.sp,
                    shadow = Shadow(medal, Offset(off, off), 0f),
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                ),
            )
        }
        if (!badge.isNullOrBlank()) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .height(17.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color(0x990E1014))
                    .padding(horizontal = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(badge, color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        if (progress != null) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).background(Color.Black.copy(0.36f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0.02f, 1f)).background(c.ornamentGold))
            }
        }
    }
}

/** Muted clothbound editorial palettes for coverless books (aligned with STVTheme dark-slate aesthetic). */
private val clothPalettes = listOf(
    Pair(0xFF29394F, 0xFF131C29),
    Pair(0xFF3A2C46, 0xFF1B1424),
    Pair(0xFF233B46, 0xFF0F1E24),
    Pair(0xFF3A302B, 0xFF1D1714),
    Pair(0xFF283E35, 0xFF12201A),
    Pair(0xFF472C33, 0xFF221217),
    Pair(0xFF2F3744, 0xFF161B23),
    Pair(0xFF3F3626, 0xFF1F1A11),
).map { (a, b) -> Color(a) to Color(b) }

internal fun bookCoverBaseColor(title: String): Pair<Color, Color> =
    clothPalettes[Math.floorMod(title.hashCode(), clothPalettes.size)]

/** Clothbound fallback book cover (GeneratedBookCover v2): muted cloth gradient, delicate inset frame, serif typography. */
@Composable
private fun BoxScope.GeneratedBookCover(book: NovelHit, small: Boolean) {
    val (c1, c2) = remember(book.name) { bookCoverBaseColor(book.name) }
    Box(Modifier.matchParentSize()) {
        val inset = if (small) 5.dp else 7.dp
        val leftInset = if (small) 8.dp else 11.dp
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.linearGradient(listOf(c1, c2), Offset(0f, 0f), Offset(size.width * 0.4f, size.height)))
            drawRect(
                Brush.radialGradient(
                    0f to Color(0x24DCE8FA),
                    0.65f to Color.Transparent,
                    center = Offset(size.width * 0.8f, size.height * 0.16f),
                    radius = size.width * 0.9f,
                )
            )
            val l = leftInset.toPx()
            val t = inset.toPx()
            drawRoundRect(
                color = Color(0x3DEEF2FA),
                topLeft = Offset(l, t),
                size = Size((size.width - l - t).coerceAtLeast(1f), (size.height - t * 2).coerceAtLeast(1f)),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                style = Stroke(width = 0.75.dp.toPx()),
            )
        }
        Text(
            book.name,
            Modifier
                .align(Alignment.TopCenter)
                .topAt(0.24f)
                .padding(start = leftInset + 3.dp, end = inset + 3.dp),
            color = Color(0xFFEEF2F8),
            fontSize = if (small) 9.5.sp else 14.sp,
            lineHeight = if (small) 12.sp else 18.sp,
            letterSpacing = if (small) 0.2.sp else 1.sp,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (!small && book.author.isNotBlank()) {
            Text(
                book.author,
                Modifier.align(Alignment.BottomCenter).padding(start = leftInset, end = inset, bottom = 12.dp),
                color = Color(0xA8EEF2FA),
                fontSize = 9.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Starts the content at [fraction] of the available height (BoxWithConstraints would subcompose every cover in a list). */
private fun Modifier.topAt(fraction: Float): Modifier = layout { measurable, constraints ->
    val top = if (constraints.hasBoundedHeight) (constraints.maxHeight * fraction).roundToInt() else 0
    val placeable = measurable.measure(constraints.offset(vertical = -top).copy(minHeight = 0))
    layout(placeable.width, placeable.height + top) { placeable.place(0, top) }
}

/** The design's `books` glyph: two upright volumes and a leaning one. */
internal val BooksIcon: ImageVector by lazy {
    ImageVector.Builder("books", 24.dp, 24.dp, 24f, 24f).addPath(
        addPathNodes(
            "M5,4h1.6a1,1 0 0 1 1,1v14a1,1 0 0 1 -1,1h-1.6a1,1 0 0 1 -1,-1v-14a1,1 0 0 1 1,-1z" +
                "M10.6,4h1.6a1,1 0 0 1 1,1v14a1,1 0 0 1 -1,1h-1.6a1,1 0 0 1 -1,-1v-14a1,1 0 0 1 1,-1z" +
                "M15.4,6.3l3.3,-0.9 3,13.4 -3.3,0.9z"
        ),
        fill = SolidColor(Color.Black),
    ).build()
}
