package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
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

@Composable
private fun <T : Any> ProfilePage(
    pluginId: String, leagueId: String?, teamId: String?, playerId: String?, title: String, onBack: () -> Unit,
    fetch: (PluginSports, SportsSection<T>) -> SportsSection<T>, content: @Composable (T) -> Unit,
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
        SportsPage(title, onBack, if (section.loading) null else model::refresh) {
            if (data == null) {
                if (section.loading) SportsNotice("正在加载$title…", loading = true)
                else SportsNotice(section.error ?: "详情不可用", onAction = model::refresh)
            } else {
                if (section.loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold, trackColor = Rule)
                val label = if (data is TeamProfile && !section.offline) section.error ?: source.name else source.name
                SportsSectionNotice(label, section, onRetry = model::refresh)
                content(data)
            }
        }
    }
}

@Composable
private fun ProfileIdentity(name: String, image: String?, subtitle: String?, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Gold.copy(alpha = .14f), Ink)))
        .padding(horizontal = Gutter, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        if (image != null) AsyncImage(image, null, Modifier.padding(end = 12.dp).size(64.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, color = Ivory, fontWeight = FontWeight.Bold, fontSize = 21.sp)
            if (!subtitle.isNullOrBlank()) Text(subtitle, color = Sand, fontSize = 14.sp)
        }
        action()
    }
}

@Composable
private fun ProfileMetrics(values: List<StatItem>) {
    if (values.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = Gutter)) {
        val columns = (maxWidth.value / LocalDensity.current.fontScale / 92).toInt().coerceIn(1, 3)
        Column(Modifier.fillMaxWidth()) {
            values.chunked(columns).forEach { line ->
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                    line.forEach { stat ->
                        Column(Modifier.weight(1f).padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stat.value, color = Gold, fontSize = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                            Text(stat.label, color = Sand, fontSize = 13.sp, textAlign = TextAlign.Center)
                            stat.sub?.let { Text(it, color = Sand, fontSize = 12.sp, textAlign = TextAlign.Center) }
                        }
                    }
                }
            }
            HorizontalDivider(color = Rule, thickness = .5.dp)
        }
    }
}

@Composable
private fun ProfileFact(label: String, value: String, sub: String? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), color = Sand, fontSize = 14.sp)
        Column(Modifier.weight(1.7f), horizontalAlignment = Alignment.End) {
            Text(value, color = Ivory, fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.End)
            if (sub != null) Text(sub, color = Sand, fontSize = 12.sp)
        }
    }
    HorizontalDivider(Modifier.padding(horizontal = Gutter), color = Rule, thickness = .5.dp)
}

private fun LazyListScope.profileBlocks(blocks: List<SportsBlock>, description: String?, stats: (SportsBlock) -> List<StatItem> = { readStatItems(it.raw) }) {
    if (description != null) item { Text(description, Modifier.padding(Gutter), color = Ivory, fontSize = 15.sp, lineHeight = 23.sp) }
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
                    Text(body, Modifier.padding(Gutter), color = Ivory, fontSize = 15.sp, lineHeight = 23.sp)
                }
            }
            else -> item { SportsBlockContent(block, Modifier.padding(Gutter)) }
        }
    }
}

@Composable
private fun TeamHeader(pluginId: String, profile: TeamProfile) {
    val team = profile.detail.team
    val context = LocalContext.current
    val follow = remember(context) { SportsFollowStore(context) }
    val identity = SportsEntityKey(pluginId, team.id, profile.leagueId)
    var following by remember(identity) { mutableStateOf(follow.isFollowing(identity)) }
    ProfileIdentity(team.name, team.logo, team.group?.let(::conference)) {
        if (profile.detail.followable) SportsAction(if (following) "已关注" else "+ 关注") {
            following = follow.toggle(identity)
            SportsReminderScheduler(context).rescheduleStored()
        }
    }
    ProfileMetrics(profile.summary)
}

@Composable
private fun ProfileTabs(tabs: List<String>, active: String?, select: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Ink).horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal = 4.dp)) {
        tabs.forEach { tab ->
            val selected = active == tab
            Column(Modifier.width(IntrinsicSize.Max).selectable(selected, role = Role.Tab) { select(tab) }) {
                Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 13.dp), contentAlignment = Alignment.Center) {
                    Text(tab, color = if (selected) Gold else Sand, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                }
                HorizontalDivider(color = if (selected) Gold else Rule, thickness = 2.dp)
            }
        }
    }
}

@Composable
internal fun RosterRow(player: SportsPlayer, canOpen: Boolean, open: () -> Unit) {
    val enabled = canOpen && player.id.isNotBlank()
    val link = if (enabled) Modifier.clickable(onClickLabel = "查看球员详情", onClick = open) else Modifier
    Row(Modifier.fillMaxWidth().then(link).heightIn(min = 58.dp).padding(horizontal = Gutter, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        player.avatar?.let { AsyncImage(it, null, Modifier.size(42.dp)) }
        Column(Modifier.weight(1f)) {
            Text(player.name, color = Ivory, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            player.position?.let { Text(it, color = Sand, fontSize = 13.sp) }
        }
        player.number?.let { Text("#${it.removePrefix("#")}", color = Gold, fontSize = 15.sp) }
        if (enabled) Text("›", color = Sand, fontSize = 18.sp)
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
        TeamProfile(detail.copy(team = detail.team.withStanding(standings)), leagueId, api.effectiveCapabilities)
            .mergeRefresh(previous, System.currentTimeMillis())
    }) { profile ->
        var selected by rememberSaveable { mutableStateOf("") }
        val active = selected.takeIf { it in profile.tabs } ?: profile.tabs.firstOrNull()
        val positions = rememberSaveableStateHolder()
        val header: LazyListScope.() -> Unit = {
            item(key = "identity") { TeamHeader(pluginId, profile) }
            if (profile.tabs.size > 1) stickyHeader { ProfileTabs(profile.tabs, active) { selected = it } }
            else if (active != null && active != "录像") item { SectionTitle(active) }
        }
        positions.SaveableStateProvider(active ?: "identity") {
            if (active == "录像" && leagueId != null) {
                val ids = mapOf(pluginId to leagueId)
                ReplayList(replayModels(ids), onOpenMatch, onPlayLine, onInstall, TeamReplayScope(pluginId, leagueId, teamId),
                    onOpenAll = { onOpenReplays(ids) }, header = header)
            } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                header()
                when (active) {
                    "赛程" -> items(profile.matches, key = { "game:${it.id}" }) { match ->
                        val open: (() -> Unit)? = if ("match" !in profile.capabilities) null else ({
                            onOpenMatch(pluginId, match.id, match.leagueId ?: leagueId)
                        })
                        ScheduleRow(match.forDisplay(), open, subtitle = match.recordedDay()?.toString())
                    }
                    "阵容" -> items(profile.roster) { player ->
                        RosterRow(player, "player" in profile.capabilities) { onOpenPlayer(pluginId, player.id, teamId, leagueId) }
                    }
                    "资讯" -> items(profile.news, key = { "article:${it.id}" }) { article ->
                        NewsRow(article, pluginId, leagueId, onOpenNews)
                        HorizontalDivider(color = Rule, thickness = .5.dp)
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
    }) {
        PlayerProfile(it)
    }
}

@Composable
private fun PlayerProfile(detail: SportsPlayerDetail) {
    val player = detail.player
    val subtitle = listOfNotNull(player.number?.let { "#${it.removePrefix("#")}" }, player.position, detail.team?.name).joinToString(" · ")
    val common = detail.stats.map { it.sub }.distinct().singleOrNull()
    val blocks = remember(detail) { detail.blocks.profileBlocks() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { ProfileIdentity(player.name, player.avatar, subtitle) }
        if (detail.stats.isNotEmpty()) {
            item {
                SectionTitle(common ?: "主要数据")
                ProfileMetrics(detail.stats.take(3).map { StatItem(it.label, it.value, it.sub?.takeUnless { label -> label == common }) })
            }
            items(detail.stats.drop(3)) { ProfileFact(it.label, it.value, it.sub?.takeUnless { label -> label == common }) }
        }
        if (detail.description != null) item { SectionTitle("个人资料") }
        profileBlocks(blocks, detail.description)
        if (detail.career.isNotEmpty()) {
            item { SectionTitle("生涯数据") }
            items(detail.career) { ProfileFact(it.label, it.value) }
        }
    }
}
