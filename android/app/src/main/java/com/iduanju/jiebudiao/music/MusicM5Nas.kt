package com.iduanju.jiebudiao.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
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
import com.iduanju.jiebudiao.music.MusicSettingsViewModel.NasSync
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

@Composable
internal fun M5Nas(list: LazyListState, padding: PaddingValues, current: String?, vm: MusicSettingsViewModel) {
    val store = IdjApp.instance.musicStore
    val colors = IdjThemeColors
    val configs = store.nasConfigs
    val total = configs.sumOf { store.nasTrackCount(it.id) }
    var adding by vm.adding
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    M5List(list, padding) {
        item("summary") {
            M5Card {
                if (configs.isEmpty()) {
                    M5Heading("连接个人曲库")
                    M5Note("支持 Navidrome、Emby 和飞牛音乐。")
                    M5Action("添加 NAS") { adding = true }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            M5Note("${configs.size} 台服务器")
                            Text("$total 首已索引", color = colors.text, style = IdjType.heroTitle)
                        }
                        Icon(Icons.Outlined.Storage, null, Modifier.size(62.dp), tint = colors.accent)
                    }
                    M5CatalogAction(MusicCatalogSource.NAS_ID, current == MusicCatalogSource.NAS_ID)
                }
            }
        }
        if (configs.isNotEmpty()) item("servers") { M5Heading("音乐服务器") { M5Action("添加 NAS") { adding = true } } }
        items(configs, key = { "server:${it.id}" }) { config ->
            val count = store.nasTrackCount(config.id)
            val state = vm.nasSyncs[config.id]
            val status = when (state) {
                NasSync.Reading -> if (count > 0) "正在同步，保留上次索引。" else "正在读取歌曲信息。"
                NasSync.Updated -> "本次同步已完成。"
                NasSync.Unavailable -> if (count > 0) "本次未获取到歌曲，仍显示上次索引。" else "未获取到歌曲，请核对服务器与登录信息。"
                null -> if (count > 0) "已保留歌曲索引。" else "尚未同步。"
            }
            M5Card {
                M5Heading(config.name) { M5Note("$count 首") }
                M5Note(config.kind.label + if (configs.count { it.name == config.name } > 1) " · ${config.id.takeLast(6)}" else "")
                Box(Modifier.fillMaxWidth().height(6.dp).background(colors.selectionFill, CircleShape)) {
                    if (total > 0) Spacer(Modifier.fillMaxWidth(count.toFloat() / total).fillMaxHeight().background(colors.accent, CircleShape))
                }
                M5Note(status)
                M5Actions {
                    val label = when (state) {
                        NasSync.Reading -> "同步中"
                        NasSync.Unavailable -> "重试同步"
                        else -> "同步歌曲"
                    }
                    M5Action(label, state != NasSync.Reading) { vm.syncNas(config) }
                    M5Action("查看索引") { detail = config.id }
                    M5Action("移除", danger = true) { removing = config.id }
                }
            }
            if (detail == config.id) GlassBottomSheet({ detail = null }, title = "歌曲索引", doneText = "关闭", scroll = true) {
                M5Heading(config.name)
                M5Note("${config.kind.label} · $count 首。$status")
                M5Note("仅同步目录，播放需连接服务器。")
            }
            if (removing == config.id) M5Confirm("移除服务器？",
                "${config.name} · ${config.kind.label}。移除配置和 $count 首歌曲的本机索引，不会删除服务器文件。",
                "移除服务器", { removing = null }) {
                store.deleteNAS(config.id)
                vm.nasSyncs.remove(config.id)
            }
        }
    }
    if (adding) MusicAddNASDialog({ adding = false }) { config ->
        adding = false
        store.saveNAS(config)
        vm.syncNas(config)
    }
}
