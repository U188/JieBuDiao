package com.iduanju.jiebudiao.music

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

internal enum class TrackStyle { Standard, Ranking, Artist, Album }

@Composable
internal fun DetailHeading(title: String, note: String, action: String? = null, icon: ImageVector? = null, onClick: () -> Unit = {}) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp).heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.semantics { heading() }, style = MusicType.section, color = colors.text)
        Text(note, Modifier.weight(1f).padding(horizontal = 9.dp), style = IdjType.meta, color = colors.secondary,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (action != null) Row(Modifier.heightIn(min = 48.dp).pressClick(onClick = onClick),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (icon != null) Icon(icon, null, Modifier.size(16.dp), tint = colors.accent)
            Text(action, style = IdjType.action.copy(fontSize = 13.sp), color = colors.accent)
        }
    }
}

@Composable
internal fun DetailIntroduction(title: String, text: String, close: () -> Unit) {
    GlassBottomSheet(close, title = title, scroll = true, doneText = "完成") {
        Text(text, Modifier.padding(vertical = 12.dp), style = MusicType.body, color = IdjThemeColors.text)
    }
}

internal fun cloneMusicList(title: String, tracks: List<MusicTrack>) {
    val (added, skipped) = IdjApp.instance.musicStore.cloneChartAsPlaylist(title, tracks)
    GlassToast.show("已存为歌单 · 导入 $added 首" + if (skipped > 0) "，跳过 $skipped 首重复" else "")
}
