package com.iduanju.jiebudiao.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun DiscoverCover(
    source: MusicCatalogSource, daily: List<MusicTrack>, radar: List<MusicTrack>, local: List<MusicTrack>,
    spread: MusicM1SpreadLayout, onOpenDaily: () -> Unit,
) {
    val colors = IdjThemeColors
    val go = LocalNavigate.current
    var radio by rememberSaveable { mutableStateOf(false) }
    val useRadio = radar.isNotEmpty() && (daily.isEmpty() || radio)
    val main = if (source.isNas) local else daily
    val tracks = if (useRadio) radar else main
    val mainPager = rememberPagerState { minOf(4, main.size) }
    val radioPager = rememberPagerState { radar.size }
    val pager = if (useRadio) radioPager else mainPager
    val date = remember(tracks) { SimpleDateFormat("MM.dd / EEE", Locale.US).format(Date()).uppercase(Locale.US) }
    Column(Modifier.fillMaxWidth()) {
        if (source.isNas) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("本地唱片", Modifier.weight(1f), style = IdjType.navigationTitle, color = colors.text)
                Text("NAS 设置", Modifier.pressClick { go(MusicSourcePage.NAS.route) }.padding(vertical = 13.dp),
                    style = IdjType.action, color = colors.accent)
            }
        } else LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(19.dp)) {
            if (daily.isNotEmpty()) item {
                EditionTab("每日推荐", !useRadio, if (useRadio) null else "每日推荐，查看曲单") {
                    if (useRadio) radio = false else onOpenDaily()
                }
            }
            if (radar.isNotEmpty()) item {
                if (daily.isEmpty()) Text("听歌雷达", Modifier.padding(vertical = 12.dp), style = IdjType.navigationTitle, color = colors.text)
                else EditionTab("听歌雷达", useRadio) { radio = true }
            }
        }
        MusicM1Spread(source, tracks, pager, date, spread)
    }
}

@Composable
private fun EditionTab(title: String, active: Boolean, label: String? = null, onClick: () -> Unit) {
    val colors = IdjThemeColors
    Box(Modifier.heightIn(min = 48.dp).semantics { selected = active }.pressClick(label = label, onClick = onClick)
        .drawBehind {
            if (active) drawLine(colors.accent, Offset(size.width * .28f, size.height - 5.dp.toPx()),
                Offset(size.width * .72f, size.height - 5.dp.toPx()), 3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
        }, contentAlignment = Alignment.Center) {
        Text(title, Modifier.padding(vertical = 10.dp), color = if (active) colors.text else colors.secondary,
            style = IdjType.category.copy(fontSize = 16.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium), maxLines = 1)
    }
}
