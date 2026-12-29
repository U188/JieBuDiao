package com.iduanju.jiebudiao.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.components.GlassSpinner
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

@Composable
internal fun MusicM1SpreadPlaylists(
    items: List<MusicPlaylist>, layout: MusicM1SpreadLayout, onOpen: (MusicPlaylist) -> Unit,
) {
    if (items.size == 1) {
        SpreadPlaylistRow(items.first(), layout, onOpen, Modifier.fillMaxWidth())
        return
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(layout.shelfGap)) {
        SpreadLead(items.first(), onOpen, Modifier.width(layout.lead).heightIn(min = layout.lead))
        if (items.size == 2) {
            SpreadLead(items[1], onOpen, Modifier.weight(1f).heightIn(min = layout.width - layout.lead - layout.shelfGap))
        } else {
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SpreadPlaylistRow(items[1], layout, onOpen, Modifier.weight(1f))
                SpreadPlaylistRow(items[2], layout, onOpen, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SpreadLead(playlist: MusicPlaylist, onOpen: (MusicPlaylist) -> Unit, modifier: Modifier) {
    Box(modifier.fillMaxHeight().clip(RoundedCornerShape(12.dp)).pressClick { onOpen(playlist) },
        contentAlignment = Alignment.BottomStart) {
        SpreadArtwork(playlist.displayCoverURL, Modifier.matchParentSize())
        SpreadCaption(playlist, true, Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9031628))))
            .padding(start = 11.dp, end = 11.dp, top = 30.dp, bottom = 10.dp))
    }
}

@Composable
private fun SpreadPlaylistRow(
    playlist: MusicPlaylist, layout: MusicM1SpreadLayout, onOpen: (MusicPlaylist) -> Unit, modifier: Modifier,
) {
    val side = (layout.page * .16f).coerceIn(46.dp, 80.dp)
    Row(modifier.fillMaxWidth().pressClick { onOpen(playlist) }, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (layout.narrow) 8.dp else 10.dp)) {
        SpreadArtwork(playlist.displayCoverURL, Modifier.size(side).clip(RoundedCornerShape(8.dp)))
        SpreadCaption(playlist, false, Modifier.weight(1f))
    }
}

@Composable
private fun SpreadCaption(playlist: MusicPlaylist, lead: Boolean, modifier: Modifier) {
    val colors = IdjThemeColors
    val size = when {
        LocalDensity.current.fontScale > 1.25f -> 14
        lead -> 17
        else -> 16
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (lead) 2.dp else 3.dp)) {
        Text(playlist.name, style = IdjType.category.copy(fontWeight = FontWeight.SemiBold, fontSize = size.sp,
            lineHeight = (size * 1.36f).sp), color = if (lead) Color.White else colors.text,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (playlist.displayTrackCount > 0) {
            Text("${playlist.displayTrackCount} 首", style = IdjType.meta.copy(fontSize = 13.sp, lineHeight = 18.sp),
                color = if (lead) Color.White.copy(.93f) else colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun MusicM1SpreadLoading(layout: MusicM1SpreadLayout) {
    val colors = IdjThemeColors
    val bar = Modifier.background(colors.placeholder, RoundedCornerShape(7.dp))
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        GlassSpinner(size = 20.dp, color = colors.secondary)
        Text("正在加载发现内容", color = colors.secondary, style = IdjType.category)
    }
    Row(Modifier.fillMaxWidth().padding(top = 24.dp, end = layout.page * .0125f, bottom = 54.dp),
        horizontalArrangement = Arrangement.spacedBy(layout.page * .05f), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(15.dp)) {
            Spacer(Modifier.fillMaxWidth().height(22.dp).then(bar))
            Spacer(Modifier.fillMaxWidth(.65f).height(14.dp).then(bar))
        }
        Spacer(Modifier.size(layout.art).background(colors.placeholder, RoundedCornerShape(9.dp)))
    }
    Row(Modifier.fillMaxWidth().height(layout.lead), horizontalArrangement = Arrangement.spacedBy(layout.shelfGap)) {
        Spacer(Modifier.size(layout.lead).background(colors.placeholder, RoundedCornerShape(12.dp)))
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(2) { Spacer(Modifier.fillMaxWidth().weight(1f).then(bar)) }
        }
    }
}
