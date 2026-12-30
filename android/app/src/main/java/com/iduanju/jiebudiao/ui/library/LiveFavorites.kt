package com.iduanju.jiebudiao.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.tvbox.ChannelStar
import com.iduanju.jiebudiao.core.tvbox.TVBoxId
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

@Composable
internal fun LiveFavoriteRow(
    room: ShelfFilm, modifier: Modifier, onOpen: (ShelfFilm, Boolean) -> Unit, onRemove: () -> Unit,
) {
    val colors = IdjThemeColors
    var menu by remember { mutableStateOf(false) }
    Row(modifier.background(colors.surface, RoundedCornerShape(16.dp))
        .pressLongClick(.98f, "${room.title}，${room.source}，${room.status}", "收藏操作",
            onLongClick = { menu = true }, onClick = { onOpen(room, true) })
        .padding(start = 9.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.fillMaxWidth(.34f)) {
            EditorialCover(room.cover, Modifier.fillMaxWidth(), placeholder = Icons.Outlined.LiveTv, radius = 11.dp)
            Text("直播", Modifier.align(Alignment.BottomStart).padding(4.dp)
                .background(Color.Black.copy(.62f), RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 2.dp),
                fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        Column(Modifier.weight(1f).padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(room.title, color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, lineHeight = 19.sp, overflow = TextOverflow.Ellipsis)
            Text(room.source, color = colors.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                if (!room.unavailable) Icon(if (room.legacy) Icons.Rounded.Link else Icons.Rounded.PlayArrow,
                    null, Modifier.size(15.dp), tint = colors.accent)
                Text(when {
                    room.unavailable -> room.status
                    room.legacy -> "关联来源"
                    room.channel != null -> "播放频道"
                    else -> "进入直播间"
                }, color = if (room.unavailable) colors.secondary else colors.accent, fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box {
            PlainIconButton(Icons.Rounded.ExpandMore, "展开收藏操作", tint = colors.secondary) { menu = true }
            FavoriteActions(menu, { menu = false }, { onOpen(room, true) },
                if (room.channel == null) ({ onOpen(room, false) }) else null, onRemove, room.playLabel)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveFavoriteLinkSheet(legacy: ShelfFilm, close: () -> Unit) {
    val app = IdjApp.instance
    val colors = IdjThemeColors
    val sources = LibrarySources(app)
    val matches = app.library.history.filter { it.episodeTitle == legacy.title && it.isLive }
        .map { it to sources[it.seriesId].name }
    GlassBottomSheet(onDismissRequest = close, title = "关联直播来源", doneText = "取消") {
        Text("旧版只保存了「${legacy.title}」这个名称。" + if (matches.isEmpty()) {
            "观看历史中没有同名记录，请回到原直播间或频道重新收藏。"
        } else "请从同名观看记录中选择原来的直播，关联后会替换旧星标。",
            color = colors.secondary, fontSize = 14.sp, modifier = Modifier.padding(bottom = 14.dp))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
            items(matches, key = { it.first.seriesId }) { (record, source) ->
                val sid = record.seriesId
                val channel = TVBoxId.isLive(sid)
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EditorialCover(record.cover, Modifier.width(72.dp), placeholder = Icons.Outlined.LiveTv, radius = 8.dp)
                    Column(Modifier.weight(1f)) {
                        Text(if (channel) record.episodeTitle else record.title, fontWeight = FontWeight.SemiBold,
                            color = colors.text, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(if (channel) "$source · ${record.episodeGroup}" else source, color = colors.secondary,
                            fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    GlassTextButton("关联") {
                        if (channel) {
                            app.tvbox.linkChannelFavorite(ChannelStar(TVBoxId.liveUid(sid), record.episodeGroup,
                                record.episodeTitle, record.episodeNumber, System.currentTimeMillis()))
                        } else {
                            if (!app.library.isFavorite(sid)) app.library.toggleFavorite(sid, record.title, record.cover)
                            app.tvbox.removeChannelFavorites(setOf(legacy.id))
                        }
                        close()
                        GlassToast.show("已关联直播收藏")
                    }
                }
            }
        }
    }
}
