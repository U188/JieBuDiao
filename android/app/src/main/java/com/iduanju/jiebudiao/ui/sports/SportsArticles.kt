package com.iduanju.jiebudiao.ui.sports

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iduanju.jiebudiao.core.plugin.SportsBlock
import com.iduanju.jiebudiao.core.plugin.SportsNews
import com.iduanju.jiebudiao.plugin.PluginStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun List<SportsNews>.forLeague(leagueId: String?) = filter {
    leagueId == null || it.leagueId == null || it.leagueId == leagueId
}

internal data class ArticleKey(
    val pluginId: String, val version: String, val entryHash: String?, val leagueId: String?, val newsId: String,
) {
    fun cacheKey(detailId: String? = null) = SportsCacheKey.of(SportsCacheKind.NEWS_ARTICLE, pluginId,
        "pluginVersion" to version, "entryHash" to entryHash, "leagueId" to leagueId, "newsId" to newsId,
        "kind" to if (detailId == null) "preview" else "detail", "detailId" to detailId)

    fun select(items: List<SportsNews>) = items.forLeague(leagueId).singleOrNull { it.id == newsId }
}

internal val SportsNews.excerpt: String?
    get() = summary?.trim()?.takeUnless { it.isBlank() || it == title.trim() }

internal sealed interface ArticlePart {
    data class Paragraph(val text: String) : ArticlePart
    data class Image(val url: String, val alt: String? = null, val aspect: Float? = null) : ArticlePart
}

internal fun SportsNews.articleParts(): List<ArticlePart> {
    val preview = excerpt?.lineSequence()?.map(String::trim)?.filter(String::isNotBlank)?.toSet().orEmpty()
    val parts = mutableListOf<ArticlePart>()
    for (block in blocks) {
        if (block.version != 1) continue
        when (block.type) {
            "text" -> {
                val content = firstString(block.raw, "text", "content", "body", "value") ?: continue
                for (line in content.lineSequence().map(String::trim)) {
                    if (line.isBlank() || line == title.trim() || line == cover) continue
                    val paragraph = ArticlePart.Paragraph(line)
                    if (paragraph != parts.lastOrNull()) parts.add(paragraph)
                }
            }
            "image" -> {
                val url = firstString(block.raw, "url")?.toHttpUrlOrNull() ?: continue
                if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty()) continue
                val width = block.raw.optInt("width")
                val height = block.raw.optInt("height")
                val aspect = if (width > 0 && height > 0) width.toFloat() / height else null
                val image = ArticlePart.Image(url.toString(), firstString(block.raw, "alt"), aspect)
                if (image.url != (parts.lastOrNull() as? ArticlePart.Image)?.url) parts.add(image)
            }
        }
    }
    return parts.takeIf { it.any { part -> part is ArticlePart.Paragraph && part.text !in preview } }.orEmpty()
}

internal fun SportsCache.loadArticle(
    key: ArticleKey, preview: SportsNews?, refresh: Boolean,
    list: () -> List<SportsNews>, detail: (String) -> List<SportsBlock>?,
): SportsSection<SportsNews> {
    val article = preview?.let { key.select(listOf(it)) } ?: key.select(list()) ?: error("资讯不存在或已下线")
    val detailId = article.detailId?.takeIf(String::isNotBlank) ?: article.id
    val hasBody = article.articleParts().isNotEmpty()
    if (hasBody && !refresh) return SportsSection(data = article)
    val result = loadSection(key.cacheKey(detailId), refresh) {
        val blocks = detail(detailId)
        if (blocks == null) article else {
            val full = article.copy(blocks = blocks)
            if (hasBody && full.articleParts().isEmpty()) article else full
        }
    }
    val cached = result.data
    if (cached == null) return result.copy(data = article)
    return result.copy(data = article.copy(blocks = cached.blocks))
}

internal class SportsArticleModel(
    private val source: PluginStore.Installed, private val store: PluginStore,
    private val cache: SportsCache, private val key: ArticleKey,
) : ViewModel() {
    var section by mutableStateOf(SportsSection<SportsNews>())
        private set

    init { load(false) }

    fun refresh() = load(true)

    private fun load(force: Boolean) {
        if (section.loading) return
        section = section.copy(loading = true, error = null)
        viewModelScope.launch {
            val seed = withContext(Dispatchers.IO) { cache.read<SportsNews>(key.cacheKey()) }
            if (section.data == null && seed != null) {
                section = section.copy(data = seed.data, fetchedAtMs = seed.storedAtMs)
            }
            val previous = section
            section = try {
                withContext(Dispatchers.IO) {
                    val provider by lazy {
                        check(source in store.plugins) { "赛事来源已变化，请返回重试" }
                        store.sports(source.id).also { api ->
                            val leagues = api.ensureReady()
                            check(key.leagueId == null || leagues.any { it.id == key.leagueId }) { "联赛不可用" }
                        }
                    }
                    cache.loadArticle(key, seed?.data, force,
                        list = { provider.news(key.leagueId).items },
                        detail = { id -> if (provider.supports("newsDetail")) provider.newsDetail(id) else null },
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                SportsSection<SportsNews>(error = failure.message ?: "资讯加载失败").withFallback(previous)
            }
        }
    }
}
