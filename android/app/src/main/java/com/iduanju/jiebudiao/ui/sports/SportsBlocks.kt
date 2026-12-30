package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.core.plugin.SportsBlock
import com.iduanju.jiebudiao.ui.components.EditorialSectionHeader
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import org.json.JSONArray
import org.json.JSONObject

/** A renderer for one versioned sports content block. */
interface SportsBlockRenderer {
    val type: String
    val minVersion: Int get() = 1
    val maxVersion: Int get() = 1

    fun supports(version: Int): Boolean = version in minVersion..maxVersion

    @Composable
    fun Render(block: SportsBlock)
}

/**
 * Central registry for sports block renderers. Feature modules can register a renderer without
 * changing the host dispatcher. Unknown types and unsupported versions are intentionally absent.
 */
object SportsBlockRegistry {
    private val renderers = LinkedHashMap<String, SportsBlockRenderer>()

    init {
        register(TextBlockRenderer)
        register(StatGridBlockRenderer)
        register(PeriodScoresBlockRenderer)
        register(DividerBlockRenderer)
        register(NewsCardBlockRenderer)
    }

    @Synchronized
    fun register(renderer: SportsBlockRenderer) {
        val key = renderer.type.trim()
        if (key.isNotEmpty()) renderers[key] = renderer
    }

    @Synchronized
    fun unregister(type: String) {
        renderers.remove(type.trim())
    }

    @Synchronized
    fun rendererFor(block: SportsBlock): SportsBlockRenderer? {
        val renderer = renderers[block.type.trim()] ?: return null
        return renderer.takeIf { it.supports(block.version) }
    }

    @Synchronized
    fun supportedTypes(): Set<String> = renderers.keys.toSet()
}

/** Renders one block, silently skipping unknown, unsupported, or malformed blocks. */
@Composable
fun SportsBlockContent(
    block: SportsBlock,
    modifier: Modifier = Modifier,
    registry: SportsBlockRegistry = SportsBlockRegistry,
) {
    val renderer = registry.rendererFor(block) ?: return
    Column(modifier) { renderer.Render(block) }
}

/** Renders a block list while keeping malformed blocks isolated from their siblings. */
@Composable
fun SportsBlocks(
    blocks: List<SportsBlock>,
    modifier: Modifier = Modifier,
    registry: SportsBlockRegistry = SportsBlockRegistry,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        blocks.asSequence().take(MAX_BLOCKS).forEach { block ->
            SportsBlockContent(block = block, registry = registry)
        }
    }
}

private const val MAX_BLOCKS = 64
private const val MAX_TEXT_LENGTH = 1200
private const val MAX_TITLE_LENGTH = 160
private const val MAX_ITEMS = 24

internal data class StatItem(val label: String, val value: String, val sub: String?)
internal data class PeriodScore(val label: String, val home: String, val away: String)
private data class NewsSummary(val title: String, val summary: String?, val source: String?)

internal fun SportsBlock.hasContent(): Boolean = SportsBlockRegistry.rendererFor(this) != null && when (type) {
    "statGrid" -> readStatItems(raw).isNotEmpty()
    "text" -> firstString(raw, "text", "content", "body", "value") != null
    "newsCard" -> readNewsSummary(this) != null
    "periodScores" -> readPeriodScores(raw).isNotEmpty()
    "divider" -> false
    else -> true
}

private object TextBlockRenderer : SportsBlockRenderer {
    override val type = "text"

    @Composable
    override fun Render(block: SportsBlock) {
        val text = firstString(block.raw, "text", "content", "body", "value") ?: return
        BlockSurface(block.title ?: "说明") {
            Text(text, color = IdjThemeColors.text, style = IdjType.body)
        }
    }
}

private object StatGridBlockRenderer : SportsBlockRenderer {
    override val type = "statGrid"

    @Composable
    override fun Render(block: SportsBlock) {
        val items = readStatItems(block.raw)
        if (items.isEmpty()) return
        BlockSurface(block.title ?: "数据统计") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items.forEach { item ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            item.label,
                            color = IdjThemeColors.secondary,
                            style = IdjType.meta,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.padding(horizontal = 6.dp))
                        Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                            Text(
                                item.value,
                                color = IdjThemeColors.text,
                                style = DataStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            item.sub?.let {
                                Text(it, color = IdjThemeColors.tertiary, style = IdjType.meta, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

private object PeriodScoresBlockRenderer : SportsBlockRenderer {
    override val type = "periodScores"

    @Composable
    override fun Render(block: SportsBlock) {
        val scores = readPeriodScores(block.raw)
        if (scores.isEmpty()) return
        BlockSurface(block.title ?: "分节比分") {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                scores.forEach { score ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(score.label, Modifier.weight(1f), color = IdjThemeColors.secondary, style = IdjType.meta)
                        Text(
                            "${score.home} - ${score.away}",
                            color = IdjThemeColors.text,
                            style = DataStyle,
                        )
                    }
                }
            }
        }
    }
}

private object DividerBlockRenderer : SportsBlockRenderer {
    override val type = "divider"

    @Composable
    override fun Render(block: SportsBlock) {
        HorizontalDivider(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            color = Rule, thickness = .5.dp,
        )
    }
}

private object NewsCardBlockRenderer : SportsBlockRenderer {
    override val type = "newsCard"

    @Composable
    override fun Render(block: SportsBlock) {
        val news = readNewsSummary(block) ?: return
        BlockSurface(news.title) {
            news.summary?.let {
                Text(it, color = IdjThemeColors.secondary, style = IdjType.meta)
            }
            news.source?.let {
                Text(it, color = IdjThemeColors.tertiary, style = IdjType.meta, maxLines = 1)
            }
        }
    }
}

@Composable
private fun BlockSurface(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        EditorialSectionHeader(title.take(MAX_TITLE_LENGTH))
        content()
    }
}

internal fun readStatItems(raw: JSONObject): List<StatItem> {
    val rows = firstArray(raw, "stats", "items", "values")
    val result = if (rows != null) {
        (0 until minOf(rows.length(), MAX_ITEMS)).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val label = firstString(row, "label", "name", "key") ?: return@mapNotNull null
            val value = firstString(row, "value", "score", "data") ?: return@mapNotNull null
            StatItem(label, value, firstString(row, "sub", "detail", "unit"))
        }
    } else {
        val values = raw.optJSONObject("values") ?: raw.optJSONObject("data") ?: return emptyList()
        val items = ArrayList<StatItem>()
        val keys = values.keys()
        while (keys.hasNext() && items.size < MAX_ITEMS) {
            val key = keys.next()
            val value = safeString(values.opt(key)) ?: continue
            items += StatItem(key.take(MAX_TITLE_LENGTH), value, null)
        }
        items
    }
    return result
}

internal fun readPeriodScores(raw: JSONObject): List<PeriodScore> {
    val columns = raw.optJSONArray("columns")
    val homeScores = raw.optJSONArray("home")
    val awayScores = raw.optJSONArray("away")
    if (columns != null && homeScores != null && awayScores != null) {
        return (0 until minOf(columns.length(), MAX_ITEMS)).mapNotNull { index ->
            val label = safeString(columns.opt(index)) ?: return@mapNotNull null
            val home = safeString(homeScores.opt(index)) ?: return@mapNotNull null
            val away = safeString(awayScores.opt(index)) ?: return@mapNotNull null
            PeriodScore(label, home, away)
        }
    }
    val rows = firstArray(raw, "periods", "scores", "periodScores")
    if (rows != null) {
        return (0 until minOf(rows.length(), MAX_ITEMS)).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val label = firstString(row, "label", "period", "name", "quarter") ?: return@mapNotNull null
            val home = firstString(row, "home", "homeScore", "left") ?: return@mapNotNull null
            val away = firstString(row, "away", "awayScore", "right") ?: return@mapNotNull null
            PeriodScore(label, home, away)
        }
    }

    val values = raw.optJSONObject("periodScores") ?: raw.optJSONObject("scores") ?: return emptyList()
    val result = ArrayList<PeriodScore>()
    val keys = values.keys()
    while (keys.hasNext() && result.size < MAX_ITEMS) {
        val key = keys.next()
        val value = values.opt(key)
        val pair = scorePair(value) ?: continue
        result += PeriodScore(key.take(MAX_TITLE_LENGTH), pair.first, pair.second)
    }
    return result
}

private fun readNewsSummary(block: SportsBlock): NewsSummary? {
    val raw = block.raw
    val title = firstString(raw, "title", "headline", "name") ?: block.title?.trim()?.takeIf(String::isNotEmpty)
        ?: return null
    return NewsSummary(
        title = title.take(MAX_TITLE_LENGTH),
        summary = firstString(raw, "summary", "description", "content", "text")?.take(MAX_TEXT_LENGTH),
        source = firstString(raw, "source", "author", "publisher")?.take(120),
    )
}

private fun firstArray(raw: JSONObject, vararg keys: String): JSONArray? =
    keys.asSequence().mapNotNull { key -> raw.optJSONArray(key) }.firstOrNull()

internal fun firstString(raw: JSONObject, vararg keys: String): String? =
    keys.asSequence().mapNotNull { key -> safeString(raw.opt(key)) }.firstOrNull()

private fun safeString(value: Any?): String? {
    if (value == null || value == JSONObject.NULL) return null
    val text = when (value) {
        is String -> value
        is Number, is Boolean -> value.toString()
        else -> return null
    }.trim()
    return text.takeIf { it.isNotEmpty() }
}

private fun scorePair(value: Any?): Pair<String, String>? {
    when (value) {
        is JSONArray -> {
            val home = safeString(value.opt(0)) ?: return null
            val away = safeString(value.opt(1)) ?: return null
            return home to away
        }
        is JSONObject -> {
            val home = firstString(value, "home", "homeScore", "left") ?: return null
            val away = firstString(value, "away", "awayScore", "right") ?: return null
            return home to away
        }
    }
    val text = safeString(value) ?: return null
    val parts = text.split("-", limit = 2).map(String::trim)
    return if (parts.size == 2 && parts.all(String::isNotEmpty)) parts[0] to parts[1] else null
}
