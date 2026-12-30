package com.iduanju.jiebudiao.ui.sports

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

internal data class HomeGameAction(val label: String, val icon: ImageVector, val reminder: Boolean, val run: () -> Unit)

@Composable
internal fun rememberFollowedTeams(): Set<SportsEntityKey> {
    val context = LocalContext.current
    val store = remember(context) { SportsFollowStore(context) }
    var followed by remember(store) { mutableStateOf(store.followedKeys()) }
    LifecycleResumeEffect(store) {
        followed = store.followedKeys()
        onPauseOrDispose { }
    }
    return followed
}

@Composable
internal fun TeamFollow(identity: SportsEntityKey, teamName: String, filled: Boolean = false) {
    val context = LocalContext.current
    val store = remember(context) { SportsFollowStore(context) }
    var following by remember(identity) { mutableStateOf(store.isFollowing(identity)) }
    LifecycleResumeEffect(identity) {
        following = store.isFollowing(identity)
        onPauseOrDispose { }
    }
    val color = when {
        filled && !following -> IdjThemeColors.onAccent
        !filled && following -> Sand
        else -> Gold
    }
    val pill = if (filled) Modifier.background(if (following) IdjThemeColors.selectionFill else Gold, CircleShape)
        .padding(horizontal = 16.dp) else Modifier
    Row(Modifier.sizeIn(minWidth = if (filled) 90.dp else 48.dp, minHeight = 48.dp)
        .pressClick(label = (if (following) "取消关注" else "关注") + teamName) {
            following = store.toggle(identity)
            SportsReminderScheduler(context).rescheduleStored()
        }.then(pill), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
        Icon(if (following) Icons.Rounded.Check else Icons.Rounded.Add, null, Modifier.size(14.dp), tint = color)
        Text(if (following) "已关注" else "关注", style = IdjType.action, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun rememberHomeActions(now: Long, play: (SportsCluster) -> Unit): (SportsCluster) -> HomeGameAction? {
    val context = LocalContext.current
    val store = remember(context) { SportsFollowStore(context, "matches") }
    val scheduler = remember(context) { SportsReminderScheduler(context) }
    var stars by remember(store) { mutableStateOf(store.followedKeys()) }
    LifecycleResumeEffect(store) {
        stars = store.followedKeys()
        onPauseOrDispose { }
    }
    var pending by remember { mutableStateOf<SportsCluster?>(null) }
    fun notify(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    fun toggle(game: SportsCluster) {
        val removing = game.isStarred(stars)
        stars = store.update(game::toggleStar)
        if (removing) scheduler.rescheduleStored() else scheduler.scheduleMatch(game.primary)
        if (!removing && !scheduler.scheduled(game.primary.key)) {
            stars = store.update { it - game.primary.key }
            notify("暂时无法添加开赛提醒")
        } else if (removing && game.members.any { scheduler.scheduled(it.key) }) {
            notify("已取消单场提醒，仍会收到关注提醒")
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) pending?.let(::toggle) else notify("请允许通知后再开启提醒")
        pending = null
    }
    return { game ->
        val match = game.primary.match
        val section = game.primary.source.matches
        val active = game.isStarred(stars)
        when {
            game.playableRows.isNotEmpty() -> HomeGameAction(if (match.isLive) "看直播" else "看回放",
                Icons.Rounded.PlayArrow, false) { play(game) }
            match.phase != SportsPhase.UPCOMING || match.kickoffMs <= now -> null
            !active && (match.kickoffMs - now > SportsReminderPlanner.SEVEN_DAYS_MS || section.loading ||
                section.offline || section.stale || section.error != null) -> null
            else -> HomeGameAction(if (active) "已提醒" else "提醒我",
                if (active) Icons.Rounded.Check else Icons.Rounded.NotificationsNone, true) {
                when {
                    active || NotificationManagerCompat.from(context).areNotificationsEnabled() -> toggle(game)
                    Build.VERSION.SDK_INT >= 33 -> {
                        pending = game
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    else -> notify("请先在系统设置中允许通知")
                }
            }
        }
    }
}
