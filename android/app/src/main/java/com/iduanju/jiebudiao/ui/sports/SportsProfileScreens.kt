package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.PluginSports
import com.iduanju.jiebudiao.core.plugin.SportsBlock
import com.iduanju.jiebudiao.core.plugin.SportsPlayer
import com.iduanju.jiebudiao.core.plugin.SportsPlayerDetail
import com.iduanju.jiebudiao.core.plugin.SportsSide
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.WallpaperGlassContent
import com.iduanju.jiebudiao.ui.theme.homeSkin

@Composable
private fun <T : Any> ProfilePage(
    pluginId: String, leagueId: String?, teamId: String?, playerId: String?, title: String, onBack: () -> Unit,
    fetch: (PluginSports, SportsSection<T>) -> SportsSection<T>, content: @Composable (T, @Composable () -> Unit) -> Unit,
) {
    val app = IdjApp.instance
    val source = app.plugins.plugins.firstOrNull {
        it.id == pluginId && it.enabled && it.type == "sports" && (!it.adult || app.cms.adultUnlocked)
    }
    if (source == null || (playerId ?: teamId).isNullOrBlank()) {
        SportsPage(title, onBack) { SportsNotice("赛事来源或详情标识不可用") }
        return
    }
    val identity = ProfileKey(source.id, source.version, source.entryHash, leagueId, teamId, playerId)
    key(identity.stateKey) {
        val model: SportsProfileModel<T> = viewModel(key = identity.stateKey) {
            SportsProfileModel(source, app.plugins, identity, fetch)
        }
        val section = model.section
        val data = section.data
        SportsPage(title, onBack, model::refresh, section.loading && data != null) {
            if (data == null) {
                SportsDetailState(title, section.error, model::refresh)
            } else {
                val label = if (data is TeamProfile && !section.offline) section.error ?: source.name else source.name
                content(data) { SportsSectionNotice(label, section, onRetry = model::refresh) }
            }
        }
    }
}

@Composable
private fun ProfileMetrics(values: List<StatItem>, player: Boolean = false) = WallpaperGlassContent(player) {
    if (values.isEmpty()) return@WallpaperGlassContent
    val panel = if (player) Modifier.padding(horizontal = Gutter).sportsPanel(false) else Modifier
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth().then(panel).padding(vertical = 18.dp)) {
        val available = (maxWidth / values.size - 10.dp).coerceAtLeast(1.dp)
        val size = if (player) (maxWidth.value * .11f).coerceIn(34f, 46f) else 20f
        val style = IdjType.matchScore.copy(fontFamily = if (player) scoreFace else IdjType.matchScore.fontFamily,
            fontSize = size.sp, fontWeight = FontWeight.Bold, lineHeight = (size * 1.2f).sp)
        val widest = values.maxOf { measurer.measure(it.value, style, softWrap = false).size.width }
        val scale = with(density) { (available.toPx() / widest).coerceAtMost(1f) }
        if (scale < .67f) {
            Column { values.forEach { ProfileFact(it.label, it.value, it.sub) } }
            return@BoxWithConstraints
        }
        val rule = Rule
        Row(Modifier.fillMaxWidth()) {
            values.forEachIndexed { index, stat ->
                Column(Modifier.weight(1f).drawBehind {
                    if (index > 0) drawLine(rule, Offset.Zero, Offset(0f, this.size.height), 1.dp.toPx())
                }.padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stat.value, color = Ivory, style = style, fontSize = style.fontSize * scale,
                        lineHeight = style.lineHeight * scale, textAlign = TextAlign.Center)
                    Text(stat.label, color = Sand, style = SubtitleStyle, textAlign = TextAlign.Center)
                    stat.sub?.let { Text(it, color = Muted, style = TimeStyle, textAlign = TextAlign.Center) }
                }
            }
        }
    }
}

@Composable
private fun ProfileFact(label: String, value: String, sub: String? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = Gutter, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = Sand, style = IdjType.action)
        Column(Modifier.weight(1.7f), horizontalAlignment = Alignment.End) {
            Text(value, color = Ivory, style = TeamNameStyle, textAlign = TextAlign.End)
            if (sub != null) Text(sub, color = Sand, style = IdjType.meta)
        }
    }
    HorizontalDivider(Modifier.padding(horizontal = Gutter), color = Rule, thickness = .5.dp)
}

internal fun LazyListScope.profileBlocks(blocks: List<SportsBlock>, description: String?, stats: (SportsBlock) -> List<StatItem> = { readStatItems(it.raw) }) {
    if (description != null) item {
        Text(description, Modifier.padding(horizontal = Gutter).padding(bottom = if (blocks.isEmpty()) 0.dp else 16.dp),
            color = Ivory, style = ReadingStyle)
    }
    blocks.forEach { block ->
        when (block.type) {
            "statGrid" -> {
                block.title?.let { title -> item { SectionTitle(title) } }
                items(stats(block)) { ProfileFact(it.label, it.value, it.sub) }
            }
            "text" -> {
                val body = firstString(block.raw, "text", "content", "body", "value")
                if (body != null && body != description) item {
                    block.title?.let { SectionTitle(it) }
                    Text(body, Modifier.padding(horizontal = Gutter).padding(bottom = 16.dp), color = Ivory, style = ReadingStyle)
                }
            }
            else -> item { SportsBlockContent(block, Modifier.padding(Gutter)) }
        }
    }
}

private fun Modifier.clubBackdrop(tint: Color, rings: Boolean = false) = drawBehind {
    drawRect(Brush.linearGradient(listOf(tint.copy(.18f), Color.Transparent)))
    if (rings) {
        val origin = Offset(23.dp.toPx(), 32.dp.toPx())
        drawCircle(tint.copy(.09f), 121.dp.toPx(), origin, style = Stroke(6.dp.toPx()))
        drawCircle(tint.copy(.09f), 133.dp.toPx(), origin, style = Stroke(6.dp.toPx()))
    }
}

@Composable
private fun TeamHeader(pluginId: String, profile: TeamProfile) {
    val team = profile.detail.team
    val identity = SportsEntityKey(pluginId, team.id, profile.leagueId)
    val subtitle = listOfNotNull(profile.leagueName, team.group?.let(::conference)).distinct().joinToString(" · ")
    Column(Modifier.padding(horizontal = Gutter).padding(top = 8.dp, bottom = 16.dp).fillMaxWidth()
        .sportsPanel().clubBackdrop(teamTint(team.name), rings = true)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val size = (maxWidth * .275f).coerceIn(76.dp, 126.dp)
            val gap = if (maxWidth < 340.dp || LocalDensity.current.fontScale > 1.2f) 14.dp else 20.dp
            Row(Modifier.padding(horizontal = gap).padding(top = 20.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(gap)) {
                SportsCrest(SportsSide(team.name, logo = team.logo), team.name, size, hero = true)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (subtitle.isNotEmpty()) Text(subtitle, color = Muted, style = SubtitleStyle)
                    Text(team.name, color = Ivory, style = SpotlightStyle)
                    if (profile.detail.followable) TeamFollow(identity, team.name, filled = true)
                }
            }
        }
        ProfileMetrics(profile.summary)
    }
}

private val SportsPlayer.shirtNumber: String?
    get() = number?.removePrefix("#")?.trim()?.takeIf(String::isNotEmpty)

@Composable
internal fun RosterRow(player: SportsPlayer, canOpen: Boolean, open: () -> Unit) {
    val enabled = canOpen && player.id.isNotBlank()
    val number = player.shirtNumber
    val link = if (enabled) Modifier.clickable(onClickLabel = "查看球员详情", onClick = open) else Modifier
    Row(Modifier.fillMaxWidth().then(link).heightIn(min = 58.dp).padding(horizontal = Gutter, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (number != null) Text(number, Modifier.widthIn(min = 36.dp, max = 76.dp), color = Gold,
            style = IdjType.matchScore, fontFamily = scoreFace, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        else player.avatar?.let { AsyncImage(it, null, Modifier.size(42.dp)) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(player.name, color = Ivory, style = TeamNameStyle)
            player.position?.let { Text(it, color = Sand, style = SubtitleStyle) }
        }
        if (enabled) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp), tint = Sand)
    }
    HorizontalDivider(Modifier.padding(horizontal = Gutter), color = Rule, thickness = .5.dp)
}

@Composable
fun SportsTeamScreen(
    pluginId: String, teamId: String, leagueId: String?, onBack: () -> Unit,
    onOpenMatch: (String, String, String?) -> Unit, onOpenPlayer: (String, String, String?, String?) -> Unit,
    onOpenNews: (String, String, String?) -> Unit, onOpenReplays: (Map<String, String>) -> Unit,
    onInstall: () -> Unit, onPlayLine: (String, String, String) -> Unit,
) {
    val cache = SportsCache.shared(LocalContext.current.applicationContext)
    ProfilePage<TeamProfile>(pluginId, leagueId, teamId, null, "球队详情", onBack, { api, previous ->
        val detail = api.team(teamId, leagueId)
        val standings = leagueId?.let { cache.currentStandings(pluginId, api.inst.bundle.manifest.version,
            IdjApp.instance.plugins.installedEntryHash(pluginId), it) }
        val league = api.ensureReady().find { it.id == leagueId }
        TeamProfile(detail.copy(team = detail.team.withStanding(standings)), leagueId, api.effectiveCapabilities, league?.shortName)
            .mergeRefresh(previous, System.currentTimeMillis())
    }) { profile, notice ->
        SportsPanes(profile.tabs) { active, list, controls ->
            val header: LazyListScope.() -> Unit = {
                item(key = "identity") {
                    TeamHeader(pluginId, profile)
                    notice()
                }
                controls()
                if (profile.tabs.size == 1 && active != null && active != "录像") item { SectionTitle(active) }
            }
            if (active == "录像" && leagueId != null) {
                val ids = mapOf(pluginId to leagueId)
                ReplayList(replayModels(ids), onOpenMatch, onPlayLine, onInstall, TeamReplayScope(pluginId, leagueId, teamId),
                    onOpenAll = { onOpenReplays(ids) }, header = header, state = list)
            } else LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
                header()
                when (active) {
                    "赛程" -> itemsIndexed(profile.matches, key = { _, match -> "game:${match.id}" }) { index, match ->
                        val open: (() -> Unit)? = if ("match" !in profile.capabilities) null else ({
                            onOpenMatch(pluginId, match.id, match.leagueId ?: leagueId)
                        })
                        TimelineFixture(match.forDisplay(), index == 0, index == profile.matches.lastIndex, null, open, teamSchedule = true)
                    }
                    "阵容" -> items(profile.roster) { player ->
                        RosterRow(player, "player" in profile.capabilities) { onOpenPlayer(pluginId, player.id, teamId, leagueId) }
                    }
                    "资讯" -> items(profile.news, key = { "article:${it.id}" }) { article ->
                        NewsRow(article, pluginId, leagueId, onOpenNews)
                    }
                    "资料" -> {
                        profile.detail.venue?.let { venue -> item { ProfileFact("主场", venue) } }
                        profile.detail.coach?.let { coach -> item { ProfileFact("主教练", coach) } }
                        profileBlocks(profile.blocks, profile.detail.description, profile::extraStats)
                    }
                }
            }
        }
    }
}

@Composable
fun SportsPlayerScreen(pluginId: String, playerId: String, teamId: String?, leagueId: String?, onBack: () -> Unit) {
    ProfilePage<SportsPlayerDetail>(pluginId, leagueId, teamId, playerId, "球员详情", onBack, { api, _ ->
        SportsSection(data = api.player(playerId, teamId, leagueId), fetchedAtMs = System.currentTimeMillis())
    }) { detail, notice ->
        PlayerProfile(detail, notice)
    }
}

@Composable
private fun Jersey(number: String, tint: Color, modifier: Modifier) {
    val detailColor = homeSkin.sportsDetail
    val shape = remember { PathParser().parsePathString("M19 10 47 2Q67 34 87 2L115 10Q107 52 130 59L130 145Q67 153 4 145V59Q27 52 19 10Z").toPath() }
    val seams = remember { PathParser().parsePathString("M42 4Q67 45 92 4M25 8Q32 56 4 66M109 8Q102 56 130 66M4 136Q67 144 130 136").toPath() }
    BoxWithConstraints(modifier.aspectRatio(134f / 150f).rotate(9f).semantics { contentDescription = "$number 号球衣" }
        .drawBehind {
            scale(size.width / 134f, size.height / 150f, pivot = Offset.Zero) {
                drawPath(shape, lerp(tint, detailColor, .24f))
                drawPath(seams, Color.White.copy(.78f), style = Stroke(3f))
            }
        }, contentAlignment = Alignment.Center) {
        val size = with(LocalDensity.current) { (maxWidth * if (number.length <= 2) .58f else .4f).toSp() }
        Text(number, Modifier.padding(top = maxHeight * .1f), style = IdjType.matchScore, fontFamily = scoreFace,
            fontWeight = FontWeight.Bold, fontSize = size, lineHeight = size * 1.15f, color = Color.White, maxLines = 1)
    }
}

@Composable
private fun PlayerProfile(detail: SportsPlayerDetail, notice: @Composable () -> Unit) {
    val player = detail.player
    val number = player.shirtNumber
    val tint = teamTint(detail.team?.name ?: player.name)
    val highlights = remember(detail.stats) {
        listOf("场均得分", "场均篮板", "场均助攻").mapNotNull { label -> detail.stats.singleOrNull { it.label == label } }
            .takeIf { it.size == 3 && it.map { stat -> stat.sub }.distinct().size == 1 } ?: detail.stats.take(3)
    }
    val common = highlights.map { it.sub }.distinct().singleOrNull()
    val averages = highlights.all { it.label.startsWith("场均") && it.label.length > 2 }
    val blocks = remember(detail) { detail.blocks.profileBlocks() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "identity") {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                val compact = maxWidth < 360.dp || LocalDensity.current.fontScale > 1.2f
                val height = if (number == null) 0.dp else (maxWidth * .5f).coerceIn(175.dp, 248.dp)
                val inset = if (compact) 14.dp else 20.dp
                val shirtWidth = (maxWidth - (Gutter + inset) * 2) * if (compact) .35f else .39f
                Row(Modifier.fillMaxWidth().padding(horizontal = Gutter).sportsPanel().clubBackdrop(tint)
                    .heightIn(min = height).padding(horizontal = inset, vertical = 24.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        detail.team?.let { Text(it.name, color = Muted, style = SubtitleStyle) }
                        Text(player.name, color = Ivory, style = SpotlightStyle)
                        player.position?.let { Text(it, color = Sand, style = IdjType.action) }
                    }
                    if (number != null) {
                        Jersey(number, tint, Modifier.width(minOf(shirtWidth, 158.dp)))
                    } else player.avatar?.let { AsyncImage(it, null, Modifier.size(88.dp)) }
                }
            }
            notice()
        }
        if (highlights.isNotEmpty()) {
            item {
                val title = when {
                    !averages -> "主要数据"
                    common == "赛季场均" -> common
                    else -> "场均数据"
                }
                SectionTitle(title)
                if (common != null && common != title) {
                    Text(common, Modifier.padding(horizontal = Gutter).padding(bottom = 12.dp), color = Sand, style = SubtitleStyle)
                }
                ProfileMetrics(highlights.map { stat ->
                    StatItem(if (averages) stat.label.removePrefix("场均") else stat.label, stat.value, stat.sub?.takeUnless { it == common })
                }, player = true)
            }
            items(detail.stats - highlights.toSet()) { ProfileFact(it.label, it.value, it.sub?.takeUnless { label -> label == common }) }
        }
        if (detail.description != null) item { SectionTitle("个人资料") }
        profileBlocks(blocks, detail.description)
        if (detail.career.isNotEmpty()) {
            item { SectionTitle("生涯数据") }
            items(detail.career) { ProfileFact(it.label, it.value) }
        }
    }
}
