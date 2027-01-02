package com.iduanju.jiebudiao.ui.sports

import com.iduanju.jiebudiao.ui.components.WallCaption
import com.iduanju.jiebudiao.ui.theme.WallRole

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.SportsNews
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.ui.theme.IdjType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun PluginStore.Installed.articleKey(leagueId: String?, newsId: String) =
    ArticleKey(id, version, entryHash, leagueId, newsId)

@Composable
private fun articleSource(pluginId: String): PluginStore.Installed? {
    val app = IdjApp.instance
    return app.plugins.plugins.firstOrNull {
        it.id == pluginId && it.enabled && it.type == "sports" && (!it.adult || app.cms.adultUnlocked)
    }
}

@Composable
private fun ArticleCover(url: String, modifier: Modifier, radius: Int = 11, onError: () -> Unit) {
    val shade = SportsShadow
    AsyncImage(url, null, modifier.shadow(if (radius > 12) 8.dp else 3.dp, RoundedCornerShape(radius.dp),
        ambientColor = shade, spotColor = shade), contentScale = ContentScale.Crop, onError = { onError() })
}

@Composable
private fun ArticlePhoto(image: ArticlePart.Image) {
    var failed by remember(image.url) { mutableStateOf(false) }
    var loaded by remember(image.url) { mutableStateOf(false) }
    if (failed) return
    val placeholder = when {
        loaded -> Modifier
        image.aspect != null -> Modifier.aspectRatio(image.aspect.coerceIn(.25f, 4f))
        else -> Modifier.heightIn(min = 120.dp)
    }
    AsyncImage(image.url, image.alt, Modifier.fillMaxWidth().then(placeholder).clip(RoundedCornerShape(12.dp)),
        contentScale = ContentScale.FillWidth, onSuccess = { loaded = true }, onError = { failed = true })
}

private fun LazyListState.articleProgress(): Float {
    if (!canScrollBackward) return 0f
    if (!canScrollForward) return 1f
    val layout = layoutInfo
    val first = layout.visibleItemsInfo.firstOrNull() ?: return 0f
    val last = layout.visibleItemsInfo.last()
    val before = first.index + (layout.viewportStartOffset - first.offset).coerceAtLeast(0) / first.size.coerceAtLeast(1).toFloat()
    val after = layout.totalItemsCount - last.index - 1 + (last.offset + last.size - layout.viewportEndOffset)
        .coerceAtLeast(0) / last.size.coerceAtLeast(1).toFloat()
    return before / (before + after).coerceAtLeast(.001f)
}

@Composable
internal fun NewsRow(
    article: SportsNews, pluginId: String, leagueId: String?, onOpenNews: (String, String, String?) -> Unit,
    home: Boolean = false, lead: Boolean = false,
) {
    val source = articleSource(pluginId)
    val cache = SportsCache.shared(LocalContext.current)
    val league = article.leagueId ?: leagueId
    val link = if (source == null || article.id.isBlank()) Modifier else Modifier.clickable(role = Role.Button) {
        cache.put(source.articleKey(league, article.id).cacheKey(), article)
        onOpenNews(pluginId, article.id, league)
    }
    val published = article.publishedAt?.takeIf { it > 0 }?.let(::sportsUpdateTime)
    val metadata = listOfNotNull(article.source?.takeIf(String::isNotBlank), published).joinToString(" · ")
    var cover by remember(article.cover) { mutableStateOf(article.cover?.takeIf(String::isNotBlank)) }
    val image = cover
    val largeText = LocalDensity.current.fontScale >= 1.5f
    @Composable fun Caption(modifier: Modifier) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(if (lead) 8.dp else 6.dp)) {
            val onPanel = lead && image != null
            WallCaption(article.title, color = Ivory, role = if (onPanel) null else WallRole.Title, style = if (lead) SpotlightStyle else TeamNameStyle,
                maxLines = if (lead) Int.MAX_VALUE else if (home || largeText) 3 else 2, overflow = TextOverflow.Ellipsis)
            if (!home && (!lead || image == null)) article.excerpt?.let {
                Text(it, color = Sand, style = if (lead) IdjType.body else SubtitleStyle,
                    maxLines = if (lead) 3 else 2, overflow = TextOverflow.Ellipsis)
            }
            if (metadata.isNotBlank()) WallCaption(metadata, color = Muted, role = if (onPanel) null else WallRole.Detail,
                style = TimeStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
    if (lead) {
        Column(Modifier.fillMaxWidth().then(link).heightIn(min = 48.dp).padding(horizontal = Gutter).padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy((-26).dp)) {
            if (image != null) ArticleCover(image, Modifier.fillMaxWidth().aspectRatio(16f / 9f), 20) { cover = null }
            Caption(if (image == null) Modifier else Modifier.padding(end = 12.dp).fillMaxWidth()
                .background(Ink, RoundedCornerShape(topEnd = 18.dp)).padding(top = 14.dp, end = 16.dp))
        }
    } else Row(Modifier.fillMaxWidth().then(link).heightIn(min = 48.dp).padding(horizontal = Gutter,
        vertical = if (home) 10.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Caption(Modifier.weight(1f))
        if (image != null) {
            ArticleCover(image, Modifier.padding(start = if (largeText) 12.dp else 16.dp)
                .fillMaxWidth(if (largeText) .26f else .31f).aspectRatio(1.52f)) { cover = null }
        }
    }
    if (!home) HorizontalDivider(Modifier.padding(horizontal = Gutter), color = Rule, thickness = .5.dp)
}

@Composable
fun SportsNewsScreen(pluginId: String, newsId: String, leagueId: String?, onBack: () -> Unit) {
    val source = articleSource(pluginId)
    if (source == null || newsId.isBlank()) {
        SportsPage("文章详情", onBack) { SportsNotice("赛事来源或资讯标识不可用") }
        return
    }
    val cache = SportsCache.shared(LocalContext.current)
    val identity = source.articleKey(leagueId, newsId)
    key(identity) {
        val model: SportsArticleModel = viewModel(key = identity.cacheKey().canonical) {
            SportsArticleModel(source, IdjApp.instance.plugins, cache, identity)
        }
        val section = model.section
        val article = section.data
        SportsPage("文章详情", onBack, model::refresh, section.loading && article != null) {
            if (article == null) {
                SportsDetailState("文章详情", section.error, model::refresh)
                return@SportsPage
            }
            ArticleContent(article, section, model::refresh)
        }
    }
}

@Composable
private fun ArticleContent(article: SportsNews, section: SportsSection<SportsNews>, retry: () -> Unit) {
    val parts = remember(article) { article.articleParts() }
    val published = article.publishedAt?.takeIf { it > 0 }?.let {
        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    }
    val metadata = listOfNotNull(article.source?.takeIf(String::isNotBlank), published).joinToString(" · ")
    val scroll = rememberLazyListState()
    val accent = Gold
    Spacer(Modifier.fillMaxWidth().height(2.dp).drawBehind {
        drawRect(accent, size = Size(size.width * scroll.articleProgress(), size.height))
    })
    var image by remember(article.cover) { mutableStateOf(article.cover?.takeIf(String::isNotBlank)) }
    val hasImages = remember(parts) { parts.any { it is ArticlePart.Image } }
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)) {
            item(key = "lead") {
                Column(Modifier.padding(horizontal = Gutter + 2.dp)) {
                    Text(article.title, color = Ivory, style = SpotlightStyle)
                    if (metadata.isNotBlank()) Text(metadata, Modifier.padding(top = 12.dp), color = Muted, style = TimeStyle)
                    Spacer(Modifier.height(20.dp))
                    image?.takeIf { !hasImages && (!section.loading || parts.isNotEmpty()) }?.let { cover ->
                        ArticleCover(cover, Modifier.fillMaxWidth().aspectRatio(16f / 9f), 16) { image = null }
                        Spacer(Modifier.height(24.dp))
                    }
                }
                if (section.error != null && parts.isEmpty()) SportsNotice("正文加载失败", onAction = retry)
                else SportsSectionNotice("正文", section, onRetry = retry)
            }
            itemsIndexed(parts, contentType = { _, part -> part is ArticlePart.Image }) { index, part ->
                Box(Modifier.padding(horizontal = Gutter + 2.dp).padding(top = if (index == 0) 0.dp else 16.dp)) {
                    when (part) {
                        is ArticlePart.Paragraph -> Text(part.text, color = Ivory, style = ReadingStyle)
                        is ArticlePart.Image -> ArticlePhoto(part)
                    }
                }
            }
            if (parts.isEmpty()) item(key = "summary") {
                Column(Modifier.padding(horizontal = Gutter + 2.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    val summary = article.excerpt
                    if (summary != null) {
                        Text("摘要", color = Gold, style = IdjType.action, fontWeight = FontWeight.SemiBold)
                        Text(summary, color = Ivory, style = ReadingStyle)
                    } else if (!section.loading && section.error == null) {
                        Text("此来源暂未提供正文。", color = Sand, style = IdjType.body)
                    }
                }
            }
        }
    }
}
