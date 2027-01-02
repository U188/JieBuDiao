package com.iduanju.jiebudiao.music

import com.iduanju.jiebudiao.ui.components.WallCaption
import com.iduanju.jiebudiao.ui.theme.WallRole
import com.iduanju.jiebudiao.ui.theme.wallInk

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.pager.rememberPagerState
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
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val coverDateFormat = DateTimeFormatter.ofPattern("MM.dd / EEE", Locale.US)

@Composable
internal fun DiscoverCover(
    source: MusicCatalogSource, daily: List<MusicTrack>, radar: List<MusicTrack>, local: List<MusicTrack>,
    spread: MusicM1SpreadLayout, today: LocalDate, onOpenDaily: () -> Unit,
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
    val date = remember(today) { today.format(coverDateFormat).uppercase(Locale.US) }
    Column(Modifier.fillMaxWidth().padding(top = if (spread.short) 0.dp else 4.dp)) {
        if (source.isNas) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                WallCaption("本地唱片", Modifier.weight(1f), role = WallRole.Section, start = true,
                    style = IdjType.category.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = colors.text)
                Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).pressClick { go(MusicRoutes.NAS) },
                    contentAlignment = Alignment.CenterEnd) {
                    WallCaption("NAS 设置", role = WallRole.Action, style = IdjType.meta, color = colors.accent)
                }
            }
        } else LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((spread.page * .06f).coerceIn(20.dp, 32.dp))) {
            if (daily.isNotEmpty()) item {
                EditionTab("每日推荐", !useRadio, if (useRadio) null else "每日推荐，查看曲单") {
                    if (useRadio) radio = false else onOpenDaily()
                }
            }
            if (radar.isNotEmpty()) item {
                if (daily.isEmpty()) WallCaption("听歌雷达", Modifier.padding(vertical = 13.dp), role = WallRole.Section,
                    style = IdjType.category.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = colors.text)
                else EditionTab("听歌雷达", useRadio) { radio = true }
            }
        }
        MusicM1Spread(source, tracks, pager, date, spread)
    }
}

@Composable
private fun EditionTab(title: String, active: Boolean, label: String? = null, onClick: () -> Unit) {
    val colors = IdjThemeColors
    val indicator = colors.accent.wallInk()
    Box(Modifier.heightIn(min = 48.dp).semantics { selected = active }.pressClick(label = label, onClick = onClick)
        .drawBehind {
            if (active) drawLine(indicator, Offset(center.x - 9.dp.toPx(), size.height - 3.dp.toPx()),
                Offset(center.x + 9.dp.toPx(), size.height - 3.dp.toPx()), 3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
        }, contentAlignment = Alignment.Center) {
        WallCaption(title, Modifier.padding(vertical = 10.dp), color = if (active) colors.text else colors.secondary,
            role = if (active) WallRole.Section else WallRole.Action,
            style = IdjType.category.copy(fontSize = 16.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal), maxLines = 1)
    }
}
