package com.iduanju.jiebudiao.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.homeSkin

@Composable
internal fun M5Nas(list: LazyListState, padding: PaddingValues, vm: MusicSettingsViewModel) {
    val store = IdjApp.instance.musicStore
    val colors = IdjThemeColors
    val configs = store.nasConfigs
    val total = configs.sumOf { store.nasTrackCount(it.id) }
    var adding by vm.adding
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    M5List(list, padding) {
        item("summary") {
            M5Card(featured = true) {
                if (configs.isEmpty()) {
                    M5Heading("连接个人曲库")
                    M5Note("支持 Navidrome、Emby 和飞牛音乐。")
                    M5PrimaryAction("添加 NAS") { adding = true }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            M5Note("${configs.size} 台服务器")
                            Text("$total 首已索引", color = if (homeSkin.musicToned) colors.accent else colors.text, style = IdjType.masthead)
                        }
                        Icon(Icons.Outlined.Storage, null, Modifier.size(62.dp), tint = colors.accent)
                    }
                    M5Note("仅同步目录，不下载音频。")
                }
            }
        }
        if (configs.isNotEmpty()) item("servers") { M5Heading("音乐服务器") { M5PrimaryAction("添加 NAS") { adding = true } } }
        items(configs, key = { "server:${it.id}" }) { config ->
            val count = store.nasTrackCount(config.id)
            val state = store.nasSyncs[config.id]
            val status = when (state) {
                NasSync.Reading -> if (count > 0) "正在同步，保留上次索引。" else "正在读取歌曲信息。"
                NasSync.Updated -> "本次同步已完成。"
                NasSync.Unavailable -> if (count > 0) "本次未获取到歌曲，仍显示上次索引。" else "未获取到歌曲，请核对服务器与登录信息。"
                null -> if (count > 0) "已保留歌曲索引。" else "尚未同步。"
            }
            M5Card {
                M5Heading(config.name, item = true) { Text("$count 首", style = IdjType.meta, color = colors.secondary) }
                M5Note(config.kind.label + if (configs.count { it.name == config.name } > 1) " · ${config.id.takeLast(6)}" else "")
                Box(Modifier.fillMaxWidth().height(6.dp).background(colors.selectionFill, CircleShape)) {
                    if (total > 0) Spacer(Modifier.fillMaxWidth(count.toFloat() / total).fillMaxHeight().background(colors.accent, CircleShape))
                }
                if (homeSkin.musicToned && state == NasSync.Updated) {
                    Text(status, style = MusicType.credit, color = colors.success)
                } else M5Note(status, error = state == NasSync.Unavailable)
                M5Actions {
                    val label = when (state) {
                        NasSync.Reading -> "同步中"
                        NasSync.Unavailable -> "重试同步"
                        else -> "同步歌曲"
                    }
                    M5Action(label, state != NasSync.Reading) { vm.syncNas(config) }
                    if (count > 0) M5Action("查看索引") { detail = config.id }
                    M5Action("移除", danger = true) { removing = config.id }
                }
            }
            if (detail == config.id) {
                val tracks = store.nasIndex(config.id)
                GlassBottomSheet({ detail = null }, title = "歌曲索引", doneText = "关闭", scroll = false) {
                    M5Heading(config.name, item = true) { M5Note("${tracks.size} 首") }
                    if (tracks.isEmpty()) M5Note(status, error = state == NasSync.Unavailable)
                    else LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                        itemsIndexed(tracks) { index, track ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text((index + 1).toString(), style = IdjType.meta, color = colors.tertiary)
                                M3PlaylistLabel(track.m3Title, listOf(track.artist, track.album).filter(String::isNotBlank).joinToString(" · "),
                                    Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            if (removing == config.id) M5Confirm("移除服务器？",
                "${config.name} · ${config.kind.label}。移除配置和 $count 首歌曲的本机索引，不会删除服务器文件。",
                "移除服务器", { removing = null }) {
                store.deleteNAS(config.id)
            }
        }
    }
    if (adding) MusicAddNASDialog({ adding = false }) { config ->
        adding = false
        store.saveNAS(config)
        vm.syncNas(config)
    }
}
