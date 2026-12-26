package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.SportsNews
import com.iduanju.jiebudiao.plugin.PluginStore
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
private fun ArticleCover(url: String?, modifier: Modifier) {
    if (url.isNullOrBlank()) return
    var failed by remember(url) { mutableStateOf(false) }
    if (!failed) AsyncImage(url, null, modifier.clip(RoundedCornerShape(6.dp)),
        contentScale = ContentScale.Crop, onError = { failed = true })
}

@Composable
internal fun NewsRow(
    article: SportsNews, pluginId: String, leagueId: String?, onOpenNews: (String, String, String?) -> Unit,
) {
    val source = articleSource(pluginId)
    val cache = SportsCache.shared(LocalContext.current)
    val league = article.leagueId ?: leagueId
    val link = if (source == null || article.id.isBlank()) Modifier else Modifier.clickable(role = Role.Button) {
        cache.put(source.articleKey(league, article.id).cacheKey(), article)
        onOpenNews(pluginId, article.id, league)
    }
    Row(Modifier.fillMaxWidth().then(link).heightIn(min = 48.dp).padding(horizontal = Gutter, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(article.title, color = Ivory, fontSize = 16.sp, lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            article.excerpt?.let {
                Text(it, color = Sand, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val published = article.publishedAt?.takeIf { it > 0 }?.let { sportsUpdateTime(it) }
            val metadata = listOfNotNull(article.source?.takeIf(String::isNotBlank), published).joinToString(" · ")
            if (metadata.isNotBlank()) Text(metadata, color = Sand, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (LocalDensity.current.fontScale < 1.5f) {
            ArticleCover(article.cover, Modifier.padding(start = 12.dp).size(104.dp, 72.dp))
        }
    }
}

@Composable
fun SportsNewsScreen(pluginId: String, newsId: String, leagueId: String?, onBack: () -> Unit) {
    val source = articleSource(pluginId)
    if (source == null || newsId.isBlank()) {
        SportsPage("赛事资讯", onBack) { SportsNotice("赛事来源或资讯标识不可用") }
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
        SportsPage("赛事资讯", onBack, if (section.loading) null else model::refresh) {
            if (article == null) {
                if (section.loading) SportsNotice("正在加载资讯…", loading = true)
                else SportsNotice(section.error ?: "资讯不可用", onAction = model::refresh)
                return@SportsPage
            }
            if (section.loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold, trackColor = Rule)
            SportsSectionNotice("资讯正文", section, onRetry = model::refresh)
            ArticleContent(article, section.loading, section.error != null)
        }
    }
}

@Composable
private fun ArticleContent(article: SportsNews, loading: Boolean, failed: Boolean) {
    val paragraphs = remember(article) { article.paragraphs() }
    val published = article.publishedAt?.takeIf { it > 0 }?.let {
        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    }
    val metadata = listOfNotNull(article.source?.takeIf(String::isNotBlank), published).joinToString(" · ")
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Gutter, end = Gutter, top = 18.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item(key = "headline") {
            Text(article.title, color = Ivory, fontSize = 24.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold)
            if (metadata.isNotBlank()) Text(metadata, Modifier.padding(top = 10.dp), color = Sand, fontSize = 13.sp)
            ArticleCover(article.cover, Modifier.padding(top = 14.dp).fillMaxWidth().aspectRatio(16f / 9f))
        }
        if (paragraphs.isNotEmpty()) {
            items(paragraphs) { Text(it, color = Ivory, fontSize = 17.sp, lineHeight = 28.sp) }
        } else {
            val summary = article.excerpt
            if (summary != null) item {
                Text("摘要", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(summary, Modifier.padding(top = 6.dp), color = Ivory, fontSize = 17.sp, lineHeight = 28.sp)
            } else if (!loading && !failed) item {
                Text("此来源暂未提供正文。", color = Sand, fontSize = 15.sp)
            }
        }
    }
}
